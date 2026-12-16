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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.bakker.lyrion.core.rpc.AdvancedSearch
import io.github.bakker.lyrion.core.rpc.AdvancedSearch.Criterion
import io.github.bakker.lyrion.core.rpc.AdvancedSearch.Field
import io.github.bakker.lyrion.core.rpc.AdvancedSearch.Kind

/** The Advanced search dialog while open. */
data class AdvancedSearchEdit(
    val query: AdvancedSearch.Query,
    val options: AdvancedSearch.Options,
    /** The ⋮ sections that are ticked (Technical, File, Stats), kept between openings. */
    val sections: Set<AdvancedSearch.Section>,
    /** LMS 9 or later: Subtitle, Set/Disc subtitle, Work and Release type are offered. */
    val lms9: Boolean,
    /** The search is running: the dialog says so and Cancel stops waiting for it. */
    val searching: Boolean = false,
)

/**
 * lms-material's Advanced search dialog (js/advancedsearch-dialog.js): every field with its
 * operator and value, in its order and wording; ⋮ ticks the Technical, File and Stats sections.
 * On a phone each field shows its name above the operator and the value, as lms-material stacks them.
 */
@Composable
fun AdvancedSearchDialog(edit: AdvancedSearchEdit, ui: PlayerUi) {
    var query by remember { mutableStateOf(edit.query) }
    AlertDialog(
        onDismissRequest = ui::dismissAdvancedSearch,
        title = { Text("Advanced search") },
        text = { AdvancedSearchFields(edit, query) { query = it } },
        confirmButton = { AdvancedSearchButtons(edit, ui) { ui.runAdvancedSearch(query) } },
    )
}

/** The dialog's fields. */
@Composable
fun AdvancedSearchFields(edit: AdvancedSearchEdit, query: AdvancedSearch.Query, onChange: (AdvancedSearch.Query) -> Unit) {
    val shown = { f: Field -> (edit.lms9 || !f.needsLms9) && (f.section == null || f.section in edit.sections) && (f.section != AdvancedSearch.Section.Stats || edit.options.statistics) }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        AdvancedSearch.FIELDS_BEFORE_GENRE.filter(shown).forEach { f ->
            FieldRow(f, edit, query, onChange)
            if (f.key == AdvancedSearch.ARTIST) RolesRow(query, onChange)
        }
        FieldTitle("Genre")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val genres = listOf(
                AdvancedSearch.ANY_GENRE to "any genre",
                AdvancedSearch.IN_GENRE to "contains",
                AdvancedSearch.NOT_IN_GENRE to "doesn't contain",
            ) + edit.options.genres
            ChoiceField(genres, query.genre, { onChange(query.copy(genre = it)) }, Modifier.weight(1f))
            OutlinedTextField(
                value = query.genreName,
                onValueChange = { onChange(query.copy(genreName = it)) },
                enabled = query.genre == AdvancedSearch.IN_GENRE || query.genre == AdvancedSearch.NOT_IN_GENRE,
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }
        AdvancedSearch.FIELDS_AFTER_GENRE.filter(shown).forEach { FieldRow(it, edit, query, onChange) }
        if (AdvancedSearch.Section.File in edit.sections) {
            FieldTitle("File format")
            ChoiceField(
                listOf(AdvancedSearch.ANY_FORMAT to "any") + edit.options.formats,
                query.contentType,
                { onChange(query.copy(contentType = it)) },
                Modifier.fillMaxWidth(),
            )
        }
        AdvancedSearch.FIELDS_AFTER_FORMAT.filter(shown).forEach { FieldRow(it, edit, query, onChange) }
    }
}

/** ⋮ (the sections) on the left; Cancel and Search on the right, or "Searching..." while it runs. */
@Composable
fun AdvancedSearchButtons(edit: AdvancedSearchEdit, ui: PlayerUi, search: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (edit.searching) {
            Text("Searching...", Modifier.padding(start = 8.dp))
        } else {
            Box {
                IconButton(onClick = { menu = true }) { Icon(PlayerIcons.MoreVert, contentDescription = "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    AdvancedSearch.Section.entries.forEach { section ->
                        if (section == AdvancedSearch.Section.Stats && !edit.options.statistics) return@forEach
                        val on = section in edit.sections
                        DropdownMenuItem(
                            text = { Text(section.label) },
                            leadingIcon = { Checkbox(checked = on, onCheckedChange = null) },
                            onClick = { menu = false; ui.advancedSearchSection(section, !on) },
                        )
                    }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        TextButton(onClick = ui::dismissAdvancedSearch) { Text("Cancel") }
        if (!edit.searching) TextButton(onClick = search) { Text("Search") }
    }
}

@Composable
private fun FieldTitle(label: String) {
    Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
}

/** A field's name, then its operator and value side by side. */
@Composable
private fun FieldRow(f: Field, edit: AdvancedSearchEdit, query: AdvancedSearch.Query, onChange: (AdvancedSearch.Query) -> Unit) {
    val c = query.criterion(f.key)
    FieldTitle(if (f.key == "album_titlesearch" && !edit.lms9) "Album" else f.label)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ChoiceField(f.ops.map { it.key to it.label }, c.op, { onChange(query.with(f.key, c.copy(op = it))) }, Modifier.weight(1f))
        if (f.kind == Kind.Choice) {
            val values = when (f.key) {
                AdvancedSearch.BITRATE -> AdvancedSearch.BITRATES
                AdvancedSearch.SAMPLE_RATE -> edit.options.sampleRates
                else -> edit.options.sampleSizes
            }.map { (k, v) -> k.toString() to v }
            ChoiceField(values, c.value.ifEmpty { "0" }, { onChange(query.with(f.key, c.copy(value = it))) }, Modifier.weight(1f))
        } else {
            OutlinedTextField(
                value = c.value,
                onValueChange = { onChange(query.with(f.key, Criterion(c.op, it))) },
                placeholder = f.placeholder?.let { p -> { Text(p) } },
                singleLine = true,
                keyboardOptions = if (f.kind == Kind.Range || (f.kind == Kind.FullRange && c.op != "BETWEEN" && c.op != "NOT BETWEEN")) {
                    KeyboardOptions(keyboardType = KeyboardType.Number)
                } else {
                    KeyboardOptions.Default
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** The artist roles to search in, as lms-material's chips: tap to pick them from a list. */
@Composable
private fun RolesRow(query: AdvancedSearch.Query, onChange: (AdvancedSearch.Query) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    val names = AdvancedSearch.ROLES.filter { it.first in query.roles }.joinToString(", ") { it.second }
    Box(Modifier.padding(top = 8.dp)) {
        OutlinedTextField(
            value = names.ifEmpty { "None" },
            onValueChange = {},
            readOnly = true,
            trailingIcon = { Icon(PlayerIcons.ArrowDropDown, contentDescription = null) },
            modifier = Modifier.fillMaxWidth(),
        )
        Box(Modifier.matchParentSize().clickable { picking = true })
    }
    if (picking) {
        var picked by remember { mutableStateOf(query.roles) }
        AlertDialog(
            onDismissRequest = { picking = false; onChange(query.copy(roles = picked)) },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(AdvancedSearch.ROLES, key = { it.first }) { (role, label) ->
                        val on = role in picked
                        val toggle = { picked = if (on) picked - role else picked + role }
                        Row(Modifier.fillMaxWidth().clickable(onClick = toggle), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = on, onCheckedChange = { toggle() })
                            Text(label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { picking = false; onChange(query.copy(roles = picked)) }) { Text("OK") } },
        )
    }
}

/** A select: shows the chosen label, opens the choices when tapped. */
@Composable
private fun <T> ChoiceField(choices: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedTextField(
            value = choices.firstOrNull { it.first == selected }?.second ?: selected.toString(),
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            trailingIcon = { Icon(PlayerIcons.ArrowDropDown, contentDescription = null) },
            modifier = Modifier.fillMaxWidth(),
        )
        Box(Modifier.matchParentSize().clickable { open = true })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.heightIn(max = 360.dp)) {
            choices.forEach { (key, label) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { open = false; onSelect(key) })
            }
        }
    }
}
