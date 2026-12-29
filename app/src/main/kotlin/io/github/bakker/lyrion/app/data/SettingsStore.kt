/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.data

import android.content.Context
import androidx.core.content.edit
import io.github.bakker.lyrion.core.car.CarTab
import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.quality.StreamQuality
import io.github.bakker.lyrion.core.rpc.VirtualLibraries
import io.github.bakker.lyrion.core.stream.NetworkProfile
import io.github.bakker.lyrion.core.ui.InterfaceSettings

/** Persists the chosen server. Passwords stay in app-private storage and never enter bug reports. */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var server: ServerConfig?
        get() {
            val host = prefs.getString(KEY_HOST, null) ?: return null
            return ServerConfig(
                host = host,
                port = prefs.getInt(KEY_PORT, 9000),
                username = prefs.getString(KEY_USER, null),
                password = prefs.getString(KEY_PASSWORD, null),
                name = prefs.getString(KEY_NAME, null),
            )
        }
        set(value) = prefs.edit {
            if (value == null) {
                remove(KEY_HOST); remove(KEY_PORT); remove(KEY_USER); remove(KEY_PASSWORD); remove(KEY_NAME)
            } else {
                putString(KEY_HOST, value.host)
                putInt(KEY_PORT, value.port)
                putString(KEY_USER, value.username)
                putString(KEY_PASSWORD, value.password)
                putString(KEY_NAME, value.name)
            }
        }

    /** Pause the chosen player while a phone call rings or is answered. Needs the Phone permission. */
    var pauseOnCall: Boolean
        get() = prefs.getBoolean(KEY_PAUSE_ON_CALL, false)
        set(value) = prefs.edit { putBoolean(KEY_PAUSE_ON_CALL, value) }

    /** Resume after the call, if the app paused it. */
    var resumeAfterCall: Boolean
        get() = prefs.getBoolean(KEY_RESUME_AFTER_CALL, true)
        set(value) = prefs.edit { putBoolean(KEY_RESUME_AFTER_CALL, value) }

    /** Follow the wallpaper's colours (Material You) instead of Lyrion's own. Android 12 and later. */
    var wallpaperColours: Boolean
        get() = prefs.getBoolean(KEY_WALLPAPER_COLOURS, false)
        set(value) = prefs.edit { putBoolean(KEY_WALLPAPER_COLOURS, value) }

    /** Interface settings: how the app looks, as lms-material's page of that name. */
    var interfaceSettings: InterfaceSettings
        get() = InterfaceSettings.decode(prefs.getString(KEY_INTERFACE, null))
        set(value) = prefs.edit { putString(KEY_INTERFACE, value.encode()) }

    /** The player last opened, so notification controls work again after a restart. */
    var lastPlayerId: String?
        get() = prefs.getString(KEY_LAST_PLAYER, null)
        set(value) = prefs.edit { putString(KEY_LAST_PLAYER, value) }

    /** "Use this phone as a player": run the SlimProto local player. */
    var localPlayerEnabled: Boolean
        get() = prefs.getBoolean(KEY_LOCAL_PLAYER, false)
        set(value) = prefs.edit { putBoolean(KEY_LOCAL_PLAYER, value) }

    /** Switch the phone's own player on in LMS when Android Auto connects, and off when it disconnects. */
    var powerOffOnCarDisconnect: Boolean
        get() = prefs.getBoolean(KEY_POWER_OFF_ON_CAR_DISCONNECT, true)
        set(value) = prefs.edit { putBoolean(KEY_POWER_OFF_ON_CAR_DISCONNECT, value) }

    /** The local player's name as set in LMS; null means the default name. */
    var localPlayerName: String?
        get() = prefs.getString(KEY_LOCAL_PLAYER_NAME, null)
        set(value) = prefs.edit { putString(KEY_LOCAL_PLAYER_NAME, value) }

    /** Random id created once; the local player's MAC-style id is derived from it. */
    val deviceId: java.util.UUID
        get() = prefs.getString(KEY_DEVICE_ID, null)?.let { java.util.UUID.fromString(it) }
            ?: java.util.UUID.randomUUID().also { id -> prefs.edit { putString(KEY_DEVICE_ID, id.toString()) } }

    /** Remote access through the built-in Tailscale: "off" (default), "auto" or "always". */
    var remoteMode: String?
        get() = prefs.getString(KEY_REMOTE_MODE, null)
        set(value) = prefs.edit { putString(KEY_REMOTE_MODE, value) }

    /** The server's address in the tailnet (100.x.y.z or machine name); null means the saved host. */
    var tailscaleServerHost: String?
        get() = prefs.getString(KEY_TS_SERVER_HOST, null)
        set(value) = prefs.edit { putString(KEY_TS_SERVER_HOST, value) }

    /** A Headscale (self-hosted control server) URL; null means Tailscale's own. */
    var tailscaleControlUrl: String?
        get() = prefs.getString(KEY_TS_CONTROL_URL, null)
        set(value) = prefs.edit { putString(KEY_TS_CONTROL_URL, value) }

    /** Hidden developer options, unlocked by tapping the version in Settings seven times. */
    var developerOptions: Boolean
        get() = prefs.getBoolean(KEY_DEVELOPER, false)
        set(value) = prefs.edit { putBoolean(KEY_DEVELOPER, value) }

    /** Developer option: the poor network to simulate. */
    var simulatedNetwork: NetworkProfile
        get() = prefs.getString(KEY_SIM_NETWORK, null)
            ?.let { name -> NetworkProfile.entries.firstOrNull { it.name == name } }
            ?: NetworkProfile.Off
        set(value) = prefs.edit { putString(KEY_SIM_NETWORK, value.name) }

    /** Developer option: break the connection now and then, as in a tunnel. */
    var simulatedDrops: Boolean
        get() = prefs.getBoolean(KEY_SIM_DROPS, false)
        set(value) = prefs.edit { putBoolean(KEY_SIM_DROPS, value) }

    /** Download music for offline over mobile data too; by default only on Wi-Fi (unmetered networks). */
    var downloadOverMobile: Boolean
        get() = prefs.getBoolean(KEY_DOWNLOAD_MOBILE, false)
        set(value) = prefs.edit { putBoolean(KEY_DOWNLOAD_MOBILE, value) }

    /**
     * Download quality: [DownloadQuality.FOLLOW_PLAYER] (the Wi-Fi streaming quality of Media
     * quality, the default), [DownloadQuality.NO_LIMIT], or a maximum MP3 bitrate in kbps.
     */
    var downloadQuality: Int
        get() = prefs.getInt(KEY_DOWNLOAD_QUALITY, io.github.bakker.lyrion.core.offline.DownloadQuality.FOLLOW_PLAYER)
        set(value) = prefs.edit { putInt(KEY_DOWNLOAD_QUALITY, value) }

    /**
     * Set once the download quality was taken over from the player's Bitrate Limiting in LMS, the
     * setting downloads followed before Media quality existed.
     */
    var downloadQualityMigrated: Boolean
        get() = prefs.getBoolean(KEY_DL_MIGRATED, false)
        set(value) = prefs.edit { putBoolean(KEY_DL_MIGRATED, value) }

    /**
     * The phone player's ReplayGain setting in LMS (0 off, 1 track, 2 album, 3 smart), kept from
     * the last connection so the phone applies it the same way when playing without the server.
     */
    var replayGainMode: Int
        get() = prefs.getInt(KEY_REPLAY_GAIN, 0)
        set(value) = prefs.edit { putInt(KEY_REPLAY_GAIN, value) }

    /** Media quality: streaming quality on Wi-Fi (unmetered networks). */
    var wifiQuality: StreamQuality
        get() = StreamQuality.fromName(prefs.getString(KEY_WIFI_QUALITY, null), StreamQuality.Lossless)
        set(value) = prefs.edit { putString(KEY_WIFI_QUALITY, value.name) }

    /** Media quality: streaming quality on mobile data (metered networks). */
    var cellularQuality: StreamQuality
        get() = StreamQuality.fromName(prefs.getString(KEY_CELLULAR_QUALITY, null), StreamQuality.Automatic)
        set(value) = prefs.edit { putString(KEY_CELLULAR_QUALITY, value.name) }

    /** Media quality: step down when streams can't keep up, and back up when they can. */
    var autoAdjustQuality: Boolean
        get() = prefs.getBoolean(KEY_AUTO_ADJUST, true)
        set(value) = prefs.edit { putBoolean(KEY_AUTO_ADJUST, value) }

    /** The Don't Stop The Music provider last used on a player, so Repeat can switch it back on. */
    fun lastDstmProvider(playerId: String): String? = prefs.getString(KEY_DSTM_PREFIX + playerId, null)

    fun setLastDstmProvider(playerId: String, provider: String) =
        prefs.edit { putString(KEY_DSTM_PREFIX + playerId, provider) }

    /** The Random Mix dialog's "All options", kept between openings as lms-material does. */
    var randomMixAllOptions: Boolean
        get() = prefs.getBoolean(KEY_RANDOM_MIX_ALL, false)
        set(value) = prefs.edit { putBoolean(KEY_RANDOM_MIX_ALL, value) }

    /** Advanced search's ticked sections (Technical, File, Stats), kept as lms-material does. */
    var advancedSearchSections: Set<String>
        get() = prefs.getStringSet(KEY_ADV_SEARCH_SECTIONS, emptySet()).orEmpty().toSet()
        set(value) = prefs.edit { putStringSet(KEY_ADV_SEARCH_SECTIONS, value) }

    /** Entries pinned to Home (core Pins JSON); null until the user first changes them. */
    var pinnedHome: String?
        get() = prefs.getString(KEY_PINNED_HOME, null)
        set(value) = prefs.edit { putString(KEY_PINNED_HOME, value) }

    /** The virtual library Browse shows (lms-material's "Change library"); "-1" = All tracks. */
    var library: String
        get() = prefs.getString(KEY_LIBRARY, null) ?: VirtualLibraries.ALL
        set(value) = prefs.edit { putString(KEY_LIBRARY, value) }

    /** Android Auto: the order of the tabs ([CarTab]). */
    var carTabs: List<CarTab>
        get() = CarTab.parse(prefs.getString(KEY_CAR_TABS, null))
        set(value) = prefs.edit { putString(KEY_CAR_TABS, CarTab.serialize(value)) }

    /** Android Auto: choosing an album plays it at once instead of opening its tracks. */
    var carAlbumPlays: Boolean
        get() = prefs.getBoolean(KEY_CAR_ALBUM_PLAYS, false)
        set(value) = prefs.edit { putBoolean(KEY_CAR_ALBUM_PLAYS, value) }

    /** Android Auto: list the albums that were never played. */
    var carUnplayed: Boolean
        get() = prefs.getBoolean(KEY_CAR_UNPLAYED, true)
        set(value) = prefs.edit { putBoolean(KEY_CAR_UNPLAYED, value) }

    /** Android Auto: list the albums of the Rediscover Releases plugin. */
    var carRediscover: Boolean
        get() = prefs.getBoolean(KEY_CAR_REDISCOVER, false)
        set(value) = prefs.edit { putBoolean(KEY_CAR_REDISCOVER, value) }

    /** A rating button on Now Playing in the car. */
    var carRating: Boolean
        get() = prefs.getBoolean(KEY_CAR_RATING, false)
        set(value) = prefs.edit { putBoolean(KEY_CAR_RATING, value) }

    /** Android Auto: ignore the "play" some cars send by themselves just after connecting. */
    var carIgnoreConnectPlay: Boolean
        get() = prefs.getBoolean(KEY_CAR_IGNORE_PLAY, false)
        set(value) = prefs.edit { putBoolean(KEY_CAR_IGNORE_PLAY, value) }

    private companion object {
        const val KEY_INTERFACE = "interface_settings"
        const val KEY_CAR_TABS = "car_tabs"
        const val KEY_CAR_ALBUM_PLAYS = "car_album_plays"
        const val KEY_CAR_UNPLAYED = "car_unplayed"
        const val KEY_CAR_REDISCOVER = "car_rediscover"
        const val KEY_CAR_RATING = "car_rating"
        const val KEY_CAR_IGNORE_PLAY = "car_ignore_connect_play"
        const val KEY_LIBRARY = "virtual_library"
        const val KEY_PINNED_HOME = "pinned_home"
        const val KEY_ADV_SEARCH_SECTIONS = "advanced_search_sections"
        const val KEY_RANDOM_MIX_ALL = "random_mix_all_options"
        const val KEY_HOST = "server_host"
        const val KEY_WIFI_QUALITY = "wifi_quality"
        const val KEY_REPLAY_GAIN = "replay_gain_mode"
        const val KEY_DL_MIGRATED = "download_quality_migrated"
        const val KEY_CELLULAR_QUALITY = "cellular_quality"
        const val KEY_AUTO_ADJUST = "auto_adjust_quality"
        const val KEY_DEVELOPER = "developer_options"
        const val KEY_SIM_NETWORK = "simulated_network"
        const val KEY_SIM_DROPS = "simulated_drops"
        const val KEY_PORT = "server_port"
        const val KEY_USER = "server_user"
        const val KEY_PASSWORD = "server_password"
        const val KEY_NAME = "server_name"
        const val KEY_PAUSE_ON_CALL = "pause_on_call"
        const val KEY_RESUME_AFTER_CALL = "resume_after_call"
        const val KEY_WALLPAPER_COLOURS = "wallpaper_colours"
        const val KEY_LAST_PLAYER = "last_player"
        const val KEY_LOCAL_PLAYER = "local_player"
        const val KEY_LOCAL_PLAYER_NAME = "local_player_name"
        const val KEY_POWER_OFF_ON_CAR_DISCONNECT = "power_off_on_car_disconnect"
        const val KEY_DEVICE_ID = "device_id"
        const val KEY_DSTM_PREFIX = "dstm_provider_"
        const val KEY_REMOTE_MODE = "remote_mode"
        const val KEY_TS_SERVER_HOST = "tailscale_server_host"
        const val KEY_TS_CONTROL_URL = "tailscale_control_url"
        const val KEY_DOWNLOAD_MOBILE = "download_over_mobile"
        const val KEY_DOWNLOAD_QUALITY = "download_quality"
    }
}
