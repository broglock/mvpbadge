package dev.badgeassistant.core

/**
 * During a conversation the wake-word listener is off, so "Leeroy, what do you think?" arrives as
 * ordinary speech. A line that starts with a persona's name switches to that persona; the rest of the
 * line (possibly empty) is the question.
 */
object PersonaSwitch {
    private val LEADING = Regex("""^\s*(lili|lily|lilly|leelee|leeroy|leroy|lee roy)\b[\s,.!?]*""", RegexOption.IGNORE_CASE)

    fun leading(text: String): Pair<Persona, String>? {
        val m = LEADING.find(text) ?: return null
        val persona = WakeMatcher.match(m.groupValues[1]) ?: return null
        return persona to text.substring(m.range.last + 1).trim()
    }
}
