package dev.badgeassistant.live

import dev.badgeassistant.listen.LiveMode
import dev.badgeassistant.memory.InMemoryRepo
import dev.badgeassistant.memory.Speaker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class LiveControllerRecordingTest {
    private val brain = FakeTextBrain()
    private val vibrations = mutableListOf<Int>()
    private var free = Long.MAX_VALUE
    private var ids = 0

    private fun TestScope.controller(repo: InMemoryRepo, maxMs: Long = 3 * 3_600_000L): Triple<LiveController, FakeRecorder, FakeVoice> {
        val rec = FakeRecorder { testScheduler.currentTime }
        val voice = FakeVoice()
        val c = LiveController(
            rec, repo, brain, voice, QueueEars(),
            CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob()),
            now = { testScheduler.currentTime }, newId = { "id${ids++}" },
            recordingsDir = File("build/tmp/rec"), vibrate = { vibrations += it }, freeBytes = { free }, maxRecordingMs = maxMs,
        )
        return Triple(c, rec, voice)
    }

    private val summary = """{"title":"Zero Trust keynote","summary":"Why zero trust","keyPoints":["never trust, always verify"],"takeaways":["start with identity"]}"""

    @Test fun recordsUntilSpokenStop() = runTest {
        val repo = InMemoryRepo()
        val (c, rec, voice) = controller(repo)
        brain.replies += summary
        val job = launch { c.record() }
        runCurrent()
        assertEquals(LiveMode.TALK, rec.started?.first)
        assertTrue(rec.started?.second?.name.orEmpty().endsWith(".aac"))
        rec.say(Speaker.TALK, "welcome to the keynote"); advanceTimeBy(2_000)
        rec.say(Speaker.TALK, "zero trust is a journey"); advanceTimeBy(2_000)
        rec.say(Speaker.TALK, "lily stop recording"); advanceTimeBy(2_000)
        advanceUntilIdle(); job.join()
        val r = repo.memory.value.recordings.single()
        assertEquals(2, r.raw.size)
        assertEquals("Zero Trust keynote", r.title)
        assertEquals(listOf("never trust, always verify"), r.keyPoints)
        assertFalse(r.pendingSummary)
        assertEquals(listOf(1, 2), vibrations)
        assertTrue(voice.spoken.isEmpty())
    }

    @Test fun lastTurnAtStopIsKeptInRecording() = runTest {
        val repo = InMemoryRepo()
        val (c, rec, _) = controller(repo)
        val job = launch { c.record() }
        runCurrent()
        rec.tail += dev.badgeassistant.memory.Segment(Speaker.TALK, "and finally, questions", 0, 1)
        c.stop(); advanceUntilIdle(); job.join()
        assertEquals(listOf("and finally, questions"), repo.memory.value.recordings.single().raw.map { it.text })
    }

    @Test fun micFailureEndsRecording() = runTest {
        val repo = InMemoryRepo()
        val (c, rec, _) = controller(repo)
        val job = launch { c.record() }
        runCurrent()
        rec.failed.value = "phone mic unavailable"
        advanceTimeBy(3_000); advanceUntilIdle()
        assertTrue(job.isCompleted)
    }

    // Device, 2026-12-01: a pause after "LiLi" made two lines, "Lily" and "Stop recording."
    @Test fun stopSplitAcrossTwoLinesStillStops() = runTest {
        val repo = InMemoryRepo()
        val (c, rec, _) = controller(repo)
        val job = launch { c.record() }
        runCurrent()
        rec.say(Speaker.TALK, "thank you everyone"); advanceTimeBy(2_000)
        rec.say(Speaker.TALK, "Lily", lengthMs = 500); advanceTimeBy(2_000)
        rec.say(Speaker.TALK, "Stop recording."); advanceTimeBy(2_000)
        advanceUntilIdle()
        assertTrue(job.isCompleted)
        assertEquals(listOf("thank you everyone"), repo.memory.value.recordings.single().raw.map { it.text })
    }

    @Test fun presenterSayingStopRecordingDoesNotStop() = runTest {
        val repo = InMemoryRepo()
        val (c, rec, _) = controller(repo)
        val job = launch { c.record() }
        runCurrent()
        rec.say(Speaker.TALK, "now we stop recording the demo"); advanceTimeBy(2_000)
        rec.say(Speaker.TALK, "and here is the next slide"); advanceTimeBy(2_000)
        assertFalse(job.isCompleted)
        c.stop(); advanceUntilIdle(); job.join()
        assertEquals(2, repo.memory.value.recordings.single().raw.size)
    }

    @Test fun noSilenceTimeout() = runTest {
        val repo = InMemoryRepo()
        val (c, _, _) = controller(repo)
        val job = launch { c.record() }
        runCurrent()
        advanceTimeBy(10 * 60_000L)
        assertFalse(job.isCompleted)
        c.stop(); advanceUntilIdle(); job.join()
    }

    @Test fun stopsAtMaxLength() = runTest {
        val repo = InMemoryRepo()
        val (c, rec, _) = controller(repo, maxMs = 60_000)
        val job = launch { c.record() }
        runCurrent()
        advanceTimeBy(61_000); advanceUntilIdle()
        assertTrue(job.isCompleted)
        assertTrue(rec.stopped)
        assertEquals(1, repo.memory.value.recordings.size)
    }

    @Test fun stopsOnLowStorage() = runTest {
        val repo = InMemoryRepo()
        val (c, _, _) = controller(repo)
        val job = launch { c.record() }
        runCurrent()
        free = 100L * 1024 * 1024
        advanceTimeBy(61_000); advanceUntilIdle()
        assertTrue(job.isCompleted)
        assertEquals(1, repo.memory.value.recordings.size)
    }

    @Test fun summaryFailureKeepsPending() = runTest {
        val repo = InMemoryRepo()
        val (c, rec, _) = controller(repo)
        brain.replies += null
        val job = launch { c.record() }
        runCurrent()
        rec.say(Speaker.TALK, "welcome"); advanceTimeBy(2_000)
        c.stop(); advanceUntilIdle(); job.join()
        val r = repo.memory.value.recordings.single()
        assertEquals(1, r.raw.size)
        assertTrue(r.pendingSummary)
        assertTrue(r.title.startsWith("Recording "))
        brain.replies += summary
        c.retryPending()
        assertFalse(repo.memory.value.recordings.single().pendingSummary)
    }
}
