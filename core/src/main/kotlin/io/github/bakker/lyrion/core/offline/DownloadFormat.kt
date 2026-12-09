/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.offline

/**
 * Download quality, as the choices of LMS's own "Bitrate Limiting" drop-down (Player > Audio):
 * no limit, or a maximum MP3 bitrate. [FOLLOW_PLAYER] takes the Wi-Fi streaming quality of Media
 * quality (before Media quality, it followed the phone player's Bitrate Limiting in LMS).
 */
object DownloadQuality {
    /** Follow Media quality's Wi-Fi streaming quality. */
    const val FOLLOW_PLAYER = -1
    const val NO_LIMIT = 0

    /** LMS's choices, in its order (HTML/EN/settings/player/audio.html). */
    val LIMITS = listOf(64, 96, 128, 160, 192, 224, 256, 320)

    /** Every choice of the app's Download quality setting, with its label. */
    val CHOICES: List<Pair<Int, String>> =
        listOf(FOLLOW_PLAYER to "Same as Wi-Fi streaming", NO_LIMIT to "Lossless") + LIMITS.map { it to "$it kbps" }

    fun label(value: Int): String = CHOICES.firstOrNull { it.first == value }?.second ?: "$value kbps"

    /** LMS's maxBitrate pref as a limit: anything not positive means no limit. */
    fun fromPlayerPref(value: String?): Int = value?.toDoubleOrNull()?.toInt()?.takeIf { it > 0 } ?: NO_LIMIT
}

/** How one track is downloaded: [path] below the server's base URL, saved with [extension]. */
data class DownloadFormat(val path: String, val extension: String, val transcoded: Boolean) {
    companion object {
        /** Formats LMS reports (content_type) that are lossy, as Slim::Music::Info::isLossy. */
        private val LOSSY = setOf("mp3", "mp2", "ogg", "ops", "wma", "aac", "mp4", "m4a")

        /** Formats the phone plays itself (Media3 extractors), with the file extension to save them as. */
        private val PLAYABLE = mapOf(
            "flc" to "flac",
            "mp3" to "mp3",
            "aac" to "aac",
            "mp4" to "m4a",
            "m4a" to "m4a",
            "ogg" to "ogg",
            "ops" to "opus",
            "wav" to "wav",
        )

        /**
         * Picks the original file when it fits [limitKbps] and the phone can play it; otherwise asks
         * LMS to transcode: to MP3 at the limit, or to FLAC (lossless) when there is no limit. Like
         * LMS's own rate limiting, a lossy file within 1 % of the limit is sent as it is.
         */
        fun choose(trackId: String, type: String?, bitrateKbps: Int?, limitKbps: Int): DownloadFormat {
            val t = type?.lowercase()
            val ext = PLAYABLE[t]
            val fits = limitKbps <= 0 ||
                (t in LOSSY && bitrateKbps != null && bitrateKbps > 0 && limitKbps * 1.01 >= bitrateKbps)
            return when {
                ext != null && fits -> DownloadFormat("music/$trackId/download", ext, transcoded = false)
                limitKbps > 0 -> DownloadFormat("music/$trackId/download.mp3?bitrate=$limitKbps", "mp3", transcoded = true)
                else -> DownloadFormat("music/$trackId/download.flc", "flac", transcoded = true)
            }
        }

        /** "320kbps CBR", "1411kbps" (LMS's pretty bitrate) as 320, 1411. */
        fun parseBitrate(pretty: String?): Int? =
            pretty?.trim()?.takeWhile { it.isDigit() }?.toIntOrNull()?.takeIf { it > 0 }
    }
}
