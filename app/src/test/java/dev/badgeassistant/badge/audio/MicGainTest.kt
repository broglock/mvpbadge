package dev.badgeassistant.badge.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

class MicGainTest {
    /** A 300 Hz sine whose RMS level is [dbfs]. */
    private fun sine(dbfs: Double, seconds: Double = 1.0, rate: Int = 16000): ShortArray {
        val amp = 32768.0 * Math.pow(10.0, dbfs / 20) * sqrt(2.0)
        return ShortArray((seconds * rate).toInt()) { (amp * sin(2 * PI * 300 * it / rate)).toInt().toShort() }
    }

    private fun rmsDb(s: ShortArray): Double = 20 * log10(sqrt(s.sumOf { it.toDouble() * it } / s.size) / 32768)

    @Test fun `boosts quiet speech-level audio to about -20 dBFS`() {
        // The badge's loud speech frames sit around -60 dBFS RMS (docs/zrun-protocol.md section 11).
        val out = MicGain.boost(sine(-57.0))
        assertEquals(-20.0, rmsDb(out), 1.5)
    }

    @Test fun `caps the gain`() {
        val quiet = sine(-80.0)
        val out = MicGain.boost(quiet, maxGainDb = 45.0)
        assertEquals(-80.0 + 45.0, rmsDb(out), 1.5)
    }

    @Test fun `never clips past the limit`() {
        val loudBursts = sine(-60.0).also { for (i in 0 until 200) it[i] = 30000 }
        val out = MicGain.boost(loudBursts)
        assertTrue(out.all { abs(it.toInt()) <= (32767 * 0.9).toInt() + 1 })
    }

    @Test fun `leaves already-loud audio alone`() {
        val out = MicGain.boost(sine(-15.0))
        assertEquals(-15.0, rmsDb(out), 0.6)
    }

    @Test fun `handles empty and silent input`() {
        assertEquals(0, MicGain.boost(ShortArray(0)).size)
        assertTrue(MicGain.boost(ShortArray(1600)).all { it.toInt() == 0 })
    }

    @Test fun `gainDb measures the 95th percentile frame`() {
        assertEquals(37.0, MicGain.gainDb(sine(-57.0)), 1.5)
    }
}
