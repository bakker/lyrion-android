package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.rpc.AlbumGrouping
import io.github.bakker.lyrion.core.rpc.BrowseCategory
import io.github.bakker.lyrion.core.rpc.LibraryKind
import io.github.bakker.lyrion.core.rpc.LmsClient
import io.github.bakker.lyrion.core.rpc.QueueAction
import io.github.bakker.lyrion.core.rpc.albumTracks
import io.github.bakker.lyrion.core.rpc.albums
import io.github.bakker.lyrion.core.rpc.artists
import io.github.bakker.lyrion.core.rpc.browse
import io.github.bakker.lyrion.core.rpc.groupDiscs
import io.github.bakker.lyrion.core.rpc.queueItem
import io.github.bakker.lyrion.core.rpc.LibraryItem
import io.github.bakker.lyrion.core.rpc.favoriteUrl
import io.github.bakker.lyrion.core.rpc.playlists
import io.github.bakker.lyrion.core.rpc.queueInTurn
import io.github.bakker.lyrion.core.rpc.queueRandomRelease
import io.github.bakker.lyrion.core.rpc.removePlaylistDuplicates
import io.github.bakker.lyrion.core.rpc.renamePlaylist
import io.github.bakker.lyrion.core.rpc.setFavorite
import io.github.bakker.lyrion.core.rpc.search
import io.github.bakker.lyrion.core.rpc.workAlbums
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
    fun browsesMyMusicCategories() = runTest {
        reply("""{"count":1,"albums_loop":[{"id":77,"album":"Dummy","artist":"Portishead"}]}""")
        val random = client.browse(BrowseCategory.RandomReleases)
        assertEquals("Dummy", random.items.single().title)
        assertEquals(listOf("albums", "0", "300", "sort:random", "tags:alyjq2ES"), sent().second)

        reply("""{"count":1,"artists_loop":[{"id":5,"artist":"Pink Floyd"}]}""")
        client.browse(BrowseCategory.AlbumArtists)
        assertTrue(sent().second.contains("role_id:ALBUMARTIST"))

        reply("""{"count":1,"works_loop":[{"work_id":9,"work":"Goldberg Variations","composer":"Bach","composer_id":3,"artwork_track_id":"ab"}]}""")
        val work = client.browse(BrowseCategory.Works).items.single()
        assertEquals(LibraryKind.Work, work.kind)
        assertEquals("Bach", work.subtitle)
        assertEquals("works", sent().second[0])

        reply("""{"count":0,"albums_loop":[]}""")
        client.workAlbums(work)
        val cmd = sent().second
        assertTrue(cmd.contains("work_id:9") && cmd.contains("composer_id:3"))

        reply("{}")
        client.queueItem("p", work, QueueAction.Play)
        assertEquals("p" to listOf("playlistcontrol", "cmd:load", "work_id:9", "composer_id:3"), sent())
    }

    @Test
    fun readsLmsMaterialBadges() = runTest {
        reply(
            """{"count":4,"albums_loop":[
               {"id":1,"album":"Live at Wembley '86","disccount":2,"group_count":1,"contiguous_groups":1},
               {"id":2,"album":"Fantasies & Delusions","disccount":1,"group_count":8,"contiguous_groups":1},
               {"id":3,"album":"Shuffled","group_count":3,"contiguous_groups":0},
               {"id":4,"album":"Highway Song Live","extid":"spotify:album:4Xx"}]}""",
        )
        val (live, classical, shuffled, spotify) = client.browse(BrowseCategory.RandomReleases).items
        assertEquals(AlbumGrouping.Discs, live.grouping(groupDiscs = true))
        assertEquals(AlbumGrouping.None, live.grouping(groupDiscs = false))
        assertEquals(AlbumGrouping.Groups, classical.grouping(groupDiscs = true))
        assertEquals(AlbumGrouping.None, shuffled.grouping(groupDiscs = true))
        assertEquals("spotify", spotify.service)
        sent()

        reply("""{"_p2":"1"}""")
        assertTrue(client.groupDiscs())
        assertEquals(listOf("pref", "groupdiscs", "?"), sent().second)

        reply("""{"count":1,"albums_loop":[{"id":5,"album":"St Matthew Passion"}]}""")
        val work = client.workAlbums(io.github.bakker.lyrion.core.rpc.LibraryItem(LibraryKind.Work, "9", "")).items.single()
        assertEquals(AlbumGrouping.Groups, work.grouping(groupDiscs = false))
    }

    @Test
    fun searchesAndQueues() = runTest {
        reply("""{"count":1,"artists_loop":[{"id":6,"artist":"Portishead"}]}""")
        reply("""{"count":1,"albums_loop":[{"id":77,"album":"Dummy","artist":"Portishead"}]}""")
        reply("""{"count":1,"titles_loop":[{"id":2,"title":"Sour Times","artist":"Portishead","album":"Dummy"}]}""")
        val r = client.search("porti")
        assertEquals("Portishead", r.artists.single().title)
        assertEquals("77", r.albums.single().id)
        assertEquals("Sour Times", r.tracks.single().title)
        assertEquals("Portishead · Dummy", r.tracks.single().subtitle)
        repeat(3) { assertTrue(sent().second.contains("search:porti")) }

        reply("{}")
        client.queueItem("player1", r.albums.single(), QueueAction.Add)
        assertEquals("player1" to listOf("playlistcontrol", "cmd:add", "album_id:77"), sent())
    }

    @Test
    fun favoritesAnAlbumAsLmsMaterialDoes() = runTest {
        reply("""{"count":1,"albums_loop":[{"id":7,"album":"What's Up? (Live)","artist":"4 Non Blondes","artist_id":"3","artwork_track_id":"ab"}]}""")
        val album = client.albums().items.single()
        assertEquals("3", album.links?.artistId)
        val url = "db:album.title=What's%20Up%3F%20(Live)&contributor.name=4%20Non%20Blondes"
        assertEquals(url, favoriteUrl(album))
        assertEquals("spotify:album:x", favoriteUrl(album.copy(extId = "spotify:album:x")))
        sent()
        reply("""{"exists":0}""")
        reply("{}")
        client.setFavorite(album, true)
        assertEquals(listOf("favorites", "exists", url), sent().second)
        assertEquals(listOf("favorites", "add", "url:$url", "title:What's Up? (Live)", "type:audio", "hasitems:1", "icon:music/ab/cover"), sent().second)
        reply("{}")
        client.setFavorite(album, false)
        assertEquals(listOf("favorites", "delete", "url:$url"), sent().second)
    }

    @Test
    fun namesOtherFavoritesAsLmsMaterialDoes() {
        assertEquals("db:contributor.name=AC%2FDC", favoriteUrl(LibraryItem(LibraryKind.Artist, "1", "AC/DC")))
        assertEquals("db:genre.name=Trip%20Hop", favoriteUrl(LibraryItem(LibraryKind.Genre, "1", "Trip Hop")))
        assertEquals("db:year.id=1994", favoriteUrl(LibraryItem(LibraryKind.Year, "1994", "1994")))
        assertEquals("db:work.title=Mass&composer.name=Bach", favoriteUrl(LibraryItem(LibraryKind.Work, "1", "Mass", "Bach")))
        assertEquals("file:///p.m3u", favoriteUrl(LibraryItem(LibraryKind.Playlist, "1", "p", url = "file:///p.m3u")))
        assertEquals(null, favoriteUrl(LibraryItem(LibraryKind.Track, "1", "t")))
    }

    @Test
    fun queuesARandomRelease() = runTest {
        reply("""{"count":9,"albums_loop":[{"id":7,"album":"Dummy"}]}""")
        reply("{}")
        assertEquals("Dummy", client.queueRandomRelease("p", LibraryItem(LibraryKind.Artist, "3", "Portishead"), listOf("genre_id:2")))
        val query = sent().second
        assertEquals(listOf("albums", "0", "1"), query.take(3))
        assertTrue(query.containsAll(listOf("artist_id:3", "sort:random", "genre_id:2")))
        assertEquals("p" to listOf("playlistcontrol", "cmd:add", "album_id:7"), sent())
        reply("""{"count":0}""")
        assertEquals(null, client.queueRandomRelease("p", LibraryItem(LibraryKind.Year, "1900", "1900")))
    }

    @Test
    fun knowsWhichPlaylistsCanBeChanged() = runTest {
        reply("""{"count":2,"playlists_loop":[{"id":1,"playlist":"Mine","url":"file:///m.m3u","remote":0},{"id":2,"playlist":"Theirs","extid":"spotify:playlist:x"}]}""")
        val (mine, theirs) = client.playlists().items
        assertEquals("file:///m.m3u" to false, mine.url to mine.remote)
        assertTrue(theirs.remote)
    }

    @Test
    fun renamesAPlaylistUnlessItWouldReplaceAnother() = runTest {
        reply("""{"overwritten_playlist_id":8}""")
        val error = runCatching { client.renamePlaylist("7", "Taken") }.exceptionOrNull()
        assertTrue(error is java.io.IOException)
        assertEquals(listOf("playlists", "rename", "playlist_id:7", "newname:Taken", "dry_run:1"), sent().second)
        assertEquals(1, server.requestCount)
        reply("{}")
        reply("{}")
        client.renamePlaylist("7", "Free")
        sent()
        assertEquals(listOf("playlists", "rename", "playlist_id:7", "newname:Free"), sent().second)
    }

    @Test
    fun removesDuplicatesFromAPlaylist() = runTest {
        val tracks = """{"count":3,"playlisttracks_loop":[{"id":1,"title":"Roads","artist":"Portishead"},{"id":2,"title":"Roads","artist":"Other"},{"id":3,"title":"ROADS","artist":"portishead"}]}"""
        repeat(2) { reply(tracks) }
        reply("{}")
        assertEquals(1, client.removePlaylistDuplicates("7"))
        repeat(2) { sent() }
        assertEquals(listOf("playlists", "edit", "cmd:delete", "playlist_id:7", "index:2"), sent().second)
    }

    @Test
    fun queuesSeveralAlbums() = runTest {
        repeat(3) { reply("{}") }
        val albums = listOf("1", "2").map { LibraryItem(LibraryKind.Album, it, "") }
        client.queueInTurn("p", albums, play = true, shuffle = true)
        assertEquals(
            listOf(listOf("playlist", "shuffle", "1"), listOf("playlistcontrol", "cmd:load", "album_id:1"), listOf("playlistcontrol", "cmd:add", "album_id:2")),
            List(3) { sent().second },
        )
    }
}
