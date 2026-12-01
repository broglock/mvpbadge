package dev.badgeassistant.brain

/** One-shot text completion (summaries, questions). Throws [BrainError] like [Brain]. */
interface TextBrain {
    suspend fun complete(system: String, user: String, maxTokens: Long = 2048): String
}
