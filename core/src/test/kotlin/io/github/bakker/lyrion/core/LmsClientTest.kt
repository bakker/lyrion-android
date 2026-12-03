package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.rpc.LmsClient
import io.github.bakker.lyrion.core.rpc.LmsException
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import java.io.FilterInputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import okhttp3.OkHttpClient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class LmsClientTest {
    private lateinit var server: MockWebServer

    @Before fun start() { server = MockWebServer().apply { start() } }
    @After fun stop() { server.shutdown() }

    private fun client(user: String? = null) =
        LmsClient(ServerConfig(server.hostName, server.port, user, if (user != null) "pw" else null))

    @Test
    fun sendsSlimRequestAndParsesServerStatus() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {"id":1,"method":"slim.request","result":{
                  "version":"9.0.3","info total albums":1234,"info total artists":456,"info total songs":15000,
                  "player count":2,
                  "players_loop":[
                    {"playerid":"aa:bb:cc:dd:ee:ff","name":"Kitchen","model":"squeezelite","modelname":"SqueezeLite",
                     "connected":1,"power":1,"isplaying":1,"canpoweroff":1,"firmware":"v2.0.0"},
                    {"playerid":"11:22:33:44:55:66","name":"Touch","model":"fab4","modelname":"Squeezebox Touch",
                     "connected":"0","power":0,"isplaying":0,"canpoweroff":1}
                  ]}}
                """.trimIndent(),
            ),
        )
        val status = client().serverStatus()
        assertEquals("9.0.3", status.version)
        assertEquals(1234, status.totalAlbums)
        assertEquals(2, status.players.size)
        val kitchen = status.players[0]
        assertEquals("Kitchen", kitchen.name)
        assertTrue(kitchen.isConnected && kitchen.isPoweredOn && kitchen.isPlaying)
        assertFalse(status.players[1].isConnected)

        val recorded = server.takeRequest()
        assertEquals("/jsonrpc.js", recorded.path)
        val body = Json.parseToJsonElement(recorded.body.readUtf8()).jsonObject
        assertEquals("slim.request", body["method"]!!.jsonPrimitive.content)
        val params = body["params"]!!.jsonArray
        assertEquals("", params[0].jsonPrimitive.content)
        assertEquals(listOf("serverstatus", "0", "999"), params[1].jsonArray.map { it.jsonPrimitive.content })
    }

    /** Regression test for issue #8: reading a large answer crashed with NetworkOnMainThreadException. */
    @Test
    fun readsResponseBodyOffTheCallerThread() = runBlocking {
        // Record every thread that reads from the network socket.
        val readerThreads = java.util.Collections.synchronizedSet(mutableSetOf<String>())
        val recordingFactory = object : SocketFactory() {
            private val base = SocketFactory.getDefault()
            private fun wrap(socket: Socket): Socket = object : Socket() {
                override fun connect(endpoint: java.net.SocketAddress, timeout: Int) = socket.connect(endpoint, timeout)
                override fun getInputStream(): InputStream = object : FilterInputStream(socket.getInputStream()) {
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        readerThreads += Thread.currentThread().name
                        return super.read(b, off, len)
                    }
                }
                override fun getOutputStream() = socket.getOutputStream()
                override fun close() = socket.close()
                override fun isConnected() = socket.isConnected
                override fun isClosed() = socket.isClosed
                override fun setSoTimeout(timeout: Int) { socket.soTimeout = timeout }
                override fun getSoTimeout() = socket.soTimeout
                override fun getInetAddress() = socket.inetAddress
                override fun getPort() = socket.port
                override fun getLocalPort() = socket.localPort
                override fun shutdownInput() = socket.shutdownInput()
                override fun shutdownOutput() = socket.shutdownOutput()
                override fun isInputShutdown() = socket.isInputShutdown
                override fun isOutputShutdown() = socket.isOutputShutdown
            }
            override fun createSocket(): Socket = wrap(base.createSocket())
            override fun createSocket(host: String, port: Int) = throw UnsupportedOperationException()
            override fun createSocket(host: String, port: Int, local: InetAddress, localPort: Int) = throw UnsupportedOperationException()
            override fun createSocket(host: InetAddress, port: Int) = throw UnsupportedOperationException()
            override fun createSocket(host: InetAddress, port: Int, local: InetAddress, localPort: Int) = throw UnsupportedOperationException()
        }
        val http = OkHttpClient.Builder().socketFactory(recordingFactory).build()
        val big = (1..5000).joinToString(",") { "{\"playlist index\":$it,\"title\":\"Track $it\"}" }
        // Throttle so the body is still arriving after the headers, as on a real network.
        server.enqueue(
            MockResponse().setBody("{\"result\":{\"playlist_loop\":[$big]}}").throttleBody(8192, 20, TimeUnit.MILLISECONDS),
        )
        val caller = Executors.newSingleThreadExecutor { r -> Thread(r, "caller-thread") }.asCoroutineDispatcher()
        caller.use {
            withContext(it) { LmsClient(ServerConfig(server.hostName, server.port), http).request("p", "status", 0, 5000) }
        }
        assertTrue("socket reads happened on: $readerThreads", readerThreads.isNotEmpty())
        assertFalse("socket was read on the caller thread: $readerThreads", readerThreads.any { it.startsWith("caller-thread") })
    }

    @Test
    fun sendsBasicAuthAndReportsMissingCredentials() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))
        try {
            client(user = "bart").serverStatus()
            fail("expected LmsException")
        } catch (e: LmsException) {
            assertEquals(401, e.httpCode)
        }
        assertTrue(server.takeRequest().getHeader("Authorization")!!.startsWith("Basic "))
    }
}
