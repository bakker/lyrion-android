/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.offline

import io.github.bakker.lyrion.core.rpc.LibraryItem
import io.github.bakker.lyrion.core.rpc.LibraryKind
import io.github.bakker.lyrion.core.rpc.LmsClient
import io.github.bakker.lyrion.core.rpc.playerPref
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Tags for downloading: a artist, l album, e album id, c cover id, d duration, t track number,
 * i disc, o content type, r bitrate, x remote, Y ReplayGain, X album ReplayGain.
 */
private const val OFFLINE_TAGS = "tags:aledctiorxYX"

/** What can be taken offline from the library. */
fun LibraryItem.offlineKind(): OfflineKind? = when (kind) {
    LibraryKind.Playlist -> OfflineKind.Playlist
    LibraryKind.Album -> OfflineKind.Album
    LibraryKind.Track -> OfflineKind.Track
    else -> null
}

/** The tracks of [item] (a playlist, album or track) with what downloading and offline play need. */
suspend fun LmsClient.offlineTracks(kind: OfflineKind, id: String): List<OfflineTrack> = when (kind) {
    OfflineKind.Playlist -> OfflineSource.parse(
        request(null, "playlists", "tracks", 0, 5000, "playlist_id:$id", OFFLINE_TAGS),
        "playlisttracks_loop",
    )
    OfflineKind.Album -> OfflineSource.parse(
        request(null, "titles", 0, 1000, "album_id:$id", "sort:tracknum", OFFLINE_TAGS),
        "titles_loop",
    )
    OfflineKind.Track -> OfflineSource.parse(request(null, "titles", 0, 1, "track_id:$id", OFFLINE_TAGS), "titles_loop")
}

/** The phone player's Bitrate Limiting in LMS (kbps, 0 for none), which downloads follow by default. */
suspend fun LmsClient.playerBitrateLimit(playerId: String): Int =
    DownloadQuality.fromPlayerPref(playerPref(playerId, "maxBitrate"))

object OfflineSource {
    /** Library files only: radio and streaming-service entries of a playlist can't be downloaded. */
    fun parse(r: JsonObject, loop: String): List<OfflineTrack> =
        (r[loop] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { t ->
            val id = t.str("id")?.takeIf { it.isNotEmpty() && !it.startsWith("-") } ?: return@mapNotNull null
            if (t.str("remote") == "1") return@mapNotNull null
            OfflineTrack(
                id = id,
                title = t.str("title") ?: "Unknown track",
                artist = t.str("artist")?.takeIf { it.isNotBlank() },
                album = t.str("album")?.takeIf { it.isNotBlank() },
                albumId = t.str("album_id")?.takeIf { it.isNotBlank() },
                duration = t.str("duration")?.toDoubleOrNull()?.takeIf { it > 0 },
                trackNumber = t.str("tracknum")?.toIntOrNull()?.takeIf { it > 0 },
                disc = t.str("disc")?.toIntOrNull()?.takeIf { it > 0 },
                coverId = t.str("coverid")?.takeIf { it.isNotBlank() && it != "0" },
                type = t.str("type")?.takeIf { it.isNotBlank() },
                bitrateKbps = DownloadFormat.parseBitrate(t.str("bitrate")),
                replayGain = t.str("replay_gain")?.toDoubleOrNull(),
                albumReplayGain = t.str("album_replay_gain")?.toDoubleOrNull(),
                gainKnown = true,
            )
        }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
}
