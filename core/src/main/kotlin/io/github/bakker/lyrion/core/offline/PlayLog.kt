/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.offline

import io.github.bakker.lyrion.core.rpc.LmsClient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** A track played from the phone without LMS streaming it, at [at] (Unix seconds). */
data class OfflinePlay(val trackId: String, val at: Long)

/**
 * Plays LMS did not see, kept until they are recorded in LMS by the LyrAMP helper plugin
 * (lms-plugin/): LMS only counts a play when it streams a track itself.
 */
object PlayLog {
    /** How long a track must play before it counts, like a scrobble: half of it, or 4 minutes. */
    fun counts(playedSeconds: Double, durationSeconds: Double?): Boolean {
        val needed = durationSeconds?.takeIf { it > 0 }?.let { minOf(it / 2, 240.0) } ?: 30.0
        return playedSeconds >= needed
    }

    fun toJson(plays: List<OfflinePlay>): String = buildJsonArray {
        plays.forEach { p -> add(buildJsonObject { put("id", p.trackId); put("at", p.at) }) }
    }.toString()

    fun fromJson(text: String): List<OfflinePlay> =
        (runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val id = o.str("id") ?: return@mapNotNull null
            val at = o.str("at")?.toLongOrNull() ?: return@mapNotNull null
            OfflinePlay(id, at)
        }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
}

/** True when the LyrAMP helper plugin is installed and enabled in LMS. */
suspend fun LmsClient.hasPlayRecorder(): Boolean =
    request(null, "lyramp", "version", "?").containsKey("_version")

/**
 * Records [play] in LMS's play count and last played time. False when LMS does not know the track
 * (it left the library) or is scanning; the play is then dropped or kept by the caller.
 */
suspend fun LmsClient.recordPlay(play: OfflinePlay): RecordResult {
    val r = request(null, "lyramp", "played", play.trackId, play.at)
    return when {
        r.containsKey("count") -> RecordResult.Recorded
        (r["error"] as? JsonPrimitive)?.contentOrNull == "scanning" -> RecordResult.Later
        else -> RecordResult.UnknownTrack
    }
}

enum class RecordResult { Recorded, Later, UnknownTrack }
