/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/*
 * Lyrion's colours, as lms-material's "Lyrion" colour uses them: the logo's pale green #E3FDC4 on
 * near-black in dark mode, and sage green #589E81 in light mode. The rest of each scheme is the
 * Material 3 tonal palette for that seed (material-color-utilities, tonal spot). Light primary is
 * one step darker than lms-material's #589E81 (#3B8166) so white text on buttons stays readable
 * (4.6:1 instead of 3.2:1).
 */

private val LyrionLight: ColorScheme = lightColorScheme(
    primary = Color(0xFF3B8166),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFB0F0D2),
    onPrimaryContainer = Color(0xFF1C5C45),
    inversePrimary = Color(0xFFBEFFE0),
    secondary = Color(0xFF4D6459),
    onSecondary = Color(0xFFE5FFF0),
    secondaryContainer = Color(0xFFCFE9DA),
    onSecondaryContainer = Color(0xFF40574C),
    tertiary = Color(0xFF2D676F),
    onTertiary = Color(0xFFEBFCFF),
    tertiaryContainer = Color(0xFFBBF5FE),
    onTertiaryContainer = Color(0xFF245F66),
    background = Color(0xFFF7FAF6),
    onBackground = Color(0xFF2B3530),
    surface = Color(0xFFF7FAF6),
    onSurface = Color(0xFF2B3530),
    surfaceVariant = Color(0xFFDBE5DD),
    onSurfaceVariant = Color(0xFF57615C),
    surfaceTint = Color(0xFF3B8166),
    inverseSurface = Color(0xFF0B0F0D),
    inverseOnSurface = Color(0xFF9A9E9A),
    error = Color(0xFFA83836),
    onError = Color(0xFFFFF7F6),
    errorContainer = Color(0xFFFA746F),
    onErrorContainer = Color(0xFF6E0A12),
    outline = Color(0xFF737D77),
    outlineVariant = Color(0xFFAAB4AD),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFF7FAF6),
    surfaceContainer = Color(0xFFE8F0E9),
    surfaceContainerHigh = Color(0xFFE2EAE4),
    surfaceContainerHighest = Color(0xFFDBE5DD),
    surfaceContainerLow = Color(0xFFEFF5EF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFD2DDD5),
)

private val LyrionDark: ColorScheme = darkColorScheme(
    primary = Color(0xFFE3FDC4),
    onPrimary = Color(0xFF22360F),
    primaryContainer = Color(0xFF455831),
    onPrimaryContainer = Color(0xFFD4EBB8),
    inversePrimary = Color(0xFF3B8166),
    secondary = Color(0xFFBFCBAD),
    onSecondary = Color(0xFF39432D),
    secondaryContainer = Color(0xFF343F29),
    onSecondaryContainer = Color(0xFFB8C4A6),
    tertiary = Color(0xFFFFF9EB),
    onTertiary = Color(0xFF695F28),
    tertiaryContainer = Color(0xFFFAECA6),
    onTertiaryContainer = Color(0xFF605720),
    background = Color(0xFF0D0F0A),
    onBackground = Color(0xFFE3E7D8),
    surface = Color(0xFF0D0F0A),
    onSurface = Color(0xFFE3E7D8),
    surfaceVariant = Color(0xFF23271D),
    onSurfaceVariant = Color(0xFFA8AD9E),
    surfaceTint = Color(0xFFB7CE9D),
    inverseSurface = Color(0xFFFAFAF1),
    inverseOnSurface = Color(0xFF54564F),
    error = Color(0xFFF97758),
    onError = Color(0xFF450900),
    errorContainer = Color(0xFF85230A),
    onErrorContainer = Color(0xFFFF9B82),
    outline = Color(0xFF73776A),
    outlineVariant = Color(0xFF454A3E),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF292E23),
    surfaceContainer = Color(0xFF171B13),
    surfaceContainerHigh = Color(0xFF1D2118),
    surfaceContainerHighest = Color(0xFF23271D),
    surfaceContainerLow = Color(0xFF11140E),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceDim = Color(0xFF0D0F0A),
)

@Composable
fun LyrionTheme(wallpaperColours: Boolean = false, content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colors = when {
        wallpaperColours && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> LyrionDark
        else -> LyrionLight
    }
    MaterialTheme(colorScheme = colors, content = content)
}
