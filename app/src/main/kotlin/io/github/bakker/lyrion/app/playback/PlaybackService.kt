/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import io.github.bakker.lyrion.app.AppLog
import io.github.bakker.lyrion.app.LyrionApp
import io.github.bakker.lyrion.app.ui.MainActivity
import io.github.bakker.lyrion.core.comet.CometClient
import io.github.bakker.lyrion.core.comet.liveOrPoll
import io.github.bakker.lyrion.core.model.PlayerStatus
import io.github.bakker.lyrion.core.rpc.LmsClient
import io.github.bakker.lyrion.core.rpc.pause
import io.github.bakker.lyrion.core.rpc.playerStatus
import io.github.bakker.lyrion.core.rpc.playerStatusUpdates
import io.github.bakker.lyrion.core.rpc.resume
import io.github.bakker.lyrion.core.slimproto.SlimProtoCodec
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Keeps a media session for the chosen LMS player, kept current by LMS live (Comet) updates: notification and lock-screen controls,
 * headset and Bluetooth buttons, volume keys, and pausing during phone calls.
 *
 * The app binds to it while visible. When the LMS player is playing, Media3 keeps it running in
 * the foreground with the media notification; once playback stays paused in the background for
 * [IDLE_STOP_MS], it stops itself.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var app: LyrionApp
    private lateinit var player: LmsRemotePlayer
    private lateinit var session: MediaSession
    private val httpFactory = DefaultHttpDataSource.Factory()

    private var target: PlaybackTarget? = null
    private var client: LmsClient? = null
    private var comet: CometClient? = null
    private var status: PlayerStatus? = null
    private var failing = false
    private var idleSince: Long? = null

    private var callMonitor: CallMonitor? = null
    private var pausedForCall = false

    override fun onCreate() {
        super.onCreate()
        app = application as LyrionApp
        player = LmsRemotePlayer(scope, ::fetchStatus)
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player)
            .setSessionActivity(openApp)
            // Artwork comes from LMS, which may need the server's login.
            .setBitmapLoader(DataSourceBitmapLoader.Builder(this).setDataSourceFactory(httpFactory).build())
            .build()
        addSession(session)
        callMonitor = CallMonitor(this, ::onInCallChanged)

        scope.launch {
            app.playback.target.collectLatest { t ->
                onTarget(t)
                if (t != null) followLive(t)
            }
        }
        scope.launch { housekeeping() }
        AppLog.i(TAG, "Playback service started")
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = session

    /**
     * Swiping the app away must never pause the music on an LMS player, which Media3 would do by
     * default when the session isn't playing. Just stop the service unless something is playing.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.isLmsPlaying) stopSelf()
    }

    override fun onDestroy() {
        AppLog.i(TAG, "Playback service stopped")
        scope.cancel()
        callMonitor?.stop()
        session.release()
        super.onDestroy()
    }

    private fun onTarget(newTarget: PlaybackTarget?) {
        if (newTarget == target) return
        target = newTarget
        status = null
        client = newTarget?.let { LmsClient(it.config) }
        comet = newTarget?.let { CometClient(it.config) }
        val user = newTarget?.config?.username
        httpFactory.setDefaultRequestProperties(
            if (user.isNullOrEmpty()) emptyMap()
            else mapOf("Authorization" to okhttp3.Credentials.basic(user, newTarget.config.password.orEmpty())),
        )
        player.isPhonePlayer = newTarget != null &&
            newTarget.playerId.equals(SlimProtoCodec.playerId(app.settings.deviceId), ignoreCase = true)
        player.update(client, newTarget?.playerId, null)
    }

    /** Live updates for the target player; polls every few seconds while they are unavailable. */
    private suspend fun followLive(t: PlaybackTarget) {
        val cometClient = comet ?: return
        liveOrPoll(
            live = { cometClient.playerStatusUpdates(t.playerId) },
            poll = { fetchStatus(); null },
            pollMillis = 3_000,
            onLiveDown = { e -> AppLog.w(TAG, "Live updates unavailable, polling: ${e?.message ?: "stream ended"}") },
            onLiveUp = { AppLog.i(TAG, "Live updates on") },
        ).collect { fresh ->
            if (target != t) return@collect
            status = fresh
            failing = false
            player.update(client, t.playerId, fresh)
        }
    }

    private suspend fun housekeeping() {
        while (true) {
            updateCallMonitor()
            if (stopIfIdle()) return
            delay(5_000)
        }
    }

    private suspend fun fetchStatus() {
        val t = target
        val lms = client
        if (t == null || lms == null) {
            player.update(null, null, null)
            return
        }
        try {
            val fresh = lms.playerStatus(t.playerId)
            if (target != t) return // the player changed while this request ran
            status = fresh
            if (failing) AppLog.i(TAG, "Status updates work again")
            failing = false
        } catch (e: IOException) {
            if (!failing) AppLog.w(TAG, "Status update failed: ${e.message}")
            failing = true
        }
        player.update(lms, t.playerId, status)
    }

    /** Stops the service after a while with the app in the background and nothing playing. */
    private fun stopIfIdle(): Boolean {
        if (app.playback.appVisible.value || player.isLmsPlaying) {
            idleSince = null
            return false
        }
        val now = SystemClock.elapsedRealtime()
        val since = idleSince ?: now.also { idleSince = it }
        if (now - since < IDLE_STOP_MS) return false
        AppLog.i(TAG, "Nothing playing for a while; stopping")
        stopSelf()
        return true
    }

    // --- Phone calls -------------------------------------------------------------------------

    private fun updateCallMonitor() {
        val monitor = callMonitor ?: return
        val wanted = app.settings.pauseOnCall && CallMonitor.hasPermission(this)
        if (wanted && !monitor.isRunning) monitor.start()
        if (!wanted && monitor.isRunning) monitor.stop()
    }

    private fun onInCallChanged(inCall: Boolean) {
        val lms = client ?: return
        val id = target?.playerId ?: return
        if (inCall && !pausedForCall && player.isLmsPlaying) {
            pausedForCall = true
            AppLog.i(TAG, "Call started; pausing")
            scope.launch { runCatching { lms.pause(id) }; fetchStatus() }
        } else if (!inCall && pausedForCall) {
            pausedForCall = false
            if (app.settings.resumeAfterCall) {
                AppLog.i(TAG, "Call ended; resuming")
                scope.launch { runCatching { lms.resume(id) }; fetchStatus() }
            }
        }
    }

    private companion object {
        const val TAG = "Playback"
        const val IDLE_STOP_MS = 10 * 60 * 1000L
    }
}
