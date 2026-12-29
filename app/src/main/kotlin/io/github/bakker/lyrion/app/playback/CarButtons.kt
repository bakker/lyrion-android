/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */


package io.github.bakker.lyrion.app.playback

import android.os.Bundle
import android.os.SystemClock
import androidx.annotation.DrawableRes
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import io.github.bakker.lyrion.app.AppLog
import io.github.bakker.lyrion.app.R
import io.github.bakker.lyrion.core.car.Ratings
import io.github.bakker.lyrion.core.car.canRate
import io.github.bakker.lyrion.core.car.rate
import io.github.bakker.lyrion.core.model.PlayerStatus
import io.github.bakker.lyrion.core.model.ShuffleMode
import io.github.bakker.lyrion.core.rpc.LmsClient
import io.github.bakker.lyrion.core.rpc.play
import io.github.bakker.lyrion.core.rpc.setPower
import io.github.bakker.lyrion.core.rpc.setShuffle
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The extra buttons on Android Auto's Now Playing, those of lms-material's app 0.11.0: rating (with
 * the Ratings Light plugin), power and shuffle. Only while connected to a car: the phone's own
 * notification would show them too.
 */
@OptIn(UnstableApi::class)
class CarButtons(
    private val scope: CoroutineScope,
    private val session: MediaSession,
    private val hub: PlaybackHub,
    /** The rating button is an option, off by default. */
    private val showRating: () -> Boolean,
    private val refresh: suspend () -> Unit,
) {
    private var client: LmsClient? = null
    private var playerId: String? = null
    private var status: PlayerStatus? = null

    /** The client that was asked for Ratings Light, and its answer. */
    private var ratingsAsked: LmsClient? = null
    private var ratings = false
    private var ratedAt = 0L

    /** What is shown now, so the session is only told of changes. */
    private var shown: List<Int> = emptyList()

    /** The controlled player and its latest status. */
    fun follow(client: LmsClient?, playerId: String?, status: PlayerStatus?) {
        this.client = client
        this.playerId = playerId
        this.status = status
        update()
    }

    fun update() {
        val s = status
        val on = hub.carConnected.value && !hub.offline.value && s != null
        if (on && showRating()) askForRatings()
        val buttons = if (!on) emptyList() else buildList {
            if (showRating()) rateable(s)?.let { add(Triple(RATE, "Rating", STARS[Ratings.stars(s.currentTrack?.rating ?: 0)])) }
            add(Triple(POWER, "Power", if (s.isPoweredOn) R.drawable.ic_car_power_on else R.drawable.ic_car_power_off))
            if (s.queueLength > 0) {
                add(Triple(SHUFFLE, "Shuffle", if (s.shuffle == ShuffleMode.Off) R.drawable.ic_car_shuffle_off else R.drawable.ic_car_shuffle))
            }
        }
        val icons = buttons.map { it.third }
        if (icons == shown) return
        shown = icons
        session.setMediaButtonPreferences(buttons.map { (command, name, icon) -> button(command, name, icon) })
    }

    private fun button(command: SessionCommand, name: String, @DrawableRes icon: Int) =
        CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setSessionCommand(command)
            .setDisplayName(name)
            .setCustomIconResId(icon)
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

    /** The track id when it can be rated: a library track, and the plugin is there. */
    private fun rateable(s: PlayerStatus?): String? =
        s?.currentTrack?.takeIf { ratings && !it.isRemote }?.id?.takeIf { (it.toLongOrNull() ?: 0) > 0 }

    private fun askForRatings() {
        val lms = client ?: return
        if (ratingsAsked === lms) return
        ratingsAsked = lms
        ratings = false
        scope.launch {
            val answer = try {
                lms.canRate()
            } catch (e: IOException) {
                if (ratingsAsked === lms) ratingsAsked = null // ask again with the next status
                return@launch
            }
            if (client === lms) {
                ratings = answer
                if (answer) update()
            }
        }
    }

    /** Runs a button's [command]; false when it isn't one of these. */
    fun press(command: SessionCommand): Boolean {
        val s = status
        when (command) {
            POWER -> send { id -> if (s?.isPoweredOn == true) setPower(id, false) else play(id) }
            SHUFFLE -> send { id -> setShuffle(id, if (s?.shuffle == ShuffleMode.Off) ShuffleMode.Tracks else ShuffleMode.Off) }
            RATE -> {
                val track = rateable(s) ?: return true
                val now = SystemClock.elapsedRealtime()
                // Twice quickly takes the rating away; a third press starts again.
                val twice = now - ratedAt < DOUBLE_PRESS_MS
                ratedAt = if (twice) 0 else now
                val stars = if (twice) 0 else Ratings.next(s?.currentTrack?.rating ?: 0)
                // Shown at once; the next status has what LMS stored.
                status = s?.copy(currentTrack = s.currentTrack?.copy(rating = stars * 20))
                update()
                send { id -> rate(id, track, stars) }
            }
            else -> return false
        }
        return true
    }

    private fun send(block: suspend LmsClient.(String) -> Unit) {
        val lms = client ?: return
        val id = playerId ?: return
        scope.launch {
            try {
                lms.block(id)
                refresh()
            } catch (e: IOException) {
                AppLog.w(TAG, "Button in the car failed: ${e.message}")
            }
        }
    }

    companion object {
        private const val TAG = "CarButtons"
        private const val DOUBLE_PRESS_MS = 400L
        private val POWER = SessionCommand("io.github.bakker.lyramp.POWER", Bundle.EMPTY)
        private val SHUFFLE = SessionCommand("io.github.bakker.lyramp.SHUFFLE", Bundle.EMPTY)
        private val RATE = SessionCommand("io.github.bakker.lyramp.RATE", Bundle.EMPTY)
        val COMMANDS = listOf(POWER, SHUFFLE, RATE)

        private val STARS = listOf(
            R.drawable.ic_car_star_border, R.drawable.ic_car_rating_1, R.drawable.ic_car_rating_2,
            R.drawable.ic_car_rating_3, R.drawable.ic_car_rating_4, R.drawable.ic_car_rating_5,
        )
    }
}
