"""Generates the launcher icon layers, splash icon and Play Store icon from design/sahu-robot.png.

Run from the repo root:  python design/tools/make_icons.py   (needs Pillow + numpy)
Outputs go straight into app/src/main/res; design/sahu-robot.png is only read.
"""
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parents[2]
SRC = ROOT / "design" / "sahu-robot.png"
RES = ROOT / "app" / "src" / "main" / "res"
BG = (0x0B, 0x11, 0x17, 255)
CYAN = (0x5E, 0xE3, 0xF9, 255)

# Measured from the source image (1024 px): blank visor and head crop (above the neck).
VISOR = (273, 179, 748, 488)
HEAD = (165, 66, 855, 548)
CHIN = 512  # below this row the dark neck collar starts; it is removed so the head ends on its own curve
DENSITIES = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}


def quad(p0, p1, p2, n=40):
    return [((1 - t) ** 2 * p0[0] + 2 * (1 - t) * t * p1[0] + t * t * p2[0],
             (1 - t) ** 2 * p0[1] + 2 * (1 - t) * t * p1[1] + t * t * p2[1]) for t in (i / n for i in range(n + 1))]


def face_strokes():
    """Idle face (smiling eyes + small smile), same geometry as SahuRobot.drawFace, in source pixels."""
    l, t, r, b = VISOR
    vw, vh = r - l, b - t
    cx = (l + r) / 2
    ew, eye_y, mouth_y = vw * 0.17, t + vh * 0.44, t + vh * 0.72
    paths = []
    for x in (cx - vw * 0.21, cx + vw * 0.21):
        paths.append(quad((x - ew / 2, eye_y + ew * 0.12), (x, eye_y - ew * 0.5), (x + ew / 2, eye_y + ew * 0.12)))
    paths.append(quad((cx - vw * 0.05, mouth_y), (cx, mouth_y + vw * 0.045), (cx + vw * 0.05, mouth_y)))
    return paths, vw * 0.032


def draw_face(size, color, glow):
    """RGBA layer with the face; SS = supersampled for smooth strokes."""
    ss = 4
    layer = Image.new("RGBA", (size[0] * ss, size[1] * ss), (0, 0, 0, 0))
    paths, width = face_strokes()
    d = ImageDraw.Draw(layer)
    if glow:
        halo = Image.new("RGBA", layer.size, (0, 0, 0, 0))
        hd = ImageDraw.Draw(halo)
        for p in paths:
            hd.line([(x * ss, y * ss) for x, y in p], fill=color[:3] + (110,), width=int(width * 3.2 * ss), joint="curve")
        layer = Image.alpha_composite(layer, halo.filter(ImageFilter.GaussianBlur(width * ss)))
        d = ImageDraw.Draw(layer)
    for p in paths:
        pts = [(x * ss, y * ss) for x, y in p]
        d.line(pts, fill=color, width=int(width * ss), joint="curve")
        for x, y in (pts[0], pts[-1]):  # round caps
            rr = width * ss / 2
            d.ellipse((x - rr, y - rr, x + rr, y + rr), fill=color)
    return layer.resize(size, Image.LANCZOS)


def drop_neck(img):
    """Clear the dark collar under the chin (keeps the white shell's own rounded bottom edge)."""
    a = np.array(img)
    lum = a[..., :3].max(axis=2)
    a[CHIN:, ..., 3] = np.where(lum[CHIN:] < 110, 0, a[CHIN:, ..., 3])
    a[538:, ..., 3] = 0  # collar highlights below the shell
    return Image.fromarray(a, "RGBA")


def head_with_face():
    src = drop_neck(Image.open(SRC).convert("RGBA"))
    return Image.alpha_composite(src, draw_face(src.size, CYAN, glow=True)).crop(HEAD)


def monochrome_head():
    """White glyph: head silhouette with the visor cut out and the face drawn back in."""
    src = drop_neck(Image.open(SRC).convert("RGBA"))
    alpha = np.array(src)[..., 3]
    # The glass is a rounded rectangle; cut it out whole so reflections don't leave streaks in the glyph.
    hole = Image.new("L", src.size, 0)
    ImageDraw.Draw(hole).rounded_rectangle(VISOR, radius=95, fill=255)
    out = np.zeros(alpha.shape + (4,), dtype=np.uint8)
    out[..., :3] = 255
    out[..., 3] = np.where(np.array(hole) > 0, 0, alpha)
    glyph = Image.fromarray(out, "RGBA")
    glyph = Image.alpha_composite(glyph, draw_face(src.size, (255, 255, 255, 255), glow=False))
    return glyph.crop(HEAD)


def place(img, canvas_px, fit_px, bg=(0, 0, 0, 0)):
    """Center img on a square canvas, scaled so its width is fit_px."""
    scale = fit_px / img.width
    small = img.resize((round(img.width * scale), round(img.height * scale)), Image.LANCZOS)
    canvas = Image.new("RGBA", (canvas_px, canvas_px), bg)
    canvas.alpha_composite(small, ((canvas_px - small.width) // 2, (canvas_px - small.height) // 2))
    return canvas


def main():
    head = head_with_face()
    mono = monochrome_head()
    # Adaptive icon: 108 dp canvas, 66 dp safe zone. Head is wide, so 64 dp wide keeps the ear rings inside the mask.
    for name, k in DENSITIES.items():
        px = round(108 * k)
        out = RES / f"mipmap-{name}"
        out.mkdir(parents=True, exist_ok=True)
        place(head, px, round(64 * k)).save(out / "ic_launcher_foreground.webp", lossless=True)
        place(mono, px, round(60 * k)).save(out / "ic_launcher_monochrome.webp", lossless=True)
    # Splash (Android 12 rules): 288 dp icon area, content inside a 192 dp circle. nodpi at xxhdpi scale.
    (RES / "drawable-nodpi").mkdir(exist_ok=True)
    place(head, 864, 520).save(RES / "drawable-nodpi" / "splash_icon.webp", lossless=True)
    # Play Store listing icon (uploaded in the console, not packaged).
    place(head, 512, 340, BG).convert("RGB").save(ROOT / "design" / "play-store-icon-512.png")
    print("icons written")


if __name__ == "__main__":
    main()
