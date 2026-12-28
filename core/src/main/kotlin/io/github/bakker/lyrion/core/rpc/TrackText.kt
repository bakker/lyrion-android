/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.rpc

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.Locale

/** The extra lines lms-material can show for a track, from a status, titles or playlist entry. */
object TrackText {
    /** Tags [techInfo] and [credits] need: o type, r bitrate, T sample rate, I sample size, G genres (says what is classical). */
    const val TAGS = "orTIG"

    /** "1000kbps VBR, 24bit, 96kHz, flc", as lms-material's formatTechInfo (js/utils.js). */
    fun techInfo(t: JsonObject): String? {
        val parts = mutableListOf<String>()
        // LMS sometimes says 0 for an unknown bitrate.
        t.str("bitrate")?.takeIf { it.length > 1 }?.let { parts += it }
        t.str("samplesize")?.toDoubleOrNull()?.toInt()?.takeIf { it > 0 }?.let { parts += "${it}bit" }
        val rate = t.str("samplerate")?.toDoubleOrNull()?.takeIf { it > 100 }
        if (rate != null) parts += "%.3f".format(Locale.ROOT, rate / 1000).trimEnd('0').trimEnd('.') + "kHz"
        t.str("type")?.substringBefore(" (")?.takeIf { it.isNotBlank() }?.let { type ->
            // BBC Sounds says aac@48000Hz.
            parts += if (rate != null && type.indexOf('@') > 2 && type.contains("Hz")) type.substringBefore('@') else type
        }
        return parts.joinToString(", ").ifEmpty { null }
    }

    /**
     * Who made the track, in words: "by X", or for classical music "performed by X conducted by Y
     * composed by Z", as lms-material's buildArtistWithContext (js/itemlinks.js).
     */
    fun credits(t: JsonObject): String? {
        val classical = t.str("isClassical") == "1"
        val composer = t.str("composer")?.takeIf { classical }
        val conductor = t.str("conductor")?.takeIf { classical }
        val artist = t.str("trackartist") ?: t.str("artist") ?: t.str("albumartist")
        val performers = listOfNotNull(artist, t.str("band")?.takeIf { classical && it != artist }).joinToString(", ").ifEmpty { null }
        return when {
            composer == null && conductor == null -> performers?.let { "by $it" }
            else -> listOfNotNull(
                performers?.let { "performed by $it" },
                conductor?.let { "conducted by $it" },
                composer?.let { "composed by $it" },
            ).joinToString(" ")
        }
    }

    /** "Album (1998)", or null without an album. */
    fun album(t: JsonObject): String? {
        val album = t.str("album") ?: return null
        val year = t.str("year")?.toDoubleOrNull()?.toInt()?.takeIf { it > 0 }
        return album + (year?.let { " ($it)" } ?: "")
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.takeIf { it.isNotBlank() }
}
