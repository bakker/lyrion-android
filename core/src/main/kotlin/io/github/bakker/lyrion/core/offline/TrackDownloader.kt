/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.offline

import io.github.bakker.lyrion.core.model.ServerConfig
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request

/** The server answered with an error for this file (it can't send or transcode it): retrying won't help soon. */
class DownloadRefusedException(val code: Int, path: String) : IOException("HTTP $code for $path")

/**
 * Downloads one track from LMS into a file. An original file that broke off is picked up where it
 * stopped (LMS answers Range requests for /download); a transcoded one starts over, since LMS
 * can't resume a transcoder.
 */
class TrackDownloader(httpClient: OkHttpClient = OkHttpClient()) {
    private val http = httpClient.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        // A transcoder can take a while before its first bytes.
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    /**
     * Fetches [format] into [partial], then moves it to [dest]. Returns the size of [dest].
     * [onProgress] gets the bytes so far and the total when known.
     */
    suspend fun download(
        config: ServerConfig,
        format: DownloadFormat,
        partial: File,
        dest: File,
        onProgress: (Long, Long?) -> Unit = { _, _ -> },
    ): Long = withContext(Dispatchers.IO) {
        if (format.transcoded) partial.delete()
        val have = if (partial.exists()) partial.length() else 0L
        val request = Request.Builder().url(config.baseUrl + format.path).apply {
            val user = config.username
            if (!user.isNullOrEmpty()) header("Authorization", Credentials.basic(user, config.password.orEmpty()))
            if (have > 0) header("Range", "bytes=$have-")
        }.build()
        val call = http.newCall(request)
        val job = coroutineContext[kotlinx.coroutines.Job]
        val handle = job?.invokeOnCompletion { if (it != null) call.cancel() }
        try {
            call.execute().use { response ->
                if (response.code == 416 && have > 0) {
                    // Already complete: the server has nothing after what we have.
                    partial.delete()
                    throw IOException("Download of ${format.path} restarted: range not satisfiable")
                }
                if (!response.isSuccessful) throw DownloadRefusedException(response.code, format.path)
                val append = response.code == 206 && have > 0
                val start = if (append) have else 0L
                val length = response.body.contentLength().takeIf { it >= 0 }
                val total = length?.let { it + start }
                partial.parentFile?.mkdirs()
                var written = start
                response.body.byteStream().use { input ->
                    FileOutputStream(partial, append).use { out ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            written += n
                            onProgress(written, total)
                        }
                    }
                }
                if (total != null && written != total) throw IOException("Download of ${format.path} ended early")
                if (written == 0L) throw IOException("Empty download for ${format.path}")
            }
        } finally {
            handle?.dispose()
        }
        dest.parentFile?.mkdirs()
        if (!partial.renameTo(dest)) {
            partial.copyTo(dest, overwrite = true)
            partial.delete()
        }
        dest.length()
    }

    /** Fetches a cover, resized by the server, into [dest]; false when the server has none. */
    suspend fun downloadCover(config: ServerConfig, coverId: String, dest: File, size: Int = 600): Boolean =
        withContext(Dispatchers.IO) {
            val request = Request.Builder().url(config.baseUrl + "music/$coverId/cover_${size}x${size}_o").apply {
                val user = config.username
                if (!user.isNullOrEmpty()) header("Authorization", Credentials.basic(user, config.password.orEmpty()))
            }.build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext false
                val tmp = File(dest.path + ".part")
                dest.parentFile?.mkdirs()
                response.body.byteStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
                tmp.renameTo(dest)
            }
        }
}
