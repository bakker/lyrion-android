package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.rpc.LibraryKind
import io.github.bakker.lyrion.core.rpc.LmsClient
import io.github.bakker.lyrion.core.rpc.QueueAction
import io.github.bakker.lyrion.core.rpc.albumTracks
import io.github.bakker.lyrion.core.rpc.albums
import io.github.bakker.lyrion.core.rpc.artists
import io.github.bakker.lyrion.core.rpc.queueItem
import io.github.bakker.lyrion.core.rpc.search
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LibraryTest {
    private lateinit var server: MockWebServer
    private lateinit var client: LmsClient

    @Before fun start() {
        server = MockWebServer().apply { start() }
        client = LmsClient(ServerConfig(server.hostName, server.port))
    }

    @After fun stop() { server.shutdown() }

    private fun reply(json: String) = server.enqueue(MockResponse().setBody("""{"result":$json}"""))

    private fun sent(): Pair<String, List<String>> {
        val p = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["params"]!!.jsonArray
        return p[0].jsonPrimitive.content to p[1].jsonArray.map { it.jsonPrimitive.content }
    }

    @Test
    fun browsesArtistsAlbumsAndTracks() = runTest {
        reply("""{"count":2,"artists_loop":[{"id":5,"artist":"Pink Floyd"},{"id":6,"artist":"Portishead"}]}""")
        val artists = client.artists()
        assertEquals(listOf("Pink Floyd", "Portishead"), artists.items.map { it.title })
        assertEquals("artists", sent().second[0])

        reply("""{"count":1,"albums_loop":[{"id":77,"album":"Dummy","artist":"Portishead","year":1994,"artwork_track_id":"c0ffee"}]}""")
        val albums = client.albums(artistId = "6")
        assertEquals("Portishead · 1994", albums.items[0].subtitle)
        assertEquals("c0ffee", albums.items[0].artworkId)
        val (_, albumCmd) = sent()
        assertTrue(albumCmd.contains("artist_id:6"))

        reply("""{"count":2,"titles_loop":[{"id":1,"title":"Mysterons","tracknum":1,"duration":306.2},{"id":2,"title":"Sour Times","tracknum":"2"}]}""")
        val tracks = client.albumTracks("77")
        assertEquals(LibraryKind.Track, tracks.items[0].kind)
        assertEquals(2, tracks.items[1].trackNumber)
        assertTrue(sent().second.contains("album_id:77"))
    }

    @Test
    fun searchesAndQueues() = runTest {
        reply(
            """{"contributors_loop":[{"contributor_id":6,"contributor":"Portishead"}],
               "albums_loop":[{"album_id":77,"album":"Dummy","artist":"Portishead"}],
               "tracks_loop":[{"track_id":2,"track":"Sour Times"}]}""",
        )
        val r = client.search("porti")
        assertEquals("Portishead", r.artists.single().title)
        assertEquals("77", r.albums.single().id)
        assertEquals("Sour Times", r.tracks.single().title)
        assertTrue(sent().second.contains("term:porti"))

        reply("{}")
        client.queueItem("player1", r.albums.single(), QueueAction.Add)
        assertEquals("player1" to listOf("playlistcontrol", "cmd:add", "album_id:77"), sent())
    }
}
