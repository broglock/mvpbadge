package dev.badgeassistant.core

import dev.badgeassistant.core.WakeSensitivity.HIGH
import dev.badgeassistant.core.WakeSensitivity.LOW
import dev.badgeassistant.core.WakeSensitivity.MEDIUM
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WakeGateTest {
    private fun w(vararg p: Pair<String, Float>) = p.map { HeardWord(it.first, it.second) }

    @Test fun highTakesAnyName() {
        assertEquals(Persona.LEEROY, WakeGate.accept(w("[unk]" to 1f, "leroy" to 0.4f), HIGH))
    }

    @Test fun mediumNeedsConfidence() {
        assertNull(WakeGate.accept(w("lily" to 0.6f), MEDIUM))
        assertEquals(Persona.LILI, WakeGate.accept(w("lily" to 0.8f), MEDIUM))
        // Device, 2026-12-02: "[unk] leroy" mid-sentence; mid-sentence is fine at Medium if it's sure.
        assertEquals(Persona.LEEROY, WakeGate.accept(w("[unk]" to 1f, "leroy" to 0.9f), MEDIUM))
    }

    @Test fun lowNeedsHighConfidenceAndTheNameFirst() {
        assertEquals(Persona.LILI, WakeGate.accept(w("lily" to 0.95f, "[unk]" to 1f), LOW))
        assertNull(WakeGate.accept(w("lily" to 0.85f), LOW))
        assertNull(WakeGate.accept(w("[unk]" to 1f, "leroy" to 0.99f), LOW))
    }

    @Test fun noNameNoWake() {
        assertNull(WakeGate.accept(w("[unk]" to 1f), HIGH))
        assertNull(WakeGate.accept(emptyList(), HIGH))
    }

    @Test fun parsesVoskWords() {
        val json = """{"result":[{"conf":1.0,"word":"[unk]"},{"conf":0.62,"word":"leroy"}],"text":"[unk] leroy"}"""
        assertEquals(w("[unk]" to 1f, "leroy" to 0.62f), WakeGate.words(json))
        // Without word details (older result): the text, taken as fully confident.
        assertEquals(w("lily" to 1f), WakeGate.words("""{"text":"lily"}"""))
    }

    // Free transcription (Medium, Low) can split the name.
    @Test fun leeRoyAsTwoWordsIsLeeroy() {
        assertEquals(Persona.LEEROY, WakeGate.accept(w("lee" to 0.9f, "roy" to 0.9f, "what's" to 0.9f), LOW))
        assertNull(WakeGate.accept(w("lee" to 0.9f, "said" to 0.9f), MEDIUM))
    }

    // Device, 2026-12-02: names-only listening reports 1.00 for every hit, so only free transcription can filter.
    @Test fun onlyHighListensForNamesOnly() {
        assertEquals(true, HIGH.namesOnly)
        assertEquals(false, MEDIUM.namesOnly)
        assertEquals(false, LOW.namesOnly)
    }
}
