package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.slimproto.CommandPacket
import io.github.bakker.lyrion.core.slimproto.PlayerReport
import io.github.bakker.lyrion.core.slimproto.SettingType
import io.github.bakker.lyrion.core.slimproto.SlimProtoCodec
import io.github.bakker.lyrion.core.slimproto.SlimProtoConnection
import io.github.bakker.lyrion.core.slimproto.StatusType
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.ByteBuffer
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SlimProtoTest {
    private val deviceId = UUID.fromString("12345678-9abc-def0-1122-334455667788")

    /** Builds a strm packet body as LMS does (opcode + 24 fixed bytes + HTTP request). */
    private fun strm(
        command: Char,
        autostart: Char = '1',
        format: Char = 'f',
        value: Int = 0,
        port: Int = 9000,
        ip: Int = 0,
        flags: Int = 0,
        request: String = "",
    ): ByteArray = ByteBuffer.allocate(4 + 24 + request.length).apply {
        put("strm".toByteArray())
        put(command.code.toByte()); put(autostart.code.toByte()); put(format.code.toByte())
        put("1".toByteArray()); put("3".toByteArray()); put("2".toByteArray()); put("1".toByteArray())
        put(255.toByte()); put(0); put(10); put('0'.code.toByte())
        put(flags.toByte())
        put(0); put(0)
        putInt(value)
        putShort(port.toShort())
        putInt(ip)
        put(request.toByteArray(Charsets.US_ASCII))
    }.array()

    @Test
    fun parsesStreamStartWithHostHeader() {
        val packet = strm(
            's',
            request = "GET /stream.mp3?player=aa:bb HTTP/1.0\r\nHost: 100.70.219.127:9000\r\nIcy-MetaData: 1\r\n\r\n",
        )
        val start = SlimProtoCodec.parse(packet, "m910q") as CommandPacket.StreamStart
        assertEquals("http://100.70.219.127:9000/stream.mp3?player=aa:bb", start.uri)
        assertEquals("audio/flac", start.mimeType)
        assertTrue(start.autoStart)
        assertEquals("1", start.headers["Icy-MetaData"])
        assertEquals(1F, start.replayGain)
    }

    @Test
    fun streamWithoutHostHeaderUsesServerIpOrSlimProtoHost() {
        val request = "GET /stream.mp3 HTTP/1.0\r\n\r\n"
        val viaIp = SlimProtoCodec.parse(strm('s', ip = (192 shl 24) or (168 shl 16) or (1 shl 8) or 20, port = 9002, request = request), "x")
        assertEquals("http://192.168.1.20:9002/stream.mp3", (viaIp as CommandPacket.StreamStart).uri)
        val sameServer = SlimProtoCodec.parse(strm('s', request = request), "m910q")
        assertEquals("http://m910q:9000/stream.mp3", (sameServer as CommandPacket.StreamStart).uri)
    }

    @Test
    fun parsesOtherStreamCommandsAndReplayGain() {
        assertEquals(CommandPacket.StreamStop, SlimProtoCodec.parse(strm('q', format = '?'), "h"))
        assertEquals(CommandPacket.StreamStatus(1234), SlimProtoCodec.parse(strm('t', format = '?', value = 1234), "h"))
        assertEquals(CommandPacket.StreamPause(null), SlimProtoCodec.parse(strm('p', format = '?'), "h"))
        assertEquals(CommandPacket.StreamUnpause(500.milliseconds), SlimProtoCodec.parse(strm('u', format = '?', value = 500), "h"))
        val withGain = SlimProtoCodec.parse(strm('s', value = 32768, request = "GET / HTTP/1.0\r\n\r\n"), "h")
        assertEquals(0.5F, (withGain as CommandPacket.StreamStart).replayGain)
    }

    @Test
    fun mapsOldGainBackToVolume() {
        assertEquals(0, SlimProtoCodec.volumeFromOldGain(0))
        assertEquals(1, SlimProtoCodec.volumeFromOldGain(1))
        assertEquals(50, SlimProtoCodec.volumeFromOldGain(46))
        assertEquals(60, SlimProtoCodec.volumeFromOldGain(60))
        assertEquals(100, SlimProtoCodec.volumeFromOldGain(128))
    }

    @Test
    fun parsesGainAndSettings() {
        val audg = ByteBuffer.allocate(4 + 18).apply {
            put("audg".toByteArray()); putInt(64); putInt(128); put(1); put(255.toByte()); putInt(0); putInt(0)
        }.array()
        val gain = SlimProtoCodec.parse(audg, "h") as CommandPacket.AudioGain
        assertEquals(0.5F, gain.left); assertEquals(1F, gain.right); assertEquals(255, gain.preamp)
        assertEquals(100, gain.volume)

        assertEquals(CommandPacket.TriggerGetSetting(SettingType.PlayerName), SlimProtoCodec.parse("setd".toByteArray() + byteArrayOf(0), "h"))
        val set = SlimProtoCodec.parse("setd".toByteArray() + byteArrayOf(0) + "Phone\u0000".toByteArray(), "h")
        assertEquals("Phone\u0000", String((set as CommandPacket.SetSetting).data))
        assertEquals(CommandPacket.Other("vers", 3), SlimProtoCodec.parse("vers".toByteArray() + "7.9".toByteArray(), "h"))
    }

    @Test
    fun encodesHelloAndStatusLayouts() {
        val hello = SlimProtoCodec.hello(deviceId, reconnect = true, capabilities = listOf("mp3", "flc", "Model=lyrionandroid"))
        val buf = ByteBuffer.wrap(hello)
        assertEquals("HELO", String(hello, 0, 4))
        buf.position(4)
        val len = buf.getInt()
        assertEquals(hello.size - 8, len)
        assertEquals(12, buf.get().toInt())
        buf.get()
        val mac = ByteArray(6).also { buf.get(it) }
        assertArrayEquals(SlimProtoCodec.playerMac(deviceId), mac)
        assertEquals(0x02, mac[0].toInt() and 0x03) // locally administered, unicast
        assertTrue(String(hello).endsWith("mp3,flc,Model=lyrionandroid"))

        val stat = SlimProtoCodec.status(
            StatusType.Timer(99),
            PlayerReport(10.seconds, true, 61500.milliseconds, 1000L, 5, 10),
        )
        assertEquals(8 + 53, stat.size)
        val s = ByteBuffer.wrap(stat)
        assertEquals("STMt", String(stat, 8, 4))
        s.position(8 + 4 + 3 + 4 + 4 + 8 + 2 + 4 + 4 + 4)
        assertEquals(61, s.getInt()) // elapsed seconds
        s.getShort()
        assertEquals(61500, s.getInt()) // elapsed ms
        assertEquals(99, s.getInt()) // echoed server timestamp
    }

    @Test
    fun connectionReadsLengthPrefixedPacketsAndWritesFrames() = runBlocking {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val received = arrayOfNulls<ByteArray>(1)
            val fake = Thread {
                server.accept().use { s ->
                    val input = DataInputStream(s.getInputStream())
                    val opcode = ByteArray(4).also { input.readFully(it) }
                    val payload = ByteArray(input.readInt()).also { input.readFully(it) }
                    received[0] = opcode + payload
                    val out = DataOutputStream(s.getOutputStream())
                    val body = "cont".toByteArray()
                    out.writeShort(body.size); out.write(body); out.flush()
                    Thread.sleep(200)
                }
            }.apply { start() }
            val conn = SlimProtoConnection.open("127.0.0.1", server.localPort)
            conn.write(SlimProtoCodec.bye())
            assertEquals(CommandPacket.Continue, SlimProtoCodec.parse(conn.readPacket(), "h"))
            conn.close()
            fake.join(2_000)
            assertEquals("BYE!", String(received[0]!!))
        }
    }
}
