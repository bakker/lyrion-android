/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.rpc

import io.github.bakker.lyrion.core.model.Player
import io.github.bakker.lyrion.core.model.PlayerStatus
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** One row of lms-material's Manage players: a player and what it is doing. */
data class ManagedPlayer(val player: Player, val status: PlayerStatus?) {
    val id: String get() = player.id
    val isGroupPlayer: Boolean get() = player.model == "group"

    /** The id of its sync group's master, or its own id when not synced. */
    val master: String get() = status?.syncMaster?.takeIf { it.isNotEmpty() } ?: player.id

    /** Shown indented under its master, with a link icon to take it out of the group. */
    val isSyncedMember: Boolean get() = master != player.id
}

object ManagePlayers {
    /**
     * lms-material's order (js/manage-players.js playerSyncSort): standard players before group
     * players, then by the name of their sync group's master, the master first within its group.
     */
    fun order(players: List<ManagedPlayer>): List<ManagedPlayer> {
        val byId = players.associateBy { it.id }
        fun masterOf(p: ManagedPlayer) = byId[p.master] ?: p
        return players.sortedWith(
            compareBy<ManagedPlayer>(
                { masterOf(it).isGroupPlayer },
                { masterOf(it).player.name.lowercase() },
                { masterOf(it).id },
                { it.isSyncedMember },
                { it.player.name.lowercase() },
            ),
        )
    }
}

/** Every connected player with its status, in lms-material's Manage players order. */
suspend fun LmsClient.managedPlayers(players: List<Player>): List<ManagedPlayer> = coroutineScope {
    val rows = players.filter { it.isConnected }.map { p ->
        async { ManagedPlayer(p, runCatching { playerStatus(p.id) }.getOrNull()) }
    }.awaitAll()
    ManagePlayers.order(rows)
}

/** Sends [command] to every connected player, as lms-material's "All players" menu. */
suspend fun LmsClient.toAllPlayers(players: List<Player>, vararg command: Any) = coroutineScope {
    players.filter { it.isConnected }.map { p -> async { runCatching { request(p.id, *command) } } }.awaitAll()
    Unit
}
