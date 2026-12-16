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

/** A virtual library on the server: All tracks, or a subset made by a plugin or a saved search. */
data class VirtualLibrary(val id: String, val name: String) {
    val isAll: Boolean get() = id in VirtualLibraries.ALL_IDS
}

/**
 * lms-material's "Change library" (js/browse-functions.js browseSelectVLib) and the way it narrows
 * the library lists to the chosen one (js/utils.js shouldAddLibraryId): every artists, albums,
 * tracks, genres, years, works, browselibrary and search request gets library_id, as does
 * playlistcontrol for library items.
 */
object VirtualLibraries {
    const val ALL = "-1"
    /** Before lms-material 4.6 (and older LMS) "0" meant All tracks too. */
    val ALL_IDS = setOf(ALL, "0")

    private const val SIMPLE_LIB_VIEWS = "SimpleLibraryViews "

    private val LISTS = setOf("artists", "albums", "tracks", "titles", "genres", "years", "browselibrary", "custombrowse", "works", "search")
    private val ITEM_IDS = listOf("artist_id:", "album_id:", "track_id:", "genre_id:", "year:", "playlist_id:", "work_id:")

    /** All tracks, then the server's libraries by name, as lms-material lists them. */
    fun parse(r: JsonObject): List<VirtualLibrary> {
        val libs = (r["folder_loop"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { l ->
            val id = l.str("id") ?: return@mapNotNull null
            if (id in ALL_IDS) return@mapNotNull null
            VirtualLibrary(id, (l.str("name") ?: id).removePrefix(SIMPLE_LIB_VIEWS))
        }.sortedBy { it.name.lowercase() }
        return listOf(VirtualLibrary(ALL, "All tracks")) + libs
    }

    /** [words] with library_id added where lms-material adds it; unchanged for All tracks. */
    fun withLibrary(words: List<String>, libraryId: String?): List<String> {
        if (libraryId == null || libraryId in ALL_IDS || words.isEmpty()) return words
        if (words.any { it.startsWith("library_id:") }) return words
        val narrows = when (words[0]) {
            in LISTS -> true
            "playlistcontrol" -> words.any { w -> ITEM_IDS.any { w.startsWith(it) } }
            "material-skin" -> words.getOrNull(1) == "adv-search"
            else -> false
        }
        return if (narrows) words + "library_id:$libraryId" else words
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
}

suspend fun LmsClient.virtualLibraries(): List<VirtualLibrary> = VirtualLibraries.parse(request(null, "libraries", 0, 500))

/** Removes a saved virtual library (lms-material's delete in its library chooser). */
suspend fun LmsClient.deleteVirtualLibrary(id: String) { request(null, "material-skin", "delete-vlib", "id:$id") }

/** Saves what an advanced search finds as a virtual library named [name] (lms-material's "Save as virtual library"). */
suspend fun LmsClient.saveAsVirtualLibrary(query: AdvancedSearch.Query, name: String) {
    request(null, *(AdvancedSearch.command(query) + "savelib:$name").toTypedArray())
}
