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
enum class LibraryKind { Artist, Album, Track, Work, Playlist }

/** One row in a library list. [artworkId] is a cover/track id for /music/<id>/cover. */
data class LibraryItem(
    val kind: LibraryKind,
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val artworkId: String? = null,
    val duration: Double? = null,
    val trackNumber: Int? = null,
    /** For a work: the composer, which LMS needs with the work id to list its albums. */
    val composerId: String? = null,
)

data class LibraryPage(val items: List<LibraryItem>, val total: Int)

data class SearchResults(
    val artists: List<LibraryItem>,
    val albums: List<LibraryItem>,
    val tracks: List<LibraryItem>,
) {
    val isEmpty get() = artists.isEmpty() && albums.isEmpty() && tracks.isEmpty()
}

/** The entries of the "My Music" screen, each one LMS query. Needs LMS 9.1+ for the statistics sorts. */
enum class BrowseCategory(val title: String, val section: Section, internal val command: List<String>, internal val count: Int) {
    AlbumArtists("Album Artists", Section.Artists, listOf("artists", "role_id:ALBUMARTIST"), 5000),
    AllArtists("All Artists", Section.Artists, listOf("artists"), 5000),
    PopularArtists("Popular Artists", Section.Artists, listOf("artists", "sort:popular"), 100),
    NewArtists("New Artists", Section.Artists, listOf("artists", "sort:new"), 100),
    RecentlyPlayed("Recently Played", Section.Artists, listOf("artists", "sort:recentlyplayed"), 100),
    Releases("Releases", Section.Releases, listOf("albums", "sort:album"), 5000),
    RandomReleases("Random Releases", Section.Releases, listOf("albums", "sort:random"), 300),
    Compilations("Compilations", Section.Releases, listOf("albums", "compilation:1", "sort:album"), 5000),
    Works("Works", Section.Releases, listOf("works"), 5000),
    NewMusic("New Music", Section.Releases, listOf("albums", "sort:new"), 100),
    PopularAlbums("Popular Albums", Section.Releases, listOf("albums", "sort:popular"), 100),
    ;

    enum class Section(val title: String) { Artists("By Artist"), Releases("By Release") }

    /** Albums show as a cover grid; artists and works as a list. */
    val showsAlbums: Boolean get() = command.first() == "albums"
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

/** The items of one "My Music" entry. */
suspend fun LmsClient.browse(category: BrowseCategory, count: Int = category.count): LibraryPage {
    val name = category.command.first()
    val params = mutableListOf<Any>(name, 0, count)
    params.addAll(category.command.drop(1))
    return when (name) {
        "albums" -> Library.parseAlbums(request(null, *(params + "tags:alyj").toTypedArray()))
        "works" -> Library.parseWorks(request(null, *params.toTypedArray()))
        else -> Library.parseArtists(request(null, *params.toTypedArray()))
    }
}

/** The albums a work is on. */
suspend fun LmsClient.workAlbums(work: LibraryItem): LibraryPage {
    val params = mutableListOf<Any>("albums", 0, 1000, "tags:alyj", "work_id:${work.id}", "sort:yearalbum")
    work.composerId?.let { params += "composer_id:$it" }
    return Library.parseAlbums(request(null, *params.toTypedArray()))
}

suspend fun LmsClient.albumTracks(albumId: String): LibraryPage =
    Library.parseTracks(request(null, "titles", 0, 1000, "album_id:$albumId", "sort:tracknum", "tags:adtcJ"))

/** Saved playlists, as lms-material's My Music > Playlists. */
suspend fun LmsClient.playlists(): LibraryPage =
    Library.parsePlaylists(request(null, "playlists", 0, 5000, "tags:u"))

/** The tracks of a saved playlist, in order. */
suspend fun LmsClient.playlistTracks(playlistId: String): LibraryPage =
    Library.parseTracks(request(null, "playlists", "tracks", 0, 5000, "playlist_id:$playlistId", "tags:adtcJ"), "playlisttracks_loop")

suspend fun LmsClient.search(term: String, perKind: Int = 30): SearchResults =
    Library.parseSearch(request(null, "search", 0, perKind, "term:$term", "extended:1"))

/** Plays, appends or inserts an artist, album or track on [playerId]. */
suspend fun LmsClient.queueItem(playerId: String, item: LibraryItem, action: QueueAction) {
    val key = when (item.kind) {
        LibraryKind.Artist -> "artist_id"
        LibraryKind.Album -> "album_id"
        LibraryKind.Track -> "track_id"
        LibraryKind.Work -> "work_id"
        LibraryKind.Playlist -> "playlist_id"
    }
    val params = mutableListOf<Any>("playlistcontrol", "cmd:${action.command}", "$key:${item.id}")
    item.composerId?.let { params += "composer_id:$it" }
    request(playerId, *params.toTypedArray())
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

    fun parsePlaylists(r: JsonObject) = LibraryPage(
        items = r.loop("playlists_loop").mapNotNull { p ->
            LibraryItem(LibraryKind.Playlist, p.str("id") ?: return@mapNotNull null, p.str("playlist") ?: "Unknown playlist")
        },
        total = r.int("count") ?: 0,
    )

    fun parseTracks(r: JsonObject, loop: String = "titles_loop") = LibraryPage(
        items = r.loop(loop).mapNotNull { t ->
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

    fun parseWorks(r: JsonObject) = LibraryPage(
        items = r.loop("works_loop").mapNotNull { w ->
            LibraryItem(
                kind = LibraryKind.Work,
                id = w.str("work_id") ?: return@mapNotNull null,
                title = w.str("work") ?: "Unknown work",
                subtitle = w.str("composer"),
                artworkId = w.str("artwork_track_id"),
                composerId = w.str("composer_id"),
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
