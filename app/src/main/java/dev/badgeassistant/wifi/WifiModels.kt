package dev.badgeassistant.wifi

import dev.badgeassistant.scan.Severity

/** Network security as Android reports it in a scan result's capabilities string. */
enum class Security(val label: String) {
    OPEN("Open (no password)"), WEP("WEP (broken)"), WPA1("WPA/TKIP (outdated)"), OWE("Enhanced Open"), WPA2("WPA2"), WPA3("WPA3");

    /** Open, WEP and WPA1 are weak; Enhanced Open, WPA2 and WPA3 are treated alike (venues mix them). */
    val strong: Boolean get() = this == OWE || this == WPA2 || this == WPA3

    companion object {
        fun parse(caps: String): Security {
            val c = caps.uppercase()
            return when {
                "SAE" in c -> WPA3
                "OWE" in c -> OWE
                "RSN" in c || "WPA2" in c -> WPA2
                "WPA" in c -> WPA1
                "WEP" in c -> WEP
                else -> OPEN
            }
        }
    }
}

/** One access point from a Wi-Fi scan. */
data class WifiNet(val ssid: String, val bssid: String, val caps: String, val rssi: Int, val freqMhz: Int) {
    val security: Security get() = Security.parse(caps)
    val wps: Boolean get() = "WPS" in caps.uppercase()
    /** The maker part of the hardware address, "AA:BB:CC". */
    val oui: String get() = bssid.uppercase().take(8)
    /** Locally administered address (second-lowest bit of the first byte): made up, not a maker's. */
    val randomised: Boolean get() = (bssid.take(2).toIntOrNull(16) ?: 0) and 0x02 != 0
    /** One radio's address family: everything but the last byte (a radio can broadcast several names). */
    val family: String get() = bssid.uppercase().take(14)
    val hidden: Boolean get() = ssid.isBlank()
    val channel: Int get() = when {
        freqMhz in 2412..2484 -> if (freqMhz == 2484) 14 else (freqMhz - 2407) / 5
        freqMhz in 5000..5900 -> (freqMhz - 5000) / 5
        freqMhz in 5925..7125 -> (freqMhz - 5950) / 5
        else -> 0
    }
}

/** A network worth mentioning, with why. */
data class WifiFinding(val net: WifiNet, val severity: Severity, val reasons: List<String>)
