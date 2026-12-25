package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.stream.StreamClock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Test

class StreamClockTest {
    private val clock = StreamClock()
    private val output = Any()

    /** The position when [output] had played [played] at [at], read at [now]. */
    private fun position(
        played: Duration,
        at: Duration,
        now: Duration = at,
        player: Duration = Duration.ZERO,
        output: Any = this.output,
    ) = clock.position(
        output, played.inWholeMilliseconds * RATE / 1000, at.inWholeNanoseconds, RATE, 0, player, now.inWholeNanoseconds,
    )

    private fun assertPosition(expected: Duration, actual: Duration) =
        assertEquals(expected.inWholeMilliseconds.toDouble(), actual.inWholeMilliseconds.toDouble(), 2.0)

    private fun playing(isPlaying: Boolean, at: Duration) = clock.onPlayingChanged(isPlaying, at.inWholeNanoseconds)

    @Test
    fun `first stream counts from the start of the output`() {
        playing(true, 0.seconds)
        assertPosition(30.5.seconds, position(played = 30.seconds, at = 30.seconds, now = 30.5.seconds))
    }

    @Test
    fun `a gapless next track starts at zero again`() {
        playing(true, 0.seconds)
        assertPosition(4.minutes, position(played = 4.minutes, at = 4.minutes))
        clock.onNextStream()
        val start = 4.minutes + 100.milliseconds
        assertPosition(100.milliseconds, position(played = start, at = start, player = 100.milliseconds))
        // A minute in, the output has played five minutes, but the track is at one.
        assertPosition(1.minutes, position(played = 5.minutes, at = 5.minutes, player = 1.minutes))
        // And the track after that.
        clock.onNextStream()
        assertPosition(Duration.ZERO, position(played = 7.minutes, at = 7.minutes))
        assertPosition(20.seconds, position(played = 7.minutes + 20.seconds, at = 7.minutes + 20.seconds))
    }

    @Test
    fun `a next track on an output of its own starts at zero`() {
        playing(true, 0.seconds)
        clock.onNextStream()
        // Read just before the new output is there.
        position(played = 4.minutes, at = 4.minutes)
        assertPosition(10.seconds, position(played = 10.seconds, at = 250.seconds, output = Any()))
    }

    @Test
    fun `the position stands still during a call and goes on after it`() {
        playing(true, 0.seconds)
        playing(false, 60.seconds)
        assertPosition(60.seconds, position(played = 60.seconds, at = 60.seconds, now = 10.minutes))
        playing(true, 10.minutes)
        // The output still gives its reading from before the call at first.
        assertPosition(60.2.seconds, position(played = 60.seconds, at = 60.seconds, now = 10.minutes + 200.milliseconds))
        assertPosition(65.seconds, position(played = 65.seconds, at = 10.minutes + 5.seconds))
    }

    @Test
    fun `stopping forgets a track change that was not read yet`() {
        playing(true, 0.seconds)
        clock.onNextStream()
        clock.onStopped()
        assertPosition(5.seconds, position(played = 5.seconds, at = 5.seconds, player = 90.seconds))
    }

    private companion object {
        const val RATE = 44_100
    }
}
