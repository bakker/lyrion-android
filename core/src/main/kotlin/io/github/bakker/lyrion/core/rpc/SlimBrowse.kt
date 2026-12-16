/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.rpc

import io.github.bakker.lyrion.core.model.ServerConfig
import java.net.URI
import java.net.URLEncoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * LMS's "SlimBrowse" menus: the lists every plugin answers with (Radio, Favorites, Apps such as
 * Spotty or TuneIn, Podcasts...). lms-material browses all of these with one generic page
 * (js/browse-resp.js parseBrowseResp, js/browse-functions.js browseBuildCommand); this is the same.
 *
 * A list answer has an item_loop and optional "base" actions; an item's own actions win over the
 * base ones, and a base action takes the item's parameters from the field named by its itemsParams.
 */
data class SbAction(
    val cmd: List<String>,
    val params: Map<String, String> = emptyMap(),
    /** Name of the item field (usually "params" or "commonParams") whose entries are added as parameters. */
    val itemsParams: String? = null,
    /** What to show after a "do" command: parent, grandparent, refresh, refreshOrigin, nowPlaying, home. */
    val nextWindow: String? = null,
)

/** What tapping an item does, and which actions its menu offers. */
enum class SbVerb(val action: String) {
    Go("go"),
    Play("play"),
    PlayNext("add-hold"),
    Add("add"),
    More("more"),
}

data class SbItem(
    val title: String,
    val subtitle: String? = null,
    /** Icon or artwork as LMS gives it: a cover id, a server path or an http URL; see [SlimBrowse.imageUrl]. */
    val icon: String? = null,
    /** LMS's type: audio, playlist, album, artist, link, text, search, entry, header, redirect... */
    val type: String? = null,
    val style: String? = null,
    /** "play" or "playControl": tapping plays instead of opening. */
    val goAction: String? = null,
    val hasItems: Boolean = false,
    val isAudio: Boolean = false,
    /** For a text entry: what to put in place of [SlimBrowse.TERM] in the go command. */
    val input: Boolean = false,
    /** The item's own actions; a null value means LMS switched that base action off for this item. */
    val actions: Map<String, SbAction?> = emptyMap(),
    /** Fields a base action's itemsParams can name: params, commonParams, presetParams... */
    val paramSets: Map<String, Map<String, String>> = emptyMap(),
    /** Item text that LMS laid out over several lines, shown as a block. */
    val textarea: String? = null,
    /** In the Favorites list: the favorite's own id, for removing it. */
    val favoriteId: String? = null,
    /** What to show after running this item's command (see [SbAction.nextWindow]). */
    val nextWindow: String? = null,
) {
    val isHeader: Boolean get() = type == "header" || type == "header-basic" || type == "header-strip"
    val isText: Boolean get() = type == "text" || textarea != null

    /** lms-material's test (hasPlayableId) for "this is music": a track, album, artist, playlist... */
    val isPlayable: Boolean
        get() = isAudio || type in PLAYABLE_TYPES || style == "itemplay" || goAction == "play" || goAction == "playControl" ||
            paramSets.values.any { set -> set.keys.any { it in PLAYABLE_IDS } }

    /** Its URL as LMS stores favorites, when it can be one. */
    val favoriteUrl: String? get() = paramSets["presetParams"]?.get("favorites_url")

    companion object {
        private val PLAYABLE_TYPES = setOf("audio", "playlist", "album", "artist", "genre", "year")
        private val PLAYABLE_IDS = setOf(
            "track_id", "album_id", "artist_id", "genre_id", "year", "playlist_id", "folder_id", "work_id",
        )
    }
}

data class SbPage(
    val items: List<SbItem>,
    val total: Int,
    val base: Map<String, SbAction> = emptyMap(),
    /** Text for the whole window, such as a plugin's info or an error. */
    val text: String? = null,
    /** LMS asked for icons as a grid (Apps and Radio do). */
    val grid: Boolean = false,
)

/** The extra pages of lms-material's Extras menu: plugin pages shown in the app. */
data class ExtraPage(val id: String, val title: String, val url: String, val icon: String?)

object SlimBrowse {
    /** lms-material's TERM_PLACEHOLDER: replaced by what the user typed into a search or entry item. */
    const val TERM = "__TAGGEDINPUT__"
    private const val TERM_UNTAGGED = "__INPUT__"

    /**
     * The command [verb] runs for [item] on a page with [base] actions, as words for [LmsClient.request]
     * ("k:v" parameters after the command), or null when the item has no such action.
     * [term] fills a search or entry item.
     */
    fun command(item: SbItem, verb: SbVerb, base: Map<String, SbAction>, term: String? = null): SbCommand? {
        val name = verb.action
        val own = item.actions
        val action: SbAction = when {
            own.containsKey(name) -> own[name] ?: return null
            verb == SbVerb.Go && own["do"] != null -> own["do"]!!
            base[name] != null -> base[name]!!
            verb == SbVerb.Go && base["do"] != null -> base["do"]!!
            else -> return null
        }
        val params = LinkedHashMap<String, String>()
        action.params.forEach { (k, v) -> if (v.isNotEmpty()) params[k] = v }
        item.paramSets["commonParams"]?.forEach { (k, v) -> if (v.isNotEmpty()) params.putIfAbsent(k, v) }
        action.itemsParams?.let { item.paramSets[it] }?.forEach { (k, v) ->
            if (v.isNotEmpty() && k != "touchToPlay" && k != "touchToPlaySingle") params.putIfAbsent(k, v)
        }
        val filled = params.mapValues { (_, v) ->
            if (term != null) v.replace(TERM, term).replace(TERM_UNTAGGED, term) else v
        }
        return SbCommand(action.cmd, filled.map { (k, v) -> "$k:$v" }, action.nextWindow ?: item.nextWindow)
    }

    /** Whether [verb] is offered for [item]: lms-material hides More when it is the same as Go. */
    fun offers(item: SbItem, verb: SbVerb, base: Map<String, SbAction>): Boolean {
        val c = command(item, verb, base) ?: return false
        if (verb == SbVerb.More) return c != command(item, SbVerb.Go, base)
        return true
    }

    /**
     * An icon as an image URL, as lms-material's resolveImageUrl: remote images go through LMS's
     * image proxy at [size]px, cover ids become covers, server images get the size suffix.
     */
    fun imageUrl(config: ServerConfig, icon: String?, size: Int = 300): String? {
        if (icon.isNullOrBlank()) return null
        val suffix = "_${size}x${size}_f"
        if (icon.startsWith("http://") || icon.startsWith("https://")) {
            val host = runCatching { URI(icon).host }.getOrNull().orEmpty()
            if (host.startsWith("192.168.") || host.startsWith("127.") || host.endsWith(".local")) return icon
            return config.baseUrl + "imageproxy/" + URLEncoder.encode(icon, "UTF-8").replace("+", "%20") + "/image$suffix"
        }
        var path = icon.removePrefix("/")
        val dot = path.lastIndexOf(".png").takeIf { it >= 0 } ?: path.lastIndexOf(".jpg")
        if (dot < 0 && path.matches(Regex("^[0-9a-fA-F]+$"))) {
            path = "music/$path/cover$suffix"
        } else if (dot > 0 && !(path.startsWith("plugins/") && path.contains("/html/images/"))) {
            path = path.substring(0, dot) + suffix + path.substring(dot)
        }
        return config.baseUrl + path
    }

    fun parse(r: JsonObject): SbPage {
        val base = ((r["base"] as? JsonObject)?.get("actions") as? JsonObject)?.let { parseActions(it) }
            .orEmpty().mapNotNull { (k, v) -> v?.let { k to it } }.toMap()
        val window = r["window"] as? JsonObject
        val loop = (r["item_loop"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val items = loop.mapNotNull { parseItem(it) }
        val skipped = loop.size - items.size
        val windowText = window?.str("textarea") ?: r.str("textarea") ?: (r["window"] as? JsonObject)?.str("textArea")
        val style = window?.str("windowStyle")
        return SbPage(
            items = items,
            total = ((r.str("count")?.toDoubleOrNull()?.toInt()) ?: items.size) - skipped,
            base = base,
            text = windowText?.takeIf { it.isNotBlank() },
            grid = style == "icon_list" || style == "home_menu",
        )
    }

    private fun parseItem(i: JsonObject): SbItem? {
        val raw = i.str("text") ?: i.str("name") ?: (i["text"] as? JsonObject)?.str("name") ?: return null
        if (raw.isBlank()) return null
        val lines = raw.split(Regex("\\r?\\n"))
        val type = i.str("type")
        val actions = (i["actions"] as? JsonObject)?.let { parseActions(it) }.orEmpty()
        val paramSets = buildMap {
            for (key in listOf("params", "commonParams", "presetParams")) {
                (i[key] as? JsonObject)?.let { put(key, it.flat()) }
            }
            // A base action may name any field (e.g. "params" for most, but plugins use their own).
            i.entries.filter { (k, v) -> v is JsonObject && k !in setOf("actions", "window") && !containsKey(k) }
                .forEach { (k, v) -> put(k, (v as JsonObject).flat()) }
        }
        val goParams = actions["go"]?.params.orEmpty()
        val isInput = type == "search" || type == "entry" || i["input"] is JsonObject || goParams.values.any { it == TERM || it == TERM_UNTAGGED }
        val textarea = (i["window"] as? JsonObject)?.str("textarea") ?: i.str("textarea")
        return SbItem(
            title = decode(if (type == "text") raw else lines[0]),
            subtitle = if (type == "text") null else lines.getOrNull(1)?.let(::decode),
            icon = i.str("image") ?: i.str("icon") ?: i.str("icon-id"),
            type = type ?: if (isInput) "search" else null,
            style = i.str("style"),
            goAction = i.str("goAction"),
            hasItems = i.str("hasitems")?.let { it != "0" } ?: false,
            isAudio = i.str("isaudio") == "1",
            input = isInput,
            actions = actions,
            paramSets = paramSets,
            textarea = textarea,
            favoriteId = paramSets["params"]?.get("item_id"),
            nextWindow = i.str("nextWindow"),
        )
    }

    private fun parseActions(o: JsonObject): Map<String, SbAction?> = o.entries.associate { (name, v) ->
        name to (v as? JsonObject)?.let { a ->
            SbAction(
                cmd = (a["cmd"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
                params = (a["params"] as? JsonObject)?.flat().orEmpty(),
                itemsParams = a.str("itemsParams"),
                nextWindow = a.str("nextWindow"),
            )
        }?.takeIf { it.cmd.isNotEmpty() }
    }

    /** "Main extras" of the Material Skin plugin: plugin pages lms-material lists under Extras. */
    fun parseExtras(r: JsonObject): List<ExtraPage> =
        (r["extras_loop"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { e ->
            ExtraPage(e.str("id") ?: return@mapNotNull null, e.str("title") ?: return@mapNotNull null, e.str("url") ?: return@mapNotNull null, e.str("icon"))
        }

    private fun decode(s: String): String = s
        .replace(Regex("&#(\\d+);")) { it.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: it.value }
        .replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")

    private fun JsonObject.flat(): Map<String, String> = entries.mapNotNull { (k, v) ->
        (v as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.let { k to it }
    }.toMap()

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
}

/** A command ready to send: the words, then "k:v" parameters. */
data class SbCommand(val cmd: List<String>, val params: List<String>, val nextWindow: String? = null) {
    /** The whole command, with [start] and [count] after the words when it is a list request. */
    fun words(start: Int? = null, count: Int? = null): List<Any> =
        cmd + listOfNotNull<Any>(start, count) + params
}

/** Where the top of lms-material's Browse leads: the first command of each list. */
enum class TopMenu(val title: String, val command: SbCommand) {
    Radio("Radio", SbCommand(listOf("radios"), listOf("menu:radio"))),
    Favorites("Favorites", SbCommand(listOf("favorites", "items"), listOf("menu:favorites"))),
    Apps("Apps", SbCommand(listOf("myapps", "items"), listOf("menu:1"))),
}

/** One page of a SlimBrowse list. LMS needs a player for most of them (apps act for that player). */
suspend fun LmsClient.slimBrowse(playerId: String?, command: SbCommand, start: Int = 0, count: Int = 200): SbPage =
    SlimBrowse.parse(request(playerId, *command.words(start, count).toTypedArray()))

/** Runs a play, add, insert or "do" command. */
suspend fun LmsClient.slimRun(playerId: String?, command: SbCommand): JsonObject =
    request(playerId, *command.words().toTypedArray())

/** The Material Skin plugin's Extras (needs lms-material installed on the server). */
suspend fun LmsClient.extras(): List<ExtraPage> = SlimBrowse.parseExtras(request(null, "material-skin", "extras"))

/** Removes favorite [favoriteId] (its id in the Favorites list, e.g. "3" or "2.1"). */
suspend fun LmsClient.deleteFavorite(favoriteId: String) {
    request(null, "favorites", "delete", "item_id:$favoriteId")
}

/** Adds [item] to Favorites, as lms-material's "Add to favorites"; false when it already is one. */
suspend fun LmsClient.addFavorite(item: SbItem): Boolean {
    val preset = item.paramSets["presetParams"].orEmpty()
    val url = preset["favorites_url"] ?: return false
    val exists = request(null, "favorites", "exists", url)["exists"]
    if ((exists as? JsonPrimitive)?.contentOrNull == "1") return false
    val params = mutableListOf<Any>("favorites", "add", "url:$url", "title:${preset["favorites_title"] ?: item.title}")
    preset["favorites_type"]?.let { params += "type:$it" }
    preset["icon"]?.let { params += "icon:$it" }
    if (item.type == "group") params += "hasitems:1"
    val standard = setOf("url", "title", "type", "icon", "favorites_url", "favorites_type", "favorites_title")
    preset.filterKeys { it !in standard }.forEach { (k, v) -> params += "$k:$v" }
    request(null, *params.toTypedArray())
    return true
}
