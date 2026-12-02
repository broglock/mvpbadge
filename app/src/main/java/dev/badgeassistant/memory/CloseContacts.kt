package dev.badgeassistant.memory

import dev.badgeassistant.core.Command

/**
 * Someone close to the owner (People → Close to me): introducing them gets a tailored greeting from
 * [notes], then a normal chat. Never recorded (design 2026-12-02, close contacts).
 */
data class CloseContact(
    val id: String,
    val first: String,
    val surname: String = "",
    /** Who they are to the owner, as the owner says it: "my wife", "my neighbour". */
    val relation: String,
    /** The owner's own words on how to greet them. Guidance for Claude, never read out. */
    val notes: String,
) {
    val fullName: String get() = listOf(first, surname).filter { it.isNotBlank() }.joinToString(" ")
}

fun Memory.withContact(c: CloseContact): Memory =
    copy(contacts = if (contacts.any { it.id == c.id }) contacts.map { if (it.id == c.id) c else it } else contacts + c)

fun Memory.withoutContact(id: String): Memory = copy(contacts = contacts.filterNot { it.id == id })

/**
 * Which close contact an introduction means. It counts only when the owner names the relationship
 * ("my wife Anna") or the saved surname ("Anna Smith"): a first name alone never matches, so a stranger
 * with the same name doesn't hear greetings built from private notes.
 */
object ContactMatch {
    private val SAME = listOf(setOf("neighbour", "neighbor"), setOf("mum", "mom", "mother"), setOf("dad", "father"))

    fun find(meet: Command.Meet, contacts: List<CloseContact>): CloseContact? {
        val words = meet.name.trim().split(Regex("""\s+""")).filter { it.isNotBlank() }
        val first = words.firstOrNull() ?: return null
        val surname = words.getOrNull(1)
        return contacts.firstOrNull { c ->
            NameMatch.same(first, c.first) &&
                (surname == null || (c.surname.isNotBlank() && NameMatch.same(surname, c.surname))) &&
                when {
                    meet.relation != null -> sameRelation(meet.relation, c.relation)
                    else -> surname != null
                }
        }
    }

    private fun sameRelation(said: String, saved: String): Boolean {
        val a = said.lowercase().trim().split(Regex("""\s+""")).last()
        val b = saved.lowercase().trim().split(Regex("""\s+""")).last()
        return a == b || SAME.any { a in it && b in it }
    }
}

/** Where an introduction goes. */
sealed interface MeetRoute {
    data object None : MeetRoute
    data class Close(val contact: CloseContact) : MeetRoute
    data class Networking(val name: String) : MeetRoute
}

/**
 * A close contact gets the greeting (whatever the switch); otherwise only a real introduction ("meet …",
 * "this is …") with "Conversations and recordings" on starts a networking meeting. "Call my mom" goes nowhere.
 */
object MeetRouting {
    fun route(meet: Command.Meet, contacts: List<CloseContact>, conversationsOn: Boolean): MeetRoute {
        ContactMatch.find(meet, contacts)?.let { return MeetRoute.Close(it) }
        // Someone named by relationship ("my wife Anna") is never a networking meeting, saved or not: unsaved, they
        // just get a normal chat (owner, 2026-12-02).
        return if (meet.introduced && meet.relation == null && conversationsOn) MeetRoute.Networking(meet.name) else MeetRoute.None
    }
}

/** The extra prompt text for greeting a close contact; it stays for the rest of that conversation. */
object GreetingPrompt {
    fun context(c: CloseContact, recent: List<String>): String = buildString {
        append("The owner is introducing ${c.fullName} (${c.relation}) to you, and they can hear you through the badge. ")
        append("Greet them in one or two short spoken sentences, in your own voice. ")
        append("The owner's guidance for this person: \"${c.notes}\". Use it for the spirit and topics of your greeting; ")
        append("do not read these notes out or mention that you were given them. ")
        append("Playful teasing is welcome but keep it affectionate and never mean. ")
        append("For the rest of this conversation you're talking with ${c.first} and the owner; keep the same tone.")
        if (recent.isNotEmpty()) {
            append(" Earlier greetings to ${c.first}, don't repeat them: ")
            append(recent.joinToString(" | ") { "\"$it\"" })
        }
    }
}
