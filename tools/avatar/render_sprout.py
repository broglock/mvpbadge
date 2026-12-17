"""Renders the badge clip for Sprout, the pocket-pet Claude Code mod.

The mod draws a row above the prompt: the pet's face for the current mood, its name, and what
it says. This puts the same row on the badge's round panel, cycling idle -> thinking -> busy ->
happy -> loved and back, cross-faded so the loop is seamless.

Faces and lines come from the mod itself. Keep them in step with
hooks/register.tsx, or pass --mod PATH to read the FACES map straight out of it.

Framing follows the badge's round panel (docs/zrun-protocol.md section 12): the row sits in the
upper part of the frame because the badge draws a shutter button over the bottom centre.
Output: 368x368 MJPEG AVI, seamless loop, same as render_turntable.py.

    pip install pillow      (ffmpeg on PATH)
    python tools/avatar/render_sprout.py out.avi [--name Sprout] [--seconds 6] [--fps 8] [--q 20]
        [--preview sheet.png] [--mod path/to/register.tsx] [--title "Sprout"]
"""
import io
import json
import math
import os
import re
import shutil
import subprocess
import sys
import tempfile

from PIL import Image, ImageDraw, ImageFilter, ImageFont

SIZE = 368
SS = 2
W = SIZE * SS
CX = W // 2

NAVY_BG = (11, 23, 48)
GLOW_BG = (24, 64, 120)
SOFT = (159, 195, 255)
LINE = (238, 244, 255)
CLAUDE = (217, 119, 87)          # the mod draws the face in Claude Code's accent colour

# The pet's five moods, in the order the mod moves through them, with the line it says in each.
MOODS = [
    ("idle", "(\u2022\u203f\u2022)", "hi!"),
    ("thinking", "(\u2022_\u2022)?", "hmm, let me see..."),
    ("busy", "(\u0e07 \u2022\u0300_\u2022\u0301)\u0e07", "using Read..."),
    ("happy", "\\(^o^)/", "done! 7 tools used"),
    ("loved", "(\u2665\u203f\u2665)", "purr..."),
]

# Face glyphs need bullets, ties, hearts, combining accents and one Thai character. No single
# common font has all of them, so the face is drawn in runs: a mono font for everything it
# covers, a Thai-capable fallback for the rest.
MONO = ["/usr/share/fonts/truetype/dejavu/DejaVuSansMono-Bold.ttf",
        "/usr/share/fonts/truetype/dejavu/DejaVuSansMono.ttf",
        "C:/Windows/Fonts/consolab.ttf", "C:/Windows/Fonts/consola.ttf",
        "/System/Library/Fonts/Menlo.ttc"]
FALLBACK = ["/usr/share/fonts/truetype/freefont/FreeSerifBold.ttf",
            "/usr/share/fonts/truetype/freefont/FreeSerif.ttf",
            "/usr/share/fonts/truetype/tlwg/Loma-Bold.ttf",
            "C:/Windows/Fonts/leelawub.ttf", "C:/Windows/Fonts/leelawad.ttf",
            "C:/Windows/Fonts/tahomabd.ttf", "C:/Windows/Fonts/tahoma.ttf",
            "/System/Library/Fonts/Supplemental/Ayuthaya.ttf"]
SANS_B = ["/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
          "C:/Windows/Fonts/segoeuib.ttf", "/System/Library/Fonts/Supplemental/Arial Bold.ttf"]
SANS = ["/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
        "C:/Windows/Fonts/segoeui.ttf", "/System/Library/Fonts/Supplemental/Arial.ttf"]


def pick(paths):
    for p in paths:
        if os.path.exists(p):
            return p
    sys.exit("no usable font found; tried: " + ", ".join(paths))


def covers(path, text):
    """Which characters of text this font has a glyph for."""
    from fontTools.ttLib import TTFont
    cmap = set(TTFont(path, fontNumber=0, lazy=True).getBestCmap())
    return {c for c in text if ord(c) in cmap or c == " "}


def runs(text, have):
    """Split text into (substring, is_primary) runs, so each run is drawn in a font that has it."""
    out = []
    for c in text:
        prim = c in have
        if out and out[-1][1] == prim:
            out[-1][0] += c
        else:
            out.append([c, prim])
    return [(s, p) for s, p in out]


def face_width(draw, parts, f_main, f_alt):
    return sum(draw.textlength(s, font=(f_main if p else f_alt)) for s, p in parts)


def draw_face(draw, x, y, parts, f_main, f_alt, fill):
    for s, p in parts:
        f = f_main if p else f_alt
        draw.text((x, y), s, font=f, fill=fill, anchor="ls")
        x += draw.textlength(s, font=f)


def background(t):
    """The same navy panel, glow and slowly turning dashed ring as the other badge clips."""
    cy = 170 * SS
    bg = Image.new("RGB", (W, W), NAVY_BG)
    glow = Image.new("L", (W, W), 0)
    ImageDraw.Draw(glow).ellipse((CX - 200 * SS, cy - 200 * SS, CX + 200 * SS, cy + 200 * SS), fill=110)
    bg.paste(Image.new("RGB", (W, W), GLOW_BG), (0, 0), glow.filter(ImageFilter.GaussianBlur(40 * SS)))
    d = ImageDraw.Draw(bg)
    rr = 184 * SS
    for k in range(12):
        a0 = -90 * t + k * 30
        d.arc((CX - rr, cy - rr, CX + rr, cy + rr), a0, a0 + 16, fill=SOFT, width=3 * SS)
    return bg


def mood_layer(face, name, says, fonts, size):
    """One transparent row: face, name, said line. Baselines sit in the panel's upper half."""
    f_mono, f_alt, f_name, f_says = fonts
    im = Image.new("RGBA", (W, W), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    have = covers(f_mono.path, face)
    parts = runs(face, have)
    w = face_width(d, parts, f_mono, f_alt)
    draw_face(d, CX - w / 2, 150 * SS, parts, f_mono, f_alt, CLAUDE)
    d.text((CX, 209 * SS), name, font=f_name, fill=LINE, anchor="ms")
    d.text((CX, 247 * SS), f"\u201c{says}\u201d", font=f_says, fill=SOFT, anchor="ms")
    return im


def fit_face_size(faces, mono_path, alt_path, limit):
    """One font size for every mood, so the row does not jump: the longest face sets it."""
    probe = Image.new("RGB", (8, 8))
    d = ImageDraw.Draw(probe)
    for size in range(84, 23, -2):
        f_main = ImageFont.truetype(mono_path, size * SS)
        f_alt = ImageFont.truetype(alt_path, size * SS)
        have = covers(mono_path, "".join(faces))
        if max(face_width(d, runs(f, have), f_main, f_alt) for f in faces) <= limit * SS:
            return size
    return 24


def arg(name, default):
    return sys.argv[sys.argv.index(name) + 1] if name in sys.argv else default


def read_mod(path):
    """Pull the FACES map out of the mod's register.tsx so the badge matches what it draws."""
    src = io.open(path, encoding="utf-8").read()
    block = re.search(r"FACES[^=]*=\s*\{(.*?)\n\}", src, re.S)
    if not block:
        sys.exit(f"{path}: no FACES map found")
    found = dict(re.findall(r"(\w+)\s*:\s*'((?:[^'\\]|\\.)*)'", block.group(1)))
    out = []
    for mood, _, says in MOODS:
        if mood not in found:
            sys.exit(f"{path}: FACES has no '{mood}'")
        out.append((mood, found[mood].replace("\\\\", "\\").replace("\\'", "'"), says))
    return out


def register(out, title):
    """A clip written into a clips/ folder is added to its clips.json if it isn't there already."""
    folder, name = os.path.split(os.path.abspath(out))
    manifest = os.path.join(folder, "clips.json")
    if os.path.basename(folder) != "clips" or not os.path.exists(manifest):
        return
    clips = json.load(io.open(manifest, encoding="utf-8"))
    clip_id = os.path.splitext(name)[0]
    if any(c["id"] == clip_id for c in clips):
        print(f"clips.json: {clip_id} already listed")
        return
    clips.append({"id": clip_id, "title": title or clip_id.replace("_", " ").capitalize(), "file": name})
    io.open(manifest, "w", encoding="utf-8", newline="\n").write(json.dumps(clips, indent=2) + "\n")
    print(f"clips.json: added {clip_id}")


def main():
    if len(sys.argv) < 2 or sys.argv[1].startswith("--"):
        print(__doc__)
        sys.exit(1)
    out = sys.argv[1]
    name = arg("--name", "Sprout")
    seconds = float(arg("--seconds", 6))
    fps = int(arg("--fps", 8))
    q = int(arg("--q", 20))
    title = arg("--title", name)
    moods = read_mod(arg("--mod", "")) if "--mod" in sys.argv else MOODS

    mono_path, alt_path = pick(MONO), pick(FALLBACK)
    size = fit_face_size([f for _, f, _ in moods], mono_path, alt_path, 296)
    f_mono = ImageFont.truetype(mono_path, size * SS)
    f_mono.path = mono_path
    fonts = (f_mono, ImageFont.truetype(alt_path, size * SS),
             ImageFont.truetype(pick(SANS_B), 30 * SS), ImageFont.truetype(pick(SANS), 19 * SS))
    layers = [mood_layer(f, name, s, fonts, size) for _, f, s in moods]

    n = int(round(seconds * fps))
    tmp = tempfile.mkdtemp(prefix="sprout")
    frames = []
    for k in range(n):
        t = k / n
        pos = t * len(moods)
        i = int(pos) % len(moods)
        frac = pos - int(pos)
        layer = layers[i]
        if frac > 0.85:                                  # cross-fade into the next mood
            layer = Image.blend(layer, layers[(i + 1) % len(moods)], (frac - 0.85) / 0.15)
        bob = int(round(3 * SS * math.sin(2 * math.pi * (pos % 1.0))))
        shake = int(round(2 * SS * math.sin(2 * math.pi * pos * 6))) if moods[i][0] == "busy" else 0
        im = background(t)
        im.paste(layer, (shake, bob), layer)
        frame = im.resize((SIZE, SIZE), Image.LANCZOS)
        frames.append(frame)
        frame.save(os.path.join(tmp, f"f{k:04d}.png"))

    ffmpeg = shutil.which("ffmpeg") or "ffmpeg"
    subprocess.run([ffmpeg, "-v", "error", "-y", "-framerate", str(fps), "-i", os.path.join(tmp, "f%04d.png"),
                    "-c:v", "mjpeg", "-q:v", str(q), "-pix_fmt", "yuvj420p", "-an", "-f", "avi", out], check=True)
    print(f"{out}: {os.path.getsize(out)} bytes, {n} frames, {seconds}s at {fps} fps, q {q}, face {size}px")
    register(out, title)
    if "--preview" in sys.argv:
        picks = frames[:: max(1, n // 8)][:8]
        board = Image.new("RGB", (4 * 184, 2 * 184))
        for i, im in enumerate(picks):
            board.paste(im.resize((184, 184)), ((i % 4) * 184, (i // 4) * 184))
        board.save(sys.argv[sys.argv.index("--preview") + 1])
    shutil.rmtree(tmp, ignore_errors=True)


if __name__ == "__main__":
    main()
