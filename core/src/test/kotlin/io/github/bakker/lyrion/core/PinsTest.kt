package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.rpc.BrowseMode
import io.github.bakker.lyrion.core.rpc.ExtraPage
import io.github.bakker.lyrion.core.rpc.MixType
import io.github.bakker.lyrion.core.rpc.Pin
import io.github.bakker.lyrion.core.rpc.Pins
import io.github.bakker.lyrion.core.rpc.SavedMix
import io.github.bakker.lyrion.core.rpc.SbAction
import io.github.bakker.lyrion.core.rpc.SbCommand
import io.github.bakker.lyrion.core.rpc.SbItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PinsTest {
    @Test
    fun roundTrip() {
        val pins = Pins.DEFAULTS + listOf(
            Pins.mode(BrowseMode("myMusicArtistsComposers", "Composers", 12.0, mapOf("mode" to "artists", "role_id" to "COMPOSER"))),
            Pins.extra(ExtraPage("iframe1", "Server stats", "/plugins/stats.html", "/plugins/stats.png")),
            Pins.savedMix(SavedMix("Train", MixType.Releases)),
            Pins.randomMixes(),
            Pin("menu:radios 0", "Local radio", Pin.Kind.Menu, icon = "/radio.png", command = SbCommand(listOf("local", "items"), listOf("menu:local", "item_id:1"))),
            Pin("http://x/stream", "Radio 1", Pin.Kind.Station, url = "http://x/stream"),
        )
        assertEquals(pins, Pins.decode(Pins.encode(pins)))
        assertEquals(emptyList<Pin>(), Pins.decode("not json"))
    }

    @Test
    fun addRemoveRename() {
        val mix = Pins.randomMixes()
        val pins = Pins.add(Pins.add(Pins.DEFAULTS, mix), mix)
        assertEquals(listOf(Pins.RANDOM_RELEASES_ID, Pins.NEW_MUSIC_ID, Pins.RANDOM_MIXES_ID), pins.map { it.id })
        assertEquals("Mixes", Pins.rename(pins, mix.id, "Mixes").last().title)
        assertEquals(2, Pins.remove(pins, mix.id).size)
    }

    @Test
    fun browseItems() {
        val folder = SbItem("Local", hasItems = true, actions = mapOf("go" to SbAction(listOf("local", "items"), mapOf("item_id" to "1"))))
        val pin = Pins.browseItem(folder, emptyMap())!!
        assertEquals(Pin.Kind.Menu, pin.kind)
        assertNull(Pins.browseItem(SbItem("Search", type = "search", input = true), emptyMap()))
        assertNull(Pins.browseItem(SbItem("Header", type = "header"), emptyMap()))
    }
}
