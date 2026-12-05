/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.ui

import android.os.SystemClock
import io.github.bakker.lyrion.core.stream.NetworkProfile
import io.github.bakker.lyrion.core.comet.CometClient
import io.github.bakker.lyrion.core.comet.liveOrPoll
import io.github.bakker.lyrion.core.rpc.playerStatusUpdates
import io.github.bakker.lyrion.core.rpc.serverStatusUpdates
import kotlinx.coroutines.flow.flow
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.bakker.lyrion.app.AppLog
import io.github.bakker.lyrion.app.BuildConfig
import io.github.bakker.lyrion.app.LyrionApp
import io.github.bakker.lyrion.app.data.LocalNetworkPermission
import io.github.bakker.lyrion.app.playback.PlaybackTarget
import io.github.bakker.lyrion.app.data.AndroidDiscovery
import io.github.bakker.lyrion.app.data.EnvironmentCollector
import io.github.bakker.lyrion.core.diagnostics.BugReport
import io.github.bakker.lyrion.core.diagnostics.Redactor
import io.github.bakker.lyrion.core.discovery.DiscoveredServer
import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.remote.TailscaleStatus
import io.github.bakker.lyrion.app.remote.RemoteAccessException
import io.github.bakker.lyrion.app.remote.RemoteMode
import kotlinx.coroutines.flow.drop
import io.github.bakker.lyrion.core.model.PlayerStatus
import io.github.bakker.lyrion.core.model.ServerStatus
import io.github.bakker.lyrion.core.rpc.LmsClient
import io.github.bakker.lyrion.core.rpc.WebSettings
import io.github.bakker.lyrion.core.rpc.LmsException
import io.github.bakker.lyrion.core.rpc.PlayerControl
import io.github.bakker.lyrion.core.rpc.BrowseCategory
import io.github.bakker.lyrion.core.rpc.LibraryItem
import io.github.bakker.lyrion.core.rpc.PlayerSettings
import io.github.bakker.lyrion.core.rpc.SettingChoice
import io.github.bakker.lyrion.core.rpc.dontStopTheMusic
import io.github.bakker.lyrion.core.rpc.setDontStopTheMusic
import io.github.bakker.lyrion.core.rpc.setRepeat
import io.github.bakker.lyrion.core.rpc.setShuffle
import io.github.bakker.lyrion.core.model.RepeatMode
import io.github.bakker.lyrion.core.model.ShuffleMode
import io.github.bakker.lyrion.core.rpc.playerSettings
import io.github.bakker.lyrion.core.rpc.LibraryKind
import io.github.bakker.lyrion.core.rpc.QueueAction
import io.github.bakker.lyrion.core.rpc.QueuePage
import io.github.bakker.lyrion.core.rpc.SearchResults
import io.github.bakker.lyrion.core.rpc.albumTracks
import io.github.bakker.lyrion.core.rpc.albums
import io.github.bakker.lyrion.core.rpc.browse
import io.github.bakker.lyrion.core.rpc.workAlbums
import io.github.bakker.lyrion.core.rpc.queueItem
import io.github.bakker.lyrion.core.rpc.search
import io.github.bakker.lyrion.core.rpc.clearQueue
import io.github.bakker.lyrion.core.rpc.moveInQueue
import io.github.bakker.lyrion.core.rpc.next
import io.github.bakker.lyrion.core.rpc.playQueueIndex
import io.github.bakker.lyrion.core.rpc.queue
import io.github.bakker.lyrion.core.rpc.removeFromQueue
import io.github.bakker.lyrion.core.rpc.playPause
import io.github.bakker.lyrion.core.rpc.playerStatus
import io.github.bakker.lyrion.core.rpc.previous
import io.github.bakker.lyrion.core.rpc.seek
import io.github.bakker.lyrion.core.rpc.setMuted
import io.github.bakker.lyrion.core.rpc.setPower
import io.github.bakker.lyrion.core.rpc.setVolume
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Screen { Setup, Players, NowPlaying, Queue, Library, BugReport, Settings, PlayerSettings, WebSettings, RemoteAccess }

/** A page in the library browser; the browser keeps a stack of these for Back. */
sealed interface LibraryView {
    data object Home : LibraryView
    /** One entry of the "My Music" home, such as Random Releases. */
    data class Category(val category: BrowseCategory) : LibraryView
    data class Albums(val artistId: String?, val artistName: String?) : LibraryView
    data class WorkAlbums(val work: LibraryItem) : LibraryView
    data class Tracks(val album: LibraryItem) : LibraryView
    data class Search(val term: String) : LibraryView
}

data class UiState(
    val screen: Screen = Screen.Setup,
    val discovering: Boolean = false,
    val needsLocalNetwork: Boolean = false,
    val discovered: List<DiscoveredServer> = emptyList(),
    val connecting: Boolean = false,
    /** The server as saved: its real address, shown to the user. */
    val server: ServerConfig? = null,
    /**
     * The address connections use: [server] itself, or a 127.0.0.1 forwarder into the built-in
     * Tailscale. Everything that talks to the server (artwork, settings pages) uses this one.
     */
    val endpoint: ServerConfig? = null,
    /** True while the server is reached through the built-in Tailscale. */
    val viaTailscale: Boolean = false,
    val remoteMode: RemoteMode = RemoteMode.Off,
    /** The screen to go back to from Remote access. */
    val remoteReturnTo: Screen? = null,
    val status: ServerStatus? = null,
    val error: String? = null,
    /** Text of a crash from the previous run, offered for reporting. */
    val pendingCrash: String? = null,
    /** Crash text attached to the bug report being written, if the user chose to report it. */
    val reportCrash: String? = null,
    /** Player shown on the now playing screen. */
    val selectedPlayerId: String? = null,
    val playerStatus: PlayerStatus? = null,
    /** SystemClock.elapsedRealtime() when [playerStatus] arrived, to move the position on between updates. */
    val statusAt: Long = 0,
    /** Artwork URL for the current track, already resized by the server. */
    val artworkUrl: String? = null,
    val queue: QueuePage? = null,
    val libraryStack: List<LibraryView> = emptyList(),
    val libraryItems: List<LibraryItem>? = null,
    val searchResults: SearchResults? = null,
    /** Short confirmation such as "Added to queue", cleared on the next action. */
    val libraryMessage: String? = null,
    val pauseOnCall: Boolean = false,
    val resumeAfterCall: Boolean = true,
    val wallpaperColours: Boolean = false,
    val localPlayerEnabled: Boolean = false,
    val powerOffOnCarDisconnect: Boolean = true,
    /** Hidden developer options, and the poor network they simulate. */
    val developerOptions: Boolean = false,
    val simulatedNetwork: NetworkProfile = NetworkProfile.Off,
    val simulatedDrops: Boolean = false,
    /** Don't Stop The Music on the selected player: providers and the selected one ("0" = off). */
    val dstm: Pair<List<SettingChoice>, String>? = null,
    /** Settings of the selected player; null while loading. */
    val playerSettings: PlayerSettings? = null,
    /** Short result or error of the last settings change. */
    val settingsMessage: String? = null,
    /** LMS's own settings pages shown in the app, and the screen to return to. */
    val webSettings: WebSettingsPage? = null,
)

enum class RepeatState(val label: String) {
    Off("Repeat: off"),
    Track("Repeat: track"),
    Queue("Repeat: queue"),
    DontStopTheMusic("Don't Stop The Music"),
}

/**
 * One of LMS's own settings pages shown in the app: [url] through the Material Skin plugin, as
 * lms-material does, and [fallbackUrl] (Classic skin) for servers without that plugin.
 */
data class WebSettingsPage(
    val url: String,
    val fallbackUrl: String,
    val title: String,
    val returnTo: Screen,
    val isPlayer: Boolean,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as LyrionApp
    private val _state = MutableStateFlow(
        UiState(
            pendingCrash = app.crashStore.pending(),
            pauseOnCall = app.settings.pauseOnCall,
            resumeAfterCall = app.settings.resumeAfterCall,
            wallpaperColours = app.settings.wallpaperColours,
            localPlayerEnabled = app.settings.localPlayerEnabled,
            powerOffOnCarDisconnect = app.settings.powerOffOnCarDisconnect,
            developerOptions = app.settings.developerOptions,
            simulatedNetwork = app.settings.simulatedNetwork,
            simulatedDrops = app.settings.simulatedDrops,
            remoteMode = app.remote.mode,
        ),
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var client: LmsClient? = null
    private var comet: CometClient? = null
    private var pollJob: Job? = null
    private var serverJob: Job? = null
    private var visible = true

    /** The built-in Tailscale node, for the Remote access screen. */
    val tailscale: StateFlow<TailscaleStatus> = app.remote.node.status

    /** Remote access settings changed on that screen; reconnect when it closes. */
    private var remoteChanged = false

    init {
        val saved = app.settings.server
        if (saved != null) connect(saved) else discover()
        // Home Wi-Fi to mobile data and back: in Auto the route may change under a live connection.
        viewModelScope.launch { app.remote.generation.drop(1).collect { reroute() } }
    }

    fun discover() {
        if (LocalNetworkPermission.isMissing(app)) {
            AppLog.i(TAG, "Local network permission not granted; not searching")
            _state.update { it.copy(discovering = false, needsLocalNetwork = true) }
            return
        }
        _state.update { it.copy(discovering = true, needsLocalNetwork = false, error = null) }
        viewModelScope.launch {
            val servers = runCatching { AndroidDiscovery(app).discover() }
                .onFailure { AppLog.w(TAG, "Discovery failed", it) }
                .getOrDefault(emptyList())
            AppLog.i(TAG, "Discovery found ${servers.size} server(s)")
            _state.update { it.copy(discovering = false, discovered = servers) }
        }
    }

    fun localNetworkPermissionResult(granted: Boolean) {
        AppLog.i(TAG, "Local network permission ${if (granted) "granted" else "denied"}")
        _state.update { it.copy(needsLocalNetwork = !granted) }
        if (granted && state.value.screen == Screen.Setup) discover()
    }

    fun connect(config: ServerConfig) {
        _state.update { it.copy(connecting = true, error = null) }
        viewModelScope.launch {
            try {
                // An explicit connect decides the route afresh (e.g. after coming home).
                app.remote.invalidate(notify = false)
                val endpoint = app.remote.endpoint(config)
                val lms = LmsClient(endpoint)
                val status = lms.serverStatus()
                client = lms
                comet = CometClient(endpoint)
                AppLog.i(TAG, "Connected: LMS ${status.version}, ${status.players.size} player(s)")
                app.settings.server = config
                // Notification controls follow the last opened player until another one is opened.
                val last = app.settings.lastPlayerId
                app.playback.target.value =
                    if (last != null && status.players.any { p -> p.id == last }) PlaybackTarget(endpoint, last) else null
                _state.update {
                    it.copy(
                        connecting = false,
                        server = config,
                        endpoint = endpoint,
                        viaTailscale = app.remote.isViaTailscale(config),
                        status = status,
                        screen = Screen.Players,
                    )
                }
                startServerUpdates()
            } catch (e: LmsException) {
                AppLog.w(TAG, "Server refused request", e)
                _state.update { it.copy(connecting = false, error = e.message, screen = Screen.Setup) }
            } catch (e: RemoteAccessException) {
                AppLog.w(TAG, "Built-in Tailscale cannot reach the server", e)
                _state.update {
                    it.copy(connecting = false, server = config, error = e.message, screen = Screen.Setup)
                }
            } catch (e: IOException) {
                AppLog.w(TAG, "Could not reach server", e)
                val hint = when {
                    app.remote.isViaTailscale(config) ->
                        "Tailscale is connected, but the server did not answer. Check its Tailscale address under Remote access."
                    app.remote.mode == RemoteMode.Off ->
                        "Away from home, turn on Remote access (built-in Tailscale) or connect your own VPN."
                    else -> "Check the address, and that the server is running."
                }
                _state.update {
                    it.copy(
                        connecting = false,
                        server = config,
                        error = "Could not reach ${config.host}:${config.port}. $hint",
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
        stopPolling()
        app.playback.target.value = null
        serverJob?.cancel()
        serverJob = null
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
        _state.update {
            it.copy(
                screen = when {
                    it.selectedPlayerId != null && pollJob != null -> Screen.NowPlaying
                    it.status != null -> Screen.Players
                    else -> Screen.Setup
                },
            )
        }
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
        val secrets = listOfNotNull(
            s.server?.host, s.server?.username, s.server?.password, s.server?.name,
            app.settings.tailscaleServerHost, app.settings.tailscaleControlUrl,
        )
        return report to Redactor(secrets)
    }

    fun issueUrl(report: BugReport, redactor: Redactor): String =
        report.gitHubIssueUrl(BuildConfig.ISSUE_REPO, redactor).first

    /** Called once the user has sent or shared a report; the form closes, as after any send. */
    fun reportSent() {
        if (state.value.reportCrash != null) dismissCrash()
        _state.update { it.copy(reportCrash = null) }
        closeBugReport()
    }

    // --- Now playing ---------------------------------------------------------------------

    fun openPlayer(playerId: String) {
        _state.update {
            it.copy(screen = Screen.NowPlaying, selectedPlayerId = playerId, playerStatus = null, artworkUrl = null, queue = null, dstm = null)
        }
        startPolling(playerId)
        viewModelScope.launch { loadDstm(playerId) }
        app.settings.lastPlayerId = playerId
        state.value.endpoint?.let { app.playback.target.value = PlaybackTarget(it, playerId) }
    }

    // --- Remote access (built-in Tailscale) -----------------------------------------------------

    fun openRemoteAccess() {
        app.remote.keepRunning = true
        app.remote.startIfEnabled()
        remoteChanged = false
        _state.update { it.copy(screen = Screen.RemoteAccess, remoteReturnTo = it.screen, remoteMode = app.remote.mode) }
    }

    fun closeRemoteAccess() {
        app.remote.keepRunning = false
        _state.update { it.copy(screen = it.remoteReturnTo ?: Screen.Setup, remoteReturnTo = null) }
        val saved = state.value.server ?: app.settings.server
        // New settings, or a login just finished while not connected: try the server again.
        val retry = remoteChanged || (state.value.status == null && tailscale.value.state == TailscaleStatus.State.Running)
        if (retry && saved != null) {
            if (state.value.status != null) reconnectQuietly() else connect(saved)
        }
    }

    fun setRemoteMode(mode: RemoteMode) {
        app.remote.mode = mode
        remoteChanged = true
        _state.update { it.copy(remoteMode = mode) }
    }

    fun setTailscaleServerHost(host: String) {
        app.settings.tailscaleServerHost = host.trim().ifEmpty { null }
        app.remote.invalidate(notify = false)
        remoteChanged = true
    }

    fun tailscaleServerHost(): String = app.settings.tailscaleServerHost.orEmpty()

    fun tailscaleControlUrl(): String = app.settings.tailscaleControlUrl.orEmpty()

    /** A different control server means a different account: the current login is dropped. */
    fun setTailscaleControlUrl(url: String) {
        val value = url.trim().ifEmpty { null }
        if (value == app.settings.tailscaleControlUrl) return
        viewModelScope.launch {
            app.remote.node.logOut()
            app.settings.tailscaleControlUrl = value
            app.remote.invalidate(notify = false)
            remoteChanged = true
            app.remote.startIfEnabled()
        }
    }

    fun tailscaleHostname(): String = app.remote.node.hostname

    fun requestTailscaleLogin() {
        viewModelScope.launch { app.remote.node.requestLogin() }
    }

    fun logOutTailscale() {
        viewModelScope.launch {
            app.remote.node.logOut()
            app.remote.invalidate()
            remoteChanged = true
            app.remote.startIfEnabled() // straight back to "Log in", as the setting is still on
        }
    }

    /** Keeps the current screen, and only swaps the connections if the route changed. */
    private fun reconnectQuietly() {
        app.remote.invalidate()
    }

    /** The route may have changed (network change, new settings): move the live connections over. */
    private suspend fun reroute() {
        val saved = state.value.server ?: return
        if (state.value.status == null || state.value.connecting) return
        val endpoint = try {
            app.remote.endpoint(saved)
        } catch (e: IOException) {
            AppLog.w(TAG, "Cannot reach the server after a network change: ${e.message}")
            _state.update { it.copy(error = e.message) }
            return
        }
        if (endpoint == state.value.endpoint) return
        AppLog.i(TAG, if (app.remote.isViaTailscale(saved)) "Now through built-in Tailscale" else "Now directly")
        client = LmsClient(endpoint)
        comet = CometClient(endpoint)
        _state.update { it.copy(endpoint = endpoint, viaTailscale = app.remote.isViaTailscale(saved), error = null) }
        if (visible) startServerUpdates()
        val id = state.value.selectedPlayerId
        if (id != null && visible && state.value.screen in setOf(Screen.NowPlaying, Screen.Queue)) startPolling(id)
    }

    // --- Settings ------------------------------------------------------------------------------

    fun openSettings() {
        _state.update { it.copy(screen = Screen.Settings) }
    }

    fun closeSettings() {
        _state.update { it.copy(screen = if (it.status != null) Screen.Players else Screen.Setup) }
    }

    /** Call after the Phone permission is granted (or when switching off). */
    fun setPauseOnCall(enabled: Boolean) {
        app.settings.pauseOnCall = enabled
        AppLog.i(TAG, "Pause during calls ${if (enabled) "on" else "off"}")
        _state.update { it.copy(pauseOnCall = enabled) }
    }

    /** The activity starts or stops the service; this only records the choice. */
    fun setLocalPlayerEnabled(enabled: Boolean) {
        app.settings.localPlayerEnabled = enabled
        AppLog.i(TAG, "Local player ${if (enabled) "on" else "off"}")
        _state.update { it.copy(localPlayerEnabled = enabled) }
    }

    private var versionTaps = 0

    /** Seven taps on the version unlock the developer options. Returns true when they just appeared. */
    fun versionTapped(): Boolean {
        if (_state.value.developerOptions) return false
        if (++versionTaps < 7) return false
        versionTaps = 0
        setDeveloperOptions(true)
        return true
    }

    fun setDeveloperOptions(enabled: Boolean) {
        app.settings.developerOptions = enabled
        app.applyNetworkSimulation()
        AppLog.i(TAG, "Developer options ${if (enabled) "on" else "off"}")
        _state.update { it.copy(developerOptions = enabled) }
    }

    fun setSimulatedNetwork(profile: NetworkProfile) {
        app.settings.simulatedNetwork = profile
        app.applyNetworkSimulation()
        AppLog.i(TAG, "Simulated network: $profile")
        _state.update { it.copy(simulatedNetwork = profile) }
    }

    fun setSimulatedDrops(enabled: Boolean) {
        app.settings.simulatedDrops = enabled
        app.applyNetworkSimulation()
        AppLog.i(TAG, "Simulated drops ${if (enabled) "on" else "off"}")
        _state.update { it.copy(simulatedDrops = enabled) }
    }

    /** Cuts every connection of the phone's player for 20 seconds. */
    fun dropConnectionNow() {
        AppLog.i(TAG, "Simulated drop for 20 s")
        app.networkSimulator.dropNow(outageSeconds = 20)
    }

    fun setPowerOffOnCarDisconnect(enabled: Boolean) {
        app.settings.powerOffOnCarDisconnect = enabled
        _state.update { it.copy(powerOffOnCarDisconnect = enabled) }
    }

    fun setResumeAfterCall(enabled: Boolean) {
        app.settings.resumeAfterCall = enabled
        _state.update { it.copy(resumeAfterCall = enabled) }
    }

    fun setWallpaperColours(enabled: Boolean) {
        app.settings.wallpaperColours = enabled
        _state.update { it.copy(wallpaperColours = enabled) }
    }

    fun closePlayer() {
        stopPolling()
        _state.update { it.copy(screen = Screen.Players) }
        refresh()
    }

    /** Follows the selected player with live (Comet) updates, polling once a second while they are down. */
    private fun startPolling(playerId: String) {
        stopPolling()
        if (!visible) return
        val cometClient = comet
        pollJob = viewModelScope.launch {
            liveOrPoll(
                live = { cometClient?.playerStatusUpdates(playerId) ?: flow<PlayerStatus> { throw IOException("Not connected") } },
                poll = { fetchStatusOrNull(playerId) },
                onLiveDown = { e -> AppLog.w(TAG, "Live updates unavailable, polling: ${e?.message ?: "stream ended"}") },
                onLiveUp = { AppLog.i(TAG, "Live player updates on") },
            ).collect { applyStatus(it) }
        }
    }

    /** Keeps the player list (power, playing) current while connected and visible. */
    private fun startServerUpdates() {
        serverJob?.cancel()
        serverJob = null
        val cometClient = comet ?: return
        val lms = client ?: return
        if (!visible) return
        serverJob = viewModelScope.launch {
            liveOrPoll(
                live = { cometClient.serverStatusUpdates() },
                poll = { runCatching { lms.serverStatus() }.getOrNull() },
                pollMillis = 5_000,
                onLiveDown = { e -> AppLog.w(TAG, "Live server updates unavailable: ${e?.message ?: "stream ended"}") },
            ).collect { status -> _state.update { it.copy(status = status) } }
        }
    }

    /** Live connections run only while the app is on screen; the playback service covers the rest. */
    fun onVisibilityChanged(isVisible: Boolean) {
        if (visible == isVisible) return
        visible = isVisible
        if (!isVisible) {
            serverJob?.cancel()
            serverJob = null
            pollJob?.cancel()
            pollJob = null
            return
        }
        if (state.value.status != null) startServerUpdates()
        val id = state.value.selectedPlayerId
        if (id != null && state.value.screen in setOf(Screen.NowPlaying, Screen.Queue)) startPolling(id)
    }

    private fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    private suspend fun fetchStatus(playerId: String) {
        fetchStatusOrNull(playerId)?.let { applyStatus(it) }
    }

    private suspend fun fetchStatusOrNull(playerId: String): PlayerStatus? {
        val lms = client ?: return null
        return try {
            lms.playerStatus(playerId)
        } catch (e: IOException) {
            AppLog.w(TAG, "Status update failed", e)
            _state.update { it.copy(error = "Lost connection to the server. Retrying…") }
            null
        }
    }

    private suspend fun applyStatus(status: PlayerStatus) {
        val lms = client ?: return
        if (status.playerId != state.value.selectedPlayerId) return
        val old = state.value.playerStatus
        if (state.value.screen == Screen.Queue &&
            (old?.queueIndex != status.queueIndex || old?.queueLength != status.queueLength)
        ) {
            loadQueue()
        }
        _state.update {
            it.copy(
                playerStatus = status,
                statusAt = SystemClock.elapsedRealtime(),
                artworkUrl = PlayerControl.artworkUrl(lms.config, status),
                error = null,
            )
        }
    }

    // --- Shuffle and repeat, as lms-material cycles them ----------------------------------------

    /** No shuffle → shuffle by track → shuffle by release → no shuffle. */
    fun cycleShuffle() {
        val current = state.value.playerStatus?.shuffle ?: return
        val next = when (current) {
            ShuffleMode.Off -> ShuffleMode.Tracks
            ShuffleMode.Tracks -> ShuffleMode.Releases
            ShuffleMode.Releases -> ShuffleMode.Off
        }
        command { setShuffle(it, next) }
    }

    /** What the Repeat button shows; Don't Stop The Music counts as a repeat mode. */
    fun repeatState(s: UiState): RepeatState {
        val provider = s.dstm?.second
        return when {
            provider != null && provider != "0" && provider.isNotEmpty() -> RepeatState.DontStopTheMusic
            s.playerStatus?.repeat == RepeatMode.Queue -> RepeatState.Queue
            s.playerStatus?.repeat == RepeatMode.Track -> RepeatState.Track
            else -> RepeatState.Off
        }
    }

    /** No repeat → repeat queue → Don't Stop The Music (when the plugin is on) → no repeat. */
    fun cycleRepeat() {
        val s = state.value
        val id = s.selectedPlayerId ?: return
        val dstm = s.dstm
        when (repeatState(s)) {
            RepeatState.Off -> command { setRepeat(it, RepeatMode.Queue) }
            RepeatState.Queue, RepeatState.Track -> if (dstm != null) {
                val provider = app.settings.lastDstmProvider(id)?.takeIf { p -> dstm.first.any { it.key == p } }
                    ?: dstm.first.first { it.key != "0" }.key
                command {
                    setRepeat(it, RepeatMode.Off)
                    setDontStopTheMusic(it, provider)
                    loadDstm(it)
                }
            } else {
                command { setRepeat(it, RepeatMode.Off) }
            }
            RepeatState.DontStopTheMusic -> {
                dstm?.second?.let { app.settings.setLastDstmProvider(id, it) }
                command {
                    setDontStopTheMusic(it, "0")
                    loadDstm(it)
                }
            }
        }
    }

    private suspend fun loadDstm(playerId: String) {
        val lms = client ?: return
        val dstm = lms.dontStopTheMusic(playerId)
        if (state.value.selectedPlayerId == playerId) _state.update { it.copy(dstm = dstm) }
    }

    /** Runs a player command, then refreshes the status right away so the UI reacts quickly. */
    private fun command(block: suspend LmsClient.(String) -> Unit) {
        val lms = client ?: return
        val id = state.value.selectedPlayerId ?: return
        viewModelScope.launch {
            try {
                lms.block(id)
                fetchStatus(id)
            } catch (e: IOException) {
                AppLog.w(TAG, "Player command failed", e)
                _state.update { it.copy(error = "Command failed: ${e.message}") }
            }
        }
    }

    // --- Player and server settings -----------------------------------------------------------

    fun openPlayerSettings() {
        _state.update { it.copy(screen = Screen.PlayerSettings, playerSettings = null, settingsMessage = null) }
        viewModelScope.launch { loadPlayerSettings() }
    }

    fun closePlayerSettings() {
        _state.update { it.copy(screen = Screen.NowPlaying, playerSettings = null, settingsMessage = null) }
    }

    private suspend fun loadPlayerSettings() {
        val lms = client ?: return
        val id = state.value.selectedPlayerId ?: return
        try {
            val settings = lms.playerSettings(id)
            if (state.value.selectedPlayerId == id) _state.update { it.copy(playerSettings = settings) }
        } catch (e: IOException) {
            AppLog.w(TAG, "Loading player settings failed", e)
            _state.update { it.copy(settingsMessage = "Could not load the settings: ${e.message}") }
        }
    }

    /** Runs one settings change against the selected player, then reads the settings back. */
    fun changePlayerSetting(done: String? = null, change: suspend LmsClient.(playerId: String) -> Unit) {
        val lms = client ?: return
        val id = state.value.selectedPlayerId ?: return
        viewModelScope.launch {
            try {
                lms.change(id)
                _state.update { it.copy(settingsMessage = done) }
            } catch (e: IOException) {
                AppLog.w(TAG, "Changing a player setting failed", e)
                _state.update { it.copy(settingsMessage = "Could not change that: ${e.message}") }
            }
            loadPlayerSettings()
            fetchStatus(id)
        }
    }

    /** Opens LMS's own settings pages: the player's when [playerId] is set, else the server's. */
    fun openWebSettings(playerId: String?) {
        val cfg = state.value.endpoint ?: return
        val (url, fallback) = WebSettings.urls(cfg, playerId)
        val title = if (playerId != null) "Extra player settings" else "Server settings"
        _state.update {
            it.copy(
                webSettings = WebSettingsPage(url, fallback, title, it.screen, isPlayer = playerId != null),
                screen = Screen.WebSettings,
            )
        }
    }

    fun closeWebSettings() {
        _state.update { it.copy(screen = it.webSettings?.returnTo ?: Screen.Players, webSettings = null) }
        if (state.value.screen == Screen.PlayerSettings) viewModelScope.launch { loadPlayerSettings() }
    }

    // --- Queue -----------------------------------------------------------------------------

    fun openQueue() {
        _state.update { it.copy(screen = Screen.Queue) }
        viewModelScope.launch { loadQueue() }
    }

    fun closeQueue() {
        _state.update { it.copy(screen = Screen.NowPlaying) }
    }

    private suspend fun loadQueue() {
        val lms = client ?: return
        val id = state.value.selectedPlayerId ?: return
        try {
            val page = lms.queue(id)
            _state.update { it.copy(queue = page) }
        } catch (e: IOException) {
            AppLog.w(TAG, "Loading queue failed", e)
            _state.update { it.copy(error = "Could not load the queue.") }
        }
    }

    /** Runs a queue edit, then reloads both the queue and the player status. */
    private fun queueCommand(block: suspend LmsClient.(String) -> Unit) {
        val lms = client ?: return
        val id = state.value.selectedPlayerId ?: return
        viewModelScope.launch {
            try {
                lms.block(id)
            } catch (e: IOException) {
                AppLog.w(TAG, "Queue command failed", e)
                _state.update { it.copy(error = "Command failed: ${e.message}") }
            }
            loadQueue()
            fetchStatus(id)
        }
    }

    fun playFromQueue(index: Int) = queueCommand { playQueueIndex(it, index) }
    fun removeFromQueueAt(index: Int) = queueCommand { removeFromQueue(it, index) }
    fun moveQueueItem(from: Int, to: Int) = queueCommand { moveInQueue(it, from, to) }
    fun clearWholeQueue() = queueCommand { clearQueue(it) }

    // --- Library -------------------------------------------------------------------------

    fun openLibrary() {
        _state.update { it.copy(screen = Screen.Library, libraryStack = listOf(LibraryView.Home), libraryMessage = null) }
    }

    fun libraryOpen(view: LibraryView) {
        _state.update {
            it.copy(libraryStack = it.libraryStack + view, libraryItems = null, searchResults = null, libraryMessage = null)
        }
        loadLibrary(view)
    }

    fun libraryBack() {
        val stack = state.value.libraryStack.dropLast(1)
        if (stack.isEmpty()) {
            _state.update { it.copy(screen = Screen.NowPlaying, libraryStack = emptyList()) }
            return
        }
        _state.update { it.copy(libraryStack = stack, libraryItems = null, searchResults = null, libraryMessage = null) }
        loadLibrary(stack.last())
    }

    /** Loads the current library page again, e.g. for a new set of random releases. */
    fun libraryRefresh() {
        val view = state.value.libraryStack.lastOrNull() ?: return
        _state.update { it.copy(libraryItems = null, libraryMessage = null) }
        loadLibrary(view)
    }

    /** Opens an artist, album or work; plays a track. */
    fun libraryTap(item: LibraryItem) = when (item.kind) {
        LibraryKind.Artist -> libraryOpen(LibraryView.Albums(item.id, item.title))
        LibraryKind.Work -> libraryOpen(LibraryView.WorkAlbums(item))
        LibraryKind.Album -> libraryOpen(LibraryView.Tracks(item))
        LibraryKind.Track -> queueLibraryItem(item, QueueAction.Play)
    }

    fun queueLibraryItem(item: LibraryItem, action: QueueAction) {
        val lms = client ?: return
        val id = state.value.selectedPlayerId ?: return
        viewModelScope.launch {
            try {
                lms.queueItem(id, item, action)
                val msg = when (action) {
                    QueueAction.Play -> "Playing ${item.title}"
                    QueueAction.Add -> "Added ${item.title} to the queue"
                    QueueAction.PlayNext -> "${item.title} plays next"
                }
                _state.update { it.copy(libraryMessage = msg) }
                fetchStatus(id)
            } catch (e: IOException) {
                AppLog.w(TAG, "Queueing failed", e)
                _state.update { it.copy(libraryMessage = "Could not do that: ${e.message}") }
            }
        }
    }

    private fun loadLibrary(view: LibraryView) {
        val lms = client ?: return
        viewModelScope.launch {
            try {
                when (view) {
                    LibraryView.Home -> Unit
                    is LibraryView.Category -> _state.update { it.copy(libraryItems = lms.browse(view.category).items) }
                    is LibraryView.WorkAlbums -> _state.update { it.copy(libraryItems = lms.workAlbums(view.work).items) }
                    is LibraryView.Albums -> _state.update { it.copy(libraryItems = lms.albums(view.artistId).items) }
                    is LibraryView.Tracks -> _state.update { it.copy(libraryItems = lms.albumTracks(view.album.id).items) }
                    is LibraryView.Search -> _state.update { it.copy(searchResults = lms.search(view.term)) }
                }
            } catch (e: IOException) {
                AppLog.w(TAG, "Library request failed", e)
                _state.update { it.copy(libraryItems = emptyList(), libraryMessage = "Could not load: ${e.message}") }
            }
        }
    }

    fun coverUrl(item: LibraryItem, size: Int = 150): String? {
        val cfg = state.value.endpoint ?: return null
        val art = item.artworkId ?: return null
        return io.github.bakker.lyrion.core.rpc.Library.coverUrl(cfg, art, size)
    }

    fun togglePlay() {
        val mode = state.value.playerStatus?.mode ?: return
        command { playPause(it, mode) }
    }

    fun skipNext() = command { next(it) }
    fun skipPrevious() = command { previous(it) }
    fun seekTo(seconds: Double) = command { seek(it, seconds) }
    fun changeVolume(volume: Int) = command { setVolume(it, volume) }
    fun toggleMute() {
        val muted = state.value.playerStatus?.isMuted ?: return
        command { setMuted(it, !muted) }
    }
    fun togglePower() {
        val on = state.value.playerStatus?.isPoweredOn ?: return
        command { setPower(it, !on) }
    }

    /**
     * The power button in the player list, as in lms-material. Shows the new state at once; the
     * server's own update follows. A player synced with others leaves the group's playback, but the
     * others keep playing unless they are set to "Power off/on with group" (Synchronize Power).
     */
    fun togglePlayerPower(playerId: String) {
        val lms = client ?: return
        val player = state.value.status?.players?.firstOrNull { it.id == playerId } ?: return
        val on = !player.isPoweredOn
        _state.update { s ->
            s.copy(
                status = s.status?.copy(
                    players = s.status.players.map {
                        if (it.id == playerId) it.copy(isPoweredOn = on, isPlaying = it.isPlaying && on) else it
                    },
                ),
            )
        }
        viewModelScope.launch {
            try {
                lms.setPower(playerId, on)
                if (playerId == state.value.selectedPlayerId) fetchStatus(playerId)
            } catch (e: IOException) {
                AppLog.w(TAG, "Power command failed", e)
                _state.update { it.copy(error = "Could not switch ${player.name} ${if (on) "on" else "off"}: ${e.message}") }
            }
            // Synced players may follow (Synchronize Power): show their new state too.
            runCatching { lms.serverStatus() }.getOrNull()?.let { status -> _state.update { it.copy(status = status) } }
        }
    }

    /** Basic-auth header for artwork requests when the server is password-protected. */
    fun artworkAuthHeader(): String? {
        val cfg = state.value.server ?: return null
        val user = cfg.username
        return if (user.isNullOrEmpty()) null else okhttp3.Credentials.basic(user, cfg.password.orEmpty())
    }

    override fun onCleared() {
        stopPolling()
        serverJob?.cancel()
    }

    private companion object {
        const val TAG = "Main"
    }
}
