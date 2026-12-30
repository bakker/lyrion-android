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
import android.graphics.Color as AColor
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalInspectionMode
import coil3.annotation.ExperimentalCoilApi
import coil3.asImage
import coil3.compose.AsyncImagePreviewHandler
import coil3.compose.LocalAsyncImagePreviewHandler
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.bakker.lyrion.core.diagnostics.BugReport
import io.github.bakker.lyrion.core.diagnostics.EnvironmentInfo
import io.github.bakker.lyrion.core.diagnostics.Redactor
import io.github.bakker.lyrion.core.model.PlayMode
import io.github.bakker.lyrion.core.model.Player
import io.github.bakker.lyrion.core.model.PlayerStatus
import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.model.ServerStatus
import io.github.bakker.lyrion.core.model.ShuffleMode
import io.github.bakker.lyrion.core.model.Track
import io.github.bakker.lyrion.core.offline.OfflineCatalog
import io.github.bakker.lyrion.core.offline.OfflineCollection
import io.github.bakker.lyrion.core.offline.OfflineKind
import io.github.bakker.lyrion.core.offline.OfflineTrack
import io.github.bakker.lyrion.core.rpc.BrowseCategory
import io.github.bakker.lyrion.core.rpc.BrowseMode
import io.github.bakker.lyrion.core.rpc.LibraryItem
import io.github.bakker.lyrion.core.rpc.LibraryKind
import io.github.bakker.lyrion.core.rpc.TrackLinks
import io.github.bakker.lyrion.core.rpc.MusicInfo
import io.github.bakker.lyrion.core.rpc.QueueAction
import io.github.bakker.lyrion.core.rpc.QueueItem
import io.github.bakker.lyrion.core.rpc.QueuePage
import io.github.bakker.lyrion.core.rpc.SbAction
import io.github.bakker.lyrion.core.rpc.InfoLine
import io.github.bakker.lyrion.core.rpc.ManagePlayers
import io.github.bakker.lyrion.core.rpc.ManagedPlayer
import io.github.bakker.lyrion.core.rpc.PlayerInfo
import io.github.bakker.lyrion.core.rpc.PluginInfo
import io.github.bakker.lyrion.core.rpc.PluginUpdate
import io.github.bakker.lyrion.core.rpc.ScanType
import io.github.bakker.lyrion.core.rpc.ServerInformation
import io.github.bakker.lyrion.core.rpc.SbItem
import io.github.bakker.lyrion.core.rpc.SbPage
import io.github.bakker.lyrion.core.rpc.TopMenu
import io.github.bakker.lyrion.core.ui.ColourUsage
import io.github.bakker.lyrion.core.ui.FontSize
import io.github.bakker.lyrion.core.ui.HomeButton
import io.github.bakker.lyrion.core.ui.HomeItem
import io.github.bakker.lyrion.core.ui.InterfaceSettings
import io.github.bakker.lyrion.core.ui.NowPlayingBar
import io.github.bakker.lyrion.core.ui.Screensaver
import io.github.bakker.lyrion.core.ui.ThemeColour
import io.github.bakker.lyrion.core.ui.UiTheme
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the player screens with made-up data into app/build/screenshots/, so a change to the
 * layout can be looked at without a phone. CI uploads the pictures with every build.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-night-xxhdpi", application = Application::class)
class ScreenshotTest {

    @Test fun nowPlaying() = shot("now-playing") { NowPlayingContent(playing, Ui, greenCover) }

    @Test fun nowPlayingTeal() = shot("now-playing-teal") {
        NowPlayingContent(playing.copy(playerStatus = status(tracks[2], 38)), Ui, tealCover)
    }

    @Test fun drawer() = shot("drawer") { NowPlayingContent(playing, Ui, greenCover, ShellPreview.Drawer) }

    @Test fun volume() = shot("volume") { NowPlayingContent(playing, Ui, greenCover, ShellPreview.Volume) }

    @Test fun queue() = shot("queue") { QueueContent(playing.copy(screen = Screen.Queue), Ui, greenCover) }

    @Test fun queueByRelease() = shot("queue-by-release", settings = InterfaceSettings(queueAlbumStyle = true)) {
        QueueContent(playing.copy(screen = Screen.Queue), Ui, greenCover)
    }

    @Test fun queueMenu() = shotMenu("queue-menu") {
        QueueMenuItems(online = true, tracks = 9, otherPlayers = true, byRelease = false, {}, {}, {}, {}, {}) {}
    }

    @Test fun queueSort() = shotMenu("queue-sort") { SortChoices(canRate = true) { _, _ -> } }

    @Test fun queueSearch() = shot("queue-search") {
        androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
            QueueSearchBar("portis", found = true, {}, {}, {})
        }
    }

    /** The Save queue dialog's body (Robolectric captures no dialog windows), over the queue. */
    @Test fun saveQueue() = shot("save-queue") {
        androidx.compose.foundation.layout.Box {
            QueueContent(playing.copy(screen = Screen.Queue), Ui, greenCover)
            androidx.compose.material3.Surface(
                shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
                color = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.Center).padding(24.dp),
            ) {
                androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.padding(24.dp)) {
                    androidx.compose.material3.Text("Save play queue", style = androidx.compose.material3.MaterialTheme.typography.headlineSmall)
                    androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.height(16.dp))
                    SaveQueueFields(
                        info = SaveQueueInfo(
                            existing = listOf("Train to Brussels", "Sunday"),
                            estimate = io.github.bakker.lyrion.core.offline.DownloadEstimate(tracks = 503, alreadyOnPhone = 12, bytes = 9_800_000_000, skipped = 1),
                            estimating = false,
                            freeBytes = 40_000_000_000,
                        ),
                        name = "Train to Brussels",
                        onName = {},
                        download = true,
                        onDownload = {},
                        submit = {},
                    )
                }
            }
        }
    }

    /** Report a bug with two screenshots added. */
    @Test fun bugReport() = shot("bug-report") {
        BugReportContent(playing.copy(screen = Screen.BugReport, reportScreenshots = listOf(File("/one.jpg"), File("/two.jpg"))), Ui) {}
    }

    /** The Add to playlist dialog's body, over the queue. */
    @Test fun addToPlaylist() = shot("add-to-playlist") {
        androidx.compose.foundation.layout.Box {
            QueueContent(playing.copy(screen = Screen.Queue), Ui, greenCover)
            androidx.compose.material3.Surface(
                shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
                color = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.Center).padding(24.dp),
            ) {
                androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.padding(24.dp)) {
                    androidx.compose.material3.Text("Add to playlist", style = androidx.compose.material3.MaterialTheme.typography.headlineSmall)
                    androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.height(16.dp))
                    PlaylistNameField(listOf("Sunday", "Train to Brussels"), "Train to Brussels", {}, {})
                }
            }
        }
    }

    /** The Advanced search dialog's body with the Technical section ticked. */
    @Test fun advancedSearch() = shot("advanced-search") {
        val edit = AdvancedSearchEdit(
            query = io.github.bakker.lyrion.core.rpc.AdvancedSearch.Query()
                .with("me_titlesearch", io.github.bakker.lyrion.core.rpc.AdvancedSearch.Criterion("LIKE", "love"))
                .with("year", io.github.bakker.lyrion.core.rpc.AdvancedSearch.Criterion("BETWEEN", "1980-1989")),
            options = io.github.bakker.lyrion.core.rpc.AdvancedSearch.Options(genres = listOf("3" to "Jazz")),
            sections = setOf(io.github.bakker.lyrion.core.rpc.AdvancedSearch.Section.Technical),
            lms9 = true,
        )
        androidx.compose.material3.Surface(
            color = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = androidx.compose.ui.Modifier.fillMaxSize(),
        ) {
            androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.padding(24.dp)) {
                androidx.compose.material3.Text("Advanced search", style = androidx.compose.material3.MaterialTheme.typography.headlineSmall)
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.weight(1f)) {
                    AdvancedSearchFields(edit, edit.query) {}
                }
                AdvancedSearchButtons(edit, Ui) {}
            }
        }
    }

    @Test fun browse() = shot("browse") { LibraryContent(playing.copy(screen = Screen.Library), Ui, greenCover) }

    /** lms-material's cover badges: multi-disc, grouped (classical) and a Spotify album. */
    @Test fun randomReleases() = shot("random-releases") {
        LibraryContent(
            playing.copy(
                screen = Screen.Library,
                libraryStack = listOf(LibraryView.Home, LibraryView.Category(BrowseCategory.RandomReleases)),
                groupDiscs = true,
                libraryItems = listOf(
                    LibraryItem(LibraryKind.Album, "r1", "Live at Wembley '86", "Queen · 1992", "y1", discCount = 2),
                    LibraryItem(LibraryKind.Album, "r2", "Fantasies & Delusions", "Billy Joel · 2001", "y2", groupCount = 8),
                    LibraryItem(LibraryKind.Album, "r3", "Toen Was Geluk Heel Gewoon", "Various Artists", "y3", discCount = 2, service = "spotify"),
                    LibraryItem(LibraryKind.Album, "r4", "Highway Song Live", "Blackfoot · 1982", "y4", service = "spotify"),
                    LibraryItem(LibraryKind.Album, "r5", "Deceptive Bends", "10cc · 1977", "y5"),
                    LibraryItem(LibraryKind.Album, "r6", "Love?", "Jennifer Lopez · 2011", "y6", service = "qobuz"),
                ),
            ),
            Ui,
            greenCover,
        )
    }

    @Test fun myMusic() = shot("my-music") {
        val mode = { id: String, title: String, w: Double, params: Map<String, String> -> BrowseMode(id, title, w, params) }
        LibraryContent(
            playing.copy(
                screen = Screen.Library,
                libraryStack = listOf(LibraryView.Home, LibraryView.MyMusic()),
                // The Random Mix plugin is on: lms-material's Random Mix tile shows under Other.
                playerStatus = playing.playerStatus?.copy(randomPlay = false),
                browseModes = listOf(
                    mode("myMusicArtistsAlbumArtists", "Album Artists", 9.0, mapOf("mode" to "artists", "role_id" to "ALBUMARTIST")),
                    mode("myMusicArtistsAllArtists", "All Artists", 11.0, mapOf("mode" to "artists")),
                    mode("myMusicArtistsComposers", "Composers", 12.0, mapOf("mode" to "artists", "role_id" to "COMPOSER")),
                    mode("myMusicAlbums", "Releases", 20.0, mapOf("mode" to "albums")),
                    mode("myMusicRandomAlbums", "Random Releases", 21.0, mapOf("mode" to "randomalbums", "sort" to "random")),
                    mode("myMusicAlbumsVariousArtists", "Compilations", 22.0, mapOf("mode" to "vaalbums", "compilation" to "1")),
                    mode("myMusicGenres", "Genres", 30.0, mapOf("mode" to "genres")),
                    mode("myMusicYears", "Years", 40.0, mapOf("mode" to "years")),
                    mode("myMusicNewMusic", "New Music", 48.0, mapOf("mode" to "albums", "sort" to "new")),
                    mode("myMusicMusicFolder", "Music Folder", 70.0, mapOf("mode" to "bmf")),
                    mode("myMusicPlaylists", "Playlists", 80.0, mapOf("mode" to "playlists")),
                ),
            ),
            Ui,
            greenCover,
        )
    }

    private val libraries = listOf(
        io.github.bakker.lyrion.core.rpc.VirtualLibrary("-1", "All tracks"),
        io.github.bakker.lyrion.core.rpc.VirtualLibrary("8f1c", "Classical"),
        io.github.bakker.lyrion.core.rpc.VirtualLibrary("2b7e", "Jazz"),
    )

    /** Home with a virtual library chosen: "Change library" in the toolbar, its name under the title. */
    @Test fun browseLibrary() = shot("browse-library") {
        LibraryContent(playing.copy(screen = Screen.Library, libraries = libraries, libraryId = "2b7e"), Ui, greenCover)
    }

    /** lms-material's "Select virtual library to use". */
    @Test fun virtualLibraries() = shot("virtual-libraries") {
        androidx.compose.material3.Surface(
            color = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = androidx.compose.ui.Modifier.fillMaxSize(),
        ) {
            androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.padding(24.dp)) {
                androidx.compose.material3.Text("Select virtual library to use", style = androidx.compose.material3.MaterialTheme.typography.headlineSmall)
                VirtualLibraryList(libraries, "2b7e", Ui)
            }
        }
    }

    /** My Music > Random Mix: the mixes saved on the server. */
    @Test fun randomMixes() = shot("random-mixes") {
        LibraryContent(
            playing.copy(
                screen = Screen.Library,
                libraryStack = listOf(LibraryView.Home, LibraryView.MyMusic(), LibraryView.RandomMixes),
                savedMixes = listOf(
                    io.github.bakker.lyrion.core.rpc.SavedMix("Eighties", io.github.bakker.lyrion.core.rpc.MixType.Years),
                    io.github.bakker.lyrion.core.rpc.SavedMix("Jazz releases", io.github.bakker.lyrion.core.rpc.MixType.Releases),
                    io.github.bakker.lyrion.core.rpc.SavedMix("Train", io.github.bakker.lyrion.core.rpc.MixType.Tracks),
                ),
            ),
            Ui,
            greenCover,
        )
    }

    /** The Random Mix dialog's body with All options, as the Repeat button opens it during a mix. */
    @Test fun randomMix() = shot("random-mix") {
        val setup = io.github.bakker.lyrion.core.rpc.RandomMixSetup(
            settings = io.github.bakker.lyrion.core.rpc.RandomMixSettings(
                type = io.github.bakker.lyrion.core.rpc.MixType.Releases,
                genres = setOf("Blues", "Jazz", "Rock", "Pop", "Soul", "Funk", "Reggae"),
            ),
            genres = listOf("Blues", "Classical", "Funk", "Jazz", "Pop", "Reggae", "Rock", "Soul"),
            libraries = listOf(
                io.github.bakker.lyrion.core.rpc.MixLibrary("", "None"),
                io.github.bakker.lyrion.core.rpc.MixLibrary("-1", "All tracks"),
                io.github.bakker.lyrion.core.rpc.MixLibrary("abc123", "Lossless"),
            ),
            active = io.github.bakker.lyrion.core.rpc.MixType.Releases,
        )
        val edit = RandomMixEdit(setup, control = true, types = io.github.bakker.lyrion.core.rpc.MixType.entries, allOptions = true)
        androidx.compose.foundation.layout.Box {
            QueueContent(playing.copy(screen = Screen.Queue), Ui, greenCover)
            androidx.compose.material3.Surface(
                shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
                color = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.Center).padding(24.dp),
            ) {
                androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.padding(24.dp)) {
                    val form = androidx.compose.runtime.remember { RandomMixForm(setup) }
                    RandomMixFields(edit, form)
                    androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.height(16.dp))
                    RandomMixButtons(edit, form, Ui)
                }
            }
        }
    }

    /** LyrAMP's own My Music, for servers without the Material Skin plugin. */
    @Test fun myMusicStandard() = shot("my-music-standard") {
        LibraryContent(
            playing.copy(screen = Screen.Library, libraryStack = listOf(LibraryView.Home, LibraryView.MyMusic()), browseModes = emptyList()),
            Ui,
            greenCover,
        )
    }

    /** Radio (a SlimBrowse list): a search field, folders and playable stations with their menu. */
    @Test fun radio() = shot("radio") {
        val play = SbAction(listOf("tunein", "playlist", "play"), itemsParams = "params")
        val station = { title: String, sub: String, id: String ->
            SbItem(title, sub, type = "audio", isAudio = true, paramSets = mapOf("params" to mapOf("item_id" to id)))
        }
        LibraryContent(
            playing.copy(
                screen = Screen.Library,
                libraryStack = listOf(LibraryView.Home, LibraryView.Menu("Radio", TopMenu.Radio.command, TopMenu.Radio)),
                browsePage = SbPage(
                    listOf(
                        SbItem("Search TuneIn", input = true),
                        SbItem("Local Radio", type = "link", hasItems = true),
                        SbItem("Music", type = "link", hasItems = true),
                        SbItem("Stations", type = "header"),
                        station("Radio 1", "BBC", "0.1"),
                        station("Studio Brussel", "VRT", "0.2"),
                        station("Klara", "VRT", "0.3"),
                    ),
                    7,
                    base = mapOf("play" to play, "add" to play.copy(cmd = listOf("tunein", "playlist", "add"))),
                ),
            ),
            Ui,
            greenCover,
        )
    }

    /** lms-material's Manage players: two synced players, one on its own, one switched off. */
    @Test fun managePlayers() = shot("manage-players") {
        val p = { id: String, name: String -> Player(id, name, "squeezelite", "Squeezelite", true, true, false, true, null) }
        val st = { id: String, name: String, track: Track?, master: String? ->
            status(track ?: tracks[0], 0).copy(playerId = id, playerName = name, currentTrack = track, syncMaster = master, volume = 35)
        }
        LyrionTheme {
            ManagePlayersScreen(
                playing.copy(
                    screen = Screen.ManagePlayers,
                    managedPlayers = ManagePlayers.order(
                        listOf(
                            ManagedPlayer(p("l", "Living room"), st("l", "Living room", tracks[0], "l")),
                            ManagedPlayer(p("k", "Kitchen"), st("k", "Kitchen", tracks[0], "l")),
                            ManagedPlayer(p("b", "Bedroom"), st("b", "Bedroom", tracks[1], null)),
                            ManagedPlayer(p("o", "Office"), st("o", "Office", null, null).copy(isPoweredOn = false)),
                        ),
                    ),
                ),
                Ui,
            )
        }
    }

    @Test fun information() = shot("information") {
        LyrionTheme {
            InformationScreen(
                playing.copy(
                    screen = Screen.Information,
                    information = ServerInformation(
                        serverName = "M910q",
                        server = listOf(InfoLine("Version", "9.1.0 - 1765000000"), InfoLine("Hostname", "m910q"), InfoLine("Operating system", "Docker - EN - utf8")),
                        library = listOf(InfoLine("Total genres", "54"), InfoLine("Total artists", "3120"), InfoLine("Total releases", "4210"), InfoLine("Total tracks", "52012")),
                        lastScan = 1765800000,
                        scanTypes = listOf(ScanType("Look for new and changed media files", listOf("rescan"))),
                        plugins = listOf(PluginInfo("MaterialSkin", "Material Skin", "6.1.0"), PluginInfo("Spotty", "Spotty", "5.0.1")),
                        pluginUpdates = listOf(PluginUpdate("Spotty", "Spotty", "5.1.0", null, null)),
                        players = listOf(PlayerInfo("aa:bb:cc:dd:ee:ff", "Living room", "squeezelite", "Squeezelite", "v2.0.0", "192.168.1.20")),
                    ),
                ),
                Ui,
            )
        }
    }

    @Test fun trackInfo() = shot("track-info") { TrackInfoContent(playing.copy(screen = Screen.TrackInfo), Ui, greenCover) }

    @Test fun carSettings() = shot("car-settings") {
        androidx.compose.material3.Surface {
            androidx.compose.foundation.layout.Column { CarSettings(playing.copy(localPlayerEnabled = true)) }
        }
    }

    @Test fun carTabOrder() = shot("car-tab-order") {
        TabOrderDialog(io.github.bakker.lyrion.core.car.CarTab.entries, {}, {})
    }

    @Test fun downloads() = shot("downloads") {
        LibraryContent(offlinePlaying.copy(screen = Screen.Library, libraryStack = listOf(LibraryView.Downloads), libraryItems = OfflineUi.collections(catalog)), Ui, greenCover)
    }

    @Test fun downloadedAlbum() = shot("downloaded-album") {
        val album = catalog.collections.first { it.kind == OfflineKind.Album }
        LibraryContent(
            offlinePlaying.copy(
                screen = Screen.Library,
                libraryStack = listOf(LibraryView.Downloads, LibraryView.Downloaded(OfflineKind.Album, OfflineUi.item(catalog, album))),
                libraryItems = OfflineUi.tracks(catalog, album),
            ),
            Ui,
            greenCover,
        )
    }

    /** While tracks of a playlist are selected, at its fullest. */
    @Test fun trackSelection() = shot("track-selection") {
        androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
            val tracks = List(3) { LibraryItem(LibraryKind.Track, "$it", "Mysterons", duration = 306.0) }
            val selection = ItemSelection()
            selection.canRemove = true
            selection.toggle(tracks, 0)
            selection.toggle(tracks, 2)
            SelectionToolbar(selection, Ui) {}
        }
    }

    private val itemMenu = ItemMenu(ItemSelection(), onServer = true, canRate = true, discs = 2, rate = {}, showPicture = {}, remove = null)

    /** A menu's entries on their own: Robolectric captures no menu windows. */
    private fun shotMenu(name: String, items: @Composable () -> Unit) = shot(name) {
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.padding(24.dp)) {
            androidx.compose.material3.Surface(
                shape = androidx.compose.material3.MaterialTheme.shapes.extraSmall,
                color = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainer,
            ) {
                androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.width(300.dp)) { items() }
            }
        }
    }

    @Test fun trackMenu() = shotMenu("track-menu") {
        TrackMenuItems(LibraryItem(LibraryKind.Track, "1", "Mysterons", artworkId = "c1"), 0, LibraryItem(LibraryKind.Album, "2", "Dummy"), Ui, itemMenu, select = {}) {}
    }

    @Test fun albumMenu() = shotMenu("album-menu") {
        val album = LibraryItem(LibraryKind.Album, "2", "Dummy", "Portishead · 1994", artworkId = "c1", links = TrackLinks("6", "Portishead", null, "Dummy"))
        AlbumMenuItems(album, Ui, itemMenu, select = {}) {}
    }

    @Test fun artistMenu() = shotMenu("artist-menu") {
        CollectionMenuItems(LibraryItem(LibraryKind.Artist, "6", "Portishead"), Ui, itemMenu, select = {}) {}
    }

    @Test fun playlistMenu() = shotMenu("playlist-menu") {
        CollectionMenuItems(LibraryItem(LibraryKind.Playlist, "7", "Sunday", url = "file:///Sunday.m3u"), Ui, itemMenu, select = {}) {}
    }

    @Test fun queueRowMenu() = shotMenu("queue-row-menu") {
        QueueRowMenuItems(playing.queue!!.items.last(), 0, 99, online = true, Ui, selected = setOf(0), {}, {}, {}) {}
    }

    @Test fun queueSelection() = shot("queue-selection") {
        androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
            QueueSelectionToolbar(playing.queue!!.items, setOf(0, 1), Ui) {}
        }
    }

    // --- Interface settings: the page, and what its options do -----------------------------------

    @Test fun interfaceSettings() = shot("interface-settings") { InterfaceSettingsScreen(playing, Ui) }

    /** Every option on one tall picture, so its order and wording can be compared with lms-material's. */
    @Test
    @Config(qualifiers = "w411dp-h5200dp-night-xhdpi")
    fun interfaceAllOptions() {
        val s = InterfaceSettings(allOptions = true, colourUsage = ColourUsage.Standard, screensaver = Screensaver.MovingClock)
        shot("interface-all-options", settings = s) { InterfaceSettingsScreen(playing.copy(interfaceSettings = s), Ui) }
    }

    @Test fun interfaceBrowseModes() = shot("interface-browse-modes") {
        androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerHigh) {
            val modes = listOf("Album Artists", "All Artists", "Releases", "Random Releases", "Genres", "Years", "Playlists")
            BrowseModeChoices(modes.map { BrowseMode(it, it, 1.0, emptyMap()) }, InterfaceSettings(disabledModes = setOf("Years")), Ui)
        }
    }

    private val blue = InterfaceSettings(colourUsage = ColourUsage.Standard, colour = ThemeColour.Blue)

    @Test fun themeBlack() = shot("theme-black", settings = blue.copy(theme = UiTheme.Black)) { InterfaceSettingsScreen(playing, Ui) }

    @Test fun themeLightToolbars() = shot("theme-light-toolbars", dark = false, settings = blue.copy(colourToolbars = true)) {
        InterfaceSettingsScreen(playing, Ui)
    }

    @Test fun themeLyrion() = shot("theme-lyrion", settings = blue.copy(theme = UiTheme.Lyrion, colour = ThemeColour.Lyrion, browseBackdrop = false)) {
        LibraryContent(playing.copy(screen = Screen.Library), Ui, greenCover)
    }

    /** Colored toolbars, everything Now Playing can show, and the skip buttons. */
    @Test fun nowPlayingDetails() = shot(
        "now-playing-details",
        settings = blue.copy(
            colourToolbars = true, nowPlayingTrackNumber = true, techInfo = true, nowPlayingContext = true, showRating = true, roundCovers = false, clock = false,
        ),
    ) {
        val track = tracks[1].copy(rating = 70, techInfo = "940kbps VBR, 16bit, 44.1kHz, flc", credits = "by Paul Carrack")
        NowPlayingContent(playing.copy(playerStatus = status(track, 38), canRate = true), Ui, greenCover)
    }

    @Test fun skipButtons() = shot("skip-buttons") {
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.height(360.dp)) {
            SkipButtons(playing, playing.playerStatus!!, Ui, InterfaceSettings()) {}
        }
    }

    @Test fun nowPlayingBackdropInside() = shot("now-playing-backdrop-inside", settings = InterfaceSettings(nowPlayingFull = false)) {
        NowPlayingContent(playing, Ui, greenCover)
    }

    @Test fun queueTwoLines() = shot(
        "queue-two-lines",
        settings = InterfaceSettings(queueThreeLines = false, queueTrackNumber = false, queueContext = true, nowPlayingBar = NowPlayingBar.Thick),
    ) { QueueContent(playing.copy(screen = Screen.Queue), Ui, greenCover) }

    @Test fun browseThinBar() = shot(
        "browse-thin-bar",
        settings = InterfaceSettings(nowPlayingBar = NowPlayingBar.Thin, browseSearch = false, hiddenHome = setOf(HomeItem.Apps, HomeItem.Extras)),
    ) { LibraryContent(playing.copy(screen = Screen.Library), Ui, greenCover) }

    /** No bar (title in the toolbar), the Home button, and tracks with context and technical info. */
    @Test fun browseNoBar() = shot(
        "browse-no-bar",
        settings = InterfaceSettings(
            nowPlayingBar = NowPlayingBar.None, homeButton = HomeButton.Always, browseContext = true, browseTechInfo = true, fontSize = FontSize.Large,
        ),
    ) {
        val list = LibraryItem(LibraryKind.Playlist, "p1", "Train to Brussels")
        LibraryContent(
            playing.copy(
                screen = Screen.Library,
                libraryStack = listOf(LibraryView.Home, LibraryView.Playlists, LibraryView.PlaylistTracks(list)),
                libraryItems = listOf(
                    LibraryItem(LibraryKind.Track, "t1", "I Need You", "Paul Carrack", "c2", album = "Suburban Voodoo (1982)", techInfo = "16bit, 44.1kHz, flc", credits = "by Paul Carrack"),
                    LibraryItem(LibraryKind.Track, "t2", "Call of the Wind", "Xandria", "c3", album = "Neverworld's End (2012)", techInfo = "320kbps CBR, 44.1kHz, mp3", credits = "by Xandria"),
                ),
            ),
            Ui,
            greenCover,
        )
    }

    @Test fun drawerShortcuts() = shot("drawer-shortcuts", settings = InterfaceSettings(drawerShortcuts = true)) {
        NowPlayingContent(playing, Ui, greenCover, ShellPreview.Drawer)
    }

    @Test fun screensaverClock() = shot("screensaver-clock") { ClockSaver("Living room", moving = false, alarm = { null }) }

    @Test fun screensaverNowPlaying() = shot("screensaver-now-playing") { IdleNowPlaying(playing, greenCover) }

    @Test fun nowPlayingOffline() = shot("now-playing-offline") { NowPlayingContent(offlinePlaying, Ui, greenCover) }

    @Test fun drawerOffline() = shot("drawer-offline") { NowPlayingContent(offlinePlaying, Ui, greenCover, ShellPreview.Drawer) }

    @Test fun nowPlayingLight() = shot("now-playing-light", dark = false) { NowPlayingContent(playing, Ui, greenCover) }

    @OptIn(ExperimentalCoilApi::class)
    private fun shot(name: String, dark: Boolean = true, settings: InterfaceSettings = InterfaceSettings(), content: @Composable () -> Unit) {
        if (!dark) org.robolectric.RuntimeEnvironment.setQualifiers("+notnight")
        captureRoboImage("build/screenshots/$name.png") {
            CompositionLocalProvider(
                LocalInspectionMode provides true,
                LocalAsyncImagePreviewHandler provides AsyncImagePreviewHandler { request ->
                    val key = request.data.toString()
                    val colour = palette[(key.hashCode() and 0x7fffffff) % palette.size]
                    fakeCover(colour, key.substringAfterLast('/').take(2).uppercase(), 150).asImage()
                },
            ) {
                LyrionTheme(settings) { content() }
            }
        }
    }

    private companion object {
        val palette = listOf(0xFF8DB33A, 0xFF2A7F8F, 0xFFC0392B, 0xFFE0A030, 0xFF34495E, 0xFF7D3C98).map { it.toInt() }

        fun fakeCover(colour: Int, label: String, size: Int): Bitmap {
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.drawColor(colour)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.color = AColor.WHITE
            c.drawOval(size * 0.08f, size * 0.12f, size * 0.78f, size * 0.62f, p)
            c.drawOval(size * 0.3f, size * 0.5f, size * 0.98f, size * 0.98f, p)
            p.color = AColor.BLACK
            p.typeface = Typeface.DEFAULT_BOLD
            p.textSize = size * 0.26f
            c.drawText(label, size * 0.18f, size * 0.46f, p)
            return bmp
        }

        fun art(colour: Int, label: String): CoverArt {
            val bmp = fakeCover(colour, label, 600)
            return CoverArt(bmp.asImageBitmap(), coverColours(bmp))
        }

        val greenCover = art(0xFF8DB33A.toInt(), "70/80")
        val tealCover = art(0xFF2A6F86.toInt(), "DL4")

        val tracks = listOf(
            Track("1", "You're the First, the One, My Everything", "Barry White", "100 NR1 Hits - vol 1", 198.0, "c1", null, false, "Various", 2007, "21"),
            Track("2", "I Need You", "Paul Carrack", "Was Het Nu 70 of 80? vol. 3", 168.0, "c2", null, false, "Various", null, "9"),
            Track("3", "Call of the Wind", "Xandria", "Gothic Spirits presents Dark Ladies 4", 289.0, "c3", null, false, "Ian Gillan & Tony Iommi", 2013, "8"),
            Track("4", "Pass the Dutchie", "Musical Youth", "80's Dance Classix Top 100", 203.0, "c4", null, false, "Various", 2008, "11", 4, 5),
            Track("5", "I Can Help", "Billy Swan", "100 NR1 Hits - vol 1", 238.0, "c5", null, false, "Various", 2007, "73"),
            Track("6", "Twilight Of A Champion", "The The", "Infected", 262.0, "c6", null, false, null, 1986, "7"),
            Track("7", "Surgical Strike", "Queensrÿche", "Rage for Order", 202.0, "c7", null, false, null, null, "6"),
        )

        fun status(track: Track, index: Int) = PlayerStatus(
            playerId = "p2", playerName = "Squeezebox Touch", mode = PlayMode.Pause, isPoweredOn = true, isConnected = true,
            position = 151.0, duration = track.duration, volume = 42, isMuted = false, queueIndex = index, queueLength = 916,
            currentTrack = track, volumeFixed = false, shuffle = ShuffleMode.Tracks, isSynced = true,
        )

        val players = listOf(
            Player("p1", "Lyrion Android (SM-S918B)", "squeezelite", "LyrAMP", true, true, false, true, null),
            Player("p2", "Squeezebox Touch", "fab4", "Squeezebox Touch", true, true, true, true, null),
            Player("p3", "SqueezeliteSurface", "squeezelite", "SqueezeLite", true, false, false, true, null),
        )

        val offlineTracks = tracks.map {
            OfflineTrack(it.id!!, it.title, it.artist, it.album, "al${it.album.hashCode()}", it.duration, it.trackNumber?.toIntOrNull(), null, it.coverId, "flc", 900, "${it.id}.flac", 31_000_000)
        }

        val catalog = OfflineCatalog()
            .put(
                OfflineCollection(OfflineKind.Playlist, "pl1", "Train to Brussels", null, "c3", (1..40).map { "p$it" }, 3),
                (1..40).map { OfflineTrack("p$it", "Track $it") },
            )
            .put(OfflineCollection(OfflineKind.Album, "al1", "100 NR1 Hits - vol 1", "Various", "c1", listOf("1", "5"), 2), offlineTracks.filter { it.id in setOf("1", "5") })
            .put(OfflineCollection(OfflineKind.Album, "al2", "Infected", "The The · 1986", "c6", listOf("6"), 1), offlineTracks.filter { it.id == "6" })
            .let { c -> (1..12).fold(c) { acc, i -> acc.downloaded("p$i", "p$i.mp3", 9_000_000, 320) } }

        val offlinePlaying by lazy {
            playing.copy(
                status = null,
                selectedPlayerId = OFFLINE_PLAYER_ID,
                serverUnreachable = true,
                offline = catalog,
                playerStatus = status(tracks[0], 0).copy(
                    playerId = OFFLINE_PLAYER_ID, playerName = "Offline", queueLength = 2, isSynced = false, volumeFixed = true,
                ),
                queue = QueuePage(listOf(QueueItem(0, tracks[0]), QueueItem(1, tracks[4])), 2, 0, 436.0),
            )
        }

        val playing = UiState(
            screen = Screen.NowPlaying,
            server = ServerConfig("192.168.1.10", name = "LYRION"),
            status = ServerStatus("9.2.0", players, 4000, 2000, 60000),
            selectedPlayerId = "p2",
            playerStatus = status(tracks[1], 37),
            queue = QueuePage(tracks.mapIndexed { i, t -> QueueItem(35 + i, t) }, 916, 38, 233593.0),
            newMusic = listOf(
                LibraryItem(LibraryKind.Album, "a1", "Ace of Spades (Expanded)", "Motörhead", "x1"),
                LibraryItem(LibraryKind.Album, "a2", "Het beste van, volume 1", "Johan Verminnen", "x2"),
                LibraryItem(LibraryKind.Album, "a3", "Essential: New Wave", "Various Artists", "x3"),
                LibraryItem(LibraryKind.Album, "a4", "Infected", "The The", "x4"),
            ),
            libraryStack = listOf(LibraryView.Home),
            volumes = listOf(
                PlayerVolume("p1", "Lyrion Android (SM-S918B)", 65, false, false),
                PlayerVolume("p2", "Squeezebox Touch", 42, false, false),
                PlayerVolume("p3", "SqueezeliteSurface", 20, true, false),
            ),
            trackInfo = MusicInfo(
                lyrics = "I need you<br>Like the flower needs the rain<br>…",
                biography = "Paul Carrack is an English singer, songwriter and multi-instrumentalist…",
                review = null,
            ),
        )
    }

    /** A stand-in for the view model: every action does nothing. */
    internal object Ui : PlayerUi, PlayerManagerUi, InformationUi, InterfaceUi, BugReportUi {
        override fun buildReport(title: String, description: String, includeLog: Boolean) = BugReport(
            title, description, EnvironmentInfo("0.1.0", "beta", "Android 17 (API 37)", "Samsung SM-S918B", "9.2.0", listOf("SqueezeLite"), "Wi-Fi"),
            screenshots = 2,
        ) to Redactor()
        override fun issueUrl(report: BugReport, redactor: Redactor) = ""
        override fun closeSettings() = Unit
        override fun setWallpaperColours(enabled: Boolean) = Unit
        override fun changeInterface(change: (InterfaceSettings) -> InterfaceSettings) = Unit
        override fun saveInterfaceDefault() = Unit
        override fun revertInterface() = Unit
        override fun loadBrowseModes() = Unit
        override fun closePage() = Unit
        override fun togglePlay() = Unit
        override fun skipPrevious() = Unit
        override fun skipNext() = Unit
        override fun cycleRepeat() = Unit
        override fun cycleShuffle() = Unit
        override fun seekTo(seconds: Double) = Unit
        override fun repeatState(s: UiState) = RepeatState.Queue
        override fun showNowPlaying() = Unit
        override fun openLibrary() = Unit
        override fun openQueue() = Unit
        override fun openTrackInfo() = Unit
        override fun closeTrackInfo() = Unit
        override fun openPlayer(playerId: String) = Unit
        override fun togglePlayerPower(playerId: String) = Unit
        override fun openVolumes() = Unit
        override fun setPlayerVolume(playerId: String, volume: Int) = Unit
        override fun togglePlayerMute(playerId: String) = Unit
        override fun sleepAllPlayers(seconds: Int) = Unit
        override fun setAllPlayersPower(on: Boolean) = Unit
        override fun openApplicationSettings() = Unit
        override fun openInterfaceSettings() = Unit
        override fun openPlayerSettings() = Unit
        override fun openServerSettings() = Unit
        override fun artworkAuthHeader(): String? = null
        override fun coverUrl(item: LibraryItem, size: Int) = "fake://cover/${item.title}"
        override fun trackCoverUrl(track: Track, size: Int) = "fake://cover/${track.album}"
        override fun libraryOpen(view: LibraryView) = Unit
        override fun libraryBack() = Unit
        override fun libraryRefresh() = Unit
        override fun libraryTap(item: LibraryItem) = Unit
        override fun queueLibraryItem(item: LibraryItem, action: QueueAction) = Unit
        override fun playFromQueue(index: Int) = Unit
        override fun removeFromQueueAt(index: Int) = Unit
        override fun moveQueueItem(from: Int, to: Int) = Unit
        override fun clearWholeQueue() = Unit
        override fun downloadState(item: LibraryItem): DownloadState = when (item.kind) {
            LibraryKind.Playlist -> DownloadState.Downloading(12, 40)
            else -> DownloadState.Done
        }
    }
}
