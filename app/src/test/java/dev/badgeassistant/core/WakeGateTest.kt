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
        assertNull(WakeGate.accept(w("lily" to 0.4f), MEDIUM))
        assertEquals(Persona.LILI, WakeGate.accept(w("lily" to 0.8f), MEDIUM))
        // Device, 2026-12-02: a real "hey lili" came back as lily(0.74) and was refused.
        assertEquals(Persona.LILI, WakeGate.accept(w("hey" to 0.95f, "lily" to 0.74f), MEDIUM))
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

    // Device, 2026-12-02: six real "hey lili"s were heard as these.
    @Test fun mediumHearsCommonMishearingsOfHeyLili() {
        listOf(w("he" to 0.72f, "really" to 1f), w("hey" to 0.70f, "lady" to 0.81f), w("haley" to 0.32f, "right" to 0.56f)).forEach {
            assertEquals(it.toString(), Persona.LILI, WakeGate.accept(it, MEDIUM))
            assertEquals(true, WakeGate.mentionsName(it))
        }
    }

    @Test fun mishearingsNeedAShortGreetingAndMedium() {
        // Ordinary speech: the soundalike isn't right after a greeting, or the phrase is too long.
        assertNull(WakeGate.accept(w("that's" to 1f, "really" to 1f, "good" to 1f), MEDIUM))
        assertNull(WakeGate.accept(w("he" to 1f, "really" to 1f, "likes" to 1f, "it" to 1f), MEDIUM))
        assertNull(WakeGate.accept(w("hey" to 1f, "lady" to 1f), LOW))
        assertNull(WakeGate.accept(w("huh" to 0.71f), MEDIUM))
    }
}
