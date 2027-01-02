"""Logic and numbers: a clerk's tools. Everything is baked; an `_on` or `_off` twin shows the other state."""
import math
from artkit import *
from art_rail import save_icons
from cwlib import write_json
from items import capsule, rect


# ------------------------------------------------------------------------------------------------------------------ paint
def _plain(name, ramp, t, soft=1.2, amp=.3):
    def paint(w, h, ox, oy, r):
        c, g = Tones(w, h, ramp, t), clusters(r, w, h, amp, 2, .4)
        for y in range(h):
            for x in range(w): c.put(x, y, t + g[y][x])
        return c
    MATS[name], SOFT[name] = paint, soft
    GRAIN.add(name)


for _n, _a in {'bead_blue': ('blue', 3), 'bead_yellow': ('yellow', 2.6), 'bead_red': ('spark', 2.2), 'gold': ('yellow', 2.4), 'chalk': ('paper', 4), 'glass_eye': ('paper', 3.8), 'iris': ('blue', 2.4), 'pupil': ('pitch', .6)}.items(): _plain(_n, *_a)


@mat(0, sized=True)
def base_arrow(w, h, ox, oy, r):
    """Top of a base: dark slab stone with one bold pale arrow from the back to the front."""
    c = MATS['deep'](w, h, 0, 0, r)
    for y in range(1, 15):
        k = y if y < 6 else 2
        for x in range(8 - k, 8 + k): c.put(x, y, 4.2 if x < 8 else 3.4, 'paper')
    return c


DIGITS = {'1': ('.x.', 'xx.', '.x.', '.x.', 'xxx'), '2': ('xx.', '..x', '.x.', 'x..', 'xxx'), '3': ('xx.', '..x', '.x.', '..x', 'xx.')}


def _slate(w, h, r, written):
    c, g = Tones(w, h, 'basalt', 2), clusters(r, w, h, .6, 5, .5)
    for y in range(h):
        for x in range(w):
            d = min(x, y, w - 1 - x, h - 1 - y)
            if d == 0: c.put(x, y, 4 if y == 0 or x == 0 else 2.2, 'planks')
            else: c.put(x, y, 1.9 + g[y][x] + (.8 if not written and 3 < y < 9 and (x * 3 + y * 5) % 11 < 4 else 0))
    if written:
        for k, n in enumerate('123'):
            for y, row in enumerate(DIGITS[n]):
                for x, ch in enumerate(row):
                    if ch == 'x': c.put(2 + 4 * k + (k > 0) + x, 2 + y, 4.4, 'paper')
        for x in (2, 4, 6, 9, 11, 13): c.put(x, 8, 3, 'paper'); c.put(x, 9, 2, 'paper')
    else:
        for x0, y0, n in ((3, 4, 4), (8, 3, 5), (5, 8, 6)):
            for x in range(n): c.put(x0 + x, y0, 1.4, 'paper')
    return c


@mat(0, sized=True)
def slate_on(w, h, ox, oy, r): return _slate(w, h, r, True)


@mat(0, sized=True)
def slate_off(w, h, ox, oy, r): return _slate(w, h, r, False)


@mat(0, sized=True)
def graph_page(w, h, ox, oy, r):
    """A page with a stepped bar graph in copper and blue."""
    c = Tones(w, h, 'paper', 3.6)
    for y in range(1, h - 1): c.put(0, y, 1, 'planks')
    for x in range(w): c.put(x, h - 2, 1, 'planks')
    for k, n in enumerate((2, 4, 3, 6, 7, 8)):
        for y in range(h - 2 - min(n, h - 3), h - 2): c.put(1 + k, y, 3.4 if k % 2 == 0 else 3, 'copper' if k % 2 == 0 else 'blue')
    return c


@mat(0, sized=True)
def lines_page(w, h, ox, oy, r):
    """A page of writing: full lines, the last one short."""
    c = Tones(w, h, 'paper', 3.6)
    for k, y in enumerate(range(1, h - 1, 2)):
        for x in range(1, w - 1 if k < 3 else w - 3): c.put(x, y, 1.6 if (x + k) % 4 else 2.4, 'planks')
    return c


@mat(.6, sized=True)
def eye_side(w, h, ox, oy, r):
    """Iron with a painted eye, for the flanks of the box."""
    c = MATS['iron'](w, h, 0, 0, r)
    rows = ('.kkkk.', 'kwbbwk', 'kwpbwk', '.kkkk.')
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch != '.': c.put((w - 6) // 2 + x, (h - 4) // 2 + y, *{'k': (.5, 'deep'), 'w': (4.6, 'paper'), 'b': (3, 'blue'), 'p': (0, 'deep')}[ch])
    return c


@mat(0, sized=True)
def red_lamp(w, h, ox, oy, r):
    c = Tones(w, h, 'planks', 1)
    for y in range(h):
        for x in range(w): c.put(x, y, 2.4 if (x + y) % 2 else 1.2)
    return c


# ------------------------------------------------------------------------------------------------------------------ blocks
def stud(m, b, x, y, z, colour, foot):
    """Where a cable ends: y is the middle of the cap."""
    m.box(b, (x - 1, foot, z - 1), (x + 1, y - 1, z + 1), 'iron', 'ud'); m.box(b, (x - 1.5, y - 1, z - 1.5), (x + 1.5, y + 1, z + 1.5), 'bead_' + colour)


SIX = {'north': (0, 0), 'east': (90, 0), 'south': (180, 0), 'west': (270, 0), 'up': (0, 270), 'down': (0, 90)}


def sensor():
    """An eye in an iron box that leans against the block it watches; it looks back at you, and glows when it says yes."""
    for on in (0, 1):
        m = Mk('sensor_on' if on else 'sensor'); b = m.bone('root', baked=True)
        m.box(b, (2, 2, 0), (14, 12, 7), {'w': 'eye_side', 'e': 'eye_side', 'all': 'iron'}, 'n'); m.box(b, (1.5, 1.5, 0), (14.5, 12.5, 1.5), 'sheet')
        m.round(b, (8, 7, 7.75), 'z', 5, 1.5, 'glass_eye', 1, skip='f')
        if on: m.box(b, (5, 4, 8.5), (11, 10, 9.3), 'lamp', 'n', 'sweud')
        else: m.round(b, (8, 7, 8.9), 'z', 3, .8, 'iris', 1, skip='f')
        m.box(b, (7, 6, 9.3), (9, 8, 10), 'pupil', 'n')
        m.box(b, (3, 10, 7), (13, 12.2, 9.5), 'iron', 'n'); m.box(b, (4, 1.8, 7), (12, 3, 9), 'iron', 'n')
        for x, k in ((4, 'blue'), (12, 'yellow')): m.box(b, (x - 1.5, 12, 7.5), (x + 1.5, 14, 10), 'bead_' + k)
        m.save(particle='iron', item=False)
        if not on: b.baked, b.pivot, b.rot = False, (8, 0, 8), (0, 180, 0); m.save_item(particle=tex('iron'))     # the eye to the front
    write_json('blockstates/sensor.json', {'variants': {f'facing={f},on={str(bool(o)).lower()}': variant('sensor_on' if o else 'sensor', y, x) for f, (y, x) in SIX.items() for o in (0, 1)}})


def base(m, outs=True):
    b = m.bone('root', baked=True)
    m.box(b, (0, 0, 0), (16, 4, 16), {'side': 'deep', 'u': 'base_arrow', 'd': 'deep'})
    for z in (14, 2):
        for x, k in ((3, 'blue'), (13, 'yellow')): stud(m, b, x, 6, z, k, 4)
    return b


def calculator():
    """An abacus across the block."""
    m = Mk('calculator'); b = base(m)
    for x in (0, 14): m.box(b, (x, 4, 6), (x + 2, 14, 10), 'beam', 'd')
    m.box(b, (2, 12, 6), (14, 14, 10), 'beam', 'we')
    for y, k, left, right in ((4.25, 'red', 1, 3), (7, 'yellow', 3, 1), (9.75, 'blue', 2, 2)):
        m.box(b, (2, y + .75, 7.5), (14, y + 1.5, 8.5), 'iron', 'we')
        for x in [2 + 2 * i for i in range(left)] + [12 - 2 * i for i in range(right)]: m.box(b, (x + .1, y, 6.75), (x + 1.9, y + 2.25, 9.25), 'bead_' + k)
    m.save(particle='deep'); facing_state('calculator')


def comparer():
    """A pair of scales. Right pan down and the lamp lit: yes."""
    for on in (0, 1):
        m = Mk('comparer_on' if on else 'comparer'); b = base(m)
        m.box(b, (6, 4, 6), (10, 5, 10), 'sheet', 'd'); m.box(b, (7, 5, 7), (9, 15, 9), 'sheet', 'd')
        low = 1 if on else -1                                      # which side is up: +x is the left hand of someone at the front
        for s in (-1, 1):
            down = s != low
            x, y, top = 8 + 4.75 * s, 6 if down else 9, 11.5 if down else 13.5
            m.box(b, (8 + s, 12.25, 7.25), (8 + 3 * s, 14.25, 8.75), 'sheet', 'we'); m.box(b, (8 + 3 * s, top, 7.25), (8 + 8 * s, top + 1.5, 8.75), 'sheet')
            m.box(b, (x - 3, y, 5), (x + 3, y + 1, 11), 'iron')
            for a in (-2.5, 1.5): m.box(b, (x + a, y + 1, 7.5), (x + a + 1, top, 8.5), 'deep', 'ud')
            m.box(b, (x - 1.25, y + 1, 6.25), (x + 1.25, y + (3.5 if s > 0 else 2.5), 9.75), 'deep' if s > 0 else 'gold', 'd')
        m.box(b, (6, 4, 0), (10, 7, 3), {'all': 'lamp' if on else 'red_lamp'}, 'd', 'nsweu' if on else '')
        m.save(particle='deep', item=not on)
    write_json('blockstates/comparer.json', {'variants': {f'facing={f},on={str(bool(o)).lower()}': variant('comparer_on' if o else 'comparer', y) for f, y in TURN.items() for o in (0, 1)}})


def constant_board():
    """A school slate with numbers in chalk; wiped clean when it is off."""
    for on in (1, 0):
        m = Mk('constant_board' if on else 'constant_board_off'); b = m.bone('root', baked=True)
        m.box(b, (0, 0, 0), (16, 4, 8), 'deep'); m.box(b, (0, 0, 8), (16, 15, 11), {'n': 'beam', 'all': 'beam'})
        m.box(b, (0, 4, 7.5), (16, 15, 8), {'n': 'slate_on' if on else 'slate_off', 'all': 'beam'}, 's')
        for x, k in ((3, 'blue'), (13, 'yellow')): stud(m, b, x, 6, 2, k, 4)
        m.box(b, (6.5, 4, 5), (10, 5, 6), 'chalk', 'd')
        m.save(particle='deep', item=bool(on))
    write_json('blockstates/constant_board.json', {'variants': {f'facing={f},on={str(bool(o)).lower()}': variant('constant_board' if o else 'constant_board_off', y) for f, y in TURN.items() for o in (0, 1)}})


def ledger_board():
    """A big open account book on a wall board: bars on one page, lines on the other, a ribbon and a quill."""
    m = Mk('ledger_board'); b = m.bone('root', baked=True)
    m.box(b, (0, 0, 14), (16, 16, 16), {'n': 'planks', 's': 'planks', 'all': 'beam'})
    m.box(b, (0, 2, 13), (16, 14, 14), 'leather', 's')
    for x0, k in ((8.25, 'graph_page'), (.75, 'lines_page')): m.box(b, (x0, 3, 11.5), (x0 + 7, 13, 13), {'n': k, 'all': 'chalk'}, 's')
    m.box(b, (7.5, 1, 11.75), (8.5, 13.5, 13), 'bead_red', 's'); m.box(b, (0, 0, 11), (16, 2, 14), 'beam', 's')
    m.box(b, (2, 2, 10.5), (3, 3, 11.25), 'pupil', 'd'); m.box(b, (2, 3, 10.5), (3, 7, 11.25), 'bead_yellow', 'd'); m.box(b, (1, 7, 10.5), (3, 11, 11.25), 'iris'); m.box(b, (.5, 9, 10.5), (1, 13, 11.25), 'iris', 'e'); m.box(b, (1, 11, 10.5), (2, 14, 11.25), 'iris', 'd')
    m.save(particle='planks'); facing_state('ledger_board')


def _spool(ramp):
    def paint(i):
        i.part(rect(3, 2, 12, 14), ramp, 2.8)
        for y in range(4, 12):
            for x in range(4, 11): i.set(x, y, tone(ramp, (4, 2.6, 1.2)[(y + x // 4) % 3]))
        i.part(rect(1, 0, 14, 4), 'planks', 3.4); i.part(rect(1, 12, 14, 16), 'planks', 3.4)
        i.part(capsule(11.5, 9.5, 14.6, 12.6, 1.05), ramp, 3); i.dots([(15, 13)], 'copper', 4)
    return paint


def build():
    sensor(); calculator(); comparer(); constant_board(); ledger_board()
    save_icons({'blue_cable': _spool('blue'), 'yellow_cable': _spool('yellow')})
