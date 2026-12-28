/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */


package io.github.bakker.lyrion.app.playback

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import io.github.bakker.lyrion.app.R
import io.github.bakker.lyrion.app.data.SettingsStore
import io.github.bakker.lyrion.app.playback.CarLibrary.PlayRequest
import io.github.bakker.lyrion.core.car.CarTab
import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.rpc.LibraryKind
import io.github.bakker.lyrion.core.rpc.LmsClient
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The library as Android Auto reads it, against a made-up server. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class CarLibraryTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private lateinit var server: MockWebServer
    private lateinit var lms: LmsClient
    private lateinit var settings: SettingsStore
    private lateinit var library: CarLibrary

    /** The "result" for a request that contains the key. */
    private val answers = linkedMapOf<String, String>()

    @Before fun start() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = request.body.readUtf8()
                val answer = answers.entries.firstOrNull { body.contains(it.key) }?.value ?: "{}"
                return MockResponse().setBody("""{"result":$answer}""")
            }
        }
        server.start()
        lms = LmsClient(ServerConfig(server.hostName, server.port))
        settings = SettingsStore(context)
        library = CarLibrary(context.packageName, settings) { "aa" }
    }

    @After fun stop() { server.shutdown() }

    private fun open(id: String): List<MediaItem> = runBlocking { library.children(lms, id, hasDownloads = false) }
    private val MediaItem.title get() = mediaMetadata.title.toString()

    @Test
    fun everythingWithoutATabIsInMyMusic() {
        assertEquals(listOf("Random Releases", "My Music", "Favorites", "Players"), library.rootChildren().map { it.title })
        val other = open(CarLibrary.MY_MUSIC).map { it.title }
        assertTrue(other.containsAll(listOf("Playlists", "Libraries", "Copy queue from player", "Years", "Unplayed Releases")))
        assertTrue("Players" !in other)
        settings.carTabs = listOf(CarTab.Playlists) + (CarTab.entries - CarTab.Playlists)
        assertEquals("Playlists", library.rootChildren().first().title)
        assertTrue("Players" in open(CarLibrary.MY_MUSIC).map { it.title })
    }

    @Test
    fun albumPlaysFromTheChosenTrack() {
        answers["album_id:7"] = """{"titles_loop":[{"id":11,"title":"One","tracknum":1},{"id":12,"title":"Two","tracknum":2}]}"""
        val rows = open("album:7")
        assertEquals(listOf("Play album", "Add to queue", "1. One", "2. Two"), rows.map { it.title })
        assertEquals(rows.size, rows.map { it.mediaId }.distinct().size)
        val from = library.parse(rows[3].mediaId) as PlayRequest.From
        assertEquals(LibraryKind.Album, from.item.kind)
        assertEquals(Triple("7", 1, "12"), Triple(from.item.id, from.index, from.trackId))
        assertEquals("7", (library.parse(rows[1].mediaId) as PlayRequest.AddToQueue).item.id)
        assertEquals(0, (library.parse(rows[0].mediaId) as PlayRequest.From).index)
    }

    /** Android Auto plays an item that is both browsable and playable, and never opens it. */
    @Test
    fun albumsOpenUnlessTheyShouldPlayAtOnce() {
        answers["sort:new"] = """{"count":1,"albums_loop":[{"id":7,"album":"Dummy"}]}"""
        fun flags() = open("cat:NewMusic").single().mediaMetadata.let { it.isBrowsable to it.isPlayable }
        assertEquals(true to false, flags())
        settings.carAlbumPlays = true
        assertEquals(false to true, flags())
    }

    /** Without such an activity Android Auto doesn't offer the app for spoken requests. */
    @Test
    fun takesSpokenRequests() {
        val intent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).setPackage(context.packageName)
        val found = context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        assertEquals(listOf(PlayFromSearchActivity::class.java.name), found.map { it.activityInfo.name })
    }

    @Test
    fun longListsGoByLetter() {
        val albums = (1..200).joinToString(",") { """{"id":$it,"album":"Album $it","textkey":"${if (it <= 150) "A" else "B"}LBUM"}""" }
        answers["sort:album"] = """{"count":200,"albums_loop":[$albums]}"""
        val rows = open("cat:Releases")
        assertEquals("Jump to letter", rows.first().title)
        assertEquals("Show all 150 releases", rows[1].title)
        assertEquals(listOf("A", "B"), open(rows.first().mediaId).map { it.title })
        assertEquals(150, open(rows[1].mediaId).size)
    }

    @Test
    fun cutsListsAndroidAutoCannotTake() {
        val items = List(1200) { MediaItem.Builder().setMediaId("album:$it").build() }
        val first = library.cut("cat:NewMusic", items, 0)
        assertEquals(501, first.size)
        assertEquals("cat:NewMusic" to 500, library.more(first.last().mediaId))
        assertEquals(200, library.cut("cat:NewMusic", items, 1000).size)
    }

    @Test
    fun opensAndPlaysFavorites() {
        answers["favorites"] = """{"loop_loop":[{"id":"0","name":"Folder","hasitems":2},
            {"id":"1","name":"Pink Floyd","url":"db:contributor.name=Pink%20Floyd"},{"id":"2","name":"Radio 1","url":"http://x"}]}"""
        val (folder, artist, radio) = open(CarLibrary.FAVORITES)
        assertEquals(false, folder.mediaMetadata.isPlayable)
        assertEquals(true, artist.mediaMetadata.isBrowsable)
        assertEquals(false, artist.mediaMetadata.isPlayable)
        // Not in the library: it can still be played.
        val fallback = open(artist.mediaId).single()
        assertEquals("Play Pink Floyd", fallback.title)
        assertEquals(PlayRequest.PlayFavorite("1"), library.parse(fallback.mediaId))
        assertEquals(PlayRequest.PlayFavorite("2"), library.parse(radio.mediaId))
    }

    @Test
    fun imagesAreAskedFromTheServerInTheRightSize() {
        assertEquals("imageproxy/x/image_300x300_f.png", ArtworkProvider.serverPath("/imageproxy/x/image.png"))
        assertEquals("music/ab12/cover_300x300_f", ArtworkProvider.serverPath("music/ab12/cover"))
        assertEquals("imageproxy/https%3A%2F%2Fx.y%2Fa.png/image_300x300_f", ArtworkProvider.serverPath("https://x.y/a.png"))
        assertEquals("plugins/A/html/a.png", ArtworkProvider.serverPath("/plugins/A/html/a.png"))
    }

    @Test
    fun everyIconDraws() {
        val icons = R.drawable::class.java.fields.filter { it.name.startsWith("ic_car_") }
        assertTrue(icons.size > 30)
        icons.forEach { assertNotNull(it.name, ContextCompat.getDrawable(context, it.getInt(null))) }
    }
}
