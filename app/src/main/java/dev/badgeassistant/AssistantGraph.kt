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
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch

/** The app's single set of parts, shared by the service, the screen and the debug hooks. */
class AssistantGraph private constructor(context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    /** The phone screen's stand-in badge; always present, mirrors what the real badge shows. */
    val badge = FakeBadgeLink()
    /** The real badge over Bluetooth (docs/zrun-protocol.md); connects in [start] when allowed. */
    val realBadge = RealBadge(context, scope)
    val frames = AvatarFrames(context.assets)
    val badgeVideos = BadgeVideos(context, realBadge, scope)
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
    private val badges = MirrorBadgeLink(
        badge,
        RealBadgeLink(realBadge, frames, scope, badgeMode.mode, trackerScan.running) { w, h, sweep ->
            dev.badgeassistant.scan.RadarPainter.badgeFrame(w, h, sweep, trackerScan.sightings.value, System.currentTimeMillis())
        },
    )
    val keys = KeystoreApiKeyStore(context)
    val voice = AndroidVoice(context)
    val badgeAsr = PcmRecognizer(context)
    /** Continuous two-mic listening for meetings and talk recordings. */
    val liveRecorder = dev.badgeassistant.listen.TwoMicRecorder(realBadge, badgeAsr, scope)
    private val ears = BadgeEars(realBadge, fallback = AndroidEars(context), recognizer = badgeAsr, mode = badgeMode.mode)
    private val wake = VoskWakeWords(context)
    private val brain = ClaudeBrain(apiKey = { keys.get() })
    val intro = FakeBadgeIntroPlayer(context)
    val conversation = Conversation(badges, ears, brain, voice, keys, scope, log = L::i, intro = intro)

    // Remember the persona (switched in Settings or by wake word) across app restarts.
    private val personaPrefs = context.getSharedPreferences("persona", Context.MODE_PRIVATE)

    init {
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

    /** Starts the tracker scan; the badge leaves its own video so it can show the radar. */
    fun startScan() {
        realBadge.unpark("tracker scan")
        trackerScan.start()
    }

    /** Stops the scan and has the badge speak a summary of what it found, in the current persona's voice. */
    fun stopScan() {
        val sightings = trackerScan.sightings.value
        trackerScan.stop()
        val line = dev.badgeassistant.scan.ScanVoice.summary(sightings, conversation.persona.value)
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
                    if (conversation.state.value == AvatarState.IDLE) trigger()
                    else { L.i("tap: ending the conversation"); conversation.cancel() }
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
            launch {
                conversation.state.collect { s -> if (s == AvatarState.IDLE) wake.resume() else wake.pause() }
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

    companion object {
        @Volatile private var instance: AssistantGraph? = null
        fun get(context: Context): AssistantGraph =
            instance ?: synchronized(this) {
                instance ?: AssistantGraph(context.applicationContext).also { instance = it }
            }
    }
}
