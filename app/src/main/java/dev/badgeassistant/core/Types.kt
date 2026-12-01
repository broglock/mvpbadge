package dev.badgeassistant.core

enum class AvatarState { IDLE, LISTENING, THINKING, TALKING }

enum class VoiceGender { FEMALE, MALE }

enum class Persona(val displayName: String, val wakeWord: String, val gender: VoiceGender) {
    LILI("LiLi", "lili", VoiceGender.FEMALE),
    LEEROY("Leeroy", "leeroy", VoiceGender.MALE);

    companion object {
        val DEFAULT = LILI
    }
}

enum class Role { USER, ASSISTANT }

data class Turn(val role: Role, val text: String)
