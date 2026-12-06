/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.remote

import java.text.Normalizer

/** The machine name the built-in Tailscale registers in the tailnet. */
object TailnetName {
    /** Used when nothing of the player name is left. */
    const val FALLBACK = "lyramp"

    /** DNS labels (and so MagicDNS names) are at most 63 characters. */
    private const val MAX_LENGTH = 63

    /**
     * The player name as a hostname: "LyrAMP (Galaxy S23)" becomes "lyramp-galaxy-s23",
     * "Bart's Küche" becomes "barts-kuche". Accents are dropped, apostrophes vanish, and every
     * other run of characters that is not a letter or digit becomes one hyphen.
     */
    fun of(playerName: String?): String {
        val plain = Normalizer.normalize(playerName.orEmpty(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .replace(Regex("['’`´]"), "")
            .lowercase()
        return plain.replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(MAX_LENGTH)
            .trimEnd('-')
            .ifEmpty { FALLBACK }
    }
}
