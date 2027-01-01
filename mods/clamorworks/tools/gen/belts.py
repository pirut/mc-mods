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
    """The 16x16 belt surface: dark weave, one bar of the tier's material and one clear pale arrow that points the way it goes."""
    r = rng('surface' + tier)
    c = Tones(16, 16, 'belt', 2)
    for y in range(16):
        for x in range(16): c.put(x, y, 1.7 + (.5 if (x // 2 + y) % 2 else -.5) + r.uniform(-.25, .25))
    ramp, base = {'stone': ('stone', 2.7), 'iron': ('metal', 2.6), 'diamond': ('diamond', 2.6)}[tier]
    for k in range(2):
        for x in range(16): c.put(x, k, base + (1, -.9)[k] + r.choice((0, 0, 0, .6, -.6)), ramp)
    for y in range(5, 14):                                                   # the arrow: tip at row 5
        w = y - 4 if y < 10 else 2
        for x in range(8 - w, 8 + w): c.put(x, y, 4.6 if x < 8 else 3.7, 'paper')
        for x in (7 - w, 8 + w): c.put(x, y, .3)
    for x in range(3, 13): c.put(x, 10 if not 6 <= x <= 9 else 14, .3)
    return c.px()


def surfaces():
    """The moving surface in three cuts: 32x32 for code, a strip of frames for far belts, and the same bent round a curve."""
    for t in TIERS:
        px = pattern(t)
        im = px.image()
        big = Image.new('RGBA', (32, 32))
        for x in (0, 16):
            for y in (0, 16): big.paste(im, (x, y))
        save_tex(f'{t}_surface', big)
        n = 16 // SPEED[t]
        strip, bend = Image.new('RGBA', (16, 16 * n)), Image.new('RGBA', (16, 16 * n))
        dark = tone('belt', .6)
        for k in range(n):  # frame k is the pattern moved k*speed px towards -v (the front)
            move = k * SPEED[t]
            strip.paste(big.crop((0, move, 16, move + 16)), (0, 16 * k))

            def at(x, y):   # a left-hand curve about the north-west corner: in from the west edge, out at the north edge
                d, turn = math.hypot(x + .5, y + .5), math.atan2(x + .5, y + .5) / (math.pi / 2)
                return px.p[int(16 - 16 * turn + move) % 16][int(d)] if d < 14.3 else dark
            bend.paste(Px(16, 16).each(at).image(), (0, 16 * k))
        save_tex(f'{t}_surface_anim', strip, mcmeta={'animation': {'frametime': 1}})
        save_tex(f'{t}_surface_bend_anim', bend, mcmeta={'animation': {'frametime': 1}})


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
        uv = (14, 0, 0, 14) if self.mirror else (0, 0, 14, 14)
        x0, x1 = (2, 16) if self.mirror else (0, 14)
        self.face(self.b, 'u', (x0, LOW, 0), (x1, LOW, 14), f'{t}_surface_bend_anim', uv)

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
                self.put((x, 0, z0), (x + 2, y + 2, z1), 'deep_bricks', hide + 'ud', edge='')
            self.face(self.b, 'u', (2, y + LOW, z0), (14, y + LOW, z1), n, (2, z0, 14, z1))
            lo = y + LOW - (2 if i else 2.8)
            self.put((2, lo, z0), (14, y + LOW, z1), {back: 'belt'}, 'udwe' + front, edge='')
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


# ------------------------------------------------------------------------------------------------- dives and dividers
def dive(t, out):
    """A stone hood in two steps with a square mouth. The way in steps down the way the belt goes, the way out steps up."""
    m = Belt(t, 'dive_out' if out else 'dive_in')
    m.flip = out
    side, top = RAIL[t], CAP[t]
    body = {'side': side, 'u': top, 'd': side}
    for x in (0, 14):
        m.put((x, 2, 10), (x + 2, 6, 16), body, 'n'); m.put((x, 0, 12), (x + 2, 2, 16), 'deep', 'u')
    m.put((2, 0, 10), (14, LOW, 16), {'s': 'roller', 'd': 'belt', 'w': 'belt', 'e': 'belt'}, 'un'); m.run(2, 14, 6, 16)
    for x in (0, 14): m.put((x, 0, 4), (x + 2, 14, 10), body, 'u', edge='dlr'); m.put((x, 0, 0), (x + 2, 8, 4), body, 's' + 'u', edge='dlr')
    m.put((2, 0, 0), (14, 8, 2), {'n': side, 's': 'dark'}, 'udwe', edge='d')
    m.put((0, 8, 0), (16, 10, 4), {'side': top, 'u': top, 'd': 'dark'}, 's')
    m.put((2, 10, 4), (14, 14, 10), {'n': side, 's': side, 'd': 'dark'}, 'uwe', edge='', marks={k: studs(t, 12) for k in 'ns'})
    m.put((0, 14, 4), (16, 16, 10), {'side': top, 'u': top, 'd': top})
    for y, z in ((2.6, 4), (1.2, 2)): m.run(2, 14, z, z + 2, y)
    m.save(particle=side, item=False)
    if not out: m.save_item(particle=tex(side), id=f'{t}_dive')


@mat(0, sized=True)
def way_out(w, h, ox, oy, r):
    """A pale arrow head on dark weave, pointing up the picture: 8 wide, 4 deep."""
    c = Tones(w, h, 'belt', 1.6)
    for y in range(h):
        for x in range(w):
            if abs(x + .5 - w / 2) < y + 1: c.put(x, y, 4.6 if x < w / 2 else 3.6, 'paper')
    return c


def divider(t):
    """One belt in, three ways out. A wooden arrow on a post swings to the way the next item goes."""
    m = Belt(t, 'divider')
    side, top, arrow = RAIL[t], CAP[t], tex('way_out', 8, 4)
    for x in (0, 12):
        for z in (0, 12): m.put((x, 0, z), (x + 4, 6, z + 4), {'side': side, 'u': top, 'd': side})
    m.put((0, 0, 4), (16, LOW, 12), {'w': 'roller', 'e': 'roller', 'd': 'belt'}, 'uns'); m.put((4, 0, 0), (12, LOW, 4), {'n': 'roller', 'd': 'belt'}, 'uswe'); m.put((4, 0, 12), (12, LOW, 16), {'s': 'roller', 'd': 'belt'}, 'unwe')
    m.run(4, 12, 4, 16)
    m.face(m.b, 'u', (4, LOW, 0), (12, LOW, 4), arrow, (0, 12, 8, 16))
    m.face(m.b, 'u', (0, LOW, 4), (4, LOW, 12), arrow, (0, 12, 8, 16), 270); m.face(m.b, 'u', (12, LOW, 4), (16, LOW, 12), arrow, (0, 12, 8, 16), 90)
    f = m.bone('flap', 'root', (8, 8, 8))     # a signpost: a wooden arrow on an iron post
    m.box(f, (7, 4, 7), (9, 16, 9), 'iron', 'd')
    m.box(f, (6, 8, 4), (10, 14, 14), 'beam'); m.box(f, (6, 6, 2), (10, 16, 4), 'beam'); m.box(f, (6, 8, 0), (10, 14, 2), 'beam', 's'); m.box(f, (6, 10, -2), (10, 12, 0), 'beam', 's')
    m.anim('work', 1.5, [(f, 'rot', [(0, 0, 0, 0), (.38, 0, 0, 0), (.5, 0, 90, 0), (.88, 0, 90, 0), (1.0, 0, -90, 0), (1.38, 0, -90, 0), (1.5, 0, 0, 0)], 'smooth')])
    m.save(particle=side)
    facing_state(m.id)


def dives_and_dividers():
    for t in TIERS:
        dive(t, False); dive(t, True); divider(t)
        write_json(f'blockstates/{t}_dive.json', {'variants': {
            f'exit={e},facing={f}': variant(f'{t}_dive_' + ('out' if e == 'true' else 'in'), y) for e in ('false', 'true') for f, y in TURN.items()}})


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
        grip = lambda s: [(0, 0, 0, s * 24), (.04, 0, 0, 0), (.48, 0, 0, 0), (.54, 0, 0, s * 24), (1, 0, 0, s * 24)]
        self.anim('swing', 1.0, [(f, 'rot', grip(s), 'smooth') for f, s in getattr(self, 'fingers', ())] + [(self.turn, 'rot', q(0, 1), 'linear'), (self.lower, 'rot', q(1, 0), 'linear'),
                                 (self.upper, 'rot', q(2, 0), 'linear'), (self.hand, 'rot', q(3, 0), 'linear')])
        self.save(**kw)
        facing_state(self.id)


def pad(m, w, drop, s=3, stem='iron'):
    """Stem and square pad under the wrist at height w; the pad's underside is where an item hangs."""
    m.box(m.hand, (7, w - drop + 2, 7), (9, w, 9), stem, 'u')
    m.box(m.hand, (8 - s, w - drop, 8 - s), (8 + s, w - drop + 2, 8 + s), {'side': 'iron', 'u': 'iron', 'd': 'belt'})


def burner_arm():
    """A little furnace with a well-sweep on top: one heavy beam, cobbles for a counterweight, an iron pad."""
    m = Arm('burner_arm', 16, 4, 17, 5, lift=6, tuck=4, turn_y=10)
    b = m.base
    m.box(b, (1, 0, 1), (15, 2, 15), 'deep'); m.box(b, (1, 8, 1), (15, 10, 15), 'stone')
    for x in (2, 11): m.box(b, (x, 2, 2), (x + 3, 8, 14), 'cobble', 'ud', edge='dlr')
    m.box(b, (5, 2, 5), (11, 8, 14), {'s': 'cobble', 'n': 'dark'}, 'udwe', edge='')
    m.box(m.bone('fire', 'root'), (5, 2, 4), (11, 8, 5), {'n': 'fire'}, 'sudwe', 'n')
    m.box(m.turn, (6, 10, 5), (10, 16, 11), 'iron', 'd')
    for x in (4, 10): m.box(m.lower, (x, 14, 6), (x + 2, 22, 10), 'iron')
    y = 20
    m.box(m.upper, (6, y - 8, 6), (10, y + 18, 10), 'beam'); m.box(m.upper, (4, y - 12, 4), (12, y - 5, 12), 'cobble')
    pad(m, y + 17, 5)
    m.finish(particle='cobble')


def grabber(m, w, drop, palm='copper'):
    """A palm and two bent iron fingers that close on the item at `hold`, `drop` px below the wrist at height w."""
    h, y = m.hand, w - drop
    for x in (5, 10): m.box(h, (x, y + 7, 7), (x + 1, w + 1, 9), 'sheet', 'd')
    m.box(h, (3, y + 4, 5), (13, y + 7, 11), palm)
    m.fingers = []
    for i, s in enumerate((-1, 1)):
        k = lambda p: 8 + s * p
        f = m.bone(f'finger{i}', 'hand', (k(5), y + 5, 8)); m.fingers.append((f, s))
        m.box(f, (k(4), y - 2, 6), (k(6), y + 6, 10), 'iron'); m.box(f, (k(2), y - 4, 6), (k(6), y - 2, 10), 'iron')


def swing_arm():
    """A crane arm: turntable, a pair of thick beams, a jib, copper joints, and a hand with two fingers."""
    m = Arm('swing_arm', 15, 12, 12, 9, lift=8, tuck=4, turn_y=8)
    b = m.base
    m.box(b, (0, 0, 0), (16, 2, 16), 'deep'); m.box(b, (2, 2, 2), (14, 7, 14), 'stone', 'd')
    m.box(b, (2, 0, 1), (14, 12, 2), {'n': 'sign_moves', 'all': 'iron'})
    m.round(m.turn, (8, 8, 8), 'y', 5, 2, 'sheet', skip='f'); m.box(m.turn, (6, 9, 4), (10, 18, 12), 'deep', 'd')
    e, w = 27, 39
    for x in (4, 10): m.box(m.lower, (x, 12, 6), (x + 2, e + 2, 10), 'iron')
    for x in (3, 12): m.box(m.lower, (x, 14, 7), (x + 1, 16, 9), 'sheet'); m.box(m.lower, (x, e - 1.5, 6.5), (x + 1, e + 1.5, 9.5), 'sheet')
    m.box(m.upper, (6, e - 2, 6), (10, w + 1, 10), 'iron')
    grabber(m, w, 9)
    m.finish(particle='stone')


def long_arm():
    """The long reach: doubled beams on a brick pier, two stone weights, an iron jib. Reaches two blocks."""
    m = Arm('long_arm', 18, 19, 20, 6, reach=32, lift=13, tuck=11, turn_y=9)
    b = m.base
    m.box(b, (0, 0, 0), (16, 3, 16), 'deep', marks={'n': [(6, 0, 10, 3, 'copper')]}); m.box(b, (2, 3, 2), (14, 9, 14), 'tuff_bricks', 'd')
    m.box(m.turn, (6, 9, 5), (10, 21, 11), 'iron', 'd'); m.box(m.turn, (7, 12, 4), (9, 14, 5), 'lamp', 's', 'a')
    e, w = 37, 57
    for x in (4, 10): m.box(m.lower, (x, 16, 6), (x + 2, e + 2, 10), 'beam')
    for x in (1, 12): m.box(m.lower, (x, 10, 4), (x + 3, 20, 12), 'stone')
    m.box(m.upper, (6, e - 2, 6), (10, w + 2, 10), 'iron')
    for x in (3, 12): m.box(m.lower, (x, e - 1, 7), (x + 1, e + 1, 9), 'deep')
    pad(m, w, 6, 4)
    m.finish(particle='tuff_bricks')


def quick_arm():
    """Copper all over: thin twin bars, a low base, and a lit eye that looks out for the filtered item."""
    m = Arm('quick_arm', 10, 10, 12, 5, lift=7, tuck=5, turn_y=6)
    b = m.base
    m.box(b, (0, 0, 0), (16, 2, 16), 'deep'); m.box(b, (2, 2, 2), (14, 6, 14), 'copper', 'd', marks={'n': [(4, 0, 8, 4, 'hole')]})
    m.box(m.turn, (6, 6, 5), (10, 13, 11), 'copper', 'd'); m.box(m.turn, (7, 9, 4), (9, 11, 5), 'lamp', 's', 'a')
    e, w = 20, 32
    for x in (4, 10): m.box(m.lower, (x, 8, 7), (x + 2, e + 1, 9), 'copper')
    m.box(m.upper, (6, e - 2, 6), (10, w + 2, 10), 'iron'); m.box(m.upper, (5, e + 3, 5), (11, e + 5, 11), 'copper')
    pad(m, w, 5, 3, 'copper')
    m.finish(particle='copper')


# ------------------------------------------------------------------------------------------------------- posts and pipes
WIRES = {'line_post': ((5.5, 44),), 'pylon': ((12.5, 53.5),)}  # pairs of hang points: px to either side of the middle, height


def line_post():
    """A squared timber on a stone foot, a cross-arm with two copper knobs for the wires."""
    m = Mk('line_post', (1, 3, 1))
    b, u = m.bone('root', baked=True), m.bone('upper', 'root')
    m.box(b, (4, 0, 4), (12, 4, 12), 'deep'); m.box(b, (6, 4, 6), (10, 32, 10), 'beam', 'ud', edge='dlr')
    m.box(u, (6, 32, 6), (10, 48, 10), 'beam', 'd', edge='ulr'); m.box(b, (5, 22, 5), (11, 24, 11), 'iron')
    m.box(u, (0, 38, 5), (16, 42, 11), 'beam')
    for x in (1, 12): m.box(u, (x, 42, 6), (x + 3, 46, 10), 'copper', 'd')
    m.save(particle='beam'); facing_state('line_post')


def pylon():
    """A T of deep stone and iron: a square mast, one long beam. The wires hang from copper lugs under the ends of the beam."""
    m = Mk('pylon', (1, 4, 1))
    b, u = m.bone('root', baked=True), m.bone('upper', 'root')
    m.box(b, (0, 0, 0), (16, 4, 16), 'deep_bricks'); m.box(b, (2, 4, 2), (14, 8, 14), 'deep', 'd')
    m.box(b, (4, 8, 4), (12, 32, 12), 'deep', 'ud', edge='dlr'); m.box(u, (4, 32, 4), (12, 56, 12), 'deep', 'ud', edge='lr')
    m.box(b, (3, 24, 3), (13, 28, 13), 'iron'); m.box(u, (3, 44, 3), (13, 48, 13), 'iron')
    m.box(u, (-10, 56, 3), (26, 64, 13), 'iron')
    for x in (-6, 19): m.box(u, (x, 52, 6), (x + 3, 56, 10), 'copper', 'u')
    m.save(particle='deep'); facing_state('pylon')


def pipes():
    """Square copper pipe, eight pixels, with iron collars: a core, and one arm that the multipart blockstate turns."""
    def arm(m, b, back=False):
        z = (lambda p: 16 - p) if back else (lambda p: p)
        m.box(b, (4, 4, z(2)), (12, 12, z(4)), 'copper', 'ns'); m.box(b, (3, 3, z(0)), (13, 13, z(2)), 'iron')

    c = Mk('pipe_core'); c.box(c.bone('root', baked=True), (4, 4, 4), (12, 12, 12), 'copper'); c.save(particle='copper', item=False)
    a = Mk('pipe_arm_north'); arm(a, a.bone('root', baked=True)); a.save(particle='copper', item=False)
    i = Mk('pipe'); b = i.bone('root', baked=True); i.box(b, (4, 4, 4), (12, 12, 12), 'copper', 'ns'); arm(i, b); arm(i, b, True); i.save_item(particle=tex('copper'))
    write_json('blockstates/pipe.json', {'multipart': [{'apply': variant('pipe_core')}] + [
        {'when': {d: 'true'}, 'apply': variant('pipe_arm_north', y, x)}
        for d, y, x in (('north', 0, 0), ('east', 90, 0), ('south', 180, 0), ('west', 270, 0), ('up', 0, 270), ('down', 0, 90))]})


def tank():
    """A copper cube between iron corner posts, a tall slot in every side that shows the level. Bone `fluid` is a one pixel
    layer on the floor inside (pivot y 5): scale y by 0..38 and tint it."""
    m = Mk('tank', (3, 3, 3))
    b, u, f = m.bone('root', baked=True), m.bone('upper', 'root'), m.bone('fluid', 'root', (8, 5, 8))
    for bone, y0, y1, e in ((b, 4, 32, 'd'), (u, 32, 44, 'u')):
        for x in (-16, 26):
            for z in (-16, 26): m.box(bone, (x, y0, z), (x + 6, y1, z + 6), 'iron', 'ud', edge='lr')
        for p, q in ((-10, 4), (12, 26)):
            for z in (-15, 28): m.box(bone, (p, y0, z), (q, y1, z + 3), 'copper', 'ud', edge='')
            for x in (-15, 28): m.box(bone, (x, y0, p), (x + 3, y1, q), 'copper', 'ud', edge='')
    m.box(b, (-16, 0, -16), (32, 4, 32), {'side': 'deep_bricks', 'u': 'deep', 'd': 'deep'}, marks={'n': [(21, 0, 27, 4, 'copper')]})
    m.box(b, (-12, 4, -12), (28, 5, 28), {'u': 'dark'}, 'dnswe')
    m.box(u, (-16, 44, -16), (32, 48, 32), {'side': 'iron', 'u': 'iron', 'd': 'dark'})
    m.box(f, (-12, 5, -12), (28, 6, 28), 'fluid', 'd')
    f.elements.clear()  # the item shows an empty tank
    m.save(particle='copper'); facing_state('tank')


# ------------------------------------------------------------------------------------------------------------ plain blocks
def blocks():
    for id, top in (('bulwark', 'bulwark_top'), ('felt_panel', 'felt_panel')):
        m = Mk(id)
        m.box(m.bone('root', baked=True), (0, 0, 0), (16, 16, 16), {'side': id, 'u': top, 'd': top})
        m.save(block_model=False, item=False)
        t = lambda n: f'clamorworks:block/{tex(n)}'
        write_json(f'models/block/{id}.json', {'parent': 'block/cube_bottom_top', 'textures': {'side': t(id), 'top': t(top), 'bottom': t(top)}})
        write_json(f'models/item/{id}.json', {'parent': f'clamorworks:block/{id}'})
        write_json(f'blockstates/{id}.json', {'variants': {'': variant(id)}})
    write_json('models/block/filler.json', {'textures': {'particle': f'clamorworks:block/{tex("deep")}'}})
    write_json('blockstates/filler.json', {'variants': {'': variant('filler')}})


def build():
    surfaces()
    belts()
    dives_and_dividers()
    burner_arm(); swing_arm(); long_arm(); quick_arm()
    line_post(); pylon(); pipes(); tank()
    blocks()
