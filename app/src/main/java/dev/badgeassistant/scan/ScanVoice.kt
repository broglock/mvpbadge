package dev.badgeassistant.scan

import dev.badgeassistant.core.Persona

/** The spoken summary the badge gives when a scan ends, in the persona's voice. */
object ScanVoice {
    fun summary(sightings: List<Sighting>, persona: Persona): String {
        val counts = Severity.entries.associateWith { sev -> sightings.count { Risk.assess(it).severity == sev } }
        val high = counts[Severity.HIGH] ?: 0
        val medium = counts[Severity.MEDIUM] ?: 0
        val low = counts[Severity.LOW] ?: 0

        if (sightings.isEmpty()) {
            return if (persona == Persona.LILI) "All clear. I didn't pick up any devices around you."
            else "Scan complete. Nothing on the radar right now."
        }

        // Nothing above low risk: play it as a let-down.
        if (high == 0 && medium == 0 && low > 0) {
            return if (persona == Persona.LILI) "Pretty boring. I only found $low low risk ${plural(low)} around you."
            else "Nothing exciting. Just $low low risk ${plural(low)} around you."
        }
        if (high == 0 && medium == 0) {
            return if (persona == Persona.LILI) "All done! ${sightings.size} ${plural(sightings.size)}, nothing risky."
            else "Scan complete. ${sightings.size} ${plural(sightings.size)}, nothing risky."
        }

        // High risk present: lead with it; mention the rest after.
        if (high > 0) {
            val rest = buildList {
                if (medium > 0) add("$medium medium risk")
                if (low > 0) add("$low low risk")
            }
            val lead = "Wow, I found $high high risk ${plural(high)} near you."
            val more = if (rest.isEmpty()) "" else " Plus ${joinList(rest)} ${plural(medium + low)}."
            return lead + more
        }

        // Medium risk (no high).
        val rest = if (low > 0) " and $low low risk" else ""
        return if (persona == Persona.LILI) "Oh my, I found $medium medium risk$rest ${plural(medium + low)} around you."
        else "Heads up. I found $medium medium risk$rest ${plural(medium + low)} around you."
    }

    private fun plural(n: Int) = if (n == 1) "device" else "devices"

    private fun joinList(items: List<String>): String = when (items.size) {
        0 -> ""
        1 -> items[0]
        2 -> "${items[0]} and ${items[1]}"
        else -> items.dropLast(1).joinToString(", ") + ", and " + items.last()
    }
}
