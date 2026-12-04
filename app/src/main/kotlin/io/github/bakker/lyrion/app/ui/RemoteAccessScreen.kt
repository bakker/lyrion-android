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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.bakker.lyrion.app.remote.RemoteMode
import io.github.bakker.lyrion.core.remote.TailnetPeer
import io.github.bakker.lyrion.core.remote.TailscaleStatus
import io.github.bakker.lyrion.core.remote.TailscaleStatus.State
import kotlinx.coroutines.delay

/** One line summary of the setting, for the Settings list. */
fun RemoteMode.summary(): String = when (this) {
    RemoteMode.Off -> "Off"
    RemoteMode.Auto -> "Automatic: through Tailscale when the server can't be reached directly"
    RemoteMode.Always -> "Always through Tailscale"
}

/**
 * Remote access through the app's built-in Tailscale: off by default. Laid out like the other
 * settings screens: a choice, the account, the server's address, then the fine print.
 */
@Composable
fun RemoteAccessScreen(state: UiState, vm: MainViewModel) {
    val ts by vm.tailscale.collectAsStateWithLifecycle()
    val mode = state.remoteMode
    val context = LocalContext.current
    val openUrl: (String) -> Unit = { url ->
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
        } catch (_: ActivityNotFoundException) {
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Remote access") },
                navigationIcon = { TextButton(onClick = vm::closeRemoteAccess) { Text("Back") } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            Text(
                "Reach your server away from home through Tailscale, built into this app. It carries only this " +
                    "app's connections to your server, and it doesn't use Android's VPN, so it works next to the " +
                    "Tailscale app or any other VPN.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )

            SectionTitle("Use built-in Tailscale")
            ModeOption(RemoteMode.Off, mode, "Off", "Use the network as it is: your home network, or your own VPN. Choose this if the Tailscale app is always on.", vm)
            ModeOption(RemoteMode.Auto, mode, "Automatic", "Connect directly when the server answers, and through Tailscale when it doesn't.", vm)
            ModeOption(RemoteMode.Always, mode, "Always", "Always connect through Tailscale.", vm)

            if (mode != RemoteMode.Off) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                SectionTitle("Tailscale account")
                AccountCard(ts, vm, openUrl)

                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                SectionTitle("Server's Tailscale address")
                ServerAddress(state, ts, vm)

                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                SectionTitle("Good to know")
                Text(
                    "• This phone joins your tailnet as its own machine, ${vm.tailscaleHostname()}, next to the Tailscale " +
                        "app's. With access controls, let it reach the server on ports 9000 and 3483.\n" +
                        "• The server needs Tailscale too. Turn off key expiry for it in the admin console, so it stays reachable.\n" +
                        "• Tailscale runs only while the app needs it. Nothing is sent to Tailscale's log service.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                ControlServer(vm)
            }
            Spacer(Modifier.padding(bottom = 24.dp))
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun ModeOption(value: RemoteMode, current: RemoteMode, title: String, description: String, vm: MainViewModel) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(description) },
        leadingContent = { RadioButton(selected = value == current, onClick = null) },
        modifier = Modifier.selectable(selected = value == current, role = Role.RadioButton) { vm.setRemoteMode(value) },
    )
}

@Composable
private fun AccountCard(ts: TailscaleStatus, vm: MainViewModel, openUrl: (String) -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (ts.state) {
                State.Running -> {
                    Text("Connected", style = MaterialTheme.typography.titleSmall)
                    val self = ts.self
                    Text(
                        listOfNotNull(
                            ts.tailnet?.let { "Tailnet $it" },
                            self?.let { "this phone is ${it.label}" + (it.address?.let { a -> " ($a)" } ?: "") },
                        ).joinToString(", ").replaceFirstChar { it.uppercase() },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedButton(onClick = vm::logOutTailscale) { Text("Log out") }
                }
                State.NeedsLogin -> {
                    Text("Not logged in", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Log in with the account your server uses. Tailscale's login page opens in your browser; " +
                            "come back here when it says you're connected.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    val url = ts.authUrl
                    if (url != null) {
                        Button(onClick = { openUrl(url) }) { Text("Log in to Tailscale") }
                    } else {
                        Busy("Getting the login link…")
                        // Normally the link comes by itself; after a log out it has to be asked for.
                        LaunchedEffect(Unit) {
                            delay(3_000)
                            vm.requestTailscaleLogin()
                        }
                    }
                }
                State.NeedsMachineAuth -> {
                    Text("Waiting for approval", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Your tailnet asks for new devices to be approved. Approve ${vm.tailscaleHostname()} in the " +
                            "Tailscale admin console, under Machines.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedButton(onClick = { openUrl("https://login.tailscale.com/admin/machines") }) {
                        Text("Open the admin console")
                    }
                }
                State.Stopped -> {
                    Text("Tailscale did not start", style = MaterialTheme.typography.titleSmall)
                    ts.error?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    OutlinedButton(onClick = vm::logOutTailscale) { Text("Reset and start again") }
                }
                State.Off, State.Starting -> Busy("Starting Tailscale…")
            }
        }
    }
}

@Composable
private fun Busy(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(12.dp))
        Text(text)
    }
}

@Composable
private fun ServerAddress(state: UiState, ts: TailscaleStatus, vm: MainViewModel) {
    var host by rememberSaveable { mutableStateOf(vm.tailscaleServerHost()) }
    var picking by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "The server's address in your tailnet: its 100.x.y.z address or machine name. Leave it empty to use " +
                "the address you connect with" + (state.server?.host?.let { " ($it)" } ?: "") + ".",
            style = MaterialTheme.typography.bodySmall,
        )
        OutlinedTextField(
            value = host,
            onValueChange = {
                host = it.trim()
                vm.setTailscaleServerHost(host)
            },
            label = { Text("Tailscale address") },
            placeholder = { Text(state.server?.host ?: "100.x.y.z") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        TextButton(
            onClick = { picking = !picking },
            enabled = ts.state == State.Running,
        ) { Text(if (picking) "Hide machines" else "Find server") }
    }
    if (picking) {
        val candidates = ts.serverCandidates
        if (candidates.isEmpty()) {
            Text("No other machines in this tailnet.", Modifier.padding(horizontal = 16.dp))
        }
        candidates.forEach { peer ->
            PeerRow(peer) {
                host = peer.address.orEmpty()
                vm.setTailscaleServerHost(host)
                picking = false
            }
        }
    }
}

@Composable
private fun PeerRow(peer: TailnetPeer, onPick: () -> Unit) {
    ListItem(
        headlineContent = { Text(peer.label) },
        supportingContent = {
            Text(listOfNotNull(peer.address, peer.os.ifEmpty { null }, if (peer.online) null else "offline").joinToString(" · "))
        },
        modifier = Modifier.clickable(onClick = onPick),
    )
}

/** Headscale users point the app at their own control server; most people never open this. */
@Composable
private fun ControlServer(vm: MainViewModel) {
    var open by rememberSaveable { mutableStateOf(vm.tailscaleControlUrl().isNotEmpty()) }
    var url by rememberSaveable { mutableStateOf(vm.tailscaleControlUrl()) }
    TextButton(onClick = { open = !open }, modifier = Modifier.padding(horizontal = 8.dp)) {
        Text(if (open) "Hide control server" else "Use your own control server (Headscale)")
    }
    if (open) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = url,
                onValueChange = { url = it.trim() },
                label = { Text("Control server URL") },
                placeholder = { Text("https://headscale.example.com") },
                supportingText = { Text("Empty means Tailscale's own. Changing it logs this phone out.") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = { vm.setTailscaleControlUrl(url) },
                enabled = url != vm.tailscaleControlUrl() && (url.isEmpty() || url.startsWith("https://") || url.startsWith("http://")),
            ) { Text("Use this control server") }
        }
    }
}
