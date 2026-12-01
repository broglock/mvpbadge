package dev.badgeassistant.core

/**
 * Collects streamed text and hands back whole sentences as soon as they are complete,
 * so speech can start before the full reply has arrived.
 */
class SentenceAccumulator {
    private val buffer = StringBuilder()

    fun push(delta: String): List<String> {
        buffer.append(delta)
        val out = mutableListOf<String>()
        var start = 0
        var i = 0
        while (i < buffer.length - 1) {
            val c = buffer[i]
            if ((c == '.' || c == '!' || c == '?') && buffer[i + 1].isWhitespace() && !isFalseStop(i)) {
                val sentence = buffer.substring(start, i + 1).trim()
                if (sentence.any { it.isLetterOrDigit() }) out += sentence
                start = i + 1
            }
            i++
        }
        buffer.delete(0, start)
        return out
    }

    fun flush(): String? {
        val rest = buffer.toString().trim()
        buffer.clear()
        return rest.takeIf { it.any { ch -> ch.isLetterOrDigit() } }
    }

    private fun isFalseStop(i: Int): Boolean {
        if (buffer[i] != '.') return false
        var j = i
        while (j > 0 && !buffer[j - 1].isWhitespace()) j--
        val word = buffer.substring(j, i).lowercase()
        return word in ABBREVIATIONS
    }

    private companion object {
        val ABBREVIATIONS = setOf("mr", "mrs", "ms", "dr", "st", "vs", "e.g", "i.e")
    }
}
