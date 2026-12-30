/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.ui

import io.github.bakker.lyrion.core.rpc.LmsClient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull

/** lms-material's themes; [key] is its name for it (js/ui-settings.js initItems). */
enum class UiTheme(val key: String, val label: String) {
    Automatic("auto", "Automatic"),
    Light("light", "Light"),
    Dark("dark", "Dark"),
    Black("black", "Black"),
    Lyrion("dark-lyrion", "Lyrion"),
}

/** Where the app's colour comes from; [code] is lms-material's COLOR_USE_ value. */
enum class ColourUsage(val code: Int, val label: String) {
    Standard(0, "For all players"),
    FromCover(1, "From current cover (all players)"),
    PerPlayer(2, "Per player"),
}

/** What Browse and Queue show of the playing track; [code] is lms-material's MBAR_ value. */
enum class NowPlayingBar(val code: Int, val label: String) {
    None(0, "None"),
    Thin(1, "Thin (single line of text)"),
    Thick(2, "Thick (two lines of text)"),
    ReplaceNavigation(3, "Replace navigation bar"),
}

/** [scale] is lms-material's text size for it (13, 15 or 17 px) relative to Regular. */
enum class FontSize(val key: String, val label: String, val scale: Float) {
    Small("s", "Small", 13f / 15f),
    Regular("r", "Regular", 1f),
    Large("l", "Large", 17f / 15f),
}

enum class HomeButton(val code: Int, val label: String) {
    Never(0, "Don't show"),
    Always(1, "Show always"),
    WhenWide(2, "Show when wide enough"),
}

enum class Screensaver(val code: Int, val label: String, val description: String) {
    Off(0, "Disabled", "No screensaver."),
    MovingClock(
        1,
        "Moving clock",
        "When no track is playing on current player, darken screen (and show date & time) after a period of inactivity. " +
            "Clock is moved every few minutes.",
    ),
    FixedClock(
        2,
        "Fixed clock",
        "When no track is playing on current player, darken screen (and show date & time) after a period of inactivity. " +
            "Clock is fixed to center of screen.",
    ),
    Blank(3, "Blank screen", "When no track is playing on current player, darken screen after a period of inactivity."),
    WebPage(
        4,
        "Web page",
        "When no track is playing on current player, show a web page (e.g. a dashboard) after a period of inactivity. " +
            "Page is reloaded periodically.",
    ),
}

/** Home's fixed entries, which can be hidden; [id] is lms-material's (js/constants.js TOP_). */
enum class HomeItem(val id: String, val label: String) {
    MyMusic("top:/mm", "My Music"),
    Radio("top:/ra", "Radio"),
    Favorites("top:/fav", "Favorites"),
    Apps("top:/apps", "Apps"),
    Extras("top:/extra", "Extras"),
}

/**
 * One of lms-material's colours (html/misc/colors.json), as 0xRRGGBB: [colour] for toolbars and
 * light mode, [accent] for text and controls on a dark background.
 */
enum class ThemeColour(val key: String, val colour: Int, val accent: Int) {
    Red("red", 0xc62828, 0xd84141),
    Pink("pink", 0xc2185b, 0xfa5788),
    Purple("purple", 0x9c27b0, 0xd05ce3),
    DeepPurple("deeppurple", 0x512da8, 0x8559da),
    Indigo("indigo", 0x303f9f, 0x666ad1),
    Blue("blue", 0x1976d2, 0x82b1ff),
    LightBlue("lightblue", 0x039be5, 0x63ccff),
    Cyan("cyan", 0x0097a7, 0x56c8d8),
    Teal("teal", 0x00796b, 0x48a999),
    Green("green", 0x43a047, 0x76d275),
    LightGreen("lightgreen", 0x7cb342, 0x8ec157),
    Lime("lime", 0xafb42b, 0xc8cd32),
    Yellow("yellow", 0xe6b800, 0xfbc02d),
    Amber("amber", 0xff8f00, 0xffb24d),
    Orange("orange", 0xef6c00, 0xff9d3f),
    DeepOrange("deeporange", 0xf4511e, 0xff844c),
    Brown("brown", 0x8d6e63, 0xbe9c91),
    BlueGrey("bluegrey", 0x455a64, 0x718792),
    Lyrion("lyrion", 0x589e81, 0xe2fdc4),
    ;

    companion object {
        /** Unknown keys (a colour file added to the server) fall back to Lyrion's own. */
        fun of(key: String?): ThemeColour = entries.firstOrNull { it.key == key } ?: Lyrion
    }
}

/**
 * The Interface settings, as lms-material's page of that name. The defaults are how LyrAMP looked
 * before these settings existed, so they differ from lms-material's in a few places (its clock, for
 * one, is off). Stored as JSON under lms-material's own names, which also lets "Save as default"
 * and "Revert to default" share the defaults it keeps on the server.
 */
data class InterfaceSettings(
    /** "All options": show the less used settings too. Not part of the server's defaults. */
    val allOptions: Boolean = false,
    // General
    val theme: UiTheme = UiTheme.Automatic,
    val colourUsage: ColourUsage = ColourUsage.FromCover,
    val colour: ThemeColour = ThemeColour.Lyrion,
    val colourToolbars: Boolean = false,
    val tinted: Boolean = true,
    val nowPlayingBar: NowPlayingBar = NowPlayingBar.ReplaceNavigation,
    val fontSize: FontSize = FontSize.Regular,
    val volumeStep: Int = 5,
    val roundCovers: Boolean = true,
    val defaultBackdrops: Boolean = true,
    val showRating: Boolean = false,
    val homeButton: HomeButton = HomeButton.Never,
    // Browse
    val sortFavorites: Boolean = false,
    val browseBackdrop: Boolean = true,
    val browseTechInfo: Boolean = false,
    val browseContext: Boolean = false,
    val browseSearch: Boolean = true,
    val hiddenHome: Set<HomeItem> = emptySet(),
    /** Ids of the My Music entries that are switched off. */
    val disabledModes: Set<String> = emptySet(),
    val groupMyMusic: Boolean = true,
    // Now Playing
    val nowPlayingTrackNumber: Boolean = false,
    val swipeTrack: Boolean = false,
    val swipeVolume: Boolean = false,
    val skipBack: Int = 10,
    val skipForward: Int = 30,
    val clock: Boolean = true,
    val nowPlayingBackdrop: Boolean = true,
    val nowPlayingFull: Boolean = true,
    val techInfo: Boolean = false,
    val nowPlayingContext: Boolean = false,
    // Queue
    val queueAutoScroll: Boolean = true,
    val queueTrackNumber: Boolean = true,
    val queueThreeLines: Boolean = true,
    val queueBackdrop: Boolean = true,
    val queueContext: Boolean = false,
    /** "Toggle view" in the queue menu: tracks under their release instead of each with its cover. */
    val queueAlbumStyle: Boolean = false,
    // Track information, screensaver, main menu
    val infoBackdrop: Boolean = true,
    val screensaver: Screensaver = Screensaver.Off,
    val screensaverUrl: String = "",
    /** Minutes between reloads of the screensaver's web page; 0 = never. */
    val screensaverRefresh: Int = 0,
    val screensaverNowPlaying: Boolean = false,
    val drawerShortcuts: Boolean = false,
) {
    /** The colour to use for a player whose own colour in lms-material is [playerColour]. */
    fun colourFor(playerColour: String?): ThemeColour =
        if (colourUsage == ColourUsage.PerPlayer) ThemeColour.of(playerColour) else colour

    fun toJson(): JsonObject = buildJsonObject {
        fun put(key: String, value: Boolean) = put(key, JsonPrimitive(value))
        fun put(key: String, value: Int) = put(key, JsonPrimitive(value))
        fun put(key: String, value: String) = put(key, JsonPrimitive(value))
        put("theme", theme.key + if (colourToolbars) COLOURED else "")
        put("color", colour.key)
        put("colorUsage", colourUsage.code)
        put("tinted", tinted)
        put("mobileBar", nowPlayingBar.code)
        put("fontSize", fontSize.key)
        put("volumeStep", volumeStep)
        put("roundCovers", roundCovers)
        put("useDefaultBackdrops", defaultBackdrops)
        put("showRating", showRating)
        put("homeButton", homeButton.code)
        put("sortFavorites", sortFavorites)
        put("browseBackdrop", browseBackdrop)
        put("browseTechInfo", browseTechInfo)
        put("browseContext", browseContext)
        put("browseSearch", browseSearch)
        put("hidden", JsonArray(hiddenHome.sorted().map { JsonPrimitive(it.id) }))
        put("disabledBrowseModes", JsonArray(disabledModes.sorted().map { JsonPrimitive(it) }))
        put("groupMyMusicCategories", groupMyMusic)
        put("nowPlayingTrackNum", nowPlayingTrackNumber)
        put("swipeChangeTrack", swipeTrack)
        put("swipeVolume", swipeVolume)
        put("skipBSeconds", skipBack)
        put("skipFSeconds", skipForward)
        put("nowPlayingClock", clock)
        put("nowPlayingBackdrop", nowPlayingBackdrop)
        put("nowPlayingFull", nowPlayingFull)
        put("techInfo", techInfo)
        put("nowPlayingContext", nowPlayingContext)
        put("autoScrollQueue", queueAutoScroll)
        put("queueShowTrackNum", queueTrackNumber)
        put("queueThreeLines", queueThreeLines)
        put("queueBackdrop", queueBackdrop)
        put("queueContext", queueContext)
        put("queueAlbumStyle", queueAlbumStyle)
        put("infoBackdrop", infoBackdrop)
        put("screensaver", screensaver.code)
        put("screensaverUrl", screensaverUrl)
        put("screensaverRefresh", screensaverRefresh)
        put("screensaverNp", screensaverNowPlaying)
        put("ndShortcuts", drawerShortcuts)
    }

    /** For the phone's own storage: [toJson] and what is not shared with lms-material. */
    fun encode(): String = JsonObject(toJson() + ("allOptions" to JsonPrimitive(allOptions))).toString()

    /** These settings with every value [o] has, as lms-material applies stored defaults. */
    fun with(o: JsonObject): InterfaceSettings {
        fun text(key: String) = (o[key] as? JsonPrimitive)?.contentOrNull
        // lms-material's older versions stored numbers and booleans as strings.
        fun flag(key: String, now: Boolean) = (o[key] as? JsonPrimitive)?.let { it.booleanOrNull ?: it.contentOrNull?.toIntOrNull()?.let { n -> n != 0 } } ?: now
        fun number(key: String) = text(key)?.toDoubleOrNull()?.toInt()
        fun list(key: String) = (o[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        val fullTheme = text("theme")
        val themeName = fullTheme?.removeSuffix(COLOURED)?.removeSuffix("-standard")?.replace("darker", "dark")
        val oldFromCover = text("color") == "from-cover"
        return copy(
            allOptions = flag("allOptions", allOptions),
            // A theme made for a desktop, or added to the server, has no counterpart here.
            theme = UiTheme.entries.firstOrNull { it.key == themeName } ?: theme,
            colourToolbars = fullTheme?.endsWith(COLOURED) ?: colourToolbars,
            colour = ThemeColour.entries.firstOrNull { it.key == text("color") } ?: colour,
            colourUsage = if (oldFromCover) ColourUsage.FromCover else ColourUsage.entries.firstOrNull { it.code == number("colorUsage") } ?: colourUsage,
            tinted = flag("tinted", tinted),
            nowPlayingBar = NowPlayingBar.entries.firstOrNull { it.code == number("mobileBar") } ?: nowPlayingBar,
            fontSize = FontSize.entries.firstOrNull { it.key == text("fontSize") } ?: fontSize,
            volumeStep = number("volumeStep")?.takeIf { it in VOLUME_STEPS } ?: volumeStep,
            roundCovers = flag("roundCovers", roundCovers),
            defaultBackdrops = flag("useDefaultBackdrops", defaultBackdrops),
            showRating = flag("showRating", showRating),
            homeButton = HomeButton.entries.firstOrNull { it.code == number("homeButton") } ?: homeButton,
            sortFavorites = flag("sortFavorites", sortFavorites),
            browseBackdrop = flag("browseBackdrop", browseBackdrop),
            browseTechInfo = flag("browseTechInfo", browseTechInfo),
            browseContext = flag("browseContext", browseContext),
            browseSearch = flag("browseSearch", browseSearch),
            hiddenHome = list("hidden")?.let { ids -> HomeItem.entries.filter { it.id in ids }.toSet() } ?: hiddenHome,
            disabledModes = list("disabledBrowseModes")?.toSet() ?: disabledModes,
            groupMyMusic = flag("groupMyMusicCategories", groupMyMusic),
            nowPlayingTrackNumber = flag("nowPlayingTrackNum", nowPlayingTrackNumber),
            swipeTrack = flag("swipeChangeTrack", swipeTrack),
            swipeVolume = flag("swipeVolume", swipeVolume),
            skipBack = number("skipBSeconds")?.takeIf { it in SKIP_SECONDS } ?: skipBack,
            skipForward = number("skipFSeconds")?.takeIf { it in SKIP_SECONDS } ?: skipForward,
            clock = flag("nowPlayingClock", clock),
            nowPlayingBackdrop = flag("nowPlayingBackdrop", nowPlayingBackdrop),
            nowPlayingFull = flag("nowPlayingFull", nowPlayingFull),
            techInfo = flag("techInfo", techInfo),
            nowPlayingContext = flag("nowPlayingContext", nowPlayingContext),
            queueAutoScroll = flag("autoScrollQueue", queueAutoScroll),
            queueTrackNumber = flag("queueShowTrackNum", queueTrackNumber),
            queueThreeLines = flag("queueThreeLines", queueThreeLines),
            queueBackdrop = flag("queueBackdrop", queueBackdrop),
            queueContext = flag("queueContext", queueContext),
            queueAlbumStyle = flag("queueAlbumStyle", queueAlbumStyle),
            infoBackdrop = flag("infoBackdrop", infoBackdrop),
            screensaver = Screensaver.entries.firstOrNull { it.code == number("screensaver") } ?: screensaver,
            screensaverUrl = text("screensaverUrl") ?: screensaverUrl,
            screensaverRefresh = number("screensaverRefresh")?.coerceAtLeast(0) ?: screensaverRefresh,
            screensaverNowPlaying = flag("screensaverNp", screensaverNowPlaying),
            drawerShortcuts = flag("ndShortcuts", drawerShortcuts),
        )
    }

    companion object {
        val VOLUME_STEPS = listOf(1, 2, 5, 10)
        val SKIP_SECONDS = listOf(5, 10, 15, 30)

        /** lms-material's timeouts (js/lmsoptions.js). */
        const val SCREENSAVER_AFTER_SECONDS = 60
        const val NOW_PLAYING_AFTER_SECONDS = 5 * 60

        private const val COLOURED = "-colored"

        fun decode(text: String?): InterfaceSettings =
            parse(text)?.let { InterfaceSettings().with(it) } ?: InterfaceSettings()

        internal fun parse(text: String?): JsonObject? =
            text?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
    }
}

/** lms-material's volume up and down (js/utils-deferred.js adjustVolume): to the next multiple of [step]. */
fun adjustVolume(volume: Int, up: Boolean, step: Int): Int {
    val next = when {
        step <= 1 -> if (up) volume + 1 else volume - 1
        up -> (volume + step) / step * step
        volume <= step -> 0
        volume - volume / step * step >= 2 -> volume / step * step
        else -> (volume - step) / step * step
    }
    return next.coerceIn(0, 100)
}

/** The server preference lms-material's "Save as default" writes. */
private const val DEFAULTS_PREF = "plugin.material-skin:defaults"

private suspend fun LmsClient.materialDefaults(): JsonObject? =
    InterfaceSettings.parse((request(null, "pref", DEFAULTS_PREF, "?")["_p2"] as? JsonPrimitive)?.contentOrNull)

/** The interface defaults on the server applied to [current]; null when none were saved. */
suspend fun LmsClient.interfaceDefaults(current: InterfaceSettings): InterfaceSettings? = materialDefaults()?.let(current::with)

/**
 * Saves [settings] as the interface defaults for new users of lms-material and LyrAMP. What only
 * lms-material knows (its desktop options, album sorting) is kept as it was.
 */
suspend fun LmsClient.saveInterfaceDefaults(settings: InterfaceSettings) {
    val merged = JsonObject(materialDefaults().orEmpty() + settings.toJson())
    request(null, "pref", DEFAULTS_PREF, merged.toString())
}

/** The colour of each player that has one in lms-material's player settings, by player id. */
suspend fun LmsClient.playerColours(): Map<String, String> =
    (request(null, "material-skin", "playersettings")["players"] as? JsonArray).orEmpty()
        .mapNotNull { it as? JsonObject }.mapNotNull { p ->
            val id = (p["id"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            (p["color"] as? JsonPrimitive)?.contentOrNull?.let { id to it }
        }.toMap()

suspend fun LmsClient.setPlayerColour(playerId: String, colour: ThemeColour) {
    request(playerId, "playerpref", "plugin.material-skin:color", colour.key)
}

/** The player's next alarm in epoch seconds, as lms-material's screensaver shows it; null without one. */
suspend fun LmsClient.nextAlarm(playerId: String): Long? =
    (request(playerId, "material-skin-client", "get-alarm")["alarm"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.toLong()?.takeIf { it > 0 }
