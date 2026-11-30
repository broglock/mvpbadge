"""Synthesizes the app's sound board (original sounds, made from scratch with numpy).

Two groups:
- cyber: access granted / denied, threat blocked, red alert, scan, glitch, data stream,
  firewall up, typing;
- ninja (Japanese style): shuriken, katana, taiko, smoke bomb, koto run (miyako-bushi scale),
  shakuhachi phrase, chakra charge, temple bell.
Writes 22.05 kHz mono 16-bit WAVs plus sounds.json to app/src/main/assets/sounds/, and
flip_whoosh.wav (for the 3D cog clip's sound test) to --extra-dir if given.

    pip install numpy
    python tools/sounds/make_sounds.py [--out app/src/main/assets/sounds] [--extra-dir DIR]
"""
import json
import os
import sys
import wave

import numpy as np

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
SR = 22050
rng = np.random.default_rng(87)


def t_axis(sec):
    return np.arange(int(SR * sec)) / SR


def env(n, attack=0.005, decay=None, release=0.05):
    """Attack, then exponential decay (time constant `decay` s) or flat, then release."""
    e = np.ones(n)
    a = max(1, int(SR * attack))
    e[:a] = np.linspace(0, 1, a)
    if decay:
        e[a:] *= np.exp(-np.arange(n - a) / (SR * decay))
    r = min(n, max(1, int(SR * release)))
    e[-r:] *= np.linspace(1, 0, r)
    return e


def sweep(f0, f1, sec, shape="sine", curve="exp"):
    t = t_axis(sec)
    f = f0 * (f1 / f0) ** (t / sec) if curve == "exp" else f0 + (f1 - f0) * t / sec
    ph = 2 * np.pi * np.cumsum(f) / SR
    if shape == "square":
        return np.sign(np.sin(ph)) * 0.6
    if shape == "saw":
        return 2 * ((ph / (2 * np.pi)) % 1) - 1
    return np.sin(ph)


def tone(f, sec, shape="sine"):
    return sweep(f, f, sec, shape)


def noise(sec):
    return rng.uniform(-1, 1, int(SR * sec))


def band(x, lo, hi):
    """FFT band-pass."""
    X = np.fft.rfft(x)
    f = np.fft.rfftfreq(len(x), 1 / SR)
    X[(f < lo) | (f > hi)] = 0
    return np.fft.irfft(X, len(x))


def moving_band(x, centers, width=0.6):
    """Band-pass whose centre follows `centers` (array, Hz), by overlap-added 2048-sample blocks."""
    n, hop = 2048, 512
    out = np.zeros(len(x) + n)
    win = np.hanning(n)
    xp = np.concatenate([x, np.zeros(n)])
    for s in range(0, len(x), hop):
        c = centers[min(s + n // 2, len(centers) - 1)]
        out[s:s + n] += band(xp[s:s + n] * win, c * (1 - width / 2), c * (1 + width / 2))
    return out[:len(x)] / 1.5


def pad(x, sec):
    return np.concatenate([x, np.zeros(int(SR * sec))])


def at(total_sec, *parts):
    """Mix (start_sec, signal) parts into one buffer."""
    out = np.zeros(int(SR * total_sec))
    for start, sig in parts:
        s = int(SR * start)
        e = min(len(out), s + len(sig))
        out[s:e] += sig[:e - s]
    return out


def echo(x, delay, gain, times=3):
    step = int(SR * delay)
    out = np.concatenate([x, np.zeros(step * times)])
    for k in range(1, times + 1):
        out[step * k:step * k + len(x)] += x * gain ** k
    return out


def norm(x, peak=0.89):
    m = np.max(np.abs(x))
    return x / m * peak if m else x


def pluck(f, sec, bright=0.5):
    """Karplus-Strong string (koto)."""
    n = int(SR * sec)
    p = max(2, int(SR / f))
    buf = rng.uniform(-1, 1, p)
    out = np.zeros(n)
    for i in range(n):
        out[i] = buf[i % p]
        buf[i % p] = 0.5 * (buf[i % p] + buf[(i + 1) % p]) * (0.996 if bright > 0.4 else 0.99)
    return out * env(n, 0.001, None, 0.05)


def bell(f0, sec, ratios=(1, 2.0, 2.76, 4.07, 5.43, 6.8), decay=2.0):
    t = t_axis(sec)
    x = sum(np.sin(2 * np.pi * f0 * r * t) * np.exp(-t * (1 + i * 0.9) / decay) / (1 + i * 0.6) for i, r in enumerate(ratios))
    return x * env(len(t), 0.002, None, 0.1)


# ---------------- cyber ----------------

def access_granted():
    a = tone(880, 0.16) * env(int(SR * 0.16), 0.003, 0.08)
    b = tone(1320, 0.4) * env(int(SR * 0.4), 0.003, 0.15)
    c = tone(1760, 0.5) * env(int(SR * 0.5), 0.003, 0.2) * 0.6
    return norm(at(0.8, (0, a), (0.12, b), (0.12, c)))


def access_denied():
    b = (tone(140, 0.28, "square") + 0.5 * tone(147, 0.28, "square")) * env(int(SR * 0.28), 0.005, None, 0.03)
    return norm(band(at(0.75, (0, b), (0.38, b)), 60, 3000))


def threat_blocked():
    zap = sweep(3000, 120, 0.35, "saw") * env(int(SR * 0.35), 0.001, 0.12)
    crack = band(noise(0.08), 2000, 9000) * env(int(SR * 0.08), 0.001, 0.02)
    shield = bell(660, 0.9, ratios=(1, 1.5, 2.01), decay=0.5) * 0.5
    return norm(at(1.0, (0, crack), (0, zap * 0.7), (0.12, shield)))


def red_alert():
    one = sweep(500, 1100, 0.45, "saw") * env(int(SR * 0.45), 0.01, None, 0.05)
    one = band(one, 200, 4000)
    return norm(at(1.5, (0, one), (0.5, one), (1.0, one)))


def scan():
    ping = tone(1500, 1.0) * env(int(SR * 1.0), 0.002, 0.25)
    sw = sweep(300, 2400, 1.2) * np.hanning(int(SR * 1.2)) * 0.35
    return norm(echo(at(1.3, (0, ping), (0.05, sw)), 0.22, 0.35))


def glitch():
    parts, t = [], 0.0
    while t < 0.9:
        d = rng.uniform(0.02, 0.07)
        kind = rng.integers(3)
        if kind == 0:
            s = band(noise(d), 500, 8000)
        elif kind == 1:
            s = tone(rng.uniform(200, 3000), d, "square")
        else:
            s = np.zeros(int(SR * d))
        s = np.round(s * 4) / 4  # bit crush
        parts.append((t, s * env(len(s), 0.001, None, 0.004)))
        t += d
    return norm(at(1.0, *parts))


def data_stream():
    parts = []
    for i in range(28):
        f = rng.choice([1200, 1600, 2000, 2400, 3200])
        s = tone(f, 0.03, "square") * env(int(SR * 0.03), 0.001, None, 0.005)
        parts.append((i * 0.045, s * 0.5))
    return norm(band(at(1.4, *parts), 300, 6000))


def firewall_up():
    t = t_axis(1.2)
    f = 110 * (8 ** (t / 1.2))
    ph = 2 * np.pi * np.cumsum(f) / SR
    x = np.sin(ph) + 0.5 * np.sin(2 * ph) + 0.25 * np.sin(3 * ph)
    x *= env(len(t), 0.05, None, 0.02) * (0.4 + 0.6 * t / 1.2)
    lock = bell(1760, 0.6, ratios=(1, 2.0), decay=0.25) * 0.6
    return norm(at(1.8, (0, x), (1.2, lock)))


def typing():
    parts, t = [], 0.0
    while t < 1.3:
        c = band(noise(0.02), 1500, 7000) * env(int(SR * 0.02), 0.0005, 0.004)
        parts.append((t, c * rng.uniform(0.5, 1)))
        t += rng.uniform(0.05, 0.13)
    return norm(at(1.4, *parts))


# ---------------- ninja (Japanese style) ----------------

def whoosh(sec=0.45, f0=300, f1=2500, peak_at=0.6):
    n = int(SR * sec)
    centers = f0 * (f1 / f0) ** np.linspace(0, 1, n)
    x = moving_band(noise(sec), centers, 0.8)
    t = np.linspace(0, 1, n)
    e = np.where(t < peak_at, t / peak_at, (1 - t) / (1 - peak_at)) ** 2
    return x * e


def shuriken():
    w = whoosh(0.4, 600, 4000)
    tink = bell(3200, 0.5, ratios=(1, 1.47, 2.09), decay=0.12) * 0.6
    return norm(at(0.9, (0, w), (0.25, w * 0.6), (0.52, tink)))


def katana():
    w = whoosh(0.25, 800, 5000, 0.8)
    shing = bell(2600, 1.4, ratios=(1, 1.19, 1.53, 2.31, 3.07), decay=0.6)
    scrape = band(noise(0.15), 4000, 10000) * env(int(SR * 0.15), 0.001, 0.05)
    return norm(at(1.7, (0, w), (0.2, scrape * 0.6), (0.2, shing * 0.7)))


def taiko():
    def hit(gain):
        t = t_axis(0.9)
        f = 50 + 70 * np.exp(-t * 18)
        body = np.sin(2 * np.pi * np.cumsum(f) / SR) * np.exp(-t * 4.5)
        skin = band(noise(0.06), 100, 1500) * env(int(SR * 0.06), 0.0005, 0.015)
        return at(0.9, (0, body), (0, skin * 0.5)) * gain
    return norm(at(1.8, (0, hit(1)), (0.42, hit(0.7)), (0.62, hit(1.0))))


def smoke_bomb():
    pop = band(noise(0.05), 200, 4000) * env(int(SR * 0.05), 0.0005, 0.01)
    n = int(SR * 0.9)
    poof = moving_band(noise(0.9), 1800 * (0.2 ** np.linspace(0, 1, n)), 1.0) * env(n, 0.01, 0.25)
    return norm(at(1.0, (0, pop), (0.02, poof)))


def koto():
    # Miyako-bushi (in) scale on E: E F A B C, rising run then a final chord-ish pair.
    notes = [329.6, 349.2, 440.0, 493.9, 523.3, 659.3, 698.5, 880.0]
    parts = [(i * 0.13, pluck(f, 1.2) * 0.8) for i, f in enumerate(notes)]
    parts.append((len(notes) * 0.13 + 0.05, pluck(659.3, 1.6)))
    parts.append((len(notes) * 0.13 + 0.06, pluck(493.9, 1.6) * 0.7))
    return norm(at(3.0, *parts))


def shakuhachi():
    def note(f0, f1, sec):
        t = t_axis(sec)
        f = np.linspace(f0, f1, len(t)) * (1 + 0.012 * np.sin(2 * np.pi * 5.5 * t) * np.clip(t / sec * 2 - 0.4, 0, 1))
        ph = 2 * np.pi * np.cumsum(f) / SR
        tonal = np.sin(ph) + 0.25 * np.sin(2 * ph) + 0.08 * np.sin(3 * ph)
        breath = band(noise(sec), f0 * 1.5, 6000) * 0.25
        e = env(len(t), 0.12, None, 0.25)
        return (tonal + breath) * e
    return norm(echo(at(3.2, (0, note(392, 440, 1.1)), (1.1, note(440, 440, 0.6)), (1.7, note(523, 494, 1.3))), 0.3, 0.25))


def chakra_charge():
    t = t_axis(1.8)
    f = 80 * (6 ** (t / 1.8))
    ph = 2 * np.pi * np.cumsum(f) / SR
    trem = 0.6 + 0.4 * np.sin(2 * np.pi * (4 + 14 * t / 1.8) * t)
    swirl = moving_band(noise(1.8), 200 * (12 ** (t / 1.8)), 0.5)
    x = (np.sin(ph) + 0.4 * np.sin(1.5 * ph)) * trem + swirl * 0.8
    burst = band(noise(0.3), 300, 8000) * env(int(SR * 0.3), 0.001, 0.08)
    return norm(at(2.2, (0, x * env(len(t), 0.2, None, 0.02) * (t / 1.8 + 0.2)), (1.8, burst)))


def temple_bell():
    return norm(bell(196, 3.5, ratios=(0.5, 1, 1.18, 1.52, 2.0, 2.74, 3.3), decay=1.6))


SOUNDS = [
    ("cyber", "access_granted", "Access granted", access_granted),
    ("cyber", "access_denied", "Access denied", access_denied),
    ("cyber", "threat_blocked", "Threat blocked", threat_blocked),
    ("cyber", "red_alert", "Red alert", red_alert),
    ("cyber", "scan", "Scanning", scan),
    ("cyber", "glitch", "Glitch", glitch),
    ("cyber", "data_stream", "Data stream", data_stream),
    ("cyber", "firewall_up", "Firewall up", firewall_up),
    ("cyber", "typing", "Hacker typing", typing),
    ("ninja", "shuriken", "Shuriken", shuriken),
    ("ninja", "katana", "Katana", katana),
    ("ninja", "taiko", "Taiko drums", taiko),
    ("ninja", "smoke_bomb", "Smoke bomb", smoke_bomb),
    ("ninja", "koto", "Koto", koto),
    ("ninja", "shakuhachi", "Shakuhachi", shakuhachi),
    ("ninja", "chakra_charge", "Chakra charge", chakra_charge),
    ("ninja", "temple_bell", "Temple bell", temple_bell),
]


def write_wav(path, x, sr=SR):
    x = np.clip(x, -1, 1)
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(sr)
        w.writeframes((x * 32767).astype("<i2").tobytes())


def flip_whoosh_track(seconds=6.0):
    """Whooshes timed to the 3D cog's edge-on moments (render_mvp_cog.py's spin profile)."""
    import math
    n = 2000
    ts = [i / n for i in range(n)]
    thetas = [2 * math.pi * t - 0.33 * math.sin(4 * math.pi * t) for t in ts]
    hits = [ts[i] * seconds for i in range(1, n) if math.floor(thetas[i - 1] / math.pi - 0.5) != math.floor(thetas[i] / math.pi - 0.5)]
    w = whoosh(0.5, 250, 3000, 0.5)
    return norm(at(seconds, *[(max(0, h - 0.25), w) for h in hits]), 0.8)


def main():
    out = sys.argv[sys.argv.index("--out") + 1] if "--out" in sys.argv else os.path.join(ROOT, "app", "src", "main", "assets", "sounds")
    os.makedirs(out, exist_ok=True)
    meta = []
    for group, sid, title, fn in SOUNDS:
        x = fn()
        write_wav(os.path.join(out, sid + ".wav"), x)
        meta.append({"id": sid, "title": title, "group": group, "file": sid + ".wav"})
        print(f"{sid:15s} {len(x) / SR:4.1f} s")
    with open(os.path.join(out, "sounds.json"), "w", encoding="utf-8", newline="") as f:
        json.dump(meta, f, indent=2)
        f.write("\n")
    if "--extra-dir" in sys.argv:
        d = sys.argv[sys.argv.index("--extra-dir") + 1]
        write_wav(os.path.join(d, "flip_whoosh.wav"), flip_whoosh_track())
        print("flip_whoosh.wav written")


if __name__ == "__main__":
    main()
