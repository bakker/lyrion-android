/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import coil3.annotation.ExperimentalCoilApi
import coil3.asImage
import coil3.compose.AsyncImagePreviewHandler
import coil3.compose.LocalAsyncImagePreviewHandler
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.bakker.lyrion.app.LyrionApp
import io.github.bakker.lyrion.app.data.SettingsStore
import io.github.bakker.lyrion.app.offline.DownloadProgress
import io.github.bakker.lyrion.app.quality.MediaQualityStatus
import io.github.bakker.lyrion.app.quality.StreamNetwork
import io.github.bakker.lyrion.app.remote.RemoteAccess
import io.github.bakker.lyrion.app.remote.RemoteMode
import io.github.bakker.lyrion.app.remote.TailscaleNode
import io.github.bakker.lyrion.core.model.PlayMode
import io.github.bakker.lyrion.core.model.Player
import io.github.bakker.lyrion.core.model.PlayerStatus
import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.model.ServerStatus
import io.github.bakker.lyrion.core.model.ShuffleMode
import io.github.bakker.lyrion.core.model.Track
import io.github.bakker.lyrion.core.offline.DownloadEstimate
import io.github.bakker.lyrion.core.offline.OfflineCatalog
import io.github.bakker.lyrion.core.offline.OfflineCollection
import io.github.bakker.lyrion.core.offline.OfflineKind
import io.github.bakker.lyrion.core.offline.OfflineTrack
import io.github.bakker.lyrion.core.quality.StreamQuality
import io.github.bakker.lyrion.core.remote.TailnetPeer
import io.github.bakker.lyrion.core.remote.TailscaleStatus
import io.github.bakker.lyrion.core.rpc.LibraryItem
import io.github.bakker.lyrion.core.rpc.LibraryKind
import io.github.bakker.lyrion.core.rpc.QueueItem
import io.github.bakker.lyrion.core.rpc.QueuePage
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Pictures of what LyrAMP adds to lms-material, to show to other people (forum posts, the README).
 * They are the app's real screens; the music and its covers are invented, so nobody's artwork,
 * server or phone is in them. They land in app/build/screenshots/ as forum-*.png.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-night-xxhdpi", application = Application::class)
class ForumScreenshotsTest {

    @Test fun phoneAsPlayer() = shot("phone-as-player") { NowPlayingContent(playing, ForumUi, cover, ShellPreview.Drawer) }

    @Test fun nowPlaying() = shot("now-playing") { NowPlayingContent(playing, ForumUi, cover) }

    @Test fun allVolumes() = shot("all-volumes") { NowPlayingContent(playing, ForumUi, cover, ShellPreview.Volume) }

    @Test fun downloadAlbum() = shot("download-album") {
        val album = LibraryItem(LibraryKind.Album, "tide", "Harbour Lights", "The Paper Lanterns", "tide")
        LibraryContent(
            playing.copy(
                screen = Screen.Library,
                libraryStack = listOf(LibraryView.Home, LibraryView.Tracks(album)),
                libraryItems = tide.map { LibraryItem(LibraryKind.Track, it.id!!, it.title, it.artist, "tide", it.duration, it.trackNumber!!.toInt()) },
                offline = tideDownloading,
                downloadProgress = DownloadProgress(tide[5].title, 3, 18_000_000, 29_000_000),
            ),
            ForumUi, cover,
        )
    }

    @Test fun onThisPhone() = shot("on-this-phone") {
        LibraryContent(
            offlinePlaying.copy(
                screen = Screen.Library,
                libraryStack = listOf(LibraryView.Downloads),
                libraryItems = OfflineUi.collections(catalog),
            ),
            ForumUi, cover,
        )
    }

    @Test fun offline() = shot("offline-now-playing") { NowPlayingContent(offlinePlaying, ForumUi, cover) }

    /** The Save queue dialog, laid out here with its body: Robolectric captures no dialog windows. */
    @Test fun saveQueue() = shot("save-queue") {
        Box {
            QueueContent(playing.copy(screen = Screen.Queue), ForumUi, cover)
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.6f)))
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
            ) {
                Column(Modifier.padding(24.dp)) {
                    Text("Save play queue", style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(16.dp))
                    SaveQueueFields(
                        info = SaveQueueInfo(
                            existing = listOf("Sunday morning"),
                            estimate = DownloadEstimate(tracks = 42, alreadyOnPhone = 6, bytes = 1_150_000_000, skipped = 0),
                            estimating = false,
                            freeBytes = 40_000_000_000,
                        ),
                        name = "Train journey",
                        onName = {},
                        download = true,
                        onDownload = {},
                        submit = {},
                    )
                    Spacer(Modifier.height(24.dp))
                    Row(Modifier.align(Alignment.End)) {
                        TextButton(onClick = {}) { Text("Cancel") }
                        TextButton(onClick = {}) { Text("Save") }
                    }
                }
            }
        }
    }

    @Test fun mediaQuality() = shot("media-quality", height = 1420) {
        MediaQualityScreen(
            playing.copy(qualityStatus = MediaQualityStatus(StreamNetwork.Cellular, StreamQuality.Automatic, StreamQuality.High, 420, false)),
            viewModel(),
        )
    }

    @Test fun remoteAccess() = shot("remote-access", height = 1080) {
        RemoteAccessScreen(playing.copy(remoteMode = RemoteMode.Auto, viaTailscale = true), viewModel())
    }

    @Test fun application() = shot("application-settings", height = 1500) {
        SettingsScreen(
            playing.copy(screen = Screen.Settings, localPlayerEnabled = true, pauseOnCall = true, remoteMode = RemoteMode.Auto, offline = catalog),
            viewModel(), {}, {}, {},
        )
    }

    /** The settings pages take the real view model but only read a few values from it; no server is contacted. */
    private fun viewModel(): MainViewModel {
        val context = RuntimeEnvironment.getApplication()
        val settings = SettingsStore(context)
        settings.tailscaleServerHost = "100.64.0.10"
        val node = TailscaleNode(context) { "LyrAMP My phone" }
        val status = MutableStateFlow(
            TailscaleStatus(
                TailscaleStatus.State.Running,
                tailnet = "example.ts.net",
                self = TailnetPeer("lyramp-my-phone", "lyramp-my-phone.example.ts.net", listOf("100.64.0.20"), "android", true),
            ),
        )
        set(node, "status", status)
        val remote = blank(RemoteAccess::class.java)
        set(remote, "node", node)
        val app = blank(LyrionApp::class.java)
        set(app, "settings", settings)
        set(app, "remote", remote)
        return blank(MainViewModel::class.java).also {
            set(it, "app", app)
            set(it, "tailscale", status)
        }
    }

    private fun <T> blank(type: Class<T>): T {
        val unsafe = Class.forName("sun.misc.Unsafe")
        val instance = unsafe.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        return type.cast(unsafe.getMethod("allocateInstance", Class::class.java).invoke(instance, type))!!
    }

    private fun set(target: Any, field: String, value: Any) =
        target.javaClass.getDeclaredField(field).apply { isAccessible = true }.set(target, value)

    @OptIn(ExperimentalCoilApi::class)
    private fun shot(name: String, height: Int? = null, content: @Composable () -> Unit) {
        if (height != null) RuntimeEnvironment.setQualifiers("+h${height}dp")
        captureRoboImage("build/screenshots/forum-$name.png") {
            CompositionLocalProvider(
                LocalInspectionMode provides true,
                LocalAsyncImagePreviewHandler provides AsyncImagePreviewHandler { request ->
                    art(request.data.toString().substringAfterLast('/'), 300).asImage()
                },
            ) {
                LyrionTheme { content() }
            }
        }
    }

    private object ForumUi : PlayerUi by ScreenshotTest.Ui {
        override fun coverUrl(item: LibraryItem, size: Int) = "fake://cover/${item.artworkId}"
        override fun trackCoverUrl(track: Track, size: Int) = "fake://cover/${track.coverId}"
        override fun downloadState(item: LibraryItem): DownloadState = when (item.id) {
            "tide" -> DownloadState.Downloading(5, 8)
            "journey" -> DownloadState.Downloading(12, 42)
            tide[5].id -> DownloadState.Downloading(0, 1)
            tide[6].id, tide[7].id -> DownloadState.None
            else -> DownloadState.Done
        }
    }

    private companion object {
        /** Invented covers: a sky in two colours with a simple picture in it. */
        fun art(id: String, size: Int): Bitmap {
            val s = size.toFloat()
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            fun sky(top: Long, bottom: Long) {
                p.shader = LinearGradient(0f, 0f, 0f, s, top.toInt(), bottom.toInt(), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, s, s, p)
                p.shader = null
            }
            fun circle(x: Float, y: Float, r: Float, colour: Long) { p.color = colour.toInt(); c.drawCircle(x * s, y * s, r * s, p) }
            fun shape(colour: Long, vararg xy: Float) {
                p.color = colour.toInt()
                val path = android.graphics.Path().apply {
                    moveTo(xy[0] * s, xy[1] * s)
                    for (i in 2 until xy.size step 2) lineTo(xy[i] * s, xy[i + 1] * s)
                    close()
                }
                c.drawPath(path, p)
            }
            fun wave(colour: Long, y: Float, height: Float, phase: Float) {
                p.color = colour.toInt()
                val path = android.graphics.Path().apply {
                    moveTo(0f, s)
                    for (i in 0..60) lineTo(s * i / 60, s * (y + height * kotlin.math.sin(i / 60f * 9f + phase)))
                    lineTo(s, s)
                    close()
                }
                c.drawPath(path, p)
            }
            when (id) {
                "tide" -> {
                    sky(0xFF14424F, 0xFFF0A868); circle(0.5f, 0.5f, 0.17f, 0xFFFFE3B0)
                    wave(0xFF2F7F86, 0.62f, 0.025f, 0f); wave(0xFF1F6270, 0.74f, 0.03f, 2f); wave(0xFF123F4C, 0.87f, 0.03f, 4f)
                }
                "north" -> {
                    sky(0xFF1C2350, 0xFF7B6CB5); circle(0.74f, 0.24f, 0.08f, 0xFFF4F1FF)
                    shape(0xFF454A8C, 0f, 0.8f, 0.3f, 0.4f, 0.62f, 0.8f); shape(0xFF2C3068, 0.3f, 0.86f, 0.7f, 0.48f, 1f, 0.8f, 1f, 1f, 0f, 1f, 0f, 0.8f)
                }
                "orchard" -> {
                    sky(0xFFF3D9A4, 0xFFE58F65)
                    circle(0.3f, 0.42f, 0.2f, 0xFFB8432F); circle(0.66f, 0.58f, 0.24f, 0xFF8E2F2A); circle(0.55f, 0.27f, 0.11f, 0xFF5F7F3B)
                }
                "signal" -> {
                    sky(0xFF101418, 0xFF25323C)
                    for (i in 6 downTo 1) circle(0.5f, 0.5f, 0.07f * i, if (i % 2 == 0) 0xFFE2574C else 0xFF1A2229)
                }
                "meadow" -> {
                    sky(0xFFBFE3E0, 0xFFF6F2D0); circle(0.25f, 0.25f, 0.1f, 0xFFF7C948)
                    wave(0xFF8DBB63, 0.6f, 0.05f, 1f); wave(0xFF5E9548, 0.74f, 0.05f, 3f); wave(0xFF3B6B39, 0.88f, 0.04f, 5f)
                }
                else -> {
                    sky(0xFF36454F, 0xFF6E8CA0)
                    for (i in 0..4) { val x = 0.14f + i * 0.16f; val h = 0.25f + 0.13f * (i * 2 % 5); shape(0xFFF2E8D5, x, 0.85f, x, 0.85f - h, x + 0.09f, 0.85f - h, x + 0.09f, 0.85f) }
                }
            }
            return bmp
        }

        val cover by lazy { art("tide", 900).let { CoverArt(it.asImageBitmap(), coverColours(it)) } }

        fun track(id: String, title: String, artist: String, album: String, seconds: Int, cover: String, year: Int, number: Int) =
            Track(id, title, artist, album, seconds.toDouble(), cover, null, false, null, year, "$number")

        val tide = listOf("Low Water" to 214, "Harbour Lights" to 251, "Salt on the Window" to 187, "The Ferryman's Daughter" to 302, "Slack Tide" to 163, "Night Crossing" to 278, "Every Buoy a Bell" to 236, "Home Before Morning" to 329)
            .mapIndexed { i, (title, s) -> track("t$i", title, "The Paper Lanterns", "Harbour Lights", s, "tide", 2021, i + 1) }

        val queue = listOf(
            tide[0], tide[1],
            track("n1", "Polar Night", "Elin Norrgård", "North of Everything", 243, "north", 2018, 3),
            track("o1", "Windfall Apples", "Marlowe & Finch", "The Old Orchard", 198, "orchard", 1974, 1),
            track("s1", "Carrier Wave", "Static Avenue", "Signal Lost", 317, "signal", 1983, 6),
            track("m1", "Larks Ascending the Hill", "Meadow Quartet", "Five Summer Pieces", 405, "meadow", 2009, 2),
            track("c1", "Last Tram Downtown", "Otis Brandt Trio", "City Blocks", 276, "city", 1961, 4),
        )

        val players = listOf(
            Player("p1", "My phone", "squeezelite", "LyrAMP", true, true, true, true, null),
            Player("p2", "Living room", "fab4", "Squeezebox Touch", true, true, false, true, null),
            Player("p3", "Kitchen", "squeezelite", "SqueezeLite", true, false, false, true, null),
        )

        val playing = UiState(
            screen = Screen.NowPlaying,
            server = ServerConfig("192.168.1.10", name = "Lyrion"),
            status = ServerStatus("9.2.0", players, 4000, 2000, 60000),
            selectedPlayerId = "p1",
            playerStatus = PlayerStatus(
                playerId = "p1", playerName = "My phone", mode = PlayMode.Play, isPoweredOn = true, isConnected = true,
                position = 97.0, duration = 251.0, volume = 65, isMuted = false, queueIndex = 1, queueLength = 42,
                currentTrack = tide[1], volumeFixed = false, shuffle = ShuffleMode.Off,
            ),
            queue = QueuePage(queue.mapIndexed { i, t -> QueueItem(i, t) }, 42, 1, 10_460.0),
            volumes = listOf(
                PlayerVolume("p1", "My phone", 65, false, false),
                PlayerVolume("p2", "Living room", 42, false, false),
                PlayerVolume("p3", "Kitchen", 20, true, false),
            ),
        )

        fun offline(t: Track) = OfflineTrack(t.id!!, t.title, t.artist, t.album, t.coverId, t.duration, t.trackNumber?.toInt(), null, t.coverId, "flc", 900)

        val tideDownloading = tide.take(5).fold(
            OfflineCatalog().put(OfflineCollection(OfflineKind.Album, "tide", "Harbour Lights", "The Paper Lanterns", "tide", tide.map { it.id!! }, 1), tide.map(::offline)),
        ) { c, t -> c.downloaded(t.id!!, "${t.id}.flac", 26_000_000, 0) }

        /** A half-downloaded playlist and some finished albums; the server is out of reach, so nothing downloads now. */
        val catalog = run {
            val names = listOf("tide" to ("Harbour Lights" to "The Paper Lanterns"), "north" to ("North of Everything" to "Elin Norrgård"), "orchard" to ("The Old Orchard" to "Marlowe & Finch"), "city" to ("City Blocks" to "Otis Brandt Trio"), "meadow" to ("Five Summer Pieces" to "Meadow Quartet"))
            var c = OfflineCatalog()
            names.forEachIndexed { n, (id, name) ->
                val tracks = if (id == "tide") tide.map(::offline) else (1..9).map { OfflineTrack("$id$it", "Track $it", name.second) }
                c = c.put(OfflineCollection(OfflineKind.Album, "on-phone-$id", name.first, name.second, id, tracks.map { it.id }, 10L - n), tracks)
                tracks.forEach { c = c.downloaded(it.id, "${it.id}.flac", 26_000_000, 0) }
            }
            val list = (1..42).map { OfflineTrack("j$it", "Track $it") }
            c = c.put(OfflineCollection(OfflineKind.Playlist, "journey", "Train journey", null, "signal", list.map { it.id }, 20), list)
            (1..12).forEach { c = c.downloaded("j$it", "j$it.flac", 26_000_000, 0) }
            c
        }

        val offlinePlaying = playing.copy(
            status = null,
            selectedPlayerId = OFFLINE_PLAYER_ID,
            serverUnreachable = true,
            offline = catalog,
            playerStatus = playing.playerStatus!!.copy(playerId = OFFLINE_PLAYER_ID, playerName = "Offline", queueLength = 8, volumeFixed = true),
            queue = QueuePage(tide.mapIndexed { i, t -> QueueItem(i, t) }, 8, 1, 1960.0),
        )
    }
}
