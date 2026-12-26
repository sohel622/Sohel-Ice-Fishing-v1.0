#!/usr/bin/env python3
"""Sohel Ice Fishing - artwork generator (Pillow only, no downloads).

Writes:
    assets/blue_fish.png, assets/orange_fish.png, assets/red_fish.png   (256x256)
    assets/ice_cube.png                                                (128x128)
    res/mipmap-*/ic_launcher.png                                       (48..192)

All shapes are drawn here in code - original artwork for this game.
"""
import os

from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = os.path.join(ROOT, "assets")
RES = os.path.join(ROOT, "res")

SS = 4  # supersample factor


def _rgba(c, a=255):
    return (c[0], c[1], c[2], a)


def make_fish(size, body, dark, belly, fin):
    """A cartoon fish facing right, transparent background."""
    S = size * SS
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    w_out = max(2, int(0.018 * S))

    # tail
    d.polygon([(0.26 * S, 0.50 * S), (0.03 * S, 0.24 * S), (0.10 * S, 0.50 * S),
               (0.03 * S, 0.76 * S)], fill=fin, outline=dark)
    # dorsal fin
    d.polygon([(0.36 * S, 0.36 * S), (0.50 * S, 0.12 * S), (0.64 * S, 0.32 * S)],
              fill=fin, outline=dark)
    # bottom fin
    d.polygon([(0.42 * S, 0.66 * S), (0.52 * S, 0.86 * S), (0.64 * S, 0.68 * S)],
              fill=fin, outline=dark)

    # body
    d.ellipse([0.18 * S, 0.30 * S, 0.90 * S, 0.72 * S], fill=body, outline=dark,
              width=w_out)
    # belly
    d.ellipse([0.28 * S, 0.50 * S, 0.84 * S, 0.70 * S], fill=belly)
    # back shade
    d.ellipse([0.24 * S, 0.30 * S, 0.84 * S, 0.50 * S], fill=_rgba(dark, 70))
    # body outline again so the belly does not eat it
    d.ellipse([0.18 * S, 0.30 * S, 0.90 * S, 0.72 * S], outline=dark, width=w_out)

    # gill line
    d.arc([0.62 * S, 0.38 * S, 0.80 * S, 0.64 * S], 250, 110, fill=dark, width=max(2, int(0.012 * S)))
    # eye
    ex, ey = 0.77 * S, 0.44 * S
    d.ellipse([ex - 0.062 * S, ey - 0.062 * S, ex + 0.062 * S, ey + 0.062 * S],
              fill=(255, 255, 255, 255), outline=dark, width=max(2, int(0.010 * S)))
    d.ellipse([ex - 0.028 * S, ey - 0.028 * S, ex + 0.028 * S, ey + 0.028 * S],
              fill=(18, 24, 34, 255))
    d.ellipse([ex + 0.006 * S, ey - 0.018 * S, ex + 0.020 * S, ey - 0.004 * S],
              fill=(255, 255, 255, 255))
    # mouth
    d.arc([0.80 * S, 0.50 * S, 0.90 * S, 0.62 * S], 20, 150, fill=dark,
          width=max(2, int(0.012 * S)))
    # shine on the back
    d.ellipse([0.42 * S, 0.35 * S, 0.62 * S, 0.43 * S], fill=(255, 255, 255, 70))

    return img.resize((size, size), Image.LANCZOS)


def make_ice_cube(size):
    S = size * SS
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    r = int(0.18 * S)
    d.rounded_rectangle([0.08 * S, 0.08 * S, 0.92 * S, 0.92 * S], radius=r,
                        fill=(176, 226, 250, 255), outline=(120, 180, 220, 255),
                        width=max(2, int(0.02 * S)))
    d.rounded_rectangle([0.16 * S, 0.16 * S, 0.84 * S, 0.84 * S], radius=int(0.14 * S),
                        fill=(206, 240, 255, 255))
    d.polygon([(0.18 * S, 0.52 * S), (0.50 * S, 0.18 * S), (0.66 * S, 0.18 * S),
               (0.30 * S, 0.60 * S)], fill=(255, 255, 255, 150))
    d.ellipse([0.58 * S, 0.60 * S, 0.72 * S, 0.74 * S], fill=(255, 255, 255, 120))
    return img.resize((size, size), Image.LANCZOS)


def rounded_gradient(size, top, bottom, radius):
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    grad = Image.new("RGBA", (1, size))
    for y in range(size):
        t = y / float(size - 1)
        c = tuple(int(top[i] * (1 - t) + bottom[i] * t) for i in range(3))
        grad.putpixel((0, y), (c[0], c[1], c[2], 255))
    grad = grad.resize((size, size))
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, size - 1, size - 1], radius=radius,
                                           fill=255)
    img.paste(grad, (0, 0), mask)
    return img


def make_launcher(size, fish):
    S = size * SS
    img = rounded_gradient(S, (46, 120, 180), (10, 34, 60), int(0.22 * S))
    d = ImageDraw.Draw(img)
    # icy ring
    d.ellipse([0.06 * S, 0.06 * S, 0.94 * S, 0.94 * S], outline=(200, 236, 255, 200),
              width=max(2, int(0.02 * S)))
    # bubbles
    for bx, by, br in ((0.18, 0.22, 0.045), (0.82, 0.30, 0.03), (0.24, 0.78, 0.028),
                       (0.78, 0.76, 0.04)):
        d.ellipse([(bx - br) * S, (by - br) * S, (bx + br) * S, (by + br) * S],
                  fill=(255, 255, 255, 90))
    f = fish.resize((int(0.86 * S), int(0.86 * S)), Image.LANCZOS)
    img.alpha_composite(f, (int(0.07 * S), int(0.07 * S)))
    return img.resize((size, size), Image.LANCZOS)


def main():
    os.makedirs(ASSETS, exist_ok=True)

    blue = make_fish(256, (46, 140, 224), (18, 74, 140), (150, 205, 245), (30, 110, 190))
    orange = make_fish(256, (245, 150, 30), (150, 78, 8), (255, 215, 140), (220, 120, 15))
    red = make_fish(256, (214, 50, 50), (120, 18, 18), (250, 150, 140), (180, 35, 35))

    blue.save(os.path.join(ASSETS, "blue_fish.png"))
    orange.save(os.path.join(ASSETS, "orange_fish.png"))
    red.save(os.path.join(ASSETS, "red_fish.png"))
    make_ice_cube(128).save(os.path.join(ASSETS, "ice_cube.png"))

    for folder, px in (("mipmap-mdpi", 48), ("mipmap-hdpi", 72), ("mipmap-xhdpi", 96),
                       ("mipmap-xxhdpi", 144), ("mipmap-xxxhdpi", 192)):
        d = os.path.join(RES, folder)
        os.makedirs(d, exist_ok=True)
        make_launcher(px, blue).save(os.path.join(d, "ic_launcher.png"))

    print("assets written to", ASSETS)


if __name__ == "__main__":
    main()
