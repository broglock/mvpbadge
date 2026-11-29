package dev.badgeassistant.core

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/** Stand-in for the real badge: the phone screen draws [shown]; taps come from [simulateTap]. */
class FakeBadgeLink : BadgeLink {
    private val _shown = MutableStateFlow(Persona.DEFAULT to AvatarState.IDLE)
    val shown: StateFlow<Pair<Persona, AvatarState>> = _shown.asStateFlow()

    override val connected: StateFlow<Boolean> = MutableStateFlow(true).asStateFlow()

    private val _events = MutableSharedFlow<BadgeEvent>(extraBufferCapacity = 8)
    override val events: SharedFlow<BadgeEvent> = _events.asSharedFlow()

    override suspend fun show(persona: Persona, state: AvatarState) {
        _shown.value = persona to state
    }

    fun simulateTap() {
        _events.tryEmit(BadgeEvent.Tap)
    }
}
