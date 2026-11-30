#!/usr/bin/env python3
"""Generate built-in high-res OG Launcher fallback art, logo, icon, and subtle UI SFX."""
from __future__ import annotations

import math
import os
import random
import struct
import wave
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter, ImageFont

PROJ = Path(__file__).resolve().parent
RES = PROJ / "app" / "src" / "main" / "res"
DRAWABLE_NODPI = RES / "drawable-nodpi"
MIPMAP = RES / "mipmap-xhdpi"
RAW = RES / "raw"

FONT_IMPACT = "/System/Library/Fonts/Supplemental/Impact.ttf"
FONT_DISPLAY = "/System/Library/Fonts/Supplemental/DIN Condensed Bold.ttf"


def load_font(path: str, size: int) -> ImageFont.FreeTypeFont:
    for p in (path, FONT_IMPACT, FONT_DISPLAY, "/System/Library/Fonts/Helvetica.ttc"):
        if os.path.exists(p):
            try:
                return ImageFont.truetype(p, size)
            except Exception:
                pass
    return ImageFont.load_default()


def vertical_grad(w: int, h: int, stops: list[tuple[float, tuple[int, int, int]]]) -> Image.Image:
    s = Image.new("RGB", (1, h))
    px = s.load()
    for y in range(h):
        t = y / max(1, h - 1)
        t0, c0 = stops[0]
        t1, c1 = stops[-1]
        for i in range(len(stops) - 1):
            if stops[i][0] <= t <= stops[i + 1][0]:
                t0, c0 = stops[i]
                t1, c1 = stops[i + 1]
                break
        f = (t - t0) / max(1e-6, t1 - t0)
        px[0, y] = tuple(int(c0[k] + (c1[k] - c0[k]) * f) for k in range(3))
    return s.resize((w, h), Image.Resampling.BILINEAR)


def radial_glow(img: Image.Image, cx: float, cy: float, radius: float, color: tuple[int, int, int], alpha: int = 160) -> Image.Image:
    w, h = img.size
    sw, sh = max(1, w // 4), max(1, h // 4)
    ov = Image.new("RGBA", (sw, sh), (0, 0, 0, 0))
    d = ImageDraw.Draw(ov)
    scx, scy, sr = cx / 4.0, cy / 4.0, radius / 4.0
    for i in range(26, 0, -1):
        frac = i / 26.0
        r = sr * frac
        a = int(alpha * ((1.0 - frac) ** 2.1))
        if a > 0:
            d.ellipse((scx - r, scy - r, scx + r, scy + r), fill=(color[0], color[1], color[2], a))
    ov = ov.filter(ImageFilter.GaussianBlur(radius=10)).resize((w, h), Image.Resampling.BILINEAR)
    return Image.alpha_composite(img.convert("RGBA"), ov)


def draw_harbour_cranes(img: Image.Image, seed: int, base_y: int) -> Image.Image:
    rng = random.Random(seed)
    w, h = img.size
    layer = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    # Distant buildings
    x = 0
    while x < w:
        bw = rng.randint(45, 130)
        bh = rng.randint(60, 210)
        d.rectangle((x, base_y - bh, x + bw - 3, h), fill=(10, 9, 13, 240))
        x += bw - 4
    # Iconic harbour cranes on the right & left
    for cx, ch, arm in [(int(w * 0.74), 290, 170), (int(w * 0.86), 340, -160), (int(w * 0.14), 240, 140)]:
        top_y = base_y - ch
        d.line((cx - 18, base_y, cx - 6, top_y), fill=(12, 10, 14, 255), width=6)
        d.line((cx + 18, base_y, cx + 6, top_y), fill=(12, 10, 14, 255), width=6)
        d.line((cx, top_y + 18, cx + arm, top_y - 34), fill=(14, 11, 15, 255), width=6)
        d.line((cx, top_y, cx + arm, top_y - 34), fill=(210, 32, 48, 130), width=2)
    return Image.alpha_composite(img.convert("RGBA"), layer)


def left_and_bottom_scrim(img: Image.Image) -> Image.Image:
    """Ensure left hero text and bottom dock always sit over rich dark contrast."""
    w, h = img.size
    h_scrim = Image.new("RGBA", (w, 1), (0, 0, 0, 0))
    px = h_scrim.load()
    for x in range(w):
        t = x / max(1, w - 1)
        a = int(210 * ((1.0 - t / 0.56) ** 1.5)) if t < 0.56 else 0
        px[x, 0] = (7, 6, 9, a)
    out = Image.alpha_composite(img.convert("RGBA"), h_scrim.resize((w, h), Image.Resampling.BILINEAR))

    v_scrim = Image.new("RGBA", (1, h), (0, 0, 0, 0))
    vpx = v_scrim.load()
    for y in range(h):
        t = y / max(1, h - 1)
        a = 0
        if t < 0.16:
            a = int(175 * ((1.0 - t / 0.16) ** 1.4))
        elif t > 0.64:
            a = int(225 * (((t - 0.64) / 0.36) ** 1.4))
        vpx[0, y] = (6, 5, 8, a)
    return Image.alpha_composite(out, v_scrim.resize((w, h), Image.Resampling.BILINEAR))


def katana_slash(img: Image.Image, p0: tuple[float, float], p1: tuple[float, float], col=(235, 32, 52), width=5) -> Image.Image:
    w, h = img.size
    glow = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    ImageDraw.Draw(glow).line((p0, p1), fill=(col[0], col[1], col[2], 210), width=width * 5)
    glow = glow.filter(ImageFilter.GaussianBlur(radius=16))
    core = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    ImageDraw.Draw(core).line((p0, p1), fill=(255, 245, 240, 235), width=width)
    return Image.alpha_composite(Image.alpha_composite(img.convert("RGBA"), glow), core)


def build_backgrounds() -> None:
    DRAWABLE_NODPI.mkdir(parents=True, exist_ok=True)
    W, H = 1920, 1080

    # 1. HOME: Stormy harbour + obsidian clouds + crimson horizon + dramatic right spotlight
    bg = vertical_grad(W, H, [(0.0, (12, 13, 18)), (0.45, (28, 30, 38)), (0.72, (72, 18, 26)), (1.0, (7, 5, 8))])
    bg = radial_glow(bg, W * 0.72, H * 0.42, 540, (130, 148, 168), alpha=125)
    bg = radial_glow(bg, W * 0.68, H * 0.68, 520, (220, 28, 48), alpha=165)
    bg = radial_glow(bg, W * 0.16, H * 0.32, 420, (200, 22, 44), alpha=110)
    bg = draw_harbour_cranes(bg, seed=11, base_y=int(H * 0.80))
    bg = left_and_bottom_scrim(bg)
    bg.convert("RGB").save(DRAWABLE_NODPI / "bg_home.jpg", "JPEG", quality=90, optimize=True)

    # 2. CINEMA: Warm bronze-crimson storm + gleaming katana blade
    cbg = vertical_grad(W, H, [(0.0, (10, 9, 13)), (0.48, (38, 20, 18)), (0.78, (88, 22, 26)), (1.0, (6, 5, 8))])
    cbg = radial_glow(cbg, W * 0.66, H * 0.36, 540, (220, 140, 72), alpha=145)
    cbg = radial_glow(cbg, W * 0.42, H * 0.44, 480, (220, 24, 48), alpha=140)
    cbg = katana_slash(cbg, (W * 0.34, H * 0.36), (W * 0.98, H * 0.28), col=(240, 185, 115), width=7)
    cbg = katana_slash(cbg, (W * 0.36, H * 0.38), (W * 0.98, H * 0.30), col=(230, 28, 48), width=2)
    cbg = draw_harbour_cranes(cbg, seed=22, base_y=int(H * 0.86))
    cbg = left_and_bottom_scrim(cbg)
    cbg.convert("RGB").save(DRAWABLE_NODPI / "bg_cinema.jpg", "JPEG", quality=90, optimize=True)

    # 3. APPS: Giant crimson blood moon over harbour cranes
    abg = vertical_grad(W, H, [(0.0, (8, 9, 14)), (0.48, (22, 24, 32)), (0.76, (68, 14, 24)), (1.0, (6, 5, 8))])
    abg = radial_glow(abg, W * 0.66, H * 0.28, 520, (235, 32, 46), alpha=200)
    moon = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    ImageDraw.Draw(moon).ellipse((W * 0.66 - 175, H * 0.28 - 175, W * 0.66 + 175, H * 0.28 + 175), fill=(218, 28, 42, 230))
    moon = moon.filter(ImageFilter.GaussianBlur(radius=2))
    abg = Image.alpha_composite(abg, moon)
    abg = draw_harbour_cranes(abg, seed=33, base_y=int(H * 0.82))
    abg = left_and_bottom_scrim(abg)
    abg.convert("RGB").save(DRAWABLE_NODPI / "bg_apps.jpg", "JPEG", quality=90, optimize=True)


def build_logo_and_icon() -> None:
    MIPMAP.mkdir(parents=True, exist_ok=True)
    # OG. brush-style top-left logo (transparent PNG)
    logo = Image.new("RGBA", (240, 110), (0, 0, 0, 0))
    glow = Image.new("RGBA", (240, 110), (0, 0, 0, 0))
    f = load_font(FONT_IMPACT, 88)
    ImageDraw.Draw(glow).text((16, 4), "OG.", font=f, fill=(235, 24, 42, 200))
    glow = glow.filter(ImageFilter.GaussianBlur(radius=9))
    logo = Image.alpha_composite(logo, glow)
    ImageDraw.Draw(logo).text((16, 4), "OG.", font=f, fill=(235, 34, 48, 255))
    logo.save(DRAWABLE_NODPI / "og_logo.png", "PNG")

    # App launcher icon
    ic = vertical_grad(192, 192, [(0.0, (24, 8, 12)), (1.0, (8, 5, 8))])
    ic = radial_glow(ic, 96, 96, 86, (225, 24, 48), alpha=180)
    d = ImageDraw.Draw(ic)
    d.rounded_rectangle((6, 6, 186, 186), radius=34, outline=(235, 34, 52, 220), width=5)
    fi = load_font(FONT_IMPACT, 92)
    bb = d.textbbox((0, 0), "OG", font=fi)
    d.text(((192 - (bb[2] - bb[0])) // 2, (192 - (bb[3] - bb[1])) // 2 - bb[1] - 4), "OG", font=fi, fill=(255, 242, 234, 255))
    ic.convert("RGB").save(MIPMAP / "ic_launcher.png", "PNG")


def write_wav(path: Path, samples: list[float], sr: int = 22050) -> None:
    RAW.mkdir(parents=True, exist_ok=True)
    with wave.open(str(path), "w") as wf:
        wf.setnchannels(1)
        wf.setsampwidth(2)
        wf.setframerate(sr)
        data = b"".join(struct.pack("<h", max(-32767, min(32767, int(s * 32767)))) for s in samples)
        wf.writeframes(data)


def build_sfx() -> None:
    sr = 22050
    # Subtle metallic katana tick for D-pad focus (45ms)
    n1 = int(sr * 0.045)
    s1 = []
    for i in range(n1):
        t = i / sr
        env = math.exp(-t * 95.0)
        val = (math.sin(2 * math.pi * 1180 * t) * 0.25 + math.sin(2 * math.pi * 2420 * t) * 0.14) * env
        s1.append(val)
    write_wav(RAW / "sfx_focus.wav", s1, sr)

    # Deep cinema bass + steel shimmer for OK select (130ms)
    n2 = int(sr * 0.13)
    s2 = []
    for i in range(n2):
        t = i / sr
        env_lo = math.exp(-t * 24.0)
        env_hi = math.exp(-t * 55.0)
        freq_lo = 135.0 * math.exp(-t * 6.0) + 52.0
        val = (math.sin(2 * math.pi * freq_lo * t) * 0.45 * env_lo
               + math.sin(2 * math.pi * 1640 * t) * 0.15 * env_hi)
        s2.append(val)
    write_wav(RAW / "sfx_select.wav", s2, sr)


if __name__ == "__main__":
    build_backgrounds()
    build_logo_and_icon()
    build_sfx()
    print("Generated default OG Launcher backdrops, logo, icon, and SFX.")
