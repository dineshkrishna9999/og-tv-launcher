#!/usr/bin/env python3
"""Generate built-in high-res OG Launcher fallback art, logo, icon, and subtle UI SFX."""
from __future__ import annotations

import math
import os
import struct
import wave
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter, ImageFont

PROJ = Path(__file__).resolve().parent
ART = PROJ / "art"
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


def build_backgrounds() -> None:
    """Built-in scenes, shown until the media folder on the TV is ready."""
    DRAWABLE_NODPI.mkdir(parents=True, exist_ok=True)
    for name in ("home", "cinema", "apps"):
        Image.open(ART / f"{name}.jpg").save(DRAWABLE_NODPI / f"bg_{name}.jpg", quality=88, optimize=True)


def build_banner() -> None:
    """Card that Google TV shows for this launcher."""
    art = Image.open(ART / "home.jpg").convert("RGB").crop((620, 60, 1900, 780)).resize((640, 360), Image.Resampling.LANCZOS)
    logo = Image.open(DRAWABLE_NODPI / "og_logo_large.png")
    logo = logo.resize((250, round(logo.height * 250 / logo.width)), Image.Resampling.LANCZOS)
    art.paste(logo, (20, 110), logo)
    art.save(DRAWABLE_NODPI / "tv_banner.jpg", quality=90, optimize=True)


def build_large_logo() -> None:
    """Same OG mark as the top bar, large enough for the full-screen intro."""
    size = (1000, 480)
    font = load_font(FONT_IMPACT, 380)
    glow = Image.new("RGBA", size, (235, 24, 42, 0))
    ImageDraw.Draw(glow).text((500, 235), "OG.", font=font, fill=(235, 24, 42, 170), anchor="mm")
    logo = glow.filter(ImageFilter.GaussianBlur(radius=30))
    face = vertical_grad(*size, [(0.0, (255, 92, 92)), (0.45, (235, 34, 48)), (1.0, (140, 10, 24))]).convert("RGBA")
    mask = Image.new("L", size, 0)
    ImageDraw.Draw(mask).text((500, 235), "OG.", font=font, fill=255, anchor="mm")
    logo.paste(face, (0, 0), mask)
    logo.save(DRAWABLE_NODPI / "og_logo_large.png", optimize=True)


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

    # Power-on: one deep hit, then a blade shimmer that opens and fades (1.5 s)
    s3 = []
    for i in range(int(sr * 1.5)):
        t = i / sr
        sweep = 2 * math.pi * (46 * t + 58 * (1 - math.exp(-t * 9.0)) / 9.0)
        hit = math.sin(sweep) * 0.62 * math.exp(-t * 3.4)
        shimmer_env = min(1.0, t / 0.22) * math.exp(-max(0.0, t - 0.22) * 3.6)
        shimmer = sum(math.sin(2 * math.pi * f * t + f) * a for f, a in
                      ((587.3, 0.07), (880.0, 0.055), (1174.7, 0.04), (1760.0, 0.025), (2349.3, 0.012))) * shimmer_env
        fade_out = min(1.0, (1.5 - t) / 0.15)
        s3.append((hit + shimmer) * fade_out)
    write_wav(RAW / "sfx_intro.wav", s3, sr)


if __name__ == "__main__":
    build_backgrounds()
    build_logo_and_icon()
    build_large_logo()
    build_banner()
    build_sfx()
    print("Generated default OG Launcher backdrops, logo, icon, and SFX.")
