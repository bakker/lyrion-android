/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.rpc

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/** A "label: text" line of the Server section. */
data class InfoLine(val label: String, val text: String)

/** A kind of rescan LMS offers, and the command that starts it. */
data class ScanType(val name: String, val command: List<String>)

data class PluginInfo(val name: String, val title: String, val version: String?)

/** One player in the Players section. */
data class PlayerInfo(
    val id: String,
    val name: String,
    val model: String?,
    val modelName: String?,
    val firmware: String?,
    val ip: String?,
)

/**
 * What lms-material's Information page shows (js/information.js): the server's details, library
 * totals and scan state, plugins and their updates, and the players.
 */
data class ServerInformation(
    val serverName: String? = null,
    val server: List<InfoLine> = emptyList(),
    val library: List<InfoLine> = emptyList(),
    val scanning: Boolean = false,
    /** What the running scan is doing ("Discovering files (120/3000)"), or when the last one was. */
    val scanProgress: String? = null,
    val lastScan: Long? = null,
    val scanTypes: List<ScanType> = emptyList(),
    val plugins: List<PluginInfo> = emptyList(),
    val pluginUpdates: List<PluginUpdate> = emptyList(),
    /** LMS itself has a newer version. */
    val serverUpdate: Boolean = false,
    /** Plugin updates are downloading, or are installed and need a restart. */
    val pluginsDownloading: Boolean = false,
    val needsRestart: Boolean = false,
    val players: List<PlayerInfo> = emptyList(),
)

/** A plugin update as LMS's updateinfo.json lists it; [url] and [sha] are what installing needs. */
data class PluginUpdate(val name: String, val title: String, val version: String?, val url: String?, val sha: String?)

object ServerInformationParser {
    fun parseServer(r: JsonObject): List<InfoLine> {
        val text = r.str("info") ?: return emptyList()
        val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return emptyList()
        return (root["server"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { o ->
            InfoLine(o.str("label") ?: return@mapNotNull null, o.str("text").orEmpty())
        }
    }

    /** Library totals as lms-material lists them, from serverstatus. */
    fun parseLibrary(r: JsonObject): List<InfoLine> = buildList {
        fun add(label: String, key: String) = r.str(key)?.let { add(InfoLine(label, it.substringBefore('.'))) }
        add("Total genres", "info total genres")
        add("Total artists", "info total artists")
        add("Total releases", "info total albums")
        add("Total tracks", "info total songs")
        add("Total playlists", "info total playlists")
        add("Total works", "info total works")
        add("Total labels", "info total labels")
        r.str("info total duration")?.toDoubleOrNull()?.let { add(InfoLine("Total duration", formatDuration(it.toLong()))) }
        r.str("lastscanfailed")?.let { add(InfoLine("Last scan failure", it)) }
    }

    fun parsePlayers(r: JsonObject): List<PlayerInfo> =
        (r["players_loop"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { p ->
            PlayerInfo(
                id = p.str("playerid") ?: return@mapNotNull null,
                name = p.str("name") ?: p.str("playerid")!!,
                model = p.str("model"),
                modelName = p.str("modelname"),
                firmware = p.str("firmware"),
                ip = p.str("ip")?.substringBefore(':'),
            )
        }.sortedBy { it.name.lowercase() }

    /** lms-material's scan line: progress while scanning ("name (done/total)"). */
    fun scanProgress(r: JsonObject): String? {
        val name = r.str("progressname") ?: return null
        val done = r.str("progressdone")?.toIntOrNull()
        val total = r.str("progresstotal")?.toIntOrNull()
        return if (done != null && total != null) "$name ($done${if (total >= done) "/$total" else ""})" else name
    }

    fun isScanning(r: JsonObject): Boolean = r.str("lastscan") == null || r.str("scanning") == "1" || r.str("scan") == "1"

    fun parseScanTypes(r: JsonObject): List<ScanType> =
        (r["item_loop"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { i ->
            val cmd = (i["cmd"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            if (cmd.isEmpty()) null else ScanType(i.str("name") ?: cmd.joinToString(" "), cmd)
        }

    fun parsePlugins(r: JsonObject): List<PluginInfo> =
        (r["plugins_loop"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { p ->
            PluginInfo(p.str("name") ?: return@mapNotNull null, p.str("title") ?: p.str("name")!!, p.str("version"))
        }.sortedBy { it.title.lowercase() }

    /** LMS's /updateinfo.json: {"server": {...} or null, "plugins": [{name,title,version,url,sha}, ...]}. */
    fun parseUpdates(text: String): Pair<Boolean, List<PluginUpdate>> {
        val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return false to emptyList()
        val server = root["server"].let { it != null && it !is JsonNull && !(it is JsonPrimitive && !it.isString && it.contentOrNull in setOf("0", "false")) }
        val plugins = (root["plugins"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { p ->
            PluginUpdate(p.str("name") ?: return@mapNotNull null, p.str("title") ?: p.str("name")!!, p.str("version"), p.str("url"), p.str("sha"))
        }.sortedBy { it.title.lowercase() }
        return server to plugins
    }

    fun formatDuration(seconds: Long): String {
        val days = seconds / 86400
        val h = (seconds % 86400) / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        val time = "%d:%02d:%02d".format(h, m, s)
        return if (days > 0) "$days ${if (days == 1L) "day" else "days"} $time" else time
    }

    internal fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
}

/**
 * Everything on the Information page. The Material Skin plugin's parts (server details, scan
 * types, plugins) are left empty on servers without it.
 */
suspend fun LmsClient.serverInformation(): ServerInformation = coroutineScope {
    val p = ServerInformationParser
    suspend fun optional(vararg cmd: Any): JsonObject? = runCatching { request(null, *cmd) }.getOrNull()
    val info = async { optional("material-skin", "info") }
    val scanTypes = async { optional("material-skin", "scantypes") }
    val server = async { optional("material-skin", "server") }
    val plugins = async { optional("material-skin", "plugins") }
    val pluginStatus = async { optional("material-skin", "plugins-status") }
    val updates = async {
        runCatching { p.parseUpdates(getText("updateinfo.json?x=time${System.currentTimeMillis()}")) }.getOrNull()
    }
    val status = request(null, "serverstatus", 0, 999)
    val pluginState = pluginStatus.await()
    ServerInformation(
        serverName = server.await()?.let { with(p) { it.str("libraryname") } },
        server = info.await()?.let(p::parseServer).orEmpty(),
        library = p.parseLibrary(status),
        scanning = p.isScanning(status),
        scanProgress = p.scanProgress(status),
        lastScan = with(p) { status.str("lastscan") }?.toDoubleOrNull()?.toLong(),
        scanTypes = scanTypes.await()?.let(p::parseScanTypes).orEmpty(),
        plugins = plugins.await()?.let(p::parsePlugins).orEmpty(),
        serverUpdate = updates.await()?.first == true,
        pluginUpdates = updates.await()?.second.orEmpty(),
        pluginsDownloading = pluginState?.let { with(p) { it.str("downloading") } } == "1",
        needsRestart = pluginState?.let { with(p) { it.str("needs_restart") } } == "1",
        players = p.parsePlayers(status),
    )
}

/** Starts a rescan of the kind [scan] names. */
suspend fun LmsClient.rescan(scan: ScanType) {
    request(null, *scan.command.toTypedArray())
}

/** Installs plugin updates, as lms-material's "Update plugins" (Material Skin plugin). */
suspend fun LmsClient.updatePlugins(updates: List<PluginUpdate>) {
    val json = kotlinx.serialization.json.buildJsonArray {
        updates.forEach { u ->
            add(
                kotlinx.serialization.json.buildJsonObject {
                    put("name", JsonPrimitive(u.name))
                    put("url", JsonPrimitive(u.url))
                    put("sha", JsonPrimitive(u.sha))
                },
            )
        }
    }
    request(null, "material-skin", "plugins-update", "plugins:$json")
}

suspend fun LmsClient.restartServer() {
    runCatching { request(null, "restartserver") }
}
