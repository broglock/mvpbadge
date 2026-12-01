package dev.badgeassistant.badge

import dev.badgeassistant.android.L
import dev.badgeassistant.badge.audio.PcmRecognizer
import dev.badgeassistant.core.Ears
import dev.badgeassistant.core.Heard
import dev.badgeassistant.settings.BadgeMode
import kotlinx.coroutines.flow.StateFlow

/**
 * Listens through the badge mic when the badge is connected, otherwise through [fallback]
 * (the phone mic). Badge audio is 25-40 dB quiet; [PcmRecognizer] deals with that.
 */
class BadgeEars(
    private val badge: RealBadge,
    private val fallback: Ears,
    private val recognizer: PcmRecognizer,
    private val mode: StateFlow<BadgeMode>,
) : Ears {
    override suspend fun listen(timeoutMs: Long): Heard {
        // The badge mic only works on the badge's chat screen, which would hide the avatar.
        if (!badge.ready.value || mode.value == BadgeMode.AVATAR) return fallback.listen(timeoutMs)
        val pcm = badge.record(noSpeechTimeoutMs = timeoutMs)
        if (pcm == null) {
            L.w("badge mic unavailable, using the phone mic")
            return fallback.listen(timeoutMs)
        }
        if (pcm.isEmpty()) return Heard.Nothing
        // Show "thinking" as soon as the owner stops talking, not after recognition (~1.5 s later).
        badge.chatStatus(THINKING)
        val t0 = System.currentTimeMillis()
        val text = recognizer.recognize(pcm)
        L.i("heard (badge mic, ${pcm.size / 16} ms audio, asr ${System.currentTimeMillis() - t0} ms): ${text ?: "<nothing>"}")
        return text?.let { Heard.Text(it) } ?: Heard.Nothing
    }

    private companion object {
        /** Badge chat-screen status code for "thinking". */
        const val THINKING = 4
    }
}
