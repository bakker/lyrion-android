package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.offline.Handover
import io.github.bakker.lyrion.core.offline.HandoverEntry
import io.github.bakker.lyrion.core.offline.LmsQueue
import io.github.bakker.lyrion.core.offline.OfflineCatalog
import io.github.bakker.lyrion.core.offline.OfflinePlay
import io.github.bakker.lyrion.core.offline.OfflineSource
import io.github.bakker.lyrion.core.offline.OfflineTrack
import io.github.bakker.lyrion.core.offline.PlayLog
import io.github.bakker.lyrion.core.offline.ReplayGain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HandoverTest {
    private fun json(s: String) = Json.parseToJsonElement(s).jsonObject

    @Test fun parsesTheQueueInPlayOrder() {
        val q = LmsQueue.parse(
            json(
                """{"playlist_tracks":4,"playlist_cur_index":"1","playlist shuffle":1,"playlist repeat":2,
                "playlist_loop":[{"playlist index":0,"id":30},{"playlist index":1,"id":"10"},
                {"playlist index":2,"id":-5,"remote":1},{"playlist index":3,"id":20}]}""",
            ),
        )
        assertEquals(listOf("30", "10", null, "20"), q.trackIds)
        assertEquals(1, q.index)
        assertEquals(1, q.shuffle)
        assertEquals(2, q.repeat)
    }

    @Test fun nextFollowsRepeat() {
        val ids = listOf("a", "b", "c")
        assertNull(LmsQueue(ids, 2).next(2))
        assertEquals(0, LmsQueue(ids, 2, repeat = 2).next(2))
        assertEquals(2, LmsQueue(ids, 2, repeat = 1).next(2))
        assertEquals(2, LmsQueue(ids, 0).advance(0, 2))
        assertNull(LmsQueue(ids, 0).advance(0, 3))
    }

    @Test fun planSkipsTracksNotOnThePhone() {
        val q = LmsQueue(listOf("a", "b", null, "d", "e"), 0)
        val plan = Handover.plan(q, 1) { it != "d" }
        assertEquals(listOf(HandoverEntry(1, "b"), HandoverEntry(4, "e")), plan)
    }

    @Test fun planWrapsWithRepeat() {
        val q = LmsQueue(listOf("a", "b", "c"), 0, repeat = 2)
        assertEquals(listOf(2, 0, 1), Handover.plan(q, 2) { true }.map { it.lmsIndex })
        assertEquals(emptyList<HandoverEntry>(), Handover.plan(q, 3) { true })
    }

    @Test fun replayGainModes() {
        val t = OfflineTrack("1", "x", albumId = "7", replayGain = -6.0, albumReplayGain = -8.0)
        val sameAlbum = OfflineTrack("2", "y", albumId = "7")
        val other = OfflineTrack("3", "z", albumId = "9")
        assertNull(ReplayGain.gainDb(ReplayGain.Mode.Off, t, null, null))
        assertEquals(-6.0, ReplayGain.gainDb(ReplayGain.Mode.Track, t, null, null)!!, 0.0)
        assertEquals(-8.0, ReplayGain.gainDb(ReplayGain.Mode.Album, t, null, null)!!, 0.0)
        assertEquals(-8.0, ReplayGain.gainDb(ReplayGain.Mode.Smart, t, other, sameAlbum)!!, 0.0)
        assertEquals(-6.0, ReplayGain.gainDb(ReplayGain.Mode.Smart, t, other, other)!!, 0.0)
        assertEquals(0.501F, ReplayGain.linear(-6.0), 0.001F)
        assertEquals(1F, ReplayGain.linear(3.0), 0F)
        assertEquals(1F, ReplayGain.linear(null), 0F)
        assertEquals(ReplayGain.Mode.Smart, ReplayGain.Mode.fromPref("3"))
        assertEquals(ReplayGain.Mode.Off, ReplayGain.Mode.fromPref(null))
    }

    @Test fun gainsAreReadKeptAndBackfilled() {
        val fresh = OfflineSource.parse(
            json("""{"titles_loop":[{"id":5,"title":"t","replay_gain":"-7.5","album_replay_gain":"-9.1"}]}"""),
            "titles_loop",
        )
        assertEquals(-7.5, fresh[0].replayGain!!, 0.0)
        assertTrue(fresh[0].gainKnown)
        val old = OfflineCatalog(tracks = mapOf("5" to OfflineTrack("5", "t", file = "5.flac")))
        assertEquals(listOf("5"), old.withoutGain.map { it.id })
        val filled = old.withGains(fresh)
        assertEquals(-9.1, filled.tracks["5"]!!.albumReplayGain!!, 0.0)
        assertEquals("5.flac", filled.tracks["5"]!!.file)
        val back = OfflineCatalog.fromJson(filled.toJson())
        assertEquals(filled.tracks["5"], back.tracks["5"])
    }

    @Test fun playsCountAfterHalfOrFourMinutes() {
        assertFalse(PlayLog.counts(60.0, 200.0))
        assertTrue(PlayLog.counts(100.0, 200.0))
        assertTrue(PlayLog.counts(240.0, 1200.0))
        val plays = listOf(OfflinePlay("5", 1_700_000_000), OfflinePlay("6", 1_700_000_300))
        assertEquals(plays, PlayLog.fromJson(PlayLog.toJson(plays)))
        assertEquals(emptyList<OfflinePlay>(), PlayLog.fromJson("garbage"))
    }
}
