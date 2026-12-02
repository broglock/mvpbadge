package dev.badgeassistant.wifi

import dev.badgeassistant.core.Persona
import dev.badgeassistant.scan.Severity

/** How a Wi-Fi sweep ended. */
sealed interface WifiScanResult {
    /** [nearby]: networks worth a mention; [networks]: how many access points were seen in all. */
    data class Done(val nearby: List<WifiFinding>, val connection: ConnectionReport?, val networks: Int) : WifiScanResult
    data class Failed(val why: Why) : WifiScanResult
}

enum class Why { LOCATION_OFF, WIFI_OFF, THROTTLED_NO_RESULTS }

/** The spoken summary after a Wi-Fi sweep, in the tracker scan's style. No network names are spoken. */
object WifiVoice {
    fun summary(r: WifiScanResult, persona: Persona): String {
        val lili = persona == Persona.LILI
        if (r is WifiScanResult.Failed) return when (r.why) {
            Why.LOCATION_OFF -> "I can't scan Wi-Fi while location is off on the phone. Switch it on and ask me again."
            Why.WIFI_OFF -> "Wi-Fi scanning is off on the phone, so I can't look. Switch Wi-Fi on and ask me again."
            Why.THROTTLED_NO_RESULTS -> "The phone wouldn't let me scan just now. Give it a minute and ask me again."
        }
        r as WifiScanResult.Done
        val high = r.nearby.count { it.severity == Severity.HIGH }
        val medium = r.nearby.count { it.severity == Severity.MEDIUM }
        val low = r.nearby.count { it.severity == Severity.LOW }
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

    private fun nets(n: Int) = if (n == 1) "network" else "networks"

    /** The first reason, short: up to its colon, no full stop, lower-case start (it follows a colon). */
    private fun why(c: ConnectionReport) = c.reasons.first().substringBefore(':').trimEnd('.').replaceFirstChar { it.lowercase() }
}
