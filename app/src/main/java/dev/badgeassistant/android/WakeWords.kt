package dev.badgeassistant.android

import dev.badgeassistant.core.Persona
import kotlinx.coroutines.flow.Flow

/** Always-on listening for persona names. [pause] must release the microphone. */
interface WakeWords {
    val detections: Flow<Persona>
    fun start()
    fun pause()
    fun resume()
    fun stop()
}
