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
def drill(m, d, c, y0, h, r0, r1, step, turns):
    """A drill point: a stepped eight-sided cone of bright iron with one bold dark groove winding round it."""
    x, z = c
    n = round(h / step)
    rad = lambda k: r0 + (r1 - r0) * max(0, min(n - 1, k)) / (n - 1)
    for k in range(n):
        r, y = rad(k), y0 + k * step
        for j in range(4): m.box(d, (x - .414 * r, y + .06 * j, z - r), (x + .414 * r, y + step, z + r), {'all': 'plate', 'd': 'deep'}, 'weu', rot=('y', 45 * j))
    N = round(turns * 14)
    for q in range(N):
        y = y0 + step + q * (h - step - 2) / N
        r = rad((y + 1 - y0) / step - .5) + step * .22 + .6
        half = r * math.tan(math.radians(13)) + .5
        m.box(d, (x - half, y, z + r - 2), (x + half, y + 2, z + r + .01 * (q % 2)), 'dark', 'nwe', rot=('y', -360 / 14 * q), org=(x, y, z))


def chips(m, c, y, far, n, length):
    """Bits of ore that fly out of the hole, one after the other. Returns their channels."""
    (x, z), out, K = c, [], 10
    for i in range(n):
        q, a = m.bone(f'chip{i}', 'root', (x, y, z)), 2.4 * i + .6
        m.box(q, (x - 1, y - 1, z - 1), (x + 1, y + 1, z + 1), 'ore')
        ts = [(round(k * length / K, 3), (k / K + i / n) % 1) for k in range(K + 1)]
        at = lambda p: (far * (.35 + .65 * p) * math.sin(a), far * 1.5 * (1.2 * p - 1.5 * p * p), -far * (.35 + .65 * p) * abs(math.cos(a)))
        out += [(q, 'pos', [(t, *[round(v, 2) for v in at(p)]) for t, p in ts], 'linear'), (q, 'rot', [(0, 0, 0, 0), (length, 360, 0, 360)], 'linear')]
    return out


def burner_drill():
    """A squat iron drill: one fat point turns into the ground in front of a fire box; flames show on both flanks."""
    m = Machine('burner_drill', 0, 2)
    b = m.b
    m.box(b, (0, 0, 11), (16, 2, 16), 'stone'); m.box(b, (0, 2, 14), (16, 18, 16), 'cobble', 'ud', edge='lr')
    for x in (0, 13): m.box(b, (x, 2, 11), (x + 3, 18, 14), 'cobble', 'uds', edge='lr')
    m.box(b, (3, 2, 13), (13, 18, 14), {'n': 'dark'}, 'sudwe', edge='')
    m.box(b, (0, 18, 0), (16, 30, 16), 'iron'); m.box(b, (2, 30, 2), (9, 32, 9), 'sheet', 'd')
    m.box(b, (4, 20, -1), (12, 28, 0), {'n': 'sign_pick', 'all': 'iron'}, 's')
    m.box(b, (10, 30, 10), (15, 32, 15), 'cobble', 'd', marks={'u': [(1, 1, 4, 4, 'hole')]})
    for a, c in (((0, 0, 1), (4, 2, 7)), ((12, 0, 2), (16, 3, 8)), ((5, 0, 9), (11, 2, 11)), ((3, 0, 0), (6, 1, 2)), ((11, 0, 0), (14, 1, 2))): m.box(b, a, c, 'ore', 'd')
    m.box(b, (4, .25, 1), (12, .25, 9), {'u': 'dark'}, 'nswed')
    m.box(m.glow(), (3, 2, 11), (13, 4, 13), {'u': 'coals', 'n': 'coals'}, 'swed', 'un')
    f = m.bone('fire', 'root', (8, 4, 12))
    for x, h in ((3, 9), (6, 12), (9, 10), (11, 7)): m.box(f, (x, 4, 11.5), (x + 2 + (x < 9), 4 + h, 12.8), 'flame', 'd', 'a')
    d = m.bone('weight', 'root', (8, 0, 6))
    drill(m, d, (8, 6), 1, 15, 1, 6.5, 2.5, 1.5); m.round(d, (8, 17.5, 6), 'y', 4, 3, 'sheet', 1, skip='fb')
    m.anim('work', 1.6, [(d, 'rot', [(0, 0, 0, 0), (1.6, 0, 720, 0)], 'linear'), (d, 'pos', [(0, 0, 0, 0), (.8, 0, -2, 0), (1.6, 0, 0, 0)], 'smooth'),
                         (f, 'scale', [(0, 1, 1, 1), (.4, 1, .8, 1), (.8, 1, 1.1, 1), (1.2, 1, .86, 1), (1.6, 1, 1, 1)], 'smooth')] + chips(m, (8, 5), 2, 7, 3, .8 * 2) + puffs(m, (12.5, 32, 12.5), 2, 1.6, .5, 'steam'))
    m.done(particle='iron')


def bore():
    """The big drill: a point two blocks long and a block and a half wide turns in a hole in the ore between two fat posts."""
    m = Machine('bore', 1, 3)
    b = m.b
    for x in (-16, 22):
        m.tall((x + 1, 4, 2), (x + 9, 38, 14), 'deep', 'ud', 'lr'); m.box(b, (x, 0, 0), (x + 10, 4, 16), 'iron')
    m.tall((-16, 38, 1), (32, 46, 15), 'iron'); m.tall((-2, 36, -3), (18, 48, 19), 'sheet')
    g = m.glow()
    for x in (-12, 24): m.box(g, (x, 40, 0), (x + 4, 44, 1), {'n': 'lamp', 'all': 'sheet'}, 's', 'n')
    m.box(b, (-16, 4, 0), (-4, 16, 2), {'n': 'sign_pick', 'all': 'iron'}); m.box(m.up(), (2, 48, 2), (14, 48.25, 14), {'u': 'sign_pick'}, 'dnswe')
    # the ore and the hole in it
    m.box(b, (1, .25, 1), (15, .25, 15), {'u': 'dark'}, 'nswed')
    for a, c in (((-4, 0, 1), (1, 3, 9)), ((-3, 0, 9), (3, 6, 18)), ((3, 0, 15), (13, 7, 22)), ((13, 0, 8), (19, 5, 17)), ((15, 0, -1), (20, 3, 8)), ((1, 0, -3), (8, 2, 1)), ((9, 0, -5), (15, 3, 1)), ((-7, 0, -4), (-3, 2, 1))): m.box(b, a, c, 'ore', 'd')
    # a bin of ore to the side
    m.box(b, (14, 0, -16), (32, 7, -14), {'side': 'planks', 'u': 'beam'}); m.box(b, (14, 0, -6), (32, 7, -4), {'side': 'planks', 'u': 'beam'})
    for x in (14, 30): m.box(b, (x, 0, -14), (x + 2, 7, -6), {'side': 'planks', 'u': 'beam'}, 'ns')
    m.box(b, (16, 0, -14), (30, 5, -6), {'u': 'ore'}, 'nswed'); m.box(b, (17, 5, -13), (22, 8, -8), 'ore', 'd'); m.box(b, (24, 5, -11), (29, 9, -7), 'ore', 'd')
    m.bone('item', 'root', (23, 10.5, -11.5), (20, 0, 0))
    d = m.bone('shaft', 'root', (8, 0, 8))
    drill(m, d, (8, 8), 1, 30, 1, 12, 3, 2.6); m.round(d, (8, 34.5, 8), 'y', 6, 7, 'sheet', 2, skip='fb')
    m.anim('work', 2.0, [(d, 'rot', [(0, 0, 0, 0), (2, 0, 720, 0)], 'linear'), (d, 'pos', [(0, 0, 0, 0), (1, 0, -4, 0), (2, 0, 0, 0)], 'smooth')] + chips(m, (8, 8), 4, 15, 6, 1.0 * 2))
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
    for a, c in (((2, 10, 0), (4, 15, 4)), ((12, 10, 0), (14, 15, 4)), ((4, 12, 0), (6, 15, 4)), ((10, 12, 0), (12, 15, 4)), ((6, 14, 0), (10, 15, 4))): m.box(b, a, c, {'n': 'stone', 'all': 'stone'}, 's', edge='d')
    m.box(b, (0, 15, 0), (16, 18, 16), 'stone')
    m.box(b, (2, 18, 4), (14, 21, 16), 'cobble', 'd'); m.box(b, (4, 21, 6), (12, 30, 14), 'cobble', 'd', edge='lr'); m.box(b, (3, 30, 5), (13, 32, 15), 'stone', marks={'u': [(2, 2, 8, 8, 'hole')]})
    m.box(b, (1, 17, 1), (15, 30, 4), {'n': 'sign_blank', 'all': 'beam'})
    m.bone('sign', 'root', (8, 23.5, .8))
    g = m.glow()
    m.box(g, (2, 2, 1), (14, 3, 11), {'u': 'coals', 'n': 'coals'}, 'swed', 'un')
    f = m.bone('fire', 'root', (8, 3, 8))
    for x, w, h, z in ((2, 4, 10, 9), (6, 4, 12, 9), (10, 4, 11, 9), (2, 3, 7, 6), (11, 3, 8, 6), (4, 3, 4, 3), (9, 3, 5, 3)): m.box(f, (x, 3, z), (x + w, 3 + h, z + 2), 'flame', 'd', 'a')
    m.bone('item', 'root', (8, 8, 4))
    smoke = puffs(m, (8, 30, 10), 2, 1.8, .55, 'steam')
    m.anim('work', 1.8, [(f, 'scale', [(0, 1, 1, 1), (.3, 1, .78, 1), (.6, 1, 1.08, 1), (.9, 1, .84, 1), (1.3, 1, 1.05, 1), (1.8, 1, 1, 1)], 'smooth')] + smoke)
    m.done(particle='cobble')


def arc_kiln():
    """An iron oven with a wide open mouth: lightning jumps between two fat copper electrodes over the item on its tray."""
    m = Machine('arc_kiln', 1, 2)
    b = m.b
    m.box(b, (-16, 0, -16), (32, 4, 32), 'deep')
    for x, f in ((-16, 'e'), (24, 'w')): m.box(b, (x, 4, -15), (x + 8, 26, 32), {'all': 'iron', f: 'dark'}, 'ud', edge='lr')
    m.box(b, (-8, 4, 14), (24, 26, 32), {'s': 'iron', 'n': 'dark'}, 'udwe', edge=''); m.box(b, (-16, 26, -15), (32, 32, 32), {'all': 'iron', 'd': 'dark'})
    m.box(b, (-8, 24, -15), (24, 26, -12), 'iron', 'uwe', edge='d')
    m.box(b, (19, 20, -16), (32, 32, -15), {'n': 'sign_blank', 'all': 'beam'}, 's'); m.bone('sign', 'root', (25.5, 26, -16.2))
    m.box(b, (-16, 20, -16), (-4, 32, -15), {'n': 'sign_bolt', 'all': 'iron'}, 's')
    # electrodes: wound posts with round heads, one from each side
    for x in (-3, 19): m.box(b, (x - 3, 4, -9), (x + 3, 6, -3), 'deep', 'd'); m.round(b, (x, 11, -6), 'y', 3, 10, {'all': 'winding_y'}, 1, skip='fb'); m.round(b, (x, 18, -6), 'y', 4, 4, 'sheet', 1)
    # tray
    m.box(b, (4, 4, -9), (12, 7, -3), 'deep', 'd'); m.box(b, (2, 7, -11), (14, 9, -1), 'iron')
    m.bone('item', 'root', (8, 13.5, -6))
    g = m.glow()
    m.box(g, (-8, 4.25, -14), (24, 4.25, 14), {'u': 'coals'}, 'dnswe', 'u')
    l = m.bone('arc', 'root', (8, 20, -6))
    path = [(-1, 20), (3, 23), (5, 20), (8, 22.5), (11, 20), (13, 23), (17, 20)]
    for i, ((x0, y0), (x1, y1)) in enumerate(zip(path, path[1:])):
        n = math.hypot(x1 - x0, y1 - y0) / 2 + .5
        m.box(l, ((x0 + x1) / 2 - n, (y0 + y1) / 2 - 1, -7 + .1 * i), ((x0 + x1) / 2 + n, (y0 + y1) / 2 + 1, -5 - .1 * i), 'arc', '', 'a', rot=('z', math.degrees(math.atan2(y1 - y0, x1 - x0))))
    for x, y in ((3, 23), (13, 23)): m.box(l, (x - .8, y, -6.8), (x + .8, y + 2.5, -5.2), 'arc', 'd', 'a')
    m.anim('work', 1.2, [(l, 'scale', [(0, 1, 1, 1), (.15, 1, -1, 1), (.3, 1, .6, 1), (.45, 1, -.8, 1), (.6, 1, 1.2, 1), (.62, 1, 1.2, 1), (.75, 1, -.6, 1), (.9, 1, 1, 1), (1.05, 1, -1.1, 1), (1.2, 1, 1, 1)], 'linear')])
    m.done(particle='iron')


# ------------------------------------------------------------------------------------------------------- fabricators
WORKSHOP = {  # tier: corner posts, front and sides, hammer head, its bands, loop length
    'stone': ('stone_bricks', 'cobble', 'cobble', 'stone', 2.4), 'iron': ('iron', 'deep_bricks', 'iron', 'iron', 1.8), 'diamond': ('diamond', 'deep_bricks', 'diamond', 'diamond', 1.2)}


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
    m.box(b, (1, 0, -16), (15, 14, -14), {'n': 'sign_blank', 'all': 'beam'}); m.bone('sign', 'root', (8, 7, -16.2))
    for x in (-7, 19): m.lamp(x, 3, -12)
    m.bone('item', 'root', (8, 12.8, 8), (90, 0, 0))
    # bracket and hammer
    for z in (2, 10): m.box(b, (26, 12, z), (32, 24, z + 4), 'stone_bricks' if tier == 'stone' else 'iron' if tier == 'iron' else 'deep', 'd')
    h = m.bone('hammer', 'root', (29, 19, 8), (0, 0, -22.5))      # at rest it is half raised
    m.box(h, (10, 17, 6), (31, 21, 10), 'beam')
    m.box(h, (3, 15, 1), (13, 23, 15), head, 'ud', edge='lr'); m.box(h, (2, 13, 0), (14, 16, 16), band); m.box(h, (2, 22, 0), (14, 25, 16), band)
    # saw
    m.box(b, (-15, 12.3, 17), (4, 12.3, 19), {'u': 'dark'}, 'dnswe')
    w = m.bone('saw', 'root', (-6, 12, 18))
    m.round(w, (-6, 12, 18), 'z', 9, 1, 'plate', 1); m.round(w, (-6, 12, 18), 'z', 3, 2, 'sheet', 1)
    for k in range(12):                                            # teeth: little squares standing on a corner
        x, y = -6 - 9 * math.sin(math.radians(30 * k)), 12 + 9 * math.cos(math.radians(30 * k))
        m.box(w, (x - 1.6, y - 1.6, 17.6), (x + 1.6, y + 1.6, 18.4), 'plate', rot=('z', 45 + 30 * k))
    up, hit = -9.5, 22.5                                           # on top of that
    m.anim('work', length, [(w, 'rot', [(0, 0, 0, 0), (length, 0, 0, -720)], 'linear'),
                            (h, 'rot', [(0, 0, 0, up), (length * .3, 0, 0, up), (length * .42, 0, 0, hit), (length * .5, 0, 0, hit - 4), (length * .56, 0, 0, hit), (length, 0, 0, up)], 'smooth')])
    m.done(particle=wall)


def stone_fabricator(): fabricator('stone')


def iron_fabricator(): fabricator('iron')


def diamond_fabricator(): fabricator('diamond')


# ------------------------------------------------------------------------------------------------------- fluids
def loop(f, length, n):
    """Samples f(share of the loop), a triple, into n + 1 keys."""
    return [(round(k * length / n, 4), *[round(v, 3) for v in f(k / n)]) for k in range(n + 1)]


def mixer():
    """A giant copper cauldron full to the brim; a big wooden paddle hung from a beam goes round in it, and it bubbles."""
    m = Machine('mixer', 1, 3)
    b = m.b
    for x in (-9, 17):
        for z in (-9, 17): m.box(b, (x, 0, z), (x + 8, 4, z + 8), 'deep', 'u')
    m.round(b, (8, 4, 8), 'y', 18, 2, {'all': 'sheet'}, 3, skip='b'); m.round(b, (8, 11.75, 8), 'y', 21, 13.5, {'all': 'sheet'}, 3, skip='fb'); m.round(b, (8, 20, 8), 'y', 21, 3, 'iron', 3, hole=18, grow=2)
    m.box(b, (2, 5, -15), (14, 17, -13), {'n': 'sign_flask', 'all': 'iron'}, 's')
    br = m.bone('brew', 'root', (8, 20, 8))
    m.round(br, (8, 20, 8), 'y', 20, 1, {}, 3, cap='brew', skip='f')
    u = m.up()
    for x in (-16, 28): m.tall((x, 0, 6), (x + 4, 42, 10), 'beam', 'u', 'lr')
    m.box(u, (-16, 42, 5), (32, 46, 11), 'beam'); m.box(u, (4, 40, 4), (12, 48, 12), 'iron')
    p = m.bone('blade', 'root', (8, 44, 8))
    m.box(p, (6.5, 16, 6.5), (9.5, 42, 9.5), 'beam', 'ud', edge='lr'); m.box(p, (1, 12, 7), (15, 26, 9), 'planks'); m.box(p, (.5, 25, 6), (15.5, 27, 10), 'iron')
    bub, sway = [], lambda a: (17 * math.cos(a), 0, 17 * math.sin(a))
    for i, (x, z, r) in enumerate(((-4, 2, 3), (18, 0, 2.5), (2, -5, 2), (14, 18, 3), (-2, 17, 2), (20, 9, 2))):
        q = m.bone(f'bubble{i}', 'root', (x, 20.5, z)); m.box(q, (x - r, 20.5, z - r), (x + r, 20.5 + 1.6 * r, z + r), 'brew', 'd')
        ts = [(round(.25 * k, 3), (k / 12 + i * .29) % 1) for k in range(13)]
        bub.append((q, 'scale', [(t, *[round(max(.02, min(1, 3.2 * p) if p < .6 else .02), 2)] * 3) for t, p in ts], 'linear'))
    m.anim('work', 3.0, [(p, 'rot', loop(lambda q: sway(q * math.tau), 3, 24), 'linear')] + bub)
    m.done(particle='sheet')


def still():
    """A pot still: a fat copper kettle over a fire, its long neck up, over and down into a barrel, dripping."""
    m = Machine('still', 1, 4)
    b, u = m.b, m.up()
    X, Z, B = 17, 8, -8
    # hearth
    for x in (4, 26): m.box(b, (x, 0, -5), (x + 4, 9, 21), 'stone_bricks', 'u', edge='dlr')
    m.box(b, (8, 0, 14), (26, 9, 21), {'s': 'stone_bricks', 'n': 'dark'}, 'uwed', edge=''); m.box(b, (3, 9, -6), (31, 11, 22), 'stone')
    g = m.glow(); m.box(g, (8, 0, -4), (26, 2, 14), {'u': 'coals', 'n': 'coals'}, 'swed', 'un')
    f = m.bone('fire', 'root', (X, 2, 2))
    for i, (x, h) in enumerate(((8, 5), (11, 7), (15, 6), (18, 7), (22, 6))): m.box(f, (x, 2, 1 + i % 2 * 2), (x + 4, 2 + h, 3 + i % 2 * 2), 'flame', 'd', 'a')
    # kettle
    for r, y0, y1 in ((10, 11, 13), (14, 13, 25), (12, 25, 28), (8, 28, 31)): m.round(b, (X, (y0 + y1) / 2, Z), 'y', r, y1 - y0, 'sheet', 2)
    m.round(b, (X, 21, Z), 'y', 14, 2, 'iron', 2, grow=.6)
    m.box(b, (11, 14, -8), (23, 26, -6), {'n': 'sign_flask', 'all': 'iron'})
    # neck
    m.tall((X - 4, 31, Z - 4), (X + 4, 36, Z + 4), 'sheet', 'd'); m.box(u, (X - 3, 36, Z - 3), (X + 3, 52, Z + 3), 'sheet', 'ud', edge='lr'); m.box(u, (X - 4, 51, Z - 4), (X + 4, 60, Z + 4), 'sheet')
    m.box(u, (B + 3, 53, Z - 3), (X - 4, 59, Z + 3), 'sheet', 'we'); m.box(u, (B - 4, 51, Z - 4), (B + 4, 60, Z + 4), 'sheet')
    m.tall((B - 3, 21, Z - 3), (B + 3, 51, Z + 3), 'sheet', 'u', 'dlr')
    for y in (40, 46): m.box(u, (B - 4, y, Z - 4), (B + 4, y + 2, Z + 4), 'iron')
    m.box(b, (B - 4, 20, Z - 4), (B + 4, 22, Z + 4), 'iron'); m.box(b, (B - 2, 18, Z - 2), (B + 2, 20, Z + 2), 'sheet', 'u')      # the spout
    # barrel
    m.round(b, (B, 8, Z), 'y', 7, 16, 'planks', 1); m.round(b, (B, 16.1, Z), 'y', 5, .2, {}, 1, cap='oil', skip='f')
    for y in (2, 11): m.round(b, (B, y + 1, Z), 'y', 7, 2, 'iron', 1, grow=.6)
    dr = m.bone('drip', 'root', (B, 18, Z))                       # a drop swells under the spout, hangs, and goes into the barrel
    m.box(dr, (B - 1, 15, Z - 1), (B + 1, 18, Z + 1), 'oil'); m.box(dr, (B - 1.5, 14, Z - 1.5), (B + 1.5, 16.6, Z + 1.5), 'oil')
    m.anim('work', 1.5, [(dr, 'scale', [(0, .7, .5, .7), (.7, 1.2, 1, 1.2), (.9, .8, 1.5, .8), (.95, .7, .2, .7), (1.5, .7, .5, .7)], 'linear'),
                         (f, 'scale', [(0, 1, 1, 1), (.35, 1, .78, 1), (.7, 1, 1.1, 1), (1.1, 1, .85, 1), (1.5, 1, 1, 1)], 'smooth')])
    m.done(particle='sheet')


def intake_pump():
    """A village pump: the long handle goes up and down, water runs from the spout into a wooden trough."""
    m = Machine('intake_pump', 0, 1)
    b = m.b
    m.box(b, (0, 0, 9), (16, 2, 16), 'cobble', 'n')
    for a, c, k in (((0, 0, 0), (16, 6, 2), ''), ((0, 0, 7), (16, 6, 9), ''), ((0, 0, 2), (2, 6, 7), 'ns'), ((14, 0, 2), (16, 6, 7), 'ns')): m.box(b, a, c, {'side': 'planks', 'u': 'beam', 'd': 'planks'}, k)
    m.box(b, (2, 4.5, 2), (14, 4.5, 7), {'u': 'water'}, 'dnswe')
    m.box(b, (8, 2, 9), (14, 12, 15), 'iron', 'ud'); m.box(b, (7, 12, 8), (15, 14, 16), 'sheet'); m.box(b, (9, 14, 9.5), (13, 15.5, 14.5), 'iron', 'd')
    m.box(b, (9, 9, 3), (13, 12, 9), 'sheet', 's'); m.box(b, (9, 8, 3), (13, 9, 5), 'sheet', 'u')
    w = m.bone('stream', 'root', (11, 8, 4))
    m.box(w, (10, 4.5, 3.2), (12, 8, 4.8), 'water', 'ud'); m.box(w, (9, 4.5, 2.5), (13, 5, 6), 'steam', 'd')
    h = m.bone('paddle', 'root', (11, 15, 12))
    m.box(h, (-1, 14, 11), (11, 16, 13), 'beam'); m.box(h, (-2, 13.5, 10.5), (1, 16.5, 13.5), 'iron'); m.box(h, (10, 13.5, 10.5), (12, 16.5, 13.5), 'iron')
    m.anim('work', 1.6, [(h, 'rot', [(0, 0, 0, 24), (.8, 0, 0, -22), (1.6, 0, 0, 24)], 'smooth'), (w, 'scale', [(0, .7, 1, .7), (.4, .5, 1, .5), (.9, 1.15, 1, 1.15), (1.6, .7, 1, .7)], 'smooth')])
    m.done(particle='planks')


def seep_jack():
    """A well over a black pool: a chain of buckets lifts the black stuff, tips it into a chute, and the chute fills a barrel."""
    m = Machine('seep_jack', 1, 3)
    b, u = m.b, m.up()
    X, Z, top = 18, 8, 36
    m.round(b, (X, 4, Z), 'y', 14, 8, 'cobble', 2, hole=10); m.round(b, (X, 2.5, Z), 'y', 12, 5, {}, 2, cap='oil', skip='f')
    m.box(b, (12, 0, -8), (24, 12, -6), {'n': 'sign_oil', 'all': 'iron'})
    # gallows behind, wheel in front of it
    for x in (4, 28): m.tall((x, 0, 20), (x + 4, 42, 24), 'beam', 'u', 'lr')
    m.box(u, (4, 42, 20), (32, 46, 24), 'beam'); m.box(u, (16, 34, 10), (20, 38, 24), 'iron'); m.box(u, (15, 38, 20), (21, 42, 24), 'beam', 'ud')
    wh = m.bone('wheel', 'root', (X, top, Z)); m.round(wh, (X, top, Z), 'z', 4, 4, 'sheet', 1); m.box(wh, (X - 1, top - 4.5, Z - 2.5), (X + 1, top + 4.5, Z + 2.5), 'iron')
    for x in (X - 4.5, X + 3.5): m.tall((x, 3, Z - .5), (x + 1, top, Z + .5), 'deep', 'ud', '')
    # barrel and chute
    m.round(b, (-8, 9, Z), 'y', 7, 18, 'planks', 1); m.round(b, (-8, 18.1, Z), 'y', 5, .2, {}, 1, cap='oil', skip='f')
    for y in (3, 13): m.round(b, (-8, y + 1, Z), 'y', 7, 2, 'iron', 1, grow=.6)
    for i in range(4):
        x, y = 5 - 4 * i, 27 - 2 * i
        m.box(b, (x, y, Z - 4), (x + 4, y + 2, Z + 4), 'planks', edge='ud')
        for z in (Z - 4, Z + 3): m.box(b, (x, y + 2, z), (x + 4, y + 4, z + 1), 'beam', 'd')
        m.box(b, (x, y + 2, Z - 3), (x + 4, y + 2.5, Z + 3), {'u': 'oil', 'w': 'oil'}, 'dnse')
    m.box(b, (1, 0, 13), (4, 25, 16), 'beam', 'ud', edge='lr')
    pour = m.bone('pour', 'root', (7, 30, Z)); m.box(pour, (6, 29, Z - 2), (9, 37, Z + 2), 'oil', 'd'); m.box(pour, (-9, 16, Z - 2), (-6, 24, Z + 2), 'oil', 'd')
    out = [(pour, 'scale', [(0, 1, 1, 1), (.5, .8, 1, .7), (1, 1.1, 1, 1.1), (1.5, .8, 1, .8), (2, 1, 1, 1)], 'smooth'), (wh, 'rot', [(0, 0, 0, 0), (2, 0, 0, 180)], 'linear')]
    # six buckets round a loop: up on the left, over the wheel, down empty on the right
    rise, arc_, r = top - 2, math.pi * 7, 7
    total, n = 2 * rise + 2 * arc_, 6

    def at(p):
        d = (p % 1) * total
        if d < rise: return r, 2 + d, 0
        if d < rise + arc_: a = (d - rise) / 7; return r * math.cos(a), top + r * math.sin(a), math.degrees(a)
        if d < 2 * rise + arc_: return -r, top - (d - rise - arc_), 180
        a = math.pi + (d - 2 * rise - arc_) / 7; return r * math.cos(a), 2 + r * math.sin(a), math.degrees(a)

    K = 12
    for i in range(n):   # in one loop of the animation every bucket moves on to the place of the next
        q = m.bone(f'bucket{i}', 'root', (X, 0, Z))
        m.box(q, (X - 3, -3, Z - 3), (X + 3, 3, Z + 3), {'all': 'deep'}, 'u'); m.box(q, (X - 3.5, 2, Z - 3.5), (X + 3.5, 4, Z + 3.5), {'all': 'iron', 'u': 'oil'}, 'd')
        pts = [at((i + k / K) / n) for k in range(K + 1)]
        out += [(q, 'pos', [(round(2 * k / K, 4), round(x, 2), round(y, 2), 0) for k, (x, y, _) in enumerate(pts)], 'linear'),
                (q, 'rot', [(round(2 * k / K, 4), 0, 0, round(a if not (k and a < pts[k - 1][2] - 90) else a + 360, 1)) for k, (_, _, a) in enumerate(pts)], 'linear')]
    m.anim('work', 2.0, out)
    m.done(particle='cobble')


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
    m.round(b, (8, 19, 8), 'x', 10, 40, 'sheet', 2)
    for x in (-11, 27): m.round(b, (x, 19, 8), 'x', 10, 4, 'iron', 2, grow=1)
    m.box(b, (-7, 14, -4), (13, 24, -2), {'n': 'window', 'all': 'iron'}, 's')
    m.box(b, (15, 13, -4), (27, 25, -2), {'n': 'sign_drop', 'all': 'iron'}, 's')
    m.box(b, (-10, 29, 2), (2, 29.5, 14), {'u': 'sign_drop', 'side': 'iron'}, 'd')
    # steam pipe
    m.round(b, (18, 29, 8.5), 'y', 5, 6, 'sheet', 1, skip='fb'); m.round(b, (18, 31, 8.5), 'y', 5, 2, 'iron', 1, cap='dark', grow=.8)
    m.anim('work', 2.1, [(f, 'scale', [(0, 1, 1, 1), (.35, 1, .78, 1), (.7, 1, 1.1, 1), (1.05, 1, .85, 1), (1.5, 1, 1.05, 1), (2.1, 1, 1, 1)], 'smooth')] + puffs(m, (18, 32, 8), 3, 2.1, 1, 'steam'))
    m.done(particle='sheet')


def steam_engine():
    """A big cylinder whose rod goes in and out and turns a wheel as tall as the machine; on the wheel's axle sits a copper coil."""
    m = Machine('steam_engine', 1, 2)
    b = m.b
    cx, cy, pz, crank, rod = -2, 17, -7, 7, 25
    m.box(b, (-16, 0, -16), (32, 2, 32), 'deep')
    m.box(b, (17, 2, -14), (31, 10, 0), 'stone_bricks', 'd'); m.round(b, (24, cy, pz), 'x', 8, 16, 'sheet', 2); m.round(b, (15.75, cy, pz), 'x', 4, .5, 'dark', 2, skip='b')
    m.round(b, (cx, cy, 18), 'z', 12, 18, {'w': 'winding_x', 'e': 'winding_x', 'u': 'winding_y', 'd': 'winding_y'}, 2, cap='winding_y'); m.box(b, (-10, 2, 12), (6, 6, 24), 'stone_bricks', 'd')
    m.box(b, (-16, 2, 12), (-14, 12, 24), 'iron', 'u'); m.box(b, (-16, 12, 12), (-14, 24, 24), {'w': 'sign_bolt', 'all': 'iron'})
    w = m.bone('wheel', 'root', (cx, cy, 0))
    for k in range(12):                                            # a round rim of twelve blocks, thick and thin in turn
        t = 2.5 - .2 * (k % 2)
        m.box(w, (cx - 4, cy + 10.5, -t), (cx + 4, cy + 14.5, t), 'plate', rot=('z', 30 * k), org=(cx, cy, 0))
    for k in range(3): m.box(w, (cx - 1.5, cy - 11, -1.5 + .1 * k), (cx + 1.5, cy + 11, 1.5 - .1 * k), 'plate', 'ud', rot=('z', 60 * k), org=(cx, cy, 0))
    m.box(w, (cx - 3, cy - 3, -3), (cx + 3, cy + 3, 9), 'plate', 's'); m.box(w, (cx - 2, cy + crank - 2, -5), (cx + 2, cy + crank + 2, -1), 'sheet', 's')

    def at(p):
        """Crank pin and tilt of the rod when the wheel has made p turns; the rod's far end stays on the cylinder's axis."""
        a = math.tau * p
        x, y = cx - crank * math.sin(a), cy + crank * math.cos(a)
        return x, y, math.degrees(math.atan2(cy - y, math.sqrt(rod * rod - (y - cy) ** 2)))

    x0, y0, t0 = at(.25)                                           # drawn with the rod level
    r = m.bone('rod', 'root', (x0, y0, pz))
    m.box(r, (x0 - 3, y0 - 3, pz - 2), (x0 + 3, y0 + 3, pz + 2), 'sheet'); m.box(r, (x0 + 3, y0 - 2, pz - 2), (x0 + rod, y0 + 2, pz + 2), 'iron', 'w')
    N = 24
    ks = [(round(2 * i / N, 4), *at(i / N)) for i in range(N + 1)]
    m.anim('work', 2.0, [(w, 'rot', [(0, 0, 0, 0), (2, 0, 0, 360)], 'linear'), (r, 'pos', [(t, round(x - x0, 3), round(y - y0, 3), 0) for t, x, y, _ in ks], 'linear'),
                         (r, 'rot', [(t, 0, 0, round(a - t0, 3)) for t, _, _, a in ks], 'linear')])
    m.done(particle='deep')


def sunplate():
    """A big blue panel on a post, tilted to the front; it turns from morning to evening after the sun."""
    m = Machine('sunplate', 1, 1)
    b = m.b
    m.box(b, (-2, 0, -2), (18, 3, 18), 'deep'); m.box(b, (5, 3, 5), (11, 10, 11), 'iron', 'd')
    m.box(b, (4, 0, -16), (12, 8, -14), {'n': 'sign_sun', 'all': 'iron'}); m.box(b, (6, 0, -14), (10, 3, -2), 'iron', 'ns')
    p = m.bone('plate', 'root', (8, 12, 10), (-22.5, 0, 0))
    m.box(p, (4, 9, 6), (12, 12, 14), 'sheet', 'u')
    m.box(p, (-16, 12, -11), (32, 15, 31), 'iron'); m.box(p, (-12, 15, -7), (28, 15.25, 27), {'u': 'cells'}, 'dnswe')
    m.anim('work', 8.0, [(p, 'rot', [(0, 0, 0, 9), (4, 0, 0, -9), (8, 0, 0, 9)], 'smooth')])
    m.done(particle='iron')


def flywheel():
    """A battery: four tall glass cells that fill with red light as it charges (bone `charge`, from y 4 up to 22) under a cap
    with a plus and a minus. Keeps its old id."""
    m = Machine('flywheel', 1, 2)
    b, u = m.b, m.up()
    m.box(b, (-16, 0, -12), (32, 4, 28), 'deep'); m.box(b, (-16, 22, -12), (32, 30, 28), 'deep')
    for x, k in ((-14, 'minus'), (18, 'plus')):
        m.box(b, (x, 20, -14), (x + 12, 32, -12), {'n': 'sign_' + k, 'all': 'sheet'}); m.round(b, (x + 6, 31, 8), 'y', 5, 2, 'sheet', 1, skip='f')
    m.box(b, (2, 30, 2), (14, 30.25, 14), {'u': 'sign_bolt'}, 'dnswe')
    c = m.bone('charge', 'root', (8, 4, 8))
    for i in range(4):
        x = -14 + 12 * i
        m.box(c, (x, 4, -9), (x + 8, 22, 25), 'spark', 'd', 'a'); m.box(u, (x - .5, 4, -9.5), (x + 8.5, 22, 25.5), 'glass', 'ud')
    for i in range(5):
        x = -16 + 12 * i - (i == 4) * 2
        for z in (-11, 25): m.box(b, (x, 4, z), (x + 2, 22, z + 2), 'iron', 'ud', edge='lr')
    z = m.bone('sparks', 'root', (8, 33, 8))
    for i, (x0, y0, x1, y1) in enumerate(((-4, 33, 2, 37), (2, 37, 7, 34), (7, 34, 13, 38), (13, 38, 20, 33))):
        n = math.hypot(x1 - x0, y1 - y0) / 2 + .5
        m.box(z, ((x0 + x1) / 2 - n, (y0 + y1) / 2 - 1, 7 + .1 * i), ((x0 + x1) / 2 + n, (y0 + y1) / 2 + 1, 9 - .1 * i), 'arc', '', 'a', rot=('z', math.degrees(math.atan2(y1 - y0, x1 - x0))))
    m.anim('work', 4.0, [(z, 'scale', [(0, .01, .01, .01), (2.9, .01, .01, .01), (2.92, 1, 1, 1), (3.1, 1, .5, 1), (3.3, 1, 1.1, 1), (3.5, 1, .6, 1), (3.52, .01, .01, .01), (4, .01, .01, .01)], 'linear')])
    m.done(particle='deep')


def reckoner():
    """A research desk: a big open book whose page turns, a punched card going into a slot, a globe, shelves of books behind."""
    m = Machine('reckoner', 1, 2)
    b = m.b
    for x in (-16, 26):
        for z in (-14, 12): m.box(b, (x, 0, z), (x + 6, 10, z + 6), 'beam', 'ud', edge='lr')
    m.box(b, (-14, 1, -11), (30, 10, 17), 'planks', 'u', edge='d'); m.box(b, (-16, 10, -16), (32, 13, 18), {'side': 'beam', 'u': 'planks', 'd': 'planks'})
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
