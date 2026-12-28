/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

@file:OptIn(ExperimentalLayoutApi::class)

package io.github.bakker.lyrion.app.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.bakker.lyrion.core.rpc.BrowseMode
import io.github.bakker.lyrion.core.rpc.SettingChoice
import io.github.bakker.lyrion.core.ui.ColourUsage
import io.github.bakker.lyrion.core.ui.FontSize
import io.github.bakker.lyrion.core.ui.HomeButton
import io.github.bakker.lyrion.core.ui.HomeItem
import io.github.bakker.lyrion.core.ui.InterfaceSettings
import io.github.bakker.lyrion.core.ui.NowPlayingBar
import io.github.bakker.lyrion.core.ui.Screensaver
import io.github.bakker.lyrion.core.ui.ThemeColour
import io.github.bakker.lyrion.core.ui.UiTheme

/** What the Interface page can ask for; screenshot tests use a stand-in. */
interface InterfaceUi {
    fun closeSettings()
    fun setWallpaperColours(enabled: Boolean)
    fun changeInterface(change: (InterfaceSettings) -> InterfaceSettings)
    fun saveInterfaceDefault()
    fun revertInterface()
    /** Reads the server's My Music entries, for "Browse modes". */
    fun loadBrowseModes()
}

/**
 * Interface settings: how the app looks, as lms-material's page of that name (js/ui-settings.js),
 * in its order and wording. "All options" adds the ones most people leave alone. Left out is what
 * only its desktop and browser versions have.
 */
@Composable
fun InterfaceSettingsScreen(state: UiState, ui: InterfaceUi) {
    val s = state.interfaceSettings
    val all = s.allOptions
    Scaffold(
        topBar = {
            AppTopBar(
                title = { Text("Interface") },
                navigationIcon = { TextButton(onClick = ui::closeSettings) { Text("Back") } },
                actions = {
                    Text("All options", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = all,
                        onCheckedChange = { on -> ui.changeInterface { it.copy(allOptions = on) } },
                        modifier = Modifier.padding(horizontal = 12.dp).semantics { contentDescription = "All options" },
                    )
                },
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
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            GeneralSection(state, s, all, ui)
            BrowseSection(state, s, all, ui)
            NowPlayingSection(s, all, ui)
            QueueSection(s, all, ui)
            if (all) {
                Section("Track Information")
                SwitchRow("Draw background", COVER_BACKGROUND, s.infoBackdrop) { on -> ui.changeInterface { it.copy(infoBackdrop = on) } }
                ScreensaverSection(s, ui)
                Section("Main Menu")
                SwitchRow(
                    "Shortcuts",
                    "Show shortcuts to pinned home screen items in main menu. (NOTE: Radio streams and random mixes are excluded.)",
                    s.drawerShortcuts,
                ) { on -> ui.changeInterface { it.copy(drawerShortcuts = on) } }
                DefaultsSection(ui)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

private const val COVER_BACKGROUND = "Use cover of current track as background."
private const val TECH_INFO = "Show file type, bitrate, etc."
private const val CONTEXT = "Show 'performed by', 'from', etc. when listing track details (e.g. Title by Artist from Album)."

@Composable
private fun GeneralSection(state: UiState, s: InterfaceSettings, all: Boolean, ui: InterfaceUi) {
    Section("General")
    EnumRow("Theme", UiTheme.entries, s.theme, { it.label }) { v -> ui.changeInterface { it.copy(theme = v) } }
    EnumRow("Color", ColourUsage.entries, s.colourUsage, { it.label }) { v -> ui.changeInterface { it.copy(colourUsage = v) } }
    val wallpaper = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && s.colourUsage != ColourUsage.PerPlayer
    if (s.colourUsage == ColourUsage.Standard && !(wallpaper && state.wallpaperColours)) {
        ColourGrid(s.colour) { v -> ui.changeInterface { it.copy(colour = v) } }
    }
    if (s.colourUsage == ColourUsage.PerPlayer) {
        Text(
            "Choose each player's color in its Player settings.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
    }
    if (wallpaper) {
        SwitchRow("Use wallpaper colors", "Take the app's colors from your wallpaper instead.", state.wallpaperColours, onChange = ui::setWallpaperColours)
    }
    SwitchRow("Color toolbars", "Use chosen color for toolbars.", s.colourToolbars) { on -> ui.changeInterface { it.copy(colourToolbars = on) } }
    if (s.theme.canTint) {
        SwitchRow("Tint background", "Tint background with chosen color.", s.tinted) { on -> ui.changeInterface { it.copy(tinted = on) } }
    }
    if (all) {
        EnumRow("Now-playing bar", NowPlayingBar.entries, s.nowPlayingBar, { it.label }) { v -> ui.changeInterface { it.copy(nowPlayingBar = v) } }
        EnumRow("Font size", FontSize.entries, s.fontSize, { it.label }) { v -> ui.changeInterface { it.copy(fontSize = v) } }
        EnumRow("Volume step", InterfaceSettings.VOLUME_STEPS, s.volumeStep, { "$it%" }) { v -> ui.changeInterface { it.copy(volumeStep = v) } }
    }
    SwitchRow("Round covers", "Round the corners of cover-art, etc.", s.roundCovers) { on -> ui.changeInterface { it.copy(roundCovers = on) } }
    if (all) {
        SwitchRow(
            "Use default backgrounds",
            "If background images have been enabled (see options below), then use a default image if there is no current image.",
            s.defaultBackdrops,
        ) { on -> ui.changeInterface { it.copy(defaultBackdrops = on) } }
        SwitchRow(
            "Show rating",
            "Display rating stars." + if (state.canRate) "" else " NOTE: Changing ratings requires an additional plugin.",
            s.showRating,
        ) { on -> ui.changeInterface { it.copy(showRating = on) } }
    }
    EnumRow("Show home button", HomeButton.entries, s.homeButton, { it.label }) { v -> ui.changeInterface { it.copy(homeButton = v) } }
    Note(
        "When navigating into lists, show a home button to quickly navigate to the main (home) screen. " +
            "Otherwise you can click on the title to show a menu that contains 'Home'.",
    )
}

@Composable
private fun BrowseSection(state: UiState, s: InterfaceSettings, all: Boolean, ui: InterfaceUi) {
    var modes by remember { mutableStateOf(false) }
    Section("Browse")
    if (all) {
        SwitchRow("Sort favorites list", "Alphabetically sort favorites, rather than server supplied order.", s.sortFavorites) { on ->
            ui.changeInterface { it.copy(sortFavorites = on) }
        }
        SwitchRow("Draw background", COVER_BACKGROUND, s.browseBackdrop) { on -> ui.changeInterface { it.copy(browseBackdrop = on) } }
        SwitchRow("Display technical info", TECH_INFO, s.browseTechInfo) { on -> ui.changeInterface { it.copy(browseTechInfo = on) } }
    }
    SwitchRow("Show artist context, etc.", CONTEXT, s.browseContext) { on -> ui.changeInterface { it.copy(browseContext = on) } }
    SwitchRow("Show search button", "Show floating search button bottom right.", s.browseSearch) { on -> ui.changeInterface { it.copy(browseSearch = on) } }
    Text("Home screen items", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp))
    Note("Check the standard items which you wish to appear on the home screen.")
    HomeItem.entries.forEach { item ->
        CheckRow(
            item.label,
            item !in s.hiddenHome,
            action = if (item != HomeItem.MyMusic) null else {
                {
                    IconButton(onClick = { ui.loadBrowseModes(); modes = true }) {
                        Icon(LmsIcons.Settings, contentDescription = "Browse modes")
                    }
                }
            },
        ) { on -> ui.changeInterface { it.copy(hiddenHome = if (on) it.hiddenHome - item else it.hiddenHome + item) } }
    }
    if (modes) {
        AlertDialog(
            onDismissRequest = { modes = false },
            title = { Text("Browse modes") },
            text = { BrowseModeChoices(state.browseModes, s, ui) },
            confirmButton = { TextButton(onClick = { modes = false }) { Text("Close") } },
        )
    }
}

/** lms-material's "Browse modes": which entries My Music shows, and whether it groups them. */
@Composable
internal fun BrowseModeChoices(modes: List<BrowseMode>?, s: InterfaceSettings, ui: InterfaceUi) {
    Column(Modifier.verticalScroll(rememberScrollState())) {
        CheckRow("Split into categories", s.groupMyMusic) { on -> ui.changeInterface { it.copy(groupMyMusic = on) } }
        when {
            modes == null -> Text("Loading…", Modifier.padding(16.dp))
            modes.isEmpty() -> Text("The list comes from the Material Skin plugin on the server, which was not found.", Modifier.padding(16.dp))
            else -> modes.forEach { mode ->
                CheckRow(mode.title, mode.id !in s.disabledModes) { on ->
                    ui.changeInterface { it.copy(disabledModes = if (on) it.disabledModes - mode.id else it.disabledModes + mode.id) }
                }
            }
        }
    }
}

@Composable
private fun NowPlayingSection(s: InterfaceSettings, all: Boolean, ui: InterfaceUi) {
    Section("Now Playing")
    SwitchRow("Show track number", "Show track number next to title.", s.nowPlayingTrackNumber) { on ->
        ui.changeInterface { it.copy(nowPlayingTrackNumber = on) }
    }
    SwitchRow("Swipe to change track", "Swipe left and right on the cover to change track.", s.swipeTrack) { on -> ui.changeInterface { it.copy(swipeTrack = on) } }
    SwitchRow("Swipe to change volume", "Swipe up and down to change current volume.", s.swipeVolume) { on -> ui.changeInterface { it.copy(swipeVolume = on) } }
    if (all) {
        val seconds = { n: Int -> "$n seconds" }
        EnumRow("Skip backward", InterfaceSettings.SKIP_SECONDS, s.skipBack, seconds) { v -> ui.changeInterface { it.copy(skipBack = v) } }
        EnumRow("Skip forward", InterfaceSettings.SKIP_SECONDS, s.skipForward, seconds) { v -> ui.changeInterface { it.copy(skipForward = v) } }
        Note("Tap the cover on Now Playing for the skip buttons.")
        SwitchRow("Show current date and time", "Show current date and time in main toolbar if there is sufficient space.", s.clock) { on ->
            ui.changeInterface { it.copy(clock = on) }
        }
        SwitchRow("Draw background", COVER_BACKGROUND, s.nowPlayingBackdrop) { on -> ui.changeInterface { it.copy(nowPlayingBackdrop = on) } }
        SwitchRow("Use full screen for background", "Cover whole view (including toolbars, etc.) with background image.", s.nowPlayingFull) { on ->
            ui.changeInterface { it.copy(nowPlayingFull = on) }
        }
        SwitchRow("Display technical info", TECH_INFO, s.techInfo) { on -> ui.changeInterface { it.copy(techInfo = on) } }
    }
    SwitchRow("Show artist context, etc.", CONTEXT, s.nowPlayingContext) { on -> ui.changeInterface { it.copy(nowPlayingContext = on) } }
}

@Composable
private fun QueueSection(s: InterfaceSettings, all: Boolean, ui: InterfaceUi) {
    Section("Queue")
    SwitchRow("Auto-scroll to current track", "Scroll play queue when current track changes.", s.queueAutoScroll) { on ->
        ui.changeInterface { it.copy(queueAutoScroll = on) }
    }
    SwitchRow("Show track number", "Show track number next to title.", s.queueTrackNumber) { on -> ui.changeInterface { it.copy(queueTrackNumber = on) } }
    if (all) {
        SwitchRow("Three lines for track view", "Use three lines (title, artist, release) to show track details.", s.queueThreeLines) { on ->
            ui.changeInterface { it.copy(queueThreeLines = on) }
        }
        SwitchRow("Draw background", COVER_BACKGROUND, s.queueBackdrop) { on -> ui.changeInterface { it.copy(queueBackdrop = on) } }
    }
    SwitchRow("Show artist context, etc.", CONTEXT, s.queueContext) { on -> ui.changeInterface { it.copy(queueContext = on) } }
}

@Composable
private fun ScreensaverSection(s: InterfaceSettings, ui: InterfaceUi) {
    Section("Screensaver")
    EnumRow("Type", Screensaver.entries, s.screensaver, { it.label }) { v -> ui.changeInterface { it.copy(screensaver = v) } }
    Note(s.screensaver.description)
    if (s.screensaver == Screensaver.WebPage) {
        var url by remember { mutableStateOf(s.screensaverUrl) }
        var refresh by remember { mutableStateOf(s.screensaverRefresh.toString()) }
        OutlinedTextField(
            value = url,
            onValueChange = { v -> url = v; ui.changeInterface { it.copy(screensaverUrl = v.trim()) } },
            label = { Text("URL") },
            placeholder = { Text("http://") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        )
        OutlinedTextField(
            value = refresh,
            onValueChange = { v ->
                refresh = v.filter(Char::isDigit).take(4)
                ui.changeInterface { it.copy(screensaverRefresh = refresh.toIntOrNull() ?: 0) }
            },
            label = { Text("Reload interval (minutes, 0 = never)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        )
    }
    SwitchRow(
        "Switch to now-playing",
        "Switch to basic now-playing view (cover, details, and progress) after 5 minutes of inactivity. Helps to prevent burn-in on OLED screens.",
        s.screensaverNowPlaying,
    ) { on -> ui.changeInterface { it.copy(screensaverNowPlaying = on) } }
    // A phone turns its screen off by itself before either of these gets its turn.
    if (s.keepsScreenOn) Note("While LyrAMP is open, the phone's screen now stays on. That uses more battery.")
}

/** Android would switch the screen off before the screensaver or the now-playing view comes up. */
internal val InterfaceSettings.keepsScreenOn: Boolean get() = screensaver != Screensaver.Off || screensaverNowPlaying

@Composable
private fun DefaultsSection(ui: InterfaceUi) {
    var asking by remember { mutableStateOf<Boolean?>(null) }
    Section("Defaults")
    Text(
        "'Save as default' stores these settings on the Lyrion server, as the default for lms-material and LyrAMP. " +
            "'Revert to default' replaces the settings on this phone with that default.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
    FlowRow(Modifier.padding(horizontal = 4.dp)) {
        IconTextButton(LmsIcons.SaveAlt, "Save as default") { asking = true }
        IconTextButton(LmsIcons.SettingsBackupRestore, "Revert to default") { asking = false }
    }
    asking?.let { save ->
        AlertDialog(
            onDismissRequest = { asking = null },
            text = { Text(if (save) "Save the current settings as default for new users?" else "Revert to default settings?") },
            confirmButton = {
                TextButton(onClick = { asking = null; if (save) ui.saveInterfaceDefault() else ui.revertInterface() }) {
                    Text(if (save) "Save" else "Revert")
                }
            },
            dismissButton = { TextButton(onClick = { asking = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun IconTextButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        Text(label, Modifier.padding(start = 8.dp))
    }
}

/** lms-material's round colour samples, the chosen one ringed. */
@Composable
internal fun ColourGrid(selected: ThemeColour, onSelect: (ThemeColour) -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ThemeColour.entries.forEach { c ->
            val colour = Color(0xFF000000.toInt() or c.colour)
            // Lyrion's sample is half its light-mode colour, half its dark-mode one.
            val fill = if (c == ThemeColour.Lyrion) {
                Brush.horizontalGradient(0f to colour, 0.5f to colour, 0.5f to Color(0xFF000000.toInt() or c.accent), 1f to Color(0xFF000000.toInt() or c.accent))
            } else {
                Brush.horizontalGradient(listOf(colour, colour))
            }
            Box(
                Modifier.size(40.dp)
                    .border(if (c == selected) 3.dp else 0.dp, if (c == selected) MaterialTheme.colorScheme.onSurface else Color.Transparent, CircleShape)
                    .padding(5.dp).clip(CircleShape).background(fill)
                    .selectable(selected = c == selected, role = Role.RadioButton) { onSelect(c) }
                    .semantics { contentDescription = c.name },
            )
        }
    }
}

@Composable
private fun <T> EnumRow(label: String, choices: List<T>, selected: T, name: (T) -> String, onSelect: (T) -> Unit) {
    ChoiceRow(label, choices.mapIndexed { i, c -> SettingChoice(i.toString(), name(c)) }, choices.indexOf(selected).toString()) { key ->
        onSelect(choices[key.toInt()])
    }
}

@Composable
private fun CheckRow(label: String, checked: Boolean, action: (@Composable () -> Unit)? = null, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Checkbox) { onChange(!checked) }.padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        action?.invoke()
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
    )
}
