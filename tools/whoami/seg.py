import json, numpy as np, soundfile as sf
from kokoro_onnx import Kokoro
k = Kokoro("/tmp/kk/kokoro-v1.0.int8.onnx", "/tmp/kk/voices-v1.0.bin")
lines = ["I'm a Microsoft MVP in Cyber Security!",
 "I'm on a never-ending quest to help others protect their realms against the dark shadows of cyber villains.",
 "I'm passionate about learning, and sharing my knowledge with others!",
 "Check out my QR code..."]
sr=24000; lead=np.zeros(int(0.4*sr)); out=[lead]; t=0.4; marks=[]
for i,l in enumerate(lines):
    s,_=k.create(l, voice="am_michael", speed=1.0, lang="en-us")
    # trim leading/trailing near-silence
    idx=np.where(np.abs(s)>0.01)[0]; s=s[max(idx[0]-200,0):idx[-1]+800]
    marks.append([round(t,3), round(t+len(s)/sr,3)]); out.append(s); t+=len(s)/sr
    gap=0.35 if i<len(lines)-1 else 0.0
    out.append(np.zeros(int(gap*sr))); t+=gap
a=np.concatenate(out).astype(np.float32); a=a/np.max(np.abs(a))*0.89
sf.write("intro_voice.wav", a, sr); json.dump({"marks":marks,"dur":len(a)/sr}, open("marks.json","w")); print(marks, len(a)/sr)
