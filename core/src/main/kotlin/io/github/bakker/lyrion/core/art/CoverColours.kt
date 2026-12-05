/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.art

/**
 * Colours taken from the cover of the playing track, as lms-material's "colour from cover" uses
 * them: [accent] for the progress bar and highlights, [tint] (dark) for the bars and background.
 * Colours are ARGB ints.
 */
data class CoverColours(val accent: Int, val tint: Int) {
    companion object {
        private const val BINS = 36

        /**
         * Picks the most prominent colourful hue of [pixels] (ARGB, a small downscaled copy of the
         * cover is enough). Returns null for a grey or nearly grey cover, so the caller keeps the
         * theme's own colours.
         */
        fun from(pixels: IntArray): CoverColours? {
            if (pixels.isEmpty()) return null
            val weight = DoubleArray(BINS)
            val sumS = DoubleArray(BINS)
            val sumV = DoubleArray(BINS)
            val sumX = DoubleArray(BINS)
            val sumY = DoubleArray(BINS)
            var counted = 0
            val hsv = FloatArray(3)
            for (p in pixels) {
                if ((p ushr 24) < 128) continue
                counted++
                toHsv(p, hsv)
                val (h, s, v) = Triple(hsv[0], hsv[1], hsv[2])
                if (s < 0.3f || v < 0.3f) continue
                val bin = ((h / 360f) * BINS).toInt().coerceIn(0, BINS - 1)
                val w = (s * v).toDouble()
                weight[bin] += w
                sumS[bin] += s * w
                sumV[bin] += v * w
                val rad = Math.toRadians(h.toDouble())
                sumX[bin] += kotlin.math.cos(rad) * w
                sumY[bin] += kotlin.math.sin(rad) * w
            }
            if (counted == 0) return null
            // A hue and its neighbours count together, so a gradient is not split across bins.
            val best = (0 until BINS).maxBy { weight[(it + BINS - 1) % BINS] / 2 + weight[it] + weight[(it + 1) % BINS] / 2 }
            val bins = listOf((best + BINS - 1) % BINS, best, (best + 1) % BINS)
            val total = bins.sumOf { weight[it] }
            if (total < counted * 0.05) return null
            val x = bins.sumOf { sumX[it] }
            val y = bins.sumOf { sumY[it] }
            val hue = ((Math.toDegrees(kotlin.math.atan2(y, x)) + 360) % 360).toFloat()
            val sat = (bins.sumOf { sumS[it] } / total).toFloat()
            val value = (bins.sumOf { sumV[it] } / total).toFloat()
            return CoverColours(
                // Bright enough to read on a dark background, as lms-material's progress bar.
                accent = fromHsv(hue, sat.coerceIn(0.45f, 0.85f), value.coerceAtLeast(0.78f)),
                tint = fromHsv(hue, sat.coerceIn(0.3f, 0.5f), 0.24f),
            )
        }

        internal fun toHsv(argb: Int, out: FloatArray) {
            val r = (argb shr 16 and 0xFF) / 255f
            val g = (argb shr 8 and 0xFF) / 255f
            val b = (argb and 0xFF) / 255f
            val max = maxOf(r, g, b)
            val min = minOf(r, g, b)
            val d = max - min
            val h = when {
                d == 0f -> 0f
                max == r -> 60f * (((g - b) / d) % 6f)
                max == g -> 60f * (((b - r) / d) + 2f)
                else -> 60f * (((r - g) / d) + 4f)
            }
            out[0] = if (h < 0) h + 360f else h
            out[1] = if (max == 0f) 0f else d / max
            out[2] = max
        }

        internal fun fromHsv(h: Float, s: Float, v: Float): Int {
            val c = v * s
            val x = c * (1 - kotlin.math.abs((h / 60f) % 2f - 1))
            val m = v - c
            val (r, g, b) = when ((h / 60f).toInt().coerceIn(0, 5)) {
                0 -> Triple(c, x, 0f)
                1 -> Triple(x, c, 0f)
                2 -> Triple(0f, c, x)
                3 -> Triple(0f, x, c)
                4 -> Triple(x, 0f, c)
                else -> Triple(c, 0f, x)
            }
            fun ch(f: Float) = ((f + m) * 255f + 0.5f).toInt().coerceIn(0, 255)
            return (0xFF shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
        }
    }
}
