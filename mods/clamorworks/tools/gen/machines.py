"""The sixteen machines. Heavy Minecraft blocks: a plinth, corner posts, a cap, a front with a mouth, and one thing that moves.
Glowing quads (g = 1: fire, lamps) sit on bones the chunk does not draw, so that code can put them out when a machine stands."""
import math
from artkit import *


class Machine(Mk):
    """r: footprint radius, h: height in blocks. self.b is the baked body; self.glow() a still bone for fires and lamps."""

    def __init__(self, id, r, h):
        super().__init__(id, (2 * r + 1, h, 2 * r + 1))
        self.b, self.r, self._glow, self._up = self.bone('root', baked=True), r, None, None

    def glow(self):
        self._glow = self._glow or self.bone('glow', 'root')
        return self._glow

    def up(self):
        """A still bone for what stands above y = 32, out of a block model's reach."""
        self._up = self._up or self.bone('upper', 'root')
        return self._up

    def tall(self, a, b, tex, skip='', edge='udlr', marks=None):
        """A still box that may pass y = 32: cut there, half in the chunk and half in the upper bone, with no seam to see."""
        (x0, y0, z0), (x1, y1, z1) = a, b
        if y1 <= 32: return self.box(self.b, a, b, tex, skip, edge=edge, marks=marks)
        if y0 >= 32: return self.box(self.up(), a, b, tex, skip, edge=edge, marks=marks)
        assert not marks
        self.box(self.b, a, (x1, 32, z1), tex, skip + 'u', edge=edge.replace('u', ''))
        self.box(self.up(), (x0, 32, z0), b, tex, skip + 'd', edge=edge.replace('d', ''))

    def posts(self, x0, z0, x1, z1, y0, y1, s, tex, skip='ud', edge='lr'):
        """Four square corner posts."""
        for x in (x0, x1 - s):
            for z in (z0, z1 - s): self.tall((x, y0, z), (x + s, y1, z + s), tex, skip, edge)

    def lamp(self, x, y, z, w=4, h=4, side='n'):
        """A lit window one pixel proud of a wall; (x, y) its lower corner, z the wall."""
        g = self.glow()
        if side == 'n': self.box(g, (x, y, z - 1), (x + w, y + h, z), {'n': 'lamp', 'all': 'copper'}, 's', 'n')
        elif side == 's': self.box(g, (x, y, z), (x + w, y + h, z + 1), {'s': 'lamp', 'all': 'copper'}, 'n', 's')

    def done(self, **kw):
        self.save(**kw)
        facing_state(self.id)


def studs(n, width, y, s=4, gap=4, tex='iron'):
    x = (width - n * s - (n - 1) * gap) // 2
    return [(x + k * (s + gap), y, x + k * (s + gap) + s, y + s, tex) for k in range(n)]


# ------------------------------------------------------------------------------------------------------- drills
def burner_drill():
    """Four posts and a cap. An iron weight is hauled up between them on its chain and dropped; the fire burns at the back."""
    m = Machine('burner_drill', 0, 2)
    b = m.b
    for a, c, s in (((0, 0, 0), (16, 2, 3), ''), ((0, 0, 13), (16, 2, 16), ''), ((0, 0, 3), (3, 2, 13), 'ns'), ((13, 0, 3), (16, 2, 13), 'ns')): m.box(b, a, c, 'deep', s)
    m.box(b, (3, .25, 3), (13, .25, 13), {'u': 'dark'}, 'nswed')
    m.posts(0, 0, 16, 16, 2, 24, 3, 'deep', edge='lr')
    for x, f in ((1, 'e'), (13, 'w')): m.box(b, (x, 2, 3), (x + 2, 24, 13), 'tuff_bricks', 'udns', edge='')
    m.box(b, (3, 2, 12), (13, 24, 15), {'s': 'tuff_bricks', 'n': 'dark'}, 'udwe', edge='', marks={'s': [(1, 2, 9, 9, 'hole')]})
    m.box(b, (0, 24, 0), (16, 28, 16), 'stone', marks={'n': [(6, 0, 10, 4, 'copper')]}); m.box(b, (3, 28, 3), (13, 32, 13), 'deep_bricks', 'd', marks={'u': [(3, 3, 7, 7, 'hole')]})
    m.box(m.glow(), (5, 5, 15), (11, 10, 16), {'s': 'fire', 'all': 'iron'}, 'n', 's'); m.box(m.glow(), (4, 18, 11), (12, 22, 12), {'n': 'fire'}, 'sudwe', 'n')
    w = m.bone('weight', 'root')
    m.box(w, (4, 1, 2), (12, 9, 10), 'iron', marks={'n': [(2, 2, 6, 6, 'deep')]}); m.box(w, (7, 9, 5), (9, 24, 7), 'beam', 'ud', edge='lr')
    m.anim('work', 1.8, [(w, 'pos', [(0, 0, 0, 0), (1.2, 0, 7, 0), (1.35, 0, 7, 0), (1.47, 0, 0, 0), (1.8, 0, 0, 0)], 'smooth')])
    m.done(particle='tuff_bricks')


def bore():
    """A gate of stone towers. An iron shaft with a stepped bit is drawn up under the lintel, turns, and drops down its hole."""
    m = Machine('bore', 1, 3)
    b = m.b
    for a, c, s in (((-16, 0, -16), (32, 4, 1), ''), ((-16, 0, 15), (32, 4, 32), ''), ((-16, 0, 1), (1, 4, 15), 'ns'), ((15, 0, 1), (32, 4, 15), 'ns')):
        m.box(b, a, c, {'side': 'deep_bricks', 'u': 'deep', 'd': 'deep'}, s, edge='ud' if s else 'udlr', marks={'n': [(21, 0, 27, 4, 'copper')]} if a == (-16, 0, -16) else None)
    m.box(b, (1, .25, 1), (15, .25, 15), {'u': 'dark'}, 'nswed')
    for x in (-16, 20):
        m.tall((x + 1, 4, -5), (x + 11, 36, 21), 'tuff_bricks', 'ud', '')
        m.posts(x, -6, x + 12, 22, 8, 36, 4, 'deep')
        m.box(b, (x, 4, -6), (x + 12, 8, 22), 'deep', 'd')
    m.tall((-16, 36, -8), (32, 44, 24), 'stone', marks={'n': [(18, 2, 30, 6, 'iron')]}); m.tall((-10, 44, -2), (26, 48, 18), 'deep_bricks', 'd')
    for x in (-12, 24): m.lamp(x, 38, -8)
    for x in (-12, 24): m.lamp(x, 38, 24, side='s')
    s = m.bone('shaft', 'root', (8, 0, 8))
    m.box(s, (4, 8, 4), (12, 38, 12), 'iron', 'u'); m.box(s, (2, 2, 2), (14, 8, 14), 'copper'); m.box(s, (4, -2, 4), (12, 2, 12), 'iron', 'u')
    m.box(s, (3, 24, 3), (13, 28, 13), 'deep')
    m.anim('work', 2.4, [(s, 'pos', [(0, 0, 0, 0), (1.5, 0, 12, 0), (1.7, 0, 12, 0), (1.85, 0, 0, 0), (2.4, 0, 0, 0)], 'smooth'),
                         (s, 'rot', [(0, 0, 0, 0), (.3, 0, 0, 0), (1.5, 0, 90, 0), (2.4, 0, 90, 0)], 'smooth')])
    m.done(particle='deep_bricks')


# ------------------------------------------------------------------------------------------------------- kilns
def stone_kiln():
    """A brick stove with a square mouth full of fire. An iron shutter sinks and rises in front of it."""
    m = Machine('stone_kiln', 0, 2)
    b = m.b
    m.box(b, (0, 0, 0), (16, 2, 16), 'deep')
    for x in (0, 12): m.box(b, (x, 2, 0), (x + 4, 14, 16), 'tuff_bricks', 'du', edge='dlr' if x else 'dlr', marks={'n': [(0, 4, 3, 8, 'copper')]} if x else None)
    m.box(b, (4, 2, 7), (12, 14, 16), {'s': 'tuff_bricks', 'n': 'dark'}, 'duwe', edge='d'); m.box(b, (4, 11, 0), (12, 14, 7), {'n': 'stone', 'd': 'dark'}, 'uwes')
    m.box(b, (0, 14, 0), (16, 16, 16), 'stone')
    m.box(b, (2, 16, 2), (14, 24, 14), 'tuff_bricks', 'ud'); m.box(b, (1, 24, 1), (15, 26, 15), 'stone')
    m.box(b, (4, 26, 4), (12, 32, 12), 'deep_bricks', 'd', marks={'u': [(2, 2, 6, 6, 'hole')]})
    m.box(m.glow(), (4, 2, 6), (12, 11, 7), {'n': 'fire'}, 'sudwe', 'n')
    sh = m.bone('shutter', 'root')
    m.box(sh, (4, 9, 1), (12, 13, 3), 'iron')
    m.anim('work', 3.0, [(sh, 'pos', [(0, 0, 0, 0), (1.5, 0, -3, 0), (3, 0, 0, 0)], 'smooth')])
    m.done(particle='tuff_bricks')


def arc_kiln():
    """A bunker in two storeys, copper above and dark brick below; a white-hot block runs to and fro in the slot between."""
    m = Machine('arc_kiln', 1, 2)
    b = m.b
    m.box(b, (-16, 0, -16), (32, 2, 32), 'deep')
    m.box(b, (-14, 2, -14), (30, 10, 30), 'deep_bricks', 'd', edge='', marks={'n': [(18, 2, 26, 7, 'copper')]})
    m.posts(-16, -16, 32, 32, 2, 26, 6, 'deep')
    m.box(b, (-8, 10, -8), (24, 18, 24), 'dark', 'ud', edge='')
    m.box(b, (-15, 18, -15), (31, 26, 31), {'side': 'copper', 'd': 'dark'}, 'u', edge=''); m.box(b, (-16, 26, -16), (32, 30, 32), 'stone'); m.box(b, (-10, 30, -10), (26, 32, 26), 'copper', 'd')
    l = m.bone('arc', 'root')
    for z, s in ((-11, 'n'), (24, 's')): m.box(l, (-7, 11, z), (3, 17, z + 3), {s: 'lamp', 'all': 'iron'}, '', s)
    m.anim('work', 3.0, [(l, 'pos', [(0, 0, 0, 0), (1.5, 20, 0, 0), (3, 0, 0, 0)], 'smooth')])
    m.done(particle='deep_bricks')


# ------------------------------------------------------------------------------------------------------- fabricators
def press(m, x0, x1, z0, z1, top, thick, floor, stem, length, tex='iron'):
    """A block that hangs under the roof at height `top` and comes down on the bed at height `floor`."""
    p, stroke = m.bone('press', 'root'), top - thick - floor
    m.box(p, (x0, top - thick, z0), (x1, top, z1), tex); m.box(p, (8 - stem, top, 8 - stem), (8 + stem, top + stroke, 8 + stem), 'beam', 'ud', edge='lr')
    m.anim('work', length, [(p, 'pos', [(0, 0, 0, 0), (length * .3, 0, 0, 0), (length * .5, 0, -stroke, 0), (length * .62, 0, -stroke, 0), (length, 0, 0, 0)], 'smooth')])


def cabinet(m, y0, y1, wall, post, mouth=(1, 15), inset=2):
    """The lower half of a 3x3 machine: four corner posts, panelled walls, a mouth in the front. Front wall at z = -16 + inset."""
    b, f, g, (x0, x1) = m.b, -16 + inset, 32 - inset, mouth
    m.box(b, (f, y0, f + 6), (g, y1, g), wall, 'ud', edge='')
    m.box(b, (f, y0, f), (x0, y1, f + 6), wall, 'uds', edge=''); m.box(b, (x1, y0, f), (g, y1, f + 6), wall, 'uds', edge='')
    m.box(b, (x0, y0, f), (x1, y0 + 2, f + 6), 'deep', 'dwes'); m.box(b, (x0, y0 + 2, f + 5.75), (x1, y1, f + 6), {'n': 'dark'}, 'uswed', edge='')


def stone_fabricator():
    """Cobble and cut stone: a cabinet with a mouth, four posts, a heavy slab on top, an iron press in the gap. One stud."""
    m = Machine('stone_fabricator', 1, 2)
    b = m.b
    m.box(b, (-16, 0, -16), (32, 2, 32), 'deep')
    cabinet(m, 2, 10, 'cobble', 'stone_bricks')
    m.posts(-16, -16, 32, 32, 2, 24, 6, 'stone_bricks')
    m.box(b, (-15, 10, -15), (31, 12, 31), {'side': 'stone', 'u': 'stone', 'd': 'dark'}); m.box(b, (-1, 12, -1), (17, 14, 17), 'deep', 'd')
    m.box(b, (-16, 24, -16), (32, 30, 32), 'stone', marks={f: studs(1, 48, 1) for f in 'nswe'})
    m.box(b, (-10, 30, -10), (26, 32, 26), 'cobble', 'd')
    for x in (-8, 20): m.lamp(x, 4, -14)
    m.box(b, (6, 10, -16), (10, 12, -15), 'copper')
    press(m, 0, 16, 0, 16, 24, 6, 14, 3, 3.0)
    m.done(particle='cobble')


def iron_fabricator():
    """Framed iron plate: two walls instead of posts, a deeper roof, a long press between them. Two studs."""
    m = Machine('iron_fabricator', 1, 2)
    b = m.b
    m.box(b, (-16, 0, -16), (32, 2, 32), 'deep')
    cabinet(m, 2, 10, 'iron', 'iron')
    m.box(b, (-15, 10, -15), (31, 12, 31), {'side': 'deep', 'u': 'deep', 'd': 'dark'}); m.box(b, (0, 12, -6), (16, 14, 22), 'iron', 'd')
    for x in (-16, 24): m.box(b, (x, 2, -16), (x + 8, 22, 32), 'iron', 'ud', edge='lr')
    m.box(b, (-16, 22, -16), (32, 30, 32), 'iron', marks={f: studs(2, 48, 2, tex='deep') for f in 'nswe'}); m.box(b, (-12, 30, -12), (28, 32, 28), 'deep', 'd')
    for x in (-6, 18): m.lamp(x, 4, -14)
    m.box(b, (6, 10, -16), (10, 12, -15), 'copper')
    press(m, 1, 15, -6, 22, 22, 6, 14, 3, 2.4, 'deep')
    m.done(particle='iron')


def diamond_fabricator():
    """Deep stone towers plated with diamond carry a roof as thick as a wall; a diamond press. Three studs."""
    m = Machine('diamond_fabricator', 1, 2)
    b = m.b
    m.box(b, (-16, 0, -16), (32, 2, 32), 'deep')
    cabinet(m, 2, 10, 'deep_bricks', 'deep')
    plate = {f: [(2, 4, 8, 18, 'diamond')] for f in 'nswe'}
    for x in (-16, 22):
        for z in (-16, 22): m.box(b, (x, 2, z), (x + 10, 22, z + 10), 'deep', 'ud', edge='lr', marks=plate)
    m.box(b, (-15, 10, -15), (31, 12, 31), {'side': 'deep', 'u': 'deep', 'd': 'dark'}); m.box(b, (-2, 12, -2), (18, 14, 18), 'deep', 'd')
    m.box(b, (-16, 22, -16), (32, 30, 32), 'deep', marks={f: studs(3, 48, 2, tex='diamond') for f in 'nswe'}); m.box(b, (-12, 30, -12), (28, 32, 28), 'diamond', 'd')
    for x in (-5, 17): m.lamp(x, 4, -14)
    m.box(b, (6, 10, -16), (10, 12, -15), 'copper')
    press(m, 0, 16, 0, 16, 22, 6, 14, 3, 2.0, 'diamond')
    m.done(particle='deep')


# ------------------------------------------------------------------------------------------------------- fluids
def mixer():
    """A copper vat with clipped corners and iron hoops. Behind its tall window wooden paddles turn on an iron post."""
    m = Machine('mixer', 1, 3)
    b = m.b
    m.box(b, (-16, 0, -16), (32, 4, 32), {'side': 'deep_bricks', 'u': 'deep', 'd': 'deep'}, marks={'n': [(21, 0, 27, 4, 'copper')]})
    for x, s in ((-15, 'e'), (23, 'w')): m.tall((x, 4, -7), (x + 8, 40, 23), {'side': 'copper', s: 'dark'}, 'ud')
    m.tall((-7, 4, 23), (23, 40, 31), {'side': 'copper', 'n': 'dark'}, 'ud')
    for x in (-7, 16): m.tall((x, 4, -15), (x + 7, 40, -11), {'side': 'copper', 's': 'dark'}, 'ud', 'l' if x > 0 else 'r')
    for x, s in ((-7, 'e'), (23, 'w')): m.tall((x, 4, -11), (x, 40, -7), {'w': 'copper', 'e': 'copper'}, 'nsud' + s, '') ; m.tall((x, 4, -11), (x, 40, -7), {s: 'dark'}, 'nsud', '')
    m.tall((0, 4, -15), (16, 8, -11), 'copper', 'dwe', 'u'); m.tall((0, 36, -15), (16, 40, -11), 'copper', 'uwe', 'd')
    m.box(b, (-7, 4, -11), (23, 4.25, 23), {'u': 'dark'}, 'dnswe')
    for y in (12, 30):  # hoops, broken at the window
        m.box(b, (-16, y, -8), (-14, y + 2, 24), 'iron'); m.box(b, (30, y, -8), (32, y + 2, 24), 'iron'); m.box(b, (-8, y, 30), (24, y + 2, 32), 'iron')
        m.box(b, (-8, y, -16), (-1, y + 2, -14), 'iron'); m.box(b, (17, y, -16), (24, y + 2, -14), 'iron')
    u = m.up()
    m.box(u, (-16, 40, -8), (32, 44, 24), {'side': 'stone', 'u': 'stone', 'd': 'dark'}); m.box(u, (-8, 40, -16), (24, 44, -8), {'side': 'stone', 'u': 'stone', 'd': 'dark'}, 's'); m.box(u, (-8, 40, 24), (24, 44, 32), {'side': 'stone', 'u': 'stone', 'd': 'dark'}, 'n')
    m.box(u, (0, 44, 0), (16, 48, 16), 'iron', 'd')
    for x in (-6, 18): m.lamp(x, 20, -15)
    p = m.bone('blade', 'root', (8, 4, 8))
    m.box(p, (6, 5, 6), (10, 40, 10), 'iron', 'ud', edge='lr')
    for y, along in ((8, 'x'), (18, 'z'), (28, 'x')):
        for s in (-1, 1):
            lo, hi = (10, 21) if s > 0 else (-5, 6)
            m.box(p, *(((lo, y, 7), (hi, y + 6, 9)) if along == 'x' else ((7, y, lo), (9, y + 6, hi))), 'planks')
    m.anim('work', 3.0, [(p, 'rot', [(0, 0, 0, 0), (3, 0, 360, 0)], 'linear')])
    m.done(particle='copper')


def still():
    """Three square brick towers of falling height, joined by copper pipe; their copper lids lift in turn over the fire."""
    m = Machine('still', 1, 4)
    b = m.b
    m.box(b, (-16, 0, -16), (32, 4, 32), {'side': 'deep_bricks', 'u': 'deep', 'd': 'deep'}, marks={'n': [(21, 0, 27, 4, 'copper')]})
    chans = []
    for i, (x0, z0, w, top, wall) in enumerate(((-15, 7, 24, 54, 'tuff_bricks'), (13, 13, 18, 38, 'stone_bricks'), (13, -15, 18, 24, 'tuff_bricks'))):
        x1, z1 = x0 + w, z0 + w
        m.tall((x0 + 1, 4, z0 + 1), (x1 - 1, top, z1 - 1), wall, 'ud', ''); m.posts(x0, z0, x1, z1, 4, top, 4, 'deep')
        m.tall((x0, top, z0), (x1, top + 2, z1), {'side': 'stone', 'u': 'dark', 'd': 'stone'})
        l = m.bone(f'lid{i}', 'root')
        m.box(l, (x0, top + 2, z0), (x1, top + 6, z1), 'copper'); m.box(l, (x0 + 6, top + 6, z0 + 6), (x1 - 6, top + 8, z1 - 6), 'iron', 'd')
        m.box(l, (x0 + 2, top - 4, z0 + 2), (x1 - 2, top + 2, z1 - 2), 'fire', 'ud', 'a')
        chans.append((l, 'pos', [(0, 0, 0, 0)] * (i > 0) + [(i * .8, 0, 0, 0), (i * .8 + .5, 0, 4, 0), (i * .8 + 1.1, 0, 4, 0), (i * .8 + 1.5, 0, 0, 0)] + [(3.6, 0, 0, 0)], 'smooth'))
    m.box(b, (8, 24, 18), (14, 30, 24), 'copper', 'we'); m.box(b, (19, 14, 2), (25, 20, 14), 'copper', 'ns')
    m.lamp(19, 8, -15, 6, 6)
    m.anim('work', 3.6, chans)
    m.done(particle='tuff_bricks')


def intake_pump():
    """A stone block with a square mouth and a wooden paddle wheel in it."""
    m = Machine('intake_pump', 0, 1)
    b = m.b
    for x in (0, 13): m.box(b, (x, 2, 0), (x + 3, 14, 16), 'stone_bricks', 'ud', edge='lr')
    m.box(b, (0, 0, 0), (16, 2, 16), 'deep'); m.box(b, (0, 14, 1), (16, 16, 16), 'copper')
    for x in (0, 10): m.box(b, (x, 14, 0), (x + 6, 16, 1), 'copper', 's')
    m.box(m.glow(), (6, 14, 0), (10, 16, 1), {'n': 'lamp', 'all': 'copper'}, 'swe', 'n')
    m.box(b, (3, 2, 12), (13, 14, 16), {'s': 'stone_bricks', 'n': 'dark'}, 'udwe', edge='', marks={'s': [(2, 3, 8, 9, 'copper')]})
    p = m.bone('paddle', 'root', (8, 8, 6))
    m.box(p, (4, 3, 5), (12, 13, 7), 'planks'); m.box(p, (4, 7, 1), (12, 9, 5), 'planks'); m.box(p, (4, 7, 7), (12, 9, 11), 'planks')
    m.anim('work', 2.4, [(p, 'rot', [(0, 0, 0, 0), (2.4, -360, 0, 0)], 'linear')])
    m.done(particle='stone_bricks')


def seep_jack():
    """Two walls of brick like a great vice; a cobbled weight bound in iron rides up between them and sinks on the seep."""
    m = Machine('seep_jack', 1, 3)
    b = m.b
    m.box(b, (-16, 0, -16), (32, 4, 32), {'side': 'deep_bricks', 'u': 'deep', 'd': 'deep'}, marks={'n': [(21, 0, 27, 4, 'copper')]})
    for x in (-16, 22):
        m.tall((x + 1, 4, -9), (x + 9, 44, 25), 'stone_bricks', 'ud', '')
        for z in (-10, 22): m.tall((x, 4, z), (x + 10, 44, z + 4), 'deep', 'ud', 'lr')
        m.tall((x, 44, -10), (x + 10, 48, 26), 'stone')
    for x in (-6, 20): m.tall((x, 4, 6), (x + 2, 44, 10), 'iron', 'ud' + ('w' if x < 0 else 'e'), 'lr')  # guide rails
    m.box(b, (4, 6, 24), (12, 14, 30), 'copper', 's'); m.box(b, (3, 5, 30), (13, 15, 32), 'iron')
    for x in (-13, 25): m.lamp(x, 24, -10)
    w = m.bone('weight', 'root')
    m.box(w, (-4, 5, -4), (20, 21, 20), 'cobble'); m.box(w, (-5, 8, -5), (21, 11, 21), 'iron'); m.box(w, (-5, 15, -5), (21, 18, 21), 'iron')
    m.box(w, (4, 21, 4), (12, 25, 12), 'deep', 'd')
    m.anim('work', 3.6, [(w, 'pos', [(0, 0, 0, 0), (1.6, 0, 18, 0), (2.0, 0, 18, 0), (3.2, 0, 0, 0), (3.6, 0, 0, 0)], 'smooth')])
    m.done(particle='stone_bricks')


# ------------------------------------------------------------------------------------------------------- power
def boiler():
    """A long copper vat in dark stone ribs, a fire door in front; the iron slab along its back lifts as it breathes."""
    m = Machine('boiler', 1, 2)
    b = m.b
    m.box(b, (-16, 0, -16), (32, 2, 32), 'deep')
    m.box(b, (-13, 2, -12), (29, 16, 30), 'copper', 'udn', edge=''); m.box(b, (-13, 16, -12), (29, 16, 30), {'u': 'copper'}, 'dnswe'); m.box(b, (-7, 16, -12), (23, 24, 30), 'copper', 'dn', edge='')
    for z in (4, 16, 27): m.box(b, (-16, 2, z), (32, 18, z + 5), 'deep', 'd'); m.box(b, (-10, 18, z), (26, 26, z + 5), 'deep', 'd')
    # the front rib, with the fire door in it
    for x, e in ((-16, 'rl'), (18, 'rl')): m.box(b, (x, 2, -16), (x + 14, 18, -10), 'deep', 'd', edge='u' + e, marks={'n': [(4, 5, 10, 11, 'copper')]} if x > 0 else None)
    m.box(b, (-2, 12, -16), (18, 18, -10), 'deep', 'we', edge='ud'); m.box(b, (-10, 18, -16), (26, 26, -10), 'deep', 'd')
    m.box(b, (-2, 2, -11), (18, 12, -10), {'n': 'dark'}, 'suwed', edge='')
    g = m.glow()
    m.box(g, (-2, 2, -13), (18, 12, -12), {'n': 'fire'}, 'sudwe', 'n')
    for x in (1, 7, 13): m.box(b, (x, 2, -15), (x + 2, 12, -13), 'iron', 'ud', edge='lr')
    l = m.bone('lid', 'root')
    m.box(l, (-6, 26, -14), (22, 30, 30), 'iron'); m.box(l, (0, 30, 2), (16, 32, 14), 'deep', 'd'); m.box(l, (-4, 21, -12), (20, 26, 28), 'fire', 'ud', 'a')
    m.anim('work', 2.8, [(l, 'pos', [(0, 0, 0, 0), (1.2, 0, 3, 0), (2.8, 0, 0, 0)], 'smooth')])
    m.done(particle='copper')


def steam_engine():
    """A heavy lintel reaches out from a brick back wall, over one great iron wheel."""
    m = Machine('steam_engine', 1, 2)
    b = m.b
    m.box(b, (-16, 0, -16), (32, 2, 32), 'deep')
    m.box(b, (-15, 2, 17), (31, 24, 31), 'tuff_bricks', 'ud', edge='')
    for x in (-16, 26): m.box(b, (x, 2, 16), (x + 6, 24, 32), 'deep', 'ud', edge='lr')
    m.box(b, (-16, 24, -14), (32, 30, 32), 'stone', marks={'n': [(14, 1, 18, 5, 'iron'), (30, 1, 34, 5, 'iron')]}); m.box(b, (-10, 30, -4), (26, 32, 26), 'tuff_bricks', 'd')
    m.box(b, (-16, 2, -16), (-6, 8, -6), 'deep_bricks', 'd', marks={'n': [(3, 1, 8, 5, 'copper')]}); m.box(b, (22, 2, -16), (32, 8, -6), 'deep_bricks', 'd')
    w = m.bone('wheel', 'root', (8, 13, 2))
    holes = [(2, 2, 5, 6, 'hole'), (15, 2, 18, 6, 'hole')]
    m.wheel(w, (8, 13, 2), 'z', 10, 12, 'plate', {'n': holes})
    m.box(w, (4, 9, -6), (12, 17, -4), 'deep', 's'); m.box(w, (6, 11, 8), (10, 15, 17), 'iron', 'ns')
    m.box(w, (6, 18, -5), (10, 22, -4), {'n': 'lamp', 'all': 'copper'}, 's', 'n')
    m.anim('work', 2.0, [(w, 'rot', [(0, 0, 0, 0), (2, 0, 0, 360)], 'linear')])
    m.done(particle='tuff_bricks')


def sunplate():
    """A thick plate of night-blue sun glass in an iron rim, tipping on a stepped stone wedge after the sun."""
    m = Machine('sunplate', 1, 1)
    b = m.b
    m.box(b, (-16, 0, -4), (32, 2, 20), 'deep'); m.box(b, (-12, 2, 0), (28, 6, 16), 'stone_bricks', 'd', marks={'n': [(17, 0, 23, 4, 'copper')]}); m.box(b, (-12, 6, 4), (28, 10, 12), 'stone', 'd')
    p = m.bone('plate', 'root', (8, 10, 8))
    m.box(p, (-16, 10, -16), (32, 14, 32), {'side': 'iron', 'd': 'iron', 'u': 'iron'}); m.box(p, (-12, 14, -12), (28, 14.25, 28), {'u': 'cells'}, 'dnswe')
    m.box(p, (4, 10, -17), (12, 14, -16), {'n': 'lamp', 'all': 'copper'}, 's', 'n')
    m.anim('work', 8.0, [(p, 'rot', [(0, -10, 0, 0), (4, 10, 0, 0), (8, -10, 0, 0)], 'smooth')])
    m.done(particle='iron')


def flywheel():
    """A great iron wheel lies between two stone piers and runs through a slot in each. `work` is one turn."""
    m = Machine('flywheel', 1, 2)
    b = m.b
    m.box(b, (-16, 0, -16), (32, 2, 32), 'deep'); m.box(b, (0, 2, 0), (16, 10, 16), 'deep_bricks', 'd')
    for x, out in ((-16, -16), (20, 30)):
        m.box(b, (x, 2, -8), (x + 12, 10, 24), 'stone_bricks', 'd', marks={'n': [(3, 1, 9, 6, 'copper')]} if x > 0 else None); m.box(b, (out, 10, -8), (out + 2, 20, 24), 'deep', 'ud', edge='lr')
        m.box(b, (x, 20, -8), (x + 12, 28, 24), 'stone_bricks'); m.box(b, (x, 28, -8), (x + 12, 32, 24), 'stone', 'd')
    w = m.bone('wheel', 'root', (8, 15, 8))
    holes = [(4, 5, 11, 11, 'hole'), (29, 5, 36, 11, 'hole')]
    m.wheel(w, (8, 15, 8), 'y', 20, 8, 'plate', {'u': holes}); m.box(w, (2, 19, 2), (14, 23, 14), 'copper', 'd')
    m.box(w, (5, 19, -10), (11, 20, -4), {'u': 'lamp', 'all': 'copper'}, 'd', 'u'); m.box(w, (5, 13, -13), (11, 17, -12), {'n': 'lamp', 'all': 'copper'}, 's', 'n')
    m.anim('work', 4.0, [(w, 'rot', [(0, 0, 0, 0), (4, 0, 360, 0)], 'linear')])
    m.done(particle='iron')


def reckoner():
    """A card catalogue that widens as it climbs. Punched cards stand in its pigeon-holes; a row of iron shutters clacks."""
    m = Machine('reckoner', 1, 2)
    b = m.b
    m.box(b, (-6, 0, -6), (22, 4, 22), 'deep'); m.box(b, (-10, 4, -10), (26, 10, 26), 'deep_bricks', marks={'n': [(15, 1, 21, 5, 'copper')]})
    row = lambda width, n, y0, y1, k='slot', gap=3, w=5: [((width - n * w - (n - 1) * gap) // 2 + q * (w + gap), y0, (width - n * w - (n - 1) * gap) // 2 + q * (w + gap) + w, y1, k) for q in range(n)]
    m.box(b, (-13, 10, -13), (29, 18, 29), 'planks', marks={f: row(42, 4, 1, 7) for f in 'nswe'})
    m.box(b, (-15, 18, -15), (31, 28, 31), 'planks', 'u', edge='', marks={'n': row(46, 5, 1, 9, 'hole'), **{f: row(46, 5, 1, 9) for f in 'swe'}})
    m.posts(-16, -16, 32, 32, 16, 28, 4, 'deep', 'u', 'udlr'); m.box(b, (-16, 28, -16), (32, 32, 32), 'stone')
    g, sh = m.glow(), m.bone('shutter', 'root')
    for x0, y0, x1, y1, _ in row(46, 5, 1, 9):
        x = 31 - x1
        m.box(g, (x, 18 + y0, -15.5), (x + 5, 18 + y1, -15.25), {'n': 'lamp'}, 'sudwe', 'n'); m.box(sh, (x + 1, 18 + y0, -16), (x + 4, 18 + y1, -15.5), 'iron', 's')
    keys, pos = [(0, 0, 0, 0)], 0
    for t, p in ((.3, 1), (.6, -1), (1.2, 2), (1.5, 0), (2.1, -2), (2.7, 0)): keys += [(t, pos, 0, 0), (round(t + .1, 3), p, 0, 0)]; pos = p
    m.anim('work', 3.0, [(sh, 'pos', keys + [(3, 0, 0, 0)], 'linear')])
    m.done(particle='planks')


ALL = [burner_drill, bore, stone_kiln, arc_kiln, stone_fabricator, iron_fabricator, diamond_fabricator, mixer, still, intake_pump, seep_jack,
       boiler, steam_engine, sunplate, flywheel, reckoner]


def build():
    for f in ALL: f()
