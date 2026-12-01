package dev.badgeassistant.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NameMatchTest {
    @Test fun sameIgnoresCaseAndCommonSpellings() {
        assertTrue(NameMatch.same("John", "jon"))
        assertTrue(NameMatch.same("Shawn", "Sean"))
        assertTrue(NameMatch.same("Priya", "priya"))
        assertTrue(NameMatch.same("John Carter", "john"))
        assertFalse(NameMatch.same("John", "Mark"))
        assertFalse(NameMatch.same("Sam", "Tom"))
    }

    @Test fun everydayWordsAreNotShortNames() {
        assertFalse(NameMatch.same("Sam", "some"))
        assertFalse(NameMatch.same("Tom", "time"))
        assertFalse(NameMatch.same("Ben", "been"))
        assertFalse(NameMatch.same("Dan", "done"))
        assertTrue(NameMatch.same("Sam", "sam"))
    }

    private fun person(id: String, name: String, lastMet: Long) = Person(id, name, null, "", "", 0, lastMet, emptyList())

    @Test fun candidatesNewestFirst() {
        val people = listOf(person("a", "John", 100), person("b", "Mark", 300), person("c", "Jon", 200))
        assertEquals(listOf("c", "a"), NameMatch.candidates("John", people).map { it.id })
    }
}
