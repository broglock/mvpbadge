package dev.badgeassistant.memory

/**
 * What the badge remembers, as extra system-prompt text: a compact list of recent people and
 * recordings, plus full details of any person or recording the owner just mentioned.
 */
object MemoryPrompt {
    private const val HEADER = "What you remember about people the owner met and talks the owner recorded. " +
        "Use it when it helps answer; never read it out as a list."

    fun context(memory: Memory, utterance: String, nowMs: Long, maxPeople: Int = 50, maxRecordings: Int = 10): String {
        if (memory.people.isEmpty() && memory.recordings.isEmpty()) return ""
        val people = memory.people.sortedByDescending { it.lastMetMs }.take(maxPeople)
        val recordings = memory.recordings.sortedByDescending { it.startMs }.take(maxRecordings)
        val words = utterance.lowercase().split(Regex("[^a-z]+")).filter { it.isNotBlank() }

        val sb = StringBuilder(HEADER)
        if (people.isNotEmpty()) {
            sb.append("\nPeople, most recent first:")
            people.forEach { p ->
                val meets = p.meetings.size
                sb.append("\n- ").append(p.name).append(' ')
                p.detail?.let { sb.append("(").append(it).append(") ") }
                sb.append("last met ").append(RelativeTime.ago(nowMs, p.lastMetMs)).append(", ")
                    .append(meets).append(if (meets == 1) " meeting" else " meetings")
                if (p.summary.isNotBlank()) sb.append(": ").append(p.summary)
            }
        }
        if (recordings.isNotEmpty()) {
            sb.append("\nRecordings, most recent first:")
            recordings.forEach { r ->
                sb.append("\n- ").append(r.title).append(", ").append(RelativeTime.ago(nowMs, r.startMs))
                r.summary?.let { sb.append(": ").append(it) }
            }
        }

        val firstNameMatches = memory.people.filter { p -> words.any { NameMatch.same(it, p.name) } }
        // A full name in the question ("tell me about John Smith") narrows it to that person.
        val fullNameMatches = firstNameMatches.filter { p ->
            val parts = p.name.lowercase().split(Regex("[^a-z]+")).filter { it.isNotBlank() }
            parts.size >= 2 && parts.drop(1).all { it in words }
        }
        val mentionedPeople = fullNameMatches.ifEmpty { firstNameMatches }
        val mentionedRecordings = memory.recordings.filter { r ->
            r.title.lowercase().split(Regex("[^a-z]+")).filter { it.length >= 4 }.any { it in words }
        }
        if (mentionedPeople.isNotEmpty() || mentionedRecordings.isNotEmpty()) {
            sb.append("\nDetails:")
            mentionedPeople.forEach { p -> sb.append("\n").append(personDetails(p, nowMs)) }
            // Same first name, question doesn't say which: ask by full name ("John Smith or John Brady?").
            mentionedPeople.groupBy { first(it.name) }.values.filter { it.size > 1 }.forEach { same ->
                sb.append("\nIf the owner asks about one of these without saying which, ask exactly: \"")
                    .append(orList(labels(same, nowMs))).append("?\"")
            }
            mentionedRecordings.forEach { r ->
                sb.append("\n").append(r.title).append(": ")
                if (r.keyPoints.isNotEmpty()) sb.append("Key points: ").append(r.keyPoints.joinToString("; ")).append(". ")
                if (r.takeaways.isNotEmpty()) sb.append("Takeaways: ").append(r.takeaways.joinToString("; ")).append('.')
            }
        }
        return sb.toString()
    }

    /** Everything known about one person, for "tell me about John": times met, the note, every conversation. */
    private fun personDetails(p: Person, nowMs: Long): String {
        val sb = StringBuilder(p.name)
        p.detail?.let { sb.append(" (").append(it).append(")") }
        val meets = p.meetings.size
        val firstMet = p.meetings.minOfOrNull { it.startMs } ?: p.createdMs
        sb.append(": met ").append(meets).append(if (meets == 1) " time" else " times")
            .append(", first met ").append(RelativeTime.ago(nowMs, firstMet))
            .append(", last met ").append(RelativeTime.ago(nowMs, p.lastMetMs)).append(".")
        if (p.note.isNotBlank()) sb.append(" Note: ").append(p.note)
        val talks = p.meetings.filter { !it.summary.isNullOrBlank() }.sortedByDescending { it.startMs }.take(MAX_MEETINGS)
        if (talks.isNotEmpty()) {
            sb.append(" Conversations, newest first: ")
                .append(talks.joinToString("; ") { "${RelativeTime.ago(nowMs, it.startMs)}: ${it.summary}" })
        }
        return sb.toString()
    }

    /** What to call each same-name person: the full name if those differ, else the name and company or when met. */
    private fun labels(same: List<Person>, nowMs: Long): List<String> {
        val names = same.map { it.name.trim() }
        if (names.toSet().size == names.size) return names
        return same.map { p -> p.detail?.let { "${p.name} from $it" } ?: "the ${p.name} you met ${RelativeTime.ago(nowMs, p.lastMetMs)}" }
    }

    private fun orList(items: List<String>): String =
        if (items.size <= 2) items.joinToString(" or ") else items.dropLast(1).joinToString(", ") + " or " + items.last()

    private fun first(name: String) = name.trim().split(Regex("\\s+")).first().lowercase()

    private const val MAX_MEETINGS = 5
}
