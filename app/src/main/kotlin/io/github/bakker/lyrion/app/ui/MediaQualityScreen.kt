/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */
@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.bakker.lyrion.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.bakker.lyrion.app.quality.MediaQualityStatus
import io.github.bakker.lyrion.app.quality.StreamNetwork
import io.github.bakker.lyrion.core.offline.DownloadQuality
import io.github.bakker.lyrion.core.quality.StreamQuality

/** One line for Application settings: what each network and downloads are set to. */
fun UiState.mediaQualitySummary(): String =
    "Wi-Fi: ${wifiQuality.title} · Cellular: ${cellularQuality.title} · Downloads: " +
        downloadQualityTitle(downloadQuality, wifiQuality)

private fun downloadQualityTitle(value: Int, wifi: StreamQuality): String = when (value) {
    DownloadQuality.FOLLOW_PLAYER -> "as Wi-Fi (${wifi.title})"
    DownloadQuality.NO_LIMIT -> "Lossless"
    else -> StreamQuality.LOSSY.firstOrNull { it.kbps == value }?.title ?: "$value kbps"
}

/** "Now on cellular: Automatic, playing at High (192 kbps)". */
private fun MediaQualityStatus.describe(): String {
    val level = if (active == StreamQuality.Lossless) "Lossless" else "${active.title} (${active.kbps} kbps)"
    val where = "Now on ${network.title}" + if (simulated) " (simulated poor network)" else ""
    return when {
        choice == active -> "$where: $level."
        choice == StreamQuality.Automatic -> "$where: Automatic, at $level."
        else -> "$where: stepped down from ${choice.title} to $level, because the connection can't keep up."
    }
}

/**
 * Media quality, laid out like Spotify's page: streaming quality for Wi-Fi and for mobile data,
 * Auto-adjust, and download quality. The streaming choices become this phone player's Bitrate
 * Limiting in LMS.
 */
@Composable
fun MediaQualityScreen(state: UiState, vm: MainViewModel) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Media quality") },
                navigationIcon = { TextButton(onClick = vm::closeMediaQuality) { Text("Back") } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            Text(
                "This phone",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
            )
            Text(
                "Changes apply to this phone's player only.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            state.qualityStatus?.let { q ->
                Text(
                    q.describe(),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Heading("Audio streaming quality")
            Note(
                "Quality changes on the next track, unless the track is downloaded. Lower qualities are MP3, " +
                    "made by your server.",
            )
            SubHeading("Wi-Fi streaming quality", "When the phone is on Wi-Fi.")
            StreamQuality.entries.forEach { q ->
                QualityOption(q.title, q.dataPerHour, state.wifiQuality == q) { vm.setWifiQuality(q) }
            }
            SubHeading("Cellular streaming quality", "When the phone uses mobile data, or a hotspot.")
            StreamQuality.entries.forEach { q ->
                QualityOption(q.title, q.dataPerHour, state.cellularQuality == q) { vm.setCellularQuality(q) }
            }
            ListItem(
                headlineContent = { Text("Auto-adjust") },
                supportingContent = {
                    Text(
                        "Steps down when the connection can't keep up with your choice, and back up when it " +
                            "recovers.",
                    )
                },
                trailingContent = { Switch(checked = state.autoAdjustQuality, onCheckedChange = vm::setAutoAdjustQuality) },
                modifier = Modifier.clickable { vm.setAutoAdjustQuality(!state.autoAdjustQuality) },
            )

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Heading("Download quality")
            Note("Higher-quality downloads take up more space. Applies to new downloads.")
            QualityOption(
                "Same as Wi-Fi streaming",
                "Currently ${state.wifiQuality.title}" +
                    if (state.wifiQuality == StreamQuality.Automatic) ", which downloads at Very high." else ".",
                state.downloadQuality == DownloadQuality.FOLLOW_PLAYER,
            ) { vm.setDownloadQuality(DownloadQuality.FOLLOW_PLAYER) }
            StreamQuality.LOSSY.forEach { q ->
                QualityOption(q.title, "${q.kbps} kbps", state.downloadQuality == q.kbps) { vm.setDownloadQuality(q.kbps) }
            }
            QualityOption(
                "Lossless",
                "The original file, untouched.",
                state.downloadQuality == DownloadQuality.NO_LIMIT,
            ) { vm.setDownloadQuality(DownloadQuality.NO_LIMIT) }
            // A value chosen before this page (96, 160, 224 or 256 kbps) stays until changed.
            if (state.downloadQuality > 0 && StreamQuality.LOSSY.none { it.kbps == state.downloadQuality }) {
                QualityOption("${state.downloadQuality} kbps", "Chosen earlier.", true) {}
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text(
                "Streaming quality is sent to your server as this player's Bitrate Limiting (Player > Audio in " +
                    "LMS's settings), so a change made there is replaced at the next network change.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Spacer(Modifier.padding(bottom = 24.dp))
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun SubHeading(title: String, description: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
    )
    Text(
        description,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
}

@Composable
private fun Note(text: String) {
    Text(
        "ⓘ  $text",
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

@Composable
private fun QualityOption(title: String, description: String, selected: Boolean, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(description) },
        trailingContent = { RadioButton(selected = selected, onClick = null) },
        modifier = Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
    )
}
