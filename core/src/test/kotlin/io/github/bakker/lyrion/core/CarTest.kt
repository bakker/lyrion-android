package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.car.CarTab
import io.github.bakker.lyrion.core.car.Letters
import io.github.bakker.lyrion.core.car.Ratings
import io.github.bakker.lyrion.core.car.ReleaseTypes
import io.github.bakker.lyrion.core.car.UnplayedAlbums
import io.github.bakker.lyrion.core.car.VoiceSearch
import io.github.bakker.lyrion.core.car.rediscoverAlbums
import io.github.bakker.lyrion.core.car.unplayedAlbumIds
import io.github.bakker.lyrion.core.discovery.ServerDiscovery
import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.rpc.Favorite
import io.github.bakker.lyrion.core.rpc.LibraryItem
import io.github.bakker.lyrion.core.rpc.LibraryKind
import io.github.bakker.lyrion.core.rpc.LmsClient
import io.github.bakker.lyrion.core.rpc.QueueCopy
import io.github.bakker.lyrion.core.rpc.SearchResults
import io.github.bakker.lyrion.core.rpc.copyQueue
import io.github.bakker.lyrion.core.rpc.playFrom
import io.github.bakker.lyrion.core.rpc.queueTracks
import io.github.bakker.lyrion.core.rpc.removeFromPlaylist
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** What Android Auto's library is built from. */
class CarTest {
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

    private fun json(s: String) = Json.parseToJsonElement(s).jsonObject
    private fun item(kind: LibraryKind, title: String, subtitle: String? = null, sortKey: String? = null) =
        LibraryItem(kind, title, title, subtitle, sortKey = sortKey)

    @Test
    fun keepsTheTabOrderAndFillsItUp() {
        val order = CarTab.parse("players,nonsense,random,players")
        assertEquals(listOf(CarTab.Players, CarTab.Random, CarTab.MyMusic), order.take(3))
        assertEquals(CarTab.entries.toSet(), order.toSet())
        assertEquals(order, CarTab.parse(CarTab.serialize(order)))
        assertEquals(CarTab.entries, CarTab.parse(null))
    }

    @Test
    fun alwaysShowsMyMusic() {
        assertEquals(
            listOf(CarTab.Random, CarTab.MyMusic, CarTab.Favorites, CarTab.Players),
            CarTab.visible(CarTab.parse(null), hasDownloads = true),
        )
        val last = CarTab.parse("random,favorites,downloads,players,playlists,mymusic")
        assertEquals(listOf(CarTab.Random, CarTab.Favorites, CarTab.Players, CarTab.MyMusic), CarTab.visible(last, hasDownloads = false))
    }

    @Test
    fun filesByLetter() {
        val items = listOf(
            item(LibraryKind.Artist, "10cc"), item(LibraryKind.Artist, "Émilie Simon"), item(LibraryKind.Artist, "Eels"),
            item(LibraryKind.Artist, "The Beatles", sortKey = "BEATLES"), item(LibraryKind.Artist, "Земфира"),
        )
        assertEquals(
            listOf("123" to 1, "B" to 1, "E" to 2, "#" to 1),
            Letters.group(items).map { it.first to it.second.size },
        )
    }

    @Test
    fun addsUpPlaysOverPages() = runTest {
        reply("""{"count":3,"titles_loop":[{"id":1,"album_id":"7","playcount":"2"},{"id":2,"album_id":"8"}]}""")
        reply("""{"count":3,"titles_loop":[{"id":3,"album_id":"7"}]}""")
        assertEquals(listOf("8"), client.unplayedAlbumIds(pageSize = 2))
        assertEquals("0", sent().second[1])
        assertEquals("2", sent().second[1])
        // The library changed halfway: no answer rather than a wrong one.
        reply("""{"count":3,"titles_loop":[{"id":1,"album_id":"7"}]}""")
        reply("""{"count":9,"titles_loop":[{"id":2,"album_id":"7"}]}""")
        assertNull(client.unplayedAlbumIds(pageSize = 1))
    }

    @Test
    fun keepsTheUnplayedOrderForADay() {
        val ids = (1..50).map { "$it" }
        val today = UnplayedAlbums.orderFor("2026-12-28", ids)
        assertEquals(today, UnplayedAlbums.orderFor("2026-12-28", ids.reversed()))
        assertEquals(today - "7", UnplayedAlbums.orderFor("2026-12-28", ids - "7"))
        assertTrue(today != UnplayedAlbums.orderFor("2026-12-29", ids))
    }

    @Test
    fun hasNoRediscoverListWithoutThePlugin() = runTest {
        server.enqueue(MockResponse().setBody(""))
        assertEquals(emptyList<LibraryItem>(), client.rediscoverAlbums())
    }

    @Test
    fun groupsReleaseTypes() {
        val albums = listOf("SINGLE", "ALBUM", "MIXTAPE", null).mapIndexed { i, t -> LibraryItem(LibraryKind.Album, "$i", "$i", releaseType = t) }
        assertEquals(listOf("Albums" to 2, "Singles" to 1, "Mixtape" to 1), ReleaseTypes.group(albums).map { it.first to it.second.size })
    }

    @Test
    fun understandsSpokenRequests() {
        val dummy = item(LibraryKind.Album, "Dummy", "Portishead")
        val other = item(LibraryKind.Track, "Dummy", "Someone · Else")
        val results = SearchResults(emptyList(), listOf(dummy), listOf(other))
        val (whole, split) = VoiceSearch.requests("dummy by portishead")
        assertEquals("dummy by portishead", whole.term)
        assertEquals(dummy, VoiceSearch.pick(split, results))
        assertEquals(1, VoiceSearch.requests("Dummy").size)

        val artist = item(LibraryKind.Artist, "Beyoncé")
        val found = SearchResults(listOf(artist), emptyList(), listOf(item(LibraryKind.Track, "Beyonce tribute")))
        assertEquals(artist, VoiceSearch.pick(VoiceSearch.Request("beyonce"), found))
        val mine = item(LibraryKind.Playlist, "Road trip")
        assertEquals(mine, VoiceSearch.pick(VoiceSearch.Request("road trip"), SearchResults(emptyList(), emptyList(), emptyList()), listOf(mine)))
        assertNull(VoiceSearch.pick(VoiceSearch.Request("zzz"), SearchResults(emptyList(), emptyList(), emptyList()), listOf(mine)))
    }

    @Test
    fun ratesRound() {
        assertEquals(listOf(5, 4, 3, 2, 1, 0), listOf(0, 100, 80, 60, 40, 20).map(Ratings::next))
        assertEquals(4, Ratings.stars(70))
    }

    @Test
    fun splitsARequestUnlessSomethingIsCalledThat() = runTest {
        val dummy = item(LibraryKind.Album, "Dummy", "Portishead · 1994")
        val mention = item(LibraryKind.Track, "Tribute", "Someone · Else")
        val none = SearchResults(emptyList(), emptyList(), emptyList())
        // The whole phrase turns up in some comment: the album is still what was meant.
        val phrase = none.copy(tracks = listOf(mention))
        assertEquals(dummy, VoiceSearch.find("Dummy by Portishead") { if (it == "Dummy") none.copy(albums = listOf(dummy)) else phrase })
        assertEquals(mention, VoiceSearch.find("Dummy by Portishead") { if (it == "Dummy") none else phrase })
        val stand = item(LibraryKind.Track, "Stand by Me", "Ben E. King")
        assertEquals(stand, VoiceSearch.find("stand by me") { none.copy(tracks = listOf(stand)) })
    }

    @Test
    fun readsFavorites() {
        val (folder, artist, radio) = Favorite.parse(
            json(
                """{"loop_loop":[{"id":"0","name":"Radio","hasitems":1},
                {"id":"1","name":"Pink Floyd","hasitems":0,"url":"db:contributor.name=Pink%20Floyd"},
                {"id":"2","title":"Radio 1","image":"/imageproxy/x/image.png","url":"http://x/stream"}]}""",
            ),
        )
        assertTrue(folder.isFolder)
        assertEquals("Pink Floyd", artist.artistName)
        assertNull(radio.artistName ?: radio.albumName)
        assertEquals("Radio 1", radio.name)
    }

    @Test
    fun playsAnAlbumFromATrack() = runTest {
        reply("""{"titles_loop":[{"id":11,"title":"a"},{"id":12,"title":"b"},{"id":13,"title":"c"}]}""")
        reply("{}")
        client.playFrom("p", LibraryItem(LibraryKind.Album, "7", ""), 0, "13")
        sent()
        assertEquals("p" to listOf("playlistcontrol", "cmd:load", "track_id:11,12,13", "play_index:2", "library_id:-1"), sent())
        reply("{}")
        client.libraryId = "lib1"
        client.playFrom("p", LibraryItem(LibraryKind.Playlist, "9", ""), 4, "13")
        assertEquals(listOf("playlistcontrol", "cmd:load", "playlist_id:9", "play_index:4", "library_id:lib1"), sent().second)
    }

    @Test
    fun playsOneDiscOfAnAlbum() = runTest {
        reply("""{"titles_loop":[{"id":11,"title":"a","disc":"1"},{"id":12,"title":"b","disc":"2"},{"id":13,"title":"c","disc":"2"}]}""")
        reply("{}")
        client.playFrom("p", LibraryItem(LibraryKind.Album, "7", ""), 0, "13", discOnly = true)
        sent()
        assertEquals(listOf("playlistcontrol", "cmd:load", "track_id:12,13", "play_index:1", "library_id:-1"), sent().second)
    }

    @Test
    fun queuesSelectedTracks() = runTest {
        repeat(3) { reply("{}") }
        client.queueTracks("p", listOf("3", "1", "3"), play = true, shuffle = true)
        assertEquals(listOf("playlist", "shuffle", "1"), sent().second)
        assertEquals(listOf("playlistcontrol", "cmd:load", "track_id:3,1", "library_id:-1"), sent().second)
        assertEquals(listOf("playlistcontrol", "cmd:add", "track_id:3", "library_id:-1"), sent().second)
    }

    @Test
    fun removesFromAPlaylistOnlyWhatWasShown() = runTest {
        val tracks = """{"playlisttracks_loop":[{"id":1,"title":"a"},{"id":2,"title":"b"},{"id":1,"title":"a"}]}"""
        reply(tracks)
        repeat(2) { reply("{}") }
        client.removeFromPlaylist("9", mapOf(0 to "1", 2 to "1"))
        sent()
        assertEquals(listOf("playlists", "edit", "cmd:delete", "playlist_id:9", "index:2"), sent().second)
        assertEquals(listOf("playlists", "edit", "cmd:delete", "playlist_id:9", "index:0"), sent().second)
        reply(tracks)
        assertTrue(runCatching { client.removeFromPlaylist("9", mapOf(1 to "1")) }.isFailure)
    }

    @Test
    fun addsRepeatedTracksInSeparateCommands() {
        fun track(id: String) = QueueCopy.Entry(id, "file:///$id")
        val commands = QueueCopy.addCommands(listOf(track("1"), track("2"), track("1"), QueueCopy.Entry(null, "http://radio"), track("3")))
        assertEquals(
            listOf("track_id:1,2", "track_id:1", "http://radio", "track_id:3"),
            commands.map { it[2] },
        )
    }

    @Test
    fun putsTheOldQueueBackWhenACopyFails() {
        reply("""{"playlist_tracks":2,"playlist_cur_index":"1","time":30,"playlist_loop":[{"id":1,"url":"a"},{"id":2,"url":"b"}]}""")
        reply("""{"playlist_tracks":1,"playlist_cur_index":"0","playlist_loop":[{"id":5,"url":"c"}]}""")
        repeat(3) { reply("{}") }
        reply("""{"playlist_tracks":1}""") // one track went missing
        repeat(3) { reply("{}") }
        reply("""{"playlist_tracks":1}""")
        reply("{}")
        assertThrows(IOException::class.java) { runBlocking { client.copyQueue("from", "to") } }
        val all = List(server.requestCount) { sent() }
        assertEquals("from", all[0].first)
        assertTrue(all.drop(1).all { it.first == "to" })
        assertEquals("track_id:1,2", all[4].second[2])
        assertEquals("track_id:5", all[8].second[2])
        // Selected without playing.
        assertEquals(listOf("playlist", "index", "0", "0", "1"), all.last().second)
    }

    @Test
    fun listsTheHostsOfAHotspot() {
        val phone = InetAddress.getByName("192.168.43.1") as Inet4Address
        val hosts = ServerDiscovery.subnetHosts(phone, 24)
        assertEquals(253, hosts.size)
        assertEquals("192.168.43.2", hosts.first().hostAddress)
        assertEquals("192.168.43.254", hosts.last().hostAddress)
        assertTrue(ServerDiscovery.subnetHosts(phone, 16).isEmpty())
    }
}
