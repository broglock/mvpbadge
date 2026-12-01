"""v3 'who are you?' intro: cyberpunk netrunner (hood, visor, LED respirator), flipping MVP badge, QR finale.
usage: python render2.py <voice_name> [frame indices for preview]
reads voices/<voice_name>.wav + .json, writes frames3/ and out/v2/whoami_intro_<voice>.mp4
"""
import json, math, os, subprocess, sys
import numpy as np, soundfile as sf, qrcode
from PIL import Image, ImageDraw, ImageFilter, ImageFont
from coin import coin_frame

VOICE = sys.argv[1]
FPS, S, SS = 24, 480, 2
W = S * SS
URL = "https://www.simple-security.ca"
QR_HOLD = 6.0
os.makedirs("frames3", exist_ok=True); os.makedirs("out/v3", exist_ok=True)

m = json.load(open(f"voices/{VOICE}.json")); marks, vdur = m["marks"], m["dur"]
audio, sr = sf.read(f"voices/{VOICE}.wav")
if audio.ndim > 1: audio = audio.mean(axis=1)
total = vdur + QR_HOLD; nframes = int(total * FPS)
spf = sr // FPS
env = np.array([np.sqrt(np.mean(audio[i * spf:(i + 1) * spf] ** 2)) if len(audio[i * spf:(i + 1) * spf]) else 0 for i in range(nframes)])
env = np.clip(env / (np.percentile(env[env > 0], 95) + 1e-9), 0, 1)
sm = env.copy()
for i in range(1, nframes): sm[i] = max(env[i], sm[i - 1] * 0.55)

FONT = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"
def font(px): return ImageFont.truetype(FONT, int(px * SS))
def P(v): return v * SS
def ease(x): x = min(max(x, 0), 1); return x * x * (3 - 2 * x)
def back_out(x):
    x = min(max(x, 0), 1); c = 1.7; return 1 + (c + 1) * (x - 1) ** 3 + c * (x - 1) ** 2

qr = qrcode.QRCode(error_correction=qrcode.constants.ERROR_CORRECT_M, border=2, box_size=10)
qr.add_data(URL); qr.make(fit=True)
qr_img = qr.make_image(fill_color="black", back_color="white").convert("RGB")

# background: neon city at night
yy, xx = np.mgrid[0:W, 0:W]
ty = (yy / W)[..., None]
sky = np.array([45, 8, 75]) * (1 - ty) + np.array([12, 4, 30]) * ty
hz = np.exp(-((yy / W - 0.62) ** 2) / 0.004)[..., None]
sky = sky + hz * np.array([160, 30, 120])
BG = Image.fromarray(np.clip(sky, 0, 255).astype(np.uint8)).convert("RGBA")
_d = ImageDraw.Draw(BG); _rng = np.random.default_rng(5)
for layer, (col, top_min, top_max) in enumerate([((30, 10, 55, 255), 0.30, 0.55), ((14, 6, 28, 255), 0.42, 0.70)]):
    x = 0
    while x < W:
        bw = int(_rng.uniform(P(26), P(60))); top = int(W * _rng.uniform(top_min, top_max))
        _d.rectangle([x, top, x + bw, W], fill=col)
        if layer == 1:
            for wy in range(top + P(8), W, P(12)):
                for wx in range(x + P(5), x + bw - P(5), P(10)):
                    if _rng.random() < 0.28:
                        c = [(0, 240, 255), (255, 50, 200), (255, 210, 80)][int(_rng.integers(0, 3))]
                        _d.rectangle([wx, wy, wx + P(4), wy + P(5)], fill=c + (int(_rng.uniform(120, 230)),))
        x += bw + int(_rng.uniform(0, P(6)))
SCAN = Image.new("RGBA", (S, S), (0, 0, 0, 0))
_sd = ImageDraw.Draw(SCAN)
for y in range(0, S, 3): _sd.line([0, y, S, y], fill=(0, 0, 0, 38))

INK = (35, 25, 55, 255)
SKIN = (255, 226, 205, 255)
HAIR = (58, 104, 200, 255)
HAIR_DK = (30, 52, 120, 255)
HAIR_HI = (80, 200, 255, 255)

def bits(img, tt):
    lay = Image.new("RGBA", (W, W), (0, 0, 0, 0)); d = ImageDraw.Draw(lay)
    rng = np.random.default_rng(11)
    for k in range(70):
        x0 = rng.uniform(-W * 0.2, W); sp = rng.uniform(900, 1400); L = rng.uniform(P(14), P(30))
        y = (rng.uniform(0, W) + tt * P(sp / 2)) % (W + L) - L
        x = x0 + (y / W) * P(40)
        d.line([x, y, x + L * 0.15, y + L], fill=(170, 220, 255, int(rng.uniform(50, 110))), width=int(P(1)))
    img.alpha_composite(lay)

def villains(img, tt, push, show):
    if show <= 0: return
    lay = Image.new("RGBA", (W, W), (0, 0, 0, 0)); d = ImageDraw.Draw(lay)
    for k in range(6):
        ang = -math.pi / 2 + (k - 2.5) * 0.55 + (math.pi if k % 2 else 0)
        creep = (0.5 + 0.5 * math.sin(tt * 1.3 + k)) * (1 - push)
        rad = W * (0.56 - 0.12 * creep)
        x = W / 2 + rad * math.cos(ang); y = W / 2 + rad * math.sin(ang)
        gl = P(4) * math.sin(tt * 40 + k) if (int(tt * 7 + k) % 5 == 0) else 0   # glitch jitter
        s = P(46)
        d.polygon([(x - s + gl, y + s), (x - s * .7 + gl, y - s * .4), (x - s * .35, y - s * .9), (x, y - s * .6), (x + s * .35, y - s * .9), (x + s * .7 - gl, y - s * .4), (x + s - gl, y + s)], fill=(15, 5, 25, int(230 * show)), outline=(170, 60, 255, int(220 * show)), width=int(P(3)))
        for sx in (-1, 1):
            d.polygon([(x + sx * P(8), y - P(14)), (x + sx * P(24), y - P(20)), (x + sx * P(20), y - P(8))], fill=(255, 40, 80, int(255 * show)))
    img.alpha_composite(lay.filter(ImageFilter.GaussianBlur(P(1.5))))

def hex_barrier(img, cx, cy, strength):
    if strength <= 0: return
    lay = Image.new("RGBA", (W, W), (0, 0, 0, 0)); d = ImageDraw.Draw(lay)
    R = P(205); h = P(26)
    for row in range(-9, 10):
        for col in range(-9, 10):
            x = cx + col * h * 1.73 + (h * 0.87 if row % 2 else 0); y = cy + row * h * 1.5
            if (x - cx) ** 2 + (y - cy) ** 2 < R ** 2:
                pts = [(x + h * math.cos(math.radians(60 * i + 30)), y + h * math.sin(math.radians(60 * i + 30))) for i in range(6)]
                d.polygon(pts, outline=(120, 230, 255, int(160 * strength)), width=int(P(1.5)))
    d.ellipse([cx - R, cy - R, cx + R, cy + R], outline=(150, 240, 255, int(230 * strength)), width=int(P(4)))
    img.alpha_composite(lay)
    gl = Image.new("RGBA", (W, W), (0, 0, 0, 0))
    ImageDraw.Draw(gl).ellipse([cx - R, cy - R, cx + R, cy + R], outline=(80, 200, 255, int(200 * strength)), width=int(P(18)))
    img.alpha_composite(gl.filter(ImageFilter.GaussianBlur(P(10))))

def blink(tt):
    p = (tt + 1.1) % 3.4
    return 1 - abs((p - 0.07) / 0.07) if p < 0.14 else 0

def eye(d, x, y, sc, bl, sparkle, look):
    ew, eh = P(30) * sc, P(38) * sc * (1 - 0.95 * bl)
    if eh < P(4) * sc:
        d.arc([x - ew, y - P(8) * sc, x + ew, y + P(10) * sc], 200, 340, fill=INK, width=int(P(5) * sc)); return
    d.ellipse([x - ew, y - eh, x + ew, y + eh], fill=(255, 255, 255, 255))
    # iris: layered ellipses for a gradient
    iw, ih = ew * 0.82, eh * 0.9
    for k, col in enumerate([(20, 70, 160), (30, 120, 220), (60, 190, 245), (140, 235, 255)]):
        f = 1 - k * 0.0
        oy = k * P(4) * sc
        d.ellipse([x - iw + look, y - ih + oy, x + iw + look, y + ih], fill=col + (255,))
    d.ellipse([x - iw * .45 + look, y - ih * .5, x + iw * .45 + look, y + ih * .4], fill=(10, 20, 50, 255))
    # highlights
    if sparkle > 0.5:
        hx, hy, s = x - iw * .35 + look, y - ih * .45, P(12) * sc
        d.polygon([(hx, hy - s), (hx + s * .3, hy - s * .3), (hx + s, hy), (hx + s * .3, hy + s * .3), (hx, hy + s), (hx - s * .3, hy + s * .3), (hx - s, hy), (hx - s * .3, hy - s * .3)], fill=(255, 255, 255, 255))
    else:
        d.ellipse([x - iw * .7 + look, y - ih * .7, x - iw * .05 + look, y - ih * .05], fill=(255, 255, 255, 255))
    d.ellipse([x + iw * .2 + look, y + ih * .3, x + iw * .5 + look, y + ih * .6], fill=(255, 255, 255, 230))
    # lash line and outline
    d.arc([x - ew - P(3) * sc, y - eh - P(2) * sc, x + ew + P(3) * sc, y + eh], 195, 345, fill=INK, width=int(P(7) * sc))
    d.arc([x - ew, y - eh, x + ew, y + eh], 20, 160, fill=INK, width=int(P(2) * sc))

MAG = (255, 40, 180)
CYN = (0, 235, 255)

def hero(img, tt, mouth, sc, cx, cy, sparkle):
    bob = math.sin(tt * 2.0) * P(3) * sc
    cy = cy - bob
    def X(v): return cx + P(v) * sc
    def Y(v): return cy + P(v) * sc
    body = Image.new("RGBA", (W, W), (0, 0, 0, 0)); d = ImageDraw.Draw(body)
    neon = Image.new("RGBA", (W, W), (0, 0, 0, 0)); nd = ImageDraw.Draw(neon)
    lw = lambda v: max(1, int(P(v) * sc))
    # shoulders / jacket
    jacket = [(X(-175), Y(330)), (X(-160), Y(150)), (X(-95), Y(95)), (X(95), Y(95)), (X(160), Y(150)), (X(175), Y(330))]
    d.polygon(jacket, fill=(20, 18, 36, 255))
    for sx in (-1, 1):
        pad = [(X(sx * 95), Y(98)), (X(sx * 160), Y(150)), (X(sx * 168), Y(205)), (X(sx * 110), Y(170))]
        d.polygon(pad, fill=(34, 30, 58, 255))
        nd.line(pad + [pad[0]], fill=MAG + (255,), width=lw(3))
        nd.line([X(sx * 40), Y(150), X(sx * 40), Y(200), X(sx * 80), Y(240), X(sx * 80), Y(330)], fill=CYN + (220,), width=lw(3))
        nd.ellipse([X(sx * 40) - lw(5), Y(150) - lw(5), X(sx * 40) + lw(5), Y(150) + lw(5)], fill=CYN + (255,))
    # hood
    hood = [(X(-128), Y(120)), (X(-118), Y(10)), (X(-100), Y(-90)), (X(-60), Y(-160)), (X(0), Y(-182)), (X(60), Y(-160)), (X(100), Y(-90)), (X(118), Y(10)), (X(128), Y(120)), (X(60), Y(140)), (X(-60), Y(140))]
    d.polygon(hood, fill=(24, 22, 40, 255))
    nd.line(hood[:9], fill=MAG + (255,), width=lw(4), joint="curve")
    # face opening in shadow
    d.ellipse([X(-82), Y(-125), X(82), Y(110)], fill=(6, 6, 14, 255))
    nd.arc([X(-82), Y(-125), X(82), Y(110)], 190, 350, fill=CYN + (200,), width=lw(2))
    # jaw / lower face skin just visible
    d.polygon([(X(-58), Y(20)), (X(58), Y(20)), (X(40), Y(92)), (X(0), Y(106)), (X(-40), Y(92))], fill=(95, 72, 88, 255))
    # visor
    visor = [(X(-86), Y(-58)), (X(86), Y(-58)), (X(78), Y(-8)), (X(-78), Y(-8))]
    d.polygon(visor, fill=(10, 30, 45, 255))
    nd.polygon(visor, fill=CYN + (70,))
    nd.line(visor + [visor[0]], fill=CYN + (255,), width=lw(3))
    p = (tt + 0.9) % 3.6; bl = 1 - abs((p - 0.07) / 0.07) if p < 0.14 else 0
    look = math.sin(tt * 0.8) * P(5) * sc
    for sx in (-1, 1):
        ex = X(sx * 40) + look
        h = max(lw(2), P(12) * sc * (1 - 0.9 * bl))
        eye_poly = [(ex - P(24) * sc, Y(-33) - h * (0.2 if sx < 0 else 1)), (ex + P(24) * sc, Y(-33) - h * (1 if sx < 0 else 0.2)), (ex + P(20) * sc, Y(-33) + h * .6), (ex - P(20) * sc, Y(-33) + h * .6)]
        nd.polygon(eye_poly, fill=(220, 255, 255, 255))
    # sweeping scan line across the visor
    sxp = X(-80) + ((tt * 0.7) % 1) * P(160) * sc
    nd.line([sxp, Y(-56), sxp - P(6) * sc, Y(-10)], fill=(255, 255, 255, 160), width=lw(3))
    # respirator mask with LED equalizer driven by the voice
    mask = [(X(-50), Y(12)), (X(50), Y(12)), (X(44), Y(70)), (X(18), Y(90)), (X(-18), Y(90)), (X(-44), Y(70))]
    d.polygon(mask, fill=(36, 34, 56, 255))
    nd.line(mask + [mask[0]], fill=MAG + (230,), width=lw(2))
    for sx in (-1, 1):
        d.ellipse([X(sx * 64) - lw(14), Y(52) - lw(14), X(sx * 64) + lw(14), Y(52) + lw(14)], fill=(30, 28, 48, 255))
        nd.ellipse([X(sx * 64) - lw(14), Y(52) - lw(14), X(sx * 64) + lw(14), Y(52) + lw(14)], outline=CYN + (200,), width=lw(2))
        for k in range(3):
            nd.line([X(sx * 64) - lw(8), Y(46 + k * 6), X(sx * 64) + lw(8), Y(46 + k * 6)], fill=CYN + (150,), width=lw(1))
    for k in range(7):
        bx = X(-30 + k * 10)
        hgt = P(3 + 26 * mouth * (0.55 + 0.45 * math.sin(tt * 23 + k * 1.9)) * (1 - abs(k - 3) * 0.12)) * sc
        col = (int(255 - k * 30), int(40 + k * 32), int(180 + k * 10), 255)
        nd.rectangle([bx - lw(3), Y(50) - hgt / 2, bx + lw(3), Y(50) + hgt / 2], fill=col)
    # hood edge tech lights
    for k in range(5):
        a_ = math.radians(200 + k * 35)
        x = cx + P(105) * sc * math.cos(a_); y = Y(-20) + P(150) * sc * math.sin(a_)
        on = (int(tt * 4) + k) % 5 == 0
        nd.ellipse([x - lw(4), y - lw(4), x + lw(4), y + lw(4)], fill=(MAG if k % 2 else CYN) + (255 if on else 110,))
    img.alpha_composite(body)
    img.alpha_composite(neon.filter(ImageFilter.GaussianBlur(P(7) * sc)))
    img.alpha_composite(neon.filter(ImageFilter.GaussianBlur(P(2) * sc)))
    img.alpha_composite(neon)
    return X(-92), Y(185)

def caption(img, text, alpha):
    if alpha <= 0: return
    d = ImageDraw.Draw(img); f = font(22)
    d.text((W / 2 - P(2), P(52)), text, font=f, fill=(0, 235, 255, int(200 * alpha)), anchor="mm")
    d.text((W / 2 + P(2), P(52)), text, font=f, fill=(255, 40, 180, int(200 * alpha)), anchor="mm")
    d.text((W / 2, P(52)), text, font=f, fill=(255, 255, 255, int(255 * alpha)), anchor="mm")

def put_coin(img, x, y, size_px, ang, t=0.0):
    c = coin_frame(ang, max(8, int(size_px)), t)
    img.alpha_composite(c, (int(x - c.width / 2), int(y - c.height / 2)))

def frame(i):
    tt = i / FPS
    img = BG.copy()
    s1, s2, s3, s4 = marks
    mouth = sm[i] if tt < vdur else 0
    bits(img, tt)
    push = 0 if tt < s2[0] else ease((tt - (s2[0] + 0.6 * (s2[1] - s2[0]))) / 1.0)
    show = ease((tt - s2[0]) / 0.6) * (1 - ease((tt - s2[1] - 0.6) / 0.6))
    villains(img, tt, push, show)

    qr_t0 = s4[0] + 0.5
    q = ease((tt - qr_t0) / 0.9)
    sc = 0.92 - 0.55 * q
    hcy = P(250) - P(150) * q
    sparkle = 1 if s3[0] <= tt < s3[1] + 0.3 else 0
    # barrier flash while pushing villains back
    if s2[0] < tt < s2[1] + 0.8 and q == 0:
        hex_barrier(img, W / 2, P(240), ease((tt - (s2[0] + 0.55 * (s2[1] - s2[0]))) / 0.4) * (1 - ease((tt - s2[1] - 0.2) / 0.6)))

    # coin timeline: pop on "MVP", flip to back on "Cyber Security", pin to chest
    dur1 = s1[1] - s1[0]
    t_pop = s1[0] + 0.30 * dur1; t_flip = s1[0] + 0.62 * dur1; t_pin0 = s1[1] + 0.45; t_pin1 = t_pin0 + 0.7
    pin = None
    if q < 1:
        pin = hero(img, tt, mouth, sc, W / 2, hcy, sparkle)
        if tt >= t_pin1:
            # pinned: a quick full spin every 4 s shows the back face
            ph = (tt - t_pin1) % 4.0
            ang = 360 * ease((ph - 3.2) / 0.8) if ph > 3.2 else 0
            put_coin(img, pin[0], pin[1], P(58) * sc, ang, tt)
    if t_pop <= tt < t_pin1 and q == 0:
        big = P(300)
        if tt < t_flip:
            size = big * back_out((tt - t_pop) / 0.35); ang = 0; x, y = W / 2, P(240)
        elif tt < t_pin0:
            size = big; ang = 180 * ease((tt - t_flip) / 0.45); x, y = W / 2, P(240)
        else:
            f = ease((tt - t_pin0) / (t_pin1 - t_pin0))
            size = big + (P(58) - big) * f; ang = 180 + 180 * f
            x = W / 2 + (pin[0] - W / 2) * f; y = P(240) + (pin[1] - P(240)) * f
        put_coin(img, x, y, size, ang, tt)

    if s3[0] <= tt < s4[0] + 0.5:
        d = ImageDraw.Draw(img)
        for k in range(7):
            a = tt * 1.3 + k / 7 * 2 * math.pi
            x = W / 2 + P(185) * math.cos(a); y = P(235) + P(170) * math.sin(a)
            s = P(7 + 7 * (0.5 + 0.5 * math.sin(tt * 6 + k)))
            d.polygon([(x, y - s), (x + s * .3, y - s * .3), (x + s, y), (x + s * .3, y + s * .3), (x, y + s), (x - s * .3, y + s * .3), (x - s, y), (x - s * .3, y - s * .3)], fill=((255, 40, 180, 230) if k % 2 else (0, 235, 255, 230)))

    if tt < s4[0] + 0.3 and not (t_pop <= tt < t_pin1):
        if s1[0] <= tt < s2[0] + 0.2: caption(img, "CYBERSECURITY", 1)
        elif s2[0] + 0.2 <= tt < s3[0] + 0.1: caption(img, "PROTECT YOUR REALM", ease((tt - s2[0] - 0.2) / 0.3))
        elif s3[0] + 0.1 <= tt < s4[0] + 0.3: caption(img, "LEARN  ·  SHARE", ease((tt - s3[0] - 0.1) / 0.3))
    elif t_flip + 0.2 <= tt < t_pin0:
        pass

    if q > 0:
        side = int(P(262) * (0.4 + 0.6 * q)); cxq, cyq = W // 2, int(P(232))
        after = tt - (qr_t0 + 0.9)
        flash = (1.0 if int(after / 0.25) % 2 == 0 else 0.25) if 0 <= after < 1.5 else 0.55 + 0.45 * math.sin(tt * 4)
        pad = int(P(12) * q)
        ring = Image.new("RGBA", (W, W), (0, 0, 0, 0)); rr = side // 2 + pad + P(10)
        ImageDraw.Draw(ring).rounded_rectangle([cxq - rr, cyq - rr, cxq + rr, cyq + rr], radius=P(28), fill=(255, 40, 180, int(230 * flash * q)))
        img.alpha_composite(ring.filter(ImageFilter.GaussianBlur(P(12))))
        d = ImageDraw.Draw(img); half = side // 2 + pad
        d.rounded_rectangle([cxq - half, cyq - half, cxq + half, cyq + half], radius=P(18), fill=(255, 255, 255, 255))
        img.alpha_composite(qr_img.resize((side, side), Image.NEAREST).convert("RGBA"), (cxq - side // 2, cyq - side // 2))
        if q > 0.9:
            d.text((W / 2, P(410)), "simple-security.ca", font=font(24), fill=(120, 245, 255, int(255 * ease((q - 0.9) / 0.1))), anchor="mm")
        if q >= 1:   # small spinning badge above the QR
            put_coin(img, W / 2, P(48), P(62), (tt * 120) % 360, tt)
    out = img.convert("RGB").resize((S, S), Image.LANCZOS).convert("RGBA")
    out.alpha_composite(SCAN)
    out = out.convert("RGB")
    if q < 0.5 and (i % 64) in (0, 1, 2) and i > 10:   # brief glitch every ~2.7 s
        arr = np.array(out); rng = np.random.default_rng(i)
        for _ in range(5):
            y0 = int(rng.uniform(0, S - 30)); hgt = int(rng.uniform(6, 26)); sh = int(rng.uniform(-18, 18))
            arr[y0:y0 + hgt] = np.roll(arr[y0:y0 + hgt], sh, axis=1)
        arr[..., 0] = np.roll(arr[..., 0], 3, axis=1); arr[..., 2] = np.roll(arr[..., 2], -3, axis=1)
        out = Image.fromarray(arr)
    return out

if __name__ == "__main__":
    idx = [int(x) for x in sys.argv[2:]] or list(range(nframes))
    for i in idx: frame(i).save(f"frames3/f{i:05d}.png")
    if len(sys.argv) == 2:
        o = f"out/v3/whoami_intro_cyberpunk_{VOICE}.mp4"
        subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-framerate", str(FPS), "-i", "frames3/f%05d.png", "-i", f"voices/{VOICE}.wav",
                        "-filter_complex", "[1:a]apad[a]", "-map", "0:v", "-map", "[a]", "-c:v", "libx264", "-preset", "veryfast", "-crf", "20",
                        "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "128k", "-t", f"{total:.2f}", "-movflags", "+faststart", o], check=True)
        print("wrote", o, total)
    else:
        print("previews", idx, "nframes", nframes, marks)
