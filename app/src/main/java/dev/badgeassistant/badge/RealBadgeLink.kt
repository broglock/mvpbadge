package dev.badgeassistant.badge

import dev.badgeassistant.core.AvatarState
import dev.badgeassistant.core.BadgeEvent
import dev.badgeassistant.core.BadgeLink
import dev.badgeassistant.core.Persona
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/**
 * [BadgeLink] for the real badge. [show] never waits: the latest wanted face is pushed as soon
 * as the badge is free (frames take ~0.6-1 s), and re-pushed when the badge's screen was taken
 * over (reconnect, or the badge's own chat screen while its mic listens). LISTENING is not
 * pushed: the badge shows its own listening screen while the mic is on.
 */
class RealBadgeLink(private val badge: RealBadge, private val frames: AvatarFrames, scope: CoroutineScope) : BadgeLink {
    override val connected: StateFlow<Boolean> = badge.ready
    override val events: Flow<BadgeEvent> = badge.events

    // Start with the idle face so the badge shows the avatar as soon as it connects.
    private val wanted = MutableStateFlow<Pair<Persona, AvatarState>?>(Persona.DEFAULT to AvatarState.IDLE)

    init {
        scope.launch {
            combine(wanted.filterNotNull(), badge.redraw, badge.ready) { w, _, ready -> w.takeIf { ready } }
                .conflate()
                .collect { w ->
                    if (w == null || w.second == AvatarState.LISTENING) return@collect
                    val info = badge.info
                    badge.showFrame(frames.jpeg(w.first, w.second, info?.pictureW ?: 368, info?.pictureH ?: 368))
                }
        }
    }

    override suspend fun show(persona: Persona, state: AvatarState) {
        wanted.value = persona to state
    }
}
