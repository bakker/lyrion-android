/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.bakker.lyrion.core.rpc.Pins
import io.github.bakker.lyrion.core.rpc.SbItem
import io.github.bakker.lyrion.core.rpc.SbPage
import io.github.bakker.lyrion.core.rpc.SbVerb
import io.github.bakker.lyrion.core.rpc.SlimBrowse
import io.github.bakker.lyrion.core.rpc.TopMenu

/** lms-material's icon for each top entry of Browse (js/browse-page.js initItems). */
val TopMenu.icon: ImageVector
    get() = when (this) {
        TopMenu.Radio -> LmsIcons.RadioTower
        TopMenu.Favorites -> LmsIcons.Favorite
        TopMenu.Apps -> LmsIcons.Apps
    }

/**
 * A SlimBrowse list (Radio, Favorites, Apps and everything below them), as lms-material's browse
 * page shows one: icon, title and subtitle per row, a menu for what can be played, headers, text,
 * and search fields that ask for a term.
 */
@Composable
fun SlimBrowseList(state: UiState, ui: PlayerUi, view: LibraryView.Menu) {
    val page = state.browsePage
    if (page == null) {
        Text("Loading…", Modifier.padding(16.dp))
        return
    }
    var asking by remember { mutableStateOf<SbItem?>(null) }
    val inFavorites = view.top == TopMenu.Favorites || view.command.cmd.firstOrNull() == "favorites"
    val sort = inFavorites && LocalInterface.current.sortFavorites
    val items = remember(page, sort) { if (sort) page.items.sortedFavorites() else page.items }
    LazyColumn(Modifier.fillMaxSize()) {
        page.text?.let { text -> item { BlockText(text) } }
        if (page.items.isEmpty() && page.text == null) item { Text("Empty", Modifier.padding(16.dp)) }
        itemsIndexed(items, key = { i, it -> "$i-${it.title}" }) { _, item ->
            when {
                item.isHeader -> BrowseHeader(item.title)
                item.textarea != null -> BlockText(item.textarea!!)
                else -> SlimBrowseRow(item, page, ui, inFavorites, onAsk = { asking = item })
            }
        }
        if (page.total > page.items.size) {
            item {
                Text(
                    "Showing ${page.items.size} of ${page.total}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
    asking?.let { item ->
        TermDialog(item.title, onDismiss = { asking = null }) { term ->
            asking = null
            ui.browseTap(item, term)
        }
    }
}

/** "Sort favorites list": folders first, then by name, as lms-material sorts them. */
internal fun List<SbItem>.sortedFavorites(): List<SbItem> =
    sortedWith(compareByDescending<SbItem> { it.hasItems && !it.isPlayable }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.title })

@Composable
private fun SlimBrowseRow(item: SbItem, page: SbPage, ui: PlayerUi, inFavorites: Boolean, onAsk: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val verbs = listOf(SbVerb.Play, SbVerb.PlayNext, SbVerb.Add).filter { item.isPlayable && SlimBrowse.offers(item, it, page.base) }
    val more = SlimBrowse.offers(item, SbVerb.More, page.base)
    val canFavorite = !inFavorites && item.favoriteUrl != null
    val canUnfavorite = inFavorites && item.favoriteId != null
    val pin = Pins.browseItem(item, page.base)
    val hasMenu = verbs.isNotEmpty() || more || canFavorite || canUnfavorite || pin != null
    val subtitle = item.subtitle
    val supporting: (@Composable () -> Unit)? = if (subtitle != null) {
        { Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    } else {
        null
    }
    val trailing: (@Composable () -> Unit)? = if (!hasMenu) null else {
        {
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(PlayerIcons.MoreVert, contentDescription = "Actions for ${item.title}")
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    verbs.forEach { verb ->
                        DropdownMenuItem(text = { Text(verb.label) }, onClick = { menu = false; ui.browseRun(item, verb) })
                    }
                    if (canFavorite) {
                        DropdownMenuItem(text = { Text("Add to favorites") }, onClick = { menu = false; ui.browseFavorite(item, true) })
                    }
                    if (canUnfavorite) {
                        DropdownMenuItem(text = { Text("Remove from favorites") }, onClick = { menu = false; ui.browseFavorite(item, false) })
                    }
                    if (pin != null) PinMenuItem(pin, ui.isPinned(pin.id), ui) { menu = false }
                    if (more) {
                        DropdownMenuItem(text = { Text("More") }, onClick = { menu = false; ui.browseRun(item, SbVerb.More) })
                    }
                }
            }
        }
    }
    ListItem(
        headlineContent = {
            Text(item.title, maxLines = if (item.isText) 4 else 1, overflow = TextOverflow.Ellipsis)
        },
        supportingContent = supporting,
        leadingContent = {
            when {
                item.input -> ListIcon(PlayerIcons.Search)
                inFavorites && item.type == null && item.hasItems && item.icon == null -> ListIcon(LmsIcons.FolderFavorite)
                else -> ui.browseImageUrl(item.icon, 300)?.let { url ->
                    Box(Modifier.size(48.dp).clip(coverShape()).background(MaterialTheme.colorScheme.surfaceVariant)) {
                        CoverImage(url, ui.artworkAuthHeader(), Modifier.fillMaxSize())
                    }
                } ?: ListIcon(if (item.isPlayable) PlayerIcons.MusicNote else LmsIcons.List)
            }
        },
        trailingContent = trailing,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(enabled = !(item.isText && item.actions["go"] == null)) {
            if (item.input) onAsk() else ui.browseTap(item)
        },
    )
}

/** lms-material's wording for its item menu (js/constants.js ACTIONS). */
private val SbVerb.label: String
    get() = when (this) {
        SbVerb.Play -> "Play now"
        SbVerb.PlayNext -> "Play next"
        SbVerb.Add -> "Append to queue"
        SbVerb.More -> "More"
        SbVerb.Go -> "Open"
    }

@Composable
internal fun ListIcon(icon: ImageVector) {
    Box(Modifier.size(48.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun BrowseHeader(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = LocalChrome.current.accent,
        modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f)).padding(16.dp),
    )
}

@Composable
private fun BlockText(text: String) {
    Text(
        text.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n").replace(Regex("<[^>]+>"), ""),
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(16.dp),
    )
}

/** Asks for the term of a search or entry item, as lms-material's text field in the list. */
@Composable
private fun TermDialog(title: String, onDismiss: () -> Unit, onSubmit: (String) -> Unit) {
    var term by rememberSaveable { mutableStateOf("") }
    val submit = { if (term.isNotBlank()) onSubmit(term.trim()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = term,
                onValueChange = { term = it },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit() }),
            )
        },
        confirmButton = { TextButton(onClick = submit, enabled = term.isNotBlank()) { Text("Search") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** lms-material's Extras: the plugin pages the Material Skin plugin lists, opened in the app. */
@Composable
fun ExtrasList(state: UiState, ui: PlayerUi) {
    val extras = state.extras
    if (extras == null) {
        Text("Loading…", Modifier.padding(16.dp))
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        if (extras.isEmpty()) {
            item {
                Text(
                    "No extras. They come from plugins, and need the Material Skin plugin on the server.",
                    Modifier.padding(16.dp),
                )
            }
        }
        items(extras, key = { it.id }) { extra ->
            ListItem(
                headlineContent = { Text(extra.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingContent = {
                    ui.browseImageUrl(extra.icon, 300)?.let { url ->
                        Box(Modifier.size(48.dp)) { CoverImage(url, ui.artworkAuthHeader(), Modifier.fillMaxSize()) }
                    } ?: ListIcon(LmsIcons.Extension)
                },
                trailingContent = {
                    // lms-material's Extras entries have one menu entry: Pin / Un-pin.
                    var menu by remember { mutableStateOf(false) }
                    val pin = Pins.extra(extra)
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(PlayerIcons.MoreVert, contentDescription = "Actions for ${extra.title}") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            PinMenuItem(pin, ui.isPinned(pin.id), ui) { menu = false }
                        }
                    }
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable { ui.openExtra(extra) },
            )
        }
    }
}
