"""Heavy industry: the mast, the pump, the reactor and what hangs on it; hot pipes, the ember lode; plates, drums and ember."""
import math
from artkit import *
from art_rail import save_icons
from cwlib import rng, save_tex, write_json
from items import capsule, disc, poly, rect
from machines import Machine, loop

SMALL_PICTURES['down'] = ['..pp..', '..pp..', '..pp..', 'pppppp', '.pppp.', '..pp..']


# ------------------------------------------------------------------------------------------------------------------ paint
@mat(0, sized=True)
def plate_frame(w, h, ox, oy, r):
    """An empty socket for a tuning plate: a copper rim, a dark hollow, four pins for the holes in the plate."""
    c = Tones(w, h, 'deep', .6)
    for y in range(h):
        for x in range(w):
            d, tl = min(x, y, w - 1 - x, h - 1 - y), min(x, y) <= min(w - 1 - x, h - 1 - y)
            if d == 0: c.put(x, y, 4 if tl else 1.6, 'copper')
            elif d == 1: c.put(x, y, 0 if tl else 1.8)
            elif {x, w - 1 - x} & {3} and {y, h - 1 - y} & {3}: c.put(x, y, 4, 'metal')
            else: c.add(x, y, r.choice((0, 0, .5, -.4)))
    return c


def _ember_bar(heat):
    def paint(w, h, ox, oy, r):
        """Dark iron with a seam down the middle that heats up."""
        c, g = Tones(w, h, 'deep', 1.6), clusters(r, w, h, .5, 4, .6)
        for y in range(h):
            for x in range(w):
                c.put(x, y, 1.9 + g[y][x])
                if h // 2 - 1 <= y < h / 2 + (h % 2 == 0): c.put(x, y, (.4, 1.2, 3.1)[heat] + (0, .6, .8)[heat] * ((x * 3 + y) % 5 == 0), 'deep' if heat == 0 else 'ember')
                elif heat == 2 and h > 4 and abs(y - (h - 1) / 2) < 2: c.put(x, y, 1.2, 'ember')
        return c
    return paint


for _h in (0, 1, 2): MATS[f'hot_{_h}'], SOFT[f'hot_{_h}'] = _ember_bar(_h), .7; SIZED.add(f'hot_{_h}')


@mat(.9)
def dark_iron(w, h, ox, oy, r):
    c, g = Tones(w, h, 'deep', 2.6), clusters(r, w, h, .6, 4, .6)
    for y in range(h):
        for x in range(w): c.put(x, y, 2.6 + g[y][x])
    return c


@mat(.6)
def cells_hot(w, h, ox, oy, r):
    """White-orange embers packed in short tubes: caps of dark iron every 8 px."""
    c, g = Tones(w, h, 'ember', 4), clusters(r, w, h, .5, 2, .6)
    for y in range(h):
        for x in range(w):
            bx, by = (ox + x) % 7, (oy + y) % 8
            if by == 7: c.put(x, y, 1.6, 'deep')
            elif bx in (0, 6): c.put(x, y, 1.4)
            else: c.put(x, y, (3, 4.2, 5, 4.2, 3)[bx - 1] + g[y][x] * .6)
    return c


@mat(.5)
def coil_hot(w, h, ox, oy, r):
    c, g = Tones(w, h, 'ember', 3.4), clusters(r, w, h, .6, 3, .6)
    for y in range(h):
        for x in range(w): c.put(x, y, 3.5 + g[y][x])
    return c


@mat(0, sized=True)
def scale(w, h, ox, oy, r):
    """A thermometer's board: pale, with a dark slit and ticks."""
    c = Tones(w, h, 'paper', 3.4)
    for y in range(h):
        for x in range(w):
            if min(x, y, w - 1 - x, h - 1 - y) == 0: c.put(x, y, 3.6 if x == 0 or y == 0 else 1.4, 'copper')
            elif w // 2 - 1 <= x <= w // 2: c.put(x, y, .5, 'deep')
            elif y % 4 == 2 and y < h - 4: c.put(x, y, 1, 'deep')
    return c


# --------------------------------------------------------------------------------------------------------------- machines
def tuning_mast():
    """A tuning fork as tall as a house, its foot in a copper collar on a stone plinth. Three sockets for plates in front."""
    m = Machine('tuning_mast', 1, 4)
    b, u = m.b, m.up()
    m.box(b, (-16, 0, -14), (32, 2, 32), 'deep'); m.box(b, (-14, 2, -13), (30, 17, 30), 'stone_bricks', 'd'); m.box(b, (-16, 17, -14), (32, 20, 32), 'stone')
    for x in (-13, 2, 17): m.box(b, (x, 3, -15), (x + 12, 15, -13), {'n': 'plate_frame', 'all': 'iron'}, 's')
    m.bone('sign', 'root', (8, 9, -15))
    for x, f in ((-16, 'w'), (30, 'e')): m.box(b, (x, 4, 2), (x + 2, 16, 14), {f: 'sign_fork', 'all': 'iron'})
    m.round(b, (8, 21, 9), 'y', 9, 2, 'iron', 2, skip='f'); m.round(b, (8, 25, 9), 'y', 7, 6, 'sheet', 2, skip='f')
    f = m.bone('fork', 'root', (8, 28, 9))
    m.box(f, (5, 26, 6.1), (11, 34, 11.9), 'plate', 'ud'); m.box(f, (-1, 33, 6), (17, 36, 12), 'plate'); m.box(f, (-4.9, 35, 5.9), (20.9, 40, 12.1), 'plate')
    for n, x in (('prong_l', -5), ('prong_r', 15)):
        q = m.bone(n, 'fork', (x + 3, 40, 9)); m.box(q, (x, 39, 6), (x + 6, 64, 12), 'plate', 'd'); setattr(m, n, q)
    N, L = 24, 2.0
    shake = lambda s: [(round(L * i / N, 4), 0, 0, round(s * (1.3 if i % 2 else -1.3) * (i not in (0, N)), 2)) for i in range(N + 1)]
    ch = [(m.prong_l, 'rot', shake(1), 'linear'), (m.prong_r, 'rot', shake(-1), 'linear')]
    # sound: brackets to the left and right that run outwards, one pair after the other
    for k, (d, h) in enumerate(((17, 6), (22, 8))):
        w = m.bone(f'wave_{k}', 'root', (8, 52, 9))
        for s in (-1, 1):
            x = 8 + s * d
            m.box(w, (x - 1, 52 - h, 8), (x + 1, 52 + h, 10), 'pointer')
            for y in (52 - h - 2, 52 + h): m.box(w, (x - 1 - 2 * s, y, 8), (x + 1 - 2 * s, y + 2, 10), 'pointer')
        K, keys = 16, []
        for i in range(K + 1):
            at = (i / K + k / 2) % 1
            far, thick = (15 + 8 * at) / d, max(.02, min(1, at / .15, (1 - at) / .15))
            keys.append((round(L * i / K, 4), round(far, 3), round(far * (.4 + .6 * thick), 3), round(thick, 3)))
        ch.append((w, 'scale', keys, 'linear'))
    m.anim('work', L, ch)
    m.done(particle='stone_bricks')


def _tube(m, b, z0, z1, skip=''):
    """A piece of pipe, as wide as the pipe block's own."""
    m.box(b, (4, 6, z0), (12, 10, z1), {'all': 'sheet', 'n': 'dark', 's': 'dark'}, skip, edge='', flat='lr')
    for y0, y1, x0, x1, h in ((10, 11, 5, 11, 'd'), (11, 12, 6, 10, 'd'), (5, 6, 5, 11, 'u'), (4, 5, 6, 10, 'u')): m.box(b, (x0, y0, z0), (x1, y1, z1), {'all': 'sheet', 'n': 'dark', 's': 'dark'}, skip + h, edge='ud', flat='lr')


def pump():
    """A fat copper drum with a pipe in at the back and out at the front. Behind the round windows a paddle wheel turns in the flow."""
    m = Machine('pump', 0, 1)
    b = m.b
    m.box(b, (2, 0, 2), (14, 1, 14), 'deep')
    _tube(m, b, 0, 3, 's'); _tube(m, b, 13, 16, 'n')
    for z in (.25, 14.75): m.round(b, (8, 8, z + .5), 'z', 5, 1, 'iron', 1)
    m.round(b, (8, 8, 8), 'x', 7, 12, 'sheet', 1, hole=5)
    for x in (1.5, 14.5): m.round(b, (x, 8, 8), 'x', 6, 1, 'iron', 1, hole=5)
    m.box(b, (7.5, 3, 3), (8.5, 13, 13), {'w': 'dark', 'e': 'dark'}, 'nsud')
    m.box(b, (2, 15, 2), (14, 16, 14), {'u': 'sign_push', 'all': 'iron'}, 'd')
    f = m.bone('fluid', 'root', (8, 3.2, 8)); m.box(f, (4.5, 3.2, 3.4), (11.5, 12.6, 12.6), 'fluid', 'dns')
    w = m.bone('wheel', 'root', (8, 8, 8))
    m.box(w, (1.6, 7, 7), (14.4, 9, 9), 'iron')
    for k in range(3):                                             # three bars crossed make six paddles, on both sides
        for x in (2.4, 11.9): m.box(w, (x - .04 * k, 7.25 - .05 * k, 3.6), (x + 1.7 + .04 * k, 8.75 + .05 * k, 12.4), 'plate', rot=("x", 60 * k), org=(x + .85, 8, 8))
    m.anim('work', 1.0, [(w, 'rot', [(0, 0, 0, 0), (1, -360, 0, 0)], 'linear')])
    m.done(particle='sheet')


def ember_reactor():
    """A heavy dark chamber. Behind the grate stand the ember cells, white hot; iron rods rise out of the roof; a thermometer."""
    m = Machine('ember_reactor', 1, 3)
    b = m.b
    m.box(b, (-16, 0, -16), (32, 4, 32), 'deep')
    m.box(b, (-15, 4, -13), (-4, 32, 31), 'deep_bricks', 'ude'); m.box(b, (22, 4, -13), (31, 32, 31), 'deep_bricks', 'udw')
    m.box(b, (-4, 4, 12), (22, 32, 31), {'s': 'deep_bricks', 'n': 'dark'}, 'uwed', edge=''); m.box(b, (-4, 23, -13), (22, 32, 12), {'n': 'deep_bricks', 'd': 'dark'}, 'uswe', edge='')
    for x, f in ((-4, 'e'), (22, 'w')): m.box(b, (x, 4, -13), (x, 23, 12), {f: 'dark'}, 'nsweud'.replace(f, ''), edge='')
    m.box(b, (-4, 4.1, -13), (22, 4.1, 12), {'u': 'dark'}, 'nswed')
    m.tall((-16, 32, -14), (32, 36, 32), 'deep')
    # grate in an iron frame
    for a, c in (((-6, 4, -15), (-3, 24, -13)), ((21, 4, -15), (24, 24, -13)), ((-3, 21, -15), (21, 24, -13)), ((-3, 4, -15), (21, 6, -13))): m.box(b, a, c, 'iron', 's')
    for x in (2, 8, 14): m.box(b, (x, 6, -14.5), (x + 2, 21, -13), 'iron', 'ud')
    m.box(b, (-3, 13, -14.25), (21, 15, -13.25), 'iron', 'we')
    m.box(m.up(), (2, 24, -16), (14, 36, -14), {'n': 'sign_reactor', 'all': 'iron'})
    # the thermometer
    m.box(b, (-15, 5, -15), (-9, 30, -13), {'n': 'scale', 'all': 'iron'}, 's'); m.box(b, (-14, 5.5, -16), (-10, 9.5, -15), 'spark', 's')
    h = m.bone('charge', 'root', (-12, 9.5, -15)); m.box(h, (-13, 9.5, -15.6), (-11, 25.5, -15), 'spark', 's', 'a')
    c = m.bone('core', 'root', (9, 12, 0))
    for k, x in enumerate((-3.5, 2.5, 8.5, 14.5)):
        for z, y in ((-11, 18 + k % 2), (-3, 21)): m.box(c, (x + .25, 4.5, z), (x + 5.75, y, z + 6), 'cells_hot', 'd', 'a')
    # vents in the sides, ribs at the back
    g = m.glow()
    for x, f in ((-16, 'w'), (31, 'e')):
        for z in (-6, 8, 22): m.box(b, (x, 4, z - 3), (x + 1, 32, z + 1), 'iron', 'ud')
        for z in (-4.5, 9.5): m.box(g, (x + .4, 12, z), (x + .6, 20, z + 10), {f: 'bars_hot'}, 'nsweud'.replace(f, ''), f)
    d = m.bone('rods', 'root', (8, 36, 8))
    for x in (-5, 15):
        for z in (-5, 15):
            m.box(m.up(), (x - 1, 36, z - 1), (x + 7, 38, z + 7), 'sheet', 'd'); m.box(d, (x + 1, 22, z + 1), (x + 5, 39, z + 5), 'plate', 'ud')
    for z in (-5, 15): m.box(d, (-7, 39, z + .5), (23, 42, z + 5.5), 'dark_iron')       # one frame lifts all four
    for x in (-5, 15): m.box(d, (x + 1, 39.25, .5), (x + 5, 41.75, 15.5), 'sheet', 'ns')
    still, up = [(0, 0, 0, 0), (4, 0, 0, 0)], [(0, 0, 10, 0), (1, 0, 9.5, 0), (2, 0, 10, 0), (3, 0, 9.5, 0), (4, 0, 10, 0)]
    m.anim('idle', 4.0, [(d, 'pos', still, 'linear')])
    m.anim('work', 4.0, [(d, 'pos', up, 'smooth'), (c, 'scale', [(0, .97, .96, .97), (2, 1, 1.04, 1), (4, .97, .96, .97)], 'smooth')])
    m.done(particle='deep_bricks')


@mat(0, sized=True)
def bars_hot(w, h, ox, oy, r):
    """A slit window on the fire, iron bars across."""
    c = Tones(w, h, 'ember', 3)
    for y in range(h):
        for x in range(w):
            if min(x, y, w - 1 - x, h - 1 - y) == 0 or y % 3 == 0: c.put(x, y, 2.4 if y % 3 == 0 else 1.6, 'deep')
            else: c.put(x, y, 3.2 + r.choice((0, 0, .8, -.6)))
    return c


def heat_exchanger():
    """A copper tank of water with a fat glowing coil wound through it, behind a window as wide as the tank; a valve on top."""
    m = Machine('heat_exchanger', 1, 2)
    b = m.b
    m.box(b, (-15, 0, -13), (31, 3, 29), 'deep')
    # tank: open at the front where the window is
    m.box(b, (-13, 3, 6), (29, 24, 27), {'all': 'copper', 'n': 'dark'}, 'd'); m.box(b, (-11, 24, 8), (27, 26, 25), 'copper', 'd')
    for x in (-13, 27): m.box(b, (x, 3, -11), (x + 2, 24, 6), 'copper', 'ds')
    m.box(b, (-11, 3, -11), (27, 5, 6), {'n': 'copper', 'u': 'dark'}, 'dwes'); m.box(b, (-11, 21, -11), (27, 24, 6), {'n': 'copper', 'u': 'copper', 'd': 'dark'}, 'wes')
    for x in (-14, 7, 28): m.box(b, (x, 3, -12.25), (x + 2, 25, -10), 'iron', 'd')
    m.box(b, (-12, 3, -12), (28, 5, -11), 'iron', 'd'); m.box(b, (-12, 21, -12), (28, 23, -11), 'iron')
    for x in (-14, 28): m.box(b, (x, 24, -10), (x + 2, 25, 27.5), 'iron', 'd'); m.box(b, (x, 3, 26), (x + 2, 24, 28), 'iron', 'ud')
    f = m.bone('fluid', 'root', (8, 5, 0)); m.box(f, (-11, 5, -5.5), (27, 20.5, 5.5), 'fluid', 'dwes')
    # the coil: three runs joined at the ends, in front of the water so that it always shows
    c = m.bone('coil', 'root', (8, 13, -7))
    for y in (6, 11, 16): m.box(c, (-9, y, -9), (25, y + 3, -6), 'coil_hot', '', 'a')
    m.box(c, (22, 9, -9), (25, 11, -6), 'coil_hot', 'ud', 'a'); m.box(c, (-9, 14, -9), (-6, 16, -6), 'coil_hot', 'ud', 'a')
    m.box(m.up(), (-12, 5, -10.5), (28, 21, -10.5), {'n': 'glass'}, 'sweud')
    # stubs for the hot pipes
    for x0, x1 in ((-16, -13), (29, 32)):
        m.box(b, (x0, 5, 5), (x1, 11, 11), 'dark_iron'); x = x0 + 1 if x0 < 0 else x0; m.box(b, (x, 4, 4), (x + 2, 12, 12), 'iron')
    for x, f in ((-14, 'w'), (29, 'e')): m.box(b, (x, 9, 13), (x + 1, 21, 25), {f: 'sign_exchange', 'all': 'iron'}, {'w': 'e', 'e': 'w'}[f])
    m.box(b, (2, 24, -9.75), (14, 24.25, 2.25), {'u': 'sign_exchange'}, 'nswed')
    m.round(b, (8, 27.5, 16), 'y', 4, 3, 'sheet', 1, skip='fb')
    v = m.bone('valve', 'root', (8, 30, 16)); m.round(v, (8, 30, 16), 'y', 6, 1.6, 'valve_red', 2, hole=4)
    m.box(v, (3, 29.5, 15), (13, 30.5, 17), 'valve_red', 'we'); m.box(v, (7, 29.45, 11), (9, 30.45, 21), 'valve_red', 'ns'); m.box(v, (6.5, 29, 14.5), (9.5, 31.5, 17.5), 'iron', 'd')
    m.anim('work', 2.0, [(v, 'rot', [(0, 0, 0, 0), (2, 0, 360, 0)], 'linear'), (c, 'scale', [(0, 1, 1, 1), (1, 1.01, 1.04, 1.04), (2, 1, 1, 1)], 'smooth')])
    m.done(particle='copper')


@mat(.9)
def valve_red(w, h, ox, oy, r):
    c, g = Tones(w, h, 'red', 2.6), clusters(r, w, h, .5, 3, .6)
    for y in range(h):
        for x in range(w): c.put(x, y, 2.7 + g[y][x])
    return c


def turbine():
    """A fan in an iron ring as high as the machine, a copper generator behind it, steam in from above."""
    m = Machine('turbine', 1, 2)
    b = m.b
    m.box(b, (-15, 0, -14), (31, 2, 31), 'deep')
    for x in (-12, 20): m.box(b, (x, 2, -11), (x + 8, 9, 3), 'stone_bricks', 'd')
    m.round(b, (8, 16, -4), 'z', 14, 16, 'iron', 2, hole=11)
    m.round(b, (8, 16, -12.5), 'z', 14, 1, 'sheet', 2, hole=12)
    m.round(b, (8, 16, 3.25), 'z', 11, 1, 'dark', 2, skip='b', grow=.3)
    m.round(b, (8, 16, 15), 'z', 10, 22, {'w': 'winding_x', 'e': 'winding_x', 'u': 'winding_y', 'd': 'winding_y'}, 2, cap='winding_y', skip='f')
    for z in (6, 24): m.round(b, (8, 16, z), 'z', 10, 2, 'iron', 2, grow=1)
    for z in (8, 20): m.box(b, (0, 2, z), (16, 7, z + 2), 'stone_bricks', 'd')
    m.box(b, (2, 10, 26), (14, 22, 28), {'s': 'sign_bolt', 'all': 'iron'}, 'n')
    for x, f in ((-8, 'w'), (22, 'e')): m.box(b, (x, 10, -10), (x + 2, 22, 2), {f: 'sign_turbine', 'all': 'iron'})
    # steam pipe, bending down into the machine
    m.round(b, (8, 28, 13), 'y', 4, 6, 'sheet', 1, skip='fb', grow=.2); m.round(b, (8, 31, 13), 'y', 4, 1.5, 'iron', 1, cap='dark', grow=.8)
    r = m.bone('rotor', 'root', (8, 16, 8))
    for k in range(8): m.box(r, (5.2, 18, -8.5), (10.8, 26.6, -7), 'plate', 'd', rot=[('y', 28), ('z', 45 * k)], org=(8, 16, -7.75))
    m.round(r, (8, 16, -7), 'z', 4, 7, 'sheet', 1, skip='b'); m.box(r, (6.5, 14.5, -11.5), (9.5, 17.5, -10.5), 'iron', 's'); m.box(r, (7, 15, -4), (9, 17, 4), 'iron', 'ns')
    m.anim('work', 2.0, [(r, 'rot', [(0, 0, 0, 0), (2, 0, 0, 360)], 'linear')])
    m.done(particle='iron')


# ----------------------------------------------------------------------------------------------------------------- blocks
def heat_pipes():
    """A square bar of dark iron with ribs; the bare stretches between the ribs show how hot it is."""
    def ribs(m, b, zs):
        for z in zs: m.box(b, (4, 4, z), (12, 12, z + 2), 'dark_iron')
    for g in (0, 1, 2):
        hot = f'hot_{g}'
        glow = 'nsweud' if g == 2 else ''
        m = Mk(f'heat_pipe_straight_{g}'); b = m.bone('root', baked=True); m.box(b, (5, 5, 0), (11, 11, 16), {'u': hot + '_v', 'd': hot + '_v', 'w': hot, 'e': hot, 'n': 'dark_iron', 's': 'dark_iron'}, '', glow.replace('n', '').replace('s', ''), edge='ud', flat='lr'); ribs(m, b, (1, 5, 9, 13)); m.save(particle='dark_iron', item=False)
        m = Mk(f'heat_pipe_core_{g}'); b = m.bone('root', baked=True); m.box(b, (4, 4, 4), (12, 12, 12), 'dark_iron'); k = m.bone('seam', baked=True)
        for f, a, c in (('n', (6, 6, 3.9), (10, 10, 3.9)), ('s', (6, 6, 12.1), (10, 10, 12.1)), ('w', (3.9, 6, 6), (3.9, 10, 10)), ('e', (12.1, 6, 6), (12.1, 10, 10)), ('u', (6, 12.1, 6), (10, 12.1, 10)), ('d', (6, 3.9, 6), (10, 3.9, 10))): m.box(k, a, c, {f: hot + '_dot'}, 'nsweud'.replace(f, ''), f if g == 2 else '')
        m.save(particle='dark_iron', item=False)
        m = Mk(f'heat_pipe_arm_north_{g}'); b = m.bone('root', baked=True); m.box(b, (5, 5, 0), (11, 11, 4), {'u': hot + '_v', 'd': hot + '_v', 'w': hot, 'e': hot, 'n': 'dark_iron'}, 's', glow.replace('n', '').replace('s', ''), edge='ud', flat='lr'); ribs(m, b, (1,)); m.save(particle='dark_iron', item=False)
    i = Mk('heat_pipe'); b = i.bone('root', baked=True); m = i
    m.box(b, (5, 5, 0), (11, 11, 16), {'u': 'hot_1_v', 'd': 'hot_1_v', 'w': 'hot_1', 'e': 'hot_1', 'n': 'dark_iron', 's': 'dark_iron'}, edge='ud', flat='lr'); ribs(m, b, (1, 5, 9, 13)); i.save_item(particle=tex('dark_iron'))
    sides, pairs = ('north', 'east', 'south', 'west', 'up', 'down'), (('north', 'south'), ('east', 'west'), ('up', 'down'))
    far = {p: q for a, c in pairs for p, q in ((a, c), (c, a))}
    parts = []
    for g in (0, 1, 2):
        at = {'glow': str(g)}
        for p, y, x in zip(pairs, (0, 90, 0), (0, 0, 90)): parts.append({'when': {**at, **{s: str(s in p).lower() for s in sides}}, 'apply': variant(f'heat_pipe_straight_{g}', y, x)})
        bent = [{s: 'false' for s in sides}] + [{d: 'true', far[d]: 'false'} for d in sides] + [{a: 'true', c: 'true'} for a, c in (('north', 'east'), ('north', 'up'), ('east', 'up'))]
        parts.append({'when': {'OR': [{**at, **w} for w in bent]}, 'apply': variant(f'heat_pipe_core_{g}')})
        for d, y, x in (('north', 0, 0), ('east', 90, 0), ('south', 180, 0), ('west', 270, 0), ('up', 0, 270), ('down', 0, 90)):
            parts.append({'when': {'OR': [{**at, d: 'true', far[d]: 'false'}] + [{**at, d: 'true', o: 'true'} for o in sides if o not in (d, far[d])]}, 'apply': variant(f'heat_pipe_arm_north_{g}', y, x)})
    write_json('blockstates/heat_pipe.json', {'multipart': parts})


def _turned(name):
    def paint(w, h, ox, oy, r):
        """The same seam, running down the picture."""
        c, d = MATS[name](h, w, 0, 0, r), Tones(w, h, 'deep')
        for y in range(h):
            for x in range(w): d.put(x, y, c.t[x][y], c.r[x][y])
        return d
    MATS[name + '_v'], SOFT[name + '_v'] = paint, .7
    SIZED.add(name + '_v')


def _dot(g):
    def paint(w, h, ox, oy, r):
        c = Tones(w, h, 'deep' if g == 0 else 'ember', (.4, 1.3, 3.1)[g])
        for x in (1, 2):
            for y in (1, 2): c.put(x, y, (0, 1.9, 4)[g])
        return c
    MATS[f'hot_{g}_dot'], SOFT[f'hot_{g}_dot'] = paint, 0
    SIZED.add(f'hot_{g}_dot')


for _h in (0, 1, 2): _turned(f'hot_{_h}'); _dot(_h)


@mat(0, sized=True)
def small_down(w, h, ox, oy, r): return sign_plate(w, h, r, 'down')


@mat(0)
def pit(w, h, ox, oy, r):
    """No bottom to be seen."""
    return Tones(w, h, 'pitch', 0)


def pipe_dive():
    """The pipe comes in at one side and turns straight down into a dark hole in a stone kerb. Arrows on the bend say so."""
    m = Mk('pipe_dive'); b = m.bone('root', baked=True)
    for a, c, k in (((0, 0, 0), (16, 3, 1), ''), ((0, 0, 14), (16, 3, 16), ''), ((0, 0, 1), (1.5, 3, 14), 'ns'), ((14.5, 0, 1), (16, 3, 14), 'ns')): m.box(b, a, c, {'all': 'stone_bricks', 'u': 'stone'}, k)
    m.box(b, (1.5, .1, 1), (14.5, .1, 14), {'u': 'pit'}, 'nswed')
    _tube(m, b, 0, 4, 's'); m.round(b, (8, 8, 1.5), 'z', 5, 1, 'iron', 1)
    m.box(b, (4, 4, 4), (12, 12, 11), 'sheet'); m.round(b, (8, 2, 7.5), 'y', 3, 4, 'sheet', 1, skip='fb')
    for a, c, f in (((3.5, 4, 3.5), (4, 12, 11.5), 'w'), ((12, 4, 3.5), (12.5, 12, 11.5), 'e'), ((4, 4, 11), (12, 12, 11.5), 's')): m.box(b, a, c, {f: 'small_down', 'all': 'iron'}, {'w': 'e', 'e': 'w', 's': 'n'}[f])
    m.save(particle='stone_bricks'); facing_state('pipe_dive')


CRACKS = {  # each look adds to the one before: lines of (x, y) corners, for the top and for the sides
    False: (((1, 12), (4, 9), (7, 10), (10, 6)), ((10, 6), (13, 3), (15, 4)), ((4, 9), (3, 5), (6, 1)), ((10, 6), (11, 11), (9, 15), ), ((11, 11), (15, 13)), ((3, 5), (0, 3))),
    True: (((2, 15), (3, 10), (7, 7), (8, 3)), ((7, 7), (12, 9), (13, 14)), ((8, 3), (12, 0)), ((3, 10), (0, 7)), ((12, 9), (15, 6)), ((8, 3), (4, 1)))}


def lode_face(look, side):
    """Near black basalt in splintered slabs, split by veins of ember. Richer: more veins, wider, hotter."""
    r = rng(f'lode ember {side}')
    c, g = Tones(16, 16, 'basalt', 2), clusters(r, 16, 16, .9, 5, .9)
    for y in range(16):
        for x in range(16): c.put(x, y, 2.1 + g[y][x] + (.8 if (x * 2 + y) % 11 == 0 else -.8 if (x * 2 + y) % 11 == 1 else 0))
    hot = set()
    for line in CRACKS[side][:(1, 2, 4, 6)[look]]:
        for (x0, y0), (x1, y1) in zip(line, line[1:]):
            n = max(abs(x1 - x0), abs(y1 - y0))
            for k in range(n + 1): hot.add((round(x0 + (x1 - x0) * k / n), round(y0 + (y1 - y0) * k / n)))
    for x, y in hot:                                              # a glow below it on the lower lip, then the vein itself
        for dx, dy in ((0, 1), (1, 1)):
            q = ((x + dx) % 16, (y + dy) % 16)
            if q not in hot and c.r[q[1]][q[0]] == 'basalt': c.put(*q, 1 if dx == 0 else .2, 'ember')
    for x, y in hot: c.put(x % 16, y % 16, (2.6, 3, 3.4, 3.7)[look] + (1 if (x * 5 + y * 3) % 4 == 0 else 0), 'ember')
    for line in CRACKS[side][:(0, 2, 3, 5)[look]]:                # knots where the ember lies thick
        x, y = line[0]
        for dx, dy, t in ((0, 0, 5), (1, 0, 4), (0, 1, 4), (1, 1, 3), (-1, 0, 3), (0, -1, 3), (2, 0, 3), (0, 2, 2), (1, -1, 3), (-1, 1, 2), (2, 1, 2), (1, 2, 1)): c.put((x + dx) % 16, (y + dy) % 16, t, 'ember')
    return c.px()


def lode_ember():
    bed = Tones(16, 16, 'basalt', 2); g = clusters(rng('ember bed'), 16, 16, .9, 5, .9)
    for y in range(16):
        for x in range(16): bed.put(x, y, 2 + g[y][x])
    save_tex('lode_ember_bed', bed.px().image())
    for k in range(4):
        id = f'lode_ember_{k}'
        save_tex(id + '_top', lode_face(k, False).image()); save_tex(id + '_side', lode_face(k, True).image())
        m = Mk(id); b = m.bone('root', baked=True)
        m.box(b, (0, 0, 0), (16, 16, 16), {'side': f'@{id}_side', 'u': f'@{id}_top', 'd': '@lode_ember_bed'}); m.save(block_model=False, item=False)
        write_json(f'models/block/{id}.json', {'parent': 'block/cube_bottom_top', 'textures': {'top': f'clamorworks:block/{id}_top', 'side': f'clamorworks:block/{id}_side', 'bottom': 'clamorworks:block/lode_ember_bed'}})
    write_json('blockstates/lode_ember.json', {'variants': {f'richness={n}': [variant(f'lode_ember_{n // 2}', y) for y in TURN.values()] for n in range(8)}})
    write_json('models/item/lode_ember.json', {'parent': 'clamorworks:block/lode_ember_3'})


# ------------------------------------------------------------------------------------------------------------------ icons
MARKS = {  # 10 x 8 marks that fill the middle of a plate
    'swift': (('.aa..aa...', '.aaa.aaa..', '..aaa.aaa.', '...aaa.aaa', '...bbb.bbb', '..bbb.bbb.', '.bbb.bbb..', '.bb..bb...'), {'a': ('spark', 3.4), 'b': ('spark', 2)}),
    'thrifty': (('...kkkk...', '..kkkkkk..', '..k....k..', '..k....k..', '..kaaaak..', '..kabbbk..', '..kabbbk..', '..kkkkkk..'), {'k': ('leaf', .6), 'a': ('go', 4), 'b': ('go', 3)}),
    'plenty': (('....aab...', '....aab...', '....aab...', '.aaaaaaab.', '.abbbbbbb.', '....abb...', '....abb...', '....bbb...'), {'a': ('yellow', 4), 'b': ('yellow', 2)}),
    'quiet': (('q...aa...q', '.q.aaab.q.', '..qaabbq..', '..aqabqb..', '..aabqbb..', '..abqbqb..', '.aaqbbbqb.', '.q..kk..q.'), {'a': ('wool', 5), 'b': ('wool', 3), 'k': ('wool', 2), 'q': ('spark', 2.4)}),
}


def _plate(tier, kind):
    def paint(i):
        ramp, t, rim = {'stone': ('stone', 3.2, None), 'iron': ('metal', 3.6, None), 'diamond': ('deep', 2, 'diamond')}[tier]
        face = {'stone': ('deep', 1.2), 'iron': ('deep', .8), 'diamond': ('deep', .2)}[tier]
        r = rng(f'plate {tier}')
        for y in range(16):
            for x in range(16):
                d = min(x, y, 15 - x, 15 - y)
                if d == 0 and x in (0, 15) and y in (0, 15): continue
                lit = (x < 15 - y)
                k, v = (rim or ramp), (3.4 if rim else t) + (.9 if lit else -1.2) + r.choice((0, 0, -.5, .4))
                if d == 0: i.set(x, y, tone(k, v if rim else v - .4))
                elif d <= 2: i.set(x, y, tone(ramp, t + (.3 if lit else -.5) + (r.choice((-1.4, 0, .5)) if tier == 'stone' else r.choice((0, 0, .4)))) if not (rim and d == 1) else tone(rim, 2 + (.6 if lit else -.6)))
                else: i.set(x, y, tone(face[0], face[1] + (-.6 if x == 3 or y == 3 else 0)))
        for x in (1, 14):
            for y in (1, 14): i.set(x, y, tone('deep', 0))
        rows, key = MARKS[kind]
        i.rows(3, 4, rows, key)
    return paint


FLUIDS = {'water': '4c86b8', 'crude': '33261f', 'heavy': '6b3f22', 'light': 'e0912f', 'vapor': 'c9a6ff', 'acid': 'a9c23f', 'grease': 'd8c98f', 'lava': 'e2501a'}


def _mix(h, k):
    """A colour made lighter (k > 0) or darker."""
    c = [int(h[i:i + 2], 16) for i in (0, 2, 4)]
    return tuple(round(v + (255 - v) * k if k > 0 else v * (1 + k)) for v in c) + (255,)


def _drum(fluid):
    def paint(i):
        body = rect(3, 1, 13, 16) | rect(2, 3, 14, 14)
        i.part(body, 'planks', 3.4)
        for x in (5, 8, 11):
            for y in range(3, 14): i.set(x, y, tone('planks', 1.4))
        for y in (3, 13) if fluid else (5, 13):
            for x in range(2, 14): i.set(x, y, tone('metal', 1 if x in (2, 13) else 5 if x == 4 else 3.4 - .12 * x)); i.set(x, y + 1, tone('metal', .2 if x in (2, 13) else 1))
        if fluid:
            for y in range(6, 12):
                for x in range(1, 15): i.set(x, y, _mix(FLUIDS[fluid], -.55 if x in (1, 14) or y in (6, 11) and x not in range(2, 14) else .4 if y == 6 else -.35 if y == 11 else .3 if x == 4 else -.18 if x > 10 else 0))
            for x in range(4, 12): i.set(x, 1, tone('planks', 5))
        else:
            for y, (a, b) in enumerate(((3, 13), (2, 14), (2, 14), (3, 13))):
                for x in range(a, b): i.set(x, y + 1, tone('planks', 4.6 if y == 0 or x < 4 or x == b - 1 else 2.6) if x in (a, b - 1) or y in (0, 3) else tone('planks', 0))
    return paint


def _rock(i, ramp, t): i.part(poly((1, 10), (3, 4), (8, 1.4), (13, 3.5), (15, 9), (12.4, 14.4), (5, 15)), ramp, t, grain=.6)


def icon_raw(i):
    _rock(i, 'basalt', 3.2)
    for x, y, t in ((9, 2, 2), (9, 3, 3), (8, 4, 4), (8, 5, 4), (7, 6, 5), (7, 7, 5), (8, 7, 4), (9, 8, 5), (10, 8, 4), (10, 9, 4), (11, 10, 4), (11, 11, 3), (12, 12, 2), (6, 8, 4), (5, 9, 4), (4, 10, 3), (4, 11, 2)): i.set(x, y, tone('ember', t)); i.set(x, y + 1, tone('ember', max(1, t - 2))) if i.get(x, y + 1)[0] < 120 else None
    i.dots([(8, 8), (6, 7), (9, 9)], 'ember', 3)


def _heap(i, ramps, spots):
    r = i.r
    i.part(poly((.6, 14), (4, 9), (7.6, 4.6), (11, 8), (15.4, 14), (13, 15.6), (3, 15.6)), *ramps[0], grain=.9)
    for _ in range(spots):
        x, y = r.randrange(3, 13), r.randrange(7, 15)
        if i.get(x, y)[3] and i.get(x - 1, y)[3] and i.get(x + 1, y)[3]:
            k, t = r.choice(ramps); i.set(x, y, tone(k, t + 1)); i.set(x + 1, y, tone(k, t - .6))


def icon_grain(i):
    _heap(i, [('ember', 2.9), ('ember', 4), ('ember', 1.4)], 22); i.part(rect(1, 10, 4, 13), 'ember', 3.4); i.part(rect(11, 5, 14, 8), 'ember', 3.6)


def icon_bright(i):
    for x, y in ((8, 0), (15, 8), (0, 8), (8, 15), (2, 2), (13, 2), (2, 13), (13, 13)): i.dots([(x, y)], 'ember', 4)
    i.part(disc(8, 8, 5.4), 'ember', 4.4, grain=.2)
    for y in range(16):
        for x in range(16):
            d = math.hypot(x - 6.6, y - 6.6)
            if d < 2.6: i.set(x, y, (255, 255, 246, 255))
            elif d < 3.6 and i.get(x, y)[3]: i.set(x, y, tone('ember', 5))


def _cell(core, glints):
    def paint(i):
        i.part(rect(4, 2, 12, 14), 'glass', 1.4, grain=.1)
        for y in range(4, 12):
            for x in range(6, 10): k, t = core[(x * 3 + y * 5) % len(core)]; i.set(x, y, tone(k, t + (.8 if x == 6 else -.7 if x == 9 else 0)))
        for x, y in glints: i.set(x, y, tone('ember', 5))
        for y in range(4, 9): i.set(5, y, tone('glass', 5))
        for y in (0, 12): i.part(rect(3, y, 13, y + 4), 'deep', 3.6); i.dots([(x, y + 1) for x in range(4, 11)], 'metal', 3.2); i.dots([(5, y + 1)], 'metal', 5)
    return paint


ASH = [('stone', 1.4), ('stone', 2.2), ('stone', .8)]


def icon_fuel(i):
    i.part(rect(0, 5, 16, 15), 'bitumen', 1.9); i.part(rect(1, 2, 15, 7), 'bitumen', 3.4); i.part(rect(0, 5, 16, 15), 'bitumen', 1.9)
    i.rows(5, 5, ['...o..', '..oo..', '.orro.', 'oryro.', 'oryyro', 'oryyro', '.orro.', '..oo..'], {'o': ('ember', 1.4), 'r': ('ember', 3), 'y': ('ember', 4.4)})


ICONS = {**{f'{t}_{k}_plate': _plate(t, k) for t in ('stone', 'iron', 'diamond') for k in MARKS}, 'drum': _drum(None), **{f'drum_{f}': _drum(f) for f in FLUIDS},
         'raw_ember': icon_raw, 'ember_grain': icon_grain, 'bright_ember': icon_bright, 'ember_cell': _cell([('ember', 3), ('ember', 3.4), ('ember', 2.4)], ((7, 6), (8, 9))),
         'bright_cell': _cell([('ember', 5), ('ember', 5), ('ember', 4)], ()), 'spent_cell': _cell(ASH, ()), 'glowing_cell': _cell(ASH, ((7, 5), (8, 7), (6, 9), (8, 10), (7, 8))), 'fuel_brick': icon_fuel}


def build():
    tuning_mast(); pump(); ember_reactor(); heat_exchanger(); turbine()
    heat_pipes(); pipe_dive(); lode_ember()
    save_icons(ICONS)
