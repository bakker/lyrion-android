package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.rpc.SbVerb
import io.github.bakker.lyrion.core.rpc.SlimBrowse
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SlimBrowseTest {
    private fun parse(json: String) = SlimBrowse.parse(Json.parseToJsonElement(json).jsonObject)

    /** Shaped like LMS's answer to "radios 0 200 menu:radio". */
    private val radios = parse(
        """{"count":4,"offset":0,
            "base":{"actions":{
              "go":{"cmd":["tunein","items"],"params":{"menu":"tunein"},"itemsParams":"params"},
              "play":{"cmd":["tunein","playlist","play"],"params":{"menu":"tunein"},"itemsParams":"params"},
              "add":{"cmd":["tunein","playlist","add"],"params":{"menu":"tunein"},"itemsParams":"params"},
              "more":{"cmd":["tunein","items"],"params":{"menu":"tunein"},"itemsParams":"params"}}},
            "item_loop":[
              {"text":"Local Radio","icon":"plugins/TuneIn/html/images/radiolocal.png","params":{"item_id":"0.0"},"type":"link"},
              {"text":"Radio 1\nBBC","icon":"https://cdn.example.com/r1.png","params":{"item_id":"0.1","touchToPlay":"1"},"type":"audio","hasitems":0},
              {"text":"Search","input":{"len":1},"actions":{"go":{"cmd":["tunein","items"],"params":{"menu":"tunein","search":"__TAGGEDINPUT__"}}}},
              {"text":""}
            ]}""",
    )

    @Test
    fun parsesItems() {
        assertEquals(listOf("Local Radio", "Radio 1", "Search"), radios.items.map { it.title })
        assertEquals("BBC", radios.items[1].subtitle)
        assertEquals(3, radios.total)
        assertTrue(radios.items[1].isPlayable)
        assertFalse(radios.items[0].isPlayable)
        assertTrue(radios.items[2].input)
    }

    @Test
    fun buildsCommandsFromBaseAndItemParams() {
        val go = SlimBrowse.command(radios.items[0], SbVerb.Go, radios.base)!!
        assertEquals(listOf("tunein", "items", 0, 50, "menu:tunein", "item_id:0.0"), go.words(0, 50))
        val play = SlimBrowse.command(radios.items[1], SbVerb.Play, radios.base)!!
        // touchToPlay is a hint for the client, never sent.
        assertEquals(listOf("tunein", "playlist", "play", "menu:tunein", "item_id:0.1"), play.words())
        // More is the same command as Go here, so lms-material doesn't offer it.
        assertFalse(SlimBrowse.offers(radios.items[0], SbVerb.More, radios.base))
        assertNull(SlimBrowse.command(radios.items[0], SbVerb.PlayNext, radios.base))
    }

    @Test
    fun fillsSearchTerm() {
        val c = SlimBrowse.command(radios.items[2], SbVerb.Go, radios.base, term = "jazz")!!
        assertEquals(listOf("menu:tunein", "search:jazz"), c.params)
    }

    @Test
    fun itemActionNullSwitchesBaseActionOff() {
        val page = parse(
            """{"count":1,"base":{"actions":{"play":{"cmd":["x","play"],"itemsParams":"params"}}},
                "item_loop":[{"text":"A","type":"audio","actions":{"play":null},"params":{"item_id":"1"}}]}""",
        )
        assertNull(SlimBrowse.command(page.items[0], SbVerb.Play, page.base))
    }

    @Test
    fun favoritesKeepTheirIdAndPresetUrl() {
        val page = parse(
            """{"count":1,"item_loop":[{"text":"Jazz FM","type":"audio","isaudio":1,"params":{"item_id":"2.1"},
                "presetParams":{"favorites_url":"http://jazz.example/stream","favorites_type":"audio"}}]}""",
        )
        assertEquals("2.1", page.items[0].favoriteId)
        assertEquals("http://jazz.example/stream", page.items[0].favoriteUrl)
    }

    @Test
    fun resolvesImagesLikeLmsMaterial() {
        val cfg = ServerConfig("lms", 9000)
        assertEquals(
            "http://lms:9000/imageproxy/https%3A%2F%2Fcdn.example.com%2Fr1.png/image_300x300_f",
            SlimBrowse.imageUrl(cfg, "https://cdn.example.com/r1.png"),
        )
        assertEquals("http://lms:9000/music/c0ffee/cover_300x300_f", SlimBrowse.imageUrl(cfg, "c0ffee"))
        assertEquals("http://lms:9000/html/images/radio_300x300_f.png", SlimBrowse.imageUrl(cfg, "html/images/radio.png"))
        assertEquals(
            "http://lms:9000/plugins/TuneIn/html/images/radiolocal.png",
            SlimBrowse.imageUrl(cfg, "plugins/TuneIn/html/images/radiolocal.png"),
        )
    }
}
