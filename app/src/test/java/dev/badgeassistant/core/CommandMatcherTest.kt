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

    @Test fun relationIsExtracted() {
        assertEquals(Command.Meet("Anna", "wife"), CommandMatcher.match("meet my wife Anna"))
        assertEquals(Command.Meet("Anna", "wife"), CommandMatcher.match("this is Anna my wife"))
        assertEquals(Command.Meet("Sam", "girlfriend"), CommandMatcher.match("meet my girlfriend Sam"))
        assertEquals(Command.Meet("Lea", "niece"), CommandMatcher.match("this is my niece Lea"))
        assertEquals(Command.Meet("Keith", "neighbour"), CommandMatcher.match("say hi to Keith, my neighbour."))
        assertEquals(Command.Meet("Anna", "wife", introduced = false), CommandMatcher.match("my wife Anna"))
        assertEquals(Command.Meet("Anna", "wife", introduced = false), CommandMatcher.match("Anna, my wife."))
        assertEquals(Command.Meet("Anna", "wife"), CommandMatcher.match("this is my wife, Anna"))
        assertEquals(Command.Meet("John", null), CommandMatcher.match("meet my friend John"))
    }

    @Test fun newCommands() {
        assertEquals(Command.ShowCard, CommandMatcher.match("show my card"))
        assertEquals(Command.ShowLinkedIn, CommandMatcher.match("show my LinkedIn"))
        assertEquals(Command.ShowLinkedIn, CommandMatcher.match("LiLi, show my linked in"))
        assertEquals(Command.HideCard, CommandMatcher.match("hide my card"))
        assertEquals(Command.ScanWifi, CommandMatcher.match("scan wi-fi"))
        assertEquals(Command.ScanWifi, CommandMatcher.match("scan the wifi"))
        assertEquals(Command.ScanWifi, CommandMatcher.match("check the Wi-Fi"))
        assertEquals(Command.StartTimer(20), CommandMatcher.match("start a 20 minute timer"))
        assertEquals(Command.StartTimer(20), CommandMatcher.match("start a twenty-minute timer"))
        assertEquals(Command.StartTimer(5), CommandMatcher.match("timer for 5 minutes"))
        assertEquals(Command.StartTimer(45), CommandMatcher.match("start a forty five minute timer"))
        assertNull(CommandMatcher.match("start a 0 minute timer"))
        assertNull(CommandMatcher.match("start a 500 minute timer"))
        assertEquals(Command.ShowStarters, CommandMatcher.match("show my starters"))
        assertEquals(Command.HideStarters, CommandMatcher.match("hide my starters"))
        assertNull(CommandMatcher.match("what's on my card"))
    }

    // Device, 2026-12-02: the badge mic clipped the start and the owner repeated: "my LinkedIn. Show my LinkedIn."
    @Test fun commandAsOneSentenceOfWhatWasHeard() {
        assertEquals(Command.ShowLinkedIn, CommandMatcher.match("my LinkedIn. Show my LinkedIn."))
        assertEquals(Command.ShowLinkedIn, CommandMatcher.match("my LinkedIn."))
        assertEquals(Command.ScanWifi, CommandMatcher.match("Well, that was fun. Scan the wifi."))
        assertNull(CommandMatcher.match("I updated my LinkedIn yesterday."))
    }

    // Owner, 2026-12-02: "allow me to add my dog, son in law, daughter".
    @Test fun inLawsPetsAndChildren() {
        assertEquals(Command.Meet("Mark", "son in law"), CommandMatcher.match("meet my son in law Mark"))
        assertEquals(Command.Meet("Mark", "son in law"), CommandMatcher.match("this is my son-in-law, Mark."))
        assertEquals(Command.Meet("Rex", "dog"), CommandMatcher.match("this is my dog Rex"))
        assertEquals(Command.Meet("Emma", "daughter"), CommandMatcher.match("meet my daughter Emma"))
        assertTrue(Relations.known("my son-in-law")); assertTrue(Relations.known("My dog")); assertTrue(Relations.known("daughter"))
        assertFalse(Relations.known("my pal"))
    }

    // Owner, 2026-12-02: the badge mic clipped "this is my", so only "daughter Alexandra." was heard.
    @Test fun clippedIntroductionStillNamesTheRelation() {
        assertEquals(Command.Meet("Alexandra", "daughter", introduced = false), CommandMatcher.match("daughter Alexandra."))
        assertEquals(Command.Meet("Shay", "son in law", introduced = false), CommandMatcher.match("son-in-law Shay."))
        assertEquals(Command.Meet("Rex", "dog", introduced = false), CommandMatcher.match("dog, Rex"))
        assertNull(CommandMatcher.match("daughter is coming over today"))
        assertNull(CommandMatcher.match("dog food"))
    }
}
