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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import io.github.bakker.lyrion.core.rpc.BrowseCategory
import io.github.bakker.lyrion.core.rpc.LibraryItem
import io.github.bakker.lyrion.core.rpc.LibraryKind
import io.github.bakker.lyrion.core.rpc.QueueAction

@Composable
fun LibraryScreen(state: UiState, vm: MainViewModel) {
    val view = state.libraryStack.lastOrNull() ?: LibraryView.Home
    val title = when (view) {
        LibraryView.Home -> "My Music"
        is LibraryView.Category -> view.category.title
        is LibraryView.Albums -> view.artistName ?: "Albums"
        is LibraryView.WorkAlbums -> view.work.title
        is LibraryView.Tracks -> view.album.title
        is LibraryView.Search -> "\"${view.term}\""
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { TextButton(onClick = vm::libraryBack) { Text("Back") } },
                actions = {
                    if (view == LibraryView.Category(BrowseCategory.RandomReleases)) {
                        TextButton(onClick = vm::libraryRefresh) { Text("Shuffle") }
                    }
                },
            )
        },
        bottomBar = {
            state.libraryMessage?.let {
                Text(
                    it,
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.inverseSurface).padding(16.dp),
                    color = MaterialTheme.colorScheme.inverseOnSurface,
                )
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (view) {
                LibraryView.Home -> LibraryHome(vm)
                is LibraryView.Search -> SearchResultsList(state, vm)
                is LibraryView.Category -> if (view.category.showsAlbums) AlbumGrid(state, vm) else ItemList(state, vm, view)
                is LibraryView.Albums, is LibraryView.WorkAlbums -> AlbumGrid(state, vm, view)
                else -> ItemList(state, vm, view)
            }
        }
    }
}

@Composable
private fun LibraryHome(vm: MainViewModel) {
    var term by rememberSaveable { mutableStateOf("") }
    val submit = { if (term.isNotBlank()) vm.libraryOpen(LibraryView.Search(term.trim())) }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = term,
                onValueChange = { term = it },
                label = { Text("Search artists, albums, tracks") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit() }),
                modifier = Modifier.weight(1f),
            )
        }
        BrowseCategory.Section.entries.forEach { section ->
            Text(
                section.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp),
            )
            BrowseCategory.entries.filter { it.section == section }.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                    row.forEach { category ->
                        CategoryTile(category, Modifier.weight(1f)) { vm.libraryOpen(LibraryView.Category(category)) }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun CategoryTile(category: BrowseCategory, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).padding(vertical = 12.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(category.symbol, fontSize = 30.sp)
        }
        Text(
            category.title,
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
private fun AlbumGrid(state: UiState, vm: MainViewModel, view: LibraryView? = null) {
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
                    Button(onClick = { vm.queueLibraryItem(header, QueueAction.Play) }) { Text("Play all") }
                    OutlinedButton(onClick = { vm.queueLibraryItem(header, QueueAction.Add) }) { Text("Add all") }
                }
            }
        }
        if (items.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) { Text("Nothing here.", Modifier.padding(8.dp)) }
        }
        items(items, key = { "${it.kind}-${it.id}" }) { item -> AlbumTile(item, vm) }
    }
}

@Composable
private fun AlbumTile(item: LibraryItem, vm: MainViewModel) {
    Column(Modifier.padding(6.dp).clip(MaterialTheme.shapes.small).clickable { vm.libraryTap(item) }) {
        Cover(vm.coverUrl(item, 300), vm.artworkAuthHeader(), Modifier.fillMaxWidth().aspectRatio(1f))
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
        Row {
            TextButton(onClick = { vm.queueLibraryItem(item, QueueAction.Play) }) { Text("Play") }
            TextButton(onClick = { vm.queueLibraryItem(item, QueueAction.Add) }) { Text("Add") }
        }
    }
}

@Composable
private fun ItemList(state: UiState, vm: MainViewModel, view: LibraryView) {
    val items = state.libraryItems
    if (items == null) {
        Text("Loading…", Modifier.padding(16.dp))
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        if (view is LibraryView.Tracks) {
            item {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { vm.queueLibraryItem(view.album, QueueAction.Play) }) { Text("Play album") }
                    OutlinedButton(onClick = { vm.queueLibraryItem(view.album, QueueAction.Add) }) { Text("Add to queue") }
                }
            }
        }
        if (items.isEmpty()) item { Text("Nothing here.", Modifier.padding(16.dp)) }
        libraryRows(items, vm)
    }
}

@Composable
private fun SearchResultsList(state: UiState, vm: MainViewModel) {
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
        section("Artists", r.artists, vm)
        section("Albums", r.albums, vm)
        section("Tracks", r.tracks, vm)
    }
}

private fun LazyListScope.section(name: String, items: List<LibraryItem>, vm: MainViewModel) {
    if (items.isEmpty()) return
    item {
        Text(
            name,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
        )
    }
    libraryRows(items, vm)
}

private fun LazyListScope.libraryRows(items: List<LibraryItem>, vm: MainViewModel) {
    items(items, key = { "${it.kind}-${it.id}" }) { item -> LibraryRow(item, vm) }
}

@Composable
private fun LibraryRow(item: LibraryItem, vm: MainViewModel) {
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
        { Thumb(vm.coverUrl(item), vm.artworkAuthHeader()) }
    }
    ListItem(
        headlineContent = { Text(prefix + item.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = supporting,
        leadingContent = leading,
        trailingContent = {
            Row {
                if (item.kind != LibraryKind.Artist && item.kind != LibraryKind.Work) {
                    TextButton(onClick = { vm.queueLibraryItem(item, QueueAction.Play) }) { Text("Play") }
                }
                TextButton(onClick = { vm.queueLibraryItem(item, QueueAction.Add) }) { Text("Add") }
            }
        },
        modifier = Modifier.clickable { vm.libraryTap(item) },
    )
}

@Composable
private fun Thumb(url: String?, authHeader: String?) = Cover(url, authHeader, Modifier.size(48.dp))

@Composable
private fun Cover(url: String?, authHeader: String?, modifier: Modifier) {
    val context = LocalContext.current
    Box(
        modifier.clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        if (url != null) {
            AsyncImage(
                model = ImageRequest.Builder(context).data(url).apply {
                    if (authHeader != null) httpHeaders(NetworkHeaders.Builder().set("Authorization", authHeader).build())
                }.build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
