/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.quality

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import io.github.bakker.lyrion.app.AppLog
import io.github.bakker.lyrion.app.data.SettingsStore
import io.github.bakker.lyrion.core.offline.DownloadQuality
import io.github.bakker.lyrion.core.quality.QualityPolicy
import io.github.bakker.lyrion.core.quality.StreamQuality
import io.github.bakker.lyrion.core.quality.ThroughputMeter
import io.github.bakker.lyrion.core.stream.NetworkProfile
import io.github.bakker.lyrion.core.stream.NetworkSimulator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The kind of network the phone streams over, as the Media quality page splits them. */
enum class StreamNetwork(val title: String) { WiFi("Wi-Fi"), Cellular("cellular") }

/** What Media quality is doing now: the setting for this network and the level in use. */
data class MediaQualityStatus(
    val network: StreamNetwork,
    val choice: StreamQuality,
    val active: StreamQuality,
    val measuredKbps: Int?,
    val simulated: Boolean,
)

/**
 * Decides the phone player's streaming quality: the Wi-Fi or Cellular setting for the network in
 * use, stepped down by Automatic and Auto-adjust when streams download too slowly. Metered
 * networks count as cellular (a hotspot from another phone included), unmetered ones as Wi-Fi.
 * The local player sends [status]'s level to LMS as the player's Bitrate Limiting.
 */
class MediaQualityController(
    context: Context,
    private val settings: SettingsStore,
    private val simulator: NetworkSimulator,
) {
    private val meter = ThroughputMeter()
    private var metered = false
    private var active: StreamQuality? = null

    private val _status = MutableStateFlow(compute())
    val status: StateFlow<MediaQualityStatus> = _status.asStateFlow()

    init {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        metered = cm.activeNetwork?.let(cm::getNetworkCapabilities)?.let(::isMetered) ?: false
        cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                val now = isMetered(caps)
                synchronized(this@MediaQualityController) {
                    if (now == metered) return
                    metered = now
                }
                networkChanged("now on ${if (now) "a metered (cellular) network" else "Wi-Fi"}")
            }
        })
        update()
    }

    private fun isMetered(caps: NetworkCapabilities) =
        !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) &&
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_TEMPORARILY_NOT_METERED)

    /** A stored stream received [bytes] in [nanos]. */
    fun addSpeedSample(bytes: Long, nanos: Long) {
        meter.add(bytes, nanos)
        update()
    }

    /** Settings or the network simulation changed. */
    fun settingsChanged() = networkChanged("settings changed")

    private fun networkChanged(why: String) {
        synchronized(this) {
            // Speeds measured on the old network say nothing about the new one.
            meter.reset()
            active = null
        }
        AppLog.i(TAG, "Media quality: $why")
        update()
    }

    /** The Wi-Fi setting as a download limit, for "Same as Wi-Fi streaming". */
    fun downloadLimitFollowingWifi(): Int = when (val q = settings.wifiQuality) {
        StreamQuality.Automatic -> StreamQuality.VeryHigh.kbps
        StreamQuality.Lossless -> DownloadQuality.NO_LIMIT
        else -> q.kbps
    }

    @Synchronized
    private fun compute(): MediaQualityStatus {
        // A simulated poor network is a mobile network, so Cellular quality can be tried at home.
        val simulated = simulator.profile != NetworkProfile.Off
        val network = if (metered || simulated) StreamNetwork.Cellular else StreamNetwork.WiFi
        val choice = if (network == StreamNetwork.WiFi) settings.wifiQuality else settings.cellularQuality
        val level = QualityPolicy.choose(choice, settings.autoAdjustQuality, meter.kbps, active)
        active = level
        return MediaQualityStatus(network, choice, level, meter.kbps, simulated)
    }

    private fun update() {
        val before = _status.value
        val now = compute()
        _status.value = now
        if (now.active != before.active || now.network != before.network) {
            AppLog.i(
                TAG,
                "Media quality on ${now.network.title}: ${now.choice.title} -> ${now.active.title}" +
                    (now.measuredKbps?.let { " (measured $it kbit/s)" } ?: ""),
            )
        }
    }

    private companion object {
        const val TAG = "MediaQuality"
    }
}
