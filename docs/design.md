# Badge Assistant — Design

Date: 2026-11-29
Status: reviewed, awaiting owner approval

## 2026-11-30 badge change

The badge that arrived is **not** the INNCNN / Bagibagi badge this document assumed.
Bagibagi will not connect to it. The real badge pairs with **ZRun** (`com.zijun.zrun`
v2.9.9, Shenzhen Zijun Technology, zgntec.com; the manual calls it "Badgemate").
It advertises as **E87** and shows up on USB as VID 0x3654 / PID 0x4B55 ("BR35 UDISK" + USB
Audio + HID). The chip is JieLi.

**The Bagibagi findings below ("What we know about the badge", the UUIDs, command list,
Bluetrum) no longer apply.** Read them as history. The protocol is now documented in
[zrun-protocol.md](zrun-protocol.md). In short:
- control and badge events use the vendor "QX" protocol on `C2E6FD00` (write FD02, notify FD01);
- media upload (JPEG or MJPEG AVI, sized to what the badge reports) and mic audio
  (OPUS 16 kHz) use JieLi RCSP on `AE00`/`AE01`/`AE02`, behind a JieLi auth handshake;
- the speaker uses A2DP.

ZRun has no command to switch between stored clips, so the pre-uploaded-clip avatar
approach needs re-testing. See zrun-protocol.md §9.

## Intent

Turn an INNCNN 1.7" touchscreen digital badge into the face and voice of a
personal assistant. The owner talks; the badge answers out loud and shows an
animated avatar that reacts (idle, listening, thinking, talking). The phone
(Pixel 10 Pro XL) does the heavy lifting: listening, thinking, generating speech.

This is a personal experiment, for one owner and one badge. It is not a product.

## Goals

- Two-way spoken conversation: owner speaks, assistant answers through the badge.
- The avatar on the badge reflects the conversation state in near real time.
- Owner can start a turn from the badge (tap or button) when the badge reports
  those events; otherwise from the phone.
- Fast development loop from the PC: build, install over adb, read logs, trigger
  actions with adb, without touching the phone for most iterations.

## Non-goals

- iOS, other badge models, multiple users.
- Replacing or modifying the badge firmware.
- Publishing to the Play Store.
- Reproducing the Bagibagi app's features (meeting notes, translation, wallpaper
  gallery, OTA updates).

## Anti-goals

- Copying Bagibagi's code, art, branding or name. Its APK is used only to learn
  the badge's Bluetooth protocol (interoperability). Our app is written fresh.
- An assistant that only works with the phone in hand. If every turn needs the
  phone screen, the badge is decoration and the project has failed.
- Avatar lag that makes the badge feel disconnected (e.g. "talking" clip starting
  seconds after the voice).

## What we know about the badge

From the Amazon listing (INNCNN, ASIN B0H6WKNGBY):
- 1.7" IPS touchscreen (swipe to switch content and open menus) + 2 physical buttons.
- Plays static images, 3–5 s videos, GIFs, slideshows, light effects.
- Bluetooth 6.0 dual-mode (classic + BLE). 600 mAh battery.
- "AI chat, translation, voice notes" — per the companion app's code these run on
  the phone and the maker's cloud; the badge displays results.
- Badge speaks (owner confirmed sound comes out of the badge).

From the companion app (`com.tree.bagibagi` v1.2.2, pulled to
`E:\google\com.tree.bagibagi\`):
- Native Kotlin Android app.
- Two chip families: JieLi (杰理) and Bluetrum (蓝讯 / "LanXun"). Which one our badge
  uses is unknown until it arrives.
- BLE UUIDs: JieLi RCSP service `AE00`, write `AE01`, notify `AE02`; a second set
  `DE97–DE99` / `DF97–DF99` (likely Bluetrum). Classic profiles A2DP sink (`110B`),
  Hands-Free (`111E`), SPP (`1101`).
- Commands seen: battery, volume, EQ, ANC, key (button) settings, device name,
  device status, wallpaper info, wallpaper upload (image/video, chunked "big
  packets" with acks), screen info.
- Video reaches the badge as an uploaded wallpaper file, not a live stream.
- No evidence the badge reports touch events to the phone. Button ("key") settings
  exist; whether presses are reported is unknown.

From the owner, 2026-11-29: plugged into the PC over USB, the badge tried to
mount as a drive (H:) but its battery was at 4%. If it mounts once charged, clips
can be loaded by copying files, and the drive's existing files show the expected
format (resolution, codec, naming). Bluetooth is then only needed for live
control (switching clips, events), not for loading media.

## Unknowns to settle on day one with the badge

1. Chip family (JieLi or Bluetrum) and exact command bytes. Method: enable
   Bluetooth HCI snoop log on the phone, use Bagibagi to upload a clip, switch
   wallpaper, change volume, press buttons, tap the screen; pull the log with adb
   and decode it.
2. Can the badge hold several clips and switch between them by command, and how
   fast? (Determines the avatar approach — see below.)
3. Are button presses / taps reported to the phone over BLE?
4. Does the badge connect as a Bluetooth audio device (A2DP / Hands-Free) so the
   phone can play speech through it? Does Hands-Free expose a usable badge mic?

## Approaches considered

1. **Native Android app in Kotlin — chosen.** Matches the companion app, so its
   Bluetooth handling is a working reference. Full control of BLE, audio routing,
   and background running.
2. Cross-platform (Flutter) — adds iPhone support nobody needs; BLE and audio
   routing are harder. Rejected.
3. Drive Bagibagi's built-in AI — no control over the assistant or avatar.
   Rejected.

Avatar sub-approach:
- **Pre-uploaded clip set, switched by command — chosen (pending unknown #2).**
  Upload idle / listening / thinking / talking clips once; switch per state.
- Push frames live — likely too slow given chunked file upload. Fallback only if
  clip switching is impossible; then degrade to uploading one short clip per state
  change and accept the delay.

## Design

### Pieces

- **App** (Kotlin, Android, single module, min SDK 31, target current).
  - `BadgeLink`: BLE connection to the badge; send commands, receive events.
    Behind an interface so a **fake badge** (on-phone screen + speaker) can stand
    in before the badge arrives and in tests.
  - `Protocol`: command encoding/decoding for the badge's chip family, written
    from the snoop-log captures.
  - `Avatar`: maps conversation state → clip id; uploads the clip set on first
    connect or when clips change.
  - `Ears`: speech-to-text using Android `SpeechRecognizer` with the phone mic
    (badge mic via Hands-Free only if unknown #4 proves it works).
  - `Brain`: sends the conversation to the Claude API (latest Claude model) with a
    system prompt defining the assistant's personality; streams the reply.
  - `Voice`: Android `TextToSpeech`, played through the badge as a Bluetooth audio
    device; falls back to the phone speaker if the badge is not an audio sink.
  - `Conversation`: state machine idle → listening → thinking → talking → idle;
    drives Avatar, Ears, Brain, Voice.
  - Foreground service so it runs with the phone in a pocket.
- **Dev hooks**: a debug-only broadcast receiver so the PC can do
  `adb shell am broadcast -a badge.SAY --es text "..."`, `badge.LISTEN`,
  `badge.STATE --es state talking`, etc. Structured logcat tag `BadgeAssistant`.

### Personas and triggers (owner decision)

- Two personas, each with its own name, voice and avatar clip set:
  **LiLi** (female voice) and **Leeroy** (male voice). LiLi is the default.
- A conversation starts by **tapping the badge** or by **saying the persona's name**
  ("LiLi" / "Leeroy") as a wake word. Saying a name summons that persona
  (owner confirmed).
- Wake-word detection runs on the phone, always on while the app's service runs.
  Builder chooses the engine (custom-word support required for both names; prefer
  on-device and free for personal use). Short names like "LiLi" risk false
  triggers — tune sensitivity on real use.
- If the badge does not report taps, the wake word is the hands-free trigger and
  the phone notification action is a last-resort backup only.

### Other owner decisions

- **Microphone:** phone mic first. Badge mic (Hands-Free) only if pocket audio
  proves too muffled; it is optional work, not core.
- **Scope:** talk-only to start — conversation with Claude, no phone actions
  (timers, messages, calendar, web). Build the Brain so tool use can be added later
  without restructuring.
- **Avatar timing:** the voice never waits for the avatar; if a clip switch is
  slow, the avatar catches up. If clip switching is too slow to feel alive, fall
  back to a still image per persona/state. The project continues either way.
- **Session shape:** one trigger opens a back-and-forth; after each reply the app
  keeps listening for a follow-up until a silence timeout, then returns to idle.

### "Who are you?" intro (owner decision, 2026-11-29)

- When the heard utterance is a "who are you?" question, the Conversation skips
  Brain and plays a fixed intro instead of a Claude reply.
- Spoken line (recorded, not generated per turn): "I'm a Microsoft MVP in Cyber
  Security! I'm on a never-ending quest to help others protect their realms
  against the dark shadows of cyber villains. I'm passionate about learning, and
  sharing my knowledge with others! Check out my QR code..."
- Visual (v3, current): a cyberpunk netrunner (hood, visor, respirator whose LED
  bars follow the voice) in a neon city. The owner's Microsoft MVP badge pops up
  on "MVP", flips to a Cybersecurity back face with a live attack graph (attacks
  blocked by a defense ring), then pins to the chest. A QR code for
  https://www.simple-security.ca then grows in, flashes three times and pulses
  for 6 s. Total about 31 s. Voice: `anon_whisper` (owner pick, 2026-11-29: a
  whisper pitched down with a long echo); other samples in
  `assets/whoami/voice_options/`. v1 (shield character) files remain in
  `assets/whoami/`.
- Same intro for both personas. It speaks as the owner, not as LiLi or Leeroy.
- Assets in `assets/whoami/`, generator scripts in `tools/whoami/` (see the
  README there).
- Phase 1 (fake badge): play `v3/whoami_intro_cyberpunk_anon_whisper.mp4` with sound on the
  fake badge screen.
- Real badge: the badge's 3 to 5 s clip limit rules out the full 31 s file.
  Plan: show `v3/badge_cyberpunk_talk_5s.mp4` (looping) while `v3/whoami_voice_anon_whisper.wav`
  plays through the badge speaker, then switch to `v3/badge_cyberpunk_qr_4s.mp4` (or
  `badge_whoami_qr_still.png`) when the voice ends. If the badge does accept
  longer clips, upload the full video instead.
- After the intro the session continues like any reply: back to listening for a
  follow-up. The intro text goes into session history as the assistant's turn,
  so follow-ups ("what's on your blog?") have context.

### Turn flow

1. Trigger: badge tap (if reported) or wake word → else phone notification action.
2. Avatar → listening; Ears captures speech until silence.
3. If the utterance is "who are you?", play the intro and skip to step 5.
   Otherwise avatar → thinking; Brain gets the reply (streaming).
4. Avatar → talking; Voice speaks sentence by sentence as the stream arrives.
5. Avatar → listening for a follow-up; on silence timeout → idle.

### Avatar clips

Placeholder clips generated by the builder (simple animated face, 3–5 s, loopable,
sized to the badge's screen once `screen info` reveals resolution). Owner supplies
real art later. Four states minimum.

### Secrets

Claude API key entered once in the app's settings screen, stored with Android
Keystore-backed encrypted preferences. Never committed, never logged.

### Development loop

- Toolchain to install on the PC: JDK 17+, Android command-line SDK tools, Gradle
  wrapper in the project. No Android Studio required.
- Build and install: `gradlew installDebug` with the phone on USB.
- Observe: `adb logcat -s BadgeAssistant`.
- Drive: adb broadcasts above.
- Protocol work: `adb bugreport` / btsnoop pull, decoded on the PC with a Python
  script (Wireshark optional).
- PC has a working USB Bluetooth dongle (BLE capable). Protocol experiments run
  from the PC in Python (BLE library, e.g. bleak) talking to the badge directly:
  send a command, watch the badge, seconds per try. Findings are then ported to
  the app's `Protocol`. The badge likely accepts one control connection at a time,
  so PC experiments require the phone (Bagibagi and our app) disconnected from it.

### Builder's calls (owner may override)

- English only; network connection assumed (cloud speech recognition allowed).
- Our app takes over the badge fully while running. Bagibagi stays installed for
  capturing protocol traffic and restoring the owner's content, but coexistence /
  connection hand-off between the two apps is not built.

### Phasing

1. Before the badge arrives: app skeleton, fake badge, Conversation, Ears, Brain,
   Voice, dev hooks — full conversation working on the phone alone.
2. Badge day: snoop-log capture, decode, settle unknowns 1–4.
3. Real BadgeLink + Protocol; clip upload and switching; badge as speaker.
4. Badge triggers (buttons/taps) if reported.

## Left to the builder

- Language and connectivity defaults: see "Builder's calls" above.

- Package name, project layout, libraries (BLE wrapper vs raw Android BLE, HTTP
  client, Claude SDK vs plain HTTPS).
- Placeholder clip style.
- Silence detection and timeout values.
- Test strategy beyond: protocol encoding has unit tests from captured bytes;
  Conversation state machine has unit tests against the fake badge.

## Owner decisions still open

- Assistant personalities beyond name and voice (LiLi / Leeroy).
- Whether conversation history is kept between sessions.
