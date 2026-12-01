"""MVP badge as a flipping coin. Front = owner-supplied MVP logo, back = original 'Cybersecurity' face.

coin_frame(angle_deg, size_px) -> RGBA image of the coin at that flip angle (rotation about the vertical axis),
with edge thickness and a moving shine.
Run directly to write back face, a 4 s loop clip and a preview sheet.
"""
import math, os, subprocess
import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
FONT = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"
N = 554                      # face size, matches the supplied logo
C = N / 2
NAVY = (32, 59, 97)
RIM = (210, 210, 211)

def _circle_mask(n, inset=8):
    big = Image.new("L", (n * 4, n * 4), 0)
    ImageDraw.Draw(big).ellipse([inset, inset, n * 4 - inset, n * 4 - inset], fill=255)
    return big.resize((n, n), Image.LANCZOS)

def _arc_text(img, text, radius, center_deg, font, fill, outward=True, spacing=1.0):
    """Draw text along a circle. center_deg: 270 = top, 90 = bottom (PIL angles, y down)."""
    d = ImageDraw.Draw(img)
    widths = [font.getlength(ch) * spacing for ch in text]
    total = sum(widths)
    ang_total = math.degrees(total / radius)
    # top text runs clockwise, bottom text counter-clockwise so both read left to right
    direction = 1 if outward else -1
    a = center_deg - direction * ang_total / 2
    for ch, w in zip(text, widths):
        a_mid = a + direction * math.degrees((w / 2) / radius)
        x = C + radius * math.cos(math.radians(a_mid)); y = C + radius * math.sin(math.radians(a_mid))
        tile = Image.new("RGBA", (120, 120), (0, 0, 0, 0))
        ImageDraw.Draw(tile).text((60, 60), ch, font=font, fill=fill, anchor="mm")
        rot = -(a_mid + 90) if outward else -(a_mid - 90)
        tile = tile.rotate(rot, resample=Image.BICUBIC)
        img.alpha_composite(tile, (int(x - 60), int(y - 60)))
        a += direction * math.degrees(w / radius)

def make_back():
    img = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.ellipse([0, 0, N - 1, N - 1], fill=RIM)
    d.ellipse([11, 11, N - 12, N - 12], fill=NAVY)
    # inner disc: teal -> blue gradient like the front
    R = 178
    yy, xx = np.mgrid[0:N, 0:N]
    t = np.clip((xx - (C - R)) / (2 * R), 0, 1)[..., None]
    rr = np.sqrt((xx - C) ** 2 + (yy - C) ** 2) / R
    tt_ = np.clip(rr, 0, 1)[..., None]
    grad = (np.array([24, 90, 150]) * (1 - tt_) + np.array([8, 22, 52]) * tt_).astype(np.uint8)
    g = Image.fromarray(np.dstack([grad, np.full((N, N), 255, np.uint8)]), "RGBA")
    m = Image.new("L", (N, N), 0); ImageDraw.Draw(m).ellipse([C - R, C - R, C + R, C + R], fill=255)
    img.paste(g, (0, 0), m)
    # centre: white diamond echoing the front, with a shield and keyhole
    glow = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    ImageDraw.Draw(glow).ellipse([C - 80, C - 80, C + 80, C + 80], fill=(170, 240, 255, 150))
    img.alpha_composite(glow.filter(ImageFilter.GaussianBlur(26)))
    d = ImageDraw.Draw(img)
    s = 66
    d.polygon([(C, C - s), (C + s, C), (C, C + s), (C - s, C)], fill=(255, 255, 255, 255))
    sw, sh = 58, 68; top = C - sh / 2 - 2
    pts = [(C - sw / 2, top), (C + sw / 2, top), (C + sw / 2, top + sh * 0.45)]
    for i in range(1, 21):
        a = i / 20; pts.append((C + sw / 2 * (1 - a ** 1.6), top + sh * 0.45 + sh * 0.55 * math.sin(a * math.pi / 2)))
    for i in range(19, 0, -1):
        a = i / 20; pts.append((C - sw / 2 * (1 - a ** 1.6), top + sh * 0.45 + sh * 0.55 * math.sin(a * math.pi / 2)))
    pts.append((C - sw / 2, top + sh * 0.45))
    d.polygon(pts, fill=(13, 117, 186, 255))
    d.ellipse([C - 8, C - 15, C + 8, C + 1], fill=(255, 255, 255, 255))
    d.polygon([(C - 5, C - 2), (C + 5, C - 2), (C + 8, C + 20), (C - 8, C + 20)], fill=(255, 255, 255, 255))
    # arc text in the navy band
    _arc_text(img, "CYBERSECURITY", 222, 270, ImageFont.truetype(FONT, 46), (255, 255, 255, 255), outward=True, spacing=1.04)
    _arc_text(img, "simple-security.ca", 232, 90, ImageFont.truetype(FONT, 32), (150, 220, 255, 255), outward=False)
    for a in (205, 335):
        x = C + 222 * math.cos(math.radians(a)); y = C + 222 * math.sin(math.radians(a))
        _star(d, x, y, 9, (250, 200, 60, 255))
    img.putalpha(Image.fromarray(np.minimum(np.array(img.getchannel("A")), np.array(_circle_mask(N)))))
    return img

def _star(d, x, y, s, col):
    d.polygon([(x, y - s), (x + s * .3, y - s * .3), (x + s, y), (x + s * .3, y + s * .3),
               (x, y + s), (x - s * .3, y + s * .3), (x - s, y), (x - s * .3, y - s * .3)], fill=col)

FRONT = Image.open(os.path.join(HERE, "mvp_logo.png")).convert("RGBA")
_back_path = os.path.join(HERE, "mvp_coin_back.png")
BACK = Image.open(_back_path).convert("RGBA") if os.path.exists(_back_path) else None


# ---- live attack graph on the back face -------------------------------------------------
# attacker nodes on the outer ring fire red pulses inward; the defense ring at R_DEF blocks
# them with a flash; cyan pulses are internal traffic between defended nodes and the shield.
# All periods divide 4 s so a 4 s clip loops cleanly.
R_IN, R_DEF, R_OUT = 108, 136, 163
INNER = [(C + R_IN * math.cos(math.radians(a)), C + R_IN * math.sin(math.radians(a))) for a in range(-90, 270, 60)]
OUTER = [(C + R_OUT * math.cos(math.radians(a)), C + R_OUT * math.sin(math.radians(a))) for a in range(-68, 292, 45)]
ATTACKS = [(o, (o + (k % 2)) % 6 if True else 0, 1.0 + (k % 3) * 0.5 if False else [2.0, 4.0, 4 / 3][k % 3], k * 0.37) for k, o in enumerate(range(8))]
ATTACKS = [(k, [0, 1, 1, 2, 3, 4, 4, 5][k], [2.0, 4.0, 4 / 3][k % 3], (k * 0.53) % 1) for k in range(8)]

def _lerp(a, b, f): return (a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f)

def _glow_dot(d, x, y, r, col):
    for k, a in ((2.6, 40), (1.7, 90), (1.0, 255)):
        d.ellipse([x - r * k, y - r * k, x + r * k, y + r * k], fill=col[:3] + (a,))

def graph_overlay(t):
    lay = Image.new("RGBA", (N, N), (0, 0, 0, 0)); d = ImageDraw.Draw(lay)
    # defense ring
    d.ellipse([C - R_DEF, C - R_DEF, C + R_DEF, C + R_DEF], outline=(160, 240, 255, 110), width=2)
    # edges
    for i, p in enumerate(INNER):
        d.line([p, (C, C)], fill=(220, 250, 255, 90), width=2)
        d.line([p, INNER[(i + 1) % 6]], fill=(220, 250, 255, 90), width=2)
    for k, ti, _, _ in ATTACKS:
        d.line([OUTER[k], INNER[ti]], fill=(255, 90, 110, 120), width=2)
    # internal traffic (cyan): inner node -> shield, and around the ring
    for i, p in enumerate(INNER):
        f = ((t / 2.0) + i / 6) % 1
        x, y = _lerp(p, (C, C), f); _glow_dot(d, x, y, 3.2, (120, 240, 255))
        f2 = ((t / 4.0) * 2 + i / 6) % 1
        x, y = _lerp(p, INNER[(i + 1) % 6], f2); _glow_dot(d, x, y, 2.6, (180, 255, 255))
    # attacks (red): outer -> inner, blocked where the edge crosses the defense ring
    for k, ti, period, phase in ATTACKS:
        o, tgt = OUTER[k], INNER[ti]
        # fraction along the edge where it crosses R_DEF
        lo, hi = 0.0, 1.0
        for _ in range(20):
            mid = (lo + hi) / 2; mx, my = _lerp(o, tgt, mid)
            if math.hypot(mx - C, my - C) > R_DEF: lo = mid
            else: hi = mid
        fb = lo
        u = ((t / period) + phase) % 1
        travel = 0.55
        if u < travel:
            f = fb * (u / travel); x, y = _lerp(o, tgt, f)
            _glow_dot(d, x, y, 5.5, (255, 60, 80))
            tx, ty = _lerp(o, tgt, max(0, f - 0.12)); d.line([tx, ty, x, y], fill=(255, 90, 90, 160), width=3)
        elif u < travel + 0.25:
            b = (u - travel) / 0.25; x, y = _lerp(o, tgt, fb)
            r = 4 + 16 * b; a = int(255 * (1 - b))
            d.ellipse([x - r, y - r, x + r, y + r], outline=(255, 245, 160, a), width=4)
            d.arc([C - R_DEF - 2, C - R_DEF - 2, C + R_DEF + 2, C + R_DEF + 2],
                  math.degrees(math.atan2(y - C, x - C)) - 14, math.degrees(math.atan2(y - C, x - C)) + 14, fill=(120, 240, 255, a), width=6)
        # attacker node pulses red when it fires
        pr = 7 + 3 * max(0, 1 - u * 6)
        _glow_dot(d, o[0], o[1], pr, (255, 60, 70))
    for p in INNER:
        _glow_dot(d, p[0], p[1], 6, (110, 235, 255))
        d.ellipse([p[0] - 3, p[1] - 3, p[0] + 3, p[1] + 3], fill=(255, 255, 255, 255))
    # keep everything inside the inner disc
    mask = Image.new("L", (N, N), 0); ImageDraw.Draw(mask).ellipse([C - 176, C - 176, C + 176, C + 176], fill=255)
    lay.putalpha(Image.fromarray(np.minimum(np.array(lay.getchannel("A")), np.array(mask))))
    return lay

def back_face(t):
    global BACK
    if BACK is None: BACK = make_back(); BACK.save(_back_path)
    f = BACK.copy()
    g = graph_overlay(t)
    # graph sits under the centre diamond: composite, then re-stamp the diamond area from the base
    f.alpha_composite(g)
    centre = Image.new("L", (N, N), 0); ImageDraw.Draw(centre).polygon([(C, C - 68), (C + 68, C), (C, C + 68), (C - 68, C)], fill=255)
    f.paste(BACK, (0, 0), centre)
    return f

def coin_frame(angle_deg, size, t=0.0):
    """Coin rotated about its vertical axis. 0 = front, 180 = back."""
    global BACK
    if BACK is None: BACK = make_back(); BACK.save(_back_path)
    a = math.radians(angle_deg % 360)
    c = math.cos(a)
    face = FRONT if c >= 0 else back_face(t)
    w = max(2, int(size * abs(c)))
    out = Image.new("RGBA", (size + 40, size + 40), (0, 0, 0, 0))
    ox, oy = 20 + (size - w) // 2, 20
    # edge thickness: stacked darker discs offset sideways
    thick = int(size * 0.06 * abs(math.sin(a)))
    sgn = 1 if math.sin(a) * (1 if c >= 0 else -1) > 0 else -1
    edge = Image.new("RGBA", (w, size), (0, 0, 0, 0))
    ImageDraw.Draw(edge).ellipse([0, 0, w - 1, size - 1], fill=(150, 150, 155, 255))
    for i in range(thick, 0, -1):
        out.alpha_composite(edge, (ox - sgn * i, oy))
    f = face.resize((w, size), Image.LANCZOS)
    # shine sweep across the face, follows the angle
    sh = Image.new("L", (w, size), 0); sd = ImageDraw.Draw(sh)
    px = (0.5 + 0.9 * math.sin(a)) * w
    sd.polygon([(px - size * .18, 0), (px + size * .02, 0), (px - size * .08, size), (px - size * .28, size)], fill=70)
    sh = sh.filter(ImageFilter.GaussianBlur(size * 0.03))
    white = Image.new("RGBA", (w, size), (255, 255, 255, 0)); white.putalpha(sh)
    fa = f.getchannel("A")
    white.putalpha(Image.fromarray(np.minimum(np.array(sh), np.array(fa))))
    f.alpha_composite(white)
    out.alpha_composite(f, (ox, oy))
    return out

if __name__ == "__main__":
    BACK = make_back(); BACK.save(_back_path)
    os.makedirs("coinframes", exist_ok=True)
    S, FPS, secs = 480, 24, 4
    bg = Image.new("RGBA", (S, S), (6, 10, 26, 255))
    yy, xx = np.mgrid[0:S, 0:S]; r = np.sqrt((xx - S / 2) ** 2 + (yy - S / 2) ** 2) / (S / 2)
    t = np.clip(r, 0, 1)[..., None]
    bg = Image.fromarray(((np.array([24, 44, 92]) * (1 - t) + np.array([6, 10, 26]) * t)).astype(np.uint8)).convert("RGBA")
    n = FPS * secs
    for i in range(n):
        p = i / n
        # hold front, flip to back, hold back, flip to front (eased)
        if p < 0.2: ang = 0
        elif p < 0.4: ang = 180 * (0.5 - 0.5 * math.cos(math.pi * (p - 0.2) / 0.2))
        elif p < 0.7: ang = 180
        elif p < 0.9: ang = 180 + 180 * (0.5 - 0.5 * math.cos(math.pi * (p - 0.7) / 0.2))
        else: ang = 360
        fr = bg.copy()
        g = Image.new("RGBA", (S, S), (0, 0, 0, 0))
        ImageDraw.Draw(g).ellipse([60, 60, 420, 420], fill=(80, 200, 255, 70 + int(40 * math.sin(p * 2 * math.pi))))
        fr.alpha_composite(g.filter(ImageFilter.GaussianBlur(40)))
        cf = coin_frame(ang, 380, i / FPS)
        fr.alpha_composite(cf, ((S - cf.width) // 2, (S - cf.height) // 2 + int(6 * math.sin(p * 2 * math.pi))))
        fr.convert("RGB").save(f"coinframes/c{i:04d}.png")
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-framerate", str(FPS), "-i", "coinframes/c%04d.png",
                    "-c:v", "libx264", "-preset", "veryfast", "-crf", "20", "-pix_fmt", "yuv420p", "out/badge_mvp_coin_flip_4s.mp4"], check=True)
    print("coin done")
