/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.bakker.lyrion.app.AppLog
import io.github.bakker.lyrion.app.BuildConfig
import io.github.bakker.lyrion.app.LyrionApp
import io.github.bakker.lyrion.app.data.AndroidDiscovery
import io.github.bakker.lyrion.app.data.EnvironmentCollector
import io.github.bakker.lyrion.core.diagnostics.BugReport
import io.github.bakker.lyrion.core.diagnostics.Redactor
import io.github.bakker.lyrion.core.discovery.DiscoveredServer
import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.model.ServerStatus
import io.github.bakker.lyrion.core.rpc.LmsClient
import io.github.bakker.lyrion.core.rpc.LmsException
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Screen { Setup, Players, BugReport }

data class UiState(
    val screen: Screen = Screen.Setup,
    val discovering: Boolean = false,
    val discovered: List<DiscoveredServer> = emptyList(),
    val connecting: Boolean = false,
    val server: ServerConfig? = null,
    val status: ServerStatus? = null,
    val error: String? = null,
    /** Text of a crash from the previous run, offered for reporting. */
    val pendingCrash: String? = null,
    /** Crash text attached to the bug report being written, if the user chose to report it. */
    val reportCrash: String? = null,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as LyrionApp
    private val _state = MutableStateFlow(UiState(pendingCrash = app.crashStore.pending()))
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        val saved = app.settings.server
        if (saved != null) connect(saved) else discover()
    }

    fun discover() {
        _state.update { it.copy(discovering = true, error = null) }
        viewModelScope.launch {
            val servers = runCatching { AndroidDiscovery(app).discover() }
                .onFailure { AppLog.w(TAG, "Discovery failed", it) }
                .getOrDefault(emptyList())
            AppLog.i(TAG, "Discovery found ${servers.size} server(s)")
            _state.update { it.copy(discovering = false, discovered = servers) }
        }
    }

    fun connect(config: ServerConfig) {
        _state.update { it.copy(connecting = true, error = null) }
        viewModelScope.launch {
            try {
                val status = LmsClient(config).serverStatus()
                AppLog.i(TAG, "Connected: LMS ${status.version}, ${status.players.size} player(s)")
                app.settings.server = config
                _state.update {
                    it.copy(connecting = false, server = config, status = status, screen = Screen.Players)
                }
            } catch (e: LmsException) {
                AppLog.w(TAG, "Server refused request", e)
                _state.update { it.copy(connecting = false, error = e.message, screen = Screen.Setup) }
            } catch (e: IOException) {
                AppLog.w(TAG, "Could not reach server", e)
                _state.update {
                    it.copy(
                        connecting = false,
                        error = "Could not reach ${config.host}:${config.port}. Outside your home network, connect your VPN (for example Tailscale) first.",
                        screen = Screen.Setup,
                    )
                }
            } catch (e: IllegalArgumentException) {
                AppLog.w(TAG, "Invalid server address", e)
                _state.update {
                    it.copy(connecting = false, error = "That address is not valid.", screen = Screen.Setup)
                }
            }
        }
    }

    fun refresh() {
        state.value.server?.let { connect(it) }
    }

    fun changeServer() {
        _state.update { it.copy(screen = Screen.Setup, status = null) }
        if (state.value.discovered.isEmpty()) discover()
    }

    fun openBugReport(includeCrash: Boolean = false) {
        _state.update {
            it.copy(screen = Screen.BugReport, reportCrash = if (includeCrash) it.pendingCrash else null)
        }
    }

    fun dismissCrash() {
        app.crashStore.clear()
        _state.update { it.copy(pendingCrash = null) }
    }

    fun closeBugReport() {
        _state.update { it.copy(screen = if (it.status != null) Screen.Players else Screen.Setup) }
    }

    /** Builds the report the user reviews. Secrets (host, user, password) are redacted. */
    fun buildReport(title: String, description: String, includeLog: Boolean): Pair<BugReport, Redactor> {
        val s = state.value
        val report = BugReport(
            title = title,
            description = description,
            environment = EnvironmentCollector.collect(app, s.status),
            log = if (includeLog) AppLog.buffer.snapshot() else emptyList(),
            crash = s.reportCrash,
        )
        val secrets = listOfNotNull(s.server?.host, s.server?.username, s.server?.password, s.server?.name)
        return report to Redactor(secrets)
    }

    fun issueUrl(report: BugReport, redactor: Redactor): String =
        report.gitHubIssueUrl(BuildConfig.ISSUE_REPO, redactor).first

    /** Called once the user has sent (or shared) a report that included the pending crash. */
    fun reportSent() {
        if (state.value.reportCrash != null) dismissCrash()
        _state.update { it.copy(reportCrash = null) }
    }

    private companion object {
        const val TAG = "Main"
    }
}
