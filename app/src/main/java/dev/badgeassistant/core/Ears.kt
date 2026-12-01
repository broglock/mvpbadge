package dev.badgeassistant.core

sealed interface Heard {
    data class Text(val text: String) : Heard
    data object Nothing : Heard
    data class Failed(val reason: String) : Heard
}

/** Speech-to-text for one utterance. */
interface Ears {
    suspend fun listen(timeoutMs: Long): Heard
}
