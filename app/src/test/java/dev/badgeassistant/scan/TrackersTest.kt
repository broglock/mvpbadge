package dev.badgeassistant.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackersTest {
    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }
    private fun p(
        address: String = "AA:BB:CC:DD:EE:01", rssi: Int = -60, t: Long = 0,
        manufacturer: Map<Int, ByteArray> = emptyMap(), uuids: List<String> = emptyList(), data: Map<String, ByteArray> = emptyMap(),
        name: String? = null,
    ) = AdvPacket(address, rssi, t, name, manufacturer, uuids, data)

    @Test fun appleFindMySeparated() {
        val d = ByteArray(27).also { it[0] = 0x12; it[1] = 0x19 }
        assertEquals(DeviceKind.FIND_MY_SEPARATED, TrackerClassifier.classify(p(manufacturer = mapOf(0x004C to d))))
    }

    @Test fun appleFindMyNearOwner() {
        assertEquals(DeviceKind.FIND_MY_NEAR_OWNER, TrackerClassifier.classify(p(manufacturer = mapOf(0x004C to bytes(0x12, 0x02, 0x00, 0x01)))))
    }

    @Test fun otherAppleIsNotATracker() {
        val k = TrackerClassifier.classify(p(manufacturer = mapOf(0x004C to bytes(0x10, 0x05, 0x01))))
        assertEquals(DeviceKind.APPLE, k)
        assertFalse(k.tracker)
    }

    @Test fun tileByServiceUuidOrData() {
        assertEquals(DeviceKind.TILE, TrackerClassifier.classify(p(uuids = listOf("FEED"))))
        assertEquals(DeviceKind.TILE, TrackerClassifier.classify(p(data = mapOf("feec" to bytes(1)))))
    }

    @Test fun smartTag() {
        assertEquals(DeviceKind.SMARTTAG, TrackerClassifier.classify(p(data = mapOf("fd5a" to bytes(0x10, 0x20)))))
    }

    @Test fun googleFindMyDeviceOnlyForItsFrameTypes() {
        assertEquals(DeviceKind.GOOGLE_FIND_MY, TrackerClassifier.classify(p(data = mapOf("feaa" to bytes(0x41, 1, 2)))))
        assertEquals(DeviceKind.OTHER, TrackerClassifier.classify(p(data = mapOf("feaa" to bytes(0x10, 1, 2))))) // Eddystone URL
    }

    @Test fun plainDeviceIsOther() {
        assertEquals(DeviceKind.OTHER, TrackerClassifier.classify(p(name = "Speaker")))
    }

    @Test fun bookMergesByAddressAndTracksTimesAndSignal() {
        val book = SightingBook()
        book.add(p(rssi = -70, t = 1_000, name = "Tag"))
        val s = book.add(p(rssi = -50, t = 61_000))
        assertEquals(1, book.all().size)
        assertEquals(2, s.packets)
        assertEquals(60_000, s.seenForMs)
        assertEquals(-50, s.rssiLast)
        assertEquals(-70, s.rssiMin)
        assertEquals(-50, s.rssiMax)
        assertEquals("Tag", s.name)
    }

    @Test fun bookKeepsTrackerKindWhenLaterPacketsArePlain() {
        val book = SightingBook()
        book.add(p(uuids = listOf("feed")))
        val s = book.add(p(t = 5))
        assertEquals(DeviceKind.TILE, s.kind)
    }

    @Test fun lingeringOnlyForTrackersHeardTenMinutes() {
        val book = SightingBook()
        book.add(p(address = "T", uuids = listOf("feed"), t = 0))
        book.add(p(address = "T", uuids = listOf("feed"), t = Sighting.FOLLOW_MS))
        book.add(p(address = "D", t = 0))
        book.add(p(address = "D", t = Sighting.FOLLOW_MS))
        val near = ByteArray(4).also { it[0] = 0x12; it[1] = 0x02 }
        book.add(p(address = "N", manufacturer = mapOf(0x004C to near), t = 0))
        book.add(p(address = "N", manufacturer = mapOf(0x004C to near), t = Sighting.FOLLOW_MS))
        val all = book.all().associateBy { it.address }
        assertTrue(all.getValue("T").lingeringTracker)
        assertFalse(all.getValue("D").lingeringTracker)
        assertFalse(all.getValue("N").lingeringTracker) // near its owner: the owner's own device
        assertEquals("T", book.all().first().address)
    }

    @Test fun radarDistanceFromSignal() {
        assertEquals(0.12f, RadarPlot.distance(-30), 0.001f)
        assertEquals(0.95f, RadarPlot.distance(-110), 0.001f)
        assertTrue(RadarPlot.distance(-60) < RadarPlot.distance(-80))
    }

    @Test fun radarAngleIsStableAndInRange() {
        val a = RadarPlot.angle("AA:BB:CC:DD:EE:FF")
        assertEquals(a, RadarPlot.angle("AA:BB:CC:DD:EE:FF"), 0f)
        assertTrue(a in 0f..360f)
    }

    private fun sighting(
        kind: DeviceKind = DeviceKind.OTHER, discoverable: Boolean = false, major: Int? = null,
        connectable: Boolean? = null, raw: ByteArray? = null, public: Boolean? = null, seenMs: Long = 0,
    ) = Sighting("X", kind, null, 0, seenMs, 1, -60, -60, -60, public, raw, emptySet(), emptySet(), connectable, discoverable, major)

    @Test fun discoverableSpeakerWithPublicAddressIsHigh() {
        val a = Risk.assess(sighting(discoverable = true, major = 0x0400, public = true))
        assertEquals(Severity.HIGH, a.severity)
        assertTrue(a.reasons.first(), a.reasons.first().contains("PIN"))
    }

    @Test fun discoverablePhoneOrUnknownClassIsMedium() {
        assertEquals(Severity.MEDIUM, Risk.assess(sighting(discoverable = true, major = Risk.MAJOR_PHONE, public = true)).severity)
        assertEquals(Severity.MEDIUM, Risk.assess(sighting(discoverable = true, major = null, public = true)).severity)
    }

    @Test fun discoverableWithRandomAddressIsNotFlagged() {
        // a random-address inquiry hit is almost always an LE privacy advert: don't call it pairing-exposed
        assertEquals(Severity.INFO, Risk.assess(sighting(discoverable = true, major = 0x0400, public = false)).severity)
    }

    @Test fun lePairingModeNeedsConnectableAndLimitedFlag() {
        val limited = bytes(0x02, 0x01, 0x05, 0x03, 0x03, 0x12, 0x18) // flags: limited discoverable + BR/EDR not supported
        val general = bytes(0x02, 0x01, 0x06)
        assertTrue(Risk.leLimitedDiscoverable(limited))
        assertFalse(Risk.leLimitedDiscoverable(general))
        assertEquals(Severity.MEDIUM, Risk.assess(sighting(connectable = true, raw = limited)).severity)
        assertEquals(Severity.INFO, Risk.assess(sighting(connectable = false, raw = limited)).severity)
    }

    @Test fun trackersBySeparationAndTime() {
        assertEquals(Severity.HIGH, Risk.assess(sighting(kind = DeviceKind.TILE, seenMs = Sighting.FOLLOW_MS)).severity)
        assertEquals(Severity.MEDIUM, Risk.assess(sighting(kind = DeviceKind.TILE)).severity)
        assertEquals(Severity.INFO, Risk.assess(sighting(kind = DeviceKind.FIND_MY_NEAR_OWNER, seenMs = Sighting.FOLLOW_MS)).severity)
    }

    @Test fun fixedAddressIsLowAndPlainIsInfo() {
        assertEquals(Severity.LOW, Risk.assess(sighting(public = true)).severity)
        assertEquals(Severity.INFO, Risk.assess(sighting()).severity)
    }

    @Test fun flagsParserSurvivesTruncatedData() {
        assertFalse(Risk.leLimitedDiscoverable(bytes(0x05, 0x01)))
        assertFalse(Risk.leLimitedDiscoverable(bytes()))
        assertFalse(Risk.leLimitedDiscoverable(null))
    }
}
