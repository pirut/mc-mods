"""The Skyship and its guns: see docs/art/gear.md, section 0. Called by gear.build().

A wooden boat under a patched balloon, lifted by the Seam Heart over a burner. Deck at y = 12; every pivot is the code's."""
import math
from cwlib import rng, _face
from skarn import FACES, FLAME, GRIT, OFF, TAU, RAMPS, MATS, clamp, c_lava, crop, ease, edges, line, mix, mul, rise, rot, sub, toned, track
from colossus import Giant, Panels, distant, field, knot
import gear

RAMPS.update({'cream': ['8f7a58', 'bba47c', 'dccaa2', 'f2e6c6'], 'brown': ['3f2a1c', '5d4029', '7d5939', '9c774f'], 'rust': ['5b2415', '863a20', 'ad5630', 'cc7a4c']})
SHIP = Panels('skyship', side=16)


# ------------------------------------------------------------------ painting
def boards(name, w, h, up=False, tone=0, wide=4):
    """Long planks laid side by side: each its own colour and grain, butt joints with a nail on either side."""
    if up: return [list(r) for r in zip(*boards(name, h, w, False, tone, wide))]
    r = rng('boards ' + name); t = []
    for b in range(-(-h // wide)):
        own = r.choice((0, 0, 1, -1)); joint = r.randint(6, 34); js = []
        while joint < w: js.append(joint); joint += r.randint(22, 40)
        knots = {(r.randrange(w), r.randrange(1, max(2, wide - 1))) for _ in range(w // 26 + 1)}; run = 0
        for y in range(wide):
            row = []
            for x in range(w):
                run = r.randint(3, 11) if run <= 0 else run - 1; k = 3 + own + tone + (1 if y == 0 else 0) - (1 if run < 3 and y > 0 else 0)
                if y == wide - 1: k = 1
                if x in js: k = 1
                elif (x - 2 in js or x + 2 in js) and y == 1: k = 0
                if (x, y) in knots: k = 1
                row.append(f'planks:{int(clamp(k, 0, 5))}')
            t.append(row)
    return t[:h]


def wool(name, w, h, deep=0.):
    """A balloon sewn from blankets: patches of cream and brown wool, dark seams with stitches across them. deep: how far its shade goes down."""
    r = rng('wool ' + name); cut = lambda n, size: [0, *[min(n, k * size + r.randint(-4, 4)) for k in range(1, round(n / size))], n]; ys = cut(h, 17); t = [[None] * w for _ in range(h)]
    for j, (y0, y1) in enumerate(zip(ys, ys[1:])):
        xs = cut(w, 23)
        for i, (x0, x1) in enumerate(zip(xs, xs[1:])):
            ramp = r.choice(('cream',) * 8 + ('wool',) * 2 + ('brown',) * 4 + ('rust',)); own = r.choice((0, 0, -1)); n = len(RAMPS[ramp]) - 1
            for y in range(y0, y1):
                for x in range(x0, x1):
                    weave = -1 if GRIT[(y + 5 * i) % 16][(x + 3 * j) % 16] in '01' else 0; k = n + own + weave * (1 if ramp == 'wool' else 1) - int(deep * (y + .5) / h + .35)
                    seam = x == x1 - 1 and x1 < w or y == y1 - 1 and y1 < h; stitch = (x in (x1 - 2, x0) and y % 4 == 1 or y in (y1 - 2, y0) and x % 4 == 1) and ((x1 < w or x0 > 0) if y not in (y1 - 2, y0) else True)
                    t[y][x] = f'brown:{0 if ramp != "brown" else 0}' if seam else f'string:{0 if ramp in ("wool", "cream") else 2}' if stitch else f'{ramp}:{max(0, min(n, k))}'
    return t


def iron_(w, h, v): return MATS['dark'][0](w, h, v)


class Ship(Giant):
    sheets = SHIP
    def skinof(self, bone): return bone

    def wrap(self, b, a, c, paint, skip='', g=0, holes=False):
        """A cuboid whose faces come from paint(face, width, height)."""
        a, c = tuple(map(float, a)), tuple(map(float, c))
        if not holes: self.solid(b, a, c)
        for f in FACES:
            if f[0] not in skip: _, _, (w, h) = _face(f, a, c); w, h = max(1, round(w)), max(1, round(h)); self._paint(b, f, a, c, paint(f, w, h), g)

    def planks(self, b, a, c, skip='', along='z', tone=0, wide=4):
        """Boards that run along z (or x): the ends show their rings."""
        end = ('north', 'south') if along == 'z' else ('west', 'east')
        self.wrap(b, a, c, lambda f, w, h: edges_planks(w, h) if f in end and min(w, h) < 9 else boards(f'{b.name}{a}{f}', w, h, up=f in ('up', 'down') and along == 'z', tone=tone - (f == 'down'), wide=wide), skip)

    def rope(self, name, parent, one, two, w=2):
        """A rope between two points."""
        d = sub(two, one); l = math.hypot(*d); b = self.bone(name, parent, one, (math.degrees(math.asin(clamp(d[2] / l, -1, 1))), 0, -math.degrees(math.atan2(d[0], d[1])))); x, y, z = one
        self.box(b, (x - w / 2, y, z - w / 2), (x + w / 2, y + l, z + w / 2), 'rope', skip='ud'); return b


def edges_planks(w, h): return toned('planks', edges([[2 + ((x + y) % 3 == 0) for x in range(w)] for y in range(h)], frame=True))


# ------------------------------------------------------------------ the ship
EGG = ((-84, -77, 15, 11), (-77, -65, 25, 18), (-65, -46, 35, 25), (-46, 46, 44, 32), (46, 68, 39, 28), (68, 86, 29, 21), (86, 100, 17, 13))      # from z, to z, half as wide, half as high
HULL = ((-56, -50, 7), (-50, -42, 14), (-42, -30, 20), (-30, 56, 24), (56, 72, 21))      # from z, to z, half as wide
CY = 108      # the balloon's axis


def balloon(m):
    b = m.bone('balloon', None, (8, 76, 8)); box = lambda z0, z1, W, H: (((8 - W, CY - H * .5, z0), (8 + W, CY + H * .5, z1), ''), ((8 - W * .8, CY + H * .5, z0), (8 + W * .8, CY + H * .8, z1), 'd'), ((8 - W * .8, CY - H * .8, z0), (8 + W * .8, CY - H * .5, z1), 'u'), ((8 - W * .5, CY + H * .8, z0), (8 + W * .5, CY + H, z1), 'd'), ((8 - W * .5, CY - H, z0), (8 + W * .5, CY - H * .8, z1), 'u'))
    R = lambda q: tuple(float(round(k)) for k in q)
    for i, (z0, z1, W, H) in enumerate(EGG):
        ends = ('s' if i < 3 else '') + ('n' if i > 3 else '') + ('ns' if i == 3 else '')
        for j, (a, c, skip) in enumerate(box(z0, z1, W, H)):
            m.solid(b, R(a), R(c))
            for f in FACES:
                if f[0] in skip + ends: continue
                _, _, (w, h) = _face(f, R(a), R(c)); m._paint(b, f, R(a), R(c), wool(f'{i}{j}{f}', round(w), round(h), {0: 1.1, 2: .6}.get(j, 0) if f in ('west', 'east', 'north', 'south') else 0) if f != 'down' else [[c_ if not c_ or c_[-1] == '0' else c_[:-1] + str(max(0, int(c_[-1]) - 1)) for c_ in row] for row in wool(f'{i}{j}{f}', round(w), round(h))])
    for z, W, H, t in ((-63, 35, 25, 2), (-43, 44, 32, 2), (-15, 44, 32, 2), (13, 44, 32, 2), (41, 44, 32, 2), (64, 39, 28, 2), (-75, 25, 18, 2)):      # copper ribs round it, a little proud
        for a, c, skip in box(z, z + t, W, H):
            a, c = R(a), R(c); k = .7; a = (a[0] - k, a[1] - (k if a[1] < CY else 0), a[2]); c = (c[0] + k, c[1] + (k if c[1] > CY else 0), c[2]); m.box(b, a, c, 'copper', skip=skip)
    m.box(b, (4, CY - 6, -88), (12, CY + 6, -84), 'copper', skip='s'); m.box(b, (6, CY - 3, -91), (10, CY + 3, -88), 'gold', skip='s')      # nose cap
    m.wrap(b, (-4, 72, -4), (20, 77, 20), lambda f, w, h: MATS['copper'][0](w, h, 1), skip='ud'); m.wrap(b, (-2, 70, -2), (18, 73, 18), lambda f, w, h: MATS['dark'][0](w, h, 1), skip='u'); m._paint(b, 'down', (0., 69.9, 0.), (16., 70., 16.), [[f'glow:{1 if min(x, y, 15 - x, 15 - y) > 3 else 0}' if min(x, y, 15 - x, 15 - y) > 1 else 'void:0' for x in range(16)] for y in range(16)], 1)      # the chimney's mouth
    for y0, y1, up in ((CY + 12, 144, 1), (77, CY - 12, 0)):      # tail fins: wool on a copper frame
        for z0, z1, k in ((66, 82, 1), (82, 98, 0), (98, 108, -1)):
            a, c = ((7., float(y0), float(z0)), (9., float(y1 - 5 * k if up and k > 0 else y1), float(z1))) if up else ((7., float(y0 + 5 * k if k > 0 else y0), float(z0)), (9., float(y1), float(z1)))
            m.wrap(b, a, c, lambda f, w, h: wool(f'fin {up}{z0}{f}', w, h) if min(w, h) > 3 else toned('copper', edges([[3] * w for _ in range(h)], frame=True)), skip='ud')
            y = c[1] if up else a[1] - 2; m.box(b, (6.5, y, z0), (9.5, y + 2, z1), 'copper')
        m.box(b, (6.5, y0, 108), (9.5, y1 + (2 if up else 0), 110), 'copper')
    t1 = m.bone('torn', b, (-36.4, CY + 16, -6)); hole = lambda w, h, s: [[('void:0' if (x * 5 + y * 3) % 7 else 'void:2') if math.hypot((x + .5) / w * 2 - 1, (y + .5) / h * 2 - 1) + .22 * math.sin(x * 2.1 + s) * math.cos(y * 1.7) < .86 else 'brown:0' if math.hypot((x + .5) / w * 2 - 1, (y + .5) / h * 2 - 1) < 1 else None for x in range(w)] for y in range(h)]
    m._paint(t1, 'west', (-36.3, CY - 9, -22), (-36.2, CY + 13, 8), hole(30, 22, 1), 0); m._paint(t1, 'east', (52.2, CY - 12, 22), (52.3, CY + 6, 40), hole(18, 18, 2), 0)
    flap = m.bone('flap', t1, (-36.5, CY - 7, -12)); m.wrap(flap, (-37.2, CY - 24, -20), (-36.5, CY - 7, -3), lambda f, w, h: wool('flap' + f, w, h, 1), skip='ud'); flap2 = m.bone('flap2', t1, (52.5, CY - 10, 31)); m.wrap(flap2, (52.5, CY - 21, 25), (53.2, CY - 10, 37), lambda f, w, h: wool('flap2' + f, w, h, 1), skip='ud')
    t2 = m.bone('torn_2', b, (8, CY, 8))
    for f, a, c, s in (('west', (-36.3, CY - 14, 20), (-36.2, CY + 14, 43), 3), ('east', (52.2, CY - 15, -42), (52.3, CY + 15, -18), 4), ('down', (-10, 75.7, -40), (22, 75.8, -18), 5), ('north', (-8, CY - 10, -84.2), (4, CY + 8, -84.1), 6)): _, _, (w, h) = _face(f, a, c); m._paint(t2, f, a, c, hole(round(w), round(h), s), 0)
    for x in (-37, 51.6):       # ribs bare in the holes
        for z in (26, 35) if x < 0 else (-36, -26): m.box(t2, (x, CY - 14, z), (x + 1.4, CY + 14, z + 2), 'copper')


def boat(m):
    h = m.bone('hull', None, (8, 12, 8))
    for i, (z0, z1, W) in enumerate(HULL):
        bay = i == 3; top = (34, 30, 27, 26, 27)[i]
        for a, c in ((z0, -7), (-7, 23), (23, z1)) if bay else ((z0, z1),):      # floor; over the charge bay it is only four thick
            m.planks(h, (8 - W, 8 if (a, c) == (-7, 23) else 5, a), (8 + W, 12, c))
            if (a, c) != (-7, 23): m.planks(h, (8 - W + 6, 2, a), (8 + W - 6, 5, c), skip='u', tone=-1)
        for side in (-1, 1):      # the bulwark: boards, a gold line, a rail; open where the guns stand
            x0, x1 = sorted((8 + side * W, 8 + side * (W - 3)))
            for a, c, t in ((z0, -2, top), (-2, 18, 15), (18, z1, top)) if bay else ((z0, z1, top),):
                m.planks(h, (x0, 12, a), (x1, t, c), skip='d'); k0, k1 = (x0 - .6, x1 + .6); m.box(h, (k0, t, a - .3), (k1, t + 2, c + .3), 'logs')
                if t > 15: q0, q1 = (x0 - .5, x0) if side < 0 else (x1, x1 + .5); m.box(h, (q0, 19, a), (q1, 21, c), 'gold', skip='ns' + ('e' if side < 0 else 'w'))
        if i < 3:      # the bow closes in steps
            w0 = HULL[i - 1][2] if i else 0
            for side in (-1, 1) if i else (0,):
                x0, x1 = sorted((8 + side * (W - .4), 8 + side * w0)) if i else (8.4 - W, 7.6 + W); m.planks(h, (x0, 12, z0 - .4), (x1, top - .2, z0 + 3), skip='d', along='x'); m.box(h, (x0 - .8, top - .2, z0 - .9), (x1 + .8, top + 2.2, z0 + 3.3), 'logs')
    # keel and ram of blackstone, iron straps round the bottom
    R = lambda k: lambda f, w, h_: [[f'ash:{max(0, min(5, k + int(c) - 2))}' for c in row] for row in edges([[max(0, v - 1) for v in row] for row in crop(GRIT, w, h_, 1)])]
    m.wrap(h, (5, 0, -50), (11, 3, 70), R(1)); m.wrap(h, (4, 1, -60), (12, 15, -55), R(1)); m.wrap(h, (5, 15, -61), (11, 30, -55), R(1)); m.wrap(h, (6, 30, -62), (10, 40, -56), R(1)); m.box(h, (5.5, 40, -62.5), (10.5, 42, -55.5), 'gold')
    for z in (-38, -24, 30, 46, 62): W = next(w for a, c, w in HULL if a <= z < c); m.box(h, (8 - W - .5, 4, z), (8 + W + .5, 7, z + 3), 'dark', skip='u'); m.box(h, (8 - W + 5.5, 1.4, z), (8 + W - 5.5, 4, z + 3), 'dark', skip='u')
    # the stern: a wall with a stepped top and lit windows
    m.planks(h, (-12.6, 4, 69), (28.6, 30, 72.4), along='x'); m.planks(h, (-7, 30, 69), (23, 36, 72.4), skip='d', along='x'); m.planks(h, (0, 36, 69), (16, 40, 72.4), skip='d', along='x'); 
    for a, c, y in ((-14, -7, 30), (23, 30, 30), (-8, 0, 36), (16, 24, 36), (-1, 17, 40)): m.box(h, (a, y, 68.4), (c, y + 2, 72.6), 'logs')
    for x in (-8, 3, 14): m.wrap(h, (x - 1, 17, 72), (x + 11, 29, 73), lambda f, w, h_: toned('gold', edges([[2] * w for _ in range(h_)], frame=True)), skip='n'); m._paint(h, 'south', (x + 1., 19., 73.), (x + 9., 27., 73.1), [['gold:1' if y == 3 or x_ == 4 else f'lamp:{3 if (x_ + y) % 3 else 2}' for x_ in range(8)] for y in range(8)], 1)
    m.box(h, (2, 31, 72), (14, 34, 72.8), 'gold', skip='n')
    # on deck: trunk hatch, stool, post of the helm, tank and burner
    m.wrap(h, (0, 12, -36), (16, 12.8, -16), lambda f, w, h_: boards('hatch', w, h_, True, 1) if f == 'up' else [['iron:1'] * w] * h_, skip='d')
    for z in (-33, -21): m.box(h, (0, 12.8, z), (16, 13.2, z + 2), 'iron', skip='d')
    m.box(h, (6, 13, -27.5), (10, 14, -24.5), 'gold', skip='d')
    m.box(h, (4, 12, -44), (12, 16, -36), 'logs', skip='d'); m.wrap(h, (3, 16, -45), (13, 18, -35), lambda f, w, h_: toned('rust', edges([[2] * w for _ in range(h_)], frame=True)))
    m.box(h, (6.5, 12, 46), (9.5, 31, 49), 'posts', skip='d'); m.box(h, (5, 12, 45), (11, 14, 50), 'iron', skip='d')
    px = lambda f, w, h_: [[None if 2 <= x < w - 2 and 2 <= y < h_ - 3 else 'iron:%d' % (4 if x + y < w else 2) if min(x, y, w - 1 - x, h_ - 1 - y) else 'iron:1' for x in range(w)] for y in range(h_)]
    m.wrap(h, (3, 13, 3), (13, 31, 13), lambda f, w, h_: [['void:1' if (x + y) % 5 else 'void:2' for x in range(w)] for y in range(h_)], skip='ud'); m.wrap(h, (2, 12, 2), (14, 32, 14), px, skip='ud', holes=True); m.box(h, (1.5, 30, 1.5), (14.5, 33, 14.5), 'copper'); m.box(h, (1.5, 12, 1.5), (14.5, 13.5, 14.5), 'copper', skip='d')
    m.box(h, (4, 33, 4), (12, 36, 12), 'dark', skip='d'); m.box(h, (5.5, 36, 5.5), (10.5, 38, 10.5), 'copper', skip='d')
    lava = m.bone('lava', h, (8, 14, 8)); m._paint(lava, 'north', (2.5, 14., 2.5), (13.5, 30., 13.5), c_lava(11, 16, 0), 1); [m._paint(lava, f, (2.5, 14., 2.5), (13.5, 30., 13.5), c_lava(11, 16, i), 1) for i, f in enumerate(('south', 'west', 'east', 'up'), 1) if f != 'up']; m._paint(lava, 'up', (2.5, 14., 2.5), (13.5, 30., 13.5), c_lava(11, 11, 3), 1)

    helm = m.bone('helm', h, (8, 30, 50)); wheel = ('......44......', '......33......', '...5444444...', '..44..33..43..', '.54...33...42.', '.4....33....2.', '44444.55.33322', '33333.55.33322', '.4....33....2.', '.43...33...32.', '..43..33..32..', '...33332222...', '......33......', '......22......')
    m.card(helm, [(r + '.' * 14)[:14] for r in wheel], (1, 23, 49.5), 'z', 1.5, 'planks', {'5': 'gold:4'}); m.box(helm, (6.5, 28.5, 48.6), (9.5, 31.5, 51.6), 'gold', skip='n')

    ropes = m.bone('ropes', h, (8, 26, 8)); k = 0
    for z, z2 in ((-37, -42), (-10, -14), (26, 30), (60, 52)):
        for s in (-1, 1): k += 1; W = 18.5 if z < -30 else 19.5 if z > 56 else 22.5; m.rope(f'rope{k}', ropes, (8 + s * W, 27, z), (8 + s * (30 if abs(z2) < 50 else 26), 84, z2), 2.4); m.box(h, (8 + s * W - 2.5, 26, z - 2.5), (8 + s * W + 2.5, 30, z + 2.5), 'iron', skip='d')
    for x in (1, 13.5):       # the heart's cage
        for z in (1, 13.5): m.box(ropes, (x, 33, z), (x + 1.5, 62, z + 1.5), 'copper', skip='ud')
    for y in (38, 54): gear.ring_boxes(Shift(m, .5), ropes, 0, 15, 2, y, y + 1.5, 'copper')
    for x0, x1, z0, z1 in ((1, 15, 1, 15),): gear.ring_boxes(Shift(m, .5), ropes, -1, 16, 2.5, 61, 65, 'dark'); m.rope('stay1', ropes, (1, 64, 1), (-2, 73, -2), 1.5); m.rope('stay2', ropes, (15, 64, 1), (18, 73, -2), 1.5); m.rope('stay3', ropes, (1, 64, 15), (-2, 73, 18), 1.5); m.rope('stay4', ropes, (15, 64, 15), (18, 73, 18), 1.5)
    H = m.bone('heart', h, (8, 46, 8)); knot(m, H, (8., 46., 8.), 6)
    F = m.bone('flame', h, (8, 54, 8)); big = [''.join(c * 2 for c in r) for r in FLAME for _ in (0, 1)]; m.card(F, big, (1, 54, 7.95), 'z', .1, g=1); m.card(F, big, (7.95, 54, 1), 'x', .1, g=1)

    pr = m.bone('prop', h, (8, 26, 82)); m.box(h, (6.5, 24.5, 72), (9.5, 27.5, 81), 'copper', skip='ns'); m.box(h, (4, 22, 72), (12, 30, 75), 'iron', skip='n')
    blade = [[None] * 44 for _ in range(44)]
    for y in range(44):
        for x in range(44):
            for a, b_, flip in ((x - 21.5, y - 21.5, 1), (y - 21.5, -(x - 21.5), 1)):      # two pairs of blades, broad and a little swept
                u, v = abs(a), b_ * (1 if a > 0 else -1)
                if 2 < u < 21.8 and -3.6 + .03 * u < v < 1.2 + .13 * u - (.9 if u > 20.5 else 0): blade[y][x] = 'copper:4' if u > 19 else 'copper:2' if u > 18 else f'planks:{4 if v < -2 else 2 if v > 1.5 + .05 * u else 3 - (int(u) % 7 == 3)}'
    m._paint(pr, 'south', (-14., 4., 82.), (30., 48., 84.), blade); m._paint(pr, 'north', (-14., 4., 82.), (30., 48., 84.), [r[::-1] for r in blade]); m.box(pr, (4.5, 22.5, 80.5), (11.5, 29.5, 85), 'copper'); m.box(pr, (6, 24, 85), (10, 28, 87), 'gold', skip='n')
    ru = m.bone('rudder', h, (8, 14, 78)); m.box(h, (6.5, 2, 70), (9.5, 5, 79), 'dark'); m.box(ru, (7, 2.5, 78), (9, 4.5, 92), 'iron'); m.planks(ru, (7.2, 4.5, 90), (8.8, 26, 106), tone=0); m.box(ru, (6.6, 1, 89), (9.4, 4.5, 107), 'iron'); m.box(ru, (6.6, 26, 89), (9.4, 28, 107), 'logs'); m.box(ru, (6.8, 12, 89), (9.2, 14, 107), 'dark')

    for n, s in (('mount_l', -1), ('mount_r', 1)):      # a ring, not a plate: the gun points down through it
        b = m.bone(n, h, (8 + 34 * s, 14, 8)); x, z = 8 + 34 * s, 8
        for a, c, off in (((x - 8, 12, z - 8), (x + 8, 14, z - 5), ''), ((x - 8, 12, z + 5), (x + 8, 14, z + 8), ''), ((x - 8, 12, z - 5), (x - 5, 14, z + 5), 'ns'), ((x + 5, 12, z - 5), (x + 8, 14, z + 5), 'ns')): m.box(b, a, c, 'dark', skip=off)
        i0, i1 = sorted((8 + 23.5 * s, 8 + 27 * s))
        for z0 in (0, 12): m.box(b, (i0, 6, z0), (i1, 14, z0 + 4), 'iron'); o0, o1 = sorted((8 + 27 * s, 8 + 33 * s)); m.box(b, (o0, 9, z0 + .5), (o1, 12, z0 + 3.5), 'iron', skip='u')

    rack = m.bone('rack', h, (8, 8, 8))
    for x in (-3.5, 17): m.box(rack, (x, 2.5, -7), (x + 2.5, 8, 23), 'dark', skip='u')
    for z in (-7, 3, 12, 21): m.box(rack, (-1, 6.4, z), (17, 8, z + 2), 'iron', skip='uwe')
    for n, spots in (('charges_1', ((2, 7.5), (9, 7.5))), ('charges_2', ((2, -1.5), (9, -1.5), (2, 16.5), (9, 16.5)))):
        b = m.bone(n, rack, (8, 7, 8))
        for x, z in spots: z -= 2.5; m.box(b, (x, 1, z), (x + 5, 6, z + 5), 'dark'); m.box(b, (x - .4, 2.8, z - .4), (x + 5.4, 4.2, z + 5.4), 'copper', skip='ud'); m.box(b, (x + 1.5, 6, z + 1.5), (x + 3.5, 7, z + 3.5), 'rope', skip='ud'); m.box(b, (x + 1.5, .6, z + 1.5), (x + 3.5, 1, z + 3.5), 'gold', skip='u')

    la = m.bone('lamps', h, (8, 34, 8)); m.box(h, (7, 36, -70), (9, 38, -62), 'dark', skip='s'); m.box(h, (7, 42, 70), (9, 52, 72), 'dark', skip='d'); m.box(h, (7, 50, 72), (9, 52, 80), 'dark')
    for i, (y, z) in enumerate(((36, -68), (50, 77))):
        b = m.bone(f'lamp{i + 1}', la, (8, y, z)); m.box(b, (7.5, y - 2, z - .5), (8.5, y, z + .5), 'dark', skip='ud'); m.box(b, (5, y - 4, z - 3), (11, y - 2, z + 3), 'gold'); m.wrap(b, (5.5, y - 10, z - 2.5), (10.5, y - 4, z + 2.5), lambda f, w, h_: [[f'lamp:{4 if 0 < x < w - 1 and 0 < y_ < h_ - 1 else 2}' for x in range(w)] for y_ in range(h_)], skip='ud', g=1); m.box(b, (5, y - 12, z - 3), (11, y - 10, z + 3), 'gold')
    an = m.bone('anchor', h, (-14, 22, -44)); m.picture(an, ('...43...', '..4..3..', '...43...', '.444332.', '...43...', '...43...', '4..43..2', '44.43.32', '.443322.', '..4332..'), (-14.8, 11, -48), 'x', 1.6, 'iron')
    for n, k in (('hurt', 1), ('hurt_2', 2)):
        b = m.bone(n, h, (8, 16, 8)); r = rng('ship ' + n); spots = (('west', -16.25, -24, 3), ('east', 32.25, 34, 4), ('east', 32.25, -26, 3)) if k == 1 else (('west', -16.3, 30, 4), ('west', -16.3, -14, 5), ('east', 32.3, 20, 5), ('south', 72.25, 12, 0), ('down', 4.8, -30, 0))
        for f, at, u, _ in spots:
            w, hh = (24, 18) if k == 1 else (26, 20); px = [[None] * w for _ in range(hh)]; f_ = field(f'burn {n}{f}{u}', w, hh, 5)
            for y in range(hh):
                for x in range(w):
                    d = math.hypot((x + .5) / w * 2 - 1, (y + .5) / hh * 2 - 1) + .9 * (f_(x, y) - .5)
                    if d < .95: px[y][x] = 'void:0' if d < .42 else 'planks:0' if d < .78 or (x + y) % 2 else None
            a, c = ((at, 5, u), (at + .05, 5 + hh, u + w)) if f in ('west', 'east') else ((u, 8, at), (u + w, 8 + hh, at + .05)) if f == 'south' else ((-4, at, u), (22, at + .05, u + hh)); m._paint(b, f, tuple(map(float, a)), tuple(map(float, c)), px, 0)
        for x, y, z, rz, l in ((-17, 10, -14, 24, 12), (32, 14, 44, -30, 10)) if k == 1 else ((-18, 8, 38, -20, 14), (33, 9, 30, 26, 13), (-12, 26, -34, 70, 12), (28, 26, 50, -64, 11)): q = m.bone(f'{n}_{x}_{z}', b, (x, y, z), (r.uniform(-25, 25), 0, rz)); m.box(q, (x - .6, y - l / 2, z - 1.5), (x + .6, y + l / 2, z + 1.5), 'limb')      # boards torn loose
    m.bone('wound', h, (8, 20, 30)); m.bone('smoke1', h, (8, 72, 8))


class Shift:
    """Lets gear.ring_boxes draw round (8, 8) instead of its own middle."""
    def __init__(self, m, d): self.m, self.d = m, d
    def box(self, b, a, c, mat, skip=''): self.m.box(b, (a[0] + self.d, a[1], a[2] + self.d), (c[0] + self.d, c[1], c[2] + self.d), mat, skip=skip)


def skyship():
    m = Ship('skyship', (6, 9, 12)); boat(m); balloon(m); T = 4.
    def idle(t):
        a = TAU * t / T; p = {'balloon': {'pos': (0, .7 * math.sin(a), 0), 'scale': (1 + .006 * math.sin(a), 1 + .008 * math.sin(a), 1)}, 'lamp1': {'rot': (5 * math.sin(a), 0, 3 * math.sin(a + 1))}, 'lamp2': {'rot': (5 * math.sin(a + .7), 0, 3 * math.sin(a + 2))}}
        p['flap'] = {'rot': (4 * math.sin(3 * a), 0, -14 - 11 * math.sin(2 * a) - 5 * math.sin(5 * a))}; p['flap2'] = {'rot': (4 * math.sin(3 * a + 1), 0, 14 + 10 * math.sin(2 * a + 1) + 5 * math.sin(4 * a))}; p['anchor'] = {'rot': (0, 0, 0)}
        for i in range(8): p[f'rope{i + 1}'] = {'rot': (.25 * math.sin(2 * a + i), 0, .35 * math.sin(a + i * 1.3)), 'scale': (1, 1 + .012 * math.sin(a), 1)}
        return p
    m.motion('idle', T, idle, 40); m.save(block_model=False); distant(m, 75, 30, ('anchor', 'charges', 'rack', 'helm', 'ties', 'wound', 'smoke')); return m


def gun():
    """The crossbow turret's head on a ring: it looks straight down through its own foot."""
    m = Ship('skyship_gun', (1, 2, 2)); Y = 9; yaw = m.bone('yaw', None, (8, 2, 8))
    for a, c, off in (((1, 0, 1), (15, 2, 3.5), ''), ((1, 0, 12.5), (15, 2, 15), ''), ((1, 0, 3.5), (3.5, 2, 12.5), 'ns'), ((12.5, 0, 3.5), (15, 2, 12.5), 'ns')): m.box(yaw, a, c, 'iron', skip=off)
    for x in (2.6, 11.4): m.box(yaw, (x, 2, 5), (x + 2, 12, 11), 'iron', skip='d'); m.box(yaw, (x - .5 if x < 8 else x + 2, 8.5, 7), (x if x < 8 else x + 2.5, 11.5, 9), 'copper')
    pitch = m.bone('pitch', yaw, (8, 10, 8)); bow = m.bone('bow', pitch, (8, 7, 9))
    m.box(bow, (6, 4, -9), (10, 8, 14), 'limb', faces={'up': 'groove'}); m.box(bow, (5, 2, 14), (11, 9, 18), 'planks'); m.box(bow, (7, -1, 11), (9, 4, 13), 'limb', skip='u'); m.box(bow, (4.5, 3, -9), (11.5, 9, -4), 'iron')
    NOCK, LOOSE, LEN, tip = (8, 9, 7), (8, 9, -3), 16, {}
    for s in (-1, 1):
        x = 8 + 3.5 * s
        for w, back, deep, mat in ((3.5, 0, 4, 'bowwood'), (3.5, 1.5, 4, 'bowwood'), (3, 3.5, 4, 'copper')): x1 = x + w * s; m.box(bow, (min(x, x1), 4, -8.5 + back), (max(x, x1), 8, -8.5 + back + deep), mat); x = x1
        m.box(bow, (min(x - .5 * s, x - 1.5 * s), 8, -2.5), (max(x - .5 * s, x - 1.5 * s), 10, -1), 'iron', skip='d'); tip[s] = (x - s, 9, -1.8)
    def along(d, s): l = math.hypot(*d); u = mul(d, -s / l); return (0, math.degrees(math.asin(clamp(-u[2], -1, 1))), math.degrees(math.atan2(u[1], u[0]))), l / LEN
    for s in (-1, 1): x, y, z = tip[s]; m.box(m.bone(f'string{(s + 3) // 2}', bow, tip[s]), (min(x, x - LEN * s), y - .5, z - .5), (max(x, x - LEN * s), y + .5, z + .5), 'string')
    a = m.bone('bolt1', bow, (8, Y, -4)); m.box(a, (7, Y - 1, -11), (9, Y + 1, 7), 'shaft', skip='n'); m.card(a, ('....44', '..4444', '555555', '444444', '..3333', '....22'), (7.4, Y - 3, -17), 'x', 1.2, 'iron'); m.card(a, ('..4..4..', '.44..43.', '444..433', '444..433'), (4, Y - .6, -15), 'y', 1.2, 'iron')
    for p, q in (((5, Y - .5), (7, Y + .5)), ((9, Y - .5), (11, Y + .5)), ((7.5, Y + 1), (8.5, Y + 3))): m.box(a, (*p, 2), (*q, 7), 'fletch')
    for x in (4.9, 10.1): m.box(bow, (x, 4, 5.2), (x + 1, 12, 10.8), 'limb', skip='u')
    m.box(bow, (3, 12, 4), (13, 17, 12), 'planks', faces={'up': 'void'})
    for i, (x, z) in enumerate(((5.5, 6), (10.5, 6), (5.5, 10), (10.5, 10))): q = m.bone(f'bolt{i + 2}', bow, (x, 17, z)); m.box(q, (x - .5, 16, z - .5), (x + .5, 22, z + .5), 'shaft', skip='d'); m.box(q, (x - 1.5, 18, z - .6), (x + 1.5, 21, z + .6), 'fletch')
    for i in range(5): m.bone(f'tube{i + 1}', bow, (8, Y, -10))
    def string(p, k):
        for s in (-1, 1): r, l = along(sub(mix(LOOSE, NOCK, k), tip[s]), s); p[f'string{(s + 3) // 2}'] = {'rot': r, 'scale': (l, 1, 1)}
    seq = (0, .07, .14, .21, .28)
    def fire(t):
        p, n = {}, max(i for i, t0 in enumerate(seq) if t0 <= t); s = t - seq[n]; kick = sum(track(t - t0, (0, 0), (.02, 1, rise), (.16, 0)) for t0 in seq if t > t0)
        if s < .025: p['bolt1'] = {'pos': (0, 0, -22 * s / .025)}
        else: k = clamp((s - .035) / .03) if n < 4 else clamp((t - .4) / .08); p['bolt1'] = {'pos': (0, 0, 6 * (1 - k)), 'scale': (1, 1, 1) if k > 0 else (OFF,) * 3}
        for i in range(4): p[f'bolt{i + 2}'] = {'pos': (0, -5 * (clamp((t - seq[i] - .02) / .04) - ease((t - .4 - .01 * i) / .07)), 0)}
        string(p, track(s, (0, 1), (.012, 0), (.03, 0), (.062, 1)) if n < 4 else track(s, (0, 1), (.012, 0), (.06, 0), (.13, 1))); p['bow'] = {'pos': (0, 0, 1.2 * kick), 'rot': (1.4 * kick, 0, 0)}; return p
    def idle(t): p = {}; string(p, 1); p['bow'] = {'rot': (.4 * math.sin(TAU * t / 3), 0, 0)}; return p
    m.motion('fire', .5, fire, 100, loop=False, shots=list(seq)); m.motion('idle', 3., idle, 12); m.save(block_model=False)


def build(): skyship(); gun(); SHIP.write()
