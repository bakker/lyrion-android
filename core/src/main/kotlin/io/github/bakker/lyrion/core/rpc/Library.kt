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
enum class LibraryKind { Artist, Album, Track, Work, Playlist, Genre, Year }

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
    /** The online service an album or track comes from (the part of its extid before ':', e.g. "spotify"). */
    val service: String? = null,
    /** For an album: its number of discs, and of works/groupings/performances (see [grouping]). */
    val discCount: Int? = null,
    val groupCount: Int? = null,
    /** False when a work or grouping comes back after another one on the album. */
    val contiguousGroups: Boolean = true,
    /** Listed as one of the albums of a work. */
    val ofWork: Boolean = false,
    /** What LMS sorts it by (tag s), for the letters of a long list. */
    val sortKey: String? = null,
    /** An album's release type (tag W), e.g. "ALBUM", "EP", "SINGLE". */
    val releaseType: String? = null,
    /** For a track: the album with its year, and the lines [TrackText] makes. */
    val album: String? = null,
    val techInfo: String? = null,
    val credits: String? = null,
    val disc: Int? = null,
    /** 0 to 100, as LMS stores it. */
    val rating: Int? = null,
    val links: TrackLinks? = null,
    /** An album's id at its online service, e.g. "spotify:album:xyz". */
    val extId: String? = null,
    /** For a playlist: its address, and whether it belongs to an online service, so it can't be changed. */
    val url: String? = null,
    val remote: Boolean = false,
) {
    /** lms-material's badge for this album; [groupDiscs] is LMS's "group discs" preference ([LmsClient.groupDiscs]). */
    fun grouping(groupDiscs: Boolean): AlbumGrouping =
        if (kind != LibraryKind.Album) AlbumGrouping.None
        else AlbumGrouping.of(discCount, groupCount, contiguousGroups, groupDiscs, ofWork)
}

/** What "Go to artist" and "Go to release" of a track or album open. */
data class TrackLinks(val artistId: String?, val artist: String?, val albumId: String?, val album: String?)

/**
 * lms-material's album badge (its albumGroupingType in js/utils.js): albums whose tracks fall into
 * several works/groupings, as classical albums often do, or that span several discs.
 */
enum class AlbumGrouping {
    None,

    /** More than one work, grouping or performance, each in one stretch (lms-material's group-multi). */
    Groups,

    /** More than one disc, when LMS groups discs into one album (lms-material's album-multi). */
    Discs,
    ;

    companion object {
        /** [inWork]: the albums of one work, which lms-material always shows as grouped. */
        fun of(discCount: Int?, groupCount: Int?, contiguousGroups: Boolean, groupDiscs: Boolean, inWork: Boolean = false): AlbumGrouping {
            val multiDisc = groupDiscs && (discCount ?: 0) > 1
            val multiGroup = inWork || ((groupCount ?: 0) > 1 && contiguousGroups)
            return when {
                multiGroup -> Groups
                multiDisc -> Discs
                else -> None
            }
        }
    }
}

/** What lms-material asks for per album: q disc count, 2 group count, E external (service) id, S artist id. */
internal const val ALBUM_TAGS = "tags:alyjq2ES"

/** What a track in a list is shown with. */
internal const val TRACK_TAGS = "tags:aAdtcJElyiRse" + TrackText.TAGS

/** u address, x whether it is remote, E its id at an online service. */
internal const val PLAYLIST_TAGS = "tags:uxE"

data class LibraryPage(val items: List<LibraryItem>, val total: Int)

data class SearchResults(
    val artists: List<LibraryItem>,
    val albums: List<LibraryItem>,
    val tracks: List<LibraryItem>,
    /** Works, from Advanced search (LMS 9). */
    val works: List<LibraryItem> = emptyList(),
) {
    val isEmpty get() = artists.isEmpty() && albums.isEmpty() && tracks.isEmpty() && works.isEmpty()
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

/**
 * Albums, optionally only those of [artistId], sorted by artist then year for an artist, by name
 * otherwise. [filters] narrow them further, e.g. genre_id:3 when the artist was picked in a genre.
 */
suspend fun LmsClient.albums(artistId: String? = null, start: Int = 0, count: Int = 5000, filters: List<String> = emptyList()): LibraryPage {
    val params = mutableListOf<Any>("albums", start, count, ALBUM_TAGS)
    params.addAll(filters)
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
        "albums" -> Library.parseAlbums(request(null, *(params + ALBUM_TAGS).toTypedArray()))
        "works" -> Library.parseWorks(request(null, *params.toTypedArray()))
        else -> Library.parseArtists(request(null, *params.toTypedArray()))
    }
}

/** The albums a work is on. */
suspend fun LmsClient.workAlbums(work: LibraryItem): LibraryPage {
    val params = mutableListOf<Any>("albums", 0, 1000, ALBUM_TAGS, "work_id:${work.id}", "sort:yearalbum")
    work.composerId?.let { params += "composer_id:$it" }
    return Library.parseAlbums(request(null, *params.toTypedArray()), ofWork = true)
}

suspend fun LmsClient.albumTracks(albumId: String): LibraryPage =
    Library.parseTracks(request(null, "titles", 0, 1000, "album_id:$albumId", "sort:tracknum", TRACK_TAGS))

/** Saved playlists, as lms-material's My Music > Playlists. */
suspend fun LmsClient.playlists(): LibraryPage =
    Library.parsePlaylists(request(null, "playlists", 0, 5000, PLAYLIST_TAGS))

/** The tracks of a saved playlist, in order. */
suspend fun LmsClient.playlistTracks(playlistId: String): LibraryPage =
    Library.parseTracks(request(null, "playlists", "tracks", 0, 5000, "playlist_id:$playlistId", TRACK_TAGS), "playlisttracks_loop")

/**
 * LMS's "group discs" preference: only then are a multi-disc album's discs one album, and only
 * then does lms-material badge it as multi-disc.
 */
suspend fun LmsClient.groupDiscs(): Boolean =
    (request(null, "pref", "groupdiscs", "?")["_p2"] as? JsonPrimitive)?.contentOrNull == "1"

/**
 * One search per kind, as lms-material's (js/search-field.js): LMS's own "search" command answers
 * without the artist of an album or track. Best match first.
 */
suspend fun LmsClient.search(term: String, perKind: Int = 30): SearchResults = SearchResults(
    artists = Library.parseArtists(request(null, "artists", 0, perKind, "search:$term")).items,
    albums = Library.parseAlbums(request(null, "albums", 0, perKind, ALBUM_TAGS, "search:$term")).items,
    tracks = Library.parseTracks(request(null, "titles", 0, perKind, TRACK_TAGS, "search:$term")).items
        .map { t -> t.copy(subtitle = listOfNotNull(t.subtitle, t.album).joinToString(" · ").ifBlank { null }, trackNumber = null) },
)

/** The works a search finds (LMS 9). */
suspend fun LmsClient.searchWorks(term: String, count: Int): List<LibraryItem> =
    Library.parseWorks(request(null, "works", 0, count, "search:$term")).items

/** The parameter LMS takes the id of such an item in. */
private fun idKey(kind: LibraryKind) = when (kind) {
    LibraryKind.Artist -> "artist_id"
    LibraryKind.Album -> "album_id"
    LibraryKind.Track -> "track_id"
    LibraryKind.Work -> "work_id"
    LibraryKind.Playlist -> "playlist_id"
    LibraryKind.Genre -> "genre_id"
    LibraryKind.Year -> "year"
}

/** Plays, appends or inserts an artist, album or track on [playerId]. */
suspend fun LmsClient.queueItem(playerId: String, item: LibraryItem, action: QueueAction) {
    val params = mutableListOf<Any>("playlistcontrol", "cmd:${action.command}", "${idKey(item.kind)}:${item.id}")
    item.composerId?.let { params += "composer_id:$it" }
    request(playerId, *params.toTypedArray())
}

/**
 * Replaces the queue with an album or playlist and starts at [trackId] ([index] in the list), as
 * lms-material does when a track in one is tapped. The library is always named: without it LMS
 * filters by the player's own library view, which may not be the list the user sees. [discOnly]
 * takes only the disc of an album that the track is on.
 */
suspend fun LmsClient.playFrom(playerId: String, item: LibraryItem, index: Int, trackId: String?, discOnly: Boolean = false) {
    val library = "library_id:" + (libraryId ?: VirtualLibraries.ALL)
    if (item.kind == LibraryKind.Album) {
        // By track id, so the order is exactly that of the list.
        val tracks = albumTracks(item.id).items
        val disc = tracks.firstOrNull { it.id == trackId }?.disc
        val ids = tracks.filter { !discOnly || it.disc == disc }.map { it.id }
        val at = ids.indexOf(trackId).takeIf { it >= 0 } ?: index
        request(playerId, "playlistcontrol", "cmd:load", "track_id:" + ids.joinToString(","), "play_index:$at", library)
    } else {
        request(playerId, "playlistcontrol", "cmd:load", "playlist_id:${item.id}", "play_index:$index", library)
    }
}

/** Plays or appends the tracks [ids] in order; [shuffle] turns the player's shuffle on first. */
suspend fun LmsClient.queueTracks(playerId: String, ids: List<String>, play: Boolean, shuffle: Boolean = false) {
    if (shuffle) request(playerId, "playlist", "shuffle", 1)
    QueueCopy.addCommands(ids.map { QueueCopy.Entry(it, "") }).forEachIndexed { i, command ->
        request(playerId, *(if (play && i == 0) command.map { if (it == "cmd:add") "cmd:load" else it } else command).toTypedArray())
    }
}

/**
 * Removes tracks from a saved playlist: [tracks] are their places in it with their ids. LMS removes
 * by place only, so nothing is removed when the playlist is no longer the one the user saw.
 */
suspend fun LmsClient.removeFromPlaylist(playlistId: String, tracks: Map<Int, String>) {
    val now = playlistTracks(playlistId).items
    if (tracks.any { (index, id) -> now.getOrNull(index)?.id != id }) throw java.io.IOException("the playlist was changed meanwhile")
    // From the end, so the places of the others stay the same.
    tracks.keys.sortedDescending().forEach { request(null, "playlists", "edit", "cmd:delete", "playlist_id:$playlistId", "index:$it") }
}

/** Plays or appends albums, artists, playlists..., one after the other; [shuffle] as in [queueTracks]. */
suspend fun LmsClient.queueInTurn(playerId: String, items: List<LibraryItem>, play: Boolean, shuffle: Boolean = false) {
    if (shuffle) request(playerId, "playlist", "shuffle", 1)
    items.forEachIndexed { i, item -> queueItem(playerId, item, if (play && i == 0) QueueAction.Play else QueueAction.Add) }
}

/**
 * lms-material's "Append random release to queue": one release of an artist, genre or year.
 * [filters] as in [albums]. Returns its title, or null when there is none.
 */
suspend fun LmsClient.queueRandomRelease(playerId: String, of: LibraryItem, filters: List<String> = emptyList()): String? {
    val query = listOf<Any>("albums", 0, 1, ALBUM_TAGS, "${idKey(of.kind)}:${of.id}", "sort:random") + filters
    val album = Library.parseAlbums(request(null, *query.toTypedArray())).items.firstOrNull() ?: return null
    queueItem(playerId, album, QueueAction.Add)
    return album.title
}

/** lms-material's "More": LMS's own list of an item's details and what plugins add; null where it has none. */
fun itemMore(item: LibraryItem): SbCommand? {
    val command = when (item.kind) {
        LibraryKind.Artist -> "artistinfo"
        LibraryKind.Album -> "albuminfo"
        LibraryKind.Track -> "trackinfo"
        LibraryKind.Genre -> "genreinfo"
        LibraryKind.Year -> "yearinfo"
        LibraryKind.Playlist -> if (item.remote) return null else "playlistinfo"
        LibraryKind.Work -> return null
    }
    return SbCommand(listOf(command, "items"), listOf("${idKey(item.kind)}:${item.id}", "menu:1"))
}

/**
 * How lms-material names an item in Favorites: by title and artist, as ids change with a rescan.
 * Null for what can't be one.
 */
fun favoriteUrl(item: LibraryItem): String? {
    val name = encodeUriComponent(item.title)
    return when (item.kind) {
        LibraryKind.Album -> item.extId
            ?: ("db:album.title=$name" + item.links?.artist?.let { "&contributor.name=" + encodeUriComponent(it) }.orEmpty())
        LibraryKind.Artist -> "db:contributor.name=$name"
        LibraryKind.Genre -> "db:genre.name=$name"
        LibraryKind.Year -> "db:year.id=${item.id}"
        LibraryKind.Work -> item.subtitle?.let { "db:work.title=$name&composer.name=" + encodeUriComponent(it) }
        LibraryKind.Playlist -> item.url
        LibraryKind.Track -> null
    }
}

/** JavaScript's encodeURIComponent, so the address is the one lms-material stores and looks for. */
private fun encodeUriComponent(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")
    .replace("+", "%20").replace("%21", "!").replace("%27", "'").replace("%28", "(").replace("%29", ")").replace("%7E", "~")

suspend fun LmsClient.isFavorite(url: String): Boolean =
    (request(null, "favorites", "exists", url)["exists"] as? JsonPrimitive)?.contentOrNull == "1"

/** Adds [item] to Favorites or takes it out, as lms-material does. */
suspend fun LmsClient.setFavorite(item: LibraryItem, on: Boolean) {
    val url = favoriteUrl(item) ?: return
    if (!on) {
        request(null, "favorites", "delete", "url:$url")
    } else if (!isFavorite(url)) {
        val icon = when (item.kind) {
            LibraryKind.Genre -> "icon:html/images/genres.png"
            LibraryKind.Year -> "icon:html/images/years.png"
            LibraryKind.Playlist -> "icon:html/images/playlists.png"
            else -> item.artworkId?.let { "icon:music/$it/cover" }
        }
        val title = if (item.kind == LibraryKind.Work) "${item.subtitle}: ${item.title}" else item.title
        request(null, *listOfNotNull("favorites", "add", "url:$url", "title:$title", "type:audio", "hasitems:1", icon).toTypedArray())
    }
}

object Library {
    /** Cover URL for an [LibraryItem.artworkId], resized by the server. */
    fun coverUrl(config: ServerConfig, artworkId: String, size: Int = 150): String =
        config.baseUrl + "music/$artworkId/cover_${size}x${size}_o"

    fun parseArtists(r: JsonObject) = LibraryPage(
        items = r.loop("artists_loop").mapNotNull { a ->
            LibraryItem(
                LibraryKind.Artist,
                a.str("id") ?: return@mapNotNull null,
                a.str("artist") ?: "Unknown artist",
                sortKey = a.str("textkey"),
            )
        },
        total = r.int("count") ?: 0,
    )

    fun parseAlbums(r: JsonObject, ofWork: Boolean = false) = LibraryPage(
        items = r.loop("albums_loop").mapNotNull { a ->
            val year = a.str("year")?.takeIf { it != "0" && it.isNotBlank() }
            LibraryItem(
                kind = LibraryKind.Album,
                id = a.str("id") ?: return@mapNotNull null,
                title = a.str("album") ?: "Unknown album",
                subtitle = listOfNotNull(a.str("artist"), year).joinToString(" · ").ifBlank { null },
                artworkId = a.str("artwork_track_id"),
                service = service(a.str("extid")),
                discCount = a.int("disccount"),
                groupCount = a.int("group_count"),
                contiguousGroups = a.str("contiguous_groups") != "0",
                ofWork = ofWork,
                sortKey = a.str("textkey"),
                releaseType = when {
                    // As lms-material: a compilation LMS knows as a plain album counts as a compilation.
                    a.str("compilation") == "1" && (a.str("release_type") ?: "ALBUM").equals("ALBUM", true) -> "COMPILATION"
                    else -> a.str("release_type")?.uppercase()
                },
                links = links(a),
                extId = a.str("extid"),
            )
        },
        total = r.int("count") ?: 0,
    )

    fun parseGenres(r: JsonObject) = LibraryPage(
        items = r.loop("genres_loop").mapNotNull { g ->
            LibraryItem(LibraryKind.Genre, g.str("id") ?: return@mapNotNull null, g.str("genre") ?: "Unknown genre")
        },
        total = r.int("count") ?: 0,
    )

    fun parseYears(r: JsonObject) = LibraryPage(
        items = r.loop("years_loop").mapNotNull { y ->
            val year = y.str("year") ?: return@mapNotNull null
            LibraryItem(LibraryKind.Year, year, if (year == "0") "Unknown" else year)
        },
        total = r.int("count") ?: 0,
    )

    fun parsePlaylists(r: JsonObject) = LibraryPage(
        items = r.loop("playlists_loop").mapNotNull { p ->
            LibraryItem(
                LibraryKind.Playlist,
                p.str("id") ?: return@mapNotNull null,
                p.str("playlist") ?: "Unknown playlist",
                url = p.str("url"),
                // As lms-material: these can't be renamed, changed or deleted.
                remote = p.str("remote") == "1" || p.str("extid") != null,
            )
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
                service = service(t.str("extid")),
                album = TrackText.album(t),
                techInfo = TrackText.techInfo(t),
                credits = TrackText.credits(t),
                disc = t.int("disc"),
                rating = t.int("rating"),
                links = links(t),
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
                sortKey = w.str("textkey"),
            )
        },
        total = r.int("count") ?: 0,
    )

    internal fun links(t: JsonObject): TrackLinks? =
        TrackLinks(t.str("artist_id"), t.str("artist"), t.str("album_id"), t.str("album")).takeIf { it.artistId != null || it.albumId != null }

    /** "spotify:album:xyz" -> "spotify", as lms-material's getEmblem reads an extid. */
    fun service(extid: String?): String? = extid?.substringBefore(':')?.takeIf { it.isNotBlank() }

    private fun JsonObject.loop(key: String): List<JsonObject> =
        (this[key] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

    private fun JsonObject.int(key: String): Int? = str(key)?.toDoubleOrNull()?.toInt()
}
