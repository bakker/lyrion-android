/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.ui

import androidx.compose.ui.graphics.vector.ImageVector
import io.github.bakker.lyrion.core.model.Player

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
