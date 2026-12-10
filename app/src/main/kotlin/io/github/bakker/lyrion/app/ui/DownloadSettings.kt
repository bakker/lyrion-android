/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Where LMS installs the LyrAMP helper plugin from (lms-plugin/ in the repository). */
const val PLUGIN_REPOSITORY = "https://github.com/bakker/lyrion-android/releases/download/lms-plugin/repo.xml"

/**
 * Application settings > Downloads: what is on the phone, when and in what quality to download,
 * and removing everything at once.
 */
@Composable
fun DownloadSettings(state: UiState, vm: MainViewModel) {
    var confirmRemove by remember { mutableStateOf(false) }
    val c = state.offline
    Text(
        "Downloads",
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
    ListItem(
        headlineContent = { Text("On this phone") },
        supportingContent = {
            Text(
                listOfNotNull(
                    if (c.collections.isEmpty()) {
                        "Nothing yet. Choose Download in the menu of a playlist, album or track; it then plays " +
                            "on \"$OFFLINE_PLAYER_NAME\" without the server."
                    } else {
                        "${c.downloadedCount} ${if (c.downloadedCount == 1) "track" else "tracks"} · " +
                            OfflineUi.formatBytes(c.downloadedBytes)
                    },
                    downloadActivity(state),
                ).joinToString("\n"),
            )
        },
    )
    ListItem(
        headlineContent = { Text("Download over mobile data") },
        supportingContent = { Text("Off: downloads wait for Wi-Fi.") },
        trailingContent = { Switch(checked = state.downloadOverMobile, onCheckedChange = vm::setDownloadOverMobile) },
    )
    ListItem(
        headlineContent = { Text("Download quality") },
        supportingContent = { Text("Set on the Media quality page.") },
        modifier = Modifier.clickable(onClick = vm::openMediaQuality),
    )
    if (state.pendingPlays > 0) {
        val plays = "${state.pendingPlays} ${if (state.pendingPlays == 1) "play" else "plays"} from this phone"
        ListItem(
            headlineContent = { Text("Play counts") },
            supportingContent = {
                // Selectable, so the repository address can be copied into LMS.
                SelectionContainer {
                    Text(
                        if (state.playRecorder == false) {
                            "$plays can't be added to the server's play counts yet. Install the LyrAMP helper plugin " +
                                "in LMS (Manage plugins, Additional repositories: $PLUGIN_REPOSITORY); they are " +
                                "added once it is there."
                        } else {
                            "$plays will be added to the server's play counts when it can be reached."
                        },
                    )
                }
            },
        )
    }
    if (c.collections.isNotEmpty()) {
        ListItem(
            headlineContent = { Text("Remove all downloads", color = MaterialTheme.colorScheme.error) },
            supportingContent = { Text("Frees ${OfflineUi.formatBytes(c.downloadedBytes)}. Your music on the server is not touched.") },
            modifier = Modifier.clickable { confirmRemove = true },
        )
    }
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove all downloads?") },
            text = { Text("Everything taken offline is deleted from this phone. You can download it again later.") },
            confirmButton = {
                TextButton(onClick = { confirmRemove = false; vm.removeAllDownloads() }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } },
        )
    }
}
