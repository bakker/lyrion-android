/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.bakker.lyrion.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.crossfade
import io.github.bakker.lyrion.core.model.PlayMode
import io.github.bakker.lyrion.core.model.PlayerStatus
import io.github.bakker.lyrion.core.model.ShuffleMode
import android.os.SystemClock
import androidx.compose.runtime.mutableLongStateOf
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
fun NowPlayingScreen(state: UiState, vm: MainViewModel) {
    val status = state.playerStatus
    val track = status?.currentTrack
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(status?.playerName ?: "Player", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { TextButton(onClick = vm::closePlayer) { Text("Players") } },
                actions = {
                    TextButton(onClick = vm::openLibrary) { Text("My Music") }
                    TextButton(onClick = vm::openQueue) { Text("Queue") }
                    TextButton(onClick = vm::openPlayerSettings) { Text("Settings") }
                    if (status != null) {
                        TextButton(onClick = vm::togglePower) { Text(if (status.isPoweredOn) "Turn off" else "Turn on") }
                    }
                    TextButton(onClick = { vm.openBugReport() }) { Text("Bug") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Artwork(state.artworkUrl, vm.artworkAuthHeader())

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    track?.title ?: if (status == null) "Loading…" else "Nothing playing",
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                track?.artist?.let { Text(it, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center) }
                track?.album?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                }
                val queueIndex = status?.queueIndex
                if (status != null && status.queueLength > 0 && queueIndex != null) {
                    Text(
                        "${queueIndex + 1} of ${status.queueLength}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (status != null) {
                val duration = status.duration ?: track?.duration
                Progress(livePosition(status, state.statusAt, duration), duration, onSeek = vm::seekTo)
                TransportRow(
                    playing = status.mode == PlayMode.Play,
                    shuffle = status.shuffle,
                    repeat = vm.repeatState(state),
                    vm = vm,
                )
                Volume(status.volume, status.isMuted, status.volumeFixed, onChange = vm::changeVolume, onMute = vm::toggleMute)
            }

            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun Artwork(url: String?, authHeader: String?) {
    val context = LocalContext.current
    Box(
        Modifier.widthIn(max = 480.dp).fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (url == null) {
            Text("No artwork", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            val request = remember(url, authHeader) {
                ImageRequest.Builder(context).data(url).crossfade(true).apply {
                    if (authHeader != null) httpHeaders(NetworkHeaders.Builder().set("Authorization", authHeader).build())
                }.build()
            }
            AsyncImage(
                model = request,
                contentDescription = "Album artwork",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** Seek bar. While dragging, the thumb follows the finger; the seek is sent on release. */
@Composable
private fun Progress(position: Double, duration: Double?, onSeek: (Double) -> Unit) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    if (duration == null || duration <= 0) {
        Text(formatTime(position), style = MaterialTheme.typography.labelMedium)
        return
    }
    val shown = dragging ?: (position / duration).toFloat().coerceIn(0f, 1f)
    Column(Modifier.fillMaxWidth()) {
        Slider(
            value = shown,
            onValueChange = { dragging = it },
            onValueChangeFinished = {
                dragging?.let { onSeek(it * duration) }
                dragging = null
            },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatTime(shown * duration), style = MaterialTheme.typography.labelMedium)
            Text(formatTime(duration), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun Volume(volume: Int, muted: Boolean, fixed: Boolean, onChange: (Int) -> Unit, onMute: () -> Unit) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    // Drop the local drag value once the server reports the new volume.
    LaunchedEffect(volume) { if (dragging?.roundToInt() == volume) dragging = null }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onMute) { Text(if (muted) "Unmute" else "Mute") }
        if (fixed) {
            Text("Fixed volume", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Slider(
                value = dragging ?: volume.toFloat(),
                onValueChange = { dragging = it },
                onValueChangeFinished = { dragging?.let { onChange(it.roundToInt()) } },
                valueRange = 0f..100f,
                modifier = Modifier.weight(1f),
            )
            Text("${(dragging ?: volume.toFloat()).roundToInt()}", Modifier.padding(start = 8.dp).widthIn(min = 28.dp))
        }
    }
}

private fun formatTime(seconds: Double): String {
    val total = seconds.toInt().coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/**
 * LMS pushes the position only when something changes, so while playing it is moved on locally
 * from the time the last update arrived.
 */
@Composable
private fun livePosition(status: PlayerStatus, statusAt: Long, duration: Double?): Double {
    val playing = status.mode == PlayMode.Play
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(playing, statusAt) {
        now = SystemClock.elapsedRealtime()
        while (playing) {
            delay(500)
            now = SystemClock.elapsedRealtime()
        }
    }
    if (!playing || statusAt == 0L) return status.position
    val moved = status.position + (now - statusAt).coerceAtLeast(0) / 1000.0
    return if (duration != null && duration > 0) moved.coerceAtMost(duration) else moved
}

/** Repeat · Previous · Play/Pause · Next · Shuffle in one row, as lms-material lays them out. */
@Composable
private fun TransportRow(playing: Boolean, shuffle: ShuffleMode, repeat: RepeatState, vm: MainViewModel) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ModeButton(
            icon = if (repeat == RepeatState.Track) PlayerIcons.RepeatOne else PlayerIcons.Repeat,
            symbol = if (repeat == RepeatState.DontStopTheMusic) "∞" else null,
            on = repeat != RepeatState.Off,
            caption = when (repeat) {
                RepeatState.Off -> null
                RepeatState.Track -> "track"
                RepeatState.Queue -> "queue"
                RepeatState.DontStopTheMusic -> "DSTM"
            },
            description = repeat.label,
            onClick = vm::cycleRepeat,
        )
        IconButton(onClick = vm::skipPrevious, modifier = Modifier.size(56.dp)) {
            Icon(PlayerIcons.SkipPrevious, contentDescription = "Previous", modifier = Modifier.size(36.dp))
        }
        FilledIconButton(onClick = vm::togglePlay, modifier = Modifier.size(72.dp)) {
            Icon(
                if (playing) PlayerIcons.Pause else PlayerIcons.Play,
                contentDescription = if (playing) "Pause" else "Play",
                modifier = Modifier.size(40.dp),
            )
        }
        IconButton(onClick = vm::skipNext, modifier = Modifier.size(56.dp)) {
            Icon(PlayerIcons.SkipNext, contentDescription = "Next", modifier = Modifier.size(36.dp))
        }
        ModeButton(
            icon = PlayerIcons.Shuffle,
            symbol = null,
            on = shuffle != ShuffleMode.Off,
            caption = when (shuffle) {
                ShuffleMode.Off -> null
                ShuffleMode.Tracks -> "tracks"
                ShuffleMode.Releases -> "releases"
            },
            description = when (shuffle) {
                ShuffleMode.Off -> "Shuffle: off"
                ShuffleMode.Tracks -> "Shuffle: tracks"
                ShuffleMode.Releases -> "Shuffle: releases"
            },
            onClick = vm::cycleShuffle,
        )
    }
}

/** A mode toggle: dimmed when off, accent-coloured with a small caption naming the mode when on. */
@Composable
private fun ModeButton(
    icon: ImageVector,
    symbol: String?,
    on: Boolean,
    caption: String?,
    description: String,
    onClick: () -> Unit,
) {
    val color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(64.dp)) {
        IconButton(onClick = onClick) {
            if (symbol != null) {
                Text(symbol, color = color, fontSize = 26.sp, modifier = Modifier.semantics { contentDescription = description })
            } else {
                Icon(icon, contentDescription = description, tint = color, modifier = Modifier.size(28.dp))
            }
        }
        Text(caption.orEmpty(), style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
    }
}

