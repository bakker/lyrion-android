/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.playback

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import io.github.bakker.lyrion.app.AppLog

/**
 * Reports when a phone call starts (ringing or answered) and ends.
 * From Android 12 this needs the READ_PHONE_STATE permission ("Phone").
 */
class CallMonitor(context: Context, private val onInCallChanged: (Boolean) -> Unit) {
    private val appContext = context.applicationContext
    private val telephony = appContext.getSystemService(TelephonyManager::class.java)
    private var registration: Any? = null

    val isRunning: Boolean get() = registration != null

    fun start() {
        if (registration != null || telephony == null || !hasPermission(appContext)) return
        try {
            registration = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ModernCallback().also { telephony.registerTelephonyCallback(appContext.mainExecutor, it) }
            } else {
                legacyListener().also {
                    @Suppress("DEPRECATION")
                    telephony.listen(it, PhoneStateListener.LISTEN_CALL_STATE)
                }
            }
            AppLog.i(TAG, "Watching phone calls")
        } catch (e: SecurityException) {
            AppLog.w(TAG, "Not allowed to watch phone calls: ${e.message}")
        }
    }

    fun stop() {
        val r = registration ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && r is TelephonyCallback) {
            telephony?.unregisterTelephonyCallback(r)
        } else if (r is PhoneStateListener) {
            @Suppress("DEPRECATION")
            telephony?.listen(r, PhoneStateListener.LISTEN_NONE)
        }
        registration = null
        AppLog.i(TAG, "Stopped watching phone calls")
    }

    private fun onState(state: Int) {
        onInCallChanged(state == TelephonyManager.CALL_STATE_RINGING || state == TelephonyManager.CALL_STATE_OFFHOOK)
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private inner class ModernCallback : TelephonyCallback(), TelephonyCallback.CallStateListener {
        override fun onCallStateChanged(state: Int) = onState(state)
    }

    @Suppress("DEPRECATION")
    private fun legacyListener() = object : PhoneStateListener() {
        @Deprecated("Deprecated in Java")
        override fun onCallStateChanged(state: Int, phoneNumber: String?) = onState(state)
    }

    companion object {
        private const val TAG = "Calls"

        /** Below Android 12 call state needs no permission. */
        fun hasPermission(context: Context): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
    }
}
