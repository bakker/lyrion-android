/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.bakker.lyrion.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.github.bakker.lyrion.core.model.ShuffleMode
import io.github.bakker.lyrion.core.rpc.QueueControl
import io.github.bakker.lyrion.core.rpc.QueueItem
import kotlinx.coroutines.launch

@Composable
fun QueueScreen(state: UiState, vm: MainViewModel) {
    val cover = rememberCover(state.artworkUrl, vm.artworkAuthHeader())
    QueueContent(state, vm, cover)
}

/** lms-material's play queue: count and length, repeat/shuffle/clear, three-line rows. */
@Composable
fun QueueContent(state: UiState, ui: PlayerUi, cover: CoverArt?) {
    val page = state.queue
    val status = state.playerStatus
    var confirmClear by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val settings = LocalInterface.current

    var dialog by remember { mutableStateOf<QueueDialog?>(null) }
    // "Search within list": null when closed, and the place of the match that is lit up.
    var search by remember { mutableStateOf<String?>(null) }
    var match by remember { mutableStateOf<Int?>(null) }
    BackHandler(enabled = search != null) { search = null; match = null }
    // Places in the queue, so a queue that changed starts without a selection.
    val entries = remember(page?.items) { page?.items.orEmpty().map { it.index to it.track.id } }
    var selected by remember(entries) { mutableStateOf(emptySet<Int>()) }
    BackHandler(enabled = selected.isNotEmpty()) { selected = emptySet() }
    var picture by remember { mutableStateOf<String?>(null) }
    val byRelease = settings.queueAlbumStyle
    // The first track of each release, with its whole run: that row carries the release's header.
    val releases = remember(page?.items, byRelease) {
        if (byRelease) QueueControl.releases(page?.items.orEmpty()).associateBy { it.first().index } else emptyMap()
    }

    fun scrollToRow(pos: Int, animate: Boolean) {
        scope.launch { if (animate) listState.animateScrollToItem((pos - 2).coerceAtLeast(0)) else listState.scrollToItem((pos - 2).coerceAtLeast(0)) }
    }
    fun scrollToCurrent(animate: Boolean) {
        val loaded = page ?: return
        val pos = loaded.items.indexOfFirst { it.index == loaded.currentIndex }
        if (pos >= 0) scrollToRow(pos, animate)
    }
    fun find(term: String, backwards: Boolean = false, from: Int = match ?: if (backwards) 0 else -1) {
        match = QueueControl.find(page?.items.orEmpty(), term, from, backwards)
        match?.let { scrollToRow(it, animate = true) }
    }
    // "Auto-scroll to current track": into view when the queue first loads, and with every new track.
    var scrolled by remember { mutableStateOf(false) }
    LaunchedEffect(page?.currentIndex, page != null, settings.queueAutoScroll) {
        if (page == null || !settings.queueAutoScroll) return@LaunchedEffect
        scrollToCurrent(animate = scrolled)
        scrolled = true
    }

    PlayerShell(
        state,
        ui,
        cover,
        bottomBar = { BrowseBar(state, ui, cover, PlayerTab.Queue) },
        backdrop = Backdrop.Queue,
    ) {
        val chrome = LocalChrome.current
        val repeat = ui.repeatState(state)
        val term = search
        if (selected.isNotEmpty()) {
            QueueSelectionToolbar(page?.items.orEmpty(), selected, ui) { selected = it }
        } else if (term != null) {
            QueueSearchBar(
                term,
                found = term.isBlank() || match != null,
                onTerm = { search = it; find(it, from = -1) },
                onStep = { back -> find(term, back) },
                onClose = { search = null; match = null },
            )
        } else SubToolbar(
            title = when {
                page == null -> "Queue"
                page.total == 1 -> "1 Track"
                else -> "${page.total} Tracks"
            },
            subtitle = page?.duration?.let(::formatTime) ?: "",
        ) {
            Box {
                IconButton(onClick = { menu = true }) { Icon(PlayerIcons.MoreVert, contentDescription = "More") }
                // lms-material's queue menu, in its order and wording.
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    QueueMenuItems(
                        online = !state.isOffline,
                        tracks = page?.total ?: 0,
                        otherPlayers = state.status?.players.orEmpty().any { it.id != state.selectedPlayerId },
                        byRelease = byRelease,
                        onSave = { saving = true; ui.prepareSaveQueue() },
                        onScroll = { scrollToCurrent(animate = true) },
                        onSearch = { search = "" },
                        onToggleView = ui::toggleQueueView,
                        onOpen = { dialog = it },
                    ) { menu = false }
                }
            }
            if (status != null) {
                ModeButton(
                    icon = repeat.icon,
                    symbol = null,
                    on = repeat != RepeatState.Off,
                    caption = null,
                    description = repeat.label,
                    onClick = ui::cycleRepeat,
                    size = 24,
                )
                ModeButton(
                    icon = status.shuffle.icon,
                    symbol = null,
                    on = status.shuffle != ShuffleMode.Off,
                    caption = if (status.shuffle == ShuffleMode.Releases) "releases" else null,
                    description = "Shuffle: " + status.shuffle.name.lowercase(),
                    onClick = ui::cycleShuffle,
                    size = 24,
                )
            }
            IconButton(onClick = { confirmClear = true }, enabled = page != null && page.total > 0) {
                Icon(LmsIcons.QueueClear, contentDescription = "Clear the queue")
            }
        }
        when {
            page == null -> Text("Loading…", Modifier.padding(16.dp))
            page.items.isEmpty() -> Text("The queue is empty.", Modifier.padding(16.dp))
            else -> LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState) {
                val last = page.items.last().index
                itemsIndexed(page.items, key = { _, it -> it.index }) { pos, item ->
                    releases[item.index]?.let { ReleaseHeader(it, ui) }
                    QueueRow(
                        item, current = item.index == page.currentIndex, ui = ui, accent = chrome.accent,
                        found = pos == match, inRelease = byRelease,
                        selected = (item.index in selected).takeIf { selected.isNotEmpty() },
                        onSelect = { selected = if (item.index in selected) selected - item.index else selected + item.index },
                    ) { close ->
                        QueueRowMenuItems(
                            item, page.currentIndex, last, online = !state.isOffline, ui, selected - item.index,
                            onSelect = { selected = selected + item.index },
                            onMoveHere = { ui.moveQueueEntries(selected, item.index); selected = emptySet() },
                            onShowPicture = { picture = it },
                            close = close,
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                }
            }
        }
        state.queueMessage?.let {
            Text(
                it,
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.inverseSurface).padding(16.dp),
                color = MaterialTheme.colorScheme.inverseOnSurface,
            )
        }
    }

    val saveInfo = state.saveQueue
    if (saving && saveInfo != null) {
        SaveQueueDialog(
            info = saveInfo,
            currentName = page?.playlistName,
            onSave = { name, download -> saving = false; ui.saveQueueAs(name, download) },
            onDismiss = { saving = false; ui.dismissSaveQueue() },
        )
    }

    QueueDialogs(dialog, state, ui) { dialog = null }
    picture?.let { url ->
        Dialog(onDismissRequest = { picture = null }) {
            CoverImage(url, ui.artworkAuthHeader(), Modifier.fillMaxWidth().aspectRatio(1f).clickable { picture = null })
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear the queue?") },
            text = { Text("This removes all tracks from this player's queue and stops playback.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    ui.clearWholeQueue()
                }) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun QueueRow(
    item: QueueItem,
    current: Boolean,
    ui: PlayerUi,
    accent: androidx.compose.ui.graphics.Color,
    found: Boolean = false,
    inRelease: Boolean = false,
    /** Whether it is selected; null while nothing is, and a tap plays. */
    selected: Boolean? = null,
    onSelect: () -> Unit = {},
    menuItems: @Composable (close: () -> Unit) -> Unit,
) {
    val track = item.track
    var menu by remember { mutableStateOf(false) }
    val settings = LocalInterface.current
    val context = settings.queueContext
    val artists = track.credits?.takeIf { context }
        ?: listOfNotNull(track.artist, track.albumArtist?.takeIf { it != track.artist }).joinToString(" • ")
    val album = track.album?.let { (if (context) "from " else "") + it + (track.year?.let { y -> " ($y)" } ?: "") }
    // Two lines ("Three lines for track view" off) put the album after the artist, beside a smaller cover.
    val two = !settings.queueThreeLines
    Row(
        Modifier.fillMaxWidth()
            .background(if (found) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f) else if (current) accent.copy(alpha = 0.28f) else androidx.compose.ui.graphics.Color.Transparent)
            .clickable { if (selected != null) onSelect() else ui.playFromQueue(item.index) }
            .padding(start = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected != null) {
            Box(Modifier.size(if (two || inRelease) 52.dp else 76.dp), contentAlignment = Alignment.Center) { SelectBox(selected) }
        } else if (inRelease) {
            // The cover is in the release's header.
            Box(Modifier.width(52.dp), contentAlignment = Alignment.Center) {
                if (current) Icon(PlayerIcons.PlayCircle, contentDescription = "Playing", modifier = Modifier.size(22.dp))
            }
        } else Box(Modifier.size(if (two) 52.dp else 76.dp).clip(coverShape(3.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
            CoverImage(ui.trackCoverUrl(track, 150), ui.artworkAuthHeader(), Modifier.fillMaxSize())
            if (current) {
                Icon(
                    PlayerIcons.PlayCircle,
                    contentDescription = "Playing",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.align(Alignment.TopEnd).padding(if (two) 2.dp else 4.dp).size(if (two) 18.dp else 22.dp)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f), CircleShape),
                )
            }
        }
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            Text(
                listOfNotNull(trackNumberLabel(track).takeIf { settings.queueTrackNumber }, track.title).joinToString(" • "),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (current) FontWeight.SemiBold else null,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!inRelease) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (two) listOfNotNull(artists.ifEmpty { null }, album).joinToString(if (context) " " else " • ") else artists,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                track.duration?.let {
                    Text(formatTime(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (!two && !inRelease) Text(
                album.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (inRelease) track.duration?.let {
            Text(formatTime(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box {
            IconButton(onClick = { menu = true }, modifier = Modifier.size(width = 32.dp, height = 48.dp)) {
                Icon(PlayerIcons.MoreVert, contentDescription = "Actions for ${track.title}", modifier = Modifier.size(20.dp))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                menuItems { menu = false }
            }
        }
    }
}
