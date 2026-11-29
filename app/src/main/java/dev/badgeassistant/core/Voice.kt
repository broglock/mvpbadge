package dev.badgeassistant.core

/** Text-to-speech in a persona's voice. [speak] returns when the sentence has been spoken. */
interface Voice {
    suspend fun speak(persona: Persona, sentence: String)
    fun stop()
}
