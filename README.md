# Badge Assistant (mvpbadge)

An Android app that turns a wearable Bluetooth screen badge (the ZRun / E87 badge) into a talking AI assistant powered by Claude. You talk to the badge, it answers through its own speaker and shows an animated character on its screen.

Design: [docs/design.md](docs/design.md). Badge protocol: [docs/zrun-protocol.md](docs/zrun-protocol.md).

## Features

### Talking to it
- **Two assistants:** LiLi and Leeroy, each with its own personality prompt and voice. Pick one in Settings and the badge face switches right away.
- **Wake words:** each assistant's name starts a conversation, detected on the phone without going online.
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

### Sound board
- 17 original synthesized sounds play on the badge speaker:
  - **Cyber:** access granted/denied, threat blocked, red alert, scan, firewall up and more.
  - **Ninja:** shuriken, katana, taiko, koto, shakuhachi, temple bell and more.

### Tracker scan
- **Passive Bluetooth scan:** listens for trackers (Apple Find My, Tile, Samsung SmartTag, Google Find My Device network) and other devices around you, without connecting to anything.
- **Radar:** while a scan runs, an animated radar replaces the avatar on the badge and on the phone, with one dot per device (amber trackers, blue other devices, red for a tracker heard for 10+ minutes).
- **Severity:** each device gets High / Medium / Low / Info with plain reasons. High: a device in pairing mode with no screen to confirm on (likely pairs with no PIN), or a tracker that has followed you 10+ minutes. Medium: a device in pairing mode that shows a confirmation or of unknown type, an LE device in pairing mode accepting connections, or any tracker away from its owner. Low: a fixed Bluetooth address that can be recognised place to place.
- **Proactive watch:** turn on "Watch for trackers in the background" in Settings to scan every few minutes even when the app is closed; a high-importance notification fires when a high- or medium-risk device appears, and tapping it opens the scan.
- **Scan logs for review:** each scan is saved as JSON in `Android/data/dev.badgeassistant/files/scans/` so severity rules can be set from real results.

### "Who are you?" intro
- **Videos:** a spoken intro as the owner (Microsoft MVP, Cyber Security), ending on a QR code for simple-security.ca. Versions: the shield character (v1), cyberpunk netrunner (v3, current), photorealistic (v4) and anime ninja (v5). Each has short clips sized for the badge. See [assets/whoami/README.md](assets/whoami/README.md).

### Under the hood
- **Badge protocol:** worked out from Bluetooth captures and documented in [docs/zrun-protocol.md](docs/zrun-protocol.md). It uses control commands and events, JieLi uploads and mic audio, and the speaker over Bluetooth audio.
- **API key:** the Claude API key is stored encrypted, with a settings screen to save or clear it.
- **Testing aids:** a fake badge and debug hooks for testing without the real one, plus USB dump scripts in `tools/badge-dump/`.

## Not done yet
- **Clip switching:** ZRun has no command to switch between stored clips, so that approach still needs re-testing.
- **Open decisions:** the assistants' personalities beyond name and voice, and whether conversations are remembered between sessions.
