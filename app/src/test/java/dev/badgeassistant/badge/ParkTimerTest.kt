package dev.badgeassistant.badge

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ParkTimerTest {
    private val parked = MutableStateFlow(false)
    private val minutes = MutableStateFlow(2)
    private val unparks = mutableListOf<String>()
    private fun unpark(why: String) { unparks += why; parked.value = false }

    @Test fun unparksAfterTimeout() = runTest {
        val job = launchParkTimer(parked, minutes, ::unpark)
        runCurrent()
        parked.value = true
        advanceTimeBy(119_000); runCurrent()
        assertTrue(unparks.isEmpty())
        advanceTimeBy(2_000); runCurrent()
        assertEquals(listOf("return-to-avatar timer"), unparks)
        job.cancel()
    }

    @Test fun offNeverUnparks() = runTest {
        minutes.value = 0
        val job = launchParkTimer(parked, minutes, ::unpark)
        parked.value = true
        advanceTimeBy(60 * 60_000); runCurrent()
        assertTrue(unparks.isEmpty())
        job.cancel()
    }

    @Test fun unparkingEarlyCancelsTimer() = runTest {
        val job = launchParkTimer(parked, minutes, ::unpark)
        parked.value = true; runCurrent()
        advanceTimeBy(60_000)
        parked.value = false; runCurrent() // owner tapped "Show avatar"
        advanceTimeBy(5 * 60_000); runCurrent()
        assertTrue(unparks.isEmpty())
        job.cancel()
    }

    @Test fun eachParkStartsAFreshTimer() = runTest {
        val job = launchParkTimer(parked, minutes, ::unpark)
        parked.value = true; runCurrent()
        advanceTimeBy(90_000)
        parked.value = false; runCurrent()
        parked.value = true; runCurrent()
        advanceTimeBy(90_000); runCurrent()
        assertTrue(unparks.isEmpty()) // 90 s into the second park
        advanceTimeBy(31_000); runCurrent()
        assertEquals(1, unparks.size)
        job.cancel()
    }

    @Test fun changingTheSettingWhileParkedRestartsWithNewTime() = runTest {
        val job = launchParkTimer(parked, minutes, ::unpark)
        parked.value = true; runCurrent()
        advanceTimeBy(30_000)
        minutes.value = 1; runCurrent()
        advanceTimeBy(59_000); runCurrent()
        assertTrue(unparks.isEmpty())
        advanceTimeBy(2_000); runCurrent()
        assertEquals(1, unparks.size)
        job.cancel()
    }
}
