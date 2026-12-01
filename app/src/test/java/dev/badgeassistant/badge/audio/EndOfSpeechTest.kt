package dev.badgeassistant.badge.audio

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

class EndOfSpeechTest {
    /** 20 ms of a 300 Hz tone at [db] dBFS RMS (the badge's raw speech is around -50 to -70). */
    private fun frame(db: Double) = ShortArray(320) { (32768 * 10.0.pow(db / 20) * sqrt(2.0) * sin(2 * PI * 300 * it / 16000)).toInt().toShort() }
    private val quiet = -86.0
    private val speech = -58.0

    private fun run(eos: EndOfSpeech, vararg parts: Pair<Double, Int>): EndOfSpeech.Result {
        var r = EndOfSpeech.Result.LISTENING
        for ((db, ms) in parts) repeat(ms / 20) { r = eos.feed(frame(db)); if (r != EndOfSpeech.Result.LISTENING && r != EndOfSpeech.Result.SPEAKING) return r }
        return r
    }

    @Test fun `ends after a pause following speech`() {
        val eos = EndOfSpeech(noSpeechTimeoutMs = 5_000, silenceMs = 1_000, maxMs = 20_000)
        assertEquals(EndOfSpeech.Result.DONE, run(eos, quiet to 400, speech to 1500, quiet to 1200))
    }

    @Test fun `short gaps inside speech do not end it`() {
        val eos = EndOfSpeech(noSpeechTimeoutMs = 5_000, silenceMs = 1_000, maxMs = 20_000)
        assertEquals(EndOfSpeech.Result.SPEAKING, run(eos, quiet to 400, speech to 800, quiet to 500, speech to 800))
    }

    @Test fun `gives up when nobody speaks`() {
        val eos = EndOfSpeech(noSpeechTimeoutMs = 2_000, silenceMs = 1_000, maxMs = 20_000)
        assertEquals(EndOfSpeech.Result.NO_SPEECH, run(eos, quiet to 3_000))
    }

    @Test fun `stops at the maximum length`() {
        val eos = EndOfSpeech(noSpeechTimeoutMs = 5_000, silenceMs = 1_000, maxMs = 3_000)
        assertEquals(EndOfSpeech.Result.MAX_LENGTH, run(eos, quiet to 400, speech to 5_000))
    }

    @Test fun `quiet speech far above the badge noise floor still counts`() {
        val eos = EndOfSpeech(noSpeechTimeoutMs = 5_000, silenceMs = 1_000, maxMs = 20_000)
        assertEquals(EndOfSpeech.Result.DONE, run(eos, quiet to 400, -70.0 to 1000, quiet to 1200))
    }
}
