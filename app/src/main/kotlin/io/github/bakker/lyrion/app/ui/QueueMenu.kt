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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.bakker.lyrion.core.rpc.QueueAction
import io.github.bakker.lyrion.core.rpc.QueueItem
import io.github.bakker.lyrion.core.rpc.QueueRemove
import io.github.bakker.lyrion.core.rpc.QueueSort
import io.github.bakker.lyrion.core.rpc.QueueTransfer

/** What the queue's menu asks more about. */
internal enum class QueueDialog { Transfer, Sort, Duplicates, Url }

/** lms-material's queue menu, in its order and wording; offline only what works on the phone alone. */
@Composable
internal fun QueueMenuItems(
    online: Boolean,
    tracks: Int,
    otherPlayers: Boolean,
    byRelease: Boolean,
    onSave: () -> Unit,
    onScroll: () -> Unit,
    onSearch: () -> Unit,
    onToggleView: () -> Unit,
    onOpen: (QueueDialog) -> Unit,
    close: () -> Unit,
) {
    @Composable
    fun entry(text: String, icon: ImageVector, enabled: Boolean = true, action: () -> Unit) = DropdownMenuItem(
        text = { Text(text) },
        leadingIcon = { Icon(icon, contentDescription = null) },
        enabled = enabled,
        onClick = { close(); action() },
    )
    if (online) {
        entry("Save queue", PlayerIcons.Save, tracks > 0, onSave)
        entry("Transfer queue to another player", LmsIcons.SwapHoriz, tracks > 0 && otherPlayers) { onOpen(QueueDialog.Transfer) }
    }
    entry("Scroll queue to current track", LmsIcons.CurrentTrack, tracks > 1, onScroll)
    entry("Search within list", LmsIcons.TextSearch, tracks > 1, onSearch)
    if (online) {
        entry("Sort queue", LmsIcons.Sort, tracks > 1) { onOpen(QueueDialog.Sort) }
        entry("Remove duplicates", LmsIcons.RemoveDuplicates, tracks > 1) { onOpen(QueueDialog.Duplicates) }
        entry("Add URL to queue", LmsIcons.AddStream) { onOpen(QueueDialog.Url) }
    }
    HorizontalDivider()
    entry("Toggle view", if (byRelease) PlayerIcons.MusicNote else LmsIcons.Album, action = onToggleView)
}

@Composable
internal fun QueueDialogs(open: QueueDialog?, state: UiState, ui: PlayerUi, close: () -> Unit) {
    when (open) {
        null -> Unit
        QueueDialog.Transfer -> TransferDialog(state, ui, close)
        QueueDialog.Sort -> AlertDialog(
            onDismissRequest = close,
            title = { Text("Sort queue") },
            text = { SortChoices(state.canRate) { by, single -> close(); ui.sortWholeQueue(by, single) } },
            confirmButton = { TextButton(onClick = close) { Text("Cancel") } },
        )
        QueueDialog.Duplicates -> AlertDialog(
            onDismissRequest = close,
            title = { Text("Remove duplicate tracks?") },
            text = { Text("This will remove tracks with the same artist and title.") },
            confirmButton = { TextButton(onClick = { close(); ui.removeDuplicatesFromQueue() }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
        )
        QueueDialog.Url -> UrlDialog(ui, close)
    }
}

@Composable
private fun TransferDialog(state: UiState, ui: PlayerUi, close: () -> Unit) {
    var how by remember { mutableStateOf(QueueTransfer.Move) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Transfer queue") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                QueueTransfer.entries.forEach { option ->
                    Row(Modifier.fillMaxWidth().clickable { how = option }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = how == option, onClick = { how = option })
                        Text(option.title)
                    }
                }
                HorizontalDivider()
                state.status?.players.orEmpty().filter { it.id != state.selectedPlayerId }.forEach { player ->
                    Text(
                        player.name,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.fillMaxWidth().clickable { close(); ui.transferQueueTo(player.id, how) }.padding(vertical = 12.dp, horizontal = 12.dp),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("Cancel") } },
    )
}

@Composable
internal fun SortChoices(canRate: Boolean, onSort: (QueueSort, Boolean) -> Unit) {
    var single by remember { mutableStateOf(false) }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth().clickable { single = !single }, verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = single, onCheckedChange = { single = it })
            Text("Single field only")
        }
        HorizontalDivider()
        QueueSort.entries.filter { canRate || !it.needsRating }.forEach { by ->
            Column(Modifier.fillMaxWidth().clickable { onSort(by, single) }.padding(vertical = 8.dp, horizontal = 12.dp)) {
                Text(by.title, style = MaterialTheme.typography.bodyLarge)
                if (!single || by == QueueSort.Reverse || by == QueueSort.Random) {
                    Text(by.then, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun UrlDialog(ui: PlayerUi, close: () -> Unit) {
    var url by remember { mutableStateOf("") }
    @Composable
    fun button(text: String, action: QueueAction) =
        TextButton(enabled = url.isNotBlank(), onClick = { close(); ui.addUrlToQueue(url.trim(), action) }) { Text(text) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Add URL to queue") },
        text = {
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("URL") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
        },
        confirmButton = {
            Row {
                button("Append", QueueAction.Add)
                button("Next", QueueAction.PlayNext)
                button("Play", QueueAction.Play)
            }
        },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
    )
}

/** lms-material's "Search within list", in place of the queue's toolbar. */
@Composable
internal fun QueueSearchBar(term: String, found: Boolean, onTerm: (String) -> Unit, onStep: (backwards: Boolean) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    if (!LocalInspectionMode.current) LaunchedEffect(Unit) { focus.requestFocus() }
    Row(
        Modifier.fillMaxWidth().background(LocalChrome.current.subBar.copy(alpha = 0.6f)).height(64.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) { Icon(PlayerIcons.ArrowBack, contentDescription = "Back") }
        TextField(
            value = term,
            onValueChange = onTerm,
            placeholder = { Text("Search within list") },
            isError = !found,
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onStep(false) }),
            modifier = Modifier.weight(1f).focusRequester(focus),
        )
        if (term.isNotBlank()) {
            IconButton(onClick = { onStep(true) }, enabled = found) { Icon(LmsIcons.ArrowUpward, contentDescription = "Previous match") }
            IconButton(onClick = { onStep(false) }, enabled = found) { Icon(LmsIcons.ArrowDownward, contentDescription = "Next match") }
        }
    }
}

/** The head of a release in the queue's release view: cover, artist, release and length of [tracks]. */
@Composable
internal fun ReleaseHeader(tracks: List<QueueItem>, ui: PlayerUi) {
    val first = tracks.first().track
    Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(52.dp).clip(coverShape(3.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
            CoverImage(ui.trackCoverUrl(first, 150), ui.artworkAuthHeader(), Modifier.fillMaxSize())
        }
        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
            (first.albumArtist ?: first.artist)?.let {
                Text(it, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            first.album?.let {
                Text(it + (first.year?.let { y -> " ($y)" } ?: ""), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        val length = tracks.sumOf { it.track.duration ?: 0.0 }
        if (tracks.size > 1 && length > 0) {
            Text(formatTime(length), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 12.dp))
        }
    }
}

/**
 * lms-material's menu of a queue entry, with Move up and down for its dragging; offline only what
 * works on the phone alone. [selected] are the places picked with "Select", this one not among them.
 */
@Composable
internal fun QueueRowMenuItems(
    item: QueueItem,
    current: Int?,
    last: Int,
    online: Boolean,
    ui: PlayerUi,
    selected: Set<Int>,
    onSelect: () -> Unit,
    onMoveHere: () -> Unit,
    onShowPicture: (String) -> Unit,
    close: () -> Unit,
) {
    @Composable
    fun entry(text: String, icon: ImageVector, action: () -> Unit) = MenuEntry(text, icon) { close(); action() }
    val at = item.index
    val track = item.track
    var removing by remember { mutableStateOf(false) }
    entry("Play now", LmsIcons.PlayCircleOutline) { ui.playFromQueue(at) }
    if (current != null && at != current && at != current + 1) {
        entry("Move to next in queue", LmsIcons.PlayCircleFilled) { ui.moveQueueItem(at, if (at > current) current + 1 else current) }
    }
    if (at > 0) entry("Move up", LmsIcons.ArrowUpward) { ui.moveQueueItem(at, at - 1) }
    if (at < last) entry("Move down", LmsIcons.ArrowDownward) { ui.moveQueueItem(at, at + 1) }
    HorizontalDivider()
    val along = QueueRemove.entries.filter { online && it.fits(track) }
    if (along.size > 1) {
        // Remove opens to what goes with it: the track alone, or its whole release, artist...
        MenuEntry("Remove", LmsIcons.RemoveCircleOutline) { removing = !removing }
        if (removing) Column(Modifier.padding(start = 24.dp)) {
            along.forEach { what -> entry(what.title, what.icon) { if (what == QueueRemove.Track) ui.removeFromQueueAt(at) else ui.removeFromQueueWith(item, what) } }
        }
    } else {
        entry("Remove", LmsIcons.RemoveCircleOutline) { ui.removeFromQueueAt(at) }
    }
    if (online) {
        if (!track.isRemote) entry("Add to playlist", LmsIcons.PlaylistAdd) { ui.prepareAddToPlaylist(PlaylistTarget.QueueEntries(listOf(at))) }
        entry("Select", LmsIcons.CheckBoxOutline, onSelect)
    }
    CopyDetailsMenuItem(track.title, listOfNotNull(track.artist, track.album).joinToString(" ").ifEmpty { null }, close)
    if (selected.isNotEmpty()) entry("Move selection here", LmsIcons.FormatIndentIncrease, onMoveHere)
    ui.trackCoverUrl(track, 1024)?.let { url -> entry("Show image", LmsIcons.Expand) { onShowPicture(url) } }
    if (online) entry("More", LmsIcons.More) { ui.openQueueMore(item) }
}

private val QueueRemove.icon: ImageVector
    get() = when (this) {
        QueueRemove.Work -> LmsIcons.ClassicalWork
        QueueRemove.Disc -> LmsIcons.AlbumMulti
        QueueRemove.Release -> LmsIcons.Album
        QueueRemove.Artist -> LmsIcons.Artist
        QueueRemove.Track -> PlayerIcons.MusicNote
    }

/** lms-material's toolbar while queue entries are selected. */
@Composable
internal fun QueueSelectionToolbar(items: List<QueueItem>, selected: Set<Int>, ui: PlayerUi, onSelect: (Set<Int>) -> Unit) {
    @Composable
    fun button(text: String, icon: ImageVector, action: () -> Unit) = IconButton(onClick = action) { Icon(icon, contentDescription = text) }
    val picked = items.filter { it.index in selected }
    SelectionBar(selected.size, picked.sumOf { it.track.duration ?: 0.0 }) {
        button("Remove all selected items", LmsIcons.RemoveCircleOutline) { ui.removeQueueEntries(selected); onSelect(emptySet()) }
        button("Add to playlist", LmsIcons.PlaylistAdd) { ui.prepareAddToPlaylist(PlaylistTarget.QueueEntries(selected.sorted())); onSelect(emptySet()) }
        button("Invert selection", LmsIcons.InvertSelect) { onSelect(items.map { it.index }.toSet() - selected) }
        button("Cancel", LmsIcons.Cancel) { onSelect(emptySet()) }
    }
}
