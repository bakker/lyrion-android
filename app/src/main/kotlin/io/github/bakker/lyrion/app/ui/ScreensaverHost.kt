/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.text.format.DateFormat
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.bakker.lyrion.core.model.PlayMode
import io.github.bakker.lyrion.core.ui.InterfaceSettings
import io.github.bakker.lyrion.core.ui.Screensaver
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class Idle { None, Saver, NowPlaying }

/**
 * lms-material's screensaver (js/screensaver.js) over the whole app: after a minute without a touch
 * while nothing plays, the chosen saver; after five minutes, with "Switch to now-playing", a plain
 * now-playing view. [touched] changes with every touch or key, which ends either.
 */
@Composable
fun ScreensaverHost(state: UiState, vm: MainViewModel, touched: Long) {
    val settings = state.interfaceSettings
    if (!settings.keepsScreenOn) return
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    val playing = state.playerStatus?.mode == PlayMode.Play
    val hasTrack by rememberUpdatedState(state.playerStatus?.currentTrack != null)
    var idle by remember { mutableStateOf(Idle.None) }
    LaunchedEffect(touched, playing, settings.screensaver, settings.screensaverNowPlaying) {
        // As lms-material: when music starts under the clock, its cover is what you want to see.
        if (idle == Idle.Saver && playing) vm.showNowPlaying()
        idle = Idle.None
        if (settings.screensaver != Screensaver.Off && !playing) launch {
            delay(InterfaceSettings.SCREENSAVER_AFTER_SECONDS * 1000L)
            idle = Idle.Saver
        }
        if (settings.screensaverNowPlaying) launch {
            delay(InterfaceSettings.NOW_PLAYING_AFTER_SECONDS * 1000L)
            if (idle == Idle.None && hasTrack) idle = Idle.NowPlaying
        }
    }
    if (idle == Idle.None) return
    HideSystemBars()
    BackHandler { idle = Idle.None }
    // The touch that ends it must not press what is underneath.
    val swallow = Modifier.fillMaxSize().pointerInput(Unit) {
        awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            idle == Idle.NowPlaying -> IdleNowPlaying(state, rememberCover(state.artworkUrl, vm.artworkAuthHeader()))
            settings.screensaver == Screensaver.WebPage -> WebSaver(settings.screensaverUrl, settings.screensaverRefresh)
            settings.screensaver == Screensaver.Blank -> Unit
            else -> ClockSaver(state.playerStatus?.playerName, moving = settings.screensaver == Screensaver.MovingClock, alarm = vm::nextAlarm)
        }
        Box(swallow)
    }
}

@Composable
private fun HideSystemBars() {
    val view = LocalView.current
    val window = (view.context as? Activity)?.window ?: return
    DisposableEffect(window) {
        val bars = WindowCompat.getInsetsController(window, view)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { bars.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

/** Time, date, the next alarm and the player's name; [moving] puts them elsewhere every five minutes. */
@Composable
internal fun ClockSaver(playerName: String?, moving: Boolean, alarm: suspend () -> Long?) {
    val context = LocalContext.current
    val still = LocalInspectionMode.current
    var now by remember { mutableStateOf(Date()) }
    var place by remember { mutableStateOf(BiasAlignment(0f, 0f)) }
    val next by produceState<Long?>(null, now) { value = alarm() }
    LaunchedEffect(moving) {
        var minutes = 0
        while (!still) {
            now = Date()
            if (moving && minutes++ % 5 == 0) place = BiasAlignment(Random.nextFloat() * 1.6f - 0.8f, Random.nextFloat() * 1.6f - 0.8f)
            delay(60_000L - System.currentTimeMillis() % 60_000L)
        }
    }
    fun date(d: Date) = SimpleDateFormat(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEMMMMd"), Locale.getDefault()).format(d)
    val time = DateFormat.getTimeFormat(context)
    val dim = Color.White.copy(alpha = 0.6f)
    Box(Modifier.fillMaxSize().background(Color.Black).padding(16.dp), contentAlignment = place) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(time.format(now), fontSize = 72.sp, lineHeight = 80.sp, color = Color.White.copy(alpha = 0.8f))
            Text(date(now), style = MaterialTheme.typography.titleLarge, color = dim)
            next?.let {
                val at = Date(it * 1000)
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(LmsIcons.Alarm, contentDescription = "Alarm", tint = dim, modifier = Modifier.size(20.dp))
                    Text("${date(at)} ${time.format(at)}", Modifier.padding(start = 8.dp), color = dim, style = MaterialTheme.typography.bodyLarge)
                }
            }
            if (playerName != null) Text(playerName, Modifier.padding(top = 12.dp), color = dim, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** The user's own page, such as a dashboard; reloaded every [refresh] minutes. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WebSaver(url: String, refresh: Int) {
    if (!url.startsWith("http://") && !url.startsWith("https://")) return
    var page by remember { mutableStateOf<WebView?>(null) }
    AndroidView(
        factory = { context ->
            WebView(context).apply {
                webViewClient = WebViewClient()
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                loadUrl(url)
                page = this
            }
        },
        onRelease = { it.destroy() },
        modifier = Modifier.fillMaxSize(),
    )
    LaunchedEffect(page, refresh) {
        while (refresh > 0) {
            delay(refresh * 60_000L)
            page?.reload()
        }
    }
}

/** Cover, details and progress on black, moved a little every minute so nothing burns in. */
@Composable
internal fun IdleNowPlaying(state: UiState, cover: CoverArt?) {
    val status = state.playerStatus ?: return
    val track = status.currentTrack ?: return
    val duration = status.duration ?: track.duration
    val still = LocalInspectionMode.current
    var place by remember { mutableStateOf(0f) }
    LaunchedEffect(Unit) {
        while (!still) {
            delay(60_000)
            place = Random.nextFloat() * 1.4f - 0.7f
        }
    }
    val dim = Color.White.copy(alpha = 0.6f)
    Box(Modifier.fillMaxSize().background(Color.Black).padding(24.dp), contentAlignment = BiasAlignment(0f, place)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (cover != null) {
                Image(
                    cover.image,
                    contentDescription = "Album artwork",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.widthIn(max = 280.dp).fillMaxWidth().aspectRatio(1f).clip(coverShape(6.dp)),
                )
            }
            Text(
                track.title,
                Modifier.padding(top = 16.dp),
                color = Color.White.copy(alpha = 0.85f),
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            listOfNotNull(track.artist, track.album).forEach {
                Text(it, color = dim, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (duration != null && duration > 0) {
                val position = livePosition(status, state.statusAt, duration)
                Box(Modifier.padding(top = 12.dp).widthIn(max = 280.dp).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.2f))) {
                    Box(Modifier.fillMaxWidth((position / duration).toFloat().coerceIn(0f, 1f)).fillMaxHeight().background(dim))
                }
                Text("${formatTime(position)} / ${formatTime(duration)}", color = dim, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
