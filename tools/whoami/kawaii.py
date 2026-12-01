"""Kawaii anime voice: Japanese female Kokoro voices speaking English.
mode 'kata' turns the English phonemes into Japanese-style syllables (katakana English).
usage: python kawaii.py <name> <voice or blend> <speed> <semitones> <kata|clear>"""
import json, re, sys, subprocess, numpy as np, soundfile as sf
from kokoro_onnx import Kokoro
name, voice, speed, semi, mode = sys.argv[1], sys.argv[2], float(sys.argv[3]), float(sys.argv[4]), sys.argv[5]
k = Kokoro("/tmp/kk/kokoro-v1.0.int8.onnx", "/tmp/kk/voices-v1.0.bin")
voice_arg = sum(k.get_voice_style(n) * float(w) for n, w in (p.split(":") for p in voice.split("+"))) if ":" in voice else voice
lines = ["I'm a Microsoft MVP in Cyber Security!",
 "I'm on a never-ending quest to help others protect their realms against the dark shadows of cyber villains!",
 "I'm passionate about learning, and sharing my knowledge with others!",
 "Check out my QR code!"]
VOW = set("aeiouɯ")
def kata(ph):
    ph = ph.replace("tʃ", "ʧ").replace("dʒ", "ʤ")
    for a, b in [("ð", "z"), ("θ", "s"), ("ɹ", "ɾ"), ("l", "ɾ"), ("v", "b"), ("æ", "a"), ("ʌ", "a"), ("ɑː", "aː"), ("əʊ", "oː"), ("eə", "eː"), ("ɪə", "iː"),
                 ("ɑ", "a"), ("ɔː", "oː"), ("ɔ", "o"), ("ɒ", "o"), ("ʊə", "ɯa"), ("ɚ", "aː"), ("ɜː", "aː"), ("ə", "a"), ("ɐ", "a"), ("ɪ", "i"),
                 ("oʊ", "oː"), ("eɪ", "eː"), ("uː", "ɯː"), ("ʊ", "ɯ"), ("ɛ", "e"), ("ᵻ", "i"), ("ɡ", "g")]:
        ph = ph.replace(a, b)
    out = []
    chars = list(ph)
    for i, c in enumerate(chars):
        out.append(c)
        if c != "ː" and (c.isalpha() and c not in VOW and c not in "nŋj" or c in "ʃʧʤʒɾ"):
            # next real char, skipping stress marks
            j = i + 1
            while j < len(chars) and chars[j] in "ˈˌ": j += 1
            nxt = chars[j] if j < len(chars) else " "
            if nxt not in VOW and nxt not in "ːj" and not (c == "ɾ" and nxt == "ɾ"):
                if c == "j": continue
                out.append("o" if c in "td" else "i" if c in "ʧʤ" else "ɯ")
    return "".join(out).replace("ŋ", "ŋ").replace("ɡ", "g")
sr = 24000; out = [np.zeros(int(0.35 * sr))]; t = 0.35; marks = []
for i, l in enumerate(lines):
    ph = k.tokenizer.phonemize(l, "en-gb" if mode == "kata" else "en-us")
    if mode == "kata": ph = kata(ph)
    print(ph)
    s, _ = k.create(ph, voice=voice_arg, speed=speed, is_phonemes=True)
    idx = np.where(np.abs(s) > 0.01)[0]; s = s[max(idx[0] - 200, 0):idx[-1] + 800]
    marks.append([round(t, 3), round(t + len(s) / sr, 3)]); out.append(s); t += len(s) / sr
    if i < len(lines) - 1: out.append(np.zeros(int(0.25 * sr))); t += 0.25
a = np.concatenate(out).astype(np.float32); a = a / np.max(np.abs(a)) * 0.89
raw = f"voices/{name}_raw.wav"; sf.write(raw, a, sr)
# pitch up WITHOUT formant preservation for a smaller, brighter, cuter timbre
subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", raw, "-af",
                f"rubberband=pitch={2 ** (semi / 12):.4f},acompressor=threshold=-20dB:ratio=3:makeup=4,alimiter=limit=0.95",
                f"voices/{name}.wav"], check=True)
json.dump({"marks": marks, "dur": len(a) / sr}, open(f"voices/{name}.json", "w")); print(name, round(len(a) / sr, 2))
