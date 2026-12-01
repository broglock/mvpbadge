package dev.badgeassistant.core

import dev.badgeassistant.brain.BrainError

object ErrorLines {
    const val NO_KEY = "I need an API key. Open the app settings to add one."

    fun forKind(kind: BrainError.Kind): String = when (kind) {
        BrainError.Kind.NETWORK -> "Sorry, I lost the connection."
        BrainError.Kind.RATE_LIMIT -> "I'm being asked too much right now. Try again in a minute."
        BrainError.Kind.AUTH -> "My API key didn't work. Check it in the app settings."
        BrainError.Kind.REFUSED -> "I can't help with that one."
        BrainError.Kind.OTHER -> "Sorry, something went wrong."
    }
}
