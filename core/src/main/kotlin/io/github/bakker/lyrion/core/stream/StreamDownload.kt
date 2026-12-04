/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.stream

import java.io.File
import java.io.IOException
import okhttp3.Call
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Fetches one stream into a [StreamSpool] on its own thread, as fast as the network allows.
 *
 * [onBytes] counts bytes as they arrive (for LMS's status reports); [onComplete] runs once the
 * whole stream is stored, [onFailed] when it broke off. Exactly one of the two runs, unless the
 * download is cancelled.
 */
class StreamDownload(
    client: OkHttpClient,
    url: String,
    headers: Map<String, String>,
    dir: File,
    private val onBytes: (Int) -> Unit = {},
    private val onComplete: () -> Unit = {},
    private val onFailed: (IOException) -> Unit = {},
) {
    val spool = StreamSpool(dir)

    /** Response headers, once they arrived. */
    @Volatile
    var responseHeaders: Headers? = null
        private set

    @Volatile
    private var cancelled = false

    private val call: Call = client.newCall(
        Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build(),
    )

    private val thread = Thread({ run() }, "stream-download").apply { isDaemon = true }

    fun start() = apply { thread.start() }

    fun cancel() {
        cancelled = true
        call.cancel()
        spool.cancel()
    }

    private fun run() {
        try {
            call.execute().use { response ->
                responseHeaders = response.headers
                if (!response.isSuccessful) throw IOException("HTTP ${response.code} ${response.message}")
                val source = response.body.source()
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = source.read(buffer)
                    if (n < 0) break
                    if (n == 0) continue
                    spool.append(buffer, 0, n)
                    onBytes(n)
                }
            }
            spool.finish()
            if (!cancelled) onComplete()
        } catch (e: IOException) {
            spool.finish(e)
            if (!cancelled) onFailed(e)
        }
    }
}
