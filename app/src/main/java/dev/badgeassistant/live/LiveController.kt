package dev.badgeassistant.live

import dev.badgeassistant.brain.BrainError
import dev.badgeassistant.brain.TextBrain
import dev.badgeassistant.core.CommandMatcher
import dev.badgeassistant.core.Ears
import dev.badgeassistant.core.Heard
import dev.badgeassistant.core.Persona
import dev.badgeassistant.core.Voice
import dev.badgeassistant.listen.LiveMode
import dev.badgeassistant.listen.LiveRecorder
import dev.badgeassistant.memory.Meeting
import dev.badgeassistant.memory.MemoryRepo
import dev.badgeassistant.memory.NameMatch
import dev.badgeassistant.memory.Person
import dev.badgeassistant.memory.Recording
import dev.badgeassistant.memory.Segment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File

/** What the phone's live screen shows while a meeting or recording runs. */
data class Live(val kind: LiveMode, val title: String, val startMs: Long, val segments: List<Segment>)

/**
 * Runs meetings ("meet my friend John") and talk recordings. The raw transcript goes into the store
 * as it arrives, so nothing is lost if Claude, the network or the app fails; summaries come after.
 */
class LiveController(
    private val recorder: LiveRecorder,
    private val repo: MemoryRepo,
    private val brain: TextBrain,
    private val voice: Voice,
    private val ears: Ears,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { java.util.UUID.randomUUID().toString() },
    private val pauseForQuestionMs: Long = 8_000,
    private val firstQuestionAfterMs: Long = 60_000,
    private val endSilenceMs: Long = 90_000,
    private val maxQuestions: Int = 2,
    private val recordingsDir: File = File("recordings"),
    private val vibrate: (pulses: Int) -> Unit = {},
    private val freeBytes: () -> Long = { Long.MAX_VALUE },
    private val maxRecordingMs: Long = 3 * 3_600_000L,
) {
    private val _live = MutableStateFlow<Live?>(null)
    val live: StateFlow<Live?> = _live

    @Volatile private var stopRequested = false

    // When the badge itself was speaking, so its own voice (heard by the phone mic) is left out.
    private val spokeAt = mutableListOf<LongRange>()
    @Volatile private var speakingSince: Long? = null

    fun stop() { stopRequested = true }

    suspend fun meet(persona: Persona, name: String) = coroutineScope {
        stopRequested = false
        spokeAt.clear()
        val (person, known) = resolve(persona, name)
        val start = now()
        val meetingId = newId()
        repo.update { m -> m.copy(people = m.people.map { if (it.id == person.id) it.copy(meetings = it.meetings + Meeting(meetingId, start, start, emptyList())) else it }) }
        _live.value = Live(LiveMode.MEETING, person.name, start, emptyList())

        var goodbye = false
        val collector = launch(start = CoroutineStart.UNDISPATCHED) {
            recorder.segments.collect { seg ->
                if (isOwnVoice(seg)) return@collect
                _live.value = _live.value?.let { it.copy(segments = it.segments + seg) }
                saveMeeting(person.id, meetingId) { it.copy(raw = it.raw + seg, endMs = maxOf(it.endMs, seg.endMs)) }
                if (seg.speaker == dev.badgeassistant.memory.Speaker.OWNER && CommandMatcher.isGoodbye(seg.text, person.name)) goodbye = true
            }
        }
        recorder.start(LiveMode.MEETING, null)
        try {
        say(persona, opening(person, known))

        var questions = 0
        var lastQuestionAt = Long.MIN_VALUE
        var spokenSinceQuestion = true
        while (!stopRequested && !goodbye) {
            delay(TICK_MS)
            if (!recorder.heardSpeechWithin(endSilenceMs)) break
            val quiet = !recorder.heardSpeechWithin(pauseForQuestionMs)
            if (!quiet) spokenSinceQuestion = true
            if (quiet && spokenSinceQuestion && questions < maxQuestions && now() - start >= firstQuestionAfterMs && now() > lastQuestionAt) {
                val (system, user) = LivePrompts.question(person.name, _live.value?.segments.orEmpty())
                val q = runCatching { brain.complete(system, user, 200) }.getOrNull()?.trim()
                if (!q.isNullOrBlank()) {
                    say(persona, q)
                    questions++
                    lastQuestionAt = now()
                    spokenSinceQuestion = false
                }
            }
        }
        } finally {
            // Also when cancelled (e.g. the conversation was ended): the mics go off, the raw stays saved.
            withContext(NonCancellable) {
                recorder.stop()
                collector.cancel()
                val end = now()
                saveMeeting(person.id, meetingId) { it.copy(endMs = maxOf(it.endMs, end)) }
                repo.update { m -> m.copy(people = m.people.map { if (it.id == person.id) it.copy(lastMetMs = end) else it }) }
                _live.value = null
            }
        }
        summariseMeeting(person.id, meetingId)
    }

    /** Records a talk on the phone mic until "LiLi, stop recording", [stop], the length limit or low storage. */
    suspend fun record() = coroutineScope {
        stopRequested = false
        val start = now()
        val id = newId()
        recordingsDir.mkdirs()
        val audio = File(recordingsDir, "$id.m4a")
        val title = "Recording " + java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.US).format(java.util.Date(start))
        repo.update { it.copy(recordings = it.recordings + Recording(id, title, start, start, audio.path, emptyList(), null, emptyList(), emptyList())) }
        _live.value = Live(LiveMode.TALK, "Recording", start, emptyList())

        var spokenStop = false
        val collector = launch(start = CoroutineStart.UNDISPATCHED) {
            recorder.segments.collect { seg ->
                if (CommandMatcher.stopRecordingInTranscript(seg.text)) { spokenStop = true; return@collect }
                _live.value = _live.value?.let { it.copy(segments = it.segments + seg) }
                saveRecording(id) { it.copy(raw = it.raw + seg, endMs = maxOf(it.endMs, seg.endMs)) }
            }
        }
        vibrate(1)
        recorder.start(LiveMode.TALK, audio)
        try {
        var lastStorageCheck = start
        while (!stopRequested && !spokenStop && now() - start < maxRecordingMs) {
            delay(TICK_MS)
            if (now() - lastStorageCheck >= STORAGE_CHECK_MS) {
                lastStorageCheck = now()
                if (freeBytes() < MIN_FREE_BYTES) break
            }
        }
        } finally {
            withContext(NonCancellable) {
                recorder.stop()
                collector.cancel()
                vibrate(2)
                val end = now()
                saveRecording(id) { it.copy(endMs = maxOf(it.endMs, end)) }
                _live.value = null
            }
        }
        summariseRecording(id)
    }

    /** Summarises every meeting and recording still marked pending. */
    suspend fun retryPending() {
        repo.memory.value.people.forEach { p -> p.meetings.filter { it.pendingSummary }.forEach { summariseMeeting(p.id, it.id) } }
        repo.memory.value.recordings.filter { it.pendingSummary }.forEach { summariseRecording(it.id) }
    }

    private suspend fun summariseRecording(id: String) {
        val r = repo.memory.value.recordings.firstOrNull { it.id == id } ?: return
        if (r.raw.isEmpty()) { saveRecording(id) { it.copy(pendingSummary = false) }; return }
        val (system, user) = LivePrompts.recordingSummary(r.raw)
        val result = try {
            LivePrompts.parseRecording(brain.complete(system, user, 4096))
        } catch (e: BrainError) {
            null
        } ?: return // stays pending; retried later
        saveRecording(id) {
            it.copy(title = result.title.ifBlank { it.title }, summary = result.summary, keyPoints = result.keyPoints,
                takeaways = result.takeaways, pendingSummary = false)
        }
    }

    private fun saveRecording(id: String, change: (Recording) -> Recording) {
        repo.update { m -> m.copy(recordings = m.recordings.map { if (it.id == id) change(it) else it }) }
    }

    // ---------- people ----------

    /** The stored person this is (asking about each same-name candidate), or a new one. */
    private suspend fun resolve(persona: Persona, name: String): Pair<Person, Boolean> {
        for (c in NameMatch.candidates(name, repo.memory.value.people)) {
            val question = if (c.detail.isNullOrBlank()) "Is this ${c.name}?" else "Is this ${c.name} from ${c.detail}?"
            var answer = Answer.UNCLEAR
            repeat(2) {
                if (answer != Answer.UNCLEAR) return@repeat
                say(persona, question)
                answer = classify(ears.listen(ANSWER_TIMEOUT_MS))
            }
            when (answer) {
                Answer.YES -> return c to c.meetings.isNotEmpty()
                Answer.NO -> continue
                Answer.UNCLEAR -> break // asked twice without a clear answer: a new person
            }
        }
        val t = now()
        val p = Person(newId(), name, null, "", "", t, t, emptyList())
        repo.update { it.copy(people = it.people + p) }
        return p to false
    }

    private enum class Answer { YES, NO, UNCLEAR }

    private fun classify(h: Heard): Answer {
        val words = (h as? Heard.Text)?.text?.lowercase()?.split(Regex("[^a-z]+"))?.filter { it.isNotBlank() }.orEmpty()
        return when {
            words.any { it in NO_WORDS } -> Answer.NO
            words.any { it in YES_WORDS } -> Answer.YES
            else -> Answer.UNCLEAR
        }
    }

    private suspend fun opening(person: Person, known: Boolean): String {
        if (!known) return "Hi ${person.name}, nice to meet you. What brings you to the conference?"
        val (system, user) = LivePrompts.opening(person, now())
        return runCatching { brain.complete(system, user, 200) }.getOrNull()?.trim()?.ifBlank { null }
            ?: "Hi ${person.name}, good to see you again."
    }

    private suspend fun summariseMeeting(personId: String, meetingId: String) {
        val person = repo.memory.value.people.firstOrNull { it.id == personId } ?: return
        val meeting = person.meetings.firstOrNull { it.id == meetingId } ?: return
        if (meeting.raw.isEmpty()) { saveMeeting(personId, meetingId) { it.copy(pendingSummary = false) }; return }
        val (system, user) = LivePrompts.meetingSummary(person.name, person.note, meeting.raw)
        val result = try {
            LivePrompts.parseMeeting(brain.complete(system, user), meeting.raw)
        } catch (e: BrainError) {
            null
        } ?: return // stays pending; retried later
        repo.update { m ->
            m.copy(people = m.people.map { p ->
                if (p.id != personId) p else p.copy(
                    note = result.note, summary = result.summary.ifBlank { p.summary }, detail = p.detail ?: result.detail,
                    meetings = p.meetings.map { if (it.id == meetingId) it.copy(cleaned = result.cleaned, summary = result.summary, pendingSummary = false) else it },
                )
            })
        }
    }

    private fun saveMeeting(personId: String, meetingId: String, change: (Meeting) -> Meeting) {
        repo.update { m ->
            m.copy(people = m.people.map { p ->
                if (p.id != personId) p else p.copy(meetings = p.meetings.map { if (it.id == meetingId) change(it) else it })
            })
        }
    }

    // ---------- speaking ----------

    private suspend fun say(persona: Persona, line: String) {
        val t0 = now()
        speakingSince = t0
        try {
            voice.speak(persona, line)
        } finally {
            speakingSince = null
            synchronized(spokeAt) { spokeAt += t0..now() }
        }
    }

    /** True if most of [seg] falls inside a time the badge was speaking. */
    private fun isOwnVoice(seg: Segment): Boolean {
        val len = (seg.endMs - seg.startMs).coerceAtLeast(1)
        val ranges = synchronized(spokeAt) { spokeAt.toList() } + listOfNotNull(speakingSince?.let { it..now() })
        val overlap = ranges.sumOf { r -> (minOf(seg.endMs, r.last) - maxOf(seg.startMs, r.first)).coerceAtLeast(0) }
        return overlap * 2 > len
    }

    private companion object {
        const val TICK_MS = 1_000L
        const val STORAGE_CHECK_MS = 60_000L
        const val MIN_FREE_BYTES = 200L * 1024 * 1024
        const val ANSWER_TIMEOUT_MS = 6_000L
        val YES_WORDS = setOf("yes", "yeah", "yep", "yup", "correct", "right", "sure", "exactly", "indeed")
        val NO_WORDS = setOf("no", "nope", "nah", "not", "different", "another", "else")
    }
}
