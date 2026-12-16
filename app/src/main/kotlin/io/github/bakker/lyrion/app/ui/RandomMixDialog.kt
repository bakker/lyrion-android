/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.bakker.lyrion.core.rpc.MixType
import io.github.bakker.lyrion.core.rpc.Pins
import io.github.bakker.lyrion.core.rpc.RandomMix
import io.github.bakker.lyrion.core.rpc.RandomMixSettings
import io.github.bakker.lyrion.core.rpc.RandomMixSetup

/** The Random Mix dialog while open: what it edits, and whether it controls the player's own mix. */
data class RandomMixEdit(
    val setup: RandomMixSetup,
    val control: Boolean,
    val types: List<MixType>,
    /** ⋮ > All options, kept between openings as lms-material does. */
    val allOptions: Boolean = false,
)

/**
 * lms-material's Random Mix dialog (js/randommix-dialog.js), in its wording: a name (saved mixes
 * only), Mix Type, Selected Genres, and behind ⋮ > All options the library, Continuous and the
 * historic and upcoming track counts. Buttons as lms-material lays them out on a phone: Stop and
 * Start above Cancel and Save.
 */
@Composable
fun RandomMixDialog(edit: RandomMixEdit, ui: PlayerUi) {
    val form = remember(edit.setup) { RandomMixForm(edit.setup) }
    AlertDialog(
        onDismissRequest = ui::dismissRandomMix,
        text = { RandomMixFields(edit, form) },
        confirmButton = { RandomMixButtons(edit, form, ui) },
    )
    if (form.pickGenres) {
        GenrePicker(edit.setup.genres, form.genres, onDone = { form.genres = it; form.pickGenres = false })
    }
}

/** What the dialog's fields hold while it is open. */
class RandomMixForm(private val setup: RandomMixSetup) {
    var name by mutableStateOf(setup.name.orEmpty())
    var type by mutableStateOf(setup.settings.type)
    var genres by mutableStateOf(setup.settings.genres.filter { it in setup.genres }.toSet())
    var library by mutableStateOf(setup.settings.library)
    var continuous by mutableStateOf(setup.settings.continuous)
    var oldTracks by mutableStateOf(setup.settings.oldTracks.toString())
    var newTracks by mutableStateOf(setup.settings.newTracks.toString())
    var pickGenres by mutableStateOf(false)

    fun settings() = RandomMixSettings(
        type = type,
        genres = genres,
        library = library,
        continuous = continuous,
        oldTracks = oldTracks.toIntOrNull()?.takeIf { it in 1..1000 } ?: setup.settings.oldTracks,
        newTracks = newTracks.toIntOrNull()?.takeIf { it in 1..1000 } ?: setup.settings.newTracks,
    )
}

/** The dialog's body. */
@Composable
fun RandomMixFields(edit: RandomMixEdit, form: RandomMixForm) {
    val setup = edit.setup
    Column(Modifier.verticalScroll(rememberScrollState())) {
        if (!edit.control) {
            OutlinedTextField(
                value = form.name,
                onValueChange = { form.name = it },
                label = { Text("Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        PickerField("Mix Type", form.type.label) { open ->
            DropdownMenu(expanded = open.value, onDismissRequest = { open.value = false }) {
                edit.types.forEach { t ->
                    DropdownMenuItem(
                        text = { Text(t.label) },
                        leadingIcon = { Icon(t.icon, contentDescription = null) },
                        onClick = { form.type = t; open.value = false },
                    )
                }
            }
        }
        PickerField("Selected Genres", genreSummary(setup.genres, form.genres), onClick = { form.pickGenres = true })
        if (edit.allOptions) {
            if (setup.libraries.size > 1) {
                PickerField("Library", setup.libraries.firstOrNull { it.id == form.library }?.name ?: "None") { open ->
                    DropdownMenu(expanded = open.value, onDismissRequest = { open.value = false }) {
                        setup.libraries.forEach { lib ->
                            DropdownMenuItem(text = { Text(lib.name) }, onClick = { form.library = lib.id; open.value = false })
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp).clickable { form.continuous = !form.continuous },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = form.continuous, onCheckedChange = { form.continuous = it })
                Text("Continuous", style = MaterialTheme.typography.bodyLarge)
            }
            CountField("Historic track count", form.oldTracks) { form.oldTracks = it }
            CountField("Upcoming track count", form.newTracks) { form.newTracks = it }
        }
    }
}

/** ⋮ (All options) on the left; Stop and Start above Cancel and Save on the right. */
@Composable
fun RandomMixButtons(edit: RandomMixEdit, form: RandomMixForm, ui: PlayerUi) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Box {
            IconButton(onClick = { menu = true }) { Icon(PlayerIcons.MoreVert, contentDescription = "More") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text("All options") },
                    leadingIcon = { Checkbox(checked = edit.allOptions, onCheckedChange = null) },
                    onClick = { menu = false; ui.randomMixAllOptions(!edit.allOptions) },
                )
            }
        }
        Spacer(Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.End) {
            Row(horizontalArrangement = Arrangement.End) {
                if (edit.control) {
                    TextButton(onClick = ui::stopRandomMix, enabled = edit.setup.active != null) { Text("Stop") }
                }
                TextButton(onClick = { ui.startRandomMix(form.settings()) }) { Text("Start") }
            }
            Row(horizontalArrangement = Arrangement.End) {
                TextButton(onClick = ui::dismissRandomMix) { Text("Cancel") }
                TextButton(onClick = { ui.saveRandomMix(RandomMix.cleanName(form.name), form.settings()) }) { Text("Save") }
            }
        }
    }
}

/** lms-material's chips, as text: up to five genres, then "(+N others)". */
private fun genreSummary(all: List<String>, chosen: Set<String>): String {
    val names = all.filter { it in chosen }
    return when {
        names.isEmpty() -> "None"
        names.size <= 6 -> names.joinToString(", ")
        else -> names.take(5).joinToString(", ") + " (+${names.size - 5} others)"
    }
}

/** The genre list with Select All on top, as lms-material's multiple select. */
@Composable
private fun GenrePicker(all: List<String>, chosen: Set<String>, onDone: (Set<String>) -> Unit) {
    var picked by remember { mutableStateOf(chosen) }
    AlertDialog(
        onDismissRequest = { onDone(picked) },
        title = { Text("Selected Genres") },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                item {
                    val state = when {
                        picked.size == all.size -> ToggleableState.On
                        picked.isNotEmpty() -> ToggleableState.Indeterminate
                        else -> ToggleableState.Off
                    }
                    val toggle = { picked = if (picked.size == all.size) emptySet() else all.toSet() }
                    Row(Modifier.fillMaxWidth().clickable(onClick = toggle), verticalAlignment = Alignment.CenterVertically) {
                        TriStateCheckbox(state = state, onClick = toggle)
                        Text("Select All", style = MaterialTheme.typography.bodyLarge)
                    }
                    HorizontalDivider()
                }
                items(all, key = { it }) { genre ->
                    val on = genre in picked
                    val toggle = { picked = if (on) picked - genre else picked + genre }
                    Row(Modifier.fillMaxWidth().clickable(onClick = toggle), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = on, onCheckedChange = { toggle() })
                        Text(genre, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDone(picked) }) { Text("OK") } },
    )
}

/** A read-only field that opens a choice when tapped, like lms-material's selects. */
@Composable
private fun PickerField(
    label: String,
    value: String,
    onClick: (() -> Unit)? = null,
    menu: @Composable (MutableState<Boolean>) -> Unit = {},
) {
    val open = remember { mutableStateOf(false) }
    Box(Modifier.padding(top = 8.dp)) {
        OutlinedTextField(
            value = value,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { Icon(PlayerIcons.ArrowDropDown, contentDescription = null) },
            maxLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )
        // Over the field, so a tap anywhere on it opens the choice.
        Box(Modifier.matchParentSize().clickable { if (onClick != null) onClick() else open.value = true })
        menu(open)
    }
}

@Composable
private fun CountField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter { it.isDigit() }.take(4)) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
}

/** lms-material's names for the mix types. */
internal val MixType.label: String get() = title

/** lms-material's icon for each kind of mix (js/browse-resp.js: "random-" + the mix). */
internal val MixType.icon: ImageVector
    get() = when (this) {
        MixType.Tracks -> LmsIcons.RandomTracks
        MixType.Releases -> LmsIcons.RandomReleases
        MixType.Artists -> LmsIcons.RandomArtists
        MixType.Years -> LmsIcons.RandomYear
        MixType.Works -> LmsIcons.RandomWorks
    }

/**
 * My Music > Random Mix, as lms-material lists it: the mixes saved on the server, a tap plays one
 * on the player, and ⋮ offers Play, Edit and Delete. New mixes come from the dice button above.
 */
@Composable
fun RandomMixList(state: UiState, ui: PlayerUi) {
    val mixes = state.savedMixes
    if (mixes == null) {
        Text("Loading…", Modifier.padding(16.dp))
        return
    }
    var deleting by remember { mutableStateOf<String?>(null) }
    LazyColumn(Modifier.fillMaxSize()) {
        if (mixes.isEmpty()) {
            item {
                Text(
                    "You have no saved 'Random Mixes'. Please use the dice icon above to create one, or to simply start a 'Random Mix' on your current player.",
                    Modifier.padding(16.dp),
                )
            }
        }
        items(mixes, key = { it.name }) { mix ->
            var menu by remember { mutableStateOf(false) }
            ListItem(
                headlineContent = { Text(mix.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingContent = { ListIcon((mix.type ?: MixType.Tracks).icon) },
                trailingContent = {
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(PlayerIcons.MoreVert, contentDescription = "Actions for ${mix.name}") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Play") }, onClick = { menu = false; ui.playSavedMix(mix.name) })
                            HorizontalDivider()
                            val pin = Pins.savedMix(mix)
                            PinMenuItem(pin, ui.isPinned(pin.id), ui) { menu = false }
                            DropdownMenuItem(text = { Text("Edit") }, onClick = { menu = false; ui.openRandomMix(mix.name, control = false) })
                            DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; deleting = mix.name })
                        }
                    }
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable { ui.playSavedMix(mix.name) },
            )
        }
    }
    deleting?.let { name ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            text = { Text("Delete '$name'?") },
            confirmButton = { TextButton(onClick = { deleting = null; ui.deleteSavedMix(name) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}
