"""Belts, dives, dividers, loader arms, posts, pipes, the tank and the two wall blocks."""
import math
from PIL import Image
from artkit import *
from cwlib import write_json, save_tex

TIERS = ('canvas', 'link', 'glide')
SPEED = {'canvas': 1, 'link': 2, 'glide': 4}                       # px per tick
LINES = {'canvas': ((7, 9),), 'link': ((5, 6), (10, 11)), 'glide': ((4, 5), (7, 9), (11, 12))}  # inlaid lines, x0..x1
LOW = 3.8


def pattern(tier):
    """The 16x16 belt surface: matte black, the tier's fine lines along it, a small cross tick on every line once a block."""
    px = Px(16, 16, tone('steel', 0))
    for x in range(16): px.set(x, 15, tone('void', 0)); px.set(x, 0, tone('steel', .55))
    for x0, x1 in LINES[tier]:
        for y in range(16):
            for x in range(x0, x1): px.set(x, y, tone('concrete', 3 if x1 - x0 == 1 else 1.9))  # two pixels wide, half as bright
        for x in range(x0 - 1, x1 + 1): px.set(x, 7, tone('paper', 0))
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
KERB = {'canvas': (1.5, 5), 'link': (2, 5.5), 'glide': (2, 6.5)}  # width and height: the faster, the heavier


class Belt(Mk):
    def __init__(self, tier, name, size=(1, 1, 1)):
        super().__init__(f'{tier}_{name}', size)
        self.tier, self.b, self.mirror, self.flip = tier, self.bone('root', baked=True), False, False

    def put(self, a, b, tex, skip='', glow='', edge='ud', marks=None):
        """box() that can be mirrored east-west (right-hand curves) or north-south (the far end of a dive)."""
        for on, i, swap in ((self.flip, 2, str.maketrans('ns', 'sn')), (self.mirror, 0, str.maketrans('we', 'ew'))):
            if not on: continue
            a, b = [16 - v if k == i else v for k, v in enumerate(a)], [16 - v if k == i else v for k, v in enumerate(b)]
            skip, glow = skip.translate(swap), glow.translate(swap)
            if isinstance(tex, dict): tex = {k.translate(swap) if len(k) == 1 else k: v for k, v in tex.items()}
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

    def straight(self):
        w, h = KERB[self.tier]
        for x in (0, 16 - w): self.put((x, 0, 0), (x + w, h, 16), 'pale')
        self.put((w, .4, 0), (16 - w, LOW, 16), {'n': 'void', 's': 'void', 'd': 'void'}, 'uwe')
        self.run(w, 16 - w, 0, 16)

    def curve(self):
        """Two straight kerbs meet in a square corner with a solid block in it; a post marks the inside of the turn."""
        w, h = KERB[self.tier]
        o = 16 - w
        self.put((0, 0, 0), (w, h, w), 'pale')
        self.put((o, 0, 0), (16, h, 16), 'pale'); self.put((0, 0, o), (o, h, 16), 'pale', 'e')
        self.put((10.5, LOW, 10.5), (o, h, o), 'pale', 'sed', edge='u')
        self.put((w, .4, 0), (o, LOW, o), {'n': 'void', 'd': 'void'}, 'uswe'); self.put((0, .4, w), (w, LOW, o), {'w': 'void', 'd': 'void'}, 'unse')
        for x0, x1, z0, z1 in ((w, o, 0, 3), (4, o, 3, 5), (6, o, 5, 8), (9, o, 8, 10.5)): self.run(x0, x1, z0, z1)
        for x0, x1, z0, z1 in ((0, w, w, o), (w, 4, 3, o), (4, 6, 5, o), (6, 9, 8, o), (9, 10.5, 10.5, o)): self.run(x0, x1, z0, z1, flow='i')

    def slope(self, up):
        """A solid flight of eight steps."""
        w, h = KERB[self.tier]
        n = f'{self.tier}_surface_anim'
        for i in range(8):
            z0, z1 = (14 - 2 * i, 16 - 2 * i) if up else (2 * i, 2 * i + 2)
            y, back, front = 2 * i, *(('s', 'n') if up else ('n', 's'))
            hide = '' if i == 7 else front      # the next step stands against this face
            for x in (0, 16 - w): self.put((x, 0, z0), (x + w, y + h + 1.5, z1), 'pale', hide + 'd')
            self.face(self.b, 'u', (w, y + LOW, z0), (16 - w, y + LOW, z1), n, (w, z0, 16 - w, z1))
            lo = y + LOW - (2 if i else 2.8)
            self.face(self.b, back, (w, lo, z0), (16 - w, y + LOW, z1), n, (w, 2, 16 - w, 2 + y + LOW - lo))
            if i == 7: self.put((w, 0, z0), (16 - w, y + LOW, z1), {front: 'concrete'}, 'uwe' + back + 'd')
        self.put((0, 0, 0), (16, 0, 16), {'d': 'grey_under'}, 'unswe')


def belts():
    for t in TIERS:
        for shape in ('straight', 'left', 'right', 'up', 'down'):
            m = Belt(t, 'belt_' + shape)
            m.mirror = shape == 'right'
            if shape == 'straight': m.straight()
            elif shape in ('left', 'right'): m.curve()
            else: m.slope(shape == 'up')
            m.save(particle='pale', item=False)
            if shape == 'straight': m.save_item(particle=tex('pale'), id=f'{t}_belt')
        write_json(f'blockstates/{t}_belt.json', {'variants': {
            f'facing={f},shape={s}': variant(f'{t}_belt_{s}', y) for f, y in TURN.items() for s in ('straight', 'left', 'right', 'up', 'down')}})


# ------------------------------------------------------------------------------------------------- dives and dividers
def tier_marks(t, depth, x0=0):
    """The belt's lines, carried on over the top of a block that stands on it."""
    return [(a - x0, 0, b - x0, depth, 'line') for a, b in LINES[t]]


def dive(t, out):
    """A block in two steps with a square mouth. The way in steps down the way the belt goes, the way out steps up."""
    m = Belt(t, 'dive_out' if out else 'dive_in')
    m.flip = out
    w, h = KERB[t]
    for x in (0, 16 - w): m.put((x, 0, 9), (x + w, h, 16), 'pale', 'n')
    m.put((w, .4, 9), (16 - w, LOW, 16), {'s': 'void', 'd': 'void'}, 'unwe'); m.run(w, 16 - w, 6, 16)
    for x in (0, 14): m.put((x, 0, 4), (x + 2, 14, 9), 'pale'); m.put((x, 0, 0), (x + 2, 9, 4), 'pale', 's')
    m.put((2, 0, 0), (14, 9, 1), 'pale', 'sweu')
    m.put((2, 9, 4), (14, 14, 9), 'pale', 'we', marks={'u': tier_marks(t, 5, 2)})
    m.put((2, 8, 0), (14, 9, 4), {'u': 'pale_top', 'd': 'void'}, 'nswe', marks={'u': tier_marks(t, 4, 2)})
    m.put((2, 0, 1), (14, 9, 1.02), {'s': 'void'}, 'nudwe')
    for y, z in ((2.6, 4), (1.2, 2)): m.run(2, 14, z, z + 2, y)
    m.save(particle='pale', item=False)
    if not out: m.save_item(particle=tex('pale'), id=f'{t}_dive')


def divider(t):
    """A lid on four corner posts; a steel bar through the lid points each item on its way."""
    m = Belt(t, 'divider')
    for x in (0, 13):
        for z in (0, 13): m.put((x, 0, z), (x + 3, 11, z + 3), 'pale', 'ud')
    m.put((0, .4, 3), (16, LOW, 13), {'w': 'void', 'e': 'void', 'd': 'void'}, 'uns'); m.put((3, .4, 0), (13, LOW, 3), {'n': 'void', 'd': 'void'}, 'uswe'); m.put((3, .4, 13), (13, LOW, 16), {'s': 'void', 'd': 'void'}, 'unwe')
    m.run(3, 13, 0, 16); m.run(13, 16, 3, 13, flow='i'); m.mirror = True; m.run(13, 16, 3, 13, flow='i'); m.mirror = False
    m.put((0, 11, 0), (16, 14, 16), 'pale', marks={'u': tier_marks(t, 16)})
    f = m.bone('flap', 'root', (8, 14, 8))
    m.box(f, (6.5, 14, 1.5), (9.5, 15.5, 9.5), 'steel', 'd'); m.box(f, (7.5, 15.5, 2.5), (8.5, 15.7, 7), 'light', 'd', 'a'); m.box(f, (7.25, 7, 3), (8.75, 11, 9.5), 'steel', 'u')
    m.anim('work', 1.5, [(f, 'rot', [(0, 0, 0, 0), (.38, 0, 0, 0), (.5, 0, 90, 0), (.88, 0, 90, 0), (1.0, 0, -90, 0), (1.38, 0, -90, 0), (1.5, 0, 0, 0)], 'smooth')])
    m.save(particle='pale')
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
        self.anim('swing', 1.0, [(self.turn, 'rot', q(0, 1), 'linear'), (self.lower, 'rot', q(1, 0), 'linear'),
                                 (self.upper, 'rot', q(2, 0), 'linear'), (self.hand, 'rot', q(3, 0), 'linear')])
        self.save(**kw)
        facing_state(self.id)


def pad(m, w, s, drop):
    """Stem and square suction pad under the wrist at height w."""
    m.box(m.hand, (7, w - drop + .6, 7), (9, w + 1, 9), 'steel')
    m.box(m.hand, (8 - s, w - drop - .4, 8 - s), (8 + s, w - drop + 1.2, 8 + s), 'steel')


def burner_arm():
    """One heavy beam on a short post, its concrete counterweight never leaving it; a slit of fire in the block below."""
    m = Arm('burner_arm', 15, 4, 17, 5, lift=6, tuck=4, turn_y=9)
    for a, c, s in (((1, 0, 1), (15, 3, 15), ''), ((1, 6, 1), (15, 9, 15), '')): m.box(m.base, a, c, 'concrete', s, marks={'n': [(6, 1, 8, 2, 'signal')]} if a[1] == 0 else None)
    m.box(m.base, (3, 3, 3), (13, 6, 13), 'void', 'ud')
    fire = m.bone('fire', 'root')
    m.box(fire, (4, 4, 2.8), (12, 5, 3), 'light', 's', 'a'); m.box(fire, (4, 4, 13), (12, 5, 13.2), 'light', 'n', 'a')
    m.box(m.turn, (5.5, 9, 6), (10.5, 16.5, 10), 'steel')
    m.box(m.lower, (4, 13.5, 6.8), (5.5, 20.5, 9.2), 'steel'); m.box(m.lower, (10.5, 13.5, 6.8), (12, 20.5, 9.2), 'steel')
    y = 19
    m.box(m.upper, (6, y - 9, 7), (10, y + 18, 9), 'steel')
    m.box(m.upper, (4, y - 12, 4.5), (12, y - 5, 11.5), 'concrete')
    pad(m, y + 17, 3, 5)
    m.finish()


def swing_arm():
    """Two flat steel bars side by side on a concrete cube, a square pad."""
    m = Arm('swing_arm', 12, 10, 11, 5, turn_y=8)
    m.box(m.base, (2, 0, 2), (14, 8, 14), 'pale', marks={'n': [(5, 2, 7, 4, 'signal')]})
    m.box(m.turn, (6.5, 8, 5.5), (11, 14, 10.5), 'steel')
    e, w = 22, 33
    m.box(m.lower, (4.5, 10, 6.3), (6.5, e + 1.7, 9.7), 'steel')
    m.box(m.upper, (6.5, e - 1.7, 6.3), (8.5, w + 1.7, 9.7), 'steel')
    m.box(m.upper, (8.5, e, 7.5), (8.7, w, 8.5), 'light', 'w', 'a')
    pad(m, w, 3, 5)
    m.finish()


def long_arm():
    """The same bars doubled, twice as long, on a square pier, with a slab of counterweight on each side. Reaches two blocks."""
    m = Arm('long_arm', 18, 19, 20, 6, reach=32, lift=13, tuck=11, turn_y=14)
    m.box(m.base, (1, 0, 1), (15, 3, 15), 'concrete', marks={'n': [(6, 1, 8, 2, 'signal')]}); m.box(m.base, (4, 3, 4), (12, 14, 12), 'pale', 'd')
    m.box(m.turn, (6, 14, 5), (10, 20.5, 11), 'steel')
    e, w = 37, 57
    for x in (4, 10): m.box(m.lower, (x, 15.5, 6), (x + 2, e + 2, 10), 'steel')
    for x in (1.5, 12): m.box(m.lower, (x, 10, 4), (x + 2.5, 19, 12), 'concrete')
    m.box(m.upper, (6, e - 2, 6), (10, w + 2, 10), 'steel')
    for z in (5.8, 10): m.box(m.upper, (7.5, e + 1, z), (8.5, w, z + .2), 'light', 's' if z < 8 else 'n', 'a')
    pad(m, w, 4, 6)
    m.finish()


def quick_arm():
    """Thin bars, three white lines on a low plinth, a slit that looks out for the filtered item."""
    m = Arm('quick_arm', 9, 10, 12, 5, lift=7, tuck=5, turn_y=5)
    m.box(m.base, (1, 0, 1), (15, 5, 15), 'pale', marks={'n': [(5, 2, 7, 3, 'signal')], 'u': [(3, 0, 4, 14, 'line'), (6, 0, 8, 14, 'line'), (10, 0, 11, 14, 'line')]})
    m.box(m.turn, (6.5, 5, 5.5), (10, 11, 10.5), 'steel')
    e, w = 19, 31
    m.box(m.lower, (5, 7.5, 7), (6.5, e + 1, 9), 'steel')
    m.box(m.upper, (6.5, e - 1, 7), (8, w + 1, 9), 'steel')
    m.box(m.upper, (8, e, 7.5), (8.2, w, 8.5), 'light', 'w', 'a')
    pad(m, w, 2.5, 5)
    m.finish()


# ------------------------------------------------------------------------------------------------------- posts and pipes
WIRES = {'line_post': ((5.5, 44),), 'pylon': ((12.5, 53.5),)}  # pairs of hang points: px to either side of the middle, height


def line_post():
    """A thin fin with a square notch in its head; the wires hang in two steel eyes on either side of it."""
    m = Mk('line_post', (1, 3, 1))
    b, u = m.bone('root', baked=True), m.bone('upper', 'root')
    m.box(b, (1, 0, 6.5), (15, 32, 9.5), 'pale', 'u', edge='d'); m.box(u, (1, 32, 6.5), (15, 38, 9.5), 'pale', 'd', edge='')
    for x in (1, 11): m.box(u, (x, 38, 6.5), (x + 4, 48, 9.5), 'pale', 'd', edge='u')
    for x in (2.5, 13.5): m.box(u, (x - 1, 43, 6.2), (x + 1, 45, 9.8), 'steel')
    m.save(particle='pale'); facing_state('line_post')


def pylon():
    """A T: a square mast and one long beam. The wires hang from two steel lugs under the ends of the beam."""
    m = Mk('pylon', (1, 4, 1))
    b, u = m.bone('root', baked=True), m.bone('upper', 'root')
    m.box(b, (1, 0, 1), (15, 4, 15), 'concrete'); m.box(b, (4, 4, 4), (12, 32, 12), 'pale', 'ud', edge='d'); m.box(u, (4, 32, 4), (12, 56, 12), 'pale', 'ud', edge='')
    m.box(u, (-9, 56, 4), (25, 64, 12), 'pale')
    for x in (-4.5, 20.5): m.box(u, (x - 1.5, 53, 6.5), (x + 1.5, 56, 9.5), 'steel', 'u')
    m.save(particle='pale'); facing_state('pylon')


def pipes():
    """A square steel duct, eight pixels: a core, and one arm that the multipart blockstate turns to every side."""
    def arm(m, b, z0=0):
        m.box(b, (4, 4, z0), (12, 12, z0 + 4), 'steel', 'ns')
        for z in (z0,) if z0 == 0 else (z0 + 3.5,): m.box(b, (3.5, 3.5, z), (12.5, 12.5, z + .5), 'steel')

    c = Mk('pipe_core'); c.box(c.bone('root', baked=True), (4, 4, 4), (12, 12, 12), 'steel'); c.save(particle='steel', item=False)
    a = Mk('pipe_arm_north'); arm(a, a.bone('root', baked=True)); a.save(particle='steel', item=False)
    i = Mk('pipe'); b = i.bone('root', baked=True); i.box(b, (4, 4, 4), (12, 12, 12), 'steel', 'ns'); arm(i, b); arm(i, b, 12); i.save_item(particle=tex('steel'))
    write_json('blockstates/pipe.json', {'multipart': [{'apply': variant('pipe_core')}] + [
        {'when': {d: 'true'}, 'apply': variant('pipe_arm_north', y, x)}
        for d, y, x in (('north', 0, 0), ('east', 90, 0), ('south', 180, 0), ('west', 270, 0), ('up', 0, 270), ('down', 0, 90))]})


def tank():
    """A hollow cube with one tall slit in each side that shows the level. Bone `fluid` is a one pixel layer on the floor
    inside (pivot y 5): scale y by 0..38 and tint it."""
    m = Mk('tank', (3, 3, 3))
    b, u, f = m.bone('root', baked=True), m.bone('upper', 'root'), m.bone('fluid', 'root', (8, 5, 8))
    for bone, y0, y1, e in ((b, 0, 32, 'd'), (u, 32, 43, '')):
        s = 'ud'
        for z in (-16, 27):
            for x in (-16, 12): m.box(bone, (x, y0, z), (x + 20, y1, z + 5), 'pale', s, edge=e)
        for x in (-16, 27):
            for z in (-11, 12): m.box(bone, (x, y0, z), (x + 5, y1, z + 15), 'pale', s + ('n' if z < 0 else 's'), edge=e)
    for a, c, s in (((4, 0, -16), (12, 5, -11), 'we'), ((4, 0, 27), (12, 5, 32), 'we'), ((-16, 0, 4), (-11, 5, 12), 'ns'), ((27, 0, 4), (32, 5, 12), 'ns')):
        m.box(b, a, c, 'pale', s, marks={'n': [(2, 1, 6, 3, 'signal')]} if a == (4, 0, -16) else None)
    m.box(b, (-11, 5, -11), (27, 5, 27), {'u': 'void'}, 'dnswe')
    m.box(u, (-16, 43, -16), (32, 48, 32), {'side': 'pale', 'u': 'pale_top', 'd': 'void'}, edge='u')
    m.box(f, (-10.9, 5, -10.9), (26.9, 6, 26.9), 'fluid', 'd')
    f.elements.clear()  # the item shows an empty tank
    m.save(particle='pale'); facing_state('tank')


# ------------------------------------------------------------------------------------------------------------ plain blocks
def blocks():
    for id, side, top in (('bulwark', 'cast', 'cast'), ('felt_panel', 'felt', 'felt_top')):
        m = Mk(id)
        m.box(m.bone('root', baked=True), (0, 0, 0), (16, 16, 16), {'side': side, 'u': top, 'd': top})
        m.save(block_model=False, item=False)
        t = lambda n: f'clamorworks:block/{tex(n)}'
        write_json(f'models/block/{id}.json', {'parent': 'block/cube_bottom_top', 'textures': {'side': t(side), 'top': t(top), 'bottom': t(top)}})
        write_json(f'models/item/{id}.json', {'parent': f'clamorworks:block/{id}'})
        write_json(f'blockstates/{id}.json', {'variants': {'': variant(id)}})
    write_json('models/block/filler.json', {'textures': {'particle': f'clamorworks:block/{tex("pale")}'}})
    write_json('blockstates/filler.json', {'variants': {'': variant('filler')}})


def build():
    surfaces()
    belts()
    dives_and_dividers()
    burner_arm(); swing_arm(); long_arm(); quick_arm()
    line_post(); pylon(); pipes(); tank()
    blocks()
