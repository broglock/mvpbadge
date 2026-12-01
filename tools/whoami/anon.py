"""Anonymous voice-changer style. usage: python anon.py <name> <kokoro_voice> <speed> <ffmpeg_filter_chain>"""
import json, sys, subprocess, numpy as np, soundfile as sf
from kokoro_onnx import Kokoro
name, voice, speed, chain = sys.argv[1], sys.argv[2], float(sys.argv[3]), sys.argv[4]
k = Kokoro("/tmp/kk/kokoro-v1.0.int8.onnx", "/tmp/kk/voices-v1.0.bin")
lines = ["I'm a Microsoft MVP in Cyber Security.",
 "I'm on a never-ending quest to help others protect their realms against the dark shadows of cyber villains.",
 "I'm passionate about learning, and sharing my knowledge with others.",
 "Check out my QR code..."]
sr = 24000; out = [np.zeros(int(0.4 * sr))]; t = 0.4; marks = []
for i, l in enumerate(lines):
    s, _ = k.create(l, voice=voice, speed=speed, lang="en-us")
    idx = np.where(np.abs(s) > 0.01)[0]; s = s[max(idx[0] - 200, 0):idx[-1] + 800]
    marks.append([round(t, 3), round(t + len(s) / sr, 3)]); out.append(s); t += len(s) / sr
    out.append(np.zeros(int((0.5 if i < len(lines) - 1 else 1.0) * sr))); t += 0.5 if i < len(lines) - 1 else 1.0
a = np.concatenate(out).astype(np.float32); a = a / np.max(np.abs(a)) * 0.89
raw = f"voices/{name}_raw.wav"; sf.write(raw, a, sr)
subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", raw, "-af", chain, "-ar", "24000", "-ac", "1", f"voices/{name}.wav"], check=True)
json.dump({"marks": marks, "dur": len(a) / sr}, open(f"voices/{name}.json", "w")); print(name, round(len(a) / sr, 2))
