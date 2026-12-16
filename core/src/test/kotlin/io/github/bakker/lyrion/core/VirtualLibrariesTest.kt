package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.rpc.AdvancedSearch
import io.github.bakker.lyrion.core.rpc.VirtualLibraries
import io.github.bakker.lyrion.core.rpc.VirtualLibrary
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VirtualLibrariesTest {
    @Test
    fun parseListsAllTracksFirstThenByName() {
        val r = Json.parseToJsonElement(
            """{"count":3,"folder_loop":[
                {"id":"-1","name":"All tracks"},
                {"id":"b2","name":"SimpleLibraryViews Jazz"},
                {"id":"a1","name":"classical"}
            ]}""",
        ).jsonObject
        assertEquals(
            listOf(VirtualLibrary("-1", "All tracks"), VirtualLibrary("a1", "classical"), VirtualLibrary("b2", "Jazz")),
            VirtualLibraries.parse(r),
        )
        assertEquals(listOf(VirtualLibrary("-1", "All tracks")), VirtualLibraries.parse(Json.parseToJsonElement("{}").jsonObject))
        assertTrue(VirtualLibrary("0", "All").isAll)
    }

    @Test
    fun libraryIdOnlyWhereLmsMaterialAddsIt() {
        val lib = "a1"
        assertEquals(listOf("albums", "0", "100", "sort:new", "library_id:a1"), VirtualLibraries.withLibrary(listOf("albums", "0", "100", "sort:new"), lib))
        assertEquals(listOf("search", "0", "10", "term:x", "library_id:a1"), VirtualLibraries.withLibrary(listOf("search", "0", "10", "term:x"), lib))
        assertEquals(
            listOf("playlistcontrol", "cmd:load", "album_id:5", "library_id:a1"),
            VirtualLibraries.withLibrary(listOf("playlistcontrol", "cmd:load", "album_id:5"), lib),
        )
        // Not narrowed: queue, status, a playlistcontrol without library ids, All tracks, already set.
        listOf(
            listOf("status", "-", "1"),
            listOf("playlist", "play", "http://x"),
            listOf("playlistcontrol", "cmd:load", "playlist_name:x"),
            listOf("material-skin", "browsemodes"),
        ).forEach { assertEquals(it, VirtualLibraries.withLibrary(it, lib)) }
        assertEquals(listOf("albums"), VirtualLibraries.withLibrary(listOf("albums"), "-1"))
        assertEquals(listOf("albums"), VirtualLibraries.withLibrary(listOf("albums"), null))
        assertEquals(listOf("albums", "library_id:b"), VirtualLibraries.withLibrary(listOf("albums", "library_id:b"), lib))
        val adv = AdvancedSearch.command(AdvancedSearch.Query().with("me_titlesearch", AdvancedSearch.Criterion("LIKE", "x")))
        assertEquals("library_id:a1", VirtualLibraries.withLibrary(adv, lib).last())
    }
}
