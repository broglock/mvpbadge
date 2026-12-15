package dev.badgeassistant.badge

import android.media.AudioManager

/**
 * The badge also offers itself as a hands-free headset. Connecting it during a call (phone, WhatsApp,
 * Meet...) lets Android move the call onto the badge (device, 2026-12-02), so the app waits for the call to end.
 */
object CallGuard {
    fun inCall(mode: Int): Boolean =
        mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION || mode == AudioManager.MODE_RINGTONE
}
