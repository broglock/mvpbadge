"""Renders the app's launcher icon from the owner's MVP skills cog (tools/avatar/render_mvp_cog.py).

Writes an Android adaptive icon into app/src/main/res:
- drawable-nodpi/ic_launcher_foreground.png: the cog (navy face, steel rim, rivet gear, MVP logo),
  sized to the 72/108 safe zone so launcher masks never clip the teeth;
- drawable-nodpi/ic_launcher_background.png: light steel radial wash;
- drawable-nodpi/ic_launcher_monochrome.png: white cog silhouette for themed icons;
- mipmap-anydpi-v26/ic_launcher.xml and ic_launcher_round.xml.
The skill labels are left off: at launcher size they would only be noise.

    py -3 tools/icon/render_icon.py
"""
import math
import os
import sys

from PIL import Image, ImageDraw, ImageFilter

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
sys.path.insert(0, os.path.join(ROOT, "tools", "avatar"))
import render_mvp_cog as cog  # noqa: E402

RES = os.path.join(ROOT, "app", "src", "main", "res")
N = 432                   # 108 dp at xxxhdpi
SAFE = N * 66 // 108      # diameter that survives every launcher mask


def cog_icon():
    """Cog face without labels, F x F RGBA."""
    face, mask = cog.cog_base()
    d = ImageDraw.Draw(face)
    c = cog.F / 2
    cog.steel_gear(d, c)
    logo_r = 58 * cog.SS
    logo = Image.open(os.path.join(ROOT, "assets", "whoami", "mvp_logo.png")).convert("RGBA")
    logo = logo.resize((2 * logo_r, 2 * logo_r), Image.LANCZOS)
    lm = Image.new("L", logo.size, 0)
    ImageDraw.Draw(lm).ellipse((0, 0, 2 * logo_r - 1, 2 * logo_r - 1), fill=255)
    face.paste(logo.convert("RGB"), (int(c - logo_r), int(c - logo_r)), lm)
    face.putalpha(mask)
    return face, mask


def place(img, size):
    out = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    small = img.resize((size, size), Image.LANCZOS)
    out.alpha_composite(small, ((N - size) // 2, (N - size) // 2))
    return out


def main():
    face, mask = cog_icon()
    size = int(SAFE * 1.02)  # teeth tips may touch the safe circle
    fg = place(face, size)
    # soft drop shadow under the cog
    sh = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    sm = mask.resize((size, size), Image.LANCZOS)
    sh.paste((10, 24, 52, 120), ((N - size) // 2, (N - size) // 2 + 8), sm)
    sh = sh.filter(ImageFilter.GaussianBlur(9))
    sh.alpha_composite(fg)
    fg = sh

    # light brushed-steel wash so the navy cog reads clearly on any wallpaper
    bg = cog.radial_fill(N // 4, (246, 249, 255), (214, 225, 242), (160, 180, 212), 0.38, 0.30).resize((N, N), Image.BICUBIC)

    mono = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    mono.paste((255, 255, 255, 255), ((N - size) // 2, (N - size) // 2), sm)
    hole = int(size * 0.30)
    ImageDraw.Draw(mono).ellipse(((N - hole) / 2, (N - hole) / 2, (N + hole) / 2, (N + hole) / 2), fill=(0, 0, 0, 0))

    out = os.path.join(RES, "drawable-nodpi")
    os.makedirs(out, exist_ok=True)
    fg.save(os.path.join(out, "ic_launcher_foreground.png"))
    bg.save(os.path.join(out, "ic_launcher_background.png"))
    mono.save(os.path.join(out, "ic_launcher_monochrome.png"))

    xml = """<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />
</adaptive-icon>
"""
    any_dir = os.path.join(RES, "mipmap-anydpi-v26")
    os.makedirs(any_dir, exist_ok=True)
    for name in ("ic_launcher.xml", "ic_launcher_round.xml"):
        with open(os.path.join(any_dir, name), "w", newline="\n") as f:
            f.write(xml)

    # preview of the icon under a circle mask, for review
    if "--preview" in sys.argv:
        p = Image.alpha_composite(bg.convert("RGBA"), fg)
        m = Image.new("L", (N, N), 0)
        r = N * 0.5 * 72 / 108 * 1.0
        ImageDraw.Draw(m).ellipse((N / 2 - r, N / 2 - r, N / 2 + r, N / 2 + r), fill=255)
        prev = Image.new("RGBA", (N, N), (230, 230, 230, 255))
        prev.paste(p, (0, 0), m)
        prev.save(sys.argv[sys.argv.index("--preview") + 1])


if __name__ == "__main__":
    main()
