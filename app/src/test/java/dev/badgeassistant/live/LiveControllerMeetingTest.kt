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

    // C2: the turn still being transcribed when Stop is pressed is kept
    @Test fun lastTurnAtStopIsKept() = runTest {
        val repo = InMemoryRepo()
        val (c, rec, _) = controller(repo, QueueEars())
        val job = launch { c.meet(Persona.LILI, "John") }
        runCurrent()
        rec.say(Speaker.OTHER, "hello"); advanceTimeBy(2_000)
        rec.tail += dev.badgeassistant.memory.Segment(Speaker.OTHER, "and one more thing", 0, 1)
        c.stop(); advanceUntilIdle(); job.join()
        assertEquals(listOf("hello", "and one more thing"), repo.memory.value.people.single().meetings.single().raw.map { it.text })
    }

    @Test fun lastTurnKeptWhenCancelled() = runTest {
        val repo = InMemoryRepo()
        val (c, rec, _) = controller(repo, QueueEars())
        val job = launch { c.meet(Persona.LILI, "John") }
        runCurrent()
        rec.tail += dev.badgeassistant.memory.Segment(Speaker.OTHER, "mid sentence", 0, 1)
        job.cancel(); advanceUntilIdle()
        assertEquals(listOf("mid sentence"), repo.memory.value.people.single().meetings.single().raw.map { it.text })
    }

    // I1: a dead mic ends the session instead of recording nothing
    @Test fun micFailureEndsMeeting() = runTest {
        val repo = InMemoryRepo()
        val (c, rec, _) = controller(repo, QueueEars())
        val job = launch { c.meet(Persona.LILI, "John") }
        runCurrent()
        rec.failed.value = "phone mic unavailable"
        advanceTimeBy(3_000); advanceUntilIdle()
        assertTrue(job.isCompleted)
        assertTrue(rec.stopped)
    }

    // I5: Stop while Claude is slow ends the meeting and the badge does not speak afterwards
    @Test fun stopDuringSlowOpeningSpeaksNothing() = runTest {
        val repo = InMemoryRepo(Memory(people = listOf(john("a", "Contoso", 200, note = "x"))))
        val (c, rec, voice) = controller(repo, QueueEars("yes"))
        brain.gate = kotlinx.coroutines.CompletableDeferred()
        val job = launch { c.meet(Persona.LILI, "John") }
        runCurrent(); advanceTimeBy(1_000)
        c.stop()
        advanceTimeBy(20_000); advanceUntilIdle()
        assertTrue(job.isCompleted)
        assertEquals(listOf("Is this John from Contoso?"), voice.spoken)
        assertTrue(rec.stopped)
    }

    // I6: with no badge every line is UNCLEAR; a goodbye there still ends the meeting
    @Test fun goodbyeInUnclearSegmentEnds() = runTest {
        val repo = InMemoryRepo()
        val (c, rec, _) = controller(repo, QueueEars())
        val job = launch { c.meet(Persona.LILI, "John") }
        runCurrent()
        rec.say(Speaker.UNCLEAR, "great talking, bye John"); advanceTimeBy(3_000); advanceUntilIdle()
        assertTrue(job.isCompleted)
    }

    // Whisper hallucinates a lone "Bye." on short noise: that alone does not end a meeting
    @Test fun loneByeDoesNotEnd() = runTest {
        val repo = InMemoryRepo()
        val (c, rec, _) = controller(repo, QueueEars())
        val job = launch { c.meet(Persona.LILI, "John") }
        runCurrent()
        rec.say(Speaker.OWNER, "Bye."); advanceTimeBy(3_000)
        assertFalse(job.isCompleted)
        c.stop(); advanceUntilIdle(); job.join()
    }

    // I8: two Johns with no detail get questions that tell them apart
    @Test fun noDetailCandidatesAskWithTimeSince() = runTest {
        val day = 24 * 3_600_000L
        val a = Person("a", "John", null, "", "", 0, 100 * day, emptyList())
        val b = Person("b", "John", null, "", "", 0, 10 * day, emptyList())
        val repo = InMemoryRepo(Memory(people = listOf(a, b)))
        val (c, _, voice) = controller(repo, QueueEars("no", "no"))
        advanceTimeBy(101 * day)
        val job = launch { c.meet(Persona.LILI, "John") }
        runCurrent(); advanceTimeBy(1_000)
        c.stop(); advanceUntilIdle(); job.join()
        assertTrue(voice.spoken[0], voice.spoken[0].startsWith("Is this the John you met"))
        assertTrue(voice.spoken[0] != voice.spoken[1])
    }

    // I10: the summary does not keep the meeting (and the conversation) busy
    @Test fun summaryRunsAfterTheMeetingReturns() = runTest {
        val repo = InMemoryRepo()
        val (c, rec, _) = controller(repo, QueueEars())
        val job = launch { c.meet(Persona.LILI, "John") }
        runCurrent()
        rec.say(Speaker.OTHER, "hello"); advanceTimeBy(2_000)
        brain.gate = kotlinx.coroutines.CompletableDeferred()
        brain.replies += GOOD_SUMMARY
        c.stop(); advanceTimeBy(5_000)
        assertTrue(job.isCompleted)
        assertTrue(repo.memory.value.people.single().meetings.single().pendingSummary)
        brain.gate!!.complete(Unit); advanceUntilIdle()
        assertFalse(repo.memory.value.people.single().meetings.single().pendingSummary)
    }

    // I11: retrying never touches the meeting that is still running
    @Test fun retryPendingSkipsLiveMeeting() = runTest {
        val repo = InMemoryRepo()
        val (c, rec, _) = controller(repo, QueueEars())
        val job = launch { c.meet(Persona.LILI, "John") }
        runCurrent()
        rec.say(Speaker.OTHER, "hello"); advanceTimeBy(2_000)
        c.retryPending()
        assertEquals(0, brain.calls.size)
        c.stop(); advanceUntilIdle(); job.join()
    }

    // I4: a meeting whose summary keeps failing stops being retried after 3 attempts
    @Test fun retryGivesUpAfterThreeAttempts() = runTest {
        val repo = InMemoryRepo()
        val (c, rec, _) = controller(repo, QueueEars())
        val job = launch { c.meet(Persona.LILI, "John") }
        runCurrent()
        rec.say(Speaker.OTHER, "hello"); advanceTimeBy(2_000)
        c.stop(); advanceUntilIdle(); job.join()  // attempt 1 fails (no reply)
        c.retryPending(); c.retryPending()          // attempts 2 and 3 fail
        val before = brain.calls.size
        c.retryPending()
        assertEquals(before, brain.calls.size)
    }

    // I4: the summary no longer echoes the dialog; corrections are applied to the raw lines
    @Test fun correctionsAppliedToCleanedTranscript() = runTest {
        val repo = InMemoryRepo()
        val (c, rec, _) = controller(repo, QueueEars())
        brain.replies += GOOD_SUMMARY
        val job = launch { c.meet(Persona.LILI, "John") }
        runCurrent()
        rec.say(Speaker.OTHER, "I work at Contosso"); advanceTimeBy(2_000)
        c.stop(); advanceUntilIdle(); job.join()
        val m = repo.memory.value.people.single().meetings.single()
        assertEquals(listOf("I work at Contoso"), m.cleaned!!.map { it.text })
        assertEquals(Speaker.OTHER, m.cleaned!!.single().speaker)
    }

    // Claude sets the final speaker of every line (badge loudness alone is not reliable)
    @Test fun summaryLabelsSpeakers() = runTest {
        val repo = InMemoryRepo()
        val (c, rec, _) = controller(repo, QueueEars())
        brain.replies += """{"note":"n","summary":"s","detail":null,"speakers":["you","them"],"corrections":[]}"""
        val job = launch { c.meet(Persona.LILI, "John") }
        runCurrent()
        rec.say(Speaker.UNCLEAR, "Hi, I'm David"); advanceTimeBy(2_000)
        rec.say(Speaker.UNCLEAR, "I'm John from Contoso"); advanceTimeBy(2_000)
        c.stop(); advanceUntilIdle(); job.join()
        val m = repo.memory.value.people.single().meetings.single()
        assertEquals(listOf(Speaker.OWNER, Speaker.OTHER), m.cleaned!!.map { it.speaker })
        assertEquals(listOf(Speaker.UNCLEAR, Speaker.UNCLEAR), m.raw.map { it.speaker }) // raw kept as heard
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
