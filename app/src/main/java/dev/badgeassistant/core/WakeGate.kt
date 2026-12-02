package dev.badgeassistant.core

/** How easily a persona's name starts a conversation (Settings). */
enum class WakeSensitivity(val label: String, val minConf: Float, val nameFirst: Boolean, val hint: String) {
    HIGH("High", 0f, false, "Any time the name is heard, even mid-sentence. Most false starts."),
    MEDIUM("Medium", 0.75f, false, "Only when the name is heard clearly."),
    LOW("Low", 0.9f, true, "Only a clear name at the start, as in “LiLi, what's…”. Fewest false starts."),
}

/** One word of a wake-word recognizer result, with how sure the recognizer is of it (0-1). */
data class HeardWord(val word: String, val conf: Float)

/** Decides whether a wake-word recognizer result should start a conversation. */
object WakeGate {
    fun accept(words: List<HeardWord>, s: WakeSensitivity): Persona? {
        val hit = words.withIndex().firstOrNull { WakeMatcher.match(it.value.word) != null } ?: return null
        if (s.nameFirst && hit.index != 0) return null
        if (hit.value.conf < s.minConf) return null
        return WakeMatcher.match(hit.value.word)
    }

    private val ITEM = Regex("""\{[^{}]*\}""")
    private val CONF = Regex(""""conf"\s*:\s*([0-9.eE+-]+)""")
    private val WORD = Regex(""""word"\s*:\s*"([^"]*)"""")
    private val TEXT = Regex(""""text"\s*:\s*"([^"]*)"""")

    /** The words of a Vosk result (with `setWords(true)`); without them, the text's words at full confidence. */
    fun words(json: String): List<HeardWord> {
        val result = json.substringAfter("\"result\"", "")
        if (result.isNotEmpty()) {
            val items = ITEM.findAll(result).mapNotNull { m ->
                val word = WORD.find(m.value)?.groupValues?.get(1) ?: return@mapNotNull null
                HeardWord(word, CONF.find(m.value)?.groupValues?.get(1)?.toFloatOrNull() ?: 1f)
            }.toList()
            if (items.isNotEmpty()) return items
        }
        val text = TEXT.find(json)?.groupValues?.get(1) ?: return emptyList()
        return text.split(' ').filter { it.isNotBlank() }.map { HeardWord(it, 1f) }
    }
}
