/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.stream

import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.Source
import okio.buffer

/** A network to pretend to be on. [kbps] 0 means no limit. */
enum class NetworkProfile(val kbps: Int, val latencyMs: Long) {
    Off(0, 0),
    /** Good 4G: lossless keeps up, barely. */
    Mobile(2_000, 80),
    /** Weak 4G: fine for MP3, too slow for lossless. */
    Weak(600, 300),
    /** One bar: even 192 kbps MP3 struggles. */
    Poor(160, 800),
}

/**
 * Developer tool that makes a good network behave like a bad one, so the deep buffer and
 * Auto-adjust can be tried in Belgium too. It throttles and delays audio streams and can break
 * every connection, now or now and then, as a tunnel or a Wi-Fi to 4G switch would.
 */
class NetworkSimulator {
    @Volatile
    var profile: NetworkProfile = NetworkProfile.Off

    private val generation = AtomicLong()
    private val dropListeners = CopyOnWriteArrayList<() -> Unit>()
    private val timer = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "network-simulator").apply { isDaemon = true }
    }
    private var dropTask: ScheduledFuture<*>? = null

    @Volatile
    private var outageUntilNanos = 0L

    /** Called on every drop, e.g. to close the SlimProto connection too. Returns a remover. */
    fun onDrop(listener: () -> Unit): () -> Unit {
        dropListeners += listener
        return { dropListeners -= listener }
    }

    /** True during a simulated outage: nothing can connect. */
    fun isOut(): Boolean = System.nanoTime() < outageUntilNanos

    /** Breaks every open connection at once, and refuses new ones for [outageSeconds]. */
    fun dropNow(outageSeconds: Long = 0) {
        outageUntilNanos = System.nanoTime() + outageSeconds * 1_000_000_000L
        generation.incrementAndGet()
        dropListeners.forEach { runCatching { it() } }
    }

    /**
     * Drops every [averageSeconds] on average (±50%), each time for 5 to 40 seconds, like a tunnel
     * or a dead spot; null stops it.
     */
    @Synchronized
    fun dropPeriodically(averageSeconds: Long?) {
        dropTask?.cancel(false)
        dropTask = null
        if (averageSeconds == null || averageSeconds <= 0) return
        fun schedule() {
            val delay = (averageSeconds * Random.nextDouble(0.5, 1.5) * 1000).toLong()
            dropTask = timer.schedule({
                dropNow(outageSeconds = Random.nextLong(5, 41))
                synchronized(this) { if (dropTask != null) schedule() }
            }, delay, TimeUnit.MILLISECONDS)
        }
        schedule()
    }

    val interceptor = Interceptor { chain ->
        val p = profile
        if (isOut()) throw IOException("Simulated network outage")
        val startedIn = generation.get()
        if (p.latencyMs > 0) Thread.sleep(p.latencyMs)
        if (generation.get() != startedIn) throw IOException("Simulated network drop")
        val response = chain.proceed(chain.request())
        response.newBuilder().body(SimulatedBody(response.body, startedIn)).build()
    }

    private inner class SimulatedBody(private val body: ResponseBody, private val startedIn: Long) : ResponseBody() {
        private val source = SimulatedSource(body.source(), startedIn).buffer()
        override fun contentType(): MediaType? = body.contentType()
        override fun contentLength(): Long = body.contentLength()
        override fun source(): BufferedSource = source
    }

    private inner class SimulatedSource(delegate: Source, private val startedIn: Long) : ForwardingSource(delegate) {
        private var windowStart = System.nanoTime()
        private var windowBytes = 0L

        override fun read(sink: Buffer, byteCount: Long): Long {
            if (generation.get() != startedIn) throw IOException("Simulated network drop")
            val kbps = profile.kbps
            if (kbps == 0) return super.read(sink, byteCount)
            val bytesPerSecond = kbps * 1000L / 8
            // Small reads, so the rate stays even and a drop is noticed quickly.
            val n = super.read(sink, minOf(byteCount, maxOf(512L, bytesPerSecond / 20)))
            if (n > 0) {
                windowBytes += n
                val dueNanos = windowBytes * 1_000_000_000L / bytesPerSecond
                val aheadNanos = dueNanos - (System.nanoTime() - windowStart)
                if (aheadNanos > 0) Thread.sleep(aheadNanos / 1_000_000, (aheadNanos % 1_000_000).toInt())
                if (windowBytes > bytesPerSecond * 10) {
                    windowStart = System.nanoTime()
                    windowBytes = 0
                }
            }
            return n
        }
    }
}
