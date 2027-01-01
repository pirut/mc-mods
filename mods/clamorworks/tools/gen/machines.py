"""The sixteen machines: still monoliths, each with a void cut into it, one thing that moves in the void, one slit of light
on a part the chunk does not draw (its quads have g = 1: lit means working) and one ultramarine mark on the front."""
import math
from artkit import *


class Machine(Mk):
    """r: footprint radius, h: height in blocks. self.b is the baked body, self.up() a still bone for what stands above y = 32."""

    def __init__(self, id, r, h):
        super().__init__(id, (2 * r + 1, h, 2 * r + 1))
        self.b = self.bone('root', baked=True)

    def up(self): return self.bone('upper', 'root')

    def done(self, **kw):
        self.save(**kw)
        facing_state(self.id)


def ease(p, a, b):
    k = max(0, min(1, (p - a) / (b - a)))
    return k * k * (3 - 2 * k)


def bands(width, height, n):
    """n fine white lines along a face: the tier."""
    mid = height // 2
    return [(0, mid + 2 * k - (n - 1), width, mid + 2 * k - (n - 1) + 1, 'line') for k in range(n)]


# ------------------------------------------------------------------------------------------------------- drills
def burner_drill():
    """One thick column with a slot; a steel weight is drawn up the slot and falls."""
    m = Machine('burner_drill', 0, 2)
    b = m.b
    m.box(b, (0, 0, 0), (5, 32, 16), 'pale'); m.box(b, (11, 0, 0), (16, 32, 16), 'pale', marks={'n': [(2, 2, 4, 4, 'signal')]})
    m.box(b, (5, 0, 11), (11, 32, 16), {'s': 'pale', 'n': 'void', 'u': 'pale_top'}, 'dwe'); m.box(b, (5, 26, 0), (11, 32, 11), 'pale', 'swe')
    m.box(b, (5, .2, 0), (11, .2, 11), {'u': 'void'}, 'dnswe')
    w = m.bone('weight', 'root')
    m.box(w, (5.3, 0, 1.5), (10.7, 11, 9.5), 'steel'); m.box(w, (5.3, 7, 1.3), (10.7, 8, 1.5), 'light', 's', 'a')
    m.anim('work', 1.8, [(w, 'pos', [(0, 0, 0, 0), (1.2, 0, 13, 0), (1.35, 0, 13, 0), (1.47, 0, 0, 0), (1.8, 0, 0, 0)], 'smooth')])
    m.done()


def bore():
    """A tall slab portal. A square steel shaft is lifted in its opening and dropped through a square hole."""
    m = Machine('bore', 1, 3)
    b, u = m.b, m.up()
    for a, c, s in (((-16, 0, -16), (32, 4, 1), ''), ((-16, 0, 15), (32, 4, 32), ''), ((-16, 0, 1), (1, 4, 15), 'ns'), ((15, 0, 1), (32, 4, 15), 'ns')):
        m.box(b, a, c, 'concrete', s, marks={'n': [(8, 1, 12, 3, 'signal')]} if a == (-16, 0, -16) else None)
    m.box(b, (1, .3, 1), (15, .3, 15), {'u': 'void'}, 'nswed')
    for x in (-15, 20):
        m.box(b, (x, 4, -3), (x + 11, 32, 19), 'pale', 'ud', edge='d')
    m.box(u, (-15, 32, -3), (-4, 34, 19), 'pale', 'ud', edge=''); m.box(u, (20, 32, -3), (31, 34, 19), 'pale', 'ud', edge='')
    m.box(u, (-15, 34, -3), (31, 48, 19), 'pale', edge='u')
    s = m.bone('shaft', 'root')
    m.box(s, (3, -2, 3), (13, 38, 13), 'steel')
    for z in (2.8, 13): m.box(s, (7.5, 2, z), (8.5, 34, z + .2), 'light', 's' if z < 8 else 'n', 'a')
    m.anim('work', 2.4, [(s, 'pos', [(0, 0, 0, 0), (1.5, 0, 9, 0), (1.75, 0, 9, 0), (1.9, 0, 0, 0), (2.4, 0, 0, 0)], 'smooth')])
    m.done()


# ------------------------------------------------------------------------------------------------------- kilns
def stone_kiln():
    """A block that tapers in three steps. A steel shutter in the mouth rises and sinks: the slit of fire breathes."""
    m = Machine('stone_kiln', 0, 2)
    b = m.b
    for x in (0, 13): m.box(b, (x, 0, 0), (x + 3, 13, 16), 'concrete', marks={'n': [(1, 2, 2, 4, 'signal')]} if x else None)
    m.box(b, (3, 0, 0), (13, 4, 4), 'concrete', 'swe'); m.box(b, (3, 10, 0), (13, 13, 4), 'concrete', 'swe'); m.box(b, (3, 0, 4), (13, 13, 16), {'s': 'concrete', 'n': 'void', 'u': 'concrete_top', 'd': 'concrete_under'}, 'we')
    for r, y0, y1 in ((6.5, 13, 23), (5, 23, 32)): m.box(b, (8 - r, y0, 8 - r), (8 + r, y1, 8 + r), 'concrete', 'd', edge='u')
    fire, sh = m.bone('fire', 'root'), m.bone('shutter', 'root')
    m.box(fire, (3, 4, 3.7), (13, 10, 3.95), 'light', 'sudwe', 'a')
    m.box(sh, (3.1, 5.2, 1.8), (12.9, 12.8, 3.4), 'steel', 'u')
    m.anim('work', 3.0, [(sh, 'pos', [(0, 0, 0, 0), (1.5, 0, 2.4, 0), (3, 0, 0, 0)], 'smooth')])
    m.done()


def arc_kiln():
    """A wide bunker in two slabs; a bar of light runs to and fro in the long gap between them."""
    m = Machine('arc_kiln', 1, 2)
    b = m.b
    m.box(b, (-13, 0, -13), (29, 11, 29), 'concrete', marks={'n': [(6, 2, 10, 4, 'signal')]})
    m.box(b, (-9, 11, -9), (25, 16, 25), 'void', 'ud')
    m.box(b, (-16, 16, -16), (32, 30, 32), 'pale')
    l = m.bone('arc', 'root')
    for z, s in ((-9.3, 's'), (25, 'n')): m.box(l, (-8, 12.5, z), (4, 14.5, z + .3), 'light', s, 'a')
    m.anim('work', 3.0, [(l, 'pos', [(0, 0, 0, 0), (1.5, 20, 0, 0), (3, 0, 0, 0)], 'smooth')])
    m.done()


# ------------------------------------------------------------------------------------------------------- fabricators
def press(m, lo, hi, stroke, stem, length):
    """A steel block on a stem that sinks out of the roof, with one band of light round it."""
    p = m.bone('press', 'root')
    (x0, y0, z0), (x1, y1, z1) = lo, hi
    m.box(p, lo, hi, 'steel'); m.box(p, (8 - stem, y1, 8 - stem), (8 + stem, y1 + stroke + 1, 8 + stem), 'steel', 'ud', edge='')
    y = (y0 + y1) / 2 - .5
    m.box(p, (x0 - .2, y, z0 - .2), (x1 + .2, y + 1, z1 + .2), 'light', 'ud', 'a')
    m.anim('work', length, [(p, 'pos', [(0, 0, 0, 0), (length * .25, 0, 0, 0), (length * .55, 0, -stroke, 0), (length * .7, 0, -stroke, 0), (length, 0, 0, 0)], 'smooth')])


def bench_fabricator():
    """A roof slab on four set-back posts; one line."""
    m = Machine('bench_fabricator', 1, 2)
    b = m.b
    m.box(b, (-16, 0, -16), (32, 6, 32), 'concrete', marks={'n': [(8, 2, 12, 4, 'signal')]})
    for x in (-10, 21):
        for z in (-10, 21): m.box(b, (x, 6, z), (x + 5, 23, z + 5), 'concrete', 'ud')
    m.box(b, (-16, 23, -16), (32, 32, 32), 'pale', marks={f: bands(48, 9, 1) for f in 'nswe'})
    press(m, (0, 15, 0), (16, 23, 16), 8, 3, 3.0)
    m.done()


def line_fabricator():
    """A deeper roof on two wall piers, a long press between them; two lines."""
    m = Machine('line_fabricator', 1, 2)
    b = m.b
    m.box(b, (-16, 0, -16), (32, 6, 32), 'concrete', marks={'n': [(8, 2, 12, 4, 'signal')]})
    for x in (-12, 21): m.box(b, (x, 6, -11), (x + 7, 21, 27), 'concrete', 'ud')
    m.box(b, (-16, 21, -16), (32, 32, 32), 'pale', marks={f: bands(48, 11, 2) for f in 'nswe'})
    press(m, (0, 14, -8), (16, 21, 24), 7, 4, 2.4)
    m.done()


def prime_fabricator():
    """The heaviest: a roof as thick as a wall on four corner towers, over a stepped bed; three lines."""
    m = Machine('prime_fabricator', 1, 2)
    b = m.b
    m.box(b, (-16, 0, -16), (32, 5, 32), 'concrete', marks={'n': [(8, 2, 12, 4, 'signal')]}); m.box(b, (-5, 5, -5), (21, 8, 21), 'concrete', 'd')
    for x in (-16, 22):
        for z in (-16, 22): m.box(b, (x, 5, z), (x + 10, 19, z + 10), 'concrete', 'ud')
    m.box(b, (-16, 19, -16), (32, 32, 32), 'pale', marks={f: bands(48, 13, 3) for f in 'nswe'})
    press(m, (-4, 13, -4), (20, 19, 20), 5, 6, 2.0)
    m.done()


# ------------------------------------------------------------------------------------------------------- fluids
def mixer():
    """An eight-sided silo with one tall window; a steel blade turns behind it, one line of light down its middle."""
    m = Machine('mixer', 1, 3)
    b, u = m.b, m.up()
    f, o = 22 * math.tan(math.pi / 8), 'pale'  # half the width of a side
    for bone, y0, y1, e in ((b, 0, 32, 'd'), (u, 32, 48, 'u')):
        for x, s in ((-14, 'e'), (21, 'w')): m.box(bone, (x, y0, 8 - f), (x + 9, y1, 8 + f), o, 'udns' + s, edge=e)
        m.box(bone, (8 - f, y0, 21), (8 + f, y1, 30), o, 'udnwe', edge=e)
        for x0, x1, s in ((8 - f, 2, 'w'), (14, 8 + f, 'e')): m.box(bone, (x0, y0, -14), (x1, y1, -10), o, 'uds' + s, edge=e, marks={'n': [(1, 2, 2, 5, 'signal')]} if s == 'e' and y0 == 0 else None)
        for k in range(4): m.box(u, (8 - f, y0, -14), (8 + f, y1, -13), o, 'udswe', rot=('y', 45 + 90 * k), org=(8, y0, 8), edge=e)
    m.box(b, (2, 0, -14), (14, 6, -10), o, 'weds'); m.box(u, (2, 42, -14), (14, 48, -10), o, 'wesu')
    m.room(b, (-5, 6, -10), (21, 32, 21), 'nu'); m.room(u, (-5, 32, -10), (21, 42, 21), 'nd')
    m.disc(u, (8, 47.95, 8), 'y', 22, .1, o, 8, 'fs')
    bl = m.bone('blade', 'root', (8, 6, 8))
    m.box(bl, (-4, 7, 7), (20, 41, 9), 'steel')
    for z, s in ((6.8, 's'), (9, 'n')): m.box(bl, (7.5, 8, z), (8.5, 40, z + .2), 'light', s, 'a')
    m.anim('work', 3.0, [(bl, 'rot', [(0, 0, 0, 0), (3, 0, 360, 0)], 'linear')])
    m.done()


def still():
    """Three square towers of falling height; their lids lift one after another and let the light out."""
    m = Machine('still', 1, 4)
    b, u = m.b, m.up()
    m.box(b, (-16, 0, -16), (32, 3, 32), 'concrete', marks={'n': [(8, 1, 12, 2, 'signal')]})
    chans = []
    for i, (x0, z0, w, top) in enumerate(((-14, 6, 24, 58), (13, 9, 18, 42), (13, -13, 14, 26))):
        x1, z1 = x0 + w, z0 + w
        m.box(b, (x0, 3, z0), (x1, min(32, top), z1), 'pale', 'd' + ('u' if top > 32 else ''), edge='d' if top > 32 else 'ud')
        if top > 32: m.box(u, (x0, 32, z0), (x1, top, z1), 'pale', 'd', edge='u')
        l = m.bone(f'lid{i}', 'root')
        m.box(l, (x0, top, z0), (x1, top + 3, z1), 'concrete'); m.box(l, (x0 + 2, top - 5, z0 + 2), (x1 - 2, top, z1 - 2), 'light', 'ud', 'a')
        chans.append((l, 'pos', [(0, 0, 0, 0)] * (i > 0) + [(i * .8, 0, 0, 0), (i * .8 + .5, 0, 3.5, 0), (i * .8 + 1.1, 0, 3.5, 0), (i * .8 + 1.5, 0, 0, 0)] + [(3.6, 0, 0, 0)], 'smooth'))
    m.anim('work', 3.6, chans)
    m.done()


def intake_pump():
    """A cube with a square mouth; one paddle turns in it."""
    m = Machine('intake_pump', 0, 1)
    b = m.b
    for x in (0, 13): m.box(b, (x, 0, 0), (x + 3, 16, 16), 'pale', marks={'n': [(1, 2, 2, 4, 'signal')]} if x else None)
    m.box(b, (3, 0, 0), (13, 3, 12), 'pale', 'wes'); m.box(b, (3, 13, 0), (13, 16, 12), 'pale', 'wes'); m.box(b, (3, 0, 12), (13, 16, 16), {'s': 'pale', 'n': 'void', 'u': 'pale_top', 'd': 'pale_under'}, 'we')
    p = m.bone('paddle', 'root', (8, 8, 6))
    m.box(p, (3.3, 3.7, 5.2), (12.7, 12.3, 6.8), 'steel')
    for z, s in ((5, 's'), (6.8, 'n')): m.box(p, (3.3, 7.5, z), (12.7, 8.5, z + .2), 'light', s, 'a')
    m.anim('work', 2.0, [(p, 'rot', [(0, 0, 0, 0), (2, -360, 0, 0)], 'linear')])
    m.done()


def seep_jack():
    """Two tall fins; a block of concrete rides up between them and sinks back, pressing the seep."""
    m = Machine('seep_jack', 1, 3)
    b, u = m.b, m.up()
    m.box(b, (-16, 0, -16), (32, 4, 32), 'concrete', marks={'n': [(8, 1, 12, 3, 'signal')]})
    for x in (-14, 21):
        m.box(b, (x, 4, -11), (x + 9, 32, 27), 'pale', 'ud', edge='d'); m.box(u, (x, 32, -11), (x + 9, 48, 27), 'pale', 'd', edge='u')
    w = m.bone('weight', 'root')
    m.box(w, (-4.5, 5, -6), (20.5, 23, 22), 'grey')
    for z, s in ((-6.2, 's'), (22, 'n')): m.box(w, (-4.5, 13, z), (20.5, 14, z + .2), 'light', s, 'a')
    m.anim('work', 3.6, [(w, 'pos', [(0, 0, 0, 0), (1.6, 0, 20, 0), (2.0, 0, 20, 0), (3.2, 0, 0, 0), (3.6, 0, 0, 0)], 'smooth')])
    m.done()


# ------------------------------------------------------------------------------------------------------- power
def boiler():
    """A long low vault of four ribs in two steps; the slab along its back breathes."""
    m = Machine('boiler', 1, 2)
    b = m.b
    m.box(b, (-11, 0, -12), (27, 14, 28), 'grey', 'd'); m.box(b, (-4, 14, -12), (20, 26, 28), 'grey', 'd')
    for z in (-16, -2, 12, 26):
        m.box(b, (-16, 0, z), (32, 17, z + 6), 'pale', marks={'n': [(8, 2, 12, 4, 'signal')]} if z == -16 else None); m.box(b, (-10, 17, z), (26, 25, z + 6), 'pale', 'd')
    l = m.bone('lid', 'root')
    m.box(l, (-10, 26, -16), (26, 30, 32), 'pale'); m.box(l, (-6, 22, -14), (22, 26, 30), 'light', 'ud', 'a')
    m.anim('work', 2.8, [(l, 'pos', [(0, 0, 0, 0), (1.2, 0, 2, 0), (2.8, 0, 0, 0)], 'smooth')])
    m.done()


def steam_engine():
    """A slab cantilevered from a back wall over one thick steel wheel."""
    m = Machine('steam_engine', 1, 2)
    b = m.b
    m.box(b, (-16, 0, -16), (32, 3, 32), 'concrete', marks={'n': [(8, 1, 12, 2, 'signal')]})
    m.box(b, (-16, 3, 16), (32, 25, 32), 'concrete', 'ud', edge='d'); m.box(b, (-16, 25, -16), (32, 32, 32), 'pale')
    w = m.bone('wheel', 'root', (8, 14, 0))
    m.disc(w, (8, 14, 0), 'z', 10.4, 14, 'steel'); m.box(w, (6, 12, 7), (10, 16, 16), 'steel', 'ns')
    m.box(w, (7.5, 16, -7.2), (8.5, 24, -7), 'light', 's', 'a')
    m.anim('work', 2.0, [(w, 'rot', [(0, 0, 0, 0), (2, 0, 0, 360)], 'linear')])
    m.done()


def sunplate():
    """A black plate balanced on a wedge, tipping after the sun."""
    m = Machine('sunplate', 1, 1)
    b = m.b
    m.box(b, (-12, 0, -6), (28, 4, 22), 'concrete', marks={'n': [(6, 1, 10, 3, 'signal')]}); m.box(b, (-12, 4, 0), (28, 8, 16), 'concrete', 'd'); m.box(b, (-12, 8, 5), (28, 11, 11), 'concrete', 'd')
    p = m.bone('plate', 'root', (8, 11, 8))
    m.box(p, (-15, 11, -15), (31, 13, 31), {'side': 'steel', 'u': 'cells', 'd': 'steel_under'})
    m.box(p, (-15, 13, 7.5), (31, 13.2, 8.5), 'light', 'd', 'a')
    m.anim('work', 8.0, [(p, 'rot', [(0, -12, 0, 0), (4, 12, 0, 0), (8, -12, 0, 0)], 'smooth')])
    m.done()


def flywheel():
    """A heavy steel disc lies between two piers and runs in a slot through both. `work` is one turn."""
    m = Machine('flywheel', 1, 2)
    b = m.b
    m.box(b, (-16, 0, -16), (32, 3, 32), 'concrete', marks={'n': [(8, 1, 12, 2, 'signal')]})
    for x, out in ((-16, -16), (21, 30)):
        m.box(b, (x, 3, -6), (x + 11, 12, 22), 'pale', 'd', edge='d'); m.box(b, (out, 12, -6), (out + 2, 20, 22), 'pale', 'ud', edge=''); m.box(b, (x, 20, -6), (x + 11, 32, 22), 'pale', edge='u')
    w = m.bone('wheel', 'root', (8, 16, 8))
    m.disc(w, (8, 16, 8), 'y', 21.4, 6, 'steel')
    m.box(w, (7.5, 19, -13.4), (8.5, 19.2, 2), 'light', 'd', 'a'); m.box(w, (7.5, 13, -13.6), (8.5, 19.2, -13.4), 'light', 's', 'a')
    m.anim('work', 4.0, [(w, 'rot', [(0, 0, 0, 0), (4, 0, 360, 0)], 'linear')])
    m.done()


def reckoner():
    """A pyramid standing on its point, each storey wider than the last, ruled with slots; one row of shutters clacks."""
    m = Machine('reckoner', 1, 2)
    b = m.b
    slots = lambda width, n, y0, y1: [((width - 5 * n + 2) // 2 + 5 * k, y0, (width - 5 * n + 2) // 2 + 5 * k + 3, y1, 'void') for k in range(n)]
    for r, y0, y1, n in ((11, 0, 5, 0), (15, 5, 12, 0), (19, 12, 21, 6), (23, 21, 32, 8)):
        q = slots(2 * r, n, 3, y1 - y0 - 3)
        m.box(b, (8 - r, y0, 8 - r), (8 + r, y1, 8 + r), 'pale', 'd' if not y0 else '', marks={f: q for f in 'nswe'} if n else {'n': [(9, 2, 13, 3, 'signal')]} if not y0 else None)
    glow, sh = m.bone('glow', 'root'), m.bone('shutter', 'root')
    for x0, _, x1, _, _ in slots(46, 8, 3, 8):
        x = 31 - x0
        m.box(glow, (x - 3, 24, -15.1), (x, 29, -15), 'light', 'sudwe', 'a'); m.box(sh, (x - 2.2, 23.6, -15.9), (x + 1, 29.4, -15.2), 'steel')
    keys, pos = [(0, 0, 0, 0)], 0
    for t, p in ((.3, .8), (.9, -.7), (1.2, 0), (1.8, 1.2), (2.1, -.7), (2.7, 0)): keys += [(t, pos, 0, 0), (round(t + .08, 3), p, 0, 0)]; pos = p
    m.anim('work', 3.0, [(sh, 'pos', keys + [(3, 0, 0, 0)], 'linear')])
    m.done()


ALL = [burner_drill, bore, stone_kiln, arc_kiln, bench_fabricator, line_fabricator, prime_fabricator, mixer, still, intake_pump, seep_jack,
       boiler, steam_engine, sunplate, flywheel, reckoner]


def build():
    for f in ALL: f()
