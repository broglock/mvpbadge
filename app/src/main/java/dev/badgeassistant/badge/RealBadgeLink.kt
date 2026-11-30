package dev.badgeassistant.badge

import android.media.AudioAttributes
import dev.badgeassistant.android.L
import dev.badgeassistant.core.AvatarState
import dev.badgeassistant.core.BadgeEvent
import dev.badgeassistant.core.BadgeLink
import dev.badgeassistant.core.Persona
import dev.badgeassistant.settings.BadgeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

/**
 * [BadgeLink] for the real badge (docs/zrun-protocol.md sections 12-13):
 * - IDLE: our avatar frame, through the badge's camera-preview mode.
 * - LISTENING / THINKING / TALKING: the badge's own AI chat screen stays open for the whole
 *   session. That is what makes the badge connect its A2DP speaker, and it shows a status, the
 *   owner's question and each answer sentence as text. A keep-alive stops the badge from closing it.
 * [show] never waits; [saying] waits up to a few seconds for the badge's speaker link.
 * In [BadgeMode.AVATAR] every state is an avatar frame and the phone does the talking.
 */
class RealBadgeLink(
    private val badge: RealBadge,
    private val frames: AvatarFrames,
    private val scope: CoroutineScope,
    private val mode: StateFlow<BadgeMode>,
) : BadgeLink {
    override val connected: StateFlow<Boolean> = badge.ready
    override val events: Flow<BadgeEvent> = badge.events

    // Start with the idle face so the badge shows the avatar as soon as it connects.
    private val wanted = MutableStateFlow(Persona.DEFAULT to AvatarState.IDLE)

    init {
        scope.launch {
            combine(wanted, badge.redraw, badge.ready, mode) { w, _, ready, _ -> w.takeIf { ready } }
                .conflate()
                .collect { w -> if (w != null) apply(w.first, w.second) }
        }
        scope.launch {
            while (true) {
                delay(KEEP_ALIVE_MS)
                val state = wanted.value.second
                if (state == AvatarState.IDLE || !badge.ready.value || mode.value == BadgeMode.AVATAR) continue
                if (!badge.isChatOpen) {
                    L.i("badge: chat screen was closed mid-session, reopening")
                    badge.chatScreen(true)
                }
                badge.chatStatus(statusFor(state))
            }
        }
    }

    private suspend fun apply(persona: Persona, state: AvatarState) {
        if (mode.value == BadgeMode.AVATAR || state == AvatarState.IDLE) {
            badge.chatScreen(false)
            val info = badge.info
            badge.showFrame(frames.jpeg(persona, state, info?.pictureW ?: 368, info?.pictureH ?: 368))
        } else {
            badge.chatScreen(true)
            badge.chatStatus(statusFor(state))
        }
    }

    /** Badge chat-screen status codes: 1 listening, 4 thinking, 7 answer follows. */
    private fun statusFor(state: AvatarState) = when (state) {
        AvatarState.LISTENING -> 1
        AvatarState.THINKING -> 4
        else -> 7
    }

    override suspend fun show(persona: Persona, state: AvatarState) {
        wanted.value = persona to state
    }

    override suspend fun heard(text: String) {
        if (!badge.ready.value || mode.value == BadgeMode.AVATAR) return
        badge.chatStatus(5)
        badge.chatQuestion(text)
    }

    override suspend fun saying(sentence: String) {
        if (!badge.ready.value || mode.value == BadgeMode.AVATAR) return
        badge.chatStatus(7)
        badge.chatAnswer(sentence)
        if (!badge.a2dp.value) {
            val t0 = System.currentTimeMillis()
            val up = badge.awaitA2dp(A2DP_WAIT_MS)
            L.i("badge: speaker link ${if (up) "up" else "not up"} after ${System.currentTimeMillis() - t0} ms")
        }
        L.i("badge: speaking via ${badge.route(AudioAttributes.USAGE_MEDIA)}")
    }

    private companion object {
        const val KEEP_ALIVE_MS = 4_000L
        const val A2DP_WAIT_MS = 3_000L
    }
}
