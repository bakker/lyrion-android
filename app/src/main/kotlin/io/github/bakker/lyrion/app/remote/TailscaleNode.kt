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
import android.net.NetworkCapabilities
import android.os.SystemClock
import io.github.bakker.lyrion.app.AppLog
import io.github.bakker.lyrion.core.remote.Routing
import io.github.bakker.lyrion.core.remote.TailnetName
import io.github.bakker.lyrion.core.remote.TailscaleStatus
import io.github.bakker.lyrion.tailscale.tsbridge.InterfaceSource
import io.github.bakker.lyrion.tailscale.tsbridge.Logger
import io.github.bakker.lyrion.tailscale.tsbridge.Tsbridge
import java.io.File
import java.io.IOException
import java.net.Inet6Address
import java.net.NetworkInterface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The built-in Tailscale cannot carry the connection; the message is meant for the user. */
class RemoteAccessException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * The app's own Tailscale node (Go tsnet, see tailscale/tsbridge.go).
 *
 * It runs in this process with a userspace network stack and never uses Android's VpnService, so
 * it does not take the VPN slot and runs next to the official Tailscale app or any other VPN.
 * Only connections the app sends through [forward] use it. The Go library is loaded the first
 * time the node starts, so with remote access off it costs nothing.
 */
class TailscaleNode(private val context: Context, private val playerName: () -> String) {
    private val dir = File(context.filesDir, "tailscale")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _status = MutableStateFlow(TailscaleStatus.OFF)
    val status: StateFlow<TailscaleStatus> = _status.asStateFlow()

    @Volatile private var initialized = false
    private var running = false
    private var poller: Job? = null
    @Volatile private var startedAt = 0L

    /** The machine name this phone gets in the tailnet: the player name as a hostname, e.g. "lyramp-galaxy-s23". */
    val hostname: String get() = TailnetName.of(playerName())

    /** The name the running node was last given, so a rename is only sent when it differs. */
    @Volatile private var appliedHostname: String? = null

    val isStarted: Boolean get() = synchronized(this) { running }

    /** Starts the node if it is not running. Returns at once (the Go side starts on a worker); [status] follows. */
    fun start(controlUrl: String?) {
        synchronized(this) {
            if (running) return
            running = true
            startedAt = SystemClock.elapsedRealtime()
            _status.value = TailscaleStatus(TailscaleStatus.State.Starting)
            poller?.cancel()
            poller = scope.launch {
                try {
                    synchronized(this@TailscaleNode) {
                        if (!initialized) {
                            Tsbridge.setInterfaceSource(AndroidInterfaces(context))
                            initialized = true
                        }
                    }
                    val name = hostname
                    AppLog.i(TAG, "Starting built-in Tailscale as $name")
                    Tsbridge.start(dir.path, name, controlUrl.orEmpty(), NodeLogger)
                    appliedHostname = name
                } catch (e: Exception) {
                    AppLog.e(TAG, "Built-in Tailscale did not start", e)
                    synchronized(this@TailscaleNode) { running = false }
                    _status.value = TailscaleStatus(TailscaleStatus.State.Stopped, error = e.message)
                    return@launch
                }
                if (!isActive) {
                    Tsbridge.stop() // stopped while starting
                    return@launch
                }
                while (isActive) {
                    refresh()
                    // Quick while logging in, slow once connected (peers rarely change).
                    delay(if (_status.value.state == TailscaleStatus.State.Running) 30_000 else 1_000)
                }
            }
        }
    }

    fun stop() {
        synchronized(this) {
            if (!running) return
            AppLog.i(TAG, "Stopping built-in Tailscale")
            poller?.cancel()
            poller = null
            if (initialized) Tsbridge.stop()
            running = false
            _status.value = TailscaleStatus.OFF
        }
    }

    /** Signs this phone's node out of the tailnet and forgets it. */
    suspend fun logOut() {
        withContext(Dispatchers.IO) {
            synchronized(this@TailscaleNode) {
            poller?.cancel()
            poller = null
            if (initialized) {
                runCatching { Tsbridge.logout(dir.path) }.onFailure { AppLog.w(TAG, "Log out: ${it.message}") }
            } else {
                dir.deleteRecursively()
            }
                running = false
                _status.value = TailscaleStatus.OFF
            }
        }
        AppLog.i(TAG, "Logged out of built-in Tailscale")
    }

    /** Asks for a new login link, e.g. after the node's key expired. */
    suspend fun requestLogin() {
        withContext(Dispatchers.IO) {
            runCatching { Tsbridge.login() }.onFailure { AppLog.w(TAG, "Login request failed: ${it.message}") }
            refresh()
        }
    }

    /** Renames the running node after the player was renamed; a stopped node picks the name up when it starts. */
    fun updateHostname() {
        val name = hostname
        if (!isStarted || !initialized || appliedHostname == null || appliedHostname == name) return
        scope.launch {
            runCatching { Tsbridge.setHostname(name) }
                .onSuccess {
                    appliedHostname = name
                    AppLog.i(TAG, "Built-in Tailscale renamed to $name")
                }
                .onFailure { AppLog.w(TAG, "Rename in tailnet failed: ${it.message}") }
        }
    }

    /** Tells the node the phone's network changed; Android gives apps no netlink events. */
    fun networkChanged(defaultInterface: String?) {
        if (isStarted && initialized) Tsbridge.networkChanged(defaultInterface.orEmpty())
    }

    /**
     * Waits for the node to be connected, then returns the 127.0.0.1 port that leads to
     * [host]:[port] in the tailnet. Throws [IOException] with a message for the user when it
     * cannot get there (not logged in, not approved, no network).
     */
    suspend fun forward(host: String, port: Int, timeoutMillis: Long = 30_000): Int = withContext(Dispatchers.IO) {
        if (!isStarted) throw RemoteAccessException("Built-in Tailscale is not running.")
        val deadline = SystemClock.elapsedRealtime() + timeoutMillis
        while (true) {
            val state = _status.value.state
            if (state == TailscaleStatus.State.Running) break
            // Just after starting, a node that is logged in can pass through these briefly.
            val settled = SystemClock.elapsedRealtime() - startedAt > SETTLE_MILLIS
            if (settled && state == TailscaleStatus.State.NeedsLogin) {
                throw RemoteAccessException("Log in to Tailscale first, under Remote access.")
            }
            if (settled && state == TailscaleStatus.State.NeedsMachineAuth) {
                throw RemoteAccessException("This phone is waiting for approval in the Tailscale admin console.")
            }
            if (!isStarted || SystemClock.elapsedRealtime() > deadline) {
                throw RemoteAccessException("Could not connect to Tailscale. Check your internet connection.")
            }
            delay(250)
        }
        try {
            Tsbridge.forward(Routing.hostPort(host, port)).toInt()
        } catch (e: Exception) {
            throw RemoteAccessException("Tailscale: ${e.message}", e)
        }
    }

    /** Reads the node's state now. */
    fun refresh() {
        if (!isStarted) return
        val next = runCatching { TailscaleStatus.parse(Tsbridge.status()) }
            .getOrElse { TailscaleStatus(TailscaleStatus.State.Starting, error = it.message) }
            // "Off" from Go while the start is still under way.
            .let { if (it.state == TailscaleStatus.State.Off) TailscaleStatus(TailscaleStatus.State.Starting) else it }
        val old = _status.value
        if (next.state != old.state) AppLog.i(TAG, "Tailscale: ${next.state}")
        _status.value = next
    }

    private object NodeLogger : Logger {
        override fun log(line: String) {
            // Login links are personal; keep them out of bug reports.
            AppLog.i(TAG, line.replace(Regex("https://\\S+/a/\\S+"), "<login link>"))
        }
    }

    /**
     * The phone's interfaces in the bridge's line format, from Java's NetworkInterface (Android
     * denies apps the netlink socket Go would use). VPN interfaces, such as the official
     * Tailscale app's, are left out so the node never tries to reach peers through them.
     */
    private class AndroidInterfaces(context: Context) : InterfaceSource {
        private val cm = context.getSystemService(ConnectivityManager::class.java)

        override fun interfaces(): String {
            val vpnNames = runCatching {
                @Suppress("DEPRECATION")
                cm.allNetworks.filter { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
                    .mapNotNull { cm.getLinkProperties(it)?.interfaceName }
                    .toSet()
            }.getOrDefault(emptySet())
            val lines = StringBuilder()
            val all = runCatching { NetworkInterface.getNetworkInterfaces()?.toList() }.getOrNull().orEmpty()
            for (ni in all) {
                val name = ni.name ?: continue
                if (name in vpnNames || name.startsWith("tun")) continue
                val flags = buildList {
                    if (runCatching { ni.isUp }.getOrDefault(false)) add("up")
                    if (runCatching { ni.isLoopback }.getOrDefault(false)) add("loopback")
                    if (runCatching { ni.supportsMulticast() }.getOrDefault(false)) add("multicast")
                    if (runCatching { ni.isPointToPoint }.getOrDefault(false)) add("p2p")
                    add("-") // never empty
                }.joinToString(",")
                val addrs = ni.interfaceAddresses.mapNotNull { ia ->
                    val a = ia.address ?: return@mapNotNull null
                    val text = a.hostAddress?.substringBefore('%') ?: return@mapNotNull null
                    if (a is Inet6Address || '.' in text) "$text/${ia.networkPrefixLength}" else null
                }
                val mtu = runCatching { ni.mtu }.getOrDefault(1500)
                lines.append(name).append(' ').append(ni.index).append(' ').append(mtu).append(' ').append(flags)
                addrs.forEach { lines.append(' ').append(it) }
                lines.append('\n')
            }
            return lines.toString()
        }
    }

    private companion object {
        const val TAG = "Tailscale"
        const val SETTLE_MILLIS = 5_000L
    }
}
