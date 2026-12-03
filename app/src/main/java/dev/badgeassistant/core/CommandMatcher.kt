package dev.badgeassistant.core

import dev.badgeassistant.memory.NameMatch

/** A spoken command handled by the app instead of a normal reply. */
sealed interface Command {
    /**
     * An introduction; [relation] ("wife", "neighbour") when the owner said how they know them. [introduced] is false
     * for lines with no "meet"/"this is"/"say hi to" ("Anna, my wife", but also "call my mom"): those may only
     * greet a close contact, never start a networking meeting.
     */
    data class Meet(val name: String, val relation: String? = null, val introduced: Boolean = true) : Command
    data object StartRecording : Command
    data object StopRecording : Command
    data object ShowCard : Command
    data object ShowLinkedIn : Command
    data object HideCard : Command
    data object ScanWifi : Command
    data class StartTimer(val minutes: Int) : Command
    data object ShowStarters : Command
    data object HideStarters : Command
}

/** What the app did with a [Command]. */
sealed interface CommandOutcome {
    data object NotHandled : CommandOutcome
    /** Handled: speak [say] (if any) and end the conversation. */
    data class Done(val say: String? = null) : CommandOutcome
    /**
     * Handled: add [context] to the prompt for the rest of the conversation and reply to the same line;
     * [onReply] gets that reply (a close contact's greeting, remembered so it isn't repeated).
     */
    data class Continue(val context: String, val onReply: (String) -> Unit = {}) : CommandOutcome
}

/** Relationship words that mark someone close ("my wife Anna"); "friend" and "colleague" stay networking. */
object Relations {
    val WORDS = setOf(
        "wife", "husband", "partner", "son", "daughter", "mum", "mom", "mother", "dad", "father",
        "brother", "sister", "neighbour", "neighbor", "grandma", "grandpa", "aunt", "uncle", "cousin",
        "girlfriend", "boyfriend", "fiance", "fiancee", "spouse", "niece", "nephew", "grandson", "granddaughter",
        "grandmother", "grandfather", "kid", "stepson", "stepdaughter", "boss",
        "dog", "cat", "puppy", "pup", "kitten", "pet",
    )

    /** "my son-in-law" → "son in law", "My Dog" → "dog": how relationships are compared. */
    fun normalise(s: String): String =
        s.lowercase().replace("é", "e").replace(Regex("[^a-z]+"), " ").trim().removePrefix("my ").trim()

    /** True if LiLi can recognise this relationship when it's said: one of [WORDS], or "<word> in law". */
    fun known(s: String): Boolean {
        val n = normalise(s)
        val parts = n.split(' ')
        return n in WORDS || (parts.size == 3 && parts[0] in WORDS && parts[1] == "in" && parts[2] == "law")
    }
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
    private val INTRO_PREFIXES = listOf(listOf("meet"), listOf("this", "is"), listOf("say", "hi", "to"), listOf("say", "hello", "to"))
    private val SHOW_CARD = setOf("show my card", "show me my card", "show my business card", "show my contact card")
    // "my linkedin" alone: the badge mic often clips "show".
    private val SHOW_LINKEDIN = setOf("show my linkedin", "show my linkedin code", "show my linkedin qr", "my linkedin", "my linkedin code")
    private val HIDE_CARD = setOf("hide my card", "hide the card", "hide my linkedin", "hide the code")
    private val SCAN_WIFI = setOf(
        "scan wifi", "scan the wifi", "scan for wifi", "check the wifi", "check wifi", "check the wifi networks",
        "scan the wifi networks", "wifi scan",
    )
    private val SHOW_STARTERS = setOf("show my starters", "starters on", "show the starters", "turn on my starters")
    private val HIDE_STARTERS = setOf("hide my starters", "starters off", "hide the starters", "turn off my starters")
    private val UNITS = mapOf(
        "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8,
        "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13, "fourteen" to 14, "fifteen" to 15,
        "sixteen" to 16, "seventeen" to 17, "eighteen" to 18, "nineteen" to 19,
    )
    private val TENS = mapOf("twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90)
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

    /**
     * The command in [utterance]: the whole line, or else one of its sentences, last first. The badge mic starts
     * late, so the owner often repeats: "my LinkedIn. Show my LinkedIn." (device, 2026-12-02).
     */
    fun match(utterance: String): Command? {
        matchLine(utterance)?.let { return it }
        val sentences = utterance.split(Regex("[.!?]+")).map { it.trim() }.filter { it.isNotEmpty() }
        if (sentences.size < 2) return null
        return sentences.asReversed().firstNotNullOfOrNull { matchLine(it) }
    }

    private fun matchLine(utterance: String): Command? {
        val original = words(utterance, lower = false)
        val lower = original.map { it.lowercase() }.toMutableList()
        var skip = 0
        while (skip < lower.size && lower[skip] in LEADING) skip++
        val w = lower.drop(skip)
        val joined = w.joinToString(" ")
        if (joined in START) return Command.StartRecording
        if (joined in STOP) return Command.StopRecording
        val flat = joined.replace("wi fi", "wifi").replace("linked in", "linkedin")
        when (flat) {
            in SHOW_CARD -> return Command.ShowCard
            in SHOW_LINKEDIN -> return Command.ShowLinkedIn
            in HIDE_CARD -> return Command.HideCard
            in SCAN_WIFI -> return Command.ScanWifi
            in SHOW_STARTERS -> return Command.ShowStarters
            in HIDE_STARTERS -> return Command.HideStarters
        }
        if ("timer" in w) return timer(w)
        close(original.drop(skip))?.let { return it }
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

    /** "start a 20 minute timer", "timer for five minutes": 1-120 minutes, else null. */
    private fun timer(w: List<String>): Command? {
        val unit = w.indexOfFirst { it == "minute" || it == "minutes" || it == "min" || it == "mins" }
        if (unit <= 0) return null
        val minutes = number(w.subList(0, unit)) ?: return null
        return if (minutes in 1..120) Command.StartTimer(minutes) else null
    }

    /** The number ending [w]: digits ("20") or words ("twenty", "forty five"). */
    private fun number(w: List<String>): Int? {
        val last = w.last()
        last.toIntOrNull()?.let { return it }
        UNITS[last]?.let { u -> return (w.getOrNull(w.size - 2)?.let { TENS[it] } ?: 0) + u }
        TENS[last]?.let { return it }
        if (last == "hundred") return 100
        return null
    }

    /**
     * An introduction naming the relationship: "meet my wife Anna", "Anna, my wife", "this is my wife, Anna".
     * The whole line must be just the introduction (a name of one or two words besides "my <relation>").
     */
    private fun close(original: List<String>): Command.Meet? {
        val lower = original.map { it.lowercase() }
        val at = (0 until lower.size - 1).firstOrNull { lower[it] == "my" && lower[it + 1] in Relations.WORDS }
            ?: return clipped(original, lower)
        // "my son in law Mark" (the hyphens of "son-in-law" are already gone).
        val inLaw = lower.getOrNull(at + 2) == "in" && lower.getOrNull(at + 3) == "law"
        val relation = if (inLaw) "${lower[at + 1]} in law" else lower[at + 1]
        val used = if (inLaw) at..at + 3 else at..at + 1
        val rest = original.filterIndexed { i, _ -> i !in used }
        val restLower = rest.map { it.lowercase() }
        val prefix = INTRO_PREFIXES.firstOrNull { p -> restLower.size >= p.size && restLower.subList(0, p.size) == p }
        val name = rest.drop(prefix?.size ?: 0)
        if (name.size !in 1..2 || name.any { it.lowercase() in NAME_ENDS || it.lowercase() in NOT_NAMES }) return null
        return Command.Meet(name.joinToString(" ") { it.replaceFirstChar(Char::uppercaseChar) }, relation, introduced = prefix != null)
    }

    /**
     * The badge mic can miss the first second, leaving "daughter Alexandra." of "this is my daughter, Alexandra".
     * Only the whole line counts: a relation word, then one or two capitalised names (the transcriber capitalises
     * names, so "dog food" stays ordinary speech). Never a networking meeting (it has a relation).
     */
    private fun clipped(original: List<String>, lower: List<String>): Command.Meet? {
        if (lower.firstOrNull() !in Relations.WORDS) return null
        val inLaw = lower.getOrNull(1) == "in" && lower.getOrNull(2) == "law"
        val relation = if (inLaw) "${lower[0]} in law" else lower[0]
        val name = original.drop(if (inLaw) 3 else 1)
        if (name.size !in 1..2 || name.any { !it.first().isUpperCase() || it.lowercase() in NAME_ENDS || it.lowercase() in NOT_NAMES }) return null
        return Command.Meet(name.joinToString(" "), relation, introduced = false)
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
            .replace("'", "").replace("’", "").replace("é", "e").replace("É", "E")
            .replace(Regex("[^A-Za-z0-9 ]"), " ")
            .split(' ').filter { it.isNotBlank() }
}
