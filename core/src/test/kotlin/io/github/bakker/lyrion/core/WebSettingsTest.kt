package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.rpc.WebSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSettingsTest {
    private val server = ServerConfig(host = "lms.local", port = 9000)

    @Test
    fun serverSettingsUseMaterialSkinFirst() {
        val (primary, fallback) = WebSettings.urls(server, null)
        assertEquals("http://lms.local:9000/material/settings/server/basic.html", primary)
        assertEquals("http://lms.local:9000/Classic/settings/server/basic.html", fallback)
        assertTrue(WebSettings.isMaterial(primary))
        assertFalse(WebSettings.isMaterial(fallback))
    }

    @Test
    fun playerSettingsNameThePlayer() {
        val (primary, fallback) = WebSettings.urls(server, "aa:bb:cc:dd:ee:ff")
        val query = "?player=aa%3Abb%3Acc%3Add%3Aee%3Aff&playerid=aa%3Abb%3Acc%3Add%3Aee%3Aff"
        assertEquals("http://lms.local:9000/material/settings/player/basic.html$query", primary)
        assertEquals("http://lms.local:9000/Classic/settings/player/basic.html$query", fallback)
    }
}
