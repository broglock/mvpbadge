package dev.badgeassistant.live

import dev.badgeassistant.core.Persona
import dev.badgeassistant.listen.LiveMode
import dev.badgeassistant.memory.InMemoryRepo
import dev.badgeassistant.memory.Meeting
import dev.badgeassistant.memory.Memory
import dev.badgeassistant.memory.Person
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class LiveControllerMeetingTest {
    private val brain = FakeTextBrain()
    private var ids = 0

    private fun TestScope.controller(repo: InMemoryRepo, ears: QueueEars, voice: FakeVoice = FakeVoice(), recorder: FakeRecorder? = null) =
        (recorder ?: FakeRecorder { testScheduler.currentTime }).let { rec ->
            Triple(
                LiveController(
                    rec, repo, brain, voice, ears,
                    CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob()),
                    now = { testScheduler.currentTime }, newId = { "id${ids++}" },
                    recordingsDir = File("build/tmp/rec"),
                ),
                rec, voice,
            )
        }

    private fun john(id: String, detail: String, lastMet: Long, note: String = "") =
        Person(id, "John", detail, note, "", 0, lastMet, listOf(Meeting("old$id", lastMet - 1, lastMet, emptyList(), pendingSummary = false)))

    @Test fun newPersonGreetedAndSaved() = runTest {
        val repo = InMemoryRepo()
        val (c, rec, voice) = controller(repo, QueueEars())
        brain.replies += GOOD_SUMMARY
        val job = launch { c.meet(Persona.LILI, "John") }
        runCurrent()
        assertEquals(LiveMode.MEETING, rec.started?.first)
        rec.say(Speaker.OWNER, "hi I'm David"); advanceTimeBy(3_000)
        rec.say(Speaker.OTHER, "I'm John from Contoso"); advanceTimeBy(3_000)
        rec.say(Speaker.OWNER, "nice meeting you John"); advanceTimeBy(3_000)
        advanceUntilIdle(); job.join()
        assertTrue(voice.spoken.first().startsWith("Hi John, nice to meet you"))
        val p = repo.memory.value.people.single()
        assertEquals("John", p.name)
        assertEquals("Contoso", p.detail)
        assertEquals("Works at Contoso", p.note)
        val m = p.meetings.single()
        assertEquals(3, m.raw.size)
        assertFalse(m.pendingSummary)
        assertTrue(rec.stopped)
        assertNull(c.live.value)
    }

    @Test fun sameNameAsksEachCandidateAndNeverMerges() = runTest {
        val repo = InMemoryRepo(Memory(people = listOf(john("a", "Contoso", 200), john("b", "Fabrikam", 100))))
        val (c, rec, voice) = controller(repo, QueueEars("no", "no"))
        brain.replies += GOOD_SUMMARY
        val job = launch { c.meet(Persona.LILI, "John") }
        runCurrent(); advanceTimeBy(1_000)
        c.stop(); advanceUntilIdle(); job.join()
        assertEquals("Is this John from Contoso?", voice.spoken[0])
        assertEquals("Is this John from Fabrikam?", voice.spoken[1])
        assertEquals(3, repo.memory.value.people.count { it.name == "John" })
    }

    @Test fun sameNameYesPicksThatPerson() = runTest {
        val repo = InMemoryRepo(Memory(people = listOf(john("a", "Contoso", 200), john("b", "Fabrikam", 100))))
        val (c, _, _) = controller(repo, QueueEars("no", "yes"))
        brain.replies += "Hi John, good to see you."
        brain.replies += GOOD_SUMMARY
        val job = launch { c.meet(Persona.LILI, "John") }
        runCurrent(); advanceTimeBy(1_000)
        c.stop(); advanceUntilIdle(); job.join()
        val people = repo.memory.value.people
        assertEquals(2, people.size)
        assertEquals(2, people.single { it.id == "b" }.meetings.size)
        assertEquals(1, people.single { it.id == "a" }.meetings.size)
    }

    @Test fun unclearAnswerAskedOnceMoreThenNew() = runTest {
        val repo = InMemoryRepo(Memory(people = listOf(john("a", "Contoso", 200))))
        val ears = QueueEars("", "")
        val (c, _, voice) = controller(repo, ears)
        val job = launch { c.meet(Persona.LILI, "John") }
        runCurrent(); advanceTimeBy(1_000)
        c.stop(); advanceUntilIdle(); job.join()
        assertEquals(2, voice.spoken.count { it == "Is this John from Contoso?" })
        assertEquals(2, repo.memory.value.people.size)
    }

    @Test fun knownPersonOpeningUsesBrain() = runTest {
        val repo = InMemoryRepo(Memory(people = listOf(john("a", "Contoso", 200, note = "Rolling out Sentinel"))))
        val (c, _, voice) = controller(repo, QueueEars("yes"))
        brain.replies += "John! It's been a while."
        val job = launch { c.meet(Persona.LILI, "John") }
        runCurrent(); advanceTimeBy(1_000)
        c.stop(); advanceUntilIdle(); job.join()
        assertEquals("John! It's been a while.", voice.spoken[1])
    }

    @Test fun summaryFailureKeepsRawAndPending() = runTest {
        val repo = InMemoryRepo()
        val (c, rec, _) = controller(repo, QueueEars())
        brain.replies += null
        val job = launch { c.meet(Persona.LILI, "John") }
        runCurrent()
        rec.say(Speaker.OTHER, "I'm John"); advanceTimeBy(2_000)
        c.stop(); advanceUntilIdle(); job.join()
        val m = repo.memory.value.people.single().meetings.single()
        assertEquals(1, m.raw.size)
        assertTrue(m.pendingSummary)
        brain.replies += GOOD_SUMMARY
        c.retryPending()
        assertFalse(repo.memory.value.people.single().meetings.single().pendingSummary)
    }

    @Test fun rawSavedAsSegmentsArrive() = runTest {
        val repo = InMemoryRepo()
        val (c, rec, _) = controller(repo, QueueEars())
        val job = launch { c.meet(Persona.LILI, "John") }
        runCurrent()
        rec.say(Speaker.OWNER, "one"); advanceTimeBy(2_000)
        rec.say(Speaker.OTHER, "two"); advanceTimeBy(2_000)
        assertEquals(2, repo.memory.value.people.single().meetings.single().raw.size)
        c.stop(); advanceUntilIdle(); job.join()
    }

    @Test fun stopButtonEndsAndSaves() = runTest {
        val repo = InMemoryRepo()
        val (c, rec, _) = controller(repo, QueueEars())
        val job = launch { c.meet(Persona.LILI, "John") }
        runCurrent()
        rec.say(Speaker.OTHER, "hello"); advanceTimeBy(2_000)
        assertEquals("John", c.live.value?.title)
        c.stop(); advanceUntilIdle(); job.join()
        assertTrue(rec.stopped)
        assertEquals(1, repo.memory.value.people.single().meetings.single().raw.size)
        assertNull(c.live.value)
    }

    @Test fun endsAfterLongSilence() = runTest {
        val repo = InMemoryRepo()
        val (c, rec, _) = controller(repo, QueueEars())
        val job = launch { c.meet(Persona.LILI, "John") }
        runCurrent()
        rec.say(Speaker.OTHER, "hello"); advanceTimeBy(2_000)
        advanceTimeBy(95_000); advanceUntilIdle()
        assertTrue(job.isCompleted)
        assertTrue(rec.stopped)
    }

    @Test fun atMostTwoQuestions() = runTest {
        val repo = InMemoryRepo()
        val (c, rec, voice) = controller(repo, QueueEars())
        repeat(3) { brain.replies += "What are you working on?" }
        val job = launch { c.meet(Persona.LILI, "John") }
        runCurrent()
        // talk for 70 s, then three separate long pauses each followed by more talk
        repeat(35) { rec.say(Speaker.OTHER, "talking $it"); advanceTimeBy(2_000) }
        repeat(3) {
            advanceTimeBy(12_000)
            rec.say(Speaker.OTHER, "more"); advanceTimeBy(2_000)
        }
        c.stop(); advanceUntilIdle(); job.join()
        assertEquals(1 + 2, voice.spoken.size) // opening + exactly two questions
    }

    @Test fun cancelledMeetingStopsRecorderAndKeepsRaw() = runTest {
        val repo = InMemoryRepo()
        val (c, rec, _) = controller(repo, QueueEars())
        val job = launch { c.meet(Persona.LILI, "John") }
        runCurrent()
        rec.say(Speaker.OTHER, "hello"); advanceTimeBy(2_000)
        job.cancel(); advanceUntilIdle()
        assertTrue(rec.stopped)
        assertNull(c.live.value)
        val m = repo.memory.value.people.single().meetings.single()
        assertEquals(1, m.raw.size)
        assertTrue(m.pendingSummary)
    }

    @Test fun ownVoiceIsLeftOutOfTheTranscript() = runTest {
        val repo = InMemoryRepo()
        val voice = FakeVoice(speakMs = 4_000)
        val (c, rec, _) = controller(repo, QueueEars(), voice = voice)
        val job = launch { c.meet(Persona.LILI, "John") }
        runCurrent()
        advanceTimeBy(3_000)
        rec.say(Speaker.OTHER, "Hi John nice to meet you", lengthMs = 2_500) // the badge's own greeting, heard by the phone
        advanceTimeBy(3_000)
        rec.say(Speaker.OTHER, "thanks, I'm John"); advanceTimeBy(2_000)
        c.stop(); advanceUntilIdle(); job.join()
        assertEquals(listOf("thanks, I'm John"), repo.memory.value.people.single().meetings.single().raw.map { it.text })
    }
}
