package dev.badgeassistant.core

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.merge

/** Shows every state on both badges (the phone screen and the real badge); taps from either count. */
class MirrorBadgeLink(private val primary: BadgeLink, private val secondary: BadgeLink) : BadgeLink {
    override val connected: StateFlow<Boolean> = primary.connected
    override val events: Flow<BadgeEvent> = merge(primary.events, secondary.events)

    override suspend fun show(persona: Persona, state: AvatarState) {
        primary.show(persona, state)
        secondary.show(persona, state)
    }

    override suspend fun heard(text: String) {
        primary.heard(text)
        secondary.heard(text)
    }

    override suspend fun saying(sentence: String) {
        primary.saying(sentence)
        secondary.saying(sentence)
    }
}
