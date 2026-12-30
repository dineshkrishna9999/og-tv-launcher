#!/usr/bin/env python3
"""Turn the stills in art/ into TV media: seamless 1080p loops, posters and matching app cards.

Needs ffmpeg, rsvg-convert, and: pip install opencv-python-headless numpy pillow

    python3 build_media.py                 # everything into media/
    python3 build_media.py cards           # cards only
    python3 build_media.py loops prime vlc # selected loops only

App logos are read from media/logos/, which git ignores because they are trademarks.
A card without a logo file gets a typeset name.
"""

from __future__ import annotations

import math
import subprocess
import sys
from concurrent.futures import ProcessPoolExecutor
from dataclasses import dataclass, field
from pathlib import Path

import cv2
import numpy as np
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).parent
ART = ROOT / "art"
MEDIA = ROOT / "media"
LOGOS = MEDIA / "logos"
FONT = ROOT / "app/src/main/res/font/outfit.ttf"

W, H = 1920, 1080
FPS = 30
SECONDS = 14
FRAMES = FPS * SECONDS
# Regions below are written in the coordinates of a 1024x576 preview of the art.
U = W / 1024
TAU = 2 * math.pi

WHITE = (255, 255, 255)


# ---------------------------------------------------------------- masks and noise

def poly(points, feather=14) -> np.ndarray:
    m = np.zeros((H, W), np.uint8)
    cv2.fillPoly(m, [np.int32(np.array(points, np.float32) * U)], 255)
    return cv2.GaussianBlur(m, (0, 0), feather * U).astype(np.float32) / 255


def box(x0, y0, x1, y1, feather=18) -> np.ndarray:
    return poly([(x0, y0), (x1, y0), (x1, y1), (x0, y1)], feather)


def blob(x, y, r) -> np.ndarray:
    yy, xx = np.mgrid[0:H, 0:W].astype(np.float32)
    d2 = ((xx - x * U) ** 2 + (yy - y * U) ** 2) / (r * U) ** 2
    return np.exp(-2.2 * d2)


def disc(x, y, r) -> np.ndarray:
    m = np.zeros((H, W), np.uint8)
    cv2.circle(m, (round(x * U), round(y * U)), round(r * U), 255, -1)
    return cv2.GaussianBlur(m, (0, 0), 8 * U).astype(np.float32) / 255


def widen(mask: np.ndarray, by=9) -> np.ndarray:
    """Grows a still region past the outline, so drifting sky never doubles a sharp edge."""
    k = round(by * U) * 2 + 1
    return cv2.GaussianBlur(cv2.dilate(mask, cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (k, k))), (0, 0), 4 * U)


def noise(seed: int, cells: int) -> np.ndarray:
    rng = np.random.default_rng(seed)
    small = rng.random((max(3, cells * 9 // 16), cells)).astype(np.float32)
    return cv2.resize(small, (W, H), interpolation=cv2.INTER_CUBIC)


# ---------------------------------------------------------------- scene description

@dataclass
class Flow:
    """Drifts a region by (vx, vy) preview pixels per loop: clouds, mist, smoke, fire."""
    mask: np.ndarray
    vx: float
    vy: float


@dataclass
class Sway:
    """Bends a region back and forth: grass, cloth, branches, water."""
    mask: np.ndarray
    ax: float
    ay: float = 0.0
    wave: float = 120.0
    cycles: int = 3
    vertical: bool = False


@dataclass
class Glow:
    """Lets a light breathe or flicker."""
    mask: np.ndarray
    amount: float
    harmonics: tuple = ((1, 1.0),)


@dataclass
class Drops:
    kind: str
    count: int
    area: tuple
    color: tuple
    seed: int = 1
    drift: tuple = (0.0, 0.0)
    size: tuple = (1.0, 2.4)
    strength: float = 0.8


@dataclass
class Scene:
    package: str | None
    label: str
    logo: str | None = None
    tint: tuple | None = None
    hold: list = field(default_factory=list)
    motion: list = field(default_factory=list)
    drops: list = field(default_factory=list)
    lightning: tuple | None = None
    card_y: int = 95
    logo_width: int = 270


FLICKER = ((3, 0.5), (7, 0.3), (13, 0.2))
BREATHE = ((1, 1.0),)
PULSE = ((2, 0.7), (3, 0.3))
TWINKLE = ((4, 0.6), (9, 0.4))


def scenes() -> dict[str, callable]:
    """Builders, not values: masks are large and each worker needs only its own scene."""
    return {
        "home": lambda: Scene(
            None, "Home",
            hold=[poly([(700, 185), (752, 138), (810, 172), (800, 200), (815, 340), (790, 400), (715, 400), (700, 330)], 8),
                  poly([(600, 410), (700, 375), (900, 380), (1024, 420), (1024, 576), (560, 576)], 12), disc(600, 212, 72)],
            motion=[Flow(box(-60, -40, 1090, 235), -26, 0), Flow(box(-60, 215, 600, 400, 30), 34, -2),
                    Sway(poly([(180, 470), (240, 375), (420, 340), (640, 318), (710, 350), (690, 400), (470, 480)], 16), 4.2, 0.6, 210, 3),
                    Sway(poly([(850, 330), (1000, 280), (1030, 290), (1030, 410), (880, 390)], 14), 4.0, 0.6, 180, 3),
                    Sway(poly([(805, 215), (930, 258), (890, 330), (855, 352), (815, 330)], 10), 3.2, 1.6, 90, 4),
                    Glow(blob(600, 205, 210), 0.05)],
            drops=[Drops("ember", 46, (150, 180, 1000, 480), (120, 190, 255), 3, (-70, -34), (0.7, 1.7), 0.55)]),
        "cinema": lambda: Scene(
            None, "Cinema",
            hold=[poly([(600, 60), (760, 20), (900, 60), (900, 330), (690, 320), (690, 230), (600, 215)], 14),
                  poly([(620, 395), (680, 310), (720, 395), (1024, 380), (1024, 576), (600, 576)], 10)],
            motion=[Flow(box(-60, -40, 640, 520, 40), 34, -3), Flow(poly([(760, 110), (1024, 90), (1060, 400), (720, 400)], 30), -24, -6),
                    Sway(poly([(600, 60), (760, 20), (900, 60), (900, 330), (690, 320), (690, 230), (600, 215)], 26), 2.6, 2.2, 420, 1),
                    Glow(blob(860, 330, 230), 0.12, FLICKER)],
            drops=[Drops("ember", 80, (560, 160, 1020, 500), (40, 90, 255), 5, (-46, -90), (0.5, 1.4), 0.9)],
            lightning=(880, 340, 150, (0.31, 0.36, 0.78))),
        "hotstar": lambda: Scene(
            "in.startv.hotstar", "JioHotstar", "jiohotstar.png", card_y=60, logo_width=300,
            hold=[poly([(762, 210), (835, 160), (904, 210), (930, 380), (910, 576), (680, 576), (690, 480), (755, 370)], 8),
                  poly([(455, 380), (1024, 330), (1024, 576), (455, 576)], 10), disc(755, 75, 60)],
            motion=[Flow(box(-60, 40, 1090, 235, 30), -26, 0), Flow(box(-60, 230, 480, 470, 40), 30, 0),
                    Glow(blob(755, 75, 150), 0.26, TWINKLE), Glow(blob(655, 340, 130), 0.10, PULSE),
                    Glow(poly([(520, 190), (620, 330), (700, 330), (800, 240), (700, 190)], 26), 0.20, ((2, 0.6), (3, -0.4)))],
            drops=[Drops("star", 60, (20, 10, 1010, 190), (255, 225, 215), 8, size=(0.6, 1.4), strength=0.7)]),
        "youtube": lambda: Scene(
            "com.google.android.youtube.tv", "YouTube", "yt.svg", card_y=70, logo_width=290,
            hold=[poly([(680, 110), (765, 82), (830, 115), (850, 280), (840, 400), (790, 465), (735, 465), (685, 385)], 9)],
            motion=[Sway(box(-60, 335, 1090, 600, 26), 3.2, 1.0, 26, 5, True), Flow(blob(470, 275, 150), 26, 0),
                    Glow(blob(890, 115, 90), 0.16, FLICKER), Glow(blob(820, 168, 46), 0.18, ((4, 0.6), (9, 0.4))),
                    Glow(blob(650, 225, 110), 0.13, ((5, 0.6), (11, 0.4))), Glow(box(540, 340, 1024, 576, 40), 0.10, PULSE)],
            drops=[Drops("rain", 330, (0, 0, 1024, 576), (205, 185, 180), 4, (-26, 0), (12, 30), 0.30)]),
        "netflix": lambda: Scene(
            "com.netflix.ninja", "Netflix", "nf.svg", card_y=110, logo_width=280,
            hold=[poly([(785, 225), (817, 208), (850, 228), (875, 360), (830, 395), (780, 390), (725, 355), (780, 310)], 7)],
            motion=[Flow(poly([(760, 130), (870, 120), (870, 300), (700, 370), (640, 350)], 24), -22, 16),
                    Glow(blob(810, 230, 180), 0.13, PULSE), Glow(box(420, 330, 1024, 460, 50), 0.10, BREATHE)],
            drops=[Drops("dust", 130, (650, 110, 890, 380), (120, 130, 255), 6, (-16, 18), (0.6, 1.5), 0.75),
                   Drops("leaf", 16, (460, 60, 1010, 470), (38, 28, 190), 7, (-120, 330), (3.4, 6.4), 0.95)]),
        "prime": lambda: Scene(
            "com.amazon.amazonvideo.livingroom", "Prime Video", "prime.svg", WHITE, card_y=95, logo_width=270,
            hold=[poly([(705, 180), (752, 146), (802, 178), (805, 280), (842, 365), (800, 425), (705, 420), (685, 265)], 8),
                  poly([(664, 345), (700, 372), (850, 395), (1024, 430), (1024, 576), (690, 576), (668, 430)], 8), disc(650, 238, 88)],
            motion=[Flow(box(-60, 150, 1090, 285, 24), 24, 0),
                    Sway(box(-60, 335, 1090, 600, 12), 5.0, 1.5, 22, 4, True), Glow(poly([(340, 370), (670, 360), (700, 500), (420, 460)], 30), 0.24, PULSE),
                    Glow(box(840, 325, 1024, 410, 20), 0.22, ((2, -0.7), (3, 0.3))), Glow(blob(650, 230, 200), 0.05)],
            drops=[Drops("star", 50, (20, 10, 1010, 160), (255, 235, 210), 9, size=(0.6, 1.3), strength=0.7)]),
        "ytmusic": lambda: Scene(
            "com.google.android.youtube.tvmusic", "YouTube Music", None, card_y=95,
            hold=[poly([(675, 245), (748, 180), (838, 215), (870, 440), (600, 480), (560, 330), (590, 305), (660, 350)], 8)],
            motion=[Flow(poly([(170, 190), (520, 260), (690, 260), (660, 410), (420, 410), (190, 300)], 24), -26, 5),
                    Sway(poly([(370, 0), (1030, 0), (1030, 230), (720, 240), (500, 200), (380, 120)], 22), 2.8, 1.4, 170, 3),
                    Glow(poly([(170, 190), (520, 260), (690, 260), (660, 410), (420, 410), (190, 300)], 30), 0.22, PULSE),
                    Glow(blob(800, 100, 330), 0.07)],
            drops=[Drops("leaf", 44, (60, 40, 1010, 520), (190, 130, 255), 11, (-300, 230), (2.0, 5.2), 0.85)]),
        "vlc": lambda: Scene(
            "org.videolan.vlc", "VLC", "vlcmediaplayer.svg", (255, 136, 0), card_y=95, logo_width=96,
            hold=[poly([(668, 185), (745, 130), (825, 180), (815, 230), (850, 330), (900, 440), (660, 500), (600, 435), (652, 330), (680, 225)], 8)],
            motion=[Flow(poly([(825, 185), (925, 185), (915, 365), (835, 365)], 10), 0, -64),
                    Flow(poly([(545, 60), (700, 10), (980, 20), (960, 170), (830, 170), (690, 180), (610, 260), (560, 200)], 34), 8, -44),
                    Sway(poly([(800, 380), (905, 430), (830, 480), (680, 490), (700, 430)], 14), 3.0, 1.0, 80, 4),
                    Glow(blob(870, 290, 260), 0.17, FLICKER)],
            drops=[Drops("ember", 150, (790, 0, 1000, 370), (40, 130, 255), 12, (30, -230), (0.45, 1.3), 1.0)]),
        "nova": lambda: Scene(
            "org.courville.nova", "NOVA", None, card_y=100,
            hold=[poly([(745, 232), (788, 196), (834, 230), (848, 370), (835, 445), (745, 445), (740, 300)], 8)],
            motion=[Flow(poly([(900, 60), (980, 110), (760, 330), (600, 450), (440, 430), (500, 310)], 34), -34, 18),
                    Sway(poly([(640, 0), (1030, 0), (1030, 120), (800, 120)], 20), 2.4, 1.2, 140, 3),
                    Glow(poly([(900, 60), (980, 110), (760, 330), (600, 450), (440, 430), (500, 310)], 50), 0.15, PULSE)],
            drops=[Drops("dust", 150, (470, 100, 930, 440), (215, 235, 190), 13, (-30, 16), (0.6, 1.6), 0.6)]),
        "livetv": lambda: Scene(
            "com.tcl.tv", "LIVE TV", None, card_y=100,
            hold=[poly([(738, 188), (787, 155), (838, 186), (890, 330), (840, 410), (1024, 500), (1024, 576), (440, 576), (640, 440), (735, 400), (725, 300)], 8),
                  poly([(520, 385), (640, 290), (650, 215), (700, 215), (735, 320), (735, 390)], 10)],
            motion=[Flow(box(-60, 300, 1090, 600, 26), -34, 0), Flow(box(-60, 90, 640, 250, 34), 20, 0),
                    Sway(poly([(800, 300), (892, 320), (880, 385), (810, 400)], 12), 3.0, 1.2, 80, 4),
                    Glow(box(655, -30, 690, 215, 12), 0.30, PULSE), Glow(blob(562, 262, 170), 0.09)],
            drops=[Drops("dust", 40, (560, 20, 800, 260), (150, 215, 255), 14, (6, -40), (0.6, 1.4), 0.6)]),
        "sendfiles": lambda: Scene(
            "com.yablio.sendfilestotv", "Send files", None, card_y=100,
            hold=[poly([(672, 210), (737, 166), (802, 206), (815, 350), (825, 470), (650, 490), (665, 330), (690, 250)], 8)],
            motion=[Sway(box(370, -30, 1090, 250, 40), 9.0, 0, 260, 2), Glow(box(360, 0, 700, 310, 60), 0.24, PULSE),
                    Glow(box(720, 0, 1024, 180, 60), 0.24, ((2, -0.7), (3, 0.3))),
                    Sway(poly([(405, 140), (560, 170), (680, 230), (675, 335), (590, 330), (450, 280)], 12), 2.0, 5.0, 900, 2),
                    Sway(box(-60, 385, 1090, 600, 14), 4.0, 1.0, 22, 4, True)],
            drops=[Drops("star", 90, (20, 10, 1010, 280), (235, 245, 235), 15, size=(0.6, 1.4), strength=0.7),
                   Drops("ember", 26, (400, 140, 700, 330), (190, 255, 190), 16, (-60, -30), (0.7, 1.6), 0.7)]),
        "smarttube": lambda: Scene(
            "org.smarttube.stable", "SmartTube", None, card_y=85,
            hold=[poly([(765, 250), (800, 228), (835, 250), (852, 330), (842, 395), (815, 418), (765, 395), (735, 360), (760, 300)], 8),
                  poly([(588, 100), (935, 100), (935, 200), (875, 200), (885, 370), (835, 370), (840, 195), (690, 195), (690, 370), (640, 370), (655, 195), (610, 195)], 6)],
            motion=[Flow(poly([(300, 60), (640, 120), (880, 130), (960, 340), (560, 350), (250, 260)], 40), -26, 0),
                    Sway(poly([(775, 370), (842, 375), (840, 400), (775, 400)], 8), 2.0, 0.6, 60, 4), Glow(blob(750, 240, 150), 0.10, PULSE)],
            drops=[Drops("snow", 330, (0, 0, 1024, 576), (255, 245, 240), 17, (-60, 0), (0.45, 1.5), 0.65)]),
        "mxplayer": lambda: Scene(
            "com.mxtech.videoplayer.ad", "MX Player", "mx.svg", card_y=75, logo_width=280,
            hold=[poly([(770, 188), (817, 152), (865, 185), (870, 300), (860, 415), (770, 415), (665, 375), (765, 290)], 8),
                  poly([(400, 490), (600, 400), (780, 385), (1024, 425), (1024, 576), (380, 576)], 10)],
            motion=[Flow(poly([(-40, -30), (1064, -30), (1064, 300), (-40, 300)], 30), -30, 0),
                    Sway(box(-60, 335, 720, 500, 18), 6.0, 3.0, 60, 3, True),
                    Sway(poly([(865, 260), (935, 320), (900, 385), (850, 390)], 12), 3.6, 1.6, 80, 5), Glow(blob(700, 180, 260), 0.10, FLICKER)],
            drops=[Drops("rain", 300, (0, 0, 1024, 576), (225, 200, 185), 18, (-90, 0), (14, 34), 0.30)],
            lightning=(705, 190, 260, (0.24, 0.29, 0.71))),
    }


# ---------------------------------------------------------------- rendering

def wave_of(harmonics, t: float, phase=0.0) -> float:
    return sum(a * math.sin(TAU * k * t + phase + k) for k, a in harmonics)


class Particles:
    """Every particle moves a whole number of lives per loop, so the last frame meets the first."""

    def __init__(self, d: Drops):
        self.d = d
        rng = np.random.default_rng(d.seed)
        x0, y0, x1, y1 = d.area
        self.x = rng.uniform(x0, x1, d.count)
        self.y = rng.uniform(y0, y1, d.count)
        self.phase = rng.random(d.count)
        self.size = rng.uniform(*d.size, d.count)
        self.depth = rng.random(d.count)
        self.spin = rng.uniform(0, TAU, d.count)
        self.lives = {"rain": rng.integers(13, 19, d.count), "snow": rng.integers(1, 3, d.count),
                      "star": rng.integers(2, 6, d.count), "leaf": np.ones(d.count, int)
                      }.get(d.kind, rng.integers(2, 4, d.count))

    def draw(self, t: float) -> np.ndarray:
        layer = np.zeros((H, W, 3), np.uint8)
        d = self.d
        _, y0, _, y1 = d.area
        for i in range(d.count):
            p = (self.phase[i] + t * self.lives[i]) % 1.0
            fade = math.sin(math.pi * p)
            x, y = self.x[i], self.y[i]
            shade = d.strength * (0.45 + 0.55 * self.depth[i])
            r = self.size[i] * U
            if d.kind in ("rain", "snow"):
                y = y0 - 40 + p * (y1 - y0 + 80)
                x += d.drift[0] * p
                fade = 1.0
            else:
                x += d.drift[0] * (p - 0.5) * (0.6 + 0.8 * self.depth[i])
                y += d.drift[1] * (p - 0.5) * (0.6 + 0.8 * self.depth[i])
            if d.kind in ("ember", "dust", "snow", "leaf"):
                x += 9 * math.sin(TAU * (p * 1.5) + self.spin[i])
            col = tuple(float(c) * shade * fade for c in d.color)
            cx, cy = int(x * U * 16), int(y * U * 16)
            if d.kind == "rain":
                length = self.size[i] * U
                slope = d.drift[0] / (y1 - y0)
                cv2.line(layer, (cx, cy), (cx + int(length * slope * 16), cy + int(length * 16)), col, 1, cv2.LINE_AA, 4)
            elif d.kind == "leaf":
                a = self.spin[i] + TAU * p * (1 if i % 2 else -1)
                squash = 0.25 + 0.6 * abs(math.cos(a * 1.7))
                cv2.ellipse(layer, (int(x * U), int(y * U)), (max(1, int(r)), max(1, int(r * squash))),
                            math.degrees(a), 0, 360, col, -1, cv2.LINE_AA)
            else:
                cv2.circle(layer, (cx, cy), int(r * 16), col, -1, cv2.LINE_AA, 4)
        out = cv2.GaussianBlur(layer, (0, 0), 0.8).astype(np.float32)
        if d.kind == "ember":
            out += 1.4 * cv2.GaussianBlur(layer, (0, 0), 5).astype(np.float32)
        return out


class Renderer:
    def __init__(self, name: str):
        self.scene = scenes()[name]()
        self.base = cv2.imread(str(ART / f"{name}.jpg")).astype(np.float32)
        keep = np.ones((H, W), np.float32)
        for h in self.scene.hold:
            keep *= 1 - np.clip(widen(h) * 1.25, 0, 1)
        self.flows = [m for m in self.scene.motion if isinstance(m, Flow)]
        self.sways = [m for m in self.scene.motion if isinstance(m, Sway)]
        self.glows = [m for m in self.scene.motion if isinstance(m, Glow)]
        for f in self.flows:
            f.mask = f.mask * keep
        for s in self.sways:
            # Cloth and dragon bend on purpose; only wide water regions must spare the figure.
            if s.vertical:
                s.mask = s.mask * keep
        self.yy, self.xx = np.mgrid[0:H, 0:W].astype(np.float32)
        self.offset = noise(21, 5)
        self.speed = 0.7 + 0.6 * noise(22, 7)
        self.wobble = noise(23, 26) * 1.6
        self.particles = [Particles(d) for d in self.scene.drops]
        rng = np.random.default_rng(1)
        # Fixed triangular dither: hides 8-bit banding and costs almost no bitrate.
        self.dither = (rng.random((H, W, 1)) - rng.random((H, W, 1))).astype(np.float32) * 0.8
        if self.scene.lightning:
            x, y, r, _ = self.scene.lightning
            self.flash = blob(x, y, r)[..., None]

    def sample(self, dx, dy):
        return cv2.remap(self.base, self.xx + dx, self.yy + dy, cv2.INTER_CUBIC, borderMode=cv2.BORDER_REFLECT)

    def frame(self, i: int) -> np.ndarray:
        t = i / FRAMES
        sx = np.zeros((H, W), np.float32)
        sy = np.zeros((H, W), np.float32)
        for s in self.sways:
            axis = self.yy if s.vertical else self.xx
            arg = TAU * (s.cycles * t - axis / (s.wave * U)) + self.wobble * 3
            sx += s.mask * s.ax * np.sin(arg)
            sy += s.mask * s.ay * np.cos(arg * 1.0)
        if self.flows:
            fx = sum(f.mask * f.vx for f in self.flows) * U * self.speed
            fy = sum(f.mask * f.vy for f in self.flows) * U * self.speed
            q1 = (t * 2 + self.offset) % 1.0
            q2 = (q1 + 0.5) % 1.0
            w1 = (1 - np.abs(2 * q1 - 1))[..., None]
            a = self.sample(sx - (q1 - 0.5) * fx, sy - (q1 - 0.5) * fy)
            b = self.sample(sx - (q2 - 0.5) * fx, sy - (q2 - 0.5) * fy)
            img = a * w1 + b * (1 - w1)
        else:
            img = self.sample(sx, sy)
        for k, g in enumerate(self.glows):
            img = img * (1 + g.mask[..., None] * g.amount * wave_of(g.harmonics, t, k))
        if self.scene.lightning:
            hit = sum(math.exp(-((t - at) * SECONDS / 0.09) ** 2) for at in self.scene.lightning[3])
            img = img * (1 + self.flash * 1.1 * hit)
        for p in self.particles:
            img = img + p.draw(t)
        return np.clip(img + self.dither, 0, 255).astype(np.uint8)


def target_paths(name: str, scene: Scene) -> tuple[Path, Path]:
    if scene.package:
        return MEDIA / "heroes" / f"{scene.package}.mp4", MEDIA / "heroes" / f"{scene.package}.jpg"
    return MEDIA / f"{name}.mp4", MEDIA / f"{name}.jpg"


def build_loop(name: str) -> str:
    cv2.setNumThreads(2)
    r = Renderer(name)
    video, poster = target_paths(name, r.scene)
    video.parent.mkdir(parents=True, exist_ok=True)
    enc = subprocess.Popen(
        ["ffmpeg", "-y", "-loglevel", "error", "-f", "rawvideo", "-pix_fmt", "bgr24", "-s", f"{W}x{H}", "-r", str(FPS),
         "-i", "-", "-vf", "scale=out_color_matrix=bt709:out_range=tv,format=yuv420p", "-c:v", "libx264", "-profile:v", "high",
         "-level", "4.1", "-preset", "slow", "-crf", "18", "-maxrate", "9M", "-bufsize", "12M", "-x264-params",
         "aq-mode=3:aq-strength=1.1:deblock=-1,-1", "-g", str(FPS * 2), "-colorspace", "bt709", "-color_primaries", "bt709",
         "-color_trc", "bt709", "-movflags", "+faststart", str(video)], stdin=subprocess.PIPE)
    for i in range(FRAMES):
        f = r.frame(i)
        if i == 0:
            # The poster is the first frame, so the switch from still to video is invisible.
            cv2.imwrite(str(poster), f, [cv2.IMWRITE_JPEG_QUALITY, 93])
        enc.stdin.write(f.tobytes())
    enc.stdin.close()
    if enc.wait():
        raise RuntimeError(f"ffmpeg failed for {name}")
    return f"{name}: {video.stat().st_size / 1e6:.1f} MB"


# ---------------------------------------------------------------- cards

CARD_W, CARD_H = 704, 396
CROP_X, CROP_W = 330, 694


def outfit(size: int, weight: int) -> ImageFont.FreeTypeFont:
    f = ImageFont.truetype(str(FONT), size)
    f.set_variation_by_axes([weight])
    return f


def load_logo(scene: Scene) -> Image.Image | None:
    path = LOGOS / scene.logo if scene.logo else None
    if path is None or not path.exists():
        return None
    if path.suffix == ".svg":
        png = subprocess.run(["rsvg-convert", "-w", "1200", str(path)], check=True, capture_output=True).stdout
        import io
        img = Image.open(io.BytesIO(png)).convert("RGBA")
    else:
        img = Image.open(path).convert("RGBA")
    a = np.array(img)
    if scene.tint:
        a[..., :3] = scene.tint
    else:
        # Black lettering disappears on dark art: make it white and keep the brand colours.
        a[a[..., :3].max(axis=2) < 40, :3] = 255
    img = Image.fromarray(a)
    return img.crop(img.getbbox())


def wordmark(name: str, scene: Scene) -> Image.Image:
    """Logo, or glyph plus name set in the launcher font."""
    logo = load_logo(scene)
    if logo is not None and name != "vlc":
        return logo.resize((scene.logo_width, round(logo.height * scene.logo_width / logo.width)), Image.LANCZOS)
    img = Image.new("RGBA", (CARD_W, CARD_H), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    if name == "vlc":
        g = logo.resize((92, round(logo.height * 92 / logo.width)), Image.LANCZOS) if logo else None
        if g:
            img.alpha_composite(g, (0, 0))
        d.text((112, 46), "VLC", font=outfit(74, 700), fill=WHITE, anchor="lm")
    elif name == "ytmusic":
        d.ellipse((0, 0, 88, 88), fill=(255, 0, 51))
        d.ellipse((17, 17, 71, 71), outline=WHITE, width=5)
        d.polygon([(37, 31), (37, 57), (60, 44)], fill=WHITE)
        d.text((104, 24), "YouTube", font=outfit(42, 600), fill=WHITE, anchor="lm")
        d.text((104, 66), "Music", font=outfit(42, 300), fill=WHITE, anchor="lm")
    elif name == "nova":
        d.text((0, 0), "N O V A", font=outfit(66, 700), fill=(196, 255, 236))
        d.text((3, 80), "VIDEO  PLAYER", font=outfit(25, 400), fill=(196, 255, 236, 200))
    elif name == "livetv":
        d.ellipse((0, 26, 24, 50), fill=(255, 64, 64))
        d.text((40, 38), "LIVE TV", font=outfit(68, 700), fill=(255, 236, 200), anchor="lm")
        d.text((42, 92), "DISH  &  HDMI", font=outfit(25, 400), fill=(255, 236, 200, 210), anchor="lm")
    elif name == "sendfiles":
        d.text((0, 0), "Send files", font=outfit(58, 600), fill=(214, 255, 220))
        d.text((2, 70), "to  TV", font=outfit(34, 300), fill=(214, 255, 220, 220))
    elif name == "smarttube":
        d.rounded_rectangle((0, 8, 92, 72), 18, fill=(255, 48, 48))
        d.polygon([(36, 25), (36, 55), (62, 40)], fill=WHITE)
        d.text((108, 40), "SmartTube", font=outfit(45, 600), fill=WHITE, anchor="lm")
    else:
        d.text((0, 0), scene.label, font=outfit(60, 600), fill=WHITE)
    return img.crop(img.getbbox())


def build_card(name: str) -> str:
    scene = scenes()[name]()
    art = Image.open(ART / f"{name}.jpg").convert("RGB")
    crop_h = CROP_W * CARD_H / CARD_W
    card = art.crop([round(v * U) for v in (CROP_X, scene.card_y, CROP_X + CROP_W, scene.card_y + crop_h)])
    a = np.asarray(card.resize((CARD_W, CARD_H), Image.LANCZOS)).astype(np.float32) / 255
    # Cards are small: lift the shadows a little so each colour reads from the sofa.
    a = np.power(a, 0.80)
    fade = np.linspace(0, 1, CARD_W, dtype=np.float32)
    a *= (0.42 + 0.58 * np.clip((fade - 0.22) / 0.34, 0, 1))[None, :, None]
    card = Image.fromarray((np.clip(a, 0, 1) * 255).astype(np.uint8)).convert("RGBA")
    mark = wordmark(name, scene)
    x, y = 42, (CARD_H - mark.height) // 2
    shadow = Image.new("RGBA", card.size, (0, 0, 0, 0))
    shadow.paste((0, 0, 0, 190), (x, y + 4), mark.getchannel("A"))
    blurred = cv2.GaussianBlur(np.array(shadow), (0, 0), 9)
    card.alpha_composite(Image.fromarray(blurred))
    card.alpha_composite(mark, (x, y))
    out = MEDIA / "cards" / f"{scene.package}.jpg"
    out.parent.mkdir(parents=True, exist_ok=True)
    card.convert("RGB").save(out, quality=94, subsampling=0)
    return f"card {name}"


def main() -> None:
    args = sys.argv[1:]
    names = [a for a in args if a not in ("cards", "loops")] or list(scenes())
    everything = "cards" not in args and "loops" not in args
    if everything or "cards" in args:
        for n in names:
            if n not in ("home", "cinema"):
                print(build_card(n))
    if everything or "loops" in args:
        with ProcessPoolExecutor(max_workers=6) as pool:
            for line in pool.map(build_loop, names):
                print(line, flush=True)
        # The Apps tab stays a still picture so scrolling the grid never shares time with a video decoder.
        Image.open(ART / "apps.jpg").save(MEDIA / "apps.jpg", quality=93)


if __name__ == "__main__":
    main()
