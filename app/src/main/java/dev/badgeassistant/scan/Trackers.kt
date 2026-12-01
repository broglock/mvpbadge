package dev.badgeassistant.scan

import kotlin.math.abs

/**
 * One Bluetooth LE advertisement as heard by the phone, reduced to the parts the classifier needs.
 * [serviceUuids] and the [serviceData] keys are 16-bit UUIDs as 4 lowercase hex digits ("feed").
 */
data class AdvPacket(
    val address: String,
    val rssi: Int,
    val timeMs: Long,
    val name: String? = null,
    val manufacturer: Map<Int, ByteArray> = emptyMap(),
    val serviceUuids: List<String> = emptyList(),
    val serviceData: Map<String, ByteArray> = emptyMap(),
    val raw: ByteArray? = null,
    /** True/false when the phone reports whether the address is fixed (public); null if unknown. */
    val publicAddress: Boolean? = null,
    /** Whether the LE advertisement accepts connections; null if unknown or not LE. */
    val connectable: Boolean? = null,
    /** True when the device answered a Classic Bluetooth inquiry: it is discoverable (visible to nearby devices). */
    val classicDiscoverable: Boolean = false,
    /** Classic Bluetooth major device class (BluetoothClass.Device.Major), if known. */
    val majorClass: Int? = null,
    /** BluetoothDevice.getType(): 1 Classic, 2 LE, 3 Dual, 0 Unknown. */
    val deviceType: Int? = null,
)

/** What a device is, from its advertisement alone. */
enum class DeviceKind(val label: String, val tracker: Boolean) {
    FIND_MY_SEPARATED("Find My tracker away from its owner", true),
    FIND_MY_NEAR_OWNER("Find My device near its owner", true),
    TILE("Tile tracker", true),
    SMARTTAG("Samsung SmartTag", true),
    GOOGLE_FIND_MY("Find My Device network tracker", true),
    APPLE("Apple device", false),
    OTHER("Bluetooth device", false),
}

/**
 * Recognises trackers by their public advertising formats:
 * - Apple Find My "offline finding": manufacturer 0x004C, type 0x12. Length 0x19 means the device
 *   is separated from its owner (the state an unwanted AirTag is in); length 0x02 means near its owner.
 * - Tile: 16-bit service UUID 0xFEED or 0xFEEC.
 * - Samsung SmartTag: service UUID 0xFD5A.
 * - Google Find My Device network: service data 0xFEAA with frame type 0x40 or 0x41.
 */
object TrackerClassifier {
    private const val APPLE = 0x004C

    fun classify(p: AdvPacket): DeviceKind {
        p.manufacturer[APPLE]?.let { d ->
            if (d.size >= 2 && d[0].toInt() and 0xFF == 0x12) {
                return if ((d[1].toInt() and 0xFF) >= 0x19) DeviceKind.FIND_MY_SEPARATED else DeviceKind.FIND_MY_NEAR_OWNER
            }
        }
        val uuids = p.serviceUuids.map { it.lowercase() } + p.serviceData.keys.map { it.lowercase() }
        if ("feed" in uuids || "feec" in uuids) return DeviceKind.TILE
        if ("fd5a" in uuids) return DeviceKind.SMARTTAG
        p.serviceData.entries.firstOrNull { it.key.lowercase() == "feaa" }?.value?.let { d ->
            val frame = d.firstOrNull()?.toInt()?.and(0xFF)
            if (frame == 0x40 || frame == 0x41) return DeviceKind.GOOGLE_FIND_MY
        }
        if (APPLE in p.manufacturer) return DeviceKind.APPLE
        return DeviceKind.OTHER
    }
}

/** Everything known about one device (one address) during a scan. */
data class Sighting(
    val address: String,
    val kind: DeviceKind,
    val name: String?,
    val firstSeenMs: Long,
    val lastSeenMs: Long,
    val packets: Int,
    val rssiLast: Int,
    val rssiMin: Int,
    val rssiMax: Int,
    val publicAddress: Boolean?,
    val raw: ByteArray?,
    val manufacturerIds: Set<Int>,
    val serviceUuids: Set<String>,
    val connectable: Boolean? = null,
    val classicDiscoverable: Boolean = false,
    val majorClass: Int? = null,
    val deviceType: Int? = null,
) {
    val seenForMs: Long get() = lastSeenMs - firstSeenMs

    /** A fixed (public) address is a real BR/EDR identity; a random address is an LE privacy address. */
    val addressIsRandom: Boolean? get() = publicAddress?.let { !it }

    /** Radio type in words. */
    val radio: String get() = when (deviceType) {
        1 -> "Classic"
        2 -> "LE"
        3 -> "Dual (Classic + LE)"
        else -> "unknown"
    }

    /**
     * Provisional flag, to be replaced once real scan results show what deserves attention:
     * a tracker heard over at least [FOLLOW_MS].
     */
    val lingeringTracker: Boolean get() = kind.tracker && kind != DeviceKind.FIND_MY_NEAR_OWNER && seenForMs >= FOLLOW_MS

    companion object {
        const val FOLLOW_MS = 10 * 60_000L
    }
}

/** Merges advertisements into one [Sighting] per address. Not thread-safe: feed it from one place. */
class SightingBook {
    private val byAddress = LinkedHashMap<String, Sighting>()

    fun add(p: AdvPacket): Sighting {
        val kind = TrackerClassifier.classify(p)
        val old = byAddress[p.address]
        val s = if (old == null) {
            Sighting(
                p.address, kind, p.name, p.timeMs, p.timeMs, 1, p.rssi, p.rssi, p.rssi, p.publicAddress, p.raw,
                p.manufacturer.keys, p.serviceUuids.toSet() + p.serviceData.keys,
                p.connectable, p.classicDiscoverable, p.majorClass, p.deviceType,
            )
        } else {
            old.copy(
                // a device can show its tracker format only in some packets: keep the most telling kind
                kind = if (kind.tracker && !old.kind.tracker) kind else if (old.kind == DeviceKind.OTHER) kind else old.kind,
                name = p.name ?: old.name,
                lastSeenMs = maxOf(old.lastSeenMs, p.timeMs),
                packets = old.packets + 1,
                rssiLast = p.rssi,
                rssiMin = minOf(old.rssiMin, p.rssi),
                rssiMax = maxOf(old.rssiMax, p.rssi),
                publicAddress = p.publicAddress ?: old.publicAddress,
                raw = p.raw ?: old.raw,
                manufacturerIds = old.manufacturerIds + p.manufacturer.keys,
                serviceUuids = old.serviceUuids + p.serviceUuids + p.serviceData.keys,
                connectable = p.connectable ?: old.connectable,
                classicDiscoverable = old.classicDiscoverable || p.classicDiscoverable,
                majorClass = p.majorClass ?: old.majorClass,
                deviceType = p.deviceType ?: old.deviceType,
            )
        }
        byAddress[p.address] = s
        return s
    }

    /** Highest severity first, then trackers, then by signal strength. */
    fun all(): List<Sighting> = byAddress.values.sortedWith(
        compareBy<Sighting> { Risk.assess(it).severity.ordinal }.thenByDescending { it.kind.tracker }.thenByDescending { it.rssiLast },
    )

    fun clear() = byAddress.clear()
}

/** Where a device sits on the radar: angle fixed per address, distance from signal strength. */
object RadarPlot {
    /** 0 (centre, very close) .. 1 (edge, faint): -40 dBm or stronger at 0.12, -100 dBm or weaker at 0.95. */
    fun distance(rssi: Int): Float = (0.12f + (-40 - rssi).coerceIn(0, 60) / 60f * 0.83f)

    /** Stable angle in degrees (0 = up, clockwise) for an address. */
    fun angle(address: String): Float = (abs(address.hashCode().toLong() * 2654435761L) % 360L).toFloat()
}

enum class Severity(val label: String) { HIGH("High"), MEDIUM("Medium"), LOW("Low"), INFO("Info") }

data class Assessment(val severity: Severity, val reasons: List<String>)

/**
 * First severity rules (owner, 2026-12-01: "devices that freely allow pairing would be a high
 * risk"). Everything here is passive: a device is never connected to or paired with, so "pairs
 * freely" is inferred from pairing mode plus the kind of device.
 * - HIGH: a Classic device in pairing mode that has no screen (audio, wearable, toy, health,
 *   peripheral...), which usually pairs with no PIN or confirmation; a tracker away from its owner
 *   heard for 10+ minutes.
 * - MEDIUM: a Classic device in pairing mode that shows a confirmation (phone, computer) or of
 *   unknown class; an LE device in limited-discoverable (pairing) mode that accepts connections;
 *   any other tracker away from its owner.
 * - LOW: a fixed (public) address, which lets the device be recognised from place to place.
 * - INFO: everything else.
 */
object Risk {
    // BluetoothClass.Device.Major
    const val MAJOR_COMPUTER = 0x0100
    const val MAJOR_PHONE = 0x0200
    // Classes that almost never have a screen to confirm pairing on, so they tend to pair with no PIN.
    private val screenlessMajors = setOf(
        0x0400, // audio/video (speaker, headset)
        0x0500, // peripheral (keyboard, mouse, game pad)
        0x0600, // imaging (printer, camera)
        0x0700, // wearable
        0x0800, // toy
        0x0900, // health
    )

    fun assess(s: Sighting): Assessment {
        val high = mutableListOf<String>()
        val medium = mutableListOf<String>()
        val low = mutableListOf<String>()
        // Only a public (fixed) BR/EDR address is a real discoverable Classic device. A device that
        // answered the inquiry with a random address is almost always an LE privacy advertisement, where
        // "discoverable" means nothing about pairing, so we don't flag it on that basis.
        if (s.classicDiscoverable && s.publicAddress == true) {
            if (s.majorClass != null && s.majorClass in screenlessMajors) {
                high += "Discoverable with no screen to confirm on, so it may pair with anyone nearby without a PIN."
            } else {
                medium += "Discoverable: answering Bluetooth inquiries, so visible and connectable to nearby devices."
            }
        }
        if (s.connectable == true && leLimitedDiscoverable(s.raw)) {
            medium += "Advertising in LE pairing mode and accepting connections."
        }
        if (s.lingeringTracker) {
            high += "Tracker away from its owner, heard for ${s.seenForMs / 60_000} minutes."
        } else if (s.kind.tracker && s.kind != DeviceKind.FIND_MY_NEAR_OWNER) {
            medium += "Tracker that may be away from its owner."
        }
        if (s.publicAddress == true) low += "Fixed address: it can be recognised from place to place."
        return when {
            high.isNotEmpty() -> Assessment(Severity.HIGH, high + medium + low)
            medium.isNotEmpty() -> Assessment(Severity.MEDIUM, medium + low)
            low.isNotEmpty() -> Assessment(Severity.LOW, low)
            else -> Assessment(Severity.INFO, emptyList())
        }
    }

    /** The Flags field (AD type 0x01) of an advertisement has bit 0, LE Limited Discoverable Mode. */
    fun leLimitedDiscoverable(raw: ByteArray?): Boolean {
        if (raw == null) return false
        var i = 0
        while (i + 1 < raw.size) {
            val len = raw[i].toInt() and 0xFF
            if (len == 0) break
            if (raw[i + 1].toInt() and 0xFF == 0x01 && len >= 2 && i + 2 < raw.size) return raw[i + 2].toInt() and 0x01 != 0
            i += len + 1
        }
        return false
    }
}
