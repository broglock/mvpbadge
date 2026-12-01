package dev.badgeassistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WakeMatcherTest {
    @Test fun matchesLiliSpellings() {
        listOf("lili", "lily", "lilly", "leelee", "Lily").forEach { assertEquals(it, Persona.LILI, WakeMatcher.match(it)) }
    }

    @Test fun matchesLeeroySpellings() {
        listOf("leeroy", "leroy", "lee roy", "Leeroy").forEach { assertEquals(it, Persona.LEEROY, WakeMatcher.match(it)) }
    }

    @Test fun ignoresUnkAndOtherWords() {
        listOf("really", "[unk]", "", "lilies", "royal").forEach { assertNull(it, WakeMatcher.match(it)) }
    }

    @Test fun matchesNameInsideLongerHypothesis() {
        assertEquals(Persona.LILI, WakeMatcher.match("hey lily"))
        assertEquals(Persona.LEEROY, WakeMatcher.match("[unk] leroy"))
    }
}
