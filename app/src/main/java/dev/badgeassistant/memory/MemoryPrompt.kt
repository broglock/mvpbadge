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
                sb.append("last met ").append(RelativeTime.spoken(nowMs, p.lastMetMs)).append(" ago, ")
                    .append(meets).append(if (meets == 1) " meeting" else " meetings")
                if (p.summary.isNotBlank()) sb.append(": ").append(p.summary)
            }
        }
        if (recordings.isNotEmpty()) {
            sb.append("\nRecordings, most recent first:")
            recordings.forEach { r ->
                sb.append("\n- ").append(r.title).append(", ").append(RelativeTime.spoken(nowMs, r.startMs)).append(" ago")
                r.summary?.let { sb.append(": ").append(it) }
            }
        }

        val mentionedPeople = memory.people.filter { p -> words.any { NameMatch.same(it, p.name) } }
        val mentionedRecordings = memory.recordings.filter { r ->
            r.title.lowercase().split(Regex("[^a-z]+")).filter { it.length >= 4 }.any { it in words }
        }
        if (mentionedPeople.isNotEmpty() || mentionedRecordings.isNotEmpty()) {
            sb.append("\nDetails:")
            mentionedPeople.forEach { p ->
                sb.append("\n").append(p.name).append(": ").append(p.note)
                p.meetings.maxByOrNull { it.startMs }?.summary?.let { sb.append(" Last conversation: ").append(it) }
            }
            mentionedRecordings.forEach { r ->
                sb.append("\n").append(r.title).append(": ")
                if (r.keyPoints.isNotEmpty()) sb.append("Key points: ").append(r.keyPoints.joinToString("; ")).append(". ")
                if (r.takeaways.isNotEmpty()) sb.append("Takeaways: ").append(r.takeaways.joinToString("; ")).append('.')
            }
        }
        return sb.toString()
    }
}
