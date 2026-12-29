/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.car

import io.github.bakker.lyrion.core.rpc.BrowseCategory
import io.github.bakker.lyrion.core.rpc.Library
import io.github.bakker.lyrion.core.rpc.LibraryItem
import io.github.bakker.lyrion.core.rpc.LmsClient
import io.github.bakker.lyrion.core.rpc.SearchResults
import java.io.IOException
import java.text.Normalizer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/*
 * The library lists the car shows and the app doesn't, following the Android Auto support of
 * lms-material's Android app 0.11.0 (https://github.com/CDrummond/lms-material-app, MIT licence,
 * by arigit and chrober).
 */

/** Long A-Z lists cut up by letter: a car list can't be scrolled through thousands of entries. */
object Letters {
    const val DIGITS = "123"
    const val OTHER = "#"

    /** Entries shown under each letter before "Show all". */
    const val PREVIEW = 15

    /** The letter an entry is filed under: accents dropped, all digits together, the rest under #. */
    fun of(item: LibraryItem): String {
        val key = item.sortKey?.takeIf { it.isNotBlank() } ?: item.title.trim()
        if (key.isEmpty()) return OTHER
        val c = Normalizer.normalize(key, Normalizer.Form.NFD).first().uppercaseChar()
        return when (c) {
            in '0'..'9' -> DIGITS
            in 'A'..'Z' -> c.toString()
            else -> OTHER
        }
    }

    /** The letters in use with their entries: digits, A to Z, then the rest. */
    fun group(items: List<LibraryItem>): List<Pair<String, List<LibraryItem>>> {
        val groups = items.groupBy(::of)
        val order = listOf(DIGITS) + ('A'..'Z').map { it.toString() } + OTHER
        return order.mapNotNull { k -> groups[k]?.let { k to it } }
    }
}

private const val CAR_ALBUM_TAGS = "tags:alyjs"
private const val WHOLE_LIST = 25_000

/** All of a My Music category, with what is needed to file it by letter. */
suspend fun LmsClient.wholeCategory(category: BrowseCategory): List<LibraryItem> {
    val command = category.command
    val count = if (category.isWholeList) WHOLE_LIST else category.count
    val params = command.drop(1).toTypedArray()
    return when (command.first()) {
        "albums" -> Library.parseAlbums(request(null, "albums", 0, count, *params, CAR_ALBUM_TAGS))
        "works" -> Library.parseWorks(request(null, "works", 0, count, *params, "tags:s"))
        else -> Library.parseArtists(request(null, "artists", 0, count, *params, "tags:s"))
    }.items
}

/** True for the A-Z lists, which show by letter when they are long; the others have an order of their own. */
val BrowseCategory.isWholeList: Boolean
    get() = this in setOf(
        BrowseCategory.AlbumArtists, BrowseCategory.AllArtists, BrowseCategory.Releases,
        BrowseCategory.Compilations, BrowseCategory.Works,
    )

suspend fun LmsClient.recentlyPlayedAlbums(): List<LibraryItem> =
    Library.parseAlbums(request(null, "albums", 0, 100, "sort:recentlyplayed", CAR_ALBUM_TAGS)).items

/** The years that have albums, newest first. */
suspend fun LmsClient.albumYears(): List<LibraryItem> =
    Library.parseYears(request(null, "years", 0, 10_000, "hasAlbums:1")).items.sortedByDescending { it.id.toIntOrNull() ?: 0 }

suspend fun LmsClient.albumsOfYear(year: String): List<LibraryItem> =
    Library.parseAlbums(request(null, "albums", 0, 5000, "year:$year", "sort:album", CAR_ALBUM_TAGS)).items

/** An artist's albums under release type headings; one group without a heading when LMS doesn't group them. */
suspend fun LmsClient.artistAlbumsByType(artistId: String): List<Pair<String?, List<LibraryItem>>> {
    val grouped = pref("ignoreReleaseTypes") != "1" && (pref("groupArtistAlbumsByReleaseType")?.toIntOrNull() ?: 0) > 0
    val tags = if (grouped) CAR_ALBUM_TAGS + "wW" else CAR_ALBUM_TAGS
    val albums = Library.parseAlbums(request(null, "albums", 0, 5000, tags, "artist_id:$artistId", "sort:yearalbum")).items
    return if (grouped) ReleaseTypes.group(albums) else listOf(null to albums)
}

private suspend fun LmsClient.pref(name: String): String? =
    (request(null, "pref", name, "?")["_p2"] as? JsonPrimitive)?.contentOrNull

object ReleaseTypes {
    private val TITLES = linkedMapOf(
        "ALBUM" to "Albums",
        "EP" to "EPs",
        "BOXSET" to "Box Sets",
        "BESTOF" to "Best Of",
        "COMPILATION" to "Compilations",
        "SINGLE" to "Singles",
        "APPEARANCE" to "Appearances",
    )

    fun group(albums: List<LibraryItem>): List<Pair<String, List<LibraryItem>>> {
        val byType = albums.groupBy { it.releaseType ?: "ALBUM" }
        val order = TITLES.keys + (byType.keys - TITLES.keys)
        return order.mapNotNull { type ->
            byType[type]?.let { (TITLES[type] ?: type.lowercase().replaceFirstChar(Char::uppercase)) to it }
        }
    }
}

/** Albums none of whose tracks was ever played. */
object UnplayedAlbums {
    /** Tracks per request: LMS has no such list, so the play counts of all tracks are added up. */
    const val PAGE = 20_000

    /** Adds one page of tracks to [plays] (album id to number of plays); returns how many it held. */
    fun add(plays: MutableMap<String, Int>, r: JsonObject): Int {
        val tracks = (r["titles_loop"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        for (t in tracks) {
            val album = t.str("album_id") ?: continue
            plays[album] = (plays[album] ?: 0) + (t.str("playcount")?.toIntOrNull() ?: 0)
        }
        return tracks.size
    }

    /** Shuffled, but the same way all [day]: a list that changed on every look would be no use. */
    fun orderFor(day: String, ids: Collection<String>): List<String> {
        fun rank(id: String): Long {
            var z = day.hashCode() * 1_000_003L + id.hashCode()
            z = (z xor (z ushr 33)) * -0xae502812aa7333L
            z = (z xor (z ushr 33)) * -0x3b314601e57a13adL
            return z xor (z ushr 33)
        }
        return ids.sortedWith(compareBy({ rank(it) }, { it }))
    }

    internal fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }
}

/** Ids of the albums never played, or null when the library changed while reading it. */
suspend fun LmsClient.unplayedAlbumIds(pageSize: Int = UnplayedAlbums.PAGE): List<String>? {
    val plays = LinkedHashMap<String, Int>()
    var read = 0
    var total = -1
    do {
        val r = request(null, "titles", read, pageSize, "tags:Oe", "sort:sql=tracks.id")
        val count = (r["count"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: 0
        if (total >= 0 && count != total) return null
        total = count
        val got = UnplayedAlbums.add(plays, r)
        if (got == 0 && read < total) return null
        read += got
    } while (read < total)
    return plays.filterValues { it == 0 }.keys.toList()
}

/** The albums with these ids, in this order. */
suspend fun LmsClient.albumsById(ids: List<String>): List<LibraryItem> {
    if (ids.isEmpty()) return emptyList()
    val byId = Library.parseAlbums(request(null, "albums", 0, ids.size, "album_id:" + ids.joinToString(","), CAR_ALBUM_TAGS))
        .items.associateBy { it.id }
    return ids.mapNotNull { byId[it] }
}

/**
 * The list of the Rediscover Releases plugin (albums not played for long, as in its row on
 * lms-material's home screen); empty without the plugin.
 */
suspend fun LmsClient.rediscoverAlbums(): List<LibraryItem> = try {
    val library = listOfNotNull(libraryId?.takeIf { it != "-1" && it != "0" }?.let { "library_id:$it" })
    Library.parseAlbums(request(null, "rediscoverreleases", "albums", 0, 500, CAR_ALBUM_TAGS, *library.toTypedArray())).items
} catch (e: IOException) {
    // LMS answers an unknown command with an empty page.
    emptyList()
}

/** Which result a spoken request means: "play Dummy", "play Dummy by Portishead". */
object VoiceSearch {
    /** What to look up: the words themselves, and split at " by " into title and artist. */
    data class Request(val term: String, val artist: String? = null)

    fun requests(query: String): List<Request> {
        val q = query.trim()
        val by = Regex("\\s+by\\s+", RegexOption.IGNORE_CASE).findAll(q).lastOrNull()
        val split = by?.let { Request(q.substring(0, it.range.first).trim(), q.substring(it.range.last + 1).trim()) }
            ?.takeIf { it.term.isNotEmpty() && !it.artist.isNullOrEmpty() }
        // The whole first: "Stand by Me" is a title.
        return listOfNotNull(Request(q), split)
    }

    /**
     * What [query] means, looked up with [search]. "Dummy by Portishead" is a title only when
     * something is called that; its words merely turning up somewhere counts last.
     */
    suspend fun find(query: String, playlists: List<LibraryItem> = emptyList(), search: suspend (String) -> SearchResults): LibraryItem? {
        val all = requests(query)
        val whole = search(all.first().term)
        if (all.size == 1) return pick(all.first(), whole, playlists)
        return pick(all.first(), whole, playlists, named = true)
            ?: pick(all.last(), search(all.last().term), playlists)
            ?: pick(all.first(), whole, playlists)
    }

    /**
     * An exact name first (artist, playlist, album, then track), then one that starts with it,
     * otherwise, unless it has to be [named] so, the nearest thing found.
     */
    fun pick(request: Request, results: SearchResults, playlists: List<LibraryItem> = emptyList(), named: Boolean = false): LibraryItem? {
        val term = plain(request.term)
        val artist = request.artist?.let(::plain)
        fun fits(i: LibraryItem) = artist == null || plain(i.subtitle.orEmpty()).contains(artist)
        val artists = if (artist == null) results.artists else emptyList()
        val lists = if (artist == null) playlists else emptyList()
        val albums = results.albums.filter(::fits)
        val tracks = results.tracks.filter(::fits)
        val ordered = artists + lists + albums + tracks
        return ordered.firstOrNull { plain(it.title) == term }
            ?: (artists + albums + tracks).firstOrNull { plain(it.title).startsWith(term) }
            ?: if (named) null else tracks.firstOrNull() ?: albums.firstOrNull() ?: artists.firstOrNull()
    }

    /** Lower case, without accents and punctuation. */
    fun plain(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()
        .lowercase()
}

/** Ratings as LMS stores them, 0 to 100, on a button that goes round: unrated, 5, 4, 3, 2, 1, unrated. */
object Ratings {
    fun stars(rating: Int): Int = Math.round(rating.coerceIn(0, 100) / 20f)
    fun next(rating: Int): Int = stars(rating).let { if (it == 0) 5 else it - 1 }
}

/** True when the Ratings Light plugin is there to store ratings. */
suspend fun LmsClient.canRate(): Boolean =
    (request(null, "can", "ratingslight", "setrating", "?")["_can"] as? JsonPrimitive)?.contentOrNull == "1"

suspend fun LmsClient.rate(playerId: String, trackId: String, stars: Int) {
    request(playerId, "ratingslight", "setrating", "track_id:$trackId", "rating:$stars")
}
