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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import java.io.File

/** A recorder the test drives: [say] emits a segment now; silence is judged on a virtual clock. */
class FakeRecorder(private val now: () -> Long) : LiveRecorder {
    private val flow = MutableSharedFlow<Segment>(extraBufferCapacity = 64)
    override val segments: SharedFlow<Segment> = flow
    var started: Pair<LiveMode, File?>? = null
    var stopped = false
    private var lastSpeech = 0L

    override fun start(mode: LiveMode, audioFile: File?) {
        started = mode to audioFile
        lastSpeech = now()
    }

    suspend fun say(speaker: Speaker, text: String, lengthMs: Long = 2_000) {
        val t = now()
        lastSpeech = t
        flow.emit(Segment(speaker, text, t - lengthMs, t))
    }

    override fun heardSpeechWithin(ms: Long): Boolean = now() - lastSpeech < ms

    override suspend fun stop() { stopped = true }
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
    override suspend fun complete(system: String, user: String, maxTokens: Long): String {
        calls += system to user
        if (replies.isEmpty()) throw BrainError(BrainError.Kind.NETWORK, "no scripted reply")
        return replies.removeFirst() ?: throw BrainError(BrainError.Kind.NETWORK, "scripted failure")
    }
}

const val GOOD_SUMMARY = """{"dialog":[{"speaker":"you","text":"hi I'm David"},{"speaker":"them","text":"I'm John from Contoso"},{"speaker":"you","text":"nice meeting you John"}],"note":"Works at Contoso","summary":"Met John from Contoso","detail":"Contoso"}"""
