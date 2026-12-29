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
 * lms-material's Advanced search (js/advancedsearch-dialog.js), which the Material Skin plugin
 * runs on the server ("material-skin adv-search"): a list of fields, each with an operator and a
 * value, in lms-material's order and wording. Technical, File and Stats fields are hidden until
 * their section is ticked in the dialog's ⋮ menu.
 */
object AdvancedSearch {
    enum class Kind { Text, Range, FullRange, Date, Choice }

    enum class Section(val label: String) { Technical("Technical"), File("File"), Stats("Stats") }

    data class Op(val key: String, val label: String)

    /** One row of the dialog. [key] is the plugin's parameter name. */
    data class Field(
        val key: String,
        val label: String,
        val kind: Kind,
        val defaultOp: String,
        val section: Section? = null,
        val needsLms9: Boolean = false,
        val placeholder: String? = null,
    ) {
        val ops: List<Op> get() = when (kind) {
            Kind.Text -> TEXT_OPS
            Kind.Range, Kind.Choice -> RANGE_OPS
            Kind.FullRange -> FULL_RANGE_OPS
            Kind.Date -> DATE_OPS
        }
    }

    val TEXT_OPS = listOf(
        Op("LIKE", "contains"),
        Op("NOT LIKE", "doesn't contain"),
        Op("STARTS WITH", "starts with"),
        Op("STARTS NOT WITH", "does not start with"),
    )
    val RANGE_OPS = listOf(Op("=", "equals"), Op("<", "less than"), Op(">", "greater than"), Op("!=", "not"))
    val FULL_RANGE_OPS = listOf(
        Op("=", "equals"),
        Op("<", "less than"),
        Op(">", "greater than"),
        Op("!=", "not equal"),
        Op("BETWEEN", "in range"),
        Op("NOT BETWEEN", "not in range"),
    )
    val DATE_OPS = listOf(Op("=", "is"), Op("<", "before"), Op(">", "after"), Op("!=", "is not"))

    const val ARTIST = "contributor_namesearch"
    const val BITRATE = "bitrate"
    const val SAMPLE_RATE = "samplerate"
    const val SAMPLE_SIZE = "samplesize"

    /** The fields above and below Genre and File format, in lms-material's order. */
    val FIELDS_BEFORE_GENRE = listOf(
        Field("me_titlesearch", "Title", Kind.Text, "LIKE"),
        Field(ARTIST, "Artist", Kind.Text, "LIKE"),
        Field("me_subtitle", "Subtitle", Kind.Text, "LIKE", needsLms9 = true),
        Field("me_discsubtitle", "Set/Disc subtitle", Kind.Text, "LIKE", needsLms9 = true),
        Field("album_titlesearch", "Release", Kind.Text, "LIKE"),
        Field("work_titlesearch", "Work", Kind.Text, "LIKE", needsLms9 = true),
        Field("album_release_type", "Release type", Kind.Text, "LIKE", needsLms9 = true),
    )
    val FIELDS_AFTER_GENRE = listOf(
        Field("secs", "Duration", Kind.FullRange, ">", placeholder = "seconds"),
        Field("tracknum", "Track", Kind.Range, "="),
        Field("year", "Year", Kind.FullRange, ">"),
        Field("persistent_playcount", "Play count", Kind.FullRange, ">", Section.Stats),
        Field("persistent_rating", "Rating", Kind.FullRange, "=", Section.Stats),
        Field(BITRATE, "Bitrate", Kind.Choice, ">", Section.Technical),
        Field(SAMPLE_RATE, "Sample rate", Kind.Choice, ">", Section.Technical),
        Field(SAMPLE_SIZE, "Sample size", Kind.Choice, ">", Section.Technical),
        Field("timestamp", "Date modified", Kind.Date, "=", Section.File, placeholder = "mm/dd/yyyy"),
    )
    val FIELDS_AFTER_FORMAT = listOf(
        Field("url", "Path", Kind.Text, "LIKE", Section.File),
        Field("filesize", "File size", Kind.FullRange, ">", Section.File, placeholder = "bytes"),
        Field("comments_value", "Comment", Kind.Text, "LIKE"),
        Field("lyrics", "Lyrics", Kind.Text, "LIKE"),
    )
    val FIELDS = FIELDS_BEFORE_GENRE + FIELDS_AFTER_GENRE + FIELDS_AFTER_FORMAT

    /** Artist roles, as lms-material lists them; Artist and Album artist are ticked to start with. */
    val ROLES = listOf(1 to "Artist", 5 to "Album artist", 6 to "Track artist", 2 to "Composer", 3 to "Conductor", 4 to "Band")
    val DEFAULT_ROLES = setOf(1, 5)

    val BITRATES = listOf(0 to "any") + listOf(32, 48, 64, 96, 128, 160, 192, 224, 320).map { it to "$it kbps" }

    /** Genre: any, contains / doesn't contain [Query.genreName], or one of the server's genres. */
    const val ANY_GENRE = "-3"
    const val IN_GENRE = "-1"
    const val NOT_IN_GENRE = "-2"
    const val ANY_FORMAT = "*"

    /** One value of a field and its operator. */
    data class Criterion(val op: String, val value: String = "")

    /** What the dialog holds; kept between searches, as lms-material keeps it for its search button. */
    data class Query(
        val criteria: Map<String, Criterion> = FIELDS.associate { it.key to Criterion(it.defaultOp, if (it.kind == Kind.Choice) "0" else "") },
        val roles: Set<Int> = DEFAULT_ROLES,
        val genre: String = ANY_GENRE,
        val genreName: String = "",
        val contentType: String = ANY_FORMAT,
    ) {
        fun criterion(key: String): Criterion = criteria[key] ?: Criterion(FIELDS.first { it.key == key }.defaultOp)

        fun with(key: String, c: Criterion) = copy(criteria = criteria + (key to c))

        /** True when nothing would narrow the search. */
        val isEmpty: Boolean
            get() = FIELDS.none { f ->
                val v = criterion(f.key).value.trim()
                if (f.kind == Kind.Choice) (v.toIntOrNull() ?: 0) != 0 else v.isNotEmpty()
            } && contentType == ANY_FORMAT && genre == ANY_GENRE
    }

    /** The server's genres, file formats, sample rates and sizes, and whether it keeps statistics. */
    data class Options(
        val genres: List<Pair<String, String>> = emptyList(),
        val formats: List<Pair<String, String>> = emptyList(),
        val sampleRates: List<Pair<Int, String>> = listOf(0 to "any"),
        val sampleSizes: List<Pair<Int, String>> = listOf(0 to "any"),
        val statistics: Boolean = true,
    )

    fun parseOptions(r: JsonObject) = Options(
        genres = r.loop("genres_loop").mapNotNull { g -> (g.str("id") ?: return@mapNotNull null) to (g.str("name") ?: "?") },
        formats = r.loop("filetypes_loop").mapNotNull { f -> (f.str("id") ?: return@mapNotNull null) to (f.str("name") ?: "?") },
        sampleRates = listOf(0 to "any") + r.loop("samplerates_loop").mapNotNull { s ->
            val rate = s.str("rate")?.toIntOrNull() ?: return@mapNotNull null
            rate to String.format(java.util.Locale.ROOT, "%.1f kHz", rate / 1000.0)
        },
        sampleSizes = listOf(0 to "any") + r.loop("samplesizes_loop").mapNotNull { s ->
            val size = s.str("size")?.toIntOrNull() ?: return@mapNotNull null
            size to "$size"
        },
        statistics = r.str("statistics") == "1",
    )

    /** "material-skin adv-search" with the fields that have a value, as lms-material builds it. */
    fun command(q: Query): List<String> = buildList {
        add("material-skin")
        add("adv-search")
        FIELDS.filter { it.kind != Kind.Choice }.forEach { f ->
            val c = q.criterion(f.key)
            val v = c.value.trim()
            if (v.isNotEmpty()) {
                add("${f.key}:$v")
                add("${f.key}.op:${c.op}")
            }
        }
        FIELDS.filter { it.kind == Kind.Choice }.forEach { f ->
            val c = q.criterion(f.key)
            val v = c.value.trim().toIntOrNull() ?: 0
            if (v != 0) {
                add("${f.key}:$v")
                add("${f.key}.op:${c.op}")
            }
        }
        q.roles.sorted().forEach { add("$ARTIST.active$it:1") }
        if (q.contentType != ANY_FORMAT) add("content_type:${q.contentType}")
        when (q.genre) {
            ANY_GENRE -> Unit
            IN_GENRE, NOT_IN_GENRE -> q.genreName.trim().takeIf { it.isNotEmpty() }?.let {
                add("genre_name:$it")
                add("genre:${q.genre}")
            }
            else -> add("genre:${q.genre}")
        }
    }

    /** The answer: releases, the ids of matching works (with their albums), and tracks. */
    data class Found(val albums: List<LibraryItem>, val workIds: List<String>, val workAlbumIds: List<String>, val tracks: List<LibraryItem>)

    fun parseResults(r: JsonObject): Found {
        val works = r.loop("works_loop")
        return Found(
            albums = Library.parseAlbums(JsonObject(mapOf("albums_loop" to (r["albums_loop"] ?: JsonArray(emptyList()))))).items,
            workIds = works.mapNotNull { it.str("id") },
            workAlbumIds = works.mapNotNull { it.str("album_id") }.distinct(),
            tracks = r.loop("titles_loop").mapNotNull { t ->
                LibraryItem(
                    kind = LibraryKind.Track,
                    id = t.str("id") ?: return@mapNotNull null,
                    title = t.str("title") ?: "Unknown track",
                    subtitle = listOfNotNull(t.str("artist"), t.str("album")).joinToString(" · ").ifBlank { null },
                    artworkId = t.str("coverid"),
                    duration = t.str("duration")?.toDoubleOrNull(),
                    service = Library.service(t.str("extid")),
                    rating = t.str("rating")?.toDoubleOrNull()?.toInt(),
                    links = Library.links(t),
                )
            },
        )
    }

    private fun JsonObject.loop(key: String): List<JsonObject> = (this[key] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
}

suspend fun LmsClient.advancedSearchOptions(): AdvancedSearch.Options =
    AdvancedSearch.parseOptions(request(null, "material-skin", "adv-search-params"))

/** Runs an advanced search: releases, works (on LMS 9) and tracks, as lms-material lists them. */
suspend fun LmsClient.advancedSearch(q: AdvancedSearch.Query): SearchResults {
    val found = AdvancedSearch.parseResults(request(null, *AdvancedSearch.command(q).toTypedArray()))
    val works = if (found.workIds.isEmpty()) {
        emptyList()
    } else {
        // As lms-material: when the works can't be listed, the rest still shows.
        try {
            val params = mutableListOf<Any>("works", 0, 1000, "include_online_only_artists:1", "tags:s", "library_id:-1", "work_id:" + found.workIds.joinToString(","))
            if (found.workAlbumIds.isNotEmpty()) params += "album_id:" + found.workAlbumIds.joinToString(",")
            Library.parseWorks(request(null, *params.toTypedArray())).items
        } catch (e: java.io.IOException) {
            emptyList()
        }
    }
    return SearchResults(artists = emptyList(), albums = found.albums, tracks = found.tracks, works = works)
}
