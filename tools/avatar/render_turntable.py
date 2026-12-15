"""Renders a looping 3D turntable clip for the badge: a figure on a pedestal, spinning once.

Two sources:
- the built-in low-poly "cyber shinobi" figure, matching the MVP cog's navy/steel/cyan palette.
  It is an original design, modelled from boxes and cylinders and shaded per face, so the spin is
  a real 3D turn rather than a warped picture;
- your own views of a figure (--frames DIR, or --sheet CONTACT.png --grid 4x2), placed on the same
  badge background with a pedestal shadow and cross-faded into a smooth loop.

Framing follows the badge's round panel (docs/zrun-protocol.md section 12): the figure sits in the
upper part of the frame because the badge draws a shutter button over the bottom centre.
Output: 368x368 MJPEG AVI, seamless loop, same as render_mvp_cog.py.

    pip install pillow      (ffmpeg on PATH)
    python tools/avatar/render_turntable.py out.avi [--seconds 6] [--fps 8] [--q 20]
        [--preview sheet.png] [--frames DIR | --sheet FILE --grid 4x2] [--title "My figure"]
        [--blend 0.35]

Writing into app/src/main/assets/clips also adds the clip to clips.json, so it shows up in the
app's Settings chooser next to the MVP cog. Rebuild and install to pick up the new asset.
"""
import io
import json
import math
import os
import shutil
import subprocess
import sys
import tempfile

from PIL import Image, ImageDraw, ImageFilter

SIZE = 368
SS = 2                       # supersampling for smooth edges
W = SIZE * SS
CX = W // 2
CY = 170 * SS                # a little above centre: the badge draws its button at the bottom
CAM = 900.0                  # camera distance, model units
FOCAL = 2070.0               # ~2.30 px per unit at z = 0
EYE_Y = 55.0                 # the model height that lands on CY

NAVY_BG = (11, 23, 48)
GLOW_BG = (24, 64, 120)
SOFT = (159, 195, 255)
CYAN = (95, 212, 255)

NAVY = (32, 58, 104)
NAVY_D = (22, 40, 76)
NAVY_L = (44, 76, 130)
STEEL = (150, 170, 200)
STEEL_D = (86, 104, 134)
TEAL = (38, 104, 138)

AMBIENT, DIFFUSE, RIM = 0.38, 0.72, 0.34


# ---------- small vector helpers (pillow only, no numpy) ----------

def sub(a, b):
    return (a[0] - b[0], a[1] - b[1], a[2] - b[2])


def cross(a, b):
    return (a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])


def dot(a, b):
    return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]


def length(v):
    return math.sqrt(dot(v, v))


def unit(v):
    n = length(v)
    return (v[0] / n, v[1] / n, v[2] / n) if n else (0.0, 0.0, 0.0)


LIGHT = unit((-0.42, 0.74, 0.52))


def mat_mul(a, b):
    return [[sum(a[i][k] * b[k][j] for k in range(3)) for j in range(3)] for i in range(3)]


def mat_vec(m, v):
    return (
        m[0][0] * v[0] + m[0][1] * v[1] + m[0][2] * v[2],
        m[1][0] * v[0] + m[1][1] * v[1] + m[1][2] * v[2],
        m[2][0] * v[0] + m[2][1] * v[1] + m[2][2] * v[2],
    )


def rot_matrix(rx=0.0, ry=0.0, rz=0.0):
    cx, sx = math.cos(rx), math.sin(rx)
    cy, sy = math.cos(ry), math.sin(ry)
    cz, sz = math.cos(rz), math.sin(rz)
    mx = [[1, 0, 0], [0, cx, -sx], [0, sx, cx]]
    my = [[cy, 0, sy], [0, 1, 0], [-sy, 0, cy]]
    mz = [[cz, -sz, 0], [sz, cz, 0], [0, 0, 1]]
    return mat_mul(mz, mat_mul(my, mx))


def arg(name, default):
    return type(default)(sys.argv[sys.argv.index(name) + 1]) if name in sys.argv else default


# ---------- geometry ----------

FACES = []  # (vertices, base colour, emissive)


def place(verts, center, rot):
    m = rot_matrix(*rot) if rot != (0, 0, 0) else None
    out = []
    for p in verts:
        if m:
            p = mat_vec(m, p)
        out.append((p[0] + center[0], p[1] + center[1], p[2] + center[2]))
    return out


def box(center, size, color, taper=1.0, rot=(0, 0, 0), emissive=False):
    """A box, optionally tapered towards its top face, then turned and moved into place."""
    sx, sy, sz = (s / 2.0 for s in size)
    v = place([
        (-sx, -sy, -sz), (sx, -sy, -sz), (sx, -sy, sz), (-sx, -sy, sz),
        (-sx * taper, sy, -sz * taper), (sx * taper, sy, -sz * taper),
        (sx * taper, sy, sz * taper), (-sx * taper, sy, sz * taper),
    ], center, rot)
    for idx in ((3, 2, 6, 7), (1, 0, 4, 5), (1, 5, 6, 2), (3, 7, 4, 0), (7, 6, 5, 4), (0, 1, 2, 3)):
        FACES.append(([v[i] for i in idx], color, emissive))


def cyl(center, r_bot, r_top, h, color, seg=20, rot=(0, 0, 0), emissive=False):
    """A cylinder or cone frustum about its own vertical axis, then turned and moved into place."""
    ang = [2 * math.pi * i / seg for i in range(seg)]
    ring = [(r_bot * math.cos(a), -h / 2.0, r_bot * math.sin(a)) for a in ang]
    ring += [(r_top * math.cos(a), h / 2.0, r_top * math.sin(a)) for a in ang]
    v = place(ring, center, rot)
    for i in range(seg):
        j = (i + 1) % seg
        FACES.append(([v[i], v[seg + i], v[seg + j], v[j]], color, emissive))
    FACES.append(([v[i] for i in range(2 * seg - 1, seg - 1, -1)], color, emissive))
    FACES.append(([v[i] for i in range(seg)], color, emissive))


def build_figure():
    """An original cyber shinobi: hooded, visored, a shuriken in the forward hand."""
    del FACES[:]
    # pedestal
    cyl((0, 3.0, 0), 36, 34, 6.0, STEEL_D)
    cyl((0, 6.8, 0), 34, 33, 1.6, STEEL)
    cyl((0, 7.9, 0), 30, 30, 0.7, CYAN, emissive=True)
    # legs
    for sx in (-1, 1):
        box((sx * 9.5, 11.0, 2.0), (13, 8, 21), STEEL_D)                      # boot
        box((sx * 9.5, 25.0, 0), (11, 22, 12), NAVY_D, taper=0.95)            # shin
        box((sx * 9.5, 36.5, 5.0), (11, 6, 7), STEEL)                         # knee plate
        box((sx * 9.5, 47.0, 0), (13, 22, 14), NAVY, taper=0.95)              # thigh
    box((0, 58.0, 0), (27, 11, 16), NAVY_D)                                   # hips
    box((0, 63.5, 0), (29, 5, 17), STEEL)                                     # belt
    box((0, 77.0, 0), (30, 25, 17), NAVY, taper=1.12)                         # torso
    box((0, 79.0, 9.2), (22, 17, 3), STEEL)                                   # chest plate
    box((0, 79.0, 11.0), (7.5, 7.5, 1.6), CYAN, rot=(0, 0, math.radians(45)), emissive=True)
    # arms
    for sx in (-1, 1):
        box((sx * 17.5, 88.5, 0), (11, 9, 15), STEEL)                         # shoulder
        box((sx * 18.5, 79.0, 0), (9, 17, 10), NAVY, taper=0.9)               # upper arm
    box((-18.5, 66.0, 0), (8, 17, 9), NAVY_D)                                 # left forearm, down
    box((-18.5, 56.5, 0), (7.5, 5, 8), STEEL)                                 # left hand
    box((18.5, 68.5, 7.0), (8, 18, 8), NAVY_D, rot=(math.radians(-78), 0, 0))  # right forearm
    box((18.5, 67.0, 16.5), (7.5, 6, 7.5), STEEL)                             # right hand
    box((18.5, 67.0, 21.0), (20, 2.2, 1.5), STEEL)                            # shuriken
    box((18.5, 67.0, 21.0), (2.2, 20, 1.5), STEEL)
    # head and hood
    box((0, 91.5, 0), (9, 5, 9), NAVY_D)                                      # neck
    box((0, 99.5, 0), (16, 14, 16), (26, 44, 82), taper=0.94)                 # masked head
    box((0, 100.5, 8.6), (14, 4, 1.4), CYAN, emissive=True)                   # visor
    box((0, 109.5, -1.0), (22, 6, 21), NAVY_L, taper=0.78)                    # hood crown
    box((0, 100.0, -11.0), (21, 21, 5), NAVY_L)                               # hood back
    for sx in (-1, 1):
        box((sx * 10.0, 100.0, -2.0), (4, 20, 19), NAVY_L)                    # hood sides
    # scarf
    box((0, 89.0, -10.0), (21, 7, 7), TEAL)
    box((0, 80.0, -17.0), (15, 17, 5), TEAL, rot=(math.radians(18), 0, 0))
    box((0, 68.0, -22.0), (11, 15, 4), (30, 84, 114), rot=(math.radians(34), 0, 0))
    # steel disc on the back, a nod to the MVP cog
    cyl((0, 78.0, -10.0), 9, 9, 2.0, STEEL, seg=12, rot=(math.radians(90), 0, 0))


# ---------- drawing ----------

def shade(color, normal, view):
    """Lambert key light, plus a rim term that lifts faces turned away from the camera."""
    lit = AMBIENT + DIFFUSE * max(0.0, dot(normal, LIGHT))
    lit += RIM * (1.0 - abs(dot(normal, view))) ** 2
    return tuple(min(255, int(c * lit)) for c in color)


def background(t):
    """Navy panel, soft glow, and the dashed ring the MVP cog uses, turning slowly."""
    bg = Image.new("RGB", (W, W), NAVY_BG)
    glow = Image.new("L", (W, W), 0)
    ImageDraw.Draw(glow).ellipse((CX - 200 * SS, CY - 200 * SS, CX + 200 * SS, CY + 200 * SS), fill=110)
    bg.paste(Image.new("RGB", (W, W), GLOW_BG), (0, 0), glow.filter(ImageFilter.GaussianBlur(40 * SS)))
    d = ImageDraw.Draw(bg)
    rr = 184 * SS
    for k in range(12):
        a0 = -90 * t + k * 30
        d.arc((CX - rr, CY - rr, CX + rr, CY + rr), a0, a0 + 16, fill=SOFT, width=3 * SS)
    return bg


def floor_shadow(im):
    sh = Image.new("L", (W, W), 0)
    y = CY + int((0 - EYE_Y) * (FOCAL / CAM) * SS) + 4 * SS
    ImageDraw.Draw(sh).ellipse((CX - 92 * SS, y - 12 * SS, CX + 92 * SS, y + 12 * SS), fill=150)
    im.paste(Image.new("RGB", (W, W), (0, 0, 0)), (0, 0), sh.filter(ImageFilter.GaussianBlur(9 * SS)))


def render_figure_frame(theta, t):
    rot = rot_matrix(0, theta, 0)
    cam = (0.0, EYE_Y, CAM)
    drawable = []
    for verts, color, emissive in FACES:
        v = [mat_vec(rot, p) for p in verts]
        m = len(v)
        centroid = (sum(p[0] for p in v) / m, sum(p[1] for p in v) / m, sum(p[2] for p in v) / m)
        n = cross(sub(v[1], v[0]), sub(v[2], v[0]))
        k = 2
        while length(n) < 1e-6 and k < m - 1:          # a stable normal for near-degenerate fans
            n = cross(sub(v[k], v[0]), sub(v[k + 1], v[0]))
            k += 1
        if length(n) < 1e-9:
            continue
        n = unit(n)
        view = sub(cam, centroid)
        if dot(n, view) <= 0:
            continue
        pts = []
        for x, y, z in v:
            s = FOCAL / max(CAM - z, 1.0) * SS
            pts.append((CX + x * s, CY - (y - EYE_Y) * s))
        dist = length(view)
        drawable.append((dist, pts, shade(color, n, unit(view)), emissive))

    im = background(t)
    floor_shadow(im)
    d = ImageDraw.Draw(im)
    glow = Image.new("L", (W, W), 0)
    gd = ImageDraw.Draw(glow)
    for _, pts, color, emissive in sorted(drawable, key=lambda f: -f[0]):
        d.polygon(pts, fill=color, outline=color)
        gd.polygon(pts, fill=200 if emissive else 0, outline=200 if emissive else 0)
    if glow.getbbox():
        im.paste(Image.new("RGB", (W, W), CYAN), (0, 0), glow.filter(ImageFilter.GaussianBlur(9 * SS)))
    return im


# ---------- your own views ----------

def load_views(frames_dir, sheet, grid):
    if frames_dir:
        names = sorted(f for f in os.listdir(frames_dir) if f.lower().endswith((".png", ".jpg", ".jpeg", ".webp")))
        if not names:
            sys.exit(f"no images in {frames_dir}")
        print(f"{len(names)} views: {', '.join(names)}")
        return [Image.open(os.path.join(frames_dir, n)).convert("RGB") for n in names]
    cols, rows = (int(x) for x in grid.lower().split("x"))
    im = Image.open(sheet).convert("RGB")
    cw, ch = im.width // cols, im.height // rows
    return [im.crop((c * cw, r * ch, (c + 1) * cw, (r + 1) * ch)) for r in range(rows) for c in range(cols)]


_fitted = {}


def render_view_frame(view, index):
    """One view scaled to fill the badge frame, padded with its own background colour."""
    if index not in _fitted:
        k = min(W / view.width, W / view.height)
        v = view.resize((max(1, round(view.width * k)), max(1, round(view.height * k))), Image.LANCZOS)
        edge = view.crop((0, 0, 3, view.height)).resize((1, 1), Image.BOX).getpixel((0, 0))
        im = Image.new("RGB", (W, W), edge)
        im.paste(v, ((W - v.width) // 2, (W - v.height) // 2))
        _fitted[index] = im
    return _fitted[index]


# ---------- the app's clip list ----------

def register(out, title):
    """A clip written into the app's assets is added to clips.json if it isn't there already."""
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


# ---------- main ----------

def main():
    if len(sys.argv) < 2 or sys.argv[1].startswith("--"):
        print(__doc__)
        sys.exit(1)
    out = sys.argv[1]
    seconds, fps, q = arg("--seconds", 6), arg("--fps", 8), arg("--q", 20)
    frames_dir, sheet, grid = arg("--frames", ""), arg("--sheet", ""), arg("--grid", "4x2")
    title, blend = arg("--title", ""), arg("--blend", 0.35)
    n = seconds * fps

    if frames_dir and not os.path.isdir(frames_dir):
        sys.exit(f"--frames {frames_dir}: no such folder")
    if sheet and not os.path.isfile(sheet):
        sys.exit(f"--sheet {sheet}: no such file")
    views = load_views(frames_dir, sheet, grid) if (frames_dir or sheet) else None
    if views is None:
        build_figure()

    tmp = tempfile.mkdtemp(prefix="turntable-")
    frames = []
    for f in range(n):
        t = f / n
        if views is None:
            # One turn per loop, slowing while the figure faces the viewer (t = 0).
            theta = 2 * math.pi * t - 0.30 * math.sin(2 * math.pi * t)
            im = render_figure_frame(theta, t)
        else:
            # Each view holds, then blends into the next over the tail of its turn, so the
            # step reads as movement instead of a constant dissolve between two angles.
            pos = t * len(views)
            i, frac = int(pos) % len(views), pos % 1.0
            a = render_view_frame(views[i], i)
            if blend <= 0 or frac < 1.0 - blend:
                im = a
            else:
                u = (frac - (1.0 - blend)) / blend
                b = render_view_frame(views[(i + 1) % len(views)], (i + 1) % len(views))
                im = Image.blend(a, b, u * u * (3 - 2 * u))
        frame = im.resize((SIZE, SIZE), Image.LANCZOS)
        frame.save(os.path.join(tmp, f"f{f:04d}.png"))
        frames.append(frame)

    ffmpeg = shutil.which("ffmpeg") or "ffmpeg"
    subprocess.run([ffmpeg, "-v", "error", "-y", "-framerate", str(fps), "-i", os.path.join(tmp, "f%04d.png"),
                    "-c:v", "mjpeg", "-q:v", str(q), "-pix_fmt", "yuvj420p", "-an", "-f", "avi", out], check=True)
    print(f"{out}: {os.path.getsize(out)} bytes, {n} frames, {seconds}s at {fps} fps, q {q}")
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
