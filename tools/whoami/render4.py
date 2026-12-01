"""v4 'who are you?' intro: photoreal masked netrunner (generated still) animated as 2.5D.
Slow push-in, breathing, rain, flickering bokeh, visor pulse and blink, voice-driven LED bars on the
respirator panel, HUD defense ring blocking red attack tracers, MVP badge flip and pin, QR finale.
usage: python render4.py <voice_name> [preview frame indices]
"""
import json, math, os, subprocess, sys
import numpy as np, soundfile as sf, qrcode
from PIL import Image, ImageDraw, ImageFilter, ImageFont, ImageEnhance
from coin import coin_frame

VOICE = sys.argv[1]
FPS, S, SS = 24, 480, 2
W = S * SS
URL = "https://www.simple-security.ca"
QR_HOLD = 6.0
os.makedirs("frames4", exist_ok=True); os.makedirs("out/v4", exist_ok=True)

m = json.load(open(f"voices/{VOICE}.json")); marks, vdur = m["marks"], m["dur"]
audio, sr = sf.read(f"voices/{VOICE}.wav")
if audio.ndim > 1: audio = audio.mean(axis=1)
total = vdur + QR_HOLD; nframes = int(total * FPS)
spf = sr // FPS
env = np.array([np.sqrt(np.mean(audio[i * spf:(i + 1) * spf] ** 2)) if len(audio[i * spf:(i + 1) * spf]) else 0 for i in range(nframes)])
env = np.clip(env / (np.percentile(env[env > 0], 95) + 1e-9), 0, 1)
sm = env.copy()
for i in range(1, nframes): sm[i] = max(env[i], sm[i - 1] * 0.6)

FONT = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"
def font(px): return ImageFont.truetype(FONT, int(px * SS))
def P(v): return v * SS
def ease(x): x = min(max(x, 0), 1); return x * x * (3 - 2 * x)
def back_out(x):
    x = min(max(x, 0), 1); c = 1.7; return 1 + (c + 1) * (x - 1) ** 3 + c * (x - 1) ** 2

qr = qrcode.QRCode(error_correction=qrcode.constants.ERROR_CORRECT_M, border=2, box_size=10)
qr.add_data(URL); qr.make(fit=True)
qr_img = qr.make_image(fill_color="black", back_color="white").convert("RGB")

# --- base still and derived layers (1024 px source) ---
BASE = Image.open("real_base.jpg").convert("RGB")
arr = np.array(BASE).astype(np.float32)
# visor: cyan pixels inside the face region
yy, xx = np.mgrid[0:1024, 0:1024]
vis = ((arr[..., 2] > 170) & (arr[..., 0] < 150) & (arr[..., 1] > 140) & (xx > 320) & (xx < 720) & (yy > 330) & (yy < 510)).astype(np.float32)
VISOR_M = Image.fromarray((vis * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(3))
VISOR_GLOW = Image.fromarray((vis * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(28))
BOKEH = [((125, 415), (255, 60, 140)), ((890, 410), (255, 60, 140)), ((125, 725), (255, 70, 130)), ((905, 740), (255, 70, 130)),
         ((255, 75), (255, 240, 200)), ((750, 75), (255, 240, 200))]
PANEL = (468, 598, 578, 692)   # respirator centre panel (source px)

def src_to_canvas(x, y, z, dx, dy):
    s = W / 1024 * z
    return (x - 512) * s + W / 2 + dx, (y - 512) * s + W / 2 + dy, s

SCAN = Image.new("RGBA", (S, S), (0, 0, 0, 0)); _sd = ImageDraw.Draw(SCAN)
for y in range(0, S, 3): _sd.line([0, y, S, y], fill=(0, 0, 0, 30))
VIGN = Image.new("L", (S, S), 0)
_v = np.clip((np.sqrt((np.mgrid[0:S, 0:S][1] - S / 2) ** 2 + (np.mgrid[0:S, 0:S][0] - S / 2) ** 2) / (S / 2) - 0.55) * 1.4, 0, 1)
VIGN = Image.fromarray((_v * 200).astype(np.uint8))

def scene(tt, i, mouth, zoom_extra):
    """Photo layer with lighting effects, returned at canvas size W."""
    src = arr.copy()
    # visor pulse and blink (visor dims briefly)
    p = (tt + 1.3) % 4.2; blink = 1 - abs((p - 0.09) / 0.09) if p < 0.18 else 0
    vpulse = 0.15 + 0.12 * math.sin(tt * 2.1) + 0.25 * mouth
    vm = np.array(VISOR_M).astype(np.float32)[..., None] / 255
    src = src * (1 - vm * 0.75 * blink) + vm * np.array([60, 220, 255]) * vpulse * (1 - blink)
    vg = np.array(VISOR_GLOW).astype(np.float32)[..., None] / 255
    src = src + vg * np.array([20, 120, 160]) * (0.6 + vpulse) * (1 - blink)
    img = Image.fromarray(np.clip(src, 0, 255).astype(np.uint8)).convert("RGBA")
    # bokeh flicker
    lay = Image.new("RGBA", (1024, 1024), (0, 0, 0, 0)); d = ImageDraw.Draw(lay)
    for k, ((x, y), col) in enumerate(BOKEH):
        fl = 0.5 + 0.5 * math.sin(tt * (1.7 + k * 0.6) + k * 2)
        if (int(tt * 9) + k * 3) % 23 == 0: fl = 0.0          # occasional neon stutter
        r = 70
        d.ellipse([x - r, y - r, x + r, y + r], fill=col + (int(90 * fl),))
    img.alpha_composite(lay.filter(ImageFilter.GaussianBlur(30)))
    # LED equalizer on the respirator panel
    led = Image.new("RGBA", (1024, 1024), (0, 0, 0, 0)); ld = ImageDraw.Draw(led)
    x0, y0, x1, y1 = PANEL; cyc = (y0 + y1) / 2
    nb = 7; bw = (x1 - x0) / nb
    for k in range(nb):
        h = (4 + 40 * mouth * (0.55 + 0.45 * math.sin(tt * 21 + k * 1.9)) * (1 - abs(k - 3) * 0.11))
        col = (int(255 - k * 32), int(40 + k * 30), int(190 + k * 9), 255)
        bx = x0 + bw * k + bw * 0.22
        ld.rounded_rectangle([bx, cyc - h, bx + bw * 0.56, cyc + h], radius=3, fill=col)
    img.alpha_composite(led.filter(ImageFilter.GaussianBlur(8)))
    img.alpha_composite(led.filter(ImageFilter.GaussianBlur(2)))
    img.alpha_composite(led)
    # camera: slow push-in, drift and breathing
    z = (1.0 + 0.10 * min(tt / total, 1)) * (1 + 0.004 * math.sin(tt * 1.6)) * zoom_extra
    dx = P(6) * math.sin(tt * 0.35); dy = P(4) * math.sin(tt * 0.27) - P(8) * min(tt / total, 1)
    s = W / 1024 * z
    big = img.resize((int(1024 * s), int(1024 * s)), Image.BICUBIC)
    canvas = Image.new("RGBA", (W, W), (0, 0, 0, 255))
    canvas.alpha_composite(big, (int(W / 2 + dx - 512 * s), int(W / 2 + dy - 512 * s)))
    return canvas, (z, dx, dy)

def rain(img, tt):
    lay = Image.new("RGBA", (W, W), (0, 0, 0, 0)); d = ImageDraw.Draw(lay)
    rng = np.random.default_rng(11)
    for k in range(90):
        x0 = rng.uniform(-W * 0.2, W); sp = rng.uniform(1000, 1600); L = rng.uniform(P(12), P(34)); near = rng.random() < 0.2
        y = (rng.uniform(0, W) + tt * P(sp / 2)) % (W + L) - L
        x = x0 + (y / W) * P(30)
        d.line([x, y, x + L * 0.12, y + L], fill=(200, 230, 255, int(rng.uniform(40, 90) * (1.6 if near else 1))), width=int(P(2 if near else 1)))
    img.alpha_composite(lay.filter(ImageFilter.GaussianBlur(0.8)))

def hud_defense(img, tt, strength, cx, cy):
    if strength <= 0: return
    lay = Image.new("RGBA", (W, W), (0, 0, 0, 0)); d = ImageDraw.Draw(lay)
    R = P(200)
    d.ellipse([cx - R, cy - R, cx + R, cy + R], outline=(120, 235, 255, int(230 * strength)), width=int(P(3)))
    for k in range(36):   # tick marks
        a = math.radians(k * 10 + tt * 20)
        r0, r1 = R - P(8 if k % 3 else 14), R
        d.line([cx + r0 * math.cos(a), cy + r0 * math.sin(a), cx + r1 * math.cos(a), cy + r1 * math.sin(a)], fill=(120, 235, 255, int(210 * strength)), width=int(P(2)))
    for k in range(7):    # red attack tracers stopping at the ring
        period = [1.2, 1.6, 2.0][k % 3]; u = ((tt / period) + k * 0.37) % 1
        a = math.radians(k * 51 + 20)
        start = W * 0.75; hit = R
        if u < 0.6:
            r = start + (hit - start) * (u / 0.6)
            x, y = cx + r * math.cos(a), cy + r * math.sin(a)
            tx, ty = cx + (r + P(40)) * math.cos(a), cy + (r + P(40)) * math.sin(a)
            d.line([tx, ty, x, y], fill=(255, 50, 70, int(255 * strength)), width=int(P(5)))
            d.ellipse([x - P(7), y - P(7), x + P(7), y + P(7)], fill=(255, 120, 120, int(255 * strength)))
        elif u < 0.85:
            b = (u - 0.6) / 0.25; x, y = cx + hit * math.cos(a), cy + hit * math.sin(a); rr = P(6 + 22 * b)
            d.ellipse([x - rr, y - rr, x + rr, y + rr], outline=(255, 240, 150, int(255 * (1 - b) * strength)), width=int(P(3)))
            ang = math.degrees(a)
            d.arc([cx - R - P(3), cy - R - P(3), cx + R + P(3), cy + R + P(3)], ang - 12, ang + 12, fill=(150, 245, 255, int(255 * (1 - b) * strength)), width=int(P(6)))
    img.alpha_composite(lay.filter(ImageFilter.GaussianBlur(P(4))))
    img.alpha_composite(lay)
    if strength > 0.5:
        dd = ImageDraw.Draw(img)
        dd.text((cx, P(84)), "INTRUSION BLOCKED", font=font(14), fill=(150, 245, 255, int(255 * strength)), anchor="mm")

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
    s1, s2, s3, s4 = marks
    mouth = sm[i] if tt < vdur else 0
    qr_t0 = s4[0] + 0.5
    q = ease((tt - qr_t0) / 0.9)
    img, (z, dx, dy) = scene(tt, i, mouth, 1.0)
    rain(img, tt)
    if q > 0:   # darken and blur the scene behind the QR
        bl = img.filter(ImageFilter.GaussianBlur(P(6) * q))
        img = Image.blend(img, bl, q)
        img.alpha_composite(Image.new("RGBA", (W, W), (5, 5, 15, int(150 * q))))

    # defense HUD during line 2
    if q == 0:
        st = ease((tt - s2[0] - 0.4) / 0.6) * (1 - ease((tt - s2[1] - 0.3) / 0.6))
        hud_defense(img, tt, st, W / 2, P(250))

    # coin: pop on "MVP", flip on "Cyber Security", pin to the hoodie chest
    dur1 = s1[1] - s1[0]
    t_pop = s1[0] + 0.30 * dur1; t_flip = s1[0] + 0.62 * dur1; t_pin0 = s1[1] + 0.45; t_pin1 = t_pin0 + 0.7
    px, py, sc = src_to_canvas(335, 860, z, dx, dy)
    if q == 0:
        if tt >= t_pin1:
            ph = (tt - t_pin1) % 4.0
            ang = 360 * ease((ph - 3.2) / 0.8) if ph > 3.2 else 0
            put_coin(img, px, py, P(62), ang, tt)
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
        elif s2[0] + 0.2 <= tt < s3[0] + 0.1: caption(img, "PROTECT YOUR REALM", ease((tt - s2[0] - 0.2) / 0.3))
        elif s3[0] + 0.1 <= tt < s4[0] + 0.3: caption(img, "LEARN  ·  SHARE", ease((tt - s3[0] - 0.1) / 0.3))

    if q > 0:
        side = int(P(262) * (0.4 + 0.6 * q)); cxq, cyq = W // 2, int(P(232))
        after = tt - (qr_t0 + 0.9)
        flash = (1.0 if int(after / 0.25) % 2 == 0 else 0.25) if 0 <= after < 1.5 else 0.55 + 0.45 * math.sin(tt * 4)
        pad = int(P(12) * q)
        ring = Image.new("RGBA", (W, W), (0, 0, 0, 0)); rr = side // 2 + pad + P(10)
        ImageDraw.Draw(ring).rounded_rectangle([cxq - rr, cyq - rr, cxq + rr, cyq + rr], radius=P(28), fill=(0, 220, 255, int(230 * flash * q)))
        img.alpha_composite(ring.filter(ImageFilter.GaussianBlur(P(12))))
        d = ImageDraw.Draw(img); half = side // 2 + pad
        d.rounded_rectangle([cxq - half, cyq - half, cxq + half, cyq + half], radius=P(18), fill=(255, 255, 255, 255))
        img.alpha_composite(qr_img.resize((side, side), Image.NEAREST).convert("RGBA"), (cxq - side // 2, cyq - side // 2))
        if q > 0.9:
            d.text((W / 2, P(410)), "simple-security.ca", font=font(24), fill=(120, 245, 255, int(255 * ease((q - 0.9) / 0.1))), anchor="mm")
        if q >= 1:
            put_coin(img, W / 2, P(48), P(62), (tt * 120) % 360, tt)

    out = img.convert("RGB").resize((S, S), Image.LANCZOS).convert("RGBA")
    if q < 1:
        out.alpha_composite(SCAN)
        out.alpha_composite(Image.merge("RGBA", (Image.new("L", (S, S), 0),) * 3 + (VIGN,)))
    # film grain
    g = np.random.default_rng(i).normal(0, 5, (S, S, 1))
    o = np.clip(np.array(out.convert("RGB")).astype(np.float32) + g * (1 - q), 0, 255).astype(np.uint8)
    if q < 0.5 and (i % 64) in (0, 1) and i > 10:
        rng = np.random.default_rng(i)
        for _ in range(4):
            y0 = int(rng.uniform(0, S - 30)); hgt = int(rng.uniform(6, 22)); sh = int(rng.uniform(-16, 16))
            o[y0:y0 + hgt] = np.roll(o[y0:y0 + hgt], sh, axis=1)
        o[..., 0] = np.roll(o[..., 0], 3, axis=1); o[..., 2] = np.roll(o[..., 2], -3, axis=1)
    return Image.fromarray(o)

if __name__ == "__main__":
    idx = [int(x) for x in sys.argv[2:]] or list(range(nframes))
    for i in idx: frame(i).save(f"frames4/f{i:05d}.png")
    if len(sys.argv) == 2:
        o = f"out/v4/whoami_intro_realistic_{VOICE}.mp4"
        subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-framerate", str(FPS), "-i", "frames4/f%05d.png", "-i", f"voices/{VOICE}.wav",
                        "-filter_complex", "[1:a]apad[a]", "-map", "0:v", "-map", "[a]", "-c:v", "libx264", "-preset", "veryfast", "-crf", "19",
                        "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "128k", "-t", f"{total:.2f}", "-movflags", "+faststart", o], check=True)
        print("wrote", o, total)
    else:
        print("previews", idx, nframes, marks)
