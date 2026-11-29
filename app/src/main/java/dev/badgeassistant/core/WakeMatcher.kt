package dev.badgeassistant.core

/** Maps a wake-word recognizer hypothesis to the persona it names, matching whole words only. */
object WakeMatcher {
    private val LILI = Regex("""\b(lili|lily|lilly|leelee)\b""")
    private val LEEROY = Regex("""\b(leeroy|leroy|lee roy)\b""")

    fun match(hypothesis: String): Persona? {
        val h = hypothesis.lowercase()
        return when {
            LEEROY.containsMatchIn(h) -> Persona.LEEROY
            LILI.containsMatchIn(h) -> Persona.LILI
            else -> null
        }
    }
}
