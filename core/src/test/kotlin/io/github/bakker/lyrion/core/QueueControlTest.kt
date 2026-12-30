package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.rpc.LmsClient
import io.github.bakker.lyrion.core.rpc.moveInQueue
import io.github.bakker.lyrion.core.rpc.QueueWindow
import io.github.bakker.lyrion.core.rpc.queue
import io.github.bakker.lyrion.core.rpc.removeFromQueue
import io.github.bakker.lyrion.core.rpc.saveQueue
import io.github.bakker.lyrion.core.offline.DownloadEstimate
import io.github.bakker.lyrion.core.offline.SizedTrack
import io.github.bakker.lyrion.core.offline.queueDownloadEstimate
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
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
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
        assertEquals(listOf("status", "0", "500", "tags:aAlcdKNxytiqseRorTIGb"), sent())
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

    @Test
    fun readsOnePageWithoutDuration() = runTest {
        server.enqueue(MockResponse().setBody("""{"result":{"playlist_tracks":900,"playlist_loop":[{"playlist index":150,"title":"X"}]}}"""))
        val page = client.queue("p", 150, 500, withDuration = false)
        assertEquals(listOf("status", "150", "500", "tags:aAlcdKNxytiqseRorTIGb"), sent())
        assertEquals(1, server.requestCount)
        assertEquals(null, page.duration)
    }

    @Test
    fun readsThePlaylistNameOfTheQueue() = runTest {
        server.enqueue(MockResponse().setBody("""{"result":{"playlist_tracks":0,"playlist_name":"Train","playlist_loop":[]}}"""))
        assertEquals("Train", client.queue("p", withDuration = false).playlistName)
    }

    @Test
    fun savesTheQueueAsAPlaylist() = runTest {
        server.enqueue(MockResponse().setBody("""{"result":{"__playlist_id":"4711"}}"""))
        assertEquals("4711", client.saveQueue("p", "Train to Brussels"))
        assertEquals(listOf("playlist", "save", "Train to Brussels"), sent())
    }

    @Test
    fun saveFailsWhileTheServerScans() = runTest {
        server.enqueue(MockResponse().setBody("""{"result":{"writeError":1}}"""))
        assertThrows(java.io.IOException::class.java) { kotlinx.coroutines.runBlocking { client.saveQueue("p", "X") } }
    }

    @Test
    fun estimatesTheDownloadOfTheQueue() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"result":{"playlist_loop":[
                {"id":1,"type":"flc","bitrate":"900kbps","duration":200,"filesize":22500000},
                {"id":2,"type":"mp3","bitrate":"320kbps CBR","duration":100,"filesize":4000000},
                {"id":-3,"remote":1,"title":"Radio"},
                {"id":1,"type":"flc","bitrate":"900kbps","duration":200,"filesize":22500000},
                {"id":4,"type":"mp3","bitrate":"128kbps","duration":60,"filesize":960000}]}}""",
            ),
        )
        val e = client.queueDownloadEstimate("p", limitKbps = 320, onPhone = setOf("4"))
        assertEquals(listOf("status", "0", "10000", "tags:dforx"), sent())
        assertEquals(3, e.tracks)
        assertEquals(1, e.alreadyOnPhone)
        assertEquals(1, e.skipped)
        // The FLAC as 320 kbps MP3 (200 s = 8 MB), the MP3 as it is.
        assertEquals(8_000_000L + 4_000_000L, e.bytes)
        // No limit: originals.
        assertEquals(22_500_000L, DownloadEstimate.bytes(SizedTrack("1", "flc", 900, 200.0, 22_500_000), 0))
    }

    @Test
    fun windowsLongQueuesAroundTheCurrentEntry() {
        assertEquals(0, QueueWindow.start(current = 15, length = 20))
        assertEquals(0, QueueWindow.start(current = 30, length = 2000))
        assertEquals(950, QueueWindow.start(current = 1000, length = 2000))
        assertEquals(1500, QueueWindow.start(current = 1990, length = 2000))
    }

    @Test
    fun movesTheWindowNearItsEdges() {
        // The whole queue: never needs moving.
        assertFalse(QueueWindow.needsMove(first = 0, last = 19, current = 19, length = 20))
        assertFalse(QueueWindow.needsMove(first = 950, last = 1449, current = 1000, length = 2000))
        assertTrue(QueueWindow.needsMove(first = 950, last = 1449, current = 1430, length = 2000))
        assertTrue(QueueWindow.needsMove(first = 950, last = 1449, current = 960, length = 2000))
        assertTrue(QueueWindow.needsMove(first = 950, last = 1449, current = 10, length = 2000))
        assertFalse(QueueWindow.needsMove(first = 1500, last = 1999, current = 1995, length = 2000))
    }
}
