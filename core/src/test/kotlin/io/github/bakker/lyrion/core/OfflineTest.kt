package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.offline.DownloadFormat
import io.github.bakker.lyrion.core.offline.DownloadQuality
import io.github.bakker.lyrion.core.offline.OfflineCatalog
import io.github.bakker.lyrion.core.offline.OfflineCollection
import io.github.bakker.lyrion.core.offline.OfflineKind
import io.github.bakker.lyrion.core.offline.OfflineSource
import io.github.bakker.lyrion.core.offline.OfflineTrack
import io.github.bakker.lyrion.core.offline.TrackDownloader
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineTest {
    // --- Download format ---------------------------------------------------------------------

    @Test fun noLimitKeepsPlayableOriginals() {
        val f = DownloadFormat.choose("7", "flc", 900, DownloadQuality.NO_LIMIT)
        assertEquals(DownloadFormat("music/7/download", "flac", transcoded = false), f)
    }

    @Test fun limitTranscodesLosslessToMp3() {
        val f = DownloadFormat.choose("7", "flc", 900, 320)
        assertEquals(DownloadFormat("music/7/download.mp3?bitrate=320", "mp3", transcoded = true), f)
    }

    @Test fun lossyWithinTheLimitIsKept() {
        assertFalse(DownloadFormat.choose("7", "mp3", 320, 320).transcoded)
        assertFalse(DownloadFormat.choose("7", "mp3", 192, 320).transcoded)
        assertTrue(DownloadFormat.choose("7", "mp3", 320, 128).transcoded)
        // Unknown bitrate: transcode to be sure it fits.
        assertTrue(DownloadFormat.choose("7", "mp3", null, 128).transcoded)
    }

    @Test fun unplayableFormatsBecomeFlacWithoutLimit() {
        assertEquals("music/7/download.flc", DownloadFormat.choose("7", "wma", 192, 0).path)
        assertEquals("music/7/download.flc", DownloadFormat.choose("7", "dsf", null, 0).path)
        assertEquals("music/7/download.mp3?bitrate=256", DownloadFormat.choose("7", "alc", null, 256).path)
    }

    @Test fun parsesLmsPrettyBitrate() {
        assertEquals(320, DownloadFormat.parseBitrate("320kbps CBR"))
        assertEquals(1411, DownloadFormat.parseBitrate("1411kbps"))
        assertNull(DownloadFormat.parseBitrate("0"))
        assertNull(DownloadFormat.parseBitrate(null))
    }

    @Test fun playerPrefAsLimit() {
        assertEquals(0, DownloadQuality.fromPlayerPref(null))
        assertEquals(0, DownloadQuality.fromPlayerPref("0"))
        assertEquals(0, DownloadQuality.fromPlayerPref("-1"))
        assertEquals(320, DownloadQuality.fromPlayerPref("320"))
    }

    // --- Catalog -------------------------------------------------------------------------------

    private fun t(id: String) = OfflineTrack(id, "Track $id")
    private fun album(id: String, vararg tracks: String) = OfflineCollection(OfflineKind.Album, id, "Album $id", trackIds = tracks.toList())
    private fun playlist(id: String, vararg tracks: String) = OfflineCollection(OfflineKind.Playlist, id, "List $id", trackIds = tracks.toList())

    @Test fun sharedTracksStayUntilTheLastCollectionGoes() {
        var c = OfflineCatalog()
            .put(album("1", "a", "b"), listOf(t("a"), t("b")))
            .put(playlist("9", "b", "c"), listOf(t("b"), t("c")))
            .downloaded("b", "b.flac", 100, 0)
        assertEquals(setOf("a", "b", "c"), c.tracks.keys)
        val before = c
        c = c.remove(OfflineKind.Album, "1")
        assertEquals(setOf("b", "c"), c.tracks.keys)
        assertTrue(c.isDownloaded("b"))
        assertEquals(emptyList<String>(), before.filesNotIn(c))
        val after = c.remove(OfflineKind.Playlist, "9")
        assertEquals(listOf("b.flac"), c.filesNotIn(after))
        assertTrue(after.tracks.isEmpty())
    }

    @Test fun refreshingAPlaylistKeepsFilesAndDropsRemovedTracks() {
        val c = OfflineCatalog()
            .put(playlist("9", "a", "b"), listOf(t("a"), t("b")))
            .downloaded("a", "a.flac", 10, 0)
            .downloaded("b", "b.flac", 20, 0)
        val refreshed = c.put(playlist("9", "c", "a"), listOf(t("c"), t("a").copy(title = "Renamed")))
        assertEquals("a.flac", refreshed.tracks["a"]?.file)
        assertEquals("Renamed", refreshed.tracks["a"]?.title)
        assertEquals(listOf("c"), refreshed.pending.map { it.id })
        assertEquals(listOf("b.flac"), c.filesNotIn(refreshed))
        assertEquals(1, refreshed.collections.size)
    }

    @Test fun pendingFollowsCollectionOrder() {
        val c = OfflineCatalog()
            .put(album("1", "a", "b"), listOf(t("a"), t("b")))
            .put(OfflineCollection(OfflineKind.Track, "z", "Z", trackIds = listOf("z")), listOf(t("z")))
            .downloaded("a", "a.mp3", 1, 320)
        assertEquals(listOf("b", "z"), c.pending.map { it.id })
        assertEquals(1, c.downloadedCount)
        assertEquals(listOf("a"), c.playable(c.collection(OfflineKind.Album, "1")!!).map { it.id })
    }

    @Test fun downloadedForARemovedTrackIsIgnored() {
        val c = OfflineCatalog().put(album("1", "a"), listOf(t("a"))).remove(OfflineKind.Album, "1")
        assertEquals(c, c.downloaded("a", "a.flac", 1, 0))
    }

    @Test fun jsonRoundTrip() {
        val c = OfflineCatalog()
            .put(
                playlist("9", "a", "b").copy(subtitle = "2 tracks", artworkId = "77", addedAt = 123),
                listOf(
                    OfflineTrack("a", "Ä title", "Artist", "Album", "5", 201.5, 3, 1, "c1", "flc", 900),
                    t("b"),
                ),
            )
            .downloaded("a", "a.flac", 123456789012, 0)
        assertEquals(c, OfflineCatalog.fromJson(c.toJson()))
        assertEquals(OfflineCatalog(), OfflineCatalog.fromJson("not json"))
    }

    // --- Server answers --------------------------------------------------------------------------

    @Test fun parsesPlaylistTracksSkippingRemoteOnes() {
        val r = Json.parseToJsonElement(
            """{"playlisttracks_loop":[
                {"id":12,"title":"One","artist":"A","album":"B","album_id":"4","duration":"200.5","tracknum":"3","coverid":"ab12","type":"flc","bitrate":"905kbps"},
                {"id":-9384,"title":"Radio","remote":1},
                {"id":13,"title":"Two","remote":"1"}
            ]}""",
        ).jsonObject
        val tracks = OfflineSource.parse(r, "playlisttracks_loop")
        assertEquals(1, tracks.size)
        val one = tracks.single()
        assertEquals(OfflineTrack("12", "One", "A", "B", "4", 200.5, 3, null, "ab12", "flc", 905, gainKnown = true), one)
    }

    // --- Downloading -----------------------------------------------------------------------------

    @Test fun resumesAnOriginalWithRange() = runBlocking {
        val server = MockWebServer().apply { start() }
        try {
            val dir = Files.createTempDirectory("dl").toFile()
            val partial = File(dir, "a.part").apply { writeBytes(ByteArray(10) { 1 }) }
            val dest = File(dir, "a.flac")
            server.enqueue(
                MockResponse().setResponseCode(206).setBody(Buffer().write(ByteArray(5) { 2 })),
            )
            val config = ServerConfig(server.hostName, server.port, "u", "p")
            val size = TrackDownloader().download(config, DownloadFormat("music/1/download", "flac", false), partial, dest)
            assertEquals(15L, size)
            val req = server.takeRequest()
            assertEquals("bytes=10-", req.getHeader("Range"))
            assertTrue(req.getHeader("Authorization")!!.startsWith("Basic "))
            assertEquals("/music/1/download", req.path)
            assertFalse(partial.exists())
            assertEquals(2, dest.readBytes().last().toInt())
        } finally {
            server.shutdown()
        }
    }

    @Test fun transcodedDownloadsStartOver() = runBlocking {
        val server = MockWebServer().apply { start() }
        try {
            val dir = Files.createTempDirectory("dl").toFile()
            val partial = File(dir, "a.part").apply { writeBytes(ByteArray(10)) }
            val dest = File(dir, "a.mp3")
            server.enqueue(MockResponse().setBody("mp3data"))
            val config = ServerConfig(server.hostName, server.port)
            val size = TrackDownloader().download(
                config,
                DownloadFormat("music/1/download.mp3?bitrate=320", "mp3", true),
                partial,
                dest,
            )
            assertEquals(7L, size)
            val req = server.takeRequest()
            assertNull(req.getHeader("Range"))
            assertEquals("/music/1/download.mp3?bitrate=320", req.path)
        } finally {
            server.shutdown()
        }
    }

    @Test fun anErrorKeepsNothing() = runBlocking {
        val server = MockWebServer().apply { start() }
        try {
            val dir = Files.createTempDirectory("dl").toFile()
            val dest = File(dir, "a.mp3")
            server.enqueue(MockResponse().setResponseCode(400))
            val result = runCatching {
                TrackDownloader().download(
                    ServerConfig(server.hostName, server.port),
                    DownloadFormat("music/1/download.mp3?bitrate=320", "mp3", true),
                    File(dir, "a.part"),
                    dest,
                )
            }
            assertTrue(result.isFailure)
            assertFalse(dest.exists())
        } finally {
            server.shutdown()
        }
    }
}

class LocalCopyTest {
    private fun info(json: String) = io.github.bakker.lyrion.core.offline.LocalCopy.parse(Json.parseToJsonElement(json).jsonObject)

    @Test fun nextTrackIsTheOneAfterTheCurrent() {
        val i = info("""{"time":"201.2","playlist repeat":0,"playlist_loop":[{"id":5},{"id":9}]}""")
        assertEquals("9" to 0.0, io.github.bakker.lyrion.core.offline.LocalCopy.pick(i, io.github.bakker.lyrion.core.offline.LocalCopy.Moment.Next))
        // The track ran out before the next stream came: that stream is still the next track.
        assertEquals("9" to 0.0, io.github.bakker.lyrion.core.offline.LocalCopy.pick(i, io.github.bakker.lyrion.core.offline.LocalCopy.Moment.AfterEnd))
    }

    @Test fun repeatTrackRepeatsTheCurrent() {
        val i = info("""{"time":"201.2","playlist repeat":"1","playlist_loop":[{"id":5},{"id":9}]}""")
        assertEquals("5" to 0.0, io.github.bakker.lyrion.core.offline.LocalCopy.pick(i, io.github.bakker.lyrion.core.offline.LocalCopy.Moment.Next))
    }

    @Test fun afterAStopTheCurrentTrackFromTheStart() {
        val i = info("""{"time":"0.2","playlist_loop":[{"id":5},{"id":9}]}""")
        assertEquals("5" to 0.0, io.github.bakker.lyrion.core.offline.LocalCopy.pick(i, io.github.bakker.lyrion.core.offline.LocalCopy.Moment.AfterStop))
    }

    @Test fun aSeekIsStreamed() {
        val i = info("""{"time":"63.5","playlist_loop":[{"id":5},{"id":9}]}""")
        assertNull(io.github.bakker.lyrion.core.offline.LocalCopy.pick(i, io.github.bakker.lyrion.core.offline.LocalCopy.Moment.AfterStop))
    }

    @Test fun unclearOrRemoteStreams() {
        val i = info("""{"time":"0","playlist_loop":[{"id":-77,"remote":1},{"id":9}]}""")
        assertNull(io.github.bakker.lyrion.core.offline.LocalCopy.pick(i, io.github.bakker.lyrion.core.offline.LocalCopy.Moment.AfterStop))
        assertNull(io.github.bakker.lyrion.core.offline.LocalCopy.pick(i, io.github.bakker.lyrion.core.offline.LocalCopy.Moment.Unclear))
        assertNull(io.github.bakker.lyrion.core.offline.LocalCopy.pick(info("""{"playlist_loop":[{"id":5}]}"""), io.github.bakker.lyrion.core.offline.LocalCopy.Moment.Next))
    }
}
