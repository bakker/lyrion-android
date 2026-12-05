package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.art.CoverColours
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverColoursTest {
    private fun hue(argb: Int): Float {
        val out = FloatArray(3)
        val r = (argb shr 16 and 0xFF) / 255f
        val g = (argb shr 8 and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val d = max - minOf(r, g, b)
        out[0] = when {
            d == 0f -> 0f
            max == r -> (60f * (((g - b) / d) % 6f) + 360f) % 360f
            max == g -> 60f * (((b - r) / d) + 2f)
            else -> 60f * (((r - g) / d) + 4f)
        }
        return out[0]
    }

    @Test
    fun greenCoverWithWhiteAndBlackGivesGreen() {
        // Like "Was het nu 70 of 80?": lime green, lots of white and black text.
        val pixels = IntArray(400) { i ->
            when (i % 4) {
                0, 1 -> 0xFF8DB33A.toInt()
                2 -> 0xFFFFFFFF.toInt()
                else -> 0xFF101010.toInt()
            }
        }
        val c = CoverColours.from(pixels)!!
        assertEquals(79f, hue(c.accent), 4f)
        assertEquals(79f, hue(c.tint), 4f)
        assertTrue("tint is dark", (c.tint shr 8 and 0xFF) < 90)
    }

    @Test
    fun tealBeatsASmallRedPatch() {
        val pixels = IntArray(100) { i -> if (i < 15) 0xFFC02020.toInt() else 0xFF2A7F8F.toInt() }
        assertEquals(189f, hue(CoverColours.from(pixels)!!.accent), 5f)
    }

    @Test
    fun greyCoverKeepsTheme() {
        assertNull(CoverColours.from(IntArray(100) { 0xFF808080.toInt() }))
        assertNull(CoverColours.from(IntArray(0)))
    }
}
