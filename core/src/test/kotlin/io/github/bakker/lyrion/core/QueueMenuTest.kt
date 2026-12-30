/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.model.Track
import io.github.bakker.lyrion.core.rpc.LmsClient
import io.github.bakker.lyrion.core.rpc.QueueControl
import io.github.bakker.lyrion.core.rpc.QueueItem
import io.github.bakker.lyrion.core.rpc.QueueRemove
import io.github.bakker.lyrion.core.rpc.QueueSort
import io.github.bakker.lyrion.core.rpc.QueueTransfer
import io.github.bakker.lyrion.core.rpc.removeFromQueue
import io.github.bakker.lyrion.core.rpc.removeQueueDuplicates
import io.github.bakker.lyrion.core.rpc.sortQueue
import io.github.bakker.lyrion.core.rpc.transferQueue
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class QueueMenuTest {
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

    private fun track(index: Int, title: String, artist: String?, album: String? = null, id: String? = "$index", remote: Boolean = false) =
        QueueItem(index, Track(id, title, artist, album, null, null, null, remote))

    @Test
    fun findsDuplicatesByTrackOrName() {
        val queue = listOf(
            track(0, "Roads", "Portishead", id = "5"),
            track(1, "ROADS", "portishead", id = "6"),
            track(2, "Roads", "Someone else", id = "7"),
            track(3, "Other title", "Portishead", id = "5"),
        )
        assertEquals(listOf(1, 3), QueueControl.duplicates(queue))
    }

    @Test
    fun movesASelectionToOnePlace() {
        fun after(indexes: List<Int>, to: Int) = "ABCDEF".toMutableList().apply {
            QueueControl.moves(indexes, to).forEach { (from, dest) -> add(dest, removeAt(from)) }
        }.joinToString("")
        assertEquals("BCADEF", after(listOf(0), 2))
        assertEquals("CABDEF", after(listOf(0, 1), 2))
        assertEquals("ABEFCD", after(listOf(4, 5), 2))
        assertEquals("BCAEDF", after(listOf(0, 4), 2))
    }

    @Test
    fun removesWhatBelongsTogether() = runTest {
        val entry = QueueItem(4, Track("1", "Kyrie", "Bach", "Mass", null, null, null, false, disc = 1, artistId = "3", albumId = "9", workId = "5"))
        assertEquals(QueueRemove.entries, QueueRemove.entries.filter { it.fits(entry.track) })
        assertEquals(listOf(QueueRemove.Track), QueueRemove.entries.filter { it.fits(track(0, "Radio", null).track) })
        repeat(2) { reply("{}") }
        client.removeFromQueue("p", entry, QueueRemove.Release)
        assertEquals(listOf("playlistcontrol", "cmd:delete", "album_id:9", "library_id:-1"), sent().second)
        client.removeFromQueue("p", entry, QueueRemove.Artist)
        assertEquals(listOf("playlistcontrol", "cmd:delete", "artist_id:3", "library_id:-1"), sent().second)
        reply(
            """{"playlist_tracks":4,"playlist_loop":[{"playlist index":0,"id":1,"title":"a","album_id":"9","disc":"1"},
               {"playlist index":1,"id":2,"title":"b","album_id":"9","disc":"2"},{"playlist index":2,"id":3,"title":"c","album_id":"8","disc":"1"},
               {"playlist index":3,"id":4,"title":"d","album_id":"9","disc":"1"}]}""",
        )
        reply("{}")
        client.removeFromQueue("p", entry, QueueRemove.Disc)
        sent()
        assertEquals("p" to listOf("material-skin-client", "remove-queue", "indexes:3,0"), sent())
    }

    @Test
    fun searchesRoundTheList() {
        val queue = listOf(track(0, "Roads", "Portishead", "Dummy"), track(1, "Teardrop", "Massive Attack"), track(2, "Glory Box", "Portishead"))
        assertEquals(0, QueueControl.find(queue, "portis", from = -1))
        assertEquals(2, QueueControl.find(queue, "portis", from = 0))
        assertEquals(0, QueueControl.find(queue, "portis", from = 2))
        assertEquals(2, QueueControl.find(queue, "portis", from = 0, backwards = true))
        assertEquals(0, QueueControl.find(queue, "dummy", from = 0))
        assertNull(QueueControl.find(queue, "nirvana", from = -1))
        assertNull(QueueControl.find(queue, " ", from = -1))
    }

    @Test
    fun groupsRunsOfOneRelease() {
        val queue = listOf(track(0, "a", "x", "One"), track(1, "b", "x", "One"), track(2, "c", "x", "Two"), track(3, "d", "x", "One"), track(4, "r", null, remote = true), track(5, "s", null, remote = true))
        assertEquals(listOf(2, 1, 1, 1, 1), QueueControl.releases(queue).map { it.size })
    }

    @Test
    fun sendsLmsMaterialsCommands() = runTest {
        reply("{}")
        client.sortQueue("p", QueueSort.Year, single = true)
        assertEquals("p" to listOf("material-skin-client", "sort-queue", "order:107"), sent())
        reply("""{"playlist_tracks":3,"playlist_loop":[{"playlist index":0,"id":1,"title":"a"},{"playlist index":1,"id":1,"title":"a"},{"playlist index":2,"id":1,"title":"a"}]}""")
        reply("{}")
        assertEquals(2, client.removeQueueDuplicates("p"))
        sent()
        assertEquals("p" to listOf("material-skin-client", "remove-queue", "indexes:2,1"), sent())
        reply("""{"error":"already synced"}""")
        assertTrue(runCatching { client.transferQueue("p", "q", QueueTransfer.Move) }.exceptionOrNull()?.message == "already synced")
        assertEquals("" to listOf("material-skin", "transferqueue", "from:p", "to:q", "mode:move"), sent())
    }
}
