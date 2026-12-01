package dev.badgeassistant.core

/** Plays the recorded "who are you?" intro. Returns when the intro has finished. */
interface IntroPlayer {
    suspend fun play(persona: Persona)
}

object Intro {
    const val TRANSCRIPT =
        "I'm a Microsoft MVP in cybersecurity! I'm on a never-ending quest to help others protect their realms " +
            "against the dark shadows of cyber villains. I'm passionate about learning and sharing my knowledge " +
            "with others! Check out my QR code: simple-security.ca"
}
