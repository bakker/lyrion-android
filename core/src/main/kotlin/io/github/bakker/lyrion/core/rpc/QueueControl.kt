/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.rpc

import io.github.bakker.lyrion.core.model.Track
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** One entry of a player's play queue. [index] is its 0-based position. */
data class QueueItem(val index: Int, val track: Track)

/** A page of the play queue plus the total length and the current position. */
data class QueuePage(
    val items: List<QueueItem>,
    val total: Int,
    val currentIndex: Int?,
    /** Length of the whole queue in seconds, when the server reports it. */
    val duration: Double? = null,
)

/** Reads [count] queue entries starting at [start]. */
suspend fun LmsClient.queue(playerId: String, start: Int = 0, count: Int = 500): QueuePage {
    val page = QueueControl.parse(request(playerId, "status", start, count, STATUS_TAGS))
    // As lms-material asks for it: tag DD gives the length of the whole queue.
    val duration = try {
        QueueControl.parseDuration(request(playerId, "status", "-", 1, "tags:DD"))
    } catch (e: java.io.IOException) {
        null
    }
    return page.copy(duration = duration)
}

suspend fun LmsClient.playQueueIndex(playerId: String, index: Int) { request(playerId, "playlist", "index", index) }
suspend fun LmsClient.removeFromQueue(playerId: String, index: Int) { request(playerId, "playlist", "delete", index) }
suspend fun LmsClient.moveInQueue(playerId: String, from: Int, to: Int) { request(playerId, "playlist", "move", from, to) }
suspend fun LmsClient.clearQueue(playerId: String) { request(playerId, "playlist", "clear") }

object QueueControl {
    fun parseDuration(r: JsonObject): Double? =
        (r["playlist duration"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.takeIf { it > 0 }

    fun parse(r: JsonObject): QueuePage {
        val items = (r["playlist_loop"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { t ->
            val index = (t["playlist index"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: return@mapNotNull null
            QueueItem(index, PlayerControl.parseTrack(t))
        }
        return QueuePage(
            items = items,
            total = (r["playlist_tracks"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: items.size,
            currentIndex = (r["playlist_cur_index"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull(),
        )
    }
}
