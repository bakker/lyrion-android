/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.model

/** Where and how to reach one LMS server. */
data class ServerConfig(
    val host: String,
    val port: Int = 9000,
    val username: String? = null,
    val password: String? = null,
    val name: String? = null,
) {
    val baseUrl: String get() = "http://$host:$port/"
}

/** One player as reported by the server's serverstatus command. */
data class Player(
    val id: String,
    val name: String,
    val model: String?,
    val modelName: String?,
    val isConnected: Boolean,
    val isPoweredOn: Boolean,
    val isPlaying: Boolean,
    val canPowerOff: Boolean,
    val firmware: String?,
)

data class ServerStatus(
    val version: String,
    val players: List<Player>,
    val totalAlbums: Int?,
    val totalArtists: Int?,
    val totalSongs: Int?,
    /** When the library was last scanned (seconds since 1970); stored lists older than that are stale. */
    val lastScan: Long? = null,
)
