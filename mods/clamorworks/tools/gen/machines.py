"""The sixteen machines. Each is an organ-works cousin: walnut plinth, cream enamel, brass edging, one signature moving part."""
import math
from artkit import *


class Machine(Mk):
    """r: footprint radius, h: height in blocks. self.b is the baked body."""

    def __init__(self, id, r, h):
        super().__init__(id, (2 * r + 1, h, 2 * r + 1))
        self.lo, self.hi = -16 * r, 16 + 16 * r
        self.b = self.bone('root', baked=True)

    def plinth(self, h=3, top='walnut_planks', inset=0, tex='walnut_trim'):
        a, b = self.lo + inset, self.hi - inset
        self.box(self.b, (a, 0, a), (b, h, b), {'side': tex, 'u': top, 'd': 'walnut_planks'})

    def panel(self, a, b, tex='enamel_brass', top='brass', skip='d'):
        self.box(self.b, a, b, {'side': tex, 'u': top, 'd': tex}, skip)

    def dial(self, x, y, z, w=5, face='n', d=1, tex='gauge', bone=None, ring='brass'):
        """A round gauge in a short brass can standing out of a wall; (x, y) is its lower left corner on the north wall at z."""
        bone = bone or self.b
        if face == 'n': self.box(bone, (x, y, z - d), (x + w, y + w, z), {'n': tex, 'all': ring}, 's')
        elif face == 's': self.box(bone, (x, y, z), (x + w, y + w, z + d), {'s': tex, 'all': ring}, 'n')
        elif face == 'w': self.box(bone, (z - d, y, x), (z, y + w, x + w), {'w': tex, 'all': ring}, 'e')
        elif face == 'e': self.box(bone, (z, y, x), (z + d, y + w, x + w), {'e': tex, 'all': ring}, 'w')

    def light(self, x, y, z, bone=None, tex='lamp', s=3, h=4):
        """A small lantern: brass foot and cap round warm glass; (x, y, z) is its lowest corner."""
        bone = bone or self.b
        self.box(bone, (x, y, z), (x + s, y + 1, z + s), 'brass', 'u')
        self.box(bone, (x + .4, y + 1, z + .4), (x + s - .4, y + h - 1, z + s - .4), tex, 'ud', 'a')
        self.box(bone, (x, y + h - 1, z), (x + s, y + h, z + s), 'brass')

    def done(self, item=True, **kw):
        self.save(item=item, **kw)
        facing_state(self.id)


def smooth_(p, a, b):
    k = max(0, min(1, (p - a) / (b - a)))
    return k * k * (3 - 2 * k)


def spin(t0, t1, deg, axis=1, n=1):
    """Keys for a steady turn."""
    k = [0, 0, 0]
    k[axis] = deg
    return [(t0, 0, 0, 0), (t1, *k)]


def loop(f, length, n=16, axis=None):
    """Samples f(phase 0..1) into n+1 keys; f gives a number (put on `axis`) or a triple."""
    out = []
    for i in range(n + 1):
        v = f(i / n % 1.0)
        v = v if axis is None else tuple(v if k == axis else 0 for k in range(3))
        out.append((round(i * length / n, 4), *[round(k, 3) for k in v]))
    return out


# ------------------------------------------------------------------------------------------------------- drills
def burner_drill():
    """A hand-press screw between two organ-brass posts, a fly-ball governor whirling on the yoke, a firebox behind."""
    m = Machine('burner_drill', 0, 2)
    b = m.b
    side = {'side': 'walnut_trim', 'u': 'walnut', 'd': 'walnut'}
    m.box(b, (0, 0, 0), (16, 3, 4), side); m.box(b, (0, 0, 12), (16, 3, 16), side)
    m.box(b, (0, 0, 4), (4, 3, 12), side, 'ns'); m.box(b, (12, 0, 4), (16, 3, 12), side, 'ns')
    m.face(b, 'u', (4, .2, 4), (12, .2, 12), tex('dark'), (0, 0, 8, 8))
    # firebox with a glowing grate to the back and both flanks
    m.box(b, (2, 3, 11), (14, 13, 15.5), {'side': 'enamel_brass', 'u': 'brass~'}, 'd')
    m.box(b, (4, 5, 15.5), (12, 10, 16), {'s': 'ember', 'all': 'brass'}, 'n', 's')
    m.box(b, (1.6, 5, 12), (2, 9, 14.5), {'w': 'ember'}, 'nsud', 'w'); m.box(b, (14, 5, 12), (14.4, 9, 14.5), {'e': 'ember'}, 'nsud', 'e')
    m.box(b, (9.5, 13, 12), (12.5, 24, 15), 'copper_v', 'ud'); m.box(b, (8.9, 24, 11.4), (13.1, 25.5, 15.6), 'brass')
    m.face(b, 'u', (9.9, 25.6, 12.4), (12.1, 25.6, 14.6), tex('dark'), (0, 0, 3, 3))
    for x in (.5, 12.5):
        m.box(b, (x, 3, 6.5), (x + 3, 18, 9.5), 'organ', 'ud'); m.box(b, (x - .4, 3, 6.1), (x + 3.4, 5, 9.9), 'brass', 'd')
    m.box(b, (0, 18, 4.5), (16, 22.5, 11.4), {'side': 'enamel_rivet', 'u': 'brass~', 'd': 'walnut'})
    m.dial(5.5, 18, 4.5, 5, d=.7)
    sc = m.bone('screw', 'root', (8, 6, 8))
    m.drum(sc, (8, 12.5, 8), 'y', 1.4, 13, 'steel_v', 'steel', skip='fb')
    for k in range(9): m.box(sc, (5, 6.2 + k * 1.35, 7), (11, 7 + k * 1.35, 9), 'brass', rot=('y', -k * 40), org=(8, 7, 8))
    m.drum(sc, (8, 5, 8), 'y', 2.7, 2, 'steel', 'steel'); m.drum(sc, (8, 3.2, 8), 'y', 1.6, 1.6, 'steel', 'steel', skip='b')
    gov = m.bone('governor', 'root', (8, 22.5, 8))
    m.drum(gov, (8, 23.2, 8), 'y', 2.2, 1.4, 'brass', 'brass', skip='f'); m.box(gov, (7.3, 23.9, 7.3), (8.7, 31, 8.7), 'steel_v', 'ud')
    m.drum(gov, (8, 31, 8), 'y', 1.6, 1.4, 'copper', 'copper')
    balls = []
    for i, s in enumerate((-1, 1)):
        arm = m.bone(f'ball{i}', 'governor', (8, 30.5, 8), (0, 0, 38 * s))
        m.box(arm, (7.6, 24.5, 7.6), (8.4, 30.5, 8.4), 'brass', 'ud')
        m.box(arm, (6.4, 21.9, 6.4), (9.6, 25.1, 9.6), 'brass~')
        balls.append((arm, 'rot', loop(lambda p, s=s: s * (8 + 7 * math.sin(p * math.tau)), 2, 12, 2), 'linear'))
    m.anim('work', 2.0, [(sc, 'rot', spin(0, 2, 720), 'linear'), (sc, 'pos', loop(lambda p: -1.2 + 1.2 * math.cos(p * math.tau), 2, 16, 1), 'linear'),
                         (gov, 'rot', spin(0, 2, -1080), 'linear')] + balls)
    m.done()


def bore():
    """A carillon tripod over a fluted auger; the brass-knobbed collar above the auger runs the other way."""
    m = Machine('bore', 1, 3)
    b = m.b
    side = {'side': 'walnut_trim', 'u': 'walnut_planks', 'd': 'walnut_planks'}
    m.box(b, (-16, 0, -16), (32, 4, -1), side); m.box(b, (-16, 0, 17), (32, 4, 32), side)
    m.box(b, (-16, 0, -1), (-1, 4, 17), side, 'ns'); m.box(b, (17, 0, -1), (32, 4, 17), side, 'ns')
    for a, c, s in (((-3, 4, -3), (19, 6, 0), ''), ((-3, 4, 16), (19, 6, 19), ''), ((-3, 4, 0), (0, 6, 16), 'ns'), ((16, 4, 0), (19, 6, 16), 'ns')):
        m.box(b, a, c, {'side': 'brass_edge', 'u': 'brass_rivet'}, s + 'd')
    m.face(b, 'u', (-1, .3, -1), (17, .3, 17), tex('dark'), (0, 0, 16, 16))
    # wind chest at the back with its shutters, a dial and a belt shaft
    m.panel((-9, 4, 21), (25, 18, 31), 'enamel_rivet', 'walnut_planks')
    m.box(b, (-10, 18, 20), (26, 20, 32), {'side': 'brass_edge', 'u': 'walnut_planks', 'd': 'brass'})
    m.dial(-6, 7, 31, 8, 's', .8); m.box(b, (7, 7, 31), (21, 15, 31.5), 'brass_grille', 'n')
    m.dial(-7, 8, 21, 6, 'n', .8); m.box(b, (15, 8, 20.4), (23, 14, 21), 'brass_grille', 's')
    for x in (-14, 27): m.light(x, 4, 27)
    for x, r, y in ((-4, 2.5, 32), (1.5, 2, 28), (20, 2.5, 30), (14.5, 2, 26)):  # wind pipes
        m.round(b, (x, 27), r, 20, y, {'side': 'organ_mouth', 'u': 'dark'}, 1, skip='d')
    # tripod
    for i, (x, z, yaw) in enumerate(((-8, -8, 225), (24, -8, 135), (8, 30.5, 0))):
        leg = m.bone(f'leg{i}', 'root', (x, 4, z), (-24.5, yaw, 0))
        m.box(leg, (x - 2, 3, z - 2), (x + 2, 46, z + 2), 'walnut', 'ud')
        m.box(leg, (x - 3, 2.5, z - 3), (x + 3, 7, z + 3), 'brass_rivet')
        m.box(leg, (x - 2.6, 27, z - 2.6), (x + 2.6, 30, z + 2.6), 'brass')
    top = m.bone('crown', 'root')
    m.round(top, (8, 8), 8, 39, 41, 'brass_edge', 2, top='brass'); m.round(top, (8, 8), 7, 41, 45, 'enamel_brass', 2, skip='d', top='brass')
    m.round(top, (8, 8), 4, 45, 48, {'side': 'brass', 'u': 'brass'}, 1, skip='d')
    bit = m.bone('bit', 'root', (8, 6, 8))
    m.drum(bit, (8, 23, 8), 'y', 2.2, 34, 'steel_v', 'steel', skip='fb')
    for k in range(11): m.box(bit, (.4, 6.5 + k * 1.8, 6.2), (15.6, 7.9 + k * 1.8, 9.8), 'brass', rot=('y', -k * 22), org=(8, 7, 8))
    for k, r in enumerate((5.6, 4, 2.4)): m.drum(bit, (8, 5.4 - 1.8 * k, 8), 'y', r, 1.8, 'steel', 'steel', skip='b' if k else '')
    ring = m.bone('collar', 'root', (8, 30, 8))
    m.ring(ring, (8, 30.5, 8), 'y', 7, 2, 4, {'out': 'teal', 'side': 'teal'}, 8)
    m.spokes(ring, (8, 30.5, 8), 'y', 1.5, 5.5, 2, 1.6, 'copper', 4)
    m.spokes(ring, (8, 30.5, 8), 'y', 6.9, 8.8, 2.4, 2.4, 'brass', 8)
    bells = []
    for k in range(3):
        an = 60 + 120 * k
        x, z = 8 + 11.5 * math.sin(math.radians(an)), 8 + 11.5 * math.cos(math.radians(an))
        bl = m.bone(f'bell{k}', 'crown', (x, 40.5, z), (0, an, 0))
        m.box(bl, (x - .5, 38, z - 5), (x + .5, 40, z + .5), 'iron_h', 's'); m.box(bl, (x - .5, 36.5, z - .5), (x + .5, 38, z + .5), 'iron', 'ud')
        m.drum(bl, (x, 35.5, z), 'y', 1.4, 2, 'brass', 'brass', skip='f'); m.drum(bl, (x, 33.7, z), 'y', 2.2, 1.6, 'brass', 'brass')
        bells.append((bl, 'rot', loop(lambda p, k=k: 7 * math.sin((p * 2 + k / 3) * math.tau), 2, 16, 2), 'linear'))
    m.anim('work', 2.0, [(bit, 'rot', spin(0, 2, 720), 'linear'), (bit, 'pos', loop(lambda p: -1.5 + 1.5 * math.cos(p * 2 * math.tau), 2, 16, 1), 'linear'),
                         (ring, 'rot', spin(0, 2, -360), 'linear')] + bells)
    m.done()


# ------------------------------------------------------------------------------------------------------- kilns
def stone_kiln():
    """A brick beehive with a hat of leather bellows that breathes, and a fire that swells with it."""
    m = Machine('stone_kiln', 0, 2)
    b = m.b
    m.box(b, (0, 0, 0), (16, 2, 16), {'side': 'brick', 'u': 'brick', 'd': 'brick'})
    m.round(b, (8, 8.4), 7.4, 2, 9, 'brick', 2, skip='d')
    m.round(b, (8, 8.4), 7.8, 9, 10, 'brass', 2.2)
    m.round(b, (8, 8.5), 6.5, 10, 13, 'brick', 2, skip='d'); m.round(b, (8, 8.5), 5, 13, 15.5, 'brick', 2, skip='d')
    m.round(b, (8, 8.5), 3.4, 15.5, 17.5, 'brass', 1, skip='d')
    # arched mouth
    m.box(b, (3, 2, .2), (5, 9, 2), 'enamel'); m.box(b, (11, 2, .2), (13, 9, 2), 'enamel'); m.box(b, (4, 9, .2), (12, 11, 2.2), 'enamel_brass')
    m.face(b, 'n', (5, 2, .9), (11, 9, .9), tex('coals', 6, 7), (0, 9, 6, 16), glow=True)
    m.box(b, (4, 2, -.0), (12, 3, .9), 'brass', 's')
    for x in (6.3, 8.9): m.box(b, (x, 3, .3), (x + .8, 9, .8), 'iron_v', 'sud')
    m.box(b, (12.5, 2, 12.5), (15.5, 29, 15.5), 'copper_v', 'ud'); m.box(b, (12, 29, 12), (16, 31, 16), 'brass')
    m.face(b, 'u', (12.8, 31.1, 12.8), (15.2, 31.1, 15.2), tex('dark'), (0, 0, 3, 3))
    for y in (11, 22): m.box(b, (12.2, y, 12.2), (15.8, y + 1, 15.8), 'brass')
    bel = m.bone('bellows', 'root', (8, 17.5, 8.5))
    for k in range(3):
        y = 17.5 + k * 3
        m.drum(bel, (8, y + .75, 8.5), 'y', 4.2, 1.5, 'leather~', 'leather~', skip='fb'); m.drum(bel, (8, y + 2.25, 8.5), 'y', 5.6, 1.5, 'leather', 'leather~')
    lid = m.bone('lid', 'root', (8, 26.5, 8.5))
    m.drum(lid, (8, 27.2, 8.5), 'y', 5.8, 1.4, 'walnut', 'walnut_planks'); m.drum(lid, (8, 28.5, 8.5), 'y', 2, 1.2, 'brass', 'brass', skip='f')
    m.ring(lid, (8, 30, 8.5), 'z', 1.5, .8, .8, 'brass', 8)
    fire = m.bone('fire', 'root', (8, 3, 1))
    for x, h in ((5.3, 3), (7.1, 4.4), (9.2, 3.4)): m.box(fire, (x, 3, .55), (x + 1.4, 3 + h, .85), 'lamp', 'sud', 'a')
    squeeze = lambda p: .5 - .5 * math.cos(p * math.tau)
    m.anim('work', 2.4, [(bel, 'scale', loop(lambda p: (1, 1 - .42 * squeeze(p), 1), 2.4, 16), 'linear'),
                         (lid, 'pos', loop(lambda p: -9 * .42 * squeeze(p), 2.4, 16, 1), 'linear'),
                         (fire, 'scale', loop(lambda p: (1, .8 + .45 * squeeze((p + .9) % 1) + .1 * math.sin(p * 5 * math.tau), 1), 2.4, 20), 'linear')])
    m.done()


def arc_kiln():
    """A ribbed glass dome on an enamel drum; ingots ride a turning tray while a lilac arc jumps from coil to coil."""
    m = Machine('arc_kiln', 1, 2)
    b = m.b
    m.plinth(3)
    m.round(b, (8, 8), 21, 3, 9, 'enamel_rivet', (4, 10), skip='d', top='brass')
    m.round(b, (8, 8), 22, 9, 10.5, 'brass_edge', (4, 10.3), top='walnut_planks')
    m.round(b, (8, 8), 19, 10.5, 12, 'brass', (4, 9), skip='d', top='dark')
    m.box(b, (-3, 3, -15.5), (19, 8, -13), {'side': 'enamel_brass', 'u': 'keys'}, 'ds')  # front desk
    m.dial(5, 3.2, -15.5, 5, d=.4)
    for x in (-1.5, 14.5): m.box(b, (x, 4, -15.9), (x + 3, 7, -15.5), {'n': 'volt', 'all': 'brass'}, 's', 'n')
    for x in (-12, 28):  # cable drums in the back corners
        m.round(b, (x, 28), 3, 3, 12, 'coil', 1, skip='d'); m.round(b, (x, 28), 3.6, 12, 13.2, 'brass', 1)
    for x in (-2, 18):   # coil posts
        for z in (-2, 18): m.round(b, (x, z), 2, 12, 17, 'coil', .7, skip='ud'); m.round(b, (x, z), 2.5, 17, 19, 'copper', .8)
    dome = m.bone('dome', 'root')
    m.ring(dome, (8, 12.5, 8), 'y', 18.4, 1.6, 1, 'brass', 12, skip='i')
    m.lathe(dome, (8, 8), [(17.6, 12.9), (17, 19.5), (13, 26), (5, 29.5)], 'glass', 12, rib='brass', rib_w=1.2)
    m.drum(dome, (8, 29.6, 8), 'y', 5.6, 1.4, 'brass', 'brass'); m.drum(dome, (8, 31.1, 8), 'y', 2.6, 1.6, 'copper', 'copper', skip='f')
    m.drum(dome, (8, 25.5, 8), 'y', 1.2, 7, 'coil', 'copper', skip='fb'); m.drum(dome, (8, 21.5, 8), 'y', 2.2, 2.4, 'copper', 'copper')
    tray = m.bone('tray', 'root', (8, 12, 8))
    m.drum(tray, (8, 12.9, 8), 'y', 7.9, 1.6, 'brass_gear', 'brass', 8, skip='f')
    for k in range(4): m.box(tray, (6.4, 13.7, 2.2), (9.6, 15.3, 4.6), 'coals', 'd', 'a', rot=('y', 90 * k), org=(8, 12, 8))
    arc = m.bone('arc', 'root', (8, 21, 8))
    path = [(1.5, 21.5), (4, 23), (6, 19.8), (8.5, 21.8), (10.5, 18.2), (12.6, 19.2)]
    for i, ((r0, y0), (r1, y1)) in enumerate(zip(path, path[1:])):
        l, r, y, t = math.hypot(r1 - r0, y1 - y0) / 2, (r0 + r1) / 2, (y0 + y1) / 2, .8 - .07 * i
        m.box(arc, (8 - t, y - t, 8 + r - l - .2), (8 + t, y + t, 8 + r + l + .2), 'volt', 'ns', 'a', rot=('x', -math.degrees(math.atan2(y1 - y0, r1 - r0))))
    keys = []
    for i, a in enumerate((45, 225, 135, 315)): keys += [(round(i * .5, 3), 0, a, 0), (round(i * .5 + .499, 3), 0, a, 0)]
    m.anim('work', 2.0, [(tray, 'rot', spin(0, 2, 180), 'linear'), (arc, 'rot', keys + [(2, 0, 45, 0)], 'linear'),
                         (arc, 'scale', [(round(i * .0625, 4), *((1, 1, 1) if i % 8 and i % 8 != 5 else (.3, .05, .6))) for i in range(33)], 'linear')])
    m.anim('idle', 1.0, [(arc, 'scale', [(0, 0, 0, 0), (1, 0, 0, 0)], 'linear')])
    m.done(cutout=True)


# ------------------------------------------------------------------------------------------------------- fabricators
def press_keys(length, stroke, t0, t1, t2, t3, n=40):
    """Platen travel: falls between t0 and t1, dwells to t2, is up again at t3 (all as a share of the loop)."""
    return loop(lambda p: -stroke * smooth_(p, t0, t1) ** 2 * (1 - smooth_(p, t2, t3)), length, n, 1)


def bench_fabricator():
    """A walnut hand press: lever and weight on the crown, a type-wheel on one side, a feeding arm on the other."""
    m = Machine('bench_fabricator', 1, 2)
    b = m.b
    m.plinth(3)
    m.panel((-13, 3, -11), (29, 11, 28), 'enamel_rivet', skip='ud')
    m.box(b, (-15, 11, -13), (31, 13, 30), {'side': 'walnut', 'u': 'walnut_planks', 'd': 'walnut'})
    m.box(b, (-3, 13, -2), (19, 15, 18), {'side': 'brass_edge', 'u': 'iron'}, 'd')
    m.box(b, (1, 15, 2), (15, 16, 14), {'side': 'copper', 'u': 'type'}, 'd')
    for x in (-10, 21):
        m.box(b, (x, 13, 5), (x + 5, 24, 11), 'walnut', 'ud'); m.box(b, (x - .5, 13, 4.5), (x + 5.5, 15, 11.5), 'brass', 'd')
    m.box(b, (-12, 24, 3), (28, 27.5, 13), {'side': 'enamel_rivet', 'u': 'walnut_planks', 'd': 'walnut'})
    m.box(b, (6, 27.5, 6), (10, 29, 10), 'brass', 'd')
    for x in (1, 10):
        m.box(b, (x, 4.5, -12), (x + 7, 9.5, -11), 'walnut', 's'); m.box(b, (x + 2.5, 6.5, -12.6), (x + 4.5, 7.5, -12), 'brass', 's')
    m.dial(-9, 4, -11, 6, d=.8); m.dial(20, 4, -11, 6, d=.8)
    m.light(26, 13, -11)
    m.box(b, (-13, 13, -10), (-7, 14.5, -2), {'side': 'walnut', 'u': 'copper'}, 'd')  # tray of blanks
    pl = m.bone('platen', 'root', (8, 20, 8))
    m.box(pl, (-4, 20, 0), (20, 22.5, 16), {'side': 'iron', 'u': 'iron', 'd': 'type'})
    m.drum(pl, (8, 24, 8), 'y', 2, 3, 'steel_v', 'steel', skip='fb')
    for x in (-4.4, 19.4): m.box(pl, (x, 20.5, 5.5), (x + 1, 22, 10.5), 'brass', 'e' if x < 0 else 'w')
    lev = m.bone('lever', 'root', (8, 29.5, 8), (0, 0, 2.5))
    m.box(lev, (-9, 28.8, 7.2), (25, 30.2, 8.8), 'brass'); m.box(lev, (-13, 27.9, 6), (-9, 31.1, 10), 'iron_h'); m.box(lev, (25, 28.3, 6.7), (28, 30.7, 9.3), 'copper')
    w = m.bone('wheel', 'root', (29.3, 21, 8))
    m.ring(w, (29.3, 21, 8), 'x', 8, 2.2, 3, {'out': 'type', 'side': 'brass', 'in': 'brass'}, 12); m.spokes(w, (29.3, 21, 8), 'x', 1, 6, 1.6, 1.2, 'enamel', 6, 'ud')
    m.drum(w, (29.2, 21, 8), 'x', 1.8, 4.5, 'brass', 'brass')
    arm = m.bone('feeder', 'root', (-10, 17, -6))
    m.box(arm, (-11, 14.5, -7), (-9, 19, -5), 'brass', 'd'); m.box(arm, (-10.5, 17.4, -5), (-9.5, 18.4, 9), 'brass'); m.drum(arm, (-10, 16.6, 8), 'y', 1.6, 1.6, 'leather', 'leather')
    m.box(arm, (-10.5, 17.2, -9.5), (-9.5, 18.8, -7), 'iron', 's')
    fall = press_keys(3, 4, .44, .52, .58, .74)
    m.anim('work', 3.0, [
        (w, 'rot', [(0, 0, 0, 0), (1.25, 405, 0, 0), (1.6, 360, 0, 0), (3, 360, 0, 0)], 'smooth'),
        (pl, 'pos', fall, 'linear'), (lev, 'rot', [(t, 0, 0, 1.3 * y) for t, _, y, _ in fall], 'linear'),
        (arm, 'rot', [(0, 0, -25, 0), (.35, 0, -25, 0), (.8, 0, 62, 0), (1.0, 0, 62, 0), (1.3, 0, -25, 0), (3, 0, -25, 0)], 'smooth')])
    m.done()


def line_fabricator():
    """Verdigris frame, two type-wheels geared against each other, a card web off a roll at the back, two feeding arms."""
    m = Machine('line_fabricator', 1, 2)
    b = m.b
    m.plinth(3)
    m.panel((-14, 3, -13), (30, 12, 29), 'teal_panel', skip='ud')
    for x in (-15, 27):
        for z in (-14, 26): m.box(b, (x, 3, z), (x + 4, 12, z + 4), 'enamel_brass', 'ud')
    m.box(b, (-16, 12, -15), (32, 14, 31), {'side': 'brass_edge', 'u': 'walnut_planks', 'd': 'walnut'})
    m.box(b, (-4, 14, -4), (20, 16, 20), {'side': 'brass_edge', 'u': 'iron'}, 'd')
    for x in (-8, 21):
        for z in (-4, 17): m.box(b, (x, 14, z), (x + 3, 26, z + 3), 'teal_v', 'ud'); m.box(b, (x - .5, 14, z - .5), (x + 3.5, 15.5, z + 3.5), 'brass', 'd')
    m.box(b, (-10, 26, -6), (26, 29, 22), {'side': 'enamel_rivet', 'u': 'teal~', 'd': 'teal'})
    m.box(b, (-5, 29, 1), (21, 31.6, 7), {'w': 'copper', 'e': 'copper', 'all': 'copper_h'}, 'd'); m.box(b, (-5, 29, 9.5), (21, 31.2, 15), {'w': 'copper', 'e': 'copper', 'all': 'copper_h'}, 'd')
    for x in (-1, 14): m.box(b, (x, 29, .6), (x + 3, 32, 15.4), 'brass', 'd')
    m.box(b, (0, 4, -13.6), (16, 11, -13), {'n': 'brass_grille', 'all': 'brass'}, 's')
    m.dial(-8, 4.5, -13, 6, d=.8); m.dial(18, 4.5, -13, 6, d=.8)
    for x in (-15, 28): m.light(x, 14, -14)
    for x in (-6.5, 20.5): m.box(b, (x, 14, 25), (x + 2, 22, 29), 'walnut', 'd')
    m.box(b, (-1.5, 15.9, 17.5), (17.5, 16.3, 29), 'card', 'd')  # the web
    pl = m.bone('platen', 'root', (8, 21, 8))
    m.box(pl, (-4, 20.5, -3), (20, 23, 17), {'side': 'brass_edge', 'u': 'iron', 'd': 'type'})
    for x in (1, 15): m.drum(pl, (x, 25, 7), 'y', 1.6, 4, 'steel_v', 'steel', skip='fb')
    w = []
    for i, x in enumerate((-13, 29)):
        k = m.bone(f'wheel{i}', 'root', (x, 22, 8)); w.append(k)
        m.ring(k, (x, 22, 8), 'x', 7.5, 2, 3.6, {'out': 'type', 'side': 'copper', 'in': 'brass'}, 12); m.spokes(k, (x, 22, 8), 'x', 1, 5.5, 1.8, 1.4, 'teal', 4, 'ud')
        m.drum(k, (x + (1.4 if i == 0 else -1.4), 22, 8), 'x', 1.6, 6.4, 'brass', 'brass')
    roll = m.bone('roll', 'root', (8, 20, 27))
    m.drum(roll, (8, 20, 27), 'x', 4, 20, 'card', 'paper'); m.drum(roll, (8, 20, 27), 'x', 1, 25, 'brass', 'brass')
    arms = []
    for i, x in enumerate((-9, 25)):
        a = m.bone(f'feeder{i}', 'root', (x, 18, -10)); s = 1 if i == 0 else -1; arms.append((a, s))
        m.drum(a, (x, 16.5, -10), 'y', 1.6, 5, 'brass', 'brass', skip='f'); m.box(a, (x - .6, 18, -9), (x + .6, 19.2, 5), 'teal', 'n'); m.box(a, (x - 1.5, 16.2, 3), (x + 1.5, 18, 6), 'leather')
    fall = press_keys(2.4, 4, .4, .47, .54, .68)
    feed = lambda s: [(0, 0, 0, 0), (.15, 0, 0, 0), (.5, 0, s * 52, 0), (.66, 0, s * 52, 0), (.92, 0, 0, 0), (2.4, 0, 0, 0)]
    m.anim('work', 2.4, [(w[0], 'rot', [(0, 0, 0, 0), (1, 540, 0, 0), (1.6, 540, 0, 0), (2.4, 720, 0, 0)], 'smooth'), (w[1], 'rot', [(0, 0, 0, 0), (1, -540, 0, 0), (1.6, -540, 0, 0), (2.4, -720, 0, 0)], 'smooth'),
                         (pl, 'pos', fall, 'linear'), (roll, 'rot', [(0, 0, 0, 0), (1.5, 0, 0, 0), (2.2, -90, 0, 0), (2.4, -90, 0, 0)], 'smooth')]
           + [(a, 'rot', feed(s), 'smooth') for a, s in arms])
    m.done()


def prime_fabricator():
    """A round plum tower: a great ring of type circles the platen between four organ columns, pipes stand behind."""
    m = Machine('prime_fabricator', 1, 2)
    b = m.b
    m.plinth(3)
    m.round(b, (8, 8), 22, 3, 11, 'plum_brass', (4, 10), skip='d', top='walnut_planks')
    m.round(b, (8, 8), 23, 11, 13, 'brass_edge', (4, 10.3), top='walnut_planks')
    m.round(b, (8, 8), 9, 13, 15, 'brass', (2, 5), skip='d', top='iron'); m.round(b, (8, 8), 5, 15, 15.6, 'volt', 1.6, skip='d', glow='a')
    for x, z in ((8, -10.5), (8, 26.5), (-10.5, 8), (26.5, 8)):
        m.round(b, (x, z), 2, 13, 26, 'organ', .7, skip='ud'); m.round(b, (x, z), 2.6, 13, 14.5, 'brass', .8, skip='d')
    m.box(b, (-13, 26, 5.5), (29, 28.5, 10.5), {'side': 'enamel_brass', 'u': 'plum', 'd': 'plum'})  # cross beams
    m.box(b, (5.5, 26, -13), (10.5, 28.5, 5.5), {'side': 'enamel_brass', 'u': 'plum', 'd': 'plum'}, 's'); m.box(b, (5.5, 26, 10.5), (10.5, 28.5, 29), {'side': 'enamel_brass', 'u': 'plum', 'd': 'plum'}, 'n')
    m.round(b, (8, 8), 10, 25, 29.5, {'side': 'plum_brass', 'd': 'plum'}, (2, 5), top='brass')
    m.round(b, (8, 8), 7, 29.5, 30.5, 'brass_edge', (1, 4), skip='d', top='brass'); m.round(b, (8, 8), 4, 30.5, 32, 'volt', 1.5, skip='d', glow='a')
    for x, r, y in ((-11, 1.8, 24), (-6, 2, 28), (-.5, 2.4, 32), (16.5, 2.4, 32), (22, 2, 28), (27, 1.8, 24)):
        m.round(b, (x, 28.8), r, 13, y, {'side': 'organ_mouth', 'u': 'dark'}, .7, skip='d')
    m.box(b, (-13, 19, 29), (29, 21, 31), {'side': 'plum_brass', 'all': 'brass'})
    m.dial(4.5, 3.6, -14, 7, d=.8)
    for x in (-5, 17): m.box(b, (x, 5, -14.6), (x + 4, 9, -14), {'n': 'volt', 'all': 'brass'}, 's', 'n')
    w = m.bone('wheel', 'root', (8, 20, 8))
    m.ring(w, (8, 20, 8), 'y', 15.4, 2.4, 4.4, {'out': 'type', 'side': 'brass', 'in': 'plum'}, 16); m.spokes(w, (8, 20, 8), 'y', 9, 13.2, 1.4, 1.2, 'brass', 8, 'ns'); m.ring(w, (8, 20, 8), 'y', 9.2, 1, 1.6, 'plum', 8)
    pl = m.bone('platen', 'root', (8, 21, 8))
    m.drum(pl, (8, 21.5, 8), 'y', 7.6, 2.4, 'brass_gear', 'iron', 8); m.drum(pl, (8, 24.5, 8), 'y', 2.4, 4.4, 'steel_v', 'steel', skip='fb')
    for k in range(4): m.box(pl, (7.2, 22.7, 8 + 4.4), (8.8, 26, 8 + 6), 'brass', 'ud', rot=('y', 90 * k), org=(8, 20, 8))
    arms = []
    for i, (x, z, a0) in enumerate(((-10, -10, 20), (26, -10, -20))):
        a = m.bone(f'feeder{i}', 'root', (x, 15, z), (0, a0, 0)); arms.append(a)
        m.drum(a, (x, 14.5, z), 'y', 1.8, 3, 'brass', 'brass', skip='f'); m.box(a, (x - .7, 15.9, z), (x + .7, 17.1, z + 14), 'plum', 'n'); m.drum(a, (x, 16, z + 14), 'y', 1.7, 2, 'leather', 'volt', glow='')
    f1 = press_keys(2, 5, .3, .38, .44, .56)
    m.anim('work', 2.0, [(w, 'rot', [(0, 0, 0, 0), (.6, 0, 90, 0), (1, 0, 90, 0), (1.6, 0, 180, 0), (2, 0, 180, 0)], 'smooth'), (pl, 'pos', f1, 'linear')]
           + [(a, 'rot', [(0, 0, 0, 0), (.06, 0, 0, 0), (.5, 0, s * 38, 0), (1.2, 0, s * 38, 0), (1.8, 0, 0, 0), (2, 0, 0, 0)], 'smooth') for a, s in zip(arms, (1, -1))])
    m.done()


# ------------------------------------------------------------------------------------------------------- fluids
def mixer():
    """A glass bell jar in which brass paddles stir, driven by a crown of bevel gears."""
    m = Machine('mixer', 1, 3)
    b = m.b
    m.plinth(3)
    m.round(b, (8, 8), 20, 3, 11, 'enamel_rivet', (4, 9), skip='d', top='walnut_planks')
    m.round(b, (8, 8), 17, 11, 13, 'brass_edge', (3, 8), skip='d', top='brass')
    m.dial(4, 3.5, -12, 7, d=.9)
    for x in (-3, 15): m.box(b, (x, 5, -12.5), (x + 4, 9, -12), {'n': 'lamp', 'all': 'brass'}, 's', 'n')
    for x, s in ((-13, 1), (29, -1)):  # feed pipes climb the back corners and lean in to the crown
        m.round(b, (x, 24), 2, 3, 32, 'copper_v', .7, skip='ud')
        for y in (12, 27): m.round(b, (x, 24), 2.6, y, y + 1.5, 'brass', .8)
    up = m.bone('crown', 'root')
    jar = m.bone('jar', 'root')
    m.lathe(jar, (8, 8), [(13.6, 13), (14.2, 24), (13.4, 32), (9.5, 37.5), (4.5, 40)], 'glass', 8, rib='brass', rib_w=1)
    m.ring(jar, (8, 24, 8), 'y', 14.9, 1, 1, 'brass', 8, skip='i')
    m.drum(up, (8, 40.5, 8), 'y', 5.4, 1.6, 'brass', 'brass'); m.drum(up, (8, 42.3, 8), 'y', 3.4, 2, 'enamel', 'brass', skip='f')
    for x, s in ((-13, 1), (29, -1)):
        m.box(up, (x - 1.6, 32, 22.4), (x + 1.6, 42.6, 25.6), 'copper_v', 'ud'); m.box(up, (x - 2, 42.6, 22), (x + 2, 45, 26), 'brass')
    m.box(up, (-11, 42.8, 22.6), (27, 44.8, 25.4), 'copper_h', 'we'); m.box(up, (6.6, 42.9, 8), (9.4, 44.7, 22.6), 'copper_h', 'n')
    brew = m.bone('brew', 'root', (8, 13, 8))
    m.drum(brew, (8, 16.5, 8), 'y', 12.8, 7, 'teal', 'brew', 8, skip='f')
    pad = m.bone('paddles', 'root', (8, 20, 8))
    m.drum(pad, (8, 28.5, 8), 'y', 1.3, 24, 'steel_v', 'steel', skip='fb')
    for k, (y, n, t) in enumerate(((20, 0, 'brass'), (27, 60, 'copper'), (33, 30, 'brass'))):
        r = (11, 10, 7.5)[k]
        for q in (0, 180): m.box(pad, (7.4, y, 9), (8.6, y + 4, 8 + r), t, 'n', rot=('y', n + q), org=(8, y, 8))
    gear = m.bone('gear', 'root', (8, 46, 8))
    m.drum(gear, (8, 45.6, 8), 'y', 6, 1.6, 'brass_gear', 'brass', 12); m.drum(gear, (8, 46.9, 8), 'y', 2, 1.4, 'copper', 'copper', skip='f')
    for k in range(4): m.box(gear, (7.2, 46.4, 10), (8.8, 46.9, 13), 'dark', 'd', rot=('y', 90 * k), org=(8, 46, 8))
    side = m.bone('pinion', 'root', (8, 44.2, 1.2))
    m.drum(side, (8, 44.2, 1.3), 'z', 3.2, 1.4, 'brass_gear', 'copper', 8); m.drum(side, (8, 44.2, 4), 'z', .9, 5, 'steel_h', 'steel', skip='fb')
    m.anim('work', 3.0, [(pad, 'rot', spin(0, 3, 720), 'linear'), (gear, 'rot', spin(0, 3, 720), 'linear'), (side, 'rot', spin(0, 3, -1440, 2), 'linear'),
                         (brew, 'rot', spin(0, 3, 360), 'linear')])
    m.done(cutout=True)


def still():
    """A rank of organ pipes over a copper pot; the lids lift and puff one after another, up the rank and back."""
    m = Machine('still', 1, 4)
    b = m.b
    m.plinth(3)
    m.box(b, (-15, 3, 11), (31, 15, 30), {'side': 'enamel_rivet'}, 'ud')
    m.box(b, (-16, 15, 10), (32, 17, 31), {'side': 'brass_edge', 'u': 'walnut_planks', 'd': 'walnut'})
    m.round(b, (8, -1), 11, 3, 6, 'brick', (2, 6), skip='d', top='brass')  # hearth
    m.box(b, (3, 3.4, -12.6), (13, 5.6, -12), {'n': 'ember', 'all': 'brass'}, 's', 'n')
    for x in (-13, 24): m.round(b, (x + 2.5, -8), 3, 3, 13, 'copper_v', 1, skip='d', top='copper'); m.round(b, (x + 2.5, -8), 3.5, 5, 6, 'brass', 1); m.round(b, (x + 2.5, -8), 3.5, 11, 12, 'brass', 1); m.box(b, (x + 1.5, 9, -5), (x + 3.5, 11, 11), 'copper_h', 'ns')
    m.dial(-11, 6, 11, 6, d=.8); m.dial(21, 6, 11, 6, d=.8)
    m.box(b, (-15, 26, 16), (31, 28.5, 18.5), {'side': 'enamel_brass', 'all': 'walnut'})
    for x in (-14.9, 28.9): m.box(b, (x, 17, 16.2), (x + 2, 26, 18.3), 'walnut', 'ud')
    pot = m.bone('pot', 'root')
    m.lathe(pot, (8, -1), [(9, 6), (10.5, 9.5), (10, 13.5), (6.5, 17.5), (2.6, 20)], 'copper', 8)
    m.ring(pot, (8, 11.5, -1), 'y', 11.1, 1, 1.4, 'brass', 8, skip='i')
    m.drum(pot, (8, 23, -1), 'y', 2.4, 6, 'copper_v', 'copper', skip='fb'); m.drum(pot, (8, 21, -1), 'y', 3, 1, 'brass', 'brass')
    m.box(pot, (5.8, 25.5, -3), (10.2, 29.5, 2), 'copper'); m.box(pot, (6.4, 26.3, 2), (9.6, 29.3, 22), 'copper_h', 'ns')
    pipes = m.bone('pipes', 'root')
    rank = [(-12, 2.6, 30), (-6, 2.8, 35), (.3, 3, 41), (7.3, 3.3, 48), (14.6, 3.5, 55), (22.2, 3.7, 61)]
    lids, chans = [], []
    for i, (x, r, top) in enumerate(rank):
        x += .6
        m.round(b, (x, 22), r, 17, min(32, top), {'side': 'organ_mouth'}, .8, skip='ud')
        if top > 32: m.round(pipes, (x, 22), r, 32, top, {'side': 'organ'}, .8, skip='ud')
        m.round(pipes if top > 32 else b, (x, 22), r + .5, top - 2, top, {'side': 'copper', 'u': 'dark'}, .9, skip='d')
        l = m.bone(f'lid{i}', 'root', (x, top, 22 + r)); lids.append(l)
        m.drum(l, (x, top + .6, 22), 'y', r + .3, 1.2, 'brass', 'brass'); m.box(l, (x - .7, top + 1.2, 21.3), (x + .7, top + 2.2, 22.7), 'copper', 'd')
        f = lambda p, i=i: 42 * math.sin(math.pi * max(0, min(1, ((p - i * .11) % 1) / .2))) ** 1.5 + 9 * abs(math.sin(math.pi * max(0, min(1, (((p - i * .11) % 1) - .22) / .12))))
        chans.append((l, 'rot', loop(f, 3, 30, 0), 'linear'))
    m.anim('work', 3.0, chans)
    m.done()


def intake_pump():
    """A walnut scoop wheel between enamel cheeks, tipping water into a copper cistern."""
    m = Machine('intake_pump', 0, 1)
    b = m.b
    m.box(b, (0, 0, 0), (16, 2, 16), {'side': 'walnut_trim', 'u': 'walnut_planks', 'd': 'walnut_planks'})
    for x in (.5, 13.5):
        m.box(b, (x, 2, 2.5), (x + 2, 10.5, 10.5), {'side': 'enamel', 'w': 'enamel_brass', 'e': 'enamel_brass', 'u': 'brass'}, 'd')
        m.box(b, (x, 10.5, 4.5), (x + 2, 12, 8.5), 'brass', 'd')
    m.box(b, (1, 2, 10.5), (15, 12, 15.5), {'side': 'copper', 'u': 'copper'}, 'd')
    m.box(b, (.6, 4, 10.3), (15.4, 5, 15.7), 'brass'); m.box(b, (.6, 9.2, 10.3), (15.4, 10.2, 15.7), 'brass')
    m.dial(5.5, 4.5, 15.5, 5, 's', .45)
    m.box(b, (10, 12, 11.5), (13, 15, 14.5), 'copper_v', 'd'); m.box(b, (9.5, 13, 11), (13.5, 14, 15), 'brass'); m.face(b, 'u', (10.5, 15.1, 12), (12.5, 15.1, 14), tex('dark'), (0, 0, 2, 2))
    m.box(b, (2.5, 2, 0), (13.5, 3, 1), 'brass'); m.box(b, (2.5, 2.01, 1), (13.5, 2.4, 10.5), {'u': 'teal'}, 'nswed')
    for x in (4, 7.2, 10.4): m.box(b, (x, 2, .2), (x + 1.2, 2.9, 2.5), 'brass', 'dn')
    w = m.bone('scoop', 'root', (8, 9, 6.5))
    for x in (3.3, 12.7): m.ring(w, (x, 9, 6.5), 'x', 5.1, 1, .8, 'brass', 8)
    for k in range(8):
        m.box(w, (3.7, 11, 6.1), (12.3, 15.4, 6.9), 'walnut', 'we', rot=('x', 45 * k), org=(8, 9, 6.5))
        if k % 2 == 0: m.box(w, (3.7, 14.9, 6.9), (12.3, 15.5, 8.6), 'copper', 'we', rot=('x', 45 * k), org=(8, 9, 6.5))
    m.drum(w, (8, 9, 6.5), 'x', 1.3, 13, 'brass', 'brass', skip='fb')
    m.anim('work', 2.4, [(w, 'rot', spin(0, 2.4, -360, 0), 'linear')])
    m.done()


def seep_jack():
    """A tall leather bellows between two guide posts, trodden by a treadle; a copper riser carries the crude away."""
    m = Machine('seep_jack', 1, 3)
    b = m.b
    m.plinth(3)
    m.round(b, (8, 8), 15, 3, 5, 'brass_edge', (3, 7), skip='d', top='walnut_planks'); m.round(b, (8, 8), 12.5, 5, 8, 'enamel_brass', (2, 6), skip='d', top='brass')
    for x in (-13, 24):
        m.box(b, (x, 3, 5), (x + 5, 32, 11), 'walnut', 'ud'); m.box(b, (x - 1, 3, 3.5), (x + 6, 7, 12.5), 'brass_rivet', 'd'); m.box(b, (x - .4, 20, 4.6), (x + 5.4, 21.5, 11.4), 'brass')
    # crude tank at the back
    m.box(b, (-6, 3, 23), (22, 13, 31), {'side': 'teal_panel'}, 'ud'); m.box(b, (-7, 13, 22), (23, 15, 32), {'side': 'brass_edge', 'u': 'walnut_planks'}, 'd')
    m.dial(4.5, 4.5, 31, 7, 's', .8)
    m.round(b, (26, 27), 2.5, 3, 24, 'copper_v', .8, skip='ud'); m.round(b, (26, 27), 3.1, 22, 24, 'brass', 1)
    m.box(b, (19, 6, 14), (21.5, 9, 23), 'copper_h', 'ns')
    fr = m.bone('frame', 'root')
    for x in (-13, 24): m.box(fr, (x, 32, 5), (x + 5, 43, 11), 'walnut', 'ud')
    m.box(fr, (-15, 43, 3.5), (31, 47, 12.5), {'side': 'enamel_rivet', 'u': 'walnut', 'd': 'walnut'}); m.drum(fr, (8, 45, 3), 'z', 2.6, 1.2, 'brass', 'gauge', skip='b')
    bel = m.bone('bellows', 'root', (8, 8, 8))
    for k in range(5):
        y = 8 + 4.4 * k
        m.lathe(bel, (8, 8), [(9.2, y), (11.8, y + 1.9), (11.8, y + 2.7)], 'hide~', 8, item=False); m.lathe(bel, (8, 8), [(11.8, y + 2.7), (9.2, y + 4.4)], 'hide', 8, item=False)
        m._ghost_round(bel, (8, 8), 11, y + .8, y + 3.8, 'leather', 3); m._ghost_round(bel, (8, 8), 9.5, y - .6, y + .8, 'leather~', 3)
    pl = m.bone('plate', 'root', (8, 30, 8))
    m.drum(pl, (8, 31.2, 8), 'y', 12.4, 2.4, 'brass_edge', 'walnut_planks'); m.drum(pl, (8, 34, 8), 'y', 7.5, 3.2, 'iron', 'iron', skip='f'); m.drum(pl, (8, 36.6, 8), 'y', 5, 2, 'iron', 'iron', skip='f')
    m.drum(pl, (8, 41, 8), 'y', 1.5, 7, 'steel_v', 'steel', skip='fb')
    for x in (-5.5, 19.5): m.box(pl, (x, 30.4, 5), (x + 2.5, 33.4, 11), 'brass')
    tr = m.bone('treadle', 'root', (8, 6.5, -6), (-9, 0, 0))
    m.box(tr, (0, 6, -15), (16, 7.5, 1), 'walnut_planks'); m.box(tr, (1, 7.5, -14.5), (15, 8, -7), 'leather', 'd'); m.drum(tr, (8, 6.5, -6), 'x', 1.4, 20, 'brass', 'brass')
    for x in (-3.5, 17.5): m.box(b, (x, 3, -8), (x + 2, 8, -4), 'enamel_brass', 'd')
    dip = lambda p: smooth_(p, 0, .45) * (1 - smooth_(p, .5, 1))
    m.anim('work', 3.0, [(bel, 'scale', loop(lambda p: (1 + .05 * dip(p), 1 - .5 * dip(p), 1 + .05 * dip(p)), 3, 24), 'linear'), (pl, 'pos', loop(lambda p: -11 * dip(p), 3, 24, 1), 'linear'),
                         (tr, 'rot', loop(lambda p: 18 * dip(p), 3, 24, 0), 'linear')])
    m.done()


# ------------------------------------------------------------------------------------------------------- power
def boiler():
    """Round shoulders in copper hoops, a glowing fire door, and a row of brass valves that dance on the steam."""
    m = Machine('boiler', 1, 2)
    b = m.b
    m.plinth(3)
    t = {'side': 'enamel_rivet', 'u': 'enamel~'}
    m.box(b, (-14, 3, -11), (30, 15, 28), t, 'ud')
    m.box(b, (-13, 15, -10), (29, 18, 27), {'side': 'enamel', 'u': 'enamel~', 'd': 'enamel'}); m.box(b, (-11, 18, -8), (27, 20.5, 25), {'side': 'enamel', 'u': 'enamel~'}, 'd')
    m.box(b, (-7.5, 20.5, -4.5), (23.5, 22.5, 21.5), {'side': 'enamel', 'u': 'copper'}, 'd')
    for x in (-9, 22):  # hoops over the shoulders
        for a, c in (((x, 3, -11.6), (x + 3, 15.6, 28.6)), ((x, 15.6, -10.6), (x + 3, 18.6, 27.6)), ((x, 18.6, -8.6), (x + 3, 21, 25.6))): m.box(b, a, c, 'copper', 'd')
    m.box(b, (0, 3, -13), (16, 14, -11), {'side': 'brass_rivet', 'u': 'brass'}, 'ds')  # fire door
    m.box(b, (2, 4.5, -13.5), (14, 11.5, -13), {'n': 'ember', 'all': 'iron'}, 's', 'n'); m.box(b, (7.2, 11.9, -14.2), (8.8, 13.2, -13), 'copper', 's')
    m.box(b, (-1, 3, -15.5), (17, 4.5, -13), {'side': 'brass_edge', 'u': 'iron'}, 'd')
    m.dial(4.5, 14.6, -10, 7, d=1.4)
    for x in (-13.2, 27.2):  # water glasses
        m.box(b, (x, 4.5, -12), (x + 2, 6, -11), 'brass', 's'); m.box(b, (x, 12.5, -12), (x + 2, 14, -11), 'brass', 's'); m.box(b, (x + .4, 6, -11.8), (x + 1.6, 12.5, -11), 'teal_v', 'sud')
    m.round(b, (8, 17), 4, 22.5, 28, 'copper_v', 1.2, skip='d', top='copper'); m.round(b, (8, 17), 4.6, 24, 25, 'brass', 1.3); m.round(b, (8, 17), 2, 28, 29.5, 'brass', .6, skip='d')
    chans = []
    for i, (x, z, r) in enumerate(((-3.5, 1.5, 2), (4.2, 0, 2.4), (11.8, 0, 2.4), (19.5, 1.5, 2))):
        m.round(b, (x, z), r, 22.5, 25.5, 'brass', .7, skip='d', top='dark')
        v = m.bone(f'valve{i}', 'root', (x, 25, z))
        m.drum(v, (x, 25.4, z), 'y', .8, 2.4, 'steel_v', 'steel', skip='fb'); m.lathe(v, (x, z), [(r + .5, 26.2), (r + .3, 27.4), (r * .4, 28.8)], 'teal' if i % 2 else 'copper', 8)
        m.drum(v, (x, 26.1, z), 'y', r + .4, .3, 'brass', 'brass', skip='b'); m.drum(v, (x, 29.1, z), 'y', .8, .8, 'brass', 'brass', skip='f')
        f = lambda p, i=i: (2.4 * abs(math.sin(math.pi * (2 * p + i * .27))) ** 1.6 * (.55 + .45 * math.sin(math.tau * (p + i * .4))))
        chans += [(v, 'pos', loop(f, 2, 24, 1), 'linear'), (v, 'rot', loop(lambda p, i=i: 14 * math.sin(math.tau * (p + i / 4)), 2, 24, 1), 'linear')]
    m.anim('work', 2.0, chans)
    m.done()


def steam_engine():
    """A rocking beam on an enamel column: the cylinder at one end, a crank and a tall spoked wheel at the other."""
    m = Machine('steam_engine', 1, 2)
    b = m.b
    m.plinth(3)
    px, py, pz, half, cx, cy, crank = 4.0, 27.0, 14.0, 14.0, 18.0, 15.5, 4.5
    # column
    m.box(b, (px - 5, 3, pz - 5), (px + 5, 6, pz + 5), 'brass_rivet', 'd'); m.box(b, (px - 3.5, 6, pz - 3.5), (px + 3.5, 22, pz + 3.5), 'enamel_brass', 'ud'); m.box(b, (px - 4.5, 22, pz - 5), (px + 4.5, 24, pz + 5), 'brass')
    for z in (pz - 4.8, pz + 2.8): m.box(b, (px - 2, 24, z), (px + 2, 29, z + 2), 'enamel_brass', 'd')
    # cylinder
    lx = px - half
    m.round(b, (lx, pz), 5, 3, 5, 'brass', 1.4, skip='d'); m.round(b, (lx, pz), 4.2, 5, 15, 'enamel', 1.2, skip='ud'); m.round(b, (lx, pz), 4.6, 9, 10.2, 'copper', 1.3); m.round(b, (lx, pz), 5, 15, 17, 'brass', 1.4, top='iron')
    m.box(b, (lx - 2, 6, pz + 4.2), (lx + 2, 13, pz + 8), 'copper_v', 'n'); m.box(b, (lx - 1.5, 9, pz + 8), (lx + 1.5, 12, 32), {'s': 'brass', 'all': 'copper_h'}, 'n')
    # bearings for the wheel shaft
    for z in (-10.5, 7): m.box(b, (cx - 4, 3, z), (cx + 4, 13, z + 3), 'walnut', 'd'); m.box(b, (cx - 2.5, 13, z - .2), (cx + 2.5, 17.8, z + 3.2), 'brass', 'd')
    m.box(b, (-14, 3, -13), (-2, 12, -1), 'enamel_rivet', 'ud'); m.box(b, (-15, 12, -14), (-1, 13.5, 0), {'side': 'brass_edge', 'u': 'walnut_planks', 'd': 'brass'}); m.dial(-11.5, 4, -13, 7, d=.8); m.light(-6, 13.5, -5); m.light(-13, 13.5, -5)
    m.box(b, (6, 3, -7.5), (31, 3.6, 6.5), {'side': 'brass', 'u': 'dark'}, 'd')
    m.round(b, (14, 26.5), 3.5, 3, 15, 'copper_v', 1.2, skip='d', top='copper'); m.round(b, (14, 26.5), 4, 6, 7, 'brass', 1.3); m.round(b, (14, 26.5), 4, 12, 13, 'brass', 1.3)
    m.round(b, (25, 26.5), 3.5, 3, 11, 'copper_v', 1.2, skip='d', top='copper'); m.round(b, (25, 26.5), 4, 8, 9, 'brass', 1.3); m.box(b, (17.5, 4, 25), (21.5, 6.5, 28), 'copper_h', 'we')
    m.box(b, (lx + 1.5, 9.5, 28.5), (10.5, 11.5, 30.5), 'copper_h', 'we'); m.box(b, (3.5, 3, 28.5), (5, 9.5, 30.5), 'brass', 'ud')
    w = m.bone('wheel', 'root', (cx, cy, 0))
    m.ring(w, (cx, cy, -2), 'z', 12.2, 3, 5, {'out': 'teal', 'side': 'teal', 'in': 'brass'}, 16); m.spokes(w, (cx, cy, -2), 'z', 1.5, 9.4, 1.8, 2, 'enamel', 6, 'ud')
    m.drum(w, (cx, cy, -2), 'z', 2.8, 6, 'brass', 'brass'); m.drum(w, (cx, cy, 1), 'z', 1.2, 24, 'steel_h', 'steel')
    m.drum(w, (cx, cy, 11.6), 'z', 2.4, 2, 'iron', 'iron'); m.box(w, (cx - 1.5, cy, 10.8), (cx + 1.5, cy + crank + 1.4, 12.4), 'iron'); m.drum(w, (cx, cy + crank, 13.6), 'z', .8, 3.4, 'copper', 'copper')
    rod_l = py - cy - 0.0
    rod_l = math.hypot(px + half - cx, py - cy) - 0  # mid-stroke length: crank pin level with the shaft
    beam = m.bone('beam', 'root', (px, py, pz))
    m.box(beam, (px - half + 1, py - 1.5, pz - 1), (px + half - 1, py + 1.5, pz + 1), {'side': 'brass_edge', 'all': 'brass'}); m.box(beam, (px - 6, py - 2.5, pz - 1.4), (px + 6, py + 2.5, pz + 1.4), 'enamel_brass')
    m.drum(beam, (px, py, pz), 'z', 1.6, 8, 'copper', 'copper')
    for s in (-1, 1): m.drum(beam, (px + s * half, py, pz), 'z', 2, 3.4, 'copper', 'brass')
    pin = lambda p: (cx - crank * math.sin(math.radians(360 * p)), cy + crank * math.cos(math.radians(360 * p)))  # wheel turns +z

    def beam_angle(p):
        """Tilt (degrees about z) that keeps the connecting rod at its length."""
        x, y = pin(p)
        lo, hi = -30.0, 30.0
        for _ in range(50):
            mid = (lo + hi) / 2
            ex, ey = px + half * math.cos(math.radians(mid)), py + half * math.sin(math.radians(mid))
            if math.hypot(ex - x, ey - y) > rod_l: hi = mid
            else: lo = mid
        return lo

    rx, ry = pin(0)
    rod = m.bone('rod', 'root', (rx, ry, pz))
    m.box(rod, (rx - .9, ry - .5, pz - .7), (rx + .9, ry + rod_l, pz + .7), 'steel_v', 'ud'); m.drum(rod, (rx, ry, pz), 'z', 1.7, 2, 'brass', 'brass')
    pis = m.bone('piston', 'root', (lx, 17, pz))
    m.drum(pis, (lx, 20.8, pz), 'y', .9, 13, 'steel_v', 'steel', skip='fb')

    def rod_keys(p):
        x, y = pin(p)
        a = math.radians(beam_angle(p))
        ex, ey = px + half * math.cos(a), py + half * math.sin(a)
        return (x - rx, y - ry, 0), (0, 0, -math.degrees(math.atan2(ex - x, ey - y)))

    N = 24
    m.anim('work', 2.0, [(w, 'rot', spin(0, 2, 360, 2), 'linear'), (beam, 'rot', loop(beam_angle, 2, N, 2), 'linear'),
                         (rod, 'pos', loop(lambda p: rod_keys(p)[0], 2, N), 'linear'), (rod, 'rot', loop(lambda p: rod_keys(p)[1], 2, N), 'linear'),
                         (pis, 'pos', loop(lambda p: -half * math.sin(math.radians(beam_angle(p))), 2, N, 1), 'linear')])
    m.done()


def sunplate():
    """A brass flower of eight glass petals. Rest pose: open. `idle`: folded to a bud. `open`: bud to flower, once."""
    m = Machine('sunplate', 1, 1)
    b = m.b
    m.plinth(2)
    m.round(b, (8, 8), 13, 2, 4, 'brass_edge', (3, 6), skip='d', top='walnut_planks'); m.round(b, (8, 8), 7, 4, 7.5, 'enamel_brass', (1.5, 4), skip='d', top='brass')
    for x in (-13, 26):
        for z in (-13, 26): m.round(b, (x + 1.5, z + 1.5), 1.5, 2, 4, 'brass', .5, skip='d')
    head = m.bone('head', 'root', (8, 8, 8))
    m.drum(head, (8, 8.6, 8), 'y', 6.2, 2.2, 'brass_gear', 'brass', 8); m.lathe(head, (8, 8), [(4.6, 9.7), (3.6, 11.4), (1.2, 12.6)], 'lamp', 8, glow=True); m.drum(head, (8, 12.8, 8), 'y', 1.3, .8, 'brass', 'brass')
    open_, shut, pet = 9, 64, []
    for k in range(8):
        an = 45 * k
        # each petal hinges on the rim of the boss: a turned carrier bone keeps the hinge simple
        c = m.bone(f'spoke{k}', 'head', (8, 9, 8), (0, an, 0))
        p = m.bone(f'petal{k}', c, (8, 9, 2.4), (open_, 0, 0)); pet.append(p)
        y = 9 + (.15 if k % 2 else 0)
        for z0, z1, w in ((2.6, -2, 4.8), (-2, -7.5, 8.4), (-7.5, -14, 12.4), (-14, -16.5, 7.6)):
            m.box(p, (8 - w / 2, y - .5, z1), (8 + w / 2, y + .5, z0), {'u': 'sun', 'd': 'copper', 'side': 'brass'}, 's' if z0 < 2 else '')
        m.box(p, (7.3, y + .5, -13.6), (8.7, y + 1, 2.4), 'brass', 'd')
    wave = lambda i: (lambda p: 5 * math.sin(math.tau * (p + i / 8)))
    m.anim('work', 4.0, [(head, 'rot', loop(lambda p: (5 * math.sin(p * math.tau), 0, 5 * math.cos(p * math.tau)), 4, 16), 'linear')] + [(p, 'rot', loop(wave(i), 4, 16, 0), 'linear') for i, p in enumerate(pet)])
    m.anim('idle', 4.0, [(p, 'rot', loop(lambda q, i=i: shut - open_ + 1.5 * math.sin(math.tau * (q + i / 8)), 4, 8, 0), 'linear') for i, p in enumerate(pet)])
    m.anim('open', 2.0, [(p, 'rot', [(0, shut - open_, 0, 0), (.1 * (i % 4), shut - open_, 0, 0), (1.5 + .1 * (i % 4), -3, 0, 0), (2, 0, 0, 0)][(0 if i % 4 else 1):], 'smooth') for i, p in enumerate(pet)], loop=False)
    m.done()


def flywheel():
    """A great horizontal wheel, iron-rimmed and brass-weighted, cradled under two crossed arches. `work` is one turn."""
    m = Machine('flywheel', 1, 2)
    b = m.b
    m.plinth(3)
    m.round(b, (8, 8), 10, 3, 5, 'brass_edge', (2, 5), skip='d', top='brass'); m.round(b, (8, 8), 6, 5, 9, 'enamel_brass', (1.5, 4), skip='d', top='brass')
    for x in (-16, 27):
        for z in (-16, 27):
            m.box(b, (x + .5, 7, z + .5), (x + 4.5, 21, z + 4.5), 'walnut', 'ud'); m.box(b, (x, 3, z), (x + 5, 7, z + 5), 'brass_rivet', 'd'); m.box(b, (x, 21, z), (x + 5, 24, z + 5), 'brass')
    arch = m.bone('arch', 'root')
    for q in (45, 135):
        o = .15 if q > 90 else 0
        m.box(arch, (5.6, 24 + o, -23.2), (10.4, 27 + o, 39.2), {'side': 'enamel_brass', 'u': 'walnut', 'd': 'walnut', 'n': 'brass', 's': 'brass'}, rot=('y', q), org=(8, 24, 8))
    m.drum(arch, (8, 28, 8), 'y', 5.5, 3, 'brass_edge', 'brass', skip='f'); m.drum(arch, (8, 30.4, 8), 'y', 3, 2, 'lamp', 'lamp', skip='f', glow='a'); m.drum(arch, (8, 31.6, 8), 'y', 3.5, .8, 'brass', 'brass')
    m.drum(arch, (8, 22.6, 8), 'y', 3.6, 3, 'brass', 'brass', skip='b')
    w = m.bone('wheel', 'root', (8, 15, 8))
    m.ring(w, (8, 15, 8), 'y', 21.5, 5, 7, {'out': 'iron_rim', 'side': 'iron', 'in': 'brass'}, 16)
    m.ring(w, (8, 15, 8), 'y', 20.3, 1.6, 7.8, 'brass', 16, skip='oi')
    m.spokes(w, (8, 15, 8), 'y', 4, 16.8, 3, 2.6, 'enamel', 8, 'ns'); m.drum(w, (8, 15, 8), 'y', 5.5, 5, 'brass_gear', 'brass', 8); m.drum(w, (8, 15, 8), 'y', 1.8, 14, 'steel_v', 'steel', skip='fb')
    m.spokes(w, (8, 18.9, 8), 'y', 17, 21, 5, 1.2, 'teal', 4, 'd', turn=22.5)
    m.anim('work', 4.0, [(w, 'rot', spin(0, 4, 360), 'linear')])
    m.done()


def reckoner():
    """A mechanical computer in an organ console: a punched-card drum, a rank of clacking levers, three counting dials."""
    m = Machine('reckoner', 1, 2)
    b = m.b
    m.plinth(3)
    m.box(b, (-14, 3, -9), (30, 13, 29), {'side': 'enamel_seam'}, 'ud'); m.box(b, (-15, 13, -11), (31, 15, 30), {'side': 'brass_edge', 'u': 'walnut_planks', 'd': 'walnut'})
    m.box(b, (-15, 15, 14), (31, 29, 30), {'side': 'enamel_rivet'}, 'ud'); m.box(b, (-16, 29, 12), (32, 32, 31), {'side': 'walnut_trim', 'u': 'walnut_planks', 'd': 'walnut'})
    m.box(b, (-4, 3, -10), (20, 12, -9), 'keys', 'sd')
    for x in (-14.5, 27.5): m.box(b, (x, 3, -10), (x + 3, 13, -7), 'organ', 'ud'); m.box(b, (x, 15, 11), (x + 3, 29, 14), 'organ_mouth', 'ud')
    for i, x in enumerate((-10, 3.5, 17)): m.box(b, (x, 20, 13), (x + 9, 29, 14), {'n': 'dial', 'all': 'brass'}, 's')
    for x in (-7, 21): m.box(b, (x, 15, 1.5), (x + 2.4, 18.5, 9.5), 'walnut', 'd'); m.box(b, (x - .4, 15.5, 3.5), (x + 2.8, 19.5, 7.5), 'brass')
    m.box(b, (-14, 15, -2), (-8.5, 20, 7), {'side': 'brass_rivet', 'u': 'dark'}, 'd'); m.box(b, (-13, 19, -1), (-9.5, 23, 6), 'card', 'd')  # card hopper
    m.light(27, 15, -3)
    for x in (-10, 14): m.box(b, (x, 17, 30), (x + 12, 27, 30.6), 'brass_grille', 'n')
    m.box(b, (3, 4, 29), (13, 12, 29.6), 'crate', 'n')
    d = m.bone('drum', 'root', (8, 17.2, 5.5))
    m.drum(d, (8, 17.2, 5.5), 'x', 5, 23, 'card', 'brass'); m.drum(d, (8, 17.2, 5.5), 'x', 1.2, 31, 'brass', 'brass')
    for x in (-3.2, 19.2): m.ring(d, (x, 17.2, 5.5), 'x', 5.5, .9, 1, 'brass_gear', 8, skip='i')
    hands = []
    for i, x in enumerate((-5.5, 8, 21.5)):
        n = m.bone(f'needle{i}', 'root', (x, 24.5, 12.6), (0, 0, 40 * i - 30)); hands.append(n)
        m.box(n, (x - .5, 23.4, 12.5), (x + .5, 27.6, 12.9), 'plum', 's'); m.box(n, (x - .9, 23.6, 12.3), (x + .9, 25.4, 12.95), 'brass', 's')
    lev = []
    for i in range(7):
        x = -4 + 4 * i
        m.box(b, (x - 1, 15, -7.5), (x + 1, 15.6, -2.5), {'side': 'brass', 'u': 'dark'}, 'd')
        l = m.bone(f'lever{i}', 'root', (x, 15.2, -5), (-20, 0, 0)); lev.append(l)
        m.box(l, (x - .5, 15, -5.5), (x + .5, 20, -4.5), 'steel_v', 'ud'); m.box(l, (x - 1, 19.6, -6), (x + 1, 21.6, -4), 'enamel' if i % 2 else 'copper')
    r = rng('reckoner levers')
    chans = []
    for i, l in enumerate(lev):  # each lever flips on its own beats of an eight-beat bar
        beats, keys, pos = sorted(r.sample(range(8), 4)), [(0, 0, 0, 0)], 0
        for q in beats:
            t = q * .3 + .04 + .03 * (i % 3)
            keys += [(round(t, 3), pos, 0, 0), (round(t + .09, 3), 40 - pos, 0, 0)]; pos = 40 - pos
        chans.append((l, 'rot', keys + [(2.4, 0, 0, 0)], 'smooth'))
    step = [(round(k * .3 + e, 3), 45 * (k + (1 if e else 0)), 0, 0) for k in range(8) for e in (0, .14)] + [(2.4, 360, 0, 0)]
    m.anim('work', 2.4, [(d, 'rot', step, 'smooth'), (hands[0], 'rot', spin(0, 2.4, 360, 2), 'linear'), (hands[1], 'rot', loop(lambda p: -360 * (math.floor(p * 8) / 8 if p else 0), 2.4, 8, 2)[:-1] + [(2.4, 0, 0, -360)], 'smooth'),
                         (hands[2], 'rot', loop(lambda p: 70 * math.sin(p * math.tau) + 12 * math.sin(3 * p * math.tau), 2.4, 24, 2), 'linear')] + chans)
    m.done()


ALL = [burner_drill, bore, stone_kiln, arc_kiln, bench_fabricator, line_fabricator, prime_fabricator, mixer, still, intake_pump, seep_jack,
       boiler, steam_engine, sunplate, flywheel, reckoner]


def build():
    for f in ALL: f()
