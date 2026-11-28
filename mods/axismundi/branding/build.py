#!/usr/bin/env python3
"""Axis Mundi branding kit builder.

Regenerates every file under export/, the checks/ sheets and brand-guide.html from:
  - src/*.txt          hand-authored pixel maps (symbol-16 is the spec's map, verbatim)
  - the sprite maps and scene rules in this file (scripted renders, no image generators)
  - fonts/             pinned google/fonts files (see fonts/README.md)

Needs Python 3.9+ with: pillow, fonttools, brotli, resvg_py (see README.md).
Run:  python3 build.py
"""
import base64
import io
import json
import math
from pathlib import Path

from PIL import Image
from fontTools import subset as ftsubset
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer
import resvg_py

ROOT = Path(__file__).resolve().parent
SRC = ROOT / "src"
EXP = ROOT / "export"
CHK = ROOT / "checks"
FONTS = ROOT / "fonts"

# ---------------------------------------------------------------- palette (spec §4)
PAL = {
    "void": "#120E1F", "chip": "#2A2430", "deepslate": "#3B3B45", "stone": "#7A7A80",
    "bone": "#F2EFE6", "muted": "#A9A4B8", "endstone": "#DCD7A0", "chorus": "#9B6BD6",
    "grass": "#5DA130", "netherrack": "#A8322A", "nether-text": "#E85D4A", "lava": "#FF7A1A",
    "ink": "#14121A",
    "light-grass": "#3B6E1F", "light-chorus": "#6A3FB0", "light-lava": "#A84A00", "light-nether": "#9E2A20",
}


def mix(a, b, t):
    a = [int(a[i:i + 2], 16) for i in (1, 3, 5)]
    b = [int(b[i:i + 2], 16) for i in (1, 3, 5)]
    return "#" + "".join(f"{round(x + (y - x) * t):02X}" for x, y in zip(a, b))


# Pixel letters. The first ten are spec §5; the rest are art-only tints of palette tokens.
LET = {
    "K": PAL["ink"], "P": PAL["chorus"], "V": PAL["void"], "B": PAL["bone"], "E": PAL["endstone"],
    "G": PAL["grass"], "S": PAL["stone"], "D": PAL["deepslate"], "N": PAL["netherrack"], "L": PAL["lava"],
    "C": PAL["chip"], "M": PAL["muted"], "g": PAL["light-grass"],
    "h": mix(PAL["netherrack"], PAL["void"], 0.68),   # nether haze (cavern air)
    "e": mix(PAL["endstone"], PAL["chip"], 0.45),     # end stone underside
    "X": "#000000",                                   # placeholder for one-colour marks
}

# ---------------------------------------------------------------- text-pair registry (spec §4)
PAIRS = {}  # (fg, bg, large) -> [where]


def pair(fg, bg, where, large=False):
    PAIRS.setdefault((fg, bg, large), []).append(where)
    return PAL[fg]


# ---------------------------------------------------------------- deterministic noise
def _h(i, seed=0):
    x = (i * 374761393 + seed * 668265263 + 0x9E3779B9) & 0xFFFFFFFF
    x = ((x ^ (x >> 13)) * 1274126177) & 0xFFFFFFFF
    return ((x ^ (x >> 16)) & 0xFFFFFF) / 0x1000000


def h2(i, j, seed=0):
    return _h((i * 73856093) ^ (j * 19349663), seed)


def _fade(f):
    return f * f * (3 - 2 * f)


def noise1(x, seed=0):
    i = math.floor(x)
    f = _fade(x - i)
    return _h(i, seed) * (1 - f) + _h(i + 1, seed) * f


def noise2(x, y, seed=0):
    i, j = math.floor(x), math.floor(y)
    fx, fy = _fade(x - i), _fade(y - j)
    a = h2(i, j, seed) * (1 - fx) + h2(i + 1, j, seed) * fx
    b = h2(i, j + 1, seed) * (1 - fx) + h2(i + 1, j + 1, seed) * fx
    return a * (1 - fy) + b * fy


def fbm1(x, seed=0):
    return (noise1(x, seed) * 0.6 + noise1(x * 2.1, seed + 1) * 0.3 + noise1(x * 4.3, seed + 2) * 0.1)


BAYER = [[0, 8, 2, 10], [12, 4, 14, 6], [3, 11, 1, 9], [15, 7, 13, 5]]


def dither(c, r, t):
    """True with density t (0..1), ordered 4x4."""
    return (BAYER[r % 4][c % 4] + 0.5) / 16 < t


# ---------------------------------------------------------------- pixel maps
def read_map(name):
    rows = [ln.rstrip("\n") for ln in (SRC / name).read_text().splitlines() if ln and not ln.startswith("#")]
    return [list(r) for r in rows]


def map_text(g):
    return "\n".join("".join(r) for r in g) + "\n"


STARS32 = [(4, 6), (3, 25), (6, 9)]
LAVA32 = [(25, 6), (27, 23), (27, 24)]
ISLET32 = [(r, c) for r in (6, 7) for c in range(21, 26)]


def derive32(m16):
    """Spec §5: double the 16 map, then recolour pixels inside the doubled grid only."""
    g = [[m16[r // 2][c // 2] for c in range(32)] for r in range(32)]
    inner = lambda c: 2 <= c <= 29 and not 13 <= c <= 18
    for r in range(4, 28):                      # 1-px ink outline either side of the 4-px spine
        g[r][13] = g[r][18] = "K"
    for r in range(2, 8):                       # End band: clear the doubled star and islet
        for c in range(2, 30):
            if inner(c) and not 12 <= c <= 19 and g[r][c] in "BE":
                g[r][c] = "P"
    for r, c in STARS32:
        g[r][c] = "B"
    for r, c in ISLET32:
        g[r][c] = "E"
    for r in (8, 9):                            # End/Overworld seam: 2-row checker
        for c in range(2, 30):
            if inner(c):
                g[r][c] = "V" if (r + c) % 2 == 0 else "P"
    for r in (20, 21):                          # Overworld/Nether seam: 2-row checker
        for c in range(2, 30):
            if inner(c):
                g[r][c] = "D" if (r + c) % 2 == 0 else "N"
    for c in range(2, 30):                      # blackstone seam row under the Nether's top dither
        if inner(c):
            g[22][c] = "C"
    for r in range(22, 30):                     # Nether: exactly 3 lava pixels
        for c in range(2, 30):
            if g[r][c] == "L":
                g[r][c] = "N"
    for r, c in LAVA32:
        g[r][c] = "L"
    return g


def mono32(g):
    """One-colour symbol: outline ring, spine and caps, stars, islet, lava and the seam dither."""
    m = [["."] * 32 for _ in range(32)]
    for r in range(32):
        for c in range(32):
            k = g[r][c]
            ring = (r < 2 or r > 29 or c < 2 or c > 29) and k != "."
            spine = k == "B" and 12 <= c <= 19
            seam = (r in (8, 9) and k == "V") or (r in (20, 21) and k == "D")
            if ring or spine or seam or (r, c) in STARS32 + LAVA32 + ISLET32:
                m[r][c] = "X"
    return m


def pix_png(g, scale, colors=LET):
    h, w = len(g), len(g[0])
    im = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    px = im.load()
    for r in range(h):
        for c in range(w):
            k = g[r][c]
            if k not in (".", None):
                col = colors[k]
                px[c, r] = (int(col[1:3], 16), int(col[3:5], 16), int(col[5:7], 16), 255)
    if scale != 1:
        im = im.resize((w * scale, h * scale), Image.NEAREST)
    return im


def pix_rects(g, x0, y0, cell, colors=LET):
    """Pixel grid -> SVG, one path per colour, horizontal runs merged."""
    paths = {}
    for r, row in enumerate(g):
        c = 0
        while c < len(row):
            k = row[c]
            if k in (".", None):
                c += 1
                continue
            e = c
            while e + 1 < len(row) and row[e + 1] == k:
                e += 1
            w = (e - c + 1) * cell
            paths.setdefault(colors[k], []).append(f"M{x0 + c * cell} {y0 + r * cell}h{w}v{cell}h-{w}z")
            c = e + 1
    body = "".join(f'<path fill="{col}" d="{"".join(ds)}"/>' for col, ds in sorted(paths.items()))
    return f'<g shape-rendering="crispEdges">{body}</g>'


def save_png(im, path):
    path.parent.mkdir(parents=True, exist_ok=True)
    im.save(path, optimize=True)


# ---------------------------------------------------------------- fonts and outlined text
class Face:
    def __init__(self, path, axes=None):
        f = TTFont(path, recalcTimestamp=False)
        if axes:
            f = instancer.instantiateVariableFont(f, axes)
        self.font = f
        self.gs = f.getGlyphSet()
        self.cmap = f.getBestCmap()
        self.upm = f["head"].unitsPerEm
        self.cap = f["OS/2"].sCapHeight
        self.hmtx = f["hmtx"]

    def glyph(self, ch):
        return self.cmap.get(ord(ch), ".notdef")

    def width(self, text, size, track=0.0):
        s = size / self.upm
        return sum(self.hmtx[self.glyph(ch)][0] for ch in text) * s + track * max(0, len(text) - 1)

    def path(self, text, size, x, y, track=0.0):
        """Outline `text` with its baseline at y and its advance origin at x."""
        s = size / self.upm
        pen = SVGPathPen(self.gs, ntos=lambda v: f"{v:.2f}".rstrip("0").rstrip("."))
        cx = x
        for ch in text:
            g = self.glyph(ch)
            self.gs[g].draw(TransformPen(pen, (s, 0, 0, -s, cx, y)))
            cx += self.hmtx[g][0] * s + track
        return pen.getCommands()


_faces = {}


def face(name):
    if name not in _faces:
        spec = {
            "jersey": ("jersey15/Jersey15-Regular.ttf", None),
            "inter400": ("inter/Inter[opsz,wght].ttf", {"wght": 400, "opsz": 14}),
            "inter600": ("inter/Inter[opsz,wght].ttf", {"wght": 600, "opsz": 14}),
            "inter700": ("inter/Inter[opsz,wght].ttf", {"wght": 700, "opsz": 14}),
            "mono500": ("jetbrainsmono/JetBrainsMono[wght].ttf", {"wght": 500}),
            "mono700": ("jetbrainsmono/JetBrainsMono[wght].ttf", {"wght": 700}),
        }[name]
        _faces[name] = Face(FONTS / spec[0], spec[1])
    return _faces[name]


def text(fname, s, size, x, y, fill, anchor="start", track=0.0):
    f = face(fname)
    w = f.width(s, size, track)
    if anchor == "middle":
        x -= w / 2
    elif anchor == "end":
        x -= w
    return f'<path fill="{fill}" d="{f.path(s, size, x, y, track)}"/>', w


def cap_px(fname, size):
    f = face(fname)
    return f.cap / f.upm * size


def ystr(v):
    return f"−{-v}" if v < 0 else str(v)


# ---------------------------------------------------------------- wordmark (spec §6)
WORD = "AXIS MUNDI"
FPX = 50          # Jersey 15: one font-pixel is 50 units (cap height 750 = 15 px)


def wordmark(x, baseline, cap, fill):
    """AXIS MUNDI outlined in Jersey 15, +1 font-pixel tracking, the I of AXIS drawn as the spine glyph.
    x is the left ink edge. Returns (svg, ink_width)."""
    jf = face("jersey")
    s = cap / jf.cap
    pen = SVGPathPen(jf.gs, ntos=lambda v: f"{v:.3f}".rstrip("0").rstrip("."))
    u = -FPX                      # every glyph has a 1-font-pixel left bearing; start the ink at x
    rects = []
    last_rsb = 0
    for i, ch in enumerate(WORD):
        if i == 2:                # spine glyph: 4-fpx caps, 1 fpx tall; 2-fpx bar (32-px symbol proportions)
            for (a, b, c, d) in ((1, 0, 5, 1), (2, 1, 4, 14), (1, 14, 5, 15)):
                rects.append((u + a * FPX, b * FPX, (c - a) * FPX, (d - b) * FPX))
            adv = 6 * FPX
            last_rsb = FPX
        else:
            g = jf.glyph(ch)
            jf.gs[g].draw(TransformPen(pen, (s, 0, 0, -s, x + u * s, baseline)))
            adv = jf.hmtx[g][0]
            last_rsb = adv - (jf.hmtx[g][1] + (jf.font["glyf"][g].xMax - jf.font["glyf"][g].xMin)) if ch != " " else 0
        u += adv + (FPX if i < len(WORD) - 1 else 0)
    d = pen.getCommands()
    for (rx, ry, rw, rh) in rects:
        X, Y = x + rx * s, baseline - (ry + rh) * s
        d += f"M{X:.3f} {Y:.3f}h{rw * s:.3f}v{rh * s:.3f}h{-rw * s:.3f}z"
    ink_w = (u - last_rsb) * s
    return f'<path fill="{fill}" d="{d}"/>', ink_w


def wordmark_width(cap):
    return wordmark(0, 0, cap, "#000")[1]


# ---------------------------------------------------------------- SVG helpers
def svg_doc(w, h, body, bg=None, title=None):
    t = f"<title>{title}</title>" if title else ""
    b = f'<rect width="{w}" height="{h}" fill="{bg}"/>' if bg else ""
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" '
            f'viewBox="0 0 {w} {h}">{t}{b}{body}</svg>\n')


def write(path, s):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(s)


def render(svg, path):
    png = resvg_py.svg_to_bytes(svg_string=svg, skip_system_fonts=True)
    im = Image.open(io.BytesIO(png))
    im.load()
    save_png(im, path)
    return im


def symbol_svg(x, y, px, g32, g16=None, colors=LET):
    """Symbol at integer scale: 16/32 px from the 16 map, 64 px and up from the 32 map."""
    if px <= 32 and g16 is not None:
        return pix_rects(g16, x, y, px // 16, colors)
    return pix_rects(g32, x, y, px // 32, colors)


def ychip(x, yc, label, dot, fs, where):
    """Spec §8: JetBrains Mono 700 bone on chip, 1-px deepslate stroke, 2-px radius, 6-px layer dot."""
    k = fs / 14                                   # scales the type and padding only; stroke, radius and dot stay fixed
    pad, dd, gap = round(10 * k), 6, round(7 * k)
    t, w = text("mono700", label, fs, 0, 0, pair("bone", "chip", where))
    h = round(fs * 1.65)
    W = round(pad + dd + gap + w + pad)
    sw = 1
    y0 = round(yc - h / 2)
    base = y0 + h / 2 + cap_px("mono700", fs) / 2
    tx = x + pad + dd + gap
    t, _ = text("mono700", label, fs, tx, base, PAL["bone"])
    return (f'<g><rect x="{x + sw / 2}" y="{y0 + sw / 2}" width="{W - sw}" height="{h - sw}" rx="2" '
            f'fill="{PAL["chip"]}" stroke="{PAL["deepslate"]}" stroke-width="{sw}"/>'
            f'<circle cx="{x + pad + dd / 2:.2f}" cy="{y0 + h / 2:.2f}" r="{dd / 2:.2f}" fill="{PAL[dot]}"/>{t}</g>'), W, h


# ---------------------------------------------------------------- the world column (spec §3, §10)
BANDS = {"nether": (-400, -273), "lower": (-272, -65), "overworld": (-64, 319), "upper": (320, 639), "end": (640, 895)}
TICKS = [(700, "chorus"), (480, "chorus"), (64, "grass"), (-180, "lava"), (-300, "lava")]
# Feature X positions are in cells from the column centre, so they stay in frame at every zoom.
VILLAGE_C, FORTRESS_C, DRAGON_C, DRAGON_Y = -19, 15, -22, 815.0

HOUSE = ["...C...", "..CCC..", ".CCCCC.", "CCCCCCC", ".EEEEE.", ".EKEKE.", ".EEEEE."]
CHURCH = ["..C..", ".CCC.", "CCCCC", ".EEE.", ".EKE.", ".EEE.", ".EEE.", ".EKE.", ".EEE.", ".EEE."]
TREE = [".GGG.", "GGGGG", "GgGGG", "GGGgG", ".GGG.", "..C..", "..C.."]
def make_dragon():
    """The End dragon, side-on, wings spread: a solid chorus body (it must read against the End sky),
    ink ribs and shading inside it, a bone eye. 40 x 15 cells, drawn from simple shapes so it stays editable."""
    W, H = 40, 15
    g = [["."] * W for _ in range(H)]

    def put(c, r, k):
        if 0 <= c < W and 0 <= r < H:
            g[r][c] = k

    def line(x0, y0, x1, y1, k):
        n = max(abs(x1 - x0), abs(y1 - y0))
        for i in range(n + 1):
            put(int(round(x0 + (x1 - x0) * i / n)), int(round(y0 + (y1 - y0) * i / n)), k)

    def wing(sx, tx, ex):
        """A wing: solid membrane from the shoulder (sx, row 9) out to a tip (tx, 0) and a trailing point
        (ex, 9), with a scalloped trailing edge and three ink ribs fanning from the shoulder."""
        for r in range(0, 10):
            t = r / 9
            a, b = tx + (sx - tx) * t, tx + (ex - tx) * t
            if r > 3 and r % 3 == 0:
                b -= 2                                    # scallop notch
            for c in range(int(round(min(a, b))), int(round(max(a, b))) + 1):
                put(c, r, "P")
        for e in (tx, (tx + ex) // 2 + (1 if tx < sx else -1), ex):
            line(sx, 9, e, 1 if e == tx else 7, "K")
    wing(14, 5, 27)                                        # near wing, tip forward
    wing(27, 36, 15)                                       # far wing, tip back
    for r in (9, 10, 11):                                  # body
        for c in range(9, 31):
            put(c, r, "P")
    for c in range(11, 30):
        put(c, 11, "K")                                    # belly shade
    for r, c0, c1 in ((9, 31, 36), (10, 31, 34), (10, 35, 38)):   # tail, narrowing, with a tip
        for c in range(c0, c1 + 1):
            put(c, r, "P")
    for c in range(31, 36):
        put(c, 9, "P")
    put(38, 9, "P"); put(39, 8, "P")
    for r, c0, c1 in ((8, 4, 10), (7, 2, 9), (6, 1, 7)):   # neck rising into the head
        for c in range(c0, c1 + 1):
            put(c, r, "P")
    for r, c0, c1 in ((6, 0, 5), (7, 0, 3)):               # head with an open jaw
        for c in range(c0, c1 + 1):
            put(c, r, "P")
    put(0, 7, "."); put(1, 8, "P"); put(0, 8, "P"); put(2, 8, "K")
    put(3, 6, "B"); put(4, 5, "P"); put(5, 5, "P"); put(2, 5, "P"); put(3, 5, "P")   # horn and eye
    for c in (12, 13, 24, 25):                             # legs
        put(c, 12, "P"); put(c, 13, "P")
    return ["".join(r) for r in g]


DRAGON_MAP = make_dragon()


def surface(wx, bpc):
    h = 72 + 80 * (fbm1(wx / (14 * bpc), 11) - 0.5) + 70 * math.exp(-((wx - 16 * bpc) / (9 * bpc)) ** 2)
    flat = 68.0
    span = 18 * bpc
    d = abs(wx - VILLAGE_C * bpc)
    if d < span:
        h = flat
    elif d < span * 1.6:
        t = (d - span) / (span * 0.6)
        h = flat + (h - flat) * _fade(t)
    return h


def island(wx, bpc):
    """Main End island in cell-relative size: returns (top, bottom) or None."""
    hw = 22 * bpc
    if abs(wx) >= hw:
        return None
    u = abs(wx) / hw
    top = 702 + (1 - u) * 0.8 * bpc - u ** 6 * 2 * bpc
    bot = top - (1.2 + 9 * (1 - u * u) ** 0.8 * (0.85 + 0.3 * noise1(wx / (3 * bpc), 5))) * bpc
    return top, bot


def outer_islands(bpc):
    out = []
    for i in range(-9, 10):
        if i == 0:
            continue
        cx = i * 17 * bpc + (h2(i, 3) - 0.5) * 8 * bpc
        if abs(cx) < 30 * bpc:
            continue
        cy = 650 + h2(i, 4) * 140
        if h2(i, 6) < 0.25:
            continue
        out.append((cx, cy, (3 + h2(i, 5) * 5) * bpc))
    return out


def material(wx, wy, c, r, bpc, isl):
    if wy >= 640:                                     # End
        top_bot = island(wx, bpc)
        if top_bot and top_bot[1] <= wy <= top_bot[0]:
            return "E" if wy > (top_bot[0] + top_bot[1]) / 2 else "e"
        for cx, cy, hw in isl:
            if abs(wx - cx) < hw:
                u = abs(wx - cx) / hw
                top = cy + bpc * 0.6
                bot = cy - (0.6 + 3 * (1 - u * u)) * bpc
                if bot <= wy <= top:
                    return "E" if wy > cy - bpc * 0.6 else "e"
        hh = h2(c * 7 + 3, r * 13 + 1, 21)
        return "B" if hh < 0.006 else "P" if hh < 0.009 else "C"
    if wy >= 320:                                     # upper transition: darkening sky, end-stone islets
        t = (wy - 320) / 320
        if t > 0.2:
            n = noise2(wx / (3.5 * bpc), wy / (1.4 * bpc), 31)
            if n > 0.9 - 0.14 * t:
                return "E" if noise2(wx / (3.5 * bpc), (wy + bpc) / (1.4 * bpc), 31) > 0.9 - 0.14 * t else "e"
        steps = ["M", "S", "D", "C"]
        v = t * 3
        b = min(2, int(v))
        return steps[b + 1] if dither(c, r, v - b) else steps[b]
    if wy >= -64:                                     # Overworld
        h = surface(wx, bpc)
        if wy > h:
            n = noise1(wx / (7 * bpc), 41)
            if n > 0.6 and abs(wy - 196) < bpc * (1.0 + 2.5 * (n - 0.6)):
                return "B"
            return "M"
        depth = (h - wy) / bpc
        if depth < 1:
            return "G"
        if depth > 3 and noise2(wx / (5 * bpc), wy / (2.5 * bpc), 51) > 0.8:
            return "C"
        if wy < 0:
            return "D"
        if wy < 8:
            return "D" if dither(c, r, 1 - wy / 8) else "S"
        return "S"
    if wy >= -272:                                    # lower transition: deepslate into blackstone
        t = (wy + 272) / 208
        if noise2(wx / (6 * bpc), wy / (1.6 * bpc), 61) > 0.6 + 0.4 * t:
            return "L" if h2(c, r, 62) < 0.04 else "N"
        return "D" if dither(c, r, 0.15 + 0.85 * t) else "C"
    v = wy + 400                                      # Nether (vanilla 0..127)
    if v < max(1.0, bpc):
        return "C"
    ceil = 104 + 8 * noise1(wx / (6 * bpc), 71)
    if v > ceil:
        return "C" if h2(c, r, 72) < 0.08 else "N"
    floor = 26 + 36 * (fbm1(wx / (9 * bpc), 73) - 0.5) * 2
    if v < floor:
        return "C" if h2(c, r, 74) < 0.06 else "N"
    if v <= 31:
        return "L"
    return "h"


class Column:
    """A cutaway of one world column, as a grid of cells; world Y maps linearly to rows."""

    def __init__(self, cols, rows, ytop, ybot, xc=0, edges=True, features=True, dragon_c=DRAGON_C):
        """xc: the column centre, in cells from world X 0."""
        self.cols, self.rows, self.ytop, self.ybot = cols, rows, ytop, ybot
        self.bpc = (ytop - ybot) / rows
        self.xc = xc * self.bpc
        self.dragon_c = dragon_c
        isl = outer_islands(self.bpc)
        self.g = [[material(self.wx(c), self.wy(r), c, r, self.bpc, isl) for c in range(cols)] for r in range(rows)]
        if features:
            self.features()
        if edges:
            for r in range(rows):
                if h2(r, 1, 81) < 0.45:
                    self.g[r][0] = None
                if h2(r, 2, 81) < 0.45:
                    self.g[r][cols - 1] = None

    def wx(self, c):
        return self.xc + (c - self.cols / 2 + 0.5) * self.bpc

    def wy(self, r):
        return self.ytop - (r + 0.5) * self.bpc

    def cell(self, wx, wy):
        return int(math.floor((wx - self.xc) / self.bpc + self.cols / 2)), int(math.floor((self.ytop - wy) / self.bpc))

    def stamp(self, sprite, c0, r_bottom, center=True):
        h, w = len(sprite), len(sprite[0])
        cx = c0 - w // 2 if center else c0
        for i, row in enumerate(sprite):
            for j, k in enumerate(row):
                rr, cc = r_bottom - (h - 1) + i, cx + j
                if k != "." and 0 <= rr < self.rows and 0 <= cc < self.cols:
                    self.g[rr][cc] = k

    def features(self):
        b = self.bpc
        # village on the flattened plateau
        VILLAGE_X = VILLAGE_C * b
        c, r = self.cell(VILLAGE_X, surface(VILLAGE_X, b))
        for dc, spr in ((-13, TREE), (-7, HOUSE), (0, CHURCH), (7, HOUSE), (13, TREE), (18, HOUSE)):
            self.stamp(spr, c + dc, r - 1)
        for dc in (-28, -22, 26, 33):               # a few trees on the ridge
            wx = VILLAGE_X + (dc + 0.5) * b
            cc, rr = self.cell(wx, surface(wx, b))
            self.stamp(TREE, cc, rr - 1)
        dragon_at = None
        dragon = DRAGON_MAP
        cc, rr = self.cell(self.dragon_c * b, DRAGON_Y)
        fits = cc - len(dragon[0]) // 2 >= 1 and cc + len(dragon[0]) // 2 < self.cols - 1
        if fits and self.ybot < DRAGON_Y < self.ytop:   # only where it fits whole; never pushed out of the End
            dragon_at = (cc, max(rr, len(dragon) + 1))
        # End: obsidian pillars with crystals on the main island, the dragon, the portal platform
        for dc, hgt in ((-15, 11), (-9, 15), (-4, 9), (6, 13), (11, 10), (16, 14)):
            wx = (dc + 0.5) * b
            tb = island(wx, b)
            if not tb:
                continue
            cc, rr = self.cell(wx, tb[0])
            if self.ytop > 702:
                hgt = max(3, min(hgt, int(0.5 * (self.ytop - 702) / b)))
            pillar = [".B.", "PBP", ".P."] + ["PVV"] * hgt
            if dragon_at and abs(cc - dragon_at[0]) <= len(dragon[0]) // 2 + 1 and dragon_at[1] >= rr - (hgt + 3):
                continue                            # the dragon flies in front of this pillar's spot
            self.stamp(pillar, cc, rr)
        cc, rr = self.cell(100, 689)                # End portal platform, Y 689 (spec §3)
        if self.ytop >= 689 >= self.ybot:
            self.stamp(["VVVVV"], cc, rr)
        if dragon_at:
            self.stamp(dragon, *dragon_at)
        # Nether fortress over the lava sea
        cc, rr = self.cell(FORTRESS_C * b, -400 + 66)
        lava_r = self.cell(0, -400 + 30)[1]
        fort = self.fortress(max(4, lava_r - rr))
        self.stamp(fort, cc, rr + len(fort) - 1 - 6)

    @staticmethod
    def fortress(legs):
        w = 44
        tower = ["K.K..K.K", "KKKKKKKK", "KKKKKKKK", "KLKKKKLK", "KKKKKKKK", "KLKKKKLK"]
        rows = [["."] * w for _ in range(6 + 2 + legs)]
        for i, tr in enumerate(tower):
            for j, k in enumerate(tr):
                rows[i][4 + j] = k
        for j in range(w):
            rows[6][j] = "K" if j % 2 or j < 2 or j > w - 3 else "C"
            rows[7][j] = "K"
        for j in range(w):
            if j % 9 in (1, 2, 3):
                for i in range(8, 8 + legs):
                    rows[i][j] = "K"
            elif j % 9 in (0, 4):
                rows[8][j] = "K"
        return ["".join(r) for r in rows]


def column_svg(x, y, cols, rows, cell, ytop=895, ybot=-400, ticks=True, fs=16, where="column", xc=0,
               axis=True, tick_side="right", edges=True, dragon_c=DRAGON_C):
    col = Column(cols, rows, ytop, ybot, xc=xc, edges=edges, dragon_c=dragon_c)
    out = [pix_rects(col.g, x, y, cell)]
    H = rows * cell
    ax = x + (cols // 2) * cell
    aw = max(2, cell // 3)
    if axis:
        out.append(f'<rect x="{ax - aw // 2}" y="{y}" width="{aw}" height="{H}" fill="{PAL["bone"]}"/>')
    if ticks:
        for v, dot in TICKS:
            if not (ybot < v < ytop):
                continue
            ty = y + (ytop - v) / (ytop - ybot) * H
            tw = max(8, cell * 2)
            out.append(f'<rect x="{ax - tw // 2}" y="{round(ty) - aw // 2}" width="{tw}" height="{aw}" fill="{PAL["bone"]}"/>')
            chip, W, _ = ychip(0, 0, "", dot, fs, where)  # measure
            lbl = f"Y {ystr(v)}"
            chip, W, _ = ychip(0, ty, lbl, dot, fs, where)
            gx = ax + tw // 2 + 6 if tick_side == "right" else ax - tw // 2 - 6 - W
            out.append(f'<g transform="translate({gx} 0)">{chip}</g>')
    return "".join(out)


# ---------------------------------------------------------------- compositions
def lockup(kind, sym, theme, g32, g16):
    """Returns (svg_body, w, h) with clear space (0.5 x symbol) included."""
    cap = sym / 1.4
    gap = 0.5 * cap
    ww = wordmark_width(cap)
    cl = 0.5 * sym
    cols = {"dark": (LET, PAL["bone"], PAL["void"]), "light": (LET, PAL["ink"], PAL["bone"]),
            "mono-bone": ({**LET, "X": PAL["bone"]}, PAL["bone"], None),
            "mono-ink": ({**LET, "X": PAL["ink"]}, PAL["ink"], None)}[theme]
    colors, wfill, bg = cols
    gs = mono32(g32) if theme.startswith("mono") else g32
    g1 = None if theme.startswith("mono") else g16
    if kind == "horizontal":
        w, h = math.ceil(sym + gap + ww + 2 * cl), math.ceil(sym + 2 * cl)
        sx, sy = round(cl), round(cl)
        wm, _ = wordmark(sx + sym + gap, sy + sym / 2 + cap / 2, cap, wfill)
    else:
        w, h = math.ceil(max(sym, ww) + 2 * cl), math.ceil(sym + gap + cap + 2 * cl)
        sx, sy = round((w - sym) / 2), round(cl)
        wm, _ = wordmark((w - ww) / 2, sy + sym + gap + cap, cap, wfill)
    body = symbol_svg(sx, sy, sym, gs, g1, colors) + wm
    return body, w, h, bg


def compose_lockup_at(kind, sym, theme, g32, g16, x, y):
    body, w, h, bg = lockup(kind, sym, theme, g32, g16)
    return f'<g transform="translate({x} {y})">{body}</g>', w, h


def build():
    for d in (EXP, CHK):
        d.mkdir(parents=True, exist_ok=True)
    m16 = read_map("symbol-16.txt")
    assert len(m16) == 16 and all(len(r) == 16 for r in m16)
    m32 = derive32(m16)
    marks = EXP / "marks"
    write(marks / "symbol-16.txt", map_text(m16))
    write(marks / "symbol-32.txt", map_text(m32))
    write(marks / "symbol.svg", svg_doc(32, 32, pix_rects(m32, 0, 0, 1), title="Axis Mundi symbol"))
    write(marks / "symbol-mono.svg", svg_doc(32, 32, pix_rects(mono32(m32), 0, 0, 1, {**LET, "X": PAL["ink"]}),
                                             title="Axis Mundi symbol, one colour"))
    for px in (16, 32):
        save_png(pix_png(m16, px // 16), marks / f"symbol-{px}.png")
    for px in (64, 128, 256, 512, 1024):
        save_png(pix_png(m32, px // 32), marks / f"symbol-{px}.png")

    # wordmark
    cap = 150
    ww = wordmark_width(cap)
    for name, fill in (("wordmark", PAL["ink"]), ("wordmark-bone", PAL["bone"])):
        p, _ = wordmark(0, cap, cap, fill)
        write(marks / f"{name}.svg", svg_doc(math.ceil(ww), cap, p, title="AXIS MUNDI"))

    # lockups: SVG with symbol at 256 px; PNG 2000 px wide (symbol 256 px, integer scale)
    for kind in ("horizontal", "stacked"):
        for theme in ("dark", "light", "mono-bone", "mono-ink"):
            body, w, h, bg = lockup(kind, 256, theme, m32, m16)
            write(marks / f"lockup-{kind}-{theme}.svg", svg_doc(w, h, body, bg, "Axis Mundi"))
            W = 2000
            if kind == "horizontal":      # at 2000 px the 256 px symbol leaves too little room; use the permitted 128 px
                body, w, h, bg = lockup(kind, 128, theme, m32, m16)
            dx = round((W - w) / 2)
            render(svg_doc(W, h, f'<g transform="translate({dx} 0)">{body}</g>', bg), marks / f"lockup-{kind}-{theme}.png")

    repo = EXP / "repo"
    save_png(pix_png(m32, 16), repo / "icon-512.png")
    # CurseForge avatar: CurseForge needs exactly 400x400; the symbol is 384 px (32 map x12) on void
    av = Image.new("RGBA", (400, 400), PAL["void"])
    av.alpha_composite(pix_png(m32, 12), (8, 8))
    save_png(av.convert("RGB"), repo / "curseforge-avatar-400.png")
    build_repo(repo, m16, m32)
    build_video(EXP / "video", m16, m32)
    build_ingame(EXP / "ingame", m16, m32)
    build_checks(m16, m32)
    build_guide(m16, m32)
    write(CHK / "text-pairs.json", json.dumps(
        [{"fg": k[0], "bg": k[1], "large": k[2], "used_in": sorted(set(v))} for k, v in sorted(PAIRS.items())],
        indent=1) + "\n")


DESCRIPTOR = "The Nether below. The End above. One world."
TAGLINE = "Dig to the Nether. Climb to the End."


def build_repo(out, m16, m32):
    # Hero 3:1, 3840x1280: slice in the right 60 %, wordmark + descriptor in the quiet left 40 %
    W, H = 3840, 1280
    cell = 8
    cols, rows = 272, 150
    sx, sy = 1600, (H - rows * cell) // 2
    body = column_svg(sx, sy, cols, rows, cell, fs=26, where="hero-3x1")
    cap = 150
    wm, ww = wordmark(176, 560, cap, pair("bone", "void", "hero-3x1 wordmark", True))
    d, _ = text("inter600", DESCRIPTOR, 60, 176, 560 + 130, pair("bone", "void", "hero-3x1 descriptor", True))
    t, _ = text("inter400", TAGLINE, 44, 176, 560 + 220, pair("muted", "void", "hero-3x1 tagline", True))
    svg = svg_doc(W, H, body + wm + d + t, PAL["void"], "Axis Mundi")
    write(out / "hero-3x1.svg", svg)
    render(svg, out / "hero-3x1.png")

    # Hero 16:9, 1920x1080: separate composition, slice centred and taller, wordmark in the End sky above
    W, H = 1920, 1080
    cell = 8
    cols, rows = 88, 96
    sx, sy = (W - cols * cell) // 2, H - rows * cell - 16
    body = column_svg(sx, sy, cols, rows, cell, fs=17, where="hero-16x9")
    cap = 96
    ww = wordmark_width(cap)
    wm, _ = wordmark((W - ww) / 2, 150, cap, pair("bone", "void", "hero-16x9 wordmark", True))
    d, _ = text("inter600", DESCRIPTOR, 40, W / 2, 230, pair("bone", "void", "hero-16x9 descriptor", True), "middle")
    svg = svg_doc(W, H, body + wm + d, PAL["void"], "Axis Mundi")
    write(out / "hero-16x9.svg", svg)
    render(svg, out / "hero-16x9.png")

    # README header 1200x400 (with descriptor)
    W, H = 1200, 400
    cols, rows, cell = 54, 44, 8
    sx, sy = W - cols * cell - 40, (H - rows * cell) // 2
    body = column_svg(sx, sy, cols, rows, cell, fs=11, where="readme-header")
    lk, lw, lh = compose_lockup_at("horizontal", 64, "dark", m32, m16, 24, 72)
    pair("bone", "void", "readme-header wordmark", True)
    d, _ = text("inter600", "The Nether below.", 30, 56, 270, pair("bone", "void", "readme-header descriptor", True))
    d2, _ = text("inter600", "The End above. One world.", 30, 56, 310, PAL["bone"])
    svg = svg_doc(W, H, body + lk + d + d2, PAL["void"], "Axis Mundi")
    write(out / "readme-header.svg", svg)
    render(svg, out / "readme-header.png")

    # GitHub social preview 1280x640 (with descriptor), content inside a 40 px safe border
    W, H = 1280, 640
    cols, rows, cell = 50, 70, 8
    sx, sy = W - cols * cell - 64, (H - rows * cell) // 2
    body = column_svg(sx, sy, cols, rows, cell, fs=13, where="social-preview")
    sym = symbol_svg(80, 104, 128, m32)
    wm, ww = wordmark(80, 104 + 128 + 40 + 72, 72, pair("bone", "void", "social wordmark", True))
    d1, _ = text("inter600", "The Nether below.", 34, 80, 410, pair("bone", "void", "social descriptor", True))
    d2, _ = text("inter600", "The End above. One world.", 34, 80, 456, PAL["bone"])
    t, _ = text("inter400", TAGLINE, 24, 80, 520, pair("muted", "void", "social tagline", True))
    svg = svg_doc(W, H, body + sym + wm + d1 + d2 + t, PAL["void"], "Axis Mundi")
    write(out / "social-preview.svg", svg)
    render(svg, out / "social-preview.png")

    # Section dividers 1200x80 (decorative; headings and alt text live in copy.md)
    cell = 8
    dv = out / "dividers"
    specs = {"nether": (-318, -398, 40), "overworld": (150, 30, 40), "end": (745, 665, 0)}
    for name, (yt, yb, xc) in specs.items():
        col = Column(150, 10, yt, yb, xc=xc, edges=False, features=False)
        if name == "end":
            pass
        svg = svg_doc(1200, 80, pix_rects(col.g, 0, 0, cell), PAL["void"])
        write(dv / f"divider-{name}.svg", svg)
        render(svg, dv / f"divider-{name}.png")
    # features: the core sample laid on its side, End on the left, Nether on the right
    g = []
    isl = outer_islands(1295 / 150)
    for r in range(10):
        row = []
        for c in range(150):
            wy = 895 - (c + 0.5) * 1295 / 150
            wx = (r - 4.5) * 1295 / 150 + 300
            row.append(material(wx, wy, c, r, 1295 / 150 / 1.0, isl))
        g.append(row)
    for c in range(150):
        g[4][c] = g[5][c] = "B" if c % 1 == 0 else g[4][c]
    svg = svg_doc(1200, 80, pix_rects(g, 0, 0, cell), PAL["void"])
    write(dv / "divider-features.svg", svg)
    render(svg, dv / "divider-features.png")
    # compatibility: the tab-background tile, scaled x5, repeated
    tile = tab_tile()
    g = [[tile[r % 16][c % 16] for c in range(240)] for r in range(16)]
    svg = svg_doc(1200, 80, pix_rects(g, 0, 0, 5), PAL["void"])
    write(dv / "divider-compatibility.svg", svg)
    render(svg, dv / "divider-compatibility.png")


def thumb(variant, m32, live_text=False):
    W, H = 1280, 720
    cols, rows, cell = 36, 60, 12
    if variant == "breach":
        yt, yb, hook, accent, chipv, dot = -60, -360, ["THROUGH", "THE", "FLOOR"], 2, "Y −180", "lava"
    else:
        yt, yb, hook, accent, chipv, dot = 905, 545, ["REACH", "THE", "END"], 2, "Y 700", "chorus"
    layers = []
    layers.append(f'<g id="background" inkscape:label="background" inkscape:groupmode="layer">'
                  f'<rect width="{W}" height="{H}" fill="{PAL["void"]}"/></g>')
    strip = column_svg(0, 0, cols, rows, cell, ytop=yt, ybot=yb, ticks=False, where="thumbnail")
    layers.append(f'<g id="cutaway-strip" inkscape:label="cutaway strip (left third)" inkscape:groupmode="layer">'
                  f'{strip}<rect x="{cols * cell}" y="0" width="6" height="{H}" fill="{PAL["deepslate"]}"/></g>')
    hk = []
    y = 210
    for i, word in enumerate(hook):
        col = pair("lava", "void", "thumbnail hook accent", True) if i == accent else pair("bone", "void", "thumbnail hook", True)
        if live_text:
            hk.append(f'<text x="480" y="{y}" font-family="Jersey 15" font-size="180" fill="{col}">{word}</text>')
        else:
            p, _ = text("jersey", word, 180, 480, y, col)
            hk.append(p)
        y += 150
    layers.append(f'<g id="hook" inkscape:label="hook: 3 words, Jersey 15" inkscape:groupmode="layer">{"".join(hk)}</g>')
    chip, cw, ch = ychip(486, 600, chipv, dot, 40, "thumbnail chip")
    layers.append(f'<g id="y-chip" inkscape:label="Y-chip (values from spec section 3 only)" inkscape:groupmode="layer">{chip}</g>')
    if live_text:
        layers.append(f'<g id="guides" inkscape:label="guides (hide before export)" inkscape:groupmode="layer">'
                      f'<rect x="1080" y="660" width="200" height="60" fill="none" stroke="{PAL["lava"]}" stroke-width="2" stroke-dasharray="8 6"/>'
                      f'<rect x="440" y="60" width="800" height="480" fill="none" stroke="{PAL["muted"]}" stroke-width="2" stroke-dasharray="8 6"/>'
                      f'</g>')
    svg = (f'<svg xmlns="http://www.w3.org/2000/svg" xmlns:inkscape="http://www.inkscape.org/namespaces/inkscape" '
           f'width="{W}" height="{H}" viewBox="0 0 {W} {H}">{"".join(layers)}</svg>\n')
    return svg


def build_video(out, m16, m32):
    write(out / "thumbnail-template.svg", thumb("breach", m32, live_text=True))
    for v in ("breach", "ascent"):
        name = {"breach": "thumbnail-example-nether-breach", "ascent": "thumbnail-example-end-ascent"}[v]
        svg = thumb(v, m32)
        write(out / f"{name}.svg", svg)
        render(svg, out / f"{name}.png")

    W, H = 1920, 1080
    # title card: stacked lockup + descriptor
    lk, lw, lh = compose_lockup_at("stacked", 256, "dark", m32, m16, 0, 0)
    lk, lw, lh = compose_lockup_at("stacked", 256, "dark", m32, m16, round((W - lw) / 2), 90)
    pair("bone", "void", "title-card wordmark", True)
    d, _ = text("inter600", DESCRIPTOR, 52, W / 2, 90 + lh + 10, pair("bone", "void", "title-card descriptor", True), "middle")
    svg = svg_doc(W, H, lk + d, PAL["void"], "Axis Mundi")
    write(out / "title-card.svg", svg)
    render(svg, out / "title-card.png")

    # layer cards
    cards = {"nether": ("NETHER", -273, -400, "lava", "Y −400 to −273", 0),
             "overworld": ("OVERWORLD", 319, -64, "grass", "Y −64 to 319", -14),
             "end": ("END", 895, 640, "chorus", "Y 640 to 895", 0)}
    dragon_cs = {"nether": -22, "overworld": -22, "end": 26}      # the END card's title panel is on the left; the dragon goes right
    for key, (label, yt, yb, dot, rng, xc) in cards.items():
        cols, rows, cell = 120, 68, 16
        body = column_svg(0, 0, cols, rows, cell, ytop=yt, ybot=yb, ticks=False, xc=xc, axis=False, edges=False, dragon_c=dragon_cs[key])
        lt, lw = text("jersey", label, 150, 0, 0, "#000")
        pw = round(lw + 2 * 56)
        ph = 300
        px, py = 96, 96
        panel = (f'<rect x="{px}" y="{py}" width="{pw}" height="{ph}" rx="4" fill="{PAL["chip"]}" '
                 f'stroke="{PAL["deepslate"]}" stroke-width="2"/>')
        lt, _ = text("jersey", label, 150, px + 56, py + 56 + cap_px("jersey", 150),
                     pair("bone", "chip", "layer-card label", True))
        chip, cw, chh = ychip(px + 56, py + ph - 70, rng, dot, 30, "layer-card chip")
        svg = svg_doc(W, H, body + panel + lt + chip, PAL["void"], f"Axis Mundi: {label}")
        write(out / f"layer-card-{key}.svg", svg)
        render(svg, out / f"layer-card-{key}.png")

    # lower third: transparent, chip-style name bar inside x 96-900, y 860-990
    x0, y0, w, h = 96, 868, 640, 114
    bar = (f'<rect x="{x0 + 1}" y="{y0 + 1}" width="{w - 2}" height="{h - 2}" rx="4" fill="{PAL["chip"]}" '
           f'stroke="{PAL["deepslate"]}" stroke-width="2"/>')
    sym = symbol_svg(x0 + 25, y0 + 25, 64, m32)
    n, _ = text("inter700", "JR Bussard", 40, x0 + 114, y0 + 54, pair("bone", "chip", "lower-third name", True))
    s, _ = text("mono500", "making Axis Mundi", 24, x0 + 114, y0 + 90, pair("muted", "chip", "lower-third subtitle"))
    svg = svg_doc(W, H, bar + sym + n + s, None, "Axis Mundi lower third")
    write(out / "lower-third.svg", svg)
    render(svg, out / "lower-third.png")


def tab_tile():
    """16x16 mottled deepslate/blackstone, toroidal so it tiles with no seam and no gradient."""
    v = [[h2(c, r, 91) for c in range(16)] for r in range(16)]
    for _ in range(2):
        v = [[sum(v[(r + dr) % 16][(c + dc) % 16] for dr in (-1, 0, 1) for dc in (-1, 0, 1)) / 9
              for c in range(16)] for r in range(16)]
    flat = sorted(x for row in v for x in row)
    lo, hi = flat[int(len(flat) * 0.45)], flat[int(len(flat) * 0.9)]
    g = []
    for r in range(16):
        row = []
        for c in range(16):
            x = v[r][c]
            k = "C" if x < lo else ("D" if x < hi else "S")
            if k == "D" and h2(c, r, 92) < 0.08:
                k = "C"
            row.append(k)
        g.append(row)
    return g


def textured(map_rows, base, spots, seed):
    g = []
    for r, row in enumerate(map_rows):
        out = []
        for c, k in enumerate(row):
            if k == ".":
                x = h2(c, r, seed)
                k = base
                acc = 0.0
                for sk, p in spots:
                    acc += p
                    if x < acc:
                        k = sk
                        break
            out.append(k)
        g.append(out)
    return g


def build_ingame(out, m16, m32):
    save_png(pix_png(m32, 4), out / "fabric" / "assets" / "axismundi" / "icon.png")
    body, w, h = compose_lockup_at("horizontal", 64, "dark", m32, m16, 0, 0)
    dx = round((512 - w) / 2)
    _, w, h = compose_lockup_at("horizontal", 64, "dark", m32, m16, dx, 0)
    body, _, _ = compose_lockup_at("horizontal", 64, "dark", m32, m16, dx, round((128 - h) / 2))
    render(svg_doc(512, 128, body, PAL["void"]), out / "neoforge" / "axismundi_logo.png")
    adv = out / "advancements"
    save_png(pix_png(m16, 1), adv / "root.png")
    items = {
        "through_the_floor": ("adv-through-the-floor.txt", "N", [("C", 0.08), ("L", 0.03), ("h", 0.08)], 101),
        "above_the_clouds": ("adv-above-the-clouds.txt", "E", [("e", 0.16)], 102),
        "dragon_overhead": ("adv-dragon-overhead.txt", "G", [("g", 0.2)], 103),
    }
    for name, (src, base, spots, seed) in items.items():
        save_png(pix_png(textured(read_map(src), base, spots, seed), 1), adv / f"{name}.png")
    save_png(pix_png(tab_tile(), 1), adv / "tab_background.png")


def build_checks(m16, m32):
    """Contact sheet: symbol 16/32/64 at native size on void, bone and white (+ a x4 copy for review)."""
    syms = [pix_png(m16, 1), pix_png(m16, 2), pix_png(m32, 2)]
    pad = 16
    w = pad + sum(s.width + pad for s in syms)
    h = 64 + 2 * pad
    sheet = Image.new("RGBA", (w, h * 3), (0, 0, 0, 255))
    for i, bg in enumerate((PAL["void"], PAL["bone"], "#FFFFFF")):
        panel = Image.new("RGBA", (w, h), bg)
        x = pad
        for s in syms:
            panel.alpha_composite(s, (x, pad + (64 - s.height) // 2))
            x += s.width + pad
        sheet.paste(panel, (0, i * h))
    save_png(sheet.convert("RGB"), CHK / "contact-sheet.png")
    save_png(sheet.convert("RGB").resize((w * 4, h * 12), Image.NEAREST), CHK / "contact-sheet@4x.png")
    adv = EXP / "ingame" / "advancements"
    icons = [Image.open(p).convert("RGBA") for p in sorted(adv.glob("*.png"))]
    strip = Image.new("RGBA", (len(icons) * 24 + 8, 32), PAL["chip"])
    for i, im in enumerate(icons):
        strip.alpha_composite(im, (8 + i * 24, 8))
    save_png(strip.convert("RGB").resize((strip.width * 8, strip.height * 8), Image.NEAREST), CHK / "advancements@8x.png")
    tile = Image.open(adv / "tab_background.png").convert("RGB")
    t3 = Image.new("RGB", (48, 48))
    for i in range(3):
        for j in range(3):
            t3.paste(tile, (i * 16, j * 16))
    save_png(t3.resize((384, 384), Image.NEAREST), CHK / "tab-background-tiled@8x.png")


# ---------------------------------------------------------------- brand guide
def woff2(fname, chars):
    f = face(fname)
    buf = io.BytesIO()
    f.font.save(buf)
    buf.seek(0)
    font = TTFont(buf, recalcTimestamp=False)
    opts = ftsubset.Options()
    opts.flavor = "woff2"
    opts.layout_features = ["kern", "liga", "calt", "tnum"]
    opts.name_IDs = ["*"]
    opts.notdef_outline = True
    sub = ftsubset.Subsetter(opts)
    sub.populate(unicodes=sorted({ord(c) for c in chars}))
    sub.subset(font)
    font.flavor = "woff2"
    out = io.BytesIO()
    font.save(out)
    return base64.b64encode(out.getvalue()).decode()


def b64png(path):
    return "data:image/png;base64," + base64.b64encode(path.read_bytes()).decode()


def build_guide(m16, m32):
    from guide import guide_html   # page text and layout live in guide.py
    html = guide_html(PAL=PAL, LET=LET, m16=m16, m32=m32, pair=pair, b64png=b64png, EXP=EXP,
                      map_text=map_text, wordmark=wordmark, wordmark_width=wordmark_width,
                      lockup=lockup, ychip=ychip, DESCRIPTOR=DESCRIPTOR, TAGLINE=TAGLINE, svg_doc=svg_doc,
                      pix_rects=pix_rects, mono32=mono32, FONTS=FONTS)
    chars = set(html) | set(map(chr, range(0x20, 0x7F)))
    fonts = {
        "Jersey 15:400": woff2("jersey", chars), "Inter:400": woff2("inter400", chars),
        "Inter:600": woff2("inter600", chars), "Inter:700": woff2("inter700", chars),
        "JetBrains Mono:500": woff2("mono500", chars), "JetBrains Mono:700": woff2("mono700", chars),
    }
    css = "".join(
        f'@font-face{{font-family:"{k.split(":")[0]}";font-weight:{k.split(":")[1]};font-style:normal;'
        f'font-display:block;src:url(data:font/woff2;base64,{v}) format("woff2")}}' for k, v in fonts.items())
    write(ROOT / "brand-guide.html", html.replace("/*FONTS*/", css))


if __name__ == "__main__":
    import sys
    sys.path.insert(0, str(ROOT))
    build()
    print("built", sum(1 for _ in EXP.rglob("*") if _.is_file()), "export files")
