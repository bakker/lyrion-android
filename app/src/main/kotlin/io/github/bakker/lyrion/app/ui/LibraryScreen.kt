/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package io.github.bakker.lyrion.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.github.bakker.lyrion.core.car.Ratings
import io.github.bakker.lyrion.core.rpc.BrowseCategory
import io.github.bakker.lyrion.core.rpc.BrowseMode
import io.github.bakker.lyrion.core.rpc.ExtraPage
import io.github.bakker.lyrion.core.rpc.MixType
import io.github.bakker.lyrion.core.rpc.Pin
import io.github.bakker.lyrion.core.rpc.Pins
import io.github.bakker.lyrion.core.rpc.LibraryItem
import io.github.bakker.lyrion.core.rpc.LibraryKind
import io.github.bakker.lyrion.core.rpc.QueueAction
import io.github.bakker.lyrion.core.rpc.TopMenu
import io.github.bakker.lyrion.core.rpc.favoriteUrl
import io.github.bakker.lyrion.core.rpc.itemMore
import io.github.bakker.lyrion.core.ui.HomeButton
import io.github.bakker.lyrion.core.ui.HomeItem

@Composable
fun LibraryScreen(state: UiState, vm: MainViewModel) {
    val cover = rememberCover(state.artworkUrl, vm.artworkAuthHeader())
    LibraryContent(state, vm, cover)
}

private val LibraryView.heading: String
    get() = when (this) {
        LibraryView.Home -> "Home"
        is LibraryView.MyMusic -> filterTitle ?: "My Music"
        is LibraryView.Query -> title
        is LibraryView.Category -> category.title
        is LibraryView.Albums -> artistName ?: "Albums"
        is LibraryView.WorkAlbums -> work.title
        is LibraryView.Tracks -> album.title
        is LibraryView.Search -> "\"$term\""
        LibraryView.Playlists -> "Playlists"
        is LibraryView.PlaylistTracks -> playlist.title
        LibraryView.Downloads -> "On this phone"
        is LibraryView.Downloaded -> item.title
        is LibraryView.Menu -> title
        LibraryView.Extras -> "Extras"
        LibraryView.RandomMixes -> "Random Mix"
        is LibraryView.AdvancedSearchResults -> "Advanced search results"
    }

/** Browse: lms-material's Home (New Music, Explore) and the pages below it, with the mini player. */
@Composable
fun LibraryContent(state: UiState, ui: PlayerUi, cover: CoverArt?) {
    val view = state.libraryStack.lastOrNull() ?: LibraryView.Home
    val settings = LocalInterface.current
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    val home = state.libraryStack.firstOrNull() ?: LibraryView.Home
    var searching by rememberSaveable { mutableStateOf(false) }
    var savingLibrary by rememberSaveable { mutableStateOf(false) }
    // lms-material offers "Change library" on Home and My Music once the server has a library,
    // and names the chosen one under the title unless it is All tracks.
    val libraryPage = view == LibraryView.Home || view == LibraryView.MyMusic()
    val libraries = state.libraries.orEmpty()
    val libraryName = libraries.firstOrNull { it.id == state.libraryId && !it.isAll }?.name
    val shown = state.searchResults?.let { it.artists + it.albums + it.works + it.tracks } ?: state.libraryItems.orEmpty()
    val ids = remember(shown) { shown.map { it.id } }
    // Places in the list, so a list that changed starts without a selection.
    val selection = remember(view, ids) { ItemSelection() }
    BackHandler(enabled = selection.rows.isNotEmpty()) { selection.rows = emptySet() }
    var rating by remember { mutableStateOf<LibraryItem?>(null) }
    var picture by remember { mutableStateOf<LibraryItem?>(null) }
    var removing by remember { mutableStateOf<Map<Int, LibraryItem>?>(null) }
    val playlist = (view as? LibraryView.PlaylistTracks)?.playlist?.takeIf { !state.isOffline && !it.remote }
    var editing by remember { mutableStateOf<Pair<PlaylistEdit, List<LibraryItem>>?>(null) }
    val menu = ItemMenu(
        selection,
        onServer = !state.isOffline && view != LibraryView.Downloads && view !is LibraryView.Downloaded,
        canRate = state.canRate,
        discs = remember(ids) { shown.mapNotNull { it.disc }.distinct().size },
        rate = { rating = it },
        showPicture = { picture = it },
        remove = if (playlist != null) { { index, track -> removing = mapOf(index to track) } } else null,
        edit = { how, item -> editing = how to listOf(item) },
    )
    selection.canRemove = playlist != null
    selection.canDelete = menu.onServer
    PlayerShell(
        state,
        ui,
        cover,
        bottomBar = { BrowseBar(state, ui, cover, PlayerTab.Browse) },
        backdrop = Backdrop.Browse,
    ) {
        if (selection.rows.isNotEmpty()) SelectionToolbar(selection, ui, onDelete = { editing = PlaylistEdit.Delete to it }) { removing = it } else SubToolbar(
            view.heading,
            subtitle = if (libraryPage) libraryName else null,
            onBack = if (state.libraryStack.size <= 1) null else ui::libraryBack,
            onHome = { ui.libraryBackTo(1) },
            // As lms-material: only from the second level down, where Back alone doesn't reach Home.
            showHome = state.libraryStack.size > 2 &&
                (settings.homeButton == HomeButton.Always || (settings.homeButton == HomeButton.WhenWide && wide)),
            history = state.libraryStack.dropLast(1).mapIndexed { i, v -> v.heading to { ui.libraryBackTo(i + 1) } },
        ) {
            // "Show search button" off: search moves from its floating button to the toolbar.
            if (libraryPage && home == LibraryView.Home && !settings.browseSearch) {
                IconButton(onClick = { searching = true }) { Icon(PlayerIcons.Search, contentDescription = "Search") }
            }
            if (libraryPage && libraries.size > 1) {
                IconButton(onClick = ui::openLibraryChooser) { Icon(LmsIcons.VirtualLibrary, contentDescription = "Change library") }
            }
            if (view == LibraryView.Category(BrowseCategory.RandomReleases) || view is LibraryView.Menu) {
                IconButton(onClick = ui::libraryRefresh) { Icon(LmsIcons.Refresh, contentDescription = "Reload") }
            }
            if (view is LibraryView.AdvancedSearchResults) {
                // lms-material puts "Save as virtual library" first on the results' toolbar.
                if (state.searchResults?.isEmpty == false) IconButton(onClick = { savingLibrary = true }) { Icon(LmsIcons.LibraryAdd, contentDescription = "Save as virtual library") }
                IconButton(onClick = { ui.openAdvancedSearch(reset = false) }) { Icon(LmsIcons.DatabaseSearch, contentDescription = "Advanced search") }
            }
            // The page of an artist or a playlist has its menu too, as in lms-material.
            val opened = when {
                !menu.onServer -> null
                view is LibraryView.Albums && view.artistId != null -> LibraryItem(LibraryKind.Artist, view.artistId, view.artistName.orEmpty())
                view is LibraryView.PlaylistTracks -> view.playlist
                else -> null
            }
            if (opened != null) {
                var open by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { open = true }) { Icon(PlayerIcons.MoreVert, contentDescription = "Actions for ${opened.title}") }
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        CollectionMenuItems(opened, ui, menu, select = null) { open = false }
                    }
                }
            }
            if (view is LibraryView.Tracks) {
                var open by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { open = true }) { Icon(PlayerIcons.MoreVert, contentDescription = "Actions for ${view.album.title}") }
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        AlbumMenuItems(view.album, ui, menu, select = null) { open = false }
                    }
                }
            }
            if (view == LibraryView.RandomMixes) {
                IconButton(onClick = { ui.openRandomMix(null, control = false) }) { Icon(LmsIcons.DicePlus, contentDescription = "Random mix") }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (view) {
                LibraryView.Home -> LibraryHome(state, ui, menu)
                is LibraryView.MyMusic -> MyMusic(state, ui, view)
                is LibraryView.Query -> if (view.query.command == "albums") AlbumGrid(state, ui, menu) else ItemList(state, ui, view, menu)
                is LibraryView.Search, is LibraryView.AdvancedSearchResults -> SearchResultsList(state, ui, menu)
                is LibraryView.Category -> if (view.category.showsAlbums) AlbumGrid(state, ui, menu) else ItemList(state, ui, view, menu)
                is LibraryView.Albums, is LibraryView.WorkAlbums -> AlbumGrid(state, ui, menu, view)
                LibraryView.Downloads -> DownloadsList(state, ui, menu)
                is LibraryView.Menu -> SlimBrowseList(state, ui, view)
                LibraryView.Extras -> ExtrasList(state, ui)
                LibraryView.RandomMixes -> RandomMixList(state, ui)
                else -> ItemList(state, ui, view, menu)
            }
            if (libraryPage && home == LibraryView.Home && settings.browseSearch) {
                FloatingActionButton(
                    onClick = { searching = true },
                    containerColor = LocalChrome.current.accent,
                    contentColor = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                ) { Icon(PlayerIcons.Search, contentDescription = "Search") }
            }
            state.libraryMessage?.let {
                Text(
                    it,
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(MaterialTheme.colorScheme.inverseSurface).padding(16.dp),
                    color = MaterialTheme.colorScheme.inverseOnSurface,
                )
            }
        }
    }
    rating?.let { track -> RatingDialog(track, onDismiss = { rating = null }) { ui.rateLibraryTrack(track, it); rating = null } }
    picture?.let { track ->
        Dialog(onDismissRequest = { picture = null }) {
            Cover(ui.coverUrl(track, 1024), ui.artworkAuthHeader(), Modifier.fillMaxWidth().aspectRatio(1f).clickable { picture = null })
        }
    }
    removing?.let { gone ->
        AlertDialog(
            onDismissRequest = { removing = null },
            text = { Text(gone.values.singleOrNull()?.let { "Remove '${it.title}'?" } ?: "Remove the selected items?") },
            confirmButton = {
                TextButton(onClick = {
                    playlist?.let { ui.removeFromPlaylist(it, gone) }
                    selection.rows = emptySet()
                    removing = null
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
    editing?.let { (how, items) -> PlaylistEditDialog(how, items, state.canRate, ui) { editing = null; selection.rows = emptySet() } }
    if (savingLibrary) {
        SaveVirtualLibraryDialog(onDismiss = { savingLibrary = false }) { name ->
            savingLibrary = false
            ui.saveAsVirtualLibrary(name)
        }
    }
    if (searching) {
        SearchDialog(
            onDismiss = { searching = false },
            onAdvanced = { searching = false; ui.openAdvancedSearch(reset = true) },
        ) { term ->
            searching = false
            ui.libraryOpen(LibraryView.Search(term))
        }
    }
}

@Composable
private fun SearchDialog(onDismiss: () -> Unit, onAdvanced: () -> Unit, onSearch: (String) -> Unit) {
    var term by rememberSaveable { mutableStateOf("") }
    val submit = { if (term.isNotBlank()) onSearch(term.trim()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Search") },
        text = {
            OutlinedTextField(
                value = term,
                onValueChange = { term = it },
                label = { Text("Artists, albums, tracks") },
                singleLine = true,
                // lms-material's search field has the Advanced search button beside it.
                trailingIcon = {
                    IconButton(onClick = onAdvanced) { Icon(LmsIcons.DatabaseSearch, contentDescription = "Advanced search") }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit() }),
            )
        },
        confirmButton = { TextButton(onClick = submit, enabled = term.isNotBlank()) { Text("Search") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** lms-material's Home: a row of new releases, then the places to explore. */
@Composable
private fun LibraryHome(state: UiState, ui: PlayerUi, menu: ItemMenu) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        HomeSection(PlayerIcons.NewReleases, "New Music") {
            OutlinedButton(
                onClick = { ui.libraryOpen(LibraryView.Category(BrowseCategory.NewMusic)) },
                contentPadding = PaddingValues(horizontal = 14.dp),
                modifier = Modifier.height(32.dp),
            ) { Text("More") }
        }
        val newMusic = state.newMusic
        when {
            newMusic == null -> Text("Loading…", Modifier.padding(16.dp))
            newMusic.isEmpty() -> Text("Nothing new.", Modifier.padding(16.dp))
            else -> LazyRow(contentPadding = PaddingValues(horizontal = 8.dp)) {
                items(newMusic, key = { it.id }) { AlbumCard(it, ui, menu, state.groupDiscs == true) }
            }
        }
        HomeSection(PlayerIcons.MusicNote, "Explore")
        // As lms-material's Home: what is pinned first (Random Releases and New Music to start
        // with), then the top level (My Music, Radio, Favorites, Apps, Extras), then the phone.
        var renaming by remember { mutableStateOf<Pin?>(null) }
        var unpinning by remember { mutableStateOf<Pin?>(null) }
        val hidden = LocalInterface.current.hiddenHome
        val top = buildList<Triple<ImageVector, String, () -> Unit>> {
            if (HomeItem.MyMusic !in hidden) add(Triple(PlayerIcons.LibraryMusic, "My Music") { ui.libraryOpen(LibraryView.MyMusic()) })
            TopMenu.entries.filter { it.homeItem !in hidden }.forEach { top ->
                add(Triple(top.icon, top.title) { ui.libraryOpen(LibraryView.Menu(top.title, top.command, top)) })
            }
            if (HomeItem.Extras !in hidden) add(Triple(LmsIcons.Extension, "Extras") { ui.libraryOpen(LibraryView.Extras) })
            if (state.offline.collections.isNotEmpty()) {
                add(Triple(PlayerIcons.DownloadDone, "On this phone") { ui.libraryOpen(LibraryView.Downloads) })
            }
        }
        val tiles: List<Any> = state.pins + top
        TileRows(tiles) { tile ->
            if (tile is Pin) {
                ExploreTile(
                    pinIcon(tile),
                    tile.title,
                    Modifier.weight(1f),
                    image = tile.icon?.let { ui.browseImageUrl(it, 300) },
                    authHeader = ui.artworkAuthHeader(),
                    menu = { close ->
                        // lms-material's pinned-item menu: Play for what plays, then Rename and Un-pin.
                        if (tile.kind == Pin.Kind.Station || tile.kind == Pin.Kind.SavedMix) {
                            DropdownMenuItem(
                                text = { Text("Play") },
                                leadingIcon = { Icon(PlayerIcons.Play, contentDescription = null) },
                                onClick = { close(); openPin(tile, ui) },
                            )
                            HorizontalDivider()
                        }
                        if (tile.kind != Pin.Kind.SavedMix) {
                            DropdownMenuItem(
                                text = { Text("Rename") },
                                leadingIcon = { Icon(LmsIcons.Edit, contentDescription = null) },
                                onClick = { close(); renaming = tile },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Un-pin from home screen") },
                            leadingIcon = { Icon(LmsIcons.Unpin, contentDescription = null) },
                            onClick = { close(); unpinning = tile },
                        )
                    },
                ) { openPin(tile, ui) }
            } else {
                @Suppress("UNCHECKED_CAST")
                val (icon, label, open) = tile as Triple<ImageVector, String, () -> Unit>
                ExploreTile(icon, label, Modifier.weight(1f), onClick = open)
            }
        }
        Spacer(Modifier.height(88.dp))
        renaming?.let { pin ->
            RenameDialog(pin.title, onDismiss = { renaming = null }) { ui.renamePin(pin.id, it); renaming = null }
        }
        unpinning?.let { pin ->
            AlertDialog(
                onDismissRequest = { unpinning = null },
                text = { Text("Un-pin '${pin.title}'?") },
                confirmButton = { TextButton(onClick = { ui.unpinFromHome(pin.id); unpinning = null }) { Text("Un-pin") } },
                dismissButton = { TextButton(onClick = { unpinning = null }) { Text("Cancel") } },
            )
        }
    }
}

private val TopMenu.homeItem: HomeItem
    get() = when (this) {
        TopMenu.Radio -> HomeItem.Radio
        TopMenu.Favorites -> HomeItem.Favorites
        TopMenu.Apps -> HomeItem.Apps
    }

@Composable
private fun HomeSection(icon: ImageVector, title: String, action: @Composable () -> Unit = {}) {
    val accent = LocalChrome.current.accent
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f)).height(56.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(24.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = accent,
            modifier = Modifier.weight(1f).padding(start = 24.dp),
        )
        action()
    }
}

@Composable
private fun AlbumCard(item: LibraryItem, ui: PlayerUi, itemMenu: ItemMenu, groupDiscs: Boolean) {
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.width(144.dp).padding(6.dp).clip(coverShape()).clickable { ui.libraryTap(item) }) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(coverShape(6.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
            CoverImage(ui.coverUrl(item, 300), ui.artworkAuthHeader(), Modifier.fillMaxSize())
            CoverBadges(item, groupDiscs)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                item.title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(top = 4.dp),
            )
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(width = 24.dp, height = 32.dp)) {
                    Icon(PlayerIcons.MoreVert, contentDescription = "Actions for ${item.title}", modifier = Modifier.size(18.dp))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    AlbumMenuItems(item, ui, itemMenu, select = null) { menu = false }
                    DownloadMenuItems(item, ui) { menu = false }
                }
            }
        }
        Text(
            item.subtitle.orEmpty(),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * A Home or My Music tile: lms-material's icon (or the server's image), its name, and with [menu]
 * a long press opens its menu (Pin, Rename, Un-pin...).
 */
@Composable
private fun ExploreTile(
    icon: ImageVector,
    label: String,
    modifier: Modifier,
    image: String? = null,
    authHeader: String? = null,
    menu: (@Composable (close: () -> Unit) -> Unit)? = null,
    onClick: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Column(
        modifier.clip(MaterialTheme.shapes.medium)
            .combinedClickable(onClick = onClick, onLongClick = if (menu != null) ({ open = true }) else null)
            .padding(vertical = 16.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (image != null) {
            Box(Modifier.size(72.dp).clip(coverShape())) { CoverImage(image, authHeader, Modifier.fillMaxSize()) }
        } else {
            Icon(icon, contentDescription = null, modifier = Modifier.size(72.dp))
        }
        if (menu != null) {
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) { menu { open = false } }
        }
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp),
        )
    }
}

/**
 * The library by artist, by release and the rest, as on lms-material's My Music page: a header
 * per group with its icon, then the entries as plain icon tiles, all with lms-material's icons.
 * The entries are the server's own list (its browse modes), as lms-material builds them; inside a
 * genre or year every entry is narrowed to it. Without the Material Skin plugin on the server,
 * LyrAMP's own list stands in.
 */
@Composable
private fun MyMusic(state: UiState, ui: PlayerUi, view: LibraryView.MyMusic) {
    val modes = state.browseModes
    if (modes == null) {
        Text("Loading…", Modifier.padding(16.dp))
        return
    }
    if (modes.isEmpty() && view.filter == null) return StandardMyMusic(ui)
    val filter = view.filter
    val settings = LocalInterface.current
    val shown = if (filter == null) modes.filter { it.id !in settings.disabledModes } else modes.filter { it.fitsFilter(filter) }
    // lms-material adds Random Mix to Other when LMS's Random Mix plugin is on (at its menu weight, 60).
    val randomMix = state.playerStatus?.randomPlay != null && filter == null
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        // "Split into categories" off: one group, without headers.
        val groups = if (settings.groupMyMusic) BrowseMode.Section.entries.map { listOf(it) } else listOf(BrowseMode.Section.entries.toList())
        groups.forEach { sections ->
            val entries = shown.filter { it.section in sections }.map { mode ->
                MusicTile(mode.weight, mode.icon, mode.title, if (filter == null) Pins.mode(mode) else null) { ui.libraryOpen(mode.view(filter)) }
            }.toMutableList()
            if (BrowseMode.Section.Other in sections && randomMix) {
                entries += MusicTile(RANDOM_MIX_WEIGHT, LmsIcons.DiceMultiple, "Random Mix", Pins.randomMixes()) { ui.libraryOpen(LibraryView.RandomMixes) }
            }
            if (entries.isEmpty()) return@forEach
            sections.singleOrNull()?.let { HomeSection(it.icon, it.title) }
            TileRows(entries.sortedWith(compareBy({ it.weight }, { it.title.lowercase() }))) { tile ->
                val pin = tile.pin
                ExploreTile(
                    tile.icon,
                    tile.title,
                    Modifier.weight(1f),
                    // lms-material's My Music items have one menu entry: Pin / Un-pin.
                    menu = pin?.let { p -> { close -> PinMenuItem(p, state.pins.any { it.id == p.id }, ui, close) } },
                    onClick = tile.open,
                )
            }
        }
        Spacer(Modifier.height(88.dp))
    }
}

private class MusicTile(val weight: Double, val icon: ImageVector, val title: String, val pin: Pin?, val open: () -> Unit)

/** The Random Mix plugin's menu weight (Slim/Plugin/RandomPlay/Plugin.pm MENU_WEIGHT). */
private const val RANDOM_MIX_WEIGHT = 60.0

/** Opens a pinned entry the way its original opens: a list, an Extras page, or plays a station or mix. */
internal fun openPin(pin: Pin, ui: PlayerUi) {
    when (pin.kind) {
        Pin.Kind.Category -> BrowseCategory.entries.firstOrNull { it.name == pin.name }?.let { ui.libraryOpen(LibraryView.Category(it)) }
        Pin.Kind.Mode -> pin.mode?.let { ui.libraryOpen(it.view(null).retitled(pin.title)) }
        Pin.Kind.Menu -> pin.command?.let { ui.libraryOpen(LibraryView.Menu(pin.title, it)) }
        Pin.Kind.Station -> ui.playPinnedStation(pin)
        Pin.Kind.Extra -> pin.url?.let { ui.openExtra(ExtraPage(pin.name ?: pin.id, pin.title, it, pin.icon)) }
        Pin.Kind.SavedMix -> pin.name?.let { ui.playSavedMix(it) }
        Pin.Kind.RandomMixes -> ui.libraryOpen(LibraryView.RandomMixes)
    }
}

/** A renamed pin shows its own name on the page it opens. */
private fun LibraryView.retitled(title: String): LibraryView = when (this) {
    is LibraryView.Query -> copy(title = title)
    is LibraryView.Menu -> copy(title = title)
    else -> this
}

/** lms-material's icon for a pinned entry: its original's. */
internal fun pinIcon(pin: Pin): ImageVector = when (pin.kind) {
    Pin.Kind.Category -> BrowseCategory.entries.firstOrNull { it.name == pin.name }?.icon ?: LmsIcons.List
    Pin.Kind.Mode -> pin.mode?.icon ?: LmsIcons.List
    Pin.Kind.Menu -> LmsIcons.List
    Pin.Kind.Station -> PlayerIcons.MusicNote
    Pin.Kind.Extra -> LmsIcons.Extension
    Pin.Kind.SavedMix -> (MixType.of(pin.mixType) ?: MixType.Tracks).icon
    Pin.Kind.RandomMixes -> LmsIcons.DiceMultiple
}

/** Pin to / Un-pin from home screen, for a menu. */
@Composable
internal fun PinMenuItem(pin: Pin, pinned: Boolean, ui: PlayerUi, close: () -> Unit) {
    DropdownMenuItem(
        text = { Text(if (pinned) "Un-pin from home screen" else "Pin to home screen") },
        leadingIcon = { Icon(if (pinned) LmsIcons.Unpin else LmsIcons.Pin, contentDescription = null) },
        onClick = { close(); if (pinned) ui.unpinFromHome(pin.id) else ui.pinToHome(pin) },
    )
}

/** lms-material's Rename prompt. */
@Composable
private fun RenameDialog(current: String, onDismiss: () -> Unit, onRename: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(current) }
    val ok = name.isNotBlank() && name.trim() != current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename") },
        text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onRename(name.trim()) }, enabled = ok) { Text("Rename") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** What opening a My Music entry shows: a list of its own, or LMS's generic menu (Music folder, plugins). */
private fun BrowseMode.view(filter: String?): LibraryView {
    if (filter == null && isRandomReleases) return LibraryView.Category(BrowseCategory.RandomReleases)
    val extra = listOfNotNull(filter)
    val q = query ?: return LibraryView.Menu(title, menuCommand.copy(params = menuCommand.params + extra))
    return LibraryView.Query(title, q.with(extra))
}

private val BrowseMode.Section.title: String
    get() = when (this) {
        BrowseMode.Section.Artists -> "By Artist"
        BrowseMode.Section.Releases -> "By Release"
        BrowseMode.Section.Other -> "Other"
    }

private val BrowseMode.Section.icon: ImageVector
    get() = when (this) {
        BrowseMode.Section.Artists -> LmsIcons.Artist
        BrowseMode.Section.Releases -> LmsIcons.Release
        BrowseMode.Section.Other -> PlayerIcons.MusicNote
    }

/** lms-material's icon for a browse mode (js/browse-resp.js parseBrowseModes, utils.js mapArtistIcon). */
private val BrowseMode.icon: ImageVector
    get() {
        val q = query
        return when {
            isRandomReleases -> LmsIcons.DiceRelease
            id.startsWith("myMusicArtistsAudiobooks") -> LmsIcons.RoleAuthor
            id.startsWith("myMusicLabels") -> LmsIcons.RoleLabel
            q?.command == "artists" -> when (params["role_id"]?.lowercase()) {
                null -> when (params["sort"]) {
                    "popular" -> LmsIcons.ArtistPopular
                    "new" -> LmsIcons.ArtistNew
                    "recentlyplayed" -> LmsIcons.ArtistRecent
                    else -> LmsIcons.Artist
                }
                "albumartist", "5" -> LmsIcons.AlbumArtist
                "composer", "2" -> LmsIcons.RoleComposer
                "conductor", "3" -> LmsIcons.RoleConductor
                "band", "4" -> LmsIcons.RoleBand
                else -> LmsIcons.Artist
            }
            id.startsWith("myMusicAlbumsVariousArtists") -> LmsIcons.AlbumMulti
            id.startsWith("myMusicAlbumsAudiobooks") -> LmsIcons.LocalLibrary
            id == "myMusicNewMusic" -> PlayerIcons.NewReleases
            id == "myMusicRecentlyChangeAlbums" -> LmsIcons.UpdatedMusic
            id == "myMusicAlbums" -> LmsIcons.Release
            q?.command == "albums" -> when (params["sort"]) {
                "popular" -> LmsIcons.PopularAlbum
                "new" -> PlayerIcons.NewReleases
                else -> releaseIcon(params["release_type"])
            }
            q?.command == "works" -> LmsIcons.ClassicalWork
            id.startsWith("myMusicGenres") || q?.command == "genres" -> LmsIcons.Genre
            id.startsWith("myMusicYears") || q?.command == "years" -> LmsIcons.DateRange
            id == "myMusicPlaylistFolder" -> LmsIcons.FolderPlaylist
            q?.command == "playlists" -> LmsIcons.List
            id.startsWith("myMusicMusicFolder") -> LmsIcons.Folder
            id.startsWith("myMusicFileSystem") -> LmsIcons.Computer
            id.startsWith("myMusicTopTracks") -> LmsIcons.ArrowUpward
            id.startsWith("myMusicFlopTracks") -> LmsIcons.ArrowDownward
            else -> PlayerIcons.MusicNote
        }
    }

/** lms-material's releaseTypeIcon (js/icon-mapping.js), for the release types it has an image for. */
private fun releaseIcon(type: String?): ImageVector = when (type?.uppercase()) {
    null -> LmsIcons.Release
    "ALBUM" -> LmsIcons.Album
    "COMPILATION" -> LmsIcons.AlbumMulti
    "EP" -> LmsIcons.ReleaseEp
    "SINGLE" -> LmsIcons.ReleaseSingle
    "LIVE" -> LmsIcons.ReleaseLive
    "BOXSET" -> LmsIcons.ReleaseBoxset
    "BESTOF" -> LmsIcons.ReleaseBestof
    "SOUNDTRACK" -> LmsIcons.ReleaseSoundtrack
    else -> LmsIcons.Release
}

/** LyrAMP's own My Music, for servers without the Material Skin plugin. */
@Composable
private fun StandardMyMusic(ui: PlayerUi) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        BrowseCategory.Section.entries.forEach { section ->
            HomeSection(section.icon, section.title)
            TileRows(BrowseCategory.entries.filter { it.section == section }) { category ->
                ExploreTile(category.icon, category.title, Modifier.weight(1f)) { ui.libraryOpen(LibraryView.Category(category)) }
            }
        }
        HomeSection(PlayerIcons.MusicNote, "Other")
        TileRows(listOf(Unit)) {
            ExploreTile(LmsIcons.List, "Playlists", Modifier.weight(1f)) { ui.libraryOpen(LibraryView.Playlists) }
        }
        Spacer(Modifier.height(88.dp))
    }
}

/** Three tiles to a row, as lms-material's grid shows them on a phone. */
@Composable
private fun <T> TileRows(items: List<T>, tile: @Composable RowScope.(T) -> Unit) {
    items.chunked(3).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
            row.forEach { tile(it) }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** lms-material's header icons: By Artist and By Release (js/browse-functions.js). */
private val BrowseCategory.Section.icon: ImageVector
    get() = when (this) {
        BrowseCategory.Section.Artists -> LmsIcons.Artist
        BrowseCategory.Section.Releases -> LmsIcons.Release
    }

/** lms-material's icon for each My Music category (js/browse-resp.js, js/ui-settings.js). */
private val BrowseCategory.icon: ImageVector
    get() = when (this) {
        BrowseCategory.AlbumArtists -> LmsIcons.AlbumArtist
        BrowseCategory.AllArtists -> LmsIcons.Artist
        BrowseCategory.PopularArtists -> LmsIcons.ArtistPopular
        BrowseCategory.NewArtists -> LmsIcons.ArtistNew
        BrowseCategory.RecentlyPlayed -> LmsIcons.ArtistRecent
        BrowseCategory.Releases -> LmsIcons.Release
        BrowseCategory.RandomReleases -> LmsIcons.DiceRelease
        BrowseCategory.Compilations -> LmsIcons.AlbumMulti
        BrowseCategory.Works -> LmsIcons.ClassicalWork
        BrowseCategory.NewMusic -> PlayerIcons.NewReleases
        BrowseCategory.PopularAlbums -> LmsIcons.PopularAlbum
    }

/** Albums as a grid of covers; tap opens the album, the buttons play or add it. */
@Composable
private fun AlbumGrid(state: UiState, ui: PlayerUi, menu: ItemMenu, view: LibraryView? = null) {
    val items = state.libraryItems
    if (items == null) {
        Text("Loading…", Modifier.padding(16.dp))
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(8.dp),
    ) {
        val header: LibraryItem? = when (view) {
            is LibraryView.Albums -> view.artistId?.let { LibraryItem(LibraryKind.Artist, it, view.artistName ?: "") }
            is LibraryView.WorkAlbums -> view.work
            else -> null
        }
        if (header != null) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { ui.queueLibraryItem(header, QueueAction.Play) }) { Text("Play all") }
                    OutlinedButton(onClick = { ui.queueLibraryItem(header, QueueAction.Add) }) { Text("Add all") }
                }
            }
        }
        if (items.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) { Text("Nothing here.", Modifier.padding(8.dp)) }
        }
        itemsIndexed(items, key = { _, it -> "${it.kind}-${it.id}" }) { i, item -> AlbumTile(items, i, ui, menu, state.groupDiscs == true) }
    }
}

@Composable
private fun AlbumTile(items: List<LibraryItem>, index: Int, ui: PlayerUi, itemMenu: ItemMenu, groupDiscs: Boolean) {
    val item = items[index]
    val selection = itemMenu.selection
    val selecting = selection.rows.isNotEmpty()
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.padding(6.dp).clip(coverShape()).clickable { if (selecting) selection.toggle(items, index) else ui.libraryTap(item) }) {
        Box {
            Cover(ui.coverUrl(item, 300), ui.artworkAuthHeader(), Modifier.fillMaxWidth().aspectRatio(1f))
            CoverBadges(item, groupDiscs)
            if (selecting) {
                Box(Modifier.align(Alignment.Center).clip(CircleShape).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)).padding(8.dp)) {
                    SelectBox(selection.has(item, index))
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                item.title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(top = 4.dp),
            )
            if (!selecting) {
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(width = 24.dp, height = 32.dp)) {
                        Icon(PlayerIcons.MoreVert, contentDescription = "Actions for ${item.title}", modifier = Modifier.size(18.dp))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        AlbumMenuItems(item, ui, itemMenu, select = { selection.toggle(items, index) }) { menu = false }
                    }
                }
            }
        }
        Text(
            item.subtitle.orEmpty(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!selecting) Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { ui.queueLibraryItem(item, QueueAction.Play) }) {
                Icon(LmsIcons.PlayCircleOutline, contentDescription = "Play ${item.title}")
            }
            IconButton(onClick = { ui.queueLibraryItem(item, QueueAction.Add) }) {
                Icon(LmsIcons.AddCircleOutline, contentDescription = "Add ${item.title} to queue")
            }
            Spacer(Modifier.weight(1f))
            DownloadButton(item, ui)
        }
    }
}

@Composable
private fun ItemList(state: UiState, ui: PlayerUi, view: LibraryView, menu: ItemMenu) {
    val items = state.libraryItems
    if (items == null) {
        Text("Loading…", Modifier.padding(16.dp))
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        val header = when (view) {
            is LibraryView.Tracks -> view.album to "Play album"
            is LibraryView.PlaylistTracks -> view.playlist to "Play playlist"
            is LibraryView.Downloaded -> view.item to "Play all"
            else -> null
        }
        if (header != null) {
            item {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(onClick = { ui.queueLibraryItem(header.first, QueueAction.Play) }) { Text(header.second) }
                    OutlinedButton(onClick = { ui.queueLibraryItem(header.first, QueueAction.Add) }) { Text("Add to queue") }
                    Spacer(Modifier.weight(1f))
                    DownloadButton(header.first, ui)
                }
                DownloadStatusLine(ui.downloadState(header.first), state)
            }
        }
        if (items.isEmpty()) item { Text("Nothing here.", Modifier.padding(16.dp)) }
        libraryRows(items, ui, menu, list = header?.first)
    }
}

@Composable
private fun SearchResultsList(state: UiState, ui: PlayerUi, menu: ItemMenu) {
    val r = state.searchResults
    if (r == null) {
        Text("Searching…", Modifier.padding(16.dp))
        return
    }
    if (r.isEmpty) {
        Text("No matches.", Modifier.padding(16.dp))
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        section("Artists", r.artists, ui, menu)
        section("Albums", r.albums, ui, menu)
        section("Works", r.works, ui, menu)
        section("Tracks", r.tracks, ui, menu)
    }
}

private fun LazyListScope.section(name: String, items: List<LibraryItem>, ui: PlayerUi, menu: ItemMenu) {
    if (items.isEmpty()) return
    item {
        Text(
            name,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
        )
    }
    libraryRows(items, ui, menu)
}

/** [list] is the album or playlist these are the tracks of, if they are. */
private fun LazyListScope.libraryRows(items: List<LibraryItem>, ui: PlayerUi, menu: ItemMenu, list: LibraryItem? = null) {
    // A playlist can hold a track twice.
    val repeats = list?.kind == LibraryKind.Playlist
    itemsIndexed(items, key = { i, it -> "${it.kind}-${it.id}" + if (repeats) "-$i" else "" }) { i, _ -> LibraryRow(items, i, ui, menu, list) }
}

@Composable
private fun LibraryRow(items: List<LibraryItem>, index: Int, ui: PlayerUi, itemMenu: ItemMenu, list: LibraryItem?) {
    val item = items[index]
    var menu by remember { mutableStateOf(false) }
    val selection = itemMenu.selection
    val selecting = selection.rows.isNotEmpty() && item.kind == selection.kind
    val settings = LocalInterface.current
    val prefix = item.trackNumber?.let { "$it. " }.orEmpty()
    // "Show artist context, etc.": "by Artist from Album"; inside an album its name goes without saying.
    val context = listOfNotNull(item.credits, item.album?.takeIf { list?.kind != LibraryKind.Album }?.let { "from $it" }).joinToString(" ").ifEmpty { null }
        ?.takeIf { settings.browseContext }
    val lines = listOfNotNull(context ?: item.subtitle, item.techInfo?.takeIf { settings.browseTechInfo })
    val supporting: (@Composable () -> Unit)? = if (lines.isNotEmpty()) {
        // The added details are longer than what fits beside the row's buttons, so they may wrap.
        { Column { lines.forEach { Text(it, maxLines = if (context != null || lines.size > 1) 2 else 1, overflow = TextOverflow.Ellipsis) } } }
    } else {
        null
    }
    val leading: (@Composable () -> Unit)? = if (selecting) {
        {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { SelectBox(selection.has(item, index)) }
        }
    } else if (item.kind == LibraryKind.Artist || item.kind == LibraryKind.Genre || item.kind == LibraryKind.Year) {
        null
    } else {
        {
            Box {
                Thumb(ui.coverUrl(item), ui.artworkAuthHeader())
                ListEmblem(item)
            }
        }
    }
    ListItem(
        headlineContent = { Text(prefix + item.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = supporting,
        leadingContent = leading,
        trailingContent = {
            if (selection.rows.isEmpty()) Row {
                if (item.kind != LibraryKind.Artist && item.kind != LibraryKind.Work) {
                    // A track's Play asks the same as a tap on it: only this track, or the rest of the album too.
                    val play = { if (item.kind == LibraryKind.Track) menu = true else ui.queueLibraryItem(item, QueueAction.Play) }
                    IconButton(onClick = play, modifier = Modifier.size(width = 40.dp, height = 48.dp)) {
                        Icon(LmsIcons.PlayCircleOutline, contentDescription = "Play ${item.title}")
                    }
                }
                // As in lms-material on a phone, "Append to queue" is in the menu, so the name gets the room.
                if (item.kind == LibraryKind.Track || item.kind == LibraryKind.Playlist || item.kind == LibraryKind.Album) {
                    DownloadButton(item, ui)
                }
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(width = 32.dp, height = 48.dp)) {
                        Icon(PlayerIcons.MoreVert, contentDescription = "Actions for ${item.title}", modifier = Modifier.size(20.dp))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (item.kind == LibraryKind.Track) {
                            TrackMenuItems(item, index, list, ui, itemMenu, select = { selection.toggle(items, index) }) { menu = false }
                        } else if (item.kind == LibraryKind.Album) {
                            AlbumMenuItems(item, ui, itemMenu, select = { selection.toggle(items, index) }) { menu = false }
                        } else {
                            CollectionMenuItems(item, ui, itemMenu, select = { selection.toggle(items, index) }) { menu = false }
                        }
                    }
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        // As lms-material: a tapped track asks what to do with it, anything else opens. While
        // some are being selected, a tap selects.
        modifier = Modifier.clickable {
            when {
                selecting -> selection.toggle(items, index)
                selection.rows.isNotEmpty() -> Unit
                item.kind == LibraryKind.Track -> menu = true
                else -> ui.libraryTap(item)
            }
        },
    )
}

/** The tracks, albums... picked with "Select", by their place in the list on show; none means not selecting. */
internal class ItemSelection {
    var rows by mutableStateOf(emptySet<Int>())
    private var list: List<LibraryItem> = emptyList()
    /** Only one kind at a time: search shows several lists. */
    val kind: LibraryKind? get() = rows.firstOrNull()?.let { list[it].kind }
    /** They are in a saved playlist, which they can be removed from. */
    var canRemove = false
    /** They are on the server: saved playlists among them can be deleted. */
    var canDelete = false

    val picked: Map<Int, LibraryItem> get() = rows.sorted().associateWith { list[it] }

    fun has(item: LibraryItem, row: Int) = row in rows && item.kind == kind

    fun toggle(items: List<LibraryItem>, row: Int) {
        if (rows.isEmpty()) list = items
        rows = if (row in rows) rows - row else rows + row
    }

    fun invert() {
        val kind = this.kind
        rows = list.indices.filter { list[it].kind == kind && it !in rows }.toSet()
    }
}

@Composable
internal fun SelectBox(on: Boolean) =
    Icon(if (on) LmsIcons.CheckBox else LmsIcons.CheckBoxOutline, contentDescription = if (on) "Selected" else "Not selected")

/** What the menu of an item needs to know of the page it is on. */
internal class ItemMenu(
    val selection: ItemSelection,
    /** The list comes from the server, so what only the server can do is offered. */
    val onServer: Boolean,
    val canRate: Boolean,
    val discs: Int,
    val rate: (LibraryItem) -> Unit,
    val showPicture: (LibraryItem) -> Unit,
    val remove: ((Int, LibraryItem) -> Unit)?,
    val edit: (PlaylistEdit, LibraryItem) -> Unit = { _, _ -> },
)

/** What lms-material asks first for a saved playlist. */
internal enum class PlaylistEdit { Rename, Duplicates, Sort, Delete }

/** lms-material's menu of a track, in its order; [list] is the album or playlist it was opened from, at [index]. */
@Composable
internal fun TrackMenuItems(track: LibraryItem, index: Int, list: LibraryItem?, ui: PlayerUi, menu: ItemMenu, select: () -> Unit, close: () -> Unit) {
    @Composable
    fun entry(text: String, icon: ImageVector, action: () -> Unit) = MenuEntry(text, icon) { close(); action() }
    entry("Play now", LmsIcons.PlayCircleOutline) { ui.queueLibraryItem(track, QueueAction.Play) }
    if (list?.kind == LibraryKind.Album) {
        entry("Play release starting at track", LmsIcons.Album) { ui.playFrom(list, track) }
        if (menu.onServer && menu.discs > 1) entry("Play disc starting at track", LmsIcons.AlbumMulti) { ui.playFrom(list, track, discOnly = true) }
    }
    entry("Play next", LmsIcons.PlayNext) { ui.queueLibraryItem(track, QueueAction.PlayNext) }
    if (list?.kind == LibraryKind.Playlist) entry("Play starting at track", LmsIcons.PlaylistPlay) { ui.playFrom(list, track) }
    entry("Append to queue", LmsIcons.AddCircleOutline) { ui.queueLibraryItem(track, QueueAction.Add) }
    HorizontalDivider()
    val links = track.links?.takeIf { menu.onServer }
    if (list?.kind != LibraryKind.Album && links != null) {
        if (links.artistId != null) {
            entry("Go to artist", LmsIcons.Artist) { ui.libraryOpen(LibraryView.Albums(links.artistId, links.artist)) }
        }
        links.albumId?.let { id ->
            val album = LibraryItem(LibraryKind.Album, id, links.album.orEmpty(), links.artist, track.artworkId)
            entry("Go to release", LmsIcons.Album) { ui.libraryOpen(LibraryView.Tracks(album)) }
        }
    }
    AddToPlaylistMenuItem(track, ui, close)
    if (menu.onServer && menu.canRate) entry("Set rating", LmsIcons.Stars) { menu.rate(track) }
    menu.remove?.let { remove -> entry("Remove", LmsIcons.RemoveCircleOutline) { remove(index, track) } }
    entry("Select", LmsIcons.CheckBoxOutline, select)
    DetailsMenuItems(track, ui, menu, close)
}

/** lms-material's menu of an album; without [select] where nothing can be selected. */
@Composable
internal fun AlbumMenuItems(album: LibraryItem, ui: PlayerUi, menu: ItemMenu, select: (() -> Unit)?, close: () -> Unit) {
    @Composable
    fun entry(text: String, icon: ImageVector, action: () -> Unit) = MenuEntry(text, icon) { close(); action() }
    entry("Play now", LmsIcons.PlayCircleOutline) { ui.queueLibraryItem(album, QueueAction.Play) }
    entry("Play next", LmsIcons.PlayNext) { ui.queueLibraryItem(album, QueueAction.PlayNext) }
    entry("Play shuffled", LmsIcons.PlayShuffle) { ui.queueItems(listOf(album), play = true, shuffle = true) }
    entry("Append to queue", LmsIcons.AddCircleOutline) { ui.queueLibraryItem(album, QueueAction.Add) }
    HorizontalDivider()
    if (menu.onServer) {
        album.links?.artistId?.let { id ->
            entry("Go to artist", LmsIcons.Artist) { ui.libraryOpen(LibraryView.Albums(id, album.links?.artist)) }
        }
        FavoriteMenuItem(album, ui, close)
    }
    AddToPlaylistMenuItem(album, ui, close)
    if (select != null) entry("Select", LmsIcons.CheckBoxOutline, select)
    DetailsMenuItems(album, ui, menu, close)
}

/**
 * lms-material's menu of an artist, playlist, genre, year or work; without [select] it is the menu
 * of the page that shows what is in it.
 */
@Composable
internal fun CollectionMenuItems(item: LibraryItem, ui: PlayerUi, menu: ItemMenu, select: (() -> Unit)?, close: () -> Unit) {
    @Composable
    fun entry(text: String, icon: ImageVector, action: () -> Unit) = MenuEntry(text, icon) { close(); action() }
    entry("Play now", LmsIcons.PlayCircleOutline) { ui.queueLibraryItem(item, QueueAction.Play) }
    entry("Play next", LmsIcons.PlayNext) { ui.queueLibraryItem(item, QueueAction.PlayNext) }
    entry("Play shuffled", LmsIcons.PlayShuffle) { ui.queueItems(listOf(item), play = true, shuffle = true) }
    entry("Append to queue", LmsIcons.AddCircleOutline) { ui.queueLibraryItem(item, QueueAction.Add) }
    if (menu.onServer && item.kind in setOf(LibraryKind.Artist, LibraryKind.Genre, LibraryKind.Year)) {
        entry("Append random release to queue", LmsIcons.DiceRelease) { ui.queueRandomRelease(item) }
    }
    HorizontalDivider()
    if (menu.onServer && favoriteUrl(item) != null) FavoriteMenuItem(item, ui, close)
    if (menu.onServer && item.kind == LibraryKind.Playlist && !item.remote) {
        if (select != null) entry("Rename", LmsIcons.Edit) { menu.edit(PlaylistEdit.Rename, item) }
        entry("Remove duplicates", LmsIcons.RemoveDuplicates) { menu.edit(PlaylistEdit.Duplicates, item) }
        if (select != null) entry("Delete", LmsIcons.DeleteOutline) { menu.edit(PlaylistEdit.Delete, item) }
        else entry("Sort tracks", LmsIcons.Sort) { menu.edit(PlaylistEdit.Sort, item) }
    }
    if (select != null) entry("Select", LmsIcons.CheckBoxOutline, select)
    if (item.kind == LibraryKind.Work) CopyDetailsMenuItem(item.title, item.subtitle, close)
    if (menu.onServer && itemMore(item) != null) entry("More", LmsIcons.More) { ui.openMore(item) }
}

@Composable
private fun FavoriteMenuItem(item: LibraryItem, ui: PlayerUi, close: () -> Unit) {
    val favorite by produceState(false, item) { value = ui.isFavorite(item) }
    if (favorite) MenuEntry("Remove from favorites", LmsIcons.RemoveFavorite) { close(); ui.setFavorite(item, false) }
    else MenuEntry("Add to favorites", LmsIcons.AddFavorite) { close(); ui.setFavorite(item, true) }
}

/** What has to be asked or confirmed before [playlists] change. */
@Composable
private fun PlaylistEditDialog(how: PlaylistEdit, playlists: List<LibraryItem>, canRate: Boolean, ui: PlayerUi, close: () -> Unit) {
    val playlist = playlists.first()
    @Composable
    fun confirm(title: String?, text: String, button: String, action: () -> Unit) = AlertDialog(
        onDismissRequest = close,
        title = title?.let { { Text(it) } },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = { close(); action() }) { Text(button) } },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
    )
    when (how) {
        PlaylistEdit.Rename -> RenameDialog(playlist.title, onDismiss = close) { close(); ui.renamePlaylist(playlist, it) }
        PlaylistEdit.Duplicates -> confirm("Remove duplicate tracks?", "This will remove tracks with the same artist and title.", "Remove") {
            ui.removePlaylistDuplicates(playlist)
        }
        PlaylistEdit.Delete -> confirm(null, if (playlists.size == 1) "Delete '${playlist.title}'?" else "Delete the selected items?", "Delete") {
            ui.deletePlaylists(playlists)
        }
        PlaylistEdit.Sort -> AlertDialog(
            onDismissRequest = close,
            title = { Text("Sort tracks") },
            text = { SortChoices(canRate) { by, single -> close(); ui.sortPlaylist(playlist, by, single) } },
            confirmButton = { TextButton(onClick = close) { Text("Cancel") } },
        )
    }
}

@Composable
internal fun CopyDetailsMenuItem(title: String, subtitle: String?, close: () -> Unit) {
    val context = LocalContext.current
    MenuEntry("Copy details", LmsIcons.ContentCopy) {
        close()
        val text = listOfNotNull(title, subtitle).joinToString(" ")
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(title, text))
    }
}

/** The end of a track's and an album's menu. */
@Composable
private fun DetailsMenuItems(item: LibraryItem, ui: PlayerUi, menu: ItemMenu, close: () -> Unit) {
    CopyDetailsMenuItem(item.title, item.subtitle, close)
    if (item.artworkId != null) MenuEntry("Show image", LmsIcons.Expand) { close(); menu.showPicture(item) }
    if (menu.onServer) MenuEntry("More", LmsIcons.More) { close(); ui.openMore(item) }
}

@Composable
internal fun MenuEntry(text: String, icon: ImageVector, onClick: () -> Unit) =
    DropdownMenuItem(text = { Text(text) }, leadingIcon = { Icon(icon, contentDescription = null) }, onClick = onClick)

/** lms-material's toolbar while items are selected, with its [buttons]. */
@Composable
internal fun SelectionBar(count: Int, seconds: Double, buttons: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(LocalChrome.current.subBar.copy(alpha = 0.6f)).height(64.dp).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Select multiple items", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                val style = MaterialTheme.typography.bodyMedium
                Text("$count", style = style)
                Icon(LmsIcons.CheckBox, contentDescription = "selected", modifier = Modifier.padding(horizontal = 4.dp).size(16.dp))
                if (seconds > 0) Text(formatTime(seconds), style = style, maxLines = 1)
            }
        }
        buttons()
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
}

/** The toolbar for selected library items; every action but Invert ends the selection. */
@Composable
internal fun SelectionToolbar(selection: ItemSelection, ui: PlayerUi, onDelete: (List<LibraryItem>) -> Unit = {}, onRemove: (Map<Int, LibraryItem>) -> Unit) {
    val picked = selection.picked.values.toList()
    @Composable
    fun button(text: String, icon: ImageVector, ends: Boolean = true, action: () -> Unit) =
        IconButton(onClick = { action(); if (ends) selection.rows = emptySet() }, modifier = Modifier.size(40.dp)) { Icon(icon, contentDescription = text) }
    SelectionBar(picked.size, picked.sumOf { it.duration ?: 0.0 }) {
        if (selection.canRemove) button("Remove all selected items", LmsIcons.RemoveCircleOutline, ends = false) { onRemove(selection.picked) }
        if (selection.canDelete && picked.all { it.kind == LibraryKind.Playlist && !it.remote }) {
            button("Delete selected items", LmsIcons.Delete, ends = false) { onDelete(picked) }
        }
        if (picked.all { it.kind == LibraryKind.Track || it.kind == LibraryKind.Album }) button("Add to playlist", LmsIcons.PlaylistAdd) { ui.prepareAddToPlaylist(PlaylistTarget.Items(picked)) }
        button("Append selection to queue", LmsIcons.AddCircleOutline) { ui.queueItems(picked, play = false) }
        button("Play selection shuffled", LmsIcons.PlayShuffle) { ui.queueItems(picked, play = true, shuffle = true) }
        button("Play selection", LmsIcons.PlayCircleOutline) { ui.queueItems(picked, play = true) }
        button("Invert selection", LmsIcons.InvertSelect, ends = false) { selection.invert() }
        button("Cancel", LmsIcons.Cancel) {}
    }
}

/** lms-material's "Set rating": an unrated track starts at three stars. */
@Composable
internal fun RatingDialog(track: LibraryItem, onDismiss: () -> Unit, onRate: (Int) -> Unit) {
    var stars by remember { mutableStateOf(Ratings.stars(track.rating ?: 0).takeIf { it > 0 } ?: 3) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Set rating") },
        text = {
            Column {
                Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                RatingStars(stars * 20, enabled = true) { stars = it }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                TextButton(onClick = { onRate(0) }) { Text("Remove") }
                TextButton(onClick = { onRate(stars) }) { Text("Apply") }
            }
        },
    )
}

@Composable
private fun Thumb(url: String?, authHeader: String?) = Cover(url, authHeader, Modifier.size(48.dp))

@Composable
private fun Cover(url: String?, authHeader: String?, modifier: Modifier) {
    Box(modifier.clip(coverShape()).background(MaterialTheme.colorScheme.surfaceVariant)) {
        CoverImage(url, authHeader, Modifier.fillMaxSize())
    }
}

// --- Offline (downloads) ---------------------------------------------------------------------

/**
 * Downloaded playlists, albums and tracks. Tapping a playlist or album opens it; the Play
 * button plays it on the chosen player (on the phone when that is the offline player).
 */
@Composable
private fun DownloadsList(state: UiState, ui: PlayerUi, menu: ItemMenu) {
    val items = state.libraryItems
    if (items == null) {
        Text("Loading…", Modifier.padding(16.dp))
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item { DownloadSummary(state) }
        if (items.isEmpty()) {
            item {
                Text(
                    "Nothing is on this phone yet. Choose Download in the menu of a playlist, album or track.",
                    Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        libraryRows(items, ui, menu)
        item { Spacer(Modifier.height(88.dp)) }
    }
}

/** "1,204 tracks · 8.3 GB", and what the downloader is doing. */
@Composable
private fun DownloadSummary(state: UiState) {
    val c = state.offline
    if (c.collections.isEmpty()) return
    val lines = listOfNotNull(
        "${c.downloadedCount} ${if (c.downloadedCount == 1) "track" else "tracks"} · ${OfflineUi.formatBytes(c.downloadedBytes)}",
        downloadActivity(state),
    )
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        lines.forEach {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** What the downloader is doing, or why it waits; null when everything is on the phone. */
fun downloadActivity(state: UiState): String? {
    val pending = state.offline.pending.size
    if (pending == 0) return null
    val p = state.downloadProgress
    return when {
        p != null -> {
            val pct = p.total?.takeIf { it > 0 }?.let { " (${(p.bytes * 100 / it).toInt()} %)" }.orEmpty()
            "Downloading ${p.title}$pct · ${p.remaining} to go"
        }
        state.downloadWaiting != null -> "${state.downloadWaiting} · $pending to go"
        else -> "$pending to download"
    }
}

@Composable
private fun DownloadStatusLine(download: DownloadState, state: UiState) {
    val text = when (download) {
        DownloadState.None -> return
        DownloadState.Done -> "On this phone"
        is DownloadState.Downloading -> "${download.done} of ${download.total} on this phone" +
            (downloadActivity(state)?.let { " · $it" }.orEmpty())
    }
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
    )
}

/**
 * The download button of a playlist, album or track: an arrow when it isn't on the phone, a tick
 * when it is (in the accent colour), and a ring while it downloads. It opens Download / Remove.
 */
@Composable
private fun DownloadButton(item: LibraryItem, ui: PlayerUi) {
    var menu by remember { mutableStateOf(false) }
    val download = ui.downloadState(item)
    val accent = LocalChrome.current.accent
    Box {
        IconButton(onClick = { menu = true }) {
            when (download) {
                DownloadState.None -> Icon(PlayerIcons.Download, contentDescription = "Download ${item.title}")
                DownloadState.Done -> Icon(PlayerIcons.DownloadDone, contentDescription = "${item.title} is on this phone", tint = accent)
                is DownloadState.Downloading -> CircularProgressIndicator(
                    progress = { if (download.total > 0) download.done.toFloat() / download.total else 0f },
                    color = accent,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(20.dp).semantics { contentDescription = "Downloading ${item.title}" },
                )
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DownloadMenuItems(item, ui) { menu = false }
        }
    }
}

/** lms-material's "Add to playlist", for an album or track. */
@Composable
private fun AddToPlaylistMenuItem(item: LibraryItem, ui: PlayerUi, close: () -> Unit) {
    if (item.kind != LibraryKind.Track && item.kind != LibraryKind.Album) return
    DropdownMenuItem(
        text = { Text("Add to playlist") },
        leadingIcon = { Icon(LmsIcons.PlaylistAdd, contentDescription = null) },
        onClick = { close(); ui.prepareAddToPlaylist(PlaylistTarget.Library(item)) },
    )
}

/** "Download" or "Remove download", for a menu of a playlist, album or track. */
@Composable
private fun DownloadMenuItems(item: LibraryItem, ui: PlayerUi, close: () -> Unit) {
    if (item.kind != LibraryKind.Track && item.kind != LibraryKind.Album && item.kind != LibraryKind.Playlist) return
    when (ui.downloadState(item)) {
        DownloadState.None -> DropdownMenuItem(
            text = { Text("Download") },
            leadingIcon = { Icon(PlayerIcons.Download, contentDescription = null) },
            onClick = { close(); ui.download(item) },
        )
        else -> DropdownMenuItem(
            text = { Text("Remove download") },
            leadingIcon = { Icon(PlayerIcons.PlaylistRemove, contentDescription = null) },
            onClick = { close(); ui.removeDownload(item) },
        )
    }
}
