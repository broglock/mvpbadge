"""Renders a looping "cyber defender" action clip for the badge's own wallpaper slot.

Leeroy (the v4 hooded netrunner) or LiLi (the v5 anime ninja, --persona lili) holds a rotating shield ring while red attack tracers fly in from
the edges and are blocked with flashes; visor pulse, scanlines, short glitches, HUD text.
Output: MJPEG AVI 368x368 (the badge's video format, docs/zrun-protocol.md section 5), looping.

    pip install pillow      (ffmpeg on PATH)
    python tools/avatar/render_defender.py out.avi [--persona leeroy|lili] [--seconds 4] [--fps 12] [--q 14] [--preview sheet.png]
"""
import math
import os
import random
import shutil
import subprocess
import sys
import tempfile

from PIL import Image, ImageDraw, ImageEnhance, ImageFilter, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
SIZE = 368
CX, CY = SIZE // 2, 176
CYAN = (40, 220, 255)
RED = (255, 50, 70)
MAGENTA = (255, 60, 170)
YELLOW = (255, 230, 90)


def arg(name, default):
    return type(default)(sys.argv[sys.argv.index(name) + 1]) if name in sys.argv else default


def base_image(persona):
    whoami = os.path.join(ROOT, "tools", "whoami")
    if persona == "lili":
        fg = Image.open(os.path.join(whoami, "ninja_fg.png")).convert("RGBA")
        bg = Image.open(os.path.join(whoami, "ninja_bg.jpg")).convert("RGB")
        bg = ImageEnhance.Brightness(bg.filter(ImageFilter.GaussianBlur(14))).enhance(0.5).convert("RGBA")
        im = Image.alpha_composite(bg, fg).convert("RGB").crop((192, 184, 832, 824))
    else:
        im = Image.open(os.path.join(whoami, "real_base.jpg")).convert("RGB").crop((192, 159, 832, 799))
    im = im.resize((SIZE, SIZE), Image.LANCZOS)
    # Dark, slightly blue-tinted, vignetted: the effects carry the colour; small MJPEG frames.
    im = ImageEnhance.Brightness(im).enhance(0.8)
    mask = Image.new("L", (SIZE, SIZE), 0)
    ImageDraw.Draw(mask).ellipse((30, 0, SIZE - 30, SIZE - 20), fill=255)
    mask = mask.filter(ImageFilter.GaussianBlur(35))
    return Image.composite(im, ImageEnhance.Brightness(im).enhance(0.2), mask)


def font(size):
    for name in ("consolab.ttf", "consola.ttf", "DejaVuSansMono-Bold.ttf"):
        try:
            return ImageFont.truetype(name, size)
        except OSError:
            pass
    return ImageFont.load_default()


class Tracer:
    """An attack that flies from the edge towards the shield and is blocked at radius R_SHIELD."""

    def __init__(self, rng, period, n_frames):
        self.angle = rng.uniform(0, 2 * math.pi)
        self.start = rng.randrange(n_frames)
        self.flight = rng.randint(5, 8)  # frames from the edge to the shield
        self.period = period

    def phase(self, f):
        return (f - self.start) % self.period


R_SHIELD = 118
R_EDGE = 205


def frame(base, f, n, tracers, rng_glitch, hud_font, small_font, persona="leeroy"):
    t = f / n  # 0..1 over the loop
    im = base.copy().convert("RGBA")
    fx = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    d = ImageDraw.Draw(fx)

    glow = 0.5 + 0.5 * math.sin(2 * math.pi * 2 * t)
    if persona == "lili":
        # Glowing eyes and a lit headband plate.
        for (x, y) in ((135, 134), (251, 136)):
            d.ellipse((x - 34, y - 28, x + 34, y + 28), outline=CYAN + (int(60 + 110 * glow),), width=3)
        d.rounded_rectangle((128, 0, 250, 30), radius=6, outline=MAGENTA + (int(90 + 140 * glow),), width=3)
    else:
        # Visor pulse.
        d.rounded_rectangle((88, 112, 292, 182), radius=26, outline=CYAN + (int(90 + 120 * glow),), width=3)

    # Rotating shield ring: segmented arcs, two layers turning opposite ways.
    for k in range(6):
        a0 = 360 * t + k * 60
        d.arc((CX - R_SHIELD, CY - R_SHIELD, CX + R_SHIELD, CY + R_SHIELD), a0, a0 + 38, fill=CYAN + (230,), width=5)
    for k in range(4):
        a0 = -720 * t + k * 90
        r = R_SHIELD + 12
        d.arc((CX - r, CY - r, CX + r, CY + r), a0, a0 + 20, fill=MAGENTA + (200,), width=3)

    # Attack tracers and block flashes.
    for tr in tracers:
        p = tr.phase(f)
        ca, sa = math.cos(tr.angle), math.sin(tr.angle)
        if p < tr.flight:
            r1 = R_EDGE - (R_EDGE - R_SHIELD) * (p + 1) / tr.flight
            r0 = min(R_EDGE + 20, r1 + 46)
            d.line((CX + ca * r0, CY + sa * r0, CX + ca * r1, CY + sa * r1), fill=RED + (255,), width=7)
            d.ellipse((CX + ca * r1 - 7, CY + sa * r1 - 7, CX + ca * r1 + 7, CY + sa * r1 + 7), fill=(255, 220, 220, 255))
        elif p < tr.flight + 3:
            k = p - tr.flight  # 0,1,2: flash grows and fades
            x, y = CX + ca * R_SHIELD, CY + sa * R_SHIELD
            r = 12 + 14 * k
            d.ellipse((x - r, y - r, x + r, y + r), outline=YELLOW + (255 - 70 * k,), width=6 - 2 * k)
            d.ellipse((x - 9 + 2 * k, y - 9 + 2 * k, x + 9 - 2 * k, y + 9 - 2 * k), fill=(255, 255, 255, 240 - 70 * k))
            deg = math.degrees(tr.angle)
            rr = R_SHIELD + 4 * k
            d.arc((CX - rr, CY - rr, CX + rr, CY + rr), deg - 25 - 8 * k, deg + 25 + 8 * k, fill=YELLOW + (230 - 60 * k,), width=8 - 2 * k)

    # HUD text, kept above the badge's shutter button (bottom centre).
    blink = (f // 3) % 2 == 0
    d.text((CX, 24), "CYBER DEFENDER", font=hud_font, fill=CYAN + (255,), anchor="mm")
    d.text((CX, 300), f"THREATS BLOCKED  {f * 3 % 997:03d}" if blink else "SHIELD ONLINE", font=small_font, fill=YELLOW + (230,), anchor="mm")

    glow_layer = fx.filter(ImageFilter.GaussianBlur(5))
    im = Image.alpha_composite(Image.alpha_composite(im, glow_layer), fx).convert("RGB")

    # One scan band sweeping down (fine scanlines cost too much JPEG size on a 328 KB badge).
    band = Image.new("L", (SIZE, SIZE), 0)
    y = int(t * (SIZE + 60)) - 30
    ImageDraw.Draw(band).rectangle((0, y, SIZE, y + 14), fill=90)
    im = Image.composite(Image.new("RGB", (SIZE, SIZE), CYAN), im, band.filter(ImageFilter.GaussianBlur(4)))

    # Short glitch on two frames per loop: shifted slices, colour split.
    if f in (n // 3, n // 3 + 1):
        g = im.copy()
        for _ in range(6):
            y0 = rng_glitch.randrange(0, SIZE - 20)
            h = rng_glitch.randint(6, 22)
            dx = rng_glitch.randint(-24, 24)
            g.paste(im.crop((0, y0, SIZE, y0 + h)), (dx, y0))
        r, gg, b = g.split()
        im = Image.merge("RGB", (r.transform(r.size, Image.AFFINE, (1, 0, 4, 0, 1, 0)), gg, b))
    return im


def main():
    if len(sys.argv) < 2 or sys.argv[1].startswith("--"):
        print(__doc__)
        sys.exit(1)
    out = sys.argv[1]
    seconds, fps, q = arg("--seconds", 4), arg("--fps", 12), arg("--q", 14)
    n = seconds * fps
    rng = random.Random(7)
    tracers = [Tracer(rng, period=n // 2, n_frames=n) for _ in range(10)]
    persona = arg("--persona", "leeroy")
    base = base_image(persona)
    hud_font, small_font = font(24), font(15)
    tmp = tempfile.mkdtemp(prefix="defender-")
    frames = []
    for f in range(n):
        im = frame(base, f, n, tracers, random.Random(f), hud_font, small_font, persona)
        im.save(os.path.join(tmp, f"f{f:04d}.png"))
        frames.append(im)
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
