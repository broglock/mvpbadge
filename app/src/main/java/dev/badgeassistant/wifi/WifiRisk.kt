package dev.badgeassistant.wifi

import dev.badgeassistant.scan.Severity

/**
 * Rates nearby Wi-Fi networks (design 2026-12-02, Wi-Fi radar):
 * - HIGH: a copy of a network name with weaker security than the rest (likely evil twin); one radio
 *   broadcasting 5+ names including a bait name (WiFi Pineapple style).
 * - MEDIUM: open (not Enhanced Open); WEP or WPA/TKIP; a name also broadcast by a different maker's
 *   hardware than most of its access points; a bait-style name.
 * - LOW: WPS switched on.
 * - INFO: a hidden name.
 * Many access points with the same name, security and maker are a big venue, not a threat.
 */
object WifiRisk {
    /** Names that lure people onto a network. Kept in one place. */
    val BAIT: List<Regex> = listOf(
        """\bfree\b""", """^free[_\- ]""", """[_\- ]free\b""", """^attwifi$""", """^xfinitywifi$""", """starbucks""",
        """airport""", """\b(delta|united|american|aircanada|westjet|lufthansa)[_\- ]?wi-?fi\b""", """guest[_\- ]?wi-?fi""",
        """conference[_\- ]?wi-?fi""", """hotel[_\- ]?wi-?fi""",
    ).map { Regex(it, RegexOption.IGNORE_CASE) }

    private const val PINEAPPLE_NAMES = 5

    fun isBait(ssid: String) = BAIT.any { it.containsMatchIn(ssid) }

    fun assess(nets: List<WifiNet>): List<WifiFinding> {
        val unique = nets.distinctBy { it.bssid.uppercase() }
        val reasons = unique.associate { it.bssid to mutableListOf<Pair<Severity, String>>() }
        fun add(n: WifiNet, s: Severity, why: String) { reasons.getValue(n.bssid) += s to why }

        // One radio broadcasting many names, one of them bait.
        unique.groupBy { it.family }.values.forEach { radio ->
            val names = radio.filterNot { it.hidden }.map { it.ssid }.toSet()
            if (names.size >= PINEAPPLE_NAMES && names.any(::isBait)) {
                radio.forEach { add(it, Severity.HIGH, "One device is posing as ${names.size} different networks, including bait names (a WiFi Pineapple does this).") }
            }
        }

        unique.filterNot { it.hidden }.groupBy { it.ssid }.values.forEach { same ->
            if (same.size < 2) return@forEach
            // Weaker copies of a network that is otherwise protected.
            if (same.any { it.security.strong }) {
                same.filterNot { it.security.strong }.forEach {
                    add(it, Severity.HIGH, "A copy of \"${it.ssid}\" with weaker security (${it.security.label}) than the real one: likely an evil twin.")
                }
            }
            // A different maker's hardware among a venue's access points. Made-up (locally administered)
            // addresses carry no maker — routers and mesh units use them for extra radios — so they're left out.
            val byMaker = same.filterNot { it.randomised }.groupBy { it.oui }
            if (byMaker.size >= 2) {
                val most = byMaker.values.maxOf { it.size }
                if (byMaker.values.count { it.size == most } == 1) {
                    byMaker.values.filter { it.size < most }.flatten().forEach {
                        add(it, Severity.MEDIUM, "\"${it.ssid}\" is also broadcast by different hardware (${it.oui}) than its other access points.")
                    }
                }
            }
        }

        unique.forEach { n ->
            when (n.security) {
                Security.OPEN -> if (!n.hidden) add(n, Severity.MEDIUM, "Open network: anyone nearby can see unencrypted traffic.")
                Security.WEP -> add(n, Severity.MEDIUM, "WEP security, which can be cracked in minutes.")
                Security.WPA1 -> add(n, Severity.MEDIUM, "Outdated WPA/TKIP security.")
                else -> {}
            }
            if (!n.hidden && isBait(n.ssid)) add(n, Severity.MEDIUM, "Bait-style name (\"${n.ssid}\"): free or look-alike networks lure people on.")
            if (n.wps) add(n, Severity.LOW, "WPS is on; its PIN can be guessed.")
            if (n.hidden) add(n, Severity.INFO, "Hidden network name.")
        }

        return unique.mapNotNull { n ->
            val list = reasons.getValue(n.bssid)
            if (list.isEmpty()) null else WifiFinding(n, list.minOf { it.first }, list.map { it.second }.distinct())
        }
    }
}
