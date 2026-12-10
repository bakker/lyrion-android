/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app

import io.github.bakker.lyrion.app.offline.HandoverController
import io.github.bakker.lyrion.app.offline.OfflinePlayer
import io.github.bakker.lyrion.app.offline.OfflineStore
import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import android.util.Log
import io.github.bakker.lyrion.app.data.SettingsStore
import io.github.bakker.lyrion.app.quality.MediaQualityController
import io.github.bakker.lyrion.app.playback.CarPower
import io.github.bakker.lyrion.app.playback.PlaybackHub
import io.github.bakker.lyrion.app.remote.RemoteAccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import io.github.bakker.lyrion.core.diagnostics.CrashStore
import io.github.bakker.lyrion.core.diagnostics.LogBuffer
import io.github.bakker.lyrion.core.stream.NetworkProfile
import io.github.bakker.lyrion.core.stream.NetworkSimulator

/** App-wide log: lines go to logcat and to an in-memory buffer that feeds bug reports. */
object AppLog {
    val buffer = LogBuffer()

    fun i(tag: String, msg: String) {
        Log.i(tag, msg)
        buffer.i(tag, msg)
    }

    fun w(tag: String, msg: String, e: Throwable? = null) {
        Log.w(tag, msg, e)
        buffer.w(tag, msg, e)
    }

    fun e(tag: String, msg: String, e: Throwable? = null) {
        Log.e(tag, msg, e)
        buffer.e(tag, msg, e)
    }
}

class LyrionApp : Application(), SingletonImageLoader.Factory {
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        CoverCache.imageLoader(this) { if (::settings.isInitialized) settings.server else null }

    /** Applies the saved simulation; it only runs while developer options are on. */
    fun applyNetworkSimulation() {
        val on = settings.developerOptions
        networkSimulator.profile = if (on) settings.simulatedNetwork else NetworkProfile.Off
        networkSimulator.dropPeriodically(if (on && settings.simulatedDrops) 120 else null)
        if (::mediaQuality.isInitialized) mediaQuality.settingsChanged()
    }

    /** Streaming quality for the network in use; the phone's player gives it to LMS. */
    lateinit var mediaQuality: MediaQualityController
        private set

    lateinit var settings: SettingsStore
        private set
    lateinit var crashStore: CrashStore
        private set
    val playback = PlaybackHub()

    /** Developer option: pretend the network is bad, to test playback on a good one. */
    val networkSimulator = NetworkSimulator()

    /** Direct or through the built-in Tailscale: the address every connection to the server uses. */
    lateinit var remote: RemoteAccess
        private set

    /** Music taken offline, and the player that plays it without the server. */
    lateinit var offline: OfflineStore
        private set
    lateinit var offlinePlayer: OfflinePlayer
        private set

    /** The phone player handing its queue to the offline player when coverage drops, and back. */
    val handover = HandoverController()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        settings = SettingsStore(this)
        applyNetworkSimulation()
        mediaQuality = MediaQualityController(this, settings, networkSimulator)
        crashStore = CrashStore(filesDir.resolve("crash")).also { it.install(AppLog.buffer) }
        AppLog.i("App", "Started ${BuildConfig.VERSION_NAME} (${BuildConfig.BUILD_TYPE})")
        remote = RemoteAccess(this, settings)
        offline = OfflineStore(this, settings)
        offlinePlayer = OfflinePlayer(this, offline, settings, handover)
        // Downloads that were waiting when the app last stopped carry on.
        if (offline.catalog.value.pending.isNotEmpty()) offline.schedule()
        appScope.launch { offline.catalog.collect { offlinePlayer.dropMissing() } }
        // Notification, lock screen and Auto follow the offline player while it stands in for the
        // phone player, and go back with it, even with the app closed.
        appScope.launch { handover.active.collect { if (it != null) playback.offline.value = true } }
        appScope.launch { handover.returned.collect { playback.offline.value = false } }
        // Android Auto connects or disconnects: switch the phone's own player on or off.
        CarPower(this, appScope).start()
        // When the route changes (home Wi-Fi to mobile data in Auto), notification and car
        // controls follow, even with the app closed.
        appScope.launch {
            remote.generation.drop(1).collect {
                val target = playback.target.value ?: return@collect
                val saved = settings.server ?: return@collect
                val endpoint = runCatching { remote.endpoint(saved) }
                    .onFailure { AppLog.w("App", "Cannot reach the server: ${it.message}") }
                    .getOrNull() ?: return@collect
                if (endpoint != target.config) playback.target.value = target.copy(config = endpoint)
            }
        }
    }
}
