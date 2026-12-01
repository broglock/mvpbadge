"""v5 'who are you?' intro: high-detail anime cyber ninja (generated still, original character) animated in 2.5D.
Character cut out with rembg (isnet-anime), background inpainted, separate parallax layers, energy aura,
mask flex driven by the voice, blinks and happy eyes, petals, speed-line bursts, defense ring, MVP badge, QR.
usage: python render5.py <voice_name> [preview frame indices]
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
os.makedirs("frames5", exist_ok=True); os.makedirs("out/v5", exist_ok=True)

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

# ---- layers (1024 px source) ----
FG = Image.open("ninja_fg.png").convert("RGBA")
BGI = Image.open("ninja_bg.jpg").convert("RGBA")
ALPHA = FG.getchannel("A")
AURA = ALPHA.filter(ImageFilter.MaxFilter(31)).filter(ImageFilter.GaussianBlur(26))
SKIN = (252, 214, 196)
LASH = (28, 22, 40)
EYES = [(378, 362, 487, 452), (578, 372, 688, 474)]
MASK_BAND = (355, 468, 700, 662)   # region that flexes with the voice

def fg_frame(tt, mouth, blink, happy):
    f = FG.copy()
    # mask flex: stretch the lower face band downward a little with the voice
    x0, y0, x1, y1 = MASK_BAND
    k = 1 + 0.045 * mouth
    band = f.crop((x0, y0, x1, y1))
    nb = band.resize((x1 - x0, int((y1 - y0) * k)), Image.BICUBIC).crop((0, 0, x1 - x0, y1 - y0))
    feather = Image.new("L", (x1 - x0, y1 - y0), 0)
    ImageDraw.Draw(feather).rounded_rectangle([12, 0, x1 - x0 - 12, y1 - y0 - 16], radius=40, fill=255)
    feather = feather.filter(ImageFilter.GaussianBlur(10))
    f.paste(nb, (x0, y0), Image.fromarray(np.minimum(np.array(feather), np.array(nb.getchannel("A")))))
    # subtle cloth sheen on the mask when talking
    if mouth > 0.05:
        sh = Image.new("RGBA", f.size, (0, 0, 0, 0))
        ImageDraw.Draw(sh).ellipse([470, 520, 600, 600], fill=(120, 140, 200, int(45 * mouth)))
        f.alpha_composite(sh.filter(ImageFilter.GaussianBlur(25)))
    d = ImageDraw.Draw(f)
    if blink > 0.5 or happy:
        for (ex0, ey0, ex1, ey1) in EYES:
            d.ellipse([ex0 - 4, ey0 - 2, ex1 + 4, ey1 + 6], fill=SKIN + (255,))
            cx = (ex0 + ex1) / 2; cy = (ey0 + ey1) / 2 + 8
            if happy:   # ^ ^
                d.line([ex0 + 10, cy + 18, cx, cy - 18, ex1 - 10, cy + 18], fill=LASH + (255,), width=9, joint="curve")
            else:       # closed lid
                d.arc([ex0 + 2, cy - 40, ex1 - 2, cy + 22], 20, 160, fill=LASH + (255,), width=9)
                d.line([ex1 - 12, cy + 12, ex1 + 6, cy + 2], fill=LASH + (255,), width=6)
    return f

def petals(lay, tt, seed, n, size, speed, alpha):
    d = ImageDraw.Draw(lay); rng = np.random.default_rng(seed)
    for k in range(n):
        x0 = rng.uniform(-W * 0.1, W * 1.1); sp = rng.uniform(0.6, 1.2) * speed; ph = rng.uniform(0, 1)
        y = ((ph + tt * sp / W * P(60)) % 1.2 - 0.1) * W
        x = x0 + P(30) * math.sin(tt * 1.3 + k) - (y / W) * P(60)
        a = tt * 2 + k; s = size * rng.uniform(0.7, 1.3)
        pts = [(x + s * math.cos(a + q) * (1 if q % 3.14 < 1 else 0.45), y + s * 0.6 * math.sin(a + q)) for q in np.linspace(0, 2 * math.pi, 10)]
        d.polygon(pts, fill=(255, 160, 195, alpha))

def speed_lines(img, strength, tt):
    if strength <= 0: return
    lay = Image.new("RGBA", (W, W), (0, 0, 0, 0)); d = ImageDraw.Draw(lay)
    rng = np.random.default_rng(int(tt * 12))
    for k in range(70):
        a = rng.uniform(0, 2 * math.pi); r0 = rng.uniform(0.55, 0.75) * W / 2; r1 = W * 0.75
        w = rng.uniform(P(2), P(7))
        d.line([W / 2 + r0 * math.cos(a), W / 2 + r0 * math.sin(a), W / 2 + r1 * math.cos(a), W / 2 + r1 * math.sin(a)], fill=(255, 255, 255, int(200 * strength)), width=int(w))
    img.alpha_composite(lay)

def hud_defense(img, tt, strength, cx, cy):
    if strength <= 0: return
    lay = Image.new("RGBA", (W, W), (0, 0, 0, 0)); d = ImageDraw.Draw(lay)
    R = P(205)
    d.ellipse([cx - R, cy - R, cx + R, cy + R], outline=(120, 235, 255, int(230 * strength)), width=int(P(4)))
    for k in range(7):
        period = [1.2, 1.6, 2.0][k % 3]; u = ((tt / period) + k * 0.37) % 1
        a = math.radians(k * 51 + 20); start = W * 0.75; hit = R
        if u < 0.6:
            r = start + (hit - start) * (u / 0.6)
            x, y = cx + r * math.cos(a), cy + r * math.sin(a)
            tx, ty = cx + (r + P(50)) * math.cos(a), cy + (r + P(50)) * math.sin(a)
            d.line([tx, ty, x, y], fill=(255, 50, 70, int(255 * strength)), width=int(P(5)))
            d.polygon([(x, y), (x + P(10) * math.cos(a + 0.4), y + P(10) * math.sin(a + 0.4)), (x + P(10) * math.cos(a - 0.4), y + P(10) * math.sin(a - 0.4))], fill=(255, 220, 220, int(255 * strength)))
        elif u < 0.85:
            b = (u - 0.6) / 0.25; x, y = cx + hit * math.cos(a), cy + hit * math.sin(a); rr = P(6 + 24 * b)
            for j in range(8):   # anime impact star burst
                aa = j / 8 * 2 * math.pi
                d.line([x, y, x + rr * math.cos(aa), y + rr * math.sin(aa)], fill=(255, 240, 150, int(255 * (1 - b) * strength)), width=int(P(3)))
    img.alpha_composite(lay.filter(ImageFilter.GaussianBlur(P(4))))
    img.alpha_composite(lay)

def caption(img, text, alpha):
    if alpha <= 0: return
    d = ImageDraw.Draw(img)
    d.text((W / 2, P(50)), text, font=font(24), fill=(255, 235, 90, int(255 * alpha)), anchor="mm",
           stroke_width=int(P(3)), stroke_fill=(40, 20, 60, int(255 * alpha)))

def put_coin(img, x, y, size_px, ang, t=0.0):
    c = coin_frame(ang, max(8, int(size_px)), t)
    img.alpha_composite(c, (int(x - c.width / 2), int(y - c.height / 2)))

def place(layer, z, dx, dy, canvas):
    s = W / 1024 * z
    big = layer.resize((int(1024 * s), int(1024 * s)), Image.BICUBIC)
    canvas.alpha_composite(big, (int(W / 2 + dx - 512 * s), int(W / 2 + dy - 512 * s)))
    return s

def frame(i):
    tt = i / FPS
    s1, s2, s3, s4 = marks
    mouth = sm[i] if tt < vdur else 0
    qr_t0 = s4[0] + 0.5
    q = ease((tt - qr_t0) / 0.9)
    dur1 = s1[1] - s1[0]
    t_pop = s1[0] + 0.30 * dur1; t_flip = s1[0] + 0.62 * dur1; t_pin0 = s1[1] + 0.45; t_pin1 = t_pin0 + 0.7

    p = (tt + 0.8) % 3.6; blink = 1 - abs((p - 0.08) / 0.08) if p < 0.16 else 0
    happy = s3[0] - 0.05 <= tt < s3[0] + 0.9
    # camera: push-in, drift, small shake on impacts
    prog = min(tt / total, 1)
    shake = 0
    for t_imp in (t_pop, qr_t0 + 0.9):
        if 0 <= tt - t_imp < 0.25: shake = P(6) * (1 - (tt - t_imp) / 0.25)
    sx = shake * math.sin(tt * 90); sy = shake * math.cos(tt * 70)
    z = 1.0 + 0.08 * prog
    dx = P(10) * math.sin(tt * 0.4) + sx; dy = P(6) * math.sin(tt * 0.3) - P(6) * prog + sy
    breath = 1 + 0.006 * math.sin(tt * 1.8)

    img = Image.new("RGBA", (W, W), (0, 0, 0, 255))
    place(BGI, 1.06 + 0.04 * prog, dx * 0.35 - P(4) * math.sin(tt * 0.2), dy * 0.35, img)
    back = Image.new("RGBA", (W, W), (0, 0, 0, 0)); petals(back, tt * 0.7, 3, 14, P(6), 0.7, 150)
    img.alpha_composite(back.filter(ImageFilter.GaussianBlur(P(2))))
    # aura behind the character
    pulse = 0.22 + 0.15 * math.sin(tt * 3) + 0.45 * mouth + (0.8 if t_pop <= tt < t_pop + 0.6 else 0)
    aura = Image.new("RGBA", (1024, 1024), (60, 220, 255, 0)); aura.putalpha(AURA.point(lambda v: int(min(255, v * min(pulse, 1.2)))))
    place(aura, z * breath * 1.02, dx, dy, img)
    fg = fg_frame(tt, mouth, blink, happy)
    s = place(fg, z * breath, dx, dy, img)
    front = Image.new("RGBA", (W, W), (0, 0, 0, 0)); petals(front, tt, 9, 7, P(11), 1.3, 220)
    img.alpha_composite(front.filter(ImageFilter.GaussianBlur(P(1.2))))

    if q > 0:
        img = Image.blend(img, img.filter(ImageFilter.GaussianBlur(P(6) * q)), q)
        img.alpha_composite(Image.new("RGBA", (W, W), (10, 5, 25, int(150 * q))))
    if q == 0:
        st = ease((tt - s2[0] - 0.4) / 0.6) * (1 - ease((tt - s2[1] - 0.3) / 0.6))
        hud_defense(img, tt, st, W / 2, P(250))
    # speed-line bursts
    speed_lines(img, max(0, 1 - (tt - t_pop) / 0.6) if tt >= t_pop else 0, tt)
    speed_lines(img, max(0, 1 - (tt - (qr_t0 + 0.9)) / 0.6) if tt >= qr_t0 + 0.9 else 0, tt)

    # MVP badge, pinned on the scarf (source 300, 840)
    px = (300 - 512) * s + W / 2 + dx; py = (840 - 512) * s + W / 2 + dy
    if q == 0:
        if tt >= t_pin1:
            ph = (tt - t_pin1) % 4.0
            put_coin(img, px, py, P(62), 360 * ease((ph - 3.2) / 0.8) if ph > 3.2 else 0, tt)
        elif tt >= t_pop:
            big = P(300)
            if tt < t_flip: size = big * back_out((tt - t_pop) / 0.35); ang = 0; x, y = W / 2, P(240)
            elif tt < t_pin0: size = big; ang = 180 * ease((tt - t_flip) / 0.45); x, y = W / 2, P(240)
            else:
                f = ease((tt - t_pin0) / (t_pin1 - t_pin0)); size = big + (P(62) - big) * f; ang = 180 + 180 * f
                x = W / 2 + (px - W / 2) * f; y = P(240) + (py - P(240)) * f
            put_coin(img, x, y, size, ang, tt)

    if tt < s4[0] + 0.3 and not (t_pop <= tt < t_pin1):
        if s1[0] <= tt < s2[0] + 0.2: caption(img, "CYBERSECURITY", 1)
        elif s2[0] + 0.2 <= tt < s3[0] + 0.1: caption(img, "PROTECT YOUR REALM!", ease((tt - s2[0] - 0.2) / 0.3))
        elif s3[0] + 0.1 <= tt < s4[0] + 0.3: caption(img, "LEARN  ·  SHARE", ease((tt - s3[0] - 0.1) / 0.3))

    if q > 0:
        side = int(P(262) * (0.4 + 0.6 * q)); cxq, cyq = W // 2, int(P(232))
        after = tt - (qr_t0 + 0.9)
        flash = (1.0 if int(after / 0.25) % 2 == 0 else 0.25) if 0 <= after < 1.5 else 0.55 + 0.45 * math.sin(tt * 4)
        pad = int(P(12) * q)
        ring = Image.new("RGBA", (W, W), (0, 0, 0, 0)); rr = side // 2 + pad + P(10)
        ImageDraw.Draw(ring).rounded_rectangle([cxq - rr, cyq - rr, cxq + rr, cyq + rr], radius=P(28), fill=(255, 120, 190, int(230 * flash * q)))
        img.alpha_composite(ring.filter(ImageFilter.GaussianBlur(P(12))))
        d = ImageDraw.Draw(img); half = side // 2 + pad
        d.rounded_rectangle([cxq - half, cyq - half, cxq + half, cyq + half], radius=P(18), fill=(255, 255, 255, 255))
        img.alpha_composite(qr_img.resize((side, side), Image.NEAREST).convert("RGBA"), (cxq - side // 2, cyq - side // 2))
        if q > 0.9:
            d.text((W / 2, P(410)), "simple-security.ca", font=font(24), fill=(255, 235, 90, int(255 * ease((q - 0.9) / 0.1))), anchor="mm",
                   stroke_width=int(P(2)), stroke_fill=(40, 20, 60, 255))
        if q >= 1:
            put_coin(img, W / 2, P(48), P(62), (tt * 120) % 360, tt)
    return img.convert("RGB").resize((S, S), Image.LANCZOS)

if __name__ == "__main__":
    idx = [int(x) for x in sys.argv[2:]] or list(range(nframes))
    for i in idx: frame(i).save(f"frames5/f{i:05d}.png")
    if len(sys.argv) == 2:
        o = f"out/v5/whoami_intro_anime_ninja_{VOICE}.mp4"
        subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-framerate", str(FPS), "-i", "frames5/f%05d.png", "-i", f"voices/{VOICE}.wav",
                        "-filter_complex", "[1:a]apad[a]", "-map", "0:v", "-map", "[a]", "-c:v", "libx264", "-preset", "veryfast", "-crf", "19",
                        "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "128k", "-t", f"{total:.2f}", "-movflags", "+faststart", o], check=True)
        print("wrote", o, total)
    else:
        print("previews", idx, nframes, marks)
