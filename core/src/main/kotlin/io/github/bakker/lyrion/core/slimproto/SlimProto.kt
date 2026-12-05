/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * Ported from Squeeze Client's SlimprotoSocket (de.maniac103.squeezeclient.service.localplayer),
 * Copyright (c) 2025 Danny Baumann, GPL-3.0-or-later. Changes: pure JVM (no Android Uri or
 * logging), device identity and host passed in, packet encoding split out for unit tests.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.slimproto

import java.io.Closeable
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.nio.ByteBuffer
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.DurationUnit
import kotlin.time.toDuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.buffer
import okio.sink
import okio.source

/** Commands LMS sends to a player over SlimProto (TCP 3483). */
sealed class CommandPacket {
    data class AudioEnable(val spdifEnable: Boolean, val dacEnable: Boolean) : CommandPacket()
    /** [volume] is the LMS volume (0..100) the gain was made from; 0 also means muted. */
    data class AudioGain(
        val digitalVolume: Boolean,
        val preamp: Int,
        val left: Float,
        val right: Float,
        val volume: Int = 0,
    ) : CommandPacket()
    data object Continue : CommandPacket()

    data class StreamStart(
        val uri: String,
        val method: String,
        val headers: Map<String, String>,
        val autoStart: Boolean,
        val directStreaming: Boolean,
        val mimeType: String?,
        val replayGain: Float,
    ) : CommandPacket()
    data class StreamPause(val pauseInterval: Duration?) : CommandPacket()
    data class StreamUnpause(val unpauseTimestamp: Duration) : CommandPacket()
    data object StreamStop : CommandPacket()
    data class StreamStatus(val timestamp: Int) : CommandPacket()
    data object StreamFlush : CommandPacket()
    data class StreamSkipAhead(val skipOverInterval: Duration) : CommandPacket()

    data class TriggerGetSetting(val type: SettingType) : CommandPacket()
    class SetSetting(val type: SettingType, val data: ByteArray) : CommandPacket() {
        override fun toString() = "SetSetting(type=$type, ${data.size} bytes)"
    }

    data class Other(val type: String, val payloadLen: Int) : CommandPacket()
}

enum class SettingType(val id: Byte) { PlayerName(0) }

/** STAT event codes a player reports back. */
sealed class StatusType(val code: String) {
    data object AudioFlushed : StatusType("STMf")
    data object AudioUnderrun : StatusType("STMu")
    data object BufferReady : StatusType("STMl")
    data object Connecting : StatusType("STMc")
    data object DecoderUnderrun : StatusType("STMd")
    data object OutputUnderrun : StatusType("STMo")
    data object StreamingFailed : StatusType("STMn")
    data object StreamingPaused : StatusType("STMp")
    data object StreamingResumed : StatusType("STMr")
    data class Timer(val timestamp: Int) : StatusType("STMt")
    data object TrackStarted : StatusType("STMs")
}

/** Snapshot of the player's state for a STAT packet. */
data class PlayerReport(
    val uptime: Duration,
    val playbackReady: Boolean,
    val playbackPosition: Duration,
    val totalBytesTransferred: Long,
    val bufferFullness: Int,
    val bufferSize: Int,
)

/** Packet encoding and decoding, without any I/O. */
object SlimProtoCodec {
    /** A stable, locally administered MAC-style id derived from [deviceId]. */
    fun playerMac(deviceId: UUID): ByteArray = ByteArray(6) { i ->
        (deviceId.leastSignificantBits shr (i * 8)).toByte()
    }.also {
        // Locally administered, unicast: never collides with a real network card.
        it[0] = ((it[0].toInt() or 0x02) and 0xFE).toByte()
    }

    fun playerId(deviceId: UUID): String = playerMac(deviceId).joinToString(":") { "%02x".format(it) }

    /** Wraps [payload] in a client-to-server frame: 4-char opcode, 4-byte length, payload. */
    fun frame(command: String, payload: ByteArray = ByteArray(0)): ByteArray {
        require(command.length == 4)
        return ByteBuffer.allocate(8 + payload.size).apply {
            put(command.toByteArray(Charsets.US_ASCII))
            putInt(payload.size)
            put(payload)
        }.array()
    }

    fun hello(deviceId: UUID, reconnect: Boolean, capabilities: List<String>): ByteArray {
        val caps = capabilities.joinToString(",").toByteArray(Charsets.US_ASCII)
        val payload = ByteBuffer.allocate(36 + caps.size).apply {
            put(12) // device id: squeezeplay-style software player
            put(1) // firmware revision
            put(playerMac(deviceId))
            putLong(deviceId.mostSignificantBits)
            putLong(deviceId.leastSignificantBits)
            putShort(if (reconnect) 0x4000 else 0) // WLAN channel list; 0x4000 = reconnect
            putLong(0) // bytes received
            putShort(0) // language
            put(caps)
        }.array()
        return frame("HELO", payload)
    }

    fun status(type: StatusType, report: PlayerReport): ByteArray {
        val payload = ByteBuffer.allocate(53).apply {
            put(type.code.toByteArray(Charsets.US_ASCII))
            put(0) // CR/LF received
            put('m'.code.toByte()) // MAS initialized
            put(0) // MAS mode
            putInt(report.bufferSize)
            putInt(report.bufferFullness)
            putLong(report.totalBytesTransferred)
            putShort(101) // signal strength: wired
            putInt(report.uptime.inWholeMilliseconds.toInt()) // jiffies
            putInt(1) // output buffer size
            putInt(if (report.playbackReady) 1 else 0) // output buffer fullness
            putInt(report.playbackPosition.inWholeSeconds.toInt())
            putShort(0) // voltage
            putInt(report.playbackPosition.inWholeMilliseconds.toInt())
            putInt(if (type is StatusType.Timer) type.timestamp else 0) // server timestamp echo
            putShort(0) // error code for STMn
        }.array()
        return frame("STAT", payload)
    }

    fun setting(type: SettingType, data: ByteArray): ByteArray = frame("SETD", byteArrayOf(type.id) + data)

    fun metadata(title: CharSequence, artworkUri: String?): ByteArray {
        val lines = listOfNotNull("StreamTitle='$title'", artworkUri?.let { "StreamUrl='$it'" })
        return frame("META", lines.joinToString("\r\n").toByteArray(Charsets.US_ASCII))
    }

    fun responseHeaders(statusLine: String, headers: List<Pair<String, String>>): ByteArray {
        val text = statusLine + "\n" + headers.joinToString("\n") { (k, v) -> "$k: $v" }
        return frame("RESP", text.toByteArray(Charsets.US_ASCII))
    }

    fun disconnect(): ByteArray = frame("DSCO", byteArrayOf(0))
    fun bye(): ByteArray = frame("BYE!")

    /**
     * Parses one server-to-client packet body (opcode + payload, without the 2-byte length).
     * [serverHost] fills in the stream host when LMS sends 0.0.0.0 ("same server").
     */
    fun parse(packet: ByteArray, serverHost: String): CommandPacket {
        val buffer = ByteBuffer.wrap(packet)
        val command = buffer.readString(4)
        return when (command) {
            "aude" -> {
                require(buffer.remaining() == 2)
                CommandPacket.AudioEnable(buffer.get() != 0.toByte(), buffer.get() != 0.toByte())
            }
            "audg" -> parseAudioGain(buffer)
            "cont" -> CommandPacket.Continue
            "setd" -> parseSetting(buffer)
            "strm" -> parseStream(buffer, serverHost)
            else -> CommandPacket.Other(command, buffer.remaining())
        }
    }

    private fun parseAudioGain(buffer: ByteBuffer): CommandPacket.AudioGain {
        require(buffer.remaining() == 18 || buffer.remaining() == 22) { "Unexpected audg length ${buffer.remaining()}" }
        val rawLeft = buffer.getInt()
        val rawRight = buffer.getInt()
        val dvc = buffer.get() != 0.toByte()
        val preamp = buffer.get().toInt() and 0xFF
        // The new-style 16.16 gains that follow are logarithmic; the old 0..128 values suit us.
        return CommandPacket.AudioGain(
            dvc,
            preamp,
            rawLeft.toFloat() / 128F,
            rawRight.toFloat() / 128F,
            volumeFromOldGain(maxOf(rawLeft, rawRight)),
        )
    }

    /**
     * LMS makes the old-style gain from its 0..100 volume with a fixed table
     * (Slim::Player::Squeezebox2::volume). This maps it back; a few low gains are shared by
     * neighbouring volumes, which then come back as the lowest of them.
     */
    fun volumeFromOldGain(gain: Int): Int {
        if (gain <= 0) return 0
        val index = OLD_GAIN_TABLE.indexOfFirst { it >= gain }
        return if (index < 0) 100 else index.coerceAtLeast(1)
    }

    private val OLD_GAIN_TABLE = intArrayOf(
        0, 1, 1, 1, 2, 2, 2, 3, 3, 4,
        5, 5, 6, 6, 7, 8, 9, 9, 10, 11,
        12, 13, 14, 15, 16, 16, 17, 18, 19, 20,
        22, 23, 24, 25, 26, 27, 28, 29, 30, 32,
        33, 34, 35, 37, 38, 39, 40, 42, 43, 44,
        46, 47, 48, 50, 51, 53, 54, 56, 57, 59,
        60, 61, 63, 65, 66, 68, 69, 71, 72, 74,
        75, 77, 79, 80, 82, 84, 85, 87, 89, 90,
        92, 94, 96, 97, 99, 101, 103, 104, 106, 108, 110,
        112, 113, 115, 117, 119, 121, 123, 125, 127, 128,
    )

    private fun parseSetting(buffer: ByteBuffer): CommandPacket {
        require(buffer.hasRemaining())
        val id = buffer.get()
        val setting = SettingType.entries.firstOrNull { it.id == id }
        return when {
            setting == null -> CommandPacket.Other("setd", buffer.remaining())
            buffer.hasRemaining() -> CommandPacket.SetSetting(setting, buffer.readArray(buffer.remaining()))
            else -> CommandPacket.TriggerGetSetting(setting)
        }
    }

    private fun parseStream(buffer: ByteBuffer, serverHost: String): CommandPacket {
        require(buffer.remaining() >= 24) { "Short strm packet" }
        val commandByte = buffer.get().toInt().toChar()
        val (autoStart, directStreaming) = when (val t = buffer.get().toInt().toChar()) {
            '0' -> false to false
            '1' -> true to false
            '2' -> false to true
            '3' -> true to true
            else -> throw IllegalArgumentException("Unexpected strm autostart $t")
        }
        val mimeType = when (val t = buffer.get().toInt().toChar()) {
            'm' -> "audio/mpeg"
            'f' -> "audio/flac"
            'o' -> "audio/ogg"
            'a' -> "audio/mp4a-latm"
            '?' -> null
            else -> if (commandByte == 's') throw IllegalArgumentException("Unexpected strm format $t") else null
        }
        buffer.skip(4) // PCM sample size, rate, channels, endianness
        buffer.skip(4) // threshold, spdif, transition period, transition type
        val flags = buffer.get().toInt()
        buffer.skip(2) // output threshold, reserved
        val replayGainOrValue = buffer.getInt()
        val port = (buffer.getShort().toInt() and 0xFFFF).let { if (it != 0) it else 9000 }
        val hostInt = buffer.getInt()
        val host = if (hostInt == 0) {
            serverHost
        } else {
            listOf(24, 16, 8, 0).joinToString(".") { ((hostInt ushr it) and 0xFF).toString() }
        }
        return when (commandByte) {
            's' -> {
                val lines = buffer.readString(buffer.remaining())
                    .split("\r\n", "\n")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                require(lines.isNotEmpty()) { "strm without HTTP request" }
                val requestParts = lines[0].split(' ')
                require(requestParts.size == 3) { "Unexpected HTTP request ${lines[0]}" }
                val headers = lines.drop(1).associate {
                    val parts = it.split(':', limit = 2)
                    parts[0].trim() to parts.getOrElse(1) { "" }.trim()
                }
                val target = requestParts[1]
                val uri = if (target.startsWith("/")) {
                    absoluteUri(target, headers["Host"] ?: host, port, useSsl = (flags and 0x20) != 0)
                } else {
                    target
                }
                CommandPacket.StreamStart(
                    uri = uri,
                    method = requestParts[0],
                    headers = headers,
                    autoStart = autoStart,
                    directStreaming = directStreaming,
                    mimeType = mimeType,
                    replayGain = replayGainOrValue.takeIf { it != 0 }?.let { it.toFloat() / 65536F } ?: 1F,
                )
            }
            'p' -> CommandPacket.StreamPause(replayGainOrValue.takeIf { it > 0 }?.toDuration(DurationUnit.MILLISECONDS))
            'u' -> CommandPacket.StreamUnpause(replayGainOrValue.toDuration(DurationUnit.MILLISECONDS))
            'q' -> CommandPacket.StreamStop
            't' -> CommandPacket.StreamStatus(replayGainOrValue)
            'f' -> CommandPacket.StreamFlush
            'a' -> CommandPacket.StreamSkipAhead(replayGainOrValue.toDuration(DurationUnit.MILLISECONDS))
            else -> throw IllegalArgumentException("Unexpected strm command $commandByte")
        }
    }

    /** Builds "http(s)://host:port/path" from the Host header (which may carry its own port). */
    fun absoluteUri(path: String, hostLine: String, fallbackPort: Int, useSsl: Boolean): String {
        val parsed = URI("dummy://${hostLine.trim()}")
        val host = requireNotNull(parsed.host) { "Missing host in request" }
        val port = parsed.port.takeIf { it > 0 } ?: fallbackPort
        val hostPart = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
        return "${if (useSsl) "https" else "http"}://$hostPart:$port$path"
    }

    private fun ByteBuffer.readArray(len: Int) = ByteArray(len).also { get(it) }
    private fun ByteBuffer.readString(len: Int) = String(readArray(len), Charsets.ISO_8859_1)
    private fun ByteBuffer.skip(count: Int) { position(position() + count) }
}

/** One SlimProto TCP connection. Server packets: 2-byte length, then opcode and payload. */
class SlimProtoConnection private constructor(private val socket: Socket) : Closeable {
    private val source = socket.source().buffer()
    private val sink = socket.sink().buffer()

    @Volatile
    private var closed = false

    /**
     * Reads the next packet body; fails with an [IOException] when the socket times out or closes.
     * The connection can be closed from another coroutine (a failed send, a route change) while a
     * read is waiting; okio then reports "closed" as an IllegalStateException, which is the same
     * lost connection and must not crash the app.
     */
    suspend fun readPacket(): ByteArray = withContext(Dispatchers.IO) {
        ioOrClosed {
            synchronized(source) {
                val len = source.readShort().toInt() and 0xFFFF
                source.readByteArray(len.toLong())
            }
        }
    }

    suspend fun write(frame: ByteArray) = withContext(Dispatchers.IO) {
        ioOrClosed {
            synchronized(sink) {
                sink.write(frame)
                sink.flush()
            }
        }
    }

    private inline fun <T> ioOrClosed(block: () -> T): T {
        if (closed) throw IOException("Connection closed")
        return try {
            block()
        } catch (e: IllegalStateException) {
            if (closed) throw IOException("Connection closed", e) else throw e
        }
    }

    override fun close() {
        closed = true
        // Closing the socket first wakes a blocked read with a SocketException.
        runCatching { socket.close() }
        runCatching { sink.close() }
        runCatching { source.close() }
    }

    companion object {
        const val PORT = 3483

        @Throws(IOException::class)
        suspend fun open(host: String, port: Int = PORT): SlimProtoConnection = withContext(Dispatchers.IO) {
            val socket = Socket()
            // LMS asks for status every few seconds, but mobile data and VPNs can stall for a while
            // without the link being dead. A short timeout made the player reconnect mid-track.
            socket.soTimeout = 30_000
            socket.keepAlive = true
            socket.connect(InetSocketAddress(host, port), 3_000)
            SlimProtoConnection(socket)
        }
    }
}
