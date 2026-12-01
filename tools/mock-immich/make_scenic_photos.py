#!/usr/bin/env python3
"""Draws original, copyright-free "photos" for the mock Immich server, so screenshots of the app look like a real library
without showing anybody's pictures (and without borrowing anyone's).

    .venv-tools/bin/python tools/mock-immich/make_scenic_photos.py

Writes tools/mock-immich/testdata/scenic/ (git-ignored): 24 landscapes in four shapes (4:3, 3:4, 3:2, 16:9), each as a
320 px thumbnail and a 1440 px preview, plus five anonymous portrait avatars. server.py serves them instead of its
numbered tiles when they exist (see `scenic_image` there). Needs Pillow (pip install pillow in .venv-tools).
"""
import math
import random
import sys
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFilter

OUT = Path(__file__).resolve().parent / "testdata" / "scenic"
SHAPES = {"43": (4, 3), "34": (3, 4), "32": (3, 2), "169": (16, 9)}
SCENES = 24
LONG_SIDE = 1440
THUMB_SIDE = 320
SUPERSAMPLE = 2

# (sky top, sky bottom, sun, ridge colours far to near, night?)
PALETTES = [
    ((46, 40, 92), (255, 160, 102), (255, 226, 170), [(150, 100, 130), (104, 70, 108), (58, 40, 76), (30, 22, 46)], False),
    ((92, 120, 190), (255, 206, 140), (255, 244, 210), [(170, 130, 130), (120, 88, 96), (70, 52, 60), (38, 28, 36)], False),
    ((54, 128, 222), (196, 228, 252), (255, 255, 240), [(128, 166, 204), (84, 124, 164), (48, 84, 112), (26, 54, 74)], False),
    ((26, 22, 64), (234, 104, 122), (255, 206, 170), [(120, 64, 104), (80, 44, 88), (46, 30, 62), (22, 16, 36)], False),
    ((6, 10, 32), (44, 64, 128), (238, 240, 255), [(40, 54, 104), (28, 40, 82), (18, 26, 56), (8, 12, 30)], True),
    ((112, 192, 192), (242, 250, 222), (255, 250, 214), [(138, 184, 174), (96, 146, 136), (54, 100, 96), (30, 66, 64)], False),
    ((52, 72, 94), (158, 176, 176), (232, 236, 226), [(112, 132, 136), (78, 100, 106), (46, 64, 72), (24, 38, 46)], False),
    ((150, 92, 62), (255, 214, 134), (255, 238, 186), [(176, 112, 78), (130, 76, 52), (82, 46, 34), (44, 26, 20)], False),
]
COMPOSITIONS = ["mountains", "dunes", "lake"]

AVATAR_COLOURS = [((96, 132, 214), (212, 170, 255)), ((240, 150, 110), (255, 220, 150)),
                  ((92, 190, 160), (200, 240, 200)), ((140, 140, 160), (220, 220, 235)), ((220, 110, 150), (255, 190, 200))]


def lerp(a, b, t):
    return tuple(round(a[i] + (b[i] - a[i]) * t) for i in range(3))


def vertical_gradient(size, top, bottom):
    width, height = size
    mask = Image.linear_gradient("L").resize((width, height), Image.BICUBIC)
    return Image.composite(Image.new("RGB", size, bottom), Image.new("RGB", size, top), mask)


def ridge(width, base, amplitude, rnd, smooth=1.0):
    """y values of a rolling skyline: a few sines of different size, so every ridge is different."""
    waves = [(rnd.uniform(0.8, 1.6) * smooth, rnd.uniform(0, 6.28), 1.0),
             (rnd.uniform(2.0, 3.6) * smooth, rnd.uniform(0, 6.28), 0.45),
             (rnd.uniform(5.0, 9.0) * smooth, rnd.uniform(0, 6.28), 0.16)]
    return [base - amplitude * sum(a * math.sin(f * 2 * math.pi * x / width + p) for f, p, a in waves) for x in range(0, width + 8, 8)]


def draw_ridge(image, points, colour):
    draw = ImageDraw.Draw(image)
    width, height = image.size
    polygon = [(i * 8, y) for i, y in enumerate(points)] + [(width + 8, height), (0, height)]
    draw.polygon(polygon, fill=colour)


def add_sun(image, centre, radius, colour, night):
    width, height = image.size
    glow = Image.new("L", image.size, 0)
    gd = ImageDraw.Draw(glow)
    gd.ellipse([centre[0] - radius * 3, centre[1] - radius * 3, centre[0] + radius * 3, centre[1] + radius * 3], fill=120)
    glow = glow.filter(ImageFilter.GaussianBlur(radius * 1.6))
    image.paste(Image.new("RGB", image.size, colour), (0, 0), glow)
    disc = Image.new("L", image.size, 0)
    ImageDraw.Draw(disc).ellipse([centre[0] - radius, centre[1] - radius, centre[0] + radius, centre[1] + radius], fill=255)
    image.paste(Image.new("RGB", image.size, colour), (0, 0), disc.filter(ImageFilter.GaussianBlur(radius * 0.04)))
    if night:  # a few craters make it a moon
        draw = ImageDraw.Draw(image)
        for dx, dy, r in [(-0.3, -0.2, 0.18), (0.25, 0.1, 0.22), (-0.05, 0.35, 0.12)]:
            cx, cy = centre[0] + dx * radius, centre[1] + dy * radius
            draw.ellipse([cx - r * radius, cy - r * radius, cx + r * radius, cy + r * radius], fill=lerp(colour, (170, 176, 200), 0.5))


def add_stars(image, horizon, rnd):
    draw = ImageDraw.Draw(image)
    width, _ = image.size
    unit = max(1, width // 900)
    for _ in range(width // 5):
        x, y = rnd.randrange(width), rnd.randrange(int(horizon * 0.85))
        tone = rnd.randint(150, 255)
        r = unit * (2 if rnd.random() < 0.08 else 1)
        draw.ellipse([x, y, x + r, y + r], fill=(tone, tone, min(255, tone + 12)))


def landscape(scene, shape, long_side):
    rnd = random.Random(scene * 977 + 13)
    sky_top, sky_bottom, sun, layers, night = PALETTES[scene % len(PALETTES)]
    composition = COMPOSITIONS[(scene // len(PALETTES)) % len(COMPOSITIONS)]
    ratio = SHAPES[shape][0] / SHAPES[shape][1]
    width = long_side if ratio >= 1 else round(long_side * ratio)
    height = round(long_side / ratio) if ratio >= 1 else long_side
    width, height = width * SUPERSAMPLE, height * SUPERSAMPLE

    horizon = round(height * rnd.uniform(0.60, 0.70))
    image = vertical_gradient((width, height), sky_top, sky_bottom)
    if night:
        add_stars(image, horizon, rnd)
    sun_x = round(width * rnd.uniform(0.25, 0.75))
    sun_y = round(horizon - height * rnd.uniform(0.10, 0.30))
    add_sun(image, (sun_x, sun_y), round(min(width, height) * rnd.uniform(0.05, 0.085)), sun, night)

    smooth = 0.55 if composition == "dunes" else 1.0
    bases = [horizon - height * 0.10, horizon - height * 0.02, horizon + height * 0.06]
    amplitudes = [height * (0.045 if composition == "dunes" else 0.11), height * (0.04 if composition == "dunes" else 0.08),
                  height * (0.03 if composition == "dunes" else 0.05)]
    for index in range(3):
        draw_ridge(image, ridge(width, bases[index], amplitudes[index], rnd, smooth), layers[index])
        if index < 2:  # mist between the ridges
            mist = Image.new("L", image.size, 0)
            ImageDraw.Draw(mist).rectangle([0, int(bases[index] + amplitudes[index] * 0.2), width, int(bases[index] + height * 0.12)], fill=60)
            image.paste(Image.new("RGB", image.size, lerp(sky_bottom, (255, 255, 255), 0.35)), (0, 0), mist.filter(ImageFilter.GaussianBlur(height * 0.035)))
    if composition == "lake":
        water_top = int(horizon + height * 0.07)
        reflection = image.crop((0, 2 * water_top - height, width, water_top)).transpose(Image.FLIP_TOP_BOTTOM)
        reflection = Image.blend(reflection, Image.new("RGB", reflection.size, layers[2]), 0.28).filter(ImageFilter.GaussianBlur(height * 0.006))
        image.paste(reflection, (0, water_top))
        ripples = Image.new("L", image.size, 0)
        rd = ImageDraw.Draw(ripples)
        for _ in range(140):
            y = rnd.randint(water_top, height - 1)
            x = rnd.randint(0, width)
            span = rnd.randint(width // 40, width // 9)
            rd.line([(x, y), (x + span, y)], fill=rnd.randint(20, 70), width=max(1, SUPERSAMPLE))
        image.paste(Image.new("RGB", image.size, lerp(sky_bottom, (255, 255, 255), 0.4)), (0, 0), ripples.filter(ImageFilter.GaussianBlur(1.5)))
    else:
        # a darker foreground edge
        draw_ridge(image, ridge(width, height * 0.93, height * 0.02, rnd, 0.7), layers[3])

    # vignette and film grain, so it reads as a photograph
    vignette = Image.radial_gradient("L").resize(image.size, Image.BICUBIC)
    image = Image.composite(image, Image.new("RGB", image.size, (0, 0, 0)), ImageChops.invert(vignette).point(lambda v: 255 - v // 4))
    grain = Image.effect_noise(image.size, 9).convert("RGB")
    image = Image.blend(image, ImageChops.add(image, grain, 1.0, -128), 0.35)
    return image.resize((width // SUPERSAMPLE, height // SUPERSAMPLE), Image.LANCZOS)


def avatar(index):
    top, bottom = AVATAR_COLOURS[index % len(AVATAR_COLOURS)]
    size = 800
    image = vertical_gradient((size, size), top, bottom)
    draw = ImageDraw.Draw(image)
    body = lerp(top, (255, 255, 255), 0.55)
    skin = lerp((226, 178, 146), (140, 96, 72), (index * 37 % 100) / 100)
    draw.ellipse([size * 0.14, size * 0.62, size * 0.86, size * 1.35], fill=body)
    draw.rectangle([size * 0.43, size * 0.50, size * 0.57, size * 0.68], fill=skin)
    draw.ellipse([size * 0.30, size * 0.16, size * 0.70, size * 0.62], fill=skin)
    draw.pieslice([size * 0.28, size * 0.10, size * 0.72, size * 0.52], 180, 360, fill=lerp(skin, (40, 30, 30), 0.75))
    return image.filter(ImageFilter.GaussianBlur(1.2)).resize((400, 400), Image.LANCZOS)


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    for scene in range(SCENES):
        for shape in SHAPES:
            preview = landscape(scene, shape, LONG_SIDE)
            preview.save(OUT / f"s{scene:02d}-{shape}-preview.jpg", quality=84, optimize=True)
            scale = THUMB_SIDE / max(preview.size)
            preview.resize((round(preview.width * scale), round(preview.height * scale)), Image.LANCZOS).save(
                OUT / f"s{scene:02d}-{shape}-thumb.jpg", quality=82)
        print(f"scene {scene + 1}/{SCENES}", file=sys.stderr, end="\r")
    for index in range(5):
        avatar(index).save(OUT / f"person-{index}.jpg", quality=88)
    print(f"\nwrote {len(list(OUT.glob('*.jpg')))} images to {OUT}", file=sys.stderr)


if __name__ == "__main__":
    main()
