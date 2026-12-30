/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.rpc

import io.github.bakker.lyrion.core.model.PlayMode
import io.github.bakker.lyrion.core.model.PlayerStatus
import io.github.bakker.lyrion.core.model.RepeatMode
import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.model.ShuffleMode
import io.github.bakker.lyrion.core.model.Track
import kotlin.math.abs
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Status tags: a artist, A contributors by role (albumartist), l album, c coverid, d duration,
 * K artwork_url, N remote title, x remote flag, y year, t track number, i disc, q disc count,
 * s artist id, e album id, R rating.
 */
internal const val STATUS_TAGS = "tags:aAlcdKNxytiqseR" + TrackText.TAGS

suspend fun LmsClient.playerStatus(playerId: String): PlayerStatus =
    PlayerControl.parseStatus(playerId, request(playerId, "status", "-", 1, STATUS_TAGS))

/**
 * Plays on, from where the player was: also when it was paused and then switched off, as on
 * leaving the car. LMS calls a player that is off "stopped" and answers "play" by starting the
 * track again, although it still knows the position. So switch it on first (its "On power on"
 * setting applies); "pause 0" then resumes when paused, starts when stopped, and does nothing
 * when it already plays.
 */
suspend fun LmsClient.play(playerId: String) {
    setPower(playerId, true)
    resume(playerId)
}

suspend fun LmsClient.pause(playerId: String) { request(playerId, "pause", 1) }
suspend fun LmsClient.resume(playerId: String) { request(playerId, "pause", 0) }
suspend fun LmsClient.stop(playerId: String) { request(playerId, "stop") }
suspend fun LmsClient.next(playerId: String) { request(playerId, "playlist", "index", "+1") }
suspend fun LmsClient.previous(playerId: String) { request(playerId, "playlist", "index", "-1") }
suspend fun LmsClient.seek(playerId: String, seconds: Double) { request(playerId, "time", PlayerControl.formatSeconds(seconds)) }
suspend fun LmsClient.setVolume(playerId: String, volume: Int) { request(playerId, "mixer", "volume", volume.coerceIn(0, 100)) }
suspend fun LmsClient.setMuted(playerId: String, muted: Boolean) { request(playerId, "mixer", "muting", if (muted) 1 else 0) }
/** The volume of [playerId], 0 to 100, negative when muted (as LMS reports it). */
suspend fun LmsClient.rawVolume(playerId: String): Int =
    (request(playerId, "mixer", "volume", "?")["_volume"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.toInt() ?: 0

suspend fun LmsClient.setPower(playerId: String, on: Boolean) { request(playerId, "power", if (on) 1 else 0) }

suspend fun LmsClient.setShuffle(playerId: String, mode: ShuffleMode) {
    request(playerId, "playlist", "shuffle", mode.code)
}

suspend fun LmsClient.setRepeat(playerId: String, mode: RepeatMode) {
    request(playerId, "playlist", "repeat", mode.code)
}

/** Don't Stop The Music providers and the selected one ("0" = off); null when the plugin is off. */
suspend fun LmsClient.dontStopTheMusic(playerId: String): Pair<List<SettingChoice>, String>? = try {
    PlayerSettingsParser.parseDstm(request(playerId, "dontstopthemusicsetting")).takeIf { it.first.size > 1 }
} catch (e: java.io.IOException) {
    null
}

suspend fun LmsClient.setDontStopTheMusic(playerId: String, provider: String) {
    request(playerId, "playerpref", PlayerSettingsKeys.DSTM_PROVIDER, provider)
}

/** Toggles between playing and paused; starts playback when stopped. */
suspend fun LmsClient.playPause(playerId: String, current: PlayMode) = when (current) {
    PlayMode.Play -> pause(playerId)
    PlayMode.Pause -> resume(playerId)
    PlayMode.Stop -> play(playerId)
}

/**
 * Library track ids of the playing track and the one after it, in play order (shuffle included);
 * null for a track that is not a library file (radio, streaming services).
 */
suspend fun LmsClient.playingAndNextTrackIds(playerId: String): List<String?> =
    PlayerControl.parseTrackIds(request(playerId, "status", "-", 2, "tags:x"))

object PlayerControl {
    fun parseTrackIds(r: JsonObject): List<String?> =
        (r["playlist_loop"] as? JsonArray).orEmpty().map { item ->
            val t = item as? JsonObject
            t?.takeIf { it.str("remote") != "1" }?.str("id")?.takeIf { it.isNotEmpty() && !it.startsWith("-") }
        }

    fun parseStatus(playerId: String, r: JsonObject): PlayerStatus {
        val rawVolume = r.num("mixer volume")?.toInt() ?: 0
        val track = (r["playlist_loop"] as? JsonArray)?.firstOrNull() as? JsonObject
        return PlayerStatus(
            playerId = playerId,
            playerName = r.str("player_name"),
            mode = when (r.str("mode")) {
                "play" -> PlayMode.Play
                "pause" -> PlayMode.Pause
                else -> PlayMode.Stop
            },
            isPoweredOn = r.str("power") == "1",
            isConnected = r.str("player_connected")?.let { it == "1" } ?: true,
            position = r.num("time") ?: 0.0,
            duration = r.num("duration")?.takeIf { it > 0 },
            volume = abs(rawVolume),
            isMuted = rawVolume < 0,
            queueIndex = r.num("playlist_cur_index")?.toInt(),
            queueLength = r.num("playlist_tracks")?.toInt() ?: 0,
            currentTrack = track?.let(::parseTrack),
            volumeFixed = r.str("digital_volume_control") == "0",
            shuffle = r.num("playlist shuffle")?.toInt()
                .let { code -> ShuffleMode.entries.firstOrNull { it.code == code } } ?: ShuffleMode.Off,
            repeat = r.num("playlist repeat")?.toInt()
                .let { code -> RepeatMode.entries.firstOrNull { it.code == code } } ?: RepeatMode.Off,
            isSynced = r["sync_master"] != null || r["sync_slaves"] != null,
            syncMaster = r.str("sync_master"),
            syncSlaves = r.str("sync_slaves")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty(),
            playlistTimestamp = r.num("playlist_timestamp"),
            randomPlay = r.num("randomplay")?.let { it.toInt() == 1 },
        )
    }

    fun parseTrack(t: JsonObject): Track {
        val remote = t.str("remote") == "1"
        // For radio streams the station is in "title" and the song in "remote_title" / "artist".
        val title = t.str("title") ?: t.str("remote_title") ?: "Unknown"
        return Track(
            id = t.str("id"),
            title = title,
            artist = t.str("artist")?.takeIf { it.isNotBlank() },
            album = t.str("album")?.takeIf { it.isNotBlank() },
            duration = t.num("duration")?.takeIf { it > 0 },
            coverId = t.str("coverid")?.takeIf { it.isNotBlank() && it != "0" },
            artworkUrl = t.str("artwork_url")?.takeIf { it.isNotBlank() },
            isRemote = remote,
            albumArtist = t.str("albumartist")?.takeIf { it.isNotBlank() },
            year = t.num("year")?.toInt()?.takeIf { it > 0 },
            trackNumber = t.str("tracknum")?.takeIf { it.isNotBlank() && it != "0" },
            disc = t.num("disc")?.toInt()?.takeIf { it > 0 },
            discCount = t.num("disccount")?.toInt()?.takeIf { it > 0 },
            artistId = t.str("artist_id")?.substringBefore(',')?.takeIf { it.isNotBlank() },
            albumId = t.str("album_id")?.takeIf { it.isNotBlank() },
            rating = t.num("rating")?.toInt()?.coerceIn(0, 100) ?: 0,
            techInfo = TrackText.techInfo(t),
            credits = TrackText.credits(t),
            workId = t.str("work_id")?.takeIf { it.isNotBlank() },
        )
    }

    /**
     * Artwork URL for [status]'s current track at [size] pixels, or null when there is none.
     * Uses the server's resizer so the phone never downloads full-size images.
     */
    fun artworkUrl(config: ServerConfig, status: PlayerStatus, size: Int = 600): String? {
        val track = status.currentTrack ?: return null
        return trackArtworkUrl(config, track, size) ?: config.baseUrl + "music/current/cover_${size}x${size}_o?player=${status.playerId}"
    }

    /** Artwork URL for any [track] (e.g. in the queue), or null when it has none of its own. */
    fun trackArtworkUrl(config: ServerConfig, track: Track, size: Int = 150): String? {
        track.coverId?.let { return config.baseUrl + "music/$it/cover_${size}x${size}_o" }
        val art = track.artworkUrl ?: return null
        return when {
            art.startsWith("http://") || art.startsWith("https://") ->
                // Let LMS proxy and resize remote images; it also handles hosts the phone can't reach.
                config.baseUrl + "imageproxy/" + java.net.URLEncoder.encode(art, Charsets.UTF_8) + "/image_${size}x${size}_o"
            else -> config.baseUrl + art.removePrefix("/")
        }
    }

    fun formatSeconds(seconds: Double): String = "%.1f".format(java.util.Locale.ROOT, seconds.coerceAtLeast(0.0))

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

    private fun JsonObject.num(key: String): Double? = str(key)?.toDoubleOrNull()
}

/** Live status of [playerId]: pushed by LMS on every change, and at least every 30 seconds. */
fun io.github.bakker.lyrion.core.comet.CometClient.playerStatusUpdates(playerId: String): kotlinx.coroutines.flow.Flow<PlayerStatus> =
    subscription(
        playerId,
        listOf("status", "-", "1", STATUS_TAGS, "subscribe:30"),
        "playerstatus/" + io.github.bakker.lyrion.core.comet.CometClient.channelId(playerId),
    ).map { PlayerControl.parseStatus(playerId, it) }

/** Live server status (players, their power and play state), pushed on change and every 60 seconds. */
fun io.github.bakker.lyrion.core.comet.CometClient.serverStatusUpdates(): kotlinx.coroutines.flow.Flow<io.github.bakker.lyrion.core.model.ServerStatus> =
    subscription(null, listOf("serverstatus", "0", "999", "subscribe:60"), "serverstatus")
        .map { LmsClient.parseServerStatus(it) }
