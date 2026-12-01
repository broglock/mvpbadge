"""Render the 'who are you?' badge intro: talking shield guardian, then the QR code.

Outputs (in ./out):
  whoami_intro.mp4   full video with voice (phone / fake badge / preview)
  frames are 480x480; everything important sits inside the inscribed circle
  so a round screen does not clip it.
"""
import json, math, os, subprocess, sys
import numpy as np, soundfile as sf, qrcode
from PIL import Image, ImageDraw, ImageFilter, ImageFont

FPS = 24
S = 480            # output size
SS = 2             # supersample
W = S * SS
URL = "https://www.simple-security.ca"
QR_HOLD = 6.0      # seconds the QR stays up after the voice ends
OUT = "out"
os.makedirs(OUT, exist_ok=True)
os.makedirs("frames", exist_ok=True)

m = json.load(open("marks.json"))
marks, vdur = m["marks"], m["dur"]
audio, sr = sf.read("intro_voice.wav")
total = vdur + QR_HOLD
nframes = int(total * FPS)

# mouth envelope from audio RMS, one value per frame, smoothed
spf = sr // FPS
env = np.zeros(nframes)
for i in range(nframes):
    seg = audio[i * spf:(i + 1) * spf]
    env[i] = np.sqrt(np.mean(seg ** 2)) if len(seg) else 0
env = env / (np.percentile(env[env > 0], 95) + 1e-9)
env = np.clip(env, 0, 1)
sm = np.copy(env)
for i in range(1, nframes):
    sm[i] = max(env[i], sm[i - 1] * 0.55)   # fast attack, quick release

FONT = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"
def font(px): return ImageFont.truetype(FONT, px * SS)

def ease(x): x = min(max(x, 0), 1); return x * x * (3 - 2 * x)
def P(v): return v * SS

# QR (fits inside the inscribed circle: side <= 0.70 * diameter incl. quiet zone)
qr = qrcode.QRCode(error_correction=qrcode.constants.ERROR_CORRECT_M, border=2, box_size=10)
qr.add_data(URL); qr.make(fit=True)
qr_img = qr.make_image(fill_color="black", back_color="white").convert("RGB")
qr_img.save(os.path.join(OUT, "qr_simple-security.png"))

MVP = Image.open("mvp_logo.png").convert("RGBA")

def paste_logo(img, x, y, r):
    r = int(r)
    if r < 2: return
    lg = MVP.resize((2 * r, 2 * r), Image.LANCZOS)
    sh = Image.new("RGBA", (W, W), (0, 0, 0, 0))
    ImageDraw.Draw(sh).ellipse([x - r, y - r + P(6), x + r, y + r + P(6)], fill=(0, 0, 0, 110))
    img.alpha_composite(sh.filter(ImageFilter.GaussianBlur(P(6))))
    img.alpha_composite(lg, (int(x - r), int(y - r)))

# static background: radial navy gradient
yy, xx = np.mgrid[0:W, 0:W]
r = np.sqrt((xx - W / 2) ** 2 + (yy - W / 2) ** 2) / (W / 2)
bg = np.zeros((W, W, 3))
c0, c1 = np.array([24, 44, 92]), np.array([6, 10, 26])
t = np.clip(r, 0, 1)[..., None]
bg = (c0 * (1 - t) + c1 * t).astype(np.uint8)
BG = Image.fromarray(bg)

def shield_poly(cx, cy, w, h):
    # heater shield: slightly arched top, straight sides to ~45%, curved to a point
    top = cy - h * 0.5; hw = w / 2; side_end = top + h * 0.45; tip = cy + h * 0.5
    pts = []
    for i in range(41):
        a = i / 40; x = cx - hw + w * a
        pts.append((x, top - math.sin(a * math.pi) * h * 0.035))
    pts.append((cx + hw, side_end))
    for i in range(1, 41):
        a = i / 40
        x = cx + hw * (1 - a ** 1.6); y = side_end + (tip - side_end) * math.sin(a * math.pi / 2)
        pts.append((x, y))
    for i in range(39, 0, -1):
        a = i / 40
        x = cx - hw * (1 - a ** 1.6); y = side_end + (tip - side_end) * math.sin(a * math.pi / 2)
        pts.append((x, y))
    pts.append((cx - hw, side_end))
    return pts

def blink_amount(tt):
    # blink every ~3.1 s, 0.16 s long
    p = (tt + 0.7) % 3.1
    return 1 - abs((p - 0.08) / 0.08) if p < 0.16 else 0

def shadows(d, tt, push):
    # small dark wisps with red eyes creeping in from the rim; "push" drives them back out
    for k in range(7):
        ang = k / 7 * 2 * math.pi + 0.25 * math.sin(tt * 0.6 + k)
        creep = (0.5 + 0.5 * math.sin(tt * 0.9 + k * 1.7)) * (1 - push)
        rad = (W / 2) * (0.93 - 0.13 * creep)
        x = W / 2 + rad * math.cos(ang); y = W / 2 + rad * math.sin(ang)
        s = P(34)
        d.ellipse([x - s, y - s, x + s, y + s], fill=(25, 5, 40, 230))
        d.ellipse([x - P(15), y - P(6), x - P(5), y + P(2)], fill=(255, 60, 90, 230))
        d.ellipse([x + P(5), y - P(6), x + P(15), y + P(2)], fill=(255, 60, 90, 230))

def sparkle(d, x, y, s, col):
    d.polygon([(x, y - s), (x + s * .25, y - s * .25), (x + s, y), (x + s * .25, y + s * .25),
               (x, y + s), (x - s * .25, y + s * .25), (x - s, y), (x - s * .25, y - s * .25)], fill=col)

def draw_guardian(img, tt, mouth, scale=1.0, cx=None, cy=None, banner=0.0):
    layer = Image.new("RGBA", (W, W), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    bob = math.sin(tt * 2.2) * P(5) + mouth * P(4)
    cx = cx if cx is not None else W / 2
    cy = (cy if cy is not None else P(250)) - bob
    w, h = P(250) * scale, P(290) * scale
    d.polygon(shield_poly(cx, cy + P(8) * scale, w, h), fill=(0, 0, 0, 90))  # drop shadow
    d.polygon(shield_poly(cx, cy, w + P(22) * scale, h + P(24) * scale), fill=(190, 225, 255, 255))
    d.polygon(shield_poly(cx, cy, w, h), fill=(31, 111, 235, 255))
    d.polygon(shield_poly(cx - P(18) * scale, cy - P(10) * scale, w * 0.55, h * 0.6), fill=(70, 145, 245, 255))
    # eyes
    ey = cy - P(40) * scale; ex = P(50) * scale
    bl = blink_amount(tt)
    look = math.sin(tt * 0.8) * P(6) * scale
    for sx in (-1, 1):
        x = cx + sx * ex
        eh = P(34) * scale * (1 - 0.92 * bl); ew = P(28) * scale
        d.ellipse([x - ew, ey - eh, x + ew, ey + eh], fill=(255, 255, 255, 255))
        if bl < 0.6:
            pr = P(14) * scale
            d.ellipse([x - pr + look, ey - pr + P(4) * scale, x + pr + look, ey + pr + P(4) * scale], fill=(12, 20, 45, 255))
            d.ellipse([x - pr * .3 + look + P(4) * scale, ey - pr * .2, x + pr * .3 + look + P(9) * scale, ey + pr * .45], fill=(255, 255, 255, 255))
        # brows
        d.line([x - ew, ey - P(46) * scale, x + ew, ey - P(50) * scale + sx * P(2) * scale], fill=(12, 20, 45, 255), width=int(P(7) * scale))
    # cheeks
    for sx in (-1, 1):
        x = cx + sx * P(88) * scale; y = cy + P(10) * scale
        d.ellipse([x - P(16) * scale, y - P(9) * scale, x + P(16) * scale, y + P(9) * scale], fill=(255, 120, 150, 110))
    # mouth
    my = cy + P(30) * scale
    mw = P(36 + 10 * mouth) * scale; mh = P(6 + 36 * mouth) * scale
    if mouth < 0.08:
        d.arc([cx - P(32) * scale, my - P(22) * scale, cx + P(32) * scale, my + P(12) * scale], 20, 160, fill=(12, 20, 45, 255), width=int(P(7) * scale))
    else:
        d.rounded_rectangle([cx - mw, my - mh * .4, cx + mw, my + mh], radius=int(min(mw, mh)), fill=(20, 12, 40, 255))
        if mh > P(16) * scale:
            d.ellipse([cx - mw * .55, my + mh * .35, cx + mw * .55, my + mh * .95], fill=(235, 90, 110, 255))
    img.alpha_composite(layer)
    # official MVP logo pinned on the lower right of the shield once it has landed
    if banner >= 1:
        paste_logo(img, cx + P(88) * scale, cy + P(98) * scale, P(50) * scale)
    return cx, cy

def caption(img, text, alpha):
    if alpha <= 0: return
    d = ImageDraw.Draw(img)
    f = font(22)
    d.text((W / 2, P(62)), text, font=f, fill=(170, 215, 255, int(255 * alpha)), anchor="mm")

def frame(i):
    tt = i / FPS
    img = BG.copy().convert("RGBA")
    s1, s2, s3, s4 = marks
    mouth = sm[i] if tt < vdur else 0

    # shadow push: strongest while describing the quest, then the guardian wins
    push = 0.15
    if tt >= s2[0]: push = 0.15 + 0.85 * ease((tt - s2[0]) / (s2[1] - s2[0]))
    glow = Image.new("RGBA", (W, W), (0, 0, 0, 0)); gd = ImageDraw.Draw(glow)
    gr = P(170) + P(60) * push + P(8) * math.sin(tt * 3)
    gd.ellipse([W / 2 - gr, P(250) - gr, W / 2 + gr, P(250) + gr], fill=(80, 200, 255, int(60 + 50 * push)))
    glow = glow.filter(ImageFilter.GaussianBlur(P(40)))
    img.alpha_composite(glow)
    sh = Image.new("RGBA", (W, W), (0, 0, 0, 0)); shadows(ImageDraw.Draw(sh), tt, push)
    img.alpha_composite(sh.filter(ImageFilter.GaussianBlur(P(3))))

    # QR transition starts mid "Check out my QR code..."
    qr_t0 = s4[0] + 0.6
    q = ease((tt - qr_t0) / 0.9)
    # MVP logo: pops up big as "MVP" is said, holds, then flies to its pin on the shield
    t_pop = s1[0] + 1.1; t_fly = t_pop + 1.4; t_land = t_fly + 0.6
    banner = 1 if tt >= t_land else 0
    scale = 1 - 0.62 * q
    gy = P(250) - P(150) * q
    if q < 1:
        gcx, gcy = draw_guardian(img, tt, mouth, scale=scale, cy=gy, banner=banner)
        if t_pop <= tt < t_land:
            if tt < t_fly:
                a = (tt - t_pop) / 0.3
                pop = 1.12 * ease(a) if a < 1 else 1 + 0.12 * max(0, 1 - (a - 1) * 3) + 0.03 * math.sin(tt * 6)
                paste_logo(img, W / 2, P(250), P(140) * pop)
            else:
                f = ease((tt - t_fly) / (t_land - t_fly))
                px, py = gcx + P(88) * scale, gcy + P(98) * scale
                paste_logo(img, W / 2 + (px - W / 2) * f, P(250) + (py - P(250)) * f, P(140) + (P(50) * scale - P(140)) * f)

    # sparkles while talking about learning and sharing
    if s3[0] <= tt < s4[0] + 0.6:
        d = ImageDraw.Draw(img)
        for k in range(6):
            a = tt * 1.4 + k / 6 * 2 * math.pi
            x = W / 2 + P(175) * math.cos(a); y = P(250) + P(165) * math.sin(a)
            tw = 0.5 + 0.5 * math.sin(tt * 6 + k)
            sparkle(d, x, y, P(8 + 8 * tw), (255, 225, 120, 230))

    # short labels near the top (inside the circle)
    if tt < s4[0] + 0.4:
        if s1[0] + 0.3 <= tt < s2[0] + 0.3: caption(img, "CYBERSECURITY", ease((tt - s1[0] - 0.3) / 0.4))
        elif s2[0] + 0.3 <= tt < s3[0] + 0.2: caption(img, "PROTECT YOUR REALM", ease((tt - s2[0] - 0.3) / 0.4))
        elif s3[0] + 0.2 <= tt < s4[0] + 0.4: caption(img, "LEARN  ·  SHARE", ease((tt - s3[0] - 0.2) / 0.4))

    # QR card
    if q > 0:
        side = int(P(262) * (0.4 + 0.6 * q))
        cxq, cyq = W // 2, int(P(232))
        # pulsing / flashing border: 3 bright flashes as it lands, then a slow pulse
        after = tt - (qr_t0 + 0.9)
        if 0 <= after < 1.5:
            flash = 1.0 if int(after / 0.25) % 2 == 0 else 0.25
        else:
            flash = 0.55 + 0.45 * math.sin(tt * 4)
        pad = int(P(12) * q)
        ring = Image.new("RGBA", (W, W), (0, 0, 0, 0)); rd = ImageDraw.Draw(ring)
        rr = side // 2 + pad + P(10)
        rd.rounded_rectangle([cxq - rr, cyq - rr, cxq + rr, cyq + rr], radius=P(28), fill=(80, 210, 255, int(220 * flash * q)))
        img.alpha_composite(ring.filter(ImageFilter.GaussianBlur(P(12))))
        d = ImageDraw.Draw(img)
        half = side // 2 + pad
        d.rounded_rectangle([cxq - half, cyq - half, cxq + half, cyq + half], radius=P(18), fill=(255, 255, 255, 255))
        qi = qr_img.resize((side, side), Image.NEAREST).convert("RGBA")
        img.alpha_composite(qi, (cxq - side // 2, cyq - side // 2))
        if q > 0.9:
            d.text((W / 2, P(410)), "simple-security.ca", font=font(24), fill=(230, 240, 255, int(255 * ease((q - 0.9) / 0.1))), anchor="mm")

    return img.convert("RGB").resize((S, S), Image.LANCZOS)

if __name__ == "__main__":
    only = sys.argv[1:]  # optional frame indices for preview stills
    rng_frames = [int(x) for x in only] if only else range(nframes)
    for i in rng_frames:
        frame(i).save(f"frames/f{i:05d}.png")
    print("frames", len(list(rng_frames)), "total", nframes, "dur", total)
