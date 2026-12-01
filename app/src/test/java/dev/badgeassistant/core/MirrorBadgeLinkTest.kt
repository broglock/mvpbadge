package dev.badgeassistant.core

import app.cash.turbine.test
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class MirrorBadgeLinkTest {
    @Test fun `shows on both badges`() = runTest {
        val phone = FakeBadgeLink()
        val real = FakeBadgeLink()
        MirrorBadgeLink(phone, real).show(Persona.LEEROY, AvatarState.THINKING)
        assertEquals(Persona.LEEROY to AvatarState.THINKING, phone.shown.value)
        assertEquals(Persona.LEEROY to AvatarState.THINKING, real.shown.value)
    }

    @Test fun `taps from either badge come through`() = runTest {
        val phone = FakeBadgeLink()
        val real = FakeBadgeLink()
        MirrorBadgeLink(phone, real).events.test {
            real.simulateTap()
            assertEquals(BadgeEvent.Tap, awaitItem())
            phone.simulateTap()
            assertEquals(BadgeEvent.Tap, awaitItem())
        }
    }
}
