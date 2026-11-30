package dev.badgeassistant.badge.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

class WhisperTextTest {
    @Test fun keepsRealSpeech() {
        assertEquals("Tell me a joke.", WhisperText.clean(" Tell me a joke.", noSpeechProb = 0.05f))
        assertEquals("Hello? Hello, testing one two.", WhisperText.clean("  Hello? Hello, testing one two. ", 0.2f))
    }

    @Test fun dropsLikelyNonSpeech() {
        // Whisper turned a near-silent badge clip into "Thank you." (2026-11-30), which would end the session.
        assertNull(WhisperText.clean(" Thank you.", noSpeechProb = 0.8f))
    }

    @Test fun dropsTagsAndEmptyResults() {
        assertNull(WhisperText.clean(" [BLANK_AUDIO]", 0.1f))
        assertNull(WhisperText.clean(" (music)", 0.1f))
        assertNull(WhisperText.clean(" ...", 0.1f))
        assertNull(WhisperText.clean("", 0.1f))
        assertEquals("Testing.", WhisperText.clean(" [BLANK_AUDIO] Testing.", 0.1f))
    }

    @Test fun dropsWhispersClassicInventions() {
        // Whisper produced this for a near-silent badge clip (2026-11-30).
        assertNull(WhisperText.clean(" Thanks for watching!", 0.0f))
        assertNull(WhisperText.clean(" Please subscribe.", 0.0f))
        assertEquals("Thanks for watching the kids, what's for dinner?", WhisperText.clean("Thanks for watching the kids, what's for dinner?", 0.0f))
    }

    /** [ms] of a 300 Hz tone at [db] dBFS RMS. */
    private fun tone(db: Double, ms: Int) =
        ShortArray(ms * 16) { (32768 * 10.0.pow(db / 20) * sqrt(2.0) * sin(2 * PI * 300 * it / 16000)).toInt().toShort() }

    @Test fun speechDurationTellsSpeechFromNearSilence() {
        val quiet = tone(-86.0, 1000)
        // Real badge utterances had >= 280 ms of speech-level audio; the invented-text clip had 60 ms.
        assertEquals(0, WhisperText.speechMs(quiet))
        val word = quiet + tone(-62.0, 400) + quiet
        assertEquals(400.0, WhisperText.speechMs(word).toDouble(), 40.0)
        assertEquals(true, WhisperText.hasSpeech(word))
        assertEquals(false, WhisperText.hasSpeech(quiet + tone(-62.0, 60) + quiet))
    }
}
