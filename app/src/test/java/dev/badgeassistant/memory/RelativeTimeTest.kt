package dev.badgeassistant.memory

import org.junit.Assert.assertEquals
import org.junit.Test

class RelativeTimeTest {
    private val now = 1_000_000_000_000L
    private val min = 60_000L
    private val hour = 60 * min
    private val day = 24 * hour

    private fun ago(ms: Long) = RelativeTime.spoken(now, now - ms)

    @Test fun phrases() {
        assertEquals("just now", ago(30_000))
        assertEquals("a few minutes", ago(3 * min))
        assertEquals("about an hour", ago(55 * min))
        assertEquals("a few hours", ago(4 * hour))
        assertEquals("yesterday", ago(26 * hour))
        assertEquals("a few days", ago(3 * day))
        assertEquals("about two weeks", ago(14 * day))
        assertEquals("about four months", ago(120 * day))
        assertEquals("over a year", ago(400 * day))
    }

    @Test fun agoReadsNaturally() {
        assertEquals("just now", RelativeTime.ago(now, now - 30_000))
        assertEquals("yesterday", RelativeTime.ago(now, now - 26 * hour))
        assertEquals("a few hours ago", RelativeTime.ago(now, now - 4 * hour))
        assertEquals("about four months ago", RelativeTime.ago(now, now - 120 * day))
    }
}
