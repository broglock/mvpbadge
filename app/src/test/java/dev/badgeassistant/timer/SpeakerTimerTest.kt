package dev.badgeassistant.timer

import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeakerTimerTest {
    private val min = 60_000L
    private val sec = 1_000L

    /** The view when [left] remains on a running timer of [total]. */
    private fun at(total: Long, left: Long) = SpeakerTimer(total, 0).view(total - left)

    @Test fun colourThresholdsLong() {
        val t = 20 * min
        assertEquals(Phase.GREEN, at(t, 5 * min + sec).phase)
        assertEquals(Phase.AMBER, at(t, 5 * min).phase)
        assertEquals(Phase.AMBER, at(t, 1 * min + sec).phase)
        assertEquals(Phase.RED, at(t, 1 * min).phase)
    }

    @Test fun colourThresholdsShort() {
        for (t in listOf(10 * min, 5 * min)) {
            assertEquals(Phase.GREEN, at(t, 2 * min + sec).phase)
            assertEquals(Phase.AMBER, at(t, 2 * min).phase)
            assertEquals(Phase.AMBER, at(t, 31 * sec).phase)
            assertEquals(Phase.RED, at(t, 30 * sec).phase)
        }
    }

    @Test fun timesUpThenOverrun() {
        val timer = SpeakerTimer(min, 0)
        assertEquals(Phase.TIMES_UP, timer.view(min).phase)
        assertEquals(Phase.TIMES_UP, timer.view(min + 2 * sec).phase)
        val v = timer.view(min + 4 * sec)
        assertEquals(Phase.OVERRUN, v.phase)
        assertEquals(4 * sec, v.overrunMs)
        assertEquals(0L, v.remainingMs)
    }

    @Test fun pausesAreExact() {
        val timer = SpeakerTimer(2 * min, 0)
        timer.pause(1 * min)
        assertTrue(timer.view(5 * min).paused)
        assertEquals(1 * min, timer.view(5 * min).remainingMs)
        timer.resume(11 * min)                         // 10 min paused
        assertEquals(30 * sec, timer.view(11 * min + 30 * sec).remainingMs)
        timer.pause(11 * min + 50 * sec)               // 10 s left
        timer.toggle(13 * min)                         // resume after 70 s more paused
        val v = timer.view(13 * min + 25 * sec)        // 25 s of running since: 15 s over
        assertEquals(15 * sec, v.overrunMs)
        assertFalse(v.paused)
    }

    @Test fun autoStopsFiveMinutesAfterZero() {
        val timer = SpeakerTimer(min, 0)
        assertFalse(timer.view(min + 5 * min - sec).finished)
        assertTrue(timer.view(min + 5 * min).finished)
        val paused = SpeakerTimer(min, 0).apply { pause(2 * min) }
        assertFalse(paused.view(60 * min).finished) // paused time doesn't count
    }

    @Test fun vibratesOncePerPhaseChange() = runTest {
        val pulses = mutableListOf<Int>()
        val c = TimerController(backgroundScope, { pulses += it }, now = { testScheduler.currentTime })
        c.start(5)
        runCurrent()
        advanceTimeBy(3 * min + sec)   // 1:59 left: amber
        advanceTimeBy(90 * sec)        // 0:29 left: red
        advanceTimeBy(30 * sec)        // time's up
        advanceTimeBy(10 * sec)
        assertEquals(listOf(1, 2, 3), pulses)
    }

    @Test fun stopsItselfAfterTheOverrun() = runTest {
        val c = TimerController(backgroundScope, {}, now = { testScheduler.currentTime })
        c.start(1)
        runCurrent()
        advanceTimeBy(6 * min + sec)
        assertNull(c.timer.value)
    }

    @Test fun minutesOutOfRangeAreIgnored() = runTest {
        val c = TimerController(backgroundScope, {}, now = { testScheduler.currentTime })
        c.start(0); assertNull(c.timer.value)
        c.start(121); assertNull(c.timer.value)
    }
}
