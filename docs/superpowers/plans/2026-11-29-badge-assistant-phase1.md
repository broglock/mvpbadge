# Badge Assistant — Phase 1 (phone-only) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A complete spoken assistant (LiLi / Leeroy) running on the Pixel, with an on-phone fake badge standing in for the real one, ready for the real badge's Bluetooth link to be swapped in.

**Architecture:** Single-module Kotlin Android app. A pure-Kotlin `Conversation` state machine drives four interfaces — `BadgeLink`, `Ears`, `Brain`, `Voice` — plus `WakeWords`. Phase 1 implements `BadgeLink` with `FakeBadgeLink` (a Compose screen on the phone). A foreground service hosts everything; a debug-only broadcast receiver lets the PC drive the app over adb.

**Tech Stack:** Kotlin, Coroutines/Flow, Jetpack Compose, Android `SpeechRecognizer`, Android `TextToSpeech`, Vosk (`com.alphacephei:vosk-android`) for wake words, Anthropic Java SDK (`com.anthropic:anthropic-java:3.3.0`) for Claude, Android Keystore, JUnit4 + kotlinx-coroutines-test + Turbine.

**Spec:** `E:\google\badge-assistant\docs\design.md`

**Out of scope for this plan:** badge-day protocol capture, the real `BleBadgeLink`, clip upload/switching, badge-as-speaker, badge mic. Those get their own plan after the capture (design Phasing 2–4), because the command bytes don't exist yet.

## Global Constraints

- Project root: `E:\google\badge-assistant`. Application id / package: `dev.badgeassistant`.
- minSdk 31; compileSdk and targetSdk 36 (install `platforms;android-36`).
- JDK 17+ for builds; Gradle wrapper committed; no Android Studio required.
- English only; network connection assumed.
- Personas: **LiLi** (female voice, default) and **Leeroy** (male voice). Saying a persona's name summons that persona.
- Talk-only: no Claude tools, no phone actions. Keep `Brain` shaped so tools can be added later (history in, text stream out).
- The voice never waits for the avatar.
- One trigger opens a back-and-forth; after each reply, listen for a follow-up until silence timeout, then idle.
- Microphone: phone mic only in this phase.
- Claude model: `claude-opus-5-5`, effort `LOW`, streaming, `maxTokens(2048)`; server-side refusal fallback on (`server-side-fallback-2026-07-01`, `fallbacks: "default"`). Model id lives in one constant.
- API key: entered in the app's settings screen, encrypted with an Android Keystore key, never logged, never committed.
- Logcat tag for everything: `BadgeAssistant`. Debug hooks exist only in the `debug` source set.
- No Bagibagi code, art, name or branding in this project.

## Review Focus

1. **Network drops or Claude errors mid-reply** → speak a short apology in the persona's voice, return to idle, service keeps running. Test: Task 5 `brainFailureMidStream_speaksApologyAndReturnsIdle`; Task 3 `serverError_mapsToBrainErrorKind`.
2. **API key missing or rejected (401)** → say "I need an API key — open the app settings", no crash, no retry loop. Test: Task 5 `missingApiKey_speaksSetupHintWithoutCallingBrain`; Task 3 `unauthorized_mapsToAuth`.
3. **Wake word or tap while a conversation is already running** → ignored (no overlapping turns, no restart); a *different* persona's name mid-conversation is also ignored until idle. Test: Task 5 `triggerWhileBusy_isIgnored`.
4. **Recognizer hears nothing / no match / errors** → silently back to idle on the first turn; on a follow-up, idle after timeout. Test: Task 5 `nothingHeard_returnsIdleWithoutCallingBrain`.
5. **Microphone permission denied or revoked** → service does not start listening; notification says why; app doesn't crash. Test: Task 8 manual verification step (`pm revoke`).

---

### Task 1: Toolchain, project skeleton, git

**Files:**
- Create: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/libs.versions.toml`, `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`, `app/src/main/java/dev/badgeassistant/MainActivity.kt`, `.gitignore`, `gradlew`, `gradlew.bat`, `gradle/wrapper/*`
- Create: `local.properties` (gitignored; `sdk.dir`)

**Interfaces:**
- Produces: buildable `:app` module; commands `.\gradlew.bat assembleDebug`, `installDebug`, `testDebugUnitTest`.

- [ ] **Step 1: Install JDK 17** — `winget install EclipseAdoptium.Temurin.17.JDK`; set `JAVA_HOME` to it for the session. Verify: `java -version` prints `17`.
- [ ] **Step 2: Install Android command-line tools** to `E:\google\android-sdk` (download `commandlinetools-win-*_latest.zip` from `dl.google.com/android/repository/`, unzip to `E:\google\android-sdk\cmdline-tools\latest`). Run `sdkmanager --licenses` (accept) and `sdkmanager "platform-tools" "platforms;android-36" "build-tools;36.0.0"`. Verify: `sdkmanager --list_installed` shows all three.
- [ ] **Step 3: Install Gradle once to generate the wrapper** — `winget install Gradle.Gradle`, then in the project root `gradle wrapper`. Use the newest stable AGP and Kotlin pair that work together; record the versions in `libs.versions.toml`.
- [ ] **Step 4: Write the skeleton** — Compose-enabled `:app`, `MainActivity` showing the text "Badge Assistant", `.gitignore` covering `build/`, `.gradle/`, `local.properties`, `*.keystore`, `*.jks`.
- [ ] **Step 5: Build and install** — Run: `.\gradlew.bat installDebug` with the Pixel on USB, then `adb shell am start -n dev.badgeassistant/.MainActivity`. Expected: `BUILD SUCCESSFUL`, app opens on the phone showing "Badge Assistant".
- [ ] **Step 6: Commit** — `git init`, `git add -A`, `git commit -m "chore: android project skeleton"`.

---

### Task 2: Core types, fake badge, sentence accumulator

**Files:**
- Create: `app/src/main/java/dev/badgeassistant/core/Types.kt`, `core/BadgeLink.kt`, `core/FakeBadgeLink.kt`, `core/SentenceAccumulator.kt`
- Test: `app/src/test/java/dev/badgeassistant/core/FakeBadgeLinkTest.kt`, `core/SentenceAccumulatorTest.kt`

**Interfaces:**
- Produces:
  - `enum class AvatarState { IDLE, LISTENING, THINKING, TALKING }`
  - `enum class VoiceGender { FEMALE, MALE }`
  - `enum class Persona(val displayName: String, val wakeWord: String, val gender: VoiceGender) { LILI("LiLi", "lili", FEMALE), LEEROY("Leeroy", "leeroy", MALE); companion object { val DEFAULT = LILI } }`
  - `enum class Role { USER, ASSISTANT }`; `data class Turn(val role: Role, val text: String)`
  - `sealed interface BadgeEvent { data object Tap : BadgeEvent; data class Button(val index: Int) : BadgeEvent }`
  - `interface BadgeLink { val connected: StateFlow<Boolean>; val events: Flow<BadgeEvent>; suspend fun show(persona: Persona, state: AvatarState) }`
  - `class FakeBadgeLink : BadgeLink` — `val shown: StateFlow<Pair<Persona, AvatarState>>` (starts `DEFAULT to IDLE`), `connected` always `true`, `fun simulateTap()` emits `BadgeEvent.Tap`.
  - `class SentenceAccumulator { fun push(delta: String): List<String>; fun flush(): String? }`

- [ ] **Step 1: Write failing tests**

```kotlin
// SentenceAccumulatorTest
@Test fun splitsCompleteSentencesAndKeepsRemainder() {
  val a = SentenceAccumulator()
  assertEquals(emptyList<String>(), a.push("Hello there"))
  assertEquals(listOf("Hello there."), a.push(". How are"))
  assertEquals(listOf("How are you?"), a.push(" you? I"))
  assertEquals("I", a.flush())
  assertNull(a.flush())
}
@Test fun doesNotSplitOnDecimalsOrCommonAbbreviations() {
  val a = SentenceAccumulator()
  assertEquals(emptyList<String>(), a.push("It costs 3.50 dollars, Mr. Smith"))
  assertEquals(listOf("It costs 3.50 dollars, Mr. Smith said."), a.push(" said. "))
}
@Test fun blankSentencesAreDropped() {
  assertEquals(emptyList<String>(), SentenceAccumulator().push("  .  "))
}
// FakeBadgeLinkTest
@Test fun showUpdatesShown() = runTest {
  val b = FakeBadgeLink(); b.show(Persona.LEEROY, AvatarState.TALKING)
  assertEquals(Persona.LEEROY to AvatarState.TALKING, b.shown.value)
}
@Test fun simulateTapEmitsTap() = runTest {
  val b = FakeBadgeLink()
  b.events.test { b.simulateTap(); assertEquals(BadgeEvent.Tap, awaitItem()) }
}
```

- [ ] **Step 2: Run to verify failure** — `.\gradlew.bat testDebugUnitTest --tests "dev.badgeassistant.core.*"`. Expected: compilation failure (types missing).
- [ ] **Step 3: Implement** the types above. Sentence end = `.`, `!`, `?` followed by whitespace (a terminator at the very end of the buffer waits for the next push or `flush()`); don't split when the `.` sits between digits or follows `Mr|Mrs|Ms|Dr|St|vs|e.g|i.e`. Trim output. `FakeBadgeLink.events` is a `MutableSharedFlow(extraBufferCapacity = 8)`.
- [ ] **Step 4: Run tests** — same command. Expected: all PASS.
- [ ] **Step 5: Commit** — `git commit -am "feat: core types, fake badge, sentence accumulator"` (add new files first).

---

### Task 3: Brain (Claude, streaming)

**Files:**
- Create: `app/src/main/java/dev/badgeassistant/brain/Brain.kt`, `brain/ClaudeBrain.kt`, `brain/PersonaPrompts.kt`
- Test: `app/src/test/java/dev/badgeassistant/brain/ClaudeBrainTest.kt`

**Interfaces:**
- Consumes: `Persona`, `Turn`, `Role` (Task 2).
- Produces:
  - `interface Brain { fun reply(persona: Persona, history: List<Turn>): Flow<String> }` — emits text deltas; completes at end of message; fails with `BrainError`.
  - `class BrainError(val kind: Kind, message: String) : Exception(message) { enum class Kind { AUTH, RATE_LIMIT, NETWORK, REFUSED, OTHER } }`
  - `class ClaudeBrain(apiKey: () -> String?, baseUrl: String = "https://api.anthropic.com") : Brain` — throws `BrainError(AUTH, "no key")` without any network call when `apiKey()` is null/blank.
  - `object PersonaPrompts { fun system(persona: Persona): String }`
  - `const val CLAUDE_MODEL = "claude-opus-5-5"`

- [ ] **Step 1: Write failing tests** with OkHttp `MockWebServer` serving canned SSE bodies (pass its URL as `baseUrl`):

```kotlin
@Test fun streamsTextDeltasInOrder()          // SSE: message_start, content_block_start(text), two content_block_delta text_delta "Hi"," there.", message_stop → collected == listOf("Hi", " there.")
@Test fun ignoresThinkingBlocks()             // a thinking block before the text block → only text deltas emitted
@Test fun sendsModelEffortSystemAndHistory()  // recorded request JSON: model == "claude-opus-5-5", output_config.effort == "low", max_tokens == 2048, system contains "LiLi", messages roles alternate user/assistant matching history, fallbacks == "default", header anthropic-beta contains "server-side-fallback-2026-07-01"
@Test fun unauthorized_mapsToAuth()           // 401 → BrainError.Kind.AUTH
@Test fun rateLimited_mapsToRateLimit()       // 429 → RATE_LIMIT
@Test fun serverError_mapsToBrainErrorKind()  // 500 (after SDK retries) → OTHER
@Test fun refusalStopReason_mapsToRefused()   // message_delta stop_reason "refusal" → BrainError.Kind.REFUSED after any text already emitted
@Test fun missingKey_failsWithoutNetwork()    // apiKey = { null } → AUTH and server.requestCount == 0
```

- [ ] **Step 2: Run to verify failure** — `.\gradlew.bat testDebugUnitTest --tests "dev.badgeassistant.brain.*"`. Expected: compilation failure.
- [ ] **Step 3: Implement `ClaudeBrain`** with the Anthropic Java SDK: `AnthropicOkHttpClient.builder().apiKey(key).baseUrl(baseUrl).build()`, `client.beta().messages().createStreaming(...)` with `.model(CLAUDE_MODEL)`, `.maxTokens(2048L)`, `.system(PersonaPrompts.system(persona))`, history as user/assistant messages, effort LOW via `outputConfig`, `.addBeta("server-side-fallback-2026-07-01")` and `.putAdditionalBodyProperty("fallbacks", JsonValue.from("default"))`. Emit only `content_block_delta` text deltas. Wrap in `flow { }.flowOn(Dispatchers.IO)`. Map `UnauthorizedException`→AUTH, `RateLimitException`→RATE_LIMIT, `AnthropicIoException`→NETWORK, other `AnthropicServiceException`→OTHER. Build the client once per distinct key. If the SDK fails to build or run on Android (it targets JVM), stop and report — do not hand-roll HTTP without the owner's say-so.
- [ ] **Step 4: Write `PersonaPrompts`** — each persona: name, "you are speaking out loud through a small wearable badge", replies of 1–3 short sentences, no markdown/lists/emoji, plain spoken English. LiLi warm and quick; Leeroy upbeat and a bit cheeky. Owner will refine personalities later.
- [ ] **Step 5: Run tests** — Expected: all PASS.
- [ ] **Step 6: Commit** — `git commit -m "feat: streaming Claude brain with persona prompts"`.

---

### Task 4: API key storage and settings screen

**Files:**
- Create: `app/src/main/java/dev/badgeassistant/settings/ApiKeyStore.kt`, `settings/KeystoreApiKeyStore.kt`, `settings/SettingsScreen.kt`
- Modify: `MainActivity.kt` (navigate to settings)
- Test: `app/src/androidTest/java/dev/badgeassistant/settings/KeystoreApiKeyStoreTest.kt`

**Interfaces:**
- Produces: `interface ApiKeyStore { fun get(): String?; fun set(key: String); fun clear() }`; `class KeystoreApiKeyStore(context: Context) : ApiKeyStore` — AES/GCM key alias `badge_api_key` in `AndroidKeyStore`; ciphertext + IV in `SharedPreferences("secure")`.

- [ ] **Step 1: Write failing instrumented test** — `roundTrip` (set "sk-test-123" → get == "sk-test-123"), `clearRemoves` (clear → get == null), `storedValueIsNotPlaintext` (raw prefs string does not contain "sk-test-123").
- [ ] **Step 2: Run to verify failure** — `.\gradlew.bat connectedDebugAndroidTest` (phone on USB). Expected: FAIL / does not compile.
- [ ] **Step 3: Implement** store + a settings screen: password-style field with paste, Save, Clear, and a status line "Key saved" / "No key". Never log the key.
- [ ] **Step 4: Run test** — Expected: PASS.
- [ ] **Step 5: Commit** — `git commit -m "feat: encrypted API key store and settings screen"`.

---

### Task 5: Conversation state machine

**Files:**
- Create: `app/src/main/java/dev/badgeassistant/core/Ears.kt`, `core/Voice.kt`, `core/Conversation.kt`, `core/ErrorLines.kt`
- Test: `app/src/test/java/dev/badgeassistant/core/ConversationTest.kt` (with in-test fakes `ScriptedEars`, `ScriptedBrain`, `RecordingVoice`)

**Interfaces:**
- Consumes: Task 2 types, `Brain`/`BrainError` (Task 3), `ApiKeyStore` (Task 4).
- Produces:
  - `sealed interface Heard { data class Text(val text: String) : Heard; data object Nothing : Heard; data class Failed(val reason: String) : Heard }`
  - `interface Ears { suspend fun listen(timeoutMs: Long): Heard }`
  - `interface Voice { suspend fun speak(persona: Persona, sentence: String); fun stop() }`
  - `class Conversation(badge: BadgeLink, ears: Ears, brain: Brain, voice: Voice, keys: ApiKeyStore, scope: CoroutineScope, firstListenTimeoutMs: Long = 8_000, followUpTimeoutMs: Long = 6_000)`
    - `val state: StateFlow<AvatarState>`; `val persona: StateFlow<Persona>` (starts `Persona.DEFAULT`)
    - `fun trigger(persona: Persona? = null)` — starts a session if idle (switching persona if given); ignored otherwise.
    - `fun ask(text: String, persona: Persona? = null)` — like `trigger` but skips the first listen (debug/testing).
    - `fun cancel()` — stops speech and returns to idle.
    - Session history is in memory and cleared when the session returns to idle.
  - `object ErrorLines { fun forKind(kind: BrainError.Kind): String; const val NO_KEY = "I need an API key. Open the app settings to add one." }`

Flow per design: LISTENING → (Text) THINKING → TALKING (speak each sentence from `SentenceAccumulator` as deltas arrive; flush at end) → LISTENING (follow-up) … → IDLE on `Nothing`/`Failed`. `badge.show(persona, state)` is called on every state change but **never awaited before speaking** (launch it).

- [ ] **Step 1: Write failing tests** (virtual time via `runTest`; `ScriptedEars` returns queued `Heard`s; `ScriptedBrain` returns queued delta lists or throws):

```kotlin
@Test fun fullTurn_walksStatesAndSpeaksSentences()       // ears: Text("hi"), Nothing; brain: ["Hello", " there. How", " are you?"] → voice spoke ["Hello there.", "How are you?"]; badge states seen in order LISTENING, THINKING, TALKING, LISTENING, IDLE
@Test fun followUp_keepsHistoryWithinSession()            // two user turns → brain's 2nd call history == [USER hi, ASSISTANT <reply1>, USER again]
@Test fun historyClearedAfterIdle()                       // new session after idle → brain history has only the new user turn
@Test fun triggerWithPersona_switchesPersona()            // trigger(LEEROY) → voice.speak called with LEEROY, badge shown LEEROY
@Test fun triggerWhileBusy_isIgnored()                    // trigger during THINKING (brain suspended) and trigger(LEEROY) during TALKING → brain called once, persona stays LILI
@Test fun nothingHeard_returnsIdleWithoutCallingBrain()   // ears: Nothing → state IDLE, brain never called, nothing spoken
@Test fun brainFailureMidStream_speaksApologyAndReturnsIdle() // brain emits "Sure." then throws NETWORK → spoke ["Sure.", ErrorLines.forKind(NETWORK)], state IDLE
@Test fun missingApiKey_speaksSetupHintWithoutCallingBrain()   // keys.get() == null → spoke [ErrorLines.NO_KEY], brain never called, IDLE
@Test fun cancel_stopsVoiceAndReturnsIdle()
```

- [ ] **Step 2: Run to verify failure** — `.\gradlew.bat testDebugUnitTest --tests "dev.badgeassistant.core.ConversationTest"`. Expected: compilation failure.
- [ ] **Step 3: Implement `Conversation`** as one coroutine per session held in a `Job?`; busy = job active. `ErrorLines`: NETWORK "Sorry, I lost the connection.", RATE_LIMIT "I'm being asked too much right now. Try again in a minute.", AUTH "My API key didn't work. Check it in the app settings.", REFUSED "I can't help with that one.", OTHER "Sorry, something went wrong."
- [ ] **Step 4: Run tests** — Expected: all PASS.
- [ ] **Step 5: Commit** — `git commit -m "feat: conversation state machine"`.

---

### Task 6: Android Ears and Voice

**Files:**
- Create: `app/src/main/java/dev/badgeassistant/android/AndroidEars.kt`, `android/AndroidVoice.kt`, `android/VoicePicker.kt`
- Test: `app/src/test/java/dev/badgeassistant/android/VoicePickerTest.kt`

**Interfaces:**
- Consumes: `Ears`, `Heard`, `Voice`, `Persona`, `VoiceGender` (Tasks 2, 5).
- Produces:
  - `class AndroidEars(context: Context) : Ears` — `SpeechRecognizer.createOnDeviceSpeechRecognizer` when `isOnDeviceRecognitionAvailable`, else `createSpeechRecognizer`; `en-US`; runs on main thread; maps `ERROR_NO_MATCH`/`ERROR_SPEECH_TIMEOUT` → `Heard.Nothing`, other errors → `Heard.Failed(name)`; enforces `timeoutMs` itself.
  - `class AndroidVoice(context: Context, picker: VoicePicker) : Voice` — `TextToSpeech`; `speak` suspends until `onDone` of that utterance; `stop()` flushes.
  - `object VoicePicker { fun pick(available: List<VoiceInfo>, gender: VoiceGender): String? }`; `data class VoiceInfo(val name: String, val locale: String, val networkRequired: Boolean)`. Preference tables (Google TTS names): FEMALE `["en-us-x-tpf-local", "en-us-x-sfg-local", "en-us-x-iob-local"]`, MALE `["en-us-x-iom-local", "en-us-x-tpd-local", "en-us-x-iol-local"]`; first installed wins; else first `en-US` non-network voice; else null (use engine default).

- [ ] **Step 1: Write failing tests** — `prefersFirstInstalledFromGenderTable`, `fallsBackToAnyLocalEnUs`, `returnsNullWhenNoEnUs`, `skipsNetworkVoicesInFallback`.
- [ ] **Step 2: Run to verify failure** — `--tests "dev.badgeassistant.android.VoicePickerTest"`. Expected: compilation failure.
- [ ] **Step 3: Implement** `VoicePicker`, `AndroidEars`, `AndroidVoice`. Log chosen voice name per persona under `BadgeAssistant`.
- [ ] **Step 4: Run tests** — Expected: PASS.
- [ ] **Step 5: Commit** — `git commit -m "feat: android speech recognition and TTS"`.

(End-to-end check of Ears/Voice happens in Task 8 via adb hooks.)

---

### Task 7: Wake words (Vosk)

**Files:**
- Create: `app/src/main/java/dev/badgeassistant/android/WakeWords.kt`, `android/VoskWakeWords.kt`, `core/WakeMatcher.kt`
- Modify: `app/build.gradle.kts` (Vosk dependency; model asset)
- Test: `app/src/test/java/dev/badgeassistant/core/WakeMatcherTest.kt`

**Interfaces:**
- Consumes: `Persona` (Task 2).
- Produces:
  - `interface WakeWords { val detections: Flow<Persona>; fun start(); fun pause(); fun resume(); fun stop() }`
  - `object WakeMatcher { fun match(hypothesis: String): Persona? }` — matches whole words `lili|lily|lilly|leelee` → LILI, `leeroy|leroy|lee roy` → LEEROY; anything else (incl. `[unk]`) → null.
  - `class VoskWakeWords(context: Context) : WakeWords` — model `vosk-model-small-en-us-0.15` unpacked from assets on first run; recognizer grammar `["lily", "leeroy", "leroy", "[unk]"]`; only final results are matched.

- [ ] **Step 1: Write failing tests** — `matchesLiliSpellings`, `matchesLeeroySpellings`, `ignoresUnkAndOtherWords` (e.g. "really", "[unk]", "" → null), `matchesNameInsideLongerHypothesis` ("hey lily" → LILI).
- [ ] **Step 2: Run to verify failure** — `--tests "dev.badgeassistant.core.WakeMatcherTest"`. Expected: compilation failure.
- [ ] **Step 3: Implement** `WakeMatcher`, then `VoskWakeWords` (Vosk `SpeechService` on the phone mic). `pause()` must release the mic so `AndroidEars` can use it.
- [ ] **Step 4: Run tests** — Expected: PASS.
- [ ] **Step 5: Commit** — `git commit -m "feat: on-device wake words for LiLi and Leeroy"`.

---

### Task 8: Service, fake-badge screen, debug hooks — end to end

**Files:**
- Create: `app/src/main/java/dev/badgeassistant/AssistantService.kt`, `ui/FakeBadgeScreen.kt`, `ui/AvatarFace.kt`
- Create: `app/src/debug/java/dev/badgeassistant/debug/DebugHooksReceiver.kt`, `app/src/debug/AndroidManifest.xml`
- Modify: `MainActivity.kt`, `app/src/main/AndroidManifest.xml`

**Interfaces:**
- Consumes: everything above.
- Produces:
  - `AssistantService` — foreground service, `foregroundServiceType="microphone"`, owns `Conversation`, `FakeBadgeLink`, `VoskWakeWords`, `AndroidEars`, `AndroidVoice`, `ClaudeBrain`, `KeystoreApiKeyStore`. Wake-word detection → `conversation.trigger(persona)`; `BadgeEvent.Tap` → `conversation.trigger()`. Pauses wake words while state ≠ IDLE, resumes on IDLE. Notification shows persona + state, with a "Talk" action (last-resort trigger).
  - `FakeBadgeScreen` — a 1:1 circle sized like a 1.7" badge, drawing `AvatarFace(persona, state)` (simple animated Compose face: idle blink, listening pulse, thinking dots, talking mouth), tap → `FakeBadgeLink.simulateTap()`. LiLi and Leeroy faces differ in color.
  - Debug broadcasts (package `dev.badgeassistant`, exported only in debug): `dev.badgeassistant.ASK --es text "..." [--es persona lili|leeroy]`, `dev.badgeassistant.SAY --es text "..."` (speak only), `dev.badgeassistant.LISTEN [--es persona ...]`, `dev.badgeassistant.TAP`, `dev.badgeassistant.CANCEL`, `dev.badgeassistant.STATE` (logs current persona/state).

- [ ] **Step 1: Implement** service, screen, receiver; `MainActivity` requests `RECORD_AUDIO` and `POST_NOTIFICATIONS`, then starts the service; if `RECORD_AUDIO` is denied, the service is not started and the screen says why.
- [ ] **Step 2: Install and start** — `.\gradlew.bat installDebug`; `adb shell am start -n dev.badgeassistant/.MainActivity`; grant permissions on the phone once; set API key in settings. Expected: fake badge shows LiLi idle; `adb logcat -s BadgeAssistant` shows `service started`, `wake words listening`.
- [ ] **Step 3: Verify speech out** — `adb shell am broadcast -a dev.badgeassistant.SAY -p dev.badgeassistant --es text "Hello, I am LiLi."`. Expected: phone speaks in a female voice; log shows chosen voice name.
- [ ] **Step 4: Verify a full typed turn** — `... -a dev.badgeassistant.ASK --es text "Tell me a fun fact in one sentence."`. Expected: log states THINKING → TALKING → LISTENING → IDLE; spoken reply within ~3 s of THINKING; fake badge face changes with states.
- [ ] **Step 5: Verify persona switch** — `... -a dev.badgeassistant.ASK --es persona leeroy --es text "What's your name?"`. Expected: male voice, Leeroy face, answer names Leeroy. ("Who are you?" now plays the intro, Task 9.)
- [ ] **Step 6: Verify voice and wake word (owner on the phone)** — say "LiLi", then ask a question; follow up once; go quiet. Then say "Leeroy". Expected: each name summons that persona; follow-up works; idle after ~6 s of silence.
- [ ] **Step 7: Verify Review Focus cases** — (a) airplane mode then `ASK` → apology spoken, IDLE; (b) clear the key then `ASK` → `ErrorLines.NO_KEY` spoken; (c) `LISTEN` then immediately `TAP` and `ASK` → log shows `ignored: busy`; (d) `adb shell pm revoke dev.badgeassistant android.permission.RECORD_AUDIO`, relaunch → service not started, screen explains, no crash in logcat.
- [ ] **Step 8: Verify pocket behaviour** — phone screen off for 2 minutes, then say "LiLi". Expected: still responds (foreground service alive).
- [ ] **Step 9: Commit** — `git commit -m "feat: assistant service, fake badge screen, debug hooks"`.

---

---

### Task 9: "Who are you?" intro video

**Files:**
- Create: `app/src/main/java/dev/badgeassistant/core/IntroMatcher.kt`, `core/Intro.kt`, `android/FakeBadgeIntroPlayer.kt`
- Create: `app/src/main/assets/whoami/whoami_intro.mp4` (copy of `assets/whoami/v3/whoami_intro_cyberpunk_anon_whisper.mp4`)
- Modify: `core/Conversation.kt`, `ui/FakeBadgeScreen.kt`, `AssistantService.kt`, `debug/DebugHooksReceiver.kt`, `app/build.gradle.kts` (Media3 `media3-exoplayer` + `media3-ui`)
- Test: `app/src/test/java/dev/badgeassistant/core/IntroMatcherTest.kt`; add cases to `core/ConversationTest.kt`

**Interfaces:**
- Consumes: `Conversation`, `Persona`, `Turn`, `AvatarState` (Tasks 2, 5); `FakeBadgeLink`, `FakeBadgeScreen` (Tasks 2, 8).
- Produces:
  - `object IntroMatcher { fun matches(utterance: String): Boolean }` — lowercases, strips punctuation, drops a leading persona name or filler (`hey`, `so`, `and`, `lili`, `lily`, `leeroy`, `leroy`) and a trailing `exactly|again|then`; true when what remains is one of `who are you`, `who r you`, `whos this`, `who is this`, `what are you`, `introduce yourself`, `tell me about yourself`. Whole-utterance only.
  - `interface IntroPlayer { suspend fun play(persona: Persona) }` — returns when the intro has finished (voice and QR hold).
  - `object Intro { const val TRANSCRIPT = "I'm a Microsoft MVP in cybersecurity! I'm on a never-ending quest to help others protect their realms against the dark shadows of cyber villains. I'm passionate about learning and sharing my knowledge with others! Check out my QR code: simple-security.ca" }`
  - `class FakeBadgeIntroPlayer(context: Context) : IntroPlayer` — plays `assets/whoami/whoami_intro.mp4` with sound in the fake badge circle (ExoPlayer), suspends until `STATE_ENDED`; on error logs and returns.
  - `Conversation` gains a constructor parameter `intro: IntroPlayer`. On `Heard.Text` (and in `ask()`), if `IntroMatcher.matches(text)`: state TALKING, `intro.play(persona)`, append `Turn(USER, text)` and `Turn(ASSISTANT, Intro.TRANSCRIPT)` to history, then follow-up LISTENING as after any reply. Brain and Voice are not called. API key not required.

- [ ] **Step 1: Write failing tests**

```kotlin
// IntroMatcherTest
@Test fun matchesWhoAreYouVariants()   // "who are you", "Who are you?", "hey LiLi, who are you?", "so who are you exactly", "introduce yourself", "what are you" → true
@Test fun rejectsLongerQuestions()     // "who are you voting for", "who are your favourite bands", "tell me a joke", "" → false
// ConversationTest (add a RecordingIntroPlayer fake)
@Test fun whoAreYou_playsIntroWithoutCallingBrain()     // ears: Text("who are you?"), Nothing → intro played once, brain not called, voice not called; states LISTENING, TALKING, LISTENING, IDLE
@Test fun whoAreYou_worksWithoutApiKey()                // keys.get() == null → intro played, NO_KEY not spoken
@Test fun introThenFollowUp_historyIncludesTranscript() // ears: Text("who are you"), Text("what's on your blog"), Nothing → brain history == [USER who are you, ASSISTANT Intro.TRANSCRIPT, USER what's on your blog]
@Test fun triggerDuringIntro_isIgnored()                // trigger(LEEROY) while intro.play suspended → persona stays, intro played once
```

- [ ] **Step 2: Run to verify failure** — `.\gradlew.bat testDebugUnitTest --tests "dev.badgeassistant.core.*"`. Expected: compilation failure.
- [ ] **Step 3: Implement** `IntroMatcher`, `Intro`, the Conversation branch, and `FakeBadgeIntroPlayer`. `FakeBadgeScreen` swaps the `AvatarFace` for the video surface while the intro plays, clipped to the same circle. Add debug broadcast `dev.badgeassistant.INTRO` (plays the intro directly). Log `intro played` / `intro failed: <reason>`.
- [ ] **Step 4: Run tests** — Expected: all PASS.
- [ ] **Step 5: Verify on the phone** — `adb shell am broadcast -a dev.badgeassistant.ASK -p dev.badgeassistant --es text "Who are you?"`. Expected: fake badge plays the video with sound, ends on the QR; log shows `intro played` and no Brain call; scanning the QR on the phone screen with another phone opens simple-security.ca. Then say "LiLi, who are you?" out loud. Expected: same intro, then listening for a follow-up.
- [ ] **Step 6: Commit** — `git add -A`, `git commit -m "feat: who-are-you intro video"`.

## Next plan (after the badge arrives)

Badge-day plan, written from the capture: HCI snoop capture and decode (PC Python + bleak via the USB dongle), `Protocol` with unit tests from captured bytes, `BleBadgeLink` replacing `FakeBadgeLink`, placeholder clip set generation and upload, clip switching timing, badge as Bluetooth speaker, badge tap/button events, and a real-badge `IntroPlayer` (upload the who-are-you talk and QR clips; loop `v3/badge_cyberpunk_talk_5s.mp4` while `v3/whoami_voice_anon_whisper.wav` plays through the badge, switch to `v3/badge_cyberpunk_qr_4s.mp4` when the voice ends).
