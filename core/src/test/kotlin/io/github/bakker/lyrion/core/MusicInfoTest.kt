package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.model.Track
import io.github.bakker.lyrion.core.rpc.MusicInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MusicInfoTest {
    private val track = Track(
        id = "1234", title = "Call of the Wind", artist = "Xandria", album = "Dark Ladies 4", duration = 289.0,
        coverId = null, artworkUrl = null, isRemote = false, albumArtist = "Various", artistId = "77", albumId = "55",
    )

    @Test
    fun asksLikeLmsMaterial() {
        assertEquals(listOf("musicartistinfo", "lyrics", "html:1", "track_id:1234"), MusicInfo.lyricsCommand(track))
        assertEquals(
            listOf("musicartistinfo", "biography", "html:1", "album:Dark Ladies 4", "artist_id:77"),
            MusicInfo.biographyCommand(track),
        )
        assertEquals(listOf("musicartistinfo", "albumreview", "html:1", "album_id:55"), MusicInfo.reviewCommand(track))
    }

    @Test
    fun radioTrackUsesNames() {
        val radio = track.copy(id = "-9", isRemote = true, artistId = null, albumId = null, album = null)
        assertEquals(
            listOf("musicartistinfo", "lyrics", "html:1", "title:Call of the Wind", "artist:Xandria"),
            MusicInfo.lyricsCommand(radio),
        )
        assertNull(MusicInfo.reviewCommand(radio))
    }

    @Test
    fun stripsLrcTimes() {
        assertEquals("One\nTwo", MusicInfo.plainLyrics("[00:01.20] One\n[00:04.00]Two"))
    }
}
