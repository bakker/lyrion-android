/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.ui

import androidx.media3.common.Player
import io.github.bakker.lyrion.app.offline.OfflineSnapshot
import io.github.bakker.lyrion.core.model.PlayMode
import io.github.bakker.lyrion.core.model.PlayerStatus
import io.github.bakker.lyrion.core.model.RepeatMode
import io.github.bakker.lyrion.core.model.ShuffleMode
import io.github.bakker.lyrion.core.model.Track
import io.github.bakker.lyrion.core.offline.OfflineCatalog
import io.github.bakker.lyrion.core.offline.OfflineCollection
import io.github.bakker.lyrion.core.offline.OfflineKind
import io.github.bakker.lyrion.core.offline.OfflineTrack
import io.github.bakker.lyrion.core.rpc.LibraryItem
import io.github.bakker.lyrion.core.rpc.LibraryKind
import io.github.bakker.lyrion.core.rpc.QueueItem
import io.github.bakker.lyrion.core.rpc.QueuePage

/** The player-list id of the offline player: downloaded music, played on the phone with no server. */
const val OFFLINE_PLAYER_ID = "offline"
const val OFFLINE_PLAYER_NAME = "Offline (this phone)"

/** How much of a playlist, album or track is on the phone. */
sealed interface DownloadState {
    data object None : DownloadState
    data class Downloading(val done: Int, val total: Int) : DownloadState
    data object Done : DownloadState
}

/**
 * The offline player as the app's screens know an LMS player: a status and a queue, so Now
 * Playing, the queue and the mini player work the same way for both.
 */
object OfflineUi {
    fun track(t: OfflineTrack): Track = Track(
        id = t.id,
        title = t.title,
        artist = t.artist,
        album = t.album,
        duration = t.duration,
        coverId = t.coverId,
        artworkUrl = null,
        isRemote = false,
        trackNumber = t.trackNumber?.toString(),
        disc = t.disc,
        albumId = t.albumId,
    )

    fun status(s: OfflineSnapshot): PlayerStatus {
        val current = s.current
        return PlayerStatus(
            playerId = OFFLINE_PLAYER_ID,
            // Short, so it fits the top bar; the drawer says "Offline (this phone)".
            playerName = "Offline",
            mode = when {
                current == null -> PlayMode.Stop
                s.playing -> PlayMode.Play
                else -> PlayMode.Pause
            },
            isPoweredOn = true,
            isConnected = true,
            position = s.position,
            duration = s.duration ?: current?.duration,
            // The phone's own volume keys set the volume.
            volume = 100,
            isMuted = false,
            queueIndex = s.index,
            queueLength = s.queue.size,
            currentTrack = current?.let(::track),
            volumeFixed = true,
            shuffle = if (s.shuffle) ShuffleMode.Tracks else ShuffleMode.Off,
            repeat = when (s.repeat) {
                Player.REPEAT_MODE_ALL -> RepeatMode.Queue
                Player.REPEAT_MODE_ONE -> RepeatMode.Track
                else -> RepeatMode.Off
            },
            playlistTimestamp = s.queue.map { it.id }.hashCode().toDouble(),
        )
    }

    fun queue(s: OfflineSnapshot): QueuePage = QueuePage(
        items = s.queue.mapIndexed { i, t -> QueueItem(i, track(t)) },
        total = s.queue.size,
        currentIndex = s.index,
        duration = s.queue.sumOf { it.duration ?: 0.0 }.takeIf { it > 0 },
    )

    /** Downloaded playlists, albums and tracks, newest first, as library items. */
    fun collections(c: OfflineCatalog): List<LibraryItem> =
        c.collections.sortedByDescending { it.addedAt }.map { item(c, it) }

    fun item(c: OfflineCatalog, collection: OfflineCollection): LibraryItem {
        val done = c.playable(collection).size
        val total = collection.trackIds.size
        val progress = if (done < total) "$done of $total downloaded" else null
        return LibraryItem(
            kind = kind(collection.kind),
            id = collection.id,
            title = collection.title,
            subtitle = listOfNotNull(
                collection.subtitle ?: if (collection.kind == OfflineKind.Playlist) "Playlist" else null,
                progress,
            ).joinToString(" · ").ifEmpty { null },
            artworkId = collection.artworkId,
        )
    }

    /** The downloaded tracks of [collection], in its order. */
    fun tracks(c: OfflineCatalog, collection: OfflineCollection): List<LibraryItem> =
        c.playable(collection).map { t ->
            LibraryItem(
                kind = LibraryKind.Track,
                id = t.id,
                title = t.title,
                subtitle = t.artist,
                artworkId = t.coverId,
                duration = t.duration,
                trackNumber = t.trackNumber.takeIf { collection.kind == OfflineKind.Album },
            )
        }

    fun kind(k: OfflineKind): LibraryKind = when (k) {
        OfflineKind.Playlist -> LibraryKind.Playlist
        OfflineKind.Album -> LibraryKind.Album
        OfflineKind.Track -> LibraryKind.Track
    }

    fun state(c: OfflineCatalog, kind: OfflineKind, id: String): DownloadState {
        val collection = c.collection(kind, id)
        if (collection == null) {
            // A track that is on the phone as part of a playlist or album counts as downloaded.
            return if (kind == OfflineKind.Track && c.isDownloaded(id)) DownloadState.Done else DownloadState.None
        }
        val done = c.playable(collection).size
        val total = collection.trackIds.size
        return if (done >= total) DownloadState.Done else DownloadState.Downloading(done, total)
    }

    fun formatBytes(bytes: Long): String = when {
        bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
        bytes >= 1L shl 20 -> "%.0f MB".format(bytes / (1L shl 20).toDouble())
        else -> "%.0f kB".format(bytes / 1024.0)
    }
}
