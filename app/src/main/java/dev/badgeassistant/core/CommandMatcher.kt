package dev.badgeassistant.core

import dev.badgeassistant.memory.NameMatch

/** A spoken command handled by meetings and recordings instead of a normal reply. */
sealed interface Command {
    data class Meet(val name: String) : Command
    data object StartRecording : Command
    data object StopRecording : Command
}

/** Recognises meet / recording commands and goodbyes in recognised speech. */
object CommandMatcher {
    private val LEADING = setOf("hey", "so", "and", "ok", "okay", "lili", "lily", "lilly", "leeroy", "leroy")
    private val WAKE = setOf("lili", "lily", "lilly", "leeroy", "leroy")
    private val MEET_PREFIXES = listOf(
        listOf("meet", "my", "friend"), listOf("meet", "my", "colleague"), listOf("meet"),
        listOf("this", "is"), listOf("say", "hi", "to"), listOf("say", "hello", "to"),
    )
    // "Meet" is often clipped (the badge mic starts ~1 s after its rings flash); these count only when the
    // whole utterance is just the prefix and a name: "My friend John."
    private val CLIPPED_PREFIXES = listOf(listOf("my", "friend"), listOf("friend"))
    private val START = setOf("start recording", "start a recording", "start the recording", "begin recording")
    private val STOP = setOf("stop recording", "stop the recording", "end recording", "end the recording")

    // Words after "meet"/"this is" that end the name ("John Carter from Contoso").
    private val NAME_ENDS = setOf("from", "at", "with", "who", "and", "she", "he", "they", "is", "works", "the", "our", "my")

    // Everyday phrases that start like an introduction: "this is great", "meet you there", "meet tomorrow".
    private val NOT_NAMES = setOf(
        "great", "good", "weird", "awesome", "cool", "amazing", "nice", "fine", "fun", "crazy", "interesting", "important",
        "it", "that", "this", "what", "how", "why", "when", "where", "you", "me", "him", "her", "them", "us", "everyone",
        "everybody", "someone", "somebody", "there", "here", "tomorrow", "today", "tonight", "later", "soon", "now", "up",
        "again", "a", "an", "the", "my", "your", "our", "so", "really", "very", "not", "just", "all", "going", "taking",
        "said", "says", "was", "has", "had", "will", "can", "told", "wants", "thinks", "hello", "hi",
    )

    // "nice to meet you" / "good to see you" usually open a meeting, so they are not goodbyes.
    private val SIGN_OFFS = listOf(
        "bye", "goodbye", "nice meeting you", "nice talking", "good talking", "great chatting", "great talking",
        "see you later", "see you soon", "see you around", "see you tomorrow", "see you there",
        "talk soon", "talk later", "catch you later", "take care",
    ).map { it.split(' ') }

    fun match(utterance: String): Command? {
        val original = words(utterance, lower = false)
        val lower = original.map { it.lowercase() }.toMutableList()
        var skip = 0
        while (skip < lower.size && lower[skip] in LEADING) skip++
        val w = lower.drop(skip)
        val joined = w.joinToString(" ")
        if (joined in START) return Command.StartRecording
        if (joined in STOP) return Command.StopRecording
        for (prefix in CLIPPED_PREFIXES) {
            val rest = original.drop(skip + prefix.size)
            if (w.size > prefix.size && w.subList(0, prefix.size) == prefix && rest.size in 1..2 &&
                rest.none { it.lowercase() in NAME_ENDS || it.lowercase() in NOT_NAMES }
            ) return Command.Meet(rest.joinToString(" ") { it.replaceFirstChar(Char::uppercaseChar) })
        }
        for (prefix in MEET_PREFIXES) {
            if (w.size > prefix.size && w.subList(0, prefix.size) == prefix) {
                // The name is the next one or two words, up to "from", "at", "who"...: "This is John Carter from Contoso".
                val rest = original.drop(skip + prefix.size)
                val name = rest.takeWhile { it.lowercase() !in NAME_ENDS }.take(2)
                if (name.isEmpty() || name.first().lowercase() in NOT_NAMES) return null
                return Command.Meet(name.joinToString(" ") { it.replaceFirstChar(Char::uppercaseChar) })
            }
        }
        return null
    }

    fun stopRecordingInTranscript(text: String): Boolean {
        val w = words(text, lower = true)
        for (i in w.indices) {
            if (w[i] !in WAKE) continue
            val rest = w.drop(i + 1).take(3).joinToString(" ")
            if (STOP.any { rest.startsWith(it) }) return true
        }
        return false
    }

    fun isGoodbye(ownerText: String, name: String): Boolean {
        val w = words(ownerText, lower = true)
        // Whisper hallucinates a lone "Bye." or "Thank you." on short noise; a real goodbye has more to it.
        if (w.size < 2) return false
        if (SIGN_OFFS.any { contains(w, it) }) return true
        // "thanks John" / "thank you, Jon"
        for (i in w.indices) {
            val thanks = w[i] == "thanks" || (w[i] == "thank" && w.getOrNull(i + 1) == "you")
            if (!thanks) continue
            val after = w.getOrNull(if (w[i] == "thanks") i + 1 else i + 2) ?: continue
            if (NameMatch.same(after, name)) return true
        }
        return false
    }

    private fun contains(w: List<String>, phrase: List<String>): Boolean =
        (0..w.size - phrase.size).any { i -> w.subList(i, i + phrase.size) == phrase }

    private fun words(s: String, lower: Boolean): List<String> =
        (if (lower) s.lowercase() else s)
            .replace("'", "").replace("’", "")
            .replace(Regex("[^A-Za-z ]"), " ")
            .split(' ').filter { it.isNotBlank() }
}
