package dev.badgeassistant.listen

import dev.badgeassistant.memory.Speaker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TurnSplitterTest {
    /** [n] frames of background, with [spans] (from, to inclusive, level) set. */
    private fun track(n: Int, floor: Float, vararg spans: Triple<Int, Int, Float>): FloatArray {
        val a = FloatArray(n) { floor }
        for ((from, to, level) in spans) for (i in from..to) a[i] = level
        return a
    }
    private fun phone(n: Int, vararg spans: Triple<Int, Int, Float>) = track(n, -68f, *spans)
    private fun badge(n: Int, vararg spans: Triple<Int, Int, Float>) = track(n, -83f, *spans)

    @Test fun ownerTurnWhenBadgeLoud() {
        val turns = TurnSplitter.split(phone(100, Triple(10, 30, -40f)), badge(100, Triple(10, 30, -60f)))
        assertEquals(listOf(TurnSpan(10, 30, Speaker.OWNER)), turns)
    }

    @Test fun otherTurnWhenOnlyPhone() {
        val turns = TurnSplitter.split(phone(120, Triple(40, 80, -58f)), badge(120))
        assertEquals(listOf(TurnSpan(40, 80, Speaker.OTHER)), turns)
    }

    @Test fun twoTurnsSplitByPause() {
        val turns = TurnSplitter.split(
            phone(120, Triple(10, 30, -40f), Triple(41, 80, -58f)),
            badge(120, Triple(10, 30, -60f)),
        )
        assertEquals(listOf(TurnSpan(10, 30, Speaker.OWNER), TurnSpan(41, 80, Speaker.OTHER)), turns)
    }

    @Test fun shortPauseDoesNotSplit() {
        val turns = TurnSplitter.split(phone(100, Triple(10, 30, -58f), Triple(34, 60, -58f)), badge(100))
        assertEquals(listOf(TurnSpan(10, 60, Speaker.OTHER)), turns)
    }

    @Test fun longTurnIsSplitAt25s() {
        val turns = TurnSplitter.split(phone(700, Triple(20, 619, -58f)), badge(700))
        assertEquals(3, turns.size)
        assertTrue(turns.all { it.endFrame - it.startFrame + 1 <= 250 })
        assertEquals(20, turns.first().startFrame)
        assertEquals(619, turns.last().endFrame)
    }

    // C1: frames with no badge audio (late start, session restarts, not yet arrived) are NaN, not silence
    @Test fun gapsInBadgeDoNotMakeEveryoneTheOwner() {
        val b = badge(120)
        for (i in 0 until 30) b[i] = Float.NaN
        for (i in 100 until 120) b[i] = Float.NaN
        val turns = TurnSplitter.split(phone(120, Triple(40, 80, -58f)), b)
        assertEquals(listOf(TurnSpan(40, 80, Speaker.OTHER)), turns)
    }

    @Test fun ownerStillFoundAroundGaps() {
        val b = badge(120, Triple(40, 80, -60f))
        for (i in 0 until 30) b[i] = Float.NaN
        val turns = TurnSplitter.split(phone(120, Triple(40, 80, -40f)), b)
        assertEquals(listOf(TurnSpan(40, 80, Speaker.OWNER)), turns)
    }

    @Test fun mostlyUncoveredTurnIsUnclear() {
        val b = badge(120)
        for (i in 35 until 85) b[i] = Float.NaN
        val turns = TurnSplitter.split(phone(120, Triple(40, 80, -58f)), b)
        assertEquals(listOf(TurnSpan(40, 80, Speaker.UNCLEAR)), turns)
    }

    // Device tests 2026-12-01: the owner rose 15-27 dB on the badge, the other person 13-17.5 dB.
    // Only clear cases get a live label; the rest are UNCLEAR and Claude labels them afterwards.
    @Test fun inBetweenBadgeRiseIsUnclear() {
        val turns = TurnSplitter.split(phone(120, Triple(40, 80, -50f)), badge(120, Triple(40, 80, -67f))) // badge +16 dB
        assertEquals(listOf(TurnSpan(40, 80, Speaker.UNCLEAR)), turns)
    }

    @Test fun noBadgeIsUnclear() {
        val turns = TurnSplitter.split(phone(100, Triple(10, 30, -50f)), null)
        assertEquals(listOf(TurnSpan(10, 30, Speaker.UNCLEAR)), turns)
    }

    @Test fun openTurnOmittedUntilClosed() {
        val p = phone(60, Triple(30, 59, -50f))
        assertEquals(emptyList<TurnSpan>(), TurnSplitter.split(p, badge(60), closed = false))
        assertEquals(listOf(TurnSpan(30, 59, Speaker.OTHER)), TurnSplitter.split(p, badge(60), closed = true))
    }

    @Test fun levelsOfSilenceAndTone() {
        val silent = Levels.frameDb(ShortArray(1600))
        assertEquals(1, silent.size)
        assertTrue(silent[0] <= -90f)
        val square = ShortArray(1600) { if (it % 2 == 0) Short.MAX_VALUE else (-Short.MAX_VALUE).toShort() }
        assertEquals(0f, Levels.frameDb(square)[0], 1f)
    }
}
