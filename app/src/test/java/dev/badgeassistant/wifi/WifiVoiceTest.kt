package dev.badgeassistant.wifi

import dev.badgeassistant.core.Persona
import dev.badgeassistant.scan.Severity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiVoiceTest {
    private fun f(sev: Severity, i: Int) = WifiFinding(WifiNet("n$i", "00:11:22:00:00:%02x".format(i), "[ESS]", -60, 2437), sev, listOf("why"))
    private fun done(vararg sev: Severity, connection: ConnectionReport? = null) =
        WifiScanResult.Done(sev.mapIndexed { i, s -> f(s, i) }, connection, networks = 20)

    @Test fun highLeadsWithWow() {
        assertTrue(WifiVoice.summary(done(Severity.HIGH, Severity.MEDIUM), Persona.LILI).startsWith("Wow"))
    }

    @Test fun mediumIsOhMy() {
        assertTrue(WifiVoice.summary(done(Severity.MEDIUM, Severity.LOW), Persona.LILI).startsWith("Oh my"))
    }

    @Test fun allLowIsPrettyBoring() {
        assertTrue(WifiVoice.summary(done(Severity.LOW, Severity.LOW), Persona.LILI).startsWith("Pretty boring"))
        assertTrue(WifiVoice.summary(done(), Persona.LILI).startsWith("Pretty boring"))
    }

    @Test fun connectionHighIsSaidFirst() {
        val line = WifiVoice.summary(done(Severity.MEDIUM, connection = ConnectionReport("Venue", Severity.HIGH, listOf("intercepted"))), Persona.LEEROY)
        assertTrue(line, line.lowercase().indexOf("your connection") in 0 until line.lowercase().indexOf("network"))
    }

    @Test fun throttledScanIsNotAllClear() {
        val line = WifiVoice.summary(WifiScanResult.Failed(Why.THROTTLED_NO_RESULTS), Persona.LILI).lowercase()
        assertFalse(line.contains("all clear")); assertFalse(line.contains("nothing"))
        assertTrue(line.contains("minute"))
    }

    @Test fun locationOffExplains() {
        assertTrue(WifiVoice.summary(WifiScanResult.Failed(Why.LOCATION_OFF), Persona.LILI).lowercase().contains("location"))
    }
}
