/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.playback

import android.app.Activity
import android.app.SearchManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import io.github.bakker.lyrion.app.AppLog
import io.github.bakker.lyrion.app.ui.MainActivity
import java.util.concurrent.ExecutionException

/**
 * "Play Dummy by Portishead on LyrAMP", asked on the phone. It opens the app and hands the request
 * to [PlaybackService], as Android Auto does by itself. Google's guide
 * says some systems need this activity to exist before they send an app spoken requests.
 */
class PlayFromSearchActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent?.action == MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH) {
            AppLog.i(TAG, "Opened by a voice request")
            // The app keeps the service bound while it shows.
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            play(applicationContext, intent.getStringExtra(SearchManager.QUERY).orEmpty())
        }
        finish()
    }

    private fun play(context: Context, query: String) {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val connecting = MediaController.Builder(context, token).buildAsync()
        val main = Handler(Looper.getMainLooper())
        connecting.addListener(
            {
                try {
                    val controller = connecting.get()
                    controller.setMediaItem(searchItem(query))
                    controller.prepare()
                    controller.play()
                } catch (e: ExecutionException) {
                    AppLog.w(TAG, "Voice request failed: ${e.message}")
                }
            },
            { main.post(it) },
        )
        // Long enough for the server to answer and the music to start.
        main.postDelayed({ MediaController.releaseFuture(connecting) }, HOLD_MS)
    }

    companion object {
        private const val TAG = "PlayFromSearch"
        private const val HOLD_MS = 15_000L

        /** The request as Media3 passes on Android Auto's own; blank for just "play music". */
        fun searchItem(query: String): MediaItem = MediaItem.Builder()
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setSearchQuery(query).build())
            .build()
    }
}
