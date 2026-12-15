package dev.badgeassistant.core

/**
 * How easily a persona's name starts a conversation (Settings).
 * [namesOnly]: the recognizer may only choose between the names, so anything name-like ("really")
 * becomes a name, and it reports 1.00 confidence for every hit (device, 2026-12-02). Otherwise it
 * transcribes freely, so only a real name counts and confidence means something.
 */
enum class WakeSensitivity(
    val label: String, val namesOnly: Boolean, val minConf: Float, val nameFirst: Boolean,
    /** Also wake on how "hey lili" is commonly misheard ("hey lady", "he really"), in a short burst only. */
    val soundalikes: Boolean, val hint: String,
) {
    HIGH("High", true, 0f, false, false, "Anything that sounds like a name. Most false starts."),
    // 0.5 and soundalikes: device, 2026-12-02, real "hey lili"s came back as lily(0.74), "hey lady", "he really".
    MEDIUM("Medium", false, 0.5f, false, true, "“Hey LiLi” and the name on its own, heard fairly clearly."),
    LOW("Low", false, 0.9f, true, false, "Only a clear name at the start, as in “LiLi, what's…”. Fewest false starts."),
}

/** One word of a wake-word recognizer result, with how sure the recognizer is of it (0-1). */
data class HeardWord(val word: String, val conf: Float)

/** Decides whether a wake-word recognizer result should start a conversation. */
object WakeGate {
    fun accept(words: List<HeardWord>, s: WakeSensitivity): Persona? {
        val hit = names(words).firstOrNull() ?: return if (s.soundalikes && soundalike(words)) Persona.LILI else null
        if (s.nameFirst && hit.index != 0) return null
        if (hit.conf < s.minConf) return null
        return hit.persona
    }

    /** True if any word (or "lee roy") is a persona name: worth logging even when rejected. */
    fun mentionsName(words: List<HeardWord>): Boolean = names(words).isNotEmpty() || soundalike(words)

    private val GREETINGS = setOf("hey", "hi", "he", "hay", "a")
    private val LIKE_LILI = setOf("really", "lady", "lilly", "lili", "lily", "leely", "lilli")
    private val MERGED = setOf("haley", "hailey", "hayley") // "hey li-" run together

    /** A short burst that is how "hey lili" is often transcribed: "hey lady", "he really", "haley right". */
    private fun soundalike(words: List<HeardWord>): Boolean {
        val w = words.map { it.word.lowercase() }.filter { it != "[unk]" }
        if (w.size <= 3 && (0 until w.size - 1).any { w[it] in GREETINGS && w[it + 1] in LIKE_LILI }) return true
        return w.size <= 2 && w.firstOrNull() in MERGED
    }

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
