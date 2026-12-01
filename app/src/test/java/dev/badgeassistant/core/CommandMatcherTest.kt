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

    // Device, 2026-12-01: the badge mic's audio starts ~1 s after its rings flash, so "Meet" gets clipped.
    @Test fun meetWithTheFirstWordClipped() {
        assertEquals(Command.Meet("John"), CommandMatcher.match("My friend John."))
        assertEquals(Command.Meet("John"), CommandMatcher.match("friend John"))
        assertNull(CommandMatcher.match("my friend said hello"))
        assertNull(CommandMatcher.match("my friend is here"))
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

    @Test fun loneByeIsNotAGoodbye() {
        assertFalse(CommandMatcher.isGoodbye("Bye.", "John"))     // Whisper hallucinates this on short noise
        assertTrue(CommandMatcher.isGoodbye("bye John", "John"))
        assertTrue(CommandMatcher.isGoodbye("okay, bye", "John"))
    }

    @Test fun meetIgnoresEverydayPhrases() {
        assertNull(CommandMatcher.match("this is great"))
        assertNull(CommandMatcher.match("LiLi this is weird"))
        assertNull(CommandMatcher.match("meet you there"))
        assertNull(CommandMatcher.match("meet tomorrow"))
    }

    @Test fun meetTakesTheNameFromALongerIntroduction() {
        assertEquals(Command.Meet("John Carter"), CommandMatcher.match("This is John Carter from Contoso."))
        assertEquals(Command.Meet("Priya"), CommandMatcher.match("meet my friend Priya from Fabrikam"))
    }

    @Test fun goodbyeToleratesMishearing() {
        assertTrue(CommandMatcher.isGoodbye("great, bye Jon", "John"))
        assertTrue(CommandMatcher.isGoodbye("nice meeting you John", "John"))
        assertTrue(CommandMatcher.isGoodbye("okay see you later", "John"))
        assertFalse(CommandMatcher.isGoodbye("John, did you see the keynote", "John"))
    }
}
