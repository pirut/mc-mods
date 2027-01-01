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
    'wool': ['6f7078', '93949a', 'b3b4b6', 'cfcfcc', 'e6e5df', 'f8f6ee'], 'night': ['0e1424', '16203a', '203056', '2f4a7c', '4f78ac', '9cc4e0'],
    'water': ['16285e', '23469c', '356bd0', '5a97ee', '93c6fb', 'd8f0ff'], 'steam': ['8f99a6', 'b4bdc8', 'd3dae1', 'e9eef1', 'f8fbfb', 'ffffff'],
    'raw': ['5b3a30', '8c6150', 'b98972', 'dcb298', 'f3d6bf', 'fff0e2'], 'bolt': ['6b4a06', 'a87a10', 'e0ae22', 'ffd93e', 'fff084', 'fffbd2'],
    'go': ['0d3a1c', '1a6a32', '2fa34e', '56d676', 'a6f7b4', 'e6ffe6'], 'blue': ['16264f', '2f4f9e', '3f6fd0', '5f8fe4', '79a6f0', 'c4dafb'],
    'yellow': ['5e430b', 'a8791a', 'e0ae34', 'eec456', 'f8dc7a', 'fdf3c4'], 'basalt': ['0d0c0f', '18171b', '232127', '2f2d34', '3d3a42', '504c55'],
    'nether': ['14070b', '251015', '36181d', '492228', '5e3036', '7b464b'], 'black': ['0d0b10', '1b181f', '2a262f', '39343f', '4b4551', '655e6c'],
    'quartz': ['9a8b81', 'c0b2a6', 'dbd0c5', 'ebe3da', 'f6f1ea', 'ffffff'], 'rack': ['351011', '4f1b1b', '6a2827', '833634', '9c4946', 'b86560'],
    'scrap': ['120e10', '1f181a', '2e2528', '3f3539', '55484d', '766669'],
    'echo': ['0c4247', '1f7f82', '49bdb7', '8ff0df', 'c8fff2', 'f6fffc'], 'debris': ['2a1a14', '40291f', '5a3c2e', '7a5542', '98715a', 'bd967a'], 'gild': ['5a3408', '9a6412', 'd1992a', 'f2c94c', 'fde88a', 'fffbd6'],
    'ember': ['3a0d08', '7d1f0c', 'c7420f', 'f07a1e', 'ffb84a', 'fff0b8'],
    'spark': ['3d0508', '7d0c0e', 'c81d1a', 'ff4a30', 'ff9070', 'ffe0c8'], 'pitch': ['050407', '0e0c13', '1a1722', '2b2738', '4f4864', '8f88ad'],
    'glass': ['3f7f86', '64aab0', '94d0d2', 'c2ecea', 'e6fbf8', 'ffffff'], 'brew': ['1d4a1c', '2f7a2a', '4fae3c', '7fd858', 'b4f58a', 'ecffd0'],
    'red': ['3d0f12', '64191b', '8f2a28', 'b8423a', 'd96c58', 'f0a08a'], 'leaf': ['15330f', '24521a', '3a7428', '579a3a', '7fc058', 'b4e28c'],
    'leather': ['2b140b', '4c2614', '733d20', '98572f', 'bb7743', 'd99c66'],
    'paper': ['8f8468', 'b5a985', 'd6cba6', 'ece3c4', 'f8f3df'],
}


def tone(ramp, t):
    """Colour at tone t of a ramp, snapped to a whole tone: 0 is the deepest shadow. The ramp 'clear' is a hole (glass)."""
    if ramp == 'clear': return CLEAR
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
# A painter gets (w, h, ox, oy, r): the size, the world position of its top left pixel (right and down) and a random
# generator; it returns Tones. Edge light is added afterwards, where the face really ends. Faces under 10 px either way are
# `small`: they take the variant without block frames, painted as if it were under 10 px high.
MATS, SOFT, SIZED = {}, {}, set()


def mat(soft=1.0, sized=False):
    """soft: how strong the edge light on the face's border is. sized: drawn afresh for every face size; the others are one
    16x16 block that repeats in step with the world, as block textures do."""
    def deco(f):
        MATS[f.__name__], SOFT[f.__name__] = f, soft
        if sized: SIZED.add(f.__name__)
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


SMALL = [False]  # set while the frameless variant of a block is painted


def blocks_of(w, h, ox, oy, r, ramp, base, amp, field, size=16, run=5):
    """Polished blocks, one to every 16 px: a raised border round a field a shade darker, with its own worn patches."""
    c, g = Tones(w, h, ramp, base), clusters(r, w, h, amp, run)
    for y in range(h):
        for x in range(w):
            bx, by = (ox + x) % size, (oy + y) % size
            d = min(bx, by, size - 1 - bx, size - 1 - by)
            whole = not SMALL[0]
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


@mat(1)
def netherite(w, h, ox, oy, r):
    """Near-black plates with a warm sheen, one to a block, a gold stud in each corner."""
    c = blocks_of(w, h, ox, oy, r, 'scrap', 2.7, .5, -.5, run=6)
    for y in range(h):
        for x in range(w):
            a, b = (ox + x) % 16, (oy + y) % 16
            if not SMALL[0] and {a, 15 - a} & {3} and {b, 15 - b} & {3}: c.put(x, y, 3.2, 'gild')
    return c


@mat(1.2)
def gilt(w, h, ox, oy, r):
    """Heavy old gold."""
    c, g = Tones(w, h, 'gild', 2.6), clusters(r, w, h, .5, 5, .5)
    for y in range(h):
        for x in range(w): c.put(x, y, 2.5 + g[y][x])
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
            big = not SMALL[0]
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
    up = not SMALL[0]  # the other variant lies down
    c, g = Tones(w, h, 'planks', 2.8), clusters(r, h if up else w, w if up else h, .7, 7, .9)
    for y in range(h):
        for x in range(w): c.put(x, y, 2.8 + (g[x][y] if up else g[y][x]))
    return c


@mat(0)
def dark(w, h, ox, oy, r):
    """The soot-black inside of a machine: bricks that are barely there."""
    return courses(w, h, ox, oy, r, 'deep', .6, (4, 4), 8, 4, 0, .35, .2)


@mat(0, sized=True)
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


@mat(0, sized=True)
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


@mat(0)
def cells(w, h, ox, oy, r):
    """Sun glass: night-blue panes of 6 px in thin iron strips, a glint in each."""
    c = Tones(w, h, 'night', 2)
    for y in range(h):
        for x in range(w):
            bx, by = x % 8, y % 8
            if bx in (0, 7) or by in (0, 7): c.put(x, y, (2.3 if bx == 0 or by == 0 else .9) + r.uniform(-.3, .3), 'metal')
            else: c.put(x, y, 1.5 + (1 if bx == 1 or by == 1 else 0) + (1.9 if bx + by in (6, 7) and bx < 5 else 0) + r.uniform(-.3, .3))
    return c


@mat(0)
def fluid(w, h, ox, oy, r):
    """Near white liquid, for code to tint: long slow ripples."""
    c, g = Tones(w, h, 'metal', 3.9), clusters(r, w, h, .8, 9, .5)
    for y in range(h):
        for x in range(w): c.put(x, y, 3.9 + g[y][x] * .9)
    return c


# -- pictures that say what a machine does: 10 x 10 in a 12 x 12 plate --------------------------------------------------
PICTURES = {
    'pick': ['..wwwww...', '.wwWWWWw..', '......WWw.', '.....bBWW.', '....bB.WWw', '...bB...Ww', '..bB....Ww', '.bB.....Ww', 'bB......w.', 'B.........'],
    'flame': ['....o.....', '....oo....', '.o..ooo...', '.oo.oroo..', '.oorryroo.', '.orryyrro.', '.oryYYyro.', '.oryYYyro.', '..oryyro..', '...oooo...'],
    'hammer': ['.wwwwwwww.', 'wWWWWWWWWd', 'wWWWWWWWWd', '.dddbBddd.', '....bB....', '....bB....', '....bB....', '....bB....', '....bB....', '....BB....'],
    'drop': ['....cc....', '....cc....', '...cccC...', '...cccC...', '..ccccCC..', '.cPcccCCC.', '.cPcccCCC.', '.cPPccCCC.', '..cccCCC..', '...CCCC...'],
    'bolt': ['.....zzzz.', '....zzzz..', '...zzzz...', '..zzzzzz..', '.zzzzzZ...', '...zzZ....', '..zzZ.....', '..zZ......', '.zZ.......', '.Z........'],
    'flask': ['...wwww...', '....ww....', '....ww....', '....ww....', '...wggw...', '..wggggw..', '.wgGgggGw.', '.wggggGgw.', '.wggGgggw.', '..wwwwww..'],
    'card': ['.pppppp...', '.ppppppp..', '.pkppkppp.', '.pppppppp.', '.pkkppkpp.', '.pppppppp.', '.ppkppkkp.', '.pppppppp.', '.pppppppp.', '.nnnnnnnn.'],
    'down': ['...pppp...', '...pppp...', '...pppp...', 'pppppppppp', '.pppppppp.', '...pppp...', '....pp....'],
    'up': ['....pp....', '...pppp...', '.pppppppp.', 'pppppppppp', '...pppp...', '...pppp...', '...pppp...'],
    'sun': ['z...zz...z', '.z..zz..z.', '..zzzzzz..', '..zyYyyz..', 'zzzYYyyzzz', 'zzzyyyyzzz', '..zyyyyz..', '..zzzzzz..', '.z..zz..z.', 'z...zz...z'],
    'oil': ['....kk....', '....kk....', '...kkkk...', '...kkkk...', '..kkkkkk..', '.kPkkkkkk.', '.kPkkkkkk.', '.kPPkkkkk.', '..kkkkkk..', '...kkkk...'],
    'plus': ['...qqqq...', '...qqqq...', '...qqqq...', 'qqqqqqqqqq', 'qqqqqqqqqq', 'qqqqqqqqqq', 'qqqqqqqqqq', '...qqqq...', '...qqqq...', '...qqqq...'],
    'minus': ['cccccccccc', 'cccccccccc', 'cccccccccc', 'CCCCCCCCCC'],
    'cart': ['..........', '.wwwwwwww.', '.WddddddW.', '.WddddddW.', '.WWWWWWWW.', '..WWWWWW..', '..dd..dd..', '..dd..dd..', 'nnnnnnnnnn', '.b..bb..b.'],
    'parcel': ['www....www', '.d......d.', '.bbbbbbbb.', '.bBBppBBb.', '.bBBppBBb.', '.bbbppbbb.', '.bBBppBBb.', '.bBBBBBBb.', '.bbbbbbbb.', '..........'],
    'fork': ['z..w..w..z', 'z..w..w..z', '.z.w..w.z.', '.z.w..w.z.', '...w..w...', '...wwww...', '....ww....', '....ww....', '....ww....', '....ww....'],
    'push': ['....pp....', '...pppp...', '..pppppp..', '....pp....', '....pp....', '..........', '....cc....', '...cccC...', '..cPccCC..', '...ccCC...'],
    'reactor': ['...WWWW...', '.WW....WW.', '.W..o...W.', 'W..oo....W', 'W..oroo..W', 'W.orryro.W', 'W.oryYyo.W', '.W.oyyo.W.', '.WW....WW.', '...WWWW...'],
    'exchange': ['..o.......', '..oo......', '.orro.....', '.oryro....', '.oyYyo.c..', '..oyo.cc..', '.....cccC.', '.....cccC.', '.....cPCC.', '......CC..'],
    'turbine': ['.ww....zz.', '.www..zz..', '..ww.zzzz.', '....d.zz..', 'ww.ddd.z..', 'wwwddd....', 'ww..d.....', '...ww.....', '..www.....', '..ww......'],
    'lava': ['..o.....zz', '.oo....zz.', '.oro..zz..', 'orro.zzzz.', 'oryro..zz.', 'oyYro.zz..', 'oyYyo.z...', 'oryyo.....', '.ooo......', '..........'],
    'ear': ['.bbbb..e..', 'bb..bb..e.', 'b....b.e.e', 'b.bb.b.e.e', 'b.b..b.e.e', 'b.bbb..e.e', 'b..b..e.e.', '.b.b..e...', '.bbb......', '..b.......'],
    'gate': ['..eeeeee..', '.ee....ee.', 'ee..pp..ee', 'e...pp...e', 'e..pppp..e', 'e.p.pp.p.e', 'e...pp...e', 'e..p..p..e', 'e..p..p..e', 'ee.p..p.ee'],
    'deep': ['.ww....ww.', 'wwWW..WWww', '...WbbW...', '....bb....', '....bb....', '.pppppppp.', '..pppppp..', '...pppp...', '....pp....', 'oroyyyyoro'],
    'dynamo': ['e...e..zzz', '.e...e.zz.', '..e...zzz.', 'e..e.zzzzz', '.e.e...zz.', '.e.e..zz..', 'e..e..z...', '..e..z....', '.e...z....', 'e.........'],
    'hush': ['q...zz...q', '.q.zzzz.q.', '..qzzzzq..', '..zqzzqz..', '..zzqqzz..', '..zzqqzz..', '.zzqzzqzz.', '.zqzzzzqz.', '.qZZZZZZq.', 'q...ZZ...q'],
    'left': ['...pp.....', '..ppp.....', '.ppppppppp', 'pppppppppp', 'pppppppppp', '.ppppppppp', '..ppp.....', '...pp.....'], 'right': ['.....pp...', '.....ppp..', 'ppppppppp.', 'pppppppppp', 'pppppppppp', 'ppppppppp.', '.....ppp..', '.....pp...'],
}
SMALL_PICTURES = {  # the same in 6 x 6, for plates of 8
    'bolt': ['...zz.', '..zz..', '.zzzz.', '..zz..', '.zz...', 'zz....'], 'sun': ['z.zz.z', '.zzzz.', 'zzYYzz', 'zzyyzz', '.zzzz.', 'z.zz.z'],
    'pick': ['.wwww.', 'wWbbWw', 'w.bb.w', '..bb..', '..bb..', '..bb..'],
    'left': ['..p...', '.pp...', 'pppppp', 'pppppp', '.pp...', '..p...'], 'right': ['...p..', '...pp.', 'pppppp', 'pppppp', '...pp.', '...p..'],
}
INKS = {'w': ('metal', 5), 'W': ('metal', 3.6), 'd': ('metal', 2), 'b': ('planks', 5), 'B': ('planks', 3.2), 'o': ('glow', 1), 'r': ('glow', 2), 'y': ('glow', 3), 'Y': ('glow', 5),
        'c': ('water', 3), 'C': ('water', 2), 'P': ('water', 5), 'z': ('bolt', 3), 'Z': ('bolt', 2), 'g': ('leaf', 4), 'G': ('leaf', 5), 'p': ('paper', 3), 'k': ('pitch', .6), 'q': ('spark', 3), 'n': ('copper', 3), 'e': ('echo', 3)}


def sign_plate(w, h, r, picture=None):
    """A picture on a board in a copper frame. Without one: a wooden frame with a leather back, for the game to hang an item in."""
    c = Tones(w, h, 'copper', 3)
    light = picture in ('oil', 'note')
    for y in range(h):
        for x in range(w):
            d, tl = min(x, y, w - 1 - x, h - 1 - y), min(x, y) <= min(w - 1 - x, h - 1 - y)
            if not picture:
                if d < 2: c.put(x, y, (4.8 if tl else 2.2) if d == 0 else (3.4 if tl else 3) + r.choice((0, 0, -.7)), 'planks')
                else: c.put(x, y, 2.6 if d == 2 and tl else 4.1 + r.choice((0, 0, 0, -.6)), 'leather')
            elif d == 0: c.put(x, y, 3.6 if tl else 1.2)
            elif light: c.put(x, y, 2 if y == 1 or x == 1 else 3.6, 'paper')
            else: c.put(x, y, .3 if y == 1 or x == 1 else 1.3, 'deep')
    rows = (PICTURES if w > 10 else SMALL_PICTURES).get(picture, ())
    for j, row in enumerate(rows):
        for i, ch in enumerate(row):
            if ch in INKS: c.put((w - len(row)) // 2 + i, (h - len(rows)) // 2 + j, INKS[ch][1], INKS[ch][0])
    return c


SHAPES = {'red': ('spark', ('#####',) * 5), 'amber': ('glow', ('..#..', '.###.', '#####', '.###.', '..#..')), 'green': ('go', ('.###.', '.###.', '#####', '.###.', '.###.'))}


def _signal_lamp(colour, lit):
    """A 7 px pane with a 5 px lamp; the shape says the colour too."""
    def paint(w, h, ox, oy, r):
        ramp, rows = SHAPES[colour]
        c = Tones(w, h, 'deep', .3)
        for y, row in enumerate(rows):
            for x, ch in enumerate(row):
                if ch == '#': c.put(x + 1, y + 1, (5 if (x, y) == (2, 2) else 4 if (x, y) in ((1, 2), (2, 1)) else 3) if lit else 1.9 - .5 * (x + y > 4), ramp if lit else 'deep')
                elif lit: c.put(x + 1, y + 1, 0, ramp)
        return c
    return paint


for _c in SHAPES:
    for _on in (0, 1): MATS[f'light_{_c}_{_on}'], SOFT[f'light_{_c}_{_on}'] = _signal_lamp(_c, _on), 0; SIZED.add(f'light_{_c}_{_on}')


TAGS = {  # field, sign in 6 x 6
    'supply': ('copper', 3, ('..pp..', '.pppp.', '..pp..', 'p.pp.p', 'p....p', 'pppppp')), 'request': ('green', 1.2, ('..pp..', '..pp..', '.pppp.', 'p.pp.p', 'p....p', 'pppppp')),
    'store': ('planks', 4.2, ('pppppp', 'p....p', 'pppppp', 'p.pp.p', 'p....p', 'pppppp')), 'buffer': ('glow', 2, ('.p..p.', 'ppp.p.', '.p..p.', '.p..p.', '.p.ppp', '.p..p.'))}


def _tag(name):
    def paint(w, h, ox, oy, r):
        ramp, t, rows = TAGS[name]
        c = Tones(w, h, ramp, t)
        for y in range(h):
            for x in range(w):
                if min(x, y, w - 1 - x, h - 1 - y) == 0: c.put(x, y, t + (1 if (y == 0 or x == 0) and x < w - 1 and y < h - 1 else -1.2))
                elif rows[y - 1][x - 1] == 'p': c.put(x, y, 4.6, 'paper')
                elif rows[y - 1][x - 2 if x > 1 else 0] == 'p' and x > 1: c.put(x, y, t - 1.6)
        return c
    return paint


for _t in TAGS: MATS['tag_' + _t], SOFT['tag_' + _t] = _tag(_t), 0; SIZED.add('tag_' + _t)


@mat(0, sized=True)
def pad(w, h, ox, oy, r):
    """A landing pad: copper rim, dark middle, one bold pale ring."""
    c = Tones(w, h, 'deep', 1.6)
    for y in range(h):
        for x in range(w):
            d, q = min(x, y, w - 1 - x, h - 1 - y), math.hypot(x + .5 - w / 2, y + .5 - h / 2)
            if d == 0: c.put(x, y, 3.8 if x == 0 or y == 0 else 2, 'copper')
            elif 3.2 <= q < 5.2: c.put(x, y, 3.8 if x + y < w else 3, 'paper')
            else: c.add(x, y, r.choice((0, 0, .8, -.6)))
    return c


@mat(.8)
def wool(w, h, ox, oy, r):
    """Near white wool, for code to tint."""
    c, g = Tones(w, h, 'wool', 4), clusters(r, w, h, .6, 2, .9)
    for y in range(h):
        for x in range(w): c.put(x, y, 4 + g[y][x])
    return c


@mat(1)
def sack(w, h, ox, oy, r):
    """Rough cloth."""
    c, g = Tones(w, h, 'paper', 1.6), clusters(r, w, h, .6, 2, .9)
    for y in range(h):
        for x in range(w): c.put(x, y, 1.7 + g[y][x] + (.3 if (x + y) % 2 else 0))
    return c


@mat(1)
def chest_wood(w, h, ox, oy, r):
    """A crate: boards in a darker frame."""
    c = MATS['planks'](w, h, ox, oy, r)
    for y in range(h):
        for x in range(w): c.add(x, y, .9)
    return c


@mat(0, sized=True)
def sign_blank(w, h, ox, oy, r): return sign_plate(w, h, r)


def _picture(name):
    def paint(w, h, ox, oy, r): return sign_plate(w, h, r, name)
    MATS['sign_' + name], SOFT['sign_' + name] = paint, 0
    SIZED.add('sign_' + name)


for _p in PICTURES: _picture(_p)


@mat(.8, sized=True)
def workbench(w, h, ox, oy, r):
    """A table top with the nine squares of crafting cut into it, each 12 px."""
    c = MATS['planks'](w, h, 0, 0, r)
    for y in range(h):
        for x in range(w): c.add(x, y, -.5)
    x0, y0 = (w - 38) // 2, (h - 38) // 2
    g = clusters(r, 38, 38, .6, 6, .6)
    for y in range(38):
        for x in range(38):
            bx, by = x % 12, y % 12
            if bx < 2 or by < 2: c.put(x0 + x, y0 + y, .4, 'planks')
            else: c.put(x0 + x, y0 + y, 4.1 + g[y][x] * .6 + (.9 if bx == 2 or by == 2 else -.9 if bx == 11 or by == 11 else 0), 'planks')
    return c


@mat(.8, sized=True)
def workbench_hot(w, h, ox, oy, r):
    """The same table in near-black metal: the grooves between the nine squares glow."""
    c = MATS['workbench'](w, h, 0, 0, r)
    x0, y0 = (w - 38) // 2, (h - 38) // 2
    for y in range(h):
        for x in range(w):
            a, b = x - x0, y - y0
            if 0 <= a < 38 and 0 <= b < 38 and (a % 12 < 2 or b % 12 < 2): c.put(x, y, (3.4 if a % 12 in (2, 0) or b % 12 == 0 else 2.6) + r.choice((0, 0, .9)), 'ember')
            else: c.put(x, y, c.t[y][x] - 1.5, 'scrap')
    return c


@mat(.5, sized=True)
def books(w, h, ox, oy, r):
    """Shelves of books: boards 2 px thick, 9 px apart, spines of every colour and height."""
    c = Tones(w, h, 'planks', .2)
    for y0 in range(0, h, 11):
        for x in range(w):
            for k in (0, 1): c.put(x, y0 + k, (4, 2.2)[k] + r.choice((0, 0, -.6)))
        x = 0
        while x < w:
            n, tall, ramp, t = r.choice((2, 3, 3)), r.choice((7, 8, 8, 9)), r.choice(('red', 'leaf', 'water', 'copper', 'paper', 'red', 'green')), r.uniform(2.2, 3.2)
            if r.random() < .08: x += n; continue
            for i in range(n):
                for y in range(tall):
                    v = t + (.8 if i == 0 else -.9 if i == n - 1 else 0) + (.5 if y == 0 else 0)
                    if y in (2, tall - 2) and n > 2: v = 4.3
                    c.put(x + i, y0 + 10 - y if y0 + 10 < h else h - 1 - y, v if y not in (2, tall - 2) or n < 3 else 4, ramp if y not in (2, tall - 2) or n < 3 else 'bolt')
            x += n
    return c


@mat(.5, sized=True)
def page(w, h, ox, oy, r):
    """A written page."""
    c = Tones(w, h, 'paper', 3.4)
    for y in range(h):
        for x in range(w): c.put(x, y, 3.4 + r.choice((0, 0, 0, .5)))
    for y in range(2, h - 1 if w > 5 else 0, 2):
        for x in range(2, 2 + r.randint((w - 3) // 2, w - 3)):
            if r.random() < .86: c.put(x, y, 1.2, 'planks')
    return c


@mat(0, sized=True)
def globe(w, h, ox, oy, r):
    """Sea and land."""
    c = Tones(w, h, 'water', 2.6)
    blobs = [(r.randrange(w), r.randrange(h), r.uniform(1.4, 2.8)) for _ in range(max(2, w * h // 26))]
    for y in range(h):
        for x in range(w):
            land = any(math.hypot(x - a, (y - b) * 1.3) < q for a, b, q in blobs)
            c.put(x, y, (3.4 if land else 2.4) + (.8 if y < h * .35 else -.6 if y > h * .75 else 0) + r.choice((0, 0, .5, -.5)), 'leaf' if land else 'water')
    return c


@mat(.7)
def ore(w, h, ox, oy, r):
    """Broken rock full of raw iron."""
    c = MATS['cobble'](w, h, ox, oy, r)
    for cx, cy in ((3, 3), (11, 5), (6, 10), (14, 13), (1, 13), (9, 15)):
        for dx, dy, t in ((0, 0, 4.4), (1, 0, 3.4), (0, 1, 3), (1, 1, 2), (2, 1, 1.4), (-1, 1, 3.6)): c.put((cx + dx - ox) % 16, (cy + dy - oy) % 16, t, 'raw')
    return c


@mat(.4)
def water(w, h, ox, oy, r):
    c, g = Tones(w, h, 'water', 2.4), clusters(r, w, h, .8, 7, .6)
    for y in range(h):
        for x in range(w): c.put(x, y, 2.5 + g[y][x])
    return c


@mat(0, sized=True)
def window(w, h, ox, oy, r):
    """Glass in an iron frame, two thirds full of water."""
    c = Tones(w, h, 'water', 3)
    top = 1 + round((h - 2) * .36)
    for y in range(h):
        for x in range(w):
            if min(x, y, w - 1 - x, h - 1 - y) == 0: c.put(x, y, 4.3 if y == 0 or x == 0 else 1.5, 'metal')
            elif y < top: c.put(x, y, 1.6 if y == 1 else 2.2, 'deep')
            elif y == top: c.put(x, y, 5)
            else: c.put(x, y, 2.9 + r.choice((0, 0, .6, -.6)))
    for k in range(3, w - 3, 9):
        for q in range(min(h - 3, 4)): c.put(k + q, h - 3 - q, 4.4)
    return c


@mat(.6)
def steam(w, h, ox, oy, r):
    c, g = Tones(w, h, 'steam', 3.4), clusters(r, w, h, .7, 4, .7)
    for y in range(h):
        for x in range(w): c.put(x, y, 3.5 + g[y][x])
    return c


@mat(0, sized=True)
def glass(w, h, ox, oy, r):
    """Clear glass: pale edges, a few glints, nothing between. Only for bones that are not baked (they are drawn cut out)."""
    c = Tones(w, h, 'clear')
    for y in range(h):
        for x in (0, w - 1): c.put(x, y, 3.6 if x == 0 else 2.2, 'glass')
    for x in range(w): c.put(x, 0, 4, 'glass'); c.put(x, h - 1, 2, 'glass')
    for y0 in range(4, h - 4, 13):
        for k in range(min(w - 4, 5)):
            if w > 6: c.put(2 + k, y0 + 5 - k, 4, 'glass')
    return c


@mat(0, sized=True)
def glass_round(w, h, ox, oy, r):
    """The glass of a round tank: no upright edges, since one at every step looks like a cage of bars. Glints near the middle."""
    c = Tones(w, h, 'clear')
    for x in range(w): c.put(x, 0, 4, 'glass'); c.put(x, h - 1, 2, 'glass')
    if 12 <= w <= 30:
        for y0 in range(5, h - 9, 17):
            for k in range(7):
                for q in ((0, 1) if 1 < k < 5 else (0,)): c.put(w // 2 - 4 + k + q, y0 + 7 - k, 4, 'glass')
    return c


@mat(.5)
def knob(w, h, ox, oy, r):
    """Solid teal glass: insulators."""
    c = Tones(w, h, 'glass', 2)
    for y in range(h):
        for x in range(w): c.put(x, y, 2 + (1.6 if x == 1 and y < h - 1 else 0) + r.choice((0, 0, .5)))
    return c


@mat(.5)
def oil(w, h, ox, oy, r):
    c, g = Tones(w, h, 'pitch', 1.3), clusters(r, w, h, .9, 6, .35)
    for y in range(h):
        for x in range(w): c.put(x, y, 1.3 + max(-.6, g[y][x] * 1.3))
    return c


@mat(.3)
def brew(w, h, ox, oy, r):
    """Something green that works."""
    c, g = Tones(w, h, 'brew', 2.6), clusters(r, w, h, .8, 5, .8)
    for y in range(h):
        for x in range(w): c.put(x, y, 2.7 + g[y][x])
    return c


@mat(0, sized=True)
def spark(w, h, ox, oy, r):
    """Charged redstone: red at the rim, near white inside."""
    c = Tones(w, h, 'spark', 3)
    for y in range(h):
        for x in range(w):
            d = min(x, w - 1 - x)
            c.put(x, y, (2.2, 2.9)[d > 0] + (1.1 if x % 7 == 3 else 0) + r.choice((0, 0, 0, .5)))
    return c


@mat(0)
def arc(w, h, ox, oy, r):
    """Lightning."""
    c = Tones(w, h, 'bolt', 4)
    for y in range(h):
        for x in range(w): c.put(x, y, 4 + r.choice((0, 1, 1, 0)))
    return c


def _winding(w, h, across):
    c = Tones(w, h, 'copper', 3)
    for y in range(h):
        for x in range(w): c.put(x, y, (4.3, 3.2, 1.2)[(x if across else y) % 3])
    return c


@mat(1, sized=True)
def pointer(w, h, ox, oy, r):
    """Bright clean copper."""
    c = Tones(w, h, 'copper', 3.3)
    for y in range(h):
        for x in range(w): c.put(x, y, 3.2)
    return c


@mat(.4)
def winding_x(w, h, ox, oy, r): return _winding(w, h, True)


@mat(.4)
def winding_y(w, h, ox, oy, r): return _winding(w, h, False)


@mat(1)
def leather(w, h, ox, oy, r):
    c, g = Tones(w, h, 'leather', 2.6), clusters(r, w, h, .5, 3)
    for y in range(h):
        for x in range(w): c.put(x, y, 2.6 + g[y][x])
    return c


@mat(1)
def sheet(w, h, ox, oy, r):
    """Copper without seams, for round things."""
    SMALL[0], keep = True, SMALL[0]
    c = MATS['copper'](w, h, 3, 5, r)
    SMALL[0] = keep
    return c


@mat(0)
def coals(w, h, ox, oy, r):
    """Glowing embers."""
    c, g = Tones(w, h, 'glow', 2), clusters(r, w, h, 1.2, 2, 1.2)
    for y in range(h):
        for x in range(w): c.put(x, y, 2.9 + g[y][x])
    return c


@mat(0, sized=True)
def flame(w, h, ox, oy, r):
    """One tongue of fire: pointed, hot inside."""
    c = Tones(w, h, 'glow', 2)
    for y in range(h):
        for x in range(w):
            d = abs(x + .5 - w / 2) / (w / 2)
            c.put(x, y, 1.7 + 4 * (y + .5) / h * (1.15 - .5 * d) + r.uniform(-.3, .3))
    return c


@mat(1)
def belt(w, h, ox, oy, r):
    """Belt weave, seen from the side or below."""
    c = Tones(w, h, 'belt', 2)
    for y in range(h):
        for x in range(w): c.put(x, y, 2 + (.55 if (x + y) % 2 else -.45) + r.uniform(-.25, .25))
    return c


@mat(.0, sized=True)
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
_names_by_picture, _pictures, _blocks, _tiles = {}, {}, {}, {}


def _save_tile(m, px, plain):
    """Writes a 16x16 picture once and returns its name: the material's own name for the plain block, else with a checksum."""
    key = m, tuple(c for row in px.p for c in row)      # by material, so that names do not depend on what was built first
    if key not in _names_by_picture:
        name = plain or f'{m}_{zlib.crc32(repr(key[1]).encode()) & 0xffffff:06x}'
        assert name not in _pictures, name
        _names_by_picture[key], _pictures[name] = name, key
        save_tex(name, px.image())
    return _names_by_picture[key]


def block(m, small):
    """The repeating 16x16 block of a material."""
    if (m, small) not in _blocks:
        SMALL[0] = small
        _blocks[m, small] = MATS[m](16, 16, 0, 0, rng(m))
        SMALL[0] = False
    return _blocks[m, small]


LAID = {'flow', 'deep_bricks', 'tuff_bricks', 'stone_bricks', 'cobble', 'planks', 'dark', 'bars'}  # courses must run on from box to box
GRAIN = {'wool', 'sack', 'beam', 'belt', 'plate', 'felt', 'fluid', 'cells'}


def _inlay(c, marks, r):
    """marks: (x0, y0, x1, y1, material) in face pixels from the lower left corner. A plate throws a shadow right and down; a
    hole is lit on its lower lip."""
    for x0, y0, x1, y1, k in marks:
        X0, Y0, X1, Y1 = x0, c.h - y1, x1, c.h - y0
        if k in ('hole', 'slot'):
            for y in range(Y0, Y1):
                for x in range(X0, X1): c.put(x, y, 1.4 if y == Y0 or x == X0 else .5 + r.uniform(-.2, .3), 'deep')
            for x in range(X0, X1): c.add(x, Y1, .9)
            if k == 'slot':          # a punched card stands in it
                for y in range(Y0 + 2, Y1):
                    for x in range(X0 + 1, X1): c.put(x, y, 3.4 - (1.2 if x == X1 - 1 else 0) - (1.9 if (x - X0 + y * 2) % 5 == 0 and y > Y0 + 2 else 0), 'paper')
            continue
        c.plate(X0, Y0, X1, Y1, {'iron': 'metal'}.get(k, k), 3, r)
        for x in range(X0, X1 + 1): c.add(x, Y1, -1.2)
        for y in range(Y0, Y1): c.add(X1, y, -.9)


def tiles(m, w, h, ox=0, oy=0, edge='udlr', marks=()):
    """The pieces that cover a w x h face: (texture, left, right, top, bottom, u, v), in pixels from the face's top left
    corner, u v being the texture pixel at the piece's own top left. ox, oy: world place of the face's top left corner."""
    if m.startswith('@'): return [(m[1:], 0, w, 0, h, 0, 16 - h)]
    sized = m in SIZED
    thin = (w < 9.5 or h < 9.5) and m not in LAID
    ox, oy = (0, 0) if sized or thin or m in GRAIN else (ox % 16, oy % 16)  # no courses, no frames: any start is as good
    key = (m, w, h, ox, oy, edge, tuple(marks))
    if key in _tiles: return _tiles[key]
    fx, fy = math.floor(ox), math.floor(oy)
    W, H = math.ceil(ox + w - 1e-6) - fx, math.ceil(oy + h - 1e-6) - fy      # whole pixels the face touches
    small = H < 10 or W < 10
    if m == 'beam': small = W > H
    r, soft = rng(f'{m}:{W}x{H}:{len(marks)}'), SOFT[m]
    if sized: c = MATS[m](W, H, 0, 0, r)
    else:
        b, c = block(m, small), Tones(W, H, 'deep')
        for y in range(H):
            for x in range(W): c.put(x, y, b.t[(fy + y) % 16][(fx + x) % 16], b.r[(fy + y) % 16][(fx + x) % 16])
    _inlay(c, marks, r)
    for x in range(W):
        if 'u' in edge and H > 1: c.add(x, 0, soft)
        if 'd' in edge and H > 1: c.add(x, H - 1, -soft)
    for y in range(H):
        if 'l' in edge and W > 1: c.add(0, y, soft * .7)
        if 'r' in edge and W > 1: c.add(W - 1, y, -soft * .8)
    px, out = c.px(), []
    back = None if sized else block(m, small).px()
    for ty in range(0, fy + H, 16):
        for tx in range(0, fx + W, 16):
            def at(i, j):
                x, y = tx + i - fx, ty + j - fy
                if 0 <= x < W and 0 <= y < H: return px.p[y][x]
                return back.p[j][i] if back else px.get(x, y)
            part = Px(16, 16).each(at)
            plain = None
            if not sized and part.p == back.p: plain = m if not small or back.p == block(m, False).px().p else m + '_small'
            l, rt, t, bt = max(0, tx - ox), min(w, tx + 16 - ox), max(0, ty - oy), min(h, ty + 16 - oy)
            if rt - l > 1e-6 and bt - t > 1e-6: out.append((_save_tile(m, part, plain), l, rt, t, bt, ox + l - tx, oy + t - ty))
    _tiles[key] = out
    return out


def tex(m, w=16, h=16):
    """Name of a texture of this material: the plain block for a repeating one."""
    return tiles(m, w, h, edge='' if m not in SIZED else 'udlr')[0][0]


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
            ox = {'north': -b[0], 'south': a[0], 'west': a[2], 'east': -b[2], 'up': a[0], 'down': a[0]}[f]
            oy = {'up': a[2], 'down': -b[2]}.get(f, -b[1])
            parts = tiles(m, w, h, ox, oy, flat if f in ('up', 'down') else edge, marks.get(f[0], ()))
            at = lambda s, t: tuple(c[3][k] + (c[2][k] - c[3][k]) * s / w + (c[0][k] - c[3][k]) * t / h for k in range(3))  # from the top left
            for name, l, r, t0, t1, u, v in parts:
                pts, uv = [at(l, t1), at(r, t1), at(r, t0), at(l, t0)], (u, v, u + r - l, v + t1 - t0)
                self._quad(bone, name, app(R, n), [(put(p), q, z) for p, (q, z) in
                                                   zip(pts, ((uv[0], uv[3]), (uv[2], uv[3]), (uv[2], uv[1]), (uv[0], uv[1])))], int(f in gl))
                lo, hi = [min(p[k] for p in pts) for k in range(3)], [max(p[k] for p in pts) for k in range(3)]
                faces.append((f, name, uv, lo, hi, f in gl, len(parts) > 1, 0))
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

    def round(self, bone, c, axis, r, d, tex, step=2, hole=0, cap=None, skip='', grow=0):
        """A round thing as Minecraft would build it: slabs in whole steps of `step` px. hole: radius of the opening in a ring.
        tex: the rim (a name or a dict of faces); cap: the two round ends. skip: 'f' / 'b' leaves out the low / high end. grow: px by
        which the whole outline swells, for a hoop that hugs a barrel."""
        x, y, z = c
        h, n = d / 2, int(round(r / step))
        half = lambda rad, m: 0 if abs(m) >= rad else max(step, round(math.sqrt(rad * rad - m * m) / step) * step)
        rows = []
        for i in range(-n, n):
            m = (i + .5) * step
            w, q = half(r, m), half(hole, m) if hole else 0
            if rows and rows[-1][2:] == (w, q) and not (rows[-1][1] == 0): rows[-1] = (rows[-1][0], (i + 1) * step, w, q)
            else: rows.append((i * step, (i + 1) * step, w, q))
        # join the two halves of the middle row
        out = []
        for row in rows:
            if out and out[-1][2:] == row[2:]: out[-1] = (out[-1][0], row[1], *row[2:])
            else: out.append(row)
        t = dict(tex) if isinstance(tex, dict) else {'all': tex}
        ends = {'z': 'ns', 'x': 'we', 'y': 'ud'}[axis]
        for k in ends: t[k] = cap or t.get(k) or t.get('all')
        drop = ''.join(k for k, q in zip({'z': 'ns', 'x': 'we', 'y': 'du'}[axis], 'fb') if q in skip)
        if grow: out = [(lo - grow if lo <= 0 else lo + grow, hi + grow if hi >= 0 else hi - grow, w + grow, q) for lo, hi, w, q in out]
        for lo, hi, w, q in out:
            inner = '' if hole else ({'y': 's' if hi <= 0 else 'n' if lo >= 0 else ''}.get(axis, 'u' if hi <= 0 else 'd' if lo >= 0 else ''))
            e = 'lr' + ('' if hi <= 0 and -lo < r - .1 or lo >= 0 and hi < r - .1 else ('d' if hi <= 0 else 'u') if axis != 'y' else ('u' if hi <= 0 else 'd'))
            if lo < 0 < hi: e = 'lr'
            for u0, u1 in ((-w, w),) if not q else ((-w, -q), (q, w)):
                a, b = {'z': ((x + u0, y + lo, z - h), (x + u1, y + hi, z + h)), 'x': ((x - h, y + lo, z + u0), (x + h, y + hi, z + u1)),
                        'y': ((x + u0, y - h, z + lo), (x + u1, y + h, z + hi))}[axis]
                self.box(bone, a, b, t, drop + inner, edge='udlr' if axis == 'y' else e, flat=e if axis == 'y' else 'udlr')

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
        loose = ('puff', 'chip', 'bubble', 'sparks', 'drip', 'pour')   # smoke and splinters stay out of the inventory
        els, texs = self._elements([b for b in self.bones if not b.name.startswith(loose)], posed=True)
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
