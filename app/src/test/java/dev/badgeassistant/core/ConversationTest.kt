package dev.badgeassistant.core

import dev.badgeassistant.brain.Brain
import dev.badgeassistant.brain.BrainError
import dev.badgeassistant.settings.ApiKeyStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScriptedEars(vararg heard: Heard) : Ears {
    val queue = ArrayDeque(heard.toList())
    override suspend fun listen(timeoutMs: Long): Heard = queue.removeFirstOrNull() ?: Heard.Nothing
}

/** Each call takes the next script: deltas, then optionally an error; optionally waits on a gate first. */
class ScriptedBrain : Brain {
    data class Script(
        val deltas: List<String>,
        val error: BrainError.Kind? = null,
        val gate: CompletableDeferred<Unit>? = null,
    )

    val scripts = ArrayDeque<Script>()
    val calls = mutableListOf<Pair<Persona, List<Turn>>>()
    val memories = mutableListOf<String>()

    override fun reply(persona: Persona, history: List<Turn>, memory: String): Flow<String> {
        calls += persona to history
        memories += memory
        val s = scripts.removeFirstOrNull() ?: Script(listOf("Okay."))
        return flow {
            s.gate?.await()
            s.deltas.forEach { emit(it) }
            s.error?.let { throw BrainError(it, "scripted") }
        }
    }
}

class RecordingVoice : Voice {
    val spoken = mutableListOf<Pair<Persona, String>>()
    var stopped = 0
    var gate: CompletableDeferred<Unit>? = null
    override suspend fun speak(persona: Persona, sentence: String) {
        spoken += persona to sentence
        gate?.await()
    }
    override fun stop() { stopped++ }
}

class RecordingBadge(private val voice: RecordingVoice? = null) : BadgeLink {
    val shownLog = mutableListOf<Pair<Persona, AvatarState>>()
    val heardLog = mutableListOf<String>()
    /** Each sentence with how many sentences the voice had already spoken at that moment. */
    val sayingLog = mutableListOf<Pair<String, Int>>()
    override suspend fun heard(text: String) { heardLog += text }
    override suspend fun saying(sentence: String) { sayingLog += sentence to (voice?.spoken?.size ?: -1) }
    override val connected: StateFlow<Boolean> = MutableStateFlow(true)
    override val events: Flow<BadgeEvent> = emptyFlow()
    override suspend fun show(persona: Persona, state: AvatarState) { shownLog += persona to state }
}

class FixedKeys(private var key: String?) : ApiKeyStore {
    override fun get() = key
    override fun set(key: String) { this.key = key }
    override fun clear() { key = null }
}

class RecordingIntroPlayer : IntroPlayer {
    val played = mutableListOf<Persona>()
    var gate: CompletableDeferred<Unit>? = null
    override suspend fun play(persona: Persona) {
        played += persona
        gate?.await()
    }
}

class ConversationTest {
    private val brain = ScriptedBrain()
    private val voice = RecordingVoice()
    private val badge = RecordingBadge(voice)
    private val intro = RecordingIntroPlayer()

    private fun TestScope.conversation(
        ears: Ears, key: String? = "sk", memoryContext: (String) -> String = { "" },
        onCommand: suspend (Persona, Command) -> CommandOutcome = { _, _ -> CommandOutcome.NotHandled },
    ) =
        Conversation(
            badge, ears, brain, voice, FixedKeys(key),
            CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob()),
            intro = intro,
            memoryContext = memoryContext,
            onCommand = onCommand,
        )

    @Test fun sayingTheOtherNameMidConversationSwitchesPersona() = runTest {
        val c = conversation(ScriptedEars(Heard.Text("hello"), Heard.Text("Leeroy, what do you think?"), Heard.Nothing))
        c.trigger(); advanceUntilIdle()
        assertEquals(listOf(Persona.LILI, Persona.LEEROY), brain.calls.map { it.first })
        assertEquals("what do you think?", brain.calls[1].second.last().text)
        assertEquals(3, brain.calls[1].second.size) // LiLi's exchange carries over
        assertEquals(Persona.LEEROY, c.persona.value)
    }

    @Test fun handsCommandsToOnCommand() = runTest {
        val got = mutableListOf<Command>()
        val c = conversation(ScriptedEars(Heard.Text("meet my friend John"), Heard.Nothing), onCommand = { _, cmd -> got += cmd; CommandOutcome.Done() })
        c.trigger(); advanceUntilIdle()
        assertEquals(listOf<Command>(Command.Meet("John")), got)
        assertEquals(0, brain.calls.size)
    }

    @Test fun doneSaysItsLineAndEnds() = runTest {
        val c = conversation(ScriptedEars(Heard.Text("show my card"), Heard.Text("hello")), onCommand = { _, _ -> CommandOutcome.Done("Scan away!") })
        c.trigger(); advanceUntilIdle()
        assertTrue(voice.spoken.map { it.second }.contains("Scan away!"))
        assertEquals(0, brain.calls.size)
    }

    @Test fun continueAddsContextAndReplies() = runTest {
        brain.scripts += ScriptedBrain.Script(listOf("Hi Anna."))
        brain.scripts += ScriptedBrain.Script(listOf("Sure."))
        val c = conversation(
            ScriptedEars(Heard.Text("meet my wife Anna"), Heard.Text("what is he like"), Heard.Nothing),
            onCommand = { _, cmd -> if (cmd is Command.Meet) CommandOutcome.Continue("CTX") else CommandOutcome.NotHandled },
        )
        c.trigger(); advanceUntilIdle()
        assertEquals(2, brain.calls.size)
        assertEquals("meet my wife Anna", brain.calls[0].second.last().text)
        assertTrue(brain.memories[0].contains("CTX"))
        assertTrue(brain.memories[1].contains("CTX"))
    }

    @Test fun continueReportsTheReply() = runTest {
        brain.scripts += ScriptedBrain.Script(listOf("Hi Anna."))
        val got = mutableListOf<String>()
        val c = conversation(
            ScriptedEars(Heard.Text("meet my wife Anna"), Heard.Nothing),
            onCommand = { _, _ -> CommandOutcome.Continue("CTX") { got += it } },
        )
        c.trigger(); advanceUntilIdle()
        assertEquals(listOf("Hi Anna."), got)
    }

    @Test fun unhandledCommandGoesToTheBrain() = runTest {
        val c = conversation(ScriptedEars(Heard.Text("meet my friend John"), Heard.Nothing), onCommand = { _, _ -> CommandOutcome.NotHandled })
        c.trigger(); advanceUntilIdle()
        assertEquals(1, brain.calls.size)
    }

    @Test fun passesMemoryContextToBrain() = runTest {
        val c = conversation(ScriptedEars(Heard.Text("hello"), Heard.Nothing), memoryContext = { "MEMORY:$it" })
        c.trigger(); advanceUntilIdle()
        assertEquals(listOf("MEMORY:hello"), brain.memories)
    }

    @Test fun choosingAPersonaWhileIdleShowsItRightAway() = runTest {
        val c = conversation(ScriptedEars())
        c.choosePersona(Persona.LEEROY); advanceUntilIdle()
        assertEquals(Persona.LEEROY, c.persona.value)
        assertEquals(listOf(Persona.LEEROY to AvatarState.IDLE), badge.shownLog)
    }

    @Test fun choosingAPersonaMidConversationIsIgnored() = runTest {
        voice.gate = CompletableDeferred()
        brain.scripts += ScriptedBrain.Script(listOf("Hi."))
        val c = conversation(ScriptedEars(Heard.Text("hello"), Heard.Nothing))
        c.trigger(); advanceUntilIdle()
        c.choosePersona(Persona.LEEROY); advanceUntilIdle()
        assertEquals(Persona.LILI, c.persona.value)
        voice.gate!!.complete(Unit); advanceUntilIdle()
        assertEquals(Persona.LILI to AvatarState.IDLE, badge.shownLog.last())
    }

    @Test fun badgeGetsTheQuestionAndEachSentenceBeforeItIsSpoken() = runTest {
        brain.scripts += ScriptedBrain.Script(listOf("Hello", " there. How", " are you?"))
        val c = conversation(ScriptedEars(Heard.Text("hi"), Heard.Nothing))
        c.trigger(); advanceUntilIdle()
        assertEquals(listOf("hi"), badge.heardLog)
        assertEquals(listOf("Hello there." to 0, "How are you?" to 1), badge.sayingLog)
        assertEquals(listOf("Hello there.", "How are you?"), voice.spoken.map { it.second })
    }

    @Test fun closingReplyEndsTheSessionWithAGoodbye() = runTest {
        brain.scripts += ScriptedBrain.Script(listOf("Here is a joke."))
        val c = conversation(ScriptedEars(Heard.Text("tell me a joke"), Heard.Text("that's all, thanks"), Heard.Text("never reached")))
        c.trigger(); advanceUntilIdle()
        assertEquals(1, brain.calls.size)
        assertEquals(listOf("Here is a joke.", Conversation.GOODBYE), voice.spoken.map { it.second })
        assertEquals(AvatarState.IDLE, c.state.value)
    }

    @Test fun badgeGetsErrorLinesToo() = runTest {
        val c = conversation(ScriptedEars(Heard.Text("hi"), Heard.Nothing), key = null)
        c.trigger(); advanceUntilIdle()
        assertEquals(listOf(ErrorLines.NO_KEY to 0), badge.sayingLog)
    }

    @Test fun whoAreYou_playsIntroWithoutCallingBrain() = runTest {
        val c = conversation(ScriptedEars(Heard.Text("who are you?"), Heard.Nothing))
        c.trigger(); advanceUntilIdle()
        assertEquals(listOf(Persona.LILI), intro.played)
        assertTrue(brain.calls.isEmpty())
        assertTrue(voice.spoken.isEmpty())
        assertEquals(
            listOf(AvatarState.LISTENING, AvatarState.TALKING, AvatarState.LISTENING, AvatarState.IDLE),
            badge.shownLog.map { it.second },
        )
    }

    @Test fun whoAreYou_worksWithoutApiKey() = runTest {
        val c = conversation(ScriptedEars(Heard.Text("who are you"), Heard.Nothing), key = null)
        c.trigger(); advanceUntilIdle()
        assertEquals(1, intro.played.size)
        assertTrue(voice.spoken.none { it.second == ErrorLines.NO_KEY })
    }

    @Test fun introThenFollowUp_historyIncludesTranscript() = runTest {
        val c = conversation(ScriptedEars(Heard.Text("who are you"), Heard.Text("what's on your blog"), Heard.Nothing))
        c.trigger(); advanceUntilIdle()
        assertEquals(
            listOf(
                Turn(Role.USER, "who are you"),
                Turn(Role.ASSISTANT, Intro.TRANSCRIPT),
                Turn(Role.USER, "what's on your blog"),
            ),
            brain.calls.single().second,
        )
    }

    @Test fun triggerDuringIntro_isIgnored() = runTest {
        intro.gate = CompletableDeferred()
        val c = conversation(ScriptedEars(Heard.Text("who are you"), Heard.Nothing))
        c.trigger(); advanceUntilIdle()
        c.trigger(Persona.LEEROY); advanceUntilIdle()
        intro.gate!!.complete(Unit); advanceUntilIdle()
        assertEquals(Persona.LILI, c.persona.value)
        assertEquals(1, intro.played.size)
    }

    @Test fun fullTurn_walksStatesAndSpeaksSentences() = runTest {
        brain.scripts += ScriptedBrain.Script(listOf("Hello", " there. How", " are you?"))
        val c = conversation(ScriptedEars(Heard.Text("hi"), Heard.Nothing))
        c.trigger(); advanceUntilIdle()
        assertEquals(listOf("Hello there.", "How are you?"), voice.spoken.map { it.second })
        assertEquals(
            listOf(AvatarState.LISTENING, AvatarState.THINKING, AvatarState.TALKING, AvatarState.LISTENING, AvatarState.IDLE),
            badge.shownLog.map { it.second },
        )
        assertEquals(AvatarState.IDLE, c.state.value)
    }

    @Test fun followUp_keepsHistoryWithinSession() = runTest {
        brain.scripts += ScriptedBrain.Script(listOf("Reply one."))
        brain.scripts += ScriptedBrain.Script(listOf("Reply two."))
        val c = conversation(ScriptedEars(Heard.Text("hi"), Heard.Text("again"), Heard.Nothing))
        c.trigger(); advanceUntilIdle()
        assertEquals(
            listOf(Turn(Role.USER, "hi"), Turn(Role.ASSISTANT, "Reply one."), Turn(Role.USER, "again")),
            brain.calls[1].second,
        )
    }

    @Test fun historyClearedAfterIdle() = runTest {
        val ears = ScriptedEars(Heard.Text("first"), Heard.Nothing)
        val c = conversation(ears)
        c.trigger(); advanceUntilIdle()
        ears.queue += Heard.Text("second"); ears.queue += Heard.Nothing
        c.trigger(); advanceUntilIdle()
        assertEquals(listOf(Turn(Role.USER, "second")), brain.calls[1].second)
    }

    @Test fun triggerWithPersona_switchesPersona() = runTest {
        val c = conversation(ScriptedEars(Heard.Text("hi"), Heard.Nothing))
        c.trigger(Persona.LEEROY); advanceUntilIdle()
        assertTrue(voice.spoken.isNotEmpty() && voice.spoken.all { it.first == Persona.LEEROY })
        assertTrue(badge.shownLog.all { it.first == Persona.LEEROY })
        assertEquals(Persona.LEEROY, brain.calls.single().first)
    }

    @Test fun triggerWhileBusy_isIgnored() = runTest {
        val gate = CompletableDeferred<Unit>()
        brain.scripts += ScriptedBrain.Script(listOf("Sure thing."), gate = gate)
        val c = conversation(ScriptedEars(Heard.Text("hi"), Heard.Nothing))
        c.trigger(); advanceUntilIdle()
        assertEquals(AvatarState.THINKING, c.state.value)
        c.trigger(); advanceUntilIdle()
        val voiceGate = CompletableDeferred<Unit>()
        voice.gate = voiceGate
        gate.complete(Unit); advanceUntilIdle()
        assertEquals(AvatarState.TALKING, c.state.value)
        c.trigger(Persona.LEEROY); advanceUntilIdle()
        voiceGate.complete(Unit); advanceUntilIdle()
        assertEquals(1, brain.calls.size)
        assertEquals(Persona.LILI, c.persona.value)
        assertEquals(AvatarState.IDLE, c.state.value)
    }

    @Test fun nothingHeard_returnsIdleWithoutCallingBrain() = runTest {
        val c = conversation(ScriptedEars(Heard.Nothing))
        c.trigger(); advanceUntilIdle()
        assertEquals(AvatarState.IDLE, c.state.value)
        assertTrue(brain.calls.isEmpty())
        assertTrue(voice.spoken.isEmpty())
    }

    @Test fun brainFailureMidStream_speaksApologyAndReturnsIdle() = runTest {
        brain.scripts += ScriptedBrain.Script(listOf("Sure. "), error = BrainError.Kind.NETWORK)
        val c = conversation(ScriptedEars(Heard.Text("hi"), Heard.Text("never heard")))
        c.trigger(); advanceUntilIdle()
        assertEquals(listOf("Sure.", ErrorLines.forKind(BrainError.Kind.NETWORK)), voice.spoken.map { it.second })
        assertEquals(AvatarState.IDLE, c.state.value)
        assertEquals(1, brain.calls.size)
    }

    @Test fun missingApiKey_speaksSetupHintWithoutCallingBrain() = runTest {
        val c = conversation(ScriptedEars(Heard.Text("hi")), key = null)
        c.trigger(); advanceUntilIdle()
        assertEquals(listOf(ErrorLines.NO_KEY), voice.spoken.map { it.second })
        assertTrue(brain.calls.isEmpty())
        assertEquals(AvatarState.IDLE, c.state.value)
    }

    @Test fun cancel_stopsVoiceAndReturnsIdle() = runTest {
        voice.gate = CompletableDeferred()
        brain.scripts += ScriptedBrain.Script(listOf("A long answer. "))
        val c = conversation(ScriptedEars(Heard.Text("hi")))
        c.trigger(); advanceUntilIdle()
        assertEquals(AvatarState.TALKING, c.state.value)
        c.cancel(); advanceUntilIdle()
        assertEquals(1, voice.stopped)
        assertEquals(AvatarState.IDLE, c.state.value)
    }

    @Test fun ask_skipsFirstListen() = runTest {
        val c = conversation(ScriptedEars(Heard.Nothing))
        c.ask("typed question"); advanceUntilIdle()
        assertEquals(listOf(Turn(Role.USER, "typed question")), brain.calls.single().second)
    }
}
