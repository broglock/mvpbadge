package dev.badgeassistant.core

/**
 * Recognises a reply that only closes the conversation ("thanks", "that's all", "stop", "goodbye",
 * "I don't need anything, thanks"). Anything with real content left over is a question, so
 * "thanks, what's the weather" does not end the session.
 */
object EndMatcher {
    /** Phrases that on their own mean "we're done", longest first so they are removed whole. */
    private val closers = listOf(
        "i don't need anything", "i do not need anything", "that's all for now", "that is all", "that's all",
        "that's it", "nothing else", "never mind", "no thank you", "thank you", "no thanks", "i'm done",
        "i am done", "goodbye", "good bye", "thanks", "bye", "stop", "done",
    )

    /** Words that may surround a closer without changing its meaning. */
    private val filler = setOf("ok", "okay", "alright", "all", "right", "great", "cool", "please", "for", "now", "then", "so", "very", "much", "no", "and")

    fun matches(utterance: String): Boolean {
        var text = " " + utterance.lowercase().replace(Regex("[^a-z' ]"), " ").replace(Regex("\\s+"), " ").trim() + " "
        var found = false
        for (c in closers) {
            val padded = " $c "
            while (text.contains(padded)) {
                text = text.replace(padded, " ")
                found = true
            }
        }
        return found && text.split(' ').filter { it.isNotBlank() }.all { it in filler }
    }
}
