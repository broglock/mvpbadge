package dev.badgeassistant.memory

import dev.badgeassistant.core.Command
import dev.badgeassistant.core.CommandMatcher
import org.junit.Assert.assertEquals
import org.junit.Test

class MeetRoutingTest {
    private val anna = CloseContact("a", "Anna", "Smith", "my wife", "notes")
    private fun route(said: String, contacts: List<CloseContact> = listOf(anna), on: Boolean = true): MeetRoute {
        val meet = CommandMatcher.match(said) as? Command.Meet ?: return MeetRoute.None
        return MeetRouting.route(meet, contacts, conversationsOn = on)
    }

    // Review 2026-12-02: "my <relation>" anywhere used to start a recorded meeting.
    @Test fun everydayPhrasesAreNotMeetings() {
        listOf("call my mom", "text my wife", "I love my wife", "where's my wife", "my son loves robots").forEach {
            assertEquals(it, MeetRoute.None, route(it))
        }
    }

    @Test fun introductionsStillWork() {
        assertEquals(MeetRoute.Networking("John"), route("meet my friend John"))
        assertEquals(MeetRoute.None, route("meet my friend John", on = false))
        assertEquals(MeetRoute.Close(anna), route("Anna, my wife."))
        assertEquals(MeetRoute.Close(anna), route("Anna, my wife.", on = false))
        assertEquals(MeetRoute.None, route("Anna, my wife.", contacts = emptyList()))
        // Owner, 2026-12-02: "this is my wife, Anna" (not saved) started a networking meeting about the conference.
        assertEquals(MeetRoute.None, route("meet my wife Beth"))
        assertEquals(MeetRoute.None, route("This is my wife, Anna.", contacts = emptyList()))
    }
}
