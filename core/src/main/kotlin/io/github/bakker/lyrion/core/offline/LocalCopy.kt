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

/** What LMS says about a player right after it sent a stream: the tracks around the current one, and the time. */
data class StreamingInfo(
    /** Library track ids of the current track and the next one in play order; null for non-library entries. */
    val trackIds: List<String?>,
    /** Seconds into the current track: after a seek, where the new stream starts. */
    val time: Double,
    val repeatTrack: Boolean,
)

suspend fun LmsClient.streamingInfo(playerId: String): StreamingInfo =
    LocalCopy.parse(request(playerId, "status", "-", 2, "tags:x"))

/**
 * LMS's stream command carries no track id (/stream.mp3?player=…), so before the phone player plays
 * a downloaded copy instead of the stream it works out which track the stream is, and only does so
 * when that is certain.
 */
object LocalCopy {
    /** Why the stream was sent, as far as the phone player can tell. */
    enum class Moment {
        /** The player is playing a track: LMS sends the next one ahead of time, for gapless playback. */
        Next,
        /** The player was stopped by LMS (a new track chosen, a seek): the stream is the current track. */
        AfterStop,
        /**
         * The playing track ran out before the next one came (a slow connection): the stream is the
         * next track, as with [Next].
         */
        AfterEnd,
        /** Anything else, such as a stream while another is still queued: stream it. */
        Unclear,
    }

    /** The track id to play from the phone, and where in it to start; null to play the stream. */
    fun pick(info: StreamingInfo, moment: Moment): Pair<String, Double>? = when (moment) {
        Moment.Next, Moment.AfterEnd -> {
            val id = if (info.repeatTrack) info.trackIds.getOrNull(0) else info.trackIds.getOrNull(1)
            id?.let { it to 0.0 }
        }
        // A new track starts at 0. A later time is a seek, but LMS adds the player's last reported
        // position to it until the new stream plays, so the start can't be trusted: stream it.
        Moment.AfterStop -> info.trackIds.getOrNull(0)?.takeIf { info.time < 1.0 }?.let { it to 0.0 }
        Moment.Unclear -> null
    }

    fun parse(r: JsonObject): StreamingInfo = StreamingInfo(
        trackIds = (r["playlist_loop"] as? JsonArray).orEmpty().map { item ->
            val t = item as? JsonObject
            t?.takeIf { it.str("remote") != "1" }?.str("id")?.takeIf { it.isNotEmpty() && !it.startsWith("-") }
        },
        time = r.str("time")?.toDoubleOrNull() ?: 0.0,
        repeatTrack = r.str("playlist repeat") == "1",
    )

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
}
