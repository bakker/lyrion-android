package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.model.PlayMode
import io.github.bakker.lyrion.core.model.Player
import io.github.bakker.lyrion.core.model.PlayerStatus
import io.github.bakker.lyrion.core.rpc.ManagePlayers
import io.github.bakker.lyrion.core.rpc.ManagedPlayer
import io.github.bakker.lyrion.core.rpc.PlayerControl
import io.github.bakker.lyrion.core.rpc.ServerInformationParser
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ManagePlayersTest {
    private fun row(id: String, name: String, master: String? = null, model: String = "squeezelite") = ManagedPlayer(
        Player(id, name, model, null, true, true, false, true, null),
        PlayerStatus(id, name, PlayMode.Stop, true, true, 0.0, null, 50, false, null, 0, null, false, syncMaster = master),
    )

    @Test
    fun ordersLikeLmsMaterial() {
        val ordered = ManagePlayers.order(
            listOf(
                row("k", "Kitchen", master = "l"),
                row("g", "Everywhere", model = "group"),
                row("b", "Bedroom"),
                row("l", "Living room", master = "l"),
            ),
        )
        // Synced players sit under their master; group players come last.
        assertEquals(listOf("Bedroom", "Living room", "Kitchen", "Everywhere"), ordered.map { it.player.name })
        assertTrue(ordered[2].isSyncedMember)
    }

    @Test
    fun readsSyncFromStatus() {
        val s = PlayerControl.parseStatus(
            "l",
            Json.parseToJsonElement("""{"mode":"play","sync_master":"l","sync_slaves":"k,b"}""").jsonObject,
        )
        assertEquals("l", s.syncMaster)
        assertEquals(listOf("k", "b"), s.syncSlaves)
    }

    @Test
    fun parsesInformation() {
        val p = ServerInformationParser
        val server = p.parseServer(
            Json.parseToJsonElement("""{"info":"{\"server\":[{\"label\":\"Version\",\"text\":\"9.1.0 - 123\"}]}"}""").jsonObject,
        )
        assertEquals("Version", server[0].label)
        val status = Json.parseToJsonElement(
            """{"lastscan":"1765000000","info total artists":12,"info total albums":3,"info total songs":40,
                "info total duration":93784.5,"progressname":"Discovering files","progressdone":5,"progresstotal":10,
                "players_loop":[{"playerid":"aa:bb","name":"Kitchen","ip":"10.0.0.5:3483","modelname":"Squeezelite"}]}""",
        ).jsonObject
        val lib = p.parseLibrary(status).associate { it.label to it.text }
        assertEquals("12", lib["Total artists"])
        assertEquals("1 day 2:03:04", lib["Total duration"])
        assertEquals("Discovering files (5/10)", p.scanProgress(status))
        assertEquals("10.0.0.5", p.parsePlayers(status)[0].ip)
        val (serverUpdate, plugins) = p.parseUpdates("""{"server":null,"plugins":[{"name":"Spotty","title":"Spotty","version":"5.1"}]}""")
        assertEquals(false, serverUpdate)
        assertEquals("Spotty", plugins[0].title)
    }
}
