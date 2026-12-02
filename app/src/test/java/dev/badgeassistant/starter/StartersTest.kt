package dev.badgeassistant.starter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StartersTest {
    private val lines = listOf("Ask me about Sentinel", "MVP · Security", "Coffee? I'm buying")

    @Test fun rotatesEvery30s() {
        assertEquals("Ask me about Sentinel", StarterRotation.current(lines, 0))
        assertEquals("MVP · Security", StarterRotation.current(lines, 30_000))
        assertEquals("Ask me about Sentinel", StarterRotation.current(lines, 95_000))
    }

    @Test fun blankLinesSkipped() {
        assertEquals("MVP · Security", StarterRotation.current(listOf("  ", "MVP · Security", ""), 30_000))
    }

    @Test fun noLinesNoCaption() {
        assertNull(StarterRotation.current(emptyList(), 0))
        assertNull(StarterRotation.current(listOf(" "), 0))
    }
}
