package dev.badgeassistant.listen

import dev.badgeassistant.memory.Segment
import kotlinx.coroutines.flow.SharedFlow
import java.io.File

enum class LiveMode { MEETING, TALK }

/** Continuous listening for a meeting (both mics) or a talk (phone mic, saved as audio). */
interface LiveRecorder {
    /** Starts listening. [audioFile] (TALK) receives the audio as AAC. */
    fun start(mode: LiveMode, audioFile: File?)

    /** Transcribed segments, emitted as each turn closes. TALK segments use Speaker.TALK. */
    val segments: SharedFlow<Segment>

    /** True if anyone spoke within the last [ms]. */
    fun heardSpeechWithin(ms: Long): Boolean

    /** Stops, transcribes what's left, and returns once the last segment has been emitted. */
    suspend fun stop()
}
