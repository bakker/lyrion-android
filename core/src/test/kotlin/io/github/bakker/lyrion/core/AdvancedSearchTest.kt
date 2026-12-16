package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.rpc.AdvancedSearch
import io.github.bakker.lyrion.core.rpc.AdvancedSearch.Criterion
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdvancedSearchTest {
    private fun json(s: String): JsonObject = Json.parseToJsonElement(s).jsonObject

    @Test
    fun commandLikeLmsMaterial() {
        val q = AdvancedSearch.Query()
            .with("me_titlesearch", Criterion("LIKE", " love "))
            .with("year", Criterion("BETWEEN", "1980-1989"))
            .with(AdvancedSearch.BITRATE, Criterion(">", "320"))
            .copy(genre = AdvancedSearch.IN_GENRE, genreName = "rock", contentType = "flc")
        assertEquals(
            listOf(
                "material-skin", "adv-search",
                "me_titlesearch:love", "me_titlesearch.op:LIKE",
                "year:1980-1989", "year.op:BETWEEN",
                "bitrate:320", "bitrate.op:>",
                "contributor_namesearch.active1:1", "contributor_namesearch.active5:1",
                "content_type:flc",
                "genre_name:rock", "genre:-1",
            ),
            AdvancedSearch.command(q),
        )
        // A genre picked from the list goes by id; "contains" without a name adds nothing.
        assertTrue("genre:12" in AdvancedSearch.command(AdvancedSearch.Query(genre = "12")))
        assertFalse(AdvancedSearch.command(AdvancedSearch.Query(genre = AdvancedSearch.NOT_IN_GENRE)).any { it.startsWith("genre") })
        assertTrue(AdvancedSearch.Query().isEmpty)
        assertFalse(q.isEmpty)
    }

    @Test
    fun optionsAndResults() {
        val o = AdvancedSearch.parseOptions(
            json(
                """{"genres_loop":[{"id":3,"name":"Jazz"}],"filetypes_loop":[{"id":"flc","name":"FLAC"}],
                "samplerates_loop":[{"rate":44100}],"samplesizes_loop":[{"size":24}],"statistics":0}""",
            ),
        )
        assertEquals(listOf("3" to "Jazz"), o.genres)
        assertEquals(listOf(0 to "any", 44100 to "44.1 kHz"), o.sampleRates)
        assertEquals(listOf(0 to "any", 24 to "24"), o.sampleSizes)
        assertFalse(o.statistics)

        val r = AdvancedSearch.parseResults(
            json(
                """{"albums_loop":[{"id":7,"album":"Kind of Blue","artist":"Miles Davis","year":1959,"artwork_track_id":"ab"}],
                "works_loop":[{"id":4,"album_id":7},{"id":5,"album_id":7}],
                "titles_loop":[{"id":70,"title":"So What","artist":"Miles Davis","album":"Kind of Blue","coverid":"ab","duration":"562.1"}]}""",
            ),
        )
        assertEquals("Miles Davis · 1959", r.albums.single().subtitle)
        assertEquals(listOf("4", "5"), r.workIds)
        assertEquals(listOf("7"), r.workAlbumIds)
        assertEquals("Miles Davis · Kind of Blue", r.tracks.single().subtitle)
    }
}
