"""Materials and a richer model builder for machines.py, belts.py and items.py.

A *material* is a little painter: give it a face size in pixels and it draws pixel art for exactly that face, with the lit
edge at the top left and the dark edge at the bottom right. `tex('brass', 5, 12)` writes textures/block/brass_5x12.png once
and returns its name; a 16x16 face uses the plain name (brass.png). Faces over 16 px are cut into 16 px tiles.

`Mk` is cwlib.Model with: automatic material tiles on every face, one-letter face lists, rotated boxes (moving bones only),
wheels, and item models that keep every rotation that a vanilla element can express.
"""
import math
from PIL import Image
from cwlib import Model, FACES, _face, rng, save_tex, write_json

# ---------------------------------------------------------------------------------------------------------------- colours
RAMP = {
    'brass': ['4f3710', '7d5a1e', 'b8892f', 'e0b954', 'f6dd8f', 'fff3c9'],
    'enamel': ['8d7f60', 'b3a684', 'cfc3a4', 'e9dfc4', 'f7f1de', 'fffdf5'],
    'walnut': ['261a13', '3b2a20', '5a3f2c', '7a5638', '9a724c', 'b58c62'],
    'teal': ['133633', '1f4f4c', '2f7a72', '56a89a', '8fd0bf', 'c9efe2'],
    'copper': ['55291a', '83452b', 'b0663f', 'd58c5d', 'f0b98c', 'ffdfc0'],
    'iron': ['1b1e21', '2b2f33', '474e54', '6c757c', '9aa4ab', 'c8d0d4'],
    'leather': ['341c10', '5b3420', '83502f', 'a3693f', 'c48d5c', 'dfb384'],
    'plum': ['1a1420', '2c2233', '493a57', '6e5a80', '9580a8', 'bda9d0'],
    'canvas': ['7d6a45', 'a08a5d', 'c4ad7b', 'dccb9f', 'efe4c4', 'fbf5e2'],
    'brick': ['1d1514', '3a2723', '5f3d34', '855446', 'a66f5b', 'c59580'],
    'felt': ['2a1822', '432734', '5c3747', '75495a', '8f6071', 'ab7d8d'],
    'paper': ['a8905f', 'c9b380', 'e0cfa0', 'f0e4c2', 'faf3de', 'ffffff'],
    'dark': ['0b0908', '14100e', '1e1815', '2a221d', '3a3029', '4d4037'],
    'ember': ['5a1d0c', 'a83a12', 'e86a1c', 'ffb347', 'ffe2a0', 'fff8e0'],
    'lilac': ['4b3a78', '7a5fb8', 'a482e6', 'c9a6ff', 'e5d3ff', 'fbf5ff'],
    'steel': ['39424a', '5b666f', '85929b', 'adb9c0', 'd3dce0', 'f4f8f9'],
}


def col(ramp, t):
    """Ramp colour at tone t (0 dark .. 5 light), snapped to a whole tone."""
    r = RAMP[ramp]
    h = r[max(0, min(len(r) - 1, int(math.floor(t + .5))))]
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4)) + (255,)


CLEAR = (0, 0, 0, 0)


class Px:
    """A small canvas."""

    def __init__(self, w, h, c=CLEAR):
        self.w, self.h, self.p = w, h, [[c] * w for _ in range(h)]

    def set(self, x, y, c):
        if 0 <= x < self.w and 0 <= y < self.h: self.p[y][x] = c

    def get(self, x, y): return self.p[max(0, min(self.h - 1, y))][max(0, min(self.w - 1, x))]

    def rect(self, x0, y0, x1, y1, c):
        for y in range(y0, y1):
            for x in range(x0, x1): self.set(x, y, c)

    def each(self, f):
        for y in range(self.h):
            for x in range(self.w):
                c = f(x, y)
                if c is not None: self.p[y][x] = c
        return self

    def blit(self, o, x0, y0):
        for y in range(o.h):
            for x in range(o.w):
                if o.p[y][x][3]: self.set(x0 + x, y0 + y, o.p[y][x])

    def image(self):
        im = Image.new('RGBA', (self.w, self.h))
        im.putdata([c for row in self.p for c in row])
        return im


# -------------------------------------------------------------------------------------------------------------- materials
MATS = {}


def mat(f):
    MATS[f.__name__.rstrip('_')] = f
    return f


def grain(r, w, h, amp=.5, run=3, along='x'):
    """Streaky noise: short runs along one axis."""
    g = [[0.0] * w for _ in range(h)]
    if along == 'x':
        for y in range(h):
            x = 0
            while x < w:
                n, v = r.randint(1, run), r.uniform(-amp, amp)
                for k in range(n):
                    if x < w: g[y][x] = v
                    x += 1
    else:
        t = grain(r, h, w, amp, run, 'x')
        g = [[t[x][y] for x in range(w)] for y in range(h)]
    return g


def bevel(x, y, w, h, lo=1.0, hi=1.0):
    """Tone change of a raised plate: lit top and left edge, dark bottom and right edge."""
    d = 0.0
    if h > 2 or (h == 2 and w > 1):
        if y == 0: d += hi
        elif y == h - 1: d -= lo
    if w > 2:
        if x == 0: d += hi * (.7 if y else .2)
        elif x == w - 1: d -= lo * (.8 if y < h - 1 else .2)
    return d


def plate(px, ramp, base, r, amp=.35, lo=1.0, hi=1.0, sheen=0.0, grad=.25, run=2, along='x'):
    g = grain(r, px.w, px.h, amp, run, along)
    off = r.randint(0, 7)

    def f(x, y):
        t = base + g[y][x] + bevel(x, y, px.w, px.h, lo, hi) + grad * (1 - 2 * (y + .5) / px.h)
        if sheen and (x + y + off) % 11 in (0, 1, 2): t += sheen * (.5 if (x + y + off) % 11 != 1 else 1)
        return col(ramp, t)

    return px.each(f)


def rivet(px, x, y, ramp='brass', on=3.0):
    """A 2x2 domed rivet with a one pixel cast shadow."""
    px.set(x, y, col(ramp, on + 1.6)); px.set(x + 1, y, col(ramp, on))
    px.set(x, y + 1, col(ramp, on)); px.set(x + 1, y + 1, col(ramp, on - 2))


def border(px, ramp, t=2, hi=1.6, lo=1.2):
    """One pixel frame, lit top left."""
    w, h = px.w, px.h
    for x in range(w):
        px.set(x, 0, col(ramp, t + hi)); px.set(x, h - 1, col(ramp, t - lo))
    for y in range(h):
        px.set(0, y, col(ramp, t + hi * .6 if y < h - 1 else t - lo))
        px.set(w - 1, y, col(ramp, t - lo * .5 if y else t + hi * .6))


@mat
def enamel(w, h, r):
    px = plate(Px(w, h), 'enamel', 3.1, r, .32, 1.3, 1.1, grad=.3, run=3)
    for _ in range(w * h // 70): px.set(r.randrange(w), r.randrange(h), col('enamel', 2))
    return px


@mat
def enamel_brass(w, h, r):
    if w < 4 or h < 4: return MATS['enamel'](w, h, r)
    px = plate(Px(w, h), 'enamel', 3.2, r, .3, 0, 0, grad=.35, run=3)
    for x in range(1, w - 1): px.set(x, 1, col('enamel', 2))
    for y in range(1, h - 1): px.set(1, y, col('enamel', 2 if y < h / 2 else 2.6))
    for x in range(2, w - 1): px.set(x, h - 2, col('enamel', 4.4))
    border(px, 'brass', 2.4)
    return px


@mat
def enamel_rivet(w, h, r):
    px = MATS['enamel_brass'](w, h, r)
    if w >= 8 and h >= 7:
        for x in (2, w - 4):
            for y in (2, h - 4): rivet(px, x, y)
    return px


@mat
def enamel_seam(w, h, r):
    """Panels side by side with a dark joint every 8 px: cabinet sides."""
    px = MATS['enamel'](w, h, r)
    for x in range(8, w - 2, 8):
        for y in range(h): px.set(x, y, col('enamel', 1.2 if 0 < y < h - 1 else 2)); px.set(x + 1, y, col('enamel', 4.3))
    return px


@mat
def brass(w, h, r):
    return plate(Px(w, h), 'brass', 2.85, r, .3, 1.7, 1.2, sheen=.55, grad=.2, run=3)


@mat
def brass_rivet(w, h, r):
    px = MATS['brass'](w, h, r)
    if w >= 4 and h >= 4:
        xs = [1] + list(range(1, w - 2, 6))[1:] + [w - 3] if w < 14 else list(range(2, w - 2, max(4, (w - 4) // ((w - 4) // 5))))
        for x in sorted(set(xs)):
            for y in sorted({1, h - 3} if h >= 7 else {(h - 2) // 2}): rivet(px, x, y)
    return px


@mat
def brass_edge(w, h, r):
    """A moulding: a bright bead, a groove and a lower lip, along the long side."""
    px = Px(w, h)
    n = h if w >= h else w
    prof = {1: [3], 2: [4, 1.6], 3: [4, 2.6, 1], 4: [4.2, 3, 1.2, 2]}.get(n) or [4.2, 3, 1.2] + [2.8] * (n - 5) + [2, .8]
    g = grain(r, w, h, .3, 4, 'x' if w >= h else 'y')
    return px.each(lambda x, y: col('brass', prof[y if w >= h else x] + g[y][x]))


@mat
def brass_grille(w, h, r):
    """Louvres: dark slots between lit brass bars."""
    px = MATS['brass'](w, h, r)
    if w < 4 or h < 4: return px
    for y in range(1, h - 1):
        for x in range(1, w - 1):
            k = (y - 1) % 3
            px.set(x, y, col('brass', 3.6 if k == 0 else 1.6) if k < 2 else col('dark', 1.4))
    return px


@mat
def brass_gear(w, h, r):
    """The toothed rim of a wheel seen edge on."""
    px = Px(w, h)
    along = w >= h
    return px.each(lambda x, y: col('brass', [4, 2.8, .4, 1.4][(x if along else y) % 4] - (.9 if (y if along else x) == (h if along else w) - 1 else 0)))


def round_x(w, x, hi=1.6, lo=2.0):
    """Tone change over a cylinder w px wide, light from the left."""
    u = (x + .5) / w
    return hi * math.exp(-((u - .3) / .17) ** 2) - lo * max(0, (u - .55) / .45) ** 1.3 - (.5 * lo * max(0, (.14 - u) / .14))


def tube(ramp, base, w, h, r, up=True, amp=.2, **kw):
    px = Px(w, h)
    g = grain(r, w, h, amp, 5, 'y' if up else 'x')
    return px.each(lambda x, y: col(ramp, base + g[y][x] + round_x(w if up else h, x if up else y, **kw)))


@mat
def organ(w, h, r):
    """Organ-pipe brass, standing."""
    return tube('brass', 2.9, w, h, r, hi=2.0, lo=2.6)


@mat
def organ_mouth(w, h, r):
    """An organ pipe with its mouth (the dark slot and the pointed lip) near the bottom."""
    px = MATS['organ'](w, h, r)
    if w >= 4 and h >= 7:
        m = h - 4
        for x in range(1, w - 1):
            px.set(x, m, col('dark', .6)); px.set(x, m + 1, col('brass', 4.6))
            e = min(x, w - 1 - x)
            for k in range(1, 2 + e): px.set(x, m - k, col('brass', 1.5 if k < 1 + e else .6))
    return px


@mat
def copper(w, h, r):
    px = plate(Px(w, h), 'copper', 2.2, r, .32, 1.5, 1.2, sheen=.5, grad=.15, run=3)
    for _ in range(w * h // 40): px.set(r.randrange(w), h - 1 - int(r.random() ** 2 * h), col('teal', 3))
    return px


def _patina(px, r, n, up):
    for _ in range(n):
        x, y = r.randrange(px.w), r.randrange(px.h)
        px.set(x, y, col('teal', 2.6)); px.set(x + (0 if up else 1), y + (1 if up else 0), col('teal', 3.2))


@mat
def copper_v(w, h, r):
    px = tube('copper', 2.5, w, h, r, True)
    _patina(px, r, w * h // 60, True)
    return px


@mat
def copper_h(w, h, r):
    px = tube('copper', 2.5, w, h, r, False)
    _patina(px, r, w * h // 60, False)
    return px


@mat
def teal(w, h, r):
    """Verdigris copper sheet: blotches and pale runs from the top edge."""
    px = Px(w, h)
    g = grain(r, w, h, .4, 3, 'y')
    runs = {x: r.randint(1, max(1, h // 2)) for x in range(w) if r.random() < .22}
    px.each(lambda x, y: col('teal', 2.3 + g[y][x] + bevel(x, y, w, h, 1.2, 1.1) + .25 * (1 - 2 * y / h)
                             + (.9 if y < runs.get(x, 0) else 0)))
    for _ in range(w * h // 60): px.set(r.randrange(w), r.randrange(h), col('copper', 1.7))
    return px


@mat
def teal_panel(w, h, r):
    px = MATS['teal'](w, h, r)
    if w >= 7 and h >= 7:
        for x in range(2, w - 2): px.set(x, 2, col('teal', 1)); px.set(x, h - 3, col('teal', 4))
        for y in range(2, h - 2): px.set(2, y, col('teal', 1)); px.set(w - 3, y, col('teal', 3.6))
        for x in (0, w - 2):
            for y in (0, h - 2): rivet(px, x, y, 'teal', 3)
    return px


@mat
def teal_v(w, h, r): return tube('teal', 2.4, w, h, r, True, .35)


@mat
def teal_h(w, h, r): return tube('teal', 2.4, w, h, r, False, .35)


@mat
def iron(w, h, r):
    return plate(Px(w, h), 'iron', 2.4, r, .3, 1.1, 1.1, grad=.3)


@mat
def iron_rim(w, h, r):
    """Outer face of a heavy rim: iron between two brass beads, a stud in the middle."""
    px = MATS['iron'](w, h, r)
    for x in range(w):
        for y, t in ((0, 4), (1, 1.8), (h - 2, 3), (h - 1, 1)): px.set(x, y, col('brass', t))
    if h >= 6: rivet(px, w // 2 - 1, h // 2 - 1)
    return px


@mat
def iron_v(w, h, r): return tube('iron', 2.5, w, h, r, True)


@mat
def iron_h(w, h, r): return tube('iron', 2.5, w, h, r, False)


@mat
def steel(w, h, r):
    return plate(Px(w, h), 'steel', 2.7, r, .25, 1.4, 1.3, sheen=.7, grad=.3)


@mat
def steel_v(w, h, r): return tube('steel', 2.6, w, h, r, True)


@mat
def steel_h(w, h, r): return tube('steel', 2.6, w, h, r, False)


@mat
def walnut(w, h, r):
    """One beam of walnut, grain along its length."""
    along = 'x' if w >= h else 'y'
    g, f = grain(r, w, h, .55, 6, along), grain(r, w, h, .25, 2, along)
    return Px(w, h).each(lambda x, y: col('walnut', 2.35 + g[y][x] + f[y][x] + bevel(x, y, w, h, 1.1, 1.0)))


@mat
def walnut_planks(w, h, r):
    """Boards across the short side, about 5 px each, with dark joints and brass nails."""
    if w < 5 and h < 5: return MATS['walnut'](w, h, r)
    px = Px(w, h)
    g, n = grain(r, w, h, .5, 7, 'x'), max(1, round(h / 5))
    cut = [round(k * h / n) for k in range(n + 1)]
    for k in range(n):
        base, y0, y1 = 2.3 + [.25, -.3, .05][k % 3], cut[k], cut[k + 1]
        joint = r.randrange(3, w - 3) if w > 12 else -9
        for y in range(y0, y1):
            for x in range(w):
                t = base + g[y][x] + (.9 if y == y0 else -1.4 if y == y1 - 1 and y1 - y0 > 1 else 0)
                if x == joint: t = .6
                px.set(x, y, col('walnut', t + (.4 if x == 0 else -.6 if x == w - 1 else 0)))
        if y1 - y0 >= 4:
            for x in {1, w - 2} | ({joint - 1, joint + 2} if joint > 0 else set()): px.set(x, y0 + 2, col('brass', 2.6))
    return px


@mat
def walnut_trim(w, h, r):
    """Walnut with a bright brass strip along the top edge: plinths."""
    px = MATS['walnut'](w, h, r)
    if h >= 3:
        for x in range(w): px.set(x, 0, col('brass', 4 if (x * 5 + 2) % 7 else 3.2)); px.set(x, 1, col('walnut', .6))
    return px


@mat
def leather(w, h, r):
    px = plate(Px(w, h), 'leather', 2.0, r, .45, 1, .9, grad=.1)
    if min(w, h) >= 4:
        for k in range(1, max(w, h) - 1, 3):
            for e in (1, min(w, h) - 2):
                px.set(*((k, e) if w >= h else (e, k)), col('leather', 4.2))
    return px


@mat
def hide(w, h, r):
    """Plain leather, creased."""
    g = grain(r, w, h, .5, 5)
    return Px(w, h).each(lambda x, y: col('leather', 2.3 + g[y][x] + (.9 if y == 0 else -1 if y == h - 1 else 0)))


@mat
def pleat(w, h, r):
    """Bellows leather: folds running across."""
    g = grain(r, w, h, .3, 4)
    return Px(w, h).each(lambda x, y: col('leather', [3.2, 2.4, 1.2, .3][y % 4 if h > 3 else min(3, y + 1)] + g[y][x]
                                          + (.3 if x == 0 else -.8 if x == w - 1 else 0)))


@mat
def brick(w, h, r):
    """Soot-stained kiln brick, 6x3 bricks in running bond."""
    px = Px(w, h)
    tone = {}

    def f(x, y):
        row = y // 3
        bx = x + (3 if row % 2 else 0)
        if y % 3 == 2 or bx % 6 == 5: return col('brick', .8 if (x * 3 + y) % 5 else 1.3)
        k = (row, bx // 6)
        t = tone.setdefault(k, r.uniform(1.9, 3.2))
        return col('brick', t + (.6 if y % 3 == 0 else -.3) + (.3 if bx % 6 == 0 else 0) + r.uniform(-.25, .25))

    return px.each(f)


@mat
def felt(w, h, r):
    g = grain(r, w, h, .6, 1)
    return Px(w, h).each(lambda x, y: col('felt', 2.2 + g[y][x] + bevel(x, y, w, h, .7, .5)))


@mat
def canvas(w, h, r):
    """Woven sand canvas."""
    return Px(w, h).each(lambda x, y: col('canvas', [3.1, 2.4][(x + y) % 2] + r.uniform(-.3, .3) + bevel(x, y, w, h, .8, .6)))


@mat
def plum(w, h, r):
    return plate(Px(w, h), 'plum', 2.2, r, .25, 1, 1.1, sheen=.6, grad=.35)


@mat
def plum_brass(w, h, r):
    if w < 4 or h < 4: return MATS['plum'](w, h, r)
    px = plate(Px(w, h), 'plum', 2.1, r, .25, 0, 0, sheen=.5, grad=.35)
    border(px, 'brass', 2.4)
    if w >= 8 and h >= 7:
        for x in (1, w - 3):
            for y in (1, h - 3): rivet(px, x, y)
    return px


@mat
def dark(w, h, r):
    g = grain(r, w, h, .5, 2)
    return Px(w, h).each(lambda x, y: col('dark', 1.3 + g[y][x] - (.8 if y == 0 or x == 0 else 0)))


@mat
def lamp(w, h, r):
    """Warm glass, brightest in the middle."""
    def f(x, y):
        dx, dy = (x + .5) / w * 2 - 1, (y + .5) / h * 2 - 1
        return col('ember', 4.7 - 1.7 * max(abs(dx), abs(dy)) ** 2 - .5 * (dx * .4 + dy * .5))
    return Px(w, h).each(f)


@mat
def ember(w, h, r):
    """Fire behind a grate: iron bars over glowing coals."""
    px = Px(w, h)
    g = grain(r, w, h, .8, 2)
    px.each(lambda x, y: col('ember', 1.6 + 2.4 * (y + 1) / h + g[y][x]))
    if w >= 4:
        for x in range(1, w, 3):
            for y in range(h): px.set(x, y, col('iron', .8 if y else 1.8))
    return px


@mat
def coals(w, h, r):
    g = grain(r, w, h, 1.3, 2)
    return Px(w, h).each(lambda x, y: col('ember', 2.4 + g[y][x]))


@mat
def volt(w, h, r):
    """Soft lilac glow."""
    def f(x, y):
        dx, dy = (x + .5) / w * 2 - 1, (y + .5) / h * 2 - 1
        return col('lilac', 4.6 - 1.5 * max(abs(dx), abs(dy)) ** 2)
    return Px(w, h).each(f)


@mat
def gauge(w, h, r):
    """A glass dial: brass ring, cream face, ticks and a needle."""
    px = Px(w, h)
    cx, cy, rad = (w - 1) / 2, (h - 1) / 2, min(w, h) / 2

    def f(x, y):
        dx, dy = x - cx, y - cy
        d = math.hypot(dx, dy)
        if d > rad + .1: return col('brass', 1.8)
        if d > rad - 1.15 or (rad < 3.6 and d > rad - 1.3): return col('brass', 2.6 - 1.7 * (dx + dy) / (rad * 1.5))
        a = math.degrees(math.atan2(dx, -dy))
        if d > rad - 2.2 and rad >= 5 and (round(a / 45) * 45 - a) ** 2 < 130 and abs(a) < 150: return col('walnut', 1)
        return col('paper', 3.4 - .5 * (dx + dy) / rad - (.9 if d > rad - 2 and dy < 0 and rad < 4 else 0))

    px.each(f)
    n = max(1, int(rad - 1.6))
    if rad < 4:  # too small for a slanted needle
        for k in range(n + (w % 2 == 0)): px.set(int(cx + .5), int(cy) - k + (w % 2 == 0), col('plum', 1))
    else:
        for k in range(n + 1): px.set(round(cx + k * .62), round(cy - k * .78), col('plum', 1))
    if rad >= 4: px.set(round(cx), round(cy), col('brass', 2)); px.set(round(cx - rad * .4), round(cy - rad * .5), (255, 255, 255, 255))
    return px


@mat
def dial(w, h, r):
    """The same dial without a needle (the needle is a moving part)."""
    px = MATS['gauge'](w, h, r)
    cx, cy, rad = (w - 1) / 2, (h - 1) / 2, min(w, h) / 2
    return px.each(lambda x, y: col('paper', 3.6 - .5 * (x - cx + y - cy) / rad) if math.hypot(x - cx, y - cy) < rad - 2 else None)


@mat
def glass(w, h, r):
    """Cutout glass: a pale rim, a diagonal glint, clear elsewhere."""
    px = Px(w, h)
    if w >= 3 and h >= 3:
        for x in range(w): px.set(x, 0, col('teal', 5)); px.set(x, h - 1, col('teal', 3.6))
        for y in range(h): px.set(0, y, col('teal', 5 if y < h / 2 else 4)); px.set(w - 1, y, col('teal', 3.6))
        for k in range(min(w, h) // 2):
            if k != 2: px.set(2 + k, max(2, h // 5) + min(w, h) // 2 - k, col('teal', 5))
        for k in range(min(w, h) // 5): px.set(w - 3 - k, h - 3 - min(w, h) // 4 + k, col('teal', 4.4))
    else: px.rect(0, 0, w, h, col('teal', 4.2))
    return px


@mat
def card(w, h, r):
    """Punched card: rows of small oblong holes."""
    px = plate(Px(w, h), 'paper', 3, r, .25, .8, .6, grad=.1)
    for y in range(2, h - 1, 3):
        for x in range(1, w - 1, 2):
            if r.random() < .55: px.set(x, y, col('walnut', 1)); px.set(x, y + 1, col('paper', 1.2)) if y + 1 < h - 1 else None
    return px


@mat
def paper(w, h, r):
    """End of a paper roll: rings."""
    return Px(w, h).each(lambda x, y: col('paper', 3.4 - (1.3 if int(math.hypot(x - (w - 1) / 2, y - (h - 1) / 2) + .5) % 2 else 0) + r.uniform(-.2, .2)))


@mat
def type_(w, h, r):
    """Metal type: a grid of small raised sorts, each with its own mark."""
    px = Px(w, h, col('iron', 1))
    for y0 in range(0, h, 4):
        for x0 in range(0, w, 4):
            for y in range(3):
                for x in range(3):
                    px.set(x0 + x, y0 + y, col('steel', 2.6 + (.9 if y == 0 or x == 0 else -.3) if r.random() < .68 else .6))
    return px


@mat
def coil(w, h, r):
    """Copper wire wound round a core."""
    g = grain(r, w, h, .2, 3)
    return Px(w, h).each(lambda x, y: col('copper', [3.9, 2.4, .8][y % 3] + g[y][x] + round_x(w, x, .8, 1.2)))


@mat
def crate(w, h, r):
    """Machine feet, hatch lids: walnut boards in a brass frame."""
    if w < 6 or h < 6: return MATS['walnut'](w, h, r)
    px = Px(w, h)
    px.blit(MATS['walnut_planks'](w - 2, h - 2, r), 1, 1)
    border(px, 'brass', 2.4)
    for x in (0, w - 2):
        for y in (0, h - 2): rivet(px, x, y)
    return px


@mat
def sun(w, h, r):
    """Sun-plate glass: dark teal cells in a fine brass grid, each with a glint."""
    px = Px(w, h)
    px.each(lambda x, y: col('teal', 1.2 + (1.6 if (x % 4 + y % 4) == 2 else .6 if x % 4 == 1 or y % 4 == 1 else 0) + r.uniform(-.2, .2))
            if x % 4 and y % 4 else col('brass', 2.1))
    if w > 3 and h > 3: border(px, 'brass', 2.6)
    return px


@mat
def lattice(w, h, r):
    """Open brass girder: two rails and crossed braces, clear between."""
    px = Px(w, h)
    n = max(3, w - 2)
    for y in range(h):
        k = y % n
        for x, t in ((1 + k, 3), (w - 2 - k, 2)):
            if 0 < x < w - 1: px.set(x, y, col('brass', t))
        px.set(0, y, col('brass', 3.6)); px.set(w - 1, y, col('brass', 1.4))
        if k == 0:
            for x in range(w): px.set(x, y, col('brass', 3.3 if x else 4))
    for x in range(w): px.set(x, h - 1, col('brass', 1.6))
    return px


@mat
def brew(w, h, r):
    """A swirling liquid surface."""
    def f(x, y):
        dx, dy = x - (w - 1) / 2, y - (h - 1) / 2
        a = math.atan2(dy, dx) / math.tau * 3 + math.hypot(dx, dy) / 5
        return col('teal', 2.4 + 1.4 * math.sin(a * math.tau) + r.uniform(-.2, .2))
    return Px(w, h).each(f)


@mat
def fluid(w, h, r):
    """Neutral liquid, near white so that code can tint it."""
    g = grain(r, w, h, .5, 6)
    def f(x, y):
        v = int(214 + 26 * g[y][x] + 14 * math.sin((x + y * .5) / 2.5))
        return (v, v, min(255, v + 4), 255)
    return Px(w, h).each(f)


@mat
def keys(w, h, r):
    """Organ stops: round cream knobs in walnut."""
    px = MATS['walnut'](w, h, r)
    for y in range(1, h - 2, 4):
        for x in range(1, w - 2, 4):
            for dx, dy, t in ((0, 0, 5), (1, 0, 4), (0, 1, 4), (1, 1, 2)): px.set(x + dx, y + dy, col('enamel', t))
            px.set(x + 2, y + 1, col('walnut', .3)); px.set(x + 1, y + 2, col('walnut', .3))
    return px


# ------------------------------------------------------------------------------------------------------- texture tile cache
_done, _seen, _tiles = {}, {}, {}


def _save_tile(name, px):
    """Writes a 16x16 tile; the picture sits in the bottom left corner and its edge pixels fill the rest (clean mipmaps)."""
    full = Px(16, 16)
    clear = any(c[3] == 0 for row in px.p for c in row)
    full.each(lambda x, y: px.get(x, y - 16 + px.h) if not clear or (x < px.w and y >= 16 - px.h) else CLEAR)
    key = tuple(c for row in full.p for c in row)
    if key in _seen: return _seen[key]
    _seen[key] = name
    save_tex(name, full.image())
    return name


def paint(m, w, h):
    """Paints a material; a trailing ~ leaves the lit and dark edges out (for faces that meet others flush)."""
    if m.endswith('~'): m = m.rstrip('~') + '~'
    if not m.endswith('~'): return MATS[m](w, h, rng(f'{m}:{w}x{h}'))
    big = MATS[m[:-1]](w + 2, h + 2, rng(f'{m}:{w}x{h}'))
    return Px(w, h).each(lambda x, y: big.p[y + 1][x + 1])


def tex(m, w=16, h=16):
    """Name of the 16x16 texture that holds material m drawn for a w x h face (both at most 16)."""
    return tiles(m, w, h)[0][0][0]


tex_ = tex  # for methods that have a parameter called tex


def tiles(m, w, h):
    """Rows (top first) of (texture, width, height) tiles that cover a w x h face."""
    if m.startswith('@'):
        return [[(m[1:], min(16, w - x), min(16, h - y)) for x in range(0, w, 16)] for y in range(0, h, 16)]
    if m.endswith('~'): m = m.rstrip('~') + '~'
    key = (m, w, h)
    if key not in _tiles:
        px, out = paint(m, w, h), []
        for y in range(0, h, 16):
            row = []
            for x in range(0, w, 16):
                tw, th = min(16, w - x), min(16, h - y)
                part = Px(tw, th).each(lambda i, j: px.p[y + j][x + i])
                stem = m.replace('~', '_in')
                name = stem if (w, h) == (16, 16) else f'{stem}_{w}x{h}' + ('' if w <= 16 and h <= 16 else f'_{x // 16}{y // 16}')
                row.append((_save_tile(name, part), tw, th))
            out.append(row)
        _tiles[key] = out
    return _tiles[key]


# ----------------------------------------------------------------------------------------------------------------- matrices
def mul(a, b): return [[sum(a[i][k] * b[k][j] for k in range(3)) for j in range(3)] for i in range(3)]


def app(m, v): return tuple(sum(m[i][k] * v[k] for k in range(3)) for i in range(3))


def axis_rot(axis, deg):
    c, s = math.cos(math.radians(deg)), math.sin(math.radians(deg))
    return {'x': [[1, 0, 0], [0, c, -s], [0, s, c]], 'y': [[c, 0, s], [0, 1, 0], [-s, 0, c]], 'z': [[c, -s, 0], [s, c, 0], [0, 0, 1]]}[axis]


ID = [[1, 0, 0], [0, 1, 0], [0, 0, 1]]


def euler(r): return mul(axis_rot('z', r[2]), mul(axis_rot('y', r[1]), axis_rot('x', r[0])))


_cube = []
for _a in range(4):
    for _b in range(4):
        for _c in range(4):
            _m = [[round(k) for k in row] for row in mul(axis_rot('x', 90 * _a), mul(axis_rot('y', 90 * _b), axis_rot('z', 90 * _c)))]
            if _m not in _cube: _cube.append(_m)
_turns = [(ax, an, mul(axis_rot(ax, an), c), c) for ax in 'yxz' for an in (0, 22.5, -22.5, 45, -45) for c in _cube]


def vanilla_rot(m):
    """Nearest (axis, angle, cube rotation) a vanilla element can show for rotation m."""
    return min(_turns, key=lambda t: round(sum((m[i][j] - t[2][i][j]) ** 2 for i in range(3) for j in range(3)), 4))


LETTER = {'n': 'north', 's': 'south', 'w': 'west', 'e': 'east', 'u': 'up', 'd': 'down'}
NORMAL = {'north': (0, 0, -1), 'south': (0, 0, 1), 'west': (-1, 0, 0), 'east': (1, 0, 0), 'up': (0, 1, 0), 'down': (0, -1, 0)}


def rot_error(m, t): return math.sqrt(sum((m[i][j] - t[2][i][j]) ** 2 for i in range(3) for j in range(3)))


def _names(s): return [LETTER[c] for c in ('nsweud' if s in ('a', 'all') else s)]


class Mk(Model):
    """Model with material tiles. tex is a material name, '@name' for a ready texture, or a dict with keys n s w e u d,
    side, all. skip and glow are strings of face letters ('du'; glow 'a' = all)."""

    def box(self, bone, a, b, tex, skip='', glow='', rot=None, org=None):
        a, b = [list(map(float, p)) for p in (a, b)]
        a, b = [min(p, q) for p, q in zip(a, b)], [max(p, q) for p, q in zip(a, b)]
        t = tex if isinstance(tex, dict) else {'all': tex}
        sk, gl = _names(skip), _names(glow)
        R = ID
        for ax, an in ([rot] if rot and isinstance(rot[0], str) else rot or []): R = mul(axis_rot(ax, an), R)
        assert R is ID or not bone.baked, (self.id, 'rotated box in a baked bone')
        org = org or [(p + q) / 2 for p, q in zip(a, b)]
        put = lambda p: tuple(o + k for o, k in zip(org, app(R, [i - o for i, o in zip(p, org)]))) if R is not ID else p
        faces = []
        for f in FACES:
            if f in sk: continue
            m = t.get(f[0]) or (t.get('side') if f not in ('up', 'down') else None) or t.get('all')
            if not m: continue
            n, c, (w, h) = _face(f, a, b)
            if w <= 0 or h <= 0: continue
            iw, ih = math.ceil(w - 1e-6), math.ceil(h - 1e-6)
            top = h
            for row in tiles(m, iw, ih):
                left, th = 0, 0
                for name, tw, th in row:
                    x1, y0 = min(w, left + tw), max(0, top - th)
                    lerp = lambda s, r: tuple(c[0][k] + (c[1][k] - c[0][k]) * s / w + (c[3][k] - c[0][k]) * r / h for k in range(3))
                    pts = [lerp(left, y0), lerp(x1, y0), lerp(x1, top), lerp(left, top)]
                    uv = (0, 16 - (top - y0), x1 - left, 16)
                    self._quad(bone, name, app(R, n), [(put(p), u, v) for p, (u, v) in
                                                       zip(pts, ((uv[0], uv[3]), (uv[2], uv[3]), (uv[2], uv[1]), (uv[0], uv[1])))], int(f in gl))
                    lo, hi = [min(p[k] for p in pts) for k in range(3)], [max(p[k] for p in pts) for k in range(3)]
                    faces.append((f, name, uv, lo, hi, f in gl, len(row) > 1 or ih > 16, 0))
                    left = x1
                top -= th
        bone.elements.append((a, b, R, org, faces))

    def face(self, bone, f, a, b, name, uv, turn=0, glow=False):
        """One face with its own UV rectangle (u0, v0, u1, v1) from a ready texture, turned clockwise by turn degrees."""
        a, b = list(map(float, a)), list(map(float, b))
        f, k = LETTER.get(f, f), turn // 90
        n, c, _ = _face(f, a, b)
        u0, v0, u1, v1 = uv
        base = [(u0, v1), (u1, v1), (u1, v0), (u0, v0)]
        self._quad(bone, name, n, [(c[i], *base[(i + k) % 4]) for i in range(4)], int(glow))
        lo, hi = [min(p[i] for p in c) for i in range(3)], [max(p[i] for p in c) for i in range(3)]
        bone.elements.append((a, b, ID, (8, 8, 8), [(f, name, tuple(uv), lo, hi, glow, True, turn)]))

    def round(self, bone, c, r, y0, y1, tex, cut=1, skip='', glow='', top=None):
        """A standing drum with clipped corners, from boxes that do not overlap. c = (x, z). cut: how much each corner loses;
        a pair (c1, c2) clips every corner in two steps."""
        (x, z), t = c, dict(tex) if isinstance(tex, dict) else {'side': tex, 'u': tex + '~', 'd': tex + '~'}
        if top: t['u'] = top + '~' if top in MATS else top
        c2, c1 = (0, cut) if not isinstance(cut, tuple) else (min(cut), max(cut))
        strips = [(r, r - c1), (r - c1, r)] if not c2 else [(r, r - c1), (r - c2, r - c2), (r - c1, r)]
        self.box(bone, (x - r, y0, z - strips[0][1]), (x + r, y1, z + strips[0][1]), t, skip, glow)
        for (_, d0), (w, d1) in zip(strips, strips[1:]):
            self.box(bone, (x - w, y0, z - d1), (x + w, y1, z - d0), t, skip + 's', glow)
            self.box(bone, (x - w, y0, z + d0), (x + w, y1, z + d1), t, skip + 'n', glow)

    def _polar(self, c, axis, r, an, d):
        """Point at radius r, angle an (degrees), offset d along the axis, round c."""
        u, v = r * math.sin(math.radians(an)), r * math.cos(math.radians(an))
        return {'x': (c[0] + d, c[1] + v, c[2] + u), 'y': (c[0] + u, c[1] + d, c[2] + v), 'z': (c[0] - u, c[1] + v, c[2] + d)}[axis]

    def _solid(self, bone, tex, pts, uv, glow, axis, flip):
        """Quad wound so that it faces away from `flip` (a point inside)."""
        n = [0, 0, 0]
        for i in range(4):
            p, q = pts[i], pts[(i + 1) % 4]
            n[0] += (p[1] - q[1]) * (p[2] + q[2]); n[1] += (p[2] - q[2]) * (p[0] + q[0]); n[2] += (p[0] - q[0]) * (p[1] + q[1])
        ctr = [sum(p[k] for p in pts) / 4 for k in range(3)]
        order = range(4) if sum(a * (b - f) for a, b, f in zip(n, ctr, flip)) >= 0 else (1, 0, 3, 2)
        l = math.sqrt(sum(k * k for k in n)) or 1
        s = (1 if order == range(4) else -1) / l
        self._quad(bone, tex, [k * s for k in n], [(pts[i], *uv[j]) for j, i in enumerate(order)], glow)

    def ring(self, bone, c, axis, r, w, d, tex, n=16, skip='', glow='', turn=0.0):
        """A wheel rim round point c: outer radius r, rim thickness w, depth d along the axis, n flat segments with true
        mitred joints. tex: a name or {'out', 'in', 'side'}. skip: letters o i f b (outer, inner, front, back)."""
        t = tex if isinstance(tex, dict) else {'out': tex, 'in': tex, 'side': tex}
        k, step = 1 / math.cos(math.pi / n), 360 / n
        wo, wi, h = 2 * r * math.tan(math.pi / n), 2 * (r - w) * math.tan(math.pi / n), d / 2
        up = lambda v: max(1, math.ceil(v - 1e-6))
        To, Ti, Ts = tex_(t['out'], up(wo), up(d)), tex_(t.get('in', t['out']), up(wi), up(d)), tex_(t['side'], up(wo), up(w))
        g = int(bool(glow))
        for i in range(n):
            a, b = i * step + turn - step / 2, i * step + turn + step / 2
            P = lambda rad, an, e: self._polar(c, axis, rad * k, an, e)
            mid = self._polar(c, axis, r - w / 2, i * step + turn, 0)
            uo, ui, e = [(0, 16), (wo, 16), (wo, 16 - d), (0, 16 - d)], [(0, 16), (wi, 16), (wi, 16 - d), (0, 16 - d)], (wo - wi) / 2
            us = [(0, 16 - w), (wo, 16 - w), (wo - e, 16), (e, 16)]
            if 'o' not in skip: self._solid(bone, To, [P(r, a, -h), P(r, b, -h), P(r, b, h), P(r, a, h)], uo, g, axis, mid)
            if 'i' not in skip: self._solid(bone, Ti, [P(r - w, a, -h), P(r - w, b, -h), P(r - w, b, h), P(r - w, a, h)], ui, g, axis, mid)
            for s, sign in (('f', -h), ('b', h)):
                if s not in skip: self._solid(bone, Ts, [P(r, a, sign), P(r, b, sign), P(r - w, b, sign), P(r - w, a, sign)], us, g, axis, mid)
            # item model stand-in: a slab, every other one a hair thinner
            dd, half, (x, y, z) = d - .12 * (i % 2), wo / 2 * .96, c
            lo, hi = {'x': ((x - dd / 2, y + r - w, z - half), (x + dd / 2, y + r, z + half)), 'z': ((x - half, y + r - w, z - dd / 2), (x + half, y + r, z + dd / 2)),
                      'y': ((x - half, y - dd / 2, z + r - w), (x + half, y + dd / 2, z + r))}[axis]
            self._ghost(bone, lo, hi, {'x': {'u': t['out'], 'd': t.get('in', t['out']), 'w': t['side'], 'e': t['side']},
                                       'z': {'u': t['out'], 'd': t.get('in', t['out']), 'n': t['side'], 's': t['side']},
                                       'y': {'s': t['out'], 'n': t.get('in', t['out']), 'u': t['side'], 'd': t['side']}}[axis],
                        glow, (axis, (-1 if axis == 'x' else 1) * (i * step + turn)), c)

    def _ghost(self, bone, a, b, tex, glow, rot, org):
        """An element that only the item model sees."""
        keep = len(bone.quads)
        self.box(bone, a, b, tex, '', 'a' if glow else '', rot, org)
        del bone.quads[keep:]

    def _ghost_round(self, bone, *args, **kw):
        keep = len(bone.quads)
        self.round(bone, *args, **kw)
        del bone.quads[keep:]

    def drum(self, bone, c, axis, r, d, side, cap, n=8, skip='', glow=''):
        """A solid n-sided drum (n = 8 or 12), flat sides to the axes. skip: f / b leaves out the cap at the low / high end."""
        if d > 16:  # longer than a tile: two drums end to end
            i = 'xyz'.index(axis)
            for s, sk in ((-1, skip.replace('b', '') + 'b'), (1, skip.replace('f', '') + 'f')):
                self.drum(bone, tuple(v + (s * d / 4 if j == i else 0) for j, v in enumerate(c)), axis, r, d / 2, side, cap, n, sk, glow)
            return
        k, step, h = 1 / math.cos(math.pi / n), 360 / n, d / 2
        wo, g, size = 2 * r * math.tan(math.pi / n), int(bool(glow)), max(1, math.ceil(2 * r - 1e-6))
        Ts, Tc = tex_(side, max(1, math.ceil(wo - 1e-6)), max(1, math.ceil(d - 1e-6))), tex_(cap, min(16, size), min(16, size))
        for i in range(n):
            a, b = i * step - step / 2, i * step + step / 2
            self._solid(bone, Ts, [self._polar(c, axis, r * k, q, e) for q, e in ((a, -h), (b, -h), (b, h), (a, h))],
                        [(0, 16), (wo, 16), (wo, 16 - d), (0, 16 - d)], g, axis, c)
        f = min(16, size) / (2 * r)
        for s, e in (('f', -h), ('b', h)):
            if s in skip: continue
            ps = [self._polar(c, axis, r * k, i * step + step / 2, e) for i in range(n)]
            uv = [((r + r * k * math.sin(math.radians(i * step + step / 2))) * f, 16 - (r + r * k * math.cos(math.radians(i * step + step / 2))) * f) for i in range(n)]
            for i in range(1, n // 2):
                q = [i - 1, i, n - 1 - i, n - i]
                self._cap(bone, Tc, [ps[j] for j in q], [uv[j] for j in q], g, c)
        cut, (x, y, z) = r * (1 - math.tan(math.pi / 8)), c
        m = {'side': side, 'u': cap, 'd': cap}
        keep = len(bone.quads)
        if axis == 'y': self.round(bone, (x, z), r, y - h, y + h, {'side': side, 'u': cap + '~', 'd': cap + '~'}, cut)
        else:
            q = r - cut
            for lo, hi in (((-r, -q), (r, q)), ((-q, -r), (q, -q)), ((-q, q), (q, r))):
                if axis == 'x': self.box(bone, (x - h, y + lo[1], z + lo[0]), (x + h, y + hi[1], z + hi[0]), {'w': cap + '~', 'e': cap + '~', 'all': side})
                else: self.box(bone, (x + lo[0], y + lo[1], z - h), (x + hi[0], y + hi[1], z + h), {'n': cap + '~', 's': cap + '~', 'all': side})
        del bone.quads[keep:]

    def lathe(self, bone, c, prof, side, n=8, glow=False, inside=False, rib=None, rib_w=1.0, item=True):
        """A turned shape: sloped bands between the rings of prof = [(radius, y), ...] (bottom to top), n flat sides.
        inside also draws the inner faces. rib: a material for a raised strip on every corner."""
        k, step, cy = 1 / math.cos(math.pi / n), 360 / n, (c[0], 0, c[1])
        for (r0, y0), (r1, y1) in zip(prof, prof[1:]):
            slant = math.hypot(y1 - y0, r1 - r0)
            w0, w1 = 2 * r0 * math.tan(math.pi / n), 2 * r1 * math.tan(math.pi / n)
            w = max(w0, w1)
            if w > 16 or slant > 16: raise ValueError(f'{self.id}: lathe band too big ({w:.1f} x {slant:.1f})')
            T = tex_(side, max(1, math.ceil(w - 1e-6)), max(1, math.ceil(slant - 1e-6)))
            e0, e1 = (w - w0) / 2, (w - w1) / 2
            uv = [(e0, 16), (w - e0, 16), (w - e1, 16 - slant), (e1, 16 - slant)]
            mid = (c[0], (y0 + y1) / 2 + (r1 - r0) * 2 * (1 if y1 >= y0 else -1), c[1])
            for i in range(n):
                a, b = i * step - step / 2, i * step + step / 2
                P = lambda r, an, y: self._polar(cy, 'y', r * k, an, y)
                pts = [P(r0, a, y0), P(r0, b, y0), P(r1, b, y1), P(r1, a, y1)]
                self._cap(bone, T, pts, uv, int(glow), mid)
                if inside:
                    q = bone.quads[-1]
                    v = [q['v'][j * 5:j * 5 + 5] for j in range(4)]
                    bone.quads.append({'t': q['t'], 'n': [-z for z in q['n']], 'g': q['g'], 'v': [z for j in v[::-1] for z in j]})
                if rib:
                    da = math.degrees(rib_w / 2)
                    o = .35
                    pts = [P(r0 + o, b - da / max(r0, 1), y0), P(r0 + o, b + da / max(r0, 1), y0), P(r1 + o, b + da / max(r1, 1), y1), P(r1 + o, b - da / max(r1, 1), y1)]
                    pts = [tuple(p) for p in pts]
                    rt = tex_(rib, max(1, math.ceil(rib_w)), max(1, math.ceil(slant)))
                    self._cap(bone, rt, pts, [(0, 16), (rib_w, 16), (rib_w, 16 - slant), (0, 16 - slant)], int(glow), mid)
            if item and abs(y1 - y0) > .3:
                keep, r = len(bone.quads), (r0 + r1) / 2
                self.round(bone, c, r, min(y0, y1), max(y0, y1), {'side': side, 'u': side, 'd': side} if side != 'glass' else {'side': side}, r * .5)
                del bone.quads[keep:]

    def _cap(self, bone, tex, pts, uv, g, inside):
        n = [0, 0, 0]
        for i in range(4):
            p, q = pts[i], pts[(i + 1) % 4]
            n[0] += (p[1] - q[1]) * (p[2] + q[2]); n[1] += (p[2] - q[2]) * (p[0] + q[0]); n[2] += (p[0] - q[0]) * (p[1] + q[1])
        l = math.sqrt(sum(k * k for k in n)) or 1
        out = sum(a * (b - f) for a, b, f in zip(n, pts[0], inside)) >= 0
        if not out: pts, uv, n = pts[::-1], uv[::-1], [-k for k in n]
        self._quad(bone, tex, [k / l for k in n], [(p, *u) for p, u in zip(pts, uv)], g)

    def spokes(self, bone, c, axis, r0, r1, w, d, tex, n=8, skip='', turn=0.0):
        x, y, z = c
        for k in range(n):
            if axis == 'x': a, b = (x - d / 2, y + r0, z - w / 2), (x + d / 2, y + r1, z + w / 2)
            elif axis == 'z': a, b = (x - w / 2, y + r0, z - d / 2), (x + w / 2, y + r1, z + d / 2)
            else: a, b = (x - w / 2, y - d / 2, z + r0), (x + w / 2, y + d / 2, z + r1)
            self.box(bone, a, b, tex, skip, rot=(axis, 360 / n * k + turn), org=c)

    # ------------------------------------------------------------------------------------------------------------- export
    def _rest(self, bone):
        """Rest pose of a bone as (rotation, translation)."""
        by = {b.name: b for b in self.bones}
        R, T = ID, (0, 0, 0)
        chain = []
        while bone: chain.append(bone); bone = by.get(bone.parent)
        for b in reversed(chain):
            Q = euler(b.rot)
            off = tuple(p - q for p, q in zip(b.pivot, app(Q, b.pivot)))
            T = tuple(t + k for t, k in zip(T, app(R, off)))
            R = mul(R, Q)
        return R, T

    def _elements(self, bones, posed=False):
        out, texs = [], {}
        key = lambda name: '#' + texs.setdefault(name, f't{len(texs)}')
        r3 = lambda p: [round(k, 3) + 0.0 for k in p]
        for bone in bones:
            BR, BT = self._rest(bone) if posed else (ID, (0, 0, 0))
            for a, b, R, org, faces in bone.elements:
                M = mul(BR, R)
                # each tile (or the whole box, if no face is tiled) becomes one element
                groups = {}
                for f, name, uv, lo, hi, g, split, turn in faces:
                    k = ((tuple(lo), tuple(hi)) if split else (tuple(a), tuple(b))) + (g,)
                    groups.setdefault(k, []).append((f, name, uv, turn))
                for (lo, hi, g), fs in groups.items():
                    ctr = [(p + q) / 2 for p, q in zip(lo, hi)]
                    half = [(q - p) / 2 for p, q in zip(lo, hi)]
                    if M is ID or all(abs(M[i][j] - ID[i][j]) < 1e-9 for i in range(3) for j in range(3)):
                        e = {'from': r3(p + t for p, t in zip(lo, BT)), 'to': r3(p + t for p, t in zip(hi, BT)), 'faces': {}}
                        for f, name, uv, turn in fs:
                            e['faces'][f] = {'uv': r3(uv), 'texture': key(name), **({'rotation': turn} if turn else {})}
                    else:
                        best = vanilla_rot(M)
                        ax, an, _, C = best
                        w = [o + k for o, k in zip(org, app(R, [i - o for i, o in zip(ctr, org)]))]
                        w = [k + t for k, t in zip(app(BR, w), BT)]
                        long = half.index(max(half))
                        if rot_error(M, best) > .2 and max(half) > 2.2 * sorted(half)[1] and len(fs) > 2:
                            out += self._steps(M, w, half, long, fs, key, r3, g)  # a slanted post: a stair of short pieces
                            continue
                        h2 = [abs(k) for k in app(C, half)]
                        nlo, nhi = [p - q for p, q in zip(w, h2)], [p + q for p, q in zip(w, h2)]
                        e = {'from': r3(nlo), 'to': r3(nhi), 'faces': {}}
                        if an: e['rotation'] = {'origin': r3(w), 'axis': ax, 'angle': an}
                        for f, name, uv, turn in fs:
                            n2 = app(C, NORMAL[f])
                            f2 = next(k for k, v in NORMAL.items() if v == tuple(n2))
                            old = [q - o for q, o in zip(_face(f, lo, hi)[1][0], ctr)]
                            cn = [p + q for p, q in zip(app(C, old), w)]
                            new = _face(f2, nlo, nhi)[1]
                            k = min(range(4), key=lambda i: sum((p - q) ** 2 for p, q in zip(new[i], cn)))
                            d = {'uv': r3(uv), 'texture': key(name)}
                            if (turn // 90 - k) % 4: d['rotation'] = (turn // 90 - k) % 4 * 90
                            e['faces'][f2] = d
                    if g: e['shade'] = False
                    out.append(e)
        return out, {v: f'clamorworks:block/{k}' for k, v in texs.items()}

    def _steps(self, M, w, half, long, fs, key, r3, g):
        out, d = [], [M[i][long] for i in range(3)]
        up = max(range(3), key=lambda i: abs(d[i]))
        thick = sorted(half)[1]
        n = max(2, math.ceil(half[long] / thick))
        h = [thick] * 3
        h[up] = half[long] * abs(d[up]) / n + .01
        name = {f: (t, uv) for f, t, uv, _ in fs}
        for i in range(n):
            o = [p + q * half[long] * (2 * (i + .5) / n - 1) for p, q in zip(w, d)]
            e = {'from': r3(p - q for p, q in zip(o, h)), 'to': r3(p + q for p, q in zip(o, h)), 'faces': {}}
            for f in FACES:
                t, uv = name.get(f) or next(iter(name.values()))
                e['faces'][f] = {'uv': [0, 8, min(16, round(2 * thick, 2)), min(16, round(8 + 2 * h[up], 2))], 'texture': key(t)}
            if g: e['shade'] = False
            out.append(e)
        return out

    def save(self, block_model=True, particle='enamel', cutout=False, item=True, fit=None, lift=0.0):
        """Writes the cw_model, the chunk model of the baked bones and the item model."""
        self.cutout = cutout
        if particle in MATS: particle = tex(particle)
        super().save(block_model, particle)
        if item: self.save_item(fit, lift, particle)

    def _save_block_model(self, particle):
        els, texs = self._elements([b for b in self.bones if b.baked])
        for e in els:
            assert min(e['from']) >= -16 and max(e['to']) <= 32, f'{self.id}: baked box outside -16..32: {e["from"]} {e["to"]}'
        o = {'parent': 'block/block', 'ambientocclusion': False, 'textures': {'particle': f'clamorworks:block/{particle}', **texs}}
        if self.cutout: o['render_type'] = 'minecraft:cutout'
        o['elements'] = els
        write_json(f'models/block/{self.id}.json', o, compact=True)

    def save_item(self, fit=None, lift=0.0, particle='enamel'):
        """Item model: every bone in its rest pose, shrunk so its largest side is `fit` px (default: the block grid)."""
        els, texs = self._elements(self.bones, posed=True)
        s = (fit or 16) / (max(self.size) * 16)
        for e in els:
            for k in ('from', 'to'):
                x, y, z = e[k]
                e[k] = [round(8 + (x - 8) * s, 3), round(y * s + lift, 3), round(8 + (z - 8) * s, 3)]
            if 'rotation' in e:
                x, y, z = e['rotation']['origin']
                e['rotation']['origin'] = [round(8 + (x - 8) * s, 3), round(y * s + lift, 3), round(8 + (z - 8) * s, 3)]
        o = {'parent': 'block/block', 'textures': {'particle': f'clamorworks:block/{particle}', **texs}}
        if getattr(self, 'cutout', False): o['render_type'] = 'minecraft:cutout'
        o['elements'] = els
        write_json(f'models/item/{self.id}.json', o, compact=True)


# ------------------------------------------------------------------------------------------------------------- blockstates
TURN = {'north': 0, 'east': 90, 'south': 180, 'west': 270}


def variant(model, y=0, x=0):
    v = {'model': f'clamorworks:block/{model}'}
    if x: v['x'] = x
    if y: v['y'] = y
    return v


def facing_state(id, model=None):
    write_json(f'blockstates/{id}.json', {'variants': {f'facing={f}': variant(model or id, y) for f, y in TURN.items()}})
