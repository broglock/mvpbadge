package dev.badgeassistant.core

/**
 * The side button on the badge's chat screen means "leave": the badge goes to its own video and stays there
 * (owner, 2026-12-02). It ends what's running and never starts a conversation, unlike a tap.
 */
object LeaveChat {
    enum class Action { NOTHING, END_CONVERSATION, END_RECORDING }

    fun action(recording: Boolean, state: AvatarState): Action = when {
        recording -> Action.END_RECORDING
        state != AvatarState.IDLE -> Action.END_CONVERSATION
        else -> Action.NOTHING
    }

    /**
     * Parked means the owner sent the badge to its own video: draw nothing (not even the chat screen of a
     * conversation that hasn't reported its end yet) until something unparks it. Anything new unparks first.
     */
    @Suppress("UNUSED_PARAMETER")
    fun leaveScreenAlone(parked: Boolean, state: AvatarState): Boolean = parked

    /** Only a conversation starting (from idle) brings the avatar back over the video, not its later updates. */
    fun unparks(previous: AvatarState?, next: AvatarState): Boolean =
        next != AvatarState.IDLE && (previous == null || previous == AvatarState.IDLE)
}
