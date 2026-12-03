/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.bakker.lyrion.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun QueueScreen(state: UiState, vm: MainViewModel) {
    val page = state.queue
    var confirmClear by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    // Bring the current track into view when the queue first loads.
    LaunchedEffect(page != null) {
        val loaded = page ?: return@LaunchedEffect
        val current = loaded.currentIndex ?: return@LaunchedEffect
        val pos = loaded.items.indexOfFirst { it.index == current }
        if (pos > 2) listState.scrollToItem(pos - 2)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (page != null) "Queue (${page.total})" else "Queue") },
                navigationIcon = { TextButton(onClick = vm::closeQueue) { Text("Back") } },
                actions = {
                    if (page != null && page.total > 0) TextButton(onClick = { confirmClear = true }) { Text("Clear") }
                },
            )
        },
    ) { padding ->
        when {
            page == null -> Text("Loading…", Modifier.padding(padding).padding(16.dp))
            page.items.isEmpty() -> Text("The queue is empty.", Modifier.padding(padding).padding(16.dp))
            else -> LazyColumn(Modifier.padding(padding).fillMaxSize(), state = listState) {
                items(page.items, key = { it.index }) { item ->
                    val isCurrent = item.index == page.currentIndex
                    val last = page.items.last().index
                    ListItem(
                        headlineContent = {
                            Text(
                                item.track.title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = if (isCurrent) FontWeight.Bold else null,
                            )
                        },
                        supportingContent = {
                            Text(
                                listOfNotNull(item.track.artist, item.track.album).joinToString(" · "),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        leadingContent = { Text("${item.index + 1}", style = MaterialTheme.typography.labelLarge) },
                        trailingContent = {
                            Row {
                                if (item.index > 0) {
                                    TextButton(onClick = { vm.moveQueueItem(item.index, item.index - 1) }) { Text("Up") }
                                }
                                if (item.index < last) {
                                    TextButton(onClick = { vm.moveQueueItem(item.index, item.index + 1) }) { Text("Down") }
                                }
                                TextButton(onClick = { vm.removeFromQueueAt(item.index) }) { Text("Remove") }
                            }
                        },
                        colors = if (isCurrent) {
                            ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                        } else {
                            ListItemDefaults.colors()
                        },
                        modifier = Modifier.clickable { vm.playFromQueue(item.index) },
                    )
                }
            }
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
                    vm.clearWholeQueue()
                }) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}
