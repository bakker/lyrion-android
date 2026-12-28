/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.ui

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import io.github.bakker.lyrion.core.ui.ColourUsage
import io.github.bakker.lyrion.core.ui.InterfaceSettings
import io.github.bakker.lyrion.core.ui.ThemeColour
import io.github.bakker.lyrion.core.ui.UiTheme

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

/** The Interface settings, for whatever draws something they change. */
val LocalInterface = staticCompositionLocalOf { InterfaceSettings() }

/** The toolbars' colour and what is written on them, with "Color toolbars" on; null otherwise. */
internal data class ToolbarColours(val bar: Color, val onBar: Color)

internal val LocalToolbar = staticCompositionLocalOf<ToolbarColours?> { null }

private fun rgb(value: Int) = Color(0xFF000000.toInt() or value)

private fun Color.grey(): Color = ((red + green + blue) / 3).let { Color(it, it, it) }

internal fun onColour(background: Color): Color = if (background.luminance() > 0.45f) Color(0xFF1A1A1A) else Color.White

/** Dark enough to be read on a light page. */
internal fun Color.readableOnLight(): Color {
    var c = this
    while (c.luminance() > 0.22f) c = lerp(c, Color.Black, 0.08f)
    return c
}

private fun ColorScheme.mapSurfaces(background: (Color) -> Color, raised: (Color) -> Color) = copy(
    background = background(this.background),
    surface = background(surface),
    surfaceDim = background(surfaceDim),
    surfaceContainerLowest = background(surfaceContainerLowest),
    surfaceContainerLow = raised(surfaceContainerLow),
    surfaceContainer = raised(surfaceContainer),
    surfaceContainerHigh = raised(surfaceContainerHigh),
    surfaceContainerHighest = raised(surfaceContainerHighest),
    surfaceVariant = raised(surfaceVariant),
    surfaceBright = raised(surfaceBright),
)

/** Black stays black, and Lyrion's background is a colour already. */
internal val UiTheme.canTint: Boolean get() = this != UiTheme.Black && this != UiTheme.Lyrion

/**
 * The colours for a theme and one of lms-material's colours. Lyrion's own, tinted, is the
 * hand-made scheme above; every other combination is derived from it.
 */
internal fun colourScheme(theme: UiTheme, dark: Boolean, colour: ThemeColour, tinted: Boolean): ColorScheme {
    val base = if (dark) LyrionDark else LyrionLight
    val lyrion = colour == ThemeColour.Lyrion
    val tint = tinted && theme.canTint
    if (lyrion && tint) return base
    val main = rgb(if (dark) colour.accent else colour.colour)
    val surfaces = when {
        !theme.canTint -> base.withOwnSurfaces(theme)
        else -> {
            val mix = { c: Color -> if (tint) lerp(c.grey(), main, if (dark) 0.07f else 0.09f) else c.grey() }
            base.mapSurfaces(mix, mix)
        }
    }.let {
        it.copy(
            onBackground = it.onBackground.grey(),
            onSurface = it.onSurface.grey(),
            onSurfaceVariant = it.onSurfaceVariant.grey(),
            outline = it.outline.grey(),
            outlineVariant = it.outlineVariant.grey(),
        )
    }
    val primary = when {
        theme == UiTheme.Lyrion && lyrion -> Color(0xFF6CAC92)
        lyrion -> base.primary
        dark -> main
        else -> main.readableOnLight()
    }
    val container = lerp(surfaces.surfaceContainerHighest, primary, 0.3f)
    val secondary = lerp(primary, primary.grey(), 0.4f)
    return surfaces.copy(
        primary = primary,
        onPrimary = onColour(primary),
        primaryContainer = container,
        onPrimaryContainer = surfaces.onSurface,
        inversePrimary = rgb(if (dark) colour.colour else colour.accent),
        secondary = secondary,
        onSecondary = onColour(secondary),
        secondaryContainer = lerp(surfaces.surfaceContainerHighest, primary, 0.18f),
        onSecondaryContainer = surfaces.onSurface,
        tertiary = secondary,
        onTertiary = onColour(secondary),
        tertiaryContainer = container,
        onTertiaryContainer = surfaces.onSurface,
        surfaceTint = primary,
    )
}

/** lms-material's Black (#000, dialogs #121212) and Lyrion (#081F22, dialogs #0D292D) backgrounds. */
private fun ColorScheme.withOwnSurfaces(theme: UiTheme): ColorScheme = when (theme) {
    UiTheme.Black -> mapSurfaces({ Color.Black }) { c -> lerp(Color.Black, c.grey(), 0.75f) }
    UiTheme.Lyrion -> mapSurfaces({ Color(0xFF081F22) }) { c -> lerp(Color(0xFF081F22), Color(0xFF3C8C96), c.red) }
    else -> this
}

private fun Typography.scaled(by: Float): Typography {
    if (by == 1f) return this
    fun TextStyle.s() = copy(fontSize = fontSize * by, lineHeight = lineHeight * by)
    return Typography(
        displayLarge.s(), displayMedium.s(), displaySmall.s(),
        headlineLarge.s(), headlineMedium.s(), headlineSmall.s(),
        titleLarge.s(), titleMedium.s(), titleSmall.s(),
        bodyLarge.s(), bodyMedium.s(), bodySmall.s(),
        labelLarge.s(), labelMedium.s(), labelSmall.s(),
    )
}

/**
 * The app's look, from the Interface settings. [playerColour] is the chosen player's own colour in
 * lms-material, for "Per player".
 */
@Composable
fun LyrionTheme(
    settings: InterfaceSettings = InterfaceSettings(),
    wallpaperColours: Boolean = false,
    playerColour: String? = null,
    content: @Composable () -> Unit,
) {
    val dark = when (settings.theme) {
        UiTheme.Automatic -> isSystemInDarkTheme()
        UiTheme.Light -> false
        else -> true
    }
    val context = LocalContext.current
    // From the cover: the player screens take its colours; the settings pages keep Lyrion's.
    val colour = if (settings.colourUsage == ColourUsage.FromCover) ThemeColour.Lyrion else settings.colourFor(playerColour)
    val wallpaper = wallpaperColours && settings.colourUsage != ColourUsage.PerPlayer && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val colors = remember(settings.theme, dark, colour, settings.tinted, wallpaper) {
        if (wallpaper && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)).withOwnSurfaces(settings.theme)
        } else {
            colourScheme(settings.theme, dark, colour, settings.tinted)
        }
    }
    val toolbar = if (!settings.colourToolbars) null else {
        // Lyrion's colour for toolbars is its sage green, with light text, as in lms-material.
        val bar = if (wallpaper) colors.primaryContainer else rgb(colour.colour)
        ToolbarColours(bar, if (wallpaper) colors.onPrimaryContainer else onColour(bar))
    }
    SystemBarIcons(light = toolbar?.let { it.onBar.luminance() < 0.5f } ?: !dark, lightNavigation = !dark)
    val type = MaterialTheme.typography
    MaterialTheme(colorScheme = colors, typography = remember(settings.fontSize) { type.scaled(settings.fontSize.scale) }) {
        CompositionLocalProvider(LocalInterface provides settings, LocalToolbar provides toolbar, content = content)
    }
}

/** Dark or light status and navigation bar symbols: the theme may differ from the phone's. */
@Composable
internal fun SystemBarIcons(light: Boolean, lightNavigation: Boolean) {
    val view = LocalView.current
    val window = (view.context as? Activity)?.window ?: return
    if (view.isInEditMode) return
    SideEffect {
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = lightNavigation
        }
    }
}

/** The top bar of the settings and other full pages, in the chosen colour with "Color toolbars". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppTopBar(
    title: @Composable () -> Unit,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
) {
    val toolbar = LocalToolbar.current
    if (toolbar == null) {
        TopAppBar(title = title, navigationIcon = navigationIcon, actions = actions)
        return
    }
    TopAppBar(
        title = title,
        navigationIcon = { OnToolbar(toolbar, navigationIcon) },
        actions = { OnToolbar(toolbar) { actions() } },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = toolbar.bar,
            scrolledContainerColor = toolbar.bar,
            navigationIconContentColor = toolbar.onBar,
            titleContentColor = toolbar.onBar,
            actionIconContentColor = toolbar.onBar,
        ),
    )
}

/** Text buttons take the primary colour, which can't be read on a bar of that colour. */
@Composable
private fun OnToolbar(toolbar: ToolbarColours, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(primary = toolbar.onBar), content = content)
}

/** The corners of covers and other pictures: [radius], or square with "Round covers" off. */
@Composable
fun coverShape(radius: Dp = 8.dp): Shape = if (LocalInterface.current.roundCovers) RoundedCornerShape(radius) else RectangleShape
