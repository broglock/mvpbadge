package dev.badgeassistant.badge

import dev.badgeassistant.core.AvatarState
import dev.badgeassistant.listen.LiveMode

/** A full-screen picture the phone draws on the badge instead of the idle avatar (QR card, speaker timer). */
interface BadgeScreen {
    /** How often [frame] is pushed again while it shows. */
    val refreshMs: Long
    fun frame(w: Int, h: Int, nowMs: Long): ByteArray
}

/** What the badge screen shows. */
enum class View { CHAT, MEETING, SCREEN, RADAR, AVATAR }

/**
 * One thing shows at a time: conversation/meeting > full-screen picture (timer, QR card) > scan radar >
 * avatar (design 2026-12-02). [state] is the shown state (IDLE during a talk recording).
 */
object BadgeView {
    fun choose(state: AvatarState, live: LiveMode?, avatarMode: Boolean, screen: Boolean, radar: Boolean): View = when {
        live == LiveMode.MEETING -> View.MEETING
        state != AvatarState.IDLE -> if (avatarMode) View.AVATAR else View.CHAT
        screen -> View.SCREEN
        radar -> View.RADAR
        else -> View.AVATAR
    }
}
