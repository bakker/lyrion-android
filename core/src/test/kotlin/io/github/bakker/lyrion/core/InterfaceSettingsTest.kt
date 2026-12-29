package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.rpc.LmsClient
import io.github.bakker.lyrion.core.rpc.TrackText
import io.github.bakker.lyrion.core.ui.ColourUsage
import io.github.bakker.lyrion.core.ui.FontSize
import io.github.bakker.lyrion.core.ui.HomeButton
import io.github.bakker.lyrion.core.ui.HomeItem
import io.github.bakker.lyrion.core.ui.InterfaceSettings
import io.github.bakker.lyrion.core.ui.NowPlayingBar
import io.github.bakker.lyrion.core.ui.Screensaver
import io.github.bakker.lyrion.core.ui.ThemeColour
import io.github.bakker.lyrion.core.ui.UiTheme
import io.github.bakker.lyrion.core.ui.adjustVolume
import io.github.bakker.lyrion.core.ui.interfaceDefaults
import io.github.bakker.lyrion.core.ui.playerColours
import io.github.bakker.lyrion.core.ui.saveInterfaceDefaults
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InterfaceSettingsTest {
    private fun obj(text: String) = Json.parseToJsonElement(text).jsonObject

    @Test
    fun keepsEverySettingWhenStored() {
        val s = InterfaceSettings(
            allOptions = true, theme = UiTheme.Black, colourUsage = ColourUsage.PerPlayer, colour = ThemeColour.Red,
            colourToolbars = true, tinted = false, nowPlayingBar = NowPlayingBar.Thin, fontSize = FontSize.Large, volumeStep = 2,
            roundCovers = false, defaultBackdrops = false, showRating = true, homeButton = HomeButton.WhenWide, sortFavorites = true,
            browseBackdrop = false, browseTechInfo = true, browseContext = true, browseSearch = false,
            hiddenHome = setOf(HomeItem.Apps, HomeItem.Radio), disabledModes = setOf("myMusicYears"), groupMyMusic = false,
            nowPlayingTrackNumber = true, swipeTrack = true, swipeVolume = true, skipBack = 5, skipForward = 15, clock = false,
            nowPlayingBackdrop = false, nowPlayingFull = false, techInfo = true, nowPlayingContext = true, queueAutoScroll = false,
            queueTrackNumber = false, queueThreeLines = false, queueBackdrop = false, queueContext = true, queueAlbumStyle = true, infoBackdrop = false,
            screensaver = Screensaver.WebPage, screensaverUrl = "https://example.org", screensaverRefresh = 7,
            screensaverNowPlaying = true, drawerShortcuts = true,
        )
        assertEquals(s, InterfaceSettings.decode(s.encode()))
        assertEquals(InterfaceSettings(), InterfaceSettings.decode(null))
        assertEquals(InterfaceSettings(), InterfaceSettings.decode("not json"))
    }

    @Test
    fun readsWhatLmsMaterialSaved() {
        val s = InterfaceSettings().with(
            obj("""{"theme":"darker-colored","color":"teal","colorUsage":"0","techInfo":"true","mobileBar":1,"volumeStep":3,"hidden":["top:/apps","top:/ps"],"layout":"desktop"}"""),
        )
        assertEquals(UiTheme.Dark, s.theme)
        assertTrue(s.colourToolbars)
        assertEquals(ThemeColour.Teal, s.colour)
        assertEquals(ColourUsage.Standard, s.colourUsage)
        assertTrue(s.techInfo)
        assertEquals(NowPlayingBar.Thin, s.nowPlayingBar)
        // Not a step this app offers: keeps its own.
        assertEquals(5, s.volumeStep)
        assertEquals(setOf(HomeItem.Apps), s.hiddenHome)
    }

    @Test
    fun usesThePlayersColourOnlyWhenAsked() {
        val s = InterfaceSettings(colour = ThemeColour.Red)
        assertEquals(ThemeColour.Red, s.copy(colourUsage = ColourUsage.Standard).colourFor("blue"))
        assertEquals(ThemeColour.Blue, s.copy(colourUsage = ColourUsage.PerPlayer).colourFor("blue"))
        assertEquals(ThemeColour.Lyrion, s.copy(colourUsage = ColourUsage.PerPlayer).colourFor(null))
    }

    @Test
    fun volumeGoesToTheNextMultiple() {
        assertEquals(25, adjustVolume(21, up = true, step = 5))
        assertEquals(20, adjustVolume(23, up = false, step = 5))
        assertEquals(15, adjustVolume(21, up = false, step = 5))
        assertEquals(0, adjustVolume(4, up = false, step = 5))
        assertEquals(100, adjustVolume(98, up = true, step = 10))
        assertEquals(42, adjustVolume(41, up = true, step = 1))
        assertEquals(0, adjustVolume(0, up = false, step = 1))
    }

    @Test
    fun describesTracksLikeLmsMaterial() {
        assertEquals(
            "4608kbps VBR, 24bit, 96kHz, flc",
            TrackText.techInfo(obj("""{"bitrate":"4608kbps VBR","samplesize":"24","samplerate":"96000","type":"flc (FLAC)"}""")),
        )
        assertEquals("16bit, 44.1kHz, mp3", TrackText.techInfo(obj("""{"bitrate":"0","samplesize":16,"samplerate":44100,"type":"mp3"}""")))
        assertNull(TrackText.techInfo(obj("""{"title":"x"}""")))
        assertEquals("by Sade", TrackText.credits(obj("""{"artist":"Sade","composer":"Adu"}""")))
        assertEquals(
            "performed by LSO conducted by Rattle composed by Holst",
            TrackText.credits(obj("""{"artist":"LSO","band":"LSO","conductor":"Rattle","composer":"Holst","isClassical":1}""")),
        )
        assertEquals("Promise (1985)", TrackText.album(obj("""{"album":"Promise","year":"1985"}""")))
        assertEquals("Promise", TrackText.album(obj("""{"album":"Promise","year":"0"}""")))
    }

    @Test
    fun sharesDefaultsWithLmsMaterial() = runBlocking<Unit> {
        MockWebServer().use { server ->
            val stored = """{\"albumSort\":\"year\",\"layout\":\"mobile\",\"techInfo\":true}"""
            server.enqueue(MockResponse().setBody("""{"result":{"_p2":"$stored"}}"""))
            server.enqueue(MockResponse().setBody("""{"result":{"_p2":"$stored"}}"""))
            server.enqueue(MockResponse().setBody("""{"result":{}}"""))
            server.enqueue(MockResponse().setBody("""{"result":{"players":[{"id":"aa","color":"red"},{"id":"bb"}]}}"""))
            server.enqueue(MockResponse().setBody("""{"result":{"_p2":null}}"""))
            server.start()
            val client = LmsClient(ServerConfig(server.hostName, server.port))
            assertTrue(client.interfaceDefaults(InterfaceSettings())!!.techInfo)
            client.saveInterfaceDefaults(InterfaceSettings(theme = UiTheme.Black))
            server.takeRequest()
            server.takeRequest()
            val sent = obj(server.takeRequest().body.readUtf8())["params"]!!.jsonArray[1].jsonArray.map { it.jsonPrimitive.content }
            assertEquals(listOf("pref", "plugin.material-skin:defaults"), sent.take(2))
            val saved = obj(sent[2])
            // What only lms-material knows stays.
            assertEquals("year", saved["albumSort"]!!.jsonPrimitive.content)
            assertEquals("black", saved["theme"]!!.jsonPrimitive.content)
            assertFalse(saved["techInfo"]!!.jsonPrimitive.content.toBoolean())
            assertEquals(mapOf("aa" to "red"), client.playerColours())
            assertNull(client.interfaceDefaults(InterfaceSettings()))
        }
    }
}
