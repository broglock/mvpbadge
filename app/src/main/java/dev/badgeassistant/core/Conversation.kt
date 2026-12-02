package dev.badgeassistant.core

import dev.badgeassistant.brain.Brain
import dev.badgeassistant.brain.BrainError
import dev.badgeassistant.settings.ApiKeyStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * One session = one trigger: listen, think, talk, then keep listening for follow-ups
 * until the owner goes quiet. Only one session runs at a time; triggers while busy are ignored.
 */
class Conversation(
    private val badge: BadgeLink,
    private val ears: Ears,
    private val brain: Brain,
    private val voice: Voice,
    private val keys: ApiKeyStore,
    private val scope: CoroutineScope,
    private val firstListenTimeoutMs: Long = 8_000,
    private val followUpTimeoutMs: Long = 6_000,
    private val log: (String) -> Unit = {},
    private val intro: IntroPlayer? = null,
    /** Memory context for the prompt, given what the owner just said; blank for none. */
    private val memoryContext: (utterance: String) -> String = { "" },
    /** App commands (meetings, recordings, card, timer...); see [CommandOutcome]. */
    private val onCommand: suspend (Persona, Command) -> CommandOutcome = { _, _ -> CommandOutcome.NotHandled },
) {
    private val _state = MutableStateFlow(AvatarState.IDLE)
    val state: StateFlow<AvatarState> = _state.asStateFlow()

    private val _persona = MutableStateFlow(Persona.DEFAULT)
    val persona: StateFlow<Persona> = _persona.asStateFlow()

    private var session: Job? = null

    fun trigger(persona: Persona? = null) = start(persona, firstText = null)

    fun ask(text: String, persona: Persona? = null) = start(persona, firstText = text)

    /** Switches persona while idle (the badge shows the new idle face); ignored mid-conversation. */
    @Synchronized
    fun choosePersona(persona: Persona) {
        if (session?.isActive == true) {
            log("persona change ignored: busy")
            return
        }
        _persona.value = persona
        log("persona ${persona.displayName}")
        scope.launch(start = CoroutineStart.UNDISPATCHED) { badge.show(persona, AvatarState.IDLE) }
    }

    fun cancel() {
        session?.cancel()
        voice.stop()
    }

    @Synchronized
    private fun start(persona: Persona?, firstText: String?) {
        if (session?.isActive == true) {
            log("ignored: busy")
            return
        }
        persona?.let { _persona.value = it }
        session = scope.launch { runSession(firstText) }
    }

    private suspend fun runSession(firstText: String?) {
        var p = _persona.value
        val history = mutableListOf<Turn>()
        var sessionContext = "" // added by commands that continue the conversation (a close contact's greeting notes)
        var replyTo: ((String) -> Unit)? = null // wants the next reply (a close contact's greeting)
        try {
            var pending = firstText
            var timeout = firstListenTimeoutMs
            while (true) {
                var text = pending ?: hear(p, timeout) ?: break
                pending = null
                timeout = followUpTimeoutMs

                // "Leeroy, what do you think?" mid-conversation hands over; the history carries on.
                val switch = PersonaSwitch.leading(text)
                if (switch != null) {
                    val (who, rest) = switch
                    if (who != p) {
                        log("switched to ${who.displayName}")
                        p = who
                        _persona.value = who
                        setState(p, AvatarState.LISTENING)
                    }
                    if (rest.isBlank()) continue // just the name: listen for the question
                    text = rest
                }

                if (EndMatcher.matches(text)) {
                    log("closing reply: $text")
                    speak(p, GOODBYE)
                    break
                }

                if (intro != null && IntroMatcher.matches(text)) {
                    setState(p, AvatarState.TALKING)
                    intro.play(p)
                    log("intro played")
                    history += Turn(Role.USER, text)
                    history += Turn(Role.ASSISTANT, Intro.TRANSCRIPT)
                    continue
                }

                val command = CommandMatcher.match(text)
                when (val outcome = if (command != null) onCommand(p, command) else CommandOutcome.NotHandled) {
                    CommandOutcome.NotHandled -> {}
                    is CommandOutcome.Done -> {
                        log("command handled: $command")
                        outcome.say?.let { speak(p, it) }
                        break
                    }
                    is CommandOutcome.Continue -> {
                        log("command continues the conversation: $command")
                        sessionContext += "\n" + outcome.context
                        replyTo = outcome.onReply
                    }
                }

                if (keys.get().isNullOrBlank()) {
                    speak(p, ErrorLines.NO_KEY)
                    break
                }

                history += Turn(Role.USER, text)
                val reply = respond(p, history.toList(), (memoryContext(text) + sessionContext).trim()) ?: break
                replyTo?.invoke(reply)
                replyTo = null
                history += Turn(Role.ASSISTANT, reply)
            }
        } finally {
            setState(p, AvatarState.IDLE)
        }
    }

    private suspend fun hear(p: Persona, timeoutMs: Long): String? {
        setState(p, AvatarState.LISTENING)
        return when (val heard = ears.listen(timeoutMs)) {
            is Heard.Text -> heard.text.takeIf { it.isNotBlank() }?.also { badge.heard(it) }
            Heard.Nothing -> null
            is Heard.Failed -> {
                log("ears failed: ${heard.reason}")
                null
            }
        }
    }

    /** Streams and speaks the reply; returns the full reply text, or null if the session should end. */
    private suspend fun respond(p: Persona, history: List<Turn>, memory: String): String? {
        setState(p, AvatarState.THINKING)
        val full = StringBuilder()
        val sentences = SentenceAccumulator()
        try {
            brain.reply(p, history, memory).collect { delta ->
                full.append(delta)
                sentences.push(delta).forEach { speak(p, it) }
            }
            sentences.flush()?.let { speak(p, it) }
        } catch (e: BrainError) {
            log("brain failed: ${e.kind}")
            speak(p, ErrorLines.forKind(e.kind))
            return null
        }
        return full.toString().trim()
    }

    private suspend fun speak(p: Persona, sentence: String) {
        setState(p, AvatarState.TALKING)
        badge.saying(sentence)
        voice.speak(p, sentence)
    }

    /** Updates state and tells the badge — without waiting for the badge (the voice never waits). */
    private fun setState(p: Persona, s: AvatarState) {
        if (_state.value == s) return
        _state.value = s
        log("state $s (${p.displayName})")
        scope.launch(start = CoroutineStart.UNDISPATCHED) { badge.show(p, s) }
    }

    companion object {
        /** Spoken when the owner closes the conversation ("thanks", "that's all", "stop"...). */
        const val GOODBYE = "Okay, talk soon."
    }
}
