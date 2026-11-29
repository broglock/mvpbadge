package dev.badgeassistant.android

import dev.badgeassistant.core.VoiceGender
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoicePickerTest {
    private fun v(name: String, locale: String = "en-US", network: Boolean = false) = VoiceInfo(name, locale, network)

    @Test fun prefersFirstInstalledFromGenderTable() {
        val available = listOf(v("en-us-x-iob-local"), v("en-us-x-sfg-local"), v("en-us-x-iom-local"))
        assertEquals("en-us-x-sfg-local", VoicePicker.pick(available, VoiceGender.FEMALE))
        assertEquals("en-us-x-iom-local", VoicePicker.pick(available, VoiceGender.MALE))
    }

    @Test fun fallsBackToAnyLocalEnUs() {
        val available = listOf(v("fr-fr-x-abc-local", "fr-FR"), v("en-us-x-zzz-local"))
        assertEquals("en-us-x-zzz-local", VoicePicker.pick(available, VoiceGender.MALE))
    }

    @Test fun returnsNullWhenNoEnUs() {
        assertNull(VoicePicker.pick(listOf(v("de-de-x-abc-local", "de-DE")), VoiceGender.FEMALE))
    }

    @Test fun skipsNetworkVoicesInFallback() {
        val available = listOf(v("en-us-x-net-network", network = true), v("en-us-x-loc-local"))
        assertEquals("en-us-x-loc-local", VoicePicker.pick(available, VoiceGender.FEMALE))
    }
}
