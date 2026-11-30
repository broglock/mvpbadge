package dev.badgeassistant.badge.audio

import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * The badge mic delivers clean but very quiet audio, 25-40 dB below normal speech level
 * (docs/zrun-protocol.md section 11). Boost a whole utterance so its loud frames sit near
 * [targetDb], never by more than [maxGainDb], with a soft limiter instead of clipping.
 */
object MicGain {
    private const val FRAME = 320 // 20 ms at 16 kHz
    private const val LIMIT = 0.9

    /** Gain in dB that brings the 95th-percentile 20 ms frame RMS to [targetDb] (never negative). */
    fun gainDb(pcm: ShortArray, targetDb: Double = -20.0, maxGainDb: Double = 45.0): Double {
        if (pcm.size < FRAME) return 0.0
        val frames = (0 until pcm.size / FRAME).map { f ->
            var sum = 0.0
            for (i in f * FRAME until (f + 1) * FRAME) sum += pcm[i].toDouble() * pcm[i]
            sqrt(sum / FRAME)
        }.sorted()
        val loud = frames[min(frames.size - 1, (frames.size * 0.95).toInt())]
        if (loud < 1.0) return 0.0
        val loudDb = 20 * log10(loud / 32768.0)
        return (targetDb - loudDb).coerceIn(0.0, maxGainDb)
    }

    fun boost(pcm: ShortArray, targetDb: Double = -20.0, maxGainDb: Double = 45.0): ShortArray {
        val g = 10.0.pow(gainDb(pcm, targetDb, maxGainDb) / 20)
        val knee = LIMIT * 0.7
        return ShortArray(pcm.size) { i ->
            val x = pcm[i] / 32768.0 * g
            val a = kotlin.math.abs(x)
            val y = if (a <= knee) a else knee + (LIMIT - knee) * tanh((a - knee) / (LIMIT - knee))
            (max(-LIMIT, min(LIMIT, if (x < 0) -y else y)) * 32767).toInt().toShort()
        }
    }
}
