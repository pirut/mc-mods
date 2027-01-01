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
    """The 16x16 belt surface: black slats and one big pale arrow that points the way it goes. Nothing else on it is light."""
    r = rng('surface' + tier)
    c = Tones(16, 16, 'belt', 2)
    for y in range(16):
        for x in range(16): c.put(x, y, (2.3 if y % 4 == 0 else .2 if y % 4 == 3 else 1.3) + r.uniform(-.35, .35))
    for y in range(1, 15):                                       # tip at row 1, twelve wide, fourteen long
        w = y if y < 7 else 2
        for x in range(8 - w, 8 + w): c.put(x, y, 4.7 if x < 8 else 3.8, 'paper')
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
        self.tier, self.b, self.mirror, self.flip, self.back = tier, self.bone('root', baked=True), False, False, False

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
            self.face(self.b, 'u', (x0, y, z0), (x1, y, z1), n, (x0, z0, x1, z1) if not self.back else (x0, 16 - z0, x1, 16 - z1))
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
def _hood_arrow(w, h, r, down):
    c = Tones(w, h, 'belt', 1.2)
    for y in range(h):
        k = h - 1 - y if down else y
        for x in range(w):
            if abs(x + .5 - w / 2) < (k + 1 if k < w // 2 else 2): c.put(x, y, 4.7 if x < w // 2 else 3.8, 'paper')
    return c


@mat(0, sized=True)
def hood_arrow(w, h, ox, oy, r): return _hood_arrow(w, h, r, False)


@mat(0, sized=True)
def hood_arrow_back(w, h, ox, oy, r): return _hood_arrow(w, h, r, True)


def dive(t, out, shown=False):
    """A tunnel: a round-shouldered hood over the belt with an arch at its mouth, black inside; the belt runs in and drops away
    (or climbs out). A small flat arrow on the roof shows the way.
    shown: only the inventory picture, the way in turned round so that its mouth shows."""
    m = Belt(t, 'dive_out' if out else 'dive_in')
    m.flip, m.back = out or shown, shown
    side, top = RAIL[t], CAP[t]
    body, arch = {'side': side, 'u': top, 'd': side}, {'all': top, 'd': 'dark'}
    for x in (0, 14): m.put((x, 0, 9), (x + 2, 6, 16), body, 'n')
    m.put((2, 0, 7), (14, LOW, 16), {'s': 'roller', 'd': 'belt', 'w': 'belt', 'e': 'belt'}, 'un'); m.run(2, 14, 6, 16)
    for z, y in ((4, 2.6), (2, 1.2), (0, .2)): m.run(2, 14, z, z + 2, y)
    # the hood, black inside
    for x, i, o in ((1, 'e', 'w'), (13, 'w', 'e')): m.put((x, 0, 0), (x + 2, 10, 7), {'n': side, o: side, 'u': side, 'd': side, i: 'dark'}, 's')
    m.put((3, 0, 0), (13, 10, 1), {'n': side, 's': 'dark'}, 'udwe', edge='d')
    m.put((2, 10, 0), (14, 12, 7), {'side': side, 'u': side, 'd': 'dark'}, 's'); m.put((4, 12, 0), (12, 13, 7), {'side': side, 'u': 'hood_arrow_back' if shown else 'hood_arrow'}, 'sd')
    # the arch: two legs, two corner stones, a lintel and a cap
    for x in (0, 13): m.put((x, 0, 7), (x + 3, 10, 9), arch)
    for x in (3, 11): m.put((x, 8, 7), (x + 2, 10, 9), arch, 'u')
    m.put((1, 10, 7), (15, 12, 9), arch); m.put((3, 12, 7), (13, 14, 9), arch, 'd')
    if shown: m.save_item(particle=tex(side), id=f'{t}_dive')
    else: m.save(particle=side, item=False)


@mat(0, sized=True)
def way_out(w, h, ox, oy, r):
    """A pale arrow head on dark weave, pointing up the picture: 8 wide, 4 deep."""
    c = Tones(w, h, 'belt', 1.6)
    for y in range(h):
        for x in range(w):
            if abs(x + .5 - w / 2) < y + 1: c.put(x, y, 4.6 if x < w / 2 else 3.6, 'paper')
    return c


def divider(t):
    """One belt in, three ways out. A flat copper arrow on a pin swings to the way the next item goes."""
    m = Belt(t, 'divider')
    side, top, arrow = RAIL[t], CAP[t], tex('way_out', 8, 4)
    for x in (0, 12):
        for z in (0, 12): m.put((x, 0, z), (x + 4, 6, z + 4), {'side': side, 'u': top, 'd': side})
    m.put((0, 0, 4), (16, LOW, 12), {'w': 'roller', 'e': 'roller', 'd': 'belt'}, 'uns'); m.put((4, 0, 0), (12, LOW, 4), {'n': 'roller', 'd': 'belt'}, 'uswe'); m.put((4, 0, 12), (12, LOW, 16), {'s': 'roller', 'd': 'belt'}, 'unwe')
    m.run(4, 12, 4, 16)
    m.face(m.b, 'u', (4, LOW, 0), (12, LOW, 4), arrow, (0, 12, 8, 16))
    m.face(m.b, 'u', (0, LOW, 4), (4, LOW, 12), arrow, (0, 12, 8, 16), 270); m.face(m.b, 'u', (12, LOW, 4), (16, LOW, 12), arrow, (0, 12, 8, 16), 90)
    f = m.bone('flap', 'root', (8, 8, 8))
    m.box(f, (7, 4, 7), (9, 8, 9), 'deep', 'ud', edge='lr')
    for a, c, k, e in (((6, 8, 8), (10, 9, 16), 'n', 'dlr'), ((1, 8, 6), (15, 9, 8), '', 'dlr'), ((3, 8, 4), (13, 9, 6), 's', 'lr'), ((5, 8, 2), (11, 9, 4), 's', 'lr'), ((7, 8, 0), (9, 9, 2), 's', 'ulr')):
        m.box(f, a, c, {'all': 'pointer', 'd': 'deep'}, k, flat=e)
    m.anim('work', 1.5, [(f, 'rot', [(0, 0, 0, 0), (.38, 0, 0, 0), (.5, 0, 90, 0), (.88, 0, 90, 0), (1.0, 0, -90, 0), (1.38, 0, -90, 0), (1.5, 0, 0, 0)], 'smooth')])
    m.save(particle=side)
    facing_state(m.id)


def dives_and_dividers():
    for t in TIERS:
        dive(t, False); dive(t, True); dive(t, False, True); divider(t)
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
        self.hold = self.bone('hold', 'hand', (8, sy + l1 + l2 - drop, 8), (0, 90, 0))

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
        grip = lambda s: [(0, s * -24, 0, 0), (.04, 0, 0, 0), (.48, 0, 0, 0), (.54, s * -24, 0, 0), (1, s * -24, 0, 0)]
        self.anim('swing', 1.0, [(f, 'rot', grip(s), 'smooth') for f, s in getattr(self, 'fingers', ())] + [(self.turn, 'rot', q(0, 1), 'linear'), (self.lower, 'rot', q(1, 0), 'linear'),
                                 (self.upper, 'rot', q(2, 0), 'linear'), (self.hand, 'rot', q(3, 0), 'linear')])
        self.save(**kw)
        facing_state(self.id)


def crane(id, sy, l1, l2, drop, thick=4, **kw):
    """The moving half of a crane arm, the same for all four: an iron mast, twin lower bars, a jib, copper pins at shoulder,
    elbow and wrist, and a hand with two bent fingers that close on the item at `hold`."""
    m = Arm(id, sy, l1, l2, drop, **kw)
    e, w, t = sy + l1, sy + l1 + l2, thick / 2
    ty = kw['turn_y']
    m.round(m.turn, (8, ty + 1, 8), 'y', 4, 2, 'sheet', skip='f'); m.box(m.turn, (8 - t, ty + 2, 6), (8 + t, sy + 2, 10), 'iron', 'd')
    for s in (-1, 1):
        a, b = 8 + s * t, 8 + s * (t + 2)
        m.box(m.lower, (a, sy - 2, 8 - t), (b, e + 2, 8 + t), 'iron')
        for y in (sy, e): m.box(m.lower, (b, y - 1.5, 6.5), (b + s, y + 1.5, 9.5), 'sheet')
    m.box(m.upper, (8 - t, e - 2, 8 - t), (8 + t, w + 1, 8 + t), 'iron')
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


# ------------------------------------------------------------------------------------------------------- posts and pipes
WIRES = {'line_post': ((5.5, 44),), 'pylon': ((12.5, 53.5),)}  # pairs of hang points: px to either side of the middle, height


def line_post():
    """A wooden utility pole: cross-arm, two glass knobs, a lightning sign. Wires hang at y 44, x 2.5 and 13.5."""
    m = Mk('line_post', (1, 3, 1))
    b, u = m.bone('root', baked=True), m.bone('upper', 'root')
    m.box(b, (4, 0, 4), (12, 3, 12), 'cobble'); m.box(b, (6, 3, 6), (10, 32, 10), 'beam', 'ud', edge='lr'); m.box(u, (6, 32, 6), (10, 48, 10), 'beam', 'd', edge='ulr')
    m.box(b, (4, 17, 5), (12, 25, 6), {'n': 'sign_bolt', 'all': 'iron'})
    m.box(u, (0, 36, 6.5), (16, 40, 9.5), 'beam')
    for x in (2.5, 13.5): m.box(u, (x - 1, 40, 7), (x + 1, 41, 9), 'iron', 'ud'); m.box(u, (x - 2, 41, 6), (x + 2, 43, 10), 'knob'); m.box(u, (x - 1, 43, 7), (x + 1, 45, 9), 'knob', 'd')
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
    for x in (-4.5, 20.5): m.box(u, (x - .5, 56, 7.5), (x + .5, 58, 8.5), 'deep', 'ud'); m.box(u, (x - 2, 54.5, 6), (x + 2, 56.5, 10), 'knob'); m.box(u, (x - 1.5, 52.5, 6.5), (x + 1.5, 54.5, 9.5), 'knob', 'u')
    m.save(particle='iron'); facing_state('pylon')


def _flow(c, along):
    """Four pixels of running water behind glass, in the middle of a 16 px tile, streaks along the pipe."""
    r = rng('flow')
    for j in range(4):
        x = r.randrange(16)
        for k in range(16):
            t = (3.6, 2.7, 2.3, 1.5)[j] + (1.3 if (k + 5 * j) % 16 in (x % 16, (x + 1) % 16, (x + 2) % 16, (x + 3) % 16) and j < 3 else 0)
            c.put(*((k, 6 + j) if along else (6 + j, k)), t, 'water')
    return c


@mat(0)
def flow_h(w, h, ox, oy, r): return _flow(MATS['sheet'](w, h, 0, 0, r), True)


@mat(0)
def flow_v(w, h, ox, oy, r): return _flow(MATS['sheet'](w, h, 0, 0, r), False)


def pipes():
    """A round copper tube with a long strip of glass along it that shows the flow. A straight run has no seams at all; iron
    rings sit only where a pipe bends, branches or ends. Models: pipe_straight (north to south), and for everything else
    pipe_core, a knuckle, with one pipe_arm_north for every open side."""
    def tube(m, b, z0, z1):
        ends = {'n': 'dark', 's': 'dark'}
        m.box(b, (4, 6, z0), (12, 10, z1), {'w': 'flow_h', 'e': 'flow_h', 'u': 'sheet', 'd': 'sheet', **ends}, edge='', flat='lr')
        for y0, y1, x0, x1, tex_, hide in ((10, 11, 5, 11, 'sheet', 'd'), (11, 12, 6, 10, 'flow_v', 'd'), (5, 6, 5, 11, 'sheet', 'u'), (4, 5, 6, 10, 'flow_v', 'u')):
            m.box(b, (x0, y0, z0), (x1, y1, z1), {'w': 'sheet', 'e': 'sheet', 'u': tex_, 'd': tex_, **ends}, hide, edge='ud', flat='lr' if tex_ == 'sheet' else '')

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
    write_json('blockstates/pipe.json', {'multipart': parts})


def tank():
    """A great glass barrel in iron hoops, the liquid in view all round. Bone `fluid` is a one pixel layer on its floor
    (pivot y 5): scale y by 0..38 and tint it."""
    m = Mk('tank', (3, 3, 3))
    b, u, f = m.bone('root', baked=True), m.bone('upper', 'root'), m.bone('fluid', 'root', (8, 5, 8))
    m.round(b, (8, 2, 8), 'y', 24, 4, {'all': 'planks'}, 4); m.round(b, (8, 4.5, 8), 'y', 21, 1, {'all': 'deep'}, 3, skip='f')
    m.round(u, (8, 24, 8), 'y', 21, 38, {'all': 'glass'}, 3, skip='fb')
    for y, bone in ((6, b), (24, b), (41.5, u)): m.round(bone, (8, y, 8), 'y', 21, 3, 'iron', 3, hole=18, grow=1.5)
    m.round(u, (8, 45, 8), 'y', 24, 4, 'planks', 4); m.box(u, (2, 47, 2), (14, 48, 14), {'u': 'sign_drop', 'all': 'iron'}, 'd')
    m.round(f, (8, 5.5, 8), 'y', 21, 1, 'fluid', 3, skip='f', grow=-.6)
    f.elements.clear()  # the item shows an empty tank
    m.save(particle='planks'); facing_state('tank')


# ------------------------------------------------------------------------------------------------------------ plain blocks
def blocks():
    for id, top in (('bulwark', 'bulwark_top'), ('felt_panel', 'felt_top')):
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
