"""What the Nether is for (docs/SPEC4.md): the Echo Gate, the Deep Drill, the Din Dynamo and the Tuning Stand. Richer than the
machines of the Overworld: blackstone, netherite, old gold, and echo crystal that is awake."""
import math
from artkit import *
from art_nether import finish
from art_rail import save_icons
from cwlib import rng, save_tex
from items import capsule, disc, poly, rect
from machines import Machine, loop


def rings(at, K, L, n, i, far, size, thin0=.12, thin1=.18):
    """Channels of ring i of n: far(p) where it is, size(p) how wide, p 0..1 along its way; thin as a hair when it jumps back."""
    pos, sc = [], []
    for j in range(K + 1):
        p = (j / K + i / n) % 1; t = max(.02, min(1, p / thin0, (1 - p) / thin1)); s = size(p)
        pos.append((round(L * j / K, 4), *[round(v, 2) for v in far(p)])); sc.append((round(L * j / K, 4), *[round(s if k != at else t, 3) for k in range(3)]))
    return pos, sc


def hoop(m, name, c, r, axis, tex='echo', glow='a', t=2):
    """A square ring about c, flat across its axis."""
    x, y, z = c; w = m.bone(name, 'root', c); h = t / 2
    for a, b in (((-r, -r), (r, -r + t)), ((-r, r - t), (r, r)), ((-r, -r + t), (-r + t, r - t)), ((r - t, -r + t), (r, r - t))):
        if axis == 'y': m.box(w, (x + a[0], y - h, z + a[1]), (x + b[0], y + h, z + b[1]), tex, '', glow)
        else: m.box(w, (x + a[0], y + a[1], z - h), (x + b[0], y + b[1], z + h), tex, '', glow)
    return w


def gone(m, n, L):
    """Rings that are not there: for the anim of a machine at rest."""
    return [(f'wave_{i}', 'scale', [(0, .01, .01, .01), (L, .01, .01, .01)], 'linear') for i in range(n)]


# -------------------------------------------------------------------------------------------------------------- echo gate
def echo_gate():
    """A great ring of blackstone in gold bands on a low platform; eight crystals around it wake one by one. One goes through along z."""
    m = Machine('echo_gate', 2, 6)
    b, u = m.b, m.bone('frame', 'root')
    # the platform, a round of 5 x 5: the middle is the chunk's, the rest stands still in `frame`
    m.box(b, (-16, 0, -16), (32, 4, 32), {'all': 'blackstone', 'u': 'blackstone'}, 'd')
    for a, c in (((-16, 0, -32), (32, 4, -16)), ((-16, 0, 32), (32, 4, 48)), ((-32, 0, -16), (-16, 4, 32)), ((32, 0, -16), (48, 4, 32))): m.box(u, a, c, 'blackstone', 'd')
    for x in (-26, 32):
        for z in (-26, 32): m.box(u, (x, 0, z), (x + 10, 4, z + 10), 'blackstone', 'd')
    for a, c in (((-14, 4, -31), (30, 4.3, -29)), ((-14, 4, 45), (30, 4.3, 47))): m.box(u, a, c, 'gilt', 'd')
    # the ring: two uprights, a beam, corners in steps
    for s in (-1, 1):
        X = (lambda a, c: (a, c)) if s < 0 else (lambda a, c: (16 - c, 16 - a))
        put = lambda x0, x1, y0, y1, z0, z1, tex, *k, **e: m.box(u, (X(x0, x1)[0], y0, z0), (X(x0, x1)[1], y1, z1), tex, *k, **e)
        put(-32, -22, 4, 66, 3, 13, 'blackstone', 'd'); put(-30, -16, 66, 74, 3, 13, 'blackstone'); put(-26, -12, 74, 80, 3, 13, 'blackstone', 'd')
        put(-22, -18, 4, 9, 4, 12, 'blackstone', 'd'); put(-22, -19, 61, 66, 4, 12, 'blackstone')
        for y in (4, 29, 54): put(-33, -21.7, y, y + 3, 2, 14, 'gilt')
        put(-27, -13, 72.5, 75.5, 2, 14, 'gilt')
    m.box(u, (-12, 72, 3), (28, 84, 13), 'blackstone')
    for x in (-12.3, 25.3): m.box(u, (x, 71, 2), (x + 3, 85, 14), 'gilt')
    for z, f, h in ((1, 'n', 's'), (13, 's', 'n')): m.box(u, (2, 72, z), (14, 84, z + 2), {f: 'sign_gate', 'all': 'gilt'}, h)
    # the crystals, from the left foot over the top to the right foot, each in a gold collar
    for i, (x, y) in enumerate(((-27, 18), (-27, 43), (-23, 70), (-5, 78), (21, 78), (39, 70), (43, 43), (43, 18))):
        m.box(u, (x - 4.1, y - 5.1, 1.8), (x + 4.1, y + 5.1, 14.2), 'gilt')
        k = m.bone(f'crystal{i}', 'root', (x, y, 8)); m.box(k, (x - 2.5, y - 3.5, 0), (x + 2.5, y + 3.5, 16), 'echo', '', 'a'); m.box(k, (x - 1.5, y - 2, -1.5), (x + 1.5, y + 2, 17.5), 'echo', '', 'a')
    # four jaws that stand off the ring, and close on it when somebody steps up
    jaws = []
    for i, (x0, x1, y0, y1, d) in enumerate(((-39, -35, 31, 36, (3, 0)), (51, 55, 31, 36, (-3, 0)), (-11, 1, 88, 92, (0, -3)), (15, 27, 88, 92, (0, -3)))):
        j = m.bone(f'jaw_{i}', 'root', ((x0 + x1) / 2, (y0 + y1) / 2, 8)); jaws.append((j, d))
        m.box(j, (x0, y0, 1), (x1, y1, 15), 'netherite')
        for z in (.5, 13.5):                                       # its two teeth, before and behind the stone
            a, c = ((x1, y0 + 1, z), (x1 + 4, y1 - 1, z + 2)) if d[0] > 0 else ((x0 - 4, y0 + 1, z), (x0, y1 - 1, z + 2)) if d[0] else ((x0 + 2, y0 - 3, z), (x1 - 2, y0, z + 2))
            m.box(j, a, c, 'gilt')
    p = m.bone('plate', 'root', (8, 4, 8))
    for z in (-13, 17): m.box(p, (-4, 4, z), (20, 4.6, z + 12), 'mat_white', 'd')
    m.bone('veil', 'root', (8, 38, 8))
    shut = lambda d, L: [(0, *d, 0), (L, *d, 0)]
    m.anim('open', 1.0, [(j, 'pos', [(0, 0, 0, 0), (.25, -.5 * d[0] / 3, -.5 * d[1] / 3, 0), (.5, *d, 0), (.6, .8 * d[0], .8 * d[1], 0), (.7, *d, 0), (1, *d, 0)], 'linear') for j, d in jaws], loop=False)
    m.anim('work', 4.0, [(j, 'pos', shut(d, 4), 'linear') for j, d in jaws] + [(f'crystal{i}', 'scale', [(round(t, 3), *[round(1 + .07 * math.sin(math.tau * (t / 4 - i / 8)), 3)] * 3) for t in [k / 2 for k in range(9)]], 'smooth') for i in range(8)])
    finish(m, 'blackstone')


@mat(0, sized=True)
def mat_white(w, h, ox, oy, r):
    """Near white, for code to tint: a mat with a darker hem."""
    c = Tones(w, h, 'wool', 4)
    for y in range(h):
        for x in range(w): c.put(x, y, 2.6 if min(x, y, w - 1 - x, h - 1 - y) == 1 and min(w, h) > 4 else 4.6 - .8 * ((x + y) % 2))
    return c


def veil():
    """Still ripples, as on a pond seen from above, in three strengths of white. Repeats both ways."""
    c = Px(16, 16)
    for y in range(16):
        for x in range(16):
            a, e = math.tau * (x + .5) / 16, math.tau * (y + .5) / 16
            v = math.sin(2 * e + 1.3 * math.sin(a) + .6 * math.sin(2 * a + e)) + .45 * math.sin(a - e)
            k = 235 if v > 1.02 else 165 if v > .62 else 105 if v > -.1 else 62
            c.set(x, y, (255, 255, 255, k) if v > .62 else (226, 240, 240, k))
    save_tex('echo_veil', c.image())


# ------------------------------------------------------------------------------------------------------------- deep drill
def deep_drill():
    """A derrick six blocks tall over a shaft into the floor of the world. The heavy string turns and sinks, comes up, sinks again;
    beside it buckets of ore climb out of the glowing deep and tip into the bin in front."""
    m = Machine('deep_drill', 2, 6)
    b, u, g = m.b, m.bone('frame', 'root'), m.glow()
    # the floor: 5 x 5, a square hole in the middle
    for a, c in (((-16, 0, -16), (32, 6, -8)), ((-16, 0, 24), (32, 6, 32)), ((-16, 0, -8), (-8, 6, 24)), ((24, 0, -8), (32, 6, 24))): m.box(b, a, c, 'blackstone', 'd')
    for a, c in (((-32, 0, -32), (48, 6, -16)), ((-32, 0, 32), (48, 6, 48)), ((-32, 0, -16), (-16, 6, 32)), ((32, 0, -16), (48, 6, 32))): m.box(u, a, c, 'blackstone', 'd')
    for a, c, f in (((-8, 0, -8), (24, 6, -7.9), 's'), ((-8, 0, 23.9), (24, 6, 24), 'n'), ((-8, 0, -8), (-7.9, 6, 24), 'e'), ((23.9, 0, -8), (24, 6, 24), 'w')): m.box(g, a, c, {f: 'glow_up'}, 'nsweud'.replace(f, ''), f, edge='')
    m.box(g, (-8, .2, -8), (24, .2, 24), {'u': 'pit_glow'}, 'nswed', 'u')
    for a, c in (((-10, 6, -10), (26, 8, -7)), ((-10, 6, 23), (26, 8, 26)), ((-10, 6, -7), (-7, 8, 23)), ((23, 6, -7), (26, 8, 23))): m.box(b, a, c, 'gilt', 'd')
    # the derrick: legs that step inwards, a frame at every step
    steps = ((6, 24, 30), (24, 42, 25), (42, 60, 20), (60, 76, 15))
    for n, (y0, y1, r) in enumerate(steps):
        for sx in (-1, 1):
            for sz in (-1, 1): x, z = 8 + sx * r, 8 + sz * r; m.box(u, (x - 3, y0, z - 3), (x + 3, y1, z + 3), 'netherite', 'd' if n == 0 else '')
        t, tex = 4 if n < 3 else 3, 'gilt' if n in (0, 2) else 'netherite'
        for s in (-1, 1):
            if n or s > 0: m.box(u, (8 - r - 2, y1 - t, 8 + s * r - 1.5), (8 + r + 2, y1 - .1, 8 + s * r + 1.5), tex)       # the front stays open at the foot: one looks in on the string
            m.box(u, (8 + s * r - 1.4, y1 - t + .1, 8 - r - 2), (8 + s * r + 1.4, y1 - .2, 8 + r + 2), tex)
    m.box(u, (-11, 76, -11), (27, 80, 27), 'netherite'); m.box(u, (-12, 77, -12), (28, 79, 28), 'gilt', 'ud')
    for z in (-2, 14): m.box(u, (0, 80, z), (16, 94, z + 4), 'netherite', 'd')
    pu = m.bone('pulley', 'root', (8, 88, 8)); m.round(pu, (8, 88, 8), 'x', 7, 6, 'gilt', 2); m.box(pu, (10.9, 82.5, 7), (11.3, 93.5, 9), 'scrap_dark'); m.box(pu, (4.7, 82.5, 7), (5.1, 93.5, 9), 'scrap_dark')
    # what goes up and down: the block on its two chains, and the string it turns
    k = m.bone('block', 'root', (8, 66, 8)); m.box(k, (-1, 60, 1), (17, 70, 15), 'netherite'); m.box(k, (-2, 58, 0), (18, 61, 16), 'gilt'); m.box(k, (4.8, 70, 4.8), (11.2, 73, 11.2), 'plate', 'd')
    for x in (1, 13): m.box(k, (x, 62, .5), (x + 2, 68, .9), 'lamp', 's', 'n')
    for z in (5, 9.6): m.box(u, (7.2, 24, z), (8.8, 82, z + 1.4), 'links', 'ud')       # still: the block slides over them, and below it they are inside the string
    s = m.bone('string', 'block', (8, 40, 8)); m.box(s, (4.5, -44, 4.5), (11.5, 58, 11.5), 'plate', 'ud', edge='lr')
    for y in range(-40, 56, 14): m.box(s, (3, y, 3), (13, y + 4, 13), 'gilt' if (y // 14) % 2 else 'netherite')
    down, L = 44, 6.0
    sink = [(0, 0, 0, 0), (.3, 0, 0, 0), (4.4, 0, -down, 0), (4.7, 0, -down, 0), (5.8, 0, 0, 0), (L, 0, 0, 0)]
    # the ore lift, to the right of the string: buckets climb out of the deep one after the other and tip into a chute
    for z in (2, 13): m.box(b, (-7, 6, z), (-5, 32, z + 2), 'plate', 'd'); m.box(u, (-7, 32, z), (-5, 42, z + 2), 'plate', 'd')
    m.box(u, (-8, 40, 1), (-4, 43, 16), 'gilt')
    ch, K = [], 24
    for i in range(3):
        q = m.bone(f'bucket_{i}', 'root', (-4, 12, 8.5)); m.box(q, (-4.5, 8, 4.5), (1.5, 15, 12.5), 'netherite', 'u'); m.box(q, (-5, 14, 4), (2, 16, 13), 'gilt', 'u'); m.box(q, (-4, 14, 5), (1, 18, 12), 'ore', 'd')
        pos, rot, sc = [], [], []
        for j in range(K + 1):
            p, t = (j / K + i / 3) % 1, round(L * j / K, 4)
            climb = min(1, p / .7); tip = max(0, min(1, (p - .7) / .1)) * (1 if p < .9 else 0)
            pos.append((t, round(-4 * tip, 2), round(-18 + 42 * climb, 2), 0)); rot.append((t, 0, 0, round(75 * tip, 1))); sc.append((t, *[1 if p < .9 else .01] * 3))
        ch += [(q, 'pos', pos, 'linear'), (q, 'rot', rot, 'linear'), (q, 'scale', sc, 'linear')]
    for n in range(6): m.box(u, (-20, 30 - 3 * n, 4 - 5 * n), (-9, 33 - 3 * n, 14 - 5 * n), 'netherite'); m.box(u, (-18.5, 33 - 3 * n, 4 - 5 * n), (-10.5, 33.2 - 3 * n, 9 - 5 * n if n < 5 else 4 - 5 * n + 10), {'u': 'ore'}, 'nswed')
    for x in (-21, -10): m.box(u, (x, 31, 5), (x + 2, 36, 13), 'gilt', 'd')
    # the bin at the chute's foot, full; beside it the empty plate for the chosen ore
    for a, c, h in (((-27, 6, -31), (-5, 14, -29), ''), ((-27, 6, -29), (-25, 14, -19), 'ns'), ((-7, 6, -29), (-5, 14, -19), 'ns'), ((-27, 6, -19), (-5, 14, -17), '')): m.box(u, a, c, 'netherite', h + 'd')
    for a, c, h in (((-27.5, 13, -31.5), (-4.5, 15, -28.5), ''), ((-27.5, 13, -28.5), (-24.5, 15, -16.5), 'n'), ((-7.5, 13, -28.5), (-4.5, 15, -16.5), 'n')): m.box(u, a, c, 'gilt', h)
    m.box(u, (-25, 6, -29), (-7, 12, -19), {'u': 'ore'}, 'nswed')
    for a, c in (((-24, 12, -28), (-17, 16, -22)), ((-15, 12, -26), (-8, 15, -20))): m.box(u, a, c, 'ore', 'd')
    m.bone('item', 'root', (-16, 20.5, -25)); m.box(u, (1, 0, -33), (15, 14, -31), {'n': 'sign_blank', 'all': 'gilt'}); m.bone('sign', 'root', (8, 7, -33.2))
    m.box(u, (23, 6, -31), (35, 18, -29), {'n': 'sign_deep', 'all': 'gilt'}, 'd')
    for x, f in ((-33, 'w'), (47, 'e')): m.box(u, (x, 8, 2), (x + 2, 20, 14), {f: 'sign_deep', 'all': 'gilt'})
    # the drive: a wound drum and a flywheel, left and right behind
    for x in (-20, 24): m.round(u, (x + 6, 16, 33), 'x', 9, 14, {'n': 'winding_x', 's': 'winding_x', 'u': 'winding_x', 'd': 'winding_x'}, 3, cap='winding_y'); m.box(u, (x, 6, 28), (x + 12, 10, 38), 'netherite', 'd')
    w = m.bone('wheel', 'root', (8, 17, 35))
    for j in range(8): m.box(w, (4, 25, 31.2), (12, 29, 38.8), 'plate', rot=('x', 45 * j), org=(8, 17, 35))
    for j in range(2): m.box(w, (6.5 + .1 * j, 7, 33.5), (9.5 - .1 * j, 27, 36.5), 'gilt', 'ud', rot=('x', 90 * j), org=(8, 17, 35))
    m.box(w, (-2, 15.5, 33.5), (18, 18.5, 36.5), 'plate', 'we')
    turn = lambda ax, n: [(0, 0, 0, 0), (L, *[360 * n if ax == j else 0 for j in range(3)])]
    m.anim('work', L, ch + [(k, 'pos', sink, 'smooth'), (s, 'rot', [(0, 0, 0, 0), (.3, 0, 0, 0), (4.4, 0, 1080, 0), (L, 0, 1080, 0)], 'linear'), (w, 'rot', turn(0, -4), 'linear'),
                            (pu, 'rot', [(0, 0, 0, 0), (.3, 0, 0, 0), (4.4, 360, 0, 0), (4.7, 360, 0, 0), (5.8, 0, 0, 0), (L, 0, 0, 0)], 'smooth')])
    m.anim('idle', 4.0, [(f'bucket_{i}', 'pos', [(0, 0, (-18, -2, 14)[i], 0), (4, 0, (-18, -2, 14)[i], 0)], 'linear') for i in range(3)])
    def short():                                                   # in the inventory the string ends where the floor would be
        s.elements.clear(); m.box(s, (4.5, 1, 4.5), (11.5, 58, 11.5), 'plate', 'ud', edge='lr')
        for y in range(16, 56, 14): m.box(s, (3, y, 3), (13, y + 4, 13), 'gilt' if (y // 14) % 2 else 'netherite')
        for i, y in enumerate((-18, -2, 14)):                      # the lowest bucket is under the floor, too
            if y < 0: next(q for q in m.bones if q.name == f'bucket_{i}').elements.clear()
    finish(m, 'blackstone', short)


@mat(1)
def scrap_dark(w, h, ox, oy, r):
    c = Tones(w, h, 'scrap', 1)
    for y in range(h):
        for x in range(w): c.put(x, y, 1)
    return c


@mat(0, sized=True)
def glow_up(w, h, ox, oy, r):
    """The wall of the shaft: lit from far below."""
    c = Tones(w, h, 'ember', 2)
    for y in range(h):
        for x in range(w): c.put(x, y, .6 + 3.2 * y / max(1, h - 1) + r.choice((0, 0, .6, -.5)))
    return c


@mat(0, sized=True)
def pit_glow(w, h, ox, oy, r):
    """Looking down the shaft: hot far below, dark towards the rim."""
    c = Tones(w, h, 'ember', 2)
    for y in range(h):
        for x in range(w):
            d = min(x, y, w - 1 - x, h - 1 - y)
            c.put(x, y, (1.2, 1.8, 2.2, 1, 2.4, 3, 3.4, 2, 3.6, 4.2, 4.6, 4.8)[min(11, d)] + r.choice((0, 0, .5, -.5)))
    return c


@mat(0, sized=True)
def links(w, h, ox, oy, r):
    """A chain, seen from the side: long links, dark between."""
    c = Tones(w, h, 'metal', 2.6)
    for y in range(h):
        for x in range(w): c.put(x, y, (4, 3, 3, 2, .4, .4)[y % 6] - .8 * (x == w - 1), 'metal' if y % 6 < 4 else 'deep')
    return c


# ------------------------------------------------------------------------------------------------------------- din dynamo
def din_dynamo():
    """A wide copper horn that listens to the yard; under it, in the open, the rotor it drives, wound in copper between gold magnets.
    The louder, the faster, and sparks at the brushes."""
    m = Machine('din_dynamo', 1, 3)
    b = m.b
    m.box(b, (-16, 0, -15), (32, 3, 32), 'blackstone'); m.box(b, (-14, 3, 10), (30, 20, 31), {'all': 'nether_bricks'}, 'd'); m.box(b, (-15, 20, 9), (31, 23, 32), 'blackstone')
    # bearings and magnets round the rotor (its axis: y 12, z -1)
    for x in (-15, 27): m.box(b, (x, 3, -7), (x + 4, 17, 5), 'netherite', 'd'); m.box(b, (x - .5, 16, -8), (x + 4.5, 19, 6), 'gilt')
    m.box(b, (-8, 3, -6), (24, 4.5, 4), 'gilt', 'd'); m.box(b, (-8, 7, 7), (24, 17, 10), 'gilt', 's')
    ro = m.bone('rotor', 'root', (8, 12, -1)); m.box(ro, (-11, 10.5, -2.5), (27, 13.5, .5), 'plate', 'we')
    for j in range(4):                                             # four bars crossed: eight poles, copper and red in turn
        for x0, x1 in ((-7, 7.5), (8.5, 23)): m.box(ro, (x0 + .05 * j, 5.3 + .05 * j, -3.6), (x1 - .05 * j, 18.7 - .05 * j, 1.6), {'all': 'winding_x' if j % 2 else 'pole_red', 'w': 'plate', 'e': 'plate'}, rot=('x', 45 * j), org=(8, 12, -1))
    for x in (-9.5, 7.2, 23.2): m.round(ro, (x + .8, 12, -1), 'x', 5, 1.6, 'gilt', 1)
    a = m.bone('arc', 'root', (8, 12, -7))
    for x, y, d in ((-9, 9, 0), (-8, 12, 1), (-9, 15, 0), (23, 9, 1), (22, 12, 0), (23, 15, 1)): m.box(a, (x, y - 1.6, -8 - d), (x + 2, y + 1.6, -6.5 - d), 'arc', '', 'a')
    # the horn: its neck stands on the dynamo, its mouth is open to the front and a little up
    m.round(b, (8, 25, 20), 'y', 5, 4, 'sheet', 1, skip='f'); m.box(b, (2, 26.5, 14), (14, 28, 26), 'gilt')
    h = m.bone('horn', 'root', (8, 33, 20), (16, 0, 0))
    m.box(h, (3.2, 27, 15), (12.8, 38, 25), 'sheet'); m.round(h, (8, 33, 12), 'z', 4, 8, 'sheet', 1, skip='b')
    for r, hole, z0, z1 in ((7, 4, 4, 9), (11, 7, -2, 4), (15, 10, -7, -2)): m.round(h, (8, 33, (z0 + z1) / 2), 'z', r, z1 - z0, 'sheet', 1 if r == 7 else 2, hole=hole)
    m.round(h, (8, 33, -8), 'z', 16, 2, 'gilt', 2, hole=14); m.box(h, (4, 29, 8.8), (12, 37, 9), {'n': 'dark'}, 'swedu')
    L, ch = 2.0, []
    for i in range(3):
        w = hoop(m, f'wave_{i}', (8, 36, -12), 10, 'z', t=1.5); pos, sc = rings(2, 12, L, 3, i, lambda p: (0, 4 - 5 * p, -7 + 23 * p), lambda p: 1 - .68 * p)
        ch += [(w, 'pos', pos, 'linear'), (w, 'scale', sc, 'linear')]
    flick = [(round(L * j / 16, 4), *[(1, .05, .8, .05, .05, 1, .05, .6)[j % 8]] * 3) for j in range(17)]
    m.anim('work', L, ch + [(ro, 'rot', [(0, 0, 0, 0), (L, -720, 0, 0)], 'linear'), (a, 'scale', flick, 'linear')])
    m.anim('idle', 4.0, gone(m, 3, 4) + [(a, 'scale', [(0, .01, .01, .01), (4, .01, .01, .01)], 'linear'), (h, 'rot', [(0, 0, 0, 0), (1, 0, 5, 0), (3, 0, -5, 0), (4, 0, 0, 0)], 'smooth')])
    for x, f in ((-15, 'w'), (30, 'e')): m.box(b, (x, 5, 14), (x + 1, 17, 26), {f: 'sign_dynamo', 'all': 'gilt'}, {'w': 'e', 'e': 'w'}[f])
    m.box(b, (2, 5, 31), (14, 17, 32), {'s': 'sign_bolt', 'all': 'gilt'}, 'n')
    finish(m, 'nether_bricks', lambda: a.elements.clear())


@mat(.6)
def pole_red(w, h, ox, oy, r):
    """A magnet: red, with a pale stripe at its end."""
    c, g = Tones(w, h, 'red', 2.6), clusters(r, w, h, .4, 4, .5)
    for y in range(h):
        for x in range(w): c.put(x, y, 2.7 + g[y][x])
    return c


# ----------------------------------------------------------------------------------------------------------- tuning stand
def tuner():
    """Two thick iron prongs left and right of a round slab: here a beast of stone is put together and woken. The heart glows behind a
    grate in the plinth."""
    m = Machine('tuner', 1, 3)
    b = m.b
    m.box(b, (-16, 0, -14), (32, 2, 32), 'blackstone', 'd'); m.box(b, (-14, 2, -2), (30, 14, 30), {'all': 'blackstone', 'n': 'dark'}, 'd')
    for x0, x1, i in ((-14, 1, 'e'), (15, 30, 'w')): m.box(b, (x0, 2, -12), (x1, 14, -2), {'all': 'blackstone', i: 'dark'}, 'ds')
    m.box(b, (1, 11, -12), (15, 14, -2), {'n': 'blackstone', 'u': 'blackstone', 'd': 'dark'}, 'wes'); m.box(b, (1, 2, -12), (15, 2.1, -2), {'u': 'dark'}, 'nswed')
    for a, c in (((0, 2, -13), (2, 12, -11)), ((14, 2, -13), (16, 12, -11)), ((2, 10.5, -13), (14, 12, -11))): m.box(b, a, c, 'gilt')
    for x in (4, 7.25, 10.5): m.box(b, (x, 2, -12.6), (x + 1.5, 10.5, -11.4), 'plate', 'ud')
    for a, c in (((-15, 12, -13), (31, 14.2, -11)), ((-15, 12, 29), (31, 14.2, 31)), ((-15, 12, -11), (-13, 14.2, 29)), ((29, 12, -11), (31, 14.2, 29))): m.box(b, a, c, 'gilt')
    m.round(b, (8, 16, 8), 'y', 15, 4, {'all': 'blackstone'}, 3, skip='f'); m.round(b, (8, 16.2, 8), 'y', 15, 1.6, 'gilt', 3, hole=12, grow=.4)
    m.box(b, (2, 18, 2), (14, 18.2, 14), {'u': 'slab_rune'}, 'dnswe')
    for x in (-15, 23): m.round(b, (x + 4, 16.5, 8), 'y', 5, 5, 'sheet', 1, skip='f')
    h = m.bone('heart', 'root', (8, 6.5, -7)); m.box(h, (4.5, 3.5, -9.5), (11.5, 9, -4.5), 'echo', '', 'a'); m.box(h, (5.5, 2.4, -8.5), (10.5, 3.5, -5.5), 'echo', 'u', 'a'); m.box(h, (5, 9, -8.5), (7.5, 10.2, -5.5), 'echo', 'd', 'a'); m.box(h, (8.5, 9, -8.5), (11, 10.2, -5.5), 'echo', 'd', 'a')
    forks = []
    for n, x, s in (('fork_l', 23, -1), ('fork_r', -15, 1)):
        f = m.bone(n, 'root', (x + 4, 17, 8)); forks.append((f, s))
        m.box(f, (x + .5, 17, 3.5), (x + 7.5, 42, 12.5), 'plate', 'd'); x0 = x + 3 if s > 0 else x - 2
        m.box(f, (x0, 40, 3.4), (x0 + 7, 47, 12.6), 'plate'); m.box(f, (x, 30, 3), (x + 8, 33, 13), 'gilt'); m.box(f, (x0 + (5 if s > 0 else -1), 42, 5), (x0 + (8 if s > 0 else 2), 46, 11), 'echo', '', 'a')
    L, N, ch = 2.0, 24, []
    for f, s in forks: ch.append((f, 'rot', [(round(L * i / N, 4), 0, 0, round(1.4 * s * (1 if i % 2 else -1) * (i not in (0, N)), 2)) for i in range(N + 1)], 'linear'))
    for i in (0, 1):
        w = hoop(m, f'wave_{i}', (8, 42, 8), 13.6, 'y', 'pointer', ''); pos, sc = rings(1, 12, L, 2, i, lambda p: (0, -22 * p, 0), lambda p: 1 - .35 * p); ch += [(w, 'pos', pos, 'linear'), (w, 'scale', sc, 'linear')]
    beat = [(0, 1, 1, 1), (.5, 1.12, 1.12, 1.12), (.9, 1, 1, 1), (1.3, 1.07, 1.07, 1.07), (1.8, 1, 1, 1)]
    m.anim('work', L, ch + [(h, 'scale', beat + [(2, 1, 1, 1)], 'smooth')]); m.anim('idle', 4.0, gone(m, 2, 4) + [(h, 'scale', beat + [(4, 1, 1, 1)], 'smooth')])
    m.bone('body', 'root', (8, 18.2, 8))
    m.box(b, (17, 0, -16), (31, 14, -14), {'n': 'sign_blank', 'all': 'gilt'}, 'd'); m.bone('sign', 'root', (24, 7, -16.2))
    for x, f in ((-15, 'w'), (30, 'e')): m.box(b, (x, 1, 2), (x + 1, 12, 14), {f: 'sign_fork', 'all': 'gilt'}, {'w': 'e', 'e': 'w'}[f])
    finish(m, 'blackstone')


@mat(0, sized=True)
def slab_rune(w, h, ox, oy, r):
    """The middle of the slab: a ring of echo inlaid in blackstone."""
    c = Tones(w, h, 'black', 2.2)
    for y in range(h):
        for x in range(w):
            d = math.hypot(x + .5 - w / 2, y + .5 - h / 2)
            if 4 <= d < 5.2: c.put(x, y, 3 if x + y < w else 2.2, 'echo')
            elif d < 1.5: c.put(x, y, 4, 'echo')
            else: c.add(x, y, r.choice((0, 0, .6, -.5)))
    return c


# ----------------------------------------------------------------------------------------------------------------- icons
HEART = ('.....kkk...kkk..', '....kttwk.kctk..', '....kaatk.kbck..', '...kkabbkkkbck..', '..kaabbbkabbckk.', '.kaabbbTtbbbcbck', '.kabbbTtwTbbbbck', 'kaabbbTwwtTbTbck',
         'kabTbTtwwwtTtTck', 'kabtTtwwwwtTTbck', 'kbbTtTtwwtTbbcck', '.kbbTbTtwtTbbck.', '.kbcbbbTtwTbcck.', '..kccbbbTtTcck..', '...kkcccccckk...', '.....kkkkkk.....')
assert all(len(row) == 16 for row in HEART)


def icon_heart(i):
    """The heart of a mountain, as hearts really are: a heavy lump of blackstone with two cut vessels above, split down the middle; out
    of the split and the vessels comes the light."""
    i.rows(0, 0, HEART, {'k': ('black', 0), 'a': ('black', 4.6), 'b': ('black', 3.2), 'c': ('black', 2), 'T': ('echo', .6), 't': ('echo', 2.6), 'w': ('echo', 5)})
    i.dots([(8, 8), (8, 9), (9, 9)], 'star', 5)


def _curl(i, art):
    i.rows(0, 0, art, {'k': ('black', 0), 'a': ('black', 4.6), 'b': ('black', 3.2), 'c': ('black', 2.1), 'd': ('black', 1), 't': ('echo', 3), 'T': ('echo', 1.3), 'w': ('echo', 5), 'o': ('copper', 1), 'O': ('copper', 3), 'P': ('copper', 4.6),
                       'h': ('quartz', 1.4), 'H': ('quartz', 3.6), 'i': ('quartz', .2), 'g': ('gild', 3.6)})


def icon_ram(i):
    """A ram with its legs under it: great curled horns, a slab of a brow, a copper collar at its chest."""
    _curl(i, ('................', '..iiii....iiii..', '.iHHHhkkkkhHHHi.', 'iHHiihkaabkhiiHi', 'iHi.ikabbbbki.iH', 'iHhiikabbbckiihH', 'ihHHikttbbttkiHH', '.ihhhkwTccTwkhhi', '..iikbccddccbkii',
              '..kaabdckkcdbbck', '.kabbbcddddcbbck', '.kabtbbccccbtbck', '.kbtTtbbbbbtTtck', '.koOPPOOggOOPOok', '.kooooooggooooook'[:16], '..kkkkkkkkkkkkk.'))


def icon_monolith(i):
    """A standing slab with its arms folded in: brow, eyes, a seam for a mouth, the collar where its neck would be."""
    _curl(i, ('...kkkkkkkkkk...', '..kaaaaaaabbk...', '..kabbbbbbbck...', '..kddddddddck...', '..kwtTccTtwck...', '..kbtTccTtbck...', '..kbbccccbbck...', '.kkoOPPOggOokkk.', 'kabkoooogggokbck', 'kabbbbtbbbtbbbck',
              'kabtbbtTbTtbtbck', 'kbbTtbbTtTbtTcck', 'kbcbTbbbTbbTbcck', 'kkccbbccccccccdk', '.kcddddddddddck.', '..kkkkkkkkkkkk..'))


def build():
    echo_gate(); veil(); deep_drill(); din_dynamo(); tuner()
    save_icons({'seam_heart': icon_heart, 'tuned_ram': icon_ram, 'tuned_monolith': icon_monolith})
