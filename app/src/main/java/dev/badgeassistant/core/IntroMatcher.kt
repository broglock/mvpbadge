package dev.badgeassistant.core

/** True when the whole utterance is a "who are you?" question (not a longer question that starts that way). */
object IntroMatcher {
    private val LEADING = setOf("hey", "so", "and", "lili", "lily", "leeroy", "leroy")
    private val TRAILING = setOf("exactly", "again", "then")
    private val PHRASES = setOf(
        "who are you", "who r you", "whos this", "who is this", "what are you",
        "introduce yourself", "tell me about yourself",
    )

    fun matches(utterance: String): Boolean {
        val words = utterance.lowercase()
            .replace("'", "").replace("’", "")
            .replace(Regex("[^a-z ]"), " ")
            .split(' ').filter { it.isNotBlank() }
            .toMutableList()
        while (words.isNotEmpty() && words.first() in LEADING) words.removeAt(0)
        if (words.isNotEmpty() && words.last() in TRAILING) words.removeAt(words.lastIndex)
        return words.joinToString(" ") in PHRASES
    }
}
