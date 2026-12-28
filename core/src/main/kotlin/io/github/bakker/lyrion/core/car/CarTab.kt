/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.car

/** The top level of the library in Android Auto. */
enum class CarTab(val key: String, val title: String) {
    Random("random", "Random Releases"),
    MyMusic("mymusic", "My Music"),
    Favorites("favorites", "Favorites"),
    Players("players", "Players"),
    Downloads("downloads", "Downloads"),
    Playlists("playlists", "Playlists"),
    Libraries("libraries", "Libraries"),
    CopyQueue("copyqueue", "Copy queue from player"),
    ;

    companion object {
        /** What Android Auto shows as tabs unless it says otherwise. */
        const val MAX_TABS = 4

        /** A stored order: unknown and repeated names are dropped, missing ones added at the end. */
        fun parse(value: String?): List<CarTab> {
            val stored = value.orEmpty().split(',').mapNotNull { k -> entries.firstOrNull { it.key == k.trim() } }.distinct()
            return stored + entries.filter { it !in stored }
        }

        fun serialize(order: List<CarTab>): String = order.joinToString(",") { it.key }

        /**
         * The tabs that fit. What doesn't fit is listed in My Music, so My Music always gets a tab;
         * Downloads only does when there are any.
         */
        fun visible(order: List<CarTab>, hasDownloads: Boolean, limit: Int = MAX_TABS): List<CarTab> {
            val candidates = order.filter { it != Downloads || hasDownloads }
            val shown = candidates.take(limit.coerceAtLeast(1))
            return if (MyMusic in shown) shown else shown.dropLast(1) + MyMusic
        }
    }
}
