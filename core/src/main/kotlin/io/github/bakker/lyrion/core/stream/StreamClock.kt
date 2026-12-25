/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.stream

import kotlin.time.Duration
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Duration.Companion.seconds

/**
 * How far playback is in the playing stream, from the audio output's own frame counter.
 *
 * The counter alone is not enough: gapless playback keeps one audio output for successive tracks,
 * so it counts on across them, and its last reading gets old while playback is held up (a phone
 * call, a pause). LMS resumes a paused track at the position reported here; a position past the
 * end of the track makes it go to the next one.
 *
 * Not thread-safe; use from one thread.
 */
class StreamClock {
    /** The output [startFrames] applies to; on any other output, the stream started at frame 0. */
    private var startOutput: Any? = null
    private var startFrames = 0.0
    private var newStream = false
    private var playing = false
    private var playingSinceNanos = Long.MIN_VALUE

    /** Playback went on to the next stream without stopping, possibly on the same output. */
    fun onNextStream() {
        newStream = true
    }

    /** Playback was stopped; the next stream gets an output of its own. */
    fun onStopped() {
        newStream = false
        startOutput = null
    }

    /** Whether sound is actually coming out: false while paused, buffering or held up by a call. */
    fun onPlayingChanged(isPlaying: Boolean, nowNanos: Long) {
        if (isPlaying && !playing) playingSinceNanos = nowNanos
        playing = isPlaying
    }

    /**
     * The position in the playing stream. [output] had played [frames] frames at [frameNanos].
     * [playerPosition] is the media player's own estimate, used to find where on the output a
     * stream that followed another one started. [skippedFrames] of the stream were left out.
     */
    fun position(
        output: Any,
        frames: Long,
        frameNanos: Long,
        sampleRate: Int,
        skippedFrames: Long,
        playerPosition: Duration,
        nowNanos: Long,
    ): Duration {
        // A reading from before playback (re)started says nothing about the time in between.
        val age = if (playing) (nowNanos - maxOf(frameNanos, playingSinceNanos)).coerceAtLeast(0).nanoseconds else Duration.ZERO
        if (newStream) {
            newStream = false
            startOutput = output
            startFrames = frames - (playerPosition - age) / 1.seconds * sampleRate
        }
        val start = if (output === startOutput) startFrames else 0.0
        return (((frames - start + skippedFrames) / sampleRate).seconds + age).coerceAtLeast(Duration.ZERO)
    }
}
