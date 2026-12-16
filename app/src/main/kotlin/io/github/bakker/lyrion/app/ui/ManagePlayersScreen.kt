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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.bakker.lyrion.core.model.PlayMode
import io.github.bakker.lyrion.core.rpc.ManagedPlayer
import kotlin.math.roundToInt

/** What Manage players can ask for. MainViewModel implements it; screenshot tests use a stand-in. */
interface PlayerManagerUi {
    fun closePage() = Unit
    fun managedSelect(playerId: String) = Unit
    fun managedPlayPause(row: ManagedPlayer) = Unit
    fun managedSkip(row: ManagedPlayer, forward: Boolean) = Unit
    fun managedVolume(row: ManagedPlayer, volume: Int) = Unit
    fun managedMute(row: ManagedPlayer) = Unit
    fun managedPower(row: ManagedPlayer, on: Boolean) = Unit
    fun managedSleep(row: ManagedPlayer, seconds: Int) = Unit
    fun managedSync(row: ManagedPlayer, members: Set<String>) = Unit
    fun managedUnsync(row: ManagedPlayer) = Unit
    fun managedSettings(row: ManagedPlayer) = Unit
    fun clearAllQueues() = Unit
    fun sleepAllPlayers(seconds: Int)
    fun setAllPlayersPower(on: Boolean)
}

/**
 * lms-material's Manage players (js/manage-players.js): every player with its track, transport,
 * volume and a menu (Player settings, Switch on/off, Sleep, Synchronise); synced players sit under
 * their group's first player with a link icon that takes them out; All players in the top menu.
 */
@Composable
fun ManagePlayersScreen(state: UiState, ui: PlayerManagerUi) {
    BackHandler { ui.closePage() }
    var menu by remember { mutableStateOf(false) }
    var sleepAll by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Manage players") },
                navigationIcon = { IconButton(onClick = ui::closePage) { Icon(PlayerIcons.ArrowBack, contentDescription = "Go back") } },
                actions = {
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(PlayerIcons.MoreVert, contentDescription = "All players") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            MenuHeader("All players")
                            DropdownMenuItem(
                                text = { Text("Sleep") },
                                leadingIcon = { Icon(PlayerIcons.Hotel, null) },
                                onClick = { menu = false; sleepAll = true },
                            )
                            DropdownMenuItem(
                                text = { Text("Clear queue") },
                                leadingIcon = { Icon(LmsIcons.QueueClear, null) },
                                onClick = { menu = false; ui.clearAllQueues() },
                            )
                            DropdownMenuItem(
                                text = { Text("Switch off") },
                                leadingIcon = { Icon(PlayerIcons.Power, null, Modifier.alpha(0.38f)) },
                                onClick = { menu = false; ui.setAllPlayersPower(false) },
                            )
                            DropdownMenuItem(
                                text = { Text("Switch on") },
                                leadingIcon = { Icon(PlayerIcons.Power, null) },
                                onClick = { menu = false; ui.setAllPlayersPower(true) },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        val rows = state.managedPlayers
        Box(Modifier.padding(padding).fillMaxSize()) {
            when {
                rows == null -> Text("Loading…", Modifier.padding(16.dp))
                rows.isEmpty() -> Text("No players found.", Modifier.padding(16.dp), fontWeight = FontWeight.Bold)
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    val standard = rows.filter { !it.isGroupPlayer }
                    val groups = rows.filter { it.isGroupPlayer }
                    if (groups.isNotEmpty() && standard.isNotEmpty()) item { SectionTitle("Standard Players") }
                    items(standard, key = { it.id }) { ManagedRow(it, rows, state.selectedPlayerId, ui) }
                    if (groups.isNotEmpty()) {
                        item { SectionTitle("Group Players") }
                        items(groups, key = { it.id }) { ManagedRow(it, rows, state.selectedPlayerId, ui) }
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
    if (sleepAll) {
        SleepDialog("Sleep all players", onDismiss = { sleepAll = false }) { ui.sleepAllPlayers(it) }
    }
}

@Composable
private fun MenuHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun ManagedRow(row: ManagedPlayer, all: List<ManagedPlayer>, selectedId: String?, ui: PlayerManagerUi) {
    val status = row.status
    val on = status?.isPoweredOn ?: row.player.isPoweredOn
    val current = row.id == selectedId
    val dim = if (on) 1f else 0.5f
    var menu by remember { mutableStateOf(false) }
    var sleep by remember { mutableStateOf(false) }
    var sync by remember { mutableStateOf(false) }
    val accent = MaterialTheme.colorScheme.primary
    Column(
        Modifier.fillMaxWidth()
            .background(if (current) accent.copy(alpha = 0.10f) else androidx.compose.ui.graphics.Color.Transparent)
            .padding(start = if (row.isSyncedMember) 24.dp else 0.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (row.isSyncedMember) {
                IconButton(onClick = { ui.managedUnsync(row) }) {
                    Icon(PlayerIcons.Link, contentDescription = "Remove ${row.player.name} from the group", Modifier.alpha(dim))
                }
            }
            Column(Modifier.weight(1f).alpha(dim).clickable { ui.managedSelect(row.id) }.padding(horizontal = 8.dp, vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(playerIcon(row.player), contentDescription = null, Modifier.size(20.dp))
                    Text(
                        row.player.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (current) accent else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
                val track = status?.currentTrack
                if (!row.isSyncedMember && track != null) {
                    Text(
                        listOfNotNull(track.title, track.artist).joinToString(" • "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (!row.isSyncedMember && status != null) {
                val hasTrack = status.currentTrack != null
                IconButton(onClick = { ui.managedSkip(row, false) }, enabled = hasTrack, modifier = Modifier.alpha(dim)) {
                    Icon(PlayerIcons.SkipPrevious, contentDescription = "Previous (${row.player.name})")
                }
                IconButton(onClick = { ui.managedPlayPause(row) }, enabled = hasTrack, modifier = Modifier.alpha(dim)) {
                    val playing = status.mode == PlayMode.Play
                    Icon(if (playing) PlayerIcons.Pause else PlayerIcons.Play, contentDescription = (if (playing) "Pause" else "Play") + " (${row.player.name})")
                }
                IconButton(onClick = { ui.managedSkip(row, true) }, enabled = hasTrack, modifier = Modifier.alpha(dim)) {
                    Icon(PlayerIcons.SkipNext, contentDescription = "Next (${row.player.name})")
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (status != null && !status.volumeFixed) {
                var dragging by remember { mutableStateOf<Float?>(null) }
                LaunchedEffect(status.volume) { if (dragging?.roundToInt() == status.volume) dragging = null }
                IconButton(onClick = { ui.managedMute(row) }, modifier = Modifier.alpha(dim)) {
                    Icon(volumeIcon(status.isMuted, status.volume), contentDescription = if (status.isMuted) "Unmute" else "Mute")
                }
                ThinSlider(
                    fraction = (dragging ?: status.volume.toFloat()) / 100f,
                    onChange = { dragging = it * 100f },
                    onDone = { dragging?.let { ui.managedVolume(row, it.roundToInt()) } },
                    description = "Volume of ${row.player.name}",
                    modifier = Modifier.weight(1f).alpha(dim),
                )
                Text(
                    "${(dragging ?: status.volume.toFloat()).roundToInt()}",
                    Modifier.padding(start = 8.dp).widthIn(min = 28.dp).alpha(dim),
                    style = MaterialTheme.typography.labelLarge,
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(PlayerIcons.MoreVert, contentDescription = "Menu (${row.player.name})") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Player settings") },
                        leadingIcon = { Icon(LmsIcons.PlayerSettings, null) },
                        onClick = { menu = false; ui.managedSettings(row) },
                    )
                    if (row.player.canPowerOff) {
                        DropdownMenuItem(
                            text = { Text(if (on) "Switch off" else "Switch on") },
                            leadingIcon = { Icon(PlayerIcons.Power, null, Modifier.alpha(if (on) 0.38f else 1f)) },
                            onClick = { menu = false; ui.managedPower(row, !on) },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Sleep") },
                        leadingIcon = { Icon(PlayerIcons.Hotel, null) },
                        onClick = { menu = false; sleep = true },
                    )
                    if (!row.isGroupPlayer && all.count { !it.isGroupPlayer } > 1) {
                        DropdownMenuItem(
                            text = { Text("Synchronise") },
                            leadingIcon = { Icon(PlayerIcons.Link, null) },
                            onClick = { menu = false; sync = true },
                        )
                    }
                }
            }
        }
        HorizontalDivider()
    }
    if (sleep) SleepDialog("Sleep · ${row.player.name}", onDismiss = { sleep = false }) { ui.managedSleep(row, it) }
    if (sync) SyncDialog(row, all, onDismiss = { sync = false }) { ui.managedSync(row, it) }
}

/** lms-material's sleep choices (js/sleep-dialog.js): 15 to 90 minutes, or cancel. */
@Composable
private fun SleepDialog(title: String, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                (listOf(15, 30, 45, 60, 90).map { it * 60 to "$it minutes" } + (0 to "Cancel sleep")).forEach { (seconds, label) ->
                    Text(
                        label,
                        Modifier.fillMaxWidth().clickable { onDismiss(); onPick(seconds) }.padding(vertical = 12.dp),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** lms-material's Synchronise dialog (js/sync-dialog.js): tick the players to play with this one. */
@Composable
private fun SyncDialog(row: ManagedPlayer, all: List<ManagedPlayer>, onDismiss: () -> Unit, onSync: (Set<String>) -> Unit) {
    val others = all.filter { it.id != row.id && !it.isGroupPlayer }
    var chosen by remember { mutableStateOf(others.filter { it.master == row.master }.map { it.id }.toSet()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Synchronise") },
        text = {
            Column {
                Text("Select which players you would like to synchronise with ${row.player.name}.", Modifier.padding(bottom = 8.dp))
                others.forEach { p ->
                    Row(
                        Modifier.fillMaxWidth().clickable { chosen = if (p.id in chosen) chosen - p.id else chosen + p.id },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = p.id in chosen, onCheckedChange = null, modifier = Modifier.padding(8.dp))
                        Icon(playerIcon(p.player), contentDescription = null, Modifier.size(20.dp))
                        Text(p.player.name, Modifier.padding(start = 8.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDismiss(); onSync(chosen) }) { Text("Synchronise") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
