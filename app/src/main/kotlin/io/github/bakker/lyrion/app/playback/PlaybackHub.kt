/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.playback

import io.github.bakker.lyrion.core.model.ServerConfig
import kotlinx.coroutines.flow.MutableStateFlow

/** The LMS player that the notification, lock screen and call handling act on. */
data class PlaybackTarget(val config: ServerConfig, val playerId: String)

/** App-wide link between the UI and [PlaybackService]. */
class PlaybackHub {
    /** Set when the user opens a player; null when no player is chosen or the server changes. */
    val target = MutableStateFlow<PlaybackTarget?>(null)

    /** True while the app's screen is visible, so the service can poll less in the background. */
    val appVisible = MutableStateFlow(false)

    /**
     * True while the offline player (downloaded music, no server) is the chosen player: the media
     * session, notification and Android Auto then follow it instead of an LMS player.
     */
    val offline = MutableStateFlow(false)

    /** True while the phone is connected to a car, and since when (elapsedRealtime). */
    val carConnected = MutableStateFlow(false)
    @Volatile
    var carConnectedAt: Long? = null

    /** Raised when the chosen virtual library changed, in the app or in Android Auto. */
    val libraryChanges = MutableStateFlow(0)

    /** Raised when an Android Auto setting changed what its library shows. */
    val carSettingsChanges = MutableStateFlow(0)
}
