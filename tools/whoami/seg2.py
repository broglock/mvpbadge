"""Voice options for the intro. usage: python seg2.py <name> <kokoro_voice> <speed> <semitones>"""
import json, sys, subprocess, numpy as np, soundfile as sf
from kokoro_onnx import Kokoro
name, voice, speed, semi = sys.argv[1], sys.argv[2], float(sys.argv[3]), float(sys.argv[4])
hype = len(sys.argv) > 5 and sys.argv[5] == "hype"
k = Kokoro("/tmp/kk/kokoro-v1.0.int8.onnx", "/tmp/kk/voices-v1.0.bin")
# blends: "af_heart:0.6+af_nicole:0.4"
if "+" in voice or ":" in voice:
    parts = [p.split(":") for p in voice.split("+")]
    style = sum(k.get_voice_style(n) * float(w) for n, w in parts)
    voice_arg = style
else:
    voice_arg = voice
lines = ["I'm a Microsoft MVP in Cyber Security!",
 "I'm on a never-ending quest to help others protect their realms against the dark shadows of cyber villains.",
 "I'm passionate about learning, and sharing my knowledge with others!",
 "Check out my QR code..."]
if hype:
    lines = ["I'm a Microsoft MVP in Cyber Security!",
             "I'm on a never-ending quest to help others protect their realms, against the dark shadows of cyber villains!",
             "I'm passionate about learning, and sharing my knowledge with others!",
             "Check out my QR code!"]
sr=24000; out=[np.zeros(int(0.4*sr))]; t=0.4; marks=[]
for i,l in enumerate(lines):
    s,_=k.create(l, voice=voice_arg, speed=speed, lang=("en-gb" if voice.startswith("b") else "en-us"))
    idx=np.where(np.abs(s)>0.01)[0]; s=s[max(idx[0]-200,0):idx[-1]+800]
    marks.append([round(t,3), round(t+len(s)/sr,3)]); out.append(s); t+=len(s)/sr
    if i<len(lines)-1: out.append(np.zeros(int(0.3*sr))); t+=0.3
a=np.concatenate(out).astype(np.float32); a=a/np.max(np.abs(a))*0.89
raw=f"voices/{name}_raw.wav"; sf.write(raw, a, sr)
dst=f"voices/{name}.wav"
if semi:
    subprocess.run(["ffmpeg","-y","-loglevel","error","-i",raw,"-af",f"rubberband=pitch={2**(semi/12):.4f}" + (",acompressor=threshold=-20dB:ratio=5:attack=3:release=60:makeup=6,alimiter=limit=0.95" if hype else ""),dst],check=True)
else:
    subprocess.run(["cp",raw,dst],check=True)
json.dump({"marks":marks,"dur":len(a)/sr}, open(f"voices/{name}.json","w")); print(name, round(len(a)/sr,2))
