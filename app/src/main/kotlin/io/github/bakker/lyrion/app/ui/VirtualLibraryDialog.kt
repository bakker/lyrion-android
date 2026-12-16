/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.bakker.lyrion.core.rpc.VirtualLibraries
import io.github.bakker.lyrion.core.rpc.VirtualLibrary

/**
 * lms-material's "Select virtual library to use" (js/browse-functions.js browseSelectVLib, shown
 * in its choice dialog): All tracks and the server's libraries, the chosen one marked, each library
 * with a remove button that asks first. "Close" rather than "Cancel" when something can be removed.
 */
@Composable
fun VirtualLibraryDialog(state: UiState, ui: PlayerUi) {
    val libraries = state.libraries
    AlertDialog(
        onDismissRequest = ui::dismissLibraryChooser,
        title = { Text("Select virtual library to use") },
        text = {
            if (libraries == null) Text("Loading…") else VirtualLibraryList(libraries, state.libraryId, ui)
        },
        confirmButton = {
            TextButton(onClick = ui::dismissLibraryChooser) { Text(if ((libraries?.size ?: 0) > 1) "Close" else "Cancel") }
        },
    )
}

/** The dialog's list, apart so the screenshot tests can draw it. */
@Composable
fun VirtualLibraryList(libraries: List<VirtualLibrary>, current: String, ui: PlayerUi) {
    var removing by remember { mutableStateOf<VirtualLibrary?>(null) }
    Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
        libraries.forEach { lib ->
            val selected = lib.id == current || (lib.isAll && current in VirtualLibraries.ALL_IDS)
            ListItem(
                headlineContent = { Text(lib.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingContent = { RadioButton(selected = selected, onClick = null) },
                trailingContent = if (lib.isAll) null else {
                    {
                        IconButton(onClick = { removing = lib }) { Icon(LmsIcons.Delete, contentDescription = "Remove ${lib.name}") }
                    }
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.selectable(selected = selected, role = Role.RadioButton) { ui.selectVirtualLibrary(lib.id) },
            )
        }
    }
    removing?.let { lib ->
        AlertDialog(
            onDismissRequest = { removing = null },
            text = { Text("Remove '${lib.name}'?") },
            confirmButton = { TextButton(onClick = { removing = null; ui.deleteVirtualLibrary(lib.id) }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}

/** lms-material's "Save as virtual library" prompt, from the Advanced search results. */
@Composable
fun SaveVirtualLibraryDialog(onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    val trimmed = name.trim()
    val submit = { if (trimmed.isNotEmpty()) onSave(trimmed) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save as virtual library") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
            )
        },
        confirmButton = { TextButton(onClick = submit, enabled = trimmed.isNotEmpty()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
