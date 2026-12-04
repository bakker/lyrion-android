/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.remote

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** A machine in the tailnet, as the built-in Tailscale node sees it. */
data class TailnetPeer(
    val name: String,
    val dnsName: String,
    val ips: List<String>,
    val os: String,
    val online: Boolean,
) {
    /** The IPv4 Tailscale address (100.x.y.z) when there is one: the easiest to read and type. */
    val address: String? get() = ips.firstOrNull { '.' in it } ?: ips.firstOrNull()

    /** The machine name as the admin console shows it. */
    val label: String get() = dnsName.substringBefore('.').ifEmpty { name }
}

/** State of the app's own Tailscale node, decoded from the bridge's JSON. */
data class TailscaleStatus(
    val state: State,
    val authUrl: String? = null,
    val tailnet: String? = null,
    val self: TailnetPeer? = null,
    val peers: List<TailnetPeer> = emptyList(),
    val error: String? = null,
) {
    enum class State {
        /** Not started: remote access is off, or not needed yet. */
        Off,
        Starting,
        /** Waiting for the user to log in; [authUrl] opens Tailscale's login page. */
        NeedsLogin,
        /** Logged in, but the tailnet admin has to approve this device. */
        NeedsMachineAuth,
        Running,
        Stopped,
    }

    /** Peers worth offering as the server: online ones first, then by name. */
    val serverCandidates: List<TailnetPeer>
        get() = peers.sortedWith(compareBy<TailnetPeer> { !it.online }.thenBy { it.label.lowercase() })

    companion object {
        val OFF = TailscaleStatus(State.Off)

        fun parse(json: String): TailscaleStatus {
            val o = Json.parseToJsonElement(json).jsonObject
            val state = when (o.string("state")) {
                "Running" -> State.Running
                "NeedsLogin" -> State.NeedsLogin
                "NeedsMachineAuth" -> State.NeedsMachineAuth
                "Stopped" -> State.Stopped
                "Off" -> State.Off
                else -> State.Starting // NoState, Starting
            }
            return TailscaleStatus(
                state = state,
                authUrl = o.string("authUrl")?.ifEmpty { null },
                tailnet = o.string("tailnet")?.ifEmpty { null },
                self = (o["self"] as? JsonObject)?.let(::peer),
                peers = (o["peers"]?.jsonArray ?: emptyList()).map { peer(it.jsonObject) },
                error = o.string("error")?.ifEmpty { null },
            )
        }

        private fun peer(o: JsonObject) = TailnetPeer(
            name = o.string("name").orEmpty(),
            dnsName = o.string("dnsName").orEmpty(),
            ips = o["ips"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList(),
            os = o.string("os").orEmpty(),
            online = o["online"]?.jsonPrimitive?.booleanOrNull ?: false,
        )

        private fun JsonObject.string(key: String): String? = (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
    }
}
