package dev.badgeassistant.badge

import dev.badgeassistant.core.AvatarState
import dev.badgeassistant.listen.LiveMode
import org.junit.Assert.assertEquals
import org.junit.Test

class BadgeViewTest {
    private fun choose(state: AvatarState = AvatarState.IDLE, live: LiveMode? = null, avatarMode: Boolean = false, screen: Boolean = false, radar: Boolean = false) =
        BadgeView.choose(state, live, avatarMode, screen, radar)

    @Test fun conversationBeatsScreen() {
        assertEquals(View.CHAT, choose(state = AvatarState.TALKING, screen = true, radar = true))
        // In avatar mode the conversation is the animated avatar, still above any screen.
        assertEquals(View.AVATAR, choose(state = AvatarState.TALKING, avatarMode = true, screen = true))
    }

    @Test fun meetingFirst() {
        assertEquals(View.MEETING, choose(state = AvatarState.LISTENING, live = LiveMode.MEETING, screen = true))
    }

    @Test fun screenBeatsRadar() {
        assertEquals(View.SCREEN, choose(screen = true, radar = true))
    }

    @Test fun radarBeatsAvatar() {
        assertEquals(View.RADAR, choose(radar = true))
        assertEquals(View.AVATAR, choose())
    }

    @Test fun talkRecordingKeepsScreens() {
        // During a talk recording the shown state is IDLE (RealBadgeLink.shownState).
        assertEquals(View.SCREEN, choose(live = LiveMode.TALK, screen = true))
    }
}
