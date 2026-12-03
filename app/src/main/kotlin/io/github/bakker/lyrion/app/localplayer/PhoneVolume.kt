/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.localplayer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Build
import androidx.core.content.ContextCompat
import io.github.bakker.lyrion.app.AppLog
import kotlin.math.roundToInt

/**
 * Ties the LMS volume of the phone's own player to the phone's media volume, so there is one
 * volume: LMS changes move the phone (or Bluetooth headphones) volume, and the phone's volume
 * keys or the headphones' buttons change the LMS volume.
 */
class PhoneVolume(
    private val context: Context,
    /** Called with the new LMS volume (0..100) when the user changes the phone's media volume. */
    private val onUserChange: (Int) -> Unit,
) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val maxIndex get() = audio.getStreamMaxVolume(STREAM)
    private val minIndex get() =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) audio.getStreamMinVolume(STREAM) else 0

    /** The phone volume index we last set or saw, so our own changes aren't echoed back to LMS. */
    private var lastIndex = -1

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.getIntExtra(EXTRA_STREAM_TYPE, STREAM) != STREAM) return
            val index = audio.getStreamVolume(STREAM)
            if (index == lastIndex) return
            lastIndex = index
            onUserChange(toLms(index))
        }
    }
    private var registered = false

    /** The phone's current media volume on the LMS scale. */
    val lmsVolume: Int get() = toLms(audio.getStreamVolume(STREAM))

    fun start() {
        if (registered) return
        lastIndex = audio.getStreamVolume(STREAM)
        // A system broadcast; exported because some devices send it from a non-system process.
        // The extras are not trusted: the volume is always read back from AudioManager.
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(ACTION_VOLUME_CHANGED),
            ContextCompat.RECEIVER_EXPORTED,
        )
        registered = true
    }

    fun stop() {
        if (!registered) return
        runCatching { context.unregisterReceiver(receiver) }
        registered = false
    }

    /** Sets the phone's media volume to match LMS [volume] (0..100, 0 = muted). */
    fun applyLmsVolume(volume: Int) {
        val index = toIndex(volume)
        lastIndex = index
        if (audio.getStreamVolume(STREAM) == index) return
        try {
            audio.setStreamVolume(STREAM, index, 0)
        } catch (e: SecurityException) {
            // Do Not Disturb can block volume changes.
            AppLog.w(TAG, "Could not set the media volume: ${e.message}")
        }
    }

    /** Takes the phone's current volume as known, so it isn't reported as a user change. */
    fun markCurrentAsSeen() {
        lastIndex = audio.getStreamVolume(STREAM)
    }

    private fun toIndex(volume: Int): Int {
        if (volume <= 0) return minIndex
        val index = (volume.coerceAtMost(100) / 100f * maxIndex).roundToInt()
        // Any audible LMS volume stays audible on the phone.
        return index.coerceIn(maxOf(1, minIndex), maxIndex)
    }

    private fun toLms(index: Int): Int =
        if (maxIndex <= 0) 0 else (index * 100f / maxIndex).roundToInt().coerceIn(0, 100)

    private companion object {
        const val TAG = "PhoneVolume"
        const val STREAM = AudioManager.STREAM_MUSIC
        const val ACTION_VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"
        const val EXTRA_STREAM_TYPE = "android.media.EXTRA_VOLUME_STREAM_TYPE"
    }
}
