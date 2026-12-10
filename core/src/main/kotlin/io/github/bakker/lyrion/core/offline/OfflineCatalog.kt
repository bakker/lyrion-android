/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.offline

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** What was taken offline: a whole playlist, an album, or one track. */
enum class OfflineKind { Playlist, Album, Track }

/** One track kept on the phone, with what is needed to show and play it without the server. */
data class OfflineTrack(
    val id: String,
    val title: String,
    val artist: String? = null,
    val album: String? = null,
    val albumId: String? = null,
    val duration: Double? = null,
    val trackNumber: Int? = null,
    val disc: Int? = null,
    val coverId: String? = null,
    /** LMS's content type of the original file, such as "flc". */
    val type: String? = null,
    val bitrateKbps: Int? = null,
    /** File name in the downloads folder; null while not downloaded yet. */
    val file: String? = null,
    val bytes: Long = 0,
    /** The bitrate limit it was downloaded with, 0 for no limit. */
    val limitKbps: Int = 0,
    /** ReplayGain from the file's tags, in dB: the track's, and its album's. */
    val replayGain: Double? = null,
    val albumReplayGain: Double? = null,
    /** False for tracks taken offline before ReplayGain was kept: fetched again when online. */
    val gainKnown: Boolean = false,
) {
    val isDownloaded: Boolean get() = file != null
}

/** A playlist, album or track taken offline, and its tracks in order. */
data class OfflineCollection(
    val kind: OfflineKind,
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val artworkId: String? = null,
    val trackIds: List<String>,
    val addedAt: Long = 0,
) {
    val key: String get() = key(kind, id)

    companion object {
        fun key(kind: OfflineKind, id: String) = "${kind.name.lowercase()}:$id"
    }
}

/**
 * Everything taken offline. A track can belong to several collections (a playlist and its album);
 * it stays on the phone until the last of them is removed.
 */
data class OfflineCatalog(
    val collections: List<OfflineCollection> = emptyList(),
    val tracks: Map<String, OfflineTrack> = emptyMap(),
) {
    fun collection(kind: OfflineKind, id: String): OfflineCollection? =
        collections.firstOrNull { it.kind == kind && it.id == id }

    fun contains(kind: OfflineKind, id: String): Boolean = collection(kind, id) != null

    /** Tracks still to download, in the order they were asked for. */
    val pending: List<OfflineTrack>
        get() = collections.flatMap { it.trackIds }.distinct().mapNotNull { tracks[it] }.filter { !it.isDownloaded }

    val downloadedBytes: Long get() = tracks.values.sumOf { it.bytes }
    val downloadedCount: Int get() = tracks.values.count { it.isDownloaded }

    /** The playable tracks of [collection], in its order. */
    fun playable(collection: OfflineCollection): List<OfflineTrack> =
        collection.trackIds.mapNotNull { tracks[it] }.filter { it.isDownloaded }

    /** True when [trackId] is on the phone, ready to play. */
    fun isDownloaded(trackId: String): Boolean = tracks[trackId]?.isDownloaded == true

    /**
     * Adds or replaces [collection] with [newTracks] (their metadata; downloaded files are kept).
     * Tracks that only the old version of the collection used are dropped; see [orphans].
     */
    fun put(collection: OfflineCollection, newTracks: List<OfflineTrack>): OfflineCatalog {
        val others = collections.filter { it.key != collection.key }
        val old = collections.firstOrNull { it.key == collection.key }
        val merged = tracks.toMutableMap()
        newTracks.forEach { t ->
            val have = merged[t.id]
            // Keep the file of a track that is already on the phone, with fresh metadata.
            merged[t.id] = if (have?.isDownloaded == true) t.copy(file = have.file, bytes = have.bytes, limitKbps = have.limitKbps) else t
        }
        val next = OfflineCatalog(others + collection.copy(addedAt = old?.addedAt ?: collection.addedAt), merged)
        return next.withoutOrphans()
    }

    /** Removes one collection; its tracks go when nothing else uses them. */
    fun remove(kind: OfflineKind, id: String): OfflineCatalog =
        OfflineCatalog(collections.filter { !(it.kind == kind && it.id == id) }, tracks).withoutOrphans()

    /** Marks [trackId] as downloaded to [file]. Ignored when the track was removed meanwhile. */
    fun downloaded(trackId: String, file: String, bytes: Long, limitKbps: Int): OfflineCatalog {
        val t = tracks[trackId] ?: return this
        return copy(tracks = tracks + (trackId to t.copy(file = file, bytes = bytes, limitKbps = limitKbps)))
    }

    /** Tracks whose ReplayGain was never fetched (taken offline by an older version). */
    val withoutGain: List<OfflineTrack> get() = tracks.values.filter { !it.gainKnown }

    /** Takes the ReplayGain of [fresh] tracks (same ids, from LMS) into the catalog. */
    fun withGains(fresh: List<OfflineTrack>): OfflineCatalog {
        val updated = tracks.toMutableMap()
        fresh.filter { it.gainKnown }.forEach { f ->
            val t = updated[f.id] ?: return@forEach
            updated[f.id] = t.copy(replayGain = f.replayGain, albumReplayGain = f.albumReplayGain, gainKnown = true)
        }
        return copy(tracks = updated)
    }

    /** Files of downloaded tracks that are not in [other]: what to delete after going from this to [other]. */
    fun filesNotIn(other: OfflineCatalog): List<String> {
        val keep = other.tracks.values.mapNotNull { it.file }.toSet()
        return tracks.values.mapNotNull { it.file }.filter { it !in keep }
    }

    /** Cover ids that any track or collection needs. */
    val coverIds: Set<String>
        get() = (tracks.values.mapNotNull { it.coverId } + collections.mapNotNull { it.artworkId }).toSet()

    private fun withoutOrphans(): OfflineCatalog {
        val used = collections.flatMap { it.trackIds }.toSet()
        return copy(tracks = tracks.filterKeys { it in used })
    }

    fun toJson(): String = buildJsonObject {
        put("version", 1)
        put(
            "collections",
            buildJsonArray {
                collections.forEach { c ->
                    add(
                        buildJsonObject {
                            put("kind", c.kind.name)
                            put("id", c.id)
                            put("title", c.title)
                            c.subtitle?.let { put("subtitle", it) }
                            c.artworkId?.let { put("artworkId", it) }
                            put("addedAt", c.addedAt)
                            put("tracks", buildJsonArray { c.trackIds.forEach { add(JsonPrimitive(it)) } })
                        },
                    )
                }
            },
        )
        put(
            "tracks",
            buildJsonArray {
                tracks.values.forEach { t ->
                    add(
                        buildJsonObject {
                            put("id", t.id)
                            put("title", t.title)
                            t.artist?.let { put("artist", it) }
                            t.album?.let { put("album", it) }
                            t.albumId?.let { put("albumId", it) }
                            t.duration?.let { put("duration", it) }
                            t.trackNumber?.let { put("trackNumber", it) }
                            t.disc?.let { put("disc", it) }
                            t.coverId?.let { put("coverId", it) }
                            t.type?.let { put("type", it) }
                            t.bitrateKbps?.let { put("bitrate", it) }
                            t.file?.let { put("file", it) }
                            put("bytes", t.bytes)
                            put("limit", t.limitKbps)
                            t.replayGain?.let { put("gain", it) }
                            t.albumReplayGain?.let { put("albumGain", it) }
                            put("gainKnown", t.gainKnown)
                        },
                    )
                }
            },
        )
    }.toString()

    companion object {
        /** Reads what [toJson] wrote; anything unreadable gives an empty catalog rather than a crash. */
        fun fromJson(text: String): OfflineCatalog {
            val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return OfflineCatalog()
            val collections = root.array("collections").mapNotNull { c ->
                OfflineCollection(
                    kind = OfflineKind.entries.firstOrNull { it.name == c.str("kind") } ?: return@mapNotNull null,
                    id = c.str("id") ?: return@mapNotNull null,
                    title = c.str("title").orEmpty(),
                    subtitle = c.str("subtitle"),
                    artworkId = c.str("artworkId"),
                    trackIds = (c["tracks"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
                    addedAt = c.str("addedAt")?.toLongOrNull() ?: 0,
                )
            }
            val tracks = root.array("tracks").mapNotNull { t ->
                OfflineTrack(
                    id = t.str("id") ?: return@mapNotNull null,
                    title = t.str("title").orEmpty(),
                    artist = t.str("artist"),
                    album = t.str("album"),
                    albumId = t.str("albumId"),
                    duration = t.str("duration")?.toDoubleOrNull(),
                    trackNumber = t.str("trackNumber")?.toIntOrNull(),
                    disc = t.str("disc")?.toIntOrNull(),
                    coverId = t.str("coverId"),
                    type = t.str("type"),
                    bitrateKbps = t.str("bitrate")?.toIntOrNull(),
                    file = t.str("file"),
                    bytes = t.str("bytes")?.toLongOrNull() ?: 0,
                    limitKbps = t.str("limit")?.toIntOrNull() ?: 0,
                    replayGain = t.str("gain")?.toDoubleOrNull(),
                    albumReplayGain = t.str("albumGain")?.toDoubleOrNull(),
                    gainKnown = t.str("gainKnown") == "true",
                )
            }.associateBy { it.id }
            return OfflineCatalog(collections, tracks)
        }

        private fun JsonObject.array(key: String): List<JsonObject> =
            (this[key] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

        private fun JsonObject.str(key: String): String? =
            (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    }
}
