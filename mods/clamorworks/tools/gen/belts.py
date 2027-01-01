"""Belts, dives, dividers, loader arms, posts, pipes, the tank and the two wall blocks."""
import math
from artkit import *
from cwlib import write_json, save_tex, rng

TIERS = ('canvas', 'link', 'glide')
SPEED = {'canvas': 1, 'link': 2, 'glide': 4}  # px per tick


# ------------------------------------------------------------------------------------------------------- belt materials
def _rail(px, ramp, lo, hubs, joint='brass'):
    """Outer side of a rail: lit top, joint plates at both ends, axle bosses over the rollers."""
    w, h = px.w, px.h
    r = rng(f'rail{ramp}{w}x{h}')
    g = grain(r, w, h, .4, 6)
    px.each(lambda x, y: col(ramp, lo + g[y][x] + (1.3 if y == 0 else -1.2 if y == h - 1 else 0)))
    for x in (0, w - 1):
        for y in range(h): px.set(x, y, col(joint, 3.4 if y == 0 else 2.2 if x == 0 else 1.2))
    for x in hubs: rivet(px, x, h // 2 - 1, 'brass', 2.8)
    return px


@mat
def canvas_rail(w, h, r): return _rail(Px(w, h), 'walnut', 2.5, (3, 7, 11) if w == 16 else ())


@mat
def link_rail(w, h, r): return _rail(Px(w, h), 'copper', 2.3, (3, 7, 11) if w == 16 else (), 'teal')


@mat
def glide_rail(w, h, r):
    px = _rail(Px(w, h), 'plum', 2.2, ())
    if w == 16:
        for x in range(2, 14): px.set(x, h // 2, col('lilac', 3.2 if x % 4 else 4.4))
    return px


@mat
def rail_cap(w, h, r):
    px = Px(w, h)
    g = grain(r, w, h, .3, 5, 'y' if h > w else 'x')
    return px.each(lambda x, y: col('brass', (3.9 if (x if h > w else y) == 0 else 2.2) + g[y][x]))


@mat
def hatch(w, h, r):
    """Walnut hatch lid with an inlaid brass chevron that points the way the belt runs (up in the picture)."""
    px = MATS['crate'](w, h, r)
    c = w // 2
    for k in range(min(c - 2, h - 3)):
        for s in (c - 1 - k, c + k):
            px.set(s, 2 + k, col('brass', 4.3)); px.set(s, 3 + k, col('brass', 1.4))
    return px


@mat
def curtain(w, h, r):
    """Leather strips."""
    return Px(w, h).each(lambda x, y: col('leather', .3 if x % 3 == 2 else [3.3, 2.2][x % 3] + r.uniform(-.3, .3) + (.5 if y == h - 1 else 0)))


def pattern(tier):
    """The 16x16 belt surface. Rows are along the belt, row 0 is the leading edge."""
    r = rng('surface' + tier)
    px = Px(16, 16)
    if tier == 'canvas':
        px.each(lambda x, y: col('canvas', [3.05, 2.35][(x + y) % 2] + r.uniform(-.28, .28)))
        for x in range(16):  # lapped seam with a row of stitches
            px.set(x, 0, col('canvas', 4)); px.set(x, 1, col('canvas', 1.1)); px.set(x, 15, col('leather', 2.7 if x % 3 else 4.6))
        for k in range(6):   # worn printer's arrow
            for x in (7 - k, 8 + k): px.set(x, 5 + k, col('canvas', 1.3)); px.set(x, 6 + k, col('canvas', 1.8))
        for y in range(16):  # bound edges
            for x in (2, 13): px.set(x, y, col('leather', 3.2 if y % 4 else 1.8))
    elif tier == 'link':
        px.each(lambda x, y: col('teal', 0))
        for row in range(2):
            for c in range(-1, 4):
                x0, y0 = c * 5 + (0 if row else 3), row * 8
                for y in range(7):
                    for x in range(4):
                        if (x in (0, 3) and y in (0, 6)): continue
                        t = 2.6 + r.uniform(-.25, .25) + (1.5 if y == 0 else .7 if x == 0 else -1.1 if y == 6 or x == 3 else 0)
                        px.set((x0 + x) % 16 if 0 <= x0 + x < 16 else -1, y0 + y, col('teal', t))
                px.set(x0 + 1, y0 + 3, col('copper', 4)); px.set(x0 + 2, y0 + 3, col('copper', 2.4)); px.set(x0 + 1, y0 + 4, col('copper', 1.4))
    else:
        px.each(lambda x, y: col('plum', 2.2 + r.uniform(-.2, .2) + (1.2 if y == 2 else .5 if y == 3 else -.9 if y == 14 else 0)
                                 + (.5 if (x + y) % 9 == 0 else 0)))
        for x in range(16):
            px.set(x, 0, col('lilac', 3 + (.9 if 4 < x < 11 else 0))); px.set(x, 15, col('lilac', .6)); px.set(x, 1, col('plum', 0))
        for k in range(4):
            for x in (7 - k, 8 + k): px.set(x, 6 + k, col('lilac', 2.2)); px.set(x, 7 + k, col('plum', .6))
        for y in range(2, 15):
            for x in (2, 13): px.set(x, y, col('brass', 3 if y % 6 else 1.4))
    return px


def surfaces():
    for t in TIERS:
        im = pattern(t).image()
        big = Image.new('RGBA', (32, 32))
        for x in (0, 16):
            for y in (0, 16): big.paste(im, (x, y))
        save_tex(f'{t}_surface', big)
        n = 16 // SPEED[t]
        strip = Image.new('RGBA', (16, 16 * n))
        for k in range(n):  # frame k is the pattern moved k*speed px towards -v (the front)
            strip.paste(big.crop((0, k * SPEED[t], 16, k * SPEED[t] + 16)), (0, 16 * k))
        save_tex(f'{t}_surface_anim', strip, mcmeta={'animation': {'frametime': 1}})


# --------------------------------------------------------------------------------------------------------------- belts
LOW = 3.8
CLOTH = {'canvas': 'canvas', 'link': 'teal', 'glide': 'plum'}


class Belt(Mk):
    def __init__(self, tier, name, size=(1, 1, 1)):
        super().__init__(f'{tier}_{name}', size)
        self.tier, self.b, self.mirror = tier, self.bone('root', baked=True), False

    def put(self, a, b, tex, skip='', glow=''):
        """box() that can be mirrored east-west for right-hand curves."""
        if self.mirror:
            a, b = (16 - a[0], *a[1:]), (16 - b[0], *b[1:])
            sw = str.maketrans('we', 'ew')
            skip, glow = skip.translate(sw), glow.translate(sw)
            if isinstance(tex, dict): tex = {k.translate(sw) if len(k) == 1 else k: v for k, v in tex.items()}
        self.box(self.b, a, b, tex, skip, glow)

    def run(self, x0, x1, z0, z1, y=LOW, flow='n'):
        """A patch of moving surface. flow: n, or i (inwards: from the left side, towards +x before mirroring)."""
        n = f'{self.tier}_surface_anim'
        if flow == 'n':
            if self.mirror: x0, x1 = 16 - x1, 16 - x0
            self.face(self.b, 'u', (x0, y, z0), (x1, y, z1), n, (x0, z0, x1, z1))
        elif not self.mirror: self.face(self.b, 'u', (x0, y, z0), (x1, y, z1), n, (z0, 16 - x1, z1, 16 - x0), 90)
        else: self.face(self.b, 'u', (16 - x1, y, z0), (16 - x0, y, z1), n, (16 - z1, 16 - x1, 16 - z0, 16 - x0), 270)

    def rail(self, x0, x1, z0, z1, y=0.0, skip='', hubs=()):
        """A piece of guide rail in the style of the tier; y is the height of the belt above the block floor (0 = flat)."""
        t = self.tier
        if t == 'canvas':
            self.put((x0, y + 1.5, z0), (x1, y + 5.5, z1), {'side': 'canvas_rail', 'u': 'walnut', 'd': 'walnut'}, skip)
        elif t == 'link':
            self.put((x0, y + 1, z0), (x1, y + 3.5, z1), {'side': 'link_rail', 'u': 'copper', 'd': 'copper'}, skip)
            along = 'copper_h' if z1 - z0 >= x1 - x0 else 'copper_h'
            self.put((x0 + .2, y + 4.6, z0), (x1 - .2, y + 6, z1), along, skip)
        else:
            self.put((x0, y + 1, z0), (x1, y + 5, z1), {'side': 'glide_rail', 'd': 'plum'}, skip + 'u')
            self.put((x0 - .0, y + 5, z0), (x1 + .0, y + 5.8, z1), 'rail_cap', skip + 'd')

    def straight(self):
        t = self.tier
        for x0, x1, out in ((.5, 2, 'w'), (14, 15.5, 'e')):
            self.rail(x0, x1, 0, 16)
            o0, o1 = (0, .5) if out == 'w' else (15.5, 16)
            for z in (3, 11):  # axle bosses
                self.put((o0, 1.6, z), (o1, 3.6, z + 2), 'brass', 'e' if out == 'w' else 'w')
            if t == 'link':
                for z in (1, 7, 13): self.put((x0 + .25, 3.5, z), (x1 - .25, 4.6, z + 2), 'brass', 'ud')
        self.bed(0, 16)
        for z in (2, 12):
            self.put((1, 0, z), (15, 1, z + 2), 'walnut' if t != 'link' else 'teal', 'u')
        # tensioner: a screw block on the left rail
        self.put((0, 2, 7), (.5, 5, 9), 'brass', 'e')

    def bed(self, z0, z1):
        """Return strand and the belt ends, with the distant surface on top."""
        c = CLOTH[self.tier]
        self.put((2, 1.2, z0), (14, LOW, z1), {'n': c, 's': c, 'd': c}, 'uwe')
        self.run(2, 14, z0, z1)
        for z in (3.5, 11.5): self.put((2, .9, z), (14, 1.2, z + 1.5), 'steel_h', 'uwe')

    def curve(self):
        t, post = self.tier, (0, 2)
        self.rail(0, 2, 0, 2)
        for x0, x1, z0, z1 in ((14, 15.5, 0, 5), (12, 14.5, 5, 8), (10, 13, 8, 10), (10, 11.5, 10, 11.5), (8, 10, 10, 13), (5, 8, 12, 14.5), (0, 5, 14, 15.5)):
            self.rail(x0, x1, z0, z1)
        for x0, x1, z0, z1 in ((2, 14, 0, 3), (5, 13, 3, 6), (8, 12, 6, 9)): self.run(x0, x1, z0, z1)
        for x0, x1, z0, z1 in ((0, 2, 2, 14), (2, 5, 3, 14), (5, 8, 6, 13), (8, 11, 9, 11)): self.run(x0, x1, z0, z1, flow='i')
        c = CLOTH[t]
        # underside in three slabs, belt ends at the two mouths
        self.put((2, 1.2, 0), (14, LOW, 5), {'n': c, 'd': c}, 'uswe')
        self.put((0, 1.2, 5), (12, LOW, 8), {'d': c, 'w': c}, 'unse')
        self.put((0, 1.2, 8), (10, LOW, 10), {'d': c, 'w': c}, 'unse')
        self.put((0, 1.2, 10), (8, LOW, 14), {'d': c, 'w': c}, 'unse')
        self.put((0, 1.2, 2), (2, LOW, 5), {'d': c, 'w': c}, 'unse')
        # radial rollers show as bosses on the outer rail; a big king pin in the inner corner
        self.put((.25, 5.5 if t == 'canvas' else 5.9, .25), (1.75, 6.9, 1.75), 'brass', 'd')
        self.put((15.5, 1.6, 1.5), (16, 3.6, 3.5), 'brass', 'w'); self.put((1.5, 1.6, 15.5), (3.5, 3.6, 16), 'brass', 'n')
        self.put((9, 0, 1), (15, 1.2, 3), 'walnut' if t != 'link' else 'teal', 'u')
        self.put((1, 0, 9), (3, 1.2, 15), 'walnut' if t != 'link' else 'teal', 'u')
        self.put((9, 0, 9), (11, 1.2, 11), 'walnut' if t != 'link' else 'teal', 'u')

    def slope(self, up):
        t, c = self.tier, CLOTH[self.tier]
        n = f'{t}_surface_anim'
        for i in range(8):
            z0, z1 = (14 - 2 * i, 16 - 2 * i) if up else (2 * i, 2 * i + 2)
            y = 2 * i
            back, front = ('s', 'n') if up else ('n', 's')   # back: the low side of the step
            for x0, x1 in ((.5, 2), (14, 15.5)):
                if t == 'canvas': self.put((x0, y + .6, z0), (x1, y + 7.4, z1), {'side': 'walnut', 'u': 'walnut', 'd': 'walnut'})
                elif t == 'link':
                    self.put((x0, y + .6, z0), (x1, y + 4, z1), 'copper')
                    self.put((x0 + .2, y + 5.8, z0), (x1 - .2, y + 7.8, z1), 'copper_h')
                else:
                    self.put((x0, y + .6, z0), (x1, y + 6.4, z1), {'all': 'plum'}, 'u')
                    self.put((x0, y + 6.4, z0), (x1, y + 7.4, z1), 'rail_cap', 'd')
            self.put((2, y + 1, z0), (14, y + LOW, z1), {front: c, 'd': c}, 'uwe' + back)
            self.face(self.b, 'u', (2, y + LOW, z0), (14, y + LOW, z1), n, (2, z0, 14, z1))
            lo = y + LOW - (2 if i else 2.8)
            self.face(self.b, back, (2, lo, z0), (14, y + LOW, z1), n, (2, 0, 14, y + LOW - lo))
            if i % 3 == 1:
                for x0, x1, s in ((0, .5, 'e'), (15.5, 16, 'w')): self.put((x0, y + 1.6, z0), (x1, y + 3.6, z1), 'brass', s)
        leg = 'walnut' if t != 'link' else 'teal_v'
        for z, h in ((2, 12.6), (8, 6.6)) if up else ((12, 12.6), (6, 6.6)):
            for x in (.75, 13.75): self.put((x, 0, z), (x + 1.5, h, z + 1.5), leg, 'u')
            self.put((2.25, h - 3, z + .25), (13.75, h - 1.5, z + 1.25), leg, 'we')
        for x in (.6, 13.6):
            a, b = ((x, 0, 1.6), (x + 1.8, 1, 3.9)) if up else ((x, 0, 11.6), (x + 1.8, 1, 13.9))
            self.put(a, b, 'brass', 'd')


def belts():
    for t in TIERS:
        for shape in ('straight', 'left', 'right', 'up', 'down'):
            m = Belt(t, 'belt_' + shape)
            m.mirror = shape == 'right'
            if shape == 'straight': m.straight()
            elif shape in ('left', 'right'): m.curve()
            else: m.slope(shape == 'up')
            m.save(particle=CLOTH[t], item=False)
            if shape == 'straight':
                m.id = f'{t}_belt'
                m.save_item()
        write_json(f'blockstates/{t}_belt.json', {'variants': {
            f'facing={f},shape={s}': variant(f'{t}_belt_{s}', y) for f, y in TURN.items() for s in ('straight', 'left', 'right', 'up', 'down')}})


# --------------------------------------------------------------------------------------------------------- loader arms
def ik(l1, l2, h, v):
    """Elevations (degrees) of two links that put the wrist h ahead of and v above the shoulder, elbow up."""
    d = min(math.hypot(h, v), l1 + l2 - 1e-6)
    a = math.atan2(v, h)
    e1 = a + math.acos(max(-1, min(1, (l1 * l1 + d * d - l2 * l2) / (2 * l1 * d))))
    return math.degrees(e1), math.degrees(math.atan2(v - l1 * math.sin(e1), h - l1 * math.cos(e1)))


def smooth(k): k = max(0, min(1, k)); return k * k * (3 - 2 * k)


class Arm(Mk):
    """Shoulder at (8, sy, 8); links l1 and l2 stand along +y when unrotated and lean north; the hand hangs `drop` below the wrist."""

    def __init__(self, id, sy, l1, l2, drop, reach=16, grab=7.0, lift=9.0, tuck=5.0, turn_y=5):
        super().__init__(id)
        self.geo = sy, l1, l2, drop, reach, grab, lift, tuck
        self.base = self.bone('root', baked=True)
        self.rest = self.pose(.5 - .13)
        yaw, a, b, c = self.rest
        self.turn = self.bone('turn', 'root', (8, turn_y, 8), (0, yaw, 0))
        self.lower = self.bone('lower', 'turn', (8, sy, 8), (a, 0, 0))
        self.upper = self.bone('upper', 'lower', (8, sy + l1, 8), (b, 0, 0))
        self.hand = self.bone('hand', 'upper', (8, sy + l1 + l2, 8), (c, 0, 0))
        self.hold = self.bone('hold', 'hand', (8, sy + l1 + l2 - drop, 8))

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
        self.anim('swing', 1.0, [(self.turn, 'rot', q(0, 1), 'linear'), (self.lower, 'rot', q(1, 0), 'linear'),
                                 (self.upper, 'rot', q(2, 0), 'linear'), (self.hand, 'rot', q(3, 0), 'linear')])
        self.save(**kw)
        facing_state(self.id)


def swing_arm():
    """Draughtsman's lamp: twin rods, a brass weight behind the shoulder, a leather cup."""
    m = Arm('swing_arm', 12, 10, 11, 5)
    m.box(m.base, (2, 0, 2), (14, 2, 14), {'side': 'walnut_trim', 'all': 'walnut_planks'})
    m.round(m.base, (8, 8), 4, 2, 5, 'enamel', top='brass')
    t, lo, up, h = m.turn, m.lower, m.upper, m.hand
    m.round(t, (8, 8), 3, 5, 7, 'brass', skip='d')
    for x in (5, 10): m.box(t, (x, 7, 6.5), (x + 1, 13.5, 9.5), 'enamel_brass')
    for x in (6.2, 8.8): m.box(lo, (x, 7, 7.5), (x + 1, 22, 8.5), 'brass', 'u')
    m.box(lo, (5.5, 5.5, 6.5), (10.5, 8.5, 9.5), 'iron')
    m.box(lo, (4.5, 11, 7), (11.5, 13, 9), 'brass')
    for x in (6.2, 8.8): m.box(up, (x, 22.5, 7.6), (x + 1, 33, 8.4), 'brass')
    m.box(up, (5.7, 21, 7), (10.3, 23, 9), 'copper')
    m.box(h, (7, 29.5, 7), (9, 34, 9), 'brass')
    m.round(h, (8, 8), 2, 28.5, 30, 'leather', skip='')
    m.finish()


def build():
    surfaces()
    belts()
    swing_arm()
