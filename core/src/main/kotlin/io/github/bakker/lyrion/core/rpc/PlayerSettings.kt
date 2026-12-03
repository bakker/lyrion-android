/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.rpc

import java.io.IOException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** One option of a choice setting; [key] is what LMS stores. */
data class SettingChoice(val key: String, val label: String)

/** A scheduled alarm. [time] is seconds after midnight; [days] use 0 = Sunday .. 6 = Saturday. */
data class Alarm(
    val id: String,
    val time: Int,
    val days: Set<Int>,
    val enabled: Boolean,
    val repeat: Boolean,
    val volume: Int?,
)

/**
 * The player settings lms-material shows, read with the same LMS commands so that every client
 * sees the same values.
 */
data class PlayerSettings(
    val name: String,
    /** 0 none, 1 crossfade, 2 fade in, 3 fade out, 4 fade in and out. */
    val transitionType: Int,
    val transitionDuration: Int,
    val smartCrossfade: Boolean,
    /** 0 none, 1 track gain, 2 album gain, 3 smart gain. */
    val replayGainMode: Int,
    /** Don't Stop The Music providers; empty when the plugin is off. */
    val dstmChoices: List<SettingChoice>,
    val dstmProvider: String,
    val alarmsEnabled: Boolean,
    val alarms: List<Alarm>,
    val alarmVolume: Int,
    val alarmSnoozeMinutes: Int,
    val alarmTimeoutMinutes: Int,
    val alarmFadeIn: Boolean,
    /** Virtual libraries; the first entry, key "", means all music. */
    val libraries: List<SettingChoice>,
    val libraryId: String,
    /** Seconds until the player sleeps, 0 when no sleep timer is set. */
    val sleepSeconds: Int,
    /** Ids of the players this one is synced with. */
    val syncedWith: List<String>,
)

object PlayerSettingsKeys {
    const val TRANSITION_TYPE = "transitionType"
    const val TRANSITION_DURATION = "transitionDuration"
    const val TRANSITION_SMART = "transitionSmart"
    const val REPLAY_GAIN = "replayGainMode"
    const val DSTM_PROVIDER = "plugin.dontstopthemusic:provider"
    const val ALARMS_ENABLED = "alarmsEnabled"
    const val ALARM_VOLUME = "alarmDefaultVolume"
    const val ALARM_SNOOZE = "alarmSnoozeSeconds"
    const val ALARM_TIMEOUT = "alarmTimeoutSeconds"
    const val ALARM_FADE = "alarmfadeseconds"
    const val LIBRARY = "libraryId"

    val TRANSITIONS = listOf(
        SettingChoice("0", "No fade"),
        SettingChoice("1", "Crossfade"),
        SettingChoice("2", "Fade in"),
        SettingChoice("3", "Fade out"),
        SettingChoice("4", "Fade in and out"),
    )
    val REPLAY_GAINS = listOf(
        SettingChoice("0", "None"),
        SettingChoice("1", "Track gain"),
        SettingChoice("2", "Album gain"),
        SettingChoice("3", "Smart gain"),
    )
}

suspend fun LmsClient.playerPref(playerId: String, name: String): String? =
    request(playerId, "playerpref", name, "?").str("_p2")

suspend fun LmsClient.setPlayerPref(playerId: String, name: String, value: Any) {
    request(playerId, "playerpref", name, value)
}

suspend fun LmsClient.playerSettings(playerId: String): PlayerSettings = coroutineScope {
    fun pref(name: String) = async { playerPref(playerId, name) }
    val name = async { request(playerId, "name", "?").str("_value").orEmpty() }
    val type = pref(PlayerSettingsKeys.TRANSITION_TYPE)
    val duration = pref(PlayerSettingsKeys.TRANSITION_DURATION)
    val smart = pref(PlayerSettingsKeys.TRANSITION_SMART)
    val gain = pref(PlayerSettingsKeys.REPLAY_GAIN)
    val alarmsOn = pref(PlayerSettingsKeys.ALARMS_ENABLED)
    val alarmVolume = pref(PlayerSettingsKeys.ALARM_VOLUME)
    val snooze = pref(PlayerSettingsKeys.ALARM_SNOOZE)
    val timeout = pref(PlayerSettingsKeys.ALARM_TIMEOUT)
    val fade = pref(PlayerSettingsKeys.ALARM_FADE)
    val library = pref(PlayerSettingsKeys.LIBRARY)
    // The plugin and the libraries list are optional; their absence must not fail the screen.
    val dstm = async { optional { PlayerSettingsParser.parseDstm(request(playerId, "dontstopthemusicsetting")) } }
    val libraries = async { optional { PlayerSettingsParser.parseLibraries(request(null, "libraries", 0, 200)) } }
    val alarms = async { PlayerSettingsParser.parseAlarms(request(playerId, "alarms", 0, 100, "filter:all")) }
    val sleep = async { request(playerId, "sleep", "?").str("_sleep")?.toDoubleOrNull()?.toInt() ?: 0 }
    val sync = async { PlayerSettingsParser.parseSync(request(playerId, "sync", "?").str("_sync")) }

    val dstmResult = dstm.await()
    PlayerSettings(
        name = name.await(),
        transitionType = type.await().toIntOr(0),
        transitionDuration = duration.await().toIntOr(0),
        smartCrossfade = smart.await().toIntOr(0) == 1,
        replayGainMode = gain.await().toIntOr(0),
        dstmChoices = dstmResult?.first.orEmpty(),
        dstmProvider = dstmResult?.second.orEmpty(),
        alarmsEnabled = alarmsOn.await().toIntOr(0) == 1,
        alarms = alarms.await(),
        alarmVolume = alarmVolume.await().toIntOr(50),
        alarmSnoozeMinutes = snooze.await().toIntOr(540) / 60,
        alarmTimeoutMinutes = timeout.await().toIntOr(3600) / 60,
        alarmFadeIn = fade.await().toIntOr(0) != 0,
        libraries = libraries.await().orEmpty(),
        libraryId = library.await()?.takeIf { it != "0" && it != "-1" }.orEmpty(),
        sleepSeconds = sleep.await(),
        syncedWith = sync.await(),
    )
}

suspend fun LmsClient.renamePlayer(playerId: String, name: String) {
    request(playerId, "name", name)
}

/** Sets the sleep timer; 0 cancels it. */
suspend fun LmsClient.setSleep(playerId: String, seconds: Int) {
    request(playerId, "sleep", seconds)
}

/** Adds [otherPlayerId] to this player's sync group. */
suspend fun LmsClient.syncWith(playerId: String, otherPlayerId: String) {
    request(playerId, "sync", otherPlayerId)
}

/** Takes this player out of its sync group. */
suspend fun LmsClient.unsync(playerId: String) {
    request(playerId, "sync", "-")
}

/** Adds an alarm, or updates it when [Alarm.id] is set. It plays the current queue. */
suspend fun LmsClient.saveAlarm(playerId: String, alarm: Alarm) {
    val params = mutableListOf<Any>("alarm")
    if (alarm.id.isEmpty()) {
        params += "add"
    } else {
        params += "update"
        params += "id:${alarm.id}"
    }
    params += "enabled:${if (alarm.enabled) 1 else 0}"
    params += "time:${alarm.time}"
    params += "dow:${alarm.days.sorted().joinToString(",")}"
    params += "repeat:${if (alarm.repeat) 1 else 0}"
    request(playerId, *params.toTypedArray())
}

suspend fun LmsClient.setAlarmEnabled(playerId: String, alarmId: String, enabled: Boolean) {
    request(playerId, "alarm", "update", "id:$alarmId", "enabled:${if (enabled) 1 else 0}")
}

suspend fun LmsClient.deleteAlarm(playerId: String, alarmId: String) {
    request(playerId, "alarm", "delete", "id:$alarmId")
}

object PlayerSettingsParser {
    /** The provider list and the selected provider key. */
    fun parseDstm(r: JsonObject): Pair<List<SettingChoice>, String> {
        var selected = ""
        val choices = r.loop("item_loop").mapNotNull { item ->
            val cmd = ((item["actions"] as? JsonObject)?.get("do") as? JsonObject)?.get("cmd") as? JsonArray
            val key = (cmd?.getOrNull(2) as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            if (item.str("radio") == "1") selected = key
            SettingChoice(key, item.str("text") ?: key)
        }
        return choices to selected
    }

    fun parseLibraries(r: JsonObject): List<SettingChoice> {
        val libs = r.loop("folder_loop").mapNotNull { f ->
            SettingChoice(f.str("id") ?: return@mapNotNull null, f.str("name") ?: "?")
        }.sortedBy { it.label.lowercase() }
        return listOf(SettingChoice("", "All")) + libs
    }

    fun parseAlarms(r: JsonObject): List<Alarm> = r.loop("alarms_loop").mapNotNull { a ->
        Alarm(
            id = a.str("id") ?: return@mapNotNull null,
            time = a.str("time")?.toDoubleOrNull()?.toInt() ?: 0,
            days = a.str("dow").orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }.toSet(),
            enabled = a.str("enabled") == "1",
            repeat = a.str("repeat") != "0",
            volume = a.str("volume")?.toIntOrNull(),
        )
    }.sortedBy { it.time }

    fun parseSync(value: String?): List<String> =
        value?.takeIf { it != "-" }?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
}

private suspend fun <T> optional(block: suspend () -> T): T? = try {
    block()
} catch (e: IOException) {
    null
}

private fun String?.toIntOr(default: Int): Int = this?.toDoubleOrNull()?.toInt() ?: default

private fun JsonObject.loop(key: String): List<JsonObject> =
    (this[key] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

private fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
