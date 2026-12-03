/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.discovery

/** A server that answered a discovery broadcast. */
data class DiscoveredServer(
    val name: String,
    val host: String,
    val httpPort: Int,
    val version: String? = null,
    val uuid: String? = null,
)

/**
 * Encodes and decodes the LMS UDP discovery protocol (port 3483).
 *
 * The request is the byte 'e' followed by TLV entries naming the fields we want back.
 * The answer is the byte 'E' followed by TLV entries: a 4-character ASCII tag, one length byte,
 * then the value. See Slim/Networking/Discovery.pm in the LMS server source.
 */
object DiscoveryPacket {
    const val PORT = 3483

    private val REQUESTED_TAGS = listOf("IPAD", "NAME", "JSON", "VERS", "UUID")

    /** The request packet: 'e' + each tag with a zero length (meaning "please send this"). */
    fun request(): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        out.write('e'.code)
        for (tag in REQUESTED_TAGS) {
            out.write(tag.toByteArray(Charsets.US_ASCII))
            out.write(0)
        }
        return out.toByteArray()
    }

    /** Parses the TLV payload of a response. Returns null if it is not a discovery answer. */
    fun parseFields(data: ByteArray, length: Int = data.size): Map<String, String>? {
        if (length < 1 || data[0] != 'E'.code.toByte()) return null
        val fields = linkedMapOf<String, String>()
        var pos = 1
        while (pos + 5 <= length) {
            val tag = String(data, pos, 4, Charsets.US_ASCII)
            pos += 4
            val valueLength = data[pos].toInt() and 0xff
            pos += 1
            if (pos + valueLength > length) break // truncated by the server
            fields[tag] = String(data, pos, valueLength, Charsets.UTF_8)
            pos += valueLength
        }
        return fields
    }

    /**
     * Builds a [DiscoveredServer] from a response.
     * [senderHost] is the packet's source address, used when the server does not send IPAD.
     */
    fun parse(data: ByteArray, length: Int, senderHost: String): DiscoveredServer? {
        val fields = parseFields(data, length) ?: return null
        val port = fields["JSON"]?.toIntOrNull() ?: return null
        val host = fields["IPAD"]?.takeIf { it.isNotBlank() } ?: senderHost
        return DiscoveredServer(
            name = fields["NAME"]?.takeIf { it.isNotBlank() } ?: host,
            host = host,
            httpPort = port,
            version = fields["VERS"],
            uuid = fields["UUID"],
        )
    }
}
