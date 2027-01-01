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
    """A three-legged rig with a drill point two blocks long that turns and plunges into the ore; a tray of ore in front."""
    m = Machine('bore', 1, 3)
    b = m.b
    # broken ore round the hole
    m.box(b, (0, .25, 0), (16, .25, 16), {'u': 'dark'}, 'nswed')
    for a, c in (((-6, 0, -3), (0, 4, 7)), ((-4, 0, 7), (3, 6, 16)), ((3, 0, 14), (13, 4, 20)), ((13, 0, 9), (20, 6, 17)), ((15, 0, -2), (21, 4, 9)), ((-9, 0, 9), (-4, 3, 15)), ((20, 0, 4), (25, 3, 10))): m.box(b, a, c, 'ore', 'd')
    # tray
    m.box(b, (-6, 0, -16), (22, 7, -14), {'side': 'planks', 'u': 'beam'}); m.box(b, (-6, 0, -6), (22, 7, -4), {'side': 'planks', 'u': 'beam'})
    for x in (-6, 20): m.box(b, (x, 0, -14), (x + 2, 7, -6), {'side': 'planks', 'u': 'beam'}, 'ns')
    m.box(b, (-4, 0, -14), (20, 4, -6), {'u': 'ore'}, 'nswed')
    for a, c in (((-3, 4, -13), (4, 8, -7)), ((12, 4, -12), (19, 9, -6.5)), ((5, 4, -9), (11, 7, -6.2))): m.box(b, a, c, 'ore', 'd')
    m.bone('item', 'root', (8, 9, -11), (20, 0, 0))
    # the motor on three legs: one to each side and one behind, so that nothing stands before the drill
    u = m.up()
    m.box(u, (-4, 36, -4), (20, 38, 20), 'iron'); m.box(u, (-2, 38, -2), (18, 48, 18), 'sheet', 'd')
    for x in (-4, 16): m.box(u, (x, 38, -3), (x + 4, 46, 1), 'deep', 'd')
    m.box(u, (2, 36, -6), (14, 48, -4), {'n': 'sign_pick', 'all': 'iron'}); m.box(u, (2, 48, 2), (14, 48.25, 14), {'u': 'sign_pick'}, 'dnswe')
    g = m.glow()
    for x in (-4, 16): m.box(g, (x, 40, -4), (x + 4, 44, -3), {'n': 'lamp', 'all': 'iron'}, 's', 'n')
    for i, (yaw, fx, fz) in enumerate(((0, 8, 27), (90, 27, 8), (-90, -11, 8))):
        leg = m.bone(f'leg{i}', 'root', (fx, 3, fz), (-22.5, yaw, 0))
        m.box(leg, (fx - 3, 1, fz - 3), (fx + 3, 41, fz + 3), 'beam', 'ud', edge='lr'); m.box(leg, (fx - 4, 16, fz - 4), (fx + 4, 19, fz + 4), 'iron')
        m.box(b, (fx - 5, 0, fz - 5), (fx + 5, 4, fz + 5), 'deep')
    d = m.bone('shaft', 'root', (8, 0, 8))
    m.round(d, (8, 39, 8), 'y', 4, 14, 'iron', 2, skip='b'); m.round(d, (8, 33.5, 8), 'y', 9, 3, 'sheet', 3)
    # the point: a dark core that widens in steps, and one bright iron thread winding up it
    for k, r in enumerate((1, 2, 4, 5, 7, 8)): m.round(d, (8, 2.5 + 5 * k, 8), 'y', r, 5, 'deep', 1 if r < 4 else 2, skip='f' if k > 2 else '')
    n, pitch = 11, 9
    for k in range(int(30 / pitch * n)):
        y, an = k * pitch / n, 360 / n * k
        r = 2.6 + y * .34
        half = max(1.2, (r + .3) * math.tan(math.pi / n))
        m.box(d, (8 - half, y, 8 + max(0, r - 4)), (8 + half, y + 3, 8 + r), {'u': 'plate', 's': 'plate', 'w': 'plate', 'e': 'plate', 'd': 'deep'}, 'n', rot=('y', -an), org=(8, 0, 8))
    m.anim('work', 2.0, [(d, 'rot', [(0, 0, 0, 0), (2, 0, 720, 0)], 'linear'), (d, 'pos', [(0, 0, 0, 0), (1, 0, -5, 0), (2, 0, 0, 0)], 'smooth')])
    m.done(particle='deep')


# ------------------------------------------------------------------------------------------------------- kilns
def puffs(m, at, n, length, size, tex):
    """n balls of smoke that grow out of a pipe at `at`, climb and shrink to nothing, one after the other. Returns their channels."""
    (x, y, z), out, K = at, [], 16
    for i in range(n):
        q = m.bone(f'puff{i}', 'root', at)
        m.box(q, (x - 4, y - 3, z - 4), (x + 4, y + 3, z + 4), tex); m.box(q, (x - 2, y + 1, z - 2), (x + 5, y + 6, z + 5), tex)
        ts = [(round(k * length / K, 4), (k / K + i / n) % 1) for k in range(K + 1)]
        grow = lambda p: size * ((.55 + .75 * p / .8) if p < .8 else 1.3 * (1 - p) / .2 + .02)
        out += [(q, 'scale', [(t, *[round(grow(p), 3)] * 3) for t, p in ts], 'linear'), (q, 'pos', [(t, round(1.6 * math.sin(6 * p), 2), round(2 + 14 * p, 2), 0) for t, p in ts], 'linear')]
    return out


def stone_kiln():
    """A stone oven: a wide arched mouth full of fire with the item in it, and a tall chimney."""
    m = Machine('stone_kiln', 0, 2)
    b = m.b
    m.box(b, (0, 0, 0), (16, 2, 16), 'stone')
    for x in (0, 14): m.box(b, (x, 2, 0), (x + 2, 15, 16), 'cobble', 'ud', edge='lr')
    m.box(b, (2, 2, 11), (14, 15, 16), {'s': 'cobble', 'n': 'dark'}, 'udwe', edge='')
    # the arch: light cut stone stepping in
    for a, c in (((2, 8, 0), (4, 15, 4)), ((12, 8, 0), (14, 15, 4)), ((4, 10, 0), (6, 15, 4)), ((10, 10, 0), (12, 15, 4)), ((6, 12, 0), (10, 15, 4))): m.box(b, a, c, {'n': 'stone', 'all': 'stone'}, 's', edge='d')
    m.box(b, (0, 15, 0), (16, 18, 16), 'stone')
    m.box(b, (2, 18, 4), (14, 20, 16), 'cobble', 'd'); m.box(b, (4, 20, 6), (12, 30, 14), 'cobble', 'd', edge='lr'); m.box(b, (3, 30, 5), (13, 32, 15), 'stone', marks={'u': [(2, 2, 8, 8, 'hole')]})
    m.box(b, (3, 18, 2), (13, 28, 6), {'n': 'sign_blank', 'all': 'stone'}, '')
    m.bone('sign', 'root', (8, 23, 1.8))
    g = m.glow()
    m.box(g, (2, 2, 1), (14, 3, 11), {'u': 'coals', 'n': 'coals'}, 'swed', 'un')
    f = m.bone('fire', 'root', (8, 3, 8))
    for x, w, h, z in ((2, 4, 7, 9), (6, 4, 10, 9), (10, 4, 8, 9), (2, 3, 4, 5), (11, 3, 5, 5), (5, 3, 3, 4), (8, 3, 4, 5)): m.box(f, (x, 3, z), (x + w, 3 + h, z + 2), 'flame', 'd', 'a')
    m.bone('item', 'root', (8, 8, 3))
    smoke = puffs(m, (8, 30, 10), 2, 1.8, .55, 'steam')
    m.anim('work', 1.8, [(f, 'scale', [(0, 1, 1, 1), (.3, 1, .78, 1), (.6, 1, 1.08, 1), (.9, 1, .84, 1), (1.3, 1, 1.05, 1), (1.8, 1, 1, 1)], 'smooth')] + smoke)
    m.done(particle='cobble')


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
WORKSHOP = {  # tier: corner posts, front and sides, hammer head, its bands, loop length
    'stone': ('stone_bricks', 'cobble', 'cobble', 'stone', 2.4), 'iron': ('iron', 'iron', 'iron', 'deep', 1.8), 'diamond': ('deep', 'deep_bricks', 'diamond', 'deep', 1.2)}


def fabricator(tier):
    """A workshop table: the nine squares of crafting on top, the item on the middle one, a big hammer that comes down on it
    and a saw blade that runs through the table behind."""
    post, wall, head, band, length = WORKSHOP[tier]
    m = Machine(tier + '_fabricator', 1, 2)
    b = m.b
    m.box(b, (-13, 0, -12), (29, 9, 28), wall, 'ud', edge='d')
    for x in (-16, 24):
        for z in (-15, 24): m.box(b, (x, 0, z), (x + 8, 13, z + 8), post)
    top = {'side': 'beam', 'd': 'planks'}
    m.box(b, (-16, 9, -7), (32, 12, 24), top, 'u'); m.box(b, (-8, 9, -15), (24, 12, -7), top, 'us'); m.box(b, (-8, 9, 24), (24, 12, 32), top, 'un')
    m.box(b, (-11, 12, -11), (27, 12.25, 27), {'u': 'workbench'}, 'dnswe')
    m.box(b, (-16, 12, -7), (32, 12, 24), {'u': 'planks'}, 'dnswe'); m.box(b, (-8, 12, -15), (24, 12, -7), {'u': 'planks'}, 'dnswe'); m.box(b, (-8, 12, 24), (24, 12, 32), {'u': 'planks'}, 'dnswe')
    m.box(b, (1, 0, -16), (15, 13, -14), {'n': 'sign_blank', 'all': post}); m.bone('sign', 'root', (8, 6.5, -16.2))
    for x in (-7, 19): m.lamp(x, 3, -12)
    m.bone('item', 'root', (8, 12.8, 8), (90, 0, 0))
    # bracket and hammer
    for z in (2, 10): m.box(b, (26, 12, z), (32, 24, z + 4), post, 'd')
    h = m.bone('hammer', 'root', (29, 19, 8))
    m.box(h, (10, 17, 6), (31, 21, 10), 'beam')
    m.box(h, (3, 15, 1), (13, 23, 15), head, 'ud', edge='lr'); m.box(h, (2, 13, 0), (14, 16, 16), band if tier != 'diamond' else 'diamond'); m.box(h, (2, 22, 0), (14, 25, 16), band if tier != 'diamond' else 'diamond')
    # saw
    m.box(b, (-15, 12, 17), (1, 12.3, 20), {'u': 'dark'}, 'dnswe')
    w = m.bone('saw', 'root', (-7, 12, 18))
    m.round(w, (-7, 12, 18), 'z', 9, 1, 'plate', 1); m.round(w, (-7, 12, 18), 'z', 3, 2, 'sheet', 1)
    for k in range(12):                                            # teeth: little squares standing on a corner
        x, y = -7 - 9 * math.sin(math.radians(30 * k)), 12 + 9 * math.cos(math.radians(30 * k))
        m.box(w, (x - 1.6, y - 1.6, 17.6), (x + 1.6, y + 1.6, 18.4), 'plate', rot=('z', 45 + 30 * k))
    up = -32
    m.anim('work', length, [(w, 'rot', [(0, 0, 0, 0), (length, 0, 0, -720)], 'linear'),
                            (h, 'rot', [(0, 0, 0, up), (length * .3, 0, 0, up), (length * .42, 0, 0, 0), (length * .5, 0, 0, -4), (length * .56, 0, 0, 0), (length, 0, 0, up)], 'smooth')])
    m.done(particle=wall)


def stone_fabricator(): fabricator('stone')


def iron_fabricator(): fabricator('iron')


def diamond_fabricator(): fabricator('diamond')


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
    """A big copper water tank lying over a wide fire, a window that shows the water, a fat pipe that puffs steam."""
    m = Machine('boiler', 1, 2)
    b = m.b
    # firebox
    m.box(b, (-16, 0, -14), (32, 2, 30), 'deep')
    for x in (-16, 26): m.box(b, (x, 2, -14), (x + 6, 11, 30), 'stone_bricks', 'd')
    m.box(b, (-10, 2, 8), (26, 11, 30), {'s': 'stone_bricks', 'n': 'dark', 'u': 'stone_bricks'}, 'dwe', edge='')
    m.box(b, (-10, 9, -14), (26, 11, -10), 'iron', 'we')
    for x in (-10, 24): m.box(b, (x, 2, -14), (x + 2, 9, -12), 'iron', 'd')
    g = m.glow()
    m.box(g, (-10, 2, -13), (26, 3, 8), {'u': 'coals', 'n': 'coals'}, 'swed', 'un')
    for x in (-4, 10): m.box(b, (x, 3, -11), (x + 10, 6, -8), {'side': 'beam', 'all': 'beam'}, 'd')
    f = m.bone('fire', 'root', (8, 3, 0))
    for i, (x, h) in enumerate(((-9, 5), (-5, 7), (-1, 6), (3, 8), (7, 6), (11, 8), (15, 6), (19, 7), (22, 5))): m.box(f, (x, 3, -7 + i % 2 * 2), (x + 4, 3 + h, -5 + i % 2 * 2), 'flame', 'd', 'a')
    # the tank
    m.round(b, (8, 19, 8), 'x', 10, 42, 'sheet', 2)
    for x in (-12, 28): m.round(b, (x, 19, 8), 'x', 11, 4, 'iron', 1)
    m.box(b, (-7, 14, -4), (13, 24, -2), {'n': 'window', 'all': 'iron'}, 's')
    m.box(b, (15, 13, -4), (27, 25, -2), {'n': 'sign_drop', 'all': 'iron'}, 's')
    m.box(b, (-10, 29, 2), (2, 29.5, 14), {'u': 'sign_drop', 'side': 'iron'}, 'd')
    # steam pipe
    m.round(b, (18, 29, 8), 'y', 5, 6, 'sheet', 1, skip='f', cap='dark'); m.round(b, (18, 31, 8), 'y', 6, 2, 'iron', 1, cap='dark')
    m.anim('work', 2.1, [(f, 'scale', [(0, 1, 1, 1), (.35, 1, .78, 1), (.7, 1, 1.1, 1), (1.05, 1, .85, 1), (1.5, 1, 1.05, 1), (2.1, 1, 1, 1)], 'smooth')] + puffs(m, (18, 32, 8), 3, 2.1, 1, 'steam'))
    m.done(particle='sheet')


def steam_engine():
    """A piston pushes a crank on a spoked wheel as tall as the machine; on the same axle turns a copper coil that makes power."""
    m = Machine('steam_engine', 1, 2)
    b = m.b
    cx, cy, pz, crank, rod = -2, 17, -9, 7, 14
    m.box(b, (-16, 0, -16), (32, 2, 32), 'deep')
    # cylinder on its block, mouth towards the wheel
    m.box(b, (18, 2, -15), (32, 11, -3), 'stone_bricks', 'd')
    m.round(b, (25, cy, pz + 1), 'x', 7, 14, 'sheet', 2)
    for x in (18, 31): m.round(b, (x, cy, pz + 1), 'x', 8, 2, 'iron', 2)
    # bearings and coil
    for z in (4, 27): m.box(b, (cx - 4, 2, z), (cx + 4, cy + 4, z + 4), 'stone_bricks', 'd')
    for z in (9, 24): m.round(b, (cx, cy, z + 1), 'z', 13, 2, 'iron', 2)
    m.round(b, (cx, cy, 17), 'z', 11, 14, {'w': 'winding_x', 'e': 'winding_x', 'u': 'winding_y', 'd': 'winding_y'}, 2, skip='fb')
    m.box(b, (-16, cy - 6, 11), (-14, cy + 6, 23), {'w': 'sign_bolt', 'all': 'iron'}); m.box(b, (-16, 2, 14), (-14, cy - 6, 20), 'iron', 'ud')
    # wheel
    w = m.bone('wheel', 'root', (cx, cy, 0))
    for k in range(12):                                            # a round rim of twelve blocks, thick and thin in turn
        t = 2.5 - .2 * (k % 2)
        m.box(w, (cx - 4, cy + 10.5, -t), (cx + 4, cy + 14.5, t), 'plate', rot=('z', 30 * k), org=(cx, cy, 0))
    for k in range(3): m.box(w, (cx - 1.5, cy - 11, -1.5 + .1 * k), (cx + 1.5, cy + 11, 1.5 - .1 * k), 'beam', 'ud', rot=('z', 60 * k), org=(cx, cy, 0))
    m.round(w, (cx, cy, -1), 'z', 4, 8, 'sheet', 1); m.box(w, (cx - 2, cy - 2, 3), (cx + 2, cy + 2, 29), 'iron', 'ns')
    m.box(w, (cx - 2, cy - 2, -7), (cx + 2, cy + crank + 2, -5), 'deep'); m.box(w, (cx - 1.5, cy + crank - 1.5, -12), (cx + 1.5, cy + crank + 1.5, -7), 'sheet')

    def at(p):
        """Crank pin, slider and tilt of the connecting rod when the wheel has made p turns."""
        a = math.tau * p
        x, y = cx - crank * math.sin(a), cy + crank * math.cos(a)
        return x, y, x + math.sqrt(rod * rod - (y - cy) ** 2), math.degrees(math.atan2(cy - y, math.sqrt(rod * rod - (y - cy) ** 2)))

    x0, y0, s0, t0 = at(.25)                                       # drawn with the rod level
    r = m.bone('rod', 'root', (x0, y0, pz))
    m.box(r, (x0 - 2, y0 - 2, pz - 1), (x0 + rod + 2, y0 + 2, pz + 1), 'beam')
    q = m.bone('piston', 'root', (s0, cy, pz))
    m.box(q, (s0 - 3, cy - 4, pz - 3), (s0 + 2, cy + 4, pz + 4), 'deep'); m.box(q, (s0 + 2, cy - 3, pz - 2), (s0 + 12.5, cy + 3, pz + 4), 'iron', 'we')
    N = 24
    ks = [(round(2 * i / N, 4), *at(i / N)) for i in range(N + 1)]
    m.anim('work', 2.0, [(w, 'rot', [(0, 0, 0, 0), (2, 0, 0, 360)], 'linear'), (r, 'pos', [(t, round(x - x0, 3), round(y - y0, 3), 0) for t, x, y, _, _ in ks], 'linear'),
                         (r, 'rot', [(t, 0, 0, round(a - t0, 3)) for t, _, _, _, a in ks], 'linear'), (q, 'pos', [(t, round(v - s0, 3), 0, 0) for t, _, _, v, _ in ks], 'linear')])
    m.done(particle='deep')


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
    """A research desk: a big open book whose page turns, a punched card going into a slot, a globe, shelves of books behind."""
    m = Machine('reckoner', 1, 2)
    b = m.b
    for x in (-16, 26):
        for z in (-14, 12): m.box(b, (x, 0, z), (x + 6, 10, z + 6), 'beam', 'ud', edge='lr')
    m.box(b, (-14, 1, -11), (30, 10, 18), 'planks', 'u', edge='d'); m.box(b, (-16, 10, -16), (32, 13, 18), {'side': 'beam', 'u': 'planks', 'd': 'planks'})
    m.box(b, (2, 0, -13), (14, 10, -11), {'n': 'sign_card', 'all': 'iron'}, 'su')
    # shelves
    m.box(b, (-16, 0, 20), (32, 32, 32), {'n': 'beam', 'all': 'planks'}, 'n'); m.box(b, (-14, 0, 20), (30, 30, 20.25), {'n': 'books'}, 'sudwe')
    for x in (-16, 30): m.box(b, (x, 0, 18), (x + 2, 32, 20), 'beam', 's')
    m.box(b, (-14, 30, 18), (30, 32, 20), 'beam', 'swe')
    # the card reader
    m.box(b, (20, 13, -10), (31, 21, 2), 'iron', 'd', marks={'u': [(2, 4, 9, 6, 'hole')]}); m.lamp(23.5, 15, -10, 4, 4)
    it = m.bone('item', 'root', (25.5, 25, -5))
    # the book on its rest
    m.box(b, (0, 13, 0), (16, 15, 6), 'beam', 'd')
    k = m.bone('book', 'root', (8, 16, -7), (-22.5, 0, 0))
    m.box(k, (-5, 16, -5), (21, 17, 13), 'leather'); m.box(k, (-4, 17, -4), (7.5, 19, 12), {'u': 'page', 'all': 'page'}, 'd'); m.box(k, (8.5, 17, -4), (20, 19, 12), {'u': 'page', 'all': 'page'}, 'd'); m.box(k, (7.5, 17, -4), (8.5, 18, 12), {'u': 'page', 'all': 'page'}, 'dwe')
    pg = m.bone('page', k, (8, 19, 4))
    m.box(pg, (8, 19, -4), (19, 19.3, 12), 'page')
    # the globe
    m.round(b, (-9.5, 14, 0), 'y', 4, 2, 'beam', 1); m.box(b, (-10.5, 15, -1), (-8.5, 18, 1), 'iron', 'ud')
    gl = m.bone('globe', 'root', (-9.5, 23, 0), (0, 0, 16))
    for r, y0, y1 in ((3, 17, 18), (5, 18, 20), (6, 20, 26), (5, 26, 28), (3, 28, 29)): m.round(gl, (-9.5, (y0 + y1) / 2, 0), 'y', r, y1 - y0, 'globe', 1)
    m.box(gl, (-10, 16, -.5), (-9, 31, .5), 'iron')
    m.anim('work', 3.0, [(gl, 'rot', [(0, 0, 0, 0), (3, 0, 360, 0)], 'linear'), (pg, 'rot', [(0, 0, 0, 0), (1.2, 0, 0, 4), (2.1, 0, 0, 176), (3, 0, 0, 180)], 'smooth'),
                         (it, 'pos', [(0, 0, 3, 0), (.6, 0, 3, 0), (2.4, 0, -8, 0), (2.9, 0, -8, 0), (3, 0, 3, 0)], 'linear')])
    m.done(particle='planks')


ALL = [burner_drill, bore, stone_kiln, arc_kiln, stone_fabricator, iron_fabricator, diamond_fabricator, mixer, still, intake_pump, seep_jack,
       boiler, steam_engine, sunplate, flywheel, reckoner]


def build():
    for f in ALL: f()
