/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.rpc

import io.github.bakker.lyrion.core.model.ServerConfig
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** What a library item is; decides what tapping it opens and how it is played. */
enum class LibraryKind { Artist, Album, Track }

/** One row in a library list. [artworkId] is a cover/track id for /music/<id>/cover. */
data class LibraryItem(
    val kind: LibraryKind,
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val artworkId: String? = null,
    val duration: Double? = null,
    val trackNumber: Int? = null,
)

data class LibraryPage(val items: List<LibraryItem>, val total: Int)

data class SearchResults(
    val artists: List<LibraryItem>,
    val albums: List<LibraryItem>,
    val tracks: List<LibraryItem>,
) {
    val isEmpty get() = artists.isEmpty() && albums.isEmpty() && tracks.isEmpty()
}

/** How to hand an item to a player's queue. */
enum class QueueAction(val command: String) {
    /** Replace the queue and start playing. */
    Play("load"),
    /** Append to the end of the queue. */
    Add("add"),
    /** Insert after the current track. */
    PlayNext("insert"),
}

suspend fun LmsClient.artists(start: Int = 0, count: Int = 5000): LibraryPage =
    Library.parseArtists(request(null, "artists", start, count))

/** Albums, optionally only those of [artistId], sorted by artist then year for an artist, by name otherwise. */
suspend fun LmsClient.albums(artistId: String? = null, start: Int = 0, count: Int = 5000): LibraryPage {
    val params = mutableListOf<Any>("albums", start, count, "tags:alyj")
    if (artistId != null) {
        params += "artist_id:$artistId"
        params += "sort:yearalbum"
    } else {
        params += "sort:album"
    }
    return Library.parseAlbums(request(null, *params.toTypedArray()))
}

suspend fun LmsClient.albumTracks(albumId: String): LibraryPage =
    Library.parseTracks(request(null, "titles", 0, 1000, "album_id:$albumId", "sort:tracknum", "tags:adtcJ"))

suspend fun LmsClient.search(term: String, perKind: Int = 30): SearchResults =
    Library.parseSearch(request(null, "search", 0, perKind, "term:$term", "extended:1"))

/** Plays, appends or inserts an artist, album or track on [playerId]. */
suspend fun LmsClient.queueItem(playerId: String, item: LibraryItem, action: QueueAction) {
    val key = when (item.kind) {
        LibraryKind.Artist -> "artist_id"
        LibraryKind.Album -> "album_id"
        LibraryKind.Track -> "track_id"
    }
    request(playerId, "playlistcontrol", "cmd:${action.command}", "$key:${item.id}")
}

object Library {
    /** Cover URL for an [LibraryItem.artworkId], resized by the server. */
    fun coverUrl(config: ServerConfig, artworkId: String, size: Int = 150): String =
        config.baseUrl + "music/$artworkId/cover_${size}x${size}_o"

    fun parseArtists(r: JsonObject) = LibraryPage(
        items = r.loop("artists_loop").mapNotNull { a ->
            LibraryItem(LibraryKind.Artist, a.str("id") ?: return@mapNotNull null, a.str("artist") ?: "Unknown artist")
        },
        total = r.int("count") ?: 0,
    )

    fun parseAlbums(r: JsonObject) = LibraryPage(
        items = r.loop("albums_loop").mapNotNull { a ->
            val year = a.str("year")?.takeIf { it != "0" && it.isNotBlank() }
            LibraryItem(
                kind = LibraryKind.Album,
                id = a.str("id") ?: return@mapNotNull null,
                title = a.str("album") ?: "Unknown album",
                subtitle = listOfNotNull(a.str("artist"), year).joinToString(" · ").ifBlank { null },
                artworkId = a.str("artwork_track_id"),
            )
        },
        total = r.int("count") ?: 0,
    )

    fun parseTracks(r: JsonObject) = LibraryPage(
        items = r.loop("titles_loop").mapNotNull { t ->
            LibraryItem(
                kind = LibraryKind.Track,
                id = t.str("id") ?: return@mapNotNull null,
                title = t.str("title") ?: "Unknown track",
                subtitle = t.str("artist"),
                artworkId = t.str("coverid") ?: t.str("artwork_track_id"),
                duration = t.str("duration")?.toDoubleOrNull(),
                trackNumber = t.str("tracknum")?.toIntOrNull(),
            )
        },
        total = r.int("count") ?: 0,
    )

    fun parseSearch(r: JsonObject) = SearchResults(
        artists = r.loop("contributors_loop").mapNotNull { c ->
            LibraryItem(LibraryKind.Artist, c.str("contributor_id") ?: return@mapNotNull null, c.str("contributor") ?: "?")
        },
        albums = r.loop("albums_loop").mapNotNull { a ->
            LibraryItem(
                LibraryKind.Album,
                a.str("album_id") ?: return@mapNotNull null,
                a.str("album") ?: "?",
                subtitle = a.str("artist"),
                artworkId = a.str("artwork_track_id") ?: a.str("artwork"),
            )
        },
        tracks = r.loop("tracks_loop").mapNotNull { t ->
            LibraryItem(
                LibraryKind.Track,
                t.str("track_id") ?: return@mapNotNull null,
                t.str("track") ?: "?",
                subtitle = listOfNotNull(t.str("artist"), t.str("album")).joinToString(" · ").ifBlank { null },
                artworkId = t.str("coverid") ?: t.str("track_id"),
            )
        },
    )

    private fun JsonObject.loop(key: String): List<JsonObject> =
        (this[key] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

    private fun JsonObject.int(key: String): Int? = str(key)?.toDoubleOrNull()?.toInt()
}
