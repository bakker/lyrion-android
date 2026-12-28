/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.rpc

import java.io.IOException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Copies one player's queue to another, with the current track and the position in it, after
 * lms-material's Android app 0.11.0. Track by track rather than by syncing the players for a
 * moment: that turns the tracks of a cue sheet into nameless "tmp://" files.
 */
object QueueCopy {
    /** Longer queues aren't copied: the old queue could not be put back in full if it failed. */
    const val MAX = 10_000
    private const val MAX_RUN = 100

    data class Entry(val trackId: String?, val url: String)
    data class Snapshot(val entries: List<Entry>, val index: Int, val time: Double, val length: Int) {
        val isComplete get() = entries.size >= length
    }

    fun parse(r: JsonObject): Snapshot {
        val entries = (r["playlist_loop"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.map { t ->
            // Library tracks have a positive id; radio and "tmp://" copies a negative one.
            Entry(t.str("id")?.takeIf { (it.toLongOrNull() ?: 0) > 0 }, t.str("url").orEmpty())
        }
        return Snapshot(
            entries,
            index = r.str("playlist_cur_index")?.toIntOrNull() ?: 0,
            time = r.str("time")?.toDoubleOrNull() ?: 0.0,
            length = r.str("playlist_tracks")?.toIntOrNull() ?: 0,
        )
    }

    /**
     * The commands that add [entries] in order. LMS adds a track that is named twice in one command
     * only once, so a repeat starts a new command.
     */
    fun addCommands(entries: List<Entry>): List<List<String>> {
        val commands = mutableListOf<List<String>>()
        val run = linkedSetOf<String>()
        fun flush() {
            if (run.isEmpty()) return
            commands += listOf("playlistcontrol", "cmd:add", "track_id:" + run.joinToString(","), "library_id:${VirtualLibraries.ALL}")
            run.clear()
        }
        for (e in entries) {
            if (e.trackId == null || e.trackId in run || run.size >= MAX_RUN) flush()
            if (e.trackId == null) commands += listOf("playlist", "add", e.url) else run += e.trackId
        }
        flush()
        return commands
    }

    internal fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
}

/** Copies the queue of [from] to [to] and plays it there from the same point; on failure [to] gets its old queue back. */
suspend fun LmsClient.copyQueue(from: String, to: String) {
    val source = snapshot(from)
    val old = snapshot(to)
    if (source.entries.isEmpty()) throw IOException("that player's queue is empty")
    if (!source.isComplete || !old.isComplete) throw IOException("the queue is too long to copy")
    try {
        fill(to, source)
        request(to, "playlist", "index", source.index)
    } catch (e: IOException) {
        try {
            fill(to, old)
            // Selected, but not started.
            if (old.entries.isNotEmpty()) request(to, "playlist", "index", old.index, 0, 1)
        } catch (restore: IOException) {
            e.addSuppressed(restore)
        }
        throw e
    }
    if (source.time > 1) {
        // LMS ignores a seek until the track has started.
        kotlinx.coroutines.delay(1000)
        seek(to, source.time)
    }
}

private suspend fun LmsClient.snapshot(playerId: String): QueueCopy.Snapshot {
    val s = QueueCopy.parse(request(playerId, "status", 0, QueueCopy.MAX, "tags:u"))
    return s.copy(entries = s.entries.map { if (it.trackId == null && it.url.startsWith("tmp://")) libraryTrack(it) else it })
}

/** A cue sheet track that an earlier sync turned into "tmp://": the same URL as a file finds it again. */
private suspend fun LmsClient.libraryTrack(entry: QueueCopy.Entry): QueueCopy.Entry {
    val url = "file://" + entry.url.removePrefix("tmp://")
    val info = (request(null, "songinfo", 0, 20, "url:$url", "tags:a")["songinfo_loop"] as? JsonArray).orEmpty()
    val id = with(QueueCopy) { info.firstNotNullOfOrNull { (it as? JsonObject)?.str("id") } }
    return if ((id?.toLongOrNull() ?: 0) > 0) QueueCopy.Entry(id, url) else entry
}

/** Replaces the queue, in this order (shuffle off, or LMS would shuffle it again), and checks that all of it arrived. */
private suspend fun LmsClient.fill(playerId: String, queue: QueueCopy.Snapshot) {
    clearQueue(playerId)
    request(playerId, "playlist", "shuffle", 0)
    for (command in QueueCopy.addCommands(queue.entries)) request(playerId, *command.toTypedArray())
    val count = QueueCopy.parse(request(playerId, "status", 0, 0)).length
    if (count != queue.entries.size) throw IOException("$count of ${queue.entries.size} tracks arrived")
}
