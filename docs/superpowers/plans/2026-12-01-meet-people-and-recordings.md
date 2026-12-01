# Meet People and Record Talks Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** "Meet my friend John" records and remembers a conversation with John; "LiLi, start/stop recording" records and summarises a talk; any conversation can recall people and talks; a People screen reviews them.

**Architecture:** Pure Kotlin pieces (memory model, matching, time phrasing, turn splitting, prompt context) are unit-tested on the JVM. A `LiveController` runs meetings and recordings against small interfaces (recorder, voice, ears, text brain, memory repo) so its flow is unit-tested with fakes. Android pieces (two-mic recorder, AAC writer, encrypted store, screens) are thin and checked on the device. `Conversation` hands recognised commands to the controller and gets memory context for its prompts.

**Tech Stack:** Kotlin, Coroutines/Flow, Jetpack Compose, Gson (already a dependency), Android Keystore AES/GCM, AudioRecord + MediaCodec/MediaMuxer (AAC), on-device Whisper via `PcmRecognizer`, Anthropic Java SDK via `ClaudeBrain`.

**Spec:** `docs/superpowers/specs/2026-12-01-meet-people-design.md`

## Global Constraints

- The Settings switch "Conversations and recordings" is **off by default**. When off: no command matching for meet/record, no memory in prompts, People screen still lists stored data.
- Audio never leaves the phone; only text goes to Claude.
- The raw transcript is saved to the store **before** any Claude call, and is kept if that call fails (`pendingSummary = true`, retried later).
- People, meetings, transcripts, notes and recording metadata are stored encrypted at rest with an Android Keystore AES/GCM key (same approach as `KeystoreApiKeyStore`). Recording audio files live in app-private storage (`filesDir/recordings/`).
- Prompt memory: the ~50 most recent people and ~10 most recent recordings, plus the full note of any person or recording mentioned in the owner's utterance.
- Both personas share the same memory.
- During a meeting the badge shows its chat screen with a status only ("listening", status code 1); the heard and spoken text is **not** sent to the badge screen.
- The badge never announces that it is recording.
- Mid-meeting questions: at most 2 per meeting, only after a pause with nobody speaking.
- "Is this John from Contoso?" is asked once more on an unclear answer, then treated as a new person. Only the owner's speech counts as the answer.
- The side button, the phone's "Stop conversation"/"Stop recording" button and the notification action end and **save**; they never discard.
- Recordings: phone mic only; no spoken confirmation (vibrate once on start, twice on stop); no silence timeout; stop after 3 hours or when free storage drops below 200 MB; audio saved as AAC (.m4a), 32 kbps mono 16 kHz.
- A spoken "stop recording" counts only with the wake name in front of it ("LiLi stop recording", "Leeroy stop recording", including Whisper spellings "Lily", "Leroy").
- Relative time phrasing uses these spoken forms: "a few minutes", "about an hour", "a few hours", "yesterday", "a few days", "about two weeks", "about four months", "over a year" (and the obvious in-between buckets).

## Review Focus

- **Two stored people share a name.** The controller must ask about each candidate in turn (most recent first) and never merge them silently. Test in Task 9.
- **Claude or the network fails at the end of a meeting or talk.** The raw transcript must already be stored and the item marked pending; a later retry fills the summary. Tests in Tasks 9 and 10.
- **The app dies mid-meeting (killed, phone call, crash).** Segments must already be in the store, not only in memory. Test in Task 9 (raw segments saved as they arrive).
- **The presenter says "stop recording" during a talk.** It must not stop without the wake name. Test in Task 3.
- **Whisper mishears the name in a goodbye ("bye Jon" for John).** The goodbye still ends the meeting. Test in Task 3.

---

## File Structure

| File | Responsibility |
|---|---|
| `memory/MemoryModels.kt` | `Speaker`, `Segment`, `Meeting`, `Person`, `Recording`, `Memory`; `MemoryCodec` (Gson) |
| `memory/MemoryRepo.kt` | `MemoryRepo` interface, `InMemoryRepo` (tests and fallback) |
| `memory/EncryptedMemoryStore.kt` | Keystore-encrypted file implementation of `MemoryRepo` |
| `memory/RelativeTime.kt` | spoken "time since" phrasing |
| `memory/NameMatch.kt` | tolerant name matching against stored people |
| `memory/MemoryPrompt.kt` | the memory context string added to prompts |
| `core/CommandMatcher.kt` | meet / start recording / stop recording / goodbye detection |
| `settings/ConversationsStore.kt` | the on/off switch |
| `brain/TextBrain.kt` | non-streaming completion interface; `ClaudeBrain` implements it |
| `listen/Levels.kt`, `listen/TurnSplitter.kt` | per-frame levels; turns and speaker labels |
| `listen/LiveRecorder.kt` | interface the controller uses |
| `listen/TwoMicRecorder.kt`, `listen/AacWriter.kt` | Android implementation |
| `live/LiveController.kt` | meetings and recordings: flow, saving, summaries |
| `live/LivePrompts.kt` | the Claude prompts and JSON parsing for summaries and questions |
| `ui/live/LiveScreen.kt` | live transcript + Stop button |
| `ui/people/PeopleScreen.kt` | People list, person detail, Recordings list and detail |

All paths below are under `app/src/main/java/dev/badgeassistant/` (main) and `app/src/test/java/dev/badgeassistant/` (tests). Test command: `.\gradlew.bat testDebugUnitTest --tests "<pattern>"` from the repo root in PowerShell.

---

### Task 1: Memory model, codec and repo

**Files:**
- Create: `memory/MemoryModels.kt`, `memory/MemoryRepo.kt`
- Test: `memory/MemoryCodecTest.kt`, `memory/InMemoryRepoTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  enum class Speaker { OWNER, OTHER, UNCLEAR, TALK }
  data class Segment(val speaker: Speaker, val text: String, val startMs: Long, val endMs: Long)
  data class Meeting(val id: String, val startMs: Long, val endMs: Long, val raw: List<Segment>,
      val cleaned: List<Segment>? = null, val summary: String? = null, val pendingSummary: Boolean = true)
  data class Person(val id: String, val name: String, val detail: String?, val note: String,
      val summary: String, val createdMs: Long, val lastMetMs: Long, val meetings: List<Meeting>)
  data class Recording(val id: String, val title: String, val startMs: Long, val endMs: Long,
      val audioPath: String, val raw: List<Segment>, val summary: String?, val keyPoints: List<String>,
      val takeaways: List<String>, val pendingSummary: Boolean = true)
  data class Memory(val people: List<Person> = emptyList(), val recordings: List<Recording> = emptyList())
  object MemoryCodec { fun encode(m: Memory): String; fun decode(json: String): Memory }
  interface MemoryRepo { val memory: StateFlow<Memory>; fun update(change: (Memory) -> Memory) }
  class InMemoryRepo(initial: Memory = Memory()) : MemoryRepo
  ```
  `update` is synchronized and publishes the new value. `MemoryCodec.decode` of blank or corrupt JSON returns `Memory()`.

- [ ] **Step 1: Write the failing tests**
  - `MemoryCodecTest.roundTripKeepsEverything`: a `Memory` with one person (2 meetings, segments of each `Speaker`, `cleaned = null` on one) and one recording; `decode(encode(m)) == m`.
  - `MemoryCodecTest.corruptOrBlankDecodesToEmpty`: `decode("")` and `decode("{not json")` both `== Memory()`.
  - `InMemoryRepoTest.updatePublishes`: after `update { it.copy(people = listOf(p)) }`, `memory.value.people == listOf(p)`.
- [ ] **Step 2: Run to verify they fail** — `--tests "dev.badgeassistant.memory.*"`. Expected: compilation failure.
- [ ] **Step 3: Implement** the types and `InMemoryRepo` (a `MutableStateFlow` guarded by `synchronized`). `MemoryCodec` uses one `Gson` instance; Kotlin defaults are not applied by Gson, so decode must replace null lists with empty lists (`people ?: emptyList()` etc. via a post-pass).
- [ ] **Step 4: Run tests** — Expected: PASS.
- [ ] **Step 5: Commit** — `git commit -m "feat: memory model, codec and repo for people and recordings"`

### Task 2: Relative time and name matching

**Files:**
- Create: `memory/RelativeTime.kt`, `memory/NameMatch.kt`
- Test: `memory/RelativeTimeTest.kt`, `memory/NameMatchTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  object RelativeTime { fun spoken(nowMs: Long, thenMs: Long): String }
  object NameMatch {
      fun same(a: String, b: String): Boolean
      /** Stored people whose name matches [name], most recently met first. */
      fun candidates(name: String, people: List<Person>): List<Person>
  }
  ```

- [ ] **Step 1: Write the failing tests**
  - `RelativeTimeTest`: deltas → phrase: 3 min → "a few minutes"; 55 min → "about an hour"; 4 h → "a few hours"; 26 h → "yesterday"; 3 d → "a few days"; 14 d → "about two weeks"; 120 d → "about four months"; 400 d → "over a year". Under 1 min → "just now".
  - `NameMatchTest.sameIgnoresCaseAndCommonSpellings`: `same("John","jon")`, `same("Shawn","Sean")`, `same("Priya","priya")` true; `same("John","Joan")` true is acceptable but `same("John","Mark")` false.
  - `NameMatchTest.candidatesNewestFirst`: two "John"s with lastMet 100 and 200 plus a "Mark" → returns the 200 John then the 100 John.
- [ ] **Step 2: Run to verify they fail.**
- [ ] **Step 3: Implement.** `same`: compare the first word lowercased with non-letters removed; true if equal, or one edit apart (Levenshtein ≤ 1) when both are ≥ 4 letters, or equal after dropping 'h' and mapping "sh"→"s", "ea"→"aw" style simplifications (a small phonetic key: lowercase, drop 'h' after a consonant, collapse doubled letters, map vowels after the first letter to '*').
- [ ] **Step 4: Run tests.** Expected: PASS.
- [ ] **Step 5: Commit** — `git commit -m "feat: spoken relative time and tolerant name matching"`

### Task 3: Command matching

**Files:**
- Create: `core/CommandMatcher.kt`
- Test: `core/CommandMatcherTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  sealed interface Command {
      data class Meet(val name: String) : Command
      data object StartRecording : Command
      data object StopRecording : Command
  }
  object CommandMatcher {
      /** A whole-utterance command after the wake word (leading "hey/so/lili/leeroy..." stripped, like IntroMatcher). */
      fun match(utterance: String): Command?
      /** True when live-transcript text contains "<wake name> stop recording" (Lily/Leroy spellings allowed). */
      fun stopRecordingInTranscript(text: String): Boolean
      /** True when an owner line says goodbye to [name] ("nice meeting you John", "see you Jon", "bye John") or a common sign-off. */
      fun isGoodbye(ownerText: String, name: String): Boolean
  }
  ```

- [ ] **Step 1: Write the failing tests**
  - `meetPhrases`: "meet my friend John" → `Meet("John")`; "LiLi meet John Carter" → `Meet("John Carter")`; "this is Priya" → `Meet("Priya")`; "say hi to Sam" → `Meet("Sam")`. Names keep the user's capitalisation, first letter capitalised.
  - `notMeet`: "what did I eat at the meet up" → null; "meet" alone → null.
  - `recordingCommands`: "start recording" → `StartRecording`; "Leeroy stop recording" → `StopRecording`; "start a recording" → `StartRecording`.
  - `stopInTranscriptNeedsWakeName`: "and now we stop recording the demo" → false; "lily stop recording" → true; "Leroy, stop recording." → true.
  - `goodbyeToleratesMishearing`: `isGoodbye("great, bye Jon", "John")` true; `isGoodbye("nice meeting you John", "John")` true; `isGoodbye("see you later", "John")` true; `isGoodbye("John, did you see the keynote", "John")` false.
- [ ] **Step 2: Run to verify they fail.**
- [ ] **Step 3: Implement** with the same word normalisation as `IntroMatcher`. The meet name is the 1–2 words after "meet (my friend)", "this is", or "say hi to". `isGoodbye` uses `NameMatch.same` for the name and a fixed set of sign-offs ("bye", "see you", "nice meeting you", "nice to meet you", "good to see you", "talk soon", "catch you later").
- [ ] **Step 4: Run tests.** Expected: PASS.
- [ ] **Step 5: Commit** — `git commit -m "feat: meet, recording and goodbye command matching"`

### Task 4: The Settings switch

**Files:**
- Create: `settings/ConversationsStore.kt`
- Modify: `settings/SettingsScreen.kt` (new row above "App style"), `AssistantGraph.kt` (`val conversations = ConversationsStore(context)`), `MainActivity.kt` (pass it to `SettingsScreen`)

**Interfaces:**
- Produces: `class ConversationsStore(context) { val enabled: StateFlow<Boolean>; fun set(on: Boolean) }`, prefs `"conversations"` key `"enabled"`, default `false`.

- [ ] **Step 1: Implement** the store (pattern of `BadgeModeStore`) and a Switch row: title "Conversations and recordings", body "Say “meet my friend John” to remember a conversation, or “start recording” to record a talk. Off: nothing is recorded or remembered."
- [ ] **Step 2: Build and check on the phone** — `.\gradlew.bat installDebug`; Settings shows the switch off; toggling survives an app restart.
- [ ] **Step 3: Commit** — `git commit -m "feat: Conversations and recordings switch in Settings"`

### Task 5: Memory in prompts and a text brain

**Files:**
- Create: `memory/MemoryPrompt.kt`, `brain/TextBrain.kt`
- Modify: `brain/Brain.kt` (add `memory` parameter), `brain/ClaudeBrain.kt`, `core/Conversation.kt` (constructor param `memoryContext`), test fakes in `core/ConversationTest.kt`
- Test: `memory/MemoryPromptTest.kt`, add to `core/ConversationTest.kt`

**Interfaces:**
- Consumes: `Memory`, `Person`, `Recording` (Task 1), `RelativeTime`, `NameMatch` (Task 2).
- Produces:
  ```kotlin
  object MemoryPrompt { fun context(memory: Memory, utterance: String, nowMs: Long, maxPeople: Int = 50, maxRecordings: Int = 10): String }
  interface Brain { fun reply(persona: Persona, history: List<Turn>, memory: String = ""): Flow<String> }
  interface TextBrain { suspend fun complete(system: String, user: String, maxTokens: Long = 2048): String }  // throws BrainError
  // Conversation(..., memoryContext: (utterance: String) -> String = { "" })
  ```
  `ClaudeBrain` implements both; `reply` appends `memory` (when not blank) to the persona system prompt; `complete` builds params with the given system and one user message and concatenates the text deltas.

- [ ] **Step 1: Write the failing tests**
  - `MemoryPromptTest.emptyMemoryIsEmpty`: `context(Memory(), "hi", now) == ""`.
  - `MemoryPromptTest.listsPeopleNewestFirstWithTimeSince`: two people; the result contains both names with the newer first, each with `RelativeTime.spoken` text and their one-line summary.
  - `MemoryPromptTest.mentionedPersonGetsFullNote`: utterance "what did John say" → result contains John's full `note` and his latest meeting `summary`; Mark's note is absent.
  - `MemoryPromptTest.capsPeople`: 60 people, `maxPeople = 50` → exactly 50 names, the 50 most recent.
  - `MemoryPromptTest.recordingsIncluded`: a recording titled "Zero Trust keynote" appears with its date phrase; "what was the zero trust talk about" adds its key points.
  - `ConversationTest.passesMemoryContextToBrain`: with `memoryContext = { "MEMORY:$it" }`, the scripted brain records `memory == "MEMORY:hello"` for the utterance "hello".
- [ ] **Step 2: Run to verify they fail.**
- [ ] **Step 3: Implement.** The context starts with one line telling Claude what it is ("What you remember about people the owner met and talks the owner recorded. Use it when relevant; never read it out as a list.") followed by "People:" and "Recordings:" sections, one line each, then "Details:" for mentioned items. Mention detection: any stored first name for which `NameMatch.same` matches a word of the utterance; any recording whose title shares a ≥ 4-letter word with the utterance.
- [ ] **Step 4: Run tests.** Expected: PASS, including all existing `ConversationTest` cases.
- [ ] **Step 5: Commit** — `git commit -m "feat: memory context in prompts and a non-streaming text brain"`

### Task 6: Levels and turn splitting with speaker labels

**Files:**
- Create: `listen/Levels.kt`, `listen/TurnSplitter.kt`
- Test: `listen/TurnSplitterTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  object Levels { const val FRAME_MS = 100; fun frameDb(pcm: ShortArray, sampleRate: Int = 16_000): FloatArray }
  data class TurnSpan(val startFrame: Int, val endFrame: Int, val speaker: Speaker)
  object TurnSplitter {
      /** [phone] and [badge] are per-frame dBFS on the same timeline (badge null = no badge). */
      fun split(phone: FloatArray, badge: FloatArray?, closed: Boolean = true): List<TurnSpan>
  }
  ```
  Values pinned by this plan (builder may tune on the device): speech frame = phone level > phone floor + 8 dB (floor = 10th percentile of the array); a turn closes after 7 frames (700 ms) below threshold; turns shorter than 3 frames are dropped; turns longer than 250 frames (25 s) are split; speaker = `OWNER` if ≥ 50% of the turn's frames have badge level > badge floor + 12 dB, else `OTHER`; badge null → `UNCLEAR`. With `closed = false`, a trailing turn that has not yet closed is omitted.

- [ ] **Step 1: Write the failing tests** (synthetic arrays: background -68 phone / -83 badge)
  - `ownerTurnWhenBadgeLoud`: frames 10–30 phone -40, badge -60 → one turn 10..30, `OWNER`.
  - `otherTurnWhenOnlyPhone`: frames 40–80 phone -58, badge -83 → one turn `OTHER`.
  - `twoTurnsSplitByPause`: owner 10–30, gap of 10 frames, other 41–80 → two turns in order.
  - `shortPauseDoesNotSplit`: other 10–30 and 34–60 (3-frame gap) → one turn 10..60.
  - `longTurnIsSplitAt25s`: other speech for 600 frames → three turns, none longer than 250 frames.
  - `noBadgeIsUnclear`: badge null → speaker `UNCLEAR`.
  - `openTurnOmittedUntilClosed`: speech running to the last frame with `closed = false` → no turn returned; `closed = true` → one turn.
  - `levelsOfSilenceAndTone`: `frameDb(ShortArray(1600))` → one value ≤ -90; a full-scale square wave of 1600 samples → about 0 dB (±1).
- [ ] **Step 2: Run to verify they fail.**
- [ ] **Step 3: Implement** both objects (RMS per 1600-sample frame to dBFS; a single pass state machine over frames).
- [ ] **Step 4: Run tests.** Expected: PASS.
- [ ] **Step 5: Commit** — `git commit -m "feat: per-frame levels and turn splitting with speaker labels"`

### Task 7: Streaming badge mic

**Files:**
- Modify: `badge/RealBadge.kt`

**Interfaces:**
- Produces:
  ```kotlin
  /** One badge mic session with silence detection off; [onPcm] gets each chunk and the wall-clock ms of its first sample. Returns false if the mic didn't start. */
  suspend fun stream(maxMs: Long, onPcm: (pcm: ShortArray, startWallMs: Long) -> Unit): Boolean
  ```
  Built from the existing `record` session code (same lock, start retry, stop), delivering chunks from `sess.pcm` as they arrive instead of collecting them. The wall-clock of a chunk = time the chunk was received minus its duration.

- [ ] **Step 1: Implement** `stream` alongside `record`, sharing the session start/stop code (extract a private helper; `record` keeps its behaviour).
- [ ] **Step 2: Check on the device with the existing debug `MIC_TEST` hook** changed to call `stream(maxMs = 60_000)` and count received samples: Expected: about 60 s of audio, or note in the commit message the longest session the badge accepts (then the recorder in Task 8 uses that as its session length).
- [ ] **Step 3: Run the full unit test suite** — Expected: PASS (no behaviour change to `record`).
- [ ] **Step 4: Commit** — `git commit -m "feat: streaming badge mic sessions"`

### Task 8: Two-mic recorder and AAC writer

**Files:**
- Create: `listen/LiveRecorder.kt`, `listen/TwoMicRecorder.kt`, `listen/AacWriter.kt`
- Modify: `AssistantGraph.kt` (construct `TwoMicRecorder(context, realBadge, badgeAsr, scope)`)

**Interfaces:**
- Consumes: `RealBadge.stream` (Task 7), `Levels`, `TurnSplitter` (Task 6), `PcmRecognizer.recognize(pcm: ShortArray): String?`, `Segment`, `Speaker` (Task 1).
- Produces:
  ```kotlin
  enum class LiveMode { MEETING, TALK }
  interface LiveRecorder {
      /** Starts both mics (MEETING, badge if connected) or the phone mic only (TALK); [audioFile] non-null in TALK saves AAC. */
      fun start(mode: LiveMode, audioFile: java.io.File?)
      /** Transcribed segments, appended as turns close (TALK segments use Speaker.TALK). */
      val segments: kotlinx.coroutines.flow.SharedFlow<Segment>
      /** True while any mic delivered speech in the last [ms]. */
      fun heardSpeechWithin(ms: Long): Boolean
      /** Stops, transcribes what's left, returns when the last segment has been emitted. */
      suspend fun stop()
  }
  class AacWriter(file: java.io.File, sampleRate: Int = 16_000, bitRate: Int = 32_000) { fun write(pcm: ShortArray); fun close() }
  ```
  `TwoMicRecorder` behaviour: phone `AudioRecord` (VOICE_RECOGNITION, 16 kHz mono) on a dedicated thread into a growing buffer with its start wall-clock; in MEETING, back-to-back `realBadge.stream` sessions placed on the same timeline by wall-clock (gaps stay silent, -120 dB). Every 2 s it runs `TurnSplitter.split(closed = false)` over the frames since the last emitted turn, transcribes each new turn (OWNER from the badge slice, falling back to the phone slice if the badge slice is empty; OTHER/UNCLEAR/TALK from the phone slice) and emits it. TALK also feeds `AacWriter`. Memory: frames older than the last emitted turn are dropped from the buffers.

- [ ] **Step 1: Implement** `AacWriter` (MediaCodec "audio/mp4a-latm", AAC LC, MediaMuxer MPEG_4; drains on every write and on close).
- [ ] **Step 2: Implement** `LiveRecorder` and `TwoMicRecorder` as above.
- [ ] **Step 3: Check on the device** with a temporary debug hook `LIVE_TEST --es mode meeting|talk --ei seconds 30` that starts the recorder, logs each segment as `live: [SPEAKER] text`, stops, and (talk) logs the m4a size. Repeat the mic-test script (owner line, PC "John" line). Expected: John's line as `OTHER`, the owner's lines as `OWNER`; a talk of 30 s produces an .m4a of about 120 KB that plays.
- [ ] **Step 4: Run the full unit test suite** — Expected: PASS.
- [ ] **Step 5: Commit** — `git commit -m "feat: two-mic live recorder with turn transcription and AAC audio"`

### Task 9: Meetings in the LiveController

**Files:**
- Create: `live/LiveController.kt`, `live/LivePrompts.kt`
- Test: `live/LiveControllerMeetingTest.kt`

**Interfaces:**
- Consumes: `LiveRecorder`, `LiveMode` (Task 8), `MemoryRepo`, models (Task 1), `NameMatch`, `RelativeTime` (Task 2), `CommandMatcher` (Task 3), `TextBrain` (Task 5), `Voice`, `Ears` (core), `Persona`.
- Produces:
  ```kotlin
  data class Live(val kind: LiveMode, val title: String, val startMs: Long, val segments: List<Segment>)
  class LiveController(
      recorder: LiveRecorder, repo: MemoryRepo, brain: TextBrain, voice: Voice, ears: Ears,
      scope: CoroutineScope, now: () -> Long = System::currentTimeMillis,
      newId: () -> String = { java.util.UUID.randomUUID().toString() },
      pauseForQuestionMs: Long = 8_000, firstQuestionAfterMs: Long = 60_000,
      endSilenceMs: Long = 90_000, maxQuestions: Int = 2,
  ) {
      val live: StateFlow<Live?>
      /** Runs a whole meeting; returns when it has ended and been saved. */
      suspend fun meet(persona: Persona, name: String)
      /** Ends the current meeting or recording (button, side button, notification). */
      fun stop()
      /** Summarises any meeting or recording still marked pending. */
      suspend fun retryPending()
  }
  object LivePrompts {
      fun opening(person: Person, nowMs: Long): Pair<String, String>        // (system, user) for a known person
      fun question(personName: String, soFar: List<Segment>): Pair<String, String>
      fun meetingSummary(personName: String, existingNote: String?, raw: List<Segment>): Pair<String, String>
      data class MeetingResult(val cleaned: List<Segment>, val note: String, val summary: String, val detail: String?)
      fun parseMeeting(json: String, raw: List<Segment>): MeetingResult?   // null if unusable
  }
  ```
  Meeting flow: resolve person (`NameMatch.candidates`; for each candidate ask "Is this <name> from <detail>?" through `voice` then `ears.listen(6_000)`; yes → that person; no → next; unclear → ask once more then next; none left → new `Person` with empty note); `recorder.start(MEETING, null)`; opening line (new person: "Hi <name>, nice to meet you. What brings you to the conference?"; known: `brain.complete(LivePrompts.opening(...))`, falling back to "Hi <name>, good to see you again." on failure); collect segments, appending each to `live` and saving the meeting's `raw` to the repo as it arrives; ask a `LivePrompts.question` when nobody has spoken for `pauseForQuestionMs`, after `firstQuestionAfterMs`, at most `maxQuestions`; end on `CommandMatcher.isGoodbye` in an OWNER segment, `stop()`, or no speech for `endSilenceMs`; `recorder.stop()`; save raw with `pendingSummary = true` and update `lastMetMs`; then `brain.complete(LivePrompts.meetingSummary(...))` → `parseMeeting` → store cleaned/note/summary/detail and `pendingSummary = false`; on `BrainError` or null parse keep pending. `meetingSummary` asks for JSON `{"dialog":[{"speaker":"you|them|unclear","text":"..."}],"note":"...","summary":"one line","detail":"company or topic or null"}`.

- [ ] **Step 1: Write the failing tests** (fakes: `FakeRecorder` emitting scripted segments with a virtual clock, `FakeVoice` recording spoken lines, `ScriptedEars`, `FakeTextBrain` returning queued strings or throwing, `InMemoryRepo`; `runTest` virtual time)
  - `newPersonGreetedAndSaved`: empty repo, `meet(LILI, "John")`, recorder emits OWNER "hi I'm David", OTHER "I'm John from Contoso", OWNER "nice meeting you John"; brain returns valid JSON with note "Works at Contoso" and detail "Contoso" → spoken first line starts "Hi John, nice to meet you"; repo has one person "John", detail "Contoso", one meeting with 3 raw segments, `pendingSummary == false`, `note == "Works at Contoso"`.
  - `sameNameAsksEachCandidateAndNeverMerges`: repo has John (Contoso, lastMet 200) and John (Fabrikam, lastMet 100); ears answer "no", "no" → voice asked "Is this John from Contoso?" then "Is this John from Fabrikam?"; repo ends with three people named John.
  - `sameNameYesPicksThatPerson`: same repo; ears answer "no", "yes" → the meeting is added to the Fabrikam John; still two Johns.
  - `unclearAnswerAskedOnceMoreThenNew`: one stored John; ears answer "", "" → the question was asked twice; a new John is created.
  - `knownPersonOpeningUsesBrain`: stored John with a note; brain returns "John! It's been a while." → that line is spoken first.
  - `summaryFailureKeepsRawAndPending`: brain throws `BrainError(NETWORK)` at summary → meeting stored with all raw segments and `pendingSummary == true`; later `retryPending()` with a working brain sets `pendingSummary == false`.
  - `rawSavedAsSegmentsArrive`: after the recorder has emitted 2 of 5 segments (advance virtual time partway), the repo already holds a meeting with those 2 raw segments.
  - `stopButtonEndsAndSaves`: `stop()` mid-meeting → `recorder.stop()` called, meeting saved, `live.value == null` afterwards.
  - `endsAfterLongSilence`: no segments for `endSilenceMs` → meeting ends and is saved.
  - `atMostTwoQuestions`: a long meeting with three long pauses after 60 s → voice spoke the opening plus exactly 2 questions.
- [ ] **Step 2: Run to verify they fail.**
- [ ] **Step 3: Implement** `LivePrompts` and the meeting part of `LiveController` as specified. `parseMeeting` tolerates a JSON object wrapped in prose (take the outermost `{...}`) and maps speaker "you" → OWNER, "them" → OTHER, else UNCLEAR; cleaned segment times are copied from raw by index where counts match, otherwise from the meeting start/end.
- [ ] **Step 4: Run tests.** Expected: PASS.
- [ ] **Step 5: Commit** — `git commit -m "feat: meetings: identify, listen, ask, end, save and summarise"`

### Task 10: Recordings in the LiveController

**Files:**
- Modify: `live/LiveController.kt`, `live/LivePrompts.kt`
- Test: `live/LiveControllerRecordingTest.kt`

**Interfaces:**
- Produces (added to `LiveController`, constructor gains `recordingsDir: java.io.File`, `vibrate: (pulses: Int) -> Unit = {}`, `freeBytes: () -> Long = { Long.MAX_VALUE }`, `maxRecordingMs: Long = 3 * 3_600_000L`):
  ```kotlin
  /** Runs a whole recording; returns when it has ended and been saved. */
  suspend fun record()
  // LivePrompts:
  fun recordingSummary(raw: List<Segment>): Pair<String, String>
  data class RecordingResult(val title: String, val summary: String, val keyPoints: List<String>, val takeaways: List<String>)
  fun parseRecording(json: String): RecordingResult?
  ```
  Flow: `vibrate(1)`; `recorder.start(TALK, File(recordingsDir, "<id>.m4a"))`; `live` title "Recording"; collect segments (saving raw as they arrive); end on `CommandMatcher.stopRecordingInTranscript(segment.text)` (that segment is dropped from the transcript), `stop()`, `maxRecordingMs`, or `freeBytes() < 200 MB` (checked every minute); no silence timeout; `recorder.stop()`; `vibrate(2)`; save with `pendingSummary = true` and title "Recording <date> <time>"; then summary via `brain.complete` → store title/summary/keyPoints/takeaways, `pendingSummary = false`; on failure keep pending. `retryPending()` also covers recordings. JSON asked for: `{"title":"...","summary":"one line","keyPoints":["..."],"takeaways":["..."]}`.

- [ ] **Step 1: Write the failing tests**
  - `recordsUntilSpokenStop`: TALK segments "welcome to the keynote", "zero trust is a journey", "lily stop recording" → stored recording has 2 raw segments, title from brain JSON "Zero Trust keynote", `pendingSummary == false`; vibrate called with 1 then 2; voice spoke nothing.
  - `presenterSayingStopRecordingDoesNotStop`: segment "now we stop recording the demo" followed by more segments → still recording until `stop()`.
  - `noSilenceTimeout`: 10 minutes of virtual time with no segments → still recording.
  - `stopsAtMaxLength`: `maxRecordingMs = 60_000`, advance 61 s → saved.
  - `stopsOnLowStorage`: `freeBytes` returns 100 MB → stops within a minute and saves.
  - `summaryFailureKeepsPending`: brain throws → recording stored with raw and `pendingSummary == true`, title "Recording …".
- [ ] **Step 2: Run to verify they fail.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run tests** — both LiveController test classes. Expected: PASS.
- [ ] **Step 5: Commit** — `git commit -m "feat: talk recordings: record, stop by voice, save and summarise"`

### Task 11: Wiring into the app and the badge

**Files:**
- Create: `memory/EncryptedMemoryStore.kt`
- Modify: `core/Conversation.kt` (command hand-off), `AssistantGraph.kt`, `AssistantService.kt` (notification), `badge/RealBadgeLink.kt` (meeting screen status), `badge/RealBadge.kt` only if needed for the side-button route
- Test: add to `core/ConversationTest.kt`

**Interfaces:**
- Consumes: everything above.
- Produces:
  ```kotlin
  class EncryptedMemoryStore(context: Context) : MemoryRepo   // file filesDir/memory.enc, Keystore alias "badge_memory", AES/GCM, writes on a background dispatcher, atomic (write temp then rename)
  // Conversation(..., onCommand: suspend (Persona, Command) -> Boolean = { _, _ -> false })
  // RealBadgeLink(..., meetingOn: StateFlow<Boolean> = MutableStateFlow(false))
  ```
  - `Conversation.runSession`: before the Claude call, `CommandMatcher.match(text)?.let { if (onCommand(p, it)) return }`.
  - `AssistantGraph`: `onCommand` returns false when `conversations.enabled` is off; otherwise `Meet` → `liveController.meet(p, name)`, `StartRecording` → `liveController.record()`, `StopRecording` → `liveController.stop()`; returns true. `memoryContext = { if (conversations.enabled.value) MemoryPrompt.context(memoryStore.memory.value, it, now) else "" }`. Wake words paused while `liveController.live.value != null`. `liveController.retryPending()` called once after start-up and whenever a live session ends.
  - Side button during a live session → `liveController.stop()` (the existing "owner left the chat screen" event routes there instead of ending a conversation when `live != null`).
  - `RealBadgeLink`: while `meetingOn` is true (live kind MEETING and badge connected), keep the badge chat screen open with status 1 and skip `chatQuestion`/`chatAnswer`; the avatar returns when it turns false. TALK does not set it.
  - Notification: while live, text "Meeting with <name> · mm:ss" or "Recording · mm:ss" and an action "Stop conversation"/"Stop recording" → `liveController.stop()`.
  - Vibrate via `VibratorManager` (one 120 ms pulse; two pulses 120 ms apart).

- [ ] **Step 1: Write the failing test** `ConversationTest.handsCommandsToOnCommand`: utterance "meet my friend John" with `onCommand` recording its argument and returning true → `onCommand` got `Meet("John")` and the brain was never called; returning false → the brain was called.
- [ ] **Step 2: Run to verify it fails.**
- [ ] **Step 3: Implement** the hand-off, `EncryptedMemoryStore`, and the wiring above.
- [ ] **Step 4: Run the full unit test suite.** Expected: PASS.
- [ ] **Step 5: Commit** — `git commit -m "feat: wire meetings and recordings into conversations, badge and notification"`

### Task 12: Live screen and People screen

**Files:**
- Create: `ui/live/LiveScreen.kt`, `ui/people/PeopleScreen.kt`
- Modify: `MainActivity.kt` (screens and auto-open), `ui/home/HomeCommon.kt` (`HomeActions.onPeople`), the five `ui/home/*Home.kt` styles (a "People" entry next to "Scan for trackers"), `README.md`

**Interfaces:**
- Consumes: `LiveController.live`, `LiveController.stop()`, `MemoryRepo`, `RelativeTime`, models.
- Produces: `@Composable fun LiveScreen(live: Live, onStop: () -> Unit)`; `@Composable fun PeopleScreen(repo: MemoryRepo, onDone: () -> Unit)`.

- [ ] **Step 1: Implement `LiveScreen`** per the spec sketch: title "Meeting with <name>" or "Recording", elapsed mm:ss, status line, transcript newest at the bottom (auto-scroll), labels "You" / the person's name / "Unclear", full-width "Stop conversation" or "Stop recording" button. `MainActivity` shows it whenever `live != null`, and returns to the previous screen when it ends.
- [ ] **Step 2: Implement `PeopleScreen`** in the scan screen's dark style: tabs or sections "People" and "Recordings". People list (name · detail, time since last met, number of meetings, one-line summary). Person view: name, detail, meetings count, note, then each meeting (date, length, cleaned transcript or raw if pending, "Summary pending" label when pending) with Copy; Edit (name, detail, note) and Delete (confirm in-screen, no system dialog). Recordings list (title, date, length) and detail (summary, key points, takeaways, transcript, play/pause with ExoPlayer, Copy, Delete; deleting removes the .m4a too).
- [ ] **Step 3: Add the "People" entry** to all five home styles and the README feature list ("Meet people" and "Record talks" sections).
- [ ] **Step 4: Build, install and check on the phone** — `.\gradlew.bat testDebugUnitTest installDebug`. With the switch on: say "LiLi, meet my friend John", play the PC "John" line, say "nice meeting you John" → the live screen showed both speakers; People lists John with a note. Say "LiLi, start recording", let the PC speak for 30 s, say "LiLi stop recording" → Recordings has a titled entry that plays. Ask "LiLi, who did I just meet?" → the answer names John. With the switch off, "meet my friend John" gets a normal reply and nothing is stored.
- [ ] **Step 5: Commit** — `git commit -m "feat: live meeting screen and People screen"`
