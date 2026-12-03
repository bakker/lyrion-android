package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.discovery.DiscoveryPacket
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoveryPacketTest {
    private fun answer(vararg fields: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write('E'.code)
        for ((tag, value) in fields) {
            val bytes = value.toByteArray()
            out.write(tag.toByteArray(Charsets.US_ASCII))
            out.write(bytes.size)
            out.write(bytes)
        }
        return out.toByteArray()
    }

    @Test
    fun requestAsksForAllFields() {
        val req = DiscoveryPacket.request()
        assertEquals('e'.code.toByte(), req[0])
        val text = String(req, Charsets.US_ASCII)
        listOf("IPAD", "NAME", "JSON", "VERS", "UUID").forEach { assertTrue(text.contains(it + "\u0000")) }
    }

    @Test
    fun parsesFullAnswer() {
        val data = answer("NAME" to "M910q", "IPAD" to "192.168.1.20", "JSON" to "9000", "VERS" to "9.0.3", "UUID" to "abc")
        val server = DiscoveryPacket.parse(data, data.size, "10.0.0.1")!!
        assertEquals("M910q", server.name)
        assertEquals("192.168.1.20", server.host)
        assertEquals(9000, server.httpPort)
        assertEquals("9.0.3", server.version)
        assertEquals("abc", server.uuid)
    }

    @Test
    fun fallsBackToSenderAddressWithoutIpad() {
        val data = answer("NAME" to "lms", "JSON" to "9002")
        val server = DiscoveryPacket.parse(data, data.size, "10.0.0.5")!!
        assertEquals("10.0.0.5", server.host)
        assertEquals(9002, server.httpPort)
    }

    @Test
    fun ignoresTruncatedFieldAndForeignPackets() {
        val full = answer("NAME" to "lms", "JSON" to "9000")
        val fields = DiscoveryPacket.parseFields(full, full.size - 2)!!
        assertEquals("lms", fields["NAME"])
        assertNull(fields["JSON"])
        assertNull(DiscoveryPacket.parse(DiscoveryPacket.request(), 21, "x"))
    }
}
