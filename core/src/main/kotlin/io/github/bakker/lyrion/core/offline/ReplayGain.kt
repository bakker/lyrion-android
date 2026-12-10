/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.offline

import io.github.bakker.lyrion.core.rpc.LmsClient
import io.github.bakker.lyrion.core.rpc.playerPref
import kotlin.math.pow

/**
 * ReplayGain for music played from the phone, worked out the way LMS does for its players
 * (Slim::Player::ReplayGain::fetchGainMode), from the gains in the files' tags.
 */
object ReplayGain {
    /** The player's "replayGainMode" in LMS. */
    enum class Mode { Off, Track, Album, Smart;

        companion object {
            fun fromPref(value: String?): Mode = entries.getOrNull(value?.trim()?.toIntOrNull() ?: 0) ?: Off
        }
    }

    /**
     * The gain in dB for [track], with the tracks before and after it in the queue (smart mode
     * uses the album gain when either neighbour is from the same album). Null for none.
     */
    fun gainDb(mode: Mode, track: OfflineTrack, previous: OfflineTrack?, next: OfflineTrack?): Double? = when (mode) {
        Mode.Off -> null
        Mode.Track -> track.replayGain
        Mode.Album -> track.albumReplayGain
        Mode.Smart -> {
            val sameAlbum = track.albumId != null &&
                (previous?.albumId == track.albumId || next?.albumId == track.albumId)
            if (sameAlbum && track.albumReplayGain != null) track.albumReplayGain else track.replayGain
        }
    }

    /**
     * As a player volume: 1 is unchanged. Like the phone player with LMS's gain, it only turns
     * down; a positive gain would need more than full volume and is played at full volume.
     */
    fun linear(db: Double?): Float = if (db == null) 1F else 10.0.pow(db / 20).toFloat().coerceIn(0F, 1F)
}

/** The phone player's ReplayGain setting in LMS, kept so the phone can use it offline. */
suspend fun LmsClient.replayGainMode(playerId: String): ReplayGain.Mode =
    ReplayGain.Mode.fromPref(playerPref(playerId, "replayGainMode"))
