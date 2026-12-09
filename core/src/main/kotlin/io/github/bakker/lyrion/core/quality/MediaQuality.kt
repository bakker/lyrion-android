/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.quality

import kotlin.math.roundToInt

/**
 * Streaming quality levels of the Media quality page, as Spotify names them. Each maps to a value
 * of LMS's own Bitrate Limiting (playerpref maxBitrate): LMS transcodes to MP3 at that bitrate with
 * LAME, the only lossy encoder a stock server has. [kbps] 0 is "no limit": the original file.
 */
enum class StreamQuality(val kbps: Int, val title: String) {
    Automatic(-1, "Automatic"),
    Low(64, "Low"),
    Normal(128, "Normal"),
    High(192, "High"),
    VeryHigh(320, "Very high"),
    Lossless(0, "Lossless");

    /** Data used per hour of music, for the page. */
    val dataPerHour: String
        get() = when (this) {
            Automatic -> "Adjusts quality (excluding lossless) to suit your connection."
            Lossless -> "Up to ${"%.1f".format(LOSSLESS_KBPS * GB_PER_HOUR_PER_KBPS)} GB/hr · the original file, untouched"
            else -> "$kbps kbps · ${"%.2f".format(kbps * GB_PER_HOUR_PER_KBPS)} GB/hr"
        }

    /** What a stream of this level needs on average, for deciding whether the network keeps up. */
    val neededKbps: Int get() = if (this == Lossless) LOSSLESS_KBPS else kbps

    companion object {
        /** Lossy levels, low to high. */
        val LOSSY = listOf(Low, Normal, High, VeryHigh)

        /** A lossless stream's need: CD FLAC averages ~900 kbit/s, hi-res far more. */
        const val LOSSLESS_KBPS = 1_000

        private const val GB_PER_HOUR_PER_KBPS = 3600.0 / 8 / 1_000_000

        fun fromName(name: String?, default: StreamQuality): StreamQuality =
            entries.firstOrNull { it.name == name } ?: default
    }
}

/**
 * Picks the Bitrate Limiting to give LMS from the user's choice and how fast streams have recently
 * downloaded. Downloads run ahead of playback, so a level is safe once the network delivers it
 * about twice as fast as it plays. To avoid switching back and forth, a level is left only below
 * [DOWN] times its need and entered only above [UP] times its need.
 */
object QualityPolicy {
    const val DOWN = 1.5
    const val UP = 2.5

    /** Level for Automatic before anything was measured on this network. */
    val AUTOMATIC_START = StreamQuality.High

    /**
     * [choice] is the setting, [autoAdjust] the Auto-adjust switch, [throughputKbps] the measured
     * rate (null while unknown), [current] the level in use now. Returns the level to use; never
     * [StreamQuality.Automatic].
     */
    fun choose(
        choice: StreamQuality,
        autoAdjust: Boolean,
        throughputKbps: Int?,
        current: StreamQuality?,
    ): StreamQuality {
        if (choice != StreamQuality.Automatic && !autoAdjust) return choice
        val ceiling = if (choice == StreamQuality.Automatic) StreamQuality.VeryHigh else choice
        // Highest first; Automatic never picks lossless.
        val ladder = (StreamQuality.LOSSY + StreamQuality.Lossless)
            .filter { it.neededKbps <= ceiling.neededKbps || it == ceiling }
            .filter { choice != StreamQuality.Automatic || it != StreamQuality.Lossless }
            .sortedBy { it.neededKbps }
        if (throughputKbps == null) {
            val start = current?.takeIf { it in ladder }
                ?: if (choice == StreamQuality.Automatic) AUTOMATIC_START else ceiling
            return start
        }
        val now = current?.takeIf { it in ladder } ?: ladder.last()
        // Step down to the highest level the network still keeps up with.
        if (throughputKbps < now.neededKbps * DOWN) {
            return ladder.lastOrNull { throughputKbps >= it.neededKbps * DOWN } ?: ladder.first()
        }
        // Step up one level at a time, and only with a clear margin.
        val above = ladder.getOrNull(ladder.indexOf(now) + 1)
        return if (above != null && throughputKbps >= above.neededKbps * UP) above else now
    }
}

/**
 * Average download speed of recent streams, in kbit/s. Only time spent receiving counts, so a
 * stream that finished and waits for the next one doesn't drag it down. Recent samples weigh most.
 */
class ThroughputMeter(private val weight: Double = 0.4) {
    private var average: Double? = null

    @get:Synchronized
    val kbps: Int? get() = average?.roundToInt()

    /** [bytes] arrived in [nanos] of receiving. Samples shorter than half a second are noise. */
    @Synchronized
    fun add(bytes: Long, nanos: Long) {
        if (nanos < 500_000_000L || bytes <= 0) return
        val sample = bytes * 8.0 / 1000 / (nanos / 1e9)
        average = average?.let { it + weight * (sample - it) } ?: sample
    }

    @Synchronized
    fun reset() {
        average = null
    }
}
