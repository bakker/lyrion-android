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

/**
 * The phone player's queue in LMS, in play order (shuffled as LMS plays it), kept on the phone so
 * that it can go on by itself with the downloaded tracks when the connection to LMS is lost.
 */
data class LmsQueue(
    /** Library track ids by play-order index; null for radio and other non-library entries. */
    val trackIds: List<String?>,
    /** The play-order index of the track LMS has as playing. */
    val index: Int?,
    /** LMS's "playlist shuffle": 0 off, 1 tracks, 2 albums. */
    val shuffle: Int = 0,
    /** LMS's "playlist repeat": 0 off, 1 track, 2 queue. */
    val repeat: Int = 0,
) {
    val size: Int get() = trackIds.size

    /** The index after [index] in play order, as LMS moves on at a track's end; null at the end. */
    fun next(index: Int): Int? = when {
        repeat == 1 -> index
        index + 1 < size -> index + 1
        repeat == 2 && size > 0 -> 0
        else -> null
    }

    /** Where LMS is after [advances] track changes from [index]. */
    fun advance(index: Int, advances: Int): Int? {
        var i: Int? = index
        repeat(advances) { i = i?.let(::next) }
        return i
    }

    companion object {
        const val MAX = 5000

        fun parse(r: JsonObject): LmsQueue {
            val loop = (r["playlist_loop"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            val size = r.str("playlist_tracks")?.toIntOrNull() ?: loop.size
            val ids = arrayOfNulls<String>(minOf(size, MAX))
            loop.forEachIndexed { n, t ->
                val i = t.str("playlist index")?.toIntOrNull() ?: n
                if (i in ids.indices) {
                    ids[i] = t.takeIf { it.str("remote") != "1" }?.str("id")?.takeIf { it.isNotEmpty() && !it.startsWith("-") }
                }
            }
            return LmsQueue(
                trackIds = ids.toList(),
                index = r.str("playlist_cur_index")?.toIntOrNull()?.takeIf { size > 0 },
                shuffle = r.str("playlist shuffle")?.toIntOrNull() ?: 0,
                repeat = r.str("playlist repeat")?.toIntOrNull() ?: 0,
            )
        }

        private fun JsonObject.str(key: String): String? =
            (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    }
}

/** The player's whole queue in play order, with only what [LmsQueue] needs. */
suspend fun LmsClient.lmsQueue(playerId: String): LmsQueue =
    LmsQueue.parse(request(playerId, "status", 0, LmsQueue.MAX, "tags:x"))

/** One track of what the phone plays by itself: where it is in LMS's queue, and which track. */
data class HandoverEntry(val lmsIndex: Int, val trackId: String)

object Handover {
    /**
     * What to play from the phone, starting at play-order index [from]: the downloaded tracks from
     * there to the end, and with repeat on, those before it after them. Tracks that are not on
     * the phone are skipped, as there is no way to play them.
     */
    fun plan(queue: LmsQueue, from: Int, isDownloaded: (String) -> Boolean): List<HandoverEntry> {
        if (from !in 0 until queue.size) return emptyList()
        val order = (from until queue.size) + if (queue.repeat != 0) (0 until from) else IntRange.EMPTY
        return order.mapNotNull { i -> queue.trackIds[i]?.takeIf(isDownloaded)?.let { HandoverEntry(i, it) } }
    }
}
