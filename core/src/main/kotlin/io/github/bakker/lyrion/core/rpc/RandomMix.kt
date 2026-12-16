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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * LMS's Random Mix (the RandomPlay plugin, part of LMS), the way lms-material drives it from its
 * Random Mix dialog (js/randommix-dialog.js): a mix type, the genres to draw from, and under "All
 * options" the library, Continuous and the historic and upcoming track counts. Mixes can be saved
 * by name on the server through the Material Skin plugin ("material-skin rndmix").
 */
enum class MixType(val key: String, val title: String) {
    Tracks("track", "Tracks"),
    Releases("album", "Releases"),
    Artists("contributor", "Artists"),
    Years("year", "Years"),
    Works("work", "Works"),
    ;

    companion object {
        /** The mix types the server offers: Works needs LMS 9 (as lms-material). */
        fun offered(serverVersion: String?): List<MixType> {
            val major = serverVersion?.substringBefore('.')?.toIntOrNull() ?: 9
            return if (major >= 9) entries else entries - Works
        }

        /** The type for a key as LMS or a saved mix has it; older saved mixes have plural keys. */
        fun of(key: String?): MixType? {
            val k = key?.trim()?.lowercase()?.removeSuffix("s") ?: return null
            return entries.firstOrNull { it.key == k }
        }
    }
}

/** A library to draw a mix from. [id] is "" for None and "-1" for All tracks, as in lms-material. */
data class MixLibrary(val id: String, val name: String)

/** What the Random Mix dialog shows and sends. An empty [genres] set means none chosen. */
data class RandomMixSettings(
    val type: MixType = MixType.Tracks,
    val genres: Set<String> = emptySet(),
    val library: String = RandomMix.NO_LIBRARY,
    val continuous: Boolean = true,
    val oldTracks: Int = 10,
    val newTracks: Int = 10,
)

/**
 * Everything the dialog needs. [name] is set when editing a saved mix, null when it starts or
 * controls the player's own mix; [active] is the mix running on the player, if any.
 */
data class RandomMixSetup(
    val settings: RandomMixSettings,
    val genres: List<String>,
    val libraries: List<MixLibrary>,
    val active: MixType? = null,
    val name: String? = null,
)

/** A mix saved on the server under a name. */
data class SavedMix(val name: String, val type: MixType?)

object RandomMix {
    const val NO_LIBRARY = ""
    const val ALL_LIBRARY = "-1"

    /** The genres the plugin offers, in its order, and the ones ticked for this player. */
    fun parseGenres(r: JsonObject): Pair<List<String>, Set<String>> {
        val all = LinkedHashSet<String>()
        val chosen = LinkedHashSet<String>()
        r.loop("item_loop").forEach { item ->
            if (item["checkbox"] == null) return@forEach
            val on = ((item["actions"] as? JsonObject)?.get("on") as? JsonObject)?.get("cmd") as? JsonArray ?: return@forEach
            val name = (on.getOrNull(1) as? JsonPrimitive)?.contentOrNull ?: return@forEach
            if (all.add(name) && item.str("checkbox") == "1") chosen += name
        }
        return all.toList() to chosen
    }

    /**
     * The plugin's library list as lms-material shows it: None, All tracks, then the virtual
     * libraries by name. Empty when there are none (the dialog then hides the choice).
     */
    fun parseLibraries(r: JsonObject): List<MixLibrary> {
        val libs = r.loop("item_loop").mapNotNull { item ->
            val cmd = ((item["actions"] as? JsonObject)?.get("do") as? JsonObject)?.get("cmd") as? JsonArray
            val id = (cmd?.getOrNull(1) as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            if (id.length <= 2) return@mapNotNull null
            MixLibrary(id, item.str("text")?.removePrefix(SIMPLE_LIB_VIEWS) ?: id)
        }
        return withDefaults(libs)
    }

    /** The server's virtual libraries ("libraries" command), for editing a saved mix. */
    fun parseServerLibraries(r: JsonObject): List<MixLibrary> {
        val libs = r.loop("folder_loop").mapNotNull { l ->
            val id = l.str("id") ?: return@mapNotNull null
            MixLibrary(id, l.str("name")?.removePrefix(SIMPLE_LIB_VIEWS) ?: id)
        }
        return withDefaults(libs)
    }

    private fun withDefaults(libs: List<MixLibrary>): List<MixLibrary> =
        if (libs.isEmpty()) emptyList()
        else listOf(MixLibrary(NO_LIBRARY, "None"), MixLibrary(ALL_LIBRARY, "All tracks")) + libs.sortedBy { it.name.lowercase() }

    /** The mixes saved on the server, by name. */
    fun parseSaved(r: JsonObject): List<SavedMix> =
        r.loop("rndmix_loop").mapNotNull { m ->
            val name = m.str("name") ?: return@mapNotNull null
            SavedMix(name, MixType.of(m.str("mix")))
        }.sortedBy { it.name.lowercase() }

    /** A saved mix's settings; no genres stored means all of [allGenres], as lms-material reads it. */
    fun parseSavedSettings(r: JsonObject, allGenres: List<String>): RandomMixSettings {
        val genres = r.str("genres")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        fun count(key: String) = r.str(key)?.toIntOrNull()?.takeIf { it in 1..1000 } ?: 10
        val library = r.str("library").orEmpty()
        return RandomMixSettings(
            type = MixType.of(r.str("mix")) ?: MixType.Tracks,
            genres = if (genres.isEmpty() || genres.size == allGenres.size) allGenres.toSet() else genres.toSet(),
            library = if (library == "0") ALL_LIBRARY else library,
            continuous = r.str("continuous")?.toIntOrNull()?.let { it == 1 } ?: true,
            oldTracks = count("oldtracks"),
            newTracks = count("newtracks"),
        )
    }

    /** A name the server can use as a file name, cleaned as lms-material does. */
    fun cleanName(name: String): String {
        var n = name.trim()
        "?<>\\:*|/".forEach { n = n.replace(it, '_') }
        ";\"'\t\n".forEach { n = n.replace(it.toString(), "") }
        return n
    }

    /**
     * The commands that set up and start (or, with [start] false, only set up) a mix on a player,
     * in order, as lms-material sends them. The first three are server-wide preferences.
     */
    fun commands(settings: RandomMixSettings, allGenres: List<String>, start: Boolean): List<Command> = buildList {
        add(Command(false, listOf("pref", "plugin.randomplay:continuous", if (settings.continuous) 1 else 0)))
        add(Command(false, listOf("pref", "plugin.randomplay:newtracks", settings.newTracks)))
        add(Command(false, listOf("pref", "plugin.randomplay:oldtracks", settings.oldTracks)))
        add(Command(true, listOf("randomplaychooselibrary", settings.library)))
        val chosen = allGenres.filter { it in settings.genres }
        if (chosen.isNotEmpty() && chosen.size == allGenres.size) {
            add(Command(true, listOf("randomplaygenreselectall", 1)))
        } else {
            add(Command(true, listOf("randomplaygenreselectall", 0)))
            chosen.forEach { add(Command(true, listOf("randomplaychoosegenre", it, 1))) }
        }
        if (start) add(Command(true, listOf("randomplay", settings.type.key)))
    }

    /** The command that saves [settings] as [name]; all genres are saved as none, as lms-material. */
    fun saveCommand(name: String, settings: RandomMixSettings, allGenres: List<String>): List<Any> {
        val chosen = allGenres.filter { it in settings.genres }
        return listOf(
            "material-skin", "rndmix", "act:save", "name:$name", "mix:${settings.type.key}",
            "genres:" + if (chosen.size == allGenres.size) "" else chosen.joinToString(","),
            "continuous:" + (if (settings.continuous) 1 else 0),
            "oldtracks:${settings.oldTracks}", "newtracks:${settings.newTracks}", "library:${settings.library}",
        )
    }

    /** One command: for the player when [forPlayer], otherwise server-wide. */
    data class Command(val forPlayer: Boolean, val words: List<Any>)

    private const val SIMPLE_LIB_VIEWS = "SimpleLibraryViews "

    private fun JsonObject.loop(key: String): List<JsonObject> = (this[key] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
}

/** The player's own mix settings, with the mix running on it, for the dialog's Start and Stop. */
suspend fun LmsClient.randomMixSetup(playerId: String): RandomMixSetup = coroutineScope {
    val active = async { runCatching { request(playerId, "randomplayisactive") }.getOrNull() }
    val genres = async { RandomMix.parseGenres(request(playerId, "randomplaygenrelist", 0, 2500)) }
    val libraries = async { runCatching { RandomMix.parseLibraries(request(playerId, "randomplaylibrarylist", 0, 500)) }.getOrDefault(emptyList()) }
    suspend fun pref(name: String) =
        runCatching { (request(null, "pref", "plugin.randomplay:$name", "?")["_p2"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() }.getOrNull()
    val continuous = async { pref("continuous") }
    val newTracks = async { pref("newtracks") }
    val oldTracks = async { pref("oldtracks") }
    val (all, chosen) = genres.await()
    val running = active.await()?.let { (it["_randomplayisactive"] as? JsonPrimitive)?.contentOrNull }?.let(MixType::of)
    val libs = libraries.await()
    RandomMixSetup(
        settings = RandomMixSettings(
            type = running ?: MixType.Tracks,
            genres = chosen,
            // As lms-material: None, which leaves the player's own library in charge.
            library = RandomMix.NO_LIBRARY,
            continuous = continuous.await()?.let { it == 1 } ?: true,
            oldTracks = oldTracks.await() ?: 10,
            newTracks = newTracks.await() ?: 10,
        ),
        genres = all,
        libraries = libs,
        active = running,
    )
}

/** A saved mix, to edit; [name] null starts a new one. */
suspend fun LmsClient.savedMixSetup(name: String?): RandomMixSetup = coroutineScope {
    val genres = async {
        (request(null, "genres", 0, 2500)["genres_loop"] as? JsonArray).orEmpty().mapNotNull {
            ((it as? JsonObject)?.get("genre") as? JsonPrimitive)?.contentOrNull
        }
    }
    val libraries = async { runCatching { RandomMix.parseServerLibraries(request(null, "libraries", 0, 500)) }.getOrDefault(emptyList()) }
    val all = genres.await()
    val settings = if (name == null) RandomMixSettings(genres = all.toSet())
    else RandomMix.parseSavedSettings(request(null, "material-skin", "rndmix", "name:$name", "act:read"), all)
    val libs = libraries.await()
    RandomMixSetup(
        settings = if (libs.isEmpty()) settings.copy(library = RandomMix.NO_LIBRARY) else settings,
        genres = all,
        libraries = libs,
        name = name ?: "",
    )
}

/** Sets up the player's mix from [settings] and, with [start], starts it. */
suspend fun LmsClient.startRandomMix(playerId: String, settings: RandomMixSettings, allGenres: List<String>, start: Boolean = true) {
    RandomMix.commands(settings, allGenres, start).forEach { c ->
        request(if (c.forPlayer) playerId else null, *c.words.toTypedArray())
    }
}

suspend fun LmsClient.stopRandomMix(playerId: String) { request(playerId, "randomplay", "disable") }

suspend fun LmsClient.savedMixes(): List<SavedMix> = RandomMix.parseSaved(request(null, "material-skin", "rndmix", "act:list"))

/** Saves a mix under [name], removing it under [oldName] when renamed. */
suspend fun LmsClient.saveMix(name: String, settings: RandomMixSettings, allGenres: List<String>, oldName: String?) {
    request(null, *RandomMix.saveCommand(name, settings, allGenres).toTypedArray())
    if (!oldName.isNullOrEmpty() && oldName != name) deleteMix(oldName)
}

suspend fun LmsClient.deleteMix(name: String) { request(null, "material-skin", "rndmix", "act:delete", "name:$name") }

/** Plays a saved mix on a player: the plugin applies its settings and starts it in one go. */
suspend fun LmsClient.playSavedMix(playerId: String, name: String) {
    request(playerId, "material-skin-client", "rndmix", "name:$name", "act:play")
}
