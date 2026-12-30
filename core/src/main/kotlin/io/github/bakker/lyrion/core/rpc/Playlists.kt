/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.rpc

import java.io.IOException
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * lms-material's Rename. LMS deletes another playlist that already has the new name, without
 * asking, so that is refused here.
 */
suspend fun LmsClient.renamePlaylist(id: String, name: String) {
    val check = request(null, "playlists", "rename", "playlist_id:$id", "newname:$name", "dry_run:1")
    val other = (check["overwritten_playlist_id"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    if (other != null && other != id) throw IOException("there already is a playlist with that name")
    request(null, "playlists", "rename", "playlist_id:$id", "newname:$name")
}

suspend fun LmsClient.deletePlaylist(id: String) { request(null, "playlists", "delete", "playlist_id:$id") }

/** Sorts a saved playlist with lms-material's plugin; [single] as in [sortQueue]. */
suspend fun LmsClient.sortPlaylist(id: String, by: QueueSort, single: Boolean) {
    request(null, "material-skin", "sort-playlist", "playlist_id:$id", "order:${by.code + if (single) 100 else 0}")
}

/** Removes tracks whose artist and title came before in the playlist; returns how many. */
suspend fun LmsClient.removePlaylistDuplicates(id: String): Int {
    val seen = mutableSetOf<Pair<String, String>>()
    val gone = playlistTracks(id).items.withIndex()
        .filter { (_, t) -> !seen.add(t.title.lowercase() to t.subtitle.orEmpty().lowercase()) }
        .associate { (i, t) -> i to t.id }
    if (gone.isNotEmpty()) removeFromPlaylist(id, gone)
    return gone.size
}
