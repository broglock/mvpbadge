package dev.badgeassistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SentenceAccumulatorTest {
    @Test fun splitsCompleteSentencesAndKeepsRemainder() {
        val a = SentenceAccumulator()
        assertEquals(emptyList<String>(), a.push("Hello there"))
        assertEquals(listOf("Hello there."), a.push(". How are"))
        assertEquals(listOf("How are you?"), a.push(" you? I"))
        assertEquals("I", a.flush())
        assertNull(a.flush())
    }

    @Test fun doesNotSplitOnDecimalsOrCommonAbbreviations() {
        val a = SentenceAccumulator()
        assertEquals(emptyList<String>(), a.push("It costs 3.50 dollars, Mr. Smith"))
        assertEquals(listOf("It costs 3.50 dollars, Mr. Smith said."), a.push(" said. "))
    }

    @Test fun blankSentencesAreDropped() {
        assertEquals(emptyList<String>(), SentenceAccumulator().push("  .  "))
    }
}
