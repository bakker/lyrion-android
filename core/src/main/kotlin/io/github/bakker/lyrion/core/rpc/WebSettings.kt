/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.rpc

import io.github.bakker.lyrion.core.model.ServerConfig
import java.net.URLEncoder

/**
 * Addresses of LMS's own settings pages, as lms-material opens them on a phone.
 *
 * lms-material shows `/material/settings/...`: the server's settings pages served through the
 * Material Skin plugin, which gives them its theme and a phone layout. (It only uses the Default
 * skin's `settings/index.html` on screens wider than 800 px; on a phone that page stays empty.)
 * Servers without the plugin get the same pages in the Classic skin instead.
 */
object WebSettings {
    /** Primary and fallback address of the player's settings when [playerId] is set, else the server's. */
    fun urls(server: ServerConfig, playerId: String?): Pair<String, String> {
        val page = if (playerId != null) "settings/player/basic.html" else "settings/server/basic.html"
        val query = playerId?.let {
            val id = URLEncoder.encode(it, "UTF-8")
            "?player=$id&playerid=$id"
        } ?: ""
        return Pair(server.baseUrl + "material/" + page + query, server.baseUrl + "Classic/" + page + query)
    }

    /** True for an address served through the Material Skin plugin. */
    fun isMaterial(url: String): Boolean = url.contains("/material/")
}
