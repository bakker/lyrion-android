/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.data

import android.content.Context
import androidx.core.content.edit
import io.github.bakker.lyrion.core.model.ServerConfig

/** Persists the chosen server. Passwords stay in app-private storage and never enter bug reports. */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var server: ServerConfig?
        get() {
            val host = prefs.getString(KEY_HOST, null) ?: return null
            return ServerConfig(
                host = host,
                port = prefs.getInt(KEY_PORT, 9000),
                username = prefs.getString(KEY_USER, null),
                password = prefs.getString(KEY_PASSWORD, null),
                name = prefs.getString(KEY_NAME, null),
            )
        }
        set(value) = prefs.edit {
            if (value == null) {
                remove(KEY_HOST); remove(KEY_PORT); remove(KEY_USER); remove(KEY_PASSWORD); remove(KEY_NAME)
            } else {
                putString(KEY_HOST, value.host)
                putInt(KEY_PORT, value.port)
                putString(KEY_USER, value.username)
                putString(KEY_PASSWORD, value.password)
                putString(KEY_NAME, value.name)
            }
        }

    private companion object {
        const val KEY_HOST = "server_host"
        const val KEY_PORT = "server_port"
        const val KEY_USER = "server_user"
        const val KEY_PASSWORD = "server_password"
        const val KEY_NAME = "server_name"
    }
}
