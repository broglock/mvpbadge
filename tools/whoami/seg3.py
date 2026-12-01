"""Deadpan voice with a Russian-style accent (phoneme substitution on the English phonemes).
usage: python seg3.py <name> <kokoro_voice or blend a:0.6+b:0.4> <speed> <semitones>"""
import json, re, sys, subprocess, numpy as np, soundfile as sf
from kokoro_onnx import Kokoro
name, voice, speed, semi = sys.argv[1], sys.argv[2], float(sys.argv[3]), float(sys.argv[4])
k = Kokoro("/tmp/kk/kokoro-v1.0.int8.onnx", "/tmp/kk/voices-v1.0.bin")
if "+" in voice or ":" in voice:
    voice_arg = sum(k.get_voice_style(n) * float(w) for n, w in (p.split(":") for p in voice.split("+")))
else:
    voice_arg = voice
lines = ["I'm a Microsoft MVP in Cyber Security.",
 "I'm on a never-ending quest to help others protect their realms against the dark shadows of cyber villains.",
 "I'm passionate about learning, and sharing my knowledge with others.",
 "Check out my QR code..."]

def accent(ph):
    rules = [("ð", "z"), ("θ", "s"), ("ɜː", "ɛr"), ("ɚ", "ɛr"), ("ɹ", "r"), ("æ", "ɛ"), ("ʌ", "a"),
             ("ɑː", "a"), ("ɔː", "o"), ("əʊ", "o"), ("oʊ", "o"), ("ɪ", "i"), ("iː", "i"), ("uː", "u"),
             ("ʊ", "u"), ("ŋ", "ŋk"), ("h", "x"), ("w", "v")]
    for a, b in rules: ph = ph.replace(a, b)
    # final devoicing, as in Russian: z->s, d->t, v->f, b->p, ɡ->k at word end
    ph = re.sub(r"z(?=[\s.,!?…]|$)", "s", ph); ph = re.sub(r"d(?=[\s.,!?…]|$)", "t", ph)
    ph = re.sub(r"v(?=[\s.,!?…]|$)", "f", ph); ph = re.sub(r"ɡ(?=[\s.,!?…]|$)", "k", ph)
    return ph

sr = 24000; out = [np.zeros(int(0.4 * sr))]; t = 0.4; marks = []
for i, l in enumerate(lines):
    ph = accent(k.tokenizer.phonemize(l, "en-gb"))
    print(ph)
    s, _ = k.create(ph, voice=voice_arg, speed=speed, is_phonemes=True)
    idx = np.where(np.abs(s) > 0.01)[0]; s = s[max(idx[0] - 200, 0):idx[-1] + 800]
    marks.append([round(t, 3), round(t + len(s) / sr, 3)]); out.append(s); t += len(s) / sr
    if i < len(lines) - 1: out.append(np.zeros(int(0.4 * sr))); t += 0.4
a = np.concatenate(out).astype(np.float32); a = a / np.max(np.abs(a)) * 0.89
raw = f"voices/{name}_raw.wav"; sf.write(raw, a, sr)
subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", raw, "-af",
                f"rubberband=pitch={2 ** (semi / 12):.4f}:formant=preserved,acompressor=threshold=-22dB:ratio=3:attack=5:release=80:makeup=3,alimiter=limit=0.95",
                f"voices/{name}.wav"], check=True)
json.dump({"marks": marks, "dur": len(a) / sr}, open(f"voices/{name}.json", "w")); print(name, round(len(a) / sr, 2))
