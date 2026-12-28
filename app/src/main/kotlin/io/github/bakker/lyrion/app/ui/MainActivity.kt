/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.ui

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import io.github.bakker.lyrion.app.LyrionApp
import io.github.bakker.lyrion.app.data.LocalNetworkPermission
import io.github.bakker.lyrion.app.localplayer.LocalPlaybackService
import io.github.bakker.lyrion.app.playback.CallMonitor
import io.github.bakker.lyrion.app.playback.PlaybackService

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    // Android 17+: "Nearby devices" (local network) access, needed to find and reach a server on the LAN.
    private val localNetworkRequest =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            viewModel.localNetworkPermissionResult(granted)
        }

    private fun requestLocalNetwork() = localNetworkRequest.launch(LocalNetworkPermission.NAME)

    // "Phone" permission, asked for only when the user switches on pausing during calls.
    private val phoneRequest =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            viewModel.setPauseOnCall(granted)
        }

    private fun changePauseOnCall(enabled: Boolean) {
        if (enabled && !CallMonitor.hasPermission(this)) {
            phoneRequest.launch(Manifest.permission.READ_PHONE_STATE)
        } else {
            viewModel.setPauseOnCall(enabled)
        }
    }

    private fun changeLocalPlayer(enabled: Boolean) {
        viewModel.setLocalPlayerEnabled(enabled)
        if (enabled) LocalPlaybackService.startIfEnabled(this) else LocalPlaybackService.stop(this)
    }

    /** Binding to the playback service while visible starts it and its media session. */
    private var controller: ListenableFuture<MediaController>? = null

    /** Changes with every touch and key, for the screensaver. */
    private val touched = mutableLongStateOf(0L)

    override fun onUserInteraction() {
        super.onUserInteraction()
        touched.longValue++
    }

    override fun onStart() {
        super.onStart()
        touched.longValue++
        (application as LyrionApp).playback.appVisible.value = true
        viewModel.onVisibilityChanged(true)
        LocalPlaybackService.startIfEnabled(this)
        controller = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java)))
            .buildAsync()
    }

    override fun onStop() {
        (application as LyrionApp).playback.appVisible.value = false
        viewModel.onVisibilityChanged(false)
        controller?.let { MediaController.releaseFuture(it) }
        controller = null
        super.onStop()
    }

    private fun openAppSettings() {
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
        )
    }

    override fun onResume() {
        super.onResume()
        if (viewModel.state.value.needsLocalNetwork && !LocalNetworkPermission.isMissing(this)) {
            viewModel.localNetworkPermissionResult(true)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null && LocalNetworkPermission.isMissing(this)) requestLocalNetwork()
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            LyrionTheme(state.interfaceSettings, state.wallpaperColours, state.playerColours[state.selectedPlayerId]) {
                BackHandler(enabled = state.screen == Screen.BugReport) { viewModel.closeBugReport() }
                // Back on Now Playing leaves the app, as in lms-material; the player stays selected.
                BackHandler(enabled = state.screen == Screen.NowPlaying && state.selectedPlayerId == null) { viewModel.closePlayer() }
                BackHandler(enabled = state.screen == Screen.TrackInfo) { viewModel.closeTrackInfo() }
                BackHandler(enabled = state.screen == Screen.Queue) { viewModel.closeQueue() }
                BackHandler(enabled = state.screen == Screen.Library) { viewModel.libraryBack() }
                BackHandler(enabled = state.screen == Screen.Settings || state.screen == Screen.InterfaceSettings) {
                    viewModel.closeSettings()
                }
                BackHandler(enabled = state.screen == Screen.Setup && state.setupCancelable) { viewModel.cancelChangeServer() }
                BackHandler(enabled = state.screen == Screen.PlayerSettings) { viewModel.closePlayerSettings() }
                BackHandler(enabled = state.screen == Screen.RemoteAccess) { viewModel.closeRemoteAccess() }
                BackHandler(enabled = state.screen == Screen.MediaQuality) { viewModel.closeMediaQuality() }
                when (state.screen) {
                    Screen.Setup -> SetupScreen(state, viewModel, ::requestLocalNetwork, ::openAppSettings)
                    Screen.Players -> PlayersScreen(state, viewModel)
                    Screen.NowPlaying -> NowPlayingScreen(state, viewModel)
                    Screen.Queue -> QueueScreen(state, viewModel)
                    Screen.Library -> LibraryScreen(state, viewModel)
                    Screen.TrackInfo -> TrackInfoScreen(state, viewModel)
                    Screen.BugReport -> BugReportScreen(state, viewModel)
                    Screen.Settings -> SettingsScreen(state, viewModel, ::changePauseOnCall, ::changeLocalPlayer, ::openAppSettings)
                    Screen.InterfaceSettings -> InterfaceSettingsScreen(state, viewModel)
                    Screen.PlayerSettings -> PlayerSettingsScreen(state, viewModel)
                    Screen.WebSettings -> WebSettingsScreen(state, viewModel)
                    Screen.RemoteAccess -> RemoteAccessScreen(state, viewModel)
                    Screen.MediaQuality -> MediaQualityScreen(state, viewModel)
                    Screen.ManagePlayers -> ManagePlayersScreen(state, viewModel)
                    Screen.Information -> InformationScreen(state, viewModel)
                }
                ScreensaverHost(state, viewModel, touched.longValue)
            }
        }
    }
}
