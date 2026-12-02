package dev.badgeassistant.badge

import android.media.AudioManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallGuardTest {
    // Device, 2026-12-02: connecting the badge during a WhatsApp call moved the call onto the badge.
    @Test fun phoneAndVoipCallsAreBusy() {
        assertTrue(CallGuard.inCall(AudioManager.MODE_IN_CALL))
        assertTrue(CallGuard.inCall(AudioManager.MODE_IN_COMMUNICATION)) // WhatsApp, Meet, Teams
        assertTrue(CallGuard.inCall(AudioManager.MODE_RINGTONE))
    }

    @Test fun normalIsFree() {
        assertFalse(CallGuard.inCall(AudioManager.MODE_NORMAL))
    }
}
