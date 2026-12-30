/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.model

enum class PlayMode { Play, Pause, Stop }

/** The track a player is on, as reported in the status command's playlist_loop. */
data class Track(
    val id: String?,
    val title: String,
    val artist: String?,
    val album: String?,
    /** Track length in seconds, null for streams. */
    val duration: Double?,
    /** Cover id for /music/<id>/cover_<w>x<h>, when the track is in the library. */
    val coverId: String?,
    /** Artwork URL for remote tracks; may be absolute or relative to the server. */
    val artworkUrl: String?,
    val isRemote: Boolean,
    /** Album artist, when the server reports one (tag A). */
    val albumArtist: String? = null,
    /** Release year, null or 0 when unknown (tag y). */
    val year: Int? = null,
    /** Track number on its release, e.g. "4.11" for disc 4 track 11 is built by the UI (tag t). */
    val trackNumber: String? = null,
    /** Disc number, when the release has more than one disc (tags i and q). */
    val disc: Int? = null,
    val discCount: Int? = null,
    /** Library ids of the artist and album, for the info page (tags s and e). */
    val artistId: String? = null,
    val albumId: String? = null,
    /** 0 (unrated) to 100, 20 per star (tag R). */
    val rating: Int = 0,
    /** Bitrate, sample size and rate, and format in one line, as lms-material shows them. */
    val techInfo: String? = null,
    /** "by X", or who performed, conducted and composed it when it is classical. */
    val credits: String? = null,
    /** The work it is part of; only asked for in the queue (tag b). */
    val workId: String? = null,
)

/** Snapshot of one player's state. */
data class PlayerStatus(
    val playerId: String,
    val playerName: String?,
    val mode: PlayMode,
    val isPoweredOn: Boolean,
    val isConnected: Boolean,
    /** Playback position in seconds. */
    val position: Double,
    val duration: Double?,
    /** 0 to 100; negative values mean muted in LMS, reported here as [isMuted]. */
    val volume: Int,
    val isMuted: Boolean,
    val queueIndex: Int?,
    val queueLength: Int,
    val currentTrack: Track?,
    /** True when LMS does not let clients change this player's volume (fixed output). */
    val volumeFixed: Boolean,
    val shuffle: ShuffleMode = ShuffleMode.Off,
    val repeat: RepeatMode = RepeatMode.Off,
    /** True when this player is in a sync group. */
    val isSynced: Boolean = false,
    /** The group's master when synced (this player itself when it is the master). */
    val syncMaster: String? = null,
    /** The other players of the group, when this one is its master. */
    val syncSlaves: List<String> = emptyList(),
    /**
     * LMS "playlist_timestamp": changes whenever the queue's contents or order change (not when
     * playback moves to another entry), so a client knows when to fetch the queue again.
     */
    val playlistTimestamp: Double? = null,
    /**
     * LMS "randomplay": true while a Random Mix runs on this player, false when the Random Mix
     * plugin is on the server but idle here, null when the plugin isn't loaded.
     */
    val randomPlay: Boolean? = null,
)

/** LMS "playlist shuffle": 0 off, 1 by track, 2 by release (album). */
enum class ShuffleMode(val code: Int) { Off(0), Tracks(1), Releases(2) }

/** LMS "playlist repeat": 0 off, 1 the current track, 2 the whole queue. */
enum class RepeatMode(val code: Int) { Off(0), Track(1), Queue(2) }
