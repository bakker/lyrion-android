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
)

/** LMS "playlist shuffle": 0 off, 1 by track, 2 by release (album). */
enum class ShuffleMode(val code: Int) { Off(0), Tracks(1), Releases(2) }

/** LMS "playlist repeat": 0 off, 1 the current track, 2 the whole queue. */
enum class RepeatMode(val code: Int) { Off(0), Track(1), Queue(2) }
