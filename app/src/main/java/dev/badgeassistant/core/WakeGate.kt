package dev.badgeassistant.core

/**
 * How easily a persona's name starts a conversation (Settings).
 * [namesOnly]: the recognizer may only choose between the names, so anything name-like ("really")
 * becomes a name, and it reports 1.00 confidence for every hit (device, 2026-12-02). Otherwise it
 * transcribes freely, so only a real name counts and confidence means something.
 */
enum class WakeSensitivity(val label: String, val namesOnly: Boolean, val minConf: Float, val nameFirst: Boolean, val hint: String) {
    HIGH("High", true, 0f, false, "Anything that sounds like a name. Most false starts."),
    MEDIUM("Medium", false, 0.75f, false, "Only when the name itself is heard clearly."),
    LOW("Low", false, 0.9f, true, "Only a clear name at the start, as in “LiLi, what's…”. Fewest false starts."),
}

/** One word of a wake-word recognizer result, with how sure the recognizer is of it (0-1). */
data class HeardWord(val word: String, val conf: Float)

/** Decides whether a wake-word recognizer result should start a conversation. */
object WakeGate {
    fun accept(words: List<HeardWord>, s: WakeSensitivity): Persona? {
        val hit = names(words).firstOrNull() ?: return null
        if (s.nameFirst && hit.index != 0) return null
        if (hit.conf < s.minConf) return null
        return hit.persona
    }

    /** True if any word (or "lee roy") is a persona name: worth logging even when rejected. */
    fun mentionsName(words: List<HeardWord>): Boolean = names(words).isNotEmpty()

    private data class NameHit(val index: Int, val persona: Persona, val conf: Float)

    private fun names(words: List<HeardWord>): List<NameHit> = words.indices.mapNotNull { i ->
        val w = words[i]
        WakeMatcher.match(w.word)?.let { return@mapNotNull NameHit(i, it, w.conf) }
        val next = words.getOrNull(i + 1) ?: return@mapNotNull null
        // Free transcription may split "Leeroy" in two.
        if (w.word.equals("lee", true) && next.word.equals("roy", true)) NameHit(i, Persona.LEEROY, minOf(w.conf, next.conf)) else null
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
