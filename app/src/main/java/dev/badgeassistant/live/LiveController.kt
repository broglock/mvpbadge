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
import dev.badgeassistant.memory.RelativeTime
import dev.badgeassistant.memory.Segment
import dev.badgeassistant.memory.Speaker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/** What the phone's live screen shows while a meeting or recording runs. */
data class Live(val kind: LiveMode, val title: String, val startMs: Long, val segments: List<Segment>)

/**
 * Runs meetings ("meet my friend John") and talk recordings. The raw transcript goes into the store
 * as it arrives, so nothing is lost if Claude, the network or the app fails; summaries run
 * afterwards, outside the meeting, and are retried a few times.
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
    private val brainTimeoutMs: Long = 8_000,
) {
    private val _live = MutableStateFlow<Live?>(null)
    val live: StateFlow<Live?> = _live

    @Volatile private var stopRequested = false
    @Volatile private var liveItemId: String? = null
    private val summarising = mutableSetOf<String>()

    // When the badge itself was speaking, so its own voice (heard by the phone mic) is left out.
    private val spokeAt = mutableListOf<LongRange>()
    @Volatile private var speakingSince: Long? = null

    fun stop() { stopRequested = true }

    // ---------- meetings ----------

    suspend fun meet(persona: Persona, name: String) {
        stopRequested = false
        synchronized(spokeAt) { spokeAt.clear() }
        val (person, known) = resolve(persona, name)
        val start = now()
        val meetingId = newId()
        repo.update { m -> m.copy(people = m.people.map { if (it.id == person.id) it.copy(meetings = it.meetings + Meeting(meetingId, start, start, emptyList())) else it }) }
        liveItemId = meetingId
        _live.value = Live(LiveMode.MEETING, person.name, start, emptyList())

        var goodbye = false
        val collector = collect(recorder.start(LiveMode.MEETING, null)) { seg ->
            if (isOwnVoice(seg)) return@collect
            _live.value = _live.value?.let { it.copy(segments = it.segments + seg) }
            saveMeeting(person.id, meetingId) { it.copy(raw = it.raw + seg, endMs = maxOf(it.endMs, seg.endMs)) }
            // Without a badge every line is UNCLEAR, and the owner's goodbye is among them.
            if (seg.speaker != Speaker.OTHER && CommandMatcher.isGoodbye(seg.text, person.name)) goodbye = true
        }
        try {
            opening(person, known)?.let { if (!stopRequested) say(persona, it) }
            var questions = 0
            var spokenSinceQuestion = true
            while (!stopRequested && !goodbye && recorder.failed.value == null) {
                delay(TICK_MS)
                if (!recorder.heardSpeechWithin(endSilenceMs)) break
                val quiet = !recorder.heardSpeechWithin(pauseForQuestionMs)
                if (!quiet) spokenSinceQuestion = true
                if (quiet && spokenSinceQuestion && questions < maxQuestions && now() - start >= firstQuestionAfterMs) {
                    val (system, user) = LivePrompts.question(person.name, _live.value?.segments.orEmpty())
                    val q = unlessStopped { brain.complete(system, user, 200) }?.trim()
                    if (!q.isNullOrBlank() && !stopRequested) {
                        say(persona, q)
                        questions++
                        spokenSinceQuestion = false
                    }
                }
            }
        } finally {
            // Also when cancelled: the mics go off, the last turn is kept, the raw stays saved.
            withContext(NonCancellable) {
                finishCollecting(collector)
                val end = now()
                saveMeeting(person.id, meetingId) { it.copy(endMs = maxOf(it.endMs, end)) }
                repo.update { m -> m.copy(people = m.people.map { if (it.id == person.id) it.copy(lastMetMs = end) else it }) }
                liveItemId = null
                _live.value = null
            }
        }
        scope.launch { summariseMeeting(person.id, meetingId) }
    }

    // ---------- recordings ----------

    /** Records a talk on the phone mic until "LiLi, stop recording", [stop], the length limit, low storage or a mic failure. */
    suspend fun record() {
        stopRequested = false
        val start = now()
        val id = newId()
        recordingsDir.mkdirs()
        val audio = File(recordingsDir, "$id.aac")
        val title = "Recording " + java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.US).format(java.util.Date(start))
        repo.update { it.copy(recordings = it.recordings + Recording(id, title, start, start, audio.path, emptyList(), null, emptyList(), emptyList())) }
        liveItemId = id
        _live.value = Live(LiveMode.TALK, "Recording", start, emptyList())

        var spokenStop = false
        vibrate(1)
        var previous: Segment? = null
        val collector = collect(recorder.start(LiveMode.TALK, audio)) { seg ->
            if (CommandMatcher.stopRecordingInTranscript(seg.text)) { spokenStop = true; return@collect }
            // A pause after the wake word splits the command into two lines: "Lily" then "Stop recording."
            val prev = previous
            if (prev != null && seg.startMs - prev.endMs < SPLIT_COMMAND_GAP_MS &&
                CommandMatcher.stopRecordingInTranscript(prev.text + " " + seg.text)
            ) {
                spokenStop = true
                _live.value = _live.value?.let { it.copy(segments = it.segments - prev) }
                saveRecording(id) { it.copy(raw = it.raw - prev) }
                return@collect
            }
            previous = seg
            _live.value = _live.value?.let { it.copy(segments = it.segments + seg) }
            saveRecording(id) { it.copy(raw = it.raw + seg, endMs = maxOf(it.endMs, seg.endMs)) }
        }
        try {
            var lastStorageCheck = start
            while (!stopRequested && !spokenStop && recorder.failed.value == null && now() - start < maxRecordingMs) {
                delay(TICK_MS)
                if (now() - lastStorageCheck >= STORAGE_CHECK_MS) {
                    lastStorageCheck = now()
                    if (freeBytes() < MIN_FREE_BYTES) break
                }
            }
        } finally {
            withContext(NonCancellable) {
                finishCollecting(collector)
                vibrate(2)
                val end = now()
                saveRecording(id) { it.copy(endMs = maxOf(it.endMs, end)) }
                liveItemId = null
                _live.value = null
            }
        }
        scope.launch { summariseRecording(id) }
    }

    /** Summarises every meeting and recording still pending, except the live one and any already being summarised. */
    suspend fun retryPending() {
        repo.memory.value.people.forEach { p -> p.meetings.filter { it.pendingSummary }.forEach { summariseMeeting(p.id, it.id) } }
        repo.memory.value.recordings.filter { it.pendingSummary }.forEach { summariseRecording(it.id) }
    }

    // ---------- collecting ----------

    /**
     * Collects a session's segments in the controller's own scope, so cancelling the meeting doesn't
     * cancel the collector before the recorder's last turn has arrived.
     */
    private fun collect(segments: Flow<Segment>, onSegment: (Segment) -> Unit): Job =
        scope.launch(start = CoroutineStart.UNDISPATCHED) { segments.collect { onSegment(it) } }

    /** Stops the recorder and waits for its last segments to be handled. */
    private suspend fun finishCollecting(collector: Job) {
        runCatching { recorder.stop() }
        withTimeoutOrNull(DRAIN_MS) { collector.join() }
        collector.cancel()
    }

    // ---------- people ----------

    /** The stored person this is (asking about each same-name candidate), or a new one. */
    private suspend fun resolve(persona: Persona, name: String): Pair<Person, Boolean> {
        for (c in NameMatch.candidates(name, repo.memory.value.people)) {
            // With no detail to tell two Johns apart, say when they met instead.
            val question = if (c.detail.isNullOrBlank()) "Is this the ${c.name} you met ${RelativeTime.ago(now(), c.lastMetMs)}?"
            else "Is this ${c.name} from ${c.detail}?"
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

    /** The first line, or null if Stop was pressed while Claude was writing it. */
    private suspend fun opening(person: Person, known: Boolean): String? {
        if (!known) return "Hi ${person.name}, nice to meet you. What brings you to the conference?"
        val (system, user) = LivePrompts.opening(person, now())
        val line = unlessStopped { brain.complete(system, user, 200) }?.trim()?.ifBlank { null }
        if (stopRequested) return null
        return line ?: "Hi ${person.name}, good to see you again."
    }

    /** Runs [block] (a Claude call) with a timeout; gives up straight away if Stop is pressed meanwhile. */
    private suspend fun <T> unlessStopped(block: suspend () -> T): T? = coroutineScope {
        val call = async { runCatching { withTimeout(brainTimeoutMs) { block() } }.getOrNull() }
        while (call.isActive) {
            if (stopRequested) { call.cancel(); return@coroutineScope null }
            delay(STOP_POLL_MS)
        }
        call.await()
    }

    // ---------- summaries ----------

    /** True when [id] may be summarised now; marks it in flight. */
    private fun claim(id: String, attempts: Int): Boolean = synchronized(summarising) {
        if (id == liveItemId || id in summarising || attempts >= MAX_ATTEMPTS) false else { summarising += id; true }
    }

    private fun release(id: String) = synchronized(summarising) { summarising -= id }

    private suspend fun summariseMeeting(personId: String, meetingId: String) {
        val person = repo.memory.value.people.firstOrNull { it.id == personId } ?: return
        val meeting = person.meetings.firstOrNull { it.id == meetingId } ?: return
        if (!meeting.pendingSummary || !claim(meetingId, meeting.summaryAttempts)) return
        try {
            if (meeting.raw.isEmpty()) { saveMeeting(personId, meetingId) { it.copy(pendingSummary = false) }; return }
            val (system, user) = LivePrompts.meetingSummary(person.name, person.note, meeting.raw)
            val result = try {
                LivePrompts.parseMeeting(brain.complete(system, user, 1_024), meeting.raw)
            } catch (e: BrainError) {
                null
            }
            if (result == null) { saveMeeting(personId, meetingId) { it.copy(summaryAttempts = it.summaryAttempts + 1) }; return }
            repo.update { m ->
                m.copy(people = m.people.map { p ->
                    if (p.id != personId) p else p.copy(
                        note = result.note, summary = result.summary.ifBlank { p.summary }, detail = p.detail ?: result.detail,
                        meetings = p.meetings.map { if (it.id == meetingId) it.copy(cleaned = result.cleaned, summary = result.summary, pendingSummary = false) else it },
                    )
                })
            }
        } finally {
            release(meetingId)
        }
    }

    private suspend fun summariseRecording(id: String) {
        val r = repo.memory.value.recordings.firstOrNull { it.id == id } ?: return
        if (!r.pendingSummary || !claim(id, r.summaryAttempts)) return
        try {
            if (r.raw.isEmpty()) { saveRecording(id) { it.copy(pendingSummary = false) }; return }
            val (system, user) = LivePrompts.recordingSummary(r.raw)
            val result = try {
                LivePrompts.parseRecording(brain.complete(system, user, 4_096))
            } catch (e: BrainError) {
                null
            }
            if (result == null) { saveRecording(id) { it.copy(summaryAttempts = it.summaryAttempts + 1) }; return }
            saveRecording(id) {
                it.copy(title = result.title.ifBlank { it.title }, summary = result.summary, keyPoints = result.keyPoints,
                    takeaways = result.takeaways, pendingSummary = false)
            }
        } finally {
            release(id)
        }
    }

    private fun saveMeeting(personId: String, meetingId: String, change: (Meeting) -> Meeting) {
        repo.update { m ->
            m.copy(people = m.people.map { p ->
                if (p.id != personId) p else p.copy(meetings = p.meetings.map { if (it.id == meetingId) change(it) else it })
            })
        }
    }

    private fun saveRecording(id: String, change: (Recording) -> Recording) {
        repo.update { m -> m.copy(recordings = m.recordings.map { if (it.id == id) change(it) else it }) }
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
        const val STOP_POLL_MS = 200L
        const val SPLIT_COMMAND_GAP_MS = 5_000L
        const val DRAIN_MS = 15_000L
        const val ANSWER_TIMEOUT_MS = 6_000L
        const val STORAGE_CHECK_MS = 60_000L
        const val MIN_FREE_BYTES = 200L * 1024 * 1024
        const val MAX_ATTEMPTS = 3
        val YES_WORDS = setOf("yes", "yeah", "yep", "yup", "correct", "right", "sure", "exactly", "indeed")
        val NO_WORDS = setOf("no", "nope", "nah", "not", "different", "another", "else")
    }
}
