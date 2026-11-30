package dev.badgeassistant.badge

import dev.badgeassistant.android.L
import dev.badgeassistant.badge.audio.MicGain
import dev.badgeassistant.badge.audio.PcmRecognizer
import dev.badgeassistant.core.Ears
import dev.badgeassistant.core.Heard

/**
 * Listens through the badge mic when the badge is connected, otherwise through [fallback]
 * (the phone mic). Badge audio is 25-40 dB quiet, so it is boosted before recognition.
 */
class BadgeEars(
    private val badge: RealBadge,
    private val fallback: Ears,
    private val recognizer: PcmRecognizer,
) : Ears {
    override suspend fun listen(timeoutMs: Long): Heard {
        if (!badge.ready.value) return fallback.listen(timeoutMs)
        val pcm = badge.record(noSpeechTimeoutMs = timeoutMs)
        if (pcm == null) {
            L.w("badge mic unavailable, using the phone mic")
            return fallback.listen(timeoutMs)
        }
        if (pcm.isEmpty()) return Heard.Nothing
        val t0 = System.currentTimeMillis()
        val text = recognizer.recognize(MicGain.boost(pcm))
        L.i("heard (badge mic, ${pcm.size / 16} ms audio, asr ${System.currentTimeMillis() - t0} ms): ${text ?: "<nothing>"}")
        return text?.let { Heard.Text(it) } ?: Heard.Nothing
    }
}
