package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.slimproto.SlimProtoConnection
import java.io.IOException
import java.net.ServerSocket
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.fail
import org.junit.Test

class SlimProtoConnectionTest {
    private val server = ServerSocket(0)

    @After
    fun cleanUp() {
        server.close()
    }

    private suspend fun connect(): Pair<SlimProtoConnection, java.net.Socket> {
        val conn = SlimProtoConnection.open("127.0.0.1", server.localPort)
        return conn to server.accept()
    }

    @Test
    fun readsALengthPrefixedPacket() = runBlocking {
        val (conn, peer) = connect()
        peer.getOutputStream().write(byteArrayOf(0, 3, 1, 2, 3))
        assertArrayEquals(byteArrayOf(1, 2, 3), conn.readPacket())
        conn.close()
        peer.close()
    }

    @Test
    fun closingDuringAReadEndsItWithAnIOException() = runBlocking {
        val (conn, peer) = connect()
        val read = async { runCatching { conn.readPacket() } }
        delay(200)
        conn.close() // what a failed send does while the read loop waits
        assertIOException(read.await().exceptionOrNull())
        peer.close()
    }

    @Test
    fun readAndWriteAfterCloseFailWithAnIOException() = runBlocking {
        val (conn, peer) = connect()
        conn.close()
        assertIOException(runCatching { conn.readPacket() }.exceptionOrNull())
        assertIOException(runCatching { conn.write(byteArrayOf(1)) }.exceptionOrNull())
        peer.close()
    }

    private fun assertIOException(e: Throwable?) {
        if (e !is IOException) fail("Expected an IOException, got $e")
    }
}
