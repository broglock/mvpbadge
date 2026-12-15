package dev.badgeassistant.wifi

import dev.badgeassistant.scan.Severity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionCheckTest {
    private fun sample(bssid: String, sec: Security = Security.WPA2, at: Long = 0) = ConnSample("Venue", bssid, sec, at)
    private val clean = Interception.Clean

    @Test fun notOnWifiIsNull() {
        assertNull(ConnectionCheck.assess(emptyList(), emptyList(), clean))
    }

    @Test fun cleanProtectedIsInfoOnly() {
        val r = ConnectionCheck.assess(listOf(sample("00:11:22:00:00:01")), emptyList(), clean)!!
        assertEquals(Severity.INFO, r.severity)
    }

    @Test fun openConnectionIsMedium() {
        val r = ConnectionCheck.assess(listOf(sample("00:11:22:00:00:01", Security.OPEN)), emptyList(), clean)!!
        assertEquals(Severity.MEDIUM, r.severity)
    }

    @Test fun onHighTwinIsHigh() {
        val twin = WifiNet("Venue", "66:77:88:00:00:09", "[ESS]", -50, 2437)
        val r = ConnectionCheck.assess(listOf(sample("66:77:88:00:00:09", Security.OPEN)), listOf(WifiFinding(twin, Severity.HIGH, listOf("twin"))), clean)!!
        assertEquals(Severity.HIGH, r.severity)
    }

    @Test fun interceptedIsHigh() {
        val r = ConnectionCheck.assess(listOf(sample("00:11:22:00:00:01")), emptyList(), Interception.Intercepted)!!
        assertEquals(Severity.HIGH, r.severity)
    }

    @Test fun roamingSameMakerIsNormal() {
        val r = ConnectionCheck.assess(listOf(sample("00:11:22:00:00:01", at = 0), sample("00:11:22:00:00:07", at = 2_000)), emptyList(), clean)!!
        assertEquals(Severity.INFO, r.severity)
    }

    @Test fun makerChangeIsMedium() {
        val r = ConnectionCheck.assess(listOf(sample("00:11:22:00:00:01", at = 0), sample("64:77:88:00:00:01", at = 2_000)), emptyList(), clean)!!
        assertEquals(Severity.MEDIUM, r.severity)
    }

    @Test fun weakerSecurityMidSweepIsMedium() {
        val r = ConnectionCheck.assess(listOf(sample("00:11:22:00:00:01", at = 0), sample("00:11:22:00:00:01", Security.WPA1, at = 2_000)), emptyList(), clean)!!
        assertEquals(Severity.MEDIUM, r.severity)
    }

    @Test fun captivePortalIsReportedNotAttack() {
        val r = ConnectionCheck.assess(listOf(sample("00:11:22:00:00:01")), emptyList(), Interception.CaptivePortal)!!
        assertEquals(Severity.INFO, r.severity)
        assertTrue(r.reasons.any { it.contains("sign-in page") })
    }

    // Review 2026-12-02: the spoken reason is the first one, so the worst must come first.
    @Test fun reasonsSortedBySeverity() {
        val twin = WifiNet("Venue", "64:77:88:00:00:09", "[ESS]", -50, 2437)
        val r = ConnectionCheck.assess(listOf(sample("64:77:88:00:00:09", Security.OPEN)), listOf(WifiFinding(twin, Severity.HIGH, listOf("twin"))), Interception.CaptivePortal)!!
        assertTrue(r.reasons.first(), r.reasons.first().contains("suspicious copy"))
    }

    @Test fun roamingToARoutersMadeUpAddressIsNormal() {
        val r = ConnectionCheck.assess(listOf(sample("0C:AC:8A:00:00:01", at = 0), sample("0E:AC:8A:00:00:02", at = 2_000)), emptyList(), clean)!!
        assertEquals(Severity.INFO, r.severity)
    }
}
