"""The Nether's own machines and lodes (docs/art/heat.md, "Nether"): nether brick, blackstone, quartz, copper, and echo crystal."""
import math
from artkit import *
from art_rail import save_icons
from cwlib import rng, save_tex, write_json
from items import capsule, disc, poly, rect
from machines import Machine


# ------------------------------------------------------------------------------------------------------------------ paint
@mat(.6)
def nether_bricks(w, h, ox, oy, r):
    """Small dark red bricks."""
    return courses(w, h, ox, oy, r, 'nether', 3, (4, 4), 8, 4, .6, .5, .45)


@mat(1)
def blackstone(w, h, ox, oy, r):
    """Polished blackstone: a framed block with worn, slanting marks."""
    return blocks_of(w, h, ox, oy, r, 'black', 2.7, .6, -.4)


@mat(1)
def quartz(w, h, ox, oy, r):
    """Smooth quartz, one raised frame to a block."""
    return blocks_of(w, h, ox, oy, r, 'quartz', 3.4, .4, -.3, run=8)


@mat(.5)
def echo(w, h, ox, oy, r):
    """A crystal: one light facet, one dark, a slanting glint."""
    c = Tones(w, h, 'echo', 3)
    for y in range(h):
        for x in range(w): c.put(x, y, 3.9 - 2 * x / max(1, w - 1) + (1.2 if (x + y) % 9 == 3 else 0) + r.choice((0, 0, .4)))
    return c


@mat(.4)
def echo_dim(w, h, ox, oy, r):
    c = MATS['echo'](w, h, ox, oy, r)
    for y in range(h):
        for x in range(w): c.add(x, y, -1.9)
    return c


@mat(.4)
def echo_dark(w, h, ox, oy, r):
    """Asleep: the same facets in slate."""
    c = MATS['echo'](w, h, ox, oy, r)
    for y in range(h):
        for x in range(w): c.put(x, y, c.t[y][x] - 1.4, 'black')
    return c


@mat(.5, sized=True)
def fleece(w, h, ox, oy, r):
    """White wool as it comes off the sheep: soft round curls, shaded below."""
    c = Tones(w, h, 'wool', 4)
    for y in range(h):
        for x in range(w): c.put(x, y, (4.6, 5.2, 3.6)[(x + 2 * (y // 2)) % 3] - (.9 if y % 2 else 0) + r.choice((0, 0, .5, -.5)))
    return c


@mat(0, sized=True)
def hot_rim(w, h, ox, oy, r):
    """The glowing edge of an opening with lava behind it."""
    c = Tones(w, h, 'ember', 3)
    for y in range(h):
        for x in range(w): c.put(x, y, 3.4 + r.choice((0, 0, .9, -.8)))
    return c


@mat(0, sized=True)
def lava_still(w, h, ox, oy, r):
    """Lava for the inventory, where the game tints nothing: slow bright veins on orange."""
    c, g = Tones(w, h, 'ember', 2.6), clusters(r, w, h, 1.3, 6, .8)
    for y in range(h):
        for x in range(w): c.put(x, y, 2.8 + g[y][x])
    return c


def finish(m, particle, item=None):
    """Saves a machine; its inventory picture goes without the rings of sound, which are wider than the machine."""
    m.save(particle=particle, item=False); facing_state(m.id)
    for q in m.bones:
        if q.name.startswith('wave'): q.elements.clear()
    if item: item()
    m.save_item(particle=tex(particle))


# --------------------------------------------------------------------------------------------------------------- machines
def lava_engine():
    """A squat nether brick furnace, the whole front a window on the lava in it. On its back two fat copper pistons go up and down
    in turn and drive the iron wheel at its side, with a copper coil on the wheel's axle: power, as at the steam engine."""
    m = Machine('lava_engine', 1, 2)
    b = m.b
    m.box(b, (-16, 0, -15), (32, 3, 32), 'blackstone')
    # furnace: x -3..31, open in front
    m.box(b, (-3, 3, -2), (31, 20, 31), {'all': 'nether_bricks', 'n': 'dark'}, 'du')
    for x0, x1, i in ((-3, 1, 'e'), (27, 31, 'w')): m.box(b, (x0, 3, -12), (x1, 20, -2), {'all': 'nether_bricks', i: 'dark'}, 'dus')
    m.box(b, (1, 3, -12), (27, 5, -2), {'u': 'dark'}, 'dwesn'); m.box(b, (1, 17, -12), (27, 20, -2), {'n': 'nether_bricks', 'd': 'dark'}, 'uwes')
    m.box(b, (-4, 20, -14), (32, 22, 32), 'blackstone')
    for a, c in (((-1, 3, -14), (1, 19, -12)), ((27, 3, -14), (29, 19, -12)), ((1, 17, -14), (27, 19, -12)), ((1, 3, -14), (27, 5, -12))): m.box(b, a, c, 'iron')
    for x in (9, 17): m.box(b, (x, 5, -13.5), (x + 2, 17, -12.5), 'iron', 'ud')
    g = m.bone('glow', 'root')
    for a, c, f in (((1, 5, -11.9), (1.1, 17, -8), 'e'), ((26.9, 5, -11.9), (27, 17, -8), 'w'), ((1, 16.9, -11.9), (27, 17, -8), 'd'), ((1, 5, -11.9), (27, 5.1, -8), 'u')): m.box(g, a, c, {f: 'hot_rim'}, 'nsweud'.replace(f, ''), f, edge='')
    f = m.bone('fluid', 'root', (14, 5.1, -7)); m.box(f, (1.1, 5.1, -9), (26.9, 16.8, -3), 'fluid', 'dwes')         # not a glowing quad: those go near black at rest, and the lava should show
    # pistons
    ch = []
    for k, x in enumerate((1, 15)):
        m.round(b, (x + 6, 25, 9), 'y', 6, 6, 'sheet', 2, skip='f'); m.round(b, (x + 6, 27.5, 9), 'y', 6, 1.5, 'iron', 2, hole=4, grow=.6)
        p = m.bone(f'piston_{k}', 'root', (x + 6, 28, 9)); m.box(p, (x + 4, 24, 7), (x + 8, 33, 11), 'plate', 'ud'); m.box(p, (x + 1, 33, 4), (x + 11, 37, 14), 'sheet'); m.box(p, (x + 2, 37, 5), (x + 10, 38, 13), 'iron', 'd')
        ch.append((p, 'pos', [(round(2 * i / 16, 3), 0, round(-3 - 3 * math.cos(math.tau * (i / 16 + k / 2)), 2), 0) for i in range(17)], 'linear'))
    # the wheel at the right side, its axle, the coil
    y, z = 14, 2
    w = m.bone('wheel', 'root', (-10, y, z))
    for k in range(10):
        t = 2.4 - .2 * (k % 2)
        m.box(w, (-10 - t, y + 8, z - 3.4), (-10 + t, y + 11, z + 3.4), 'plate', rot=('x', 36 * k), org=(-10, y, z))
    for k in range(3): m.box(w, (-11.2 + .1 * k, y - 8.6, z - 1.3), (-8.8 - .1 * k, y + 8.6, z + 1.3), 'plate', 'ud', rot=('x', 60 * k), org=(-10, y, z))
    m.round(w, (-10, y, z), 'x', 3, 6, 'sheet', 1)
    m.round(b, (-10, 11, 23), 'x', 8, 12, {'n': 'winding_x', 's': 'winding_x', 'u': 'winding_x', 'd': 'winding_x'}, 2, cap='winding_y'); m.box(b, (-15, 3, 18), (-5, 6, 28), 'blackstone', 'd')
    m.box(b, (-5, 12, 0), (-3, 16, 4), 'iron', 'e'); m.box(b, (-5, 8, 20), (-3, 14, 26), 'iron', 'e')
    m.box(b, (31, 5, 2), (32, 17, 14), {'e': 'sign_lava', 'all': 'iron'}, 'w'); m.box(b, (8, 22, -12), (20, 23, 0), {'u': 'sign_lava', 'side': 'iron'}, 'd')
    m.box(b, (8, 6, 31), (20, 18, 32), {'s': 'sign_bolt', 'all': 'iron'}, 'n')
    m.anim('work', 2.0, ch + [(w, 'rot', [(0, 0, 0, 0), (2, -360, 0, 0)], 'linear')])
    finish(m, 'nether_bricks', lambda: (f.elements.clear(), m.box(f, (1.1, 5.1, -9), (26.9, 16.8, -3), 'lava_still', 'dwes', 'nu')))


def echo_chamber():
    """A great copper ear trumpet, its mouth wide open to the sky, on a drum of quartz and blackstone. Sound runs down into it; behind
    the round window a crystal swings in its clamp, the wilder the louder it is."""
    m = Machine('echo_chamber', 1, 3)
    b = m.b
    m.box(b, (-16, 0, -16), (32, 3, 32), 'blackstone')
    # the drum: a square with cut corners; its front is a wall with a round hole
    m.box(b, (-14, 3, -4), (30, 22, 30), {'all': 'quartz', 'n': 'dark'}, 'du'); m.box(b, (-8, 3, 30), (24, 22, 31), 'quartz', 'dun')
    for x0, x1, o in ((-8, .9, 'e'), (15.1, 24, 'w')): m.box(b, (x0, 3, -14), (x1, 22, -4), {'n': 'quartz', 'w': 'quartz', 'e': 'quartz', o: 'dark'}, 'dus')
    m.box(b, (1, 3, -14), (15, 4.9, -4), {'n': 'quartz', 'u': 'dark'}, 'dwes'); m.box(b, (1, 19.1, -14), (15, 22, -4), {'n': 'quartz', 'd': 'dark'}, 'uwes')
    for x in (1, 12):
        for y in (4.9, 16.1): m.box(b, (x, y, -14), (x + 3, y + 3, -12), {'all': 'dark', 'n': 'quartz'}, 's' + ('w' if x == 1 else 'e'))
    for x0, x1 in ((-14, -8), (24, 30)): m.box(b, (x0, 3, -8), (x1, 22, -4), 'quartz', 'dus')
    m.round(b, (8, 12, -14.5), 'z', 9, 2, 'sheet', 1, hole=7)
    m.box(b, (-15, 22, -13), (31, 25, 31), 'blackstone'); m.box(b, (-9, 22, -15), (25, 25, -13), 'blackstone', 's'); m.box(b, (-9, 22, 31), (25, 25, 32), 'blackstone', 'n')
    for x in (-15, 27):
        for z in (-9, 27): m.box(b, (x, 3, z), (x + 4, 22, z + 4), 'blackstone', 'ud', edge='lr')
    # the clamp and what hangs in it
    m.box(b, (6, 17, -10), (10, 19.1, -6), 'iron', 'u')
    f = m.bone('fluid', 'root', (8, 5, -8)); m.box(f, (1, 5, -11.9), (15, 8, -4.1), 'fluid', 'dwes')
    c = m.bone('charge', 'root', (8, 17, -8)); k = m.bone('crystal', 'charge', (8, 17, -8))
    m.box(k, (7, 15, -9), (9, 17.5, -7), 'plate', 'u'); m.box(k, (5.5, 8.5, -10.5), (10.5, 15, -5.5), 'echo', '', 'a'); m.box(k, (6.5, 6.5, -9.5), (9.5, 8.5, -6.5), 'echo', 'u', 'a')
    # the trumpet, in four wide steps, hollow
    h = m.bone('horn', 'root', (8, 25, 8))
    m.round(h, (8, 26.5, 8), 'y', 6, 3, 'sheet', 2, skip='fb')
    for r, hole, y0, y1 in ((9, 5, 28, 32), (13, 8, 32, 37), (18, 12, 37, 42), (23, 17, 42, 46)): m.round(h, (8, (y0 + y1) / 2, 8), 'y', r, y1 - y0, 'sheet', 2 if r < 12 else 3, hole=hole)
    m.round(h, (8, 46.5, 8), 'y', 24, 1, 'pointer', 3, hole=21); m.box(h, (2, 27, 2), (14, 27.5, 14), {'u': 'dark'}, 'nswed')
    L, K, ch = 2.0, 12, []
    for i in range(3):
        w = m.bone(f'wave_{i}', 'root', (8, 46, 8))
        for a, e in (((-9, 46, -9), (25, 48, -7)), ((-9, 46, 23), (25, 48, 25)), ((-9, 46, -7), (-7, 48, 23)), ((23, 46, -7), (25, 48, 23))): m.box(w, a, e, 'echo', '', 'a')
        keys = []
        for j in range(K + 1):
            at = (j / K + i / 3) % 1; thin = max(.02, min(1, at / .12, (1 - at) / .15))
            keys.append((round(L * j / K, 4), at, round((1 - .78 * at) * (1 if thin > .03 else .98), 3), round(thin, 3)))
        ch += [(w, 'pos', [(t, 0, round(6 - 24 * at, 2), 0) for t, at, *_ in keys], 'linear'), (w, 'scale', [(t, s, q, s) for t, _, s, q in keys], 'linear')]
    swing = lambda a, n, L: [(round(L * j / (4 * n), 4), round(.35 * a * math.sin(math.tau * j / 4 + .9), 2), 0, round(a * math.sin(math.tau * j / 4), 2)) for j in range(4 * n + 1)]
    m.anim('idle', 4.0, [(k, 'rot', swing(4, 1, 4.0), 'smooth')] + [(f'wave_{i}', 'scale', [(0, .01, .01, .01), (4, .01, .01, .01)], 'linear') for i in range(3)] + [(f'wave_{i}', 'pos', [(0, 0, -19, 0), (4, 0, -19, 0)], 'linear') for i in range(3)])
    m.anim('work', L, ch + [(k, 'rot', swing(24, 2, L), 'smooth')])
    for x, s in ((-16, 'w'), (31, 'e')): m.box(b, (x, 7, 4), (x + 1, 19, 16), {s: 'sign_ear', 'all': 'iron'}, {'w': 'e', 'e': 'w'}[s])
    finish(m, 'quartz')


def hush_post():
    """The opposite of a horn: a small copper horn turned down and stuffed with white wool, on a post wrapped in wool. Half way up a
    crystal in an iron cage. Rings of sound shrink towards the post and are gone."""
    m = Machine('hush_post', 0, 3)
    b, u = m.b, m.up()
    m.box(b, (0, 0, 0), (16, 2, 16), 'blackstone'); m.box(b, (4, 2, 4), (12, 18, 12), 'deep', 'ud')
    for y in (2, 7.5, 13): m.box(b, (1.5, y, 1.5), (14.5, y + 4.5, 14.5), 'fleece'); m.box(b, (2.5, y + 4.5, 2.5), (13.5, y + 5.5, 13.5), 'leather', 'ud')
    m.box(b, (2, 4, .5), (14, 16, 1.5), {'n': 'sign_hush', 'all': 'sheet'}, 's')
    m.box(b, (2, 18, 2), (14, 20, 14), 'blackstone'); m.box(b, (2, 29, 2), (14, 31, 14), 'blackstone')
    for x in (2.5, 11.5):
        for z in (2.5, 11.5): m.box(b, (x, 20, z), (x + 2, 29, z + 2), 'deep', 'ud', edge='lr')
    k = m.bone('crystal', 'root', (8, 24.5, 8)); m.box(k, (6, 22, 6), (10, 27.5, 10), 'echo', '', 'a'); m.box(k, (7, 20.5, 7), (9, 22, 9), 'echo', 'u', 'a'); m.box(k, (7, 27.5, 7), (9, 28.8, 9), 'echo', 'd', 'a')
    # the horn, its mouth down, so full of wool that it bulges out all round
    m.box(u, (1.5, 31, 1.5), (14.5, 35, 14.5), 'fleece'); m.box(u, (3, 30.9, 0), (13, 34, 16), 'fleece', 'd'); m.box(u, (0, 30.9, 3), (16, 34, 13), 'fleece', 'd')
    for r, y0, y1, t in ((8, 35, 36, 'pointer'), (6, 36, 37.5, 'sheet'), (4.5, 37.5, 39.5, 'sheet'), (3, 39.5, 42, 'sheet'), (2, 42, 47, 'sheet')): m.round(u, (8, (y0 + y1) / 2, 8), 'y', r, y1 - y0, t, 1 if r != 4.5 else 1.5)
    m.box(u, (6, 44, 9.5), (10, 48, 12), 'sheet'); m.box(u, (5.5, 43.5, 12), (10.5, 48, 13.5), 'plate')
    L, K, ch = 3.0, 12, [(k, 'rot', [(0, 0, 0, 0), (3, 0, 360, 0)], 'linear')]
    for i in (0, 1):
        w = m.bone(f'wave_{i}', 'root', (8, 25, 8))
        for a, e in (((-10, 24, -10), (26, 26, -8)), ((-10, 24, 24), (26, 26, 26)), ((-10, 24, -8), (-8, 26, 24)), ((24, 24, -8), (26, 26, 24))): m.box(w, a, e, 'echo', '', 'a')
        keys = []
        for j in range(K + 1):
            at = (j / K + i / 2) % 1; thin = max(.02, min(1, at / .12, (1 - at) / .2)); keys.append((round(L * j / K, 4), round(1 - .66 * at, 3), round(thin, 3), round(1 - .66 * at, 3)))
        ch.append((w, 'scale', keys, 'linear'))
    m.anim('work', L, ch); m.anim('idle', 3.0, [(f'wave_{i}', 'scale', [(0, .01, .01, .01), (3, .01, .01, .01)], 'linear') for i in (0, 1)])
    finish(m, 'fleece')


def echo_relay():
    """Half of a pair: a crystal held between the prongs of a copper fork. On the foot both of them are drawn, with the line that joins
    them. Asleep, its twin far off, or awake."""
    for link, skin in (('none', 'echo_dark'), ('away', 'echo_dim'), ('on', 'echo')):
        m = Mk(f'echo_relay_{link}'); b = m.bone('root', baked=True)
        m.box(b, (0, 0, 0), (16, 4, 16), {'all': 'blackstone', 'n': f'twins_{link}', 's': f'twins_{link}'})
        for x, c in ((3, 'bead_blue'), (13, 'bead_yellow')): m.box(b, (x - 1, 4, 13), (x + 1, 5, 15), 'iron', 'ud'); m.box(b, (x - 1.5, 5, 12.5), (x + 1.5, 7, 15.5), c)
        m.box(b, (6, 4, 4), (10, 5, 8), 'iron', 'd'); m.box(b, (7, 5, 5), (9, 6, 7), 'sheet', 'ud'); m.box(b, (3, 6, 4.5), (13, 8, 7.5), 'sheet')
        for x in (3, 11): m.box(b, (x, 8, 4.5), (x + 2, 15, 7.5), 'sheet', 'd')
        g = 'a' if link == 'on' else ''
        m.box(b, (6, 9, 4), (10, 14, 8), skin, '', g); m.box(b, (7, 14, 5), (9, 15.5, 7), skin, 'd', g); m.box(b, (7, 8, 5), (9, 9, 7), skin, 'ud', g)
        m.save(particle='blackstone', item=False)
        if link == 'on': m.save_item(particle=tex('blackstone'), id='echo_relay')
    write_json('blockstates/echo_relay.json', {'variants': {f'facing={f},link={k}': variant(f'echo_relay_{k}', y) for f, y in TURN.items() for k in ('none', 'away', 'on')}})


def _twins(link):
    ramp, t = {'none': ('black', 4), 'away': ('echo', 1.6), 'on': ('echo', 3.4)}[link]

    def paint(w, h, ox, oy, r):
        """The pair: two crystals and the dots between them."""
        c = Tones(w, h, 'black', 2.4)
        for x in range(w): c.add(x, 0, 1.2); c.add(x, h - 1, -1.2)
        for x in (2, 3, w - 4, w - 3):
            for y in (0, 1, 2): c.put(x, y + (0 if h < 5 else 1), t + (.8 if x in (2, w - 4) else -.5), ramp)
        for x in range(5, w - 5, 2): c.put(x, 1, t, ramp)
        return c
    MATS[f'twins_{link}'], SOFT[f'twins_{link}'] = paint, 0
    SIZED.add(f'twins_{link}')


for _l in ('none', 'away', 'on'): _twins(_l)


# ----------------------------------------------------------------------------------------------------------------- lodes
SHARDS = {  # tones 0 outline to 5 glint, each ore in lumps of its own shape
    'quartz': {'big': ('....54', '..5543', '.55432', '554321', '43210.', '110...'), 'mid': ('..54', '.543', '5432', '321.'), 'small': ('.54', '543', '21.'), 'bit': ('.5', '42')},
    'glow': {'big': ('.443..', '45543.', '455432', '.44321', '..3210'), 'mid': ('.44.', '4543', '4332', '.21.'), 'small': ('44.', '432', '.2.'), 'bit': ('43',)},
    'ancient': {'big': ('.3333.', '344443', '342243', '341243', '344443', '.3333.'), 'mid': ('.333.', '34443', '34243', '34443', '.333.'), 'small': ('333', '343', '333'), 'bit': ('33', '32')}}
SPOTS = {  # (lump, x, y): each look adds to the one before
    False: ((('mid', 9, 2), ('bit', 3, 11)), (('big', 1, 6), ('small', 11, 11)), (('mid', 4, 1), ('small', 7, 13), ('bit', 14, 7)), (('mid', 8, 7), ('small', 0, 13), ('bit', 13, 0), ('small', 13, 4))),
    True: ((('small', 4, 3), ('bit', 12, 10)), (('big', 9, 1), ('small', 2, 10)), (('mid', 6, 9), ('small', 0, 1), ('bit', 13, 14)), (('mid', 11, 9), ('small', 1, 6), ('bit', 7, 14), ('bit', 5, 0)))}
GROUND = {'quartz': ('rack', 2.6), 'glow': ('rack', 2.6), 'ancient': ('black', 2.5)}
ORES = {'quartz': 'quartz', 'glow': 'bolt', 'ancient': 'debris'}


def ground(what, side):
    ramp, t = GROUND[what]
    c, g = Tones(16, 16, ramp, t), clusters(rng(f'ground {ramp} {side}'), 16, 16, 1.1, 3, 1.1)
    for y in range(16):
        for x in range(16): c.put(x, y, t + g[y][x])
    return c


def lode(what):
    save_tex(f'lode_{what}_bed', ground(what, None).px().image())
    for look in range(4):
        for side in (False, True):
            c = ground(what, side)
            for n, group in enumerate(SPOTS[side]):
                for name, x0, y0 in group:
                    rows, gone = SHARDS[what][name], n > look
                    if gone and (n > look + 1 or name == 'bit'): continue            # poor lodes keep the sockets of what was dug last
                    cells = {(x, y): int(t) for y, row in enumerate(rows) for x, t in enumerate(row) if t != '.'}
                    for x, y in cells:
                        for p in ((x + 1, y), (x, y + 1)):
                            if p not in cells and not gone: c.put((x0 + p[0]) % 16, (y0 + p[1]) % 16, 0)
                    for (x, y), t in cells.items(): c.put((x0 + x) % 16, (y0 + y) % 16, *((.4 if t > 2 else 1.2,) if gone else (t, ORES[what])))
            save_tex(f'lode_{what}_{look}_' + ('side' if side else 'top'), c.px().image())
        id = f'lode_{what}_{look}'
        m = Mk(id); b = m.bone('root', baked=True); m.box(b, (0, 0, 0), (16, 16, 16), {'side': f'@{id}_side', 'u': f'@{id}_top', 'd': f'@lode_{what}_bed'}); m.save(block_model=False, item=False)
        write_json(f'models/block/{id}.json', {'parent': 'block/cube_bottom_top', 'textures': {'top': f'clamorworks:block/{id}_top', 'side': f'clamorworks:block/{id}_side', 'bottom': f'clamorworks:block/lode_{what}_bed'}})
    write_json(f'blockstates/lode_{what}.json', {'variants': {f'richness={n}': [variant(f'lode_{what}_{n // 2}', y) for y in TURN.values()] for n in range(8)}})
    write_json(f'models/item/lode_{what}.json', {'parent': f'clamorworks:block/lode_{what}_3'})


# ----------------------------------------------------------------------------------------------------------------- icons
def icon_crystal(i):
    """Slim and tall, a small one leaning at its foot."""
    i.part(poly((10.4, 8), (13, 9), (14.6, 12), (12, 15.6), (9, 15)), 'echo', 2.4, grain=.1)
    i.part(poly((7.6, -.4), (10.8, 3.4), (10.6, 12), (8, 15.8), (4.8, 12.4), (4.6, 4)), 'echo', 3, grain=.1)
    for y in range(4, 13): i.set(6, y, tone('echo', 4)); i.set(9, y, tone('echo', 1.8))
    i.dots([(6, 4), (6, 5), (7, 3), (6, 9)], 'echo', 5)
    for x, y in ((2, 3), (13, 3), (2, 12)): i.set(x, y, tone('echo', 3)); i.dots([(x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1)], 'echo', 2)


def icon_clapper(i):
    """A copper rod from its eye at the top left to the crystal ball at its end."""
    i.part(capsule(3.4, 3.4, 9.6, 9.6, 1.35), 'copper', 3); i.part(disc(3, 3, 2.7), 'copper', 3); i.set(2, 2, (0, 0, 0, 0)); i.set(3, 2, (0, 0, 0, 0)); i.set(2, 3, (0, 0, 0, 0)); i.set(3, 3, (0, 0, 0, 0))
    i.part(disc(11, 11, 4.9), 'echo', 2.8, grain=.1)
    i.dots([(9, 9), (10, 8), (9, 10), (10, 9)], 'echo', 5); i.dots([(13, 12), (12, 13), (13, 13)], 'echo', 1.6)
    i.part(rect(8, 6, 10, 8) | rect(6, 8, 8, 10), 'metal', 3, outline=False)


def build():
    lava_engine(); echo_chamber(); hush_post(); echo_relay()
    for what in ORES: lode(what)
    save_icons({'echo_crystal': icon_crystal, 'crystal_clapper': icon_clapper})
