"""Belts, dives, dividers, loader arms, posts, pipes, the tank and the two wall blocks."""
import json, math, os, re
from PIL import Image
from artkit import *
from artkit import _face, LETTER
from cwlib import ASSETS, HERE, rgb, write_json, save_tex

# ======================================================================================================= the belt family
# One frame for every shape. Height 4 is the cloth, 5 the top of the rails; rails are 2 px wide and run on from block to block
# with no seam; below them the body stands back. Bends are true arcs about the block's corner, in whole pixels.
TIERS = ('stone', 'iron', 'diamond', 'netherite')
SPEED = {'stone': 1, 'iron': 2, 'diamond': 4, 'netherite': 4}      # px per tick; netherite runs at 8, but two frames would show no direction
LOW = 3.8                                          # the baked cloth for far belts lies a hair under the moving one

def fine(a, b, n):
    """n close tones from colour a to colour b."""
    p, q = [[int(h[i:i + 2], 16) for i in (0, 2, 4)] for h in (a, b)]
    return [''.join(f'{round(x + (y - x) * k / (n - 1)):02x}' for x, y in zip(p, q)) for k in range(n)]


RAMP.update({
    'rail_stone': fine('525150', '9d9b97', 6), 'rail_iron': ['4b5059', '747b84', '8f969d', 'a8afb4', 'bfc5c8', 'd2d6d7'],
    'rail_diamond': ['0f4347', '17605f', '217f7a', '2c9f96', '41bdb0', '63d4c6'],
    'hide': fine('2f353d', '7b8796', 12), 'board': ['2b1c12', '3b2717', '4a321e', '5a3f27', '6a4c30', '7d5c3b'],
})


def wrap(name, n=16, amp=1.0, share=.4, run=4):
    """Noise along a strip of n px that meets itself at the ends."""
    r, v = rng(name), [0.0] * n
    for _ in range(round(n * share)):
        x, k, t = r.randrange(n), r.randint(1, run), r.choice((-1, 1)) * amp * r.uniform(.6, 1.1)
        for i in range(k): v[(x + i) % n] = t
    return v


def rail_tone(t, part, s):
    """(ramp, tone) of a rail at s px along it. part: o the outer pixel of its top, i the inner one, 0 and 1 the two rows of its
    side, l the lip towards the cloth."""
    s %= 16
    g = wrap(f'rail {t} {part}', amp=.8, share=.35 if t == 'stone' else .2, run=3 if t == 'stone' else 6)[s]
    if t == 'stone':
        if part in 'oi' and s in (5, 13) and part == 'oi'[s == 13]: g -= 1.3          # a chip in the edge now and then
        return 'rail_stone', {'o': 4.4, 'i': 2.9, '0': 2.4, '1': 1.2, 'l': .6}[part] + g * .8
    if t == 'iron': return 'rail_iron', {'o': 4.3, 'i': 3.0, '0': 2.4, '1': 1.1, 'l': .6}[part] + g * .5
    if t == 'netherite': return ('gild', 3.4 + g * .7) if part == 'o' else ('scrap', {'i': 2.9, '0': 3.1, '1': 1.9, 'l': .6}[part] + g * .5)
    if part == '1': return 'deep', 2.2 + g * .5
    return 'rail_diamond', {'o': 4.0, 'i': 2.8, '0': 2.0, 'l': .6}[part] + g * .4


def tile(name, f):
    """Writes a 16x16 tile from f(x, y) -> (ramp, tone)."""
    save_tex(name, Px(16, 16).each(lambda x, y: tone(*f(x, y))).image())


def polar(x, y):
    """Distance from the north-west corner, and how far round a left-hand bend (0 at the west edge, 1 at the north edge)."""
    return math.hypot(x + .5, y + .5), math.atan2(x + .5, y + .5) / (math.pi / 2)


def frame_tiles():
    for t in TIERS:
        tile(f'{t}_rail', lambda x, y: rail_tone(t, 'o' if x in (0, 15) else 'i', y))

        def bend(x, y):
            d, k = polar(x, y)
            return rail_tone(t, 'o' if d >= 15 or d < 1 else 'i', int(k * 16))
        tile(f'{t}_rail_bend', bend)

        def side(x, y):  # rows by height: 10 the lip, 11 and 12 the rail, 13..15 the body
            if y < 11: return rail_tone(t, 'l', x)
            return rail_tone(t, str(y - 11), x) if y < 13 else body_tone(t, x, y - 13)
        tile(f'{t}_side', side)
        tile(f'{t}_end', lambda x, y: end_tone(t, x, y - 12))
        tile(f'{t}_under', lambda x, y: ('deep', .9 + wrap(f'under {y}', amp=.5)[x]))


def surfaces():
    """The moving surface in three cuts: 32x32 for code, a strip of frames for far belts, and the same bent round a curve."""
    for t in TIERS:
        px = Px(16, 16).each(lambda x, y: tone(*cloth(t, x, y)))
        big = Image.new('RGBA', (32, 32))
        for x in (0, 16):
            for y in (0, 16): big.paste(px.image(), (x, y))
        save_tex(f'{t}_surface', big)
        n = 16 // SPEED[t]
        strip, bend = Image.new('RGBA', (16, 16 * n)), Image.new('RGBA', (16, 16 * n))
        for k in range(n):  # frame k is the pattern moved k*speed px towards -v (the front)
            move = k * SPEED[t]
            strip.paste(big.crop((0, move, 16, move + 16)), (0, 16 * k))

            def at(x, y):
                d, turn = polar(x, y)
                return px.p[int(16 - 16 * turn + move) % 16][min(15, int(d))]
            bend.paste(Px(16, 16).each(at).image(), (0, 16 * k))
        save_tex(f'{t}_surface_anim', strip, mcmeta={'animation': {'frametime': 1}})
        save_tex(f'{t}_surface_bend_anim', bend, mcmeta={'animation': {'frametime': 1}})


def rows(inside):
    """A set of pixels as rectangles (x0, z0, x1, z1): rows, joined where they are equally wide."""
    out = []
    for z in range(16):
        xs = [x for x in range(16) if inside(x, z)]
        if not xs: continue
        a, b = min(xs), max(xs) + 1
        if out and out[-1][3] == z and (out[-1][0], out[-1][2]) == (a, b): out[-1] = (a, out[-1][1], b, z + 1)
        else: out.append((a, z, b, z + 1))
    return out


def rim(inside, f):
    """The stretches of a pixel set's edge that look towards f (n, s, w, e): (place, from, to)."""
    out, (dx, dz) = [], {'n': (0, -1), 's': (0, 1), 'w': (-1, 0), 'e': (1, 0)}[f]
    for p in range(16):
        q = 0
        while q < 16:
            cell = lambda k: (k, p) if dz else (p, k)
            edge = lambda k: k < 16 and inside(*cell(k)) and not (inside(cell(k)[0] + dx, cell(k)[1] + dz))
            if not edge(q): q += 1; continue
            e = q
            while edge(e): e += 1
            out.append((p + (dx + dz > 0), q, e)); q = e
    return out


class Belt(Mk):
    def __init__(self, tier, name):
        super().__init__(f'{tier}_{name}')
        self.tier, self.b, self.mirror, self.turned = tier, self.bone('root', baked=True), False, False

    def put(self, f, a, b, tex, uv, turn=0):
        """One face, mirrored east-west for right-hand curves, or turned back to front for the far end of a dive."""
        (x0, y0, z0), (x1, y1, z1), (u0, v0, u1, v1) = a, b, uv
        if self.mirror: x0, x1, f, u0, u1 = 16 - x1, 16 - x0, f.translate(str.maketrans('we', 'ew')), u1, u0
        if self.turned: z0, z1, f = 16 - z1, 16 - z0, f.translate(str.maketrans('ns', 'sn'))
        if self.turned and f in 'ud': v0, v1 = v1, v0
        elif self.turned: u0, u1 = u1, u0
        self.face(self.b, f, (x0, y0, z0), (x1, y1, z1), tex, (u0, v0, u1, v1), turn)

    def moving(self, x0, z0, x1, z1, way='n', y=LOW):
        """Cloth that moves towards way."""
        uv, turn = {'n': ((x0, z0, x1, z1), 0), 'e': ((z0, 16 - x1, z1, 16 - x0), 90), 'w': ((16 - z1, x0, 16 - z0, x1), 270)}[way]
        self.face(self.b, 'u', (x0, y, z0), (x1, y, z1), f'{self.tier}_surface_anim', uv, turn)

    def wall(self, f, p, q0, q1, y0, y1, row=None, u=None):
        """An upright strip of the side tile; row: its first row (by height if left out); u: its first column (in step with the world)."""
        row, u = 16 - y1 if row is None else row, q0 if u is None else u
        a, b = ((q0, y0, p), (q1, y1, p)) if f in 'ns' else ((p, y0, q0), (p, y1, q1))
        uv = (u, row, u + q1 - q0, row + y1 - y0)
        if f in 'ne': uv = (uv[2], uv[1], uv[0], uv[3])              # so that u always runs with the coordinate
        self.put(f, a, b, f'{self.tier}_side', uv)

    def rails(self, inside, top, skip=''):
        """Rails over a set of pixels: tops, outer sides and lips. skip: sides of the block where the next belt carries on."""
        for x0, z0, x1, z1 in rows(inside): self.put('u', (x0, 5, z0), (x1, 5, z1), top, (x0, z0, x1, z1))
        if INSET:
            for x0, z0, x1, z1 in rows(inside): self.put('d', (x0, 3, z0), (x1, 3, z1), f'{self.tier}_under', (x0, z0, x1, z1))
        for f in 'nswe':
            for p, a, b in rim(inside, f):
                out = p in (0, 16) or self.outer(f, p, (a + b) / 2)
                self.wall(f, p, a, b, 3 if out else 4, 5, None if out else 10)

    def outer(self, f, p, q): return False

    def body(self, inside, rollers):
        """What stands back under the rails. rollers(f, p, a, b): first column of the side tile for a stretch of its edge."""
        for f in 'nswe':
            for p, a, b in rim(inside, f):
                if (f, p) in (('n', 0), ('w', 0)): continue       # the two mouths
                self.wall(f, p, a, b, 0, 3, 13, rollers(f, p, a, b))
        for x0, z0, x1, z1 in rows(inside): self.put('d', (x0, 0, z0), (x1, 0, z1), f'{self.tier}_under', (x0, z0, x1, z1))

    def mouth(self, f, x0=2, x1=14):
        """The end of the cloth, rolled over its drum, and the dark under it, at a side of the block."""
        p = 0 if f in 'nw' else 16
        a, b = ((x0, 1, p), (x1, LOW, p)) if f in 'ns' else ((p, 1, x0), (p, LOW, x1))
        self.put(f, a, b, f'{self.tier}_end', (x0, 16 - LOW, x1, 15))
        a, b = ((x0, 0, p), (x1, 1, p)) if f in 'ns' else ((p, 0, x0), (p, 1, x1))
        self.put(f, a, b, f'{self.tier}_end', (x0, 15, x1, 16))
        for q0, q1 in ((INSET, x0), (x1, 16 - INSET)): self.wall(f, p, q0, q1, 0, 3, 13, 6)

    def straight(self):
        for a in (0, 14): self.rails(lambda x, z: 0 <= z < 16 and a <= x < a + 2, f'{self.tier}_rail')
        for x, f in ((INSET, 'w'), (16 - INSET, 'e')): self.wall(f, x, 0, 16, 0, 3, 13)
        self.put('d', (INSET, 0, 0), (16 - INSET, 0, 16), f'{self.tier}_under', (INSET, 0, 16 - INSET, 16))
        self.moving(2, 0, 14, 16); self.mouth('n'); self.mouth('s')

    def curve(self):
        cell = lambda lo, hi: lambda x, z: 0 <= x < 16 and 0 <= z < 16 and lo <= math.hypot(x + .5, z + .5) < hi
        self.outer = lambda f, p, q: f in 'se' and math.hypot(p, q) > 8
        self.rails(cell(14, 16), f'{self.tier}_rail_bend'); self.rails(cell(0, 2), f'{self.tier}_rail_bend')
        full = cell(0, 16 - INSET)
        first = lambda f, p, a, b: 1 if a == 0 else 6       # a roller on the flat at either end, plain between
        self.body(full, first)
        for x0, z0, x1, z1 in rows(cell(0, 15)): self.put('u', (x0, LOW, z0), (x1, LOW, z1), f'{self.tier}_surface_bend_anim', (x0, z0, x1, z1))
        self.mouth('n'); self.mouth('w')

    def tilt(self, a, b, faces, deg):
        """A box turned by 45 degrees about the middle of the slope's rail line, with its own pieces of texture."""
        R, org = axis_rot('x', deg), (8, 13, 8)
        spin = lambda p: tuple(o + k for o, k in zip(org, app(R, [i - o for i, o in zip(p, org)])))
        out = []
        for f, (name, uv) in faces.items():
            n, c, _ = _face(LETTER[f], a, b)
            u0, v0, u1, v1 = uv
            self._quad(self.b, name, app(R, n), [(spin(p), *q) for p, q in zip(c, ((u0, v1), (u1, v1), (u1, v0), (u0, v0)))], 0)
            out.append((LETTER[f], name, tuple(uv), a, b, False, False, 0))
        self.b.elements.append((list(a), list(b), R, org, out))

    def slope(self, up):
        """The same profile, leaning: everything keeps its height above and below the line of the rails, so the joints are clean."""
        t, k, half = self.tier, math.sqrt(.5), 8 * math.sqrt(2)
        deg, z0, z1, side, rail = 45 if up else -45, 8 - half, 8 + half, f'{t}_side', f'{t}_rail'
        h = lambda y: 13 - (5 - y) * k                          # a height of the flat belt, measured square to the slope
        for x0, out, inn in ((0, 'w', 'e'), (14, 'e', 'w')):
            uv = lambda f, r0, r1: (0, r0, 16, r1) if f == 'w' else (16, r0, 0, r1)
            hair = .06                                          # a hair in, so as not to fight with the feet
            self.tilt((x0 + hair, h(3), z0), (x0 + 2 - hair, h(5), z1), {'u': (rail, (x0, 0, x0 + 2, 16)), out: (side, uv(out, 11, 13)), inn: (side, uv(inn, 10, 12)), 'd': (f'{t}_under', (0, 0, 2, 16))}, deg)
        self.tilt((INSET + .06, h(0), z0), (15.94 - INSET, h(3), z1), {'w': (side, (0, 13, 16, 16)), 'e': (side, (16, 13, 0, 16)), 'd': (f'{t}_under', (INSET, 0, 16 - INSET, 16))}, deg)
        self.tilt((2, h(3), z0), (14, h(LOW), z1), {'u': (f'{t}_surface_anim', (2, 0, 14, 16))}, deg)
        # the foot: where the slope leaves the flat; and two wooden legs under its high end
        foot, high = (14, 16) if up else (0, 2), (1, 3) if up else (13, 15)
        for x0, x1, o, i in ((0, 2, 'w', 'e'), (14, 16, 'e', 'w')):
            for f in (o, i):
                p = x0 if f == 'w' else x1
                self.wall(f, p, *foot, 3 if f == o else 4, 5, None if f == o else 10)
            self.put('d', (x0, 3, foot[0]), (x1, 3, foot[1]), f'{t}_under', (x0, foot[0], x1, foot[1])); self.put('u', (x0, 4.95, foot[0]), (x1, 4.95, foot[1]), rail, (x0, foot[0], x1, foot[1]))
        for f, p in (('w', INSET), ('e', 16 - INSET)): self.wall(f, p, *((13, 16) if up else (0, 3)), 0, 3, 13, 6)
        self.put('u', (2, LOW, foot[0]), (14, LOW, foot[1]), f'{t}_surface_anim', (2, foot[0], 14, foot[1]))      # or one sees the ground through the joint
        self.mouth('s' if up else 'n')
        for x in (2, 12):
            self.box(self.b, (x, 0, high[0]), (x + 2, 13.4, high[1]), LEG[t], 'u', edge='lrd')


def belts():
    for t in TIERS:
        for shape in ('straight', 'left', 'right', 'up', 'down'):
            m = Belt(t, 'belt_' + shape)
            m.mirror = shape == 'right'
            if shape == 'straight': m.straight()
            elif shape in ('left', 'right'): m.curve()
            else: m.slope(shape == 'up')
            m.save(particle=f'{t}_under', item=False)
            if shape == 'straight': m.save_item(particle=f'{t}_under', id=f'{t}_belt')
        write_json(f'blockstates/{t}_belt.json', {'variants': {
            f'facing={f},shape={s}': variant(f'{t}_belt_{s}', y) for f, y in TURN.items() for s in ('straight', 'left', 'right', 'up', 'down')}})


# ------------------------------------------------------------------------------------------------- dives and dividers
LEG = {t: 'netherite' if t == 'netherite' else 'beam' for t in TIERS}


def dive(t, out, shown=False):
    """The belt runs under a low round-shouldered hood, the rails climb its sides, and drops away into the dark.
    shown: only the inventory picture, the way in turned round so that its mouth shows."""
    m = Belt(t, 'dive_out' if out else 'dive_in')
    m.turned = out or shown
    rail, side = f'{t}_rail', f'{t}_side'
    for x0, x1, f, i in ((0, 2, 'w', 'e'), (14, 16, 'e', 'w')):
        o, n = (x0, x1) if f == 'w' else (x1, x0)
        m.put('u', (x0, 5, 8), (x1, 5, 16), rail, (x0, 8, x1, 16)); m.wall(f, o, 8, 16, 3, 5); m.wall(i, n, 8, 16, 4, 5, 10); m.wall('s', 16, x0, x1, 3, 5)
        b = INSET if f == 'w' else 16 - INSET
        m.wall(f, b, 0, 16, 0, 3, 13)
    m.put('d', (INSET, 0, 0), (16 - INSET, 0, 16), f'{t}_under', (INSET, 0, 16 - INSET, 16)); m.mouth('s')
    flat = lambda z0, z1, y: m.face(m.b, 'u', (2, y, z0 if not m.turned else 16 - z1), (14, y, z1 if not m.turned else 16 - z0), f'{t}_surface_anim',
                                    (2, z0, 14, z1) if not m.turned else (2, 16 - z1, 14, 16 - z0) if out else (2, z1, 14, z0))
    flat(6, 16, LOW)
    for z, y in ((4, 2.6), (2, 1.2), (0, .2)): flat(z, z + 2, y)
    # the hood: three steps to the crown; each step a face outside, black inside
    steps = ((0, 3, 8), (1, 8, 9), (3, 9, 10))                     # how far in, from, to
    for k, (x, y0, y1) in enumerate(steps):
        for f, p, w in (('w', x, (x, steps[k + 1][0] if k < 2 else 8)), ('e', 16 - x, (16 - (steps[k + 1][0] if k < 2 else 8), 16 - x))):
            m.put(f, (p, y0, 0), (p, y1, 8), f'{t}_hood', (0, y0, 8, y1) if f == 'w' else (8, y0, 0, y1))
            if k < 2: m.put('u', (w[0], y1, 0), (w[1], y1, 8), f'{t}_hood', (w[0], 0, w[1], 8))
        m.put('n', (x, y0, 0), (16 - x, y1, 0), f'{t}_hood', (x, 16 - y1, 16 - x, 16 - y0))
    m.put('u', (3, 10, 0), (13, 10, 8), f'{t}_crown', (3, 8, 13, 0) if out else (3, 0, 13, 8))      # the arrow points the way the belt runs
    m.put('n', (INSET, 0, 0), (16 - INSET, 3, 0), f'{t}_hood', (INSET, 13, 16 - INSET, 16))
    # the arch in the tier's rail: two posts and a round head
    arch = lambda x, y: 0 <= x < 16 and 3 <= y < 10 and not (2 <= x < 14 and y < 7) and not (3 <= x < 13 and y < 8) and not (x in (0, 15) and y > 7) and not (x in (1, 2, 13, 14) and y > 8)
    for y in range(3, 10):
        xs = [x for x in range(16) if arch(x, y)]
        a = 0
        while a < len(xs):
            e = a
            while e + 1 < len(xs) and xs[e + 1] == xs[e] + 1: e += 1
            m.put('s', (xs[a], y, 8), (xs[e] + 1, y + 1, 8), f'{t}_arch', (xs[a], 15 - y, xs[e] + 1, 16 - y)); a = e + 1
    for f, x in (('e', 2), ('w', 14)): m.put(f, (x, 0, 0), (x, 7, 8), 'dark', (0, 0, 8, 7))
    m.put('d', (2, 7.5, 0), (14, 7.5, 8), 'dark', (2, 0, 14, 8)); m.put('s', (2, 0, .25), (14, 8, .25), 'dark', (2, 0, 14, 8))
    if shown: m.save_item(particle=f'{t}_under', id=f'{t}_dive')
    else: m.save(particle=f'{t}_under', item=False)


def hood_tiles():
    for t in TIERS:
        ramp, base = {'stone': ('rail_stone', 2.1), 'iron': ('rail_iron', 2.0), 'diamond': ('deep', 2.7), 'netherite': ('scrap', 2.7)}[t]
        g = clusters(rng('hood ' + t), 16, 16, .55, {'stone': 3, 'iron': 7, 'diamond': 4, 'netherite': 6}[t], .4)
        tile(f'{t}_hood', lambda x, y: (ramp, base + g[y][x]))

        def crown(x, y):                                         # a small arrow, cut in: dark, with a lit lower lip
            w = {1: 1, 2: 2, 3: 3, 4: 1, 5: 1, 6: 1}
            cut = lambda y: 8 - w.get(y, 0) <= x < 8 + w.get(y, 0)
            if t == 'netherite' and cut(y): return 'ember', 3.6 if y < 4 else 2.8      # here it glows
            return (ramp, base + (-1.7 if cut(y) else 1.1 if cut(y - 1) else .5 + g[y][x] * .6))
        tile(f'{t}_crown', crown)

        def arch(x, y):                                          # lit along its outer edge, shaded towards the opening
            h = 15 - y
            outer = x in (0, 15) or h >= 9 or (h == 8 and x in (1, 2, 13, 14)) or (h == 7 and x in (0, 15))
            return rail_tone(t, 'o' if outer else 'i', x + y)
        tile(f'{t}_arch', arch)


def divider(t):
    """Four ways meet between round corner stones; a low copper pointer shows where the next item goes."""
    m = Belt(t, 'divider')
    corner = lambda x, z: 0 <= x < 16 and 0 <= z < 16 and math.hypot(min(x, 15 - x) + .5, min(z, 15 - z) + .5) < 3
    for cx, cz in ((0, 0), (8, 0), (0, 8), (8, 8)):
        part = lambda x, z: corner(x, z) and cx <= x < cx + 8 and cz <= z < cz + 8
        m.rails(part, f'{t}_hub')
    for f in 'nswe':                                             # the body shows only under the corner stones
        m.mouth(f, 3, 13)
    m.put('d', (0, 0, 0), (16, 0, 16), f'{t}_under', (0, 0, 16, 16))
    m.moving(2, 0, 14, 16); m.moving(0, 2, 2, 14, 'w'); m.moving(14, 2, 16, 14, 'e')
    f = m.bone('flap', 'root', (8, 6, 8))
    m.box(f, (7, 4, 7), (9, 6, 9), 'deep', 'ud', edge='lr')
    for a, c, k, e in (((7, 6, 7), (9, 7, 13), 'n', 'dlr'), ((5, 6, 5), (11, 7, 7), '', 'dlr'), ((6, 6, 4), (10, 7, 5), 's', 'lr'), ((7, 6, 3), (9, 7, 4), 's', 'ulr')):
        m.box(f, a, c, {'all': 'pointer', 'd': 'deep'}, k, flat=e)
    m.anim('work', 1.5, [(f, 'rot', [(0, 0, 0, 0), (.38, 0, 0, 0), (.5, 0, 90, 0), (.88, 0, 90, 0), (1.0, 0, -90, 0), (1.38, 0, -90, 0), (1.5, 0, 0, 0)], 'smooth')])
    m.save(particle=f'{t}_under')
    facing_state(m.id)


def hub_tiles():
    for t in TIERS:
        def hub(x, y):
            a, b = min(x, 15 - x), min(y, 15 - y)
            d = math.hypot(a + .5, b + .5)
            return rail_tone(t, 'o' if min(a, b) == 0 else 'i', x + y) if d < 2.6 else rail_tone(t, '0', x + y)
        tile(f'{t}_hub', hub)


def dives_and_dividers():
    hood_tiles(); hub_tiles()
    for t in TIERS:
        dive(t, False); dive(t, True); dive(t, False, True); divider(t)
        write_json(f'blockstates/{t}_dive.json', {'variants': {
            f'exit={e},facing={f}': variant(f'{t}_dive_' + ('out' if e == 'true' else 'in'), y) for e in ('false', 'true') for f, y in TURN.items()}})


# what makes this belt this belt: the cloth, the end of the cloth, and the body below the rails (other looks: belt_options/)
INSET = 0


def cloth(t, x, y):
    """Slate hide in two lanes either side of a slim seam in the tier's colour. Soft swells cross each lane every 8 px: a lit
    front edge that fades away behind, so they move and say which way without any sign."""
    if t == 'netherite': return hot_cloth(x, y)
    if x in (7, 8): return f'rail_{t}', {'stone': (4.0, 1.7), 'iron': (3.6, 1.8), 'diamond': (3.9, 2.2)}[t][x - 7]
    if x in (6, 9): return 'hide', .6
    tn = (11, 8.6, 6.8, 5.8, 5.0, 4.3, 3.5, 2.0)[y % 8] + wrap(f'hide {y}', amp=.7, share=.1, run=3)[x]
    return 'hide', tn - (2.4 if x in (2, 13) else 0)


def hot_cloth(x, y):
    """Netherite: near-black mail with one glowing chevron to a block, white-hot at its edge, cooling behind it, and a gold seam. One
    to a block and not one to half a block: at 8 px a tick a pattern that repeats every 8 px would seem to stand still."""
    back = (y - int(abs(x - 7.5) * .8)) % 16                  # px behind the chevron's edge; its point runs ahead in the middle
    if x in (6, 9): return 'scrap', .3
    if back < 6: return 'ember', (4.6, 3.6, 2.8, 2.0, 1.3, .7)[back] + (.3 if x in (7, 8) else 0)
    if x in (7, 8): return 'gild', (3.0, 1.4)[x - 7]
    return 'scrap', (2.3 if (x + y // 2) % 2 else 1.5) - (.9 if x in (2, 13) else 0)


def end_tone(t, x, row):
    if t == 'netherite': return ('ember', 2.2) if row == 1 and x % 5 else ('scrap', (2.6, 1.8, 1, 0)[max(0, min(3, row))])
    return 'hide', (7, 5.4, 2.6, 0)[max(0, min(3, row))]


def body_tone(t, x, row):
    """A plank skirt, one long board."""
    g = wrap(f'board {row}', amp=.8, share=.5, run=7)[x]
    if t == 'netherite': return 'scrap', (.7, 2.4, 1.5)[row] + g * .5
    return 'board', (1.2, 3.1, 2.1)[row] + g * .7


# --------------------------------------------------------------------------------------------------------- loader arms
def ik(l1, l2, h, v):
    """Elevations (degrees) of two links that put the wrist h ahead of and v above the shoulder, elbow up."""
    d = min(math.hypot(h, v), l1 + l2 - 1e-6)
    a = math.atan2(v, h)
    e1 = a + math.acos(max(-1, min(1, (l1 * l1 + d * d - l2 * l2) / (2 * l1 * d))))
    return math.degrees(e1), math.degrees(math.atan2(v - l1 * math.sin(e1), h - l1 * math.cos(e1)))


def smooth(k): k = max(0, min(1, k)); return k * k * (3 - 2 * k)


class Arm(Mk):
    """Shoulder at (8, sy, 8); links l1 and l2 stand along +y when unrotated and lean north; the hand hangs `drop` below the
    wrist. Bones: root (baked), turn, lower, upper, hand, hold (no quads: where the carried item hangs)."""

    def __init__(self, id, sy, l1, l2, drop, reach=16, grab=7.0, lift=9.0, tuck=5.0, turn_y=5):
        super().__init__(id)
        self.geo = sy, l1, l2, drop, reach, grab, lift, tuck
        self.base = self.bone('root', baked=True)
        self.rest = 0, -22.5, -90, 112.5   # multiples of 22.5: the item model can show this pose exactly
        yaw, a, b, c = self.rest
        self.turn = self.bone('turn', 'root', (8, turn_y, 8), (0, yaw, 0))
        self.lower = self.bone('lower', 'turn', (8, sy, 8), (a, 0, 0))
        self.upper = self.bone('upper', 'lower', (8, sy + l1, 8), (b, 0, 0))
        self.hand = self.bone('hand', 'upper', (8, sy + l1 + l2, 8), (c, 0, 0))
        self.hold = self.bone('hold', 'hand', (8, sy + l1 + l2 - drop, 8), (0, 90, 0))
        self.gape = 24

    def pose(self, t):
        """(yaw, lower, upper, hand) in degrees at swing time t."""
        sy, l1, l2, drop, reach, grab, lift, tuck = self.geo
        k = t if t <= .5 else 1 - t
        s = smooth((k - .05) / .4)
        arc = math.sin(math.pi * s)
        h, y = reach - tuck * arc, grab + drop + lift * arc ** .7
        e1, e2 = ik(l1, l2, h, y - sy)
        p1, p2 = 90 - e1, 90 - e2
        return 180 * (1 - s), -p1, -(p2 - p1), p2

    def finish(self, **kw):
        ts = sorted({round(k / 20, 3) for k in range(21)} | {.05, .45, .55, .95})
        keys = [(t, self.pose(t)) for t in ts]
        q = lambda i, ax: [(t, *[round(p[i] - self.rest[i], 2) if k == ax else 0 for k in range(3)]) for t, p in keys]
        grip = lambda s, g=self.gape: [(0, s * -g, 0, 0), (.04, 0, 0, 0), (.48, 0, 0, 0), (.54, s * -g, 0, 0), (1, s * -g, 0, 0)]
        self.anim('swing', 1.0, [(f, 'rot', grip(s), 'smooth') for f, s in getattr(self, 'fingers', ())] + [(self.turn, 'rot', q(0, 1), 'linear'), (self.lower, 'rot', q(1, 0), 'linear'),
                                 (self.upper, 'rot', q(2, 0), 'linear'), (self.hand, 'rot', q(3, 0), 'linear')])
        self.save(**kw)
        facing_state(self.id)


def boom(id, sy, l1, l2, drop, thick=4, **kw):
    """The moving half of a crane arm but for its hand, the same for all: an iron mast, twin lower bars, a jib, copper pins at
    shoulder, elbow and wrist."""
    m = Arm(id, sy, l1, l2, drop, **kw)
    e, w, t = sy + l1, sy + l1 + l2, thick / 2
    ty = kw['turn_y']
    m.round(m.turn, (8, ty + 1, 8), 'y', 4, 2, 'sheet', skip='f'); m.box(m.turn, (8 - t, ty + 2, 6), (8 + t, sy + 2, 10), 'iron', 'd')
    for s in (-1, 1):
        a, b = 8 + s * t, 8 + s * (t + 2)
        m.box(m.lower, (a, sy - 2, 8 - t), (b, e + 2, 8 + t), 'iron')
        for y in (sy, e): m.box(m.lower, (b, y - 1.5, 6.5), (b + s, y + 1.5, 9.5), 'sheet')
    m.box(m.upper, (8 - t, e - 2, 8 - t), (8 + t, w + 1, 8 + t), 'iron')
    return m


def crane(id, sy, l1, l2, drop, thick=4, **kw):
    """A boom with the small hand: two bent fingers that close on the item at `hold`."""
    m = boom(id, sy, l1, l2, drop, thick, **kw)
    w, t = sy + l1 + l2, thick / 2
    h, y = m.hand, w - drop
    for s in (-1, 1): m.box(h, (8 + s * t, w - 2, 6.5), (8 + s * (t + 1), w + 1, 9.5), 'sheet')
    m.box(h, (7, y + 7, 7), (9, w - 1, 9), 'sheet', 'ud', edge='lr'); m.box(h, (6, y + 5, 2), (10, y + 7, 14), 'iron')
    m.fingers = []
    for i, s in enumerate((-1, 1)):     # one before and one behind, so that the item hangs in plain view from both sides
        k = lambda p: 8 + s * p
        f = m.bone(f'finger{i}', 'hand', (8, y + 5, k(5))); m.fingers.append((f, s))
        m.box(f, (7, y - 2, k(5)), (9, y + 6, k(7)), 'iron'); m.box(f, (7, y - 2, k(3)), (9, y, k(5)), 'sheet')
    return m


def foot(m, tex='stone'):
    """A plinth and a square block; on both flanks the belts' pale arrow, pointing to where the items go."""
    b = m.base
    m.box(b, (0, 0, 0), (16, 2, 16), 'deep'); m.box(b, (2, 2, 2), (14, 12, 14), tex, 'd')
    for x0, x1, f, p, hide in ((1, 2, 'w', 'left', 'e'), (14, 15, 'e', 'right', 'w')): m.box(b, (x0, 3, 4), (x1, 11, 12), {f: 'sign_' + p, 'all': 'sheet'}, hide)


def swing_arm():
    """The crane arm on a stone block."""
    m = crane('swing_arm', 20, 11, 12, 9, lift=8, tuck=4, turn_y=12)
    foot(m)
    m.finish(particle='stone')


def burner_arm():
    """The same arm on a little furnace."""
    m = crane('burner_arm', 18, 11, 12, 9, lift=8, tuck=4, turn_y=10)
    b = m.base
    m.box(b, (0, 0, 0), (16, 2, 16), 'stone'); m.box(b, (1, 8, 1), (15, 10, 15), 'stone')
    for x in (1, 12): m.box(b, (x, 2, 1), (x + 3, 8, 15), 'cobble', 'ud', edge='lr')
    m.box(b, (4, 2, 7), (12, 8, 15), {'s': 'cobble', 'n': 'dark'}, 'udwe', edge='')
    f = m.bone('fire', 'root')
    m.box(f, (4, 2, 2), (12, 3, 7), {'u': 'coals', 'n': 'coals'}, 'swed', 'un')
    for x, h in ((4, 4), (7, 5), (10, 3)): m.box(f, (x, 3, 4), (x + 2, 3 + h, 6), 'flame', 'd', 'a')
    m.finish(particle='cobble')


def long_arm():
    """The long arm: bars twice the length on a pier of brick. Reaches two blocks."""
    m = crane('long_arm', 20, 19, 21, 9, reach=32, lift=10, tuck=10, turn_y=12)
    foot(m, 'tuff_bricks')
    m.finish(particle='tuff_bricks')


def quick_arm():
    """The quick arm: two big copper springs beside the lower bars throw it over."""
    m = crane('quick_arm', 20, 11, 12, 9, lift=6, tuck=4, turn_y=12)
    foot(m, 'deep')
    for s in (-1, 1):
        a, b = 8 + s * 5, 8 + s * 9
        m.box(m.lower, (a, 22, 6), (b, 29, 10), {'all': 'winding_y', 'u': 'iron', 'd': 'iron'}); m.box(m.lower, (8 + s * 4.5, 29, 5.5), (b + s, 31, 10.5), 'iron'); m.box(m.lower, (8 + s * 4.5, 20, 5.5), (b + s, 22, 10.5), 'iron')
    m.finish(particle='deep')


def bulk_arm():
    """The bulk arm: a thick boom with a counterweight and a wide iron scoop with diamond lips. The scoop opens underneath like two
    cupped hands; what it carries lies in it in a heap, at `hold`, `hold_2` and `hold_3`."""
    m = boom('bulk_arm', 21, 12, 13, 15, thick=6, grab=8.5, lift=5, tuck=3, turn_y=13)
    sy, l1, l2, drop = m.geo[:4]
    e, w = sy + l1, sy + l1 + l2
    y = w - drop
    foot(m, 'deep'); m.box(m.base, (1.5, 11, 1.5), (14.5, 13, 14.5), 'diamond')
    m.box(m.upper, (4, e - 8, 4.5), (12, e - 2, 11.5), 'deep')
    m.box(m.upper, (4.5, w - 7, 4.5), (11.5, w - 4, 11.5), 'diamond')
    h = m.hand
    m.box(h, (4, w - 2, 6), (12, w + 2, 10), 'sheet'); m.box(h, (1, y + 11, 6.5), (15, y + 13, 9.5), 'sheet')
    m.fingers, m.gape = [], 13
    for i, s in enumerate((-1, 1)):
        k = lambda p: 8 + s * p
        f = m.bone(f'finger{i}', 'hand', (8, y + 12, 8)); m.fingers.append((f, s)); inner = 's' if s < 0 else 'n'
        m.box(f, (2, y - 3, k(0)), (14, y - 2, k(6)), 'iron', inner); m.box(f, (2, y - 2, k(5)), (14, y + .5, k(6)), 'iron', 'ud')
        for x in (2, 13): m.box(f, (x, y - 2, k(0)), (x + 1, y + .5, k(5)), 'iron', 'ud' + inner)
        m.box(f, (1.5, y, k(4.75)), (14.5, y + 2, k(6.5)), 'diamond'); m.box(f, (1.75, y - 3.5, k(.05)), (14.25, y - 2.5, k(1.5)), 'diamond')
        for x0, x1 in ((1.5, 3.25), (12.75, 14.5)): m.box(f, (x0, y, k(0)), (x1, y + 2, k(4.75)), 'diamond', inner + {-1: 'n', 1: 's'}[s])
        for x in (1.25, 13.75): m.box(f, (x, y + 1.5, k(.5)), (x + 1, y + 11.5, k(2.5)), 'iron')
    for n, x, z, turn in (('hold_2', 5.8, 5, 60), ('hold_3', 10.2, 11, 120)): m.bone(n, 'hand', (x, y + 3, z), (0, turn, 0))
    m.hold.pivot = (8, y + 4.5, 8)
    m.finish(particle='deep')


# ------------------------------------------------------------------------------------------------------- posts and pipes
WIRES = {'line_post': ((5.5, 44),), 'pylon': ((12.5, 53.5),)}  # pairs of hang points: px to either side of the middle, height


def lever(m, x, y, z, h):
    """The switch on a pole's right flank. Up is on; the pose `off` throws it out and down. Code darkens the bone `glass` with it."""
    m.box(m.bone('bracket', 'root'), (x, y - 1.5, z - 1.5), (x + 1, y + 1.5, z + 1.5), 'sheet', 'w')
    q = m.bone('lever', 'root', (x + 1.5, y, z))
    m.box(q, (x + 1, y - 1, z - 1), (x + 2, y + h, z + 1), 'iron'); m.box(q, (x + .5, y + h - 1, z - 1.5), (x + 3.5, y + h + 2, z + 1.5), 'switch_red')
    m.anim('off', 1.0, [(q, 'rot', [(0, 0, 0, -125), (1, 0, 0, -125)], 'linear')], loop=False)


@mat(.9)
def switch_red(w, h, ox, oy, r):
    c = Tones(w, h, 'spark', 2)
    for y in range(h):
        for x in range(w): c.put(x, y, 2 + r.choice((0, 0, .5)))
    return c


def line_post():
    """A wooden utility pole: cross-arm, two glass knobs, a lightning sign. Wires hang at y 44, x 2.5 and 13.5."""
    m = Mk('line_post', (1, 3, 1))
    b, u = m.bone('root', baked=True), m.bone('upper', 'root')
    m.box(b, (4, 0, 4), (12, 3, 12), 'cobble'); m.box(b, (6, 3, 6), (10, 32, 10), 'beam', 'ud', edge='lr'); m.box(u, (6, 32, 6), (10, 48, 10), 'beam', 'd', edge='ulr')
    m.box(b, (4, 17, 5), (12, 25, 6), {'n': 'sign_bolt', 'all': 'iron'})
    m.box(u, (0, 36, 6.5), (16, 40, 9.5), 'beam')
    g = m.bone('glass', 'root')
    for x in (2.5, 13.5): m.box(u, (x - 1, 40, 7), (x + 1, 41, 9), 'iron', 'ud'); m.box(g, (x - 2, 41, 6), (x + 2, 43, 10), 'knob'); m.box(g, (x - 1, 43, 7), (x + 1, 45, 9), 'knob', 'd')
    lever(m, 10, 12, 8, 6)
    m.save(particle='beam'); facing_state('line_post')


def pylon():
    """A tall iron mast on four feet with a long cross-arm; the wires hang from strings of glass under its ends (y 53.5)."""
    m = Mk('pylon', (1, 4, 1))
    b, u = m.bone('root', baked=True), m.bone('upper', 'root')
    for x in (0, 12):
        for z in (0, 12): m.box(b, (x, 0, z), (x + 4, 3, z + 4), 'stone'); m.box(b, (x + 1, 3, z + 1), (x + 3, 20, z + 3), 'iron', 'ud', edge='lr')
    for y in (8, 18): m.box(b, (.5, y, .5), (15.5, y + 2, 15.5), 'iron')
    for x in (3, 11):
        for z in (3, 11): m.box(b, (x, 20, z), (x + 2, 32, z + 2), 'iron', 'ud', edge='lr'); m.box(u, (x, 32, z), (x + 2, 40, z + 2), 'iron', 'ud', edge='lr')
    m.box(b, (2.5, 28, 2.5), (13.5, 30, 13.5), 'iron'); m.box(u, (2.5, 40, 2.5), (13.5, 42, 13.5), 'iron'); m.box(u, (6, 42, 6), (10, 64, 10), 'iron', 'd')
    m.box(b, (4, 10, .5), (12, 18, 1.5), {'n': 'sign_bolt', 'all': 'iron'}, 'ud')
    m.box(u, (-8, 58, 5.5), (24, 62, 10.5), 'iron')
    g = m.bone('glass', 'root')
    for x in (-4.5, 20.5): m.box(u, (x - .5, 56, 7.5), (x + .5, 58, 8.5), 'deep', 'ud'); m.box(g, (x - 2, 54.5, 6), (x + 2, 56.5, 10), 'knob'); m.box(g, (x - 1.5, 52.5, 6.5), (x + 1.5, 54.5, 9.5), 'knob', 'u')
    lever(m, 15.5, 9, 8, 7)
    m.save(particle='iron'); facing_state('pylon')


@mat(0)
def flow(w, h, ox, oy, r):
    """Four pixels of water behind glass, in the middle of a 16 px tile, with streaks along the pipe."""
    c, q = MATS['sheet'](w, h, 0, 0, r), rng('flow')
    for j in range(4):
        x0 = q.randrange(16)
        for x in range(16): c.put(x, 6 + j, (1.4, 2.4, 2.8, 3.6)[j] + (1.5 if (x - x0) % 16 < 5 and 0 < j < 3 else 0), 'water')
    return c


def flow_textures():
    """The strip of water behind the glass again for every other fluid, in its own colour (core/Fluid.java), and empty; with models that only
    change that texture. Returns the names by number."""
    source = open(os.path.join(HERE, '../../common/src/main/java/io/github/pirut/clamorworks/core/Fluid.java'), encoding='utf-8').read()
    fluids = [('empty', '3a3d46')] + [(n.lower(), c.lower()) for n, c in re.findall(r'\b([A-Z_]+)\(0xFF([0-9A-F]{6})\)', source)]
    water = Image.open(os.path.join(ASSETS, 'textures/block/flow.png')).convert('RGBA')
    shades = sorted({water.getpixel((x, y)) for y in range(6, 10) for x in range(16)}, key=sum)
    for name, colour in fluids:
        if name == 'water': continue
        base, img = rgb(colour)[:3], water.copy()
        step = (-.34, -.14, .04, .3) if name != 'empty' else (-.42, -.34, -.26, -.12)
        for y in range(6, 10):
            for x in range(16):
                k = step[round(shades.index(water.getpixel((x, y))) * 3 / max(1, len(shades) - 1))]
                img.putpixel((x, y), tuple(round(v + ((255 if k > 0 else 0) - v) * abs(k)) for v in base) + (255,) if name != 'lava' else
                             tone('ember', 2 + step.index(k)))          # lava glows: in its plain colour it was lost in the copper
        save_tex(f'flow_{name}', img)
        for id in ('pipe_straight', 'pipe_arm_north'):
            used = json.load(open(os.path.join(ASSETS, f'models/block/{id}.json')))['textures']
            write_json(f'models/block/{id}_{name}.json', {'parent': f'clamorworks:block/{id}', 'textures': {k: f'clamorworks:block/flow_{name}' for k, v in used.items() if v.endswith('/flow')}})
    return [n for n, _ in fluids]


def pipes():
    """A round copper tube with one long strip of glass down each flank that shows the flow. A straight run has no seams at all; iron
    rings sit only where a pipe bends, branches or ends. Models: pipe_straight (north to south), and for everything else
    pipe_core, a knuckle, with one pipe_arm_north for every open side."""
    def tube(m, b, z0, z1):
        ends = {'n': 'dark', 's': 'dark'}
        m.box(b, (4, 6, z0), (12, 10, z1), {'w': 'flow', 'e': 'flow', 'u': 'sheet', 'd': 'sheet', **ends}, edge='', flat='lr')
        for y0, y1, x0, x1, hide in ((10, 11, 5, 11, 'd'), (11, 12, 6, 10, 'd'), (5, 6, 5, 11, 'u'), (4, 5, 6, 10, 'u')):
            m.box(b, (x0, y0, z0), (x1, y1, z1), {'all': 'sheet', **ends}, hide, edge='ud', flat='lr')

    def knuckle(m, b):
        m.box(b, (4, 5, 5), (12, 11, 11), 'sheet')
        for a, c, k in (((5, 11, 5), (11, 12, 11), 'd'), ((5, 4, 5), (11, 5, 11), 'u'), ((5, 5, 4), (11, 11, 5), 's'), ((5, 5, 11), (11, 11, 12), 'n')): m.box(b, a, c, 'sheet', k)

    def ring(m, b, z): m.round(b, (8, 8, z + .5), 'z', 5, 1, 'iron', 1)

    for id, parts in (('pipe_core', ()), ('pipe_arm_north', ((0, 3),)), ('pipe_straight', ((0, 16),))):
        m = Mk(id); b = m.bone('root', baked=True)
        if not parts: knuckle(m, b)
        for z0, z1 in parts: tube(m, b, z0, z1)
        if id == 'pipe_arm_north': ring(m, b, 3)
        m.save(particle='sheet', item=False)
    i = Mk('pipe'); b = i.bone('root', baked=True); tube(i, b, 1, 15); ring(i, b, 0); ring(i, b, 15); i.save_item(particle=tex('sheet'))
    # a straight run is exactly two opposite sides; the knuckle stands for the rest: nothing, an open end, or two axes at once
    sides, pairs = ('north', 'east', 'south', 'west', 'up', 'down'), (('north', 'south'), ('east', 'west'), ('up', 'down'))
    facing = {p: q for a, b in pairs for p, q in ((a, b), (b, a))}
    on = lambda *k: {x: 'true' for x in k}
    parts = [{'when': {x: str(x in p).lower() for x in sides}, 'apply': variant('pipe_straight', y, x_)} for p, y, x_ in zip(pairs, (0, 90, 0), (0, 0, 90))]
    parts.append({'when': {'OR': [{x: 'false' for x in sides}] + [{d: 'true', facing[d]: 'false'} for d in sides] + [on('north', 'east'), on('north', 'up'), on('east', 'up')]}, 'apply': variant('pipe_core')})
    for d, y, x_ in (('north', 0, 0), ('east', 90, 0), ('south', 180, 0), ('west', 270, 0), ('up', 0, 270), ('down', 0, 90)):
        parts.append({'when': {'OR': [{d: 'true', facing[d]: 'false'}] + [on(d, o) for o in sides if o not in (d, facing[d])]}, 'apply': variant('pipe_arm_north', y, x_)})
    # one set of models for every fluid: number 0 is an empty pipe, the others are core.Fluid's in order, one up
    every = []
    for n, name in enumerate(flow_textures()):
        for p in parts:
            if p['apply']['model'].endswith('pipe_core'): every += [p] if n == 0 else []; continue
            when = {'OR': [{**w, 'fluid': str(n)} for w in p['when']['OR']]} if 'OR' in p['when'] else {**p['when'], 'fluid': str(n)}
            every.append({'when': when, 'apply': {**p['apply'], 'model': p['apply']['model'] + (f'_{name}' if name != 'water' else '')}})
    write_json('blockstates/pipe.json', {'multipart': every})


def tank():
    """A great glass barrel in iron hoops, the liquid in view all round. Bone `fluid` is a one pixel layer on its floor
    (pivot y 5): scale y by 0..38 and tint it."""
    m = Mk('tank', (3, 3, 3))
    b, u, f = m.bone('root', baked=True), m.bone('upper', 'root'), m.bone('fluid', 'root', (8, 5, 8))
    m.round(b, (8, 2, 8), 'y', 24, 4, {'all': 'planks'}, 4); m.round(b, (8, 4.5, 8), 'y', 21, 1, {'all': 'deep'}, 3, skip='f')
    m.round(u, (8, 24, 8), 'y', 21, 38, {'all': 'glass_round'}, 3, skip='fb')
    for y, bone in ((6, b), (24, b), (41.5, u)): m.round(bone, (8, y, 8), 'y', 21, 3, 'iron', 3, hole=18, grow=1.5)
    for p in (-9, 9):                                                          # eight staves, where the four flat sides end
        for q in (-21, 21):
            for x, z in ((8 + p, 8 + q), (8 + q, 8 + p)): m.box(u, (x - 1, 5, z - 1), (x + 1, 43, z + 1), 'plate', 'ud', edge='lr')
    m.round(u, (8, 45, 8), 'y', 24, 4, 'planks', 4); m.box(u, (2, 47, 2), (14, 48, 14), {'u': 'sign_drop', 'all': 'iron'}, 'd')
    m.round(f, (8, 5.5, 8), 'y', 21, 1, 'fluid', 3, skip='f', grow=-.6)
    f.elements.clear()  # the item shows an empty tank
    m.save(particle='planks'); facing_state('tank')


# ------------------------------------------------------------------------------------------------------------ plain blocks
def blocks():
    write_json('models/block/filler.json', {'textures': {'particle': f'clamorworks:block/{tex("deep")}'}})
    write_json('blockstates/filler.json', {'variants': {'': variant('filler')}})
    write_json('blockstates/echo_gate_part.json', {'variants': {'': variant('filler')}})


def build():
    surfaces(); frame_tiles()
    belts()
    dives_and_dividers()
    burner_arm(); swing_arm(); long_arm(); quick_arm(); bulk_arm()
    line_post(); pylon(); pipes(); tank()
    blocks()
