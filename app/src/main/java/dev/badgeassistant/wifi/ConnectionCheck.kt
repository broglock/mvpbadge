package dev.badgeassistant.wifi

import dev.badgeassistant.scan.Severity

/** What the phone was connected to at one moment of the sweep. */
data class ConnSample(val ssid: String, val bssid: String, val security: Security, val atMs: Long)

/** Result of the secure-traffic check on the current network. */
sealed interface Interception {
    data object Clean : Interception
    data object Intercepted : Interception
    data object CaptivePortal : Interception
    data class Unknown(val why: String) : Interception
}

/** The verdict on the network the phone is on, shown first in the results. */
data class ConnectionReport(val ssid: String, val severity: Severity, val reasons: List<String>)

/**
 * Checks the network the phone is connected to (design 2026-12-02, "Your connection"):
 * HIGH if secure traffic is intercepted or it's a HIGH copycat; MEDIUM if it's open, or if during the sweep
 * the access point changed to another maker or the security got weaker. Ordinary roaming between a
 * venue's access points (same maker, same security) is normal.
 */
object ConnectionCheck {
    fun assess(samples: List<ConnSample>, nearby: List<WifiFinding>, interception: Interception): ConnectionReport? {
        val now = samples.maxByOrNull { it.atMs } ?: return null
        val reasons = mutableListOf<Pair<Severity, String>>()
        val ours = samples.filter { it.ssid == now.ssid }.sortedBy { it.atMs }

        when (interception) {
            Interception.Intercepted -> reasons += Severity.HIGH to "Secure web traffic is being intercepted on this network: a well-known site's certificate was replaced."
            Interception.CaptivePortal -> reasons += Severity.INFO to "This network shows a sign-in page before you're online, so secure traffic couldn't be checked yet."
            is Interception.Unknown -> reasons += Severity.INFO to "Couldn't check for interception (${interception.why})."
            Interception.Clean -> {}
        }
        nearby.firstOrNull { it.net.bssid.equals(now.bssid, ignoreCase = true) && it.severity == Severity.HIGH }?.let {
            reasons += Severity.HIGH to "You're connected to a suspicious copy: ${it.reasons.first()}"
        }
        if (now.security == Security.OPEN) reasons += Severity.MEDIUM to "You're on an open network: others nearby can see unencrypted traffic."
        ours.zipWithNext().forEach { (a, b) ->
            // Made-up (locally administered) addresses carry no maker: a router's extra radios use them.
            val madeUp = listOf(a, b).any { (it.bssid.take(2).toIntOrNull(16) ?: 0) and 0x02 != 0 }
            if (!madeUp && a.bssid.uppercase().take(8) != b.bssid.uppercase().take(8)) {
                reasons += Severity.MEDIUM to "During the scan your access point switched to different hardware (${b.bssid.uppercase().take(8)})."
            }
            if (a.security.strong && !b.security.strong || a.security.ordinal > b.security.ordinal && !b.security.strong) {
                reasons += Severity.MEDIUM to "During the scan the network's security dropped to ${b.security.label}."
            }
        }
        if (reasons.isEmpty()) reasons += Severity.INFO to "Protected (${now.security.label}) and secure traffic checks out."
        // Worst first: the first reason is the one spoken.
        val sorted = reasons.sortedBy { it.first.ordinal }
        return ConnectionReport(now.ssid, sorted.first().first, sorted.map { it.second }.distinct())
    }
}
