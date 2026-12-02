# Badge Extras Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a QR card, a Wi-Fi radar with checks on the current connection, close contacts with tailored greetings, a conversation starter band, and a speaker timer to the badge app.

**Architecture:** Every new badge picture is drawn on the phone and pushed as a JPEG through the existing `RealBadge.showFrame()` path, chosen by one pure screen-priority function in `RealBadgeLink`. Voice entry points extend `CommandMatcher`; a new `CommandOutcome` lets a handled command speak a line, end the session, or (close contacts) continue it with extra prompt context. Rules (Wi-Fi risk, contact matching, timer state, starter rotation, vCard) are pure Kotlin with unit tests; Android code (scans, painting, UI) is thin and checked on the device.

**Tech Stack:** Kotlin, Jetpack Compose, coroutines/Flow, JUnit4 + kotlinx-coroutines-test, ZXing core (new), Android WifiManager/ConnectivityManager, HttpsURLConnection.

**Spec:** `docs/superpowers/specs/2026-12-02-badge-extras-design.md`

## Global Constraints

- Branch `phase3`; commit after each task; commit messages end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Test command (PowerShell, repo root): `.\gradlew.bat testDebugUnitTest --console=plain`; install: `.\gradlew.bat installDebug`.
- Never run `connectedDebugAndroidTest` without `android.injected.androidTest.leaveApksInstalledAfterRun=true` (already in gradle.properties); never uninstall the app.
- Badge screen 360x360 round; frames are `badge.info.pictureW x pictureH` (368x368 default); outside the circle is black.
- Nothing private is spoken on the badge speaker; contact notes are never spoken verbatim.
- Only new dependency: `com.google.zxing:core` (add to `gradle/libs.versions.toml`).
- Card fields: name, title, company, email, LinkedIn URL. **No phone number.**
- QR: shown 60 s; ~250 px square; error correction M; labels exactly "Scan to connect" (card) and "LinkedIn"; persona line before showing: "Scan away!"; empty field line: "Add your LinkedIn link in Settings first" / "Add your details under My card in Settings first".
- Starter: default off; rotates every 30 s; only over the idle avatar.
- Timer: 1–120 min; thresholds >10 min: amber at 5:00 left, red at 1:00; ≤10 min: amber at 2:00, red at 0:30; "Time's up" at zero then overrun "+m:ss" in red; auto-stop 5 min after zero; side button = pause/resume; wake word and the badge talk control are off while it runs; stop from the phone; phone vibrates at amber, red, zero.
- Close contacts: count only with relationship ("my wife Anna", "Anna my wife") or saved surname; never recorded; work with "Conversations and recordings" off; greeting does not end the conversation.
- Screen priority: conversation/meeting > timer > QR card > scan radar > avatar (+starter) > parked video. Scans keep running underneath; the QR card ends when covered.

## Review Focus

1. LinkedIn URL typed without `https://`, with spaces, or with `?utm…` → normalised to `https://www.linkedin.com/in/<id>`; vCard text escapes commas/semicolons. (Task 3 test `normalisesLinkedInUrls`, `escapesVcardText`)
2. A big venue: 40 access points, same name, same security, same maker → no findings at all. (Task 4 test `bigVenueIsNormal`)
3. Wi-Fi scan throttled or location off → the radar says why, never "all clear". (Task 6 test `throttledScanIsNotAllClear`)
4. Speech-to-text punctuation and order: "Anna, my wife.", "this is my wife, Anna" match; "this is Anna" and "Anna Brady from Contoso" don't. (Task 7 test `relationOrSurnameRequired`)
5. Timer paused and resumed several times, and paused across the zero mark → remaining/overrun stay exact; auto-stop counts only unpaused time after zero. (Task 9 test `pausesAreExact`)

---

### Task 1: Commands and command outcomes

**Files:**
- Modify: `app/src/main/java/dev/badgeassistant/core/CommandMatcher.kt`
- Modify: `app/src/main/java/dev/badgeassistant/core/Conversation.kt`
- Modify: `app/src/main/java/dev/badgeassistant/AssistantGraph.kt` (`handle` returns `CommandOutcome`)
- Test: `app/src/test/java/dev/badgeassistant/core/CommandMatcherTest.kt`, `ConversationTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  sealed interface Command {
      data class Meet(val name: String, val relation: String? = null) : Command   // relation: "wife", "neighbour"...
      data object StartRecording : Command; data object StopRecording : Command
      data object ShowCard : Command; data object ShowLinkedIn : Command; data object HideCard : Command
      data object ScanWifi : Command
      data class StartTimer(val minutes: Int) : Command   // 1..120
      data object ShowStarters : Command; data object HideStarters : Command
  }
  sealed interface CommandOutcome {
      data object NotHandled : CommandOutcome
      data class Done(val say: String? = null) : CommandOutcome      // speak `say`, end the session
      data class Continue(val context: String) : CommandOutcome      // add context for the rest of the session, reply to the same line
  }
  object Relations { val WORDS: Set<String> }  // wife, husband, partner, son, daughter, mum, mom, dad, brother, sister, neighbour, neighbor, friend? (NO: "friend" stays networking)
  ```
  `Conversation(onCommand: suspend (Persona, Command) -> CommandOutcome)`.

- [ ] **Step 1: Write failing tests** in `CommandMatcherTest`:
  - `relationIsExtracted`: `match("meet my wife Anna") == Meet("Anna", "wife")`; `match("this is Anna my wife") == Meet("Anna", "wife")`; `match("say hi to Keith, my neighbour.") == Meet("Keith", "neighbour")`; `match("my wife Anna") == Meet("Anna", "wife")` (clipped "meet"); `match("meet my friend John") == Meet("John", null)`.
  - `newCommands`: "show my card" → ShowCard; "show my LinkedIn"/"show my linked in" → ShowLinkedIn; "hide my card" → HideCard; "scan wi-fi"/"scan the wifi"/"check the Wi-Fi" → ScanWifi; "start a 20 minute timer"/"start a twenty-minute timer"/"timer for 5 minutes" → StartTimer(20)/(20)/(5); "start a 0 minute timer" and "start a 500 minute timer" → null; "show my starters"/"hide my starters" → ShowStarters/HideStarters; "what's on my card" → null.
  In `ConversationTest`: `doneSaysItsLineAndEnds` (Done("Scan away!") → voice spoke "Scan away!", brain not called); `continueAddsContextAndReplies` (Continue("CTX") → brain called once for the same utterance with memory containing "CTX", and a follow-up turn's memory still contains "CTX").
- [ ] **Step 2: Run** `.\gradlew.bat testDebugUnitTest --tests 'dev.badgeassistant.core.*' --console=plain` — Expected: compile errors for the new types.
- [ ] **Step 3: Implement.** Number words one..twenty, thirty, forty, forty-five, sixty, ninety accepted for minutes. Relation may sit before or after the name, with or without "my" and commas. `Conversation`: `Done.say` spoken through the normal `speak()`; `Continue.context` kept in a session variable appended to `memoryContext(text)` for every later reply. `AssistantGraph.handle` maps today's Boolean results to `Done()`/`NotHandled`; new commands return `NotHandled` until their tasks wire them.
- [ ] **Step 4: Run** the full test command — Expected: all pass.
- [ ] **Step 5: Commit** `feat: card, Wi-Fi, timer and starter commands; commands can speak or continue`.

### Task 2: Badge screens and the side button

**Files:**
- Create: `app/src/main/java/dev/badgeassistant/badge/BadgeView.kt`
- Modify: `app/src/main/java/dev/badgeassistant/badge/RealBadgeLink.kt`, `badge/RealBadge.kt`, `AssistantGraph.kt`
- Test: `app/src/test/java/dev/badgeassistant/badge/BadgeViewTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  /** A full-screen picture the phone draws on the badge instead of the idle avatar. */
  interface BadgeScreen { val refreshMs: Long; fun frame(w: Int, h: Int, nowMs: Long): ByteArray }
  enum class View { CHAT, MEETING, SCREEN, RADAR, AVATAR }
  object BadgeView { fun choose(state: AvatarState, live: LiveMode?, avatarMode: Boolean, screen: Boolean, radar: Boolean): View }
  ```
  `RealBadgeLink(..., screen: StateFlow<BadgeScreen?> = MutableStateFlow(null), caption: StateFlow<String?> = MutableStateFlow(null), captionFrame: (jpeg: ByteArray, text: String) -> ByteArray = { j, _ -> j })`
  `RealBadge.holdOnSidePress: () -> Boolean` (var, default `{ false }`): when true a side press emits `BadgeEvent.SidePress` without parking.
- [ ] **Step 1: Failing tests** `BadgeViewTest`: `conversationBeatsScreen` (state TALKING + screen → CHAT); `meetingFirst` (live MEETING → MEETING); `screenBeatsRadar` (IDLE + screen + radar → SCREEN); `radarBeatsAvatar`; `talkRecordingKeepsScreens` (live TALK + screen → SCREEN).
- [ ] **Step 2: Run** `--tests 'dev.badgeassistant.badge.BadgeViewTest'` — Expected: unresolved `BadgeView`.
- [ ] **Step 3: Implement** `choose`, then route `RealBadgeLink`'s loop through it: SCREEN pushes `screen.frame(w,h,now)` every `refreshMs` (closing the chat screen first, as the radar does); AVATAR with a non-null `caption` pushes `captionFrame(frame, caption)` and re-pushes when the caption changes (Task 8 supplies it). In `RealBadge`'s camera-close branch, `if (holdOnSidePress()) emit SidePress, no park`. Graph sets `holdOnSidePress = { screenFlow.value != null }`.
- [ ] **Step 4: Run** full tests — Expected: pass. Install; device check: tracker radar and avatar behave as before.
- [ ] **Step 5: Commit** `feat: full-screen badge pictures with a priority order; side press can skip parking`.

### Task 3: QR card

**Files:**
- Create: `app/src/main/java/dev/badgeassistant/card/CardStore.kt`, `card/CardContent.kt`, `card/QrMatrix.kt`, `card/QrScreen.kt`
- Modify: `gradle/libs.versions.toml`, `app/build.gradle.kts`, `settings/SettingsScreen.kt`, `ui/home/HomeCommon.kt` + the five home styles, `AssistantGraph.kt`, `MainActivity.kt`
- Test: `app/src/test/java/dev/badgeassistant/card/CardContentTest.kt`, `QrMatrixTest.kt`

**Interfaces:**
- Consumes: `BadgeScreen`, `Command.ShowCard/ShowLinkedIn/HideCard`, `CommandOutcome`.
- Produces:
  ```kotlin
  data class Card(val name: String = "", val title: String = "", val company: String = "", val email: String = "", val linkedIn: String = "")
  class CardStore(context: Context) { val card: StateFlow<Card>; fun set(c: Card) }
  object CardContent {
      fun linkedInUrl(raw: String): String?   // normalised https://www.linkedin.com/in/<id>, or null
      fun vcard(c: Card): String?             // vCard 3.0, null when name and email are both empty
  }
  object QrMatrix { fun encode(text: String): com.google.zxing.common.BitMatrix }   // EC level M, margin 2
  class QrScreen(text: String, label: String, val shownAtMs: Long) : BadgeScreen   // refreshMs = 1_000
  class CardController(store: CardStore, scope: CoroutineScope) {
      val showing: StateFlow<QrScreen?>
      fun show(which: Which): String?         // returns the line to speak: "Scan away!" or the missing-field line
      fun hide()
      enum class Which { CARD, LINKEDIN }
  }
  ```
- [ ] **Step 1: Failing tests:**
  - `normalisesLinkedInUrls`: `"linkedin.com/in/jdoe"`, `" https://www.linkedin.com/in/jdoe/?utm_source=x "`, `"www.linkedin.com/in/jdoe"` → `"https://www.linkedin.com/in/jdoe"`; `""` and `"not a url"` → null.
  - `vcardHasNoPhone`: full card → contains `BEGIN:VCARD`, `VERSION:3.0`, `FN:`, `TITLE:`, `ORG:`, `EMAIL:`, `URL:https://www.linkedin.com/in/jdoe`, `END:VCARD`, and no `TEL`.
  - `vcardOnlyFilledFields`: name+email only → no `TITLE`, `ORG`, `URL` lines.
  - `escapesVcardText`: company `"Smith, Jones; Co"` → `ORG:Smith\, Jones\; Co`.
  - `qrRoundTrips`: `QrMatrix.encode(url)` decoded with ZXing's `QRCodeReader` via a `BitMatrix`-backed `LuminanceSource` equals `url`; same for a full vCard.
- [ ] **Step 2: Run** `--tests 'dev.badgeassistant.card.*'` — Expected: unresolved references.
- [ ] **Step 3: Implement.** `QrScreen.frame` (Android `Bitmap`/`Canvas`, JPEG quality 90): black frame, white square ~250 px centred slightly high, modules scaled to whole pixels, label under it. `CardController.show` sets `showing` and auto-hides after 60 s; graph exposes `showing` as the `screen` flow (QR below the timer from Task 9), routes `SidePress` while `showing != null` to `hide()`, and maps ShowCard/ShowLinkedIn → `Done(controller.show(...))`, HideCard → `Done()`. Settings "My card": five text fields + both codes previewed (Compose `Image` from the same bitmap). Home: Show card / Show LinkedIn entries in all five styles via `HomeActions.onShowCard/onShowLinkedIn`.
- [ ] **Step 4: Run** full tests — pass. Install; device check: both codes scan from a second phone at arm's length (LinkedIn) and close (card); side press returns to the avatar (not the video); 60 s timeout.
- [ ] **Step 5: Commit** `feat: QR card and LinkedIn code on the badge`.

### Task 4: Wi-Fi risk rules (nearby networks)

**Files:**
- Create: `app/src/main/java/dev/badgeassistant/wifi/WifiModels.kt`, `wifi/WifiRisk.kt`
- Test: `app/src/test/java/dev/badgeassistant/wifi/WifiRiskTest.kt`

**Interfaces:**
- Consumes: `dev.badgeassistant.scan.Severity` (HIGH, MEDIUM, LOW, INFO).
- Produces:
  ```kotlin
  enum class Security { OPEN, OWE, WEP, WPA1, WPA2, WPA3 }   // ranked weakest→strongest except OWE ≥ WPA2 for "open" purposes
  data class WifiNet(val ssid: String, val bssid: String, val caps: String, val rssi: Int, val freqMhz: Int) {
      val security: Security; val wps: Boolean; val oui: String /* "AA:BB:CC" */; val randomised: Boolean /* locally administered bit */
  }
  data class WifiFinding(val net: WifiNet, val severity: Severity, val reasons: List<String>)
  object WifiRisk {
      fun assess(nets: List<WifiNet>): List<WifiFinding>   // one finding per BSSID; hidden names → INFO
      val BAIT: List<Regex>                               // one place for bait names
  }
  ```
- [ ] **Step 1: Failing tests** (spec rules verbatim):
  - `parsesSecurity`: `"[WPA2-PSK-CCMP][RSN-PSK-CCMP][ESS]"` → WPA2; `"[RSN-SAE-CCMP][ESS]"` → WPA3; `"[ESS]"` → OPEN; `"[RSN-OWE-CCMP][ESS]"` → OWE; `"[WEP][ESS]"` → WEP; `"[WPA-PSK-TKIP][ESS]"` → WPA1; `"[WPA2-PSK-CCMP][WPS][ESS]"` → wps true.
  - `weakerTwinIsHigh`: "Conf" WPA2 ×3 + "Conf" OPEN ×1 → the open one HIGH with reason mentioning a copycat.
  - `pineappleIsHigh`: one OUI (randomised or not) with ≥5 different names including a bait name → all HIGH.
  - `openIsMedium` (not OWE), `oweIsNotFlagged`, `wepAndTkipAreMedium`, `otherMakerTwinIsMedium` (4× OUI A + 1× OUI B, same name, same security → B MEDIUM), `baitNameIsMedium` ("Free Conference WiFi", "Free_Airport_WiFi"), `wpsIsLow`.
  - `bigVenueIsNormal`: 40 nets, same name, WPA2, same OUI → `assess` returns no MEDIUM/HIGH/LOW findings.
- [ ] **Step 2: Run** `--tests 'dev.badgeassistant.wifi.*'` — Expected: unresolved.
- [ ] **Step 3: Implement** `WifiRisk.assess`; the highest severity per BSSID wins, all reasons kept.
- [ ] **Step 4: Run** full tests — pass.
- [ ] **Step 5: Commit** `feat: Wi-Fi risk rules for nearby networks`.

### Task 5: Your-connection checks

**Files:**
- Create: `app/src/main/java/dev/badgeassistant/wifi/ConnectionCheck.kt`, `wifi/InterceptionCheck.kt`
- Test: `app/src/test/java/dev/badgeassistant/wifi/ConnectionCheckTest.kt`, `InterceptionCheckTest.kt`

**Interfaces:**
- Consumes: `WifiNet`, `WifiRisk`, `Severity`.
- Produces:
  ```kotlin
  data class ConnSample(val ssid: String, val bssid: String, val security: Security, val atMs: Long)
  sealed interface Interception { data object Clean; data object Intercepted; data object CaptivePortal; data class Unknown(val why: String) }
  data class ConnectionReport(val ssid: String, val severity: Severity, val reasons: List<String>)
  object ConnectionCheck {
      fun assess(samples: List<ConnSample>, nearby: List<WifiFinding>, interception: Interception): ConnectionReport?  // null when not on Wi-Fi
  }
  object InterceptionCheck {
      fun verdict(chainSpkiSha256: List<String>, pins: Set<String>, validated: Boolean): Interception
      suspend fun run(context: Context): Interception   // one HTTPS GET to the pinned host, 8 s timeout, no body read
      val HOST: String; val PINS: Set<String>         // builder picks a stable site; pin its issuing CA key(s)
  }
  ```
- [ ] **Step 1: Failing tests:**
  - `ConnectionCheckTest`: `openConnectionIsMedium`; `onHighTwinIsHigh` (connected BSSID is a HIGH finding → HIGH); `interceptedIsHigh`; `roamingSameMakerIsNormal` (BSSID changes, same OUI, same security → no reason added); `makerChangeIsMedium`; `weakerSecurityMidSweepIsMedium`; `captivePortalIsReportedNotAttack` (reason text says "sign-in page", severity INFO).
  - `InterceptionCheckTest`: `verdict(listOf(pin), setOf(pin), true) == Clean`; unknown chain + validated → Intercepted; anything + `validated=false` → CaptivePortal.
- [ ] **Step 2: Run** — Expected: unresolved.
- [ ] **Step 3: Implement.** `run`: `ConnectivityManager` active network must be Wi-Fi; `validated = NET_CAPABILITY_VALIDATED`; `HttpsURLConnection` with a wrapping `X509TrustManager` that records the server chain's SPKI SHA-256 (base64) before delegating; network errors → `Unknown`.
- [ ] **Step 4: Run** full tests — pass.
- [ ] **Step 5: Commit** `feat: checks on the Wi-Fi network the phone is on`.

### Task 6: Wi-Fi radar end to end

**Files:**
- Create: `app/src/main/java/dev/badgeassistant/wifi/WifiScan.kt`, `wifi/WifiVoice.kt`, `ui/scan/WifiScanScreen.kt`
- Modify: `AndroidManifest.xml` (ACCESS_WIFI_STATE, CHANGE_WIFI_STATE), `scan/RadarPainter.kt` (generic dots), `AssistantGraph.kt`, `MainActivity.kt`, home styles, `README.md`
- Test: `app/src/test/java/dev/badgeassistant/wifi/WifiVoiceTest.kt`

**Interfaces:**
- Consumes: Tasks 4–5, `Command.ScanWifi`, radar plumbing (`radarOn`/`radarFrame` in `RealBadgeLink`).
- Produces:
  ```kotlin
  sealed interface WifiScanResult { data class Done(val nearby: List<WifiFinding>, val connection: ConnectionReport?); data class Failed(val why: Why) }
  enum class Why { LOCATION_OFF, WIFI_OFF, THROTTLED_NO_RESULTS }
  class WifiScan(context: Context, scope: CoroutineScope) { val running: StateFlow<Boolean>; val result: StateFlow<WifiScanResult?>; fun start() }
  object WifiVoice { fun summary(r: WifiScanResult, persona: Persona): String }
  ```
- [ ] **Step 1: Failing tests** `WifiVoiceTest`: `highLeadsWithWow` (any HIGH → starts "Wow"), `mediumIsOhMy` (MEDIUM, no HIGH → starts "Oh my"), `allLowIsPrettyBoring` (LiLi), `connectionHighIsSaidFirst` (connection HIGH → mentions "your connection" before nearby counts), `throttledScanIsNotAllClear` (Failed(THROTTLED_NO_RESULTS) → never contains "all clear"/"nothing", explains to try again in a minute), `locationOffExplains`.
- [ ] **Step 2: Run** — Expected: unresolved.
- [ ] **Step 3: Implement.** `WifiScan.start`: ~30 s sweep; `startScan()` at 0 s, 12 s, 24 s (false return → keep last results); collect `scanResults` and connection samples every 2 s; run `InterceptionCheck.run` once; then `Done`. Radar: badge shows the radar while `running`, dots per BSSID coloured by severity; the summary is spoken when it ends (as the tracker scan does). `WifiScanScreen`: "Your connection" first, then findings by severity, each row copyable (name, address, maker prefix, security, channel, signal, reasons). Wiring: ScanWifi → `Done("Scanning Wi-Fi.")` + start; "Scan Wi-Fi" in all five home styles. README: Wi-Fi radar section.
- [ ] **Step 4: Run** full tests — pass. Install; device check at a place with several networks; then with the phone hotspot of a second phone set to open (expects MEDIUM "open").
- [ ] **Step 5: Commit** `feat: Wi-Fi radar with connection checks and spoken summary`.

### Task 7: Close contacts

**Files:**
- Create: `app/src/main/java/dev/badgeassistant/memory/CloseContacts.kt`, `ui/people/CloseContactsTab.kt`
- Modify: `memory/MemoryModels.kt` (`Memory.contacts`, codec), `memory/MemoryRepo.kt` (+`InMemoryRepo`), `memory/EncryptedMemoryStore.kt`, `ui/people/PeopleScreen.kt`, `AssistantGraph.kt`, `README.md`
- Test: `app/src/test/java/dev/badgeassistant/memory/CloseContactsTest.kt`, `MemoryCodecTest.kt`

**Interfaces:**
- Consumes: `Command.Meet(name, relation)`, `CommandOutcome.Continue`.
- Produces:
  ```kotlin
  data class CloseContact(val id: String, val first: String, val surname: String = "", val relation: String, val notes: String)
  // Memory(people, recordings, contacts: List<CloseContact> = emptyList())
  // MemoryRepo: suspend fun upsertContact(c: CloseContact); suspend fun deleteContact(id: String)
  object ContactMatch { fun find(meet: Command.Meet, contacts: List<CloseContact>): CloseContact? }
  object GreetingPrompt { fun context(c: CloseContact, recent: List<String>): String }
  ```
- [ ] **Step 1: Failing tests:**
  - `relationOrSurnameRequired`: with Anna(relation "my wife", surname "Smith") and Keith("my neighbour"): `Meet("Anna","wife")` → Anna; `Meet("Anna Smith", null)` → Anna; `Meet("Anna", null)` → null; `Meet("Anna Brady", null)` → null; `Meet("Keith","neighbor")` → Keith (US spelling); `Meet("Anna","neighbour")` → null.
  - Together with Task 1's matcher: `CommandMatcher.match("Anna, my wife.")` then `find` → Anna; `"this is my wife, Anna"` → Anna.
  - `greetingPromptRules`: contains the notes, the relation, "one or two short spoken sentences", "affectionate", "never mean", "do not read these notes out", and each recent greeting under "don't repeat".
  - `MemoryCodecTest.oldJsonHasNoContacts`: JSON without `contacts` decodes to an empty list.
- [ ] **Step 2: Run** `--tests 'dev.badgeassistant.memory.*'` — Expected: unresolved.
- [ ] **Step 3: Implement.** Graph `handle`: for `Meet`, `ContactMatch.find` first → `Continue(GreetingPrompt.context(c, recentGreetings[c.id]))`, record the reply into an in-memory `recentGreetings` (last 3, not saved) — no check of the conversations switch; otherwise the existing networking path (switch-gated). The "Close to me" tab: list, add/edit (first, surname, who they are, notes), delete with confirm.
- [ ] **Step 4: Run** full tests — pass. Install; device check: "LiLi, meet my wife Anna" (greeting, then a follow-up question stays on theme), "this is Anna" (networking or plain reply), switch off still greets; nothing appears in People afterwards.
- [ ] **Step 5: Commit** `feat: close contacts get a tailored greeting`.

### Task 8: Conversation starter

**Files:**
- Create: `app/src/main/java/dev/badgeassistant/starter/Starters.kt`, `starter/CaptionPainter.kt`
- Modify: `settings/SettingsScreen.kt`, `AssistantGraph.kt`, `MainActivity.kt`
- Test: `app/src/test/java/dev/badgeassistant/starter/StartersTest.kt`

**Interfaces:**
- Consumes: `RealBadgeLink(caption, captionFrame)` from Task 2; `Command.ShowStarters/HideStarters`.
- Produces:
  ```kotlin
  class StarterStore(context: Context) { val enabled: StateFlow<Boolean>; val lines: StateFlow<List<String>>; fun setEnabled(on: Boolean); fun setLines(l: List<String>) }
  object StarterRotation { fun current(lines: List<String>, nowMs: Long, periodMs: Long = 30_000): String? }
  object CaptionPainter { fun paint(avatarJpeg: ByteArray, text: String): ByteArray }
  ```
- [ ] **Step 1: Failing tests:** `rotatesEvery30s` (3 lines: 0 s → 1st, 30 s → 2nd, 95 s → 1st); `blankLinesSkipped`; `noLinesNoCaption` (→ null).
- [ ] **Step 2: Run** — Expected: unresolved.
- [ ] **Step 3: Implement.** Graph's caption flow: `enabled && !parked && no screen && !radar && live == null` → `StarterRotation.current(...)` ticking every 30 s, else null. `CaptionPainter`: dark band across the lower part of the circle, large white text, up to two lines, shrink to fit. Settings: switch (default off) + editable list. ShowStarters/HideStarters → `Done("Starters on.")` / `Done("Starters off.")`.
- [ ] **Step 4: Run** full tests — pass. Install; device check: band appears under the idle face, rotates, disappears during a conversation and on the badge video.
- [ ] **Step 5: Commit** `feat: conversation starter lines under the idle avatar`.

### Task 9: Speaker timer

**Files:**
- Create: `app/src/main/java/dev/badgeassistant/timer/SpeakerTimer.kt`, `timer/TimerScreen.kt` (badge), `ui/timer/TimerPhoneScreen.kt`
- Modify: `AssistantGraph.kt` (wake word, talk control, side press, vibration), `MainActivity.kt`, home styles, `README.md`
- Test: `app/src/test/java/dev/badgeassistant/timer/SpeakerTimerTest.kt`

**Interfaces:**
- Consumes: `BadgeScreen`, `RealBadge.holdOnSidePress`, `Command.StartTimer`.
- Produces:
  ```kotlin
  enum class Phase { GREEN, AMBER, RED, TIMES_UP, OVERRUN }
  data class TimerView(val remainingMs: Long, val overrunMs: Long, val fraction: Float, val phase: Phase, val paused: Boolean, val finished: Boolean)
  class SpeakerTimer(val totalMs: Long, startMs: Long) {
      fun pause(nowMs: Long); fun resume(nowMs: Long); fun toggle(nowMs: Long)
      fun view(nowMs: Long): TimerView     // finished = 5 min of unpaused time after zero
  }
  class TimerController(scope: CoroutineScope, vibrate: (Int) -> Unit) { val timer: StateFlow<SpeakerTimer?>; fun start(minutes: Int); fun stop(); fun toggle() }
  ```
- [ ] **Step 1: Failing tests:** `colourThresholdsLong` (20 min: 5:01 left GREEN, 5:00 AMBER, 1:00 RED); `colourThresholdsShort` (10 min: 2:00 AMBER, 0:30 RED; 5 min likewise); `timesUpThenOverrun` (0 → TIMES_UP for the first 3 s, then OVERRUN with overrunMs counting); `pausesAreExact` (pause at 1 min for 10 min, resume, pause again across zero → remaining/overrun exclude paused time); `autoStopsFiveMinutesAfterZero` (finished at +5:00 unpaused, not while paused); `vibratesOncePerPhaseChange` via `TimerController` with a fake clock (amber, red, zero → 3 calls).
- [ ] **Step 2: Run** — Expected: unresolved.
- [ ] **Step 3: Implement.** `TimerScreen` (refresh 1 s): ring around the edge shrinking with `fraction`, colour by phase, "mm:ss" large, "Time's up" flashing, "+m:ss" red overrun, time blinks when paused. Graph: timer screen outranks the QR card in the `screen` flow; while a timer exists `holdOnSidePress` is true and SidePress → `toggle()`; wake words paused and `BadgeEvent.Talk` ignored; auto-stop removes it. StartTimer → `Done()` (no speech, the persona's silence is the point), and starting a timer ends the QR card. Phone: Timer button with 5/10/15/20/30/45/custom; full-screen phone timer with Pause and Stop while running.
- [ ] **Step 4: Run** full tests — pass. Install; device check: 2-minute timer through amber/red/zero/overrun; side press pauses and resumes without the video appearing; saying "LiLi" mid-timer does nothing; phone locked keeps it running; vibrations felt.
- [ ] **Step 5: Commit** `feat: speaker timer on the badge with pause on the side button`.

### Task 10: Docs and final check

**Files:**
- Modify: `README.md` (feature list: QR card, Wi-Fi radar, close contacts, starters, timer), `docs/zrun-protocol.md` only if device checks found protocol facts.
- [ ] **Step 1:** README sections for each feature with the exact phrases from Task 1.
- [ ] **Step 2: Run** full tests and `installDebug` — Expected: pass, installed.
- [ ] **Step 3: Commit** `docs: README for the badge extras`.
