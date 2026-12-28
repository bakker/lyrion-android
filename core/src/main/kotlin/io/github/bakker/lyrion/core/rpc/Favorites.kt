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

/** One of LMS's favorites: a folder of them, or something to play (a radio station, album, artist...). */
data class Favorite(
    /** Its place in the favorites, e.g. "3" or "2.0"; it changes when favorites are moved. */
    val id: String,
    val name: String,
    /** Image path on the server, or a full URL. */
    val image: String?,
    val isFolder: Boolean,
    val url: String?,
) {
    /** The artist or album name when it points at one in the library (db:contributor.name=...). */
    val artistName: String? get() = dbName("contributor.name")
    val albumName: String? get() = dbName("album.title")

    private fun dbName(field: String): String? {
        val u = url?.takeIf { it.startsWith("db:") } ?: return null
        val value = u.removePrefix("db:").split('&').firstOrNull { it.startsWith("$field=") } ?: return null
        return runCatching { java.net.URLDecoder.decode(value.substringAfter('='), "UTF-8") }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    companion object {
        fun parse(r: JsonObject): List<Favorite> =
            (r["loop_loop"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { f ->
                Favorite(
                    id = f.str("id") ?: return@mapNotNull null,
                    // Episodes of a podcast have a title, not a name.
                    name = f.str("name") ?: f.str("title") ?: "?",
                    image = f.str("image") ?: f.str("icon") ?: f.str("icon-id"),
                    isFolder = (f.str("hasitems")?.toIntOrNull() ?: 0) > 0,
                    url = f.str("url"),
                )
            }

        private fun JsonObject.str(key: String): String? =
            (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.takeIf { it.isNotEmpty() }
    }
}

/** The favorites, or those in the folder [folderId]. */
suspend fun LmsClient.favorites(folderId: String? = null): List<Favorite> {
    val folder = listOfNotNull(folderId?.let { "item_id:$it" }).toTypedArray()
    return Favorite.parse(request(null, "favorites", "items", 0, 5000, *folder, "want_url:1"))
}

suspend fun LmsClient.playFavorite(playerId: String, id: String) {
    request(playerId, "favorites", "playlist", "play", "item_id:$id")
}
