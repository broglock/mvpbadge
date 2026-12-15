package dev.badgeassistant.badge

import android.media.AudioAttributes
import dev.badgeassistant.android.L
import dev.badgeassistant.core.AvatarState
import dev.badgeassistant.core.BadgeEvent
import dev.badgeassistant.core.BadgeLink
import dev.badgeassistant.core.Persona
import dev.badgeassistant.listen.LiveMode
import dev.badgeassistant.settings.BadgeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * [BadgeLink] for the real badge (docs/zrun-protocol.md sections 12-13).
 * - Avatar on the badge (IDLE always; every state in [BadgeMode.AVATAR]): the persona's frames
 *   from [AvatarFrames] are animated by pushing them one after another as fast as the badge
 *   accepts them (~0.5-1 s each); the idle face blinks every few seconds.
 * - [BadgeMode.BADGE_VOICE] conversations: the badge's own AI chat screen stays open for the whole
 *   session, which is what makes the badge connect its A2DP speaker. It shows a status, the
 *   owner's question and each answer sentence; a keep-alive stops the badge from closing it.
 * [show] never waits; [saying] waits up to a few seconds for the badge's speaker link.
 */
class RealBadgeLink(
    private val badge: RealBadge,
    private val frames: AvatarFrames,
    private val scope: CoroutineScope,
    private val mode: StateFlow<BadgeMode>,
    /** True while a tracker scan runs: the badge then shows the radar instead of the idle avatar. */
    private val radarOn: StateFlow<Boolean> = MutableStateFlow(false),
    /** One radar frame (JPEG) for the badge at the given size and sweep angle. */
    private val radarFrame: (w: Int, h: Int, sweepDeg: Float) -> ByteArray = { _, _, _ -> ByteArray(0) },
    /**
     * A meeting or talk recording in progress. MEETING keeps the badge's chat screen open on
     * "listening" (its mic and speaker only work there) and shows no text; TALK leaves the avatar up.
     */
    private val live: StateFlow<LiveMode?> = MutableStateFlow(null),
    /** A full-screen picture (speaker timer, QR card) shown instead of the idle avatar; see [BadgeView]. */
    private val screen: StateFlow<BadgeScreen?> = MutableStateFlow(null),
    /** A conversation-starter line drawn over the idle avatar, or null. */
    private val caption: StateFlow<String?> = MutableStateFlow(null),
    /** Draws [caption] text over an avatar frame (JPEG in, JPEG out). */
    private val captionFrame: (jpeg: ByteArray, text: String) -> ByteArray = { j, _ -> j },
) : BadgeLink {
    override val connected: StateFlow<Boolean> = badge.ready
    override val events: Flow<BadgeEvent> = badge.events

    // Start with the idle face so the badge shows the avatar as soon as it connects.
    private val wanted = MutableStateFlow(Persona.DEFAULT to AvatarState.IDLE)

    private data class Snapshot(
        val persona: Persona, val state: AvatarState, val redraw: Int, val mode: BadgeMode, val radar: Boolean, val live: LiveMode?,
        val screen: BadgeScreen? = null, val caption: String? = null,
    )

    // During a talk recording the conversation stays busy, but the badge shows the idle avatar.
    private fun shownState(state: AvatarState, l: LiveMode?) = if (l == LiveMode.TALK) AvatarState.IDLE else state
    private fun snapshot() = Snapshot(
        wanted.value.first, shownState(wanted.value.second, live.value), badge.redraw.value, mode.value, radarOn.value, live.value,
        screen.value, caption.value,
    )
    private val changes = combine(
        combine(wanted, badge.redraw, mode, radarOn, live) { w, r, m, rad, l -> Snapshot(w.first, shownState(w.second, l), r, m, rad, l) },
        screen, caption,
    ) { s, sc, cap -> s.copy(screen = sc, caption = cap) }
    private fun viewOf(s: Snapshot) = BadgeView.choose(s.state, s.live, s.mode == BadgeMode.AVATAR, s.screen != null, s.radar)
    private var sweep = 0f

    init {
        scope.launch { animate() }
        scope.launch { keepChatAlive() }
    }

    private fun avatarFor(s: Snapshot) = s.mode == BadgeMode.AVATAR || s.state == AvatarState.IDLE

    /** One loop drives the badge screen; frame pushes are never cut off half-way. */
    private suspend fun animate() {
        var shown: Snapshot? = null   // what the screen shows now
        var index = 0
        var lastBlink = System.currentTimeMillis()
        while (true) {
            if (!badge.ready.value) {
                badge.ready.first { it }
                shown = null
            }
            if (dev.badgeassistant.core.LeaveChat.leaveScreenAlone(badge.parked.value, wanted.value.second)) {
                // The owner sent the badge to its own video; leave the screen alone until something unparks it.
                L.i("badge: avatar parked")
                badge.parked.first { !it }
                shown = null
                continue
            }
            if (badge.uploading.value || badge.soundBoard.value) {
                L.i("badge: avatar paused (${if (badge.uploading.value) "upload" else "sound board"})")
                combine(badge.uploading, badge.soundBoard) { u, sb -> !u && !sb }.first { it }
                shown = null
                continue
            }
            val s = snapshot()
            val view = viewOf(s)
            if (view == View.MEETING) {
                if (shown != s) {
                    badge.chatScreen(true)
                    badge.chatStatus(1) // "listening"; the meeting's text is not shown on the badge
                    shown = s
                }
                waitForChange(s, Long.MAX_VALUE)
                continue
            }
            if (view == View.SCREEN) {
                // Speaker timer or QR card: redrawn every refreshMs while it is the screen wanted.
                val current = s.screen!!
                val stillWanted = { screen.value === current && viewOf(snapshot()) == View.SCREEN && !badge.uploading.value && !badge.soundBoard.value }
                if (badge.isChatOpen) badge.chatScreen(false, stillWanted = stillWanted)
                val w = badge.info?.pictureW ?: 368
                val h = badge.info?.pictureH ?: 368
                val pushedAt = System.currentTimeMillis()
                badge.showFrame(current.frame(w, h, pushedAt), stillWanted = stillWanted)
                shown = null
                // A push takes ~1-2 s; wait only what's left of the refresh interval.
                waitForChange(s, (current.refreshMs - (System.currentTimeMillis() - pushedAt)).coerceAtLeast(1))
                continue
            }
            if (view == View.RADAR) {
                // Tracker scan: the radar replaces the idle avatar; each push advances the sweep.
                val stillWanted = { radarOn.value && wanted.value.second == AvatarState.IDLE && !badge.uploading.value && !badge.soundBoard.value && !badge.parked.value }
                if (badge.isChatOpen) badge.chatScreen(false, stillWanted = stillWanted)
                val w = badge.info?.pictureW ?: 368
                val h = badge.info?.pictureH ?: 368
                badge.showFrame(radarFrame(w, h, sweep), stillWanted = stillWanted)
                sweep = (sweep + RADAR_STEP_DEG) % 360f
                shown = null
                continue
            }
            if (view == View.CHAT) {
                // Badge voice conversation: the badge's chat screen, set once per state (never over a park).
                if (shown != s) {
                    badge.chatScreen(true, stillWanted = { !badge.parked.value })
                    badge.chatStatus(statusFor(s.state))
                    shown = s
                }
                waitForChange(s, Long.MAX_VALUE)
                continue
            }
            val list = frames.frames(s.persona, s.state)
            val sameScene = shown?.let { it.persona == s.persona && it.state == s.state && it.redraw == s.redraw && it.caption == s.caption } == true
            if (!sameScene) index = 0
            if (s.state == AvatarState.IDLE) {
                // Resting face (with the starter line, if any); blink (frame 1, then back to 0) every few seconds.
                val idle = { f: ByteArray -> s.caption?.let { captionFrame(f, it) } ?: f }
                if (!sameScene) {
                    push(idle(list[0]), s); shown = s; lastBlink = System.currentTimeMillis()
                } else if (list.size > 1 && System.currentTimeMillis() - lastBlink >= BLINK_EVERY_MS) {
                    push(idle(list[1]), s); push(idle(list[0]), s); lastBlink = System.currentTimeMillis()
                }
                val untilBlink = BLINK_EVERY_MS - (System.currentTimeMillis() - lastBlink)
                waitForChange(s, untilBlink.coerceIn(50, BLINK_EVERY_MS))
            } else {
                push(list[index % list.size], s); index++; shown = s
                if (list.size == 1) waitForChange(s, Long.MAX_VALUE)
            }
        }
    }

    /** Pushes a frame for scene [s], unless the conversation has moved on by the time the badge is free. */
    private suspend fun push(jpeg: ByteArray, s: Snapshot) {
        val stillWanted = {
            !badge.uploading.value && !badge.soundBoard.value && live.value != LiveMode.MEETING && !(badge.parked.value && wanted.value.second == AvatarState.IDLE) && snapshot().let { now -> viewOf(now) == View.AVATAR && now.state == s.state && now.persona == s.persona }
        }
        if (badge.isChatOpen) badge.chatScreen(false, stillWanted = stillWanted)
        badge.showFrame(jpeg, stillWanted = stillWanted)
    }

    private suspend fun waitForChange(s: Snapshot, timeoutMs: Long) {
        withTimeoutOrNull(timeoutMs) {
            changes.first {
                it.persona != s.persona || it.state != s.state || it.redraw != s.redraw || it.mode != s.mode || it.radar != s.radar ||
                    it.live != s.live || it.screen !== s.screen || it.caption != s.caption
            }
        }
    }

    private suspend fun keepChatAlive() {
        while (true) {
            delay(KEEP_ALIVE_MS)
            val s = snapshot()
            if (avatarFor(s) || !badge.ready.value || badge.uploading.value || badge.parked.value) continue
            if (!badge.isChatOpen) {
                L.i("badge: chat screen was closed mid-session, reopening")
                badge.chatScreen(true)
            }
            badge.chatStatus(statusFor(s.state))
        }
    }

    /** Badge chat-screen status codes: 1 listening, 4 thinking, 7 answer follows. */
    private fun statusFor(state: AvatarState) = when (state) {
        AvatarState.LISTENING -> 1
        AvatarState.THINKING -> 4
        else -> 7
    }

    override suspend fun show(persona: Persona, state: AvatarState) {
        if (dev.badgeassistant.core.LeaveChat.unparks(wanted.value.second, state)) badge.unpark("conversation")
        wanted.value = persona to state
    }

    override suspend fun heard(text: String) {
        if (!badge.ready.value || mode.value == BadgeMode.AVATAR || live.value != null) return
        badge.chatStatus(5)
        badge.chatQuestion(text)
    }

    override suspend fun saying(sentence: String) {
        if (!badge.ready.value || mode.value == BadgeMode.AVATAR || live.value != null) return
        badge.chatStatus(7)
        badge.chatAnswer(sentence)
        if (!badge.a2dp.value) {
            val t0 = System.currentTimeMillis()
            val up = badge.awaitA2dp(A2DP_WAIT_MS)
            L.i("badge: speaker link ${if (up) "up" else "not up"} after ${System.currentTimeMillis() - t0} ms")
        }
        // The link coming up isn't enough: Android takes a moment to move media audio onto it
        // (device, 2026-12-01: a sentence 100 ms after the link came up still played on the phone).
        if (badge.a2dp.value && !badge.mediaOnBadge()) {
            val t0 = System.currentTimeMillis()
            withTimeoutOrNull(ROUTE_WAIT_MS) { while (!badge.mediaOnBadge()) delay(100) }
            L.i("badge: media moved to the badge after ${System.currentTimeMillis() - t0} ms")
        }
        L.i("badge: speaking via ${badge.route(AudioAttributes.USAGE_MEDIA)}")
    }

    private companion object {
        const val KEEP_ALIVE_MS = 4_000L
        const val A2DP_WAIT_MS = 4_500L
        const val ROUTE_WAIT_MS = 1_500L
        const val BLINK_EVERY_MS = 5_000L
        const val RADAR_STEP_DEG = 30f // a frame takes ~0.6 s to reach the badge
    }
}
