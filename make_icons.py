#!/usr/bin/env python3
"""Generate ikon Bukit Manager: bukit berlapis hijau + matahari terakota di atas krem pasir.

Menghasilkan PNG legacy (ic_launcher.png) dan foreground adaptive icon
(ic_launcher_foreground.png, transparan) untuk semua densitas.
Butuh Pillow (pip install pillow).
"""
import math
import os

from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.abspath(__file__))
CREAM = (244, 233, 216, 255)
SUN = (224, 120, 64, 255)
HILL_LIGHT = (46, 158, 99, 255)
HILL_MID = (27, 122, 77, 255)
HILL_DARK = (11, 61, 46, 255)

# densitas: (folder, ukuran legacy 48dp, ukuran foreground 108dp)
DENSITIES = [
    ("mipmap-mdpi", 48, 108),
    ("mipmap-hdpi", 72, 162),
    ("mipmap-xhdpi", 96, 216),
    ("mipmap-xxhdpi", 144, 324),
    ("mipmap-xxxhdpi", 192, 432),
]


def hill_points(size, base_y, amp, phase):
    """Titik poligon bukit bergelombang dari kiri ke kanan lalu turun ke bawah."""
    pts = [(0, size), (0, base_y)]
    steps = 64
    for i in range(steps + 1):
        x = size * i / steps
        y = base_y - amp * (0.5 + 0.5 * math.sin(phase + i / steps * math.pi * 2.2))
        pts.append((x, y))
    pts.append((size, size))
    return pts


def draw_scene(size, background):
    """Gambar adegan bukit pada kanvas size x size (supersampled 4x)."""
    ss = 4
    s = size * ss
    img = Image.new("RGBA", (s, s), background)
    d = ImageDraw.Draw(img)
    # Matahari terakota kanan atas.
    cx, cy, r = s * 0.70, s * 0.30, s * 0.15
    d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=SUN)
    # Tiga lapis bukit.
    d.polygon(hill_points(s, s * 0.66, s * 0.16, 0.4), fill=HILL_LIGHT)
    d.polygon(hill_points(s, s * 0.78, s * 0.15, 2.2), fill=HILL_MID)
    d.polygon(hill_points(s, s * 0.90, s * 0.13, 4.0), fill=HILL_DARK)
    return img.resize((size, size), Image.LANCZOS)


def main():
    for folder, legacy, fg in DENSITIES:
        out_dir = os.path.join(ROOT, "res", folder)
        os.makedirs(out_dir, exist_ok=True)
        # Legacy: latar krem penuh.
        draw_scene(legacy, CREAM).save(os.path.join(out_dir, "ic_launcher.png"))
        draw_scene(legacy, CREAM).save(os.path.join(out_dir, "ic_launcher_round.png"))
        # Adaptive foreground: transparan, adegan di area aman tengah (~66%).
        canvas = Image.new("RGBA", (fg, fg), (0, 0, 0, 0))
        inner = int(fg * 0.72)
        scene = draw_scene(inner, (0, 0, 0, 0))
        offset = (fg - inner) // 2
        canvas.paste(scene, (offset, offset), scene)
        canvas.save(os.path.join(out_dir, "ic_launcher_foreground.png"))
        print(folder, "ok")


if __name__ == "__main__":
    main()
