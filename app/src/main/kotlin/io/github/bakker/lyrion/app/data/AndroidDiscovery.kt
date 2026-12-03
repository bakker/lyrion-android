/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import io.github.bakker.lyrion.app.AppLog
import io.github.bakker.lyrion.core.discovery.DiscoveredServer
import io.github.bakker.lyrion.core.discovery.ServerDiscovery
import java.net.Inet4Address
import java.net.InetAddress

/**
 * Runs LMS discovery on every local (Wi-Fi or Ethernet) network.
 *
 * While a VPN such as Tailscale is up, Android routes 255.255.255.255 into the VPN and refuses the
 * send (EPERM, issue #7). So for each local network we bind the socket to that network and send to
 * its subnet broadcast address (for example 192.168.1.255) as well as 255.255.255.255.
 * Discovery cannot cross the VPN itself: away from home, enter the server address by hand.
 */
class AndroidDiscovery(private val context: Context) {
    suspend fun discover(): List<DiscoveredServer> {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val lock = wifi.createMulticastLock("lyrion-discovery").apply { setReferenceCounted(false) }
        lock.acquire()
        try {
            val networks = localNetworks()
            if (networks.isEmpty()) {
                AppLog.i(TAG, "No Wi-Fi or Ethernet network; trying the default route")
                return ServerDiscovery(onSendError = ::logSendError).discover()
            }
            val found = linkedMapOf<String, DiscoveredServer>()
            for ((network, targets) in networks) {
                AppLog.i(TAG, "Searching on ${targets.size} address(es) of a local network")
                val servers = ServerDiscovery(
                    targets = targets,
                    configureSocket = { network.bindSocket(it) },
                    onSendError = ::logSendError,
                ).discover()
                servers.forEach { found[it.uuid ?: "${it.host}:${it.httpPort}"] = it }
            }
            return found.values.toList()
        } finally {
            lock.release()
        }
    }

    /** Local, non-VPN networks with the broadcast addresses to try on each. */
    private fun localNetworks(): List<Pair<Network, List<InetAddress>>> {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return emptyList()
        @Suppress("DEPRECATION") // allNetworks is the simplest way to see Wi-Fi underneath an active VPN.
        val all = cm.allNetworks
        return all.mapNotNull { network ->
            val caps = cm.getNetworkCapabilities(network) ?: return@mapNotNull null
            val local = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            if (!local || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return@mapNotNull null
            val links = cm.getLinkProperties(network)?.linkAddresses.orEmpty()
            val subnetBroadcasts = links.mapNotNull { link ->
                (link.address as? Inet4Address)?.let { ServerDiscovery.subnetBroadcast(it, link.prefixLength) }
            }
            network to (subnetBroadcasts + InetAddress.getByName("255.255.255.255")).distinct()
        }
    }

    private fun logSendError(target: InetAddress, e: java.io.IOException) {
        AppLog.w(TAG, "Discovery send to ${target.hostAddress} failed: ${e.message}")
    }

    private companion object {
        const val TAG = "Discovery"
    }
}
