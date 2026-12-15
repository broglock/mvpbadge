package dev.badgeassistant.wifi

import dev.badgeassistant.scan.Severity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiRiskTest {
    private val wpa2 = "[WPA2-PSK-CCMP][RSN-PSK-CCMP][ESS]"
    private fun net(ssid: String, bssid: String, caps: String = wpa2) = WifiNet(ssid, bssid, caps, -60, 2437)
    private fun sev(findings: List<WifiFinding>, bssid: String) = findings.firstOrNull { it.net.bssid == bssid }?.severity

    @Test fun parsesSecurity() {
        assertEquals(Security.WPA2, net("a", "00:11:22:00:00:01", wpa2).security)
        assertEquals(Security.WPA3, net("a", "00:11:22:00:00:01", "[RSN-SAE-CCMP][ESS]").security)
        assertEquals(Security.OPEN, net("a", "00:11:22:00:00:01", "[ESS]").security)
        assertEquals(Security.OWE, net("a", "00:11:22:00:00:01", "[RSN-OWE-CCMP][ESS]").security)
        assertEquals(Security.WEP, net("a", "00:11:22:00:00:01", "[WEP][ESS]").security)
        assertEquals(Security.WPA1, net("a", "00:11:22:00:00:01", "[WPA-PSK-TKIP][ESS]").security)
        assertTrue(net("a", "00:11:22:00:00:01", "[WPA2-PSK-CCMP][WPS][ESS]").wps)
        assertEquals("00:11:22", net("a", "00:11:22:aa:bb:cc").oui)
        assertTrue(net("a", "02:11:22:aa:bb:cc").randomised)
        assertFalse(net("a", "00:11:22:aa:bb:cc").randomised)
    }

    @Test fun weakerTwinIsHigh() {
        val nets = listOf(net("Conf", "00:11:22:00:00:01"), net("Conf", "00:11:22:00:00:02"), net("Conf", "00:11:22:00:00:03"),
            net("Conf", "66:77:88:00:00:09", "[ESS]"))
        val f = WifiRisk.assess(nets)
        assertEquals(Severity.HIGH, sev(f, "66:77:88:00:00:09"))
        assertTrue(f.first { it.net.bssid == "66:77:88:00:00:09" }.reasons.any { it.contains("copy", ignoreCase = true) })
        assertEquals(null, sev(f, "00:11:22:00:00:01"))
    }

    @Test fun pineappleIsHigh() {
        val names = listOf("Free Conference WiFi", "attwifi", "Starbucks WiFi", "HomeNet", "Airport_Free")
        val nets = names.mapIndexed { i, n -> net(n, "02:aa:bb:00:00:0$i", "[ESS]") }
        val f = WifiRisk.assess(nets)
        nets.forEach { assertEquals(it.ssid, Severity.HIGH, sev(f, it.bssid)) }
    }

    @Test fun openIsMedium() {
        assertEquals(Severity.MEDIUM, sev(WifiRisk.assess(listOf(net("Cafe", "00:11:22:00:00:01", "[ESS]"))), "00:11:22:00:00:01"))
    }

    @Test fun oweIsNotFlagged() {
        assertEquals(null, sev(WifiRisk.assess(listOf(net("Cafe", "00:11:22:00:00:01", "[RSN-OWE-CCMP][ESS]"))), "00:11:22:00:00:01"))
    }

    @Test fun wepAndTkipAreMedium() {
        val f = WifiRisk.assess(listOf(net("Old", "00:11:22:00:00:01", "[WEP][ESS]"), net("Old2", "00:11:22:00:00:02", "[WPA-PSK-TKIP][ESS]")))
        assertEquals(Severity.MEDIUM, sev(f, "00:11:22:00:00:01"))
        assertEquals(Severity.MEDIUM, sev(f, "00:11:22:00:00:02"))
    }

    @Test fun otherMakerTwinIsMedium() {
        val nets = (1..4).map { net("Conf", "00:11:22:00:00:0$it") } + net("Conf", "64:77:88:00:00:09")
        assertEquals(Severity.MEDIUM, sev(WifiRisk.assess(nets), "64:77:88:00:00:09"))
    }

    // Device, 2026-12-02: a home router's extra radios use made-up (locally administered) addresses.
    @Test fun routerExtraRadiosAreNormal() {
        val nets = listOf(net("BELL051", "0C:AC:8A:00:00:01"), net("BELL051", "0E:AC:8A:00:00:02"),
            net("BELL051", "0E:AC:8A:00:00:03"), net("BELL051", "12:92:4A:00:00:04"))
        assertTrue(WifiRisk.assess(nets).none { it.severity == Severity.MEDIUM || it.severity == Severity.HIGH })
    }

    @Test fun baitNameIsMedium() {
        val f = WifiRisk.assess(listOf(net("Free Conference WiFi", "00:11:22:00:00:01"), net("Free_Airport_WiFi", "00:11:22:00:00:02")))
        assertEquals(Severity.MEDIUM, sev(f, "00:11:22:00:00:01"))
        assertEquals(Severity.MEDIUM, sev(f, "00:11:22:00:00:02"))
    }

    @Test fun wpsIsLow() {
        assertEquals(Severity.LOW, sev(WifiRisk.assess(listOf(net("Home", "00:11:22:00:00:01", "[WPA2-PSK-CCMP][WPS][ESS]"))), "00:11:22:00:00:01"))
    }

    @Test fun hiddenIsInfo() {
        assertEquals(Severity.INFO, sev(WifiRisk.assess(listOf(net("", "00:11:22:00:00:01"))), "00:11:22:00:00:01"))
    }

    @Test fun bigVenueIsNormal() {
        val nets = (1..40).map { net("Venue", "00:11:22:00:00:%02x".format(it)) }
        assertTrue(WifiRisk.assess(nets).none { it.severity != Severity.INFO })
    }

    // Review 2026-12-02: PineAP sends all its names from one address.
    @Test fun pineappleOneAddressManyNames() {
        val names = listOf("Free Conference WiFi", "attwifi", "Starbucks WiFi", "HomeNet", "Airport_Free")
        val f = WifiRisk.assess(names.map { net(it, "02:aa:bb:00:00:01", "[ESS]") })
        assertEquals(5, f.count { it.severity == Severity.HIGH })
    }

    @Test fun venueRadioWithRelatedNamesIsNotPineapple() {
        val names = listOf("Conf", "Conf-Staff", "Conf-Guest", "eduroam", "Free Hotel WiFi")
        val f = WifiRisk.assess(names.mapIndexed { i, n -> net(n, "00:11:22:00:00:0$i") })
        assertTrue(f.none { it.severity == Severity.HIGH })
    }

    @Test fun enterpriseMultiPrefixIsNormal() {
        val nets = (1..20).map { net("Venue", "00:11:22:00:00:%02x".format(it)) } +
            (1..12).map { net("Venue", "00:33:44:00:00:%02x".format(it)) } + (1..8).map { net("Venue", "00:55:66:00:00:%02x".format(it)) }
        assertTrue(WifiRisk.assess(nets).none { it.severity == Severity.MEDIUM || it.severity == Severity.HIGH })
    }

    @Test fun venueNamesAreNotBait() {
        listOf("Conference WiFi", "Hotel WiFi", "Guest WiFi").forEach { assertFalse(it, WifiRisk.isBait(it)) }
        assertTrue(WifiRisk.isBait("Free Conference WiFi"))
    }
}
