"""Materials and a richer model builder for machines.py, belts.py and items.py.

The look: Minecraft first, brutalist second (docs/SPEC.md section 1). A *material* is a little painter that draws the pixel
art for one face at 16 px a block: pixel clusters, 4-6 hue-shifted tones, lit top and left edges, dark bottom and right edges.
Painters know where the face sits in the world, so courses of brick and boards run on from box to box. Faces over 16 px are
cut into 16x16 tiles; equal tiles are written once.

`Mk` is cwlib.Model with: automatic material tiles, one-letter face lists, inlays, rotated boxes (moving bones only), stepped
wheels, and item models that keep every rotation that a vanilla element can show.
"""
import math, zlib
from PIL import Image
from cwlib import Model, FACES, PAL, _face, rng, save_tex, write_json

CLEAR = (0, 0, 0, 0)
RAMP = {  # the guide's ramps with one more shadow and one more light at the ends, shifted in hue
    'deep': ['1d1c24', *PAL['deep'], '8d8f97'], 'stone': ['4d4d52', *PAL['stone'], 'bcbbb4'], 'tuff': ['3b3e39', *PAL['tuff'], 'a9ab98'],
    'metal': ['55565e', *PAL['metal'], 'fafaf6'], 'copper': ['4e231f', *PAL['copper'], 'f6b98f'], 'green': ['33695c', *PAL['green'], '98d3b4'],
    'planks': ['2a1a0f', *PAL['planks'], 'a58352'], 'belt': ['121011', *PAL['belt'], '4f4a47', '68615b'], 'glow': ['6e2a12', *PAL['glow'], 'fffbe6'],
    'diamond': ['0e4a50', '1f7a78', '2fb5ab', '5de0d3', 'b5fff4', 'f0fffb'],
    'felt': ['3c2022', '55302f', '6f423d', '89564c', 'a26d5f', 'bb8878'], 'night': ['0e1424', '16203a', '203056', '2f4a7c', '4f78ac', '9cc4e0'],
    'paper': ['8f8468', 'b5a985', 'd6cba6', 'ece3c4', 'f8f3df'],
}


def tone(ramp, t):
    """Colour at tone t of a ramp, snapped to a whole tone: 0 is the deepest shadow."""
    r = RAMP[ramp]
    h = r[max(0, min(len(r) - 1, int(math.floor(t + .5))))]
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4)) + (255,)


class Px:
    """A small canvas of finished colours (y runs down)."""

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
            for x in range(self.w): self.p[y][x] = f(x, y)
        return self

    def image(self):
        im = Image.new('RGBA', (self.w, self.h))
        im.putdata([c for row in self.p for c in row])
        return im


class Tones:
    """A canvas of (ramp, tone) pixels, so that light and shadow can be laid over any material."""

    def __init__(self, w, h, ramp, t=2.5):
        self.w, self.h = w, h
        self.r, self.t = [[ramp] * w for _ in range(h)], [[t] * w for _ in range(h)]

    def add(self, x, y, d):
        if 0 <= x < self.w and 0 <= y < self.h: self.t[y][x] += d

    def put(self, x, y, t, ramp=None):
        if 0 <= x < self.w and 0 <= y < self.h:
            self.t[y][x] = t
            if ramp: self.r[y][x] = ramp

    def plate(self, x0, y0, x1, y1, ramp, t, r, amp=.45, hi=1.1, lo=1.1):
        """A raised plate with its own lit and dark edges and a little wear."""
        g = clusters(r, x1 - x0, y1 - y0, amp)
        for y in range(y0, y1):
            for x in range(x0, x1):
                d = (hi if y == y0 or x == x0 else 0) - (lo if y == y1 - 1 or x == x1 - 1 else 0)
                self.put(x, y, t + d + (g[y - y0][x - x0] if abs(d) < .1 else 0), ramp)

    def px(self): return Px(self.w, self.h).each(lambda x, y: tone(self.r[y][x], self.t[y][x]))


def clusters(r, w, h, amp=.5, run=4, share=.5):
    """Stone-like noise: short horizontal dashes of a lighter or darker tone, some two rows deep."""
    g = [[0.0] * w for _ in range(h)]
    for _ in range(max(1, int(w * h * share / 3))):
        x, y, n, v = r.randrange(w), r.randrange(h), r.randint(1, run), r.choice((-1, -1, 1)) * amp * r.uniform(.7, 1.5)
        for k in range(n):
            if x + k < w: g[y][x + k] = v
        if n > 2 and r.random() < .35 and y + 1 < h:
            for k in range(1, n - 1):
                if x + k < w: g[y + 1][x + k] = v
    return g


# -------------------------------------------------------------------------------------------------------------- materials
# A painter gets (w, h, ox, oy, r): the face size, the world position of its top left pixel (right and down) and a random
# generator; it returns Tones. Edge light is added afterwards, where the face really ends.
MATS, SOFT = {}, {}


def mat(soft=1.0):
    """soft: how strong the edge light on the face's border is."""
    def deco(f):
        MATS[f.__name__], SOFT[f.__name__] = f, soft
        return f
    return deco


def courses(w, h, ox, oy, r, ramp, base, rows, length, shift, joint, amp=.5, spread=.5):
    """Masonry: rows = heights of the courses (they repeat), each stone `length` long, every other course moved by `shift`."""
    c, period, tones = Tones(w, h, ramp, base), sum(rows), {}
    g = clusters(r, w, h, amp)
    for y in range(h):
        gy, k = oy + y, 0
        cyc, rest = divmod(gy, period)
        while rest >= rows[k]: rest -= rows[k]; k += 1
        n, rh = cyc * len(rows) + k, rows[k]
        for x in range(w):
            gx = ox + x + (shift if n % 2 else 0)
            b, bx = divmod(gx, length)
            t = tones.setdefault((n % 8, b % 4), rng(f'{ramp}{n % 8}{b % 4}').uniform(-spread, spread)) + base
            if rest == rh - 1 or bx == length - 1: c.put(x, y, joint)
            else:
                t += (1.0 if rest == 0 else .0) + (.55 if bx == 0 else 0) - (.9 if rest == rh - 2 and rh > 3 else 0) - (.6 if bx == length - 2 else 0)
                c.put(x, y, t + g[y][x])
    return c


@mat(.6)
def deep_bricks(w, h, ox, oy, r):
    """Dark slab stone, laid in low courses."""
    return courses(w, h, ox, oy, r, 'deep', 2.9, (4, 4), 8, 4, .7, .45)


@mat(.6)
def tuff_bricks(w, h, ox, oy, r):
    """Warm grey-green stone: a tall course, then a thin one."""
    return courses(w, h, ox, oy, r, 'tuff', 2.8, (5, 3), 8, 4, .8, .5)


def blocks_of(w, h, ox, oy, r, ramp, base, amp, field, size=16, run=5):
    """Polished blocks, one to every 16 px: a raised border round a field a shade darker, with its own worn patches."""
    c, g = Tones(w, h, ramp, base), clusters(r, w, h, amp, run)
    for y in range(h):
        for x in range(w):
            bx, by = (ox + x) % size, (oy + y) % size
            d = min(bx, by, size - 1 - bx, size - 1 - by)
            whole = w >= 10 and h >= 10
            t = base + g[y][x]
            if whole:
                if d == 0: t = base + (1 if (by == 0 or bx == 0) and not (by == size - 1 or bx == size - 1) else -1.3)
                elif d == 2: t = base + field + (-.9 if (by == 2 or bx == 2) and not (by == size - 3 or bx == size - 3) else .9)
                elif d > 2: t += field
            c.put(x, y, t)
    return c


@mat(1)
def deep(w, h, ox, oy, r): return blocks_of(w, h, ox, oy, r, 'deep', 3.0, .5, -.5)


@mat(1)
def stone(w, h, ox, oy, r): return blocks_of(w, h, ox, oy, r, 'stone', 3.0, .5, -.35)


@mat(1)
def tuff(w, h, ox, oy, r): return blocks_of(w, h, ox, oy, r, 'tuff', 2.9, .5, -.4)


@mat(1)
def iron(w, h, ox, oy, r):
    """Iron plates, one to a block, each in a raised frame, with long rolling marks."""
    return blocks_of(w, h, ox, oy, r, 'metal', 3.1, .5, -.25, run=7)


@mat(1)
def plate(w, h, ox, oy, r):
    """Plain worn iron without frames: wheels."""
    return blocks_of(w, h, ox, oy, r, 'metal', 2.7, .6, 0, 4096, 6)


@mat(1)
def diamond(w, h, ox, oy, r):
    """Diamond plate: the same frame, clear cyan, with slanting glints."""
    c = blocks_of(w, h, ox, oy, r, 'diamond', 2.5, .4, -.3)
    for y in range(h):
        for x in range(w):
            k = (ox + x + oy + y) % 16
            if k in (5, 6, 9) and 0 < x < w - 1 and 0 < y < h - 1: c.add(x, y, 1.1 if k != 9 else .6)
    return c


@mat(.7)
def cobble(w, h, ox, oy, r):
    """Cobbles: rounded stones of several sizes, lit from the top left, packed in dark gaps."""
    q = rng('cobble seeds')
    seeds = [(2, 2), (7, 1), (12, 3), (4, 7), (9, 6), (14, 8), (1, 12), (6, 12), (11, 11), (15, 14)]
    tint = [q.uniform(-.55, .55) for _ in seeds]
    c, g = Tones(w, h, 'stone', 2.8), clusters(r, w, h, .5, 3)
    for y in range(h):
        for x in range(w):
            gx, gy, near = (ox + x) % 16, (oy + y) % 16, []
            for i, (sx, sy) in enumerate(seeds):
                dx, dy = (gx - sx + 8) % 16 - 8, (gy - sy + 8) % 16 - 8
                near.append((math.hypot(dx * .92, dy * 1.12), i, dx, dy))
            near.sort()
            (d0, i, dx, dy), d1 = near[0], near[1][0]
            if d1 - d0 < .75: c.put(x, y, .45 if (gx + gy) % 3 else 1)
            else: c.put(x, y, 2.9 + tint[i] - .34 * (dx + dy) * (.8 if d0 > 1 else .3) + g[y][x] * .7)
    return c


@mat(.7)
def stone_bricks(w, h, ox, oy, r):
    """Grey stone, squared and laid in courses half a block high."""
    return courses(w, h, ox, oy, r, 'stone', 2.9, (8,), 16, 8, .7, .55, .35)


@mat(1.1)
def copper(w, h, ox, oy, r):
    """Copper plate in 8 px sheets, gone green in the corners and along the seams."""
    c, g = Tones(w, h, 'copper', 2.9), clusters(r, w, h, .55, 4, .5)
    for y in range(h):
        for x in range(w):
            bx, by = (ox + x) % 16, (oy + y) % 16
            t = 2.9 + g[y][x]
            big = w > 8 and h > 8
            if big and 15 in (bx, by): t = 1.2
            elif big and 0 in (bx, by): t += .8
            c.put(x, y, t)
    for _ in range(w * h // 46):  # verdigris, in little steps that hang from an edge
        x, y = r.randrange(w), r.choice((0, h - 1, r.randrange(h)))
        for dx, dy in ((0, 0), (1, 0), (0, 1), (1, 1), (2, 0))[:r.randint(2, 5)]: c.put(x + dx, y + dy, r.choice((1, 2, 2)) + .1, 'green')
    return c


@mat(.7)
def planks(w, h, ox, oy, r):
    """Boards of 4 px, butt joints, dark gaps, nails."""
    c, g = Tones(w, h, 'planks', 3), clusters(r, w, h, .6, 6, .6)
    for y in range(h):
        b, by = divmod(oy + y, 4)
        base, cut = 3 + rng(f'board{b % 4}').uniform(-.45, .45), (b * 7 + 3) % 16
        for x in range(w):
            gx = (ox + x) % 16
            t = base + g[y][x] + (.7 if by == 0 else 0)
            if by == 3: t = 1.0 if (gx + b) % 5 else 1.6
            elif gx == cut: t = 1.1
            elif gx == (cut + 1) % 16: t += .6
            c.put(x, y, t)
    return c


@mat(.8)
def beam(w, h, ox, oy, r):
    """A squared timber: grain along its length, darker edges."""
    up = h >= w
    c, g = Tones(w, h, 'planks', 2.8), clusters(r, h if up else w, w if up else h, .7, 7, .9)
    for y in range(h):
        for x in range(w): c.put(x, y, 2.8 + (g[x][y] if up else g[y][x]))
    return c


@mat(.6)
def dark(w, h, ox, oy, r):
    """The soot-black inside of a machine: bricks that are barely there."""
    return courses(w, h, ox, oy, r, 'deep', .6, (4, 4), 8, 4, 0, .35, .2)


@mat(0)
def fire(w, h, ox, oy, r):
    """A furnace mouth: white-hot at the foot, tongues of orange, red above."""
    c = Tones(w, h, 'glow', 2)
    tops = [r.uniform(.35, .95) for _ in range(w)]
    for x in range(w):
        for y in range(h):
            k = (h - y) / h                        # 1 at the top
            t = 4.5 - 4.0 * k / max(.35, (tops[x] + tops[max(0, x - 1)]) / 2 + .35)
            c.put(x, y, t + r.uniform(-.35, .35))
    return c


@mat(0)
def lamp(w, h, ox, oy, r):
    """A warm window: bright panes, an orange rim."""
    c = Tones(w, h, 'glow', 4)
    for y in range(h):
        for x in range(w):
            d = min(x, y, w - 1 - x, h - 1 - y)
            c.put(x, y, (1.9 if d == 0 and min(w, h) > 3 else 3.0) + (1.1 if d and abs(x + y - (w + h) * .36) < 1.6 else 0) + (.6 if d > 1 and r.random() < .25 else 0))
    return c


@mat(1)
def bars(w, h, ox, oy, r):
    """Iron bars over darkness."""
    c = Tones(w, h, 'deep', .4)
    for x in range(w):
        k = (ox + x) % 4
        for y in range(h):
            if k in (1, 2): c.put(x, y, (3.4 if k == 1 else 1.8) + r.uniform(-.3, .3), 'metal')
    return c


@mat(.8)
def cells(w, h, ox, oy, r):
    """Sun glass: night-blue panes of 6 px in thin iron strips, a glint in each."""
    c = Tones(w, h, 'night', 2)
    for y in range(h):
        for x in range(w):
            bx, by = x % 8, y % 8
            if bx in (0, 7) or by in (0, 7): c.put(x, y, (2.3 if bx == 0 or by == 0 else .9) + r.uniform(-.3, .3), 'metal')
            else: c.put(x, y, 1.5 + (1 if bx == 1 or by == 1 else 0) + (1.9 if bx + by in (6, 7) and bx < 5 else 0) + r.uniform(-.3, .3))
    return c


@mat(.6)
def felt(w, h, ox, oy, r):
    """Thick felt: soft tufts."""
    c, g = Tones(w, h, 'felt', 2.6), clusters(r, w, h, .6, 2, 1)
    for y in range(h):
        for x in range(w): c.put(x, y, 2.6 + g[y][x] + (.35 if (x // 2 + y // 2) % 2 else -.25))
    return c


@mat(0)
def felt_panel(w, h, ox, oy, r):
    """Felt buttoned into a wooden frame."""
    c, f = MATS['planks'](w, h, ox, oy, r), MATS['felt'](w, h, ox, oy, r)
    for k in range(16):
        for d, v in ((0, 1), (15, -1.2)): c.add(k, d, v); c.add(d, k, v * .8)
    for y in range(2, 14):
        for x in range(2, 14):
            c.put(x, y, f.t[y][x] - (1.5 if y == 2 or x == 2 else 0) + (.8 if y == 13 or x == 13 else 0), 'felt')
    for x in (4, 10):
        for y in (4, 10):
            c.put(x, y, 4.2, 'copper'); c.put(x + 1, y, 3, 'copper'); c.put(x, y + 1, 2.4, 'copper'); c.put(x + 1, y + 1, 1, 'copper')
            for q in range(-1, 3): c.add(x + q, y + 2, -1); c.add(x + 2, y + q, -.8)
    return c


@mat(0)
def bulwark(w, h, ox, oy, r):
    """Courses of dark stone held by an iron strap and its bolts."""
    c = MATS['deep_bricks'](w, h, ox, oy, r)
    for x in range(16):
        c.add(x, 5, -1.3); c.add(x, 10, -1.2)
    c.plate(0, 6, 16, 10, 'metal', 2.3, r, .5, 1.2, 1.3)
    for y in range(6, 10): c.put(0, y, c.t[y][1]); c.put(15, y, c.t[y][14])
    for x in (2, 12): c.plate(x, 7, x + 2, 9, 'deep', 2.4, r, 0, 1.6, 1.2)
    return c


@mat(1)
def bulwark_top(w, h, ox, oy, r):
    c = blocks_of(w, h, ox, oy, r, 'deep', 3.1, .5, -.4)
    for x in (2, 12):
        for y in (2, 12): c.plate(x, y, x + 2, y + 2, 'metal', 2.8, r, 0, 1.3, 1.4)
    return c


@mat(0)
def fluid(w, h, ox, oy, r):
    """Near white liquid, for code to tint: long slow ripples."""
    c, g = Tones(w, h, 'metal', 3.9), clusters(r, w, h, .8, 9, .5)
    for y in range(h):
        for x in range(w): c.put(x, y, 3.9 + g[y][x] * .9)
    return c


@mat(1)
def belt(w, h, ox, oy, r):
    """Belt weave, seen from the side or below."""
    c = Tones(w, h, 'belt', 2)
    for y in range(h):
        for x in range(w): c.put(x, y, 2 + (.55 if (x + y) % 2 else -.45) + r.uniform(-.25, .25))
    return c


@mat(.0)
def roller(w, h, ox, oy, r):
    """The end roller with the belt round it."""
    c = Tones(w, h, 'belt', 2)
    for y in range(h):
        t = (3.9, 2.8, 2, 1.1, .3)[min(4, int(y * 5 / h))]
        for x in range(w): c.put(x, y, t + (.5 if (x + y) % 2 else -.3))
    for x in (0, w - 1):
        for y in range(h): c.put(x, y, 3 - y * 2.4 / h, 'metal')
    return c


# ------------------------------------------------------------------------------------------------------- texture tile cache
_seen, _tiles = {}, {}


def _save_tile(name, px):
    """Writes a 16x16 tile; the picture sits in the bottom left corner and its edge pixels fill the rest (clean mipmaps)."""
    full = Px(16, 16).each(lambda x, y: px.get(x, y - 16 + px.h))
    key = tuple(c for row in full.p for c in row)
    if key not in _seen:
        _seen[key] = name
        save_tex(name, full.image())
    return _seen[key]


def tiles(m, w, h, ox=0, oy=0, edge='udlr', marks=()):
    """Rows (top first) of (texture, width, height) tiles that cover a w x h face. ox, oy: world place of the top left pixel.
    edge: the sides where the face really ends. marks: inlays (x0, y0, x1, y1, material) in pixels from the lower left corner."""
    if m.startswith('@'):
        return [[(m[1:], min(16, w - x), min(16, h - y)) for x in range(0, w, 16)] for y in range(0, h, 16)]
    ox, oy, edge = ox % 32, oy % 16, ''.join(sorted(edge))
    key = (m, w, h, ox, oy, edge, tuple(marks))
    if key not in _tiles:
        r, soft = rng(f'{m}:{w}x{h}'), SOFT[m]
        c = MATS[m](w, h, ox, oy, r)
        for x0, y0, x1, y1, k in marks:  # a plate throws a shadow right and down; a hole is lit on its lower lip
            X0, Y0, X1, Y1 = x0, h - y1, x1, h - y0
            if k in ('hole', 'slot'):
                for y in range(Y0, Y1):
                    for x in range(X0, X1): c.put(x, y, 1.4 if y == Y0 or x == X0 else .5 + r.uniform(-.2, .3), 'deep')
                for x in range(X0, X1): c.add(x, Y1, .9)
                if k == 'slot':          # a punched card stands in it
                    for y in range(Y0 + 2, Y1):
                        for x in range(X0 + 1, X1): c.put(x, y, 3.4 - (1.2 if x == X1 - 1 else 0) - (1.9 if (x + y * 2) % 5 == 0 and y > Y0 + 2 else 0), 'paper')
                continue
            ramp, t = {'iron': ('metal', 3)}.get(k, (k, 3))
            c.plate(X0, Y0, X1, Y1, ramp, t, r)
            for x in range(X0, X1 + 1): c.add(x, Y1, -1.2)
            for y in range(Y0, Y1): c.add(X1, y, -.9)
        for x in range(w):
            if 'u' in edge and h > 1: c.add(x, 0, soft)
            if 'd' in edge and h > 1: c.add(x, h - 1, -soft)
        for y in range(h):
            if 'l' in edge and w > 1: c.add(0, y, soft * .7)
            if 'r' in edge and w > 1: c.add(w - 1, y, -soft * .8)
        px, out = c.px(), []
        for y in range(0, h, 16):
            row = []
            for x in range(0, w, 16):
                tw, th = min(16, w - x), min(16, h - y)
                part = Px(tw, th).each(lambda i, j: px.p[y + j][x + i])
                tail = f'_{zlib.crc32(repr(key[3:]).encode()) % 65536:04x}' if key[3:] != (0, 0, 'dlru', ()) else ''
                name = m if (w, h) == (16, 16) and not tail else f'{m}_{w}x{h}{tail}' + ('' if w <= 16 and h <= 16 else f'_{x // 16}{y // 16}')
                row.append((_save_tile(name, part), tw, th))
            out.append(row)
        _tiles[key] = out
    return _tiles[key]


def tex(m, w=16, h=16):
    """Name of the 16x16 texture that holds material m drawn for a w x h face (both at most 16)."""
    return tiles(m, w, h)[0][0][0]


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
    side, top, all. skip, glow: strings of face letters ('du'; 'a' = all)."""

    def box(self, bone, a, b, tex, skip='', glow='', rot=None, org=None, edge='udlr', marks=None, flat='udlr'):
        """edge: where the side faces really end (leave out the sides where another box carries on); flat: the same for top and bottom.
        marks: {face letter: [(x0, y0, x1, y1, material), ...]}, inlays in face pixels from the lower left corner."""
        a, b = [list(map(float, p)) for p in (a, b)]
        a, b = [min(p, q) for p, q in zip(a, b)], [max(p, q) for p, q in zip(a, b)]
        t = tex if isinstance(tex, dict) else {'all': tex}
        sk, gl, marks = _names(skip), _names(glow), marks or {}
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
            iw, ih, fl = math.ceil(w - 1e-6), math.ceil(h - 1e-6), math.floor
            ox = {'north': -b[0], 'south': a[0], 'west': a[2], 'east': -b[2], 'up': a[0], 'down': a[0]}[f]
            oy = {'up': a[2], 'down': -b[2]}.get(f, -b[1])
            top = h
            for row in tiles(m, iw, ih, fl(ox), fl(oy), flat if f in ('up', 'down') else edge, marks.get(f[0], ())):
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

    def room(self, bone, a, b, open='n', tex='dark', back=None):
        """The inside of a hollow: walls that face inwards, except on the open sides. back: another material for the far wall."""
        (x0, y0, z0), (x1, y1, z1) = a, b
        for f, p, q, wall in (('n', (x0, y0, z1), (x1, y1, z1), 's'), ('s', (x0, y0, z0), (x1, y1, z0), 'n'), ('e', (x0, y0, z0), (x0, y1, z1), 'w'),
                              ('w', (x1, y0, z0), (x1, y1, z1), 'e'), ('u', (x0, y0, z0), (x1, y0, z1), 'd'), ('d', (x0, y1, z0), (x1, y1, z1), 'u')):
            if wall not in open: self.box(bone, p, q, {f: back if back and f == 'n' else tex}, 'nsweud'.replace(f, ''), edge='')

    def wheel(self, bone, c, axis, r, d, tex, marks=None):
        """A chunky stepped wheel, as Minecraft would build one: five slabs, whole pixels. marks: inlays for the middle slab."""
        x, y, z = c
        h, cuts = d / 2, [(r, round(.42 * r)), (round(.76 * r), round(.76 * r)), (round(.42 * r), r)]
        for k, (w, v) in enumerate(cuts):
            for s in (1, -1) if k else (0,):
                lo, hi = (-v, v) if not s else sorted((s * cuts[k - 1][1], s * v))
                # lo, hi run up the wheel's face (towards the south for a lying wheel), w to both sides
                a, b = {'z': ((x - w, y + lo, z - h), (x + w, y + hi, z + h)), 'x': ((x - h, y + lo, z - w), (x + h, y + hi, z + w)),
                        'y': ((x - w, y - h, z + lo), (x + w, y + h, z + hi))}[axis]
                outer = 'lr' + ('' if not s else ('d' if s > 0 else 'u') if axis == 'y' else ('u' if s > 0 else 'd'))
                hide = '' if not s else ('n' if s > 0 else 's') if axis == 'y' else ('d' if s > 0 else 'u')
                self.box(bone, a, b, tex, hide, edge='udlr' if axis == 'y' else outer, flat=outer if axis == 'y' else 'udlr', marks=None if k else marks)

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

    def save(self, block_model=True, particle='deep', item=True, fit=None, lift=0.0):
        """Writes the cw_model, the chunk model of the baked bones and the item model."""
        if particle in MATS: particle = tex(particle)
        super().save(block_model, particle)
        if item: self.save_item(fit, lift, particle)

    def _save_block_model(self, particle):
        els, texs = self._elements([b for b in self.bones if b.baked])
        for e in els:
            assert min(e['from']) >= -16 and max(e['to']) <= 32, f'{self.id}: baked box outside -16..32: {e["from"]} {e["to"]}'
        o = {'parent': 'block/block', 'ambientocclusion': False, 'textures': {'particle': f'clamorworks:block/{particle}', **texs}}
        o['elements'] = els
        write_json(f'models/block/{self.id}.json', o, compact=True)

    def save_item(self, fit=None, lift=0.0, particle='deep', id=None):
        """Item model: every bone in its rest pose, centred and scaled so that it fills an inventory slot. fit: extra scale."""
        els, texs = self._elements(self.bones, posed=True)
        lo = [min(e['from'][k] for e in els) for k in range(3)]
        hi = [max(e['to'][k] for e in els) for k in range(3)]
        wide, tall = (hi[0] - lo[0] + hi[2] - lo[2]) / 16, (hi[1] - lo[1]) / 16
        s = min(1, 15.2 / (7.07 * wide), 15.2 / (8.66 * tall + 3.54 * wide)) * (fit or 1)
        mid = [(p + q) / 2 for p, q in zip(lo, hi)]
        put = lambda p: [round(8 + (c - o) * s + (lift if k == 1 else 0), 3) for k, (c, o) in enumerate(zip(p, mid))]
        for e in els:
            e['from'], e['to'] = put(e['from']), put(e['to'])
            if 'rotation' in e: e['rotation']['origin'] = put(e['rotation']['origin'])
        o = {'parent': 'block/block', 'textures': {'particle': f'clamorworks:block/{particle}', **texs}}
        o['elements'] = els
        write_json(f'models/item/{id or self.id}.json', o, compact=True)


# ------------------------------------------------------------------------------------------------------------- blockstates
TURN = {'north': 0, 'east': 90, 'south': 180, 'west': 270}


def variant(model, y=0, x=0):
    v = {'model': f'clamorworks:block/{model}'}
    if x: v['x'] = x
    if y: v['y'] = y
    return v


def facing_state(id, model=None):
    write_json(f'blockstates/{id}.json', {'variants': {f'facing={f}': variant(model or id, y) for f, y in TURN.items()}})
