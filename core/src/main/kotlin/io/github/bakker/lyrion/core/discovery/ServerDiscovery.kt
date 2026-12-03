/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.discovery

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Broadcasts a discovery request and collects answers until [timeoutMillis] has passed.
 *
 * On Android the caller must hold a WifiManager.MulticastLock while this runs, or many devices
 * drop the broadcast answers.
 */
class ServerDiscovery(
    private val broadcastAddress: InetAddress = InetAddress.getByName("255.255.255.255"),
    private val port: Int = DiscoveryPacket.PORT,
) {
    suspend fun discover(timeoutMillis: Long = 3000, attempts: Int = 2): List<DiscoveredServer> =
        withContext(Dispatchers.IO) {
            val found = linkedMapOf<String, DiscoveredServer>()
            DatagramSocket().use { socket ->
                socket.broadcast = true
                val request = DiscoveryPacket.request()
                val buffer = ByteArray(1500)
                val perAttempt = (timeoutMillis / attempts).coerceAtLeast(200)
                repeat(attempts) {
                    socket.send(DatagramPacket(request, request.size, broadcastAddress, port))
                    val deadline = System.currentTimeMillis() + perAttempt
                    while (true) {
                        val remaining = deadline - System.currentTimeMillis()
                        if (remaining <= 0) break
                        socket.soTimeout = remaining.toInt()
                        val packet = DatagramPacket(buffer, buffer.size)
                        try {
                            socket.receive(packet)
                        } catch (_: SocketTimeoutException) {
                            break
                        }
                        val server = DiscoveryPacket.parse(
                            packet.data,
                            packet.length,
                            packet.address.hostAddress,
                        ) ?: continue
                        found[server.uuid ?: "${server.host}:${server.httpPort}"] = server
                    }
                }
            }
            found.values.toList()
        }
}
