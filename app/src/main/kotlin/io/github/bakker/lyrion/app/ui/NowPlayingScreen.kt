/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.bakker.lyrion.app.ui

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bakker.lyrion.core.model.PlayMode
import io.github.bakker.lyrion.core.model.PlayerStatus
import io.github.bakker.lyrion.core.model.ShuffleMode
import kotlinx.coroutines.delay

@Composable
fun NowPlayingScreen(state: UiState, vm: MainViewModel) {
    val cover = rememberCover(state.artworkUrl, vm.artworkAuthHeader())
    NowPlayingContent(state, vm, cover)
}

/** lms-material's phone Now Playing view: big cover, three centred lines, progress, transport. */
@Composable
fun NowPlayingContent(state: UiState, ui: PlayerUi, cover: CoverArt?, preview: ShellPreview = ShellPreview.None) {
    val status = state.playerStatus
    val track = status?.currentTrack
    PlayerShell(state, ui, cover, bottomBar = { PlayerTabs(PlayerTab.Playing, ui) }, preview = preview) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // The cover takes what the text, progress and buttons leave, and never more than the width.
            val side = minOf(maxWidth - 16.dp, maxHeight - 260.dp).coerceAtLeast(120.dp)
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier.size(side).shadow(10.dp, RoundedCornerShape(6.dp)).clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    if (cover != null) {
                        Image(cover.image, contentDescription = "Album artwork", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    } else {
                        Icon(
                            PlayerIcons.MusicNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.size(side / 3),
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Column(Modifier.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        track?.title ?: if (status == null) "Loading…" else "Nothing playing",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val artists = listOfNotNull(track?.artist, track?.albumArtist?.takeIf { it != track.artist })
                    if (artists.isNotEmpty()) {
                        Text(
                            artists.joinToString(" • "),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    track?.album?.let { album ->
                        Text(
                            album + (track.year?.let { " ($it)" } ?: ""),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                state.error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp))
                }
                val queueIndex = status?.queueIndex
                Text(
                    if (status != null && status.queueLength > 0 && queueIndex != null) "${queueIndex + 1} of ${status.queueLength}" else "",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                if (status != null) {
                    val duration = status.duration ?: track?.duration
                    ProgressRow(livePosition(status, state.statusAt, duration), duration, onSeek = ui::seekTo)
                    TransportRow(status, ui.repeatState(state), ui)
                } else {
                    Spacer(Modifier.height(88.dp))
                }
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

/** Elapsed · thin progress bar · total, as lms-material lays them out. Tap or drag to seek. */
@Composable
private fun ProgressRow(position: Double, duration: Double?, onSeek: (Double) -> Unit) {
    val accent = LocalChrome.current.accent
    val rest = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
    var dragging by remember { mutableStateOf<Float?>(null) }
    val known = duration != null && duration > 0
    val fraction = dragging ?: if (known) (position / duration!!).toFloat().coerceIn(0f, 1f) else 0f
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            formatTime(if (known && dragging != null) dragging!! * duration!! else position),
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(44.dp),
        )
        Canvas(
            Modifier.weight(1f).height(24.dp).semantics { contentDescription = "Position" }
                .pointerInput(known, duration) {
                    if (!known) return@pointerInput
                    detectTapGestures { onSeek((it.x / size.width).coerceIn(0f, 1f) * duration!!) }
                }
                .pointerInput(known, duration) {
                    if (!known) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { dragging = (it.x / size.width).coerceIn(0f, 1f) },
                        onDragEnd = {
                            dragging?.let { onSeek(it * duration!!) }
                            dragging = null
                        },
                        onDragCancel = { dragging = null },
                    ) { change, _ -> dragging = (change.position.x / size.width).coerceIn(0f, 1f) }
                },
        ) {
            val y = size.height / 2
            val stroke = 3.dp.toPx()
            drawLine(rest, Offset(0f, y), Offset(size.width, y), stroke, StrokeCap.Round)
            if (fraction > 0f) drawLine(accent, Offset(0f, y), Offset(size.width * fraction, y), stroke, StrokeCap.Round)
            if (dragging != null) drawCircle(accent, 6.dp.toPx(), Offset(size.width * fraction, y))
        }
        Text(
            if (known) formatTime(duration!!) else "",
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(44.dp),
        )
    }
}

/** lms-material's repeat icons: off, one track, the queue, Don't Stop The Music (∞), Random Mix (dice). */
internal val RepeatState.icon: ImageVector
    get() = when (this) {
        RepeatState.Off -> LmsIcons.RepeatOff
        RepeatState.Track -> PlayerIcons.RepeatOne
        RepeatState.Queue -> PlayerIcons.Repeat
        RepeatState.DontStopTheMusic -> LmsIcons.AllInclusive
        RepeatState.RandomMix -> LmsIcons.DiceMultiple
    }

/** lms-material's shuffle icons: off, by track, by release. */
internal val ShuffleMode.icon: ImageVector
    get() = when (this) {
        ShuffleMode.Off -> LmsIcons.ShuffleOff
        ShuffleMode.Tracks -> PlayerIcons.Shuffle
        ShuffleMode.Releases -> LmsIcons.ShuffleAlbums
    }

/** Repeat · Previous · Play/Pause · Next · Shuffle, as lms-material lays them out. */
@Composable
private fun TransportRow(status: PlayerStatus, repeat: RepeatState, ui: PlayerUi) {
    val shuffle = status.shuffle
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 40.dp).height(64.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ModeButton(
            icon = repeat.icon,
            symbol = null,
            on = repeat != RepeatState.Off,
            caption = when (repeat) {
                RepeatState.Off -> null
                RepeatState.Track -> "track"
                RepeatState.Queue -> "queue"
                RepeatState.DontStopTheMusic -> "DSTM"
                RepeatState.RandomMix -> "random"
            },
            description = repeat.label,
            onClick = ui::cycleRepeat,
        )
        IconButton(onClick = ui::skipPrevious) {
            Icon(PlayerIcons.SkipPrevious, contentDescription = "Previous", modifier = Modifier.size(30.dp))
        }
        PlayPauseButton(status.mode == PlayMode.Play, ui::togglePlay, size = 48)
        IconButton(onClick = ui::skipNext) {
            Icon(PlayerIcons.SkipNext, contentDescription = "Next", modifier = Modifier.size(30.dp))
        }
        ModeButton(
            icon = shuffle.icon,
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
            onClick = ui::cycleShuffle,
        )
    }
}

/** A mode toggle: dimmed when off; in the cover's colour, with a tiny caption naming the mode, when on. */
@Composable
internal fun ModeButton(
    icon: ImageVector,
    symbol: String?,
    on: Boolean,
    caption: String?,
    description: String,
    onClick: () -> Unit,
    size: Int = 22,
) {
    val color = if (on) LocalChrome.current.accent else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
    Box(contentAlignment = Alignment.Center) {
        IconButton(onClick = onClick) {
            if (symbol != null) {
                Text(symbol, color = color, fontSize = (size + 2).sp, modifier = Modifier.semantics { contentDescription = description })
            } else {
                Icon(icon, contentDescription = description, tint = color, modifier = Modifier.size(size.dp))
            }
        }
        if (caption != null) {
            Text(
                caption,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 9.sp,
                color = color,
                maxLines = 1,
                modifier = Modifier.align(Alignment.BottomCenter).padding(top = 40.dp),
            )
        }
    }
}

/**
 * LMS pushes the position only when something changes, so while playing it is moved on locally
 * from the time the last update arrived.
 */
@Composable
internal fun livePosition(status: PlayerStatus, statusAt: Long, duration: Double?): Double {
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

