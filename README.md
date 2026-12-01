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

### "Who are you?" intro
- **Videos:** a spoken intro as the owner (Microsoft MVP, Cyber Security), ending on a QR code for simple-security.ca. Versions: the shield character (v1), cyberpunk netrunner (v3, current), photorealistic (v4) and anime ninja (v5). Each has short clips sized for the badge. See [assets/whoami/README.md](assets/whoami/README.md).

### Under the hood
- **Badge protocol:** worked out from Bluetooth captures and documented in [docs/zrun-protocol.md](docs/zrun-protocol.md). It uses control commands and events, JieLi uploads and mic audio, and the speaker over Bluetooth audio.
- **API key:** the Claude API key is stored encrypted, with a settings screen to save or clear it.
- **Testing aids:** a fake badge and debug hooks for testing without the real one, plus USB dump scripts in `tools/badge-dump/`.

## Not done yet
- **Clip switching:** ZRun has no command to switch between stored clips, so that approach still needs re-testing.
- **Open decisions:** the assistants' personalities beyond name and voice, and whether conversations are remembered between sessions.
