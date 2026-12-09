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
    /** The saved playlist the queue was loaded from or saved as, as LMS remembers it. */
    val playlistName: String? = null,
)

/**
 * Reads [count] queue entries starting at [start]. With [withDuration] it also asks for the length
 * of the whole queue, which costs a second request.
 */
suspend fun LmsClient.queue(playerId: String, start: Int = 0, count: Int = 500, withDuration: Boolean = true): QueuePage {
    val page = QueueControl.parse(request(playerId, "status", start, count, STATUS_TAGS))
    if (!withDuration) return page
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

/**
 * Saves the queue as the playlist [name] (overwriting one with that name), as lms-material's Save
 * queue does. Returns the playlist's id.
 */
suspend fun LmsClient.saveQueue(playerId: String, name: String): String =
    QueueControl.parseSave(request(playerId, "playlist", "save", name))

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
            playlistName = (r["playlist_name"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() },
        )
    }

    /**
     * The reply of `playlist save`: the new playlist's id. LMS answers writeError while it scans the
     * library (nothing saved, no id) or when it can't write the playlist file.
     */
    fun parseSave(r: JsonObject): String {
        val id = (r["__playlist_id"] as? JsonPrimitive)?.contentOrNull
        val failed = (r["writeError"] as? JsonPrimitive)?.contentOrNull == "1"
        return when {
            id == null && failed -> throw java.io.IOException("the server is scanning the library; try again later")
            id == null -> throw java.io.IOException("the server did not save it")
            failed -> throw java.io.IOException("the server could not write the playlist file")
            else -> id
        }
    }
}

/**
 * Which part of a long queue to mirror in the media session (Android Auto's queue, the system
 * media controls). Short queues are mirrored whole; a longer one as a window of [size] entries
 * around the current one, moved along as playback goes on.
 */
object QueueWindow {
    const val SIZE = 500
    /** Entries kept before the current one, so recently played tracks stay in the list. */
    const val BEHIND = 50
    /** Fetch the next window once playback gets this close to either edge. */
    const val MARGIN = 25

    /** The first queue index to fetch for a queue of [length] entries playing entry [current]. */
    fun start(current: Int, length: Int, size: Int = SIZE): Int =
        if (length <= size) 0 else (current - BEHIND).coerceIn(0, length - size)

    /**
     * True when entries [first]..[last] of a queue of [length] entries no longer cover [current]
     * with room to spare, so the window has to move.
     */
    fun needsMove(first: Int, last: Int, current: Int, length: Int): Boolean =
        current < first || current > last ||
            (first > 0 && current - first < MARGIN) ||
            (last < length - 1 && last - current < MARGIN)
}
