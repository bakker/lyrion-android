package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.rpc.LmsClient
import io.github.bakker.lyrion.core.rpc.moveInQueue
import io.github.bakker.lyrion.core.rpc.queue
import io.github.bakker.lyrion.core.rpc.removeFromQueue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class QueueControlTest {
    private lateinit var server: MockWebServer
    private lateinit var client: LmsClient

    @Before fun start() {
        server = MockWebServer().apply { start() }
        client = LmsClient(ServerConfig(server.hostName, server.port))
    }

    @After fun stop() { server.shutdown() }

    private fun sent(): List<String> =
        Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["params"]!!.jsonArray[1].jsonArray
            .map { it.jsonPrimitive.content }

    @Test
    fun readsQueuePage() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"result":{"playlist_tracks":3,"playlist_cur_index":"1","playlist_loop":[
                {"playlist index":0,"title":"One","artist":"A"},
                {"playlist index":1,"title":"Two","artist":"B","duration":200},
                {"playlist index":2,"title":"Three"}]}}""",
            ),
        )
        server.enqueue(MockResponse().setBody("""{"result":{"playlist duration":"233713.5"}}"""))
        val page = client.queue("p")
        assertEquals(3, page.total)
        assertEquals(1, page.currentIndex)
        assertEquals(listOf("One", "Two", "Three"), page.items.map { it.track.title })
        assertEquals(2, page.items[2].index)
        assertEquals(listOf("status", "0", "500", "tags:aAlcdKNxytiqse"), sent())
        assertEquals(listOf("status", "-", "1", "tags:DD"), sent())
        assertEquals(233713.5, page.duration!!, 0.001)
    }

    @Test
    fun sendsQueueEdits() = runTest {
        repeat(2) { server.enqueue(MockResponse().setBody("""{"result":{}}""")) }
        client.removeFromQueue("p", 4)
        assertEquals(listOf("playlist", "delete", "4"), sent())
        client.moveInQueue("p", 5, 0)
        assertEquals(listOf("playlist", "move", "5", "0"), sent())
    }
}
