/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.library

import io.github.bakker.lyrion.core.rpc.LibraryItem
import io.github.bakker.lyrion.core.rpc.LibraryKind
import io.github.bakker.lyrion.core.rpc.TrackLinks
import java.io.File
import java.io.IOException
import java.security.MessageDigest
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
 * Library lists kept on the phone, so a list shows at once and the fresh one from the server
 * replaces it when it arrives. One file per list, under [dir]. Everything is dropped when the
 * server's library was rescanned since the lists were stored ([checkScan]).
 */
class LibraryCache(private val dir: File) {
    init {
        dir.mkdirs()
    }

    /** The stored list for [key], or null. */
    fun get(key: String): List<LibraryItem>? = synchronized(this) {
        val file = fileFor(key)
        if (!file.isFile) return null
        try {
            decode(file.readText())
        } catch (e: Exception) {
            file.delete()
            null
        }
    }

    /** Stores [items] for [key]. Returns true when they differ from what was stored. */
    fun put(key: String, items: List<LibraryItem>): Boolean = synchronized(this) {
        val text = encode(items)
        val file = fileFor(key)
        if (file.isFile && runCatching { file.readText() }.getOrNull() == text) return false
        try {
            val tmp = File(dir, file.name + ".tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        } catch (_: IOException) {
            // A list that can't be stored is fetched again next time.
        }
        true
    }

    fun remove(key: String) = synchronized(this) { fileFor(key).delete() }

    /**
     * Clears every list when [lastScan] (from serverstatus) differs from the one they were stored
     * under: a rescan can add, remove and renumber albums and tracks. Returns true when it cleared.
     */
    fun checkScan(lastScan: Long?): Boolean = synchronized(this) {
        if (lastScan == null) return false
        val marker = File(dir, SCAN_FILE)
        val stored = runCatching { marker.readText().trim().toLong() }.getOrNull()
        if (stored == lastScan) return false
        dir.listFiles()?.forEach { it.delete() }
        dir.mkdirs()
        marker.writeText(lastScan.toString())
        stored != null
    }

    fun clear() = synchronized(this) {
        dir.listFiles()?.forEach { it.delete() }
    }

    private fun fileFor(key: String): File {
        val digest = MessageDigest.getInstance("SHA-1").digest(key.toByteArray())
        return File(dir, digest.joinToString("") { "%02x".format(it) } + ".json")
    }

    companion object {
        private const val SCAN_FILE = "lastscan"

        fun encode(items: List<LibraryItem>): String = buildJsonArray {
            items.forEach { i ->
                add(
                    buildJsonObject {
                        put("k", i.kind.name)
                        put("id", i.id)
                        put("t", i.title)
                        i.subtitle?.let { put("s", it) }
                        i.artworkId?.let { put("a", it) }
                        i.duration?.let { put("d", it) }
                        i.trackNumber?.let { put("n", it) }
                        i.composerId?.let { put("c", it) }
                        i.service?.let { put("sv", it) }
                        i.discCount?.let { put("dc", it) }
                        i.groupCount?.let { put("gc", it) }
                        if (!i.contiguousGroups) put("cg", false)
                        if (i.ofWork) put("w", true)
                        i.album?.let { put("al", it) }
                        i.techInfo?.let { put("ti", it) }
                        i.credits?.let { put("cr", it) }
                        i.disc?.let { put("di", it) }
                        i.rating?.let { put("r", it) }
                        i.extId?.let { put("x", it) }
                        i.url?.let { put("u", it) }
                        if (i.remote) put("rm", true)
                        i.links?.let { l ->
                            l.artistId?.let { put("ai", it) }
                            l.artist?.let { put("an", it) }
                            l.albumId?.let { put("li", it) }
                            l.album?.let { put("ln", it) }
                        }
                    },
                )
            }
        }.toString()

        fun decode(text: String): List<LibraryItem> =
            (Json.parseToJsonElement(text) as JsonArray).map { e ->
                val o = e as JsonObject
                LibraryItem(
                    kind = LibraryKind.valueOf(o.str("k")!!),
                    id = o.str("id")!!,
                    title = o.str("t")!!,
                    subtitle = o.str("s"),
                    artworkId = o.str("a"),
                    duration = o.str("d")?.toDoubleOrNull(),
                    trackNumber = o.str("n")?.toIntOrNull(),
                    composerId = o.str("c"),
                    service = o.str("sv"),
                    discCount = o.str("dc")?.toIntOrNull(),
                    groupCount = o.str("gc")?.toIntOrNull(),
                    contiguousGroups = o.str("cg") != "false",
                    ofWork = o.str("w") == "true",
                    album = o.str("al"),
                    techInfo = o.str("ti"),
                    credits = o.str("cr"),
                    disc = o.str("di")?.toIntOrNull(),
                    rating = o.str("r")?.toIntOrNull(),
                    extId = o.str("x"),
                    url = o.str("u"),
                    remote = o.str("rm") == "true",
                    links = TrackLinks(o.str("ai"), o.str("an"), o.str("li"), o.str("ln")).takeIf { it.artistId != null || it.albumId != null },
                )
            }

        private fun JsonObject.str(key: String): String? =
            (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    }
}
