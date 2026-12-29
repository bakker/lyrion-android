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
 * When the connection breaks, [resumeFrom] can name the same audio as a file that can be fetched
 * from a byte offset (LMS's download URL). The download then retries with growing pauses for up to
 * [retryFor] milliseconds, LMS's own patience with a vanished player. A resumed download must
 * repeat the last bytes it already has; if they differ it is not the same file, and it gives up.
 *
 * [onBytes] counts new bytes as they arrive (for LMS's status reports); [onComplete] runs once the
 * whole stream is stored, [onFailed] when it broke off for good. Exactly one of the two runs,
 * unless the download is cancelled.
 */
class StreamDownload(
    private val client: OkHttpClient,
    url: String,
    headers: Map<String, String>,
    dir: File,
    private val onBytes: (Int) -> Unit = {},
    private val onComplete: () -> Unit = {},
    private val onFailed: (IOException) -> Unit = {},
    private val resumeFrom: (() -> Request.Builder?)? = null,
    private val retryFor: Long = 5 * 60_000L,
    private val retryPauses: List<Long> = listOf(1_000, 2_000, 5_000, 10_000),
    /** Download speed: [bytes] took [nanos] to receive. Reported every 2 MB and at the end. */
    private val onSpeed: (bytes: Long, nanos: Long) -> Unit = { _, _ -> },
) {
    val spool = StreamSpool(dir)

    /** Response headers of the first answer, once they arrived. */
    @Volatile
    var responseHeaders: Headers? = null
        private set

    /** How often the download was picked up again after a break. */
    @Volatile
    var resumes = 0
        private set

    @Volatile
    private var cancelled = false

    @Volatile
    private var call: Call? = null

    private val firstRequest = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()

    private val thread = Thread({ run() }, "stream-download").apply { isDaemon = true }

    fun start() = apply { thread.start() }

    fun cancel() {
        cancelled = true
        call?.cancel()
        thread.interrupt()
        spool.cancel()
    }

    /** Not the same file, or nothing to resume from: retrying cannot help. */
    private class NotResumable(message: String) : IOException(message)

    private fun run() {
        var brokeAt = 0L
        var attempt = 0
        var lastError: IOException? = null
        while (!cancelled) {
            try {
                if (lastError == null) fetch(firstRequest, resume = false) else resume()
                spool.finish()
                if (!cancelled) onComplete()
                return
            } catch (e: IOException) {
                if (cancelled) break
                if (lastError == null) brokeAt = System.currentTimeMillis()
                lastError = e
                val canRetry = resumeFrom != null && e !is NotResumable &&
                    System.currentTimeMillis() - brokeAt < retryFor
                if (!canRetry) {
                    spool.finish(e)
                    onFailed(e)
                    return
                }
                val pause = retryPauses.getOrElse(attempt++) { retryPauses.last() }
                try {
                    Thread.sleep(pause)
                } catch (_: InterruptedException) {
                    break
                }
            } catch (_: InterruptedException) {
                // Cancelled while OkHttp was still connecting: it doesn't wrap this in an IOException.
                break
            }
        }
        spool.finish(lastError ?: IOException("Stream cancelled"))
    }

    private fun resume() {
        val have = spool.bytesWritten
        // Too little to check that a resumed file is the same audio.
        if (have < MIN_OVERLAP) throw NotResumable("Broke after only $have bytes")
        val builder = resumeFrom?.invoke() ?: throw NotResumable("No file to resume from")
        val overlap = minOf(have, MAX_OVERLAP)
        val request = builder.header("Range", "bytes=${have - overlap}-").build()
        fetch(request, resume = true, overlap = overlap.toInt())
        resumes++
    }

    private fun fetch(request: Request, resume: Boolean, overlap: Int = 0) {
        val c = client.newCall(request)
        call = c
        if (cancelled) c.cancel()
        c.execute().use { response ->
            if (!resume) responseHeaders = response.headers
            if (resume && response.code != 206) {
                throw NotResumable("Server can't resume (HTTP ${response.code})")
            }
            if (!response.isSuccessful) throw IOException("HTTP ${response.code} ${response.message}")
            val source = response.body.source()
            if (overlap > 0) {
                val theirs = ByteArray(overlap)
                source.readFully(theirs)
                val ours = ByteArray(overlap)
                val start = spool.bytesWritten - overlap
                if (!spool.peek(start, ours, overlap) || !ours.contentEquals(theirs)) {
                    throw NotResumable("The file to resume from is different audio")
                }
            }
            val buffer = ByteArray(64 * 1024)
            // Only time spent waiting for the network counts, not time writing to storage.
            var sampleBytes = 0L
            var sampleNanos = 0L
            while (true) {
                val t0 = System.nanoTime()
                val n = source.read(buffer)
                sampleNanos += System.nanoTime() - t0
                if (n < 0) break
                if (n == 0) continue
                spool.append(buffer, 0, n)
                onBytes(n)
                sampleBytes += n
                if (sampleBytes >= SPEED_SAMPLE_BYTES) {
                    onSpeed(sampleBytes, sampleNanos)
                    sampleBytes = 0
                    sampleNanos = 0
                }
            }
            if (sampleBytes > 0) onSpeed(sampleBytes, sampleNanos)
        }
    }

    private companion object {
        const val MIN_OVERLAP = 4L * 1024
        const val MAX_OVERLAP = 64L * 1024
        const val SPEED_SAMPLE_BYTES = 2L * 1024 * 1024
    }
}
