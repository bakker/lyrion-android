/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import io.github.bakker.lyrion.app.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Reports when the phone is connected to a car (Android Auto) and when that ends.
 *
 * Reads the same state as androidx.car.app's CarConnection, without that library: Android Auto
 * publishes it through the "androidx.car.app.connection" content provider and announces changes
 * with a broadcast. Runs while the app's process is alive; Android Auto starts it when it binds
 * the playback service.
 */
class CarConnectionMonitor(
    context: Context,
    private val scope: CoroutineScope,
    private val onConnectedChanged: (connected: Boolean) -> Unit,
) {
    private val appContext = context.applicationContext
    private var connected: Boolean? = null
    private var queryJob: Job? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = query()
    }

    fun start() {
        val filter = IntentFilter(ACTION_CAR_CONNECTION_UPDATED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            appContext.registerReceiver(receiver, filter)
        }
        query()
    }

    fun stop() {
        runCatching { appContext.unregisterReceiver(receiver) }
        queryJob?.cancel()
    }

    private fun query() {
        queryJob?.cancel()
        queryJob = scope.launch {
            val type = withContext(Dispatchers.IO) { readConnectionType() }
            val now = type != CONNECTION_TYPE_NOT_CONNECTED
            val before = connected
            connected = now
            if (before == now) return@launch
            AppLog.i(TAG, if (now) "Connected to a car (type $type)" else "Not connected to a car")
            // A first reading of "connected" counts: Android Auto may be what started the app.
            if (before != null || now) onConnectedChanged(now)
        }
    }

    private fun readConnectionType(): Int = try {
        appContext.contentResolver.query(PROVIDER, arrayOf(COLUMN), null, null, null)?.use { cursor ->
            val column = cursor.getColumnIndex(COLUMN)
            if (column >= 0 && cursor.moveToNext()) cursor.getInt(column) else CONNECTION_TYPE_NOT_CONNECTED
        } ?: CONNECTION_TYPE_NOT_CONNECTED
    } catch (e: RuntimeException) {
        // No Android Auto on this phone, or it refused: treat as not connected, like CarConnection.
        AppLog.w(TAG, "Could not read the car connection: ${e.message}")
        CONNECTION_TYPE_NOT_CONNECTED
    }

    private companion object {
        const val TAG = "Car"
        const val ACTION_CAR_CONNECTION_UPDATED = "androidx.car.app.connection.action.CAR_CONNECTION_UPDATED"
        const val COLUMN = "CarConnectionState"
        const val CONNECTION_TYPE_NOT_CONNECTED = 0
        val PROVIDER: Uri = Uri.Builder().scheme("content").authority("androidx.car.app.connection").build()
    }
}
