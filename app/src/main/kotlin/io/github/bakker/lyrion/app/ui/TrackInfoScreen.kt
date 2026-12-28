/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.unit.dp
import io.github.bakker.lyrion.core.model.Track

@Composable
fun TrackInfoScreen(state: UiState, vm: MainViewModel) {
    val cover = rememberCover(state.artworkUrl, vm.artworkAuthHeader())
    TrackInfoContent(state, vm, cover)
}

/**
 * The info page of the playing track, as lms-material shows it: details and lyrics, the artist's
 * biography and the album review, all from the Music and Artist Information (MAI) plugin.
 */
@Composable
fun TrackInfoContent(state: UiState, ui: PlayerUi, cover: CoverArt?) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val track = state.playerStatus?.currentTrack
    val info = state.trackInfo
    PlayerShell(state, ui, cover, bottomBar = { PlayerTabs(PlayerTab.Playing, ui) }, backdrop = Backdrop.Info) {
        PrimaryTabRow(
            selectedTabIndex = tab,
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            listOf("Track", "Artist", "Album").forEachIndexed { i, label ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(label) })
            }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            if (track == null) {
                Text("Nothing is playing.")
                return@Column
            }
            val loading = state.trackInfoLoading
            when (tab) {
                0 -> {
                    Text(track.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    TrackDetails(track)
                    Spacer(Modifier.height(16.dp))
                    InfoText(info?.lyrics, loading, empty = "No lyrics found.")
                }
                1 -> {
                    Text(track.artist ?: "Unknown artist", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    InfoText(info?.biography, loading, empty = "No biography found.")
                }
                else -> {
                    Text(
                        (track.album ?: "Unknown album") + (track.year?.let { " ($it)" } ?: ""),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(8.dp))
                    InfoText(info?.review, loading, empty = "No review found.")
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun TrackDetails(track: Track) {
    val rows = listOfNotNull(
        track.artist?.let { "Artist" to it },
        track.albumArtist?.takeIf { it != track.artist }?.let { "Album artist" to it },
        track.album?.let { "Album" to it },
        trackNumberLabel(track)?.let { "Track" to it },
        track.year?.let { "Year" to it.toString() },
        track.duration?.let { "Length" to formatTime(it) },
    )
    rows.forEach { (label, value) ->
        Row(Modifier.padding(vertical = 2.dp)) {
            Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(112.dp))
            Text(value)
        }
    }
}

@Composable
private fun InfoText(html: String?, loading: Boolean, empty: String) {
    when {
        html != null -> {
            val text = remember(html) { AnnotatedString.fromHtml(html.replace("\n", "<br>")) }
            Text(text, style = MaterialTheme.typography.bodyLarge)
        }
        loading -> Text("Fetching…", color = MaterialTheme.colorScheme.onSurfaceVariant)
        else -> Text(
            "$empty This page needs the Music and Artist Information plugin on the server.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
