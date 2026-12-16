/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.playback

import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.offline.OfflineCatalog
import io.github.bakker.lyrion.core.offline.OfflineKind
import io.github.bakker.lyrion.core.rpc.BrowseCategory
import io.github.bakker.lyrion.core.rpc.LibraryItem
import io.github.bakker.lyrion.core.rpc.LibraryKind
import io.github.bakker.lyrion.core.rpc.LmsClient
import io.github.bakker.lyrion.core.rpc.QueueAction
import io.github.bakker.lyrion.core.rpc.albumTracks
import io.github.bakker.lyrion.core.rpc.albums
import io.github.bakker.lyrion.core.rpc.browse
import io.github.bakker.lyrion.core.rpc.playlistTracks
import io.github.bakker.lyrion.core.rpc.playlists
import io.github.bakker.lyrion.core.rpc.queueItem
import io.github.bakker.lyrion.core.rpc.search
import io.github.bakker.lyrion.core.rpc.workAlbums

/**
 * The library as Android Auto (and other media browsers) see it, laid out like lms-material:
 * tabs for Random Releases, My Music and Players. Media ids encode what each item is, so playing
 * one needs no lookup: "album:12", "artist:5", "work:9:3", "track:77", "player:aa:bb:…".
 */
class CarLibrary(private val authority: String) {

    fun root(): MediaItem = folder(ROOT, "Lyrion", grid = false)

    /**
     * Tabs: Android Auto shows at most four root children as tabs. Without the server only the
     * downloads are there; with it, Downloads is the last tab once anything was taken offline.
     */
    fun rootChildren(online: Boolean = true, hasDownloads: Boolean = false): List<MediaItem> {
        val downloads = folder(DOWNLOADS, "Downloads", grid = true)
        if (!online) return listOf(downloads)
        return listOfNotNull(
            folder(RANDOM, BrowseCategory.RandomReleases.title, grid = true),
            folder(MY_MUSIC, "My Music", grid = false),
            folder(PLAYERS, "Players", grid = false),
            downloads.takeIf { hasDownloads },
        )
    }

    // --- Downloads (offline) -------------------------------------------------------------------

    /** Everything taken offline, newest first: playlists and albums open, single tracks play. */
    fun downloads(catalog: OfflineCatalog): List<MediaItem> =
        catalog.collections.sortedByDescending { it.addedAt }
            .filter { catalog.playable(it).isNotEmpty() }
            .map { c ->
                val single = c.kind == OfflineKind.Track
                val metadata = MediaMetadata.Builder()
                    .setTitle(c.title)
                    .setSubtitle(c.subtitle ?: if (single) catalog.tracks[c.id]?.artist else "${catalog.playable(c).size} tracks")
                    .setArtist(c.subtitle)
                    .setIsBrowsable(!single)
                    .setIsPlayable(true)
                    .setMediaType(
                        when (c.kind) {
                            OfflineKind.Playlist -> MediaMetadata.MEDIA_TYPE_PLAYLIST
                            OfflineKind.Album -> MediaMetadata.MEDIA_TYPE_ALBUM
                            OfflineKind.Track -> MediaMetadata.MEDIA_TYPE_MUSIC
                        },
                    )
                c.artworkId?.let { metadata.setArtworkUri(ArtworkProvider.uri(authority, it)) }
                MediaItem.Builder().setMediaId("$DOWNLOADED:${c.kind.name}:${c.id}").setMediaMetadata(metadata.build()).build()
            }

    /** The downloaded tracks of one playlist or album; choosing one plays the whole list from there. */
    fun downloadedTracks(catalog: OfflineCatalog, parentId: String): List<MediaItem> {
        val request = parse(parentId) as? PlayRequest.Offline ?: return emptyList()
        val c = catalog.collection(request.kind, request.id) ?: return emptyList()
        return catalog.playable(c).map { t ->
            val metadata = MediaMetadata.Builder()
                .setTitle(t.title)
                .setSubtitle(t.artist)
                .setArtist(t.artist)
                .setAlbumTitle(t.album)
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            t.coverId?.let { metadata.setArtworkUri(ArtworkProvider.uri(authority, it)) }
            MediaItem.Builder()
                .setMediaId("$DOWNLOADED_TRACK:${c.kind.name}:${c.id}:${t.id}")
                .setMediaMetadata(metadata.build())
                .build()
        }
    }

    suspend fun children(lms: LmsClient, parentId: String): List<MediaItem> {
        val (kind, rest) = parentId.split(':', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        return when (kind) {
            ROOT -> rootChildren()
            RANDOM -> lms.browse(BrowseCategory.RandomReleases).items.take(MAX_ITEMS).map { item(lms.config, it) }
            MY_MUSIC -> BrowseCategory.entries.map { folder("$CATEGORY:${it.name}", it.title, grid = it.showsAlbums) } +
                folder(PLAYLISTS, "Playlists", grid = false)
            PLAYLISTS -> lms.playlists().items.take(MAX_ITEMS).map { item(lms.config, it) }
            PLAYERS -> lms.serverStatus().players.map { player ->
                MediaItem.Builder()
                    .setMediaId("$PLAYER:${player.id}")
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(player.name)
                            .setSubtitle(if (player.isPlaying) "Playing" else player.modelName)
                            .setIsBrowsable(false)
                            .setIsPlayable(true)
                            .build(),
                    )
                    .build()
            }
            CATEGORY -> {
                val category = BrowseCategory.entries.firstOrNull { it.name == rest } ?: return emptyList()
                lms.browse(category).items.take(MAX_ITEMS).map { item(lms.config, it) }
            }
            ARTIST -> lms.albums(artistId = rest).items.map { item(lms.config, it) }
            WORK -> {
                val (workId, composerId) = rest.split(':', limit = 2).let { it[0] to it.getOrNull(1) }
                lms.workAlbums(LibraryItem(LibraryKind.Work, workId, "", composerId = composerId)).items.map { item(lms.config, it) }
            }
            ALBUM -> lms.albumTracks(rest).items.map { item(lms.config, it) }
            PLAYLIST -> lms.playlistTracks(rest).items.map { item(lms.config, it) }
            else -> emptyList()
        }
    }

    suspend fun search(lms: LmsClient, query: String): List<MediaItem> {
        val r = lms.search(query)
        return (r.artists + r.albums + r.tracks).map { item(lms.config, it) }
    }

    /** What playing [mediaId] means: a library item to load on the player, or a player to switch to. */
    sealed interface PlayRequest {
        data class Library(val item: LibraryItem) : PlayRequest
        data class SwitchPlayer(val playerId: String) : PlayRequest
        /** Downloaded music, played on the phone without the server: a collection, from [trackId] on. */
        data class Offline(val kind: OfflineKind, val id: String, val trackId: String? = null) : PlayRequest
    }

    fun parse(mediaId: String): PlayRequest? {
        val (kind, rest) = mediaId.split(':', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        if (rest.isEmpty()) return null
        return when (kind) {
            PLAYER -> PlayRequest.SwitchPlayer(rest)
            DOWNLOADED, DOWNLOADED_TRACK -> {
                val parts = rest.split(':', limit = 3)
                val k = OfflineKind.entries.firstOrNull { it.name == parts[0] } ?: return null
                val id = parts.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
                PlayRequest.Offline(k, id, if (kind == DOWNLOADED_TRACK) parts.getOrNull(2) else null)
            }
            PLAYLIST -> PlayRequest.Library(LibraryItem(LibraryKind.Playlist, rest, ""))
            ALBUM -> PlayRequest.Library(LibraryItem(LibraryKind.Album, rest, ""))
            ARTIST -> PlayRequest.Library(LibraryItem(LibraryKind.Artist, rest, ""))
            TRACK -> PlayRequest.Library(LibraryItem(LibraryKind.Track, rest, ""))
            WORK -> rest.split(':', limit = 2).let {
                PlayRequest.Library(LibraryItem(LibraryKind.Work, it[0], "", composerId = it.getOrNull(1)))
            }
            else -> null
        }
    }

    suspend fun play(lms: LmsClient, playerId: String, item: LibraryItem) {
        lms.queueItem(playerId, item, QueueAction.Play)
    }

    private fun item(config: ServerConfig, item: LibraryItem): MediaItem {
        val id = when (item.kind) {
            LibraryKind.Album -> "$ALBUM:${item.id}"
            LibraryKind.Artist -> "$ARTIST:${item.id}"
            LibraryKind.Track -> "$TRACK:${item.id}"
            LibraryKind.Work -> "$WORK:${item.id}:${item.composerId.orEmpty()}"
            LibraryKind.Playlist -> "$PLAYLIST:${item.id}"
            // Not offered in the car.
            LibraryKind.Genre -> "genre:${item.id}"
            LibraryKind.Year -> "year:${item.id}"
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(item.title)
            .setSubtitle(item.subtitle)
            .setArtist(item.subtitle)
            // Tracks play; everything else opens and can also be played as a whole.
            .setIsBrowsable(item.kind != LibraryKind.Track)
            .setIsPlayable(true)
            .setMediaType(
                when (item.kind) {
                    LibraryKind.Album -> MediaMetadata.MEDIA_TYPE_ALBUM
                    LibraryKind.Artist -> MediaMetadata.MEDIA_TYPE_ARTIST
                    LibraryKind.Track -> MediaMetadata.MEDIA_TYPE_MUSIC
                    LibraryKind.Work -> MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
                    LibraryKind.Playlist -> MediaMetadata.MEDIA_TYPE_PLAYLIST
                    LibraryKind.Genre -> MediaMetadata.MEDIA_TYPE_GENRE
                    LibraryKind.Year -> MediaMetadata.MEDIA_TYPE_YEAR
                },
            )
        item.artworkId?.let { metadata.setArtworkUri(ArtworkProvider.uri(authority, it)) }
        if (item.kind == LibraryKind.Artist || item.kind == LibraryKind.Work) {
            metadata.setExtras(style(grid = true))
        }
        return MediaItem.Builder().setMediaId(id).setMediaMetadata(metadata.build()).build()
    }

    private fun folder(id: String, title: String, grid: Boolean): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                    .setExtras(style(grid))
                    .build(),
            )
            .build()

    /** Android Auto content style: show a folder's children as a grid of covers or as a list. */
    private fun style(grid: Boolean) = Bundle().apply {
        val value = if (grid) STYLE_GRID else STYLE_LIST
        putInt(CONTENT_STYLE_BROWSABLE, value)
        putInt(CONTENT_STYLE_PLAYABLE, value)
    }

    companion object {
        const val ROOT = "root"
        const val RANDOM = "random"
        const val MY_MUSIC = "mymusic"
        const val PLAYERS = "players"
        const val CATEGORY = "cat"
        const val ARTIST = "artist"
        const val ALBUM = "album"
        const val WORK = "work"
        const val TRACK = "track"
        const val PLAYER = "player"
        const val PLAYLISTS = "playlists"
        const val PLAYLIST = "playlist"
        const val DOWNLOADS = "downloads"
        /** A downloaded collection ("dl:Album:12"); a track in one is "dlt:Album:12:77". */
        const val DOWNLOADED = "dl"
        const val DOWNLOADED_TRACK = "dlt"

        /** Car screens are small and lists are browsed while parked; keep them quick to load. */
        private const val MAX_ITEMS = 500

        private const val CONTENT_STYLE_BROWSABLE = "android.media.browse.CONTENT_STYLE_BROWSABLE_HINT"
        private const val CONTENT_STYLE_PLAYABLE = "android.media.browse.CONTENT_STYLE_PLAYABLE_HINT"
        private const val STYLE_LIST = 1
        private const val STYLE_GRID = 2
    }
}
