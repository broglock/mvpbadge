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
    private val START = setOf("start recording", "start a recording", "start the recording", "begin recording")
    private val STOP = setOf("stop recording", "stop the recording", "end recording", "end the recording")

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
        for (prefix in MEET_PREFIXES) {
            if (w.size > prefix.size && w.subList(0, prefix.size) == prefix) {
                val name = original.drop(skip + prefix.size)
                if (name.size in 1..2) return Command.Meet(name.joinToString(" ") { it.replaceFirstChar(Char::uppercaseChar) })
                return null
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
