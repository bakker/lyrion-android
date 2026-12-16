/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.rpc

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * lms-material's "Add to playlist" (js/addtoplaylist-dialog.js): appends tracks, an album's tracks
 * or a queue entry to a saved playlist, new or existing, by file URL.
 */
object AddToPlaylist {
    /** The playlists that can take tracks: the server's own, not ones from online services. */
    fun parseNames(r: JsonObject): List<String> =
        r.loop("playlists_loop").filter { it["extid"] == null && it.str("remote") != "1" }
            .mapNotNull { it.str("playlist") }.distinct().sortedWith(String.CASE_INSENSITIVE_ORDER)

    /** The URLs of a "titles" or "status" answer. */
    fun parseUrls(r: JsonObject, loop: String): List<String> =
        r.loop(loop).mapNotNull { it.str("url") }.filter { it.isNotEmpty() && it != "null" }

    /** "playlists new" answers with the new playlist, or the existing one of that name. */
    fun parsePlaylistId(r: JsonObject): String? = r.str("overwritten_playlist_id") ?: r.str("playlist_id")

    private fun JsonObject.loop(key: String): List<JsonObject> = (this[key] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
}

suspend fun LmsClient.playlistNames(): List<String> = AddToPlaylist.parseNames(request(null, "playlists", 0, 10000, "tags:sux"))

/** The file URLs of an album's tracks, in order, or of one track. Empty for anything else. */
suspend fun LmsClient.trackUrls(item: LibraryItem): List<String> = when (item.kind) {
    LibraryKind.Album -> AddToPlaylist.parseUrls(request(null, "titles", 0, 1000, "album_id:${item.id}", "sort:tracknum", "tags:u"), "titles_loop")
    LibraryKind.Track -> AddToPlaylist.parseUrls(request(null, "titles", 0, 1, "track_id:${item.id}", "tags:u"), "titles_loop")
    else -> emptyList()
}

/** The URL of the queue entry at [index]. */
suspend fun LmsClient.queueEntryUrl(playerId: String, index: Int): String? =
    AddToPlaylist.parseUrls(request(playerId, "status", index, 1, "tags:u"), "playlist_loop").firstOrNull()

/** Appends [urls] to the playlist [name], making it when there is none. */
suspend fun LmsClient.addToPlaylist(name: String, urls: List<String>) {
    if (urls.isEmpty()) throw java.io.IOException("nothing that can go in a playlist")
    val id = AddToPlaylist.parsePlaylistId(request(null, "playlists", "new", "name:$name"))
        ?: throw java.io.IOException("the server did not make the playlist")
    urls.forEach { request(null, "playlists", "edit", "playlist_id:$id", "cmd:add", "url:$it") }
}
