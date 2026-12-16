/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.rpc

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * An entry pinned to Home, as lms-material's "Pin to home screen" (js/browse-functions.js
 * browsePin): a My Music entry, a Radio/Apps/Favorites folder, a radio station, an Extras page or
 * a saved Random Mix. Pins live on the phone, as lms-material keeps them in the browser.
 */
data class Pin(
    /** Unique per pinned thing; pinning it again is a no-op, as in lms-material. */
    val id: String,
    val title: String,
    val kind: Kind,
    /** The server's icon or image (SlimBrowse icon, Extras icon), when it has one. */
    val icon: String? = null,
    /** [Kind.Menu]: the list to open. */
    val command: SbCommand? = null,
    /** [Kind.Mode]: the My Music entry. */
    val mode: BrowseMode? = null,
    /** [Kind.Station]: the stream to play; [Kind.Extra]: the page. */
    val url: String? = null,
    /** [Kind.Category]: the BrowseCategory; [Kind.SavedMix]: the mix's name; [Kind.Extra]: its id. */
    val name: String? = null,
    /** [Kind.SavedMix]: the mix type's key, for its icon. */
    val mixType: String? = null,
) {
    enum class Kind { Category, Mode, Menu, Station, Extra, SavedMix, RandomMixes }
}

object Pins {
    /** The ids lms-material's My Music gives Random Releases and New Music, so their tiles show them pinned. */
    const val RANDOM_RELEASES_ID = "myMusicRandomAlbums"
    const val NEW_MUSIC_ID = "myMusicNewMusic"
    const val RANDOM_MIXES_ID = "randomMix"

    /** What Home starts with: Random Releases and New Music, which Bart had on Home before pinning existed. */
    val DEFAULTS = listOf(
        Pin(RANDOM_RELEASES_ID, "Random Releases", Pin.Kind.Category, name = BrowseCategory.RandomReleases.name),
        Pin(NEW_MUSIC_ID, "New Music", Pin.Kind.Category, name = BrowseCategory.NewMusic.name),
    )

    fun mode(mode: BrowseMode) = Pin(mode.id, mode.title, Pin.Kind.Mode, mode = mode)

    fun extra(page: ExtraPage) = Pin("extras:${page.id}", page.title, Pin.Kind.Extra, icon = page.icon, url = page.url, name = page.id)

    fun savedMix(mix: SavedMix) = Pin("rndmix.${mix.name}", mix.name, Pin.Kind.SavedMix, name = mix.name, mixType = mix.type?.key)

    fun randomMixes() = Pin(RANDOM_MIXES_ID, "Random Mix", Pin.Kind.RandomMixes)

    /**
     * A SlimBrowse item as lms-material lets it be pinned: a station that can play (by its
     * favorites URL), or a folder that opens a list. Null for anything else (searches, entries,
     * headers, commands).
     */
    fun browseItem(item: SbItem, base: Map<String, SbAction>): Pin? {
        if (item.isHeader || item.input || item.type == "search" || item.type == "entry" || item.isText) return null
        val url = item.favoriteUrl
        if (url != null && item.isPlayable && STREAMS.any { url.startsWith("$it:") }) {
            return Pin(url, item.title, Pin.Kind.Station, icon = item.icon, url = url)
        }
        if (item.goAction == "play" || item.goAction == "playControl") return null
        val go = SlimBrowse.command(item, SbVerb.Go, base, null) ?: return null
        if (go.nextWindow != null || item.actions["do"] != null) return null
        if (item.isAudio && !item.hasItems) return null
        return Pin("menu:" + (go.cmd + go.params).joinToString(" "), item.title, Pin.Kind.Menu, icon = item.icon, command = go)
    }

    /** Adds [pin] after the other pins (lms-material puts a new pin after the last one), unless already there. */
    fun add(pins: List<Pin>, pin: Pin): List<Pin> = if (pins.any { it.id == pin.id }) pins else pins + pin

    fun remove(pins: List<Pin>, id: String): List<Pin> = pins.filterNot { it.id == id }

    fun rename(pins: List<Pin>, id: String, title: String): List<Pin> = pins.map { if (it.id == id) it.copy(title = title) else it }

    /** lms-material's STREAM_SCHEMAS: only these favourites pin as stations. */
    private val STREAMS = listOf("http", "https", "wavin", "spdr")

    fun encode(pins: List<Pin>): String = buildJsonArray {
        pins.forEach { p ->
            add(
                buildJsonObject {
                    put("id", p.id)
                    put("title", p.title)
                    put("kind", p.kind.name)
                    p.icon?.let { put("icon", it) }
                    p.url?.let { put("url", it) }
                    p.name?.let { put("name", it) }
                    p.mixType?.let { put("mixType", it) }
                    p.command?.let { c ->
                        put("cmd", buildJsonArray { c.cmd.forEach { add(JsonPrimitive(it)) } })
                        put("params", buildJsonArray { c.params.forEach { add(JsonPrimitive(it)) } })
                    }
                    p.mode?.let { m ->
                        put(
                            "mode",
                            buildJsonObject {
                                put("id", m.id)
                                put("title", m.title)
                                put("weight", m.weight)
                                put("params", buildJsonObject { m.params.forEach { (k, v) -> put(k, v) } })
                            },
                        )
                    }
                },
            )
        }
    }.toString()

    fun decode(text: String): List<Pin> = runCatching {
        (Json.parseToJsonElement(text) as JsonArray).mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val kind = Pin.Kind.entries.firstOrNull { it.name == o.str("kind") } ?: return@mapNotNull null
            val command = (o["cmd"] as? JsonArray)?.let { cmd ->
                SbCommand(cmd.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }, (o["params"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull })
            }
            val mode = (o["mode"] as? JsonObject)?.let { m ->
                BrowseMode(
                    m.str("id") ?: return@let null,
                    m.str("title") ?: "",
                    m.str("weight")?.toDoubleOrNull() ?: 100.0,
                    (m["params"] as? JsonObject)?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { k to it } }?.toMap().orEmpty(),
                )
            }
            Pin(
                id = o.str("id") ?: return@mapNotNull null,
                title = o.str("title") ?: "",
                kind = kind,
                icon = o.str("icon"),
                command = command,
                mode = mode,
                url = o.str("url"),
                name = o.str("name"),
                mixType = o.str("mixType"),
            )
        }
    }.getOrDefault(emptyList())

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
}
