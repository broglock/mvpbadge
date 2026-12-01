"""Renders the badge avatar frames for LiLi (anime ninja, v5) and Leeroy (hooded netrunner, v4).

Writes app/src/main/assets/avatar/<persona>/<state>_<n>.jpg plus avatar.json (frame lists).
Layout follows the badge's camera-preview screen (docs/zrun-protocol.md section 12): 368x368
frames, round 360x360 panel, and a shutter button the badge draws over the bottom centre, so faces
sit in the upper part. Masks hide the mouths, so "talking" is LED bars on the mask.

    pip install pillow
    python tools/avatar/render_avatar.py [--preview out.png]
"""
import io
import json
import math
import os
import sys

from PIL import Image, ImageDraw, ImageEnhance, ImageFilter

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
WHOAMI = os.path.join(ROOT, "tools", "whoami")
OUT = os.path.join(ROOT, "app", "src", "main", "assets", "avatar")
SIZE = 368
QUALITY = 25  # small frames push faster (~0.5 s fixed + size); see docs section 15

CYAN = (40, 220, 255)
MAGENTA = (255, 60, 170)


def crop(im, top):
    """640x640 window of a 1024 still, eyes ~40% down, scaled to the badge."""
    return im.crop((192, top, 832, top + 640)).resize((SIZE, SIZE), Image.LANCZOS)


def base_lili():
    fg = Image.open(os.path.join(WHOAMI, "ninja_fg.png")).convert("RGBA")
    bg = Image.open(os.path.join(WHOAMI, "ninja_bg.jpg")).convert("RGB")
    # Soft, dark background: the face stands out and frames compress far better.
    bg = ImageEnhance.Brightness(bg.filter(ImageFilter.GaussianBlur(18))).enhance(0.45).convert("RGBA")
    return crop(Image.alpha_composite(bg, fg).convert("RGB"), 184)


def base_leeroy():
    return crop(Image.open(os.path.join(WHOAMI, "real_base.jpg")).convert("RGB"), 159)


# Feature positions in the 368x368 frame (measured on the crops).
PERSONAS = {
    "lili": {
        "base": base_lili,
        "eyes": [(135, 134), (251, 136)], "eye": (31, 25),
        "lid": None,  # sampled skin
        "bars": (190, 228), "bar_color": MAGENTA,
    },
    "leeroy": {
        "base": base_leeroy,
        "eyes": [(135, 147), (240, 147)], "eye": (30, 14),
        "lid": (20, 60, 80),  # dimmed visor
        "bars": (185, 262), "bar_color": CYAN,
    },
}


def glow_layer(draw_fn, blur=6):
    """Draws [draw_fn] on a transparent layer twice: blurred (glow) and sharp."""
    layer = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    draw_fn(ImageDraw.Draw(layer))
    glow = layer.filter(ImageFilter.GaussianBlur(blur))
    return Image.alpha_composite(glow, layer)


def blink(im, p):
    out = im.copy()
    d = ImageDraw.Draw(out)
    lid = p["lid"] or im.getpixel((190, 118))
    rx, ry = p["eye"]
    for (x, y) in p["eyes"]:
        d.ellipse((x - rx, y - ry, x + rx, y + ry), fill=lid)
        # closed-eye lash: a gentle downward curve across the lower half
        d.arc((x - rx + 3, y - ry // 2, x + rx - 3, y + ry // 2 + 6), 15, 165, fill=(25, 15, 30), width=4)
    return out


def bars(im, p, heights):
    cx, cy = p["bars"]
    color = p["bar_color"]

    def draw(d):
        for i, h in enumerate(heights):
            x = cx + (i - 2) * 14
            d.rounded_rectangle((x - 4, cy - h, x + 4, cy + h), radius=4, fill=color + (255,))
    return Image.alpha_composite(im.convert("RGBA"), glow_layer(draw)).convert("RGB")


def ring(im, width, alpha):
    def draw(d):
        d.ellipse((10, 10, SIZE - 10, SIZE - 10), outline=CYAN + (alpha,), width=width)
    return Image.alpha_composite(im.convert("RGBA"), glow_layer(draw, 8)).convert("RGB")


def spinner(im, step):
    def draw(d):
        for k in range(3):
            start = step * 40 + k * 120
            d.arc((14, 14, SIZE - 14, SIZE - 14), start, start + 55, fill=MAGENTA + (255,), width=7)
    return Image.alpha_composite(im.convert("RGBA"), glow_layer(draw, 7)).convert("RGB")


def vignette(im):
    """Darkens the edges: focuses on the face and makes frames much smaller."""
    mask = Image.new("L", (SIZE, SIZE), 0)
    ImageDraw.Draw(mask).ellipse((40, 10, SIZE - 40, SIZE - 38), fill=255)
    mask = mask.filter(ImageFilter.GaussianBlur(30))
    return Image.composite(im, ImageEnhance.Brightness(im).enhance(0.25), mask)


def frames_for(p):
    base = vignette(p["base"]())
    return {
        "idle": [base, blink(base, p)],
        "listening": [ring(base, 6, 200), ring(base, 12, 255)],
        "thinking": [spinner(base, s) for s in range(3)],
        "talking": [bars(base, p, h) for h in ([6, 14, 22, 14, 6], [14, 24, 10, 20, 8], [8, 10, 18, 26, 12], [18, 8, 24, 10, 16])],
    }


def jpeg(im):
    b = io.BytesIO()
    im.save(b, "JPEG", quality=QUALITY, optimize=True)
    return b.getvalue()


def main():
    manifest = {}
    previews = []
    for name, p in PERSONAS.items():
        os.makedirs(os.path.join(OUT, name), exist_ok=True)
        manifest[name] = {}
        for state, ims in frames_for(p).items():
            files = []
            for n, im in enumerate(ims):
                fn = f"{state}_{n}.jpg"
                data = jpeg(im)
                with open(os.path.join(OUT, name, fn), "wb") as f:
                    f.write(data)
                files.append(fn)
                previews.append(im)
                print(f"{name}/{fn}: {len(data)} bytes")
            manifest[name][state] = files
    with open(os.path.join(OUT, "avatar.json"), "w") as f:
        json.dump(manifest, f, indent=2)
    if "--preview" in sys.argv:
        cols = 11
        sheet = Image.new("RGB", (cols * 184, math.ceil(len(previews) / cols) * 184))
        for i, im in enumerate(previews):
            sheet.paste(im.resize((184, 184)), ((i % cols) * 184, (i // cols) * 184))
        sheet.save(sys.argv[sys.argv.index("--preview") + 1])


if __name__ == "__main__":
    main()
