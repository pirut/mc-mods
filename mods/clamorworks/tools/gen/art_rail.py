"""Trains: an engine, two cars, and the posts beside the track. Cars are drawn whole by code: no baked bones."""
import math
from artkit import *
from cwlib import write_json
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
        self.save(block_model=False, item=False)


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
    m.bone('smoke', 'body', (8, 26, 0)); m.bone('seat', 'body', (8, 11.25, 18))
    N = 16
    go = [(i / N, 0, round(2 * math.cos(math.tau * i / N) - 2, 3), round(-2 * math.sin(math.tau * i / N), 3)) for i in range(N + 1)]
    m.anim('idle', 1.5, [(b, 'pos', [(0, 0, 0, 0), (.1, 0, .35, 0), (.2, 0, 0, 0), (.75, 0, 0, 0), (.85, 0, .25, 0), (.95, 0, 0, 0), (1.5, 0, 0, 0)], 'linear')])
    m.done([(rod, 'pos', go, 'linear')])


def frame(m):
    """The cars' frame: two beams, hooks."""
    m.box(m.body, (4, 3, -5), (12, 4, 21), 'deep'); m.hooks(2.5, -6, 22)


def cargo_car():
    """An open wagon: spruce tub in an iron frame; four groups of crates and sacks pile up in it."""
    m = Car('cargo_car', 3, (1.3, 2.8))
    b = m.body
    frame(m)
    m.box(b, (1, 4, -5), (15, 5, 21), {'u': 'planks', 'd': 'deep'}, 'nswe')
    for x, i in ((1, 'w'), (13, 'e')): m.box(b, (x, 4, -5), (x + 2, 14, 21), 'planks', 'ud', edge='lrd')
    for z in (-5, 19): m.box(b, (3, 4, z), (13, 14, z + 2), 'planks', 'udwe', edge='d')
    for x in (.75, 12.25):                                                   # iron: corner posts, one in the middle, a rim
        for z in (-5.25, 6.5, 18.25): m.box(b, (x, 4, z), (x + 3, 14, z + 3), 'iron', 'ud')
    for a, c, k in (((.5, 14, -5.5), (3, 16, 21.5), ''), ((13, 14, -5.5), (15.5, 16, 21.5), ''), ((3, 14, -5.5), (13, 16, -3), 'we'), ((3, 14, 19), (13, 16, 21.5), 'we')): m.box(b, a, c, 'iron', k)
    crate = lambda g, a, c: (m.box(g, a, c, 'chest_wood', 'd'), m.box(g, (a[0] - .2, a[1] + 2, a[2] - .2), (c[0] + .2, a[1] + 3, c[2] + .2), 'iron', 'ud'))
    bag = lambda g, x, y, z: (m.box(g, (x, y, z), (x + 5, y + 5, z + 5), 'sack', 'd'), m.box(g, (x + 1.5, y + 5, z + 1.5), (x + 3.5, y + 6.5, z + 3.5), 'leather', 'd'))
    g = [m.bone(f'load_{i}', 'body') for i in range(1, 5)]
    crate(g[0], (3.4, 5, -2.6), (9, 11, 3.4)); bag(g[0], 3.5, 5, 13)
    crate(g[1], (7, 5, 12), (12.6, 11, 18.6)); bag(g[1], 7.6, 5, 5); bag(g[1], 9.2, 5, -2)
    crate(g[2], (3.6, 11, 3), (10, 17, 9)); bag(g[2], 7.5, 11, 13); bag(g[2], 3.6, 10, 12.4)
    crate(g[3], (5, 17, 4), (11, 22.5, 10)); bag(g[3], 7.6, 11, -2); bag(g[3], 6.3, 15.3, 11.8); bag(g[3], 4.2, 11.3, -2.6)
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
    m.done()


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


ICONS = {'engine': icon_engine, 'cargo_car': icon_cargo, 'tank_car': icon_tank}


def save_icons(icons, handheld=()):
    for name, paint in icons.items():
        i = Icon(name)
        paint(i)
        save_tex(name, i.image(), 'item')
        write_json(f'models/item/{name}.json', {'parent': 'item/handheld' if name in handheld else 'item/generated', 'textures': {'layer0': f'clamorworks:item/{name}'}})


def build():
    engine(); cargo_car(); tank_car(); station_post(); signals()
    save_icons(ICONS)
