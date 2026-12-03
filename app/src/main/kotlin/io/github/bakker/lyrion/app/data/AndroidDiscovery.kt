/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.data

import android.content.Context
import android.net.wifi.WifiManager
import io.github.bakker.lyrion.core.discovery.DiscoveredServer
import io.github.bakker.lyrion.core.discovery.ServerDiscovery

/** Runs LMS discovery while holding a multicast lock, which many devices need to receive the answers. */
class AndroidDiscovery(private val context: Context) {
    suspend fun discover(): List<DiscoveredServer> {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val lock = wifi.createMulticastLock("lyrion-discovery").apply { setReferenceCounted(false) }
        lock.acquire()
        try {
            return ServerDiscovery().discover()
        } finally {
            lock.release()
        }
    }
}
