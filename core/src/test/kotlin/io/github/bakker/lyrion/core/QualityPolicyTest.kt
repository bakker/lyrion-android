package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.quality.QualityPolicy
import io.github.bakker.lyrion.core.quality.StreamQuality
import io.github.bakker.lyrion.core.quality.StreamQuality.Automatic
import io.github.bakker.lyrion.core.quality.StreamQuality.High
import io.github.bakker.lyrion.core.quality.StreamQuality.Lossless
import io.github.bakker.lyrion.core.quality.StreamQuality.Low
import io.github.bakker.lyrion.core.quality.StreamQuality.Normal
import io.github.bakker.lyrion.core.quality.StreamQuality.VeryHigh
import io.github.bakker.lyrion.core.quality.ThroughputMeter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QualityPolicyTest {
    private fun choose(choice: StreamQuality, adjust: Boolean, kbps: Int?, current: StreamQuality? = null) =
        QualityPolicy.choose(choice, adjust, kbps, current)

    @Test
    fun fixedWithoutAutoAdjustNeverMoves() {
        assertEquals(Lossless, choose(Lossless, false, 100))
        assertEquals(Low, choose(Low, false, 50_000))
    }

    @Test
    fun automaticStartsHighAndNeverPicksLossless() {
        assertEquals(High, choose(Automatic, false, null))
        assertEquals(VeryHigh, choose(Automatic, false, 50_000, VeryHigh))
    }

    @Test
    fun automaticFollowsTheSimulatedProfiles() {
        // Good 4G (2 Mbit/s) climbs to Very high; Weak 4G (600) settles on High; One bar (160) on Low.
        var q: StreamQuality? = null
        repeat(3) { q = choose(Automatic, false, 2_000, q) }
        assertEquals(VeryHigh, q)
        // 600 kbit/s still carries 320 kbps MP3 1.9 times over: no need to step down.
        assertEquals(VeryHigh, choose(Automatic, false, 600, VeryHigh))
        assertEquals(High, choose(Automatic, false, 400, VeryHigh))
        assertEquals(Low, choose(Automatic, false, 160, High))
    }

    @Test
    fun stepsUpOneLevelAtATimeWithAMargin() {
        assertEquals(Normal, choose(Automatic, false, 500, Low))
        assertEquals(High, choose(Automatic, false, 500, Normal))
        // 400 kbit/s is not 2.5 x 192: stays on Normal.
        assertEquals(Normal, choose(Automatic, false, 400, Normal))
    }

    @Test
    fun autoAdjustDropsLosslessAndComesBack() {
        assertEquals(Lossless, choose(Lossless, true, null))
        assertEquals(VeryHigh, choose(Lossless, true, 600, Lossless))
        assertEquals(Lossless, choose(Lossless, true, 3_000, VeryHigh))
        // Auto-adjust never goes above the choice.
        assertEquals(Normal, choose(Normal, true, 50_000, Normal))
    }

    @Test
    fun slowNetworkEndsOnLow() {
        assertEquals(Low, choose(Lossless, true, 50, Lossless))
    }

    @Test
    fun meterAveragesAndIgnoresShortSamples() {
        val m = ThroughputMeter()
        assertNull(m.kbps)
        m.add(1_000_000, 100_000_000)
        assertNull(m.kbps)
        m.add(250_000, 1_000_000_000) // 2000 kbit/s
        assertEquals(2_000, m.kbps)
        m.add(75_000, 1_000_000_000) // 600 kbit/s
        assertEquals(1_440, m.kbps)
    }
}
