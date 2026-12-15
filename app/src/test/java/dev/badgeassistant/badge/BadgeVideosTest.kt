package dev.badgeassistant.badge

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BadgeVideosTest {
    // Device, 2026-12-01: the trash in the badge's swipe-down menu wiped its media folder.
    @Test fun missingChosenVideoNeedsRestoring() {
        assertTrue(BadgeVideos.needsRestore("mvp_cog", emptyList()))
        assertTrue(BadgeVideos.needsRestore("mvp_cog", listOf("v_defender.avi")))
    }

    @Test fun presentOrUnknownDoesNot() {
        assertFalse(BadgeVideos.needsRestore("mvp_cog", listOf("v_mvp_cog.avi")))
        assertFalse(BadgeVideos.needsRestore(null, emptyList()))   // never chose one
        assertFalse(BadgeVideos.needsRestore("mvp_cog", null))      // listing failed: don't guess
    }
}
