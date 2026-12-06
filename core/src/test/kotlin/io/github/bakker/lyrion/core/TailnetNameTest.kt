/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.remote.TailnetName
import org.junit.Assert.assertEquals
import org.junit.Test

class TailnetNameTest {
    @Test
    fun playerNameBecomesHostname() {
        assertEquals("lyramp-galaxy-s23", TailnetName.of("LyrAMP (Galaxy S23)"))
        assertEquals("keuken", TailnetName.of("Keuken"))
        assertEquals("barts-kuche", TailnetName.of("Bart's Küche"))
        assertEquals("living-room-2", TailnetName.of("  Living room #2 "))
    }

    @Test
    fun emptyOrSymbolsOnlyFallsBack() {
        assertEquals(TailnetName.FALLBACK, TailnetName.of(null))
        assertEquals(TailnetName.FALLBACK, TailnetName.of(""))
        assertEquals(TailnetName.FALLBACK, TailnetName.of("♫ ♪"))
    }

    @Test
    fun longNamesFitADnsLabel() {
        val name = TailnetName.of("a".repeat(62) + " b")
        assertEquals("a".repeat(62), name)
        assertEquals(63, TailnetName.of("x".repeat(100)).length)
    }
}
