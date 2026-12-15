# Badge Assistant (mvpbadge)

An Android app that turns a wearable Bluetooth screen badge (the ZRun / E87 badge) into a talking AI assistant powered by Claude. You talk to the badge, it answers through its own speaker and shows an animated character on its screen.

Design: [docs/design.md](docs/design.md). Badge protocol: [docs/zrun-protocol.md](docs/zrun-protocol.md).

## Features

### Talking to it
- **Two assistants:** LiLi and Leeroy, each with its own personality prompt and voice. Pick one in Settings and the badge face switches right away.
- **Wake words:** each assistant's name starts a conversation, detected on the phone without going online. Mid-conversation, starting a line with the other name ("Leeroy, what do you think?") hands over, and the conversation so far carries on.
- **Replies from Claude:** streamed and spoken sentence by sentence, so the badge starts talking before the whole reply arrives.
- **Badge mic and speaker:** you speak into the badge's own mic, which on-device Whisper transcribes, and replies play through the badge speaker over Bluetooth audio. The phone boosts the mic level because the badge mic is quiet.
- **Ending a conversation:** say so, tap, or press the badge's side button.
- **Status on screen:** the badge shows "thinking" as soon as you stop talking.

### On the badge screen
- **Animated avatars:** a ninja for LiLi and a netrunner for Leeroy. The avatar mode is a choice in Settings.
- **The badge's own video:**
  - Choose one of 3 bundled clips in Settings, which replaces the badge's wallpaper. One is a cyber defender clip, and one is an MVP cog that turns in 3D with the owner's name on the back.
  - A side-button press parks the badge on that video until it is pressed again. While it's parked, a "Show avatar on badge" button brings the avatar back.
  - Large uploads work, and picking the clip already on the badge doesn't re-upload it.

### QR card
- **Settings → My card:** name, title, company, email and LinkedIn link (no phone number), with both codes previewed so you can test-scan them.
- **On the badge:** "LiLi, show my LinkedIn" or "show my card" puts a QR code on the badge for 60 seconds ("Scan away!"); the side button, "hide my card" or a new conversation takes it down. The LinkedIn code is small and scans from arm's length; the contact card holds more, so scan it closer.
- **Badge tools** on the main page has Show my card, Show my LinkedIn, Speaker timer and Scan Wi-Fi buttons for when talking is awkward.

### Speaker timer
- **Start:** "LiLi, start a 20-minute timer" (1–120 minutes), or Badge tools → Speaker timer (5, 10, 15, 20, 30, 45 or your own).
- **On the badge:** a ring around the edge shrinking with the time left, the minutes and seconds in the middle; green, amber at 5:00 left, red at 1:00 (2:00 and 0:30 for timers of 10 minutes or less), then "Time's up" and the overrun in red.
- **While it runs:** the side button pauses and resumes it; the wake word and the badge's talk control are off so nothing in your talk starts a conversation; the phone shows the timer large with Pause and Stop and vibrates at amber, red and zero. It stops itself 5 minutes after time's up.

### Conversation starters
- **Settings → Conversation starters:** write a few lines ("Ask me about Sentinel", "Microsoft MVP · Security") and switch it on (off by default), or say "show my starters" / "hide my starters".
- **On the badge:** the line curves around the top and sides of the idle avatar on a dark band (clear of the badge's own button at the bottom) and rotates every 30 seconds. It hides during conversations, meetings, recordings, scans, the QR card and the timer, and while the badge shows its own video.

### Sound board
- 17 original synthesized sounds play on the badge speaker:
  - **Cyber:** access granted/denied, threat blocked, red alert, scan, firewall up and more.
  - **Ninja:** shuriken, katana, taiko, koto, shakuhachi, temple bell and more.

### Meet people
- **Remember who you meet:** with **Settings > Conversations and recordings** on, say "LiLi, meet my friend John". The badge greets John (or, if you've met before, says how long it's been and follows up), then mostly listens.
- **Two mics, who said what:** the phone mic hears everyone and the badge mic hears mostly you, so the transcript is labelled You / John.
- **Ends and saves** when you say goodbye to John, press the side button, tap **Stop conversation** on the phone or in the notification, or after a long silence. Claude then writes John's note: company, role, what you talked about, follow-ups.
- **Same name, different person:** if you already know a John, the badge asks "Is this John from Contoso?".
- **Live on the phone:** the meeting screen shows the transcript as it comes in.
- **Tip:** after "LiLi", wait about a second once her rings flash before speaking: the badge mic's audio starts a moment after the rings. ("My friend John" still works if "Meet" gets clipped.)
- **Who said what:** live labels come from how loud each line is on the badge mic; unclear lines are labelled by Claude when it writes the note.

### Record talks
- "LiLi, start recording" records a talk or session on the phone mic (the badge keeps showing your avatar, and the phone vibrates instead of speaking). "LiLi, stop recording", the Stop button or the side button ends it.
- The audio is kept (AAC, about 14 MB an hour), transcribed as it goes, and Claude writes a title, key points and takeaways.

### People screen and recall
- **People** on the main page lists everyone you met (with notes and every conversation's full transcript) and your recordings (summary, transcript, playback). Edit, delete and copy are all there.
- **Ask the badge:** "what were the names of the last three people I talked to?", "tell me about John Smith" (how often and when you met, the note, each conversation), "what was this morning's talk about?". With more than one John she asks "John Smith or John Brady?". Memory is stored encrypted on the phone only; only text is sent to Claude.

### Close contacts
- **People → Close to me:** add the people close to you, with who they are to you ("my wife", "my neighbour") and a few words on how to greet them ("husband jokes, pickleball, compliment her perfect home").
- **Introduce them** with the relationship or surname: "LiLi, meet my wife Anna", "this is Keith, my neighbour", "this is Anna Smith". LiLi or Leeroy greets them in a sentence or two, fresh each time and in your notes' spirit (never read out), then it's a normal chat. A first name alone ("this is Anna") is treated as networking, so a stranger with the same name never gets the greeting. Someone introduced by relationship who isn't saved gets a normal chat, never a recorded meeting.
- **Nothing is recorded or saved** from these chats, and it works with "Conversations and recordings" off.

### Tracker scan
- **Passive Bluetooth scan:** listens for trackers (Apple Find My, Tile, Samsung SmartTag, Google Find My Device network) and other devices around you, without connecting to anything.
- **Radar:** while a scan runs, an animated radar replaces the avatar on the badge and on the phone, with one dot per device (amber trackers, blue other devices, red for a tracker heard for 10+ minutes).
- **Severity:** each device gets High / Medium / Low / Info with plain reasons. High: a device in pairing mode with no screen to confirm on (likely pairs with no PIN), or a tracker that has followed you 10+ minutes. Medium: a device in pairing mode that shows a confirmation or of unknown type, an LE device in pairing mode accepting connections, or any tracker away from its owner. Low: a fixed Bluetooth address that can be recognised place to place.
- **Proactive watch:** turn on "Watch for trackers in the background" in Settings to scan every few minutes even when the app is closed; a high-importance notification fires when a high- or medium-risk device appears, and tapping it opens the scan.
- **Scan logs for review:** each scan is saved as JSON in `Android/data/dev.badgeassistant/files/scans/` so severity rules can be set from real results.

### Wi-Fi radar
- **Start:** say "LiLi, scan Wi-Fi" (or "check the Wi-Fi"), or Badge tools → Scan Wi-Fi. About 30 seconds, with the radar on the badge, then a spoken summary in the same style as the tracker scan.
- **Your connection first:** whether the network you're on is open, a suspicious copy, or intercepting secure web traffic (one HTTPS connection to a well-known site; a sign-in page before you're online is reported as such, not as an attack), and whether its access point switched to other hardware or weaker security mid-scan.
- **Nearby networks:** High for a copy of a network with weaker security (likely evil twin) or one device posing as many networks with bait names (WiFi Pineapple style); Medium for open, WEP or WPA/TKIP networks, a network name also broadcast by a different maker's hardware, or bait-style names ("Free Conference WiFi"); Low for WPS. A venue's many identical access points, and a router's extra radios, are normal.
- **Details:** tap any network for its address, maker prefix, security, channel and signal; Copy or Copy all for investigation.

### "Who are you?" intro
- **Videos:** a spoken intro as the owner (Microsoft MVP, Cyber Security), ending on a QR code for simple-security.ca. Versions: the shield character (v1), cyberpunk netrunner (v3, current), photorealistic (v4) and anime ninja (v5). Each has short clips sized for the badge. See [assets/whoami/README.md](assets/whoami/README.md).

### Under the hood
- **Badge protocol:** worked out from Bluetooth captures and documented in [docs/zrun-protocol.md](docs/zrun-protocol.md). It uses control commands and events, JieLi uploads and mic audio, and the speaker over Bluetooth audio.
- **API key:** the Claude API key is stored encrypted, with a settings screen to save or clear it.
- **Testing aids:** a fake badge and debug hooks for testing without the real one, plus USB dump scripts in `tools/badge-dump/`.

## Not done yet
- **Clip switching:** ZRun has no command to switch between stored clips, so that approach still needs re-testing.
- **Open decisions:** the assistants' personalities beyond name and voice, and whether conversations are remembered between sessions.
