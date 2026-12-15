package dev.badgeassistant.listen

import kotlin.math.log10
import kotlin.math.sqrt

/** Loudness per 100 ms frame, in dBFS (silence is about -120). */
object Levels {
    const val FRAME_MS = 100

    fun frameDb(pcm: ShortArray, sampleRate: Int = 16_000): FloatArray {
        val frame = sampleRate * FRAME_MS / 1000
        val n = pcm.size / frame
        return FloatArray(n) { f ->
            var sum = 0.0
            for (i in f * frame until (f + 1) * frame) sum += pcm[i].toDouble() * pcm[i]
            val rms = sqrt(sum / frame) / 32768.0
            (20 * log10(rms.coerceAtLeast(1e-6))).toFloat()
        }
    }
}
