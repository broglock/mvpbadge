package dev.badgeassistant

import android.content.Context
import dev.badgeassistant.android.AndroidEars
import dev.badgeassistant.android.AndroidVoice
import dev.badgeassistant.android.FakeBadgeIntroPlayer
import dev.badgeassistant.android.L
import dev.badgeassistant.android.VoskWakeWords
import dev.badgeassistant.badge.AvatarFrames
import dev.badgeassistant.badge.BadgeEars
import dev.badgeassistant.badge.BadgeVideos
import dev.badgeassistant.core.Command
import dev.badgeassistant.core.CommandOutcome
import dev.badgeassistant.badge.RealBadge
import dev.badgeassistant.badge.RealBadgeLink
import dev.badgeassistant.badge.launchParkTimer
import dev.badgeassistant.badge.audio.PcmRecognizer
import dev.badgeassistant.brain.ClaudeBrain
import dev.badgeassistant.core.AvatarState
import dev.badgeassistant.core.BadgeEvent
import dev.badgeassistant.core.Conversation
import dev.badgeassistant.core.FakeBadgeLink
import dev.badgeassistant.core.MirrorBadgeLink
import dev.badgeassistant.core.Persona
import dev.badgeassistant.settings.BadgeModeStore
import dev.badgeassistant.settings.KeystoreApiKeyStore
import dev.badgeassistant.settings.ParkTimeoutStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The app's single set of parts, shared by the service, the screen and the debug hooks. */
class AssistantGraph private constructor(context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    /** The phone screen's stand-in badge; always present, mirrors what the real badge shows. */
    val badge = FakeBadgeLink()
    /** The real badge over Bluetooth (docs/zrun-protocol.md); connects in [start] when allowed. */
    val realBadge = RealBadge(context, scope)
    val frames = AvatarFrames(context.assets)
    /** Content fetched from the public repo, falling back to what is packaged in the APK. */
    val content = dev.badgeassistant.content.ContentStore(context)
    val badgeVideos = BadgeVideos(context, realBadge, scope, content)
    val contentUpdates = dev.badgeassistant.content.ContentUpdater(content, scope)
    val soundBoard = dev.badgeassistant.sounds.SoundBoard(context, realBadge, scope)
    val badgeMode = BadgeModeStore(context)
    /** Minutes on the badge's own video before the avatar returns by itself (Settings). */
    val parkTimeout = ParkTimeoutStore(context)
    /** Look of the phone's main page (Settings). */
    val homeStyle = dev.badgeassistant.ui.home.HomeStyleStore(context)
    /** Passive Bluetooth tracker scan; its radar takes over the badge screen while it runs. */
    val trackerScan = dev.badgeassistant.scan.TrackerScan(context, scope)
    val watchStore = dev.badgeassistant.settings.WatchStore(context)
    /** "Conversations and recordings" switch (meet mode, talk recordings, memory in prompts). */
    val conversations = dev.badgeassistant.settings.ConversationsStore(context)
    /** Background tracker scanning; alerts when a high-risk device appears. */
    val proactiveWatch = dev.badgeassistant.scan.ProactiveWatch(context, trackerScan, scope, watchStore)
    val keys = KeystoreApiKeyStore(context)
    val voice = AndroidVoice(context)
    val badgeAsr = PcmRecognizer(context)
    /** Continuous two-mic listening for meetings and talk recordings. */
    val liveRecorder = dev.badgeassistant.listen.TwoMicRecorder(realBadge, badgeAsr, scope)
    private val ears = BadgeEars(realBadge, fallback = AndroidEars(context), recognizer = badgeAsr, mode = badgeMode.mode)
    /** How easily a name starts a conversation (Settings). */
    val wakeSensitivity = dev.badgeassistant.settings.WakeSensitivityStore(context)
    private val wake = VoskWakeWords(context) { wakeSensitivity.level.value }
    private val brain = ClaudeBrain(apiKey = { keys.get() })
    val intro = FakeBadgeIntroPlayer(context)

    /** People, meetings and recordings, encrypted on the phone. */
    val memoryStore = dev.badgeassistant.memory.EncryptedMemoryStore(context, scope)
    /** Meetings ("meet my friend John") and talk recordings. */
    val liveController = dev.badgeassistant.live.LiveController(
        liveRecorder, memoryStore, brain, voice, ears, scope,
        recordingsDir = java.io.File(context.filesDir, "recordings"),
        vibrate = { pulses -> vibrate(context, pulses) },
        freeBytes = { context.filesDir.usableSpace },
    )
    /** Settings → My card, and the QR code it puts on the badge. */
    val cardStore = dev.badgeassistant.card.CardStore(context)
    val cardController = dev.badgeassistant.card.CardController(cardStore, scope)
    /** The speaker timer: vibrates at amber, red and zero; stops itself 5 minutes after zero. */
    val timerController = dev.badgeassistant.timer.TimerController(scope, { pulses -> vibrate(context, pulses) })
    /** The full-screen picture on the badge, if any: the timer outranks the QR card (design: screen priority). */
    private val badgeScreen: kotlinx.coroutines.flow.StateFlow<dev.badgeassistant.badge.BadgeScreen?> =
        kotlinx.coroutines.flow.combine(timerController.timer, cardController.showing) { t, q -> t?.let { dev.badgeassistant.timer.TimerScreen(it) } ?: q }
            .stateIn(scope, kotlinx.coroutines.flow.SharingStarted.Eagerly, null)

    /** The Wi-Fi radar: nearby networks and the one the phone is on. */
    val wifiScan = dev.badgeassistant.wifi.WifiScan(context, scope)
    /** Either scan shows the radar on the badge. */
    private val radarOn = kotlinx.coroutines.flow.combine(trackerScan.running, wifiScan.running) { t, w -> t || w }
        .stateIn(scope, kotlinx.coroutines.flow.SharingStarted.Eagerly, false)

    /** Conversation starter lines under the idle avatar (Settings). */
    val starters = dev.badgeassistant.starter.StarterStore(context)
    /** The starter line to draw now, or null (off, no lines, or something else on the badge). */
    private val caption = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    private val liveKind = liveController.live
        .map { it?.kind }
        .stateIn(scope, kotlinx.coroutines.flow.SharingStarted.Eagerly, null)

    private val badges = MirrorBadgeLink(
        badge,
        RealBadgeLink(
            realBadge, frames, scope, badgeMode.mode, radarOn,
            radarFrame = { w, h, sweep ->
                if (wifiScan.running.value) dev.badgeassistant.scan.RadarPainter.wifiFrame(w, h, sweep, wifiScan.nets.value, System.currentTimeMillis())
                else dev.badgeassistant.scan.RadarPainter.badgeFrame(w, h, sweep, trackerScan.sightings.value, System.currentTimeMillis())
            },
            live = liveKind,
            screen = badgeScreen,
            caption = caption,
            captionFrame = { jpeg, text -> dev.badgeassistant.starter.CaptionPainter.paint(jpeg, text) },
        ),
    )

    val conversation = Conversation(
        badges, ears, brain, voice, keys, scope, log = L::i, intro = intro,
        memoryContext = { said ->
            if (conversations.enabled.value) dev.badgeassistant.memory.MemoryPrompt.context(memoryStore.memory.value, said, System.currentTimeMillis()) else ""
        },
        onCommand = { p, command -> handle(p, command) },
    )

    /** The last few greetings per close contact, so they aren't repeated (kept in memory only, never saved). */
    private val recentGreetings = java.util.concurrent.ConcurrentHashMap<String, List<String>>()

    /** App commands. Meetings and recordings only while "Conversations and recordings" is on; they suspend for the whole meeting or talk. */
    private suspend fun handle(p: Persona, command: Command): CommandOutcome {
        val done = CommandOutcome.Done()
        val no = CommandOutcome.NotHandled
        val on = conversations.enabled.value
        return when (command) {
            is Command.Meet -> {
                // Someone close (named with the relationship or surname): a tailored greeting, then a normal chat; never recorded.
                when (val route = dev.badgeassistant.memory.MeetRouting.route(command, memoryStore.memory.value.contacts, on)) {
                    is dev.badgeassistant.memory.MeetRoute.Close -> {
                        val close = route.contact
                        L.i("close contact: greeting ${close.first}")
                        val recent = recentGreetings[close.id].orEmpty()
                        CommandOutcome.Continue(dev.badgeassistant.memory.GreetingPrompt.context(close, recent)) { said ->
                            recentGreetings[close.id] = (recent + said).takeLast(3)
                        }
                    }
                    dev.badgeassistant.memory.MeetRoute.None -> no
                    is dev.badgeassistant.memory.MeetRoute.Networking -> { liveController.meet(p, route.name); done }
                }
            }
            Command.StartRecording -> if (!on) no else { liveController.record(); done }
            Command.StopRecording ->
                if (on && liveController.live.value?.kind == dev.badgeassistant.listen.LiveMode.TALK) { liveController.stop(); done } else no
            Command.ShowCard -> CommandOutcome.Done(showCard(dev.badgeassistant.card.CardController.Which.CARD))
            Command.ShowLinkedIn -> CommandOutcome.Done(showCard(dev.badgeassistant.card.CardController.Which.LINKEDIN))
            Command.HideCard -> { cardController.hide(); done }
            Command.ScanWifi -> { startWifiScan(); CommandOutcome.Done("Scanning Wi-Fi.") }
            Command.ShowStarters -> {
                starters.setEnabled(true)
                CommandOutcome.Done(if (starters.lines.value.any { it.isNotBlank() }) "Starters on." else "Starters on. Add some lines in Settings first.")
            }
            Command.HideStarters -> { starters.setEnabled(false); CommandOutcome.Done("Starters off.") }
            // Wired by their own features.

            is Command.StartTimer -> { startTimer(command.minutes); done } // silent: the owner is about to present
        }
    }

    // Remember the persona (switched in Settings or by wake word) across app restarts.
    private val personaPrefs = context.getSharedPreferences("persona", Context.MODE_PRIVATE)

    init {
        // A phone-drawn full screen (QR card, timer) handles the side button itself.
        realBadge.holdOnSidePress = { badgeScreen.value != null }
        personaPrefs.getString("persona", null)
            ?.let { saved -> Persona.entries.firstOrNull { it.name == saved } }
            ?.let { conversation.choosePersona(it) }
        scope.launch { conversation.persona.collect { personaPrefs.edit().putString("persona", it.name).apply() } }
        scope.launchParkTimer(realBadge.parked, parkTimeout.minutes, realBadge::unpark)
    }

    private var running: Job? = null

    /** Debug/test: stop and restart the wake-word listener, which otherwise holds the phone mic. */
    fun pauseWakeWords() = wake.pause()
    fun resumeWakeWords() { if (conversation.state.value == AvatarState.IDLE) wake.resume() }

    /** Starts the speaker timer on the badge (and ends the QR card). */
    fun startTimer(minutes: Int) {
        cardController.hide()
        realBadge.unpark("speaker timer")
        timerController.start(minutes)
    }

    /** Puts the QR card or LinkedIn code on the badge; returns the line to say ("Scan away!" or what's missing). */
    fun showCard(which: dev.badgeassistant.card.CardController.Which): String {
        val line = cardController.show(which)
        if (cardController.showing.value != null) realBadge.unpark("QR card")
        return line
    }

    /** Starts the tracker scan; the badge leaves its own video so it can show the radar. */
    fun startScan() {
        realBadge.unpark("tracker scan")
        trackerScan.start()
    }

    /** Starts the ~30 s Wi-Fi sweep (radar on the badge), then speaks its summary. */
    fun startWifiScan() {
        realBadge.unpark("Wi-Fi scan")
        wifiScan.start { result -> speakAside(dev.badgeassistant.wifi.WifiVoice.summary(result, conversation.persona.value)) }
    }

    /** Stops the scan and has the badge speak a summary of what it found, in the current persona's voice. */
    fun stopScan() {
        val sightings = trackerScan.sightings.value
        trackerScan.stop()
        speakAside(dev.badgeassistant.scan.ScanVoice.summary(sightings, conversation.persona.value))
    }

    /** Speaks one line on the badge outside a conversation (scan summaries). */
    private fun speakAside(line: String) {
        scope.launch {
            // Open the badge's chat screen so its speaker connects, wait for the A2DP link, speak,
            // then let the badge return to the avatar. If no badge, this just speaks on the phone.
            val onBadge = realBadge.ready.value
            if (onBadge) {
                runCatching { realBadge.beginSoundBoard() }
                realBadge.awaitA2dp(4_500)
            }
            runCatching { voice.speak(conversation.persona.value, line) }
            if (onBadge) runCatching { realBadge.endSoundBoard() }
        }
    }

    /** Starts wake words and wiring. Called by the service once the mic permission is granted. */
    fun start() {
        realBadge.start() // idempotent; also picks up Bluetooth permission granted after first start
        proactiveWatch.start()
        if (running?.isActive == true) return
        running = scope.launch {
            launch { wake.detections.collect { trigger(it) } }
            // A tap starts a conversation, or ends the one in progress.
            launch {
                badges.events.filterIsInstance<BadgeEvent.Tap>().collect {
                    // A side press during a meeting or recording ends and saves it (never discards it).
                    if (liveController.live.value != null) {
                        L.i("tap: ending the meeting/recording")
                        liveController.stop()
                        realBadge.unpark("side button ended a meeting") // the press also parked the badge; bring the avatar back
                        return@collect
                    }
                    if (conversation.state.value == AvatarState.IDLE) trigger()
                    else { L.i("tap: ending the conversation"); conversation.cancel() }
                }
            }
            // The side button on the chat screen: end what's running and stay on the badge video.
            launch {
                badges.events.filterIsInstance<BadgeEvent.LeftChat>().collect {
                    when (dev.badgeassistant.core.LeaveChat.action(liveController.live.value != null, conversation.state.value)) {
                        dev.badgeassistant.core.LeaveChat.Action.END_RECORDING -> {
                            L.i("left chat: ending the meeting/recording")
                            liveController.stop()
                            realBadge.unpark("side button ended a meeting") // the saved meeting's avatar, as before
                        }
                        dev.badgeassistant.core.LeaveChat.Action.END_CONVERSATION -> { L.i("left chat: ending the conversation"); conversation.cancel() }
                        dev.badgeassistant.core.LeaveChat.Action.NOTHING -> L.i("left chat: staying on the badge video")
                    }
                }
            }
            // A side press over the avatar during a talk recording ends and saves it.
            launch {
                badges.events.filterIsInstance<BadgeEvent.SidePress>().collect {
                    if (timerController.timer.value != null) {
                        L.i("side press: pausing/resuming the timer")
                        timerController.toggle()
                    } else if (cardController.showing.value != null) {
                        L.i("side press: hiding the QR card")
                        cardController.hide()
                    } else if (liveController.live.value?.kind == dev.badgeassistant.listen.LiveMode.TALK) {
                        L.i("side press: ending the recording")
                        liveController.stop()
                        realBadge.unpark("side button ended a recording")
                    }
                }
            }
            // The badge's own talk control: start a turn; mid-conversation the current listen picks it up.
            launch {
                badges.events.filterIsInstance<BadgeEvent.Talk>().collect {
                    if (conversation.state.value == AvatarState.IDLE) trigger()
                }
            }
            // After the wake-word recognizer has unpacked the shared Vosk model.
            launch { kotlinx.coroutines.delay(5_000); badgeAsr.warmUp() }
            // Meetings or talks whose summary failed earlier (offline, API error) get another try.
            launch { kotlinx.coroutines.delay(15_000); runCatching { liveController.retryPending() } }
            // Wake words listen only when idle, and never while the speaker timer runs (protects the talk).
            launch {
                kotlinx.coroutines.flow.combine(conversation.state, timerController.timer) { s, t -> s == AvatarState.IDLE && t == null }
                    .collect { listen -> if (listen) wake.resume() else wake.pause() }
            }
            launch { wakeSensitivity.level.collect { wake.sensitivityChanged() } }
            // Starter line: only over the idle avatar, never during recordings (RealBadgeLink hides it for
            // conversations, scans and full screens; parked means the badge's own video). Checked each second.
            launch {
                while (true) {
                    caption.value = if (starters.enabled.value && liveController.live.value == null && !realBadge.parked.value)
                        dev.badgeassistant.starter.StarterRotation.current(starters.lines.value, System.currentTimeMillis()) else null
                    kotlinx.coroutines.delay(1_000)
                }
            }
            // A new conversation covers the QR card, which then simply ends (the card's own command runs inside one).
            launch {
                var prev = AvatarState.IDLE
                conversation.state.collect { s ->
                    if (prev == AvatarState.IDLE && s != AvatarState.IDLE) cardController.hide()
                    prev = s
                }
            }
            // Each connect: put the chosen badge video back if the badge menu's trash wiped it.
            launch {
                realBadge.ready.collectLatest { ready ->
                    if (!ready) return@collectLatest
                    kotlinx.coroutines.delay(RESTORE_AFTER_CONNECT_MS)
                    // Not during a conversation or a meeting: the upload pauses the avatar for 20-50 s.
                    conversation.state.first { it == AvatarState.IDLE }
                    liveController.live.first { it == null }
                    if (realBadge.ready.value) runCatching { badgeVideos.restoreIfMissing() }
                }
            }
        }
        wake.start()
        L.i("service started")
    }

    fun stop() {
        running?.cancel()
        conversation.cancel()
        wake.stop()
        realBadge.stop()
    }

    // Every way of starting a turn releases the wake-word mic first, so speech recognition can use it.
    fun trigger(persona: Persona? = null) {
        if (timerController.timer.value != null) {
            L.i("timer running: not starting a conversation")
            return
        }
        if (conversation.state.value == AvatarState.IDLE) wake.pause()
        conversation.trigger(persona)
    }

    fun ask(text: String, persona: Persona? = null) {
        if (conversation.state.value == AvatarState.IDLE) wake.pause()
        conversation.ask(text, persona)
    }

    /** Debug: play the intro directly, outside a conversation. */
    fun playIntro() {
        scope.launch {
            intro.play(conversation.persona.value)
            L.i("intro played")
        }
    }

    fun say(text: String) {
        scope.launch { voice.speak(conversation.persona.value, text) }
    }

    private fun vibrate(context: Context, pulses: Int) {
        val v = context.getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator ?: return
        val effect = if (pulses <= 1) android.os.VibrationEffect.createOneShot(120, android.os.VibrationEffect.DEFAULT_AMPLITUDE)
        else android.os.VibrationEffect.createWaveform(longArrayOf(0, 120, 120, 120), -1)
        runCatching { v.vibrate(effect) }
    }

    companion object {
        /** Let the connect settle (frames, battery) before listing the badge's files. */
        const val RESTORE_AFTER_CONNECT_MS = 10_000L
        @Volatile private var instance: AssistantGraph? = null
        fun get(context: Context): AssistantGraph =
            instance ?: synchronized(this) {
                instance ?: AssistantGraph(context.applicationContext).also { instance = it }
            }
    }
}
