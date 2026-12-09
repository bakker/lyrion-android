/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.bakker.lyrion.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bakker.lyrion.core.rpc.BrowseCategory
import io.github.bakker.lyrion.core.rpc.LibraryItem
import io.github.bakker.lyrion.core.rpc.LibraryKind
import io.github.bakker.lyrion.core.rpc.QueueAction

@Composable
fun LibraryScreen(state: UiState, vm: MainViewModel) {
    val cover = rememberCover(state.artworkUrl, vm.artworkAuthHeader())
    LibraryContent(state, vm, cover)
}

/** Browse: lms-material's Home (New Music, Explore) and the pages below it, with the mini player. */
@Composable
fun LibraryContent(state: UiState, ui: PlayerUi, cover: CoverArt?) {
    val view = state.libraryStack.lastOrNull() ?: LibraryView.Home
    val title = when (view) {
        LibraryView.Home -> "Home"
        LibraryView.MyMusic -> "My Music"
        is LibraryView.Category -> view.category.title
        is LibraryView.Albums -> view.artistName ?: "Albums"
        is LibraryView.WorkAlbums -> view.work.title
        is LibraryView.Tracks -> view.album.title
        is LibraryView.Search -> "\"${view.term}\""
        LibraryView.Playlists -> "Playlists"
        is LibraryView.PlaylistTracks -> view.playlist.title
        LibraryView.Downloads -> "On this phone"
        is LibraryView.Downloaded -> view.item.title
    }
    val home = state.libraryStack.firstOrNull() ?: LibraryView.Home
    var searching by rememberSaveable { mutableStateOf(false) }
    PlayerShell(
        state,
        ui,
        cover,
        bottomBar = { MiniPlayer(state, ui, cover, PlayerIcons.QueueMusic, "Queue", ui::openQueue) },
    ) {
        SubToolbar(title, onBack = if (state.libraryStack.size <= 1) null else ui::libraryBack) {
            if (view == LibraryView.Category(BrowseCategory.RandomReleases)) {
                IconButton(onClick = ui::libraryRefresh) { Icon(PlayerIcons.Dice, contentDescription = "New random releases") }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (view) {
                LibraryView.Home -> LibraryHome(state, ui)
                LibraryView.MyMusic -> MyMusic(ui)
                is LibraryView.Search -> SearchResultsList(state, ui)
                is LibraryView.Category -> if (view.category.showsAlbums) AlbumGrid(state, ui) else ItemList(state, ui, view)
                is LibraryView.Albums, is LibraryView.WorkAlbums -> AlbumGrid(state, ui, view)
                LibraryView.Downloads -> DownloadsList(state, ui)
                else -> ItemList(state, ui, view)
            }
            if ((view == LibraryView.Home || view == LibraryView.MyMusic) && home == LibraryView.Home) {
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
    if (searching) SearchDialog(onDismiss = { searching = false }) { term ->
        searching = false
        ui.libraryOpen(LibraryView.Search(term))
    }
}

@Composable
private fun SearchDialog(onDismiss: () -> Unit, onSearch: (String) -> Unit) {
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
private fun LibraryHome(state: UiState, ui: PlayerUi) {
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
                items(newMusic, key = { it.id }) { AlbumCard(it, ui) }
            }
        }
        HomeSection(PlayerIcons.MusicNote, "Explore")
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp)) {
            ExploreTile(PlayerIcons.LibraryMusic, "My Music", Modifier.weight(1f)) { ui.libraryOpen(LibraryView.MyMusic) }
            ExploreTile(PlayerIcons.Dice, "Random Releases", Modifier.weight(1f)) {
                ui.libraryOpen(LibraryView.Category(BrowseCategory.RandomReleases))
            }
            ExploreTile(PlayerIcons.NewReleases, "New Music", Modifier.weight(1f)) {
                ui.libraryOpen(LibraryView.Category(BrowseCategory.NewMusic))
            }
        }
        if (state.offline.collections.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                ExploreTile(PlayerIcons.DownloadDone, "On this phone", Modifier.weight(1f)) { ui.libraryOpen(LibraryView.Downloads) }
                Spacer(Modifier.weight(2f))
            }
        }
        Spacer(Modifier.height(88.dp))
    }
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
private fun AlbumCard(item: LibraryItem, ui: PlayerUi) {
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.width(144.dp).padding(6.dp).clip(MaterialTheme.shapes.small).clickable { ui.libraryTap(item) }) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
            CoverImage(ui.coverUrl(item, 300), ui.artworkAuthHeader(), Modifier.fillMaxSize())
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
                    DropdownMenuItem(text = { Text("Play") }, onClick = { menu = false; ui.queueLibraryItem(item, QueueAction.Play) })
                    DropdownMenuItem(text = { Text("Add to queue") }, onClick = { menu = false; ui.queueLibraryItem(item, QueueAction.Add) })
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

@Composable
private fun ExploreTile(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).padding(vertical = 16.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(72.dp))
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

/** The library by artist and by release, as on lms-material's My Music page. */
@Composable
private fun MyMusic(ui: PlayerUi) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Text(
            "Playlists",
            style = MaterialTheme.typography.titleMedium,
            color = LocalChrome.current.accent,
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            SymbolTile("\uD83C\uDFB6", "Playlists", Modifier.weight(1f)) { ui.libraryOpen(LibraryView.Playlists) }
            Spacer(Modifier.weight(2f))
        }
        BrowseCategory.Section.entries.forEach { section ->
            Text(
                section.title,
                style = MaterialTheme.typography.titleMedium,
                color = LocalChrome.current.accent,
                modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
            )
            BrowseCategory.entries.filter { it.section == section }.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                    row.forEach { category ->
                        CategoryTile(category, Modifier.weight(1f)) { ui.libraryOpen(LibraryView.Category(category)) }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        Spacer(Modifier.height(88.dp))
    }
}

@Composable
private fun CategoryTile(category: BrowseCategory, modifier: Modifier, onClick: () -> Unit) =
    SymbolTile(category.symbol, category.title, modifier, onClick)

@Composable
private fun SymbolTile(symbol: String, title: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).padding(vertical = 12.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(symbol, fontSize = 30.sp)
        }
        Text(
            title,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

/** A symbol per entry; emoji keep the app free of an icon library. */
private val BrowseCategory.symbol: String
    get() = when (this) {
        BrowseCategory.AlbumArtists -> "\uD83E\uDDD1\u200D\uD83C\uDFA4" // singer
        BrowseCategory.AllArtists -> "\uD83D\uDC65" // people
        BrowseCategory.PopularArtists -> "\u2764\uFE0F"
        BrowseCategory.NewArtists -> "\u2728"
        BrowseCategory.RecentlyPlayed -> "\uD83D\uDD58"
        BrowseCategory.Releases -> "\uD83D\uDCBF"
        BrowseCategory.RandomReleases -> "\uD83C\uDFB2"
        BrowseCategory.Compilations -> "\uD83D\uDCC0"
        BrowseCategory.Works -> "\uD83C\uDFBC"
        BrowseCategory.NewMusic -> "\uD83C\uDD95"
        BrowseCategory.PopularAlbums -> "\uD83D\uDD25"
    }

/** Albums as a grid of covers; tap opens the album, the buttons play or add it. */
@Composable
private fun AlbumGrid(state: UiState, ui: PlayerUi, view: LibraryView? = null) {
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
        items(items, key = { "${it.kind}-${it.id}" }) { item -> AlbumTile(item, ui) }
    }
}

@Composable
private fun AlbumTile(item: LibraryItem, ui: PlayerUi) {
    Column(Modifier.padding(6.dp).clip(MaterialTheme.shapes.small).clickable { ui.libraryTap(item) }) {
        Cover(ui.coverUrl(item, 300), ui.artworkAuthHeader(), Modifier.fillMaxWidth().aspectRatio(1f))
        Text(
            item.title,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
        Text(
            item.subtitle.orEmpty(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { ui.queueLibraryItem(item, QueueAction.Play) }) { Text("Play") }
            TextButton(onClick = { ui.queueLibraryItem(item, QueueAction.Add) }) { Text("Add") }
            Spacer(Modifier.weight(1f))
            DownloadButton(item, ui)
        }
    }
}

@Composable
private fun ItemList(state: UiState, ui: PlayerUi, view: LibraryView) {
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
        libraryRows(items, ui)
    }
}

@Composable
private fun SearchResultsList(state: UiState, ui: PlayerUi) {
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
        section("Artists", r.artists, ui)
        section("Albums", r.albums, ui)
        section("Tracks", r.tracks, ui)
    }
}

private fun LazyListScope.section(name: String, items: List<LibraryItem>, ui: PlayerUi) {
    if (items.isEmpty()) return
    item {
        Text(
            name,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
        )
    }
    libraryRows(items, ui)
}

private fun LazyListScope.libraryRows(items: List<LibraryItem>, ui: PlayerUi) {
    items(items, key = { "${it.kind}-${it.id}" }) { item -> LibraryRow(item, ui) }
}

@Composable
private fun LibraryRow(item: LibraryItem, ui: PlayerUi) {
    val prefix = item.trackNumber?.let { "$it. " }.orEmpty()
    val subtitle = item.subtitle
    val supporting: (@Composable () -> Unit)? = if (subtitle != null) {
        { Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    } else {
        null
    }
    val leading: (@Composable () -> Unit)? = if (item.kind == LibraryKind.Artist) {
        null
    } else {
        { Thumb(ui.coverUrl(item), ui.artworkAuthHeader()) }
    }
    ListItem(
        headlineContent = { Text(prefix + item.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = supporting,
        leadingContent = leading,
        trailingContent = {
            Row {
                if (item.kind != LibraryKind.Artist && item.kind != LibraryKind.Work) {
                    TextButton(onClick = { ui.queueLibraryItem(item, QueueAction.Play) }) { Text("Play") }
                }
                TextButton(onClick = { ui.queueLibraryItem(item, QueueAction.Add) }) { Text("Add") }
                if (item.kind == LibraryKind.Track || item.kind == LibraryKind.Playlist || item.kind == LibraryKind.Album) {
                    DownloadButton(item, ui)
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable { ui.libraryTap(item) },
    )
}

@Composable
private fun Thumb(url: String?, authHeader: String?) = Cover(url, authHeader, Modifier.size(48.dp))

@Composable
private fun Cover(url: String?, authHeader: String?, modifier: Modifier) {
    Box(modifier.clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant)) {
        CoverImage(url, authHeader, Modifier.fillMaxSize())
    }
}

// --- Offline (downloads) ---------------------------------------------------------------------

/**
 * Downloaded playlists, albums and tracks. Tapping a playlist or album opens it; the Play and Add
 * buttons play it on the chosen player (on the phone when that is the offline player).
 */
@Composable
private fun DownloadsList(state: UiState, ui: PlayerUi) {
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
        libraryRows(items, ui)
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
