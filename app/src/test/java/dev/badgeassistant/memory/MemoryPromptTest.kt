package dev.badgeassistant.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryPromptTest {
    private val now = 1_000_000_000_000L
    private val hour = 3_600_000L

    private fun person(id: String, name: String, lastMet: Long, note: String = "note of $name", summary: String = "summary of $name") =
        Person(id, name, "Contoso", note, summary, 0, lastMet,
            listOf(Meeting("m-$id", lastMet - 60_000, lastMet, emptyList(), summary = "last chat with $name", pendingSummary = false)))

    @Test fun emptyMemoryIsEmpty() {
        assertEquals("", MemoryPrompt.context(Memory(), "hi", now))
    }

    @Test fun listsPeopleNewestFirstWithTimeSince() {
        val m = Memory(people = listOf(person("a", "Mark", now - 3 * 24 * hour), person("b", "John", now - 4 * hour)))
        val c = MemoryPrompt.context(m, "hi", now)
        assertTrue(c.indexOf("John") in 0 until c.indexOf("Mark"))
        assertTrue(c.contains(RelativeTime.spoken(now, now - 4 * hour)))
        assertTrue(c.contains("summary of John"))
    }

    @Test fun mentionedPersonGetsFullNote() {
        val m = Memory(people = listOf(person("a", "Mark", now - hour), person("b", "John", now - 2 * hour)))
        val c = MemoryPrompt.context(m, "what did John say", now)
        assertTrue(c.contains("note of John"))
        assertTrue(c.contains("last chat with John"))
        assertFalse(c.contains("note of Mark"))
    }

    @Test fun capsPeople() {
        val people = (1..60).map { person("p$it", "Name$it", now - it * hour) }
        val c = MemoryPrompt.context(Memory(people = people), "hi", now, maxPeople = 50)
        assertTrue(c.contains("Name50 "))
        assertFalse(c.contains("Name51 "))
    }

    @Test fun recordingsIncluded() {
        val r = Recording("r1", "Zero Trust keynote", now - 2 * hour, now - hour, "/x.m4a", emptyList(),
            "why zero trust matters", listOf("never trust, always verify"), listOf("start with identity"), false)
        val plain = MemoryPrompt.context(Memory(recordings = listOf(r)), "hi", now)
        assertTrue(plain.contains("Zero Trust keynote"))
        assertFalse(plain.contains("never trust, always verify"))
        val asked = MemoryPrompt.context(Memory(recordings = listOf(r)), "what was the zero trust talk about", now)
        assertTrue(asked.contains("never trust, always verify"))
    }
}
