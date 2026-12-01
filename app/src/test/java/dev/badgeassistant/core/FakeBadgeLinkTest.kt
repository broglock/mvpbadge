package dev.badgeassistant.core

import app.cash.turbine.test
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class FakeBadgeLinkTest {
    @Test fun showUpdatesShown() = runTest {
        val b = FakeBadgeLink()
        b.show(Persona.LEEROY, AvatarState.TALKING)
        assertEquals(Persona.LEEROY to AvatarState.TALKING, b.shown.value)
    }

    @Test fun simulateTapEmitsTap() = runTest {
        val b = FakeBadgeLink()
        b.events.test {
            b.simulateTap()
            assertEquals(BadgeEvent.Tap, awaitItem())
        }
    }
}
