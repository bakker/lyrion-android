package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.remote.Routing
import io.github.bakker.lyrion.core.remote.TailscaleStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteAccessTest {
    @Test
    fun parsesRunningStatusWithPeers() {
        val json = """
            {"state":"Running","tailnet":"bart.example","self":{"name":"lyrion-s23","dnsName":"lyrion-s23.tail1.ts.net.","ips":["100.101.1.2","fd7a::2"],"os":"android","online":true},
             "peers":[{"name":"zz","dnsName":"zz.tail1.ts.net","ips":["fd7a::9","100.64.0.9"],"os":"linux","online":false},
                      {"name":"M910q","dnsName":"m910q.tail1.ts.net","ips":["100.64.0.5"],"os":"linux","online":true}]}
        """.trimIndent()
        val s = TailscaleStatus.parse(json)
        assertEquals(TailscaleStatus.State.Running, s.state)
        assertEquals("bart.example", s.tailnet)
        assertEquals("100.101.1.2", s.self?.address)
        assertEquals(listOf("m910q", "zz"), s.serverCandidates.map { it.label })
        assertEquals("100.64.0.9", s.peers[0].address)
        assertNull(s.authUrl)
    }

    @Test
    fun parsesLoginAndOffStates() {
        val login = TailscaleStatus.parse("""{"state":"NeedsLogin","authUrl":"https://login.tailscale.com/a/abc","peers":[]}""")
        assertEquals(TailscaleStatus.State.NeedsLogin, login.state)
        assertEquals("https://login.tailscale.com/a/abc", login.authUrl)
        assertEquals(TailscaleStatus.State.Off, TailscaleStatus.parse("""{"state":"Off","peers":[]}""").state)
        assertEquals(TailscaleStatus.State.Starting, TailscaleStatus.parse("""{"state":"NoState","peers":[]}""").state)
    }

    @Test
    fun findsServerStreams() {
        val hosts = setOf("127.0.0.1", "100.64.0.5", "m910q")
        assertEquals(9000, Routing.serverPortOf("http://127.0.0.1:9000/stream.mp3?player=02:aa", hosts))
        assertEquals(9000, Routing.serverPortOf("http://M910Q:9000/stream.mp3", hosts))
        assertEquals(80, Routing.serverPortOf("http://100.64.0.5/stream.mp3", hosts))
        assertNull(Routing.serverPortOf("http://radio.example.com/live.mp3", hosts))
        assertNull(Routing.serverPortOf("https://127.0.0.1:9000/x", hosts))
        assertEquals(9000, Routing.serverPortOf("http://[fd7a::5]:9000/stream.mp3", setOf("fd7a::5")))
    }

    @Test
    fun rewritesAuthority() {
        assertEquals(
            "http://127.0.0.1:41234/stream.mp3?player=02:aa:bb",
            Routing.withAuthority("http://127.0.0.1:9000/stream.mp3?player=02:aa:bb", "127.0.0.1", 41234),
        )
        assertEquals("http://127.0.0.1:5", Routing.withAuthority("http://host:9000", "127.0.0.1", 5))
        assertEquals("[fd7a::1]:9000", Routing.hostPort("fd7a::1", 9000))
        assertEquals("m910q:3483", Routing.hostPort("m910q", 3483))
    }
}
