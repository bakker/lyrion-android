/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties

/**
 * lms-material's "Save play queue" dialog: a name, with the saved playlists to pick from (picking
 * one overwrites it, after asking). Added for LyrAMP: "Download to this phone", off by default,
 * which takes the new playlist offline in the same step, with what that would take.
 */
@Composable
fun SaveQueueDialog(info: SaveQueueInfo, currentName: String?, onSave: (String, Boolean) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(currentName ?: "") }
    var download by rememberSaveable { mutableStateOf(false) }
    var confirmOverwrite by rememberSaveable { mutableStateOf(false) }
    val trimmed = name.trim()
    val submit = {
        if (trimmed.isNotEmpty()) {
            // As lms-material: overwriting another playlist needs a yes; re-saving the current one doesn't.
            if (trimmed != currentName && info.existing.any { it == trimmed }) confirmOverwrite = true else onSave(trimmed, download)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save play queue") },
        text = {
            SaveQueueFields(info, name, { name = it }, download, { download = it }, submit)
        },
        confirmButton = { TextButton(onClick = submit, enabled = trimmed.isNotEmpty()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )

    if (confirmOverwrite) {
        AlertDialog(
            onDismissRequest = { confirmOverwrite = false },
            text = { Text("A playlist named '$trimmed' already exists, overwrite?") },
            confirmButton = { TextButton(onClick = { confirmOverwrite = false; onSave(trimmed, download) }) { Text("Overwrite") } },
            dismissButton = { TextButton(onClick = { confirmOverwrite = false }) { Text("Cancel") } },
        )
    }
}

/** The dialog's body: the name with the saved playlists to pick from, and the Download box. */
@Composable
fun SaveQueueFields(
    info: SaveQueueInfo,
    name: String,
    onName: (String) -> Unit,
    download: Boolean,
    onDownload: (Boolean) -> Unit,
    submit: () -> Unit,
) {
    Column {
        PlaylistNameField(info.existing, name, onName, submit)
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp).clickable { onDownload(!download) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = download, onCheckedChange = onDownload)
            Text("Download to this phone", style = MaterialTheme.typography.bodyLarge)
        }
        Text(
            SaveQueueText.summary(info),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 48.dp),
        )
        SaveQueueText.spaceWarning(info)?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = if (download) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 48.dp, top = 4.dp),
            )
        }
    }
}

/** The lines under "Download to this phone". */
object SaveQueueText {
    fun summary(info: SaveQueueInfo): String {
        val e = info.estimate
        if (e == null) return if (info.estimating) "Working out the size…" else "The size could not be worked out."
        val parts = mutableListOf<String>()
        val tracks = "${e.tracks} ${if (e.tracks == 1) "track" else "tracks"}"
        parts += when {
            e.tracks == 0 -> "Nothing in the queue can be downloaded"
            e.alreadyOnPhone >= e.tracks -> "$tracks, all already on this phone"
            e.alreadyOnPhone > 0 -> "$tracks, about ${OfflineUi.formatBytes(e.bytes)} to download (${e.alreadyOnPhone} already on this phone)"
            else -> "$tracks, about ${OfflineUi.formatBytes(e.bytes)}"
        }
        if (e.skipped > 0) parts += "${e.skipped} radio or online ${if (e.skipped == 1) "entry is" else "entries are"} left out"
        if (!info.overMobile && e.tracks > e.alreadyOnPhone) parts += "On Wi-Fi only"
        return parts.joinToString(". ") + "."
    }

    /** A warning when the download would not fit on the phone. */
    fun spaceWarning(info: SaveQueueInfo): String? {
        val free = info.freeBytes ?: return null
        val need = info.estimate?.bytes ?: return null
        return if (need > free) "Only ${OfflineUi.formatBytes(free)} free on this phone." else null
    }
}

/** A playlist name, with the saved playlists matching it to pick from (lms-material's combobox). */
@Composable
fun PlaylistNameField(existing: List<String>, name: String, onName: (String) -> Unit, submit: () -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val trimmed = name.trim()
    val matches = existing.filter { trimmed.isEmpty() || (it.contains(trimmed, ignoreCase = true) && it != trimmed) }
    val open = expanded && matches.isNotEmpty()
    Box {
        OutlinedTextField(
            value = name,
            onValueChange = { onName(it); expanded = true },
            label = { Text("Name") },
            singleLine = true,
            trailingIcon = {
                if (existing.isNotEmpty()) {
                    IconButton(onClick = { expanded = !open }) {
                        Icon(if (open) PlayerIcons.ArrowDropUp else PlayerIcons.ArrowDropDown, contentDescription = "Saved playlists")
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier.fillMaxWidth(),
        )
        // Not focusable, so typing goes on while the matching playlists show.
        DropdownMenu(
            expanded = open,
            onDismissRequest = { expanded = false },
            properties = PopupProperties(focusable = false),
            modifier = Modifier.heightIn(max = 280.dp),
        ) {
            matches.take(50).forEach { playlist ->
                DropdownMenuItem(text = { Text(playlist) }, onClick = { onName(playlist); expanded = false })
            }
        }
    }
}

/**
 * lms-material's "Add to playlist" dialog: a playlist name, new or one of the saved playlists, then
 * Add. It opens on the playlist last added to, or else the first one, as lms-material does.
 */
@Composable
fun AddToPlaylistDialog(info: AddToPlaylistInfo, onAdd: (String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable(info.existing) { mutableStateOf(info.initialName) }
    val trimmed = name.trim()
    val submit = { if (trimmed.isNotEmpty()) onAdd(trimmed) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to playlist") },
        text = { PlaylistNameField(info.existing, name, { name = it }, submit) },
        confirmButton = { TextButton(onClick = submit, enabled = trimmed.isNotEmpty()) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
