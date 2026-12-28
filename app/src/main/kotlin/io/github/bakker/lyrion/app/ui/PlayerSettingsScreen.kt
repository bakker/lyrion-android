/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package io.github.bakker.lyrion.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.bakker.lyrion.core.rpc.Alarm
import io.github.bakker.lyrion.core.rpc.PlayerSettings
import io.github.bakker.lyrion.core.rpc.PlayerSettingsKeys
import io.github.bakker.lyrion.core.rpc.SettingChoice
import io.github.bakker.lyrion.core.rpc.deleteAlarm
import io.github.bakker.lyrion.core.rpc.renamePlayer
import io.github.bakker.lyrion.core.rpc.saveAlarm
import io.github.bakker.lyrion.core.rpc.setAlarmEnabled
import io.github.bakker.lyrion.core.rpc.setPlayerPref
import io.github.bakker.lyrion.core.rpc.setSleep
import io.github.bakker.lyrion.core.rpc.syncWith
import io.github.bakker.lyrion.core.rpc.unsync
import io.github.bakker.lyrion.core.ui.ColourUsage
import io.github.bakker.lyrion.core.ui.ThemeColour
import kotlin.math.roundToInt

/** Player settings modelled on lms-material's: the everyday settings natively, the rest via LMS's pages. */
@Composable
fun PlayerSettingsScreen(state: UiState, vm: MainViewModel) {
    val settings = state.playerSettings
    Scaffold(
        topBar = {
            AppTopBar(
                title = {
                    Text(
                        "Player settings · ${state.playerStatus?.playerName ?: settings?.name.orEmpty()}",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = { TextButton(onClick = vm::closePlayerSettings) { Text("Back") } },
            )
        },
        bottomBar = {
            state.settingsMessage?.let {
                Text(
                    it,
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.inverseSurface).padding(16.dp),
                    color = MaterialTheme.colorScheme.inverseOnSurface,
                )
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            if (settings == null) {
                if (state.settingsMessage == null) Text("Loading…", Modifier.padding(16.dp))
            } else {
                SettingsContent(state, settings, vm)
            }
        }
    }
}

@Composable
private fun SettingsContent(state: UiState, s: PlayerSettings, vm: MainViewModel) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Section("General")
        NameField(s.name) { name -> vm.changePlayerSetting("Renamed to $name") { renamePlayer(it, name) } }
        // As lms-material: only when Interface settings ask for a color per player.
        if (state.interfaceSettings.colourUsage == ColourUsage.PerPlayer) {
            Text("Color", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp, top = 8.dp))
            ColourGrid(ThemeColour.of(state.playerColours[state.selectedPlayerId]), vm::setPlayerColour)
        }

        Section("Audio")
        ChoiceRow("On track change", PlayerSettingsKeys.TRANSITIONS, s.transitionType.toString()) { key ->
            vm.changePlayerSetting { setPlayerPref(it, PlayerSettingsKeys.TRANSITION_TYPE, key) }
        }
        if (s.transitionType != 0) {
            SliderRow("Fade duration", s.transitionDuration, 0..10, unit = " s") { value ->
                vm.changePlayerSetting { setPlayerPref(it, PlayerSettingsKeys.TRANSITION_DURATION, value) }
            }
        }
        SwitchRow(
            "Smart crossfade",
            "Do not crossfade successive tracks from the same album.",
            s.smartCrossfade,
            enabled = s.transitionType == 1,
        ) { on -> vm.changePlayerSetting { setPlayerPref(it, PlayerSettingsKeys.TRANSITION_SMART, if (on) 1 else 0) } }
        ChoiceRow("Volume gain", PlayerSettingsKeys.REPLAY_GAINS, s.replayGainMode.toString()) { key ->
            vm.changePlayerSetting { setPlayerPref(it, PlayerSettingsKeys.REPLAY_GAIN, key) }
        }
        if (s.dstmChoices.isNotEmpty()) {
            ChoiceRow("Don't Stop The Music", s.dstmChoices, s.dstmProvider.ifEmpty { "0" }) { key ->
                vm.changePlayerSetting { setPlayerPref(it, PlayerSettingsKeys.DSTM_PROVIDER, key) }
            }
        }

        Section("Alarms")
        SwitchRow("Enable alarms", "Enable alarm functionality.", s.alarmsEnabled) { on ->
            vm.changePlayerSetting { setPlayerPref(it, PlayerSettingsKeys.ALARMS_ENABLED, if (on) 1 else 0) }
        }
        AlarmList(s.alarms, vm)
        SliderRow("Alarm volume", s.alarmVolume, 0..100, unit = "%") { value ->
            vm.changePlayerSetting { setPlayerPref(it, PlayerSettingsKeys.ALARM_VOLUME, value) }
        }
        ChoiceRow("Snooze", minuteChoices(listOf(5, 9, 10, 15, 20, 30), s.alarmSnoozeMinutes), s.alarmSnoozeMinutes.toString()) { key ->
            vm.changePlayerSetting { setPlayerPref(it, PlayerSettingsKeys.ALARM_SNOOZE, key.toInt() * 60) }
        }
        ChoiceRow(
            "Stop the alarm after",
            listOf(SettingChoice("0", "Never")) + minuteChoices(listOf(15, 30, 45, 60, 90, 120), s.alarmTimeoutMinutes),
            s.alarmTimeoutMinutes.toString(),
        ) { key -> vm.changePlayerSetting { setPlayerPref(it, PlayerSettingsKeys.ALARM_TIMEOUT, key.toInt() * 60) } }
        SwitchRow("Fade in", "Fade in alarms when starting.", s.alarmFadeIn) { on ->
            vm.changePlayerSetting { setPlayerPref(it, PlayerSettingsKeys.ALARM_FADE, if (on) 1 else 0) }
        }

        if (s.libraries.size > 1) {
            Section("Library")
            Text(
                "Limits Random Mix and similar modes on this player to one virtual library.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            ChoiceRow("Library", s.libraries, s.libraryId) { key ->
                vm.changePlayerSetting { setPlayerPref(it, PlayerSettingsKeys.LIBRARY, key) }
            }
        }

        Section("Other settings")
        SleepRow(s.sleepSeconds) { seconds ->
            vm.changePlayerSetting(if (seconds == 0) "Sleep timer off" else "Sleeps in ${seconds / 60} minutes") { setSleep(it, seconds) }
        }
        SyncRows(state, s, vm)
        ListItem(
            headlineContent = { Text("Extra settings") },
            supportingContent = { Text("All of LMS's settings for this player, such as sync options and plugin settings.") },
            modifier = Modifier.clickable { vm.openWebSettings(state.selectedPlayerId) },
        )
        Box(Modifier.padding(bottom = 24.dp))
    }
}

private fun minuteChoices(standard: List<Int>, current: Int): List<SettingChoice> =
    (standard + current).filter { it > 0 }.distinct().sorted().map { SettingChoice(it.toString(), "$it minutes") }

@Composable
internal fun Section(title: String) {
    HorizontalDivider(Modifier.padding(top = 8.dp))
    Text(
        title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun NameField(current: String, onSave: (String) -> Unit) {
    var name by rememberSaveable(current) { mutableStateOf(current) }
    val save = { if (name.isNotBlank() && name.trim() != current) onSave(name.trim()) }
    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Name") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }),
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = save, enabled = name.isNotBlank() && name.trim() != current) { Text("Save") }
    }
}

@Composable
internal fun ChoiceRow(label: String, choices: List<SettingChoice>, selected: String, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        ListItem(
            headlineContent = { Text(label) },
            supportingContent = { Text(choices.firstOrNull { it.key == selected }?.label ?: selected.ifEmpty { "—" }) },
            trailingContent = { Icon(PlayerIcons.ArrowDropDown, contentDescription = null) },
            modifier = Modifier.clickable { open = true },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            choices.forEach { choice ->
                DropdownMenuItem(
                    text = { Text(if (choice.key == selected) "✓  ${choice.label}" else choice.label) },
                    onClick = {
                        open = false
                        if (choice.key != selected) onSelect(choice.key)
                    },
                )
            }
        }
    }
}

@Composable
internal fun SwitchRow(title: String, description: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(description) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange, enabled = enabled) },
        modifier = Modifier.clickable(enabled = enabled) { onChange(!checked) },
    )
}

@Composable
private fun SliderRow(title: String, value: Int, range: IntRange, unit: String, onDone: (Int) -> Unit) {
    var current by remember(value) { mutableFloatStateOf(value.toFloat()) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text("$title: ${current.roundToInt()}$unit", style = MaterialTheme.typography.bodyLarge)
        Slider(
            value = current,
            onValueChange = { current = it },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = if (range.last - range.first <= 20) range.last - range.first - 1 else 0,
            onValueChangeFinished = { if (current.roundToInt() != value) onDone(current.roundToInt()) },
        )
    }
}

private val DAY_NAMES = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")

/** Shows Monday first, as most of Europe does; LMS numbers Sunday 0. */
private val DAY_ORDER = listOf(1, 2, 3, 4, 5, 6, 0)

private fun formatTime(seconds: Int) = "%02d:%02d".format(seconds / 3600, (seconds % 3600) / 60)

private fun formatDays(days: Set<Int>): String = when {
    days.size == 7 -> "Every day"
    days == setOf(1, 2, 3, 4, 5) -> "Weekdays"
    days == setOf(0, 6) -> "Weekends"
    days.isEmpty() -> "No days"
    else -> DAY_ORDER.filter { it in days }.joinToString(" ") { DAY_NAMES[it] }
}

@Composable
private fun AlarmList(alarms: List<Alarm>, vm: MainViewModel) {
    var editing by remember { mutableStateOf<Alarm?>(null) }
    alarms.forEach { alarm ->
        ListItem(
            headlineContent = { Text(formatTime(alarm.time), style = MaterialTheme.typography.titleLarge) },
            supportingContent = { Text(formatDays(alarm.days) + if (alarm.repeat) "" else " · once") },
            trailingContent = {
                Switch(
                    checked = alarm.enabled,
                    onCheckedChange = { on -> vm.changePlayerSetting { setAlarmEnabled(it, alarm.id, on) } },
                )
            },
            modifier = Modifier.clickable { editing = alarm },
        )
    }
    OutlinedButton(
        onClick = { editing = Alarm("", 7 * 3600, setOf(1, 2, 3, 4, 5), enabled = true, repeat = true, volume = null) },
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    ) { Text("Add alarm") }
    editing?.let { alarm ->
        AlarmDialog(
            alarm = alarm,
            onDismiss = { editing = null },
            onSave = { saved ->
                editing = null
                vm.changePlayerSetting(if (saved.id.isEmpty()) "Alarm added" else "Alarm saved") { saveAlarm(it, saved) }
            },
            onDelete = if (alarm.id.isEmpty()) {
                null
            } else {
                {
                    editing = null
                    vm.changePlayerSetting("Alarm deleted") { deleteAlarm(it, alarm.id) }
                }
            },
        )
    }
}

@Composable
private fun AlarmDialog(alarm: Alarm, onDismiss: () -> Unit, onSave: (Alarm) -> Unit, onDelete: (() -> Unit)?) {
    val time = rememberTimePickerState(alarm.time / 3600, (alarm.time % 3600) / 60, is24Hour = true)
    var days by remember { mutableStateOf(alarm.days) }
    var repeat by remember { mutableStateOf(alarm.repeat) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (alarm.id.isEmpty()) "Add alarm" else "Edit alarm") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                TimePicker(state = time)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    DAY_ORDER.forEach { day ->
                        FilterChip(
                            selected = day in days,
                            onClick = { days = if (day in days) days - day else days + day },
                            label = { Text(DAY_NAMES[day]) },
                        )
                    }
                }
                Row(Modifier.clickable { repeat = !repeat }.padding(vertical = 4.dp)) {
                    Checkbox(checked = repeat, onCheckedChange = { repeat = it })
                    Text("Repeat every week", Modifier.padding(top = 12.dp))
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(alarm.copy(time = time.hour * 3600 + time.minute * 60, days = days, repeat = repeat)) },
                enabled = days.isNotEmpty(),
            ) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text("Delete") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

@Composable
private fun SleepRow(sleepSeconds: Int, onSet: (Int) -> Unit) {
    val choices = listOf(SettingChoice("0", "Off")) +
        listOf(15, 30, 45, 60, 90).map { SettingChoice((it * 60).toString(), "In $it minutes") }
    val current = if (sleepSeconds > 0) "Sleeps in ${(sleepSeconds + 59) / 60} minutes" else "Off"
    var open by remember { mutableStateOf(false) }
    Box {
        ListItem(
            headlineContent = { Text("Sleep") },
            supportingContent = { Text(current) },
            trailingContent = { Icon(PlayerIcons.ArrowDropDown, contentDescription = null) },
            modifier = Modifier.clickable { open = true },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            choices.forEach { choice ->
                DropdownMenuItem(text = { Text(choice.label) }, onClick = {
                    open = false
                    onSet(choice.key.toInt())
                })
            }
        }
    }
}

@Composable
private fun SyncRows(state: UiState, s: PlayerSettings, vm: MainViewModel) {
    val me = state.selectedPlayerId ?: return
    val others = state.status?.players.orEmpty().filter { !it.id.equals(me, ignoreCase = true) }
    if (others.isEmpty()) return
    Text(
        if (s.syncedWith.isEmpty()) "Synchronize: not synced with any other player." else "Synchronize with:",
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp),
    )
    others.forEach { player ->
        val synced = s.syncedWith.any { it.equals(player.id, ignoreCase = true) }
        Row(
            Modifier.fillMaxWidth().clickable {
                vm.changePlayerSetting(if (synced) "${player.name} left the group" else "Synced with ${player.name}") {
                    if (synced) unsync(player.id) else syncWith(it, player.id)
                }
            }.padding(horizontal = 8.dp),
        ) {
            Checkbox(checked = synced, onCheckedChange = null, modifier = Modifier.padding(8.dp))
            Text(player.name, Modifier.padding(top = 20.dp))
        }
    }
}
