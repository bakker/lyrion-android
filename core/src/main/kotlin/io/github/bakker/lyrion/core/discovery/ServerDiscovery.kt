/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.discovery

import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.SocketTimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Broadcasts a discovery request and collects answers until the timeout has passed.
 *
 * [targets] are the broadcast addresses to send to. Sending to 255.255.255.255 is refused on
 * Android while a VPN such as Tailscale is up (EPERM), so callers should pass the subnet broadcast
 * address of the Wi-Fi network and bind the socket to that network in [configureSocket].
 * A failed send to one target is logged through [onSendError] and does not stop the others.
 * If [configureSocket] fails (for example Network.bindSocket refused with EPERM), the failure goes
 * to [onSetupError] and this search returns nothing instead of throwing.
 *
 * On Android the caller must also hold a WifiManager.MulticastLock while this runs.
 */
class ServerDiscovery(
    private val targets: List<InetAddress> = listOf(InetAddress.getByName("255.255.255.255")),
    private val port: Int = DiscoveryPacket.PORT,
    private val configureSocket: (DatagramSocket) -> Unit = {},
    private val onSendError: (InetAddress, IOException) -> Unit = { _, _ -> },
    private val onSetupError: (IOException) -> Unit = {},
    /** False when [configureSocket] binds the socket to an address itself. */
    private val bound: Boolean = true,
) {
    suspend fun discover(timeoutMillis: Long = 3000, attempts: Int = 2): List<DiscoveredServer> =
        withContext(Dispatchers.IO) {
            val found = linkedMapOf<String, DiscoveredServer>()
            (if (bound) DatagramSocket() else DatagramSocket(null)).use { socket ->
                try {
                    configureSocket(socket)
                } catch (e: IOException) {
                    onSetupError(e)
                    return@withContext emptyList()
                }
                socket.broadcast = true
                val request = DiscoveryPacket.request()
                val buffer = ByteArray(1500)
                val perAttempt = (timeoutMillis / attempts).coerceAtLeast(200)
                repeat(attempts) {
                    var sent = 0
                    for (target in targets) {
                        try {
                            socket.send(DatagramPacket(request, request.size, target, port))
                            sent++
                        } catch (e: IOException) {
                            onSendError(target, e)
                        }
                    }
                    if (sent == 0) return@repeat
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

    companion object {
        /** The directed broadcast address of [address]/[prefixLength], e.g. 192.168.1.20/24 -> 192.168.1.255. */
        fun subnetBroadcast(address: Inet4Address, prefixLength: Int): Inet4Address {
            require(prefixLength in 0..32)
            val ip = address.address.fold(0) { acc, b -> (acc shl 8) or (b.toInt() and 0xff) }
            val mask = if (prefixLength == 0) 0 else -1 shl (32 - prefixLength)
            val broadcast = ip or mask.inv()
            val bytes = ByteArray(4) { i -> (broadcast ushr (24 - 8 * i)).toByte() }
            return InetAddress.getByAddress(bytes) as Inet4Address
        }

        /**
         * The other addresses of a small network ([prefixLength] 24 to 30), to ask one by one: some
         * phones don't deliver broadcasts to the devices on their own hotspot. Empty for larger ones.
         */
        fun subnetHosts(address: Inet4Address, prefixLength: Int): List<Inet4Address> {
            if (prefixLength !in 24..30) return emptyList()
            val ip = address.address.fold(0) { acc, b -> (acc shl 8) or (b.toInt() and 0xff) }
            val mask = -1 shl (32 - prefixLength)
            return ((ip and mask) + 1 until (ip or mask.inv())).filter { it != ip }.map { host ->
                InetAddress.getByAddress(ByteArray(4) { i -> (host ushr (24 - 8 * i)).toByte() }) as Inet4Address
            }
        }
    }
}
