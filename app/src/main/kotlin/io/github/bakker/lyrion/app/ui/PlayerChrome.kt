/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package io.github.bakker.lyrion.app.ui

import android.graphics.Bitmap
import android.os.Build
import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.crossfade
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import io.github.bakker.lyrion.app.R
import io.github.bakker.lyrion.core.art.CoverColours
import io.github.bakker.lyrion.core.model.PlayMode
import io.github.bakker.lyrion.core.model.Player
import io.github.bakker.lyrion.core.model.Track
import io.github.bakker.lyrion.core.rpc.AdvancedSearch
import io.github.bakker.lyrion.core.rpc.Pin
import io.github.bakker.lyrion.core.rpc.RandomMixSettings
import io.github.bakker.lyrion.core.rpc.LibraryItem
import io.github.bakker.lyrion.core.rpc.QueueAction
import io.github.bakker.lyrion.core.rpc.QueueItem
import io.github.bakker.lyrion.core.rpc.QueueRemove
import io.github.bakker.lyrion.core.rpc.QueueSort
import io.github.bakker.lyrion.core.rpc.QueueTransfer
import io.github.bakker.lyrion.core.ui.ColourUsage
import io.github.bakker.lyrion.core.ui.InterfaceSettings
import io.github.bakker.lyrion.core.ui.NowPlayingBar
import io.github.bakker.lyrion.core.ui.adjustVolume
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import io.github.bakker.lyrion.core.rpc.ExtraPage
import io.github.bakker.lyrion.core.rpc.SbItem
import io.github.bakker.lyrion.core.rpc.SbVerb
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * What the player screens (Now Playing, Browse, Queue, track info) can ask for. MainViewModel
 * implements it; screenshot tests use a stand-in.
 */
interface PlayerUi {
    fun togglePlay()
    fun skipPrevious()
    fun skipNext()
    fun cycleRepeat()
    fun cycleShuffle()
    fun seekTo(seconds: Double)
    fun repeatState(s: UiState): RepeatState

    fun showNowPlaying()
    fun openLibrary()
    fun openQueue()
    fun openTrackInfo()
    fun closeTrackInfo()

    fun openPlayer(playerId: String)
    fun togglePlayerPower(playerId: String)
    /** Stores the playing track's rating, 0 (unrated) to 5 stars. */
    fun rateTrack(stars: Int) = Unit

    /** lms-material's own picture for a page without a cover to draw behind it ("Use default backgrounds"). */
    fun defaultBackdrop(kind: Backdrop): String? = null

    fun openVolumes()
    fun setPlayerVolume(playerId: String, volume: Int)
    fun togglePlayerMute(playerId: String)

    /** The drawer's top-bar menu acts on all players, as lms-material's. */
    fun sleepAllPlayers(seconds: Int)
    fun setAllPlayersPower(on: Boolean)

    fun openApplicationSettings()
    fun openInterfaceSettings()
    fun openPlayerSettings()
    fun openServerSettings()
    /** lms-material's Manage players and Information pages, from the drawer. */
    fun openManagePlayers() = Unit
    fun openInformation() = Unit

    fun artworkAuthHeader(): String?
    fun coverUrl(item: LibraryItem, size: Int = 150): String?
    fun trackCoverUrl(track: Track, size: Int = 150): String?

    fun libraryOpen(view: LibraryView)
    fun libraryBack()
    /** Straight back to the page that is [depth] deep (1 = the first), and to Home from any screen. */
    fun libraryBackTo(depth: Int) = Unit
    fun libraryHome() = Unit
    fun libraryRefresh()
    fun libraryTap(item: LibraryItem)
    fun queueLibraryItem(item: LibraryItem, action: QueueAction)

    /** Plays the album or playlist [list] from [track] on. */
    fun playFrom(list: LibraryItem, track: LibraryItem, discOnly: Boolean = false) = Unit

    /** The rest of lms-material's track and album menus, and its toolbar for several selected ones. */
    fun rateLibraryTrack(track: LibraryItem, stars: Int) = Unit
    fun openMore(item: LibraryItem) = Unit
    suspend fun isFavorite(item: LibraryItem): Boolean = false
    fun setFavorite(item: LibraryItem, on: Boolean) = Unit
    /** One release of an artist, genre or year. */
    fun queueRandomRelease(of: LibraryItem) = Unit
    fun renamePlaylist(playlist: LibraryItem, name: String) = Unit
    fun sortPlaylist(playlist: LibraryItem, by: QueueSort, single: Boolean) = Unit
    fun removePlaylistDuplicates(playlist: LibraryItem) = Unit
    fun deletePlaylists(playlists: List<LibraryItem>) = Unit
    /** All of one kind. */
    fun queueItems(items: List<LibraryItem>, play: Boolean, shuffle: Boolean = false) = Unit
    /** [tracks] by their place in the playlist. */
    fun removeFromPlaylist(playlist: LibraryItem, tracks: Map<Int, LibraryItem>) = Unit

    /** Radio, Favorites, Apps and the lists below them (LMS's SlimBrowse menus). */
    fun browseTap(item: SbItem, term: String? = null) = Unit
    fun browseRun(item: SbItem, verb: SbVerb) = Unit
    fun browseFavorite(item: SbItem, add: Boolean) = Unit
    fun browseImageUrl(icon: String?, size: Int = 300): String? = null
    fun openExtra(page: ExtraPage) = Unit

    fun playFromQueue(index: Int)
    fun removeFromQueueAt(index: Int)
    fun moveQueueItem(from: Int, to: Int)
    fun clearWholeQueue()

    /** The rest of lms-material's menu of a queue entry, and its toolbar for several selected ones. */
    fun removeFromQueueWith(entry: QueueItem, what: QueueRemove) = Unit
    fun removeQueueEntries(indexes: Set<Int>) = Unit
    fun moveQueueEntries(indexes: Set<Int>, to: Int) = Unit
    fun openQueueMore(entry: QueueItem) = Unit

    /** The rest of lms-material's queue menu. */
    fun transferQueueTo(playerId: String, how: QueueTransfer) = Unit
    fun sortWholeQueue(by: QueueSort, single: Boolean) = Unit
    fun removeDuplicatesFromQueue() = Unit
    fun addUrlToQueue(url: String, action: QueueAction) = Unit
    fun toggleQueueView() = Unit

    /** Save queue (lms-material's): load what the dialog shows, then save, optionally downloading. */
    fun prepareSaveQueue() = Unit
    fun dismissSaveQueue() = Unit
    fun saveQueueAs(name: String, download: Boolean) = Unit

    /** Add to playlist (lms-material's): load the playlist names, then add to one, new or saved. */
    fun prepareAddToPlaylist(target: PlaylistTarget) = Unit
    fun dismissAddToPlaylist() = Unit
    fun addToPlaylist(name: String) = Unit

    /** Advanced search (lms-material's): [reset] starts with empty fields, as from the search field. */
    fun openAdvancedSearch(reset: Boolean) = Unit
    fun dismissAdvancedSearch() = Unit
    fun advancedSearchSection(section: AdvancedSearch.Section, on: Boolean) = Unit
    fun runAdvancedSearch(query: AdvancedSearch.Query) = Unit

    /** Pinned to Home (lms-material's "Pin to home screen"), kept on the phone. */
    fun pinToHome(pin: Pin) = Unit
    fun isPinned(id: String): Boolean = false
    fun unpinFromHome(id: String) = Unit
    fun renamePin(id: String, title: String) = Unit
    fun playPinnedStation(pin: Pin) = Unit

    /** Virtual libraries (lms-material's "Change library" and "Save as virtual library"). */
    fun openLibraryChooser() = Unit
    fun dismissLibraryChooser() = Unit
    fun selectVirtualLibrary(id: String) = Unit
    fun deleteVirtualLibrary(id: String) = Unit
    fun saveAsVirtualLibrary(name: String) = Unit

    /** Offline: how much of a playlist, album or track is on the phone, and taking it on or off. */
    fun downloadState(item: LibraryItem): DownloadState = DownloadState.None
    fun download(item: LibraryItem) = Unit
    fun removeDownload(item: LibraryItem) = Unit

    /** Try the server again, from the offline player's "not reachable" bar. */
    fun retryServer() = Unit

    /**
     * lms-material's Random Mix dialog: [control] for the player's own mix (Start and Stop, as the
     * Repeat button opens it while a mix runs); otherwise a saved mix by [name], or a new one.
     */
    fun openRandomMix(name: String?, control: Boolean) = Unit
    fun dismissRandomMix() = Unit
    fun randomMixAllOptions(on: Boolean) = Unit
    fun startRandomMix(settings: RandomMixSettings) = Unit
    fun stopRandomMix() = Unit
    fun saveRandomMix(name: String, settings: RandomMixSettings) = Unit
    fun playSavedMix(name: String) = Unit
    fun deleteSavedMix(name: String) = Unit
}

/** The playing track's cover and the colours taken from it. */
@Immutable
data class CoverArt(val image: ImageBitmap, val colours: CoverColours?)

/** Loads the cover at [url] once per track, keeping the previous one until the new one is in. */
@Composable
fun rememberCover(url: String?, authHeader: String?): CoverArt? {
    val context = LocalContext.current
    var art by remember { mutableStateOf<CoverArt?>(null) }
    if (LocalInspectionMode.current) return art
    LaunchedEffect(url, authHeader) {
        if (url == null) {
            art = null
            return@LaunchedEffect
        }
        val request = ImageRequest.Builder(context).data(url).allowHardware(false).apply {
            if (authHeader != null) httpHeaders(NetworkHeaders.Builder().set("Authorization", authHeader).build())
        }.build()
        val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult
        val bitmap = result?.image?.toBitmap()
        art = bitmap?.let { CoverArt(it.asImageBitmap(), coverColours(it)) }
    }
    return art
}

/** Colours from a 24×24 copy of the cover. */
fun coverColours(bitmap: Bitmap): CoverColours? {
    val small = Bitmap.createScaledBitmap(bitmap, 24, 24, true)
    val pixels = IntArray(24 * 24)
    small.getPixels(pixels, 0, 24, 0, 0, 24, 24)
    return CoverColours.from(pixels)
}

/**
 * Colours of the player screens: taken from the cover, or the chosen colour. [onBar] is for what is
 * on the top and bottom bars, [subBar] the bar below the top one (never in the toolbars' colour).
 */
@Immutable
data class ChromeColours(
    val bar: Color,
    val accent: Color,
    val backdrop: Color,
    val dark: Boolean,
    val onBar: Color = if (dark) Color.White else Color.Black,
    val subBar: Color = bar,
) {
    val onBarDim: Color get() = onBar.copy(alpha = 0.7f)
}

val LocalChrome = staticCompositionLocalOf { ChromeColours(Color.DarkGray, Color.White, Color.Black, true) }

/** The pages that draw a cover behind them; [file] is lms-material's default picture for it. */
enum class Backdrop(val file: String) { Browse("browse"), Playing("nowplaying"), Queue("queue"), Info("nowplaying") }

private fun InterfaceSettings.draws(kind: Backdrop): Boolean = when (kind) {
    Backdrop.Browse -> browseBackdrop
    Backdrop.Playing -> nowPlayingBackdrop
    Backdrop.Queue -> queueBackdrop
    Backdrop.Info -> infoBackdrop
}

@Composable
fun chromeColours(cover: CoverArt?): ChromeColours {
    val scheme = MaterialTheme.colorScheme
    val settings = LocalInterface.current
    val toolbar = LocalToolbar.current
    val dark = scheme.background.luminance() < 0.5f
    val colours = cover?.colours?.takeIf { settings.colourUsage == ColourUsage.FromCover }
    val plain = scheme.surfaceContainer
    if (colours == null) {
        return ChromeColours(
            bar = toolbar?.bar ?: plain,
            accent = scheme.primary,
            backdrop = scheme.background,
            dark = dark,
            onBar = toolbar?.onBar ?: scheme.onSurface,
            subBar = plain,
        )
    }
    val accent = if (dark) Color(colours.accent) else Color(colours.accent).readableOnLight()
    val tinted = when {
        !settings.tinted -> plain
        dark -> Color(colours.tint)
        else -> lerp(plain, accent, 0.12f)
    }
    // A cover's colour is light in dark mode; a toolbar filled with it is taken down to carry white text.
    val bar = if (toolbar == null) tinted else accent.readableOnLight()
    return ChromeColours(
        bar = bar,
        accent = accent,
        backdrop = if (dark && settings.tinted) Color(colours.tint) else scheme.background,
        dark = dark,
        onBar = if (toolbar == null) scheme.onSurface else onColour(bar),
        subBar = tinted,
    )
}

/**
 * The blurred cover behind the player screens, darkened (or lightened) so text stays readable.
 * Without a cover, [fallbackUrl] (lms-material's default picture for the page) takes its place.
 */
@Composable
fun CoverBackdrop(cover: CoverArt?, fallbackUrl: String? = null, authHeader: String? = null) {
    val scheme = MaterialTheme.colorScheme
    val chrome = LocalChrome.current
    Box(Modifier.fillMaxSize().background(scheme.background)) {
        if (cover == null) {
            CoverImage(fallbackUrl, authHeader, Modifier.fillMaxSize().alpha(if (chrome.dark) 0.55f else 0.35f))
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Image(
                    cover.image,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().blur(60.dp).alpha(if (chrome.dark) 0.55f else 0.35f),
                )
            } else {
                Box(Modifier.fillMaxSize().background(chrome.backdrop.copy(alpha = 0.6f)))
            }
        }
        val veil = scheme.background
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    listOf(veil.copy(alpha = 0.35f), veil.copy(alpha = 0.6f), veil.copy(alpha = 0.45f)),
                ),
            ),
        )
    }
}

enum class PlayerTab { Browse, Playing, Queue }

/** For screenshots: show the shell with its drawer or volume panel open. */
enum class ShellPreview { None, Drawer, Volume }

/**
 * The frame lms-material puts around every player view on a phone: the player drawer, the top bar
 * (menu and player name, clock, volume, info), the cover backdrop, and [bottomBar].
 */
@Composable
fun PlayerShell(
    state: UiState,
    ui: PlayerUi,
    cover: CoverArt?,
    bottomBar: @Composable () -> Unit,
    backdrop: Backdrop,
    preview: ShellPreview = ShellPreview.None,
    content: @Composable ColumnScope.() -> Unit,
) {
    val settings = LocalInterface.current
    val drawer = rememberDrawerState(if (preview == ShellPreview.Drawer) DrawerValue.Open else DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var volumesOpen by remember { mutableStateOf(preview == ShellPreview.Volume) }
    // "Use full screen for background" off: Now Playing's bars keep to the theme, the cover stays between them.
    val full = backdrop != Backdrop.Playing || settings.nowPlayingFull
    val chrome = chromeColours(cover).let {
        if (full || LocalToolbar.current != null) it else it.copy(bar = MaterialTheme.colorScheme.surfaceContainer)
    }
    if (LocalToolbar.current != null) SystemBarIcons(light = chrome.onBar.luminance() < 0.5f, lightNavigation = chrome.onBar.luminance() < 0.5f)
    val picture: @Composable () -> Unit = {
        if (settings.draws(backdrop)) {
            val nothing = state.playerStatus != null && state.artworkUrl == null
            CoverBackdrop(cover, if (nothing && settings.defaultBackdrops) ui.defaultBackdrop(backdrop) else null, ui.artworkAuthHeader())
        } else {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
        }
    }
    CompositionLocalProvider(LocalChrome provides chrome, LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        ModalNavigationDrawer(
            drawerState = drawer,
            drawerContent = {
                PlayerDrawer(state, ui, onClose = { scope.launch { drawer.close() } })
            },
        ) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                if (full) picture()
                Column(Modifier.fillMaxSize()) {
                    PlayerTopBar(
                        state,
                        ui,
                        // Browse and Queue show what plays here when the bar for it is off or has no room for play/pause.
                        bar = settings.nowPlayingBar.takeIf { backdrop == Backdrop.Browse || backdrop == Backdrop.Queue },
                        onMenu = { scope.launch { drawer.open() } },
                        onVolume = {
                            if (!volumesOpen) ui.openVolumes()
                            volumesOpen = !volumesOpen
                        },
                        onInfo = { if (state.screen == Screen.TrackInfo) ui.closeTrackInfo() else ui.openTrackInfo() },
                    )
                    if (state.serverUnreachable) UnreachableBar(state, ui)
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        if (!full) picture()
                        Column(Modifier.fillMaxSize(), content = content)
                        VolumePanel(state, ui, visible = volumesOpen, onDismiss = { volumesOpen = false })
                    }
                    bottomBar()
                }
            }
        }
        // lms-material's Random Mix dialog, over whichever page opened it (Now Playing, Queue, Browse).
        state.randomMix?.let { edit -> key(edit.setup, edit.control) { RandomMixDialog(edit, ui) } }
        state.advancedSearch?.let { edit -> AdvancedSearchDialog(edit, ui) }
        if (state.libraryChooser) VirtualLibraryDialog(state, ui)
        state.addToPlaylist?.let { info ->
            key(info.target) { AddToPlaylistDialog(info, ui::addToPlaylist, ui::dismissAddToPlaylist) }
        }
    }
}

@Composable
private fun PlayerTopBar(
    state: UiState,
    ui: PlayerUi,
    bar: NowPlayingBar?,
    onMenu: () -> Unit,
    onVolume: () -> Unit,
    onInfo: () -> Unit,
) = CompositionLocalProvider(LocalContentColor provides LocalChrome.current.onBar) {
    val playing = state.playerStatus?.currentTrack?.takeIf { bar == NowPlayingBar.None }
    val withPlay = bar == NowPlayingBar.None || bar == NowPlayingBar.Thin
    val clock = LocalInterface.current.clock && playing == null
    val chrome = LocalChrome.current
    val status = state.playerStatus
    val name = status?.playerName ?: state.status?.players?.firstOrNull { it.id == state.selectedPlayerId }?.name ?: ""
    Box(
        Modifier.fillMaxWidth().background(chrome.bar.copy(alpha = 0.92f)).statusBarsPadding().height(56.dp),
    ) {
        Row(
            Modifier.align(Alignment.CenterStart).fillMaxWidth(if (clock) 0.38f else 0.6f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onMenu) { Icon(PlayerIcons.Menu, contentDescription = "Players and settings") }
            Column(Modifier.weight(1f, fill = false)) {
                Text(
                    name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (playing != null) {
                    Text(
                        listOfNotNull(playing.title, playing.artist).joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = chrome.onBarDim,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (status?.isSynced == true) {
                Icon(
                    PlayerIcons.Link,
                    contentDescription = "Synced",
                    tint = chrome.onBarDim,
                    modifier = Modifier.padding(start = 4.dp).size(16.dp),
                )
            }
        }
        if (clock) Clock(Modifier.align(Alignment.Center))
        Row(Modifier.align(Alignment.CenterEnd)) {
            if (withPlay) {
                val on = status?.mode == PlayMode.Play
                IconButton(onClick = ui::togglePlay) {
                    Icon(if (on) PlayerIcons.Pause else PlayerIcons.Play, contentDescription = if (on) "Pause" else "Play")
                }
            }
            // The offline player has no LMS volume or track information; the phone's keys set its volume.
            if (!state.isOffline) IconButton(onClick = onVolume) {
                Icon(
                    volumeIcon(status?.isMuted == true, status?.volume ?: 0),
                    contentDescription = "Volume",
                )
            }
            if (!state.isOffline) IconButton(onClick = onInfo) {
                Icon(
                    PlayerIcons.Info,
                    contentDescription = "Track information",
                    tint = if (state.screen == Screen.TrackInfo && LocalToolbar.current == null) chrome.accent else chrome.onBar,
                )
            }
        }
    }
}

/** Below the top bar while the server is out of reach: what is going on, and a way to try again. */
@Composable
private fun UnreachableBar(state: UiState, ui: PlayerUi) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.95f))
            .padding(start = 16.dp, end = 4.dp).height(44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(PlayerIcons.CloudOff, contentDescription = null, modifier = Modifier.size(18.dp))
        Text(
            if (state.connecting) "Trying to reach the server…" else "Server not reachable · music on this phone",
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 12.dp),
        )
        TextButton(onClick = ui::retryServer, enabled = !state.connecting) { Text("Retry") }
    }
}

/** Time and date in the middle of the top bar, in the phone's 12/24-hour format. */
@Composable
private fun Clock(modifier: Modifier) {
    val context = LocalContext.current
    var now by remember { mutableStateOf(Date()) }
    val still = LocalInspectionMode.current
    LaunchedEffect(Unit) {
        while (!still) {
            now = Date()
            delay(60_000L - System.currentTimeMillis() % 60_000L)
        }
    }
    val time = remember(now) { DateFormat.getTimeFormat(context).format(now) }
    val date = remember(now) {
        val pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEMMMd")
        java.text.SimpleDateFormat(pattern, Locale.getDefault()).format(now)
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(time, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Text(date, style = MaterialTheme.typography.labelSmall, color = LocalChrome.current.onBarDim)
    }
}

/** Volume of every connected player, sliding down from the top bar. */
@Composable
private fun BoxScope.VolumePanel(state: UiState, ui: PlayerUi, visible: Boolean, onDismiss: () -> Unit) {
    AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f))
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        )
    }
    AnimatedVisibility(
        visible,
        enter = slideInVertically { -it },
        exit = slideOutVertically { -it },
        modifier = Modifier.align(Alignment.TopCenter),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp),
            shadowElevation = 8.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(vertical = 8.dp)) {
                val volumes = state.volumes
                when {
                    volumes == null -> Text("Loading…", Modifier.padding(16.dp))
                    volumes.isEmpty() -> Text("No players are connected.", Modifier.padding(16.dp))
                    else -> volumes.forEach { v ->
                        VolumeRow(v, selected = v.playerId == state.selectedPlayerId, ui)
                    }
                }
            }
        }
    }
}

@Composable
private fun VolumeRow(v: PlayerVolume, selected: Boolean, ui: PlayerUi) {
    val chrome = LocalChrome.current
    var dragging by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(v.volume) { if (dragging?.roundToInt() == v.volume) dragging = null }
    val step = LocalInterface.current.volumeStep
    val current = (dragging ?: v.volume.toFloat()).roundToInt()
    // lms-material's volume dialog: Mute in words, and buttons for one volume step on each side of the slider.
    Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                v.name,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) chrome.accent else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (selected) FontWeight.SemiBold else null,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { ui.togglePlayerMute(v.playerId) }, colors = ButtonDefaults.textButtonColors(contentColor = chrome.accent)) {
                Text(if (v.muted) "Unmute" else "Mute")
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!v.fixed) VolumeStep(v, up = false) { ui.setPlayerVolume(v.playerId, adjustVolume(current, up = false, step)) }
            if (v.fixed) {
                Text("Fixed volume", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                ThinSlider(
                    fraction = (dragging ?: v.volume.toFloat()) / 100f,
                    onChange = { dragging = it * 100f },
                    onDone = { dragging?.let { ui.setPlayerVolume(v.playerId, it.roundToInt()) } },
                    description = "Volume of ${v.name}",
                    modifier = Modifier.weight(1f),
                )
                VolumeStep(v, up = true) { ui.setPlayerVolume(v.playerId, adjustVolume(current, up = true, step)) }
                Text(
                    "$current",
                    Modifier.widthIn(min = 28.dp),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun VolumeStep(v: PlayerVolume, up: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            if (v.muted) PlayerIcons.VolumeOff else if (up) PlayerIcons.VolumeUp else LmsIcons.VolumeDown,
            contentDescription = if (up) "${v.name} louder" else "${v.name} softer",
        )
    }
}

/**
 * The bottom of Browse and Queue, as "Mobile layout now-playing bar" says: the now playing bar in
 * place of the tabs, or the tabs with a bar of one line, two lines or none above them.
 */
@Composable
fun BrowseBar(state: UiState, ui: PlayerUi, cover: CoverArt?, current: PlayerTab) {
    val mode = LocalInterface.current.nowPlayingBar
    if (mode == NowPlayingBar.ReplaceNavigation) {
        if (current == PlayerTab.Queue) {
            MiniPlayer(state, ui, cover, LmsIcons.LibraryMusicOutline, "Browse", ui::openLibrary)
        } else {
            MiniPlayer(state, ui, cover, LmsIcons.QueueMusicOutline, "Queue", ui::openQueue)
        }
        return
    }
    Column {
        when (mode) {
            NowPlayingBar.Thick -> MiniPlayer(state, ui, cover, null, "", {})
            NowPlayingBar.Thin -> ThinPlayer(state, ui)
            else -> Unit
        }
        PlayerTabs(current, ui)
    }
}

/** One line: title and artist; play/pause is in the top bar then. */
@Composable
private fun ThinPlayer(state: UiState, ui: PlayerUi) {
    val chrome = LocalChrome.current
    val track = state.playerStatus?.currentTrack
    Text(
        track?.let { listOfNotNull(it.title, it.artist).joinToString(" • ") } ?: "Nothing playing",
        style = MaterialTheme.typography.bodyMedium,
        color = chrome.onBar,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().background(chrome.bar.copy(alpha = 0.95f)).clickable(onClick = ui::showNowPlaying)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

/** Browse · Playing · Queue, as on lms-material's phone Now Playing view. */
@Composable
fun PlayerTabs(current: PlayerTab, ui: PlayerUi) {
    val chrome = LocalChrome.current
    NavigationBar(containerColor = chrome.bar.copy(alpha = 0.92f), tonalElevation = 0.dp) {
        val colours = if (LocalToolbar.current == null) {
            NavigationBarItemDefaults.colors(indicatorColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f))
        } else {
            NavigationBarItemDefaults.colors(
                indicatorColor = chrome.onBar.copy(alpha = 0.2f),
                selectedIconColor = chrome.onBar,
                selectedTextColor = chrome.onBar,
                unselectedIconColor = chrome.onBarDim,
                unselectedTextColor = chrome.onBarDim,
            )
        }
        listOf(
            // lms-material: filled icon for the open tab, outlined for the others (js/constants.js).
            Triple(PlayerTab.Browse, PlayerIcons.LibraryMusic to LmsIcons.LibraryMusicOutline, "Browse"),
            Triple(PlayerTab.Playing, PlayerIcons.MusicNote to LmsIcons.MusicNoteOutline, "Playing"),
            Triple(PlayerTab.Queue, PlayerIcons.QueueMusic to LmsIcons.QueueMusicOutline, "Queue"),
        ).forEach { (tab, icons, label) ->
            val icon = if (current == tab) icons.first else icons.second
            NavigationBarItem(
                selected = current == tab,
                onClick = {
                    when (tab) {
                        PlayerTab.Browse -> ui.openLibrary()
                        PlayerTab.Playing -> ui.showNowPlaying()
                        PlayerTab.Queue -> ui.openQueue()
                    }
                },
                icon = { Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp)) },
                label = { Text(label, fontSize = 11.sp, fontWeight = if (current == tab) FontWeight.SemiBold else null) },
                colors = colours,
            )
        }
    }
}

/**
 * The now playing bar at the bottom of Browse and Queue: cover, title, artist • album artist •
 * album, a button for the other view ([otherIcon]) and play/pause. Tapping it opens Now Playing.
 * Without [otherIcon] it is lms-material's two-line bar, which sits on top of the tabs.
 */
@Composable
fun MiniPlayer(
    state: UiState,
    ui: PlayerUi,
    cover: CoverArt?,
    otherIcon: ImageVector?,
    otherLabel: String,
    onOther: () -> Unit,
) = CompositionLocalProvider(LocalContentColor provides LocalChrome.current.onBar) {
    val chrome = LocalChrome.current
    val status = state.playerStatus
    val track = status?.currentTrack
    val duration = status?.duration ?: track?.duration
    val fraction = if (status != null && duration != null && duration > 0) {
        (livePosition(status, state.statusAt, duration) / duration).toFloat().coerceIn(0f, 1f)
    } else {
        0f
    }
    Column(Modifier.fillMaxWidth().background(chrome.bar.copy(alpha = 0.95f)).then(if (otherIcon != null) Modifier.navigationBarsPadding() else Modifier)) {
        Box(Modifier.fillMaxWidth().height(3.dp).background(chrome.onBar.copy(alpha = 0.12f))) {
            Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(if (LocalToolbar.current == null) chrome.accent else chrome.onBar))
        }
        Row(
            Modifier.fillMaxWidth().height(68.dp).clickable(onClick = ui::showNowPlaying).padding(end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.padding(6.dp).size(56.dp).clip(coverShape(4.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                if (cover != null) {
                    Image(cover.image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
            Column(Modifier.weight(1f).padding(start = 6.dp)) {
                Text(
                    track?.title ?: "Nothing playing",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (track != null) {
                    Text(
                        listOfNotNull(track.artist, track.albumArtist?.takeIf { it != track.artist }, track.album).joinToString(" • "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = chrome.onBarDim,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (otherIcon != null) IconButton(onClick = onOther) { Icon(otherIcon, contentDescription = otherLabel) }
            PlayPauseButton(status?.mode == PlayMode.Play, ui::togglePlay, size = 44)
        }
    }
}

/** lms-material's play button: a light disc with a dark symbol. */
@Composable
fun PlayPauseButton(playing: Boolean, onClick: () -> Unit, size: Int) {
    val disc = LocalContentColor.current
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(disc).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (playing) PlayerIcons.Pause else PlayerIcons.Play,
            contentDescription = if (playing) "Pause" else "Play",
            tint = if (disc == MaterialTheme.colorScheme.onSurface) MaterialTheme.colorScheme.surface else LocalChrome.current.bar,
            modifier = Modifier.size((size * 0.55f).dp),
        )
    }
}

/** The player drawer: players with power buttons, then the settings, as in lms-material. */
@Composable
private fun PlayerDrawer(state: UiState, ui: PlayerUi, onClose: () -> Unit) {
    val localModel = stringResource(R.string.app_name)
    var menu by remember { mutableStateOf(false) }
    ModalDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.width(304.dp)) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(PlayerIcons.ArrowBack, contentDescription = "Close") }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text(
                    state.server?.name ?: state.server?.host ?: "Lyrion",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                )
            }
            // lms-material's drawer has Information at the top right.
            if (state.status != null) {
                IconButton(onClick = { onClose(); ui.openInformation() }) { Icon(LmsIcons.InfoOutline, contentDescription = "Information") }
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(PlayerIcons.MoreVert, contentDescription = "More") }
                AllPlayersMenu(expanded = menu, onDismiss = { menu = false }, ui = ui)
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            state.status?.players.orEmpty().forEach { player ->
                DrawerPlayerRow(
                    player,
                    isLocal = player.modelName == localModel,
                    selected = player.id == state.selectedPlayerId,
                    onClick = { onClose(); ui.openPlayer(player.id) },
                    onPower = { ui.togglePlayerPower(player.id) },
                )
            }
            // Downloaded music, played on the phone without the server.
            if (state.offline.downloadedCount > 0 || state.isOffline) {
                DrawerPlayerRow(
                    Player(OFFLINE_PLAYER_ID, OFFLINE_PLAYER_NAME, null, null, true, true, false, false, null),
                    icon = PlayerIcons.DownloadDone,
                    selected = state.isOffline,
                    onClick = { onClose(); ui.openPlayer(OFFLINE_PLAYER_ID) },
                    onPower = {},
                )
            }
            DrawerShortcuts(state, ui, onClose)
        }
        if (state.status?.players.orEmpty().any { it.isConnected }) {
            HorizontalDivider()
            DrawerRow(LmsIcons.PlayerManager, "Manage players") { onClose(); ui.openManagePlayers() }
        }
        HorizontalDivider()
        Text(
            "Settings",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
        )
        DrawerRow(LmsIcons.AppSettings, "Application") { onClose(); ui.openApplicationSettings() }
        DrawerRow(LmsIcons.UiSettings, "Interface") { onClose(); ui.openInterfaceSettings() }
        if (state.selectedPlayerId != null && !state.isOffline) {
            DrawerRow(LmsIcons.PlayerSettings, "Player") { onClose(); ui.openPlayerSettings() }
        }
        if (state.status != null) DrawerRow(LmsIcons.ServerSettings, "Server") { onClose(); ui.openServerSettings() }
        Spacer(Modifier.height(8.dp))
    }
}

/**
 * "Shortcuts" (Main Menu settings): Home and what is pinned to it, as lms-material's main menu
 * lists them; radio streams and random mixes stay out.
 */
@Composable
private fun DrawerShortcuts(state: UiState, ui: PlayerUi, onClose: () -> Unit) {
    val settings = LocalInterface.current
    val pins = state.pins.filterNot { it.kind == Pin.Kind.Station || it.kind == Pin.Kind.SavedMix || it.kind == Pin.Kind.RandomMixes }
    if (!settings.drawerShortcuts || state.isOffline || pins.isEmpty()) return
    HorizontalDivider(Modifier.padding(top = 8.dp))
    Text(
        "Shortcuts",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
    )
    DrawerRow(LmsIcons.Home, "Home") { onClose(); ui.libraryHome() }
    pins.forEach { pin ->
        DrawerRow(pinIcon(pin), pin.title) {
            onClose()
            // An Extras page opens over whatever is on screen; the others are pages of Browse.
            if (pin.kind != Pin.Kind.Extra) ui.libraryHome()
            openPin(pin, ui)
        }
    }
}

/**
 * The drawer's top-bar menu: actions on all players, as in lms-material (Sleep, Switch off,
 * Switch on). Server and app choices live in the Settings block instead.
 */
@Composable
private fun AllPlayersMenu(expanded: Boolean, onDismiss: () -> Unit, ui: PlayerUi) {
    var sleep by remember { mutableStateOf(false) }
    DropdownMenu(expanded = expanded && !sleep, onDismissRequest = onDismiss) {
        Text(
            "All players",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        DropdownMenuItem(
            text = { Text("Sleep") },
            leadingIcon = { Icon(PlayerIcons.Hotel, contentDescription = null) },
            onClick = { sleep = true },
        )
        DropdownMenuItem(
            text = { Text("Switch off") },
            leadingIcon = {
                Icon(PlayerIcons.Power, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f))
            },
            onClick = { onDismiss(); ui.setAllPlayersPower(false) },
        )
        DropdownMenuItem(
            text = { Text("Switch on") },
            leadingIcon = { Icon(PlayerIcons.Power, contentDescription = null) },
            onClick = { onDismiss(); ui.setAllPlayersPower(true) },
        )
    }
    DropdownMenu(expanded = expanded && sleep, onDismissRequest = { sleep = false; onDismiss() }) {
        Text(
            "Sleep all players",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        (listOf(15, 30, 45, 60, 90).map { it * 60 to "In $it minutes" } + (0 to "Cancel sleep")).forEach { (seconds, label) ->
            DropdownMenuItem(text = { Text(label) }, onClick = { sleep = false; onDismiss(); ui.sleepAllPlayers(seconds) })
        }
    }
}

@Composable
private fun DrawerPlayerRow(player: Player, isLocal: Boolean, selected: Boolean, onClick: () -> Unit, onPower: () -> Unit) =
    DrawerPlayerRow(player, if (isLocal) PlayerIcons.Smartphone else playerIcon(player), selected, onClick, onPower)

@Composable
private fun DrawerPlayerRow(player: Player, icon: ImageVector, selected: Boolean, onClick: () -> Unit, onPower: () -> Unit) {
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    Row(
        Modifier.padding(horizontal = 8.dp, vertical = 2.dp).fillMaxWidth().height(48.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .clickable(enabled = player.isConnected, onClick = onClick)
            .padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (player.isConnected) MaterialTheme.colorScheme.onSurface else dim,
            modifier = Modifier.size(22.dp),
        )
        Text(
            player.name,
            style = MaterialTheme.typography.bodyLarge,
            color = if (player.isConnected) MaterialTheme.colorScheme.onSurface else dim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 20.dp),
        )
        if (player.isConnected && player.canPowerOff) {
            IconButton(onClick = onPower) {
                Icon(
                    PlayerIcons.Power,
                    contentDescription = (if (player.isPoweredOn) "Switch off " else "Switch on ") + player.name,
                    tint = if (player.isPoweredOn) MaterialTheme.colorScheme.onSurface else dim,
                )
            }
        }
    }
}

@Composable
private fun DrawerRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(48.dp).clickable(onClick = onClick).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

/** A title bar below the top bar, like lms-material's sub-toolbars ("Home", "916 Tracks"). */
@Composable
fun SubToolbar(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    /** Goes to Home: a long press on Back, and with [showHome] a button of its own. */
    onHome: (() -> Unit)? = null,
    showHome: Boolean = false,
    /** The pages above this one, by title: a tap on the title lists them. */
    history: List<Pair<String, () -> Unit>> = emptyList(),
    actions: @Composable () -> Unit = {},
) {
    val chrome = LocalChrome.current
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().background(chrome.subBar.copy(alpha = 0.6f)).height(64.dp)
            .padding(start = if (onBack == null) 16.dp else 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            Box(
                Modifier.size(48.dp).clip(CircleShape)
                    .combinedClickable(onClick = onBack, onLongClick = onHome, onLongClickLabel = "Home", role = Role.Button),
                contentAlignment = Alignment.Center,
            ) { Icon(PlayerIcons.ArrowBack, contentDescription = "Back") }
        }
        if (showHome && onHome != null) IconButton(onClick = onHome) { Icon(LmsIcons.Home, contentDescription = "Home") }
        Column(Modifier.weight(1f).clickable(enabled = history.isNotEmpty(), onClickLabel = "History") { menu = true }) {
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                history.forEach { (label, open) -> DropdownMenuItem(text = { Text(label) }, onClick = { menu = false; open() }) }
            }
            Text(
                title,
                style = if (subtitle == null) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
        actions()
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
}

fun formatTime(seconds: Double): String {
    val total = seconds.toInt().coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** "09" or, on a release with more than one disc, "4.11", as lms-material numbers tracks. */
fun trackNumberLabel(track: Track): String? {
    val n = track.trackNumber?.toIntOrNull() ?: return track.trackNumber
    val disc = track.disc
    return if (disc != null && (track.discCount ?: 1) > 1) "$disc.%02d".format(n) else "%02d".format(n)
}

/** A cover from the server, cropped to fill [modifier]; nothing while there is no URL. */
@Composable
fun CoverImage(url: String?, authHeader: String?, modifier: Modifier) {
    if (url == null) return
    val context = LocalContext.current
    val still = LocalInspectionMode.current
    val request = remember(url, authHeader) {
        ImageRequest.Builder(context).data(url).crossfade(!still).apply {
            if (authHeader != null) httpHeaders(NetworkHeaders.Builder().set("Authorization", authHeader).build())
        }.build()
    }
    AsyncImage(model = request, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
}

/**
 * lms-material's slim slider: a thin line in the cover's colour with a round thumb. [onChange]
 * follows the finger (0..1); [onDone] fires when it is lifted.
 */
@Composable
fun ThinSlider(fraction: Float, onChange: (Float) -> Unit, onDone: () -> Unit, description: String, modifier: Modifier) {
    val accent = LocalChrome.current.accent
    val rest = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
    androidx.compose.foundation.Canvas(
        modifier.height(36.dp).semantics { contentDescription = description }
            .pointerInput(Unit) {
                detectTapGestures {
                    onChange((it.x / size.width).coerceIn(0f, 1f))
                    onDone()
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { onChange((it.x / size.width).coerceIn(0f, 1f)) },
                    onDragEnd = onDone,
                    onDragCancel = onDone,
                ) { change, _ -> onChange((change.position.x / size.width).coerceIn(0f, 1f)) }
            },
    ) {
        val y = size.height / 2
        val x = size.width * fraction.coerceIn(0f, 1f)
        val stroke = 3.dp.toPx()
        drawLine(rest, Offset(0f, y), Offset(size.width, y), stroke, StrokeCap.Round)
        drawLine(accent, Offset(0f, y), Offset(x, y), stroke, StrokeCap.Round)
        drawCircle(accent, 7.dp.toPx(), Offset(x, y))
    }
}
