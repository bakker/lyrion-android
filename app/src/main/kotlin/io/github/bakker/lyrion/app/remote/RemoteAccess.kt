/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.remote

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import io.github.bakker.lyrion.app.AppLog
import io.github.bakker.lyrion.app.data.SettingsStore
import io.github.bakker.lyrion.app.localplayer.LocalPlaybackService
import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.remote.Routing
import io.github.bakker.lyrion.core.remote.TailscaleStatus
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** How the app reaches the server away from home. */
enum class RemoteMode(val key: String) {
    /** Use the network as it is (home network, or the user's own VPN). */
    Off("off"),

    /** Connect directly when the server answers; otherwise through the built-in Tailscale. */
    Auto("auto"),

    /** Always through the built-in Tailscale. */
    Always("always");

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: Off
    }
}

/**
 * Decides, per server, whether the app connects directly or through the built-in Tailscale, and
 * gives every part of the app the address to use. Through Tailscale that address is a
 * 127.0.0.1 forwarder, so JSON-RPC, CometD, artwork, the settings WebView, SlimProto and the
 * audio stream all go through it without knowing about Tailscale.
 *
 * Callers pass the server as saved (its real address) and get back the address to connect to.
 */
class RemoteAccess(private val context: Context, private val settings: SettingsStore) {
    val node = TailscaleNode(context) { LocalPlaybackService.currentName(context) }

    private val mutex = Mutex()

    /** The last decision; null means "decide again" (after a network change or a settings change). */
    @Volatile private var route: Route? = null

    /** Goes up by one each time the route may have changed, so long-lived connections can re-check. */
    private val _generation = MutableStateFlow(0)
    val generation: StateFlow<Int> = _generation.asStateFlow()

    private data class Route(val server: ServerConfig, val tailnetHost: String?) {
        val viaTailscale: Boolean get() = tailnetHost != null
    }

    init {
        watchNetwork()
    }

    var mode: RemoteMode
        get() = RemoteMode.of(settings.remoteMode)
        set(value) {
            settings.remoteMode = value.key
            AppLog.i(TAG, "Remote access: $value")
            if (value == RemoteMode.Off) node.stop() else node.start(settings.tailscaleControlUrl)
            invalidate()
        }

    /** Set while the Remote access screen is open, so the node stays up to show the account. */
    @Volatile var keepRunning = false

    /** The player was renamed in LMS: the node takes the new name in the tailnet too. */
    fun playerRenamed() = node.updateHostname()

    /** Starts the node when remote access is on, so the login state is known (and a login can start). */
    fun startIfEnabled() {
        if (mode != RemoteMode.Off) node.start(settings.tailscaleControlUrl)
    }

    /**
     * Forget the current route; the next request decides again. With [notify], long-lived
     * connections (notification, car, local player) are told to re-check too.
     */
    fun invalidate(notify: Boolean = true) {
        route = null
        if (notify) _generation.update { it + 1 }
    }

    /** True when [server] is currently reached through the built-in Tailscale. */
    fun isViaTailscale(server: ServerConfig): Boolean = route?.takeIf { it.server == server }?.viaTailscale == true

    /** The address to use for [server]'s web port (JSON-RPC, CometD, artwork, settings pages). */
    suspend fun endpoint(server: ServerConfig): ServerConfig {
        val r = decide(server)
        val host = r.tailnetHost ?: return server
        return server.copy(host = Routing.LOOPBACK, port = node.forward(host, server.port))
    }

    /** Blocking [endpoint], for callers on a worker thread that cannot suspend. */
    fun endpointBlocking(server: ServerConfig): ServerConfig = runBlocking { endpoint(server) }

    /** Host and port for another of the server's ports, such as SlimProto's 3483. */
    suspend fun address(server: ServerConfig, port: Int): Pair<String, Int> {
        val r = decide(server)
        val host = r.tailnetHost ?: return server.host to port
        return Routing.LOOPBACK to node.forward(host, port)
    }

    /**
     * A stream URL LMS sent the local player, sent through Tailscale when the server is reached
     * that way. LMS usually says "the server you are connected to", which the player then reads
     * as 127.0.0.1 and the server's web port.
     */
    suspend fun streamUri(server: ServerConfig, uri: String): String {
        val r = decide(server)
        val host = r.tailnetHost ?: return uri
        val port = Routing.serverPortOf(uri, setOf(Routing.LOOPBACK, "localhost", server.host, host)) ?: return uri
        return Routing.withAuthority(uri, Routing.LOOPBACK, node.forward(host, port))
    }

    private suspend fun decide(server: ServerConfig): Route = mutex.withLock { decideLocked(server) }

    private suspend fun decideLocked(server: ServerConfig): Route {
        route?.takeIf { it.server == server }?.let { return it }
        val tailnetHost = settings.tailscaleServerHost?.trim()?.ifEmpty { null } ?: server.host
        val r = when (mode) {
            RemoteMode.Off -> Route(server, null)
            RemoteMode.Always -> Route(server, tailnetHost)
            RemoteMode.Auto ->
                if (reachable(server.host, server.port)) Route(server, null) else Route(server, tailnetHost)
        }
        if (r.viaTailscale) {
            node.start(settings.tailscaleControlUrl)
            AppLog.i(TAG, "Reaching the server through the built-in Tailscale")
        } else if (mode == RemoteMode.Auto) {
            AppLog.i(TAG, "Server answers directly; built-in Tailscale not needed")
            // Save battery at home; not while the Remote access screen shows the account.
            if (!keepRunning && node.status.value.state == TailscaleStatus.State.Running) node.stop()
        }
        route = r
        return r
    }

    private suspend fun reachable(host: String, port: Int): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            Socket().use { it.connect(InetSocketAddress(host, port), PROBE_MILLIS) }
            true
        }.getOrDefault(false)
    }

    /**
     * On a network change (Wi-Fi to mobile data, a VPN going up or down), tell the node, and in
     * Auto decide the route again: at home the server answers directly, away it may not.
     */
    private fun watchNetwork() {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        var last: Network? = null
        var first = true
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = changed(network)
                override fun onLost(network: Network) = changed(null)
                override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) {
                    node.networkChanged(lp.interfaceName)
                }

                private fun changed(network: Network?) {
                    if (network == last) return
                    last = network
                    val name = network?.let { cm.getLinkProperties(it)?.interfaceName }
                    node.networkChanged(name)
                    if (first) {
                        first = false
                        return
                    }
                    if (mode == RemoteMode.Auto) {
                        AppLog.i(TAG, "Network changed; checking how to reach the server")
                        invalidate()
                    }
                }
            })
        }.onFailure { AppLog.w(TAG, "Cannot watch network changes: ${it.message}") }
    }

    private companion object {
        const val TAG = "Remote"
        const val PROBE_MILLIS = 1_500
    }
}
