# Badge extras: QR card, Wi-Fi radar, close contacts, conversation starter, speaker timer

Status: for the owner's approval (2026-12-02); builder check done, its questions answered. Builds on phase 3 (meetings, recordings, memory).

## Intent

The badge is the owner's conference companion: networking, sessions, security tricks that start
conversations. These five additions make it more useful at events (sharing contact details, spotting
risky Wi-Fi, drawing people in, timing talks) and add a personal touch at home (greeting family and
neighbours in a tailored, playful way).

## Goals

1. **QR card.** Show a scannable code on the badge: the owner's LinkedIn URL, or a contact card.
2. **Wi-Fi radar.** Assess nearby networks *and* the network the phone is on, with the tracker
   scan's radar, severity levels, details and spoken summary.
3. **Close contacts.** People the owner sets up once (e.g. Anna, "my wife"; Keith, "my neighbour"), each
   with greeting notes; introducing them gets a tailored greeting, then a normal chat.
4. **Conversation starter.** Owner-written lines rotating in a band under the idle avatar.
5. **Speaker timer.** A countdown ring on the badge, mirrored large on the phone, with vibration cues.

## Non-goals

- No recording, notes or memory for close contacts (owner's choice: "just the greeting and a normal chat").
- No phone number on the contact card (owner: email only).
- No background Wi-Fi watching (Android allows ~1 scan per 30 min in the background; not worth it).
- No detection of deauthentication attacks, hidden network names or connected clients (Android can't see them).
- No starter on the badge's own video (the badge plays it internally; the phone can't draw over it).

## Anti-goals

- Close-contact greetings that are mean, repetitive or a script read out word for word.
- A Wi-Fi verdict that cries wolf on every big venue's normal multi-access-point network.
- Anything that sends the owner's contact details or traffic anywhere except the one interception-check
  request in the Wi-Fi radar.
- The timer talking while the owner presents.

## Constraints (from the project)

- Android Kotlin/Compose app `dev.badgeassistant`; badge screen 360x360 round, pictures 368x368.
- Pictures reach the badge as JPEG frames via `RealBadge.showFrame()`; `RealBadgeLink` decides what the
  screen shows (avatar, chat screen, radar). The radar is drawn on the phone (`RadarPainter.badgeFrame`)
  and pushed frame by frame; the QR card, starter band and timer use the same path.
- Voice commands go through `CommandMatcher` / `Conversation.onCommand`; a handled command ends the session.
- Private data is stored encrypted (`EncryptedMemoryStore`, Keystore AES/GCM).
- The badge speaker is public: nothing private is spoken.
- TDD; each feature ends with an on-device check.

## Approaches considered

### Wi-Fi radar (the one with real choices)

- **A. Nearby networks only:** open/outdated security/WPS, copycats, bait names, one device posing as many
  networks. Simple, automatic permissions only.
- **B. A + checks on the network the phone is on (chosen):** is it open or a copycat, is secure web
  traffic being intercepted, did the router change mid-session. This answers "am I exposed right now?",
  which is what the owner acts on. Costs more work and one small request to a well-known site.
- **C. A or B + background watching:** rejected; Android's background scan limit makes it catch little.

### Close contacts

- **A. Greeting + normal chat (chosen)**, B. networking-style recorded meeting, C. per-person switch.
  A fits family and neighbours; nothing is recorded or stored about the visit.

The other three features have one sensible way each (phone-drawn frames on the existing path).

## Design

### 1. QR card

- **Settings → My card:** name, title, company, email, LinkedIn URL (all optional), with a preview of both
  codes on the phone for test scans. Stored in app preferences (not secret: it's meant to be shared).
- **Two codes:**
  - "LiLi, show my LinkedIn" → the LinkedIn URL. Label under the code: **LinkedIn**.
  - "LiLi, show my card" → a vCard 3.0 with the filled-in fields (FN, TITLE, ORG, EMAIL, URL).
    Label: **Scan to connect**.
- **Badge screen:** white square, as large as fits in the circle (~250 px), black modules, label below,
  black outside the circle.
- **Shown for 60 s** or until the side button (or "LiLi, hide my card", or the app's button); then the avatar
  returns. The side button here is an exception to the usual park-on-the-badge-video behaviour. The persona says something short first ("Scan away!").
- **App buttons:** Show card / Show LinkedIn, for when speaking is awkward.
- If the needed field is empty, the persona says so ("Add your LinkedIn link in Settings first") and nothing shows.
- QR generation: ZXing core (the only new dependency). Error correction M; quiet zone kept.

### 2. Wi-Fi radar

- **Start:** "LiLi, scan Wi-Fi" / "check the Wi-Fi", or a **Scan Wi-Fi** button next to Scan for trackers.
- **Sweep:** ~30 s, 2–3 Wi-Fi scans (Android: 4 per 2 min in the foreground), radar on the badge as for
  trackers (dots = networks, coloured by severity), then the spoken summary in the same style
  ("oh my, …", "pretty boring, …", "wow, …"), worded for networks.
- **Results screen:** like the tracker results — each network with severity, reasons, and copyable details
  (name, hardware address, security, channel, signal, maker from the address prefix); "Your connection"
  shown first.
- **Nearby network rules (my calls, tunable):**
  - HIGH: same name seen with weaker security than its siblings (e.g. one open, others WPA2) — likely evil
    twin; one hardware-address family broadcasting ≥5 unrelated names including a bait name (Pineapple-style).
  - MEDIUM: open network (not Enhanced Open/OWE); WEP or WPA1/TKIP-only; same name from a different maker
    than the majority; bait-style name ("free", "guest wifi" + venue words, common airline/airport/café clones).
  - LOW: WPS enabled; hidden-name entries count only as info.
  - Normal: same name, same security, same maker across many access points — a big venue, not a threat.
- **Your connection (when the phone is on Wi-Fi):**
  - HIGH: secure web traffic intercepted — the phone fetches a fixed well-known HTTPS site and compares the
    certificate chain's public key with one pinned in the app (the builder may pin the issuing CA's key so
    routine certificate renewals don't break it); a different key means interception (a captive
    portal before login is reported as such, not as an attack).
  - HIGH: the connected network matches a HIGH copycat above.
  - MEDIUM: the connected network is open; during the sweep, the access point the phone is on changed to a
    different maker (address prefix) or the network's security got weaker. Ordinary roaming between a
    venue's access points (same maker, same security) is not flagged. Android 10+ hides the gateway's own
    address, so the access point's address is what's compared.
- **Permissions:** ACCESS_WIFI_STATE and CHANGE_WIFI_STATE (automatic); location (already granted).
  If location is off, say so instead of scanning.
- The interception check sends one HTTPS request; nothing about the owner is included.

### 3. Close contacts

- **People screen → Close to me tab:** first name, surname (optional), who they are to you ("my wife"), greeting notes in the owner's
  words. Add, edit, delete. Stored encrypted alongside memory (separate list from met people).
- **Trigger:** the existing introduction phrases with a relationship or surname ("meet my wife Anna",
  "this is Anna my wife", "say hi to Keith, my neighbour", "this is Anna Smith") — CommandMatcher learns
  relation words ("my wife", "my neighbour", "my son"…), before or after the name.
- **Matching (owner's choice):** a close contact counts only when the introduction names the relationship
  ("my wife Anna", "Anna my wife", "Keith, my neighbour") or the contact's saved surname ("Anna Smith").
  A first name alone ("this is Anna") is a networking meeting as today, so a stranger with the same name
  never hears greetings built from private notes. A different surname or a company also means networking.
  Works whether or not "Conversations and recordings" is on; never records.
- **The greeting does not end the conversation** (unlike other handled commands), and close contacts work
  whether or not "Conversations and recordings" is on.
- **Greeting:** Claude writes one or two spoken sentences in the current persona's voice from the notes,
  fresh each time (affectionate teasing, never mean). The last few greetings per contact are kept
  (in memory, not saved) and passed in so it doesn't repeat itself within a day.
- **After:** a normal conversation; the notes stay in the system prompt for that conversation only.
  Nothing is saved when it ends.

### 4. Conversation starter

- **Settings → Conversation starters:** on/off switch (default off) and a list of lines the owner writes.
- **Voice:** "LiLi, show my starters" / "hide my starters".
- **Badge screen:** the idle avatar stays; the line curves around the top and sides of the circle on a dark band,
  shrinking to fit (owner, 2026-12-02: the badge's own white button covers the bottom, where it first sat); lines
  rotate every 30 s.
- **Hidden** during conversations, meetings, recordings, scans, the QR card and the timer, and while parked
  on the badge's own video.
- Composited on the phone: the avatar frame plus the band, then pushed like any frame.

### 5. Speaker timer

- **Start:** "LiLi, start a 20-minute timer" (any minutes 1–120), or the Timer button in the app
  (5, 10, 15, 20, 30, 45 or custom).
- **Badge screen:** a ring around the edge shrinking with time; minutes:seconds large in the middle.
  Green → amber at 5 min left → red at 1 min (timers of 10 min or less: 2 min and 30 s). At zero
  "Time's up" flashes, then the overrun counts in red ("+1:20").
- **Phone:** the same timer full screen (for the lectern); vibration at amber, red and zero.
- **Silent:** no speech while it runs. **The wake word is off while the timer runs**, so nothing in the talk
  can start a conversation (owner's choice: protect the talk).
- **Side button = pause / resume** (owner's request). Paused: ring and time freeze, the time blinks; the
  phone shows Paused. A press on the timer never parks the badge on its video.
- **Stop:** from the phone, or automatically 5 minutes after time's up. The screen updates once per second.
- Survives the phone screen locking (runs in the service, like recordings).

## Screen priority on the badge

One thing shows at a time: conversation/meeting > timer > QR card > scan radar > avatar (+ starter band) >
parked video. Starting a higher one covers a lower one. Scans keep running underneath (as tracker scans do
today) and the radar returns afterwards, with the spoken summary as usual; the QR card simply ends. While the
timer runs no conversation can start (wake word off), so it is never covered by one.

## Left to the builder

- Exact wording of spoken lines and labels, colours, fonts and layout details.
- The list of bait names and relation words, kept in one place each.
- The pinned site and key for the interception check (pick a stable, widely available site).
- Splitting into tasks; each feature must work and be device-checked on its own.
