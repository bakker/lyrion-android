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
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * Runs LMS discovery on the default route and on every local (Wi-Fi or Ethernet) network at once.
 *
 * Default route: an unbound socket sending to 255.255.255.255, like lms-material does. With
 * Tailscale up this goes into the VPN, and that is how a server is found over Tailscale when the
 * phone is away from home. On some networks Android refuses this send (EPERM, issue #7), which is
 * logged and otherwise ignored.
 *
 * Local networks: the socket is bound to that network and sends to its subnet broadcast address
 * (for example 192.168.1.255) as well as 255.255.255.255, so the home LAN is found even when the
 * default-route send is refused.
 *
 * The phone's own hotspot: Android doesn't list it as a network, so it is found among the network
 * interfaces. As lms-material's Android app 0.11.0 does, the devices on it are also asked one by one.
 */
class AndroidDiscovery(private val context: Context) {
    suspend fun discover(): List<DiscoveredServer> {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val lock = wifi.createMulticastLock("lyrion-discovery").apply { setReferenceCounted(false) }
        lock.acquire()
        try {
            val networks = localNetworks()
            AppLog.i(TAG, "Searching on the default route and ${networks.size} local network(s)")
            val results = coroutineScope {
                val viaDefault = async {
                    ServerDiscovery(onSendError = ::logSendError).discover()
                }
                val viaLocal = networks.map { (network, targets) ->
                    async {
                        ServerDiscovery(
                            targets = targets,
                            configureSocket = { network.bindSocket(it) },
                            onSendError = ::logSendError,
                            onSetupError = { e -> AppLog.w(TAG, "Could not use a local network: ${e.message}") },
                        ).discover()
                    }
                }
                val viaHotspot = hotspots(networks.flatMap { it.second }.toSet()).map { (address, targets) ->
                    async {
                        ServerDiscovery(
                            targets = targets,
                            configureSocket = { it.bind(InetSocketAddress(address, 0)) },
                            onSendError = { _, _ -> }, // one line per silent address is no help
                            onSetupError = { e -> AppLog.w(TAG, "Could not search the hotspot: ${e.message}") },
                            bound = false,
                        ).discover()
                    }
                }
                // Local answers first: at home the LAN address beats the VPN address of the same server.
                (viaLocal + viaHotspot + viaDefault).awaitAll()
            }
            val found = linkedMapOf<String, DiscoveredServer>()
            results.flatten().forEach { found.putIfAbsent(it.uuid ?: "${it.host}:${it.httpPort}", it) }
            AppLog.i(TAG, "Found ${found.size} server(s)")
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

    /** The phone's address on each network it runs itself, with the addresses to ask there. */
    private fun hotspots(covered: Set<InetAddress>): List<Pair<Inet4Address, List<InetAddress>>> = try {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp && !it.isLoopback && !it.isPointToPoint }
            .flatMap { it.interfaceAddresses }
            .mapNotNull { a ->
                val address = a.address as? Inet4Address ?: return@mapNotNull null
                val broadcast = a.broadcast ?: return@mapNotNull null
                if (!address.isSiteLocalAddress || broadcast in covered) return@mapNotNull null
                address to (listOf(broadcast) + ServerDiscovery.subnetHosts(address, a.networkPrefixLength.toInt()))
            }
    } catch (e: SocketException) {
        AppLog.w(TAG, "Could not list the network interfaces: ${e.message}")
        emptyList()
    }

    private fun logSendError(target: InetAddress, e: java.io.IOException) {
        AppLog.w(TAG, "Discovery send to ${target.hostAddress} failed: ${e.message}")
    }

    private companion object {
        const val TAG = "Discovery"
    }
}
