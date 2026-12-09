/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.offline

import io.github.bakker.lyrion.core.rpc.LmsClient
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** What a queue entry would cost to download: enough to pick its format and guess its size. */
data class SizedTrack(
    val id: String,
    val type: String?,
    val bitrateKbps: Int?,
    val duration: Double?,
    val fileBytes: Long?,
)

/** How much downloading a list of tracks takes: [tracks] can be downloaded, [skipped] can't (radio, streaming services). */
data class DownloadEstimate(
    val tracks: Int,
    /** Of [tracks], how many are already on the phone and won't be downloaded again. */
    val alreadyOnPhone: Int,
    /** Bytes still to download, roughly. */
    val bytes: Long,
    val skipped: Int,
) {
    companion object {
        /**
         * Estimates the download of [tracks] at [limitKbps], leaving out those in [onPhone]. Originals
         * count their file size; MP3 transcodes the limit times the length; FLAC transcodes (formats
         * the phone can't play) the original size, which is close enough for a rough figure.
         */
        fun of(tracks: List<SizedTrack>, skipped: Int, limitKbps: Int, onPhone: Set<String>): DownloadEstimate {
            val unique = tracks.distinctBy { it.id }
            val todo = unique.filter { it.id !in onPhone }
            return DownloadEstimate(
                tracks = unique.size,
                alreadyOnPhone = unique.size - todo.size,
                bytes = todo.sumOf { bytes(it, limitKbps) },
                skipped = skipped,
            )
        }

        fun bytes(t: SizedTrack, limitKbps: Int): Long {
            val format = DownloadFormat.choose(t.id, t.type, t.bitrateKbps, limitKbps)
            val transcodedMp3 = format.transcoded && format.extension == "mp3"
            return when {
                transcodedMp3 && t.duration != null -> (t.duration * limitKbps * 1000 / 8).toLong()
                t.fileBytes != null -> t.fileBytes
                t.duration != null && t.bitrateKbps != null -> (t.duration * t.bitrateKbps * 1000 / 8).toLong()
                else -> 0
            }
        }

        /** Parses a status reply asked with [QUEUE_TAGS]: the downloadable entries and how many others there were. */
        fun parseQueue(r: JsonObject): Pair<List<SizedTrack>, Int> {
            val loop = (r["playlist_loop"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            val tracks = loop.mapNotNull { t ->
                val id = t.str("id")?.takeIf { it.isNotEmpty() && !it.startsWith("-") } ?: return@mapNotNull null
                if (t.str("remote") == "1") return@mapNotNull null
                SizedTrack(
                    id = id,
                    type = t.str("type")?.takeIf { it.isNotBlank() },
                    bitrateKbps = DownloadFormat.parseBitrate(t.str("bitrate")),
                    duration = t.str("duration")?.toDoubleOrNull()?.takeIf { it > 0 },
                    fileBytes = t.str("filesize")?.toLongOrNull()?.takeIf { it > 0 },
                )
            }
            return tracks to (loop.size - tracks.size)
        }

        /** d duration, f file size, o content type, r bitrate, x remote. */
        const val QUEUE_TAGS = "tags:dforx"

        private fun JsonObject.str(key: String): String? =
            (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    }
}

/** What downloading a player's whole queue would take (one request, up to [max] entries). */
suspend fun LmsClient.queueDownloadEstimate(playerId: String, limitKbps: Int, onPhone: Set<String>, max: Int = 10000): DownloadEstimate {
    val (tracks, skipped) = DownloadEstimate.parseQueue(request(playerId, "status", 0, max, DownloadEstimate.QUEUE_TAGS))
    return DownloadEstimate.of(tracks, skipped, limitKbps, onPhone)
}
