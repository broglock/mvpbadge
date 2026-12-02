package dev.badgeassistant.wifi

import dev.badgeassistant.core.Persona
import dev.badgeassistant.scan.Severity

/** How a Wi-Fi sweep ended. */
sealed interface WifiScanResult {
    /** [nearby]: access points worth a mention; [networks]: how many networks (names; hidden ones by address) were seen. */
    data class Done(val nearby: List<WifiFinding>, val connection: ConnectionReport?, val networks: Int) : WifiScanResult
    data class Failed(val why: Why) : WifiScanResult
}

enum class Why { NO_PERMISSION, LOCATION_OFF, WIFI_OFF, THROTTLED_NO_RESULTS }

/** The spoken summary after a Wi-Fi sweep, in the tracker scan's style. No network names are spoken. */
object WifiVoice {
    fun summary(r: WifiScanResult, persona: Persona): String {
        val lili = persona == Persona.LILI
        if (r is WifiScanResult.Failed) return when (r.why) {
            Why.NO_PERMISSION -> "I need the location permission to scan Wi-Fi. Allow it on the Wi-Fi radar screen and ask me again."
            Why.LOCATION_OFF -> "I can't scan Wi-Fi while location is off on the phone. Switch it on and ask me again."
            Why.WIFI_OFF -> "Wi-Fi scanning is off on the phone, so I can't look. Switch Wi-Fi on and ask me again."
            Why.THROTTLED_NO_RESULTS -> "The phone wouldn't let me scan just now. Give it a minute and ask me again."
        }
        r as WifiScanResult.Done
        // Per network name, not per access point: a venue's 40 access points are one network.
        val perName = r.nearby.groupBy { if (it.net.hidden) it.net.bssid else it.net.ssid }.values.map { g -> g.minOf { it.severity.ordinal } }
        val high = perName.count { it == Severity.HIGH.ordinal }
        val medium = perName.count { it == Severity.MEDIUM.ordinal }
        val low = perName.count { it == Severity.LOW.ordinal }
        val conn = r.connection
        val lead = when (conn?.severity) {
            Severity.HIGH -> "Wow, your connection looks risky: ${why(conn)}. "
            Severity.MEDIUM -> "Oh my, your connection needs care: ${why(conn)}. "
            else -> ""
        }
        val rest = when {
            high > 0 -> (if (lead.isEmpty()) "Wow, " else "And ") + "I found $high high risk ${nets(high)} near you" +
                (if (medium > 0) ", and $medium more worth checking." else ".")
            medium > 0 -> (if (lead.isEmpty()) "Oh my, " else "And ") + "I found $medium ${nets(medium)} worth checking near you" +
                (if (low > 0) ", and $low low risk." else ".")
            lead.isNotEmpty() -> "The ${r.networks} ${nets(r.networks)} around you look fine."
            lili -> "Pretty boring. ${r.networks} ${nets(r.networks)} around you, nothing risky."
            else -> "Pretty boring. ${r.networks} ${nets(r.networks)}, nothing worth a second look."
        }
        return lead + rest
    }

    /** The result of a sweep: nothing seen is never "all clear", always a failure to explain. */
    fun outcome(nets: List<WifiNet>, samples: List<ConnSample>, interception: Interception?): WifiScanResult {
        if (nets.isEmpty()) return WifiScanResult.Failed(Why.THROTTLED_NO_RESULTS)
        val findings = WifiRisk.assess(nets)
        val names = nets.map { if (it.hidden) it.bssid else it.ssid }.toSet().size
        return WifiScanResult.Done(findings, ConnectionCheck.assess(samples, findings, interception ?: Interception.Unknown("not checked")), names)
    }

    private fun nets(n: Int) = if (n == 1) "network" else "networks"

    /** The first reason, short: up to its colon, no full stop, lower-case start (it follows a colon). */
    private fun why(c: ConnectionReport) = c.reasons.first().substringBefore(':').trimEnd('.').replaceFirstChar { it.lowercase() }
}
