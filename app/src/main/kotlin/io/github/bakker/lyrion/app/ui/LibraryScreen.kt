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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import io.github.bakker.lyrion.core.rpc.LibraryItem
import io.github.bakker.lyrion.core.rpc.LibraryKind
import io.github.bakker.lyrion.core.rpc.QueueAction

@Composable
fun LibraryScreen(state: UiState, vm: MainViewModel) {
    val view = state.libraryStack.lastOrNull() ?: LibraryView.Home
    val title = when (view) {
        LibraryView.Home -> "Library"
        LibraryView.Artists -> "Artists"
        is LibraryView.Albums -> view.artistName ?: "Albums"
        is LibraryView.Tracks -> view.album.title
        is LibraryView.Search -> "\"${view.term}\""
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { TextButton(onClick = vm::libraryBack) { Text("Back") } },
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
                else -> ItemList(state, vm, view)
            }
        }
    }
}

@Composable
private fun LibraryHome(vm: MainViewModel) {
    var term by rememberSaveable { mutableStateOf("") }
    val submit = { if (term.isNotBlank()) vm.libraryOpen(LibraryView.Search(term.trim())) }
    Column {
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
        HorizontalDivider()
        ListItem(
            headlineContent = { Text("Artists") },
            modifier = Modifier.clickable { vm.libraryOpen(LibraryView.Artists) },
        )
        ListItem(
            headlineContent = { Text("Albums") },
            modifier = Modifier.clickable { vm.libraryOpen(LibraryView.Albums(null, null)) },
        )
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
        if (view is LibraryView.Albums && view.artistId != null) {
            item {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val artist = LibraryItem(LibraryKind.Artist, view.artistId, view.artistName ?: "")
                    Button(onClick = { vm.queueLibraryItem(artist, QueueAction.Play) }) { Text("Play all") }
                    OutlinedButton(onClick = { vm.queueLibraryItem(artist, QueueAction.Add) }) { Text("Add all") }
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
                if (item.kind != LibraryKind.Artist) {
                    TextButton(onClick = { vm.queueLibraryItem(item, QueueAction.Play) }) { Text("Play") }
                }
                TextButton(onClick = { vm.queueLibraryItem(item, QueueAction.Add) }) { Text("Add") }
            }
        },
        modifier = Modifier.clickable { vm.libraryTap(item) },
    )
}

@Composable
private fun Thumb(url: String?, authHeader: String?) {
    val context = LocalContext.current
    Box(
        Modifier.size(48.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant),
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
