/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.comet

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow

/**
 * Prefers live updates and falls back to polling while they don't work.
 *
 * Collects [live]; whenever it fails (or ends), reports the error through [onLiveDown], then polls
 * every [pollMillis] until the next live attempt. Attempts back off from [minBackoffMillis] up to
 * [maxBackoffMillis] and reset once live updates flow again. [poll] returns null when it failed.
 * [now] is injectable for tests.
 */
fun <T> liveOrPoll(
    live: () -> Flow<T>,
    poll: suspend () -> T?,
    pollMillis: Long = 1_000,
    minBackoffMillis: Long = 2_000,
    maxBackoffMillis: Long = 60_000,
    onLiveDown: (Throwable?) -> Unit = {},
    onLiveUp: () -> Unit = {},
): Flow<T> = channelFlow {
    var backoff = minBackoffMillis
    while (true) {
        var announced = false
        try {
            live().collect { value ->
                if (!announced) {
                    announced = true
                    backoff = minBackoffMillis
                    onLiveUp()
                }
                send(value)
            }
            onLiveDown(null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onLiveDown(e)
        }
        // Poll until it's time to try live updates again.
        var waited = 0L
        while (waited < backoff) {
            poll()?.let { send(it) }
            delay(pollMillis)
            waited += pollMillis
        }
        backoff = (backoff * 2).coerceAtMost(maxBackoffMillis)
    }
}
