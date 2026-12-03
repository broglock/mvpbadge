package dev.badgeassistant.core

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

sealed interface BadgeEvent {
    data object Tap : BadgeEvent
    /** The badge's own talk control was pressed and the badge is already recording the owner. */
    data object Talk : BadgeEvent
    /** A side-button press while the badge showed our avatar (the badge then plays its own video). */
    data object SidePress : BadgeEvent
    /** The side button on the badge's chat screen: leave to the badge video; ends things, never starts them. */
    data object LeftChat : BadgeEvent
    data class Button(val index: Int) : BadgeEvent
}

/** The badge as the rest of the app sees it: show a persona/state, report taps and buttons. */
interface BadgeLink {
    val connected: StateFlow<Boolean>
    val events: Flow<BadgeEvent>
    suspend fun show(persona: Persona, state: AvatarState)

    /** The owner's recognised words, for a badge that shows the conversation as text. */
    suspend fun heard(text: String) {}

    /** Called before each sentence is spoken; may wait briefly until the badge can play audio. */
    suspend fun saying(sentence: String) {}
}
