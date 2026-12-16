package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.rpc.MixLibrary
import io.github.bakker.lyrion.core.rpc.MixType
import io.github.bakker.lyrion.core.rpc.PlayerControl
import io.github.bakker.lyrion.core.rpc.RandomMix
import io.github.bakker.lyrion.core.rpc.RandomMixSettings
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RandomMixTest {
    private fun json(s: String): JsonObject = Json.parseToJsonElement(s).jsonObject

    @Test
    fun readsGenreChecklist() {
        // randomplaygenrelist: Select All and Select None first, then a checkbox per genre.
        val (all, chosen) = RandomMix.parseGenres(
            json(
                """{"item_loop":[
                {"text":"Select All","actions":{"go":{"cmd":["randomplaygenreselectall",1]}}},
                {"text":"Select None","actions":{"go":{"cmd":["randomplaygenreselectall",0]}}},
                {"text":"Jazz","checkbox":1,"actions":{"on":{"cmd":["randomplaychoosegenre","Jazz",1]},"off":{"cmd":["randomplaychoosegenre","Jazz",0]}}},
                {"text":"Rock","checkbox":0,"actions":{"on":{"cmd":["randomplaychoosegenre","Rock",1]},"off":{"cmd":["randomplaychoosegenre","Rock",0]}}}
                ]}""",
            ),
        )
        assertEquals(listOf("Jazz", "Rock"), all)
        assertEquals(setOf("Jazz"), chosen)
    }

    @Test
    fun librariesLikeLmsMaterial() {
        val libs = RandomMix.parseLibraries(
            json(
                """{"item_loop":[
                {"text":"All Library","radio":1,"actions":{"do":{"cmd":["randomplaychooselibrary",0,1]}}},
                {"text":"SimpleLibraryViews Lossless","radio":0,"actions":{"do":{"cmd":["randomplaychooselibrary","5c9a7e01",1]}}},
                {"text":"Classical","radio":0,"actions":{"do":{"cmd":["randomplaychooselibrary","1b2d3f40",1]}}}
                ]}""",
            ),
        )
        assertEquals(
            listOf(
                MixLibrary("", "None"),
                MixLibrary("-1", "All tracks"),
                MixLibrary("1b2d3f40", "Classical"),
                MixLibrary("5c9a7e01", "Lossless"),
            ),
            libs,
        )
        // Only the whole library: no choice to offer.
        assertTrue(RandomMix.parseLibraries(json("""{"item_loop":[{"text":"All","actions":{"do":{"cmd":["randomplaychooselibrary",0,1]}}}]}""")).isEmpty())
    }

    @Test
    fun savedMixes() {
        val saved = RandomMix.parseSaved(json("""{"rndmix_loop":[{"name":"Zydeco","mix":"track"},{"name":"evening","mix":"contributors"}]}"""))
        assertEquals(listOf("evening", "Zydeco"), saved.map { it.name })
        assertEquals(MixType.Artists, saved[0].type)
        assertTrue(RandomMix.parseSaved(json("""{"rndmix_loop":""}""")).isEmpty())

        val all = listOf("Jazz", "Rock", "Pop")
        val read = RandomMix.parseSavedSettings(
            json("""{"mix":"album","genres":"Jazz,Rock","library":"0","continuous":"0","oldtracks":"5","newtracks":"5000"}"""),
            all,
        )
        assertEquals(RandomMixSettings(MixType.Releases, setOf("Jazz", "Rock"), "-1", false, 5, 10), read)
        // No genres stored means every genre.
        assertEquals(all.toSet(), RandomMix.parseSavedSettings(json("""{"mix":"track"}"""), all).genres)
    }

    @Test
    fun commandsInLmsMaterialOrder() {
        val all = listOf("Jazz", "Rock", "Pop")
        val some = RandomMix.commands(RandomMixSettings(MixType.Years, setOf("Rock", "Jazz")), all, start = true)
        assertEquals(
            listOf(
                listOf("pref", "plugin.randomplay:continuous", 1),
                listOf("pref", "plugin.randomplay:newtracks", 10),
                listOf("pref", "plugin.randomplay:oldtracks", 10),
                listOf("randomplaychooselibrary", ""),
                listOf("randomplaygenreselectall", 0),
                listOf("randomplaychoosegenre", "Jazz", 1),
                listOf("randomplaychoosegenre", "Rock", 1),
                listOf("randomplay", "year"),
            ),
            some.map { it.words },
        )
        assertEquals(listOf(false, false, false, true, true, true, true, true), some.map { it.forPlayer })

        val every = RandomMix.commands(RandomMixSettings(genres = all.toSet()), all, start = false).map { it.words }
        assertEquals(listOf("randomplaygenreselectall", 1), every.last())

        val save = RandomMix.saveCommand("Night", RandomMixSettings(genres = all.toSet()), all)
        assertTrue("genres:" in save)
    }

    @Test
    fun namesAndTypes() {
        assertEquals("a_b_c", RandomMix.cleanName(" a/b:c; "))
        assertEquals(MixType.Tracks, MixType.of("tracks"))
        assertEquals(MixType.Works, MixType.of("work"))
        assertNull(MixType.of(""))
        assertEquals(4, MixType.offered("8.5.2").size)
        assertEquals(5, MixType.offered("9.2.0").size)
    }

    @Test
    fun statusTellsWhetherAMixRuns() {
        fun status(extra: String) = PlayerControl.parseStatus("p", json("""{"mode":"play"$extra}"""))
        assertEquals(true, status(""","randomplay":1""").randomPlay)
        assertEquals(false, status(""","randomplay":0""").randomPlay)
        assertNull(status("").randomPlay)
    }
}
