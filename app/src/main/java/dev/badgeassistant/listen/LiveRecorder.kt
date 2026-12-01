package dev.badgeassistant.listen

import dev.badgeassistant.memory.Segment
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

enum class LiveMode { MEETING, TALK }

/** Continuous listening for a meeting (both mics) or a talk (phone mic, saved as audio). */
interface LiveRecorder {
    /**
     * Starts listening and returns this session's transcribed segments, emitted as each turn closes
     * (TALK segments use Speaker.TALK). The flow completes after [stop] has emitted the last turn,
     * so a collector that runs to completion never loses the turn that was cut off by Stop.
     * [audioFile] (TALK) receives the audio.
     */
    fun start(mode: LiveMode, audioFile: File?): Flow<Segment>

    /** Why the recorder can't listen (e.g. the phone mic failed), or null while it's fine. */
    val failed: StateFlow<String?>

    /** True if anyone spoke within the last [ms]. */
    fun heardSpeechWithin(ms: Long): Boolean

    /** Stops, transcribes what's left, emits it, and completes the flow [start] returned. */
    suspend fun stop()
}
