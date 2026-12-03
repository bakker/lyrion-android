package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.comet.CometClient
import io.github.bakker.lyrion.core.comet.JsonArrayStream
import io.github.bakker.lyrion.core.model.PlayMode
import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.rpc.playerStatusUpdates
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class JsonArrayStreamTest {
    @Test
    fun splitsBackToBackArraysAcrossArbitraryChunks() {
        val text = """[{"a":"x]y","b":[1,2]}] [{"c":"q\"[uote"}][]"""
        // Feed one char at a time: every chunk boundary must be handled.
        val stream = JsonArrayStream()
        val out = text.flatMap { stream.feed(it.toString()) }
        assertEquals(listOf("""[{"a":"x]y","b":[1,2]}]""", """[{"c":"q\"[uote"}]""", "[]"), out)
    }

    @Test
    fun keepsPartialArrayUntilItCompletes() {
        val stream = JsonArrayStream()
        assertEquals(emptyList<String>(), stream.feed("""[{"channel":"/x","data":{"t":"""))
        assertEquals(listOf("""[{"channel":"/x","data":{"t":1}}]"""), stream.feed("1}}]"))
    }
}

class CometClientTest {
    private lateinit var server: MockWebServer
    private val subscribes = CopyOnWriteArrayList<String>()
    private val clientId = "0a1b2c3d"
    private val playerId = "aa:bb:cc:dd:ee:ff"

    private fun status(mode: String, time: Double) =
        """{"channel":"/$clientId/slim/playerstatus/aabbccddeeff","id":"5","data":{
            "player_name":"Kitchen","mode":"$mode","power":1,"player_connected":1,"time":$time,"duration":200,
            "mixer volume":40,"playlist_cur_index":"0","playlist_tracks":3,
            "playlist_loop":[{"id":7,"title":"Song","artist":"Band","album":"Record","duration":200,"coverid":"c1"}]}}"""

    @Before
    fun start() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = request.body.readUtf8()
                val message = Json.parseToJsonElement(body).jsonArray[0].jsonObject
                return when (message["channel"]!!.jsonPrimitive.content) {
                    "/meta/handshake" -> MockResponse().setBody(
                        """[{"channel":"/meta/handshake","successful":true,"clientId":"$clientId","version":"1.0"}]""",
                    )
                    "/meta/connect" -> MockResponse().setChunkedBody(
                        """[{"channel":"/meta/connect","successful":true,"clientId":"$clientId"},""" +
                            """{"channel":"/meta/subscribe","successful":true}]""" +
                            "[${status("play", 12.5)}]" +
                            "[${status("pause", 13.0)}]" +
                            // Whitespace keeps the stream open a little longer, like a real idle stream.
                            " ".repeat(2048),
                        7, // tiny chunks, like a real stream
                    ).throttleBody(256, 50, java.util.concurrent.TimeUnit.MILLISECONDS)
                    "/slim/subscribe" -> {
                        subscribes += body
                        MockResponse().setBody("""[{"channel":"/slim/subscribe","successful":true}]""")
                    }
                    else -> MockResponse().setResponseCode(400)
                }
            }
        }
        server.start()
    }

    @After fun stop() { server.shutdown() }

    private fun comet() = CometClient(ServerConfig(server.hostName, server.port))

    @Test
    fun deliversPushedPlayerStatus() = runBlocking {
        val updates = withTimeout(10_000) { comet().playerStatusUpdates(playerId).take(2).toList() }
        assertEquals(listOf(PlayMode.Play, PlayMode.Pause), updates.map { it.mode })
        assertEquals("Song", updates[0].currentTrack?.title)
        assertEquals(12.5, updates[0].position, 0.001)
    }

    @Test
    fun subscribesWithPlayerAndResponseChannel() = runBlocking {
        withTimeout(10_000) { comet().playerStatusUpdates(playerId).take(1).toList() }
        // The subscribe may land just after the first pushed status; give it a moment.
        val deadline = System.currentTimeMillis() + 2_000
        while (subscribes.isEmpty() && System.currentTimeMillis() < deadline) Thread.sleep(20)
        val data = Json.parseToJsonElement(subscribes.single()).jsonArray[0].jsonObject["data"]!!.jsonObject
        assertEquals("/$clientId/slim/playerstatus/aabbccddeeff", data["response"]!!.jsonPrimitive.content)
        val request = data["request"]!!.jsonArray
        assertEquals(playerId, request[0].jsonPrimitive.content)
        assertTrue(request[1].jsonArray.map { it.jsonPrimitive.content }.contains("subscribe:30"))
    }

    @Test
    fun failsWhenTheStreamEnds() = runBlocking {
        try {
            withTimeout(10_000) { comet().playerStatusUpdates(playerId).toList() }
            fail("expected the flow to fail when the server closed the stream")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("ended"))
        }
    }
}
