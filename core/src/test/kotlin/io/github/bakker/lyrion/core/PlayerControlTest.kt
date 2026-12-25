package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.model.PlayMode
import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.rpc.LmsClient
import io.github.bakker.lyrion.core.rpc.PlayerControl
import io.github.bakker.lyrion.core.rpc.next
import io.github.bakker.lyrion.core.rpc.playPause
import io.github.bakker.lyrion.core.rpc.playerStatus
import io.github.bakker.lyrion.core.rpc.seek
import io.github.bakker.lyrion.core.rpc.setVolume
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PlayerControlTest {
    private lateinit var server: MockWebServer
    private lateinit var client: LmsClient
    private val ok = MockResponse().setBody("""{"result":{}}""")

    @Before fun start() {
        server = MockWebServer().apply { start() }
        client = LmsClient(ServerConfig(server.hostName, server.port))
    }

    @After fun stop() { server.shutdown() }

    private fun sentCommand(): Pair<String, List<String>> {
        val params = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["params"]!!.jsonArray
        return params[0].jsonPrimitive.content to params[1].jsonArray.map { it.jsonPrimitive.content }
    }

    @Test
    fun parsesLibraryTrackStatus() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"result":{"player_name":"Kitchen","player_connected":1,"power":1,"mode":"play",
                "time":83.52,"duration":245.3,"mixer volume":-35,"playlist_cur_index":"2","playlist_tracks":12,"playlist shuffle":2,"playlist repeat":"2",
                "playlist_timestamp":1765130000.123,"playlist_loop":[{"playlist index":2,"id":1234,"title":"Wish You Were Here","artist":"Pink Floyd",
                "album":"Wish You Were Here","duration":"334.2","coverid":"ab12cd34",
                "albumartist":"Various","year":"1975","tracknum":"11","disc":"4","disccount":"5"}],
                "sync_master":"11:22:33:44:55:66","sync_slaves":"aa:bb:cc:dd:ee:ff"}}""",
            ),
        )
        val s = client.playerStatus("aa:bb:cc:dd:ee:ff")
        assertEquals(PlayMode.Play, s.mode)
        assertEquals("Kitchen", s.playerName)
        assertEquals(83.52, s.position, 0.001)
        assertEquals(35, s.volume)
        assertTrue(s.isMuted)
        assertEquals(2, s.queueIndex)
        assertEquals(12, s.queueLength)
        assertEquals(io.github.bakker.lyrion.core.model.ShuffleMode.Releases, s.shuffle)
        assertEquals(io.github.bakker.lyrion.core.model.RepeatMode.Queue, s.repeat)
        assertEquals("Pink Floyd", s.currentTrack!!.artist)
        assertEquals("Various", s.currentTrack.albumArtist)
        assertEquals(1975, s.currentTrack.year)
        assertEquals("11", s.currentTrack.trackNumber)
        assertEquals(4, s.currentTrack.disc)
        assertEquals(5, s.currentTrack.discCount)
        assertTrue(s.isSynced)
        assertEquals(1765130000.123, s.playlistTimestamp!!, 0.0001)
        assertEquals(
            "http://${server.hostName}:${server.port}/music/ab12cd34/cover_300x300_o",
            PlayerControl.artworkUrl(client.config, s, 300),
        )
        val (player, cmd) = sentCommand()
        assertEquals("aa:bb:cc:dd:ee:ff", player)
        assertEquals("status", cmd[0])
        assertTrue(cmd.last().startsWith("tags:"))
    }

    @Test
    fun parsesStoppedPlayerWithEmptyQueueAndRadioArtwork() {
        val empty = Json.parseToJsonElement("""{"mode":"stop","power":0,"mixer volume":50,"playlist_tracks":0}""").jsonObject
        val s = PlayerControl.parseStatus("p", empty)
        assertEquals(PlayMode.Stop, s.mode)
        assertFalse(s.isPoweredOn)
        assertNull(s.currentTrack)
        assertFalse(s.isSynced)
        assertEquals(io.github.bakker.lyrion.core.model.ShuffleMode.Off, s.shuffle)
        assertNull(PlayerControl.artworkUrl(ServerConfig("h"), s))

        val radio = Json.parseToJsonElement(
            """{"mode":"play","playlist_loop":[{"title":"Radio 1","remote":1,"artwork_url":"https://img.example/r1.png"}]}""",
        ).jsonObject
        val url = PlayerControl.artworkUrl(ServerConfig("h", 9000), PlayerControl.parseStatus("p", radio), 300)!!
        assertTrue(url.startsWith("http://h:9000/imageproxy/https%3A%2F%2Fimg.example%2Fr1.png/image_300x300"))
    }

    @Test
    fun sendsTransportCommands() = runTest {
        repeat(4) { server.enqueue(ok) }
        client.playPause("p", PlayMode.Play)
        assertEquals(listOf("pause", "1"), sentCommand().second)
        client.next("p")
        assertEquals(listOf("playlist", "index", "+1"), sentCommand().second)
        client.setVolume("p", 140)
        assertEquals(listOf("mixer", "volume", "100"), sentCommand().second)
        client.seek("p", 61.25)
        assertEquals(listOf("time", "61.3"), sentCommand().second)
    }

    /** LMS restarts the track on "play" when the player was paused and then switched off (#77). */
    @Test
    fun playSwitchesThePlayerOnBeforeResuming() = runTest {
        repeat(3) { server.enqueue(ok) }
        client.playPause("p", PlayMode.Stop)
        assertEquals(listOf("power", "1"), sentCommand().second)
        assertEquals(listOf("pause", "0"), sentCommand().second)
        client.playPause("p", PlayMode.Pause)
        assertEquals(listOf("pause", "0"), sentCommand().second)
    }
}
