/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.bakker.lyrion.app.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.bakker.lyrion.app.BuildConfig
import io.github.bakker.lyrion.app.R
import io.github.bakker.lyrion.core.model.Player
import io.github.bakker.lyrion.app.remote.RemoteMode
import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.stream.NetworkProfile

@Composable
private fun CrashBanner(state: UiState, vm: MainViewModel) {
    if (state.pendingCrash == null) return
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth().padding(16.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("The app crashed last time", style = MaterialTheme.typography.titleMedium)
            Text("Would you like to report it? You'll see everything before it is sent.")
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = vm::dismissCrash) { Text("Dismiss") }
                TextButton(onClick = { vm.openBugReport(includeCrash = true) }) { Text("Report") }
            }
        }
    }
}

@Composable
fun SetupScreen(
    state: UiState,
    vm: MainViewModel,
    requestLocalNetwork: () -> Unit = {},
    openAppSettings: () -> Unit = {},
) {
    val saved = state.server
    var host by rememberSaveable { mutableStateOf(saved?.host.orEmpty()) }
    var port by rememberSaveable { mutableStateOf((saved?.port ?: 9000).toString()) }
    var user by rememberSaveable { mutableStateOf(saved?.username.orEmpty()) }
    var password by rememberSaveable { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Connect to Lyrion") },
                navigationIcon = {
                    if (state.setupCancelable) TextButton(onClick = vm::cancelChangeServer) { Text("Back") }
                },
                actions = { TextButton(onClick = { vm.openBugReport() }) { Text("Report a bug") } },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState()),
        ) {
            CrashBanner(state, vm)
            Text(
                "Servers on this network",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            if (state.needsLocalNetwork) {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "To search for servers, ${stringResource(R.string.app_name)} needs access to your local network. " +
                            "Android shows this as the \"Nearby devices\" permission.",
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = requestLocalNetwork) { Text("Allow") }
                        TextButton(onClick = openAppSettings) { Text("Open settings") }
                    }
                }
            } else if (state.discovering) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("Searching…")
                }
            } else if (state.discovered.isEmpty()) {
                Text(
                    "No server answered. Check that you are on the same network, or enter the address below.",
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            state.discovered.forEach { server ->
                ListItem(
                    headlineContent = { Text(server.name) },
                    supportingContent = {
                        Text("${server.host}:${server.httpPort}" + (server.version?.let { " · LMS $it" } ?: ""))
                    },
                    modifier = Modifier.clickable(enabled = !state.connecting) {
                        vm.connect(ServerConfig(server.host, server.httpPort, name = server.name))
                    },
                )
            }
            TextButton(
                onClick = vm::discover,
                enabled = !state.discovering,
                modifier = Modifier.padding(horizontal = 8.dp),
            ) { Text("Search again") }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Or enter the address", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Away from home, turn on Remote access to connect through the built-in Tailscale, or connect " +
                        "your own VPN and enter the server's VPN address.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedButton(onClick = vm::openRemoteAccess, modifier = Modifier.fillMaxWidth()) {
                    Text(if (state.remoteMode == RemoteMode.Off) "Remote access" else "Remote access: ${state.remoteMode.summary().substringBefore(':')}")
                }
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it.trim() },
                    label = { Text("Host name or IP address") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = port,
                    onValueChange = { port = it.filter(Char::isDigit).take(5) },
                    label = { Text("Port") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = user,
                    onValueChange = { user = it },
                    label = { Text("Username (only if the server has a password)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Button(
                    onClick = {
                        vm.connect(
                            ServerConfig(
                                host = host,
                                port = port.toIntOrNull() ?: 9000,
                                username = user.ifBlank { null },
                                password = password.ifBlank { null },
                            ),
                        )
                    },
                    enabled = host.isNotBlank() && !state.connecting,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (state.connecting) "Connecting…" else "Connect") }
            }
        }
    }
}

@Composable
fun PlayersScreen(state: UiState, vm: MainViewModel) {
    val status = state.status
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(state.server?.name ?: state.server?.host ?: "Lyrion")
                        if (status != null) {
                            Text("LMS ${status.version}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                },
                actions = {
                    TextButton(onClick = vm::refresh, enabled = !state.connecting) { Text("Refresh") }
                    TextButton(onClick = vm::changeServer) { Text("Server") }
                    TextButton(onClick = { vm.openBugReport() }) { Text("Bug") }
                    TextButton(onClick = vm::openSettings) { Text("Settings") }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item { CrashBanner(state, vm) }
            if (status != null) {
                item {
                    Text(
                        listOfNotNull(
                            status.totalAlbums?.let { "$it albums" },
                            status.totalArtists?.let { "$it artists" },
                            status.totalSongs?.let { "$it tracks" },
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp),
                    )
                }
                item {
                    Text(
                        "Players",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
                if (status.players.isEmpty()) {
                    item { Text("No players are known to this server yet.", Modifier.padding(16.dp)) }
                }
                items(status.players, key = { it.id }) { player ->
                    PlayerRow(
                        player,
                        onClick = { vm.openPlayer(player.id) },
                        onTogglePower = { vm.togglePlayerPower(player.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayerRow(player: Player, onClick: () -> Unit, onTogglePower: () -> Unit) {
    val stateText = when {
        !player.isConnected -> "Disconnected"
        !player.isPoweredOn -> "Off"
        player.isPlaying -> "Playing"
        else -> "Idle"
    }
    ListItem(
        headlineContent = { Text(player.name) },
        supportingContent = { Text((player.modelName ?: player.model ?: "Unknown model") + " · " + stateText) },
        trailingContent = {
            // As in lms-material's player list: a power button per player, dimmed while it is off.
            if (player.isConnected && player.canPowerOff) {
                IconButton(onClick = onTogglePower) {
                    Icon(
                        PlayerIcons.Power,
                        contentDescription = (if (player.isPoweredOn) "Switch off " else "Switch on ") + player.name,
                        tint = if (player.isPoweredOn) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        },
                    )
                }
            }
        },
        modifier = Modifier.clickable(enabled = player.isConnected, onClick = onClick),
    )
}

@Composable
fun BugReportScreen(state: UiState, vm: MainViewModel) {
    val context = LocalContext.current
    var title by rememberSaveable { mutableStateOf(if (state.reportCrash != null) "App crashed" else "") }
    var description by rememberSaveable { mutableStateOf("") }
    var includeLog by rememberSaveable { mutableStateOf(true) }
    val (report, redactor) = remember(title, description, includeLog, state.reportCrash) {
        vm.buildReport(title, description, includeLog)
    }
    val preview = remember(report, redactor) { report.toMarkdown(redactor) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Report a bug") },
                navigationIcon = { TextButton(onClick = vm::closeBugReport) { Text("Back") } },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Reports go to the project's public GitHub page. Server addresses, user names, " +
                    "passwords and device IDs are removed. Check the preview before sending.",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Short summary") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("What happened, and what did you expect?") },
                minLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Include the app's recent log", Modifier.weight(1f))
                Switch(checked = includeLog, onCheckedChange = { includeLog = it })
            }
            Text("Preview", style = MaterialTheme.typography.titleMedium)
            Surface(
                tonalElevation = 2.dp,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
            ) {
                Text(
                    preview,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState()).padding(12.dp),
                )
            }
            Button(
                onClick = {
                    val url = vm.issueUrl(report, redactor)
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
                        vm.reportSent()
                    } catch (_: ActivityNotFoundException) {
                        // No browser: fall through to sharing.
                    }
                },
                enabled = title.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Open as GitHub issue") }
            OutlinedButton(
                onClick = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "[${context.getString(R.string.app_name)}] " + title)
                        putExtra(Intent.EXTRA_TEXT, preview)
                    }
                    context.startActivity(Intent.createChooser(send, "Send report"))
                    vm.reportSent()
                },
                enabled = title.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Share or e-mail instead") }
            Text(
                "Version ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }
}

@Composable
fun SettingsScreen(
    state: UiState,
    vm: MainViewModel,
    changePauseOnCall: (Boolean) -> Unit,
    changeLocalPlayer: (Boolean) -> Unit,
    openAppSettings: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Application") },
                navigationIcon = { TextButton(onClick = vm::closeSettings) { Text("Back") } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            Text(
                "Server",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            val server = state.server
            ListItem(
                headlineContent = { Text(server?.name ?: server?.host ?: "No server") },
                supportingContent = {
                    Text(
                        listOfNotNull(
                            server?.let { "${it.host}:${it.port}" },
                            state.status?.version?.let { "LMS $it" },
                            "via Tailscale".takeIf { state.viaTailscale },
                        ).joinToString(" · ").ifEmpty { "Search this network for servers, or enter an address." },
                    )
                },
                trailingContent = { Text("Change", color = MaterialTheme.colorScheme.primary) },
                modifier = Modifier.clickable(onClick = vm::changeServer),
            )
            ListItem(
                headlineContent = { Text("Remote access") },
                supportingContent = {
                    Text(
                        "Reach the server away from home through the built-in Tailscale. " +
                            state.remoteMode.summary() + (if (state.viaTailscale) " (in use now)." else "."),
                    )
                },
                modifier = Modifier.clickable(onClick = vm::openRemoteAccess),
            )
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text(
                "This phone",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            ListItem(
                headlineContent = { Text("Use this phone as a player") },
                supportingContent = {
                    Text(
                        "The phone shows up in Lyrion as a player, like a Squeezebox. Music plays through the " +
                            "phone's speaker, headphones or Bluetooth. You can rename it in LMS.",
                    )
                },
                trailingContent = { Switch(checked = state.localPlayerEnabled, onCheckedChange = changeLocalPlayer) },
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
                    Switch(
                        checked = state.powerOffOnCarDisconnect,
                        onCheckedChange = vm::setPowerOffOnCarDisconnect,
                        enabled = state.localPlayerEnabled,
                    )
                },
            )
            ListItem(
                headlineContent = { Text("Media quality") },
                supportingContent = { Text(state.mediaQualitySummary()) },
                modifier = Modifier.clickable(onClick = vm::openMediaQuality),
            )
            if (state.developerOptions && state.simulatedNetwork != NetworkProfile.Off) {
                Text(
                    "Simulating a poor network (developer options).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            DownloadSettings(state, vm)
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text(
                "Phone calls",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            ListItem(
                headlineContent = { Text("Pause during calls") },
                supportingContent = {
                    Text("Pauses the player you last opened when a call rings or is answered. Needs the Phone permission.")
                },
                trailingContent = { Switch(checked = state.pauseOnCall, onCheckedChange = changePauseOnCall) },
            )
            ListItem(
                headlineContent = { Text("Resume after the call") },
                supportingContent = { Text("Only if the app paused it.") },
                trailingContent = {
                    Switch(
                        checked = state.resumeAfterCall,
                        onCheckedChange = vm::setResumeAfterCall,
                        enabled = state.pauseOnCall,
                    )
                },
            )
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text(
                "Media controls for the player you last opened appear in the notification shade and on the lock " +
                    "screen while it plays. If Android blocked a permission, you can change it in the app's settings.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            TextButton(onClick = openAppSettings, modifier = Modifier.padding(horizontal = 8.dp)) {
                Text("Open app settings")
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            ListItem(
                headlineContent = { Text("Report a bug") },
                supportingContent = { Text("Opens a prefilled GitHub issue with the app's recent log.") },
                modifier = Modifier.clickable { vm.openBugReport() },
            )
            DeveloperSection(state, vm)
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            VersionRow(vm)
        }
    }
}

/** Interface settings: how the app looks, as lms-material's Interface page. */
@Composable
fun InterfaceSettingsScreen(state: UiState, vm: MainViewModel) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Interface") },
                navigationIcon = { TextButton(onClick = vm::closeSettings) { Text("Back") } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            Text(
                "Appearance",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ListItem(
                    headlineContent = { Text("Use wallpaper colours") },
                    supportingContent = { Text("Take the app's colours from your wallpaper instead of Lyrion's green.") },
                    trailingContent = {
                        Switch(checked = state.wallpaperColours, onCheckedChange = vm::setWallpaperColours)
                    },
                )
            }
        }
    }
}
