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
 * One entry of My Music as the server lists it (LMS's browse modes, which the Material Skin plugin
 * hands out with "material-skin browsemodes"): Album Artists, Releases, Genres, Years, Music
 * folder, and whatever plugins and the user's settings add. lms-material builds its My Music from
 * this list (js/browse-resp.js parseBrowseModes); so does LyrAMP.
 */
data class BrowseMode(
    val id: String,
    val title: String,
    val weight: Double,
    /** Parameters of "browselibrary items", e.g. mode:artists role_id:ALBUMARTIST. */
    val params: Map<String, String>,
) {
    /** Where lms-material groups it on My Music. */
    enum class Section { Artists, Releases, Other }

    val query: LibraryQuery? get() = LibraryQuery.of(params)

    /** Random Releases, which LyrAMP shows with the next set fetched ahead. */
    val isRandomReleases: Boolean get() = id == "myMusicRandomAlbums" || (query?.command == "albums" && params["sort"] == "random")

    val section: Section
        get() = when (query?.command) {
            "artists" -> Section.Artists
            "albums", "works" -> Section.Releases
            else -> Section.Other
        }

    /** The same list as LMS's generic menu, for modes with no list of their own (Music folder, plugins). */
    val menuCommand: SbCommand
        get() = SbCommand(listOf("browselibrary", "items"), params.map { (k, v) -> "$k:$v" } + "menu:1")

    /** Not offered inside a genre or year, as in lms-material: lists that ignore the filter, or are the filter. */
    fun fitsFilter(filter: String): Boolean {
        val genre = filter.startsWith("genre_id:")
        if (genre && (id.startsWith("myMusicGenres") || params.containsKey("genre_id"))) return false
        if (!genre && params.containsKey("year")) return false
        val unfiltered = listOf(
            "myMusicArtistsAudiobooks", "myMusicAlbumsAudiobooks", "myMusicPlaylists", "myMusicPlaylistFolder",
            "myMusicMusicFolder", "myMusicFileSystem", "myMusicTopTracks", "myMusicFlopTracks", "myMusicYears",
        )
        if (unfiltered.any { id.startsWith(it) }) return false
        if (id.startsWith("myMusicGenres")) return false
        return true
    }

    companion object {
        fun parse(r: JsonObject): List<BrowseMode> =
            (r["modes_loop"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { m ->
                val id = m.str("id") ?: return@mapNotNull null
                if (id == "myMusicSearch") return@mapNotNull null
                val params = (m["params"] as? JsonObject)?.entries?.mapNotNull { (k, v) ->
                    (v as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.let { k to it }
                }?.toMap().orEmpty()
                BrowseMode(id, m.str("text") ?: id, m.str("weight")?.toDoubleOrNull() ?: 100.0, params)
            }.sortedWith(compareBy({ it.weight }, { it.title.lowercase() }))

        private fun JsonObject.str(key: String): String? =
            (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    }
}

/**
 * A library list as a plain LMS query ("albums", "artists", "genres"...), which takes sorting and
 * tags, so it can show as covers. lms-material turns "browselibrary items mode:..." into these the
 * same way (js/browse-functions.js browseBuildCommand).
 */
data class LibraryQuery(val command: String, val params: List<String>) {
    fun with(extra: List<String>) = copy(params = params + extra.filter { e -> params.none { it.substringBefore(':') == e.substringBefore(':') } })

    companion object {
        private val DIRECT = setOf("artists", "albums", "genres", "tracks", "playlists", "works", "years")

        /** The query for a browse mode's parameters, or null when only the generic menu can show it. */
        fun of(params: Map<String, String>): LibraryQuery? {
            val raw = params["mode"] ?: return null
            val mode = when {
                raw.startsWith("myMusicArtists") -> "artists"
                raw.startsWith("myMusicAlbums") || raw in setOf("randomalbums", "vaalbums", "recentlychanged") -> "albums"
                raw.startsWith("myMusicWorks") -> "works"
                raw == "playlistFolder" -> "playlists"
                raw in DIRECT -> raw
                else -> return null
            }
            val rest = params.filterKeys { it != "mode" && it != "menu" }.map { (k, v) -> "$k:$v" }.toMutableList()
            when (raw) {
                "randomalbums" -> if (rest.none { it.startsWith("sort:") }) rest += "sort:random"
                "years" -> rest += "hasAlbums:1"
            }
            return LibraryQuery(mode, rest)
        }
    }
}

/** My Music as the server lists it; needs the Material Skin plugin (lms-material) on LMS. */
suspend fun LmsClient.browseModes(): List<BrowseMode> = BrowseMode.parse(request(null, "material-skin", "browsemodes"))

/** Runs [query]: albums, artists, works, genres, years, tracks or playlists. */
suspend fun LmsClient.query(query: LibraryQuery, count: Int = 5000): LibraryPage {
    val p = query.params
    fun has(key: String) = p.any { it.startsWith("$key:") }
    val extra = mutableListOf<String>()
    return when (query.command) {
        "albums" -> {
            if (!has("tags")) extra += ALBUM_TAGS
            if (!has("sort")) extra += if (has("artist_id")) "sort:yearalbum" else "sort:album"
            Library.parseAlbums(request(null, "albums", 0, count, *(p + extra).toTypedArray()))
        }
        "artists" -> Library.parseArtists(request(null, "artists", 0, count, *p.toTypedArray()))
        "works" -> Library.parseWorks(request(null, "works", 0, count, *p.toTypedArray()))
        "genres" -> Library.parseGenres(request(null, "genres", 0, count, *p.toTypedArray()))
        "years" -> Library.parseYears(request(null, "years", 0, count, *p.toTypedArray()))
        "playlists" -> Library.parsePlaylists(request(null, "playlists", 0, count, PLAYLIST_TAGS, *p.toTypedArray()))
        "tracks" -> {
            if (!has("tags")) extra += TRACK_TAGS
            if (!has("sort")) extra += "sort:tracknum"
            Library.parseTracks(request(null, "titles", 0, count, *(p + extra).toTypedArray()))
        }
        else -> LibraryPage(emptyList(), 0)
    }
}
