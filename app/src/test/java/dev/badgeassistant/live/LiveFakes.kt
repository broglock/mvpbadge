package dev.badgeassistant.live

import dev.badgeassistant.brain.BrainError
import dev.badgeassistant.brain.TextBrain
import dev.badgeassistant.core.Ears
import dev.badgeassistant.core.Heard
import dev.badgeassistant.core.Persona
import dev.badgeassistant.core.Voice
import dev.badgeassistant.listen.LiveMode
import dev.badgeassistant.listen.LiveRecorder
import dev.badgeassistant.memory.Segment
import dev.badgeassistant.memory.Speaker
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import java.io.File

/** A recorder the test drives: [say] emits a segment now; silence is judged on a virtual clock. */
class FakeRecorder(private val now: () -> Long) : LiveRecorder {
    private var channel = Channel<Segment>(Channel.UNLIMITED)
    var started: Pair<LiveMode, File?>? = null
    var stopped = false
    /** Segments the recorder still had when stopped (the last turn, mid-sentence). */
    val tail = mutableListOf<Segment>()
    private var lastSpeech = 0L
    override val failed = MutableStateFlow<String?>(null)

    override fun start(mode: LiveMode, audioFile: File?): Flow<Segment> {
        started = mode to audioFile
        stopped = false
        lastSpeech = now()
        channel = Channel(Channel.UNLIMITED)
        return channel.receiveAsFlow()
    }

    suspend fun say(speaker: Speaker, text: String, lengthMs: Long = 2_000) {
        val t = now()
        lastSpeech = t
        channel.send(Segment(speaker, text, t - lengthMs, t))
    }

    override fun heardSpeechWithin(ms: Long): Boolean = now() - lastSpeech < ms

    override suspend fun stop() {
        if (stopped) return
        stopped = true
        tail.forEach { channel.send(it) }
        channel.close()
    }
}

class FakeVoice(private val speakMs: Long = 0) : Voice {
    val spoken = mutableListOf<String>()
    override suspend fun speak(persona: Persona, sentence: String) {
        spoken += sentence
        if (speakMs > 0) delay(speakMs)
    }
    override fun stop() {}
}

class QueueEars(vararg answers: String) : Ears {
    private val q = ArrayDeque(answers.toList())
    var asked = 0
    override suspend fun listen(timeoutMs: Long): Heard {
        asked++
        val a = q.removeFirstOrNull() ?: return Heard.Nothing
        return if (a.isBlank()) Heard.Nothing else Heard.Text(a)
    }
}

class FakeTextBrain : TextBrain {
    /** Each entry is a reply, or null to throw a network error. */
    val replies = ArrayDeque<String?>()
    val calls = mutableListOf<Pair<String, String>>()
    /** When set, every call waits for it first (a slow network). */
    var gate: CompletableDeferred<Unit>? = null
    override suspend fun complete(system: String, user: String, maxTokens: Long): String {
        calls += system to user
        gate?.await()
        if (replies.isEmpty()) throw BrainError(BrainError.Kind.NETWORK, "no scripted reply")
        return replies.removeFirst() ?: throw BrainError(BrainError.Kind.NETWORK, "scripted failure")
    }
}

const val GOOD_SUMMARY = """{"note":"Works at Contoso","summary":"Met John from Contoso","detail":"Contoso","corrections":[{"heard":"Contosso","fix":"Contoso"}]}"""
