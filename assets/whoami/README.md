# "Who are you?" intro assets

Played when the owner (or anyone) asks the badge "who are you?". The Conversation skips Claude and plays this instead.

| File | Use |
|---|---|
| `whoami_intro.mp4` | Full 22 s video with voice, 480x480, 24 fps. Fake badge screen in Phase 1; preview. |
| `whoami_voice.wav` | Voice track alone (24 kHz mono). For the real badge: played through the badge speaker while the talk clip loops. |
| `badge_whoami_talk_5s.mp4` | 5 s silent talking clip, within the badge's 3 to 5 s clip limit. |
| `badge_whoami_qr_4s.mp4` | 4 s QR clip with pulsing border. Shown after the voice ends. |
| `badge_whoami_qr_still.png` | QR still, fallback if clip switching is slow. |
| `qr_simple-security.png` | Bare QR code for https://www.simple-security.ca (error correction M). |

All frames keep content inside the inscribed circle, so a round screen does not clip the QR. The QR decodes at 240x240.

Timing (seconds, from `marks.json`): line 1 0.40 to 3.45, line 2 3.80 to 10.16, line 3 10.51 to 14.28, line 4 ("Check out my QR code...") 14.63 to 16.26. QR starts growing at 15.23 and is fully up at 16.13, flashes three times, then pulses until 22.25.

## Regenerating

Scripts are in `tools/whoami/`. Voice is Kokoro TTS (`kokoro-onnx`, voice `am_michael`), rendered with Pillow and ffmpeg.

```
pip install kokoro-onnx soundfile qrcode pillow numpy
# model files from github.com/thewh1teagle/kokoro-onnx releases (model-files-v1.0):
#   kokoro-v1.0.int8.onnx, voices-v1.0.bin  -> edit the paths at the top of seg.py
python seg.py      # writes intro_voice.wav and marks.json
python render.py   # writes frames/ and qr png
ffmpeg -framerate 24 -i frames/f%05d.png -i intro_voice.wav -filter_complex "[1:a]apad[a]" -map 0:v -map "[a]" -c:v libx264 -crf 20 -pix_fmt yuv420p -c:a aac -t 22.25 whoami_intro.mp4
```

Change the wording in `seg.py`, the voice with its `voice=` argument (e.g. `af_heart` for a female voice), and the URL in `render.py`.
