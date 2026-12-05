/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.rpc

import io.github.bakker.lyrion.core.model.Track
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Lyrics, artist biography and album review from the "Music and Artist Information" (MAI) plugin,
 * asked for the way lms-material's now playing info page asks. Each text is HTML; null when the
 * plugin has nothing.
 */
data class MusicInfo(val lyrics: String?, val biography: String?, val review: String?) {
    companion object {
        /** Commands for [track], or null for a part there is nothing to ask about. */
        fun lyricsCommand(track: Track): List<String>? {
            val cmd = mutableListOf("musicartistinfo", "lyrics", "html:1")
            val id = track.id
            if (id != null && !id.startsWith("-") && !track.isRemote) {
                cmd += "track_id:$id"
            } else {
                cmd += "title:${track.title}"
                track.artist?.let { cmd += "artist:$it" }
            }
            return cmd
        }

        fun biographyCommand(track: Track): List<String>? {
            val cmd = mutableListOf("musicartistinfo", "biography", "html:1")
            track.album?.let { cmd += "album:$it" }
            cmd += when {
                track.artistId != null -> "artist_id:${track.artistId}"
                track.artist != null -> "artist:${track.artist}"
                else -> return null
            }
            return cmd
        }

        fun reviewCommand(track: Track): List<String>? {
            val cmd = mutableListOf("musicartistinfo", "albumreview", "html:1")
            if (track.albumId != null) {
                cmd += "album_id:${track.albumId}"
            } else {
                cmd += "album:${track.album ?: return null}"
                (track.albumArtist ?: track.artist)?.let { cmd += "artist:$it" }
            }
            return cmd
        }

        /** Strips LRC time stamps such as "[01:23.45]" that synced lyrics carry. */
        fun plainLyrics(lyrics: String): String =
            lyrics.replace(Regex("""\[\d{1,2}:\d{2}(?:[.:]\d{1,3})?]\s?"""), "")

        internal fun text(r: JsonObject, key: String): String? =
            (r[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.takeIf { it.isNotBlank() }
    }
}

/** Asks the MAI plugin about [track] on [playerId]. A part that fails is null. */
suspend fun LmsClient.musicInfo(playerId: String, track: Track): MusicInfo {
    suspend fun ask(cmd: List<String>?, key: String): String? = cmd?.let {
        try {
            MusicInfo.text(request(playerId, *it.toTypedArray()), key)
        } catch (e: java.io.IOException) {
            null
        }
    }
    return MusicInfo(
        lyrics = ask(MusicInfo.lyricsCommand(track), "lyrics")?.let(MusicInfo::plainLyrics),
        biography = ask(MusicInfo.biographyCommand(track), "biography"),
        review = ask(MusicInfo.reviewCommand(track), "albumreview"),
    )
}
