"""Renders a looping "skills cog" clip for the badge, after the cog on simple-security.ca.

A big navy cog (radial face #3a6198 -> #162746, white-to-steel rim, extruded edge) turns once per
loop with eight skill teeth whose labels stay upright; a steel rivet gear turns the other way at
twice the speed around the Microsoft MVP logo (owner-supplied assets/whoami/mvp_logo.png), and an
outer dashed ring counter-rotates. Output: 368x368 MJPEG AVI, seamless loop.

    pip install pillow      (ffmpeg on PATH)
    python tools/avatar/render_mvp_cog.py out.avi [--seconds 12] [--fps 8] [--q 12] [--preview sheet.png]
"""
import math
import os
import shutil
import subprocess
import sys
import tempfile

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
SIZE = 368
SS = 2                    # supersampling for smooth edges
W = SIZE * SS
CX, CY = W // 2, int(176 * SS)

SKILLS = [["Zero", "Trust"], ["SOAR"], ["CASB"], ["EDR"], ["ATT&CK"], ["CLOUD"], ["SecDevOps"], ["SIEM/XDR"]]
NAVY_DARK = (11, 23, 48)
EXTRUDE = (10, 36, 72)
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
    """A radial gradient image like the site's "face" gradient."""
    img = Image.new("RGB", (size, size))
    px = img.load()
    fx, fy, rmax = size * cx_frac, size * cy_frac, size * 0.8
    for y in range(size):
        for x in range(size):
            t = min(1.0, math.hypot(x - fx, y - fy) / rmax)
            a, b, u = (inner, mid, t / 0.55) if t < 0.55 else (mid, outer, (t - 0.55) / 0.45)
            px[x, y] = tuple(int(a[k] + (b[k] - a[k]) * u) for k in range(3))
    return img


def main():
    if len(sys.argv) < 2 or sys.argv[1].startswith("--"):
        print(__doc__)
        sys.exit(1)
    out = sys.argv[1]
    seconds, fps, q = arg("--seconds", 12), arg("--fps", 8), arg("--q", 12)
    n = seconds * fps

    r_tooth, r_body = 176 * SS, 146 * SS
    face_img = radial_fill(2 * r_tooth, (58, 97, 152), (37, 64, 106), (22, 39, 70))
    logo = Image.open(os.path.join(ROOT, "assets", "whoami", "mvp_logo.png")).convert("RGBA")
    logo_r = 58 * SS
    logo = logo.resize((2 * logo_r, 2 * logo_r), Image.LANCZOS)
    logo_mask = Image.new("L", logo.size, 0)
    ImageDraw.Draw(logo_mask).ellipse((0, 0, 2 * logo_r - 1, 2 * logo_r - 1), fill=255)
    label_font, small_font = font(17 * SS), font(15 * SS)

    tmp = tempfile.mkdtemp(prefix="mvpcog-")
    frames = []
    for f in range(n):
        t = f / n
        angle = 360 * t                     # big cog: one turn per loop
        mvp_angle = -2 * angle              # MVP gear: opposite, twice as fast
        ring_angle = -1.5 * angle           # outer ring; dash period 30 deg -> seamless

        im = Image.new("RGB", (W, W), NAVY_DARK)
        d = ImageDraw.Draw(im)
        # Background glow behind the cog.
        glow = Image.new("L", (W, W), 0)
        ImageDraw.Draw(glow).ellipse((CX - 200 * SS, CY - 200 * SS, CX + 200 * SS, CY + 200 * SS), fill=110)
        im.paste(Image.new("RGB", (W, W), (24, 64, 120)), (0, 0), glow.filter(ImageFilter.GaussianBlur(40 * SS)))
        d = ImageDraw.Draw(im)

        # Outer dashed ring.
        rr = 180 * SS
        for k in range(12):
            a0 = ring_angle + k * 30
            d.arc((CX - rr, CY - rr, CX + rr, CY + rr), a0, a0 + 16, fill=SOFT, width=3 * SS)

        # Big cog: extruded edge, then face with rim.
        cog = gear_points(r_tooth - 8 * SS, r_body - 8 * SS, 8, 11, angle, CX, CY)
        for k in range(7, 0, -1):
            d.polygon([(x, y + k * 2.2 * SS) for x, y in cog], fill=EXTRUDE)
        mask = Image.new("L", (W, W), 0)
        ImageDraw.Draw(mask).polygon(cog, fill=255)
        face_layer = Image.new("RGB", (W, W), NAVY_DARK)
        face_layer.paste(face_img.resize((2 * r_tooth, 2 * r_tooth)), (CX - r_tooth, CY - r_tooth))
        im.paste(face_layer, (0, 0), mask)
        d = ImageDraw.Draw(im)
        d.line(cog + [cog[0]], fill=(185, 203, 230), width=4 * SS)
        # Inner groove ring on the face.
        gr = 98 * SS
        d.ellipse((CX - gr, CY - gr, CX + gr, CY + gr), outline=(14, 38, 76), width=6 * SS)
        d.ellipse((CX - gr - 3 * SS, CY - gr - 3 * SS, CX + gr + 3 * SS, CY + gr + 3 * SS), outline=(80, 120, 180), width=SS)

        # Skill labels on the teeth, upright, travelling with the cog.
        for i, label in enumerate(SKILLS):
            a = math.radians(i * 45 + angle)
            r = (128 if len(label) > 1 else 132) * SS
            x, y = CX + r * math.sin(a), CY - r * math.cos(a)
            fnt = small_font if max(len(w) for w in label) > 7 else label_font
            for j, word in enumerate(label):
                dy = (j - (len(label) - 1) / 2) * 17 * SS
                d.text((x, y + dy), word, font=fnt, fill=LINE, anchor="mm", stroke_width=SS, stroke_fill=(16, 34, 66))

        # Steel MVP gear with rivets, turning the other way.
        mg = gear_points(84 * SS, 72 * SS, 10, 8, mvp_angle, CX, CY)
        d.polygon([(x, y + 4 * SS) for x, y in mg], fill=(10, 36, 72))
        d.polygon(mg, fill=(150, 170, 200), outline=STEEL_HI)
        d.ellipse((CX - 70 * SS, CY - 70 * SS, CX + 70 * SS, CY + 70 * SS), fill=(176, 194, 220))
        for k in range(10):
            a = math.radians(mvp_angle + k * 36 + 18)
            x, y = CX + 66 * SS * math.sin(a), CY - 66 * SS * math.cos(a)
            d.ellipse((x - 4 * SS, y - 4 * SS, x + 4 * SS, y + 4 * SS), fill=STEEL_LO, outline=STEEL_HI)
        d.ellipse((CX - 61 * SS, CY - 61 * SS, CX + 61 * SS, CY + 61 * SS), fill=(215, 233, 255))

        # The MVP logo itself stays upright.
        im.paste(logo.convert("RGB"), (CX - logo_r, CY - logo_r), logo_mask)

        frame = im.resize((SIZE, SIZE), Image.LANCZOS)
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
