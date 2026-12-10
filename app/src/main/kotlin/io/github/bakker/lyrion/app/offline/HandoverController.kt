/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.offline

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Links the phone's LMS player and the offline player when coverage drops: the phone player hands
 * its queue over to the offline player, which goes on with the downloaded tracks; once the server
 * is back, LMS is put back on the track the phone is at, at a track change.
 */
class HandoverController {
    data class Active(
        /** The phone player's id in LMS, which takes over again. */
        val playerId: String,
        /** The phone player is connected to LMS again: go back at the next track change. */
        val serverBack: Boolean = false,
    )

    /** Set while the offline player plays the phone player's queue on its behalf. */
    val active = MutableStateFlow<Active?>(null)

    /** The phone player went back to LMS; carries its player id, for the screens to follow. */
    val returned = MutableSharedFlow<String>(extraBufferCapacity = 1)

    /**
     * Set by the phone player while it runs: makes LMS play its queue from [lmsIndex], which must
     * be [trackId]. True once the phone plays it for LMS.
     */
    @Volatile
    var resync: (suspend (lmsIndex: Int, trackId: String) -> Boolean)? = null

    fun serverBack(back: Boolean) {
        active.value = active.value?.let { if (it.serverBack == back) it else it.copy(serverBack = back) }
    }
}
