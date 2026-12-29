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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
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
import io.github.bakker.lyrion.core.ui.InterfaceSettings
import io.github.bakker.lyrion.core.ui.adjustVolume
import kotlin.math.abs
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
    val settings = LocalInterface.current
    val volume = rememberVolumeSwipe(state, ui, settings)
    PlayerShell(state, ui, cover, bottomBar = { PlayerTabs(PlayerTab.Playing, ui) }, backdrop = Backdrop.Playing, preview = preview) {
        BoxWithConstraints(Modifier.fillMaxSize().then(volume.modifier)) {
            val rated = settings.showRating && track != null && !track.isRemote && (track.duration ?: 0.0) > 0 && !state.isOffline
            // The cover takes what the text, progress and buttons leave, and never more than the width.
            val side = minOf(maxWidth - 16.dp, maxHeight - if (rated) 292.dp else 260.dp).coerceAtLeast(120.dp)
            val corners = coverShape(6.dp)
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier.size(side).shadow(10.dp, corners).clip(corners)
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
                    if (status != null) CoverControls(state, status, ui, settings)
                }
                Spacer(Modifier.weight(1f))
                Column(Modifier.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        track?.let { t -> listOfNotNull(trackNumberLabel(t)?.takeIf { settings.nowPlayingTrackNumber }, t.title).joinToString(" • ") }
                            ?: if (status == null) "Loading…" else "Nothing playing",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val artists = listOfNotNull(track?.artist, track?.albumArtist?.takeIf { it != track.artist })
                    val credits = track?.credits?.takeIf { settings.nowPlayingContext }
                    if (credits != null || artists.isNotEmpty()) {
                        Text(
                            credits ?: artists.joinToString(" • "),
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
                            (if (settings.nowPlayingContext) "from " else "") + album + (track.year?.let { " ($it)" } ?: ""),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    if (rated && track != null) RatingStars(track.rating, enabled = state.canRate, onRate = ui::rateTrack)
                }
                Spacer(Modifier.weight(1f))
                state.error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp))
                }
                val queueIndex = status?.queueIndex
                val place = if (status != null && status.queueLength > 0 && queueIndex != null) "${queueIndex + 1} of ${status.queueLength}" else null
                Text(
                    listOfNotNull(track?.techInfo?.takeIf { settings.techInfo }, place).joinToString(" • "),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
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
            volume.shown?.let { shown ->
                Text(
                    "$shown%",
                    style = MaterialTheme.typography.displayLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.align(Alignment.Center)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                )
            }
        }
    }
}

/** "Swipe to change volume": [shown] is the new volume while the finger is down. */
private class VolumeSwipe(val shown: Int?, val modifier: Modifier)

/** lms-material's swipe up and down over the page: one volume step per 25 dp, sent when the finger lifts. */
@Composable
private fun rememberVolumeSwipe(state: UiState, ui: PlayerUi, settings: InterfaceSettings): VolumeSwipe {
    var shown by remember { mutableStateOf<Int?>(null) }
    val status = state.playerStatus
    if (!settings.swipeVolume || status == null || status.volumeFixed || state.isOffline) return VolumeSwipe(null, Modifier)
    val volume by rememberUpdatedState(status.volume)
    val playerId = status.playerId
    val step = settings.volumeStep
    return VolumeSwipe(
        shown,
        Modifier.pointerInput(playerId, step) {
            val perStep = 25.dp.toPx()
            var moved = 0f
            var start = 0
            detectVerticalDragGestures(
                onDragStart = { moved = 0f; start = volume; shown = volume },
                onDragCancel = { shown = null },
                onDragEnd = {
                    shown?.let { if (it != start) ui.setPlayerVolume(playerId, it) }
                    shown = null
                },
            ) { change, amount ->
                change.consume()
                moved += amount
                var v = start
                repeat((abs(moved) / perStep).toInt()) { v = adjustVolume(v, up = moved < 0, step) }
                shown = v
            }
        },
    )
}

/**
 * On the cover, as lms-material's phone page: a swipe left or right changes the track ("Swipe to
 * change track"), and a tap shows buttons to skip back and forward within it for three seconds.
 */
@Composable
private fun CoverControls(state: UiState, status: PlayerStatus, ui: PlayerUi, settings: InterfaceSettings) {
    var shownAt by remember { mutableLongStateOf(0L) }
    LaunchedEffect(shownAt) {
        if (shownAt != 0L) {
            delay(3_000)
            shownAt = 0L
        }
    }
    val swipe = if (!settings.swipeTrack) Modifier else {
        Modifier.pointerInput(Unit) {
            var moved = 0f
            detectHorizontalDragGestures(
                onDragStart = { moved = 0f },
                onDragEnd = { if (abs(moved) > 60.dp.toPx()) if (moved < 0) ui.skipNext() else ui.skipPrevious() },
            ) { change, amount -> change.consume(); moved += amount }
        }
    }
    Box(
        Modifier.fillMaxSize().then(swipe).pointerInput(Unit) {
            detectTapGestures { shownAt = if (shownAt == 0L) SystemClock.elapsedRealtime() else 0L }
        },
    ) {
        if (shownAt != 0L) SkipButtons(state, status, ui, settings) { shownAt = SystemClock.elapsedRealtime() }
    }
}

/** lms-material's rewind and fast-forward buttons over the cover, by the seconds chosen in Interface settings. */
@Composable
internal fun SkipButtons(state: UiState, status: PlayerStatus, ui: PlayerUi, settings: InterfaceSettings, onUsed: () -> Unit) {
    val duration = status.duration ?: status.currentTrack?.duration
    val position = livePosition(status, state.statusAt, duration)
    val back = settings.skipBack
    val forward = settings.skipForward
    Row(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SkipButton(rewindIcon(back), "Skip back $back seconds", enabled = position >= back) { onUsed(); ui.seekTo(position - back) }
        SkipButton(forwardIcon(forward), "Skip forward $forward seconds", enabled = duration != null && position + forward < duration) {
            onUsed()
            ui.seekTo(position + forward)
        }
    }
}

@Composable
private fun SkipButton(icon: ImageVector, description: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(64.dp).background(Color.Black.copy(alpha = 0.5f), CircleShape),
    ) {
        Icon(icon, contentDescription = description, tint = Color.White.copy(alpha = if (enabled) 1f else 0.4f), modifier = Modifier.size(36.dp))
    }
}

private fun rewindIcon(seconds: Int): ImageVector = when (seconds) {
    5 -> LmsIcons.Rewind5
    15 -> LmsIcons.Rewind15
    30 -> LmsIcons.Rewind30
    else -> LmsIcons.Rewind10
}

private fun forwardIcon(seconds: Int): ImageVector = when (seconds) {
    5 -> LmsIcons.FastForward5
    10 -> LmsIcons.FastForward10
    15 -> LmsIcons.FastForward15
    else -> LmsIcons.FastForward30
}

/**
 * lms-material's rating: five stars, halves included. A tap sets the rating, and on the first star
 * of a one-star track takes it away; [enabled] only when the server can store ratings.
 */
@Composable
internal fun RatingStars(rating: Int, enabled: Boolean, onRate: (Int) -> Unit) {
    val halves = Math.round(rating / 10f)
    Row(Modifier.padding(top = 4.dp).semantics { contentDescription = "Rating: ${halves / 2f} of 5 stars" }) {
        (1..5).forEach { star ->
            Icon(
                when {
                    halves >= star * 2 -> LmsIcons.Star
                    halves == star * 2 - 1 -> LmsIcons.StarHalf
                    else -> LmsIcons.StarBorder
                },
                contentDescription = if (enabled) "Rate $star" else null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.clip(CircleShape)
                    .clickable(enabled = enabled) { onRate(if (star == 1 && halves in 1..2) 0 else star) }
                    .padding(horizontal = 6.dp, vertical = 2.dp).size(24.dp),
            )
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

