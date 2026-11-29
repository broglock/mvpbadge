package dev.badgeassistant.core

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

sealed interface BadgeEvent {
    data object Tap : BadgeEvent
    data class Button(val index: Int) : BadgeEvent
}

/** The badge as the rest of the app sees it: show a persona/state, report taps and buttons. */
interface BadgeLink {
    val connected: StateFlow<Boolean>
    val events: Flow<BadgeEvent>
    suspend fun show(persona: Persona, state: AvatarState)
}
