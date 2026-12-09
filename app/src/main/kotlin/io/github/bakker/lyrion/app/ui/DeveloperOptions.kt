/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.bakker.lyrion.app.BuildConfig
import io.github.bakker.lyrion.core.stream.NetworkProfile

/** The app's version; tapping it seven times shows the developer options, as on Android itself. */
@Composable
fun VersionRow(vm: MainViewModel) {
    val context = LocalContext.current
    ListItem(
        headlineContent = { Text("Version") },
        supportingContent = { Text(BuildConfig.VERSION_NAME) },
        modifier = Modifier.clickable {
            if (vm.versionTapped()) Toast.makeText(context, "Developer options are on", Toast.LENGTH_SHORT).show()
        },
    )
}

private fun NetworkProfile.title() = when (this) {
    NetworkProfile.Off -> "Off"
    NetworkProfile.Mobile -> "Good 4G"
    NetworkProfile.Weak -> "Weak 4G"
    NetworkProfile.Poor -> "One bar"
}

private fun NetworkProfile.description() = when (this) {
    NetworkProfile.Off -> "Use the network as it is."
    else -> "${if (kbps >= 1000) "${kbps / 1000} Mbit/s" else "$kbps kbit/s"}, ${latencyMs} ms delay"
}

/** Tools for trying the player on a bad network when the real one is too good. */
@Composable
fun DeveloperSection(state: UiState, vm: MainViewModel) {
    if (!state.developerOptions) return
    HorizontalDivider(Modifier.padding(vertical = 8.dp))
    Text(
        "Developer options",
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
    Text(
        "Simulate a poor network",
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    )
    Text(
        "Slows down the music this phone's player streams, to try playback on a bad connection. " +
            "The rest of the app keeps the real network. While it runs, Media quality treats the phone as " +
            "being on mobile data, so the Cellular setting applies.",
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
    NetworkProfile.entries.forEach { profile ->
        ListItem(
            headlineContent = { Text(profile.title()) },
            supportingContent = { Text(profile.description()) },
            trailingContent = { RadioButton(selected = state.simulatedNetwork == profile, onClick = null) },
            modifier = Modifier.selectable(
                selected = state.simulatedNetwork == profile,
                role = Role.RadioButton,
                onClick = { vm.setSimulatedNetwork(profile) },
            ),
        )
    }
    ListItem(
        headlineContent = { Text("Drop the connection now and then") },
        supportingContent = { Text("About every 2 minutes, for 5 to 40 seconds, like a tunnel.") },
        trailingContent = { Switch(checked = state.simulatedDrops, onCheckedChange = vm::setSimulatedDrops) },
    )
    ListItem(
        headlineContent = { Text("Drop the connection now") },
        supportingContent = { Text("Cuts the player's connection to the server for 20 seconds.") },
        modifier = Modifier.clickable(onClick = vm::dropConnectionNow),
    )
    ListItem(
        headlineContent = { Text("Hide developer options") },
        supportingContent = { Text("Also stops any simulation.") },
        modifier = Modifier.clickable { vm.setDeveloperOptions(false) },
    )
}
