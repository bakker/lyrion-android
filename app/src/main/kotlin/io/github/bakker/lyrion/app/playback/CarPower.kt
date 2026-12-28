/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.playback

import android.os.SystemClock
import io.github.bakker.lyrion.app.AppLog
import io.github.bakker.lyrion.app.LyrionApp
import io.github.bakker.lyrion.app.localplayer.LocalPlaybackService
import io.github.bakker.lyrion.core.rpc.LmsClient
import io.github.bakker.lyrion.core.rpc.setPower
import io.github.bakker.lyrion.core.slimproto.SlimProtoCodec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException
import kotlin.time.Duration.Companion.seconds

/**
 * Switches the phone's own player on in LMS when Android Auto connects and off when it
 * disconnects (setting "Switch on and off with Android Auto").
 *
 * Switching on follows the player's own "On power on" setting in LMS (default: resume if it was
 * playing when it was switched off), so the music picks up where it stopped when you left the
 * car. Switching off a player synced with others only takes it out of the group's playback; the
 * others go on, unless they are set to "Power off/on with group" (Synchronize Power).
 */
class CarPower(private val app: LyrionApp, private val scope: CoroutineScope) {
    private val monitor = CarConnectionMonitor(app, scope, ::onCarConnectionChanged)
    private var job: Job? = null

    fun start() = monitor.start()

    private fun onCarConnectionChanged(connected: Boolean) {
        app.playback.carConnectedAt = if (connected) SystemClock.elapsedRealtime() else null
        app.playback.carConnected.value = connected
        val settings = app.settings
        if (!settings.localPlayerEnabled || !settings.powerOffOnCarDisconnect) return
        job?.cancel()
        if (connected) {
            // Android Auto may have started the app without the local player running.
            try {
                LocalPlaybackService.startIfEnabled(app)
            } catch (e: RuntimeException) {
                // ForegroundServiceStartNotAllowedException (an IllegalStateException) and the like.
                AppLog.w(TAG, "Could not start the local player from the background: ${e.message}")
            }
        }
        job = scope.launch { setPower(connected) }
    }

    /**
     * Retries for a while: on connecting, the phone's player first has to reach LMS; on leaving
     * the car, the phone often moves from mobile data to Wi-Fi at the same moment.
     */
    private suspend fun setPower(on: Boolean) {
        val id = SlimProtoCodec.playerId(app.settings.deviceId)
        repeat(ATTEMPTS) { attempt ->
            val server = app.settings.server ?: return
            try {
                val lms = LmsClient(app.remote.endpoint(server))
                // LMS only knows the player once its SlimProto connection is up.
                val player = lms.serverStatus().players.firstOrNull { it.id.equals(id, ignoreCase = true) }
                if (player != null && player.isConnected) {
                    if (player.isPoweredOn != on) lms.setPower(player.id, on)
                    AppLog.i(TAG, "Android Auto ${if (on) "connected: switched the phone's player on" else "disconnected: switched the phone's player off"}")
                    return
                }
            } catch (e: IOException) {
                AppLog.w(TAG, "Could not switch the phone's player ${if (on) "on" else "off"} (try ${attempt + 1}): ${e.message}")
            }
            delay(5.seconds)
        }
        AppLog.w(TAG, "Gave up switching the phone's player ${if (on) "on" else "off"}")
    }

    private companion object {
        const val TAG = "CarPower"
        const val ATTEMPTS = 12
    }
}
