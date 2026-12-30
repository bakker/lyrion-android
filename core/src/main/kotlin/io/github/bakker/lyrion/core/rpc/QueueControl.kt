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
    val page = QueueControl.parse(request(playerId, "status", start, count, STATUS_TAGS + "b"))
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

/** lms-material's "Transfer queue to another player"; its plugin does the work on the server. */
enum class QueueTransfer(val mode: String, val title: String) {
    Copy("copy", "Copy the queue to"),
    Move("move", "Move the queue to"),
    Swap("swap", "Swap the queue with"),
}

suspend fun LmsClient.transferQueue(from: String, to: String, how: QueueTransfer) {
    val r = request(null, "material-skin", "transferqueue", "from:$from", "to:$to", "mode:${how.mode}")
    (r["error"] as? JsonPrimitive)?.contentOrNull?.let { throw java.io.IOException(it) }
}

/** The orders lms-material's plugin can sort the queue in, by its numbers; ties go by [then]. */
enum class QueueSort(val code: Int, val title: String, val then: String, val needsRating: Boolean = false) {
    Reverse(0, "Reverse", "Reverse current order"),
    Random(1, "Random", "Shuffle list"),
    AlbumArtist(2, "Album artist", "...then release, disc no., track no."),
    Artist(3, "Artist", "...then release, disc no., track no."),
    Release(4, "Release", "...then album artist, disc no., track no."),
    Title(5, "Title", BY_ARTIST),
    Genre(6, "Genre", BY_ARTIST),
    Year(7, "Year", BY_ARTIST),
    Composer(8, "Composer", "...then release, disc no., track no."),
    Conductor(9, "Conductor", "...then release, disc no., track no."),
    Band(10, "Band", "...then release, disc no., track no."),
    Added(11, "Date added", BY_ARTIST),
    LastPlayed(12, "Date last played", BY_ARTIST),
    Rating(13, "Rating", BY_ARTIST, needsRating = true),
    PlayCount(14, "Play count", BY_ARTIST),
}

private const val BY_ARTIST = "...then album artist, release, disc no., track no."

/** [single]: by that one field only, tracks that are equal in it keep their order. */
suspend fun LmsClient.sortQueue(playerId: String, by: QueueSort, single: Boolean) {
    request(playerId, "material-skin-client", "sort-queue", "order:${by.code + if (single) 100 else 0}")
}

/** Removes tracks that come back in the queue, as [QueueControl.duplicates] finds them; returns how many. */
suspend fun LmsClient.removeQueueDuplicates(playerId: String): Int {
    val gone = QueueControl.duplicates(queue(playerId, 0, 10_000, withDuration = false).items)
    if (gone.isNotEmpty()) removeFromQueue(playerId, gone)
    return gone.size
}

/** Removes the entries at [indexes] at once, with lms-material's plugin. */
suspend fun LmsClient.removeFromQueue(playerId: String, indexes: Collection<Int>) {
    // From the end, so the places of the others stay the same.
    request(playerId, "material-skin-client", "remove-queue", "indexes:" + indexes.sortedDescending().joinToString(","))
}

/** What lms-material's "Remove" of a queue entry takes along, in its order. */
enum class QueueRemove(val title: String) {
    Work("Work"),
    Disc("Disc"),
    Release("Release"),
    Artist("Artist"),
    Track("Track"),
    ;

    fun fits(track: Track): Boolean = when (this) {
        Work -> track.workId != null
        Disc -> track.albumId != null && track.disc != null
        Release -> track.albumId != null
        Artist -> track.artistId != null
        Track -> true
    }
}

/** Removes [entry], or everything in the queue of the same work, disc, release or artist. */
suspend fun LmsClient.removeFromQueue(playerId: String, entry: QueueItem, what: QueueRemove) {
    val track = entry.track
    val library = "library_id:${VirtualLibraries.ALL}"
    when (what) {
        QueueRemove.Track -> removeFromQueue(playerId, entry.index)
        QueueRemove.Release -> request(playerId, "playlistcontrol", "cmd:delete", "album_id:${track.albumId}", library)
        QueueRemove.Artist -> request(playerId, "playlistcontrol", "cmd:delete", "artist_id:${track.artistId}", library)
        QueueRemove.Disc, QueueRemove.Work -> {
            val gone = queue(playerId, 0, 10_000, withDuration = false).items.filter { (_, t) ->
                if (what == QueueRemove.Work) t.workId == track.workId else t.albumId == track.albumId && t.disc == track.disc
            }
            if (gone.isNotEmpty()) removeFromQueue(playerId, gone.map { it.index })
        }
    }
}

/** lms-material's "Move selection here": the entries at [indexes] next to the one at [to]. */
suspend fun LmsClient.moveInQueue(playerId: String, indexes: Collection<Int>, to: Int) {
    QueueControl.moves(indexes, to).forEach { (from, dest) -> moveInQueue(playerId, from, dest) }
}

/** lms-material's "More" of a queue entry. */
fun queueEntryMore(index: Int) = SbCommand(listOf("trackinfo", "items"), listOf("playlist_index:$index", "menu:1"))

/** Plays, appends or inserts a stream or file by its address. */
suspend fun LmsClient.queueUrl(playerId: String, url: String, action: QueueAction) {
    val command = when (action) {
        QueueAction.Play -> "play"
        QueueAction.Add -> "add"
        QueueAction.PlayNext -> "insert"
    }
    request(playerId, "playlist", command, url)
}

/**
 * Saves the queue as the playlist [name] (overwriting one with that name), as lms-material's Save
 * queue does. Returns the playlist's id.
 */
suspend fun LmsClient.saveQueue(playerId: String, name: String): String =
    QueueControl.parseSave(request(playerId, "playlist", "save", name))

object QueueControl {
    /** The places of tracks that came before in the queue: the same track, or the same title and artist, as lms-material. */
    fun duplicates(items: List<QueueItem>): List<Int> {
        val seen = mutableSetOf<String>()
        return items.filter { (_, t) ->
            val name = "n:" + t.title.lowercase() + "-" + t.artist.orEmpty().lowercase()
            val newName = seen.add(name)
            val newId = t.id?.let { seen.add("i:$it") } ?: true
            !newName || !newId
        }.map { it.index }
    }

    /**
     * The single moves, from and to, that bring [indexes] to the entry at [to], as lms-material's
     * moveQueueItems: what was before it ends up after it, and the other way round.
     */
    fun moves(indexes: Collection<Int>, to: Int): List<Pair<Int, Int>> {
        var before = 0
        var after = 0
        return indexes.sorted().filter { it != to }.map { index ->
            if (index < to) (index - before to to).also { before++ }
            else (index to to + after + (if (before > 0) 1 else 0)).also { after++ }
        }
    }

    /** The next place in [items] after (or before) position [from] whose title, artist or album has [term]; goes round. */
    fun find(items: List<QueueItem>, term: String, from: Int, backwards: Boolean = false): Int? {
        val wanted = term.trim().lowercase()
        if (wanted.isEmpty() || items.isEmpty()) return null
        val step = if (backwards) -1 else 1
        return (1..items.size).map { Math.floorMod(from + it * step, items.size) }.firstOrNull { i ->
            val t = items[i].track
            listOfNotNull(t.title, t.artist, t.albumArtist, t.album).joinToString(" ").lowercase().contains(wanted)
        }
    }

    /** Runs of tracks from one release, for lms-material's album view of the queue. */
    fun releases(items: List<QueueItem>): List<List<QueueItem>> {
        fun key(t: io.github.bakker.lyrion.core.model.Track) = t.albumId ?: (t.album.orEmpty() + "\n" + (t.albumArtist ?: t.artist.orEmpty()))
        val runs = mutableListOf<MutableList<QueueItem>>()
        for (item in items) {
            val last = runs.lastOrNull()
            if (last != null && !item.track.isRemote && key(last.last().track) == key(item.track)) last += item else runs += mutableListOf(item)
        }
        return runs
    }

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
