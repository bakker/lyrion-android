/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.playback

import android.app.Application
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class LmsRemotePlayerTest {
    /** Media3 turns these into ACTION_PLAY, ACTION_PLAY_FROM_SEARCH and the prepare actions. */
    @Test fun offersVoiceActionsBeforeTheServerAnswers() {
        val player = LmsRemotePlayer(CoroutineScope(Dispatchers.Unconfined), {}, {}, {}, "test.artwork") { 5 }
        listOf(Player.COMMAND_PLAY_PAUSE, Player.COMMAND_SET_MEDIA_ITEM, Player.COMMAND_PREPARE).forEach {
            assertTrue("command $it", player.isCommandAvailable(it))
        }
    }
}
