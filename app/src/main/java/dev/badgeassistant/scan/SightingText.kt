package dev.badgeassistant.scan

/** Human-readable detail text for a sighting, for the expanded row and for copy/paste. */
object SightingText {
    fun title(s: Sighting): String =
        if (s.kind == DeviceKind.OTHER || s.kind == DeviceKind.APPLE) (s.name ?: s.kind.label) else s.kind.label

    private fun addressType(s: Sighting): String = when (s.publicAddress) {
        true -> "public (fixed)"
        false -> "random (rotating, privacy)"
        null -> "unknown"
    }

    private fun seen(s: Sighting): String {
        val mins = s.seenForMs / 60_000
        val secs = (s.seenForMs / 1000) % 60
        val dur = if (mins > 0) "${mins}m ${secs}s" else "${secs}s"
        return "$dur over ${s.packets} packet${if (s.packets == 1) "" else "s"}"
    }

    /** The multi-line detail block shown when a row is expanded and copied for one device. */
    fun details(s: Sighting): String {
        val risk = Risk.assess(s)
        val lines = mutableListOf<String>()
        lines += title(s)
        lines += "Severity: ${risk.severity.label}"
        if (risk.reasons.isNotEmpty()) risk.reasons.forEach { lines += "  - $it" }
        lines += "Address: ${s.address}  (${addressType(s)})"
        lines += "Radio: ${s.radio}"
        if (s.classicDiscoverable) lines += "Discoverable: answered a Bluetooth inquiry"
        s.connectable?.let { lines += "LE connectable: ${if (it) "yes" else "no"}" }
        s.majorClass?.let { lines += "Device class: 0x%04X".format(it) }
        if (s.kind.tracker) lines += "Tracker type: ${s.kind.label}"
        lines += "Signal: ${s.rssiLast} dBm now (min ${s.rssiMin}, max ${s.rssiMax})"
        lines += "Seen: ${seen(s)}"
        if (s.name != null) lines += "Name: ${s.name}"
        if (s.manufacturerIds.isNotEmpty()) lines += "Manufacturer IDs: ${s.manufacturerIds.joinToString(", ") { "0x%04X".format(it) }}"
        if (s.serviceUuids.isNotEmpty()) lines += "Service UUIDs: ${s.serviceUuids.joinToString(", ")}"
        s.raw?.let { lines += "Raw advertisement: ${it.joinToString("") { b -> "%02x".format(b) }}" }
        return lines.joinToString("\n")
    }

    /** One-line summary for the collapsed row (below the title). */
    fun summary(s: Sighting): String =
        "${s.radio} · ${addressType(s)} · ${s.rssiLast} dBm · ${seen(s)}"

    /** The whole scan as text, worst first, for "Copy all". */
    fun all(sightings: List<Sighting>): String {
        val header = "Bluetooth scan — ${sightings.size} devices\n" +
            Severity.entries.joinToString("  ") { sev -> "${sev.label}: ${sightings.count { Risk.assess(it).severity == sev }}" }
        return header + "\n\n" + sightings.joinToString("\n\n") { details(it) }
    }
}
