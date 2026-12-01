package dev.badgeassistant.brain

import dev.badgeassistant.core.Persona
import dev.badgeassistant.core.Turn
import kotlinx.coroutines.flow.Flow

/** Turns a conversation into a streamed spoken reply. History in, text deltas out. */
interface Brain {
    /** [memory] is extra system-prompt context (what the badge remembers); blank for none. */
    fun reply(persona: Persona, history: List<Turn>, memory: String = ""): Flow<String>
}

class BrainError(val kind: Kind, message: String, cause: Throwable? = null) : Exception(message, cause) {
    enum class Kind { AUTH, RATE_LIMIT, NETWORK, REFUSED, OTHER }
}
