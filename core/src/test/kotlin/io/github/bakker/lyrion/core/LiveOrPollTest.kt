package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.comet.liveOrPoll
import java.io.IOException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class LiveOrPollTest {
    @Test
    fun passesLiveValuesThroughWithoutPolling() = runTest {
        var polls = 0
        val out = liveOrPoll(live = { flow { emit("a"); emit("b"); awaitCancellation() } }, poll = { polls++; "p" }).take(2).toList()
        assertEquals(listOf("a", "b"), out)
        assertEquals(0, polls)
    }

    @Test
    fun pollsWhileLiveIsDownThenRetriesLive() = runTest {
        var attempts = 0
        val downs = mutableListOf<String?>()
        val out = liveOrPoll(
            live = {
                flow {
                    attempts++
                    if (attempts == 1) throw IOException("refused")
                    emit("live")
                    awaitCancellation() // a healthy live stream stays open
                }
            },
            poll = { "poll" },
            pollMillis = 1_000,
            minBackoffMillis = 3_000,
            onLiveDown = { downs += it?.message },
        ).take(4).toList()
        // Three polls during the 3 s backoff, then the second live attempt succeeds.
        assertEquals(listOf("poll", "poll", "poll", "live"), out)
        assertEquals(listOf<String?>("refused"), downs)
    }

    @Test
    fun failedPollsAreSkipped() = runTest {
        var n = 0
        val out = liveOrPoll(
            live = { flow<Int> { throw IOException("down") } },
            poll = { n++; if (n % 2 == 0) n else null },
        ).take(2).toList()
        assertEquals(listOf(2, 4), out)
    }
}
