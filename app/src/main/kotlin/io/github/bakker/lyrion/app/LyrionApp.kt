/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app

import android.app.Application
import android.util.Log
import io.github.bakker.lyrion.app.data.SettingsStore
import io.github.bakker.lyrion.app.playback.PlaybackHub
import io.github.bakker.lyrion.core.diagnostics.CrashStore
import io.github.bakker.lyrion.core.diagnostics.LogBuffer

/** App-wide log: lines go to logcat and to an in-memory buffer that feeds bug reports. */
object AppLog {
    val buffer = LogBuffer()

    fun i(tag: String, msg: String) {
        Log.i(tag, msg)
        buffer.i(tag, msg)
    }

    fun w(tag: String, msg: String, e: Throwable? = null) {
        Log.w(tag, msg, e)
        buffer.w(tag, msg, e)
    }

    fun e(tag: String, msg: String, e: Throwable? = null) {
        Log.e(tag, msg, e)
        buffer.e(tag, msg, e)
    }
}

class LyrionApp : Application() {
    lateinit var settings: SettingsStore
        private set
    lateinit var crashStore: CrashStore
        private set
    val playback = PlaybackHub()

    override fun onCreate() {
        super.onCreate()
        settings = SettingsStore(this)
        crashStore = CrashStore(filesDir.resolve("crash")).also { it.install(AppLog.buffer) }
        AppLog.i("App", "Started ${BuildConfig.VERSION_NAME} (${BuildConfig.BUILD_TYPE})")
    }
}
