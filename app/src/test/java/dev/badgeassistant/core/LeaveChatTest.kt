package dev.badgeassistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Owner, 2026-12-02: the side button on the chat screen should leave the badge on its cog video,
// but a new conversation started and the chat came back.
class LeaveChatTest {
    @Test fun sideButtonOnTheChatScreenNeverStartsAConversation() {
        assertEquals(LeaveChat.Action.NOTHING, LeaveChat.action(recording = false, state = AvatarState.IDLE))
        AvatarState.entries.filter { it != AvatarState.IDLE }.forEach {
            assertEquals(it.name, LeaveChat.Action.END_CONVERSATION, LeaveChat.action(recording = false, state = it))
        }
        assertEquals(LeaveChat.Action.END_RECORDING, LeaveChat.action(recording = true, state = AvatarState.IDLE))
    }

    @Test fun onlyANewConversationBringsTheAvatarBack() {
        assertTrue(LeaveChat.unparks(previous = AvatarState.IDLE, next = AvatarState.LISTENING))
        assertTrue(LeaveChat.unparks(previous = null, next = AvatarState.LISTENING))
        // A late update from the conversation the owner just ended must not undo the press.
        assertFalse(LeaveChat.unparks(previous = AvatarState.TALKING, next = AvatarState.LISTENING))
        assertFalse(LeaveChat.unparks(previous = AvatarState.THINKING, next = AvatarState.TALKING))
        assertFalse(LeaveChat.unparks(previous = AvatarState.TALKING, next = AvatarState.IDLE))
    }
}
