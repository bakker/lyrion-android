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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.bakker.lyrion.core.model.Player
import io.github.bakker.lyrion.core.rpc.ScanType
import io.github.bakker.lyrion.core.rpc.ServerInformation
import java.text.DateFormat
import java.util.Date

/** What the Information page can ask for. MainViewModel implements it; screenshot tests use a stand-in. */
interface InformationUi {
    fun closePage() = Unit
    fun startRescan(scan: ScanType) = Unit
    fun installPluginUpdates() = Unit
    fun restartLms() = Unit
    fun openPluginSettings() = Unit
    fun openServerSettings()
    fun infoPlayerSettings(playerId: String) = Unit
}

/**
 * lms-material's Information (js/information.js): the server's details, the library with its
 * scan state and Rescan menu, plugins and their updates, and the players. Its About section is
 * about lms-material itself, so LyrAMP leaves it out.
 */
@Composable
fun InformationScreen(state: UiState, ui: InformationUi) {
    BackHandler { ui.closePage() }
    val info = state.information
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        listOfNotNull("Information", info?.serverName).joinToString(" · "),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = { IconButton(onClick = ui::closePage) { Icon(PlayerIcons.ArrowBack, contentDescription = "Go back") } },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            if (info == null) {
                Text("Loading…", Modifier.padding(16.dp))
            } else {
                InformationContent(info, state, ui)
            }
        }
    }
}

@Composable
private fun InformationContent(info: ServerInformation, state: UiState, ui: InformationUi) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        if (info.server.isNotEmpty()) {
            Header("Server")
            info.server.forEach { Bullet("${it.label}: ${it.text}") }
        } else {
            Header("Server")
            state.status?.version?.let { Bullet("Version: $it") }
        }
        Row {
            ActionButton(LmsIcons.ServerSettings, "Server settings", ui::openServerSettings)
        }
        if (info.serverUpdate) Bullet("A new version of the server is available.")

        Header("Library")
        info.library.forEach { Bullet("${it.label}: ${it.text}") }
        when {
            info.scanning -> Bullet(info.scanProgress ?: "Scan in progress")
            info.lastScan != null && info.lastScan!! > 0 ->
                Bullet("Last scan: ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(info.lastScan!! * 1000))}")
        }
        if (!info.scanning && info.scanTypes.isNotEmpty()) RescanButton(info.scanTypes, ui)

        Header("Plugins")
        when {
            info.pluginsDownloading -> Bullet("Downloading plugin updates")
            info.needsRestart -> {
                Bullet("Plugins have been updated; the server needs a restart.")
                ActionButton(LmsIcons.Restart, "Restart server", ui::restartLms)
            }
            info.pluginUpdates.isNotEmpty() -> {
                Text("The following plugins have updates available:", Modifier.padding(vertical = 4.dp))
                info.pluginUpdates.forEach { Bullet(listOfNotNull(it.title, it.version).joinToString(" ")) }
                ActionButton(LmsIcons.Update, "Update plugins", ui::installPluginUpdates)
                Text("The following plugins are up to date:", Modifier.padding(top = 12.dp, bottom = 4.dp))
            }
        }
        val updating = info.pluginUpdates.map { it.name }.toSet()
        info.plugins.filter { info.pluginsDownloading || it.name !in updating }
            .forEach { Bullet(listOfNotNull(it.title, it.version).joinToString(" ")) }
        ActionButton(LmsIcons.Extension, "Manage plugins", ui::openPluginSettings)

        Header("Players")
        info.players.forEach { p ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Icon(playerIcon(Player(p.id, p.name, p.model, p.modelName, true, true, false, false, p.firmware)), null, Modifier.size(20.dp))
                Text(p.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 8.dp))
            }
            listOfNotNull(
                p.modelName?.let { "Model: $it" },
                p.model?.let { "Type: $it" },
                p.firmware?.let { "Firmware: $it" },
                p.ip?.let { "IP: $it" },
                "MAC Address: ${p.id}",
            ).forEach { Bullet(it) }
            ActionButton(LmsIcons.PlayerSettings, "Player settings") { ui.infoPlayerSettings(p.id) }
        }
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun Header(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 20.dp, bottom = 4.dp),
    )
}

@Composable
private fun Bullet(text: String) {
    Row(Modifier.padding(start = 4.dp, top = 2.dp)) {
        Text("•", Modifier.padding(end = 8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ActionButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Icon(icon, contentDescription = null, Modifier.size(20.dp))
        Text(label, Modifier.padding(start = 8.dp))
    }
}

/** lms-material's Rescan menu: the scan types the server offers. */
@Composable
private fun RescanButton(types: List<ScanType>, ui: InformationUi) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Icon(LmsIcons.Refresh, contentDescription = null, Modifier.size(20.dp))
            Text("Rescan", Modifier.padding(start = 8.dp))
            Icon(PlayerIcons.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            types.forEach { t -> DropdownMenuItem(text = { Text(t.name) }, onClick = { open = false; ui.startRescan(t) }) }
        }
    }
}
