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

class ServerDiscoveryTest {
    private fun v4(s: String) = java.net.InetAddress.getByName(s) as java.net.Inet4Address

    @Test
    fun computesSubnetBroadcast() {
        val sd = io.github.bakker.lyrion.core.discovery.ServerDiscovery
        assertEquals("192.168.1.255", sd.subnetBroadcast(v4("192.168.1.20"), 24).hostAddress)
        assertEquals("10.0.15.255", sd.subnetBroadcast(v4("10.0.8.3"), 20).hostAddress)
        assertEquals("172.16.5.7", sd.subnetBroadcast(v4("172.16.5.7"), 32).hostAddress)
    }

    /** Issue #7: one refused target (EPERM under a VPN) must not stop the others from being tried. */
    @Test
    fun keepsGoingWhenOneTargetFails() = kotlinx.coroutines.runBlocking {
        val errors = mutableListOf<String>()
        // A fake LMS on localhost that answers discovery packets.
        java.net.DatagramSocket(0, java.net.InetAddress.getLoopbackAddress()).use { fake ->
            val responder = Thread {
                val buf = ByteArray(1500)
                val p = java.net.DatagramPacket(buf, buf.size)
                fake.receive(p)
                val name = "lms".toByteArray(); val port = "9000".toByteArray()
                val answer = byteArrayOf('E'.code.toByte()) + "NAME".toByteArray() + name.size.toByte() + name +
                    "JSON".toByteArray() + port.size.toByte() + port
                fake.send(java.net.DatagramPacket(answer, answer.size, p.socketAddress))
            }.apply { start() }
            val discovery = io.github.bakker.lyrion.core.discovery.ServerDiscovery(
                // An unusable target first (refused or ignored depending on the OS), then the fake server.
                targets = listOf(java.net.InetAddress.getByName("0.0.0.0"), java.net.InetAddress.getLoopbackAddress()),
                port = fake.localPort,
                onSendError = { addr, e -> errors += "${addr.hostAddress}: ${e.message}" },
            )
            val servers = discovery.discover(timeoutMillis = 1500, attempts = 1)
            responder.join(2000)
            assertEquals(listOf("lms"), servers.map { it.name })
        }
    }

    /** Bart's report on 2026-12-03: binding to the Wi-Fi network was refused (EPERM) and the whole search failed. */
    @Test
    fun refusedSocketSetupReturnsNothingInsteadOfThrowing() = kotlinx.coroutines.runBlocking {
        val errors = mutableListOf<String>()
        val discovery = io.github.bakker.lyrion.core.discovery.ServerDiscovery(
            targets = listOf(java.net.InetAddress.getLoopbackAddress()),
            configureSocket = { throw java.net.SocketException("Binding socket to network 100 failed: EPERM") },
            onSetupError = { errors += it.message.orEmpty() },
        )
        assertEquals(emptyList<Any>(), discovery.discover(timeoutMillis = 300, attempts = 1))
        assertEquals(listOf("Binding socket to network 100 failed: EPERM"), errors)
    }
}
