/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LyrionTheme {
                val state by viewModel.state.collectAsStateWithLifecycle()
                BackHandler(enabled = state.screen == Screen.BugReport) { viewModel.closeBugReport() }
                BackHandler(enabled = state.screen == Screen.NowPlaying) { viewModel.closePlayer() }
                BackHandler(enabled = state.screen == Screen.Queue) { viewModel.closeQueue() }
                BackHandler(enabled = state.screen == Screen.Library) { viewModel.libraryBack() }
                when (state.screen) {
                    Screen.Setup -> SetupScreen(state, viewModel)
                    Screen.Players -> PlayersScreen(state, viewModel)
                    Screen.NowPlaying -> NowPlayingScreen(state, viewModel)
                    Screen.Queue -> QueueScreen(state, viewModel)
                    Screen.Library -> LibraryScreen(state, viewModel)
                    Screen.BugReport -> BugReportScreen(state, viewModel)
                }
            }
        }
    }
}
