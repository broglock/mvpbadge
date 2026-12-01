package dev.badgeassistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandMatcherTest {
    @Test fun meetPhrases() {
        assertEquals(Command.Meet("John"), CommandMatcher.match("meet my friend John"))
        assertEquals(Command.Meet("John Carter"), CommandMatcher.match("LiLi meet John Carter"))
        assertEquals(Command.Meet("Priya"), CommandMatcher.match("this is Priya."))
        assertEquals(Command.Meet("Sam"), CommandMatcher.match("say hi to sam"))
    }

    @Test fun notMeet() {
        assertNull(CommandMatcher.match("what did I eat at the meet up today and why"))
        assertNull(CommandMatcher.match("meet"))
        assertNull(CommandMatcher.match("what's the weather"))
    }

    @Test fun recordingCommands() {
        assertEquals(Command.StartRecording, CommandMatcher.match("start recording"))
        assertEquals(Command.StartRecording, CommandMatcher.match("start a recording"))
        assertEquals(Command.StopRecording, CommandMatcher.match("Leeroy stop recording"))
    }

    @Test fun stopInTranscriptNeedsWakeName() {
        assertFalse(CommandMatcher.stopRecordingInTranscript("and now we stop recording the demo"))
        assertTrue(CommandMatcher.stopRecordingInTranscript("lily stop recording"))
        assertTrue(CommandMatcher.stopRecordingInTranscript("thanks everyone. Leroy, stop recording."))
    }

    @Test fun goodbyeToleratesMishearing() {
        assertTrue(CommandMatcher.isGoodbye("great, bye Jon", "John"))
        assertTrue(CommandMatcher.isGoodbye("nice meeting you John", "John"))
        assertTrue(CommandMatcher.isGoodbye("okay see you later", "John"))
        assertFalse(CommandMatcher.isGoodbye("John, did you see the keynote", "John"))
    }
}
