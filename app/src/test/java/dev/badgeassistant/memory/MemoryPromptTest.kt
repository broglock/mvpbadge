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

    private fun full(id: String, name: String, detail: String, lastMet: Long, meetings: List<Meeting>) =
        Person(id, name, detail, "note of $name", "summary of $name", meetings.minOf { it.startMs }, lastMet, meetings)

    @Test fun fullNamePicksThatPerson() {
        val smith = full("a", "John Smith", "Contoso", now - hour, listOf(Meeting("m1", now - 2 * hour, now - hour, emptyList(), summary = "talked Sentinel", pendingSummary = false)))
        val carter = full("b", "John Carter", "Fabrikam", now - 2 * hour, listOf(Meeting("m2", now - 3 * hour, now - 2 * hour, emptyList(), summary = "talked SOAR", pendingSummary = false)))
        val c = MemoryPrompt.context(Memory(people = listOf(smith, carter)), "tell me about John Smith", now)
        assertTrue(c.contains("note of John Smith"))
        assertFalse(c.contains("note of John Carter"))
    }

    @Test fun ambiguousFirstNameGivesBothAndSaysToAsk() {
        val smith = full("a", "John Smith", "Contoso", now - hour, listOf(Meeting("m1", now - 2 * hour, now - hour, emptyList(), pendingSummary = false)))
        val carter = full("b", "John Carter", "Fabrikam", now - 2 * hour, listOf(Meeting("m2", now - 3 * hour, now - 2 * hour, emptyList(), pendingSummary = false)))
        val c = MemoryPrompt.context(Memory(people = listOf(smith, carter)), "tell me about John", now)
        assertTrue(c.contains("note of John Smith"))
        assertTrue(c.contains("note of John Carter"))
        assertTrue(c, c.contains("\"John Smith or John Carter?\""))
    }

    @Test fun sameFullNameIsToldApartByDetail() {
        val a = full("a", "John", "Contoso", now - hour, listOf(Meeting("m1", now - 2 * hour, now - hour, emptyList(), pendingSummary = false)))
        val b = full("b", "John", "Fabrikam", now - 2 * hour, listOf(Meeting("m2", now - 3 * hour, now - 2 * hour, emptyList(), pendingSummary = false)))
        val c = MemoryPrompt.context(Memory(people = listOf(a, b)), "tell me about John", now)
        assertTrue(c, c.contains("\"John from Contoso or John from Fabrikam?\""))
    }

    @Test fun personDetailsCoverEveryMeetingAndWhenYouMet() {
        val day = 24 * hour
        val meetings = listOf(
            Meeting("m1", now - 120 * day, now - 120 * day + hour, emptyList(), summary = "first chat about XDR", pendingSummary = false),
            Meeting("m2", now - 3 * hour, now - 2 * hour, emptyList(), summary = "follow-up on the rollout", pendingSummary = false),
        )
        val john = full("a", "John Smith", "Contoso", now - 2 * hour, meetings)
        val c = MemoryPrompt.context(Memory(people = listOf(john)), "tell me about John", now)
        assertTrue(c.contains("first chat about XDR"))
        assertTrue(c.contains("follow-up on the rollout"))
        assertTrue(c, c.contains("met 2 times"))
        assertTrue(c, c.contains("first met " + RelativeTime.ago(now, now - 120 * day)))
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
