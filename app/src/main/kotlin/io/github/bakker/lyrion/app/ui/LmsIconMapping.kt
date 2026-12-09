/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import io.github.bakker.lyrion.core.model.Player
import io.github.bakker.lyrion.core.rpc.AlbumGrouping
import io.github.bakker.lyrion.core.rpc.LibraryItem

/** lms-material's volume icon: muted, silent, or sounding (js/toolbar.js). */
internal fun volumeIcon(muted: Boolean, volume: Int): ImageVector = when {
    muted -> PlayerIcons.VolumeOff
    volume > 0 -> PlayerIcons.VolumeUp
    else -> LmsIcons.VolumeDown
}

/**
 * The icon lms-material gives a player in its drawer, from its model, firmware, MAC address and
 * model name; the rules of lms-material's html/misc/player-icons.json and js/icon-mapping.js.
 */
internal fun playerIcon(player: Player): ImageVector {
    val model = player.model ?: return LmsIcons.Speaker
    val firmware = player.firmware.orEmpty()
    val id = player.id.lowercase()
    return when (model) {
        "baby" -> LmsIcons.Radio
        "boom" -> LmsIcons.Boom
        "transporter" -> LmsIcons.Transporter
        "squeezebox2", "squeezebox3" -> LmsIcons.CallToAction
        "fab4" -> LmsIcons.TouchApp
        "receiver" -> LmsIcons.Receiver
        "group" -> LmsIcons.SpeakerGroup
        "squeezeesp32" -> LmsIcons.Amplifier
        "squeezelite" -> when {
            firmware.endsWith("-pCP") -> LmsIcons.RaspberryPi
            id.startsWith("b8:27:eb:") || id.startsWith("dc:a6:32:") -> LmsIcons.RaspberryPi
            else -> squeezeliteIcons[player.modelName]
        }
        "squeezelite-c", "squeezelite-m", "squeezelite-mobile" ->
            if (player.modelName == "SqueezeLiteAndroid") LmsIcons.SqueezeliteAndroid else null
        "LyrPlay", "xPlay" -> LmsIcons.Apple
        "squeezeplay" -> when (player.modelName) {
            "SB Player" -> LmsIcons.Android
            "OpenFrame" -> LmsIcons.TouchApp
            else -> null
        }
        "squeezeplayer" -> if (player.modelName == "SqueezePlayer") LmsIcons.Android else null
        "iPengiPod" -> if (player.modelName == "SqueezePlay") LmsIcons.Apple else null
        "http" -> if (player.id.startsWith("Alexa-")) LmsIcons.Alexa else LmsIcons.Stream
        "Squeeze connect" -> LmsIcons.Eversolo
        "hqplayer" -> LmsIcons.HqPlayer
        "platinbridge" -> LmsIcons.Platin
        else -> null
    } ?: LmsIcons.Speaker
}

private val squeezeliteIcons = mapOf(
    "RaopBridge" to LmsIcons.Airplay,
    "CastBridge" to LmsIcons.GoogleChrome,
    "UPnPBridge" to LmsIcons.Dlna,
    "SqueezeLiteBT" to LmsIcons.Bluetooth,
    "SqueezeLitePCP" to LmsIcons.RaspberryPi,
    "SqueezeLiteWin" to LmsIcons.Windows,
    "Squeezelite-X" to LmsIcons.Windows,
    "SqueezeLiteLinux" to LmsIcons.Linux,
    "SqueezeLiteFedora" to LmsIcons.Fedora,
    "SqueezeLiteUbuntu" to LmsIcons.Ubuntu,
    "SqueezeLiteRedHat" to LmsIcons.RedHat,
    "SqueezeLiteSuse" to LmsIcons.Suse,
    "SqueezeLiteArchLinux" to LmsIcons.ArchLinux,
    "SqueezeLiteMac" to LmsIcons.Apple,
    "SqueezeLiteAndroid" to LmsIcons.SqueezeliteAndroid,
    "WiiM Player" to LmsIcons.Wiim,
    "Osmium" to LmsIcons.Osmium,
)

/** A service emblem: lms-material's logo and its colours (html/misc/emblems.json). */
internal class Emblem(val icon: ImageVector, val background: Color, val colour: Color)

private val emblems: Map<String, Emblem> by lazy {
    val white = Color.White
    val spotify = Emblem(LmsIcons.Spotify, Color(0xFF1DD35E), white)
    val tidal = Emblem(LmsIcons.Tidal, Color.Black, white)
    val pandora = Emblem(LmsIcons.Pandora, Color(0xFF356DFE), white)
    mapOf(
        "spotify" to spotify,
        "spoton" to spotify,
        "qobuz" to Emblem(LmsIcons.Qobuz, white, Color.Black),
        "wimp" to tidal,
        "tidal" to tidal,
        "deezer" to Emblem(LmsIcons.Deezer, Color(0xFFFB8715), white),
        "bandcamp" to Emblem(LmsIcons.Bandcamp, Color(0xFF61929C), white),
        "bbc" to Emblem(LmsIcons.BbcSounds, Color(0xFFFD4900), white),
        "pandora" to pandora,
        "pyrrha" to pandora,
        "youtube" to Emblem(LmsIcons.Youtube, Color(0xFFE61D23), white),
        "ytm" to Emblem(LmsIcons.YoutubeMusic, Color(0xFFE61D23), white),
        "radioparadise" to Emblem(LmsIcons.RadioParadise, Color(0xFF963A21), white),
        "ibcst" to Emblem(LmsIcons.IBroadcast, Color(0xFF356DFE), white),
        "twitch" to Emblem(LmsIcons.Twitch, Color(0xFF9146FF), white),
    )
}

/** lms-material's getEmblem: the logo of the service an item comes from, if it knows it. */
internal fun emblem(item: LibraryItem): Emblem? = item.service?.let { emblems[it] }

/** lms-material's badges opacity (--sub-opacity). */
private const val BADGE_ALPHA = 0.7f

/**
 * The badges lms-material draws on a cover in its grid: top left the multi-disc or grouped
 * (works, e.g. classical) badge, top right the service's logo. Put inside the cover's Box.
 */
@Composable
internal fun BoxScope.CoverBadges(item: LibraryItem, groupDiscs: Boolean) {
    val badge = when (item.grouping(groupDiscs)) {
        AlbumGrouping.Groups -> LmsIcons.GroupMulti
        AlbumGrouping.Discs -> LmsIcons.AlbumMulti
        AlbumGrouping.None -> null
    }
    if (badge != null) {
        Icon(
            badge,
            contentDescription = if (badge == LmsIcons.GroupMulti) "Several works or groupings" else "Several discs",
            tint = Color(0xFFF0F0F0),
            modifier = Modifier.align(Alignment.TopStart).padding(4.dp).size(26.dp).alpha(BADGE_ALPHA)
                .background(Color.Black, CircleShape),
        )
    }
    emblem(item)?.let { EmblemBadge(it, item.service, Modifier.align(Alignment.TopEnd).padding(4.dp), size = 26) }
}

/** The service logo on a list row's thumbnail, as lms-material puts it on its list avatars. */
@Composable
internal fun BoxScope.ListEmblem(item: LibraryItem) {
    emblem(item)?.let { EmblemBadge(it, item.service, Modifier.align(Alignment.TopEnd).padding(1.dp), size = 18) }
}

@Composable
private fun EmblemBadge(emblem: Emblem, service: String?, modifier: Modifier, size: Int) {
    Box(
        modifier.size(size.dp).alpha(BADGE_ALPHA).background(emblem.background, CircleShape).padding(2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(emblem.icon, contentDescription = "From $service", tint = emblem.colour, modifier = Modifier.fillMaxSize())
    }
}
