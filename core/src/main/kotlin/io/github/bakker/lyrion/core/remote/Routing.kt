/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.remote

import java.net.URI

/** Address helpers for sending the app's server connections through the built-in Tailscale. */
object Routing {
    /** The address the app's local forwarders listen on. */
    const val LOOPBACK = "127.0.0.1"

    /** "host:port", with IPv6 addresses in brackets. */
    fun hostPort(host: String, port: Int): String =
        if (':' in host && !host.startsWith("[")) "[$host]:$port" else "$host:$port"

    /**
     * For a stream URL LMS gave the local player: the server port it needs when the URL points at
     * the server (any of [serverHosts], compared without case and brackets), else null, for
     * streams the phone fetches from the internet directly.
     */
    fun serverPortOf(uri: String, serverHosts: Set<String>): Int? {
        val parsed = runCatching { URI(uri) }.getOrNull() ?: return null
        if (parsed.scheme?.lowercase() != "http") return null
        val host = parsed.host?.removeSurrounding("[", "]")?.lowercase() ?: return null
        val known = serverHosts.map { it.removeSurrounding("[", "]").lowercase() }
        if (host !in known) return null
        return if (parsed.port > 0) parsed.port else 80
    }

    /** [uri] with its host and port replaced, keeping path, query and fragment as they were. */
    fun withAuthority(uri: String, host: String, port: Int): String {
        val parsed = URI(uri)
        val rest = uri.substringAfter("://").let { afterScheme ->
            val slash = afterScheme.indexOfAny(charArrayOf('/', '?', '#'))
            if (slash < 0) "" else afterScheme.substring(slash)
        }
        return "${parsed.scheme}://${hostPort(host, port)}$rest"
    }
}
