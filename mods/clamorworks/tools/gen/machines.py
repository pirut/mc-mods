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
def bore():
    """A gate of stone towers. An iron shaft with a stepped bit is drawn up under the lintel, turns, and drops down its hole."""
    m = Machine('bore', 1, 3)
    b = m.b
    for a, c, s in (((-16, 0, -16), (32, 4, 1), ''), ((-16, 0, 15), (32, 4, 32), ''), ((-16, 0, 1), (1, 4, 15), 'ns'), ((15, 0, 1), (32, 4, 15), 'ns')):
        m.box(b, a, c, {'side': 'deep_bricks', 'u': 'deep', 'd': 'deep'}, s, edge='ud' if s else 'udlr', marks={'n': [(21, 0, 27, 4, 'copper')]} if a == (-16, 0, -16) else None)
    m.box(b, (1, 0, 1), (15, 0, 15), {'u': 'dark'}, 'nswed')
    for x in (-16, 20):
        m.tall((x + 1, 4, -5), (x + 11, 36, 21), 'tuff_bricks', 'ud', '')
        m.posts(x, -6, x + 12, 22, 4, 36, 4, 'deep')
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
    m.box(sh, (4, 7, 1), (12, 13, 3), {'n': 'iron', 's': 'iron', 'all': 'iron'})
    m.anim('work', 3.0, [(sh, 'pos', [(0, 0, 0, 0), (1.5, 0, -3, 0), (3, 0, 0, 0)], 'smooth')])
    m.done(particle='tuff_bricks')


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
    m.box(b, (x0, y0, f), (x1, y0 + 2, f + 6), 'deep', 'dwes'); m.box(b, (x0, y0 + 2, f + 5.99), (x1, y1, f + 6), {'n': 'dark'}, 'uswed', edge='')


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
    m.box(b, (-16, 22, -16), (32, 30, 32), 'iron', marks={f: studs(2, 48, 2) for f in 'nswe'}); m.box(b, (-12, 30, -12), (28, 32, 28), 'deep', 'd')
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


ALL = [bore, stone_kiln, stone_fabricator, iron_fabricator, diamond_fabricator]


def build():
    for f in ALL: f()
