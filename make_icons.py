#!/usr/bin/env python3
"""Generate ikon Bukit Manager (logo Muse) & logo header Bukit.

Logo: monogram B garis emerald yang menyatu dengan dua kurva bukit dan
matahari lingkaran solid, di atas latar ivory krem. Profesional dan
elegan, tanpa emas mencolok/glow.

Ikon launcher (1.3.0, permintaan Alea): logo Muse — huruf M biru
(#0064E0) satu goresan melengkung gaya tulisan tangan di latar putih,
digambar sendiri dengan kurva Bezier. Nama aplikasi tetap Bukit Manager.
Logo header dashboard tetap monogram Bukit.

Menghasilkan:
- res/mipmap-*/ic_launcher.png + ic_launcher_round.png (legacy, logo Muse)
- res/mipmap-*/ic_launcher_foreground.png (adaptive, transparan, area aman)
- res/drawable-nodpi/logo_header.png (logo transparan header dashboard)
- ../logo-bukit-manager.png (presentasi 1024x1024, latar ivory)

Digambar vektor dengan supersampling 4x. Butuh Pillow (pip install pillow).
"""
import math
import os

from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.abspath(__file__))

IVORY = (247, 244, 236)
EMERALD = (14, 77, 58)
SAGE = (140, 168, 138)

DENSITIES = [
    ("mipmap-mdpi", 48, 108),
    ("mipmap-hdpi", 72, 162),
    ("mipmap-xhdpi", 96, 216),
    ("mipmap-xxhdpi", 144, 324),
    ("mipmap-xxxhdpi", 192, 432),
]


def cubic(p0, p1, p2, p3, steps=60):
    pts = []
    for i in range(steps + 1):
        t = i / steps
        u = 1 - t
        x = u**3 * p0[0] + 3 * u * u * t * p1[0] + 3 * u * t * t * p2[0] + t**3 * p3[0]
        y = u**3 * p0[1] + 3 * u * u * t * p1[1] + 3 * u * t * t * p2[1] + t**3 * p3[1]
        pts.append((x, y))
    return pts


def wave(x0, x1, y_base, amp, phase, steps=90):
    pts = []
    for i in range(steps + 1):
        t = i / steps
        x = x0 + (x1 - x0) * t
        y = y_base - amp * math.sin(phase + t * math.pi * 1.85)
        pts.append((x, y))
    return pts


def draw_logo(size, with_background=True, scale=1.0):
    """Logo di kanvas persegi; scale<1 mengecilkan emblem (area aman ikon)."""
    ss = 6
    s = size * ss
    img = Image.new("RGBA", (s, s), IVORY + (255,) if with_background else (0, 0, 0, 0))
    d = ImageDraw.Draw(img)

    # Ruang emblem terpusat; koordinat ternormalisasi 0..1 di dalam kotak emblem.
    box = s * scale
    ox = (s - box) / 2
    oy = (s - box) / 2

    def P(x, y):
        return (ox + x * box, oy + y * box)

    def line(pts, color, width_frac=0.021):
        d.line([P(x, y) for x, y in pts], fill=color + (255,),
               width=max(2, int(width_frac * box)), joint="curve")

    def dot(x, y, r_frac, color):
        cx, cy = P(x, y)
        r = r_frac * box
        d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=color + (255,))

    # --- Monogram B ---
    stem_x, top, mid, bottom = 0.345, 0.205, 0.445, 0.685
    # Batang vertikal dengan sedikit lengkung di kaki (menyatu ke bukit).
    line([(stem_x, top), (stem_x, bottom - 0.05)]
         + cubic((stem_x, bottom - 0.05), (stem_x, bottom + 0.015),
                 (stem_x + 0.045, bottom + 0.02), (stem_x + 0.085, bottom - 0.01)),
         EMERALD)
    # Serif atas kecil.
    line([(stem_x - 0.035, top), (stem_x + 0.055, top)], EMERALD)
    # Mangkuk atas B.
    line([(stem_x, top + 0.012), (0.455, top + 0.012)]
         + cubic((0.455, top + 0.012), (0.575, top + 0.02),
                 (0.585, mid - 0.045), (0.475, mid - 0.012))
         + [(stem_x, mid - 0.012)], EMERALD)
    # Mangkuk bawah B (lebih besar, membuka ke kurva bukit).
    line([(stem_x, mid + 0.012), (0.485, mid + 0.012)]
         + cubic((0.485, mid + 0.012), (0.625, mid + 0.03),
                 (0.645, bottom - 0.06), (0.52, bottom - 0.015))
         + cubic((0.52, bottom - 0.015), (0.465, bottom + 0.005),
                 (0.42, bottom + 0.005), (stem_x + 0.085, bottom - 0.01)),
         EMERALD)

    # --- Matahari solid ---
    dot(0.685, 0.335, 0.047, EMERALD)

    # --- Dua kurva bukit ---
    line(wave(0.175, 0.845, 0.735, 0.052, 0.15), EMERALD)
    line(wave(0.225, 0.795, 0.800, 0.042, 2.55), SAGE, width_frac=0.018)

    return img.resize((size, size), Image.LANCZOS)


MUSE_BLUE = (0, 100, 224)


def draw_muse_icon(size, with_background=True, scale=1.0):
    """Logo Muse: M biru satu goresan melingkar, latar putih kontras."""
    ss = 6
    s = size * ss
    img = Image.new("RGBA", (s, s),
                    (255, 255, 255, 255) if with_background else (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    box = s * scale
    ox = (s - box) / 2
    oy = (s - box) / 2

    def P(x, y):
        return (ox + x * box, oy + y * box)

    # Satu goresan kontinu: naik melengkung, turun ke lembah tengah,
    # naik lagi, lalu turun dengan ekor melengkung kecil.
    pts = []
    pts += cubic((0.20, 0.74), (0.22, 0.45), (0.27, 0.26), (0.36, 0.25))
    pts += cubic((0.36, 0.25), (0.44, 0.24), (0.44, 0.48), (0.50, 0.60))
    pts += cubic((0.50, 0.60), (0.55, 0.45), (0.58, 0.28), (0.66, 0.27))
    pts += cubic((0.66, 0.27), (0.75, 0.26), (0.76, 0.55), (0.80, 0.73))
    width = max(2, int(0.085 * box))
    # Lingkaran rapat sepanjang kurva: goresan mulus tanpa garis sambungan.
    r = width / 2
    for x, y in pts:
        cx, cy = P(x, y)
        d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=MUSE_BLUE + (255,))
    return img.resize((size, size), Image.LANCZOS)


def main():
    for folder, legacy, fg in DENSITIES:
        out_dir = os.path.join(ROOT, "res", folder)
        os.makedirs(out_dir, exist_ok=True)
        icon = draw_muse_icon(legacy, with_background=True, scale=0.92)
        icon.save(os.path.join(out_dir, "ic_launcher.png"))
        icon.save(os.path.join(out_dir, "ic_launcher_round.png"))
        # Foreground adaptive: emblem di area aman tengah (~66% dari 108dp).
        draw_muse_icon(fg, with_background=False, scale=0.62).save(
            os.path.join(out_dir, "ic_launcher_foreground.png"))
        print(folder, "ok")
    header_dir = os.path.join(ROOT, "res", "drawable-nodpi")
    os.makedirs(header_dir, exist_ok=True)
    draw_logo(512, with_background=False, scale=0.98).save(
        os.path.join(header_dir, "logo_header.png"))
    print("logo_header ok")
    draw_logo(1024, with_background=True, scale=0.88).save(
        os.path.join(ROOT, "..", "logo-bukit-manager.png"))
    print("logo presentasi ok")


if __name__ == "__main__":
    main()
