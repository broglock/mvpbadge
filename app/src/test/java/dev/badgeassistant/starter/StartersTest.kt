package dev.badgeassistant.starter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    // Owner, 2026-12-02: the badge's white button covers the bottom, so the line curves over the top and sides.
    private val measure = { size: Float, text: String -> size * 0.55f * text.length } // ~average glyph width

    @Test fun curvedCaptionStaysOffTheBottomAndInsideTheCircle() {
        val a = CaptionArc.layout(368, 368, "Ask me about Sentinel", measure)
        assertTrue(a.radius + a.textSize <= 176f)              // glyphs grow outward from the path
        assertTrue(a.startDeg >= 140f && a.startDeg + a.sweepDeg <= 400f) // nothing between ~4 and ~8 o'clock
        assertTrue(a.textWidth <= a.arcLength)
    }

    @Test fun longLinesShrinkToFit() {
        val short = CaptionArc.layout(368, 368, "Hi", measure)
        val long = CaptionArc.layout(368, 368, "Microsoft MVP Security, ask me about Sentinel and Defender XDR", measure)
        assertTrue(long.textSize < short.textSize)
        assertTrue(long.textWidth <= long.arcLength)
    }
}
