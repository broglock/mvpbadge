package dev.badgeassistant.scan

import dev.badgeassistant.core.Persona
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanVoiceTest {
    private fun dev(severity: Severity): Sighting = when (severity) {
        Severity.HIGH -> Sighting("H", DeviceKind.OTHER, null, 0, 0, 1, -60, -60, -60, true, null, emptySet(), emptySet(), null, true, 0x0400)
        Severity.MEDIUM -> Sighting("M", DeviceKind.OTHER, null, 0, 0, 1, -60, -60, -60, true, null, emptySet(), emptySet(), null, true, Risk.MAJOR_PHONE)
        Severity.LOW -> Sighting("L", DeviceKind.OTHER, null, 0, 0, 1, -60, -60, -60, true, null, emptySet(), emptySet())
        Severity.INFO -> Sighting("I", DeviceKind.OTHER, null, 0, 0, 1, -60, -60, -60, false, null, emptySet(), emptySet())
    }

    private fun list(high: Int = 0, medium: Int = 0, low: Int = 0, info: Int = 0): List<Sighting> =
        List(high) { dev(Severity.HIGH).copy(address = "H$it") } +
            List(medium) { dev(Severity.MEDIUM).copy(address = "M$it") } +
            List(low) { dev(Severity.LOW).copy(address = "L$it") } +
            List(info) { dev(Severity.INFO).copy(address = "I$it") }

    @Test fun empty() {
        assertTrue(ScanVoice.summary(emptyList(), Persona.LILI).contains("All clear"))
    }

    @Test fun lowOnlyIsBoring() {
        val s = ScanVoice.summary(list(low = 34), Persona.LILI)
        assertTrue(s, s.contains("boring", ignoreCase = true))
        assertTrue(s, s.contains("34 low risk devices"))
    }

    @Test fun highLeadsWithWow() {
        val s = ScanVoice.summary(list(high = 2, low = 5), Persona.LILI)
        assertTrue(s, s.startsWith("Wow"))
        assertTrue(s, s.contains("2 high risk devices"))
        assertTrue(s, s.contains("5 low risk"))
    }

    @Test fun singleHighUsesSingular() {
        val s = ScanVoice.summary(list(high = 1), Persona.LEEROY)
        assertTrue(s, s.contains("1 high risk device near you") || s.contains("1 high risk device."))
    }

    @Test fun mediumUsesOhMyForLili() {
        val s = ScanVoice.summary(list(medium = 2, low = 34), Persona.LILI)
        assertTrue(s, s.contains("Oh my"))
        assertTrue(s, s.contains("2 medium risk"))
    }

    @Test fun onlyInfoIsNothingRisky() {
        val s = ScanVoice.summary(list(info = 3), Persona.LEEROY)
        assertTrue(s, s.contains("nothing risky", ignoreCase = true))
    }
}
