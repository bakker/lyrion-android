package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.rpc.Alarm
import io.github.bakker.lyrion.core.rpc.LmsClient
import io.github.bakker.lyrion.core.rpc.PlayerSettingsParser
import io.github.bakker.lyrion.core.rpc.SettingChoice
import io.github.bakker.lyrion.core.rpc.playerSettings
import io.github.bakker.lyrion.core.rpc.saveAlarm
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerSettingsTest {
    private fun params(req: RecordedRequest): List<String> =
        Json.parseToJsonElement(req.body.readUtf8()).jsonObject["params"]!!.jsonArray[1].jsonArray.map { it.jsonPrimitive.content }

    @Test
    fun readsAllSettings() = runBlocking {
        val sent = java.util.Collections.synchronizedList(mutableListOf<List<String>>())
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val p = params(request)
                sent += p
                val result = when {
                    p[0] == "name" -> """{"_value":"Kitchen"}"""
                    p[0] == "playerpref" -> when (p[1]) {
                        "transitionType" -> """{"_p2":"1"}"""
                        "transitionSmart" -> """{"_p2":1}"""
                        "replayGainMode" -> """{"_p2":"3"}"""
                        "alarmsEnabled" -> """{"_p2":"1"}"""
                        "alarmSnoozeSeconds" -> """{"_p2":"540"}"""
                        "libraryId" -> """{"_p2":"abc"}"""
                        else -> "{}"
                    }
                    p[0] == "dontstopthemusicsetting" -> """{"item_loop":[
                        {"text":"Disabled","radio":0,"actions":{"do":{"cmd":["playerpref","plugin.dontstopthemusic:provider",0]}}},
                        {"text":"Bliss","radio":1,"actions":{"do":{"cmd":["playerpref","plugin.dontstopthemusic:provider","BLISS"]}}}]}"""
                    p[0] == "libraries" -> """{"folder_loop":[{"id":"abc","name":"Lossless"}]}"""
                    p[0] == "alarms" -> """{"alarms_loop":[{"id":"a1","time":"25200","dow":"1,2,3,4,5","enabled":"1","repeat":"1","volume":"50"}]}"""
                    p[0] == "sleep" -> """{"_sleep":"0"}"""
                    p[0] == "sync" -> """{"_sync":"00:04:20:aa:bb:cc"}"""
                    else -> "{}"
                }
                return MockResponse().setBody("""{"result":$result}""")
            }
        }
        server.start()
        try {
            val s = LmsClient(ServerConfig(server.hostName, server.port)).playerSettings("p1")
            assertEquals("Kitchen", s.name)
            assertEquals(1, s.transitionType)
            assertTrue(s.smartCrossfade)
            assertEquals(3, s.replayGainMode)
            assertEquals("BLISS", s.dstmProvider)
            assertEquals(listOf("0", "BLISS"), s.dstmChoices.map { it.key })
            assertTrue(s.alarmsEnabled)
            assertEquals(9, s.alarmSnoozeMinutes)
            assertEquals(listOf(SettingChoice("", "All"), SettingChoice("abc", "Lossless")), s.libraries)
            assertEquals("abc", s.libraryId)
            assertEquals(Alarm("a1", 25200, setOf(1, 2, 3, 4, 5), true, true, 50), s.alarms.single())
            assertEquals(listOf("00:04:20:aa:bb:cc"), s.syncedWith)
            assertTrue(sent.any { it == listOf("alarms", "0", "100", "filter:all") })
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun savesAlarmsAndParsesEdgeCases() = runBlocking {
        val server = MockWebServer().apply { enqueue(MockResponse().setBody("""{"result":{}}""")); start() }
        try {
            LmsClient(ServerConfig(server.hostName, server.port)).saveAlarm("p1", Alarm("", 3600, setOf(6, 0), true, true, null))
            assertEquals(
                listOf("alarm", "add", "enabled:1", "time:3600", "dow:0,6", "repeat:1"),
                params(server.takeRequest()),
            )
        } finally {
            server.shutdown()
        }
        assertEquals(emptyList<String>(), PlayerSettingsParser.parseSync("-"))
        assertFalse(PlayerSettingsParser.parseAlarms(kotlinx.serialization.json.buildJsonObject { }).any())
    }
}
