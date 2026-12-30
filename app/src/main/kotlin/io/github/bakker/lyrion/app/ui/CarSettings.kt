/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */


package io.github.bakker.lyrion.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.bakker.lyrion.core.car.CarTab

/** Application settings > Android Auto, with the choices lms-material's own app has there. */
@Composable
fun CarSettings(
    state: UiState,
    onPower: (Boolean) -> Unit = {},
    onTabs: (List<CarTab>) -> Unit = {},
    onAlbumPlays: (Boolean) -> Unit = {},
    onUnplayed: (Boolean) -> Unit = {},
    onRediscover: (Boolean) -> Unit = {},
    onRating: (Boolean) -> Unit = {},
    onIgnoreConnectPlay: (Boolean) -> Unit = {},
) {
    var ordering by remember { mutableStateOf(false) }
    Text(
        "Android Auto",
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
    ListItem(
        headlineContent = { Text("Switch on and off with Android Auto") },
        supportingContent = {
            Text(
                "In the car, the phone's player switches on in Lyrion and picks up where it stopped. When " +
                    "you leave, it switches off, so it doesn't play on through the phone. Players it is " +
                    "synced with keep playing, unless LMS is set to switch them off with the group. Turn " +
                    "this off if you keep listening on headphones after a drive.",
            )
        },
        trailingContent = {
            Switch(checked = state.powerOffOnCarDisconnect, onCheckedChange = onPower, enabled = state.localPlayerEnabled)
        },
    )
    ListItem(
        headlineContent = { Text("Tab order") },
        supportingContent = { Text(state.carTabs.take(CarTab.MAX_TABS).joinToString(" · ") { it.title }) },
        modifier = Modifier.clickable { ordering = true },
    )
    ListItem(
        headlineContent = { Text("Play albums at once") },
        supportingContent = { Text("Choosing an album plays it. Off: it opens, and you can start from any track.") },
        trailingContent = { Switch(checked = state.carAlbumPlays, onCheckedChange = onAlbumPlays) },
    )
    ListItem(
        headlineContent = { Text("Show Unplayed Releases") },
        supportingContent = { Text("Lists albums that were never played, in another order each day.") },
        trailingContent = { Switch(checked = state.carUnplayed, onCheckedChange = onUnplayed) },
    )
    ListItem(
        headlineContent = { Text("Show Rediscover Releases") },
        supportingContent = { Text("Needs the Rediscover Releases plugin in LMS; without it the list stays hidden.") },
        trailingContent = { Switch(checked = state.carRediscover, onCheckedChange = onRediscover) },
    )
    ListItem(
        headlineContent = { Text("Show rating button") },
        supportingContent = {
            Text(
                "One button on Now Playing that shows the track's stars. Each tap goes one step: 5, 4, 3, 2, 1, " +
                    "none. Two quick taps remove the rating. Needs the Ratings Light plugin in LMS.",
            )
        },
        trailingContent = { Switch(checked = state.carRating, onCheckedChange = onRating) },
    )
    ListItem(
        headlineContent = { Text("Ignore the car's play on connecting") },
        supportingContent = {
            Text(
                "Some cars press play by themselves just after connecting. This ignores that for the first " +
                    "15 seconds. Switching the player on can still resume the music.",
            )
        },
        trailingContent = { Switch(checked = state.carIgnoreConnectPlay, onCheckedChange = onIgnoreConnectPlay) },
    )
    if (ordering) TabOrderDialog(state.carTabs, onTabs) { ordering = false }
}

@Composable
internal fun TabOrderDialog(order: List<CarTab>, onOrder: (List<CarTab>) -> Unit, onClose: () -> Unit) {
    fun moved(from: Int, to: Int) = order.toMutableList().apply { add(to, removeAt(from)) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Tab order") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Android Auto shows the first ${CarTab.MAX_TABS} as tabs. The others are in My Music, which always " +
                        "keeps a tab. Downloads only counts once something is on the phone.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                order.forEachIndexed { i, tab ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            tab.title,
                            Modifier.weight(1f),
                            color = if (i < CarTab.MAX_TABS) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        IconButton(onClick = { onOrder(moved(i, i - 1)) }, enabled = i > 0) {
                            Icon(LmsIcons.ArrowUpward, "Move ${tab.title} up")
                        }
                        IconButton(onClick = { onOrder(moved(i, i + 1)) }, enabled = i < order.lastIndex) {
                            Icon(LmsIcons.ArrowDownward, "Move ${tab.title} down")
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Done") } },
        dismissButton = { TextButton(onClick = { onOrder(CarTab.entries) }) { Text("Reset") } },
    )
}
