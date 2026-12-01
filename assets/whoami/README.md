# "Who are you?" intro assets

Played when the owner (or anyone) asks the badge "who are you?". The Conversation skips Claude and plays this instead.

| File | Use |
|---|---|
| `whoami_intro.mp4` | Full 22 s video with voice, 480x480, 24 fps. Fake badge screen in Phase 1; preview. |
| `whoami_voice.wav` | Voice track alone (24 kHz mono). For the real badge: played through the badge speaker while the talk clip loops. |
| `badge_whoami_talk_5s.mp4` | 5 s silent talking clip, within the badge's 3 to 5 s clip limit. |
| `badge_whoami_qr_4s.mp4` | 4 s QR clip with pulsing border. Shown after the voice ends. |
| `badge_whoami_qr_still.png` | QR still, fallback if clip switching is slow. |
| `mvp_logo.png` | Official Microsoft MVP logo (owner supplied), circle-masked. Pops up when "MVP" is said, then pins to the shield. |
| `qr_simple-security.png` | Bare QR code for https://www.simple-security.ca (error correction M). |

All frames keep content inside the inscribed circle, so a round screen does not clip the QR. The QR decodes at 240x240.

Timing (seconds, from `marks.json`): line 1 0.40 to 3.45, line 2 3.80 to 10.16, line 3 10.51 to 14.28, line 4 ("Check out my QR code...") 14.63 to 16.26. QR starts growing at 15.23 and is fully up at 16.13, flashes three times, then pulses until 22.25.

## Regenerating

Scripts are in `tools/whoami/`. Voice is Kokoro TTS (`kokoro-onnx`, voice `am_michael`), rendered with Pillow and ffmpeg. `render.py` expects `mvp_logo.png` beside it.

```
pip install kokoro-onnx soundfile qrcode pillow numpy
# model files from github.com/thewh1teagle/kokoro-onnx releases (model-files-v1.0):
#   kokoro-v1.0.int8.onnx, voices-v1.0.bin  -> edit the paths at the top of seg.py
python seg.py      # writes intro_voice.wav and marks.json
python render.py   # writes frames/ and qr png
ffmpeg -framerate 24 -i frames/f%05d.png -i intro_voice.wav -filter_complex "[1:a]apad[a]" -map 0:v -map "[a]" -c:v libx264 -crf 20 -pix_fmt yuv420p -c:a aac -t 22.25 whoami_intro.mp4
```

Change the wording in `seg.py`, the voice with its `voice=` argument (e.g. `af_heart` for a female voice), and the URL in `render.py`.

## v3: cyberpunk netrunner (current)

| File | Use |
|---|---|
| `v3/whoami_intro_cyberpunk_anime_hero.mp4` | Full 19.7 s intro, 480x480, with the `anime_hero` voice. |
| `v3/whoami_voice_anime_hero.wav` | Its voice track, for the real badge speaker. |
| `v3/badge_cyberpunk_talk_5s.mp4` | 5 s silent talking clip for the badge. |
| `v3/badge_cyberpunk_qr_4s.mp4` | 4 s QR clip, magenta pulse. |
| `v3/badge_mvp_coin_flip_4s.mp4` | 4 s seamless loop: MVP badge flips to its Cybersecurity back and returns. |
| `mvp_coin_back.png` | Static base of the back face (the live attack graph is drawn per frame by `coin.py`). |
| `voice_options/*.mp3` | The intro line in six voices: anime_hero, anime_girl, anime_jp_accent, epic_hero, british_narrator, upbeat. |

Character: hooded netrunner with a cyan visor (blinks, scan sweep) and a respirator whose LED bars follow the voice. Neon city, rain, scanlines, a short glitch every 2.7 s. The MVP badge pops up on "MVP", flips to the back on "Cyber Security", then pins to the chest and spins once every 4 s.

Back face: attacker nodes (red) on the outer ring send pulses inward; the defense ring blocks each one with a yellow flash; cyan pulses are internal traffic between the six defended nodes and the shield.

Regenerate: `python seg2.py <name> <kokoro_voice> <speed> <semitones>` writes `voices/<name>.wav/.json`; `python render3.py <name>` renders the video. `coin.py` needs `mvp_logo.png` beside it.

## v4: photorealistic (alternative)

| File | Use |
|---|---|
| `v4/whoami_intro_realistic_anon_whisper.mp4` | 31.2 s intro, anon_whisper voice. |
| `v4/badge_realistic_talk_5s.mp4`, `v4/badge_realistic_qr_4s.mp4` | Badge-length clips cut from it. |
| `v4/realistic_base_still.jpg` | The generated still (Flux-1 Schnell via the Cloudflare image tool). Not a real person. |

The still is animated in 2.5D: slow push-in, breathing, rain, flickering background lights, visor pulse and blink, LED bars on the respirator panel driven by the voice, a HUD defense ring that blocks red attack tracers during line 2, the MVP badge flip and pin, film grain, scanlines, short glitches, then the QR. Script: `tools/whoami/render4.py <voice>` (needs `real_base.jpg` beside it).

## Kawaii anime voices

`voice_options/kawaii_kata_a|b|c.mp3` use Kokoro's Japanese female voices reading English as Japanese-style syllables (e.g. "mai-ku-ra-so-fu-to"), pitched up 3 to 4 semitones without formant correction. `kawaii_clear.mp3` is the same voice with normal English pronunciation. Script: `tools/whoami/kawaii.py`.

## v5: anime cyber ninja (kawaii_clear voice)

Kept (owner pick, 2026-11-29), alongside the v3 cyberpunk anon_whisper video.

| File | Use |
|---|---|
| `v5/whoami_intro_anime_ninja_kawaii_clear.mp4` | 21.5 s intro, original anime cyber-ninja character, kawaii_clear voice. |
| `v5/badge_anime_ninja_talk_5s.mp4`, `v5/badge_anime_ninja_qr_4s.mp4` | Badge-length clips cut from it. |
| `v5/anime_ninja_base_still.jpg` | Generated still (Flux-1 Schnell). Original character, not an existing franchise character. |

Animation: character cut out with rembg (`isnet-anime` model) and the background inpainted, so the two move with separate parallax. Energy aura behind her pulses with the voice, the cloth mask flexes as she talks, she blinks and shows happy ^ ^ eyes on "I'm passionate", petals fall in front of and behind her, speed-line bursts and camera shake hit on "MVP" and when the QR lands. Script: `tools/whoami/render5.py <voice>` (needs `ninja_fg.png`, `ninja_bg.jpg` beside it).

Kept anime voices (owner pick, 2026-11-29): `kawaii_kata_b` and `kawaii_clear`. The other kawaii samples are still in `voice_options/` but are not in use.
