#!/usr/bin/env python3
"""Generates the Fire TV launcher banner (320x180 px, xhdpi) into app/src/main/res/drawable-xhdpi.

Requires Pillow (`pip install pillow`). The output is committed, so this only needs to be re-run
when the artwork changes.
"""
import math
import pathlib
import sys

from PIL import Image, ImageDraw, ImageFont

ROOT = pathlib.Path(__file__).resolve().parent.parent
OUT = ROOT / "app/src/main/res/drawable-xhdpi/banner.png"
SS = 4  # supersampling factor for anti-aliasing
W, H = 320 * SS, 180 * SS

PETALS = [  # (angle in degrees, colour) - same four brand colours as ic_logo.xml
    (45, (237, 121, 181)),
    (135, (255, 180, 0)),
    (225, (30, 131, 247)),
    (315, (24, 194, 73)),
]


def bezier(p0, p1, p2, p3, steps=40):
    pts = []
    for i in range(steps + 1):
        t = i / steps
        a, b, c, d = (1 - t) ** 3, 3 * (1 - t) ** 2 * t, 3 * (1 - t) * t**2, t**3
        pts.append((a * p0[0] + b * p1[0] + c * p2[0] + d * p3[0], a * p0[1] + b * p1[1] + c * p2[1] + d * p3[1]))
    return pts


def petal_points():
    # Matches the vector drawable: M54,54 C35,43 33,17 54,7 C75,17 73,43 54,54 Z (centre = 54,54)
    left = bezier((54, 54), (35, 43), (33, 17), (54, 7))
    right = bezier((54, 7), (75, 17), (73, 43), (54, 54))
    return [(x - 54, y - 54) for x, y in left + right]


def gradient(draw, top, bottom):
    for y in range(H):
        t = y / (H - 1)
        colour = tuple(int(top[i] + (bottom[i] - top[i]) * t) for i in range(3))
        draw.line([(0, y), (W, y)], fill=colour)


def find_font(size, bold=False):
    candidates = [
        "/System/Library/Fonts/HelveticaNeue.ttc",
        "/System/Library/Fonts/Helvetica.ttc",
        "/Library/Fonts/Arial.ttf",
    ]
    for path in candidates:
        try:
            return ImageFont.truetype(path, size, index=1 if bold else 0)
        except Exception:
            continue
    return ImageFont.load_default()


def main():
    img = Image.new("RGB", (W, H))
    draw = ImageDraw.Draw(img)
    gradient(draw, (42, 53, 80), (15, 19, 28))

    # Flower
    cx, cy, scale = 66 * SS, 90 * SS, 1.05 * SS
    base = petal_points()
    for angle, colour in PETALS:
        rad = math.radians(angle)
        cos, sin = math.cos(rad), math.sin(rad)
        poly = [(cx + (x * cos - y * sin) * scale, cy + (x * sin + y * cos) * scale) for x, y in base]
        draw.polygon(poly, fill=colour)

    # Wordmark: shrink the title until it fits between the flower and the right safe margin.
    text_x, max_right = 118 * SS, 300 * SS
    size = 40 * SS
    title = find_font(size, bold=True)
    while draw.textlength("Immich TV", font=title) > max_right - text_x and size > 10 * SS:
        size -= SS
        title = find_font(size, bold=True)
    sub = find_font(14 * SS)
    draw.text((text_x, 58 * SS), "Immich TV", font=title, fill=(242, 245, 250))
    draw.text((text_x + 2 * SS, 110 * SS), "unofficial \u00b7 for Fire TV", font=sub, fill=(167, 177, 194))

    img = img.resize((320, 180), Image.LANCZOS)
    OUT.parent.mkdir(parents=True, exist_ok=True)
    img.save(OUT, optimize=True)
    print(f"wrote {OUT} ({OUT.stat().st_size} bytes)")


if __name__ == "__main__":
    sys.exit(main())
