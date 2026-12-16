package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.rpc.BrowseMode
import io.github.bakker.lyrion.core.rpc.LibraryKind
import io.github.bakker.lyrion.core.rpc.LibraryQuery
import io.github.bakker.lyrion.core.rpc.LmsClient
import io.github.bakker.lyrion.core.rpc.query
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowseModesTest {
    /** Shaped like "material-skin browsemodes" on LMS 9.1. */
    private val modes = BrowseMode.parse(
        Json.parseToJsonElement(
            """{"modes_loop":[
                {"id":"myMusicGenres","text":"Genres","weight":"20","params":{"mode":"genres"}},
                {"id":"myMusicArtistsAlbumArtists","text":"Album Artists","weight":9,"params":{"mode":"artists","role_id":"ALBUMARTIST"}},
                {"id":"myMusicAlbums","text":"Albums","weight":"20","params":{"mode":"albums"}},
                {"id":"myMusicNewMusic","text":"New Music","weight":"48","params":{"mode":"albums","sort":"new","wantMetadata":1}},
                {"id":"myMusicMusicFolder","text":"Music Folder","weight":"70","params":{"mode":"bmf"}},
                {"id":"myMusicYears","text":"Years","weight":"40","params":{"mode":"years"}},
                {"id":"myMusicSearch","text":"Search","weight":"90","params":{"mode":"search"}}
            ]}""",
        ).jsonObject,
    )

    @Test
    fun sortsByWeightAndDropsSearch() {
        assertEquals(
            listOf("Album Artists", "Albums", "Genres", "Years", "New Music", "Music Folder"),
            modes.map { it.title },
        )
    }

    @Test
    fun turnsModesIntoQueriesLikeLmsMaterial() {
        val byId = modes.associateBy { it.id }
        assertEquals(LibraryQuery("artists", listOf("role_id:ALBUMARTIST")), byId["myMusicArtistsAlbumArtists"]!!.query)
        assertEquals(BrowseMode.Section.Artists, byId["myMusicArtistsAlbumArtists"]!!.section)
        assertEquals(BrowseMode.Section.Releases, byId["myMusicNewMusic"]!!.section)
        assertEquals(LibraryQuery("years", listOf("hasAlbums:1")), byId["myMusicYears"]!!.query)
        // Music folder has no plain query: it goes through LMS's generic menu.
        assertNull(byId["myMusicMusicFolder"]!!.query)
        assertEquals(listOf("mode:bmf", "menu:1"), byId["myMusicMusicFolder"]!!.menuCommand.params)
    }

    @Test
    fun filtersLikeLmsMaterial() {
        val byId = modes.associateBy { it.id }
        assertFalse(byId["myMusicGenres"]!!.fitsFilter("genre_id:3"))
        assertFalse(byId["myMusicMusicFolder"]!!.fitsFilter("year:1994"))
        assertTrue(byId["myMusicAlbums"]!!.fitsFilter("genre_id:3"))
        assertEquals(
            LibraryQuery("artists", listOf("role_id:ALBUMARTIST", "genre_id:3")),
            byId["myMusicArtistsAlbumArtists"]!!.query!!.with(listOf("genre_id:3")),
        )
    }

    @Test
    fun runsGenreAndAlbumQueries() = runTest {
        val server = MockWebServer().apply { start() }
        try {
            val client = LmsClient(ServerConfig(server.hostName, server.port))
            server.enqueue(MockResponse().setBody("""{"result":{"count":1,"genres_loop":[{"id":3,"genre":"Jazz"}]}}"""))
            val genres = client.query(LibraryQuery("genres", emptyList()))
            assertEquals(LibraryKind.Genre, genres.items[0].kind)
            assertEquals("Jazz", genres.items[0].title)
            server.takeRequest()

            server.enqueue(MockResponse().setBody("""{"result":{"count":0,"albums_loop":[]}}"""))
            client.query(LibraryQuery("albums", listOf("genre_id:3")))
            val sent = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["params"]!!
                .jsonArray[1].jsonArray.map { it.jsonPrimitive.content }
            assertEquals("albums", sent[0])
            assertTrue(sent.contains("genre_id:3"))
            assertTrue(sent.contains("sort:album"))
            assertTrue(sent.any { it.startsWith("tags:") })
        } finally {
            server.shutdown()
        }
    }
}
