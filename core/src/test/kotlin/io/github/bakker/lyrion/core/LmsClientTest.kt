package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.rpc.LmsClient
import io.github.bakker.lyrion.core.rpc.LmsException
import kotlinx.coroutines.test.runTest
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
