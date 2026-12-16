package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.rpc.AddToPlaylist
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AddToPlaylistTest {
    private fun json(s: String): JsonObject = Json.parseToJsonElement(s).jsonObject

    @Test
    fun onlyTheServersOwnPlaylists() {
        val names = AddToPlaylist.parseNames(
            json(
                """{"playlists_loop":[
                {"id":1,"playlist":"train"},
                {"id":2,"playlist":"Spotify mix","extid":"spotify:playlist:1"},
                {"id":3,"playlist":"Radio","remote":1},
                {"id":4,"playlist":"Sunday"}
                ]}""",
            ),
        )
        assertEquals(listOf("Sunday", "train"), names)
    }

    @Test
    fun urlsAndIds() {
        assertEquals(
            listOf("file:///music/a.flac"),
            AddToPlaylist.parseUrls(json("""{"titles_loop":[{"url":"file:///music/a.flac"},{"url":"null"},{"title":"x"}]}"""), "titles_loop"),
        )
        assertEquals("7", AddToPlaylist.parsePlaylistId(json("""{"playlist_id":7}""")))
        assertEquals("5", AddToPlaylist.parsePlaylistId(json("""{"overwritten_playlist_id":5}""")))
        assertNull(AddToPlaylist.parsePlaylistId(json("""{}""")))
    }
}
