"""Trains: an engine, two cars, and the posts beside the track. Cars are drawn whole by code: no baked bones."""
import math
from artkit import *
from cwlib import rng, save_tex, write_json
from items import Icon, capsule, disc, poly, rect


class Car(Mk):
    """y = 0 is the top of the rail, front north, wheels at z 0 and 16 (docs/art/rail.md)."""

    def __init__(self, id, r, tread=(1.5, 3.5)):
        super().__init__(id, (1, 2, 2))
        self.r, self.body, self.pairs = r, self.bone('body'), []
        for name, z in (('wheels_front', 0), ('wheels_back', 16)):
            w = self.bone(name, 'body', (8, r, z)); self.pairs.append((w, z))
            for x in (sum(tread) / 2, 16 - sum(tread) / 2): self.wheel(w, (x, r, z), 'x', r, tread[1] - tread[0], 'plate')
            self.box(w, (tread[1], r - .75, z - .75), (16 - tread[1], r + .75, z + .75), 'deep', 'we')
            for x in (tread[0] - .25, 16 - tread[1]): self.box(w, (x if x < 8 else x + .1, r - .9, z - .9), (x + tread[1] - tread[0] + (.15 if x < 8 else .25), r + .9, z + .9), 'sheet')

    def hooks(self, y, z0, z1):
        for a, b in ((z0, z0 + 2), (z1 - 2, z1)) if z0 < 0 else ((z1 - 2, z1),): self.box(self.body, (7, y, a), (9, y + 2, b), 'iron')

    def done(self, extra=()):
        turn = [(w, 'rot', [(0, 0, 0, 0), (1, -360, 0, 0)], 'linear') for w, _ in self.pairs]   # forwards: the top goes to -z
        self.anim('roll', 1.0, turn + list(extra))
        (f, _), (k, _) = self.pairs                             # an axle breaks: it drops on that corner, rocks once and stays down
        self.anim('wreck', .6, [(self.body, 'rot', [(0, 0, 0, 0), (.16, 5, 0, -11), (.3, 2, 0, -5), (.44, 4, 0, -9), (.6, 3.5, 0, -8)], 'smooth'), (self.body, 'pos', [(0, 0, 0, 0), (.16, 0, -1.6, 0), (.6, 0, -1, 0)], 'smooth'),
                                (f, 'rot', [(0, 0, 0, 0), (.16, 0, 9, 24), (.6, 0, 9, 20)], 'smooth'), (k, 'rot', [(0, 0, 0, 0), (.16, 0, 0, 12), (.6, 0, -4, 8)], 'smooth')], loop=False)
        self.save(block_model=False, item=False)

    def harm(self, panels, loose=(), torn=()):
        """Two steps of damage, shown by code one on top of the other. panels: (face, where it lies, (from, to) along the car's side or
        across its end, (from, to) upwards), sheets of cracks that are clear between them. loose, torn: boards and plates that hang
        off, for the first and the second step: (corner, corner, material, turns)."""
        for name, layer, hang in (('hurt', 'hurt', loose), ('hurt_2', 'soot', torn)):
            b = self.bone(name, 'body')
            for k, (f, at, (u0, u1), (y0, y1)) in enumerate(panels):
                out = (.12 if layer == 'soot' else 0) * (1 if f in 'esu' else -1)
                a, c = {'w': ((at + out, y0, u0), (at + out, y1, u1)), 'n': ((u0, y0, at + out), (u1, y1, at + out)), 'u': ((y0, at + out, u0), (y1, at + out, u1))}[{'e': 'w', 's': 'n'}.get(f, f)]
                self.box(b, a, c, {f: f'{layer}_{k % 4}'}, 'nsweud'.replace(f, ''), edge='')
            for a, c, tex, turns in hang: self.box(b, a, c, tex, rot=turns)


def _harm(c, w, h, r, soot):
    dark = lambda x, y, t=.4: c.put(x, y, t, 'pitch')
    bare = lambda x, y, t: 0 <= x < w and 0 <= y < h and c.r[y][x] == 'clear' and c.put(x, y, t, 'metal')
    if soot:                                                    # scorched patches, ragged at the edge, each with a hole in it
        for k in range(max(1, w // 13)):
            cx, cy, q = (k + r.uniform(.3, .7)) * w / max(1, w // 13), r.uniform(.3, .7) * h, r.uniform(2.6, 4.4)
            for y in range(h):
                for x in range(w):
                    d = math.hypot((x + .5 - cx) * .75, y + .5 - cy)
                    if d < q * .6 or d < q and (x + y) % 2: dark(x, y, 1.6 if r.random() < .3 else 1)
            X, Y = int(cx), int(cy)
            for x, y in ((0, 0), (1, 0), (-1, 0), (0, 1), (1, 1), (0, -1), (2, 1)): dark(X + x, Y + y, 0)
            for x, y in ((-2, 0), (-1, 1), (3, 1), (1, 2)): c.put(X + x, Y + y, 3.6, 'metal')
        return c
    for k in range(max(1, w // 13)):                            # a few thin cracks that wander down from the upper edge
        x, side, deep = int((k + r.uniform(.2, .8)) * w / max(1, w // 13)), r.choice((-1, 1)), h * r.uniform(.45, .85)
        for y in range(int(deep)):
            dark(x, y)
            if r.random() < .5: x += side; dark(x, y)
            if r.random() < .25: side = -side
            if r.random() < .3: bare(x + 1, y, 3)
    if w > 9 and h > 4:                                         # three claws side by side, bare metal in the grooves
        x0, n, s = r.randrange(2, w - 8), min(h - 2, r.randint(4, 6)), r.choice((-1, 1)); y0 = r.randrange(0, max(1, h - n - 1))
        for k in range(3):
            for i in range(n): x = x0 + 3 * k + (i // 2 if s > 0 else (n - i) // 2); dark(x, y0 + i + (k == 1)); bare(x + 1, y0 + i + (k == 1), 3.8 if i < n - 1 else 2)
    return c


def _harm_mat(name, soot):
    def paint(w, h, ox, oy, r): return _harm(Tones(w, h, 'clear'), w, h, r, soot)
    MATS[name], SOFT[name] = paint, 0
    SIZED.add(name)


for _k in range(4): _harm_mat(f'hurt_{_k}', False); _harm_mat(f'soot_{_k}', True)


@mat(0, sized=True)
def star_crack(w, h, ox, oy, r):
    """Glass with a blow in it."""
    c, cx, cy = Tones(w, h, 'clear'), w * 2 // 5, h // 2
    for dx, dy in ((1, 0), (1, 1), (0, 1), (-1, 1), (-1, 0), (-1, -1), (0, -1), (1, -1)):
        x, y = cx, cy
        for k in range(r.randint(3, 6)): c.put(x, y, 5 if k < 2 else 4, 'glass'); x, y = x + dx * (r.random() < .85), y + dy * (r.random() < .85)
    return c


def engine():
    """A furnace on wheels: fat iron boiler, fire box with the mouth to the driver, tall chimney, slab-stone ram."""
    m = Car('engine', 4)
    b = m.body
    m.box(b, (4, 4, -5), (12, 9, 22), 'deep'); m.box(b, (1, 9, -4), (15, 11, 23), {'side': 'iron', 'u': 'planks', 'd': 'deep'})
    # the ram: a stepped prow of slab stone
    m.box(b, (1, 3, -6), (15, 11, -4), 'deep'); m.box(b, (3, 3, -7), (13, 8, -6), 'deep', 's')
    # boiler
    m.round(b, (8, 16, 2), 'z', 5, 14, 'plate', 1)
    for z in (-4.1, 4): m.round(b, (8, 16, z + .5), 'z', 5, 1, 'sheet', 1, grow=.5)
    m.box(b, (6, 14, -5.6), (10, 18, -5), 'sheet', 's')
    m.box(b, (5, 20, -3), (11, 24, 3), 'deep', 'd'); m.box(b, (4, 24, -4), (12, 26, 4), 'iron', marks={'u': [(2, 2, 6, 6, 'hole')]}); m.box(b, (6.2, 20, 5.5), (9.8, 22.5, 7), 'sheet', 'ds')
    for x in (1, 11): m.box(b, (x, 11, -6), (x + 4, 15, -4), {'n': 'lamp', 'all': 'iron'}, '', 'n')
    # fire box, as a furnace: mouths on both sides and the big one to the driver
    m.box(b, (2, 11, 7), (14, 23, 13), {'all': 'cobble', 'u': 'stone'}, 'd')
    m.box(b, (4, 13, 13), (12, 20, 13.3), {'s': 'fire'}, 'nweud', 's')
    for x, f in ((1.7, 'w'), (14, 'e')): m.box(b, (x, 13, 8), (x + .3, 18, 12), {f: 'fire'}, 'nsweud'.replace(f, ''), f)
    # the driver's stand: low sides, bench, two levers
    for x in (1, 13): m.box(b, (x, 11, 14), (x + 2, 15, 23), {'all': 'planks', 'u': 'beam'}, 'd')
    m.box(b, (3, 11, 21), (13, 14, 23), {'all': 'planks', 'u': 'beam'}, 'dwe')
    m.box(b, (4, 9.5, 16), (12, 11.25, 21), 'beam', 'd')
    for x in (3, 12): m.box(b, (x, 11, 14), (x + 1, 17, 15), 'iron', 'd'); m.box(b, (x - .5, 17, 13.5), (x + 1.5, 19, 15.5), 'sheet')
    m.hooks(5, 21, 23.5)
    rod = m.bone('rod', 'body', (8, 6, 8))
    for x in (.5, 14.5): m.box(rod, (x, 5, -1), (x + 1, 7, 17), 'sheet')
    m.bone('smoke', 'body', (8, 26, 0)); m.bone('seat', 'body', (8, 11.25, 18)); m.bone('wound', 'body', (8, 22, 6))
    N = 16
    go = [(i / N, 0, round(2 * math.cos(math.tau * i / N) - 2, 3), round(-2 * math.sin(math.tau * i / N), 3)) for i in range(N + 1)]
    m.anim('idle', 1.5, [(b, 'pos', [(0, 0, 0, 0), (.1, 0, .35, 0), (.2, 0, 0, 0), (.75, 0, 0, 0), (.85, 0, .25, 0), (.95, 0, 0, 0), (1.5, 0, 0, 0)], 'linear')])
    m.harm([('w', .4, (-4, 23), (8, 14)), ('e', 15.6, (-4, 23), (8, 14)), ('w', 2.3, (-4, 7), (13, 20)), ('e', 13.7, (-4, 7), (13, 20)), ('w', 1.5, (7, 13), (17, 23)), ('e', 14.5, (7, 13), (17, 23)), ('n', -7.3, (1, 15), (3, 10)), ('u', 23.2, (7, 13), (2, 14))],
           [((.2, 7, 14.5), (1.2, 15, 18), 'planks', [('x', 24), ('z', -14)]), ((14.6, 6, -3), (15.6, 11, 2), 'iron', [('z', 22), ('x', 8)])],
           [((14.8, 5, 15), (15.8, 14, 18), 'planks', [('x', -38), ('z', 16)]), ((.2, 4, 2), (1.2, 10, 8), 'iron', [('z', -30), ('x', -12)]), ((5, 23.4, 8), (11, 24.2, 13), 'cobble', [('z', 14)])])
    m.done([(rod, 'pos', go, 'linear')])


def frame(m):
    """The cars' frame: two beams, hooks."""
    m.box(m.body, (4, 3, -5), (12, 4, 21), 'deep'); m.hooks(2.5, -6, 22)


def cargo_car():
    """An open wagon: spruce tub in an iron frame; four groups of crates and sacks pile up in it."""
    m = Car('cargo_car', 3, (1.3, 2.8))
    b = m.body
    frame(m)
    # the tub begins over the wheels (y 6), so that they stand free and show that it rolls
    m.box(b, (1, 6, -5), (15, 6.5, 21), {'u': 'planks', 'd': 'deep'}, 'nswe'); m.box(b, (4, 4, -4.5), (12, 6, 20.5), 'deep', 'u')
    for x, i in ((1, 'w'), (13, 'e')): m.box(b, (x, 6, -5), (x + 2, 14, 21), 'planks', 'ud', edge='lrd')
    for z in (-5, 19): m.box(b, (3, 6, z), (13, 14, z + 2), 'planks', 'udwe', edge='d')
    for x in (.75, 12.25):                                                   # iron: corner posts, one in the middle, a rim
        for z in (-5.25, 6.5, 18.25): m.box(b, (x, 5.75, z), (x + 3, 14, z + 3), 'iron', 'u')
    for x in (1, 13): m.box(b, (x, 3.5, 6.5), (x + 2, 5.75, 9.5), 'iron', 'u')          # a step, half way
    for a, c, k in (((.5, 14, -5.5), (3, 16, 21.5), ''), ((13, 14, -5.5), (15.5, 16, 21.5), ''), ((3, 14, -5.5), (13, 16, -3), 'we'), ((3, 14, 19), (13, 16, 21.5), 'we')): m.box(b, a, c, 'iron', k)
    crate = lambda g, a, c: (m.box(g, a, c, 'chest_wood', 'd'), m.box(g, (a[0] - .2, a[1] + 2, a[2] - .2), (c[0] + .2, a[1] + 3, c[2] + .2), 'iron', 'ud'))
    bag = lambda g, x, y, z: (m.box(g, (x, y, z), (x + 5, y + 5, z + 5), 'sack', 'd'), m.box(g, (x + 1.5, y + 5, z + 1.5), (x + 3.5, y + 6.5, z + 3.5), 'leather', 'd'))
    g = [m.bone(f'load_{i}', 'body') for i in range(1, 5)]
    crate(g[0], (3.4, 5, -2.6), (9, 11, 3.4)); bag(g[0], 3.5, 5, 13)
    crate(g[1], (7, 5, 12), (12.6, 11, 18.6)); bag(g[1], 7.6, 5, 5); bag(g[1], 9.2, 5, -2)
    crate(g[2], (3.6, 11, 3), (10, 17, 9)); bag(g[2], 7.5, 11, 13); bag(g[2], 3.6, 10, 12.4)
    crate(g[3], (5, 17, 4), (11, 22.5, 10)); bag(g[3], 7.6, 11, -2); bag(g[3], 6.3, 15.3, 11.8); bag(g[3], 4.2, 11.3, -2.6)
    m.harm([('w', .3, (-5.5, 21.5), (6, 16)), ('e', 15.7, (-5.5, 21.5), (6, 16)), ('n', -5.8, (.5, 15.5), (6, 16)), ('s', 21.8, (.5, 15.5), (6, 16))],
           [((-.3, 4.5, -2), (.7, 7.5, 7), 'planks', [('x', 16), ('z', -12)]), ((15.3, 5, 11), (16.3, 8, 19), 'planks', [('x', -14), ('z', 10)])],
           [((-.6, 3.5, 11), (.4, 6.5, 20), 'planks', [('x', -32), ('z', -18)]), ((15.6, 3, -3), (16.6, 6, 6), 'planks', [('x', 34), ('z', 20)]), ((-.4, 11, 17), (.6, 17, 21), 'iron', [('x', 28), ('z', 14)])])
    m.bone('wound', 'body', (5, 13, 15))
    m.done()


def tank_car():
    """A lying barrel of glass in iron hoops; the liquid shows from both sides."""
    m = Car('tank_car', 3, (1.3, 2.8))
    b = m.body
    frame(m)
    m.box(b, (3, 4, -4), (13, 6, 20), 'beam'); m.box(b, (3, 17, -4), (13, 19, 20), {'all': 'planks', 'd': 'dark'})
    for x, f in ((1.6, 'w'), (14.3, 'e')): m.box(b, (x, 6, -4), (x + .1, 17, 20), {'w': 'glass', 'e': 'glass'}, 'nsud')
    for z in (-4, 18): m.box(b, (1.5, 6, z), (14.5, 17, z + 2), 'planks'); m.box(b, (2.75, 4.5, z - .25), (13.25, 18.5, z + 2.25), 'planks')
    for z in (-4.5, 6.5, 17.5):                                              # hoops, stepped round the corners
        for a, c in (((1, 7, z), (2.5, 16, z + 3)), ((13.5, 7, z), (15, 16, z + 3)), ((4, 18, z), (12, 19.5, z + 3)), ((2, 16, z), (4, 18, z + 3)), ((12, 16, z), (14, 18, z + 3)), ((2, 5, z), (4, 6.9, z + 3)), ((12, 5, z), (14, 6.9, z + 3))): m.box(b, a, c, 'iron')
    m.round(b, (8, 20.25, 12.5), 'y', 3, 2.5, 'sheet', 1, skip='f'); m.box(b, (7, 21.5, 11.5), (9, 22, 13.5), 'iron', 'd')
    f = m.bone('fluid', 'body', (8, 6, 8))
    m.box(f, (2.4, 6, -2), (13.6, 7, 18), 'fluid', 'd')
    m.harm([('w', .7, (-4, 20), (5, 18)), ('e', 15.3, (-4, 20), (5, 18)), ('n', -4.8, (2, 14), (5, 18)), ('s', 20.8, (2, 14), (5, 18))],
           [((2, 18.5, 1), (5, 19.5, 9), 'planks', [('x', 14), ('z', 12)]), ((.1, 5, 6.6), (1.1, 10, 9.4), 'iron', [('z', -20)])],
           [((14.6, 3.5, 6.6), (15.6, 10, 9.4), 'iron', [('z', 26)]), ((11, 18.8, 9), (14, 19.8, 18), 'planks', [('x', -18), ('z', -16)]), ((3, 3.4, -5.6), (11, 6, -4.6), 'planks', [('z', 18), ('x', 10)])])
    for x, f in ((1.3, 'w'), (14.7, 'e')):
        for z in (-1.5, 9.5): m.box(next(k for k in m.bones if k.name == 'hurt'), (x, 7, z), (x, 16, z + 8), {f: 'star_crack'}, 'nsweud'.replace(f, ''), edge='')
    m.bone('wound', 'body', (10, 20, 4))
    m.done()


def gun_car():
    """The long gun on wheels: a slab-stone mount that turns on a ring, a fat dark barrel in copper bands, shells in a rack behind.
    Bones and pivots of the gun are the long gun's own (docs/art/gear.md); only the barrel is shorter and slimmer."""
    m = Car('gun_car', 3, (1.3, 2.8))
    b = m.body
    frame(m)
    m.box(b, (1, 5.9, -5), (15, 7, 21), {'side': 'iron', 'u': 'planks', 'd': 'deep'}); m.box(b, (4, 4, -4.5), (12, 5.9, 20.5), 'deep', 'u')
    for z in (-5.5, 18.5): m.box(b, (.5, 5, z), (15.5, 9, z + 3), 'deep')
    m.round(b, (8, 8.5, 8), 'y', 7, 3, 'iron', 1, skip='f')
    for x in (2.5, 6.5, 10.5):                                               # shells, points up, in a rack
        m.box(b, (x, 9, 18.75), (x + 3, 13, 21.25), 'iron', 'd'); m.box(b, (x + .5, 13, 19), (x + 2.5, 15, 21), 'deep', 'd'); m.box(b, (x - .2, 10, 18.55), (x + 3.2, 11, 21.45), 'sheet', 'ud')
    yaw = m.bone('yaw', 'body', (8, 14, 8))
    m.round(yaw, (8, 11.5, 8), 'y', 6, 3, 'deep', 1, skip='f')
    for x, o in ((.75, .25), (13, 15.25)):
        m.box(yaw, (x, 12, 1), (x + 2.25, 21, 15), 'deep_bricks'); m.box(yaw, (x, 21, 4), (x + 2.25, 31, 12), 'deep', 'd'); m.box(yaw, (o, 24, 6), (o + .5, 28, 10), 'sheet')
    l = m.bone('lamp', 'yaw', (14, 31, 8)); m.box(l, (13.1, 31, 7), (15.1, 33, 9), 'lamp', 'd', 'nsweu')
    pitch = m.bone('pitch', 'yaw', (8, 26, 8))
    m.box(pitch, (2.9, 20.5, 3.75), (13.1, 31.5, 12.25), 'iron')
    barrel = m.bone('barrel', 'pitch', (8, 26, 8))
    m.box(barrel, (3, 21, 12), (13, 31, 17), 'deep', 'n'); m.box(barrel, (3.5, 21.5, -18), (12.5, 30.5, 4), 'deep', 'ns')
    for z in (-10, -1): m.box(barrel, (3, 21, z), (13, 31, z + 3), 'sheet')
    m.box(barrel, (2, 20, -22), (14, 32, -17), 'deep', marks={'n': [(3, 3, 9, 9, 'hole')]})
    d = m.bone('breech', 'pitch', (3, 26, 17))
    m.box(d, (3.5, 21.5, 17), (12.5, 30.5, 18.5), 'iron', 'n'); m.box(d, (7, 23, 18.5), (9, 29, 19.5), 'sheet', 'n'); m.box(d, (5, 25, 18.5), (11, 27, 19.25), 'sheet', 'n')
    m.bone('mouth', 'barrel', (8, 26, -22))
    back = [(0, 0), (.08, 6), (.2, 5.6), (.8, 0), (1.6, 0)]
    m.anim('fire', 1.6, [(barrel, 'pos', [(t, 0, 0, z) for t, z in back], 'smooth'), (d, 'pos', [(t, 0, 0, z) for t, z in back], 'smooth'),
                         (d, 'rot', [(0, 0, 0, 0), (.85, 0, 0, 0), (1.05, 0, -100, 0), (1.3, 0, -100, 0), (1.5, 0, 0, 0), (1.6, 0, 0, 0)], 'smooth'),
                         (pitch, 'rot', [(0, 0, 0, 0), (.06, 3, 0, 0), (.16, -1.5, 0, 0), (.28, .8, 0, 0), (.4, 0, 0, 0), (1.6, 0, 0, 0)], 'smooth')], loop=False)
    m.harm([('w', .2, (-5.5, 21.5), (4.9, 9)), ('e', 15.8, (-5.5, 21.5), (4.9, 9)), ('n', -5.8, (.5, 15.5), (5, 9)), ('s', 21.8, (.5, 15.5), (5, 9)), ('u', 7.2, (-2.4, 18.4), (1, 15)), ('u', 9.2, (-5.5, -2.5), (.5, 15.5))],
           [((.1, 2.5, 3), (1.1, 7, 12), 'iron', [('x', 10), ('z', -18)]), ((14.9, 2.5, 12), (15.9, 7, 18), 'iron', [('x', -12), ('z', 16)])],
           [((14.9, 1.8, -2), (15.9, 7, 7), 'iron', [('x', 22), ('z', 28)]), ((-.4, 3, 13), (.6, 6, 21), 'planks', [('x', -30), ('z', -16)]), ((3, 7.4, -2), (6, 8.2, 2), 'planks', [('x', -24)])])
    m.bone('wound', 'body', (4, 9, 17))
    m.done()


# ------------------------------------------------------------------------------------------------------- high-speed track
# one line across the track, from its left edge: the heads of the rails lie where the game's own lie (2-3, 12-13), a pixel heavier
STEEL = {1: ('metal', 1.6), 2: ('metal', 5), 3: ('metal', 3.4), 4: ('deep', 1.6), 11: ('metal', 1.6), 12: ('metal', 5), 13: ('metal', 3.4), 14: ('deep', 1.6)}
STRIP = {7: ('diamond', 3.6), 8: ('diamond', 2)}       # diamond is the fast one, as it is with belts; gold read as a line on a road


def fast_track(corner):
    """Smooth stone slabs laid close, two to a block, heavy bright rails, and a diamond strip that never breaks. Straight: runs up
    the picture; corner: joins the bottom and the right edge, the same line across swept round the corner of the block."""
    c = Px(16, 16)
    r = rng('fast track')
    grain = [[r.choice((0, 0, 0, .5, -.5)) for _ in range(16)] for _ in range(16)]
    for y in range(16):
        for x in range(16):
            if corner:
                d = math.hypot(16 - x - .5, 16 - y - .5)
                k, along = int(16 - d) if d < 16 else -1, math.degrees(math.atan2(16 - y - .5, 16 - x - .5)) / 90
                near = [(along - j) * d * math.pi / 2 for j in (.25, .75)]
                joint, first = any(abs(q) < .55 for q in near), any(.55 <= q < 1.5 for q in near)
            else: k, joint, first = x, y in (3, 11), y in (4, 12)
            if k < 0: continue
            if k in STRIP: q = STRIP[k]
            elif k in STEEL: q = STEEL[k]
            elif joint: q = ('stone', .2)
            else: q = ('stone', 4.3 + grain[y][x] + (.9 if first else 0) - (1.3 if k in (0, 15) else 0))
            c.set(x, y, tone(*q))
    return c


def icon_gun(i):
    """The barrel points up and to the left, out of a mount on the wagon."""
    i.part(rect(0, 10, 16, 13), 'deep', 3.2); i.part(rect(6, 6, 14, 12), 'stone', 2.4)
    i.part(capsule(4, 3.4, 11, 8.6, 2.7), 'deep', 3.4); i.part(poly((4.4, -.6), (7.4, 2.6), (3, 7.6), (-.2, 4.2)), 'deep', 2.8)
    i.dots([(2, 3), (2, 4), (3, 2)], 'pitch', 0); i.dots([(8, 4), (7, 5), (6, 6)], 'copper', 4); i.dots([(9, 4), (8, 5), (7, 6), (6, 7)], 'copper', 2.6)
    i.part(rect(9, 7, 13, 11), 'copper', 3); _wheels(i)


def icon_fast(i):
    """Three slabs, the rails and the strip over them, from above, as the game shows its own rails."""
    for y in (1, 6, 11):
        for x in range(16):
            for k in range(4): i.set(x, y + k, tone('stone', (5, 4.2, 3.6, 1)[k] - (1.4 if x == 15 else 0) + (.6 if x == 0 and k < 3 else 0)))
    for y in range(16):
        for x, q in {**STEEL, **STRIP}.items(): i.set(x, y, tone(*q))


def fast_rail():
    """A real rail: flat pictures on the game's own rail models, turned as the game turns them."""
    id = 'high_speed_rail'
    save_tex(id, fast_track(False).image()); save_tex(id + '_corner', fast_track(True).image())
    for end, parent in (('', 'rail_flat'), ('_corner', 'rail_curved'), ('_raised_ne', 'template_rail_raised_ne'), ('_raised_sw', 'template_rail_raised_sw')):
        write_json(f'models/block/{id}{end}.json', {'parent': f'minecraft:block/{parent}', 'render_type': 'minecraft:cutout', 'textures': {'rail': f'clamorworks:block/{id}' + ('_corner' if end == '_corner' else '')}})
    shapes = {'north_south': ('', 0), 'east_west': ('', 90), 'ascending_north': ('_raised_ne', 0), 'ascending_east': ('_raised_ne', 90), 'ascending_south': ('_raised_sw', 0), 'ascending_west': ('_raised_sw', 90),
              'south_east': ('_corner', 0), 'south_west': ('_corner', 90), 'north_west': ('_corner', 180), 'north_east': ('_corner', 270)}
    write_json(f'blockstates/{id}.json', {'variants': {f'shape={k}': variant(id + end, y) for k, (end, y) in shapes.items()}})


# ------------------------------------------------------------------------------------------------------- beside the track
def station_post():
    """A spruce post on a stone foot with a board that shows a cart on rails, a lantern, and a pennant that code tints."""
    m = Mk('station_post', (1, 2, 1)); b = m.bone('root', baked=True)
    m.box(b, (3, 0, 3), (13, 3, 13), 'stone_bricks'); m.box(b, (6, 3, 6), (10, 26, 10), 'beam', 'ud', edge='lr')
    m.box(b, (1, 8, 4), (15, 21, 6), {'n': 'sign_cart', 's': 'planks', 'all': 'beam'})
    m.box(b, (5, 26, 5), (11, 27, 11), 'iron'); m.box(b, (6, 27, 6), (10, 30, 10), 'lamp', 'd', 'nswe'); m.box(b, (5, 30, 5), (11, 31, 11), 'iron')
    f = m.bone('flag', 'root', (8, 26, 8))
    m.box(f, (10, 20, 7.5), (17, 26, 8.5), 'wool'); m.box(f, (17, 23, 7.5), (19, 26, 8.5), 'wool', 'w'); m.box(f, (17, 20, 7.5), (18, 22, 8.5), 'wool', 'w')
    m.anim('idle', 2.0, [(f, 'rot', [(0, 0, -8, 0), (1, 0, 8, 0), (2, 0, -8, 0)], 'smooth')])
    m.save(particle='planks'); facing_state('station_post')


def signals():
    """Red is a square, amber a diamond, green a cross. rail_signal: a column of three. chain_signal: a triangle of three on
    two posts with a big chain link hanging between them."""
    for id in ('rail_signal', 'chain_signal'):
        for lit in ('red', 'amber', 'green'):
            m = Mk(f'{id}_{lit}', (1, 2, 1)); b = m.bone('root', baked=True)
            pane = lambda x, y, k, z: (m.box(b, (x, y, z - .5), (x + 7, y + 7, z), {'n': f'light_{k}_{int(k == lit)}', 'all': 'deep'}, 's', 'n' if k == lit else ''), m.box(b, (x, y + 6, z - 3), (x + 7, y + 7, z - .5), 'iron', 's'))
            if id == 'rail_signal':
                m.box(b, (4, 0, 4), (12, 3, 12), 'stone_bricks'); m.box(b, (6, 3, 6), (10, 7, 10), 'iron', 'ud', edge='lr')
                m.box(b, (3, 7, 6), (13, 30, 10), 'deep'); m.box(b, (2, 30, 5), (14, 31, 11), 'stone')
                for k, y in (('red', 22.5), ('amber', 15.25), ('green', 8)): pane(4.5, y, k, 6)
                m.box(b, (7, 25, 10), (9, 27, 10.5), 'wool', 'n')
            else:
                for x in (.5, 12.5): m.box(b, (x, 0, 6.5), (x + 3, 12, 9.5), 'beam', 'ud', edge='lr')
                m.box(b, (.5, 12, 6), (15.5, 20, 10), 'deep'); m.box(b, (4, 20, 6), (12, 27, 10), 'deep', 'd'); m.box(b, (3, 27, 5), (13, 28, 11), 'stone')
                for k, x, y in (('red', 4.5, 19.75), ('amber', 8.25, 12.5), ('green', .75, 12.5)): pane(x, y, k, 6)
                m.box(b, (7, 15, 10), (9, 17, 10.5), 'wool', 'n')
                # a chain: one big link flat to the front, hung on a short one that is seen edge on
                for a, c in (((4.5, 2, 7), (6.5, 10, 9)), ((9.5, 2, 7), (11.5, 10, 9)), ((6.5, 8, 7), (9.5, 10, 9)), ((6.5, 2, 7), (9.5, 4, 9)), ((7, 8, 5), (9, 12, 7)), ((7, 8, 9), (9, 12, 11)), ((7, 6, 5), (9, 8, 11))): m.box(b, a, c, 'plate')
            m.save(particle='deep', item=False)
            if lit == 'green': m.save_item(particle=tex('deep'), id=id)
        write_json(f'blockstates/{id}.json', {'variants': {f'facing={f},light={k}': variant(f'{id}_{k}', y) for f, y in TURN.items() for k in ('red', 'amber', 'green')}})


# ------------------------------------------------------------------------------------------------------------------ items
def _wheels(i, xs=(1, 10)):
    for x in xs: i.part(rect(x, 11, x + 5, 16) - {(x, 11), (x + 4, 11), (x, 15), (x + 4, 15)}, 'metal', 2.4); i.set(x + 2, 13, tone('deep', 0))


def icon_engine(i):
    i.part(rect(0, 9, 16, 13), 'deep', 3); i.part(rect(4, 5, 12, 11), 'metal', 2.7); i.part(rect(5, 0, 9, 6), 'deep', 3)
    i.part(rect(10, 2, 16, 11), 'stone', 2.8); i.part(rect(11, 5, 15, 10), 'glow', 3); i.dots([(12, 8), (13, 7), (13, 8)], 'glow', 5)
    i.part(rect(0, 6, 4, 12), 'deep', 3.4); _wheels(i)


def icon_cargo(i):
    i.part(disc(5, 4.5, 3.4), 'paper', 1.8); i.part(rect(6, 1, 13, 8), 'planks', 3.8); i.part(rect(0, 5, 16, 13), 'planks', 3); i.part(rect(0, 4, 16, 7), 'metal', 3)
    for x in (0, 13): i.part(rect(x, 5, x + 3, 13), 'metal', 2.8)
    _wheels(i)


def icon_tank(i):
    i.part(rect(0, 10, 16, 13), 'deep', 3); i.part(rect(1, 2, 15, 12), 'glass', 2)
    for y in range(6, 11):
        for x in range(2, 14): i.set(x, y, tone('water', 3.4 if y == 6 else 2.6 if (x + y) % 5 else 3.3))
    for x in (1, 7, 12): i.part(rect(x, 1, x + 3, 13), 'metal', 2.9)
    i.part(rect(5, 0, 9, 3), 'copper', 3); _wheels(i)


ICONS = {'engine': icon_engine, 'cargo_car': icon_cargo, 'tank_car': icon_tank, 'gun_car': icon_gun, 'high_speed_rail': icon_fast}


def save_icons(icons, handheld=()):
    for name, paint in icons.items():
        i = Icon(name)
        paint(i)
        save_tex(name, i.image(), 'item')
        write_json(f'models/item/{name}.json', {'parent': 'item/handheld' if name in handheld else 'item/generated', 'textures': {'layer0': f'clamorworks:item/{name}'}})


def build():
    engine(); cargo_car(); tank_car(); gun_car(); fast_rail(); station_post(); signals()
    save_icons(ICONS)
