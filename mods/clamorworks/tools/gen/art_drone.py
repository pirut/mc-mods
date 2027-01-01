"""Drones and plans: the tower, two drones, the tags that stick on chests, and the icons."""
import math
from artkit import *
from art_rail import save_icons
from items import capsule, disc, poly, rect
from machines import Machine


def drone_tower():
    """A bird house for machines: stone foot with a doorway for crates, a fat trunk in copper bands, a deck with four pads."""
    m = Machine('drone_tower', 1, 4)
    b, u = m.b, m.up()
    # foot
    for a, c in (((-16, 0, -14), (0, 14, 30)), ((16, 0, -14), (32, 14, 30))): m.box(b, a, c, 'stone_bricks', 'u' + ('e' if a[0] < 0 else 'w'))
    m.box(b, (0, 0, 6), (16, 14, 30), {'s': 'stone_bricks', 'n': 'dark'}, 'uwed', edge=''); m.box(b, (0, 12, -14), (16, 14, 6), {'n': 'stone', 'd': 'dark'}, 'uswe')
    m.box(b, (0, 0, -14), (.25, 12, 6), {'e': 'dark'}, 'nsuwd'); m.box(b, (15.75, 0, -14), (16, 12, 6), {'w': 'dark'}, 'nsued'); m.box(b, (0, 0, -14), (16, .25, 6), {'u': 'dark'}, 'nsewd')
    m.box(b, (-16, 14, -16), (32, 16, 32), 'stone')
    for x in (-2, 16): m.box(b, (x, 0, -16), (x + 2, 14, -14), 'beam', 's')
    m.box(b, (0, 12, -16), (16, 14, -14), 'beam', 'we')
    for x in (-10, 22): m.lamp(x, 5, -14)
    # trunk, and brackets that carry the deck
    m.round(b, (8, 24, 8), 'y', 7, 16, {'all': 'beam'}, 2, skip='fb'); m.round(u, (8, 38, 8), 'y', 7, 12, {'all': 'beam'}, 2, skip='fb')
    for bone, y in ((b, 18), (b, 29)): m.round(bone, (8, y + 1, 8), 'y', 7, 2, 'sheet', 2, grow=1)
    for k, (w, y) in enumerate(((11, 36), (15, 40))): m.box(u, (8 - w, y, 5), (8 + w, y + 4, 11), 'beam'); m.box(u, (5.1, y - .1, 8 - w), (10.9, y + 3.9, 8 + w), 'beam')
    m.box(b, (1, 17, -2), (15, 30, 0), {'n': 'sign_parcel', 'all': 'iron'})
    # deck
    m.box(u, (-16, 44, -16), (32, 48, 32), {'side': 'beam', 'u': 'planks', 'd': 'planks'})
    for i, (x, z) in enumerate(((-6, -6), (22, -6), (22, 22), (-6, 22))):
        m.box(u, (x - 7, 48, z - 7), (x + 7, 49, z + 7), {'u': 'pad', 'side': 'sheet'}, 'd'); m.bone(f'pad_{i}', 'root', (x, 49, z))
        ox, oz = (-15 if x < 8 else 29), (-15 if z < 8 else 29)
        m.box(u, (ox, 48, oz), (ox + 2, 50, oz + 2), 'iron', 'd'); l = m.bone(f'lamp_{i}', 'root', (ox + 1, 50, oz + 1)); m.box(l, (ox, 50, oz), (ox + 2, 52, oz + 2), 'lamp', 'd', 'a')
    # the vane: a little wooden drone that points the way
    v = m.bone('mast', 'root', (8, 48, 8))
    m.box(v, (7, 48, 7), (9, 58, 9), 'iron', 'd'); m.box(v, (5, 48, 5), (11, 50, 11), 'sheet', 'd')
    m.box(v, (7, 58, -3), (9, 60, 16), 'sheet', 's'); m.box(v, (5, 58, -5), (11, 60, -3), 'sheet'); m.box(v, (7, 58, -7), (9, 60, -5), 'sheet', 's'); m.box(v, (7, 56, 16), (9, 62, 20), 'sheet')
    m.box(v, (4, 57, 4), (12, 61, 12), 'chest_wood'); m.box(v, (3, 62, 7), (13, 63, 9), 'planks'); m.box(v, (7.5, 61, 7.5), (8.5, 64, 8.5), 'iron', 'd')
    h = m.bone('hatch', 'root', (8, 12, -13)); m.box(h, (.5, 1, -14), (15.5, 12, -12.5), 'chest_wood'); m.box(h, (6, 3, -15), (10, 4, -14), 'iron', 's')
    m.anim('work', 4.0, [(v, 'rot', [(0, 0, 0, 0), (4, 0, 360, 0)], 'linear'), (h, 'rot', [(0, 0, 0, 0), (1, 0, 0, 0), (1.5, 50, 0, 0), (2.4, 50, 0, 0), (2.9, 0, 0, 0), (4, 0, 0, 0)], 'smooth')])
    m.done(particle='stone_bricks')


def drone(id, build):
    """A wooden crate under four wooden blades. The builder has a green cap, a yellow belt and a hammer; the carrier two claws."""
    m = Mk(id); b = m.bone('body')
    m.box(b, (4, 3, 4), (12, 6, 12), 'chest_wood'); m.box(b, (4, 6, 4), (12, 7, 12), 'green_cap' if build else 'sheet', 'd'); m.box(b, (6, 7, 6), (10, 9, 10), 'green_cap' if build else 'sheet', 'd')
    if build: m.box(b, (3.75, 3.75, 3.75), (12.25, 5, 12.25), 'belt_yellow', 'ud')
    for z in (2, 12): m.box(b, (2, 5, z), (14, 6, z + 2), 'beam')
    for x in (5, 9): m.box(b, (x, 3, 3), (x + 2, 5, 4), {'n': 'lamp', 'all': 'deep'}, 's', 'n')
    rot, still = [], []
    for i, (x, z) in enumerate(((3, 3), (13, 3), (13, 13), (3, 13))):
        m.box(b, (x - .5, 6, z - .5), (x + .5, 7.25, z + .5), 'iron', 'd')
        r = m.bone(f'rotor_{i}', 'body', (x, 7.5, z)); m.box(r, (x - 3, 7, z - 1), (x + 3, 8, z + 1), 'chest_wood'); m.box(r, (x - 1, 8, z - .9), (x + 1, 8.6, z + .9), 'iron', 'd')
        rot.append((r, 'rot', [(0, 0, 0, 0), (.25, 0, 360 if i % 2 else -360, 0)], 'linear'))
    m.bone('item', 'body', (8, 0, 8))
    bob = (b, 'pos', [(0, 0, 0, 0), (1, 0, .3, 0), (2, 0, 0, 0)], 'smooth')
    if build:
        a = m.bone('arm', 'body', (8, 2, 4))
        m.box(a, (7.25, 1.25, -2), (8.75, 2.75, 5), 'beam', 'n'); m.box(a, (6, .25, -4), (10, 3.75, -2), 'iron')
        m.anim('build', .5, [(a, 'rot', [(0, 50, 0, 0), (.1, -18, 0, 0), (.25, 50, 0, 0), (.35, -18, 0, 0), (.5, 50, 0, 0)], 'smooth')] + [(c[0], c[1], [(0, 0, 0, 0), (.5, 0, 2 * c[2][1][2], 0)], 'linear') for c in rot])
    else:
        grab = []
        for n, x, s in (('claw_l', 5, 1), ('claw_r', 11, -1)):
            c = m.bone(n, 'body', (x, 3, 8)); m.box(c, (x - 1, 0, 6), (x + 1, 3, 10), 'iron', 'u'); m.box(c, (x + 1 if s > 0 else x - 2.5, 0, 6.5), (x + 2.5 if s > 0 else x - 1, 1, 9.5), 'iron', 'w' if s > 0 else 'e')
            grab.append((c, 'rot', [(0, 0, 0, 0), (.2, 0, 0, -35 * s), (.3, 0, 0, -35 * s), (.5, 0, 0, 0)], 'smooth'))
        m.anim('grab', .5, grab, loop=False)
    m.anim('fly', .25, rot); m.anim('idle', 2.0, [bob])
    m.save(block_model=False, item=False)


@mat(.9)
def green_cap(w, h, ox, oy, r):
    """Copper long gone green."""
    c, g = Tones(w, h, 'green', 2), clusters(r, w, h, .7, 4, .7)
    for y in range(h):
        for x in range(w): c.put(x, y, 2 + g[y][x])
    return c


@mat(0)
def belt_yellow(w, h, ox, oy, r):
    """A yellow strap with dark stitches."""
    c = Tones(w, h, 'yellow', 2)
    for y in range(h):
        for x in range(w): c.put(x, y, 0 if (x + y) % 4 == 3 else 2.6 + r.choice((0, 0, .7)))
    return c


def tags():
    for t in TAGS:
        m = Mk(f'tag_{t}'); p = m.bone('plate', None, (8, 8, -.5))
        m.box(p, (4, 4, -1.5), (12, 12, 0), {'n': f'tag_{t}', 'all': 'iron'}, 's')        # thicker than a chest's latch sticks out
        m.save(block_model=False, item=False)


# ------------------------------------------------------------------------------------------------------------------ icons
def icon_rotor(i):
    i.part(capsule(2.6, 13.4, 13.4, 2.6, 1.9), 'planks', 3.6); i.part(capsule(2.6, 2.6, 13.4, 13.4, 1.9), 'planks', 4); i.part(disc(8, 8, 2.9), 'copper', 3); i.dots([(7, 7)], 'copper', 5)


def _icon_drone(cap, band, tool):
    def paint(i):
        for x in (0, 10): i.part(rect(x, 3, x + 6, 5) , 'planks', 4.4, outline=False); i.part(rect(x, 5, x + 6, 6), 'planks', .6, outline=False); i.part(rect(x + 2, 4, x + 4, 7), 'metal', 2.6, outline=False)
        i.part(rect(2, 6, 14, 14), 'planks', 3.8); i.part(rect(2, 5, 14, 9), cap, 2.2 if cap == 'green' else 3); i.part(rect(6, 3, 10, 6), cap, 2.2 if cap == 'green' else 3)
        if band:
            for x in range(2, 14): i.set(x, 12, tone('yellow', .4 if x % 4 == 1 else 3)); i.set(x, 11, tone('yellow', .4 if x % 4 == 2 else 2.6))
        for x in (4, 10): i.rows(x, 9, ['ab', 'bc'], {'a': ('glow', 5), 'b': ('glow', 3), 'c': ('glow', 2)})
        if tool: i.part(rect(6, 12, 10, 16), 'metal', 3)
        else: i.part(rect(3, 13, 6, 16), 'metal', 2.8); i.part(rect(10, 13, 13, 16), 'metal', 2.8)
    return paint


def _icon_tag(t):
    def paint(i):
        ramp, v, rows = TAGS[t]
        i.dots([(7, 1), (8, 0), (9, 1), (7, 2), (9, 2)], 'paper', 1.6)
        i.part(rect(2, 3, 14, 15), 'metal', 3)
        for y in range(5, 14):
            for x in range(4, 13): i.set(x, y, tone(ramp, v + (.8 if y == 5 or x == 4 else -.8 if y == 13 or x == 12 else 0)))
        for y, row in enumerate(rows):
            for x, ch in enumerate(row):
                if ch == 'p': i.set(5 + x, 6 + y, tone('paper', 4.6))
    return paint


def icon_radio(i):
    i.part(capsule(12, 7, 14.4, .8, 1.1), 'copper', 3); i.part(rect(1, 5, 15, 15), 'planks', 3.4); i.part(rect(3, 7, 9, 13), 'deep', 1.4)
    for y in (8, 10): i.dots([(x, y) for x in range(4, 8)], 'metal', 3)
    i.rows(11, 8, ['ab', 'bc'], {'a': ('glow', 5), 'b': ('glow', 3), 'c': ('glow', 1)}); i.dots([(11, 12), (12, 12)], 'copper', 3)


def _grid(i, x0, y0):
    for a in range(3):
        for b in range(3): i.set(x0 + 2 * a, y0 + 2 * b, tone('paper', 4.6)); i.set(x0 + 2 * a + 1, y0 + 2 * b, tone('paper', 3)); i.set(x0 + 2 * a, y0 + 2 * b + 1, tone('paper', 3))


def icon_plan(i):
    i.part(rect(3, 2, 14, 14), 'night', 3.4, grain=.2); i.part(rect(1, 1, 5, 15), 'night', 4.2, grain=.2); i.part(rect(12, 1, 16, 15), 'night', 4.2, grain=.2); _grid(i, 6, 5)


def icon_plan_book(i):
    i.part(rect(2, 1, 15, 15), 'night', 3.2, grain=.2); i.part(rect(1, 1, 5, 15), 'night', 2.2, grain=.2); i.part(rect(5, 13, 15, 16), 'paper', 3.4, grain=0); _grid(i, 7, 4)
    for x, y in ((13, 1), (13, 11)): i.part(rect(x - 1, y, x + 2, y + 3), 'copper', 3, outline=False)


def _marker(ramp, t, head):
    def paint(i):
        for k in range(9):
            x, y = 2 + k, 13 - k
            for dx, dy, v in ((0, 0, 0), (1, 0, 0), (0, 1, -1), (1, 1, -1)): i.set(x + dx, y + dy, tone(*((ramp, t + v) if (k // 2) % 2 else ('paper', 4 + v))))
        i.dots([(1, 15), (2, 15), (1, 14)], 'deep', 1)
        head(i)
    return paint


def _pick(i): i.rows(5, 0, ['.aaaaab...', 'abbbbbcb..', '...adddccb', '......ddcb', '.......dcb', '........cb', '........bc', '.........d'], {'a': ('metal', 5), 'b': ('metal', 3.4), 'c': ('metal', 2), 'd': ('metal', 0)})


def _arrow(i): i.rows(6, 0, ['....ab...', '...aabb..', '..aaabbb.', '.aaaabbbb', '...abbd..', '...abbd..', '...abbd..', '...dddd..'], {'a': ('go', 4), 'b': ('go', 2.6), 'd': ('go', .6)})


ICONS = {'rotor': icon_rotor, 'carrier_drone': _icon_drone('copper', False, False), 'builder_drone': _icon_drone('green', True, True), 'drone_radio': icon_radio, 'plan': icon_plan, 'plan_book': icon_plan_book,
         'takedown_marker': _marker('spark', 2.4, _pick), 'upgrade_marker': _marker('go', 2.4, _arrow), **{f'{t}_tag': _icon_tag(t) for t in TAGS}}


def build():
    drone_tower(); drone('carrier_drone', False); drone('builder_drone', True); tags()
    save_icons(ICONS)
