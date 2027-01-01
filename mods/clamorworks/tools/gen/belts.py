"""Belts, dives, dividers, loader arms, posts, pipes, the tank and the two wall blocks."""
import math
from PIL import Image
from artkit import *
from cwlib import write_json, save_tex

TIERS = ('stone', 'iron', 'diamond')
SPEED = {'stone': 1, 'iron': 2, 'diamond': 4}                          # px per tick
RAIL = {'stone': 'cobble', 'iron': 'iron', 'diamond': 'deep'}          # what a tier's sides are made of
CAP = {'stone': 'stone', 'iron': 'iron', 'diamond': 'diamond'}         # and its tops
STUD = {'stone': 'iron', 'iron': 'deep', 'diamond': 'diamond'}
COUNT = {'stone': 1, 'iron': 2, 'diamond': 3}
LOW = 3.8


def studs(t, width, y=1, s=2, gap=2):
    """One, two or three studs in the middle of a face: the tier."""
    n = COUNT[t]
    x = (width - n * s - (n - 1) * gap) // 2
    return [(x + k * (s + gap), y, x + k * (s + gap) + s, y + s, STUD[t]) for k in range(n)]


def pattern(tier):
    """The 16x16 belt surface: dark weave with bold cross bars of the tier's material."""
    r = rng('surface' + tier)
    c = Tones(16, 16, 'belt', 2)
    for y in range(16):
        for x in range(16): c.put(x, y, 2.1 + (.6 if (x // 2 + y) % 2 else -.5) + r.uniform(-.3, .3))
    ramp, base = {'stone': ('stone', 2.9), 'iron': ('metal', 3), 'diamond': ('diamond', 2.7)}[tier]
    for y0, n in ((1, 4), (9, 2)) if tier == 'diamond' else ((1, 3), (9, 3)):
        for k in range(n):
            for x in range(16):
                t = base + (1 if k == 0 else -1.1 if k == n - 1 else 0) + r.choice((0, 0, 0, .6, -.6))
                c.put(x, y0 + k, t, ramp)
        for x in range(16): c.put(x, y0 + n, .3, 'belt')
        for x in (3, 12): c.put(x, y0 + n // 2 - (n == 2), base + 1.8, ramp)
    return c.px()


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
class Belt(Mk):
    def __init__(self, tier, name, size=(1, 1, 1)):
        super().__init__(f'{tier}_{name}', size)
        self.tier, self.b, self.mirror, self.flip = tier, self.bone('root', baked=True), False, False

    def put(self, a, b, tex, skip='', glow='', edge='udlr', marks=None):
        """box() that can be mirrored east-west (right-hand curves) or north-south (the far end of a dive)."""
        for on, i, swap in ((self.flip, 2, str.maketrans('ns', 'sn')), (self.mirror, 0, str.maketrans('we', 'ew'))):
            if not on: continue
            a, b = [16 - v if k == i else v for k, v in enumerate(a)], [16 - v if k == i else v for k, v in enumerate(b)]
            skip, glow = skip.translate(swap), glow.translate(swap)
            if isinstance(tex, dict): tex = {k.translate(swap) if len(k) == 1 else k: v for k, v in tex.items()}
            if marks: marks = {k.translate(swap): v for k, v in marks.items()}
        self.box(self.b, a, b, tex, skip, glow, edge=edge, marks=marks)

    def run(self, x0, x1, z0, z1, y=LOW, flow='n'):
        """A patch of moving surface. flow: n, or i (inwards: from the left side, towards +x before mirroring)."""
        n = f'{self.tier}_surface_anim'
        if self.flip: z0, z1 = 16 - z1, 16 - z0
        if flow == 'n':
            if self.mirror: x0, x1 = 16 - x1, 16 - x0
            self.face(self.b, 'u', (x0, y, z0), (x1, y, z1), n, (x0, z0, x1, z1))
        elif not self.mirror: self.face(self.b, 'u', (x0, y, z0), (x1, y, z1), n, (z0, 16 - x1, z1, 16 - x0), 90)
        else: self.face(self.b, 'u', (16 - x1, y, z0), (16 - x0, y, z1), n, (16 - z1, 16 - x1, 16 - z0, 16 - x0), 270)

    def rail(self, a, b, out, skip=''):
        """A side rail on two feet; out: the letter of its outer side, which shows the tier's studs."""
        (x0, z0), (x1, z1), t = a, b, self.tier
        long = max(x1 - x0, z1 - z0)
        self.put((x0, 2, z0), (x1, 6, z1), {'side': RAIL[t], 'u': CAP[t], 'd': RAIL[t]}, skip, marks={out: studs(t, long)} if long >= 14 else None)
        for k in (0, long - 4):
            p, q = ((x0, 0, z0 + k), (x1, 2, z0 + k + 4)) if z1 - z0 > x1 - x0 else ((x0 + k, 0, z0), (x0 + k + 4, 2, z1))
            self.put(p, q, 'deep', 'u')

    def straight(self):
        self.rail((0, 0), (2, 16), 'w'); self.rail((14, 0), (16, 16), 'e')
        self.put((2, 0, 0), (14, LOW, 16), {'n': 'roller', 's': 'roller', 'd': 'belt', 'w': 'belt', 'e': 'belt'}, 'u')
        self.run(2, 14, 0, 16)

    def curve(self):
        """Two rails meet in a square corner with a block in it; a post stands on the inside of the turn."""
        t = self.tier
        self.put((0, 0, 0), (2, 6, 2), {'side': RAIL[t], 'u': CAP[t]})
        self.rail((14, 0), (16, 16), 'e'); self.rail((0, 14), (14, 16), 's', 'e')
        self.put((10, LOW, 10), (14, 6, 14), {'side': RAIL[t], 'u': CAP[t]}, 'sed')
        self.put((2, 0, 0), (14, LOW, 14), {'n': 'roller', 'd': 'belt', 'e': 'belt', 's': 'belt'}, 'uw'); self.put((0, 0, 2), (2, LOW, 14), {'w': 'roller', 'd': 'belt', 's': 'belt'}, 'une')
        for x0, x1, z0, z1 in ((2, 14, 0, 4), (4, 14, 4, 6), (6, 14, 6, 8), (8, 14, 8, 10)): self.run(x0, x1, z0, z1)
        for x0, x1, z0, z1 in ((0, 2, 2, 14), (2, 4, 4, 14), (4, 6, 6, 14), (6, 8, 8, 14), (8, 10, 10, 14)): self.run(x0, x1, z0, z1, flow='i')

    def slope(self, up):
        """A flight of eight steps on a solid bed of stone."""
        t, n = self.tier, f'{self.tier}_surface_anim'
        for i in range(8):
            z0, z1 = (14 - 2 * i, 16 - 2 * i) if up else (2 * i, 2 * i + 2)
            y, back, front = 2 * i, *(('s', 'n') if up else ('n', 's'))
            hide = '' if i == 7 else front                                   # the next step stands against this face
            bolt = {k: [(0, 1, 2, 3, STUD[t])] for k in 'we'} if i in {1: (4,), 2: (2, 5), 3: (1, 4, 6)}[COUNT[t]] else None
            for x, o in ((0, 'w'), (14, 'e')):
                self.put((x, y + 2, z0), (x + 2, y + 8, z1), {'side': RAIL[t], 'u': CAP[t]}, hide + 'd', edge='ud', marks={o: bolt[o]} if bolt else None)
                self.put((x, 0, z0), (x + 2, y + 2, z1), 'deep_bricks', hide + 'u', edge='')
            self.face(self.b, 'u', (2, y + LOW, z0), (14, y + LOW, z1), n, (2, z0, 14, z1))
            lo = y + LOW - (2 if i else 2.8)
            self.face(self.b, back, (2, lo, z0), (14, y + LOW, z1), n, (2, 5, 14, 5 + y + LOW - lo))
            if i == 7: self.put((2, 0, z0), (14, y + LOW, z1), {front: 'deep_bricks'}, 'uwe' + back + 'd', edge='')
        self.put((0, 0, 0), (16, 0, 16), {'d': 'deep_bricks'}, 'unswe')


def belts():
    for t in TIERS:
        for shape in ('straight', 'left', 'right', 'up', 'down'):
            m = Belt(t, 'belt_' + shape)
            m.mirror = shape == 'right'
            if shape == 'straight': m.straight()
            elif shape in ('left', 'right'): m.curve()
            else: m.slope(shape == 'up')
            m.save(particle=RAIL[t], item=False)
            if shape == 'straight': m.save_item(particle=tex(RAIL[t]), id=f'{t}_belt')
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


def pad(m, w, drop, s=3, stem='iron'):
    """Stem and square pad under the wrist at height w; the pad's underside is where an item hangs."""
    m.box(m.hand, (7, w - drop + 2, 7), (9, w, 9), stem, 'u')
    m.box(m.hand, (8 - s, w - drop, 8 - s), (8 + s, w - drop + 2, 8 + s), {'side': 'iron', 'u': 'iron', 'd': 'belt'})


def swing_arm():
    """Two wooden beams either side of an iron post, an iron jib between them, a square pad; all on a stone block."""
    m = Arm('swing_arm', 12, 10, 11, 5, turn_y=8)
    m.box(m.base, (1, 0, 1), (15, 2, 15), 'deep'); m.box(m.base, (2, 2, 2), (14, 8, 14), 'stone', 'd', marks={'n': [(4, 1, 8, 5, 'copper')]})
    m.box(m.turn, (6, 8, 5), (10, 15, 11), 'iron', 'd'); m.box(m.turn, (7, 11, 4), (9, 13, 5), 'lamp', 's', 'a')
    e, w = 22, 33
    for x in (4, 10): m.box(m.lower, (x, 10, 6), (x + 2, e + 2, 10), 'beam')
    m.box(m.upper, (6, e - 2, 6), (10, w + 2, 10), 'iron')
    for x in (3, 12): m.box(m.lower, (x, e - 1, 7), (x + 1, e + 1, 9), 'deep')
    pad(m, w, 5)
    m.finish(particle='stone')


def build():
    surfaces()
    belts()
    swing_arm()
