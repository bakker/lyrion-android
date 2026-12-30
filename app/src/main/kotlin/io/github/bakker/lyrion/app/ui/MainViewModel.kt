/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.ui

import android.os.SystemClock
import io.github.bakker.lyrion.core.car.CarTab
import io.github.bakker.lyrion.core.car.canRate
import io.github.bakker.lyrion.core.car.rate
import io.github.bakker.lyrion.core.ui.InterfaceSettings
import io.github.bakker.lyrion.core.ui.ThemeColour
import io.github.bakker.lyrion.core.ui.interfaceDefaults
import io.github.bakker.lyrion.core.ui.nextAlarm
import io.github.bakker.lyrion.core.ui.playerColours
import io.github.bakker.lyrion.core.ui.saveInterfaceDefaults
import io.github.bakker.lyrion.core.ui.setPlayerColour
import io.github.bakker.lyrion.core.quality.StreamQuality
import io.github.bakker.lyrion.app.quality.MediaQualityStatus
import io.github.bakker.lyrion.core.stream.NetworkProfile
import io.github.bakker.lyrion.core.comet.CometClient
import io.github.bakker.lyrion.core.comet.liveOrPoll
import io.github.bakker.lyrion.core.rpc.playerStatusUpdates
import io.github.bakker.lyrion.core.rpc.groupDiscs
import io.github.bakker.lyrion.core.rpc.serverStatusUpdates
import kotlinx.coroutines.flow.flow
import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.bakker.lyrion.app.AppLog
import io.github.bakker.lyrion.app.BuildConfig
import io.github.bakker.lyrion.app.LyrionApp
import io.github.bakker.lyrion.app.data.LocalNetworkPermission
import io.github.bakker.lyrion.app.playback.PlaybackTarget
import io.github.bakker.lyrion.app.data.AndroidDiscovery
import io.github.bakker.lyrion.app.data.EnvironmentCollector
import io.github.bakker.lyrion.core.diagnostics.BugReport
import io.github.bakker.lyrion.core.diagnostics.Redactor
import io.github.bakker.lyrion.core.discovery.DiscoveredServer
import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.remote.TailscaleStatus
import io.github.bakker.lyrion.app.remote.RemoteAccessException
import io.github.bakker.lyrion.app.remote.RemoteMode
import kotlinx.coroutines.flow.drop
import io.github.bakker.lyrion.core.model.PlayerStatus
import io.github.bakker.lyrion.core.model.PlayMode
import io.github.bakker.lyrion.core.rpc.syncWith
import io.github.bakker.lyrion.core.rpc.unsync
import io.github.bakker.lyrion.core.model.ServerStatus
import io.github.bakker.lyrion.core.rpc.LmsClient
import io.github.bakker.lyrion.core.rpc.ExtraPage
import io.github.bakker.lyrion.core.rpc.ManagedPlayer
import io.github.bakker.lyrion.core.rpc.ScanType
import io.github.bakker.lyrion.core.rpc.ServerInformation
import io.github.bakker.lyrion.core.rpc.managedPlayers
import io.github.bakker.lyrion.core.rpc.rescan
import io.github.bakker.lyrion.core.rpc.restartServer
import io.github.bakker.lyrion.core.rpc.serverInformation
import io.github.bakker.lyrion.core.rpc.toAllPlayers
import io.github.bakker.lyrion.core.rpc.updatePlugins
import io.github.bakker.lyrion.core.rpc.BrowseMode
import io.github.bakker.lyrion.core.rpc.LibraryQuery
import io.github.bakker.lyrion.core.rpc.browseModes
import io.github.bakker.lyrion.core.rpc.query
import io.github.bakker.lyrion.core.rpc.SbCommand
import io.github.bakker.lyrion.core.rpc.SbItem
import io.github.bakker.lyrion.core.rpc.SbPage
import io.github.bakker.lyrion.core.rpc.SbVerb
import io.github.bakker.lyrion.core.rpc.SlimBrowse
import io.github.bakker.lyrion.core.rpc.TopMenu
import io.github.bakker.lyrion.core.rpc.addFavorite
import io.github.bakker.lyrion.core.rpc.deleteFavorite
import io.github.bakker.lyrion.core.rpc.extras
import io.github.bakker.lyrion.core.rpc.Pin
import io.github.bakker.lyrion.core.rpc.Pins
import io.github.bakker.lyrion.core.rpc.AdvancedSearch
import io.github.bakker.lyrion.core.rpc.advancedSearch
import io.github.bakker.lyrion.core.rpc.advancedSearchOptions
import io.github.bakker.lyrion.core.rpc.addToPlaylist
import io.github.bakker.lyrion.core.rpc.playlistNames
import io.github.bakker.lyrion.core.rpc.queueEntryUrl
import io.github.bakker.lyrion.core.rpc.trackUrls
import io.github.bakker.lyrion.core.rpc.MixType
import io.github.bakker.lyrion.core.rpc.RandomMixSettings
import io.github.bakker.lyrion.core.rpc.SavedMix
import io.github.bakker.lyrion.core.rpc.deleteMix
import io.github.bakker.lyrion.core.rpc.playSavedMix
import io.github.bakker.lyrion.core.rpc.randomMixSetup
import io.github.bakker.lyrion.core.rpc.saveMix
import io.github.bakker.lyrion.core.rpc.savedMixSetup
import io.github.bakker.lyrion.core.rpc.savedMixes
import io.github.bakker.lyrion.core.rpc.startRandomMix
import io.github.bakker.lyrion.core.rpc.stopRandomMix
import io.github.bakker.lyrion.core.rpc.slimBrowse
import io.github.bakker.lyrion.core.rpc.slimRun
import io.github.bakker.lyrion.core.rpc.WebSettings
import io.github.bakker.lyrion.core.rpc.LmsException
import io.github.bakker.lyrion.core.rpc.PlayerControl
import io.github.bakker.lyrion.core.rpc.BrowseCategory
import io.github.bakker.lyrion.core.rpc.LibraryItem
import io.github.bakker.lyrion.core.rpc.PlayerSettings
import io.github.bakker.lyrion.core.rpc.SettingChoice
import io.github.bakker.lyrion.core.rpc.dontStopTheMusic
import io.github.bakker.lyrion.core.rpc.setDontStopTheMusic
import io.github.bakker.lyrion.core.rpc.setRepeat
import io.github.bakker.lyrion.core.rpc.setShuffle
import io.github.bakker.lyrion.core.model.RepeatMode
import io.github.bakker.lyrion.core.model.ShuffleMode
import io.github.bakker.lyrion.core.rpc.playerSettings
import io.github.bakker.lyrion.core.rpc.LibraryKind
import io.github.bakker.lyrion.core.rpc.QueueAction
import io.github.bakker.lyrion.core.rpc.transferQueue
import io.github.bakker.lyrion.core.rpc.sortQueue
import io.github.bakker.lyrion.core.rpc.removeQueueDuplicates
import io.github.bakker.lyrion.core.rpc.queueUrl
import io.github.bakker.lyrion.core.rpc.QueueTransfer
import io.github.bakker.lyrion.core.rpc.QueueSort
import io.github.bakker.lyrion.core.rpc.QueuePage
import io.github.bakker.lyrion.core.rpc.SearchResults
import io.github.bakker.lyrion.core.rpc.albumTracks
import io.github.bakker.lyrion.core.rpc.albums
import io.github.bakker.lyrion.core.rpc.browse
import io.github.bakker.lyrion.core.rpc.workAlbums
import io.github.bakker.lyrion.core.rpc.playFrom
import io.github.bakker.lyrion.core.rpc.QueueItem
import io.github.bakker.lyrion.core.rpc.QueueRemove
import io.github.bakker.lyrion.core.rpc.deletePlaylist
import io.github.bakker.lyrion.core.rpc.queueEntryMore
import io.github.bakker.lyrion.core.rpc.queueRandomRelease
import io.github.bakker.lyrion.core.rpc.removeFromPlaylist
import io.github.bakker.lyrion.core.rpc.removePlaylistDuplicates
import io.github.bakker.lyrion.core.rpc.renamePlaylist
import io.github.bakker.lyrion.core.rpc.sortPlaylist
import io.github.bakker.lyrion.core.rpc.queueTracks
import io.github.bakker.lyrion.core.rpc.favoriteUrl
import io.github.bakker.lyrion.core.rpc.isFavorite
import io.github.bakker.lyrion.core.rpc.itemMore
import io.github.bakker.lyrion.core.rpc.queueInTurn
import io.github.bakker.lyrion.core.rpc.setFavorite
import io.github.bakker.lyrion.core.rpc.queueItem
import io.github.bakker.lyrion.core.rpc.search
import io.github.bakker.lyrion.core.rpc.searchWorks
import io.github.bakker.lyrion.core.rpc.clearQueue
import io.github.bakker.lyrion.core.rpc.moveInQueue
import io.github.bakker.lyrion.core.rpc.next
import io.github.bakker.lyrion.core.rpc.playQueueIndex
import io.github.bakker.lyrion.core.rpc.queue
import io.github.bakker.lyrion.core.rpc.removeFromQueue
import io.github.bakker.lyrion.core.rpc.playPause
import io.github.bakker.lyrion.core.rpc.playerStatus
import io.github.bakker.lyrion.core.rpc.previous
import io.github.bakker.lyrion.core.rpc.seek
import io.github.bakker.lyrion.core.rpc.setMuted
import io.github.bakker.lyrion.core.rpc.setPower
import io.github.bakker.lyrion.core.rpc.setSleep
import io.github.bakker.lyrion.core.rpc.setVolume
import io.github.bakker.lyrion.core.rpc.rawVolume
import io.github.bakker.lyrion.core.rpc.MusicInfo
import io.github.bakker.lyrion.core.rpc.musicInfo
import io.github.bakker.lyrion.core.model.Track
import io.github.bakker.lyrion.app.offline.DownloadProgress
import io.github.bakker.lyrion.app.offline.DownloadWorker
import io.github.bakker.lyrion.app.offline.OfflineSnapshot
import io.github.bakker.lyrion.core.offline.DownloadQuality
import io.github.bakker.lyrion.core.offline.OfflineCatalog
import io.github.bakker.lyrion.core.offline.OfflineKind
import io.github.bakker.lyrion.core.offline.OfflineTrack
import io.github.bakker.lyrion.core.offline.offlineKind
import io.github.bakker.lyrion.core.offline.DownloadEstimate
import io.github.bakker.lyrion.core.offline.queueDownloadEstimate
import io.github.bakker.lyrion.core.rpc.saveQueue
import io.github.bakker.lyrion.core.rpc.playlistTracks
import io.github.bakker.lyrion.core.rpc.playlists
import io.github.bakker.lyrion.core.rpc.VirtualLibraries
import io.github.bakker.lyrion.core.rpc.VirtualLibrary
import io.github.bakker.lyrion.core.rpc.deleteVirtualLibrary
import io.github.bakker.lyrion.core.rpc.saveAsVirtualLibrary
import io.github.bakker.lyrion.core.rpc.virtualLibraries
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import java.io.File
import java.io.IOException
import io.github.bakker.lyrion.core.library.LibraryCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Screen { Setup, Players, NowPlaying, Queue, Library, TrackInfo, BugReport, Settings, InterfaceSettings, PlayerSettings, WebSettings, RemoteAccess, MediaQuality, ManagePlayers, Information }

/** The screens framed by the player drawer and top bar, between which the player stays followed. */
val PLAYER_SCREENS = setOf(Screen.NowPlaying, Screen.Queue, Screen.Library, Screen.TrackInfo)

/** One player's volume in the volume panel. */
data class PlayerVolume(val playerId: String, val name: String, val volume: Int, val muted: Boolean, val fixed: Boolean)

/** A page in the library browser; the browser keeps a stack of these for Back. */
sealed interface LibraryView {
    data object Home : LibraryView
    /**
     * My Music as the server lists it (lms-material's), optionally inside one genre or year:
     * [filter] is then genre_id:N or year:N, and [filterTitle] its name.
     */
    data class MyMusic(val filter: String? = null, val filterTitle: String? = null) : LibraryView
    /** One entry of the "My Music" home, such as Random Releases. */
    data class Category(val category: BrowseCategory) : LibraryView
    data class Albums(val artistId: String?, val artistName: String?, val filters: List<String> = emptyList()) : LibraryView
    /** One My Music entry from the server's list (Genres, Years, a role, a release type...). */
    data class Query(val title: String, val query: LibraryQuery) : LibraryView
    data class WorkAlbums(val work: LibraryItem) : LibraryView
    data class Tracks(val album: LibraryItem) : LibraryView
    data class Search(val term: String) : LibraryView
    /** Saved playlists, as lms-material's My Music > Playlists. */
    data object Playlists : LibraryView
    data class PlaylistTracks(val playlist: LibraryItem) : LibraryView
    /** Everything taken offline: playlists, albums and tracks on the phone. */
    data object Downloads : LibraryView
    /** One downloaded playlist or album, played from the phone. */
    data class Downloaded(val kind: OfflineKind, val item: LibraryItem) : LibraryView
    /**
     * A SlimBrowse list: Radio, Favorites, Apps and every page below them, as lms-material browses
     * them. [top] marks the first page of one of those.
     */
    data class Menu(val title: String, val command: SbCommand, val top: TopMenu? = null) : LibraryView
    /** lms-material's Extras: plugin pages, opened in the app. */
    data object Extras : LibraryView
    /** My Music > Random Mix: the mixes saved on the server, as lms-material lists them. */
    data object RandomMixes : LibraryView
    /** lms-material's "Advanced search results". */
    data class AdvancedSearchResults(val query: AdvancedSearch.Query) : LibraryView
}

data class UiState(
    val screen: Screen = Screen.Setup,
    val discovering: Boolean = false,
    val needsLocalNetwork: Boolean = false,
    val discovered: List<DiscoveredServer> = emptyList(),
    val connecting: Boolean = false,
    /** The server as saved: its real address, shown to the user. */
    val server: ServerConfig? = null,
    /**
     * The address connections use: [server] itself, or a 127.0.0.1 forwarder into the built-in
     * Tailscale. Everything that talks to the server (artwork, settings pages) uses this one.
     */
    val endpoint: ServerConfig? = null,
    /** True while the server is reached through the built-in Tailscale. */
    val viaTailscale: Boolean = false,
    val remoteMode: RemoteMode = RemoteMode.Off,
    /** The screen to go back to from Remote access. */
    val remoteReturnTo: Screen? = null,
    /** The server list was opened from Application settings while connected: Back returns to that server. */
    val setupCancelable: Boolean = false,
    val status: ServerStatus? = null,
    val error: String? = null,
    /** Text of a crash from the previous run, offered for reporting. */
    val pendingCrash: String? = null,
    /** Crash text attached to the bug report being written, if the user chose to report it. */
    val reportCrash: String? = null,
    /** Screenshots added to the bug report being written: the app's own copies. */
    val reportScreenshots: List<File> = emptyList(),
    /** Why a screenshot could not be added. */
    val reportMessage: String? = null,
    /** Player shown on the now playing screen. */
    val selectedPlayerId: String? = null,
    val playerStatus: PlayerStatus? = null,
    /** SystemClock.elapsedRealtime() when [playerStatus] arrived, to move the position on between updates. */
    val statusAt: Long = 0,
    /** Artwork URL for the current track, already resized by the server. */
    val artworkUrl: String? = null,
    val queue: QueuePage? = null,
    val libraryStack: List<LibraryView> = emptyList(),
    val libraryItems: List<LibraryItem>? = null,
    /** The SlimBrowse list shown by a [LibraryView.Menu]; null while loading. */
    val browsePage: SbPage? = null,
    /** My Music as the server lists it; empty when the server can't say (no Material Skin plugin). */
    val browseModes: List<BrowseMode>? = null,
    /** Manage players: every connected player with what it is doing; null while loading. */
    val managedPlayers: List<ManagedPlayer>? = null,
    /** lms-material's Information page; null while loading. */
    val information: ServerInformation? = null,
    /** The screen Manage players or Information returns to. */
    val pageReturn: Screen = Screen.NowPlaying,
    /** lms-material's Extras; null while loading. */
    val extras: List<ExtraPage>? = null,
    /** Saved Random Mixes; null while loading. */
    val savedMixes: List<SavedMix>? = null,
    /** The Random Mix dialog, while open. */
    val randomMix: RandomMixEdit? = null,
    /** The Add to playlist dialog, while open. */
    val addToPlaylist: AddToPlaylistInfo? = null,
    /** The Advanced search dialog, while open. */
    val advancedSearch: AdvancedSearchEdit? = null,
    /** Entries pinned to Home, in order (lms-material's "Pin to home screen"). */
    val pins: List<Pin> = Pins.DEFAULTS,
    /** The server's virtual libraries, All tracks first; null until read. */
    val libraries: List<VirtualLibrary>? = null,
    /** The virtual library Browse shows ("-1" = All tracks). */
    val libraryId: String = VirtualLibraries.ALL,
    /** lms-material's "Select virtual library to use", while open. */
    val libraryChooser: Boolean = false,
    val searchResults: SearchResults? = null,
    /** Short confirmation such as "Added to queue", cleared on the next action. */
    val libraryMessage: String? = null,
    /** What the Save queue dialog offers: existing playlist names and the download estimate. */
    val saveQueue: SaveQueueInfo? = null,
    /** Short result of a queue action, such as "Saved as …", shown at the bottom of the queue. */
    val queueMessage: String? = null,
    val pauseOnCall: Boolean = false,
    val resumeAfterCall: Boolean = true,
    val wallpaperColours: Boolean = false,
    /** Interface settings: how the app looks. The composables read them from [LocalInterface]. */
    val interfaceSettings: InterfaceSettings = InterfaceSettings(),
    /** The colour each player has in lms-material's player settings, for "Per player". */
    val playerColours: Map<String, String> = emptyMap(),
    /** The server can store ratings (Ratings Light plugin). */
    val canRate: Boolean = false,
    val localPlayerEnabled: Boolean = false,
    val powerOffOnCarDisconnect: Boolean = true,
    /** Android Auto settings: tab order, what choosing an album does, extra lists, a car's own play. */
    val carTabs: List<CarTab> = CarTab.entries,
    val carAlbumPlays: Boolean = false,
    val carUnplayed: Boolean = true,
    val carRediscover: Boolean = false,
    val carRating: Boolean = false,
    val carIgnoreConnectPlay: Boolean = false,
    /** Hidden developer options, and the poor network they simulate. */
    val developerOptions: Boolean = false,
    val simulatedNetwork: NetworkProfile = NetworkProfile.Off,
    val simulatedDrops: Boolean = false,
    /** Don't Stop The Music on the selected player: providers and the selected one ("0" = off). */
    val dstm: Pair<List<SettingChoice>, String>? = null,
    /** Settings of the selected player; null while loading. */
    val playerSettings: PlayerSettings? = null,
    /** Short result or error of the last settings change. */
    val settingsMessage: String? = null,
    /** LMS's own settings pages shown in the app, and the screen to return to. */
    val webSettings: WebSettingsPage? = null,
    /** New releases for the Browse home page; null while loading. */
    val newMusic: List<LibraryItem>? = null,
    /** LMS's "group discs" preference, which decides lms-material's multi-disc badge; null until read. */
    val groupDiscs: Boolean? = null,
    /** Volumes of the connected players for the volume panel; null while loading. */
    val volumes: List<PlayerVolume>? = null,
    /** Lyrics, biography and review of the playing track (MAI plugin), and the track they are for. */
    val trackInfo: MusicInfo? = null,
    val trackInfoLoading: Boolean = false,
    val trackInfoKey: String? = null,
    /** The screen the info page returns to. */
    val trackInfoReturn: Screen = Screen.NowPlaying,
    /** What is taken offline. */
    val offline: OfflineCatalog = OfflineCatalog(),
    val downloadProgress: DownloadProgress? = null,
    val downloadWaiting: String? = null,
    /** Plays from the phone's downloads not yet in LMS's play counts. */
    val pendingPlays: Int = 0,
    /** False when LMS lacks the LyrAMP helper plugin that records them; null while unknown. */
    val playRecorder: Boolean? = null,
    val downloadOverMobile: Boolean = false,
    val downloadQuality: Int = DownloadQuality.FOLLOW_PLAYER,
    /** Media quality: the settings, and what is in use now. */
    val wifiQuality: StreamQuality = StreamQuality.Lossless,
    val cellularQuality: StreamQuality = StreamQuality.Automatic,
    val autoAdjustQuality: Boolean = true,
    val qualityStatus: MediaQualityStatus? = null,
    /** The server could not be reached, and the app went to the offline player instead. */
    val serverUnreachable: Boolean = false,
) {
    val isOffline: Boolean get() = selectedPlayerId == OFFLINE_PLAYER_ID

    /** The library is showing the downloads. */
    val showsDownloads: Boolean get() = libraryStack.any { it == LibraryView.Downloads || it is LibraryView.Downloaded }
}

/**
 * For the Save queue dialog: names of the saved playlists (to pick one to overwrite), and what
 * downloading the queue would take ([estimate] null while it is worked out or when it failed).
 */
/** What "Add to playlist" adds: a library album or track, several of them, or one queue entry. */
sealed interface PlaylistTarget {
    data class Library(val item: LibraryItem) : PlaylistTarget
    data class QueueEntries(val indexes: List<Int>) : PlaylistTarget
    data class Items(val items: List<LibraryItem>) : PlaylistTarget
}

/** The Add to playlist dialog: the saved playlists to pick from, and the name it opens on. */
data class AddToPlaylistInfo(
    val target: PlaylistTarget,
    val existing: List<String> = emptyList(),
    val initialName: String = "",
)

data class SaveQueueInfo(
    val existing: List<String> = emptyList(),
    val estimate: DownloadEstimate? = null,
    val estimating: Boolean = true,
    /** Free space for downloads on the phone, in bytes. */
    val freeBytes: Long? = null,
    val overMobile: Boolean = false,
)

enum class RepeatState(val label: String) {
    Off("Repeat: off"),
    Track("Repeat: track"),
    Queue("Repeat: queue"),
    DontStopTheMusic("Don't Stop The Music"),
    /** A Random Mix runs: lms-material shows its dice here, and a tap opens the mix's dialog. */
    RandomMix("Random mix"),
}

/**
 * One of LMS's own settings pages shown in the app: [url] through the Material Skin plugin, as
 * lms-material does, and [fallbackUrl] (Classic skin) for servers without that plugin.
 */
data class WebSettingsPage(
    val url: String,
    val fallbackUrl: String,
    val title: String,
    val returnTo: Screen,
    val isPlayer: Boolean,
    /** How the page is dressed (lms-settings-shell.js): player, server, or extra for plugin pages. */
    val kind: String = if (isPlayer) "player" else "server",
)

class MainViewModel(application: Application) : AndroidViewModel(application), PlayerUi, PlayerManagerUi, InformationUi, InterfaceUi, BugReportUi {
    private val app = application as LyrionApp
    private val _state = MutableStateFlow(
        UiState(
            pendingCrash = app.crashStore.pending(),
            pauseOnCall = app.settings.pauseOnCall,
            resumeAfterCall = app.settings.resumeAfterCall,
            wallpaperColours = app.settings.wallpaperColours,
            interfaceSettings = app.settings.interfaceSettings,
            localPlayerEnabled = app.settings.localPlayerEnabled,
            powerOffOnCarDisconnect = app.settings.powerOffOnCarDisconnect,
            carTabs = app.settings.carTabs,
            carAlbumPlays = app.settings.carAlbumPlays,
            carUnplayed = app.settings.carUnplayed,
            carRediscover = app.settings.carRediscover,
            carRating = app.settings.carRating,
            carIgnoreConnectPlay = app.settings.carIgnoreConnectPlay,
            developerOptions = app.settings.developerOptions,
            simulatedNetwork = app.settings.simulatedNetwork,
            simulatedDrops = app.settings.simulatedDrops,
            remoteMode = app.remote.mode,
            downloadOverMobile = app.settings.downloadOverMobile,
            downloadQuality = app.settings.downloadQuality,
            wifiQuality = app.settings.wifiQuality,
            cellularQuality = app.settings.cellularQuality,
            autoAdjustQuality = app.settings.autoAdjustQuality,
        ),
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    /** Every request through it is narrowed to the chosen virtual library, as lms-material's are. */
    private var client: LmsClient? = null
        set(value) {
            value?.libraryId = state.value.libraryId
            field = value
        }
    private var comet: CometClient? = null
    private var pollJob: Job? = null
    private var serverJob: Job? = null

    /** The phone player went back to LMS while the server connection was down: open it once connected. */
    private var returnTo: String? = null
    private var visible = true

    /** The built-in Tailscale node, for the Remote access screen. */
    val tailscale: StateFlow<TailscaleStatus> = app.remote.node.status

    /** Remote access settings changed on that screen; reconnect when it closes. */
    private var remoteChanged = false

    init {
        app.settings.pinnedHome?.let { json -> _state.update { it.copy(pins = Pins.decode(json)) } }
        _state.update { it.copy(libraryId = app.settings.library) }
        // Another library chosen in Android Auto counts here too.
        viewModelScope.launch { app.playback.libraryChanges.collect { applyLibrary(app.settings.library) } }
        val saved = app.settings.server
        // No network at all (a train between masts): show the music on the phone at once rather
        // than after the connection times out. The connection is still tried.
        if (saved != null && !hasNetwork()) goOfflineIfPossible(saved, "No network connection")
        if (saved != null) connect(saved) else discover()
        // Home Wi-Fi to mobile data and back: in Auto the route may change under a live connection.
        viewModelScope.launch { app.remote.generation.drop(1).collect { reroute() } }
        viewModelScope.launch { app.mediaQuality.status.collect { q -> _state.update { it.copy(qualityStatus = q) } } }
        viewModelScope.launch {
            // A rescan can add, remove and renumber albums: drop the stored lists.
            state.map { it.status?.lastScan }.distinctUntilChanged().filterNotNull().collect { scan ->
                if (withContext(Dispatchers.IO) { libraryCache.checkScan(scan) }) AppLog.i(TAG, "Library rescanned; stored lists dropped")
            }
        }
        viewModelScope.launch {
            app.offline.catalog.collect { c ->
                _state.update { it.copy(offline = c) }
                val view = state.value.libraryStack.lastOrNull()
                if (state.value.screen == Screen.Library && (view == LibraryView.Downloads || view is LibraryView.Downloaded)) {
                    loadLibrary(view)
                }
            }
        }
        viewModelScope.launch { app.offline.progress.collect { p -> _state.update { it.copy(downloadProgress = p) } } }
        viewModelScope.launch { app.offline.waiting.collect { w -> _state.update { it.copy(downloadWaiting = w) } } }
        viewModelScope.launch { app.offline.pendingPlays.collect { p -> _state.update { it.copy(pendingPlays = p.size) } } }
        viewModelScope.launch { app.offline.hasPlayRecorder.collect { r -> _state.update { it.copy(playRecorder = r) } } }
        viewModelScope.launch { app.offlinePlayer.state.collect { applyOffline(it) } }
        viewModelScope.launch {
            // Coverage dropped while the phone played: its queue goes on from the downloads, on
            // the offline player. Show that when the phone player is the one on screen.
            app.handover.active.map { it != null }.distinctUntilChanged().collect { active ->
                val phone = io.github.bakker.lyrion.core.slimproto.SlimProtoCodec.playerId(app.settings.deviceId)
                val s = state.value
                if (active && !s.isOffline && (s.selectedPlayerId == phone || s.selectedPlayerId == null)) openOffline()
            }
        }
        viewModelScope.launch {
            // Back on LMS at a track change: the phone player is shown again.
            app.handover.returned.collect { playerId ->
                if (!state.value.isOffline) return@collect
                if (state.value.status != null && client != null) openPlayer(playerId) else {
                    returnTo = playerId
                    refresh()
                }
            }
        }
    }

    // --- Offline player -----------------------------------------------------------------------

    /** Shows the offline player's state the way an LMS player's is shown. */
    private fun applyOffline(snapshot: OfflineSnapshot) {
        if (!state.value.isOffline) return
        val queue = OfflineUi.queue(snapshot)
        _state.update {
            it.copy(
                playerStatus = OfflineUi.status(snapshot),
                statusAt = snapshot.at,
                artworkUrl = app.offline.coverUrl(snapshot.current?.coverId),
                queue = queue,
            )
        }
    }

    /** Opens the offline player: downloaded music, played on the phone without the server. */
    private fun openOffline() {
        stopPolling()
        _state.update {
            it.copy(
                screen = if (it.screen in PLAYER_SCREENS && it.selectedPlayerId != null) it.screen else Screen.NowPlaying,
                selectedPlayerId = OFFLINE_PLAYER_ID,
                playerStatus = null,
                artworkUrl = null,
                queue = null,
                dstm = null,
                trackInfo = null,
                trackInfoKey = null,
                // Browse shows what is on the phone, unless it already does.
                libraryStack = if (it.screen == Screen.Library && !it.showsDownloads) listOf(LibraryView.Downloads) else it.libraryStack,
            )
        }
        val reload = state.value.screen == Screen.Library && state.value.libraryStack == listOf(LibraryView.Downloads)
        val player = app.offlinePlayer
        player.exo // creates it, with last time's queue
        app.playback.offline.value = true
        player.publish()
        applyOffline(player.state.value)
        if (reload) loadLibrary(LibraryView.Downloads)
    }

    /** Runs [block] on the offline player when it is the chosen one; returns false otherwise. */
    private inline fun offline(block: (io.github.bakker.lyrion.app.offline.OfflinePlayer) -> Unit): Boolean {
        if (!state.value.isOffline) return false
        block(app.offlinePlayer)
        return true
    }

    /** The downloaded tracks of a playlist, album or track in the library, or null when it isn't on the phone. */
    private fun downloadedTracks(item: LibraryItem): List<OfflineTrack>? {
        val c = app.offline.catalog.value
        val kind = item.offlineKind() ?: return null
        val collection = c.collection(kind, item.id)
        if (collection != null) return c.playable(collection).takeIf { it.isNotEmpty() }
        if (kind == OfflineKind.Track) return c.tracks[item.id]?.takeIf { it.isDownloaded }?.let(::listOf)
        return null
    }

    override fun downloadState(item: LibraryItem): DownloadState {
        val kind = item.offlineKind() ?: return DownloadState.None
        return OfflineUi.state(state.value.offline, kind, item.id)
    }

    /** Takes a playlist, album or track offline. */
    override fun download(item: LibraryItem) {
        val kind = item.offlineKind() ?: return
        val lms = client ?: return
        viewModelScope.launch {
            try {
                val n = app.offline.add(lms, kind, item)
                val how = if (app.settings.downloadOverMobile) "" else " on Wi-Fi"
                _state.update { it.copy(libraryMessage = "Downloading ${item.title} ($n ${if (n == 1) "track" else "tracks"})$how") }
            } catch (e: IOException) {
                AppLog.w(TAG, "Taking offline failed", e)
                _state.update { it.copy(libraryMessage = "Could not download: ${e.message}") }
            }
        }
    }

    /** Removes a playlist, album or track from the phone. */
    override fun removeDownload(item: LibraryItem) {
        val kind = item.offlineKind() ?: return
        val c = app.offline.catalog.value
        viewModelScope.launch {
            if (c.contains(kind, item.id)) {
                app.offline.remove(kind, item.id)
                _state.update { it.copy(libraryMessage = "Removed ${item.title} from this phone") }
            } else if (kind == OfflineKind.Track) {
                val holders = c.collections.filter { item.id in it.trackIds }.joinToString { it.title }
                _state.update { it.copy(libraryMessage = "This track is on the phone as part of $holders") }
            }
        }
    }

    fun removeAllDownloads() {
        viewModelScope.launch {
            if (state.value.isOffline) app.offlinePlayer.clear()
            app.offline.removeAll()
        }
    }

    fun setDownloadOverMobile(enabled: Boolean) {
        app.settings.downloadOverMobile = enabled
        _state.update { it.copy(downloadOverMobile = enabled) }
        if (app.offline.catalog.value.pending.isNotEmpty()) app.offline.schedule(restart = true)
    }

    fun openMediaQuality() {
        _state.update { it.copy(downloadQuality = app.settings.downloadQuality, screen = Screen.MediaQuality) }
    }

    fun closeMediaQuality() {
        _state.update { it.copy(screen = Screen.Settings) }
    }

    fun setWifiQuality(q: StreamQuality) {
        app.settings.wifiQuality = q
        _state.update { it.copy(wifiQuality = q) }
        app.mediaQuality.settingsChanged()
    }

    fun setCellularQuality(q: StreamQuality) {
        app.settings.cellularQuality = q
        _state.update { it.copy(cellularQuality = q) }
        app.mediaQuality.settingsChanged()
    }

    fun setAutoAdjustQuality(enabled: Boolean) {
        app.settings.autoAdjustQuality = enabled
        _state.update { it.copy(autoAdjustQuality = enabled) }
        app.mediaQuality.settingsChanged()
    }

    fun setDownloadQuality(value: Int) {
        app.settings.downloadQuality = value
        _state.update { it.copy(downloadQuality = value) }
    }

    fun discover() {
        if (LocalNetworkPermission.isMissing(app)) {
            AppLog.i(TAG, "Local network permission not granted; not searching")
            _state.update { it.copy(discovering = false, needsLocalNetwork = true) }
            return
        }
        _state.update { it.copy(discovering = true, needsLocalNetwork = false, error = null) }
        viewModelScope.launch {
            val servers = runCatching { AndroidDiscovery(app).discover() }
                .onFailure { AppLog.w(TAG, "Discovery failed", it) }
                .getOrDefault(emptyList())
            AppLog.i(TAG, "Discovery found ${servers.size} server(s)")
            _state.update { it.copy(discovering = false, discovered = servers) }
        }
    }

    fun localNetworkPermissionResult(granted: Boolean) {
        AppLog.i(TAG, "Local network permission ${if (granted) "granted" else "denied"}")
        _state.update { it.copy(needsLocalNetwork = !granted) }
        if (granted && state.value.screen == Screen.Setup) discover()
    }

    fun connect(config: ServerConfig) {
        _state.update { it.copy(connecting = true, error = null) }
        viewModelScope.launch {
            try {
                // An explicit connect decides the route afresh (e.g. after coming home).
                app.remote.invalidate(notify = false)
                val endpoint = app.remote.endpoint(config)
                val lms = LmsClient(endpoint)
                val status = lms.serverStatus()
                client = lms
                comet = CometClient(endpoint)
                AppLog.i(TAG, "Connected: LMS ${status.version}, ${status.players.size} player(s)")
                app.settings.server = config
                // Notification controls follow the last opened player until another one is opened.
                val last = app.settings.lastPlayerId
                app.playback.target.value =
                    if (last != null && status.players.any { p -> p.id == last }) PlaybackTarget(endpoint, last) else null
                _state.update {
                    it.copy(
                        connecting = false,
                        server = config,
                        endpoint = endpoint,
                        viaTailscale = app.remote.isViaTailscale(config),
                        status = status,
                        setupCancelable = false,
                        // Read again: the server may be another one, or its libraries changed.
                        libraries = null,
                        // Keep the view on a refresh; otherwise open the last player, as lms-material does.
                        screen = if (it.screen in PLAYER_SCREENS && it.selectedPlayerId != null) it.screen else Screen.Players,
                    )
                }
                startServerUpdates()
                _state.update { it.copy(serverUnreachable = false) }
                // Back in touch with the server: refresh downloaded playlists and finish downloads.
                if (app.offline.catalog.value.collections.isNotEmpty()) app.offline.schedule()
                launch { loadInterfaceExtras(lms) }
                // Plays from the phone's downloads go into LMS's play counts.
                launch { app.offline.sendPlays(lms) }
                val current = state.value
                val back = returnTo?.takeIf { id -> status.players.any { p -> p.id == id } }
                returnTo = null
                if (back != null) {
                    openPlayer(back)
                } else if (current.isOffline) {
                    // Stay on the offline player until another player is chosen.
                } else if (current.screen in PLAYER_SCREENS && current.selectedPlayerId != null) {
                    startPolling(current.selectedPlayerId)
                } else if (last != null && status.players.any { p -> p.id == last && p.isConnected }) {
                    openPlayer(last)
                }
            } catch (e: LmsException) {
                AppLog.w(TAG, "Server refused request", e)
                _state.update { it.copy(connecting = false, error = e.message, screen = Screen.Setup) }
            } catch (e: RemoteAccessException) {
                AppLog.w(TAG, "Built-in Tailscale cannot reach the server", e)
                if (!goOfflineIfPossible(config, e.message)) {
                    _state.update {
                        it.copy(connecting = false, server = config, error = e.message, screen = Screen.Setup)
                    }
                }
            } catch (e: IOException) {
                AppLog.w(TAG, "Could not reach server", e)
                val hint = when {
                    app.remote.isViaTailscale(config) ->
                        "Tailscale is connected, but the server did not answer. Check its Tailscale address under Remote access."
                    app.remote.mode == RemoteMode.Off ->
                        "Away from home, turn on Remote access (built-in Tailscale) or connect your own VPN."
                    else -> "Check the address, and that the server is running."
                }
                val message = "Could not reach ${config.host}:${config.port}. $hint"
                if (!goOfflineIfPossible(config, message)) {
                    _state.update { it.copy(connecting = false, server = config, error = message, screen = Screen.Setup) }
                }
            } catch (e: IllegalArgumentException) {
                AppLog.w(TAG, "Invalid server address", e)
                _state.update {
                    it.copy(connecting = false, error = "That address is not valid.", screen = Screen.Setup)
                }
            }
        }
    }

    fun refresh() {
        state.value.server?.let { connect(it) }
    }

    override fun retryServer() = refresh()

    private fun hasNetwork(): Boolean {
        val cm = app.getSystemService(android.net.ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /**
     * Without the server, music on the phone can still play: open the offline player instead of
     * the setup screen, with a bar that says the server can't be reached.
     */
    private fun goOfflineIfPossible(config: ServerConfig, message: String?): Boolean {
        if (app.offline.catalog.value.downloadedCount == 0) return false
        val already = state.value.isOffline
        if (!state.value.serverUnreachable) AppLog.i(TAG, "Server not reachable; showing the offline player")
        stopPolling()
        serverJob?.cancel()
        serverJob = null
        client = null
        comet = null
        _state.update {
            it.copy(
                connecting = false,
                server = config,
                status = null,
                endpoint = null,
                serverUnreachable = true,
                error = message,
                screen = if (already && it.screen in PLAYER_SCREENS) it.screen else Screen.NowPlaying,
            )
        }
        if (!already) openOffline()
        return true
    }

    /** Opens the server list (discovery and manual address), as in lms-material's Application settings. */
    fun changeServer() {
        val wasConnected = state.value.status != null
        stopPolling()
        app.playback.target.value = null
        serverJob?.cancel()
        serverJob = null
        _state.update { it.copy(screen = Screen.Setup, status = null, error = null, setupCancelable = wasConnected) }
        discover()
    }

    /** Back from the server list: reconnect to the server it was opened from. */
    fun cancelChangeServer() {
        val server = state.value.server ?: return
        if (!state.value.setupCancelable) return
        connect(server)
    }

    fun openBugReport(includeCrash: Boolean = false) {
        _state.update {
            it.copy(
                screen = Screen.BugReport,
                reportCrash = if (includeCrash) it.pendingCrash else null,
                reportScreenshots = emptyList(),
                reportMessage = null,
            )
        }
        viewModelScope.launch(Dispatchers.IO) { screenshots.deleteOld() }
    }

    fun dismissCrash() {
        app.crashStore.clear()
        _state.update { it.copy(pendingCrash = null) }
    }

    private val screenshots = ReportScreenshots(application)

    override fun addScreenshots(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val added = uris.mapNotNull { screenshots.import(it) }
            _state.update {
                it.copy(
                    reportScreenshots = (it.reportScreenshots + added).take(ReportScreenshots.MAX),
                    reportMessage = if (added.size < uris.size) "A picture could not be opened." else null,
                )
            }
        }
    }

    override fun removeScreenshot(file: File) {
        _state.update { it.copy(reportScreenshots = it.reportScreenshots - file, reportMessage = null) }
        file.delete()
    }

    override suspend fun saveScreenshotsToGallery(): Boolean = screenshots.saveToGallery(state.value.reportScreenshots)

    override fun closeBugReport() {
        _state.update {
            it.copy(
                screen = when {
                    it.selectedPlayerId != null && (pollJob != null || it.isOffline) -> Screen.NowPlaying
                    it.status != null -> Screen.Players
                    else -> Screen.Setup
                },
            )
        }
    }

    /** Builds the report the user reviews. Secrets (host, user, password) are redacted. */
    override fun buildReport(title: String, description: String, includeLog: Boolean): Pair<BugReport, Redactor> {
        val s = state.value
        val report = BugReport(
            title = title,
            description = description,
            environment = EnvironmentCollector.collect(app, s.status),
            log = if (includeLog) AppLog.buffer.snapshot() else emptyList(),
            crash = s.reportCrash,
            screenshots = s.reportScreenshots.size,
        )
        val secrets = listOfNotNull(
            s.server?.host, s.server?.username, s.server?.password, s.server?.name,
            app.settings.tailscaleServerHost, app.settings.tailscaleControlUrl,
        )
        return report to Redactor(secrets)
    }

    override fun issueUrl(report: BugReport, redactor: Redactor): String =
        report.gitHubIssueUrl(BuildConfig.ISSUE_REPO, redactor).first

    /** Called once the user has sent or shared a report; the form closes, as after any send. */
    override fun reportSent() {
        if (state.value.reportCrash != null) dismissCrash()
        _state.update { it.copy(reportCrash = null) }
        closeBugReport()
    }

    // --- Now playing ---------------------------------------------------------------------

    override fun openPlayer(playerId: String) {
        if (playerId == OFFLINE_PLAYER_ID) {
            openOffline()
            return
        }
        app.playback.offline.value = false
        // Another player chosen: the offline player no longer stands in for the phone player.
        app.handover.active.value = null
        _state.update {
            it.copy(
                // Switching player in the drawer keeps the current view, as in lms-material.
                screen = if (it.screen in PLAYER_SCREENS && it.selectedPlayerId != null) it.screen else Screen.NowPlaying,
                selectedPlayerId = playerId,
                playerStatus = null,
                artworkUrl = null,
                queue = null,
                dstm = null,
                trackInfo = null,
                trackInfoKey = null,
            )
        }
        startPolling(playerId)
        viewModelScope.launch { loadDstm(playerId) }
        if (state.value.screen == Screen.Queue) viewModelScope.launch { loadQueue() }
        app.settings.lastPlayerId = playerId
        state.value.endpoint?.let { app.playback.target.value = PlaybackTarget(it, playerId) }
    }

    // --- Remote access (built-in Tailscale) -----------------------------------------------------

    fun openRemoteAccess() {
        app.remote.keepRunning = true
        app.remote.startIfEnabled()
        remoteChanged = false
        _state.update { it.copy(screen = Screen.RemoteAccess, remoteReturnTo = it.screen, remoteMode = app.remote.mode) }
    }

    fun closeRemoteAccess() {
        app.remote.keepRunning = false
        _state.update { it.copy(screen = it.remoteReturnTo ?: Screen.Setup, remoteReturnTo = null) }
        val saved = state.value.server ?: app.settings.server
        // New settings, or a login just finished while not connected: try the server again.
        val retry = remoteChanged || (state.value.status == null && tailscale.value.state == TailscaleStatus.State.Running)
        if (retry && saved != null) {
            if (state.value.status != null) reconnectQuietly() else connect(saved)
        }
    }

    fun setRemoteMode(mode: RemoteMode) {
        app.remote.mode = mode
        remoteChanged = true
        _state.update { it.copy(remoteMode = mode) }
    }

    fun setTailscaleServerHost(host: String) {
        app.settings.tailscaleServerHost = host.trim().ifEmpty { null }
        app.remote.invalidate(notify = false)
        remoteChanged = true
    }

    fun tailscaleServerHost(): String = app.settings.tailscaleServerHost.orEmpty()

    fun tailscaleControlUrl(): String = app.settings.tailscaleControlUrl.orEmpty()

    /** A different control server means a different account: the current login is dropped. */
    fun setTailscaleControlUrl(url: String) {
        val value = url.trim().ifEmpty { null }
        if (value == app.settings.tailscaleControlUrl) return
        viewModelScope.launch {
            app.remote.node.logOut()
            app.settings.tailscaleControlUrl = value
            app.remote.invalidate(notify = false)
            remoteChanged = true
            app.remote.startIfEnabled()
        }
    }

    /** The name the tailnet shows for this phone: what control reports once connected (it may have been renamed in the admin console), else the name the node asks for. */
    fun tailscaleHostname(): String = app.remote.node.status.value.self?.name?.takeIf { it.isNotBlank() } ?: app.remote.node.hostname

    fun requestTailscaleLogin() {
        viewModelScope.launch { app.remote.node.requestLogin() }
    }

    fun logOutTailscale() {
        viewModelScope.launch {
            app.remote.node.logOut()
            app.remote.invalidate()
            remoteChanged = true
            app.remote.startIfEnabled() // straight back to "Log in", as the setting is still on
        }
    }

    /** Keeps the current screen, and only swaps the connections if the route changed. */
    private fun reconnectQuietly() {
        app.remote.invalidate()
    }

    /** The route may have changed (network change, new settings): move the live connections over. */
    private suspend fun reroute() {
        val saved = state.value.server ?: return
        // On the offline player because the server was out of reach: try again on a new network.
        if (state.value.serverUnreachable && !state.value.connecting) {
            connect(saved)
            return
        }
        if (state.value.status == null || state.value.connecting) return
        val endpoint = try {
            app.remote.endpoint(saved)
        } catch (e: IOException) {
            AppLog.w(TAG, "Cannot reach the server after a network change: ${e.message}")
            _state.update { it.copy(error = e.message) }
            return
        }
        if (endpoint == state.value.endpoint) return
        AppLog.i(TAG, if (app.remote.isViaTailscale(saved)) "Now through built-in Tailscale" else "Now directly")
        client = LmsClient(endpoint)
        comet = CometClient(endpoint)
        _state.update { it.copy(endpoint = endpoint, viaTailscale = app.remote.isViaTailscale(saved), error = null) }
        if (visible) startServerUpdates()
        val id = state.value.selectedPlayerId
        if (id != null && visible && state.value.screen in setOf(Screen.NowPlaying, Screen.Queue)) startPolling(id)
    }

    // --- Settings ------------------------------------------------------------------------------

    /** Application settings: the server, this phone as a player, calls and the app itself. */
    fun openSettings() {
        _state.update { it.copy(downloadQuality = app.settings.downloadQuality, screen = Screen.Settings) }
    }

    override fun openApplicationSettings() = openSettings()

    override fun openInterfaceSettings() {
        _state.update { it.copy(screen = Screen.InterfaceSettings, settingsMessage = null) }
    }

    override fun closeSettings() {
        _state.update {
            it.copy(
                screen = when {
                    it.isOffline -> Screen.NowPlaying
                    it.status == null -> Screen.Setup
                    it.selectedPlayerId != null -> Screen.NowPlaying
                    else -> Screen.Players
                },
            )
        }
    }

    /** Call after the Phone permission is granted (or when switching off). */
    fun setPauseOnCall(enabled: Boolean) {
        app.settings.pauseOnCall = enabled
        AppLog.i(TAG, "Pause during calls ${if (enabled) "on" else "off"}")
        _state.update { it.copy(pauseOnCall = enabled) }
    }

    /** The activity starts or stops the service; this only records the choice. */
    fun setLocalPlayerEnabled(enabled: Boolean) {
        app.settings.localPlayerEnabled = enabled
        AppLog.i(TAG, "Local player ${if (enabled) "on" else "off"}")
        _state.update { it.copy(localPlayerEnabled = enabled) }
    }

    private var versionTaps = 0

    /** Seven taps on the version unlock the developer options. Returns true when they just appeared. */
    fun versionTapped(): Boolean {
        if (_state.value.developerOptions) return false
        if (++versionTaps < 7) return false
        versionTaps = 0
        setDeveloperOptions(true)
        return true
    }

    fun setDeveloperOptions(enabled: Boolean) {
        app.settings.developerOptions = enabled
        app.applyNetworkSimulation()
        AppLog.i(TAG, "Developer options ${if (enabled) "on" else "off"}")
        _state.update { it.copy(developerOptions = enabled) }
    }

    fun setSimulatedNetwork(profile: NetworkProfile) {
        app.settings.simulatedNetwork = profile
        app.applyNetworkSimulation()
        AppLog.i(TAG, "Simulated network: $profile")
        _state.update { it.copy(simulatedNetwork = profile) }
    }

    fun setSimulatedDrops(enabled: Boolean) {
        app.settings.simulatedDrops = enabled
        app.applyNetworkSimulation()
        AppLog.i(TAG, "Simulated drops ${if (enabled) "on" else "off"}")
        _state.update { it.copy(simulatedDrops = enabled) }
    }

    /** Cuts every connection of the phone's player for 20 seconds. */
    fun dropConnectionNow() {
        AppLog.i(TAG, "Simulated drop for 20 s")
        app.networkSimulator.dropNow(outageSeconds = 20)
    }

    fun setPowerOffOnCarDisconnect(enabled: Boolean) {
        app.settings.powerOffOnCarDisconnect = enabled
        _state.update { it.copy(powerOffOnCarDisconnect = enabled) }
    }

    fun setCarTabs(order: List<CarTab>) {
        app.settings.carTabs = order
        _state.update { it.copy(carTabs = order) }
        app.playback.carSettingsChanges.value++
    }

    fun setCarAlbumPlays(plays: Boolean) {
        app.settings.carAlbumPlays = plays
        _state.update { it.copy(carAlbumPlays = plays) }
        app.playback.carSettingsChanges.value++
    }

    fun setCarUnplayed(shown: Boolean) {
        app.settings.carUnplayed = shown
        _state.update { it.copy(carUnplayed = shown) }
        app.playback.carSettingsChanges.value++
    }

    fun setCarRating(shown: Boolean) {
        app.settings.carRating = shown
        _state.update { it.copy(carRating = shown) }
    }

    fun setCarRediscover(shown: Boolean) {
        app.settings.carRediscover = shown
        _state.update { it.copy(carRediscover = shown) }
        app.playback.carSettingsChanges.value++
    }

    fun setCarIgnoreConnectPlay(ignore: Boolean) {
        app.settings.carIgnoreConnectPlay = ignore
        _state.update { it.copy(carIgnoreConnectPlay = ignore) }
    }

    fun setResumeAfterCall(enabled: Boolean) {
        app.settings.resumeAfterCall = enabled
        _state.update { it.copy(resumeAfterCall = enabled) }
    }

    // --- Interface settings (lms-material's ui-settings.js) --------------------------------------

    override fun setWallpaperColours(enabled: Boolean) {
        app.settings.wallpaperColours = enabled
        _state.update { it.copy(wallpaperColours = enabled) }
    }

    override fun changeInterface(change: (InterfaceSettings) -> InterfaceSettings) {
        val settings = change(state.value.interfaceSettings)
        app.settings.interfaceSettings = settings
        _state.update { it.copy(interfaceSettings = settings, settingsMessage = null) }
    }

    /** What some Interface settings need from the server: each player's colour, and whether it stores ratings. */
    private suspend fun loadInterfaceExtras(lms: LmsClient) {
        runCatching { lms.playerColours() }.onSuccess { c -> _state.update { it.copy(playerColours = c) } }
        val rates = runCatching { lms.canRate() }.getOrDefault(false)
        _state.update { it.copy(canRate = rates) }
    }

    fun setPlayerColour(colour: ThemeColour) {
        val id = state.value.selectedPlayerId ?: return
        changePlayerSetting { player ->
            setPlayerColour(player, colour)
            _state.update { it.copy(playerColours = it.playerColours + (id to colour.key)) }
        }
    }

    override fun saveInterfaceDefault() = interfaceDefaults("Could not save the default") { lms ->
        lms.saveInterfaceDefaults(state.value.interfaceSettings)
        "Saved as default."
    }

    override fun revertInterface() = interfaceDefaults("Could not read the default") { lms ->
        val plain = InterfaceSettings(allOptions = state.value.interfaceSettings.allOptions)
        val stored = lms.interfaceDefaults(plain)
        changeInterface { stored ?: plain }
        if (stored != null) "Reverted to the default on the server." else "Reverted to LyrAMP's own default: none is saved on the server."
    }

    private fun interfaceDefaults(failed: String, block: suspend (LmsClient) -> String) {
        val lms = client
        if (lms == null) {
            _state.update { it.copy(settingsMessage = "$failed: not connected to the server.") }
            return
        }
        viewModelScope.launch {
            val message = try {
                block(lms)
            } catch (e: IOException) {
                AppLog.w(TAG, "Interface defaults failed", e)
                "$failed: ${e.message}"
            }
            _state.update { it.copy(settingsMessage = message) }
        }
    }

    override fun loadBrowseModes() {
        val lms = client ?: return
        viewModelScope.launch { fetchBrowseModes(lms) }
    }

    private suspend fun fetchBrowseModes(lms: LmsClient) {
        if (!state.value.browseModes.isNullOrEmpty()) return
        val modes = try {
            lms.browseModes()
        } catch (e: IOException) {
            AppLog.w(TAG, "Browse modes request failed", e)
            emptyList()
        }
        _state.update { it.copy(browseModes = modes) }
    }

    override fun rateTrack(stars: Int) {
        val track = state.value.playerStatus?.currentTrack?.takeIf { !it.isRemote } ?: return
        val trackId = track.id ?: return
        command { rate(it, trackId, stars) }
    }

    /** The selected player's next alarm, in epoch seconds, for the screensaver's clock. */
    suspend fun nextAlarm(): Long? {
        val id = state.value.selectedPlayerId?.takeIf { it != OFFLINE_PLAYER_ID } ?: return null
        return runCatching { client?.nextAlarm(id) }.getOrNull()
    }

    override fun defaultBackdrop(kind: Backdrop): String? =
        state.value.endpoint?.takeIf { !state.value.isOffline }?.let { "${it.baseUrl}material/backdrops/${kind.file}.jpg" }

    fun closePlayer() {
        stopPolling()
        _state.update { it.copy(screen = Screen.Players) }
        refresh()
    }

    /** Follows the selected player with live (Comet) updates, polling once a second while they are down. */
    private fun startPolling(playerId: String) {
        stopPolling()
        if (!visible || playerId == OFFLINE_PLAYER_ID) return
        val cometClient = comet
        pollJob = viewModelScope.launch {
            liveOrPoll(
                live = { cometClient?.playerStatusUpdates(playerId) ?: flow<PlayerStatus> { throw IOException("Not connected") } },
                poll = { fetchStatusOrNull(playerId) },
                onLiveDown = { e -> AppLog.w(TAG, "Live updates unavailable, polling: ${e?.message ?: "stream ended"}") },
                onLiveUp = { AppLog.i(TAG, "Live player updates on") },
            ).collect { applyStatus(it) }
        }
    }

    /** Keeps the player list (power, playing) current while connected and visible. */
    private fun startServerUpdates() {
        serverJob?.cancel()
        serverJob = null
        val cometClient = comet ?: return
        val lms = client ?: return
        if (!visible) return
        serverJob = viewModelScope.launch {
            liveOrPoll(
                live = { cometClient.serverStatusUpdates() },
                poll = { runCatching { lms.serverStatus() }.getOrNull() },
                pollMillis = 5_000,
                onLiveDown = { e -> AppLog.w(TAG, "Live server updates unavailable: ${e?.message ?: "stream ended"}") },
            ).collect { status -> _state.update { it.copy(status = status) } }
        }
    }

    /** Live connections run only while the app is on screen; the playback service covers the rest. */
    fun onVisibilityChanged(isVisible: Boolean) {
        if (visible == isVisible) return
        visible = isVisible
        if (!isVisible) {
            serverJob?.cancel()
            serverJob = null
            pollJob?.cancel()
            pollJob = null
            return
        }
        if (state.value.status != null) startServerUpdates()
        val id = state.value.selectedPlayerId
        if (id != null && state.value.screen in PLAYER_SCREENS) startPolling(id)
    }

    private fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    private suspend fun fetchStatus(playerId: String) {
        fetchStatusOrNull(playerId)?.let { applyStatus(it) }
    }

    private suspend fun fetchStatusOrNull(playerId: String): PlayerStatus? {
        val lms = client ?: return null
        return try {
            lms.playerStatus(playerId)
        } catch (e: IOException) {
            AppLog.w(TAG, "Status update failed", e)
            _state.update { it.copy(error = "Lost connection to the server. Retrying…") }
            null
        }
    }

    private suspend fun applyStatus(status: PlayerStatus) {
        val lms = client ?: return
        if (status.playerId != state.value.selectedPlayerId) return
        val old = state.value.playerStatus
        if (state.value.screen == Screen.Queue &&
            (old?.queueIndex != status.queueIndex || old?.queueLength != status.queueLength ||
                old?.playlistTimestamp != status.playlistTimestamp)
        ) {
            loadQueue()
        }
        _state.update {
            it.copy(
                playerStatus = status,
                statusAt = SystemClock.elapsedRealtime(),
                artworkUrl = PlayerControl.artworkUrl(lms.config, status),
                error = null,
            )
        }
        if (state.value.screen == Screen.TrackInfo) loadTrackInfo()
    }

    // --- Shuffle and repeat, as lms-material cycles them ----------------------------------------

    /** No shuffle → shuffle by track → shuffle by release → no shuffle. */
    override fun cycleShuffle() {
        if (offline { it.cycleShuffle() }) return
        // As lms-material: a Random Mix decides the order, so Shuffle does nothing meanwhile.
        if (state.value.playerStatus?.randomPlay == true) return
        val current = state.value.playerStatus?.shuffle ?: return
        val next = when (current) {
            ShuffleMode.Off -> ShuffleMode.Tracks
            ShuffleMode.Tracks -> ShuffleMode.Releases
            ShuffleMode.Releases -> ShuffleMode.Off
        }
        command { setShuffle(it, next) }
    }

    /** What the Repeat button shows; Don't Stop The Music counts as a repeat mode. */
    override fun repeatState(s: UiState): RepeatState {
        if (s.isOffline) {
            return when (s.playerStatus?.repeat) {
                RepeatMode.Queue -> RepeatState.Queue
                RepeatMode.Track -> RepeatState.Track
                else -> RepeatState.Off
            }
        }
        val provider = s.dstm?.second
        return when {
            s.playerStatus?.randomPlay == true -> RepeatState.RandomMix
            provider != null && provider != "0" && provider.isNotEmpty() -> RepeatState.DontStopTheMusic
            s.playerStatus?.repeat == RepeatMode.Queue -> RepeatState.Queue
            s.playerStatus?.repeat == RepeatMode.Track -> RepeatState.Track
            else -> RepeatState.Off
        }
    }

    /** No repeat → repeat queue → Don't Stop The Music (when the plugin is on) → no repeat. */
    override fun cycleRepeat() {
        if (offline { it.cycleRepeat() }) return
        val s = state.value
        val id = s.selectedPlayerId ?: return
        val dstm = s.dstm
        when (repeatState(s)) {
            RepeatState.Off -> command { setRepeat(it, RepeatMode.Queue) }
            RepeatState.Queue, RepeatState.Track -> if (dstm != null) {
                val provider = app.settings.lastDstmProvider(id)?.takeIf { p -> dstm.first.any { it.key == p } }
                    ?: dstm.first.first { it.key != "0" }.key
                command {
                    setRepeat(it, RepeatMode.Off)
                    setDontStopTheMusic(it, provider)
                    loadDstm(it)
                }
            } else {
                command { setRepeat(it, RepeatMode.Off) }
            }
            RepeatState.RandomMix -> openRandomMix(null, control = true)
            RepeatState.DontStopTheMusic -> {
                dstm?.second?.let { app.settings.setLastDstmProvider(id, it) }
                command {
                    setDontStopTheMusic(it, "0")
                    loadDstm(it)
                }
            }
        }
    }

    private suspend fun loadDstm(playerId: String) {
        val lms = client ?: return
        val dstm = lms.dontStopTheMusic(playerId)
        if (state.value.selectedPlayerId == playerId) _state.update { it.copy(dstm = dstm) }
    }

    /** Runs a player command, then refreshes the status right away so the UI reacts quickly. */
    private fun command(block: suspend LmsClient.(String) -> Unit) {
        val lms = client ?: return
        val id = state.value.selectedPlayerId ?: return
        viewModelScope.launch {
            try {
                lms.block(id)
                fetchStatus(id)
            } catch (e: IOException) {
                AppLog.w(TAG, "Player command failed", e)
                _state.update { it.copy(error = "Command failed: ${e.message}") }
            }
        }
    }

    // --- Random Mix (lms-material's randommix-dialog.js) ----------------------------------------

    override fun openRandomMix(name: String?, control: Boolean) {
        val lms = client ?: return
        val id = state.value.selectedPlayerId ?: return
        viewModelScope.launch {
            try {
                val setup = if (control) lms.randomMixSetup(id) else lms.savedMixSetup(name)
                val types = MixType.offered(state.value.status?.version)
                _state.update { it.copy(randomMix = RandomMixEdit(setup, control, types, app.settings.randomMixAllOptions)) }
            } catch (e: IOException) {
                AppLog.w(TAG, "Random mix request failed", e)
                _state.update { it.copy(error = "Could not open Random Mix: ${e.message}") }
            }
        }
    }

    override fun dismissRandomMix() = _state.update { it.copy(randomMix = null) }

    override fun randomMixAllOptions(on: Boolean) {
        app.settings.randomMixAllOptions = on
        _state.update { it.copy(randomMix = it.randomMix?.copy(allOptions = on)) }
    }

    override fun startRandomMix(settings: RandomMixSettings) {
        val genres = state.value.randomMix?.setup?.genres ?: return
        dismissRandomMix()
        command { id -> this.startRandomMix(id, settings, genres) }
    }

    override fun stopRandomMix() {
        dismissRandomMix()
        command { id -> this.stopRandomMix(id) }
    }

    /**
     * As lms-material: with a name, saves the mix on the server (renamed: the old one goes); with
     * none, only sets the player's mix up, without starting it.
     */
    override fun saveRandomMix(name: String, settings: RandomMixSettings) {
        val edit = state.value.randomMix ?: return
        val lms = client ?: return
        val genres = edit.setup.genres
        if (name.isEmpty()) {
            if (!edit.setup.name.isNullOrEmpty()) return
            dismissRandomMix()
            command { id -> this.startRandomMix(id, settings, genres, start = false) }
            return
        }
        dismissRandomMix()
        viewModelScope.launch {
            try {
                lms.saveMix(name, settings, genres, edit.setup.name)
                if (isShowing(LibraryView.RandomMixes)) _state.update { it.copy(savedMixes = lms.savedMixes()) }
            } catch (e: IOException) {
                AppLog.w(TAG, "Saving random mix failed", e)
                _state.update { it.copy(libraryMessage = "Could not save: ${e.message}") }
            }
        }
    }

    override fun playSavedMix(name: String) = command { id -> this.playSavedMix(id, name) }

    override fun deleteSavedMix(name: String) {
        val lms = client ?: return
        viewModelScope.launch {
            try {
                lms.deleteMix(name)
                _state.update { it.copy(savedMixes = lms.savedMixes()) }
            } catch (e: IOException) {
                AppLog.w(TAG, "Deleting random mix failed", e)
                _state.update { it.copy(libraryMessage = "Failed to delete mix! ${e.message}") }
            }
        }
    }

    // --- Player and server settings -----------------------------------------------------------

    override fun openPlayerSettings() {
        if (state.value.isOffline) return
        _state.update { it.copy(screen = Screen.PlayerSettings, playerSettings = null, settingsMessage = null) }
        viewModelScope.launch { loadPlayerSettings() }
    }

    fun closePlayerSettings() {
        _state.update { it.copy(screen = Screen.NowPlaying, playerSettings = null, settingsMessage = null) }
    }

    private suspend fun loadPlayerSettings() {
        val lms = client ?: return
        val id = state.value.selectedPlayerId ?: return
        try {
            val settings = lms.playerSettings(id)
            if (state.value.selectedPlayerId == id) _state.update { it.copy(playerSettings = settings) }
        } catch (e: IOException) {
            AppLog.w(TAG, "Loading player settings failed", e)
            _state.update { it.copy(settingsMessage = "Could not load the settings: ${e.message}") }
        }
    }

    /** Runs one settings change against the selected player, then reads the settings back. */
    fun changePlayerSetting(done: String? = null, change: suspend LmsClient.(playerId: String) -> Unit) {
        val lms = client ?: return
        val id = state.value.selectedPlayerId ?: return
        viewModelScope.launch {
            try {
                lms.change(id)
                _state.update { it.copy(settingsMessage = done) }
            } catch (e: IOException) {
                AppLog.w(TAG, "Changing a player setting failed", e)
                _state.update { it.copy(settingsMessage = "Could not change that: ${e.message}") }
            }
            loadPlayerSettings()
            fetchStatus(id)
        }
    }

    /** Opens LMS's own settings pages: the player's when [playerId] is set, else the server's. */
    fun openWebSettings(playerId: String?) {
        val cfg = state.value.endpoint ?: return
        val (url, fallback) = WebSettings.urls(cfg, playerId)
        val title = if (playerId != null) "Extra player settings" else "Server settings"
        _state.update {
            it.copy(
                webSettings = WebSettingsPage(url, fallback, title, it.screen, isPlayer = playerId != null),
                screen = Screen.WebSettings,
            )
        }
    }

    fun closeWebSettings() {
        _state.update { it.copy(screen = it.webSettings?.returnTo ?: Screen.Players, webSettings = null) }
        if (state.value.screen == Screen.PlayerSettings) viewModelScope.launch { loadPlayerSettings() }
    }

    // --- Queue -----------------------------------------------------------------------------

    override fun openQueue() {
        _state.update { it.copy(screen = Screen.Queue) }
        viewModelScope.launch { loadQueue() }
    }

    fun closeQueue() {
        _state.update { it.copy(screen = Screen.NowPlaying) }
    }

    private suspend fun loadQueue() {
        if (state.value.isOffline) {
            app.offlinePlayer.publish()
            return
        }
        val lms = client ?: return
        val id = state.value.selectedPlayerId ?: return
        try {
            val page = lms.queue(id)
            _state.update { it.copy(queue = page) }
        } catch (e: IOException) {
            AppLog.w(TAG, "Loading queue failed", e)
            _state.update { it.copy(error = "Could not load the queue.") }
        }
    }

    /** Runs a queue edit, then reloads both the queue and the player status. */
    private fun queueCommand(block: suspend LmsClient.(String) -> Unit) {
        val lms = client ?: return
        val id = state.value.selectedPlayerId ?: return
        viewModelScope.launch {
            try {
                lms.block(id)
            } catch (e: IOException) {
                AppLog.w(TAG, "Queue command failed", e)
                _state.update { it.copy(error = "Command failed: ${e.message}") }
            }
            loadQueue()
            fetchStatus(id)
        }
    }

    override fun playFromQueue(index: Int) {
        if (!offline { it.playIndex(index) }) queueCommand { playQueueIndex(it, index) }
    }

    override fun removeFromQueueAt(index: Int) {
        if (!offline { it.remove(index) }) queueCommand { removeFromQueue(it, index) }
    }

    override fun moveQueueItem(from: Int, to: Int) {
        if (!offline { it.move(from, to) }) queueCommand { moveInQueue(it, from, to) }
    }

    override fun removeFromQueueWith(entry: QueueItem, what: QueueRemove) = queueCommand { removeFromQueue(it, entry, what) }

    override fun removeQueueEntries(indexes: Set<Int>) = queueCommand { removeFromQueue(it, indexes) }

    override fun moveQueueEntries(indexes: Set<Int>, to: Int) = queueCommand { moveInQueue(it, indexes, to) }

    override fun openQueueMore(entry: QueueItem) {
        if (state.value.libraryStack.isEmpty()) openLibrary() else _state.update { it.copy(screen = Screen.Library) }
        libraryOpen(LibraryView.Menu(entry.track.title, queueEntryMore(entry.index)))
    }

    override fun clearWholeQueue() {
        if (!offline { it.clear() }) queueCommand { clearQueue(it) }
    }

    override fun toggleQueueView() = changeInterface { it.copy(queueAlbumStyle = !it.queueAlbumStyle) }

    override fun sortWholeQueue(by: QueueSort, single: Boolean) = queueCommand { sortQueue(it, by, single) }

    override fun addUrlToQueue(url: String, action: QueueAction) = queueCommand { queueUrl(it, url, action) }

    override fun removeDuplicatesFromQueue() = queueCommand { id ->
        val gone = removeQueueDuplicates(id)
        showQueueMessage(if (gone == 0) "No duplicates found" else "Removed $gone ${if (gone == 1) "duplicate" else "duplicates"}")
    }

    /** As lms-material, the player the queue went to becomes the selected one. */
    override fun transferQueueTo(playerId: String, how: QueueTransfer) {
        val lms = client ?: return
        val from = state.value.selectedPlayerId ?: return
        val name = state.value.status?.players?.firstOrNull { it.id == playerId }?.name.orEmpty()
        viewModelScope.launch {
            try {
                lms.transferQueue(from, playerId, how)
            } catch (e: IOException) {
                AppLog.w(TAG, "Transferring the queue failed", e)
                showQueueMessage("Could not do that: ${e.message}")
                return@launch
            }
            if (state.value.selectedPlayerId == from) openPlayer(playerId)
            if (state.value.screen == Screen.Queue) loadQueue()
            if (how == QueueTransfer.Copy) showQueueMessage("Queue copied to '$name'")
        }
    }

    private fun showQueueMessage(message: String) {
        _state.update { it.copy(queueMessage = message) }
        viewModelScope.launch {
            delay(4000)
            _state.update { if (it.queueMessage == message) it.copy(queueMessage = null) else it }
        }
    }

    /** Opens the Save queue dialog: loads the playlist names and estimates the download. */
    override fun prepareSaveQueue() {
        val lms = client ?: return
        val id = state.value.selectedPlayerId ?: return
        val info = SaveQueueInfo(
            freeBytes = app.noBackupFilesDir.usableSpace,
            overMobile = app.settings.downloadOverMobile,
        )
        _state.update { it.copy(saveQueue = info) }
        viewModelScope.launch {
            try {
                val names = lms.playlists().items.map { it.title }.distinct().sortedWith(String.CASE_INSENSITIVE_ORDER)
                _state.update { s -> s.copy(saveQueue = s.saveQueue?.copy(existing = names)) }
            } catch (e: IOException) {
                AppLog.w(TAG, "Loading playlist names failed", e)
            }
            val estimate = try {
                val onPhone = app.offline.catalog.value.tracks.values.filter { it.isDownloaded }.map { it.id }.toSet()
                lms.queueDownloadEstimate(id, DownloadWorker.downloadLimit(app), onPhone)
            } catch (e: IOException) {
                AppLog.w(TAG, "Estimating the queue download failed", e)
                null
            }
            _state.update { s -> s.copy(saveQueue = s.saveQueue?.copy(estimate = estimate, estimating = false)) }
        }
    }

    override fun dismissSaveQueue() {
        _state.update { it.copy(saveQueue = null) }
    }

    // --- Pinned to Home (lms-material's browsePin) -------------------------------------------

    private fun savePins(pins: List<Pin>) {
        app.settings.pinnedHome = Pins.encode(pins)
        _state.update { it.copy(pins = pins) }
    }

    override fun pinToHome(pin: Pin) {
        if (state.value.pins.any { it.id == pin.id }) return
        savePins(Pins.add(state.value.pins, pin))
        flashLibraryMessage("Pinned '${pin.title}' to home screen.")
    }

    override fun isPinned(id: String) = state.value.pins.any { it.id == id }

    override fun unpinFromHome(id: String) = savePins(Pins.remove(state.value.pins, id))

    override fun renamePin(id: String, title: String) = savePins(Pins.rename(state.value.pins, id, title))

    /** A pinned station plays at once, as lms-material's pinned radio does. */
    override fun playPinnedStation(pin: Pin) {
        val url = pin.url ?: return
        command { id -> request(id, "playlist", "play", url, pin.title) }
        flashLibraryMessage("Playing ${pin.title}")
    }

    // --- Virtual libraries (lms-material's browseSelectVLib and SAVE_VLIB_ACTION) --------------

    private suspend fun loadVirtualLibraries(lms: LmsClient) {
        val libs = try {
            lms.virtualLibraries()
        } catch (e: IOException) {
            AppLog.w(TAG, "Libraries request failed", e)
            return
        }
        _state.update { it.copy(libraries = libs) }
        // A library removed elsewhere (or another server's): back to All tracks.
        if (libs.none { it.id == state.value.libraryId } && state.value.libraryId !in VirtualLibraries.ALL_IDS) {
            applyLibrary(VirtualLibraries.ALL)
        }
    }

    /** "Change library": the list is read afresh each time, as lms-material does. */
    override fun openLibraryChooser() {
        val lms = client ?: return
        _state.update { it.copy(libraryChooser = true) }
        viewModelScope.launch { loadVirtualLibraries(lms) }
    }

    override fun dismissLibraryChooser() {
        _state.update { it.copy(libraryChooser = false) }
    }

    override fun selectVirtualLibrary(id: String) {
        _state.update { it.copy(libraryChooser = false) }
        applyLibrary(id)
    }

    private fun applyLibrary(id: String) {
        if (id == state.value.libraryId) return
        val fromCar = app.settings.library == id
        app.settings.library = id
        if (!fromCar) app.playback.libraryChanges.value++
        client?.libraryId = id
        shownLists.clear()
        shownPages.clear()
        _state.update { it.copy(libraryId = id, newMusic = null, libraryItems = null, browsePage = null, searchResults = null) }
        // Every list from now on is the new library's: Home's New Music and the page on show.
        val stack = state.value.libraryStack
        if (stack.firstOrNull() == LibraryView.Home) loadLibrary(LibraryView.Home)
        stack.lastOrNull()?.takeIf { it != LibraryView.Home }?.let { loadLibrary(it) }
    }

    override fun deleteVirtualLibrary(id: String) {
        val lms = client ?: return
        _state.update { s -> s.copy(libraries = s.libraries?.filterNot { it.id == id }) }
        if (id == state.value.libraryId) applyLibrary(VirtualLibraries.ALL)
        viewModelScope.launch {
            try {
                lms.deleteVirtualLibrary(id)
            } catch (e: IOException) {
                AppLog.w(TAG, "Deleting virtual library failed", e)
                loadVirtualLibraries(lms)
            }
        }
    }

    /** Saves what the advanced search found as a virtual library, with lms-material's messages. */
    override fun saveAsVirtualLibrary(name: String) {
        val lms = client ?: return
        val view = state.value.libraryStack.lastOrNull() as? LibraryView.AdvancedSearchResults ?: return
        viewModelScope.launch {
            try {
                lms.saveAsVirtualLibrary(view.query, name)
                flashLibraryMessage("Saved virtual library.")
                loadVirtualLibraries(lms)
            } catch (e: IOException) {
                AppLog.w(TAG, "Saving virtual library failed", e)
                flashLibraryMessage("Failed to save virtual library!")
            }
        }
    }

    private fun flashLibraryMessage(message: String) {
        _state.update { it.copy(libraryMessage = message) }
        viewModelScope.launch {
            delay(3000)
            _state.update { if (it.libraryMessage == message) it.copy(libraryMessage = null) else it }
        }
    }

    // --- Advanced search (lms-material's advancedsearch-dialog.js) ----------------------------

    /** What the dialog held last time; lms-material starts afresh from the search field. */
    private var lastAdvancedQuery = AdvancedSearch.Query()
    private var advancedSearchJob: Job? = null

    override fun openAdvancedSearch(reset: Boolean) {
        val lms = client ?: return
        if (reset) lastAdvancedQuery = AdvancedSearch.Query()
        val sections = app.settings.advancedSearchSections.mapNotNull { n -> AdvancedSearch.Section.entries.firstOrNull { it.name == n } }.toSet()
        val lms9 = (state.value.status?.version?.substringBefore('.')?.toIntOrNull() ?: 9) >= 9
        _state.update { it.copy(advancedSearch = AdvancedSearchEdit(lastAdvancedQuery, AdvancedSearch.Options(), sections, lms9)) }
        viewModelScope.launch {
            val options = try {
                lms.advancedSearchOptions()
            } catch (e: IOException) {
                AppLog.w(TAG, "Advanced search options failed", e)
                return@launch
            }
            _state.update { s -> s.copy(advancedSearch = s.advancedSearch?.copy(options = options)) }
        }
    }

    override fun dismissAdvancedSearch() {
        advancedSearchJob?.cancel()
        _state.update { it.copy(advancedSearch = null) }
    }

    override fun advancedSearchSection(section: AdvancedSearch.Section, on: Boolean) {
        val edit = state.value.advancedSearch ?: return
        val sections = if (on) edit.sections + section else edit.sections - section
        app.settings.advancedSearchSections = sections.map { it.name }.toSet()
        _state.update { it.copy(advancedSearch = edit.copy(sections = sections)) }
    }

    /** As lms-material: the dialog stays open, saying "Searching...", until the results are in. */
    override fun runAdvancedSearch(query: AdvancedSearch.Query) {
        val lms = client ?: return
        lastAdvancedQuery = query
        _state.update { it.copy(advancedSearch = it.advancedSearch?.copy(query = query, searching = true)) }
        advancedSearchJob = viewModelScope.launch {
            val results = try {
                lms.advancedSearch(query)
            } catch (e: IOException) {
                AppLog.w(TAG, "Advanced search failed", e)
                _state.update { it.copy(advancedSearch = it.advancedSearch?.copy(searching = false), error = "Could not search: ${e.message}") }
                return@launch
            }
            val view = LibraryView.AdvancedSearchResults(query)
            _state.update {
                // A new search from the results page replaces those results rather than stacking up.
                val stack = it.libraryStack.filterNot { v -> v is LibraryView.AdvancedSearchResults }
                it.copy(
                    advancedSearch = null,
                    screen = Screen.Library,
                    libraryStack = stack + view,
                    libraryItems = null,
                    browsePage = null,
                    searchResults = results,
                    libraryMessage = null,
                )
            }
        }
    }

    // --- Add to playlist (lms-material's addtoplaylist-dialog.js) ------------------------------

    /** The playlist last added to, which the dialog opens on next time (as lms-material). */
    private var lastPlaylistName = ""

    override fun prepareAddToPlaylist(target: PlaylistTarget) {
        val lms = client ?: return
        if (target is PlaylistTarget.QueueEntries && state.value.isOffline) return
        _state.update { it.copy(addToPlaylist = AddToPlaylistInfo(target, initialName = lastPlaylistName)) }
        viewModelScope.launch {
            val names = try {
                lms.playlistNames()
            } catch (e: IOException) {
                AppLog.w(TAG, "Loading playlist names failed", e)
                return@launch
            }
            val initial = lastPlaylistName.takeIf { it in names } ?: names.firstOrNull().orEmpty()
            _state.update { s -> s.copy(addToPlaylist = s.addToPlaylist?.copy(existing = names, initialName = initial)) }
        }
    }

    override fun dismissAddToPlaylist() = _state.update { it.copy(addToPlaylist = null) }

    override fun addToPlaylist(name: String) {
        val lms = client ?: return
        val info = state.value.addToPlaylist ?: return
        val playerId = state.value.selectedPlayerId
        _state.update { it.copy(addToPlaylist = null) }
        lastPlaylistName = name
        val inQueue = info.target is PlaylistTarget.QueueEntries
        viewModelScope.launch {
            val message = try {
                val urls = when (val t = info.target) {
                    is PlaylistTarget.Library -> lms.trackUrls(t.item)
                    is PlaylistTarget.Items -> t.items.flatMap { lms.trackUrls(it) }
                    is PlaylistTarget.QueueEntries -> playerId?.let { id -> t.indexes.mapNotNull { lms.queueEntryUrl(id, it) } }.orEmpty()
                }
                lms.addToPlaylist(name, urls)
                "Added to '$name'"
            } catch (e: IOException) {
                AppLog.w(TAG, "Adding to a playlist failed", e)
                "Failed to add to playlist! ${e.message}"
            }
            if (inQueue) _state.update { it.copy(queueMessage = message) } else _state.update { it.copy(libraryMessage = message) }
            delay(4000)
            _state.update {
                if (inQueue && it.queueMessage == message) it.copy(queueMessage = null)
                else if (!inQueue && it.libraryMessage == message) it.copy(libraryMessage = null)
                else it
            }
        }
    }

    /**
     * Saves the queue as the playlist [name], as lms-material's Save queue does, and with [download]
     * takes that playlist offline as well.
     */
    override fun saveQueueAs(name: String, download: Boolean) {
        val lms = client ?: return
        val id = state.value.selectedPlayerId ?: return
        _state.update { it.copy(saveQueue = null) }
        viewModelScope.launch {
            val message = try {
                val playlistId = lms.saveQueue(id, name)
                if (download) {
                    val n = app.offline.add(lms, OfflineKind.Playlist, LibraryItem(LibraryKind.Playlist, playlistId, name))
                    val how = if (app.settings.downloadOverMobile) "" else " on Wi-Fi"
                    "Saved as $name. Downloading $n ${if (n == 1) "track" else "tracks"}$how"
                } else {
                    "Saved as $name"
                }
            } catch (e: IOException) {
                AppLog.w(TAG, "Saving the queue failed", e)
                "Could not save the queue: ${e.message}"
            }
            _state.update { it.copy(queueMessage = message) }
            loadQueue()
            delay(4000)
            _state.update { if (it.queueMessage == message) it.copy(queueMessage = null) else it }
        }
    }

    // --- Library -------------------------------------------------------------------------

    /** Browse: back to Home when already there (as lms-material's tab does), else where it was left. */
    override fun openLibrary() {
        val s = state.value
        // Offline, Browse shows what is on the phone.
        val home = if (s.isOffline || client == null) LibraryView.Downloads else LibraryView.Home
        val reset = s.screen == Screen.Library || s.libraryStack.isEmpty() || (home == LibraryView.Downloads && s.libraryStack.first() != home)
        _state.update {
            it.copy(
                screen = Screen.Library,
                libraryStack = if (reset) listOf(home) else it.libraryStack,
                libraryMessage = null,
            )
        }
        if (reset || s.newMusic == null) loadLibrary(if (reset) home else s.libraryStack.last())
    }

    override fun libraryOpen(view: LibraryView) {
        _state.update {
            it.copy(libraryStack = it.libraryStack + view, libraryItems = null, browsePage = null, searchResults = null, libraryMessage = null)
        }
        loadLibrary(view)
    }

    override fun libraryHome() {
        if (state.value.screen == Screen.Library && state.value.libraryStack.size > 1) {
            libraryBackTo(1)
            return
        }
        _state.update { it.copy(libraryStack = emptyList()) }
        openLibrary()
    }

    override fun showNowPlaying() {
        if (state.value.selectedPlayerId == null) return
        if (state.value.isOffline) app.offlinePlayer.publish()
        _state.update { it.copy(screen = Screen.NowPlaying) }
    }

    override fun openServerSettings() = openWebSettings(null)

    override fun trackCoverUrl(track: Track, size: Int): String? {
        app.offline.coverUrl(track.coverId)?.let { return it }
        val cfg = state.value.endpoint ?: return null
        return PlayerControl.trackArtworkUrl(cfg, track, size)
    }

    // --- Volume panel ------------------------------------------------------------------------

    /** Reads the volume of every connected player for the volume panel. */
    override fun openVolumes() {
        if (state.value.isOffline) {
            _state.update { it.copy(volumes = emptyList()) }
            return
        }
        val lms = client ?: return
        val players = state.value.status?.players.orEmpty().filter { it.isConnected }
        _state.update { it.copy(volumes = it.volumes?.takeIf { v -> v.size == players.size }) }
        viewModelScope.launch {
            val volumes = players.map { p ->
                async {
                    val raw = runCatching { lms.rawVolume(p.id) }.getOrNull()
                    val fixed = p.id == state.value.selectedPlayerId && state.value.playerStatus?.volumeFixed == true
                    PlayerVolume(p.id, p.name, kotlin.math.abs(raw ?: 0), (raw ?: 0) < 0, fixed)
                }
            }.awaitAll()
            _state.update { it.copy(volumes = volumes) }
        }
    }

    override fun setPlayerVolume(playerId: String, volume: Int) = volumeCommand(playerId) {
        setVolume(it, volume)
        updateVolume(playerId) { v -> v.copy(volume = volume, muted = false) }
    }

    override fun togglePlayerMute(playerId: String) {
        val muted = state.value.volumes?.firstOrNull { it.playerId == playerId }?.muted ?: return
        volumeCommand(playerId) {
            setMuted(it, !muted)
            updateVolume(playerId) { v -> v.copy(muted = !muted) }
        }
    }

    private fun updateVolume(playerId: String, change: (PlayerVolume) -> PlayerVolume) {
        _state.update { s -> s.copy(volumes = s.volumes?.map { if (it.playerId == playerId) change(it) else it }) }
    }

    private fun volumeCommand(playerId: String, block: suspend LmsClient.(String) -> Unit) {
        val lms = client ?: return
        viewModelScope.launch {
            try {
                lms.block(playerId)
                if (playerId == state.value.selectedPlayerId) fetchStatus(playerId)
            } catch (e: IOException) {
                AppLog.w(TAG, "Volume command failed", e)
                _state.update { it.copy(error = "Could not change the volume: ${e.message}") }
            }
        }
    }

    // --- Track info (Music and Artist Information plugin) ----------------------------------------

    override fun openTrackInfo() {
        if (state.value.isOffline) return
        _state.update {
            it.copy(screen = Screen.TrackInfo, trackInfoReturn = if (it.screen == Screen.TrackInfo) it.trackInfoReturn else it.screen)
        }
        loadTrackInfo()
    }

    override fun closeTrackInfo() {
        _state.update { it.copy(screen = it.trackInfoReturn) }
    }

    private fun loadTrackInfo() {
        val lms = client ?: return
        val id = state.value.selectedPlayerId ?: return
        val track = state.value.playerStatus?.currentTrack ?: return
        val key = "${track.id}|${track.title}|${track.artist}"
        if (state.value.trackInfoKey == key) return
        _state.update { it.copy(trackInfo = null, trackInfoLoading = true, trackInfoKey = key) }
        viewModelScope.launch {
            val info = lms.musicInfo(id, track)
            if (state.value.trackInfoKey == key) _state.update { it.copy(trackInfo = info, trackInfoLoading = false) }
        }
    }

    override fun libraryBack() = libraryBackTo(state.value.libraryStack.size - 1)

    override fun libraryBackTo(depth: Int) {
        val stack = state.value.libraryStack.take(depth)
        if (stack.isEmpty()) {
            _state.update { it.copy(screen = Screen.NowPlaying, libraryStack = emptyList()) }
            return
        }
        // Back shows the list as it was left, as lms-material's history does: Random Releases keeps
        // its set until the refresh button asks for a new one.
        shownLists.keys.retainAll(stack.toSet())
        shownPages.keys.retainAll(stack.toSet())
        val view = stack.last()
        val items = shownLists[view]
        val page = shownPages[view]
        _state.update {
            it.copy(libraryStack = stack, libraryItems = items, browsePage = page, searchResults = null, libraryMessage = null)
        }
        if (items == null && page == null) loadLibrary(view)
    }

    /** Loads the current library page again, e.g. for a new set of random releases. */
    override fun libraryRefresh() {
        val view = state.value.libraryStack.lastOrNull() ?: return
        _state.update { it.copy(libraryItems = null, browsePage = null, libraryMessage = null) }
        loadLibrary(view)
    }

    /** Opens an artist, album or work; plays a track. */
    override fun libraryTap(item: LibraryItem) {
        val view = state.value.libraryStack.lastOrNull()
        when {
            view == LibraryView.Downloads && item.kind != LibraryKind.Track -> {
                val kind = item.offlineKind() ?: return
                libraryOpen(LibraryView.Downloaded(kind, item))
            }
            item.kind == LibraryKind.Artist -> libraryOpen(LibraryView.Albums(item.id, item.title, artistFilters(view)))
            item.kind == LibraryKind.Genre -> libraryOpen(LibraryView.MyMusic("genre_id:${item.id}", item.title))
            item.kind == LibraryKind.Year -> libraryOpen(LibraryView.MyMusic("year:${item.id}", item.title))
            item.kind == LibraryKind.Work -> libraryOpen(LibraryView.WorkAlbums(item))
            item.kind == LibraryKind.Album -> libraryOpen(LibraryView.Tracks(item))
            item.kind == LibraryKind.Playlist -> libraryOpen(LibraryView.PlaylistTracks(item))
            else -> queueLibraryItem(item, QueueAction.Play)
        }
    }

    override fun playFrom(list: LibraryItem, track: LibraryItem, discOnly: Boolean) {
        val lms = client
        if (state.value.isOffline || lms == null) {
            if (!playDownloaded(list, track)) queueLibraryItem(track, QueueAction.Play)
            return
        }
        val id = state.value.selectedPlayerId ?: return
        val shown = state.value.libraryItems.orEmpty().indexOfFirst { it === track }
        val onPhoneOnly = state.value.libraryStack.lastOrNull() is LibraryView.Downloaded
        viewModelScope.launch {
            try {
                // The downloaded part of a playlist can miss tracks that count on the server.
                val index = if (onPhoneOnly && list.kind == LibraryKind.Playlist) {
                    lms.playlistTracks(list.id).items.indexOfFirst { it.id == track.id }
                } else {
                    shown
                }
                if (index < 0) {
                    queueLibraryItem(track, QueueAction.Play)
                    return@launch
                }
                AppLog.i(TAG, "Playing a ${list.kind} from track ${index + 1}")
                lms.playFrom(id, list, index, track.id, discOnly)
                _state.update { it.copy(libraryMessage = "Playing ${list.title} from ${track.title}") }
                fetchStatus(id)
            } catch (e: IOException) {
                AppLog.w(TAG, "Playing from a track failed", e)
                _state.update { it.copy(libraryMessage = "Could not do that: ${e.message}") }
            }
        }
    }

    override fun openMore(item: LibraryItem) {
        itemMore(item)?.let { libraryOpen(LibraryView.Menu(item.title, it)) }
    }

    override suspend fun isFavorite(item: LibraryItem): Boolean = try {
        favoriteUrl(item)?.let { client?.isFavorite(it) } == true
    } catch (e: IOException) {
        false
    }

    override fun setFavorite(item: LibraryItem, on: Boolean) {
        val lms = client ?: return
        viewModelScope.launch {
            val message = try {
                lms.setFavorite(item, on)
                if (on) "Added to favorites" else "Removed ${item.title} from favorites"
            } catch (e: IOException) {
                AppLog.w(TAG, "Favorites command failed", e)
                "Could not do that: ${e.message}"
            }
            _state.update { it.copy(libraryMessage = message) }
        }
    }

    override fun rateLibraryTrack(track: LibraryItem, stars: Int) = libraryCommand("Rating a track") { lms, player ->
        lms.rate(player, track.id, stars)
        fun rated(items: List<LibraryItem>) = items.map { if (it.kind == LibraryKind.Track && it.id == track.id) it.copy(rating = stars * 20) else it }
        shownLists.entries.forEach { it.setValue(rated(it.value)) }
        _state.update { s ->
            s.copy(libraryItems = s.libraryItems?.let(::rated), searchResults = s.searchResults?.let { it.copy(tracks = rated(it.tracks)) })
        }
        if (stars == 0) "Removed the rating of ${track.title}" else "Rated ${track.title} $stars ${if (stars == 1) "star" else "stars"}"
    }

    override fun queueItems(items: List<LibraryItem>, play: Boolean, shuffle: Boolean) {
        val plural = when (items.firstOrNull()?.kind) {
            LibraryKind.Track -> "tracks"
            LibraryKind.Album -> "albums"
            LibraryKind.Artist -> "artists"
            LibraryKind.Playlist -> "playlists"
            else -> "items"
        }
        val what = if (items.size == 1) items.first().title else "${items.size} $plural"
        if (state.value.isOffline || client == null) {
            val onPhone = items.mapNotNull(::downloadedTracks).flatten()
            if (onPhone.isEmpty()) {
                _state.update { it.copy(libraryMessage = "$what: not on this phone") }
                return
            }
            if (!state.value.isOffline) openOffline()
            if (play) app.offlinePlayer.play(if (shuffle) onPhone.shuffled() else onPhone) else app.offlinePlayer.add(onPhone)
            _state.update { it.copy(libraryMessage = if (play) "Playing $what on this phone" else "Added $what to the queue") }
            return
        }
        libraryCommand("Queueing $what") { lms, player ->
            if (items.all { it.kind == LibraryKind.Track }) lms.queueTracks(player, items.map { it.id }, play, shuffle)
            else lms.queueInTurn(player, items, play, shuffle)
            if (play) "Playing $what" else "Added $what to the queue"
        }
    }

    override fun removeFromPlaylist(playlist: LibraryItem, tracks: Map<Int, LibraryItem>) = libraryCommand("Removing from a playlist") { lms, _ ->
        try {
            lms.removeFromPlaylist(playlist.id, tracks.mapValues { it.value.id })
        } finally {
            // Also when it failed: the list on show may be an old one.
            if (isShowing(LibraryView.PlaylistTracks(playlist))) loadLibrary(LibraryView.PlaylistTracks(playlist))
        }
        "Removed ${if (tracks.size == 1) tracks.values.first().title else "${tracks.size} tracks"} from ${playlist.title}"
    }

    override fun queueRandomRelease(of: LibraryItem) {
        val filters = artistFilters(state.value.libraryStack.lastOrNull()).takeIf { of.kind == LibraryKind.Artist }.orEmpty()
        libraryCommand("Queueing a random release") { lms, player ->
            lms.queueRandomRelease(player, of, filters)?.let { "Added $it to the queue" } ?: "No releases found"
        }
    }

    override fun renamePlaylist(playlist: LibraryItem, name: String) = playlistCommand("Renaming a playlist") { lms ->
        lms.renamePlaylist(playlist.id, name)
        "Renamed ${playlist.title} to $name"
    }

    override fun sortPlaylist(playlist: LibraryItem, by: QueueSort, single: Boolean) = playlistCommand("Sorting a playlist") { lms ->
        lms.sortPlaylist(playlist.id, by, single)
        "Sorted ${playlist.title}"
    }

    override fun removePlaylistDuplicates(playlist: LibraryItem) = playlistCommand("Removing duplicates from a playlist") { lms ->
        val gone = lms.removePlaylistDuplicates(playlist.id)
        if (gone == 0) "No duplicates found" else "Removed $gone ${if (gone == 1) "duplicate" else "duplicates"} from ${playlist.title}"
    }

    override fun deletePlaylists(playlists: List<LibraryItem>) = playlistCommand("Deleting playlists") { lms ->
        playlists.forEach { lms.deletePlaylist(it.id) }
        "Deleted ${playlists.singleOrNull()?.title ?: "${playlists.size} playlists"}"
    }

    /** Changes saved playlists, then loads the list on show again, also when it failed halfway. */
    private fun playlistCommand(what: String, block: suspend (LmsClient) -> String) = libraryCommand(what) { lms, _ ->
        val view = state.value.libraryStack.lastOrNull()
        try {
            block(lms)
        } finally {
            if (view != null && isShowing(view)) loadLibrary(view)
        }
    }

    /** Runs [block] for the selected player, and shows the message it returns or why it failed. */
    private fun libraryCommand(what: String, block: suspend (LmsClient, String) -> String) {
        val lms = client ?: return
        val id = state.value.selectedPlayerId ?: return
        viewModelScope.launch {
            val message = try {
                AppLog.i(TAG, what)
                block(lms, id).also { fetchStatus(id) }
            } catch (e: IOException) {
                AppLog.w(TAG, "$what failed", e)
                "Could not do that: ${e.message}"
            }
            _state.update { it.copy(libraryMessage = message) }
        }
    }

    /** An artist opened from a list inside a genre or a role keeps that filter for its albums, as lms-material. */
    private fun artistFilters(view: LibraryView?): List<String> =
        (view as? LibraryView.Query)?.query?.params.orEmpty().filter { p ->
            p.startsWith("genre_id:") || p.startsWith("year:") || p.startsWith("role_id:")
        }

    /** A downloaded playlist or album plays offline from [track] on; false when it isn't on the phone. */
    private fun playDownloaded(list: LibraryItem, track: LibraryItem): Boolean {
        val c = app.offline.catalog.value
        val collection = list.offlineKind()?.let { c.collection(it, list.id) } ?: return false
        val tracks = c.playable(collection)
        val start = tracks.indexOfFirst { it.id == track.id }
        if (start < 0) return false
        if (!state.value.isOffline) openOffline()
        app.offlinePlayer.play(tracks, start)
        _state.update { it.copy(libraryMessage = "Playing ${track.title} on this phone") }
        return true
    }

    override fun queueLibraryItem(item: LibraryItem, action: QueueAction) {
        if (state.value.isOffline || client == null) {
            val tracks = downloadedTracks(item)
            if (tracks == null) {
                _state.update { it.copy(libraryMessage = "${item.title} is not on this phone") }
                return
            }
            if (!state.value.isOffline) openOffline()
            when (action) {
                QueueAction.Play -> app.offlinePlayer.play(tracks)
                QueueAction.Add -> app.offlinePlayer.add(tracks)
                QueueAction.PlayNext -> app.offlinePlayer.playNext(tracks)
            }
            val msg = when (action) {
                QueueAction.Play -> "Playing ${item.title} on this phone"
                QueueAction.Add -> "Added ${item.title} to the queue"
                QueueAction.PlayNext -> "${item.title} plays next"
            }
            _state.update { it.copy(libraryMessage = msg) }
            return
        }
        val lms = client ?: return
        val id = state.value.selectedPlayerId ?: return
        viewModelScope.launch {
            try {
                AppLog.i(TAG, "Queueing one ${item.kind}: $action")
                lms.queueItem(id, item, action)
                val msg = when (action) {
                    QueueAction.Play -> "Playing ${item.title}"
                    QueueAction.Add -> "Added ${item.title} to the queue"
                    QueueAction.PlayNext -> "${item.title} plays next"
                }
                _state.update { it.copy(libraryMessage = msg) }
                fetchStatus(id)
            } catch (e: IOException) {
                AppLog.w(TAG, "Queueing failed", e)
                _state.update { it.copy(libraryMessage = "Could not do that: ${e.message}") }
            }
        }
    }

    private fun loadLibrary(view: LibraryView) {
        when (view) {
            LibraryView.Downloads -> {
                _state.update { it.copy(libraryItems = OfflineUi.collections(app.offline.catalog.value)) }
                return
            }
            is LibraryView.Downloaded -> {
                val c = app.offline.catalog.value
                val items = c.collection(view.kind, view.item.id)?.let { OfflineUi.tracks(c, it) }.orEmpty()
                _state.update { it.copy(libraryItems = items) }
                return
            }
            else -> Unit
        }
        val lms = client ?: return
        viewModelScope.launch {
            if (state.value.groupDiscs == null) launch {
                runCatching { lms.groupDiscs() }.onSuccess { v -> _state.update { it.copy(groupDiscs = v) } }
            }
            // Home and My Music offer "Change library" once the server is known to have one.
            if (state.value.libraries == null && (view == LibraryView.Home || view is LibraryView.MyMusic)) launch { loadVirtualLibraries(lms) }
            if (view is LibraryView.AdvancedSearchResults) {
                try {
                    val results = lms.advancedSearch(view.query)
                    if (isShowing(view)) _state.update { it.copy(searchResults = results) }
                } catch (e: IOException) {
                    AppLog.w(TAG, "Advanced search failed", e)
                    _state.update { it.copy(searchResults = SearchResults(emptyList(), emptyList(), emptyList()), libraryMessage = "Could not search: ${e.message}") }
                }
                return@launch
            }
            if (view is LibraryView.Search) {
                try {
                    val works = try {
                        lms.searchWorks(view.term, 500)
                    } catch (e: IOException) {
                        emptyList() // LMS 8 has no works.
                    }
                    val found = lms.search(view.term, perKind = 500).copy(works = works)
                    if (isShowing(view)) _state.update { it.copy(searchResults = found) }
                } catch (e: IOException) {
                    AppLog.w(TAG, "Library request failed", e)
                    _state.update { it.copy(libraryItems = emptyList(), libraryMessage = "Could not load: ${e.message}") }
                }
                return@launch
            }
            if (view is LibraryView.MyMusic) {
                fetchBrowseModes(lms)
                return@launch
            }
            if (view is LibraryView.Menu) {
                loadMenu(lms, view)
                return@launch
            }
            if (view == LibraryView.RandomMixes) {
                try {
                    val mixes = lms.savedMixes()
                    if (isShowing(view)) _state.update { it.copy(savedMixes = mixes) }
                } catch (e: IOException) {
                    AppLog.w(TAG, "Random mixes request failed", e)
                    _state.update { it.copy(savedMixes = emptyList(), libraryMessage = "Could not load: ${e.message}") }
                }
                return@launch
            }
            if (view == LibraryView.Extras) {
                try {
                    val extras = lms.extras().sortedBy { it.title.lowercase() }
                    if (isShowing(view)) _state.update { it.copy(extras = extras) }
                } catch (e: IOException) {
                    AppLog.w(TAG, "Extras request failed", e)
                    _state.update { it.copy(extras = emptyList(), libraryMessage = "Could not load: ${e.message}") }
                }
                return@launch
            }
            if (view is LibraryView.Category && view.category == BrowseCategory.RandomReleases) {
                loadRandomReleases(lms, view)
                return@launch
            }
            val key = libraryKey(view) ?: return@launch
            // Show the list stored on the phone at once; the server's answer replaces it if it changed.
            val stored = withContext(Dispatchers.IO) { libraryCache.get(key) }
            if (stored != null) showLibrary(view, stored)
            try {
                val fresh = when (view) {
                    LibraryView.Home -> lms.browse(BrowseCategory.NewMusic, count = 25).items
                    is LibraryView.Category -> lms.browse(view.category).items
                    is LibraryView.WorkAlbums -> lms.workAlbums(view.work).items
                    is LibraryView.Albums -> lms.albums(view.artistId, filters = view.filters).items
                    is LibraryView.Query -> lms.query(view.query).items
                    is LibraryView.Tracks -> lms.albumTracks(view.album.id).items
                    LibraryView.Playlists -> lms.playlists().items
                    is LibraryView.PlaylistTracks -> lms.playlistTracks(view.playlist.id).items
                    else -> return@launch
                }
                val changed = withContext(Dispatchers.IO) { libraryCache.put(key, fresh) }
                if (changed || stored == null) showLibrary(view, fresh)
            } catch (e: IOException) {
                AppLog.w(TAG, "Library request failed", e)
                if (stored == null) {
                    _state.update { it.copy(libraryItems = emptyList(), libraryMessage = "Could not load: ${e.message}") }
                } else if (isShowing(view)) {
                    _state.update { it.copy(libraryMessage = "The server can't be reached: showing the list saved on this phone.") }
                }
            }
        }
    }

    // --- Radio, Favorites, Apps: LMS's SlimBrowse menus, as lms-material browses them --------------

    private suspend fun loadMenu(lms: LmsClient, view: LibraryView.Menu) {
        try {
            val page = lms.slimBrowse(state.value.selectedPlayerId, view.command, count = BROWSE_PAGE)
            if (isShowing(view)) {
                shownPages[view] = page
                _state.update { it.copy(browsePage = page) }
            }
        } catch (e: IOException) {
            AppLog.w(TAG, "Browse request failed", e)
            if (isShowing(view)) {
                _state.update { it.copy(browsePage = SbPage(emptyList(), 0), libraryMessage = "Could not load: ${e.message}") }
            }
        }
    }

    /**
     * An item of a SlimBrowse list tapped, as lms-material's click: open what it leads to, play it
     * when that is all it does, or run it and show what LMS asks for next. [term] fills a search.
     */
    override fun browseTap(item: SbItem, term: String?) {
        val page = state.value.browsePage ?: return
        if (item.isHeader || (item.isText && item.actions["go"] == null)) return
        if (item.goAction == "play" || item.goAction == "playControl") return browseRun(item, SbVerb.Play)
        // A station or track with nothing below it: tapping plays it.
        if ((item.isAudio || item.type == "audio") && !item.hasItems && SlimBrowse.offers(item, SbVerb.Play, page.base)) {
            return browseRun(item, SbVerb.Play)
        }
        val go = SlimBrowse.command(item, SbVerb.Go, page.base, term)
        when {
            go == null -> if (item.isPlayable) browseRun(item, SbVerb.Play)
            // A command that does something rather than list: run it, then follow nextWindow.
            go.nextWindow != null || item.actions["do"] != null -> runCommand(go, item.title)
            else -> libraryOpen(LibraryView.Menu(if (term != null) "${item.title}: $term" else item.title, go))
        }
    }

    /** Play, Play next, Add or More for a SlimBrowse item, from its menu. */
    override fun browseRun(item: SbItem, verb: SbVerb) {
        val page = state.value.browsePage ?: return
        val command = SlimBrowse.command(item, verb, page.base) ?: return
        if (verb == SbVerb.More) {
            libraryOpen(LibraryView.Menu(item.title, command))
            return
        }
        val done = when (verb) {
            SbVerb.Play -> "Playing ${item.title}"
            SbVerb.PlayNext -> "${item.title} plays next"
            SbVerb.Add -> "Added ${item.title} to the queue"
            else -> null
        }
        runCommand(command, done)
    }

    private fun runCommand(command: SbCommand, done: String?) {
        val lms = client ?: return
        val id = state.value.selectedPlayerId
        viewModelScope.launch {
            try {
                lms.slimRun(id, command)
                when (command.nextWindow) {
                    "parent" -> libraryBack()
                    "grandparent" -> { libraryBack(); libraryBack() }
                    "refresh", "refreshOrigin" -> libraryRefresh()
                    "nowPlaying" -> showNowPlaying()
                    "home" -> openLibrary()
                    else -> if (done != null) _state.update { it.copy(libraryMessage = done) }
                }
                id?.let { fetchStatus(it) }
            } catch (e: IOException) {
                AppLog.w(TAG, "Browse command failed", e)
                _state.update { it.copy(libraryMessage = "Could not do that: ${e.message}") }
            }
        }
    }

    /** lms-material's Add to favorites / Remove from favorites. */
    override fun browseFavorite(item: SbItem, add: Boolean) {
        val lms = client ?: return
        viewModelScope.launch {
            try {
                if (add) {
                    val added = lms.addFavorite(item)
                    _state.update { it.copy(libraryMessage = if (added) "Added to favorites" else "Already in favorites") }
                } else {
                    lms.deleteFavorite(item.favoriteId ?: return@launch)
                    _state.update { it.copy(libraryMessage = "Removed ${item.title} from favorites") }
                    libraryRefresh()
                }
            } catch (e: IOException) {
                AppLog.w(TAG, "Favorites command failed", e)
                _state.update { it.copy(libraryMessage = "Could not do that: ${e.message}") }
            }
        }
    }

    override fun browseImageUrl(icon: String?, size: Int): String? =
        state.value.endpoint?.let { SlimBrowse.imageUrl(it, icon, size) }

    /** An Extras page, in the app's dressed web view, for the selected player (as lms-material). */
    override fun openExtra(page: ExtraPage) {
        val cfg = state.value.endpoint ?: return
        val player = state.value.selectedPlayerId
        val path = page.url.removePrefix("/")
        val join = when {
            player == null -> ""
            path.endsWith("?") || path.endsWith("&") -> ""
            path.contains('?') -> "&"
            else -> "?"
        }
        val url = cfg.baseUrl + path + if (player != null) join + "player=" + java.net.URLEncoder.encode(player, "UTF-8") else ""
        val title = listOfNotNull(page.title, state.value.status?.players?.firstOrNull { it.id == player }?.name).joinToString(" · ")
        _state.update {
            it.copy(webSettings = WebSettingsPage(url, url, title, it.screen, isPlayer = false, kind = "extra"), screen = Screen.WebSettings)
        }
    }

    /** What each page in the Browse history showed, for Back. */
    private val shownLists = mutableMapOf<LibraryView, List<LibraryItem>>()
    private val shownPages = mutableMapOf<LibraryView, SbPage>()

    /** Library lists stored on the phone, per server; cleared when the server rescans its library. */
    private val libraryCache by lazy { LibraryCache(java.io.File(app.cacheDir, "library")) }

    /** Where [view]'s list is stored; null for lists that aren't stored. */
    private fun libraryKey(view: LibraryView): String? {
        val server = state.value.server ?: return null
        val name = when (view) {
            LibraryView.Home -> "home-new"
            is LibraryView.Category -> "category:${view.category.name}"
            is LibraryView.WorkAlbums -> "work:${view.work.id}:${view.work.composerId}"
            is LibraryView.Albums -> "albums:${view.artistId}:${view.filters.joinToString(",")}"
            is LibraryView.Query -> "query:${view.query.command}:${view.query.params.joinToString(",")}"
            is LibraryView.Tracks -> "tracks:${view.album.id}"
            LibraryView.Playlists -> "playlists"
            is LibraryView.PlaylistTracks -> "playlist:${view.playlist.id}"
            else -> return null
        }
        return "${storeKey(server)}|$name"
    }

    /** Lists are stored per server and per virtual library. */
    private fun storeKey(server: ServerConfig): String {
        val lib = state.value.libraryId
        return "${server.host}:${server.port}" + if (lib in VirtualLibraries.ALL_IDS) "" else "@lib$lib"
    }

    private fun isShowing(view: LibraryView) = view == LibraryView.Home || state.value.libraryStack.lastOrNull() == view

    private fun showLibrary(view: LibraryView, items: List<LibraryItem>) {
        if (!isShowing(view)) return
        if (view != LibraryView.Home) shownLists[view] = items
        _state.update {
            if (view == LibraryView.Home) it.copy(newMusic = items) else it.copy(libraryItems = items)
        }
    }

    /**
     * Random Releases, lms-material's most-used list: a random set can't be refreshed in place, so
     * the next set is fetched in the background and stored. Opening the list shows it at once.
     */
    private suspend fun loadRandomReleases(lms: LmsClient, view: LibraryView.Category) {
        val server = state.value.server ?: return
        val key = "${storeKey(server)}|random-next"
        val ready = withContext(Dispatchers.IO) { libraryCache.get(key) }
        try {
            if (ready != null) {
                showLibrary(view, ready)
            } else {
                showLibrary(view, lms.browse(view.category).items)
            }
            val next = lms.browse(view.category).items
            withContext(Dispatchers.IO) { libraryCache.put(key, next) }
        } catch (e: IOException) {
            AppLog.w(TAG, "Random Releases request failed", e)
            if (ready == null) {
                _state.update { it.copy(libraryItems = emptyList(), libraryMessage = "Could not load: ${e.message}") }
            } else {
                // Shown once; the next visit fetches a new set.
                withContext(Dispatchers.IO) { libraryCache.remove(key) }
            }
        }
    }

    override fun coverUrl(item: LibraryItem, size: Int): String? {
        app.offline.coverUrl(item.artworkId)?.let { return it }
        val cfg = state.value.endpoint ?: return null
        val art = item.artworkId ?: return null
        return io.github.bakker.lyrion.core.rpc.Library.coverUrl(cfg, art, size)
    }

    override fun togglePlay() {
        if (offline { it.togglePlay() }) return
        val mode = state.value.playerStatus?.mode ?: return
        command { playPause(it, mode) }
    }

    override fun skipNext() {
        if (!offline { it.next() }) command { next(it) }
    }

    override fun skipPrevious() {
        if (!offline { it.previous() }) command { previous(it) }
    }

    override fun seekTo(seconds: Double) {
        if (!offline { it.seekTo(seconds) }) command { seek(it, seconds) }
    }
    fun changeVolume(volume: Int) = command { setVolume(it, volume) }
    fun toggleMute() {
        val muted = state.value.playerStatus?.isMuted ?: return
        command { setMuted(it, !muted) }
    }
    fun togglePower() {
        val on = state.value.playerStatus?.isPoweredOn ?: return
        command { setPower(it, !on) }
    }

    /**
     * The power button in the player list, as in lms-material. Shows the new state at once; the
     * server's own update follows. A player synced with others leaves the group's playback, but the
     * others keep playing unless they are set to "Power off/on with group" (Synchronize Power).
     */
    override fun togglePlayerPower(playerId: String) {
        val lms = client ?: return
        val player = state.value.status?.players?.firstOrNull { it.id == playerId } ?: return
        val on = !player.isPoweredOn
        _state.update { s ->
            s.copy(
                status = s.status?.copy(
                    players = s.status.players.map {
                        if (it.id == playerId) it.copy(isPoweredOn = on, isPlaying = it.isPlaying && on) else it
                    },
                ),
            )
        }
        viewModelScope.launch {
            try {
                lms.setPower(playerId, on)
                if (playerId == state.value.selectedPlayerId) fetchStatus(playerId)
            } catch (e: IOException) {
                AppLog.w(TAG, "Power command failed", e)
                _state.update { it.copy(error = "Could not switch ${player.name} ${if (on) "on" else "off"}: ${e.message}") }
            }
            // Synced players may follow (Synchronize Power): show their new state too.
            runCatching { lms.serverStatus() }.getOrNull()?.let { status -> _state.update { it.copy(status = status) } }
        }
    }

    /** Switches every connected player on or off, from the drawer's All players menu. */
    override fun setAllPlayersPower(on: Boolean) {
        val lms = client ?: return
        val players = state.value.status?.players.orEmpty().filter { it.isConnected && it.canPowerOff && it.isPoweredOn != on }
        if (players.isEmpty()) return
        val ids = players.map { it.id }.toSet()
        _state.update { s ->
            s.copy(
                status = s.status?.copy(
                    players = s.status.players.map {
                        if (it.id in ids) it.copy(isPoweredOn = on, isPlaying = it.isPlaying && on) else it
                    },
                ),
            )
        }
        viewModelScope.launch {
            val failed = players.filter { player ->
                runCatching { lms.setPower(player.id, on) }
                    .onFailure { AppLog.w(TAG, "Power command failed for ${player.name}", it) }
                    .isFailure
            }
            if (failed.isNotEmpty()) {
                _state.update {
                    it.copy(error = "Could not switch ${failed.joinToString { p -> p.name }} ${if (on) "on" else "off"}.")
                }
            }
            state.value.selectedPlayerId?.let { if (it in ids) fetchStatus(it) }
            runCatching { lms.serverStatus() }.getOrNull()?.let { status -> _state.update { it.copy(status = status) } }
        }
    }

    /** Sets (or with 0 cancels) the sleep timer on every connected player, from the All players menu. */
    override fun sleepAllPlayers(seconds: Int) {
        val lms = client ?: return
        val players = state.value.status?.players.orEmpty().filter { it.isConnected }
        viewModelScope.launch {
            val failed = players.filter { player ->
                runCatching { lms.setSleep(player.id, seconds) }
                    .onFailure { AppLog.w(TAG, "Sleep command failed for ${player.name}", it) }
                    .isFailure
            }
            if (failed.isNotEmpty()) {
                _state.update { it.copy(error = "Could not set the sleep timer on ${failed.joinToString { p -> p.name }}.") }
            }
        }
    }

    // --- Manage players (lms-material's player manager) -------------------------------------------

    private var pageJob: Job? = null

    override fun openManagePlayers() {
        _state.update { it.copy(screen = Screen.ManagePlayers, pageReturn = returnScreen(it), managedPlayers = null) }
        pageJob?.cancel()
        pageJob = viewModelScope.launch {
            // Kept up to date while shown, as lms-material's dialog follows the server.
            while (state.value.screen == Screen.ManagePlayers) {
                refreshManagedPlayers()
                delay(2_000)
            }
        }
    }

    override fun closePage() {
        pageJob?.cancel()
        _state.update { it.copy(screen = it.pageReturn, managedPlayers = null, information = null) }
    }

    /** Where a page opened from the drawer goes back to: the player view it was opened over. */
    private fun returnScreen(s: UiState): Screen =
        if (s.screen in PLAYER_SCREENS) s.screen else if (s.screen == Screen.ManagePlayers || s.screen == Screen.Information) s.pageReturn else Screen.NowPlaying

    private suspend fun refreshManagedPlayers() {
        val lms = client ?: return
        try {
            val status = lms.serverStatus()
            val rows = lms.managedPlayers(status.players)
            _state.update { it.copy(status = status, managedPlayers = rows.takeIf { _ -> it.screen == Screen.ManagePlayers }) }
        } catch (e: IOException) {
            AppLog.w(TAG, "Manage players refresh failed", e)
            if (state.value.managedPlayers == null) _state.update { it.copy(managedPlayers = emptyList()) }
        }
    }

    /** A player command from Manage players, then the list again. */
    private fun managed(block: suspend LmsClient.() -> Unit) {
        val lms = client ?: return
        viewModelScope.launch {
            try {
                lms.block()
            } catch (e: IOException) {
                AppLog.w(TAG, "Manage players command failed", e)
                _state.update { it.copy(error = "Could not do that: ${e.message}") }
            }
            refreshManagedPlayers()
            state.value.selectedPlayerId?.let { runCatching { fetchStatus(it) } }
        }
    }

    private fun updateManaged(id: String, change: (PlayerStatus) -> PlayerStatus) = _state.update { s ->
        s.copy(managedPlayers = s.managedPlayers?.map { row -> row.status?.takeIf { row.id == id }?.let { row.copy(status = change(it)) } ?: row })
    }

    /** Tapping a player's name makes it the current one, as lms-material's setActive. */
    override fun managedSelect(playerId: String) {
        pageJob?.cancel()
        _state.update { it.copy(screen = it.pageReturn, managedPlayers = null) }
        openPlayer(playerId)
    }

    override fun managedPlayPause(row: ManagedPlayer) {
        val mode = row.status?.mode ?: return
        updateManaged(row.id) { it.copy(mode = if (mode == PlayMode.Play) PlayMode.Pause else PlayMode.Play) }
        managed { playPause(row.id, mode) }
    }

    override fun managedSkip(row: ManagedPlayer, forward: Boolean) = managed { if (forward) next(row.id) else previous(row.id) }

    override fun managedVolume(row: ManagedPlayer, volume: Int) {
        updateManaged(row.id) { it.copy(volume = volume, isMuted = false) }
        managed { setVolume(row.id, volume) }
    }

    override fun managedMute(row: ManagedPlayer) {
        val muted = row.status?.isMuted ?: return
        updateManaged(row.id) { it.copy(isMuted = !muted) }
        managed { setMuted(row.id, !muted) }
    }

    override fun managedPower(row: ManagedPlayer, on: Boolean) = managed { setPower(row.id, on) }

    override fun managedSleep(row: ManagedPlayer, seconds: Int) = managed { setSleep(row.id, seconds) }

    /** lms-material's Synchronise dialog: the checked players join [row]'s group, the others leave it. */
    override fun managedSync(row: ManagedPlayer, members: Set<String>) {
        val current = state.value.managedPlayers.orEmpty().filter { it.id != row.id && it.master == row.master }.map { it.id }.toSet()
        managed {
            (members - current).forEach { syncWith(row.id, it) }
            (current - members).forEach { unsync(it) }
        }
    }

    /** The link icon of a synced player: take it out of its group. */
    override fun managedUnsync(row: ManagedPlayer) = managed { unsync(row.id) }

    override fun managedSettings(row: ManagedPlayer) {
        pageJob?.cancel()
        if (row.id != state.value.selectedPlayerId) openPlayer(row.id)
        openPlayerSettings()
    }

    /** All players: Clear queue, as lms-material's player manager menu. */
    override fun clearAllQueues() = managed { toAllPlayers(state.value.status?.players.orEmpty(), "playlist", "clear") }

    // --- Information (lms-material's) ------------------------------------------------------------

    override fun openInformation() {
        _state.update { it.copy(screen = Screen.Information, pageReturn = returnScreen(it), information = null) }
        pageJob?.cancel()
        pageJob = viewModelScope.launch {
            while (state.value.screen == Screen.Information) {
                refreshInformation()
                // lms-material reads the server every 6 s (every third 2 s tick) while it shows.
                delay(6_000)
            }
        }
    }

    private suspend fun refreshInformation() {
        val lms = client ?: return
        try {
            val info = lms.serverInformation()
            if (state.value.screen == Screen.Information) _state.update { it.copy(information = info) }
        } catch (e: IOException) {
            AppLog.w(TAG, "Information refresh failed", e)
            if (state.value.information == null) _state.update { it.copy(information = ServerInformation()) }
        }
    }

    override fun startRescan(scan: ScanType) {
        val lms = client ?: return
        viewModelScope.launch {
            runCatching { lms.rescan(scan) }.onFailure { AppLog.w(TAG, "Rescan failed", it) }
            refreshInformation()
        }
    }

    override fun installPluginUpdates() {
        val lms = client ?: return
        val updates = state.value.information?.pluginUpdates.orEmpty()
        if (updates.isEmpty()) return
        viewModelScope.launch {
            runCatching { lms.updatePlugins(updates) }.onFailure { AppLog.w(TAG, "Plugin update failed", it) }
            refreshInformation()
        }
    }

    override fun restartLms() {
        val lms = client ?: return
        viewModelScope.launch {
            lms.restartServer()
            _state.update { it.copy(error = "The server is restarting.") }
        }
    }

    override fun infoPlayerSettings(playerId: String) {
        pageJob?.cancel()
        if (playerId != state.value.selectedPlayerId) openPlayer(playerId)
        openPlayerSettings()
    }

    /** lms-material's Manage plugins: the server's plugin settings page, dressed like the others. */
    override fun openPluginSettings() {
        val cfg = state.value.endpoint ?: return
        val url = cfg.baseUrl + "material/plugins/Extensions/settings/basic.html"
        val fallback = cfg.baseUrl + "Classic/plugins/Extensions/settings/basic.html"
        pageJob?.cancel()
        _state.update {
            it.copy(webSettings = WebSettingsPage(url, fallback, "Manage plugins", it.pageReturn, isPlayer = false), screen = Screen.WebSettings)
        }
    }

    /** Basic-auth header for artwork requests when the server is password-protected. */
    override fun artworkAuthHeader(): String? {
        val cfg = state.value.server ?: return null
        val user = cfg.username
        return if (user.isNullOrEmpty()) null else okhttp3.Credentials.basic(user, cfg.password.orEmpty())
    }

    override fun onCleared() {
        stopPolling()
        serverJob?.cancel()
    }

    private companion object {
        const val TAG = "Main"
        /** Items fetched per SlimBrowse list, as lms-material's first batch. */
        const val BROWSE_PAGE = 200
    }
}
