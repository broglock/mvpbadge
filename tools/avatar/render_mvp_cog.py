"""Renders a looping 3D "skills cog" clip for the badge, after the cog on simple-security.ca.

The cog turns about its vertical axis like a coin, in perspective, with a steel edge and lighting:
- front: navy cog (radial face #3a6198 -> #162746, white-to-steel rim) with the eight skill labels,
  a steel rivet gear and the owner's Microsoft MVP logo (assets/whoami/mvp_logo.png);
- back: the same cog with the owner's name and title on two lines (--name, --title).
The spin slows while a face points at the viewer so both can be read. Output: 368x368 MJPEG AVI,
seamless loop.

    pip install pillow      (ffmpeg on PATH)
    python tools/avatar/render_mvp_cog.py out.avi [--seconds 6] [--fps 8] [--q 20] [--preview sheet.png]
        [--name "David Broggy"] [--title "MVP Security"]
"""
import math
import os
import shutil
import subprocess
import sys
import tempfile

from PIL import Image, ImageDraw, ImageEnhance, ImageFilter, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
SIZE = 368
SS = 2                      # supersampling for smooth edges
W = SIZE * SS
CX, CY = W // 2, 172 * SS   # a little above centre: the badge draws its button at the bottom
F = 352 * SS                # face texture size (cog diameter)
THICK = 26 * SS             # cog thickness
LAYERS = 14                 # edge slices
CAM = 4.0 * F               # camera distance (perspective strength)

SKILLS = [["Zero", "Trust"], ["SOAR"], ["CASB"], ["EDR"], ["ATT&CK"], ["CLOUD"], ["SecDevOps"], ["SIEM/XDR"]]
NAVY_DARK = (11, 23, 48)
LINE = (238, 244, 255)
SOFT = (159, 195, 255)
STEEL_HI, STEEL_LO = (230, 238, 250), (110, 132, 168)


def arg(name, default):
    return type(default)(sys.argv[sys.argv.index(name) + 1]) if name in sys.argv else default


def font(size, bold=True):
    names = ("segoeuib.ttf", "arialbd.ttf", "DejaVuSans-Bold.ttf") if bold else ("segoeui.ttf", "arial.ttf", "DejaVuSans.ttf")
    for n in names:
        try:
            return ImageFont.truetype(n, size)
        except OSError:
            pass
    return ImageFont.load_default()


def gear_points(r_tooth, r_body, n, half_deg, offset_deg, cx, cy, steps=720):
    """Same tooth shape as the site's gearPath(): flat-topped teeth of +-half_deg."""
    pts, half, pitch, off = [], math.radians(half_deg), 2 * math.pi / n, math.radians(offset_deg)
    for i in range(steps):
        a = 2 * math.pi * i / steps
        rel = ((a - off) % pitch + pitch) % pitch
        r = r_tooth if min(rel, pitch - rel) <= half else r_body
        pts.append((cx + r * math.sin(a), cy - r * math.cos(a)))
    return pts


def radial_fill(size, inner, mid, outer, cx_frac=0.35, cy_frac=0.30):
    img = Image.new("RGB", (size, size))
    px = img.load()
    fx, fy, rmax = size * cx_frac, size * cy_frac, size * 0.8
    for y in range(size):
        for x in range(size):
            t = min(1.0, math.hypot(x - fx, y - fy) / rmax)
            a, b, u = (inner, mid, t / 0.55) if t < 0.55 else (mid, outer, (t - 0.55) / 0.45)
            px[x, y] = tuple(int(a[k] + (b[k] - a[k]) * u) for k in range(3))
    return img


# ---------- the two faces (flat textures, F x F, transparent outside the cog) ----------

def cog_outline():
    c = F / 2
    return gear_points(c - 2 * SS, c - 30 * SS, 8, 11, 0, c, c)


def cog_base():
    """Navy face with rim and groove; returns (RGBA texture, silhouette mask)."""
    c = F / 2
    pts = cog_outline()
    mask = Image.new("L", (F, F), 0)
    ImageDraw.Draw(mask).polygon(pts, fill=255)
    face = radial_fill(F // 4, (58, 97, 152), (37, 64, 106), (22, 39, 70)).resize((F, F), Image.BICUBIC).convert("RGBA")
    d = ImageDraw.Draw(face)
    d.line(pts + [pts[0]], fill=(185, 203, 230), width=4 * SS)
    gr = 96 * SS
    d.ellipse((c - gr, c - gr, c + gr, c + gr), outline=(14, 38, 76), width=6 * SS)
    d.ellipse((c - gr - 3 * SS, c - gr - 3 * SS, c + gr + 3 * SS, c + gr + 3 * SS), outline=(80, 120, 180), width=SS)
    face.putalpha(mask)
    return face, mask


def steel_gear(d, c, angle=0):
    mg = gear_points(84 * SS, 72 * SS, 10, 8, angle, c, c)
    d.polygon(mg, fill=(150, 170, 200), outline=STEEL_HI)
    d.ellipse((c - 70 * SS, c - 70 * SS, c + 70 * SS, c + 70 * SS), fill=(176, 194, 220))
    for k in range(10):
        a = math.radians(angle + k * 36 + 18)
        x, y = c + 66 * SS * math.sin(a), c - 66 * SS * math.cos(a)
        d.ellipse((x - 4 * SS, y - 4 * SS, x + 4 * SS, y + 4 * SS), fill=STEEL_LO, outline=STEEL_HI)
    d.ellipse((c - 61 * SS, c - 61 * SS, c + 61 * SS, c + 61 * SS), fill=(215, 233, 255))


def front_face():
    face, mask = cog_base()
    c = F / 2
    d = ImageDraw.Draw(face)
    label_font, small_font = font(17 * SS), font(15 * SS)
    for i, label in enumerate(SKILLS):
        a = math.radians(i * 45)
        r = (128 if len(label) > 1 else 132) * SS
        x, y = c + r * math.sin(a), c - r * math.cos(a)
        fnt = small_font if max(len(w) for w in label) > 7 else label_font
        for j, word in enumerate(label):
            dy = (j - (len(label) - 1) / 2) * 17 * SS
            d.text((x, y + dy), word, font=fnt, fill=LINE, anchor="mm", stroke_width=SS, stroke_fill=(16, 34, 66))
    steel_gear(d, c)
    logo_r = 58 * SS
    logo = Image.open(os.path.join(ROOT, "assets", "whoami", "mvp_logo.png")).convert("RGBA").resize((2 * logo_r, 2 * logo_r), Image.LANCZOS)
    lm = Image.new("L", logo.size, 0)
    ImageDraw.Draw(lm).ellipse((0, 0, 2 * logo_r - 1, 2 * logo_r - 1), fill=255)
    face.paste(logo.convert("RGB"), (int(c - logo_r), int(c - logo_r)), lm)
    face.putalpha(mask)
    return face, mask


def back_face(name, title):
    face, mask = cog_base()
    c = F / 2
    d = ImageDraw.Draw(face)
    # Steel plate behind the text, like the front's centre.
    r = 118 * SS
    d.ellipse((c - r, c - r, c + r, c + r), fill=(20, 44, 84), outline=(185, 203, 230), width=3 * SS)
    for k in range(16):
        a = math.radians(k * 22.5)
        x, y = c + (r + 14 * SS) * math.sin(a), c - (r + 14 * SS) * math.cos(a)
        d.ellipse((x - 4 * SS, y - 4 * SS, x + 4 * SS, y + 4 * SS), fill=STEEL_LO, outline=STEEL_HI)

    def fit(text, max_w, size):
        while size > 10:
            f = font(size * SS)
            if d.textlength(text, font=f) <= max_w:
                return f
            size -= 1
        return font(10 * SS)

    f1, f2 = fit(name, 2 * r - 30 * SS, 36), fit(title, 2 * r - 40 * SS, 30)
    d.text((c, c - 22 * SS), name, font=f1, fill=(255, 255, 255), anchor="mm")
    d.line((c - 80 * SS, c + 4 * SS, c + 80 * SS, c + 4 * SS), fill=(80, 200, 255), width=2 * SS)
    d.text((c, c + 30 * SS), title, font=f2, fill=(95, 212, 255), anchor="mm")
    face.putalpha(mask)
    return face, mask


# ---------- 3D projection ----------

def solve(a, b):
    """Gaussian elimination for the 8x8 perspective system."""
    n = len(b)
    m = [row[:] + [b[i]] for i, row in enumerate(a)]
    for col in range(n):
        piv = max(range(col, n), key=lambda r: abs(m[r][col]))
        m[col], m[piv] = m[piv], m[col]
        for r in range(n):
            if r != col and m[r][col]:
                k = m[r][col] / m[col][col]
                m[r] = [x - k * y for x, y in zip(m[r], m[col])]
    return [m[i][n] / m[i][i] for i in range(n)]


def perspective_coeffs(screen, tex):
    """PIL PERSPECTIVE data mapping screen points to texture points."""
    a, b = [], []
    for (x, y), (u, v) in zip(screen, tex):
        a.append([x, y, 1, 0, 0, 0, -u * x, -u * y]); b.append(u)
        a.append([0, 0, 0, x, y, 1, -v * x, -v * y]); b.append(v)
    return solve(a, b)


def project(theta, x, y, z):
    xr = x * math.cos(theta) + z * math.sin(theta)
    zr = -x * math.sin(theta) + z * math.cos(theta)
    s = CAM / (CAM - zr)
    return CX + xr * s, CY + y * s


def place(tex, theta, z, mirror=False):
    """The flat texture at depth z, turned by theta about the vertical axis, on the canvas."""
    h = F / 2
    corners = [(-h, -h), (h, -h), (h, h), (-h, h)]
    screen = [project(theta, x, y, z) for x, y in corners]
    texpts = [((h - x) if mirror else (h + x), h + y) for x, y in corners]
    return tex.transform((W, W), Image.PERSPECTIVE, perspective_coeffs(screen, texpts), Image.BICUBIC)


def main():
    if len(sys.argv) < 2 or sys.argv[1].startswith("--"):
        print(__doc__)
        sys.exit(1)
    out = sys.argv[1]
    seconds, fps, q = arg("--seconds", 6), arg("--fps", 8), arg("--q", 20)
    name, title = arg("--name", "David Broggy"), arg("--title", "MVP Security")
    n = seconds * fps

    front, mask = front_face()
    back, _ = back_face(name, title)
    edge_tex = [Image.new("RGBA", (F, F), (0, 0, 0, 0)) for _ in range(LAYERS)]
    for k, et in enumerate(edge_tex):
        # Steel edge, lighter towards the middle of the thickness.
        u = 1 - abs(k / (LAYERS - 1) - 0.5) * 2
        col = tuple(int(lo + (hi - lo) * u) for lo, hi in zip((60, 80, 112), (150, 172, 204)))
        et.paste(Image.new("RGBA", (F, F), col + (255,)), (0, 0), mask)

    bg = Image.new("RGB", (W, W), NAVY_DARK)
    glow = Image.new("L", (W, W), 0)
    ImageDraw.Draw(glow).ellipse((CX - 200 * SS, CY - 200 * SS, CX + 200 * SS, CY + 200 * SS), fill=110)
    bg.paste(Image.new("RGB", (W, W), (24, 64, 120)), (0, 0), glow.filter(ImageFilter.GaussianBlur(40 * SS)))

    tmp = tempfile.mkdtemp(prefix="mvpcog-")
    frames = []
    for f in range(n):
        t = f / n
        # One turn per loop, slow while a face points at the viewer (t = 0 front, t = 0.5 back).
        theta = 2 * math.pi * t - 0.33 * math.sin(4 * math.pi * t)
        if abs(math.cos(theta)) < 0.04:  # never exactly edge-on (the projection degenerates)
            theta += 0.05
        c = math.cos(theta)

        im = bg.copy().convert("RGBA")
        # Dashed ring behind, turning slowly (seamless: 30 degree period).
        d = ImageDraw.Draw(im)
        rr = 184 * SS
        for k in range(12):
            a0 = -90 * t + k * 30
            d.arc((CX - rr, CY - rr, CX + rr, CY + rr), a0, a0 + 16, fill=SOFT + (255,), width=3 * SS)
        # Soft shadow under the cog, narrower when edge-on.
        sh = Image.new("L", (W, W), 0)
        sw = (40 + 120 * abs(c)) * SS
        ImageDraw.Draw(sh).ellipse((CX - sw, CY + 186 * SS, CX + sw, CY + 200 * SS), fill=120)
        im.paste(Image.new("RGBA", (W, W), (0, 0, 0, 255)), (0, 0), sh.filter(ImageFilter.GaussianBlur(8 * SS)))

        # Edge slices from the far side to the near side, then the facing side on top.
        zs = [THICK / 2 - THICK * k / (LAYERS - 1) for k in range(LAYERS)]
        order = list(range(LAYERS))
        if c > 0:
            order.reverse()  # front (z > 0) is nearer: draw the back slices first
        for k in order:
            im.alpha_composite(place(edge_tex[k], theta, zs[k]))
        if c > 0:
            face = place(front, theta, THICK / 2)
        else:
            face = place(back, theta, -THICK / 2, mirror=True)
        # Lighting: brighter when the face points at the viewer, with a glint passing over.
        light = 0.55 + 0.45 * abs(c)
        rgb = ImageEnhance.Brightness(face.convert("RGB")).enhance(light)
        lit = Image.merge("RGBA", (*rgb.split(), face.getchannel("A")))
        im.alpha_composite(lit)
        glint = Image.new("L", (W, W), 0)
        gx = CX + (math.sin(theta) * 260) * SS
        ImageDraw.Draw(glint).polygon([(gx - 30 * SS, 0), (gx + 10 * SS, 0), (gx - 50 * SS, W), (gx - 90 * SS, W)], fill=70)
        glint = Image.composite(glint.filter(ImageFilter.GaussianBlur(14 * SS)), Image.new("L", (W, W), 0), face.getchannel("A"))
        im.paste(Image.new("RGBA", (W, W), (255, 255, 255, 255)), (0, 0), glint)

        frame = im.convert("RGB").resize((SIZE, SIZE), Image.LANCZOS)
        frame.save(os.path.join(tmp, f"f{f:04d}.png"))
        frames.append(frame)

    ffmpeg = shutil.which("ffmpeg") or "ffmpeg"
    subprocess.run([ffmpeg, "-v", "error", "-y", "-framerate", str(fps), "-i", os.path.join(tmp, "f%04d.png"),
                    "-c:v", "mjpeg", "-q:v", str(q), "-pix_fmt", "yuvj420p", "-an", "-f", "avi", out], check=True)
    print(f"{out}: {os.path.getsize(out)} bytes, {n} frames, {seconds}s at {fps} fps, q {q}")
    if "--preview" in sys.argv:
        picks = frames[:: max(1, n // 8)][:8]
        sheet = Image.new("RGB", (4 * 184, 2 * 184))
        for i, im in enumerate(picks):
            sheet.paste(im.resize((184, 184)), ((i % 4) * 184, (i // 4) * 184))
        sheet.save(sys.argv[sys.argv.index("--preview") + 1])
    shutil.rmtree(tmp, ignore_errors=True)


if __name__ == "__main__":
    main()
