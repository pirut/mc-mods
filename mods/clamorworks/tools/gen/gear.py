"""Art for weapons, plug-ins, vehicles and the newer turrets (docs/art/gear.md): farm and workshop tools turned into weapons.

Same pixels and boxes as skarn.py; its own texture pages are gear_NN. Held weapons are vanilla item models, everything else is
a cw_model. Front is north (-z), one pixel is one sixteenth of a block.
"""
import math
from PIL import Image
from cwlib import rgb, save_tex, write_json
from skarn import GLOWING, GRIT, OFF, Art, MATS, RAMPS, crop, mix, stand, Sheets, TAU, add, clamp, colour, ease, edges, facing, fall, line, m_void, mm, mv, ring_out, rise, rot, sub, toned, track

RAMPS.update({
    'fuel': ['5e2208', 'a5460f', 'd9741c', 'f2a238', 'ffd070', 'fff2c0'], 'honey': ['6b3506', 'a9600c', 'dd8f1a', 'f7bd45', 'ffe48f'], 'diamond': ['0e4a50', '1f7a78', '2fb5ab', '5de0d3', 'b5fff4'],
    'leaf': ['12321d', '1f6b34', '37a84f', '7fe08a', 'd2ffd2'], 'wool': ['8f8a82', 'bdb8ae', 'dedad0', 'f6f4ee'], 'sky': ['2c5a98', '5a9ee0', '9fd4ff', 'e8f7ff'],
    'sun': ['0f1f45', '1a3c80', '2f66c4', '6aa0ec', 'bcdcff'], 'white': ['bdbdbd', 'dadada', 'f0f0f0', 'ffffff'], 'tyre': ['121114', '1e1c1d', '2b292a', '3a3738', '524d4d'],
    'volt': ['b06a10', 'f2b01e', 'ffe25a', 'fffbd0'], 'leather': ['3a1c12', '5f3220', '8a4d30', 'b07048'],
})


def m_fuel(w, h, v):
    """Thick orange oil in a glass flask."""
    return [[f'glass:{4 if x == 0 or y == 0 else 2}' if min(x, y, w - 1 - x, h - 1 - y) == 0 else f'fuel:{4 if x == 1 and y < h - 2 else 3 if x + y < (w + h) * .5 else 2 if (x + y * 2) % 5 else 1}' for x in range(w)] for y in range(h)]


def m_level(w, h, v): return [[f'white:{3 if y == 0 or x % 6 == 1 else 2 if (x + y) % 5 else 1}' for x in range(w)] for y in range(h)]       # oil seen through a slot; the game tints it
def m_tread(w, h, v): return [[f'tyre:{4 if y == 0 else 0 if y == h - 1 else 3 if x in (0, w - 1) else 1 if x % 4 == 0 else 2}' for x in range(w)] for y in range(h)]
def m_tyre(w, h, v): return toned('tyre', [[3 if (x + (y // 2)) % 3 == 0 else 1 if y % 2 else 2 for x in range(w)] for y in range(h)])
def m_tin(w, h, v): return toned('iron', edges([[3 if (x * 3 + y) % 7 else 4 for x in range(w)] for y in range(h)], frame=True))
def m_leather(w, h, v): return toned('leather', edges([[2 if (x + y * 2) % 5 else 1 for x in range(w)] for y in range(h)], frame=True))
def m_spring(w, h, v): return [[f'copper:{(4, 3, 1)[(y + x // 3) % 3]}' for x in range(w)] for y in range(h)]


def m_grille(w, h, v): return [['iron:3' if x in (0, w - 1) or y in (0, h - 1) else 'void:0' if x % 2 else 'iron:2' for x in range(w)] for y in range(h)]


def m_door(w, h, v):
    """A plank door with iron hinges and a ring."""
    g = [[f'planks:{1 if x % 4 == 3 else 4 if x % 4 == 0 else 3}' for x in range(w)] for y in range(h)]
    for y in range(h):
        for x in range(w):
            if min(x, w - 1 - x) == 0 or y == 0: g[y][x] = 'planks:1'
            if y in (3, h - 4) and x < w - 2: g[y][x] = 'iron:1' if x else 'iron:3'
    if w > 6 and h > 6: g[h // 2][w - 3] = 'iron:4'; g[h // 2 + 1][w - 3] = 'iron:2'
    return g


MATS.update({k: (f,) * 3 for k, f in (('fuel', m_fuel), ('level', m_level), ('tread', m_tread), ('tyre', m_tyre), ('tin', m_tin), ('leather', m_leather), ('spring', m_spring), ('grille', m_grille), ('door', m_door))})

INKS = {'w': 'iron:5', 'W': 'iron:3', 'd': 'iron:1', 'b': 'planks:5', 'B': 'planks:3', 'o': 'lamp:1', 'r': 'lamp:2', 'y': 'lamp:3', 'Y': 'lamp:4', 's': 'stone:4', 'S': 'stone:2', 'p': 'wool:3', 'n': 'copper:4', 'k': 'void:0', 'e': 'copper:5', 'E': 'copper:3', 'c': 'sky:2'}
SHELL = ('......www.', '.....wWWW.', '.....wWWd.', '....wWWWd.', '....nnnn..', '...yWWd...', '..y.......', '.s..ss....', 'sSSkSSsk..', 'SSSkkSSSS.')
EAR = ('.eeee....c', 'eE..Ee.c.c', 'e.ee.e.c.c', 'e.Ee.e.c.c', 'e..E.e.c.c', 'E..ee..c.c', '.E.e...c.c', '..E.e..c.c', '..E.e....c', '...EE.....')


def m_basalt(w, h, v): return toned('ash', edges([[max(0, k - 1) for k in row] for row in crop(GRIT, w, h, v)], frame=True))
def m_echo(w, h, v): return [[f'teal:{max(0, min(4, (3 if x == 0 else 1 if x == w - 1 else 2) + ((x + y + v * 3) % 6 == 0) + (y < 2) - (y > h - 3)))}' for x in range(w)] for y in range(h)]       # an echo crystal
def m_folds(w, h, v): return [[f'leather:{max(0, 3 - y % 3 - (x == w - 1))}' for x in range(w)] for y in range(h)]


def m_tube(w, h, v): return [[f'deep:{1 if 0 < x < w - 1 else 3}' if (y + 1) % 3 else 'deep:4' for x in range(w)] for y in range(h)]       # an empty glass with marks on it


MATS.update({'tube': (m_tube,) * 3, 'basalt': (m_basalt,) * 3, 'echo': (m_echo,) * 3, 'folds': (m_folds,) * 3}); GLOWING.add('echo')


class Gear(Art):
    sheets = Sheets('gear', side=16)

    def sign(self, bone, at, rows):
        """A 12 px picture plate in a copper frame on a north wall; at: its low corner (x, y, z of the front)."""
        px = [['copper:' + ('4' if min(x, y) <= min(11 - x, 11 - y) else '1') if min(x, y, 11 - x, 11 - y) == 0 else 'deep:0' if x == 1 or y == 1 else 'deep:1' for x in range(12)] for y in range(12)]
        for y, row in enumerate(rows):
            for x, c in enumerate(row):
                if c != '.': px[y + 1][x + 1] = INKS[c]
        b = add(at, (12, 12, 1)); self._paint(bone, 'north', at, b, px); self.box(bone, at, b, 'copper', skip='ns')

    def drum_x(self, bone, c, r, x0, x1, tread='tyre', face=None, skip=''):
        """A wheel: a stepped octagon round the x axis. face: tone rows 2r x 2r drawn on both sides."""
        y, z = c; k = max(1, round(r * .35)); n = round(2 * r)
        for a, b, off in (((-r, -r + k), (r, r - k), ''), ((-r + k, r - k), (r - k, r), 'd'), ((-r + k, -r), (r - k, -r + k), 'u')):
            lo, hi = (x0, y + a[1], z + a[0]), (x1, y + b[1], z + b[0]); self.box(bone, lo, hi, tread, skip=off + 'we' + skip)
            if face:
                i0, j0, w, h = round(a[0] + r), round(r - b[1]), round(b[0] - a[0]), round(b[1] - a[1]); part = [row[i0:i0 + w] for row in face[j0:j0 + h]]
                self._paint(bone, 'west', lo, hi, part); self._paint(bone, 'east', lo, hi, part)

    def flame(self, bone, at, n=5):
        """A tongue of fire licking out along -z from `at`: two crossed cut-outs and a bright heart."""
        x, y, z = at; rows = ('.....22..', '...222222', '.22334433', '2233444443'[:9], '.22334433', '...222222', '.....22..'); rows = rows if n > 5 else ('...2..', '.22332', '233443', '.22332', '...2..')
        H, W = len(rows), len(rows[0]); self.card(bone, rows, (x - .05, y - H / 2, z - W), 'x', .1, 'lamp', g=1); self.card(bone, [''.join(r[i] for r in rows) for i in range(W)], (x - H / 2, y - .05, z - W), 'y', .1, 'lamp', g=1)


def face_wheel(n, hub='iron', spokes=True):
    """A wheel from its side: dark tyre, rim, four spokes, hub (the same after a quarter turn)."""
    R = n / 2; out = []
    for j in range(n):
        row = []
        for i in range(n):
            x, y = i + .5 - R, j + .5 - R; r = math.hypot(x, y)
            row.append(f'tyre:{3 if r > R - 1 and x + y < 0 else 1}' if r > R - 2 else f'{hub}:{4 if x + y < 0 else 2}' if r > R - 3 or r < 2 else f'{hub}:3' if spokes and min(abs(x), abs(y)) < 1 else 'tyre:0')
        out.append(row)
    return out


# ------------------------------------------------------------------ held weapons
def to_xyz(m):
    """Angles of vanilla's display rotation (Rx * Ry * Rz) for a matrix."""
    y = math.asin(clamp(m[0][2], -1, 1)); x, z = (math.atan2(-m[1][2], m[2][2]), math.atan2(-m[0][1], m[0][0])) if abs(math.cos(y)) > 1e-5 else (math.atan2(m[2][1], m[1][1]), 0)
    return [round(math.degrees(k), 2) for k in (x, y, z)]


def held(m, tilt=32, turn=(12, -24), first=((0, 2.5, -2), .68), third=((0, 3, 1), .85)):
    """Writes the item model of a weapon that points along -z. In the inventory: seen from its left side, mouth to the upper left, filling the slot."""
    els, texs = m._elements(m.bones); c, s = math.cos(math.radians(tilt)), math.sin(math.radians(tilt))
    M = mm(rot((turn[0], 0, 0)), mm(rot((0, turn[1], 0)), ((0, s, c), (0, c, -s), (-1, 0, 0))))
    pts = [mv(M, sub((x, y, z), (8, 8, 8))) for e in els for x in (e['from'][0], e['to'][0]) for y in (e['from'][1], e['to'][1]) for z in (e['from'][2], e['to'][2])]
    lo, hi = [[fn(p[i] for p in pts) for i in (0, 1)] for fn in (min, max)]; k = 15.2 / max(hi[0] - lo[0], hi[1] - lo[1])
    F, kf = mm(rot((0, 180, 0)), M), k * 1.1; back = min(p[2] for p in pts)      # a frame is looked at from -z, and its wall is at z = 0
    show = lambda r, t, sc: {'rotation': r, 'translation': [round(q, 2) for q in t], 'scale': [round(sc, 3)] * 3}; (ft, fs), (tt, ts) = first, third
    write_json(f'models/item/{m.id}.json', {'gui_light': 'side', 'textures': {'particle': next(iter(texs.values())), **texs}, 'elements': els, 'display': {
        'gui': show(to_xyz(M), (-k * (lo[0] + hi[0]) / 2, -k * (lo[1] + hi[1]) / 2, 0), k), 'firstperson_righthand': show([0, 2, 0], ft, fs), 'firstperson_lefthand': show([0, 2, 0], ft, fs),
        'thirdperson_righthand': show([72, 0, 0], tt, ts), 'thirdperson_lefthand': show([72, 0, 0], tt, ts), 'ground': show([0, 0, 0], (0, 2, 0), .5), 'fixed': show(to_xyz(F), (kf * (lo[0] + hi[0]) / 2, -kf * (lo[1] + hi[1]) / 2, kf * back), kf), 'head': show([0, 0, 0], (0, 12, 0), 1)}}, compact=True)


def rifle(m, b, o=(0, 0, 0), short=False):
    """The repeater: crossbow stock, iron barrel, the bolt turret's magazine on top, a crank. Mouth at [8,10,-8] + o."""
    x, y, z = o; B = lambda a, c, t, **k: m.box(b, add(a, o), add(c, o), t, **k)
    B((7, 9, -6), (9, 11, 4), 'iron', skip='ns'); B((6, 8, -8), (10, 12, -5), 'dark', faces={'north': 'bore'}); B((7, 12, -7), (9, 13, -6), 'iron', skip='d')                # barrel, mouth, sight
    B((6, 7, -2), (10, 9, 5), 'limb'); B((6, 7, 5), (10, 12, 12), 'iron')                                             # fore stock, lock
    B((5, 12, 4), (11, 17, 10), 'planks', faces={'up': 'void'})
    for i, j in ((6, 5), (9, 5), (6, 8), (9, 8)): B((i, 16, j), (i + 1, 18, j + 1), 'fletch', skip='d')
    B((4, 8, 7), (6, 10, 9), 'copper', skip='e'); B((4, 5, 7), (5, 8, 9), 'copper', skip='u'); B((2, 5, 7), (4, 7, 9), 'limb', skip='e')      # the crank, on the side the player sees
    if short: B((7, 7, 12), (9, 11, 16), 'limb', skip='n'); return
    B((7, 2, 9), (9, 7, 12), 'limb', skip='u'); B((6, 6, 12), (10, 11, 15), 'planks'); B((6, 4, 15), (10, 11, 18), 'planks')


def weapons():
    m = Gear('repeater_rifle'); rifle(m, m.bone('b')); held(m)
    m = Gear('scatter_gun'); b = m.bone('b')
    for x in (5, 8): m.box(b, (x, 8, -4), (x + 3, 11, 8), 'iron', skip='ns')
    for x in (4, 8): m.box(b, (x, 7, -6), (x + 4, 12, -3), 'dark', faces={'north': 'bore'})                          # two flared mouths
    m.box(b, (5, 6, -1), (11, 8, 5), 'planks'); m.box(b, (5, 6, 8), (11, 12, 12), 'copper')
    for x in (6, 9): m.box(b, (x, 12, 8), (x + 1, 14, 10), 'dark', skip='d'); m.box(b, (x, 13, 10), (x + 1, 14, 12), 'iron', skip='n')      # two cocked hammers
    m.box(b, (7, 2, 9), (9, 6, 12), 'limb', skip='u'); m.box(b, (6, 5, 12), (10, 11, 15), 'limb'); m.box(b, (6, 3, 15), (10, 11, 18), 'limb'); held(m)
    m = Gear('blast_launcher'); b = m.bone('b')
    m.box(b, (3, 5, -6), (13, 15, -3), 'dark', marks={'north': [(2, 2, ['000000'] * 6)]}); m._paint(b, 'north', (5, 7, -6.02), (11, 13, -6), m_void(6, 6, 0))
    m.box(b, (4, 6, -3), (12, 14, 1), 'iron', skip='ns'); m.box(b, (4, 6, 1), (12, 9, 9), 'iron', skip='ns', faces={'up': 'void'})       # a square tube, open on top behind the mouth
    for x in (4, 11): m.box(b, (x, 9, 1), (x + 1, 11, 9), 'iron', skip='ns')
    m.box(b, (5, 9, 2), (11, 14, 8), 'dark'); m.box(b, (4.9, 11, 1.9), (11.1, 12, 8.1), 'lamp', skip='ud'); m.box(b, (6, 14, 3), (10, 15, 7), 'copper', skip='d')      # the round in it
    m.box(b, (4, 6, 9), (12, 14, 12), 'copper'); m.box(b, (7, 2, 9), (9, 6, 12), 'limb', skip='u'); m.box(b, (7, 3, 0), (9, 6, 3), 'limb', skip='u'); m.box(b, (5, 6, 12), (11, 12, 18), 'planks'); held(m)
    m = Gear('flame_lance'); b = m.bone('b')
    m.box(b, (7, 9, -8), (9, 11, 8), 'copper', skip='ns'); m.box(b, (6, 8, -12), (10, 12, -8), 'iron', faces={'north': 'bore'}); m.box(b, (6, 8, -4), (10, 12, -2), 'iron')
    m.box(b, (7, 12, -12), (9, 13, -9), 'dark', skip='d'); m.box(b, (7, 13, -13), (9, 15, -11), 'lamp'); m.box(b, (7.5, 15, -12.5), (8.5, 17, -11.5), 'lamp', skip='d')                # the pilot flame
    m.box(b, (5, 1, -3), (11, 7, 3), 'fuel'); m.box(b, (7, 7, -1), (9, 9, 1), 'copper', skip='ud'); m.box(b, (6, 7, -2), (10, 8, 2), 'iron')                                    # the flask under it
    m.box(b, (6, 8, 7), (10, 12, 11), 'copper'); m.box(b, (7, 3, 8), (9, 8, 11), 'limb', skip='u'); m.box(b, (6, 7, 11), (10, 11, 16), 'limb'); held(m)


# ------------------------------------------------------------------ blocks
def flame_turret():
    """A pot of oil with a blowtorch on a swivel."""
    m = Gear('flame_turret', (1, 2, 1)); b = m.bone('base', baked=True)
    m.box(b, (0, 0, 0), (16, 3, 16), 'polished', skip='d'); m.box(b, (1, 3, 3), (15, 13, 15), 'copper', skip='ud', faces={'north': 'void'}); m.box(b, (0, 13, 0), (16, 16, 16), 'iron')
    for x in (1, 14): m.box(b, (x, 3, 1), (x + 1, 13, 3), 'copper', skip='uds')
    m.box(b, (2, 11, 1), (14, 13, 3), 'copper', skip='us')
    m.box(b, (5, 5, 0), (11, 11, 3), 'iron', skip='s', faces={'north': 'bore'}); m.box(b, (5, 5, 15), (11, 11, 16), 'iron', skip='n', faces={'south': 'bore'})
    m.box(b, (0, 5, 5), (1, 11, 11), 'iron', skip='e', faces={'west': 'bore'}); m.box(b, (15, 5, 5), (16, 11, 11), 'iron', skip='w', faces={'east': 'bore'})
    m.box(m.bone('window', None, (8, 3, 1)), (2, 3, 1.3), (14, 10.9, 2.9), 'level', skip='sd')
    yaw = m.bone('yaw', None, (8, 18, 8)); m.box(yaw, (3, 16, 3), (13, 18, 13), 'dark', skip='d')
    for x in (2, 12): m.box(yaw, (x, 16, 5), (x + 2, 28, 11), 'iron', skip='d')
    m.box(yaw, (6, 18, 11), (10, 20, 14), 'copper')
    pitch = m.bone('pitch', yaw, (8, 25, 8)); C = (8, 25)
    m.drum(pitch, C, 4, -1, 13, 'copper', skip='n', cut_=1); m.drum(pitch, C, 5, -4, -1, 'iron', cut_=2); m.box(pitch, (3, 20, -8), (13, 30, -4), 'dark', marks={'north': [(2, 2, ['000000'] * 6)]}); m._paint(pitch, 'north', (5, 22, -8.02), (11, 28, -8), m_void(6, 6, 0))
    m.box(pitch, (6, 29, 3), (10, 33, 9), 'fuel', skip='d'); m.box(pitch, (7, 33, 5), (9, 34, 7), 'copper', skip='d'); m.box(pitch, (6, 23, 13), (10, 27, 15), 'iron', skip='n')        # its own little flask, cap
    m.box(pitch, (7, 19, 13), (9, 25, 14), 'leather')      # hose
    pilot = m.bone('pilot', pitch, (8, 25, -7)); m.flame(pilot, (8, 25, -6)); m.bone('mouth', pitch, (8, 25, -8))
    fl = lambda t, T, n, a: 1 + a * (math.sin(TAU * n * t / T) + .5 * math.sin(TAU * (2 * n + 1) * t / T + 1))
    m.motion('idle', 2., lambda t: {'pilot': {'scale': (fl(t, 2, 5, .1), fl(t, 2, 6, .1), fl(t, 2, 4, .16))}}, 32)
    m.motion('fire', .4, lambda t: {'pilot': {'scale': (1.9 * fl(t, .4, 2, .1), 1.9 * fl(t, .4, 3, .1), 2.4 * fl(t, .4, 2, .12))}, 'pitch': {'pos': (.15 * math.sin(TAU * 4 * t / .4), 0, .4 + .25 * math.sin(TAU * 3 * t / .4))}}, 24)
    m.save(particle=b.planes[0][3]); facing(m.id); pilot.planes = []; m.save_item()


def ring_boxes(m, b, lo, hi, t, y0, y1, mat, skip=''):
    """A square frame seen from above: outer corners lo..hi (x and z), t wide."""
    m.box(b, (lo, y0, lo), (hi, y1, lo + t), mat, skip=skip); m.box(b, (lo, y0, hi - t), (hi, y1, hi), mat, skip=skip)
    for a, c in ((lo, lo + t), (hi - t, hi)): m.box(b, (a, y0, lo + t), (c, y1, hi - t), mat, skip=skip + 'ns')


def shell(m, b, x, y, z, h=12):
    """A tall pointed shell standing up."""
    m.box(b, (x, y, z), (x + 4, y + 2, z + 4), 'copper', skip='d'); m.box(b, (x, y + 2, z), (x + 4, y + h - 3, z + 4), 'iron', skip='d'); m.box(b, (x + 1, y + h - 3, z + 1), (x + 3, y + h, z + 3), 'dark', skip='d')


def long_gun():
    """A mortar far too big for its stone ring."""
    m = Gear('long_gun', (3, 3, 3)); b = m.bone('base', baked=True)
    m.box(b, (-16, 0, -16), (32, 3, 32), 'polished', skip='d'); ring_boxes(m, b, -15, 31, 4, 3, 11, 'bricks', 'ud'); ring_boxes(m, b, -15, 31, 5, 11, 14, 'iron')      # a wall round a pit: the breech swings down into it
    m.box(b, (3, 4, -16), (13, 11, -15), 'grille', skip='sd'); m.box(b, (2, 3, -16), (14, 4, -15), 'copper', skip='sd'); m.sign(b, (16, 3, -16), SHELL)
    for x, z in ((27, 27), (22, 27), (27, 22)): shell(m, b, x, 14, z, 12)
    yaw = m.bone('yaw', None, (8, 14, 8)); m.box(yaw, (-5, 3, -5), (21, 5, 21), 'dark', skip='d')
    for x in (-6, 16): m.box(yaw, (x, 5, -3), (x + 6, 23, 19), 'bricks', skip='d'); m.box(yaw, (x, 23, 1), (x + 6, 32, 15), 'polished', skip='d')
    for x, s in ((-8, 'e'), (22, 'w')): m.box(yaw, (x, 23, 5), (x + 2, 29, 11), 'copper', skip=s)
    lamp = m.bone('lamp', yaw, (21, 31, 0)); m.box(lamp, (18, 23, -1), (20, 25, 1), 'lamp', skip='ds'); m.box(yaw, (17, 23, 0), (21, 26, 1), 'dark', skip='s')
    pitch = m.bone('pitch', yaw, (8, 26, 8)); m.box(pitch, (0, 18, 1), (16, 34, 15), 'iron', faces={'north': 'dark', 'south': 'dark'})
    barrel = m.bone('barrel', pitch, (8, 26, 8)); m.box(barrel, (1, 19, 12), (15, 33, 16), 'dark'); m.box(barrel, (2, 20, -12), (14, 32, 12), 'dark', skip='ns'); m.box(barrel, (3, 21, -24), (13, 31, -12), 'dark', skip='ns')
    for z in (-12, -2): m.box(barrel, (1, 19, z), (15, 33, z + 3), 'copper')
    m.box(barrel, (1, 19, -30), (15, 33, -24), 'dark'); m._paint(barrel, 'north', (4, 22, -30.02), (12, 30, -30), m_void(8, 8, 0))
    br = m.bone('breech', pitch, (2, 26, 16)); m.box(br, (2, 20, 16), (14, 32, 19), 'iron'); m.box(br, (7, 21, 19), (9, 31, 20), 'copper', skip='n'); m.box(br, (3, 25, 19), (13, 27, 20.02), 'copper', skip='n')
    m.bone('mouth', barrel, (8, 26, -30))
    def fire(t):
        z = track(t, (0, 0), (.08, 6, rise), (.2, 5.6), (.8, 0)); o = track(t, (0, 0), (.85, 0), (1.05, -100), (1.3, -100), (1.5, 2), (1.6, 0)); return {'barrel': {'pos': (0, 0, z)}, 'breech': {'rot': (0, o, 0), 'pos': (0, 0, z)}, 'pitch': {'rot': (ring_out(t, 0, 2.5, 5, 7), 0, 0)}}
    m.motion('fire', 1.6, fire, 64, loop=False); m.save(particle=b.planes[6][3]); facing(m.id); m.save_item()


def listening_post():
    """A giant ear trumpet on a watch hut."""
    m = Gear('listening_post', (3, 4, 3)); b = m.bone('base', baked=True)
    m.box(b, (-16, 0, -16), (32, 3, 32), 'polished', skip='d'); m.box(b, (-13, 3, -13), (29, 22, 29), 'bricks', skip='ud'); m.box(b, (-16, 22, -16), (32, 26, 32), 'polished')
    for x in (-15, 27):
        for z in (-15, 27): m.box(b, (x, 3, z), (x + 4, 22, z + 4), 'posts', skip='ud')
    m.box(b, (3, 3, -14), (13, 19, -13), 'door', skip='sd'); m.box(b, (2, 19, -15), (14, 21, -13), 'planks', skip='s'); m.sign(b, (15, 7, -15), EAR); m.box(b, (-9, 8, -14), (1, 18, -13), 'planks', skip='s')
    w = m.bone('window', None, (-4, 13, -14)); m.box(w, (-8, 9, -14.1), (0, 17, -14), 'lamp', skip='sweud'); m.box(w, (-5, 9, -14.4), (-3, 17, -14), 'planks', skip='s'); m.box(w, (7, 19, -17), (9, 22, -15), 'lamp', skip='us')
    yaw = m.bone('yaw', None, (8, 28, 8)); m.box(yaw, (0, 26, 0), (16, 29, 16), 'dark', skip='d'); m.box(yaw, (-4, 29, 5), (20, 32, 11), 'iron')
    for x in (-4, 17): m.box(yaw, (x, 32, 5), (x + 3, 47, 11), 'iron', skip='d')
    horn = m.bone('horn', yaw, (8, 44, 8), (16, 0, 0)); Y = 44
    for r, z0, z1 in ((3, 14, 20), (5, 9, 14), (7, 4, 9)): m.box(horn, (8 - r, Y - r, z0), (8 + r, Y + r, z1), 'copper', faces={'north': 'void'})
    for r, z0, z1, i in ((9, 0, 4, 7), (12, -5, 0, 9), (14, -10, -5, 12), (15, -14, -10, 13)):       # hollow from here on, so you look into it
        for lo, hi in (((-r, i), (r, r)), ((-r, -r), (r, -i)), ((-r, -i), (-i, i)), ((i, -i), (r, i))): m.box(horn, (8 + lo[0], Y + lo[1], z0), (8 + hi[0], Y + hi[1], z1), 'copper', skip='' if lo[1] in (i, -r) else 'ud')
    m.box(horn, (6, Y - 2, 1), (10, Y + 2, 4), 'gold', skip='s'); m.box(horn, (-1, Y - 2, 6), (17, Y + 2, 10), 'iron')
    m.motion('work', 8., lambda t: {'yaw': {'rot': (0, 360 * t / 8, 0)}, 'horn': {'rot': (6 * math.sin(TAU * t / 4), 0, 0)}}, 32)
    m.motion('idle', 4., lambda t: {'horn': {'rot': (1.5 * math.sin(TAU * t / 4), 0, 0)}}, 12)
    m.save(particle=b.planes[6][3]); facing(m.id); m.save_item()


# ------------------------------------------------------------------ vehicles
def lamps(m, parent, at, w=4):
    """Two headlamps: copper cups on the parent, glowing panes on bone `lamps`. at: low corners of the panes (x, y, z)."""
    l = m.bone('lamps', parent, at[0])
    for x, y, z in at: m.box(parent, (x - 1, y - 1, z), (x + w + 1, y + w + 1, z + 2), 'copper', skip='s'); m.box(l, (x, y, z - .1), (x + w, y + w, z), 'lamp', skip='sweud')


def buggy():
    """A mine cart's tub on four big wheels, with a bench, a wheel to steer and a chest strapped on."""
    m = Gear('buggy', (2, 2, 3)); b = m.bone('body')
    m.box(b, (-2, 5, -13), (18, 7, 26), 'dark'); m.box(b, (-2, 7, -13), (18, 14, -11), 'iron', skip='d', marks={'north': [(6, 2, ['00000000', '55555555', '00000000', '55555555'])]})
    for x in (-2, 16): m.box(b, (x, 7, -11), (x + 2, 13, 26), 'iron', skip='dns')
    m.box(b, (0, 7, 24), (16, 13, 26), 'iron', skip='d'); m.box(b, (-3, 14, -14), (19, 16, -11), 'iron')
    for s in (-1, 1):       # mudguards
        x0, x1 = sorted((8 + s * 9, 8 + s * 16))
        for z in (-12, 14): m.box(b, (x0, 13, z), (x1, 15, z + 14), 'limb')
    m.box(b, (0, 7, 8), (16, 10, 14), 'planks', skip='d'); m.box(b, (0, 10, 13), (16, 19, 15), 'planks', skip='d')      # the bench
    for x in (-2, 16): m.box(b, (x, 13, 15), (x + 2, 24, 17), 'iron', skip='du')
    m.box(b, (-2, 24, 15), (18, 26, 17), 'iron', skip='')
    m.box(b, (1, 7, 18), (15, 14, 29), 'planks', skip='d'); m.box(b, (1, 14, 18), (15, 18, 29), 'limb', skip='d'); m.box(b, (7, 12, 29), (9, 16, 30), 'iron', skip='n')
    for x in (3, 11): m.box(b, (x, 7, 17.5), (x + 2, 18.5, 29.5), 'leather', skip='d')
    m.box(b, (16.5, 9, 24), (19, 11.5, 30), 'copper', faces={'south': 'bore'}); m.bone('exhaust', b, (18, 10, 30)); m.box(b, (1, 7, -6), (3, 14, -2), 'dark', skip='d')
    lamps(m, b, ((-1, 9, -15), (13, 9, -15)))
    st = m.bone('steering', b, (2, 15, 1), (-25, 0, 0)); m.card(st, ('.2222.', '2....2', '2.33.2', '233332', '2.33.2', '.2222.'), (-1, 12, .5), 'z', 1, 'planks'); m.box(st, (1, 14, 1), (3, 16, 3), 'iron', skip='n'); m.box(b, (1.5, 11, -3), (2.5, 15, 1), 'iron')
    wheel = face_wheel(12)
    for n, x, z in (('fl', -5, -5), ('fr', 21, -5), ('bl', -5, 21), ('br', 21, 21)):
        p = m.bone('turn_' + n[1], None, (x, 6, z)).name if n[0] == 'f' else None; w = m.bone('wheel_' + n, p, (x, 6, z)); m.drum_x(w, (6, z), 6, x - 2.5, x + 2.5, 'tyre', wheel)
    gy = m.bone('gun_yaw', b, (8, 26, 16)); m.box(gy, (6, 26, 14), (10, 27, 18), 'dark', skip='d')
    for x in (4, 11): m.box(gy, (x, 28, 15), (x + 1, 33, 17), 'iron', skip='d')
    m.box(gy, (4, 27, 15), (12, 28, 17), 'iron'); gp = m.bone('gun_pitch', gy, (8, 31, 16)); rifle(m, gp, (0, 21, 6), short=True); m.bone('gun_mouth', gp, (8, 31, -2))
    m.motion('idle', .4, lambda t: {'body': {'pos': (0, .25 - .25 * math.cos(TAU * t / .4), 0), 'rot': (0, 0, .3 * math.sin(TAU * t / .4))}}, 8); m.save(block_model=False)


def crawler():
    """A bunker on tracks behind a stepped plough, a fat cannon on top."""
    m = Gear('crawler', (3, 3, 4)); h = m.bone('hull')
    m.box(h, (-6, 5, -13), (22, 19, 34), 'dark', skip='u'); m.box(h, (-14, 19, -15), (30, 26, 36), 'bricks', faces={'up': 'polished', 'down': 'dark'}); m.box(h, (-15, 22, -16), (31, 24, -15), 'iron', skip='s')
    for y, z, x0 in ((2, -20, -14), (8, -19, -13), (14, -18, -12)): m.box(h, (x0, y, z), (16, y + 6, z + 3), 'iron')        # the plough, three steps
    for x in (-10, -2, 6, 12): m.box(h, (x, 0, -21), (x + 3, 5, -20), 'dark', skip='s')
    m.box(h, (-4, 9, -17), (14, 13, -13), 'dark', skip='ns'); lamps(m, h, ((-12, 21, -18), (24, 21, -18)))
    for x in (-13, 19): m.box(h, (x, 26, 25), (x + 10, 32, 35), 'planks', skip='d'); m.box(h, (x, 32, 25), (x + 10, 35, 35), 'limb', skip='d'); m.box(h, (x + 4, 30, 24), (x + 6, 34, 25), 'iron', skip='s')
    m.box(h, (22, 19, 35), (26, 29, 38), 'copper', faces={'up': 'bore'}); m.bone('exhaust', h, (24, 28, 34))
    t = m.bone('turret', h, (8, 26, 10)); m.box(t, (-3, 26, -3), (19, 38, 7), 'bricks', skip='d', faces={'up': 'polished', 'south': 'polished'}); m.box(t, (-5, 26, 7), (0, 37, 22), 'bricks', skip='d', faces={'up': 'polished'}); m.box(t, (16, 26, 7), (21, 37, 22), 'bricks', skip='d', faces={'up': 'polished'})
    m.box(t, (0, 26, 22), (16, 34, 25), 'bricks', skip='d', faces={'up': 'polished'}); m.box(t, (0, 26, 7), (16, 26.1, 22), 'void', skip='dnswe'); m.box(t, (0, 38, 3), (16, 39, 7), 'iron', skip='d')
    c = m.bone('cannon', t, (8, 32, 2)); m.box(c, (1, 27, -6), (15, 37, -3), 'iron'); br = m.bone('barrel', c, (8, 32, -4)); m.box(br, (4, 28, -19), (12, 36, -6), 'dark', skip='ns'); m.box(br, (3, 27, -14), (13, 37, -12), 'copper')
    m.box(br, (3, 27, -24), (13, 37, -20), 'dark'); m._paint(br, 'north', (5, 29, -24.02), (11, 35, -24), m_void(6, 6, 0)); m.bone('mouth', br, (8, 32, -24))
    s = m.bone('sprayer', h, (20, 14, -14)); m.box(s, (18, 12, -19), (22, 16, -13), 'copper'); m.box(s, (17, 11, -22), (23, 17, -19), 'iron', faces={'north': 'bore'}); m.box(s, (18, 16, -17), (22, 19, -14), 'fuel', skip='d'); m.bone('spray_mouth', s, (20, 14, -22))
    m.motion('fire', .7, lambda q: {'barrel': {'pos': (0, 0, track(q, (0, 0), (.05, 6, rise), (.14, 5.6), (.6, 0), (.7, 0)))}, 'hull': {'rot': (track(q, (0, 0), (.07, 1.6, rise), (.3, -.5), (.5, 0)), 0, 0)}}, 28, loop=False); m.save(block_model=False)


def crawler_track():
    """One track: pads on a loop round two sprockets and three road wheels. It repeats after 8 px."""
    m = Gear('crawler_track', (1, 2, 4)); f = m.bone('frame'); N, R = 15, 8.; S = (N * 8 - TAU * R) / 2; z0, z1 = 8 - S / 2, 8 + S / 2; Y = 9.
    m.box(f, (-12, 6, round(z0)), (-8, 12, round(z1)), 'dark'); disc = face_wheel(12); small = face_wheel(8, 'copper', False)
    for i, (z, y, r) in enumerate(((z0, Y, 6), (-1, 6, 4), (8, 6, 4), (17, 6, 4), (z1, Y, 6))): z = round(z); m.drum_x(m.bone(f'wheel{i + 1}', None, (-10, y, z)), (y, z), r, *((-13.5, -6.5) if r == 6 else (-13.2, -6.8)), 'dark', disc if r == 6 else small)
    def at(s):       # along the loop: back along the ground, up round the tail, forward on top, down round the nose
        s %= N * 8; q = math.pi * R
        if s < S: return 1., z0 + s, 0.
        if s < S + q: a = (s - S) / R; return Y - R * math.cos(a), z1 + R * math.sin(a), -math.degrees(a)
        if s < 2 * S + q: return Y + R, z1 - (s - S - q), -180.
        a = (s - 2 * S - q) / R; return Y + R * math.cos(a), z0 - R * math.sin(a), -180 - math.degrees(a)
    for i in range(N): y, z, a = at(8 * i); m.box(m.bone(f'pad{i + 1}', None, (-10, y, z), (a, 0, 0)), (-14, y - 1, z - 3.5), (-6, y + 1, z + 3.5), 'tread')
    def roll(t):
        p = {f'wheel{i}': {'rot': (-90 * t, 0, 0)} for i in range(1, 6)}
        for i in range(N): (y0, a0, r0), (y1, a1, r1) = at(8 * i), at(8 * i + 8 * t); r1 -= 360 * (r1 > r0 + 1); p[f'pad{i + 1}'] = {'pos': (0, y1 - y0, a1 - a0), 'rot': (r1 - r0, 0, 0)}
        return p
    m.motion('roll', 1., roll, 12, loop=False); m.anims['roll']['loop'] = True; m.save(block_model=False)


def walker():
    """A watchtower's cabin. Its legs are a model of their own."""
    m = Gear('walker', (3, 3, 3)); c = m.bone('cabin')
    m.box(c, (-12, 0, -12), (28, 4, 28), 'polished', faces={'down': 'dark'}); m.box(c, (-11, 4, -11), (27, 6, 27), 'planks', skip='d')
    for x in (-13, 21):
        for z in (-13, 21): m.box(c, (x, -1, z), (x + 8, 8, z + 8), 'iron')        # hip sockets
    for x in (-12, 24):
        for z in (-12, 24): m.box(c, (x, 8, z), (x + 4, 33, z + 4), 'posts', skip='ud')
    for y in (12, 18): m.box(c, (-8, y, -11), (24, y + 2, -9), 'limb', skip='we'); [m.box(c, (x, y, -8), (x + 2, y + 2, 24), 'limb', skip='ns') for x in (-11, 25)]
    m.box(c, (-8, 18, 25), (-2, 20, 27), 'limb'); m.box(c, (-14, 33, -14), (30, 36, 30), 'polished'); m.box(c, (-10, 36, -10), (26, 39, 26), 'bricks', skip='d', faces={'up': 'polished'})
    m.box(c, (15, 6, 15), (25, 22, 25), 'copper', skip='d'); m.box(c, (14, 9, 14), (26, 11, 26), 'iron'); m.box(c, (16, 12, 14), (23, 18, 15), 'dark', skip='s', marks={'north': [(1, 1, ['00000'] * 4)]}); m.box(c, (18, 22, 18), (23, 43, 23), 'dark', faces={'up': 'void'}); m.box(c, (17, 41, 17), (24, 44, 24), 'iron', faces={'up': 'bore'}); m.bone('smoke', c, (20.5, 44, 20.5))
    lamps(m, c, ((-3, -4, -13), (15, -4, -13)))
    g = m.bone('gun_yaw', c, (8, 0, 8)); m.box(g, (4, -2, 4), (12, 0, 12), 'dark'); m.box(g, (6, -4, 6), (10, -2, 10), 'iron', skip='u'); p = m.bone('gun_pitch', g, (8, -5, 8)); m.box(p, (4, -8, 2), (12, -3, 13), 'iron'); m.box(p, (5, -12, 5), (11, -8, 11), 'planks', skip='u')
    for x in (4, 9): m.box(p, (x + .5, -6, -6), (x + 2.5, -4, 2), 'iron', skip='ns'); m.box(p, (x, -7, -8), (x + 3, -3, -5), 'dark', faces={'north': 'bore'})
    m.bone('gun_mouth', p, (8, -5, -8)); m.save(block_model=False)
    m = Gear('walker_leg', (1, 7, 1)); h = m.bone('hip', None, (8, 100, 8)); m.box(h, (3, 95, 3), (13, 105, 13), 'iron'); m.box(h, (2, 98, 6), (14, 102, 10), 'copper', skip='')
    t = m.bone('thigh', h, (8, 100, 8)); m.box(t, (4, 54, 4), (12, 98, 12), 'dark', skip='ud'); m.box(t, (3, 74, 3), (13, 78, 13), 'copper'); m.box(t, (6, 58, 12), (10, 90, 14), 'iron')
    s = m.bone('shin', t, (8, 52, 8)); m.box(s, (5, 4, 5), (11, 50, 11), 'dark', skip='ud'); m.box(s, (3, 46, 2), (13, 58, 13), 'copper'); m.box(s, (4, 24, 4), (12, 27, 12), 'copper')
    f = m.bone('foot', s, (8, 4, 8)); m.box(f, (2, 0, 2), (14, 3, 14), 'dark'); m.box(f, (4, 3, 4), (12, 6, 12), 'iron', skip='d'); m.save(block_model=False)


def tin_hopper():
    """A wind-up tin toy with a temper."""
    m = Gear('tin_hopper'); b = m.bone('body', None, (8, 4, 8))
    m.box(b, (4, 3, 5), (12, 8, 11), 'tin'); m.box(b, (5, 8, 6), (11, 9, 10), 'copper', skip='d')
    for x in (4, 9): m.box(b, (x, 4, 4), (x + 3, 7, 5), 'iron', skip='s', marks={'north': [(0, 0, ['555', '505', '555'])]})
    k = m.bone('key', b, (8, 5, 12)); m.box(k, (7.5, 4.5, 11), (8.5, 5.5, 13), 'copper', skip='n'); m.card(k, ('.44.44.', '4.343.4', '3.3.3.3', '.33.33.'), (4.5, 3, 13), 'z', 1, 'copper')
    for i, x in enumerate((5, 9)): l = m.bone(f'leg{i + 1}', None, (x + 1, 3, 8)); m.box(l, (x, 1, 7), (x + 2, 3, 9), 'spring', skip='ud'); m.box(l, (x - .5, 0, 5), (x + 2.5, 1, 9), 'dark')
    def hop(t):
        y = track(t, (0, 0), (.1, -1, ease), (.16, 1, rise), (.28, 5, rise), (.42, 0, fall), (.5, 0)); s = track(t, (0, 1), (.1, .5), (.16, 1.5), (.28, 1.1), (.4, 1.2), (.44, .7), (.5, 1)); up = max(0, y - 1)
        return {'body': {'pos': (0, max(y, -1), 0), 'rot': (track(t, (0, 0), (.1, -6), (.2, 10), (.34, -8), (.5, 0)), 0, 0)}, 'key': {'rot': (0, 0, 180 * t / .5)}, 'leg1': {'pos': (0, max(y, -1), 0), 'scale': (1, max(.4, s), 1)}, 'leg2': {'pos': (0, max(y, -1), 0), 'scale': (1, max(.4, s), 1)}}
    m.motion('hop', .5, hop, 20, loop=False); m.anims['hop']['loop'] = True; m.save(block_model=False)


# ------------------------------------------------------------------ flat icons
KEY = {'#': 'tyre:0', **{c: f'iron:{i}' for i, c in enumerate('012345')}, **{c: f'copper:{i}' for i, c in enumerate('abcdef')}, **{c: f'planks:{i}' for i, c in enumerate('mnopqr')}, **{c: f'lamp:{i}' for i, c in enumerate('uvwxy')},
       **{c: f'fuel:{i}' for i, c in enumerate('ABCDEF')}, **{c: f'glass:{i}' for i, c in enumerate('GHIJKL')}, **{c: f'diamond:{i}' for i, c in enumerate('()[]{')}, **{c: f'red:{i}' for i, c in enumerate('RST')},
       **{c: f'honey:{i}' for i, c in enumerate('hijkl')}, **{c: f'leaf:{i}' for i, c in enumerate('$%&*+')}, **{c: f'wool:{i}' for i, c in enumerate('WXYZ')}, **{c: f'sky:{i}' for i, c in enumerate('-=~^')},
       **{c: f'sun:{i}' for i, c in enumerate('MNOPQ')}, **{c: f'volt:{i}' for i, c in enumerate('/@?`')}, **{c: f'leather:{i + 1}' for i, c in enumerate('gst')}, **{c: f'stone:{i}' for i, c in enumerate('!<>:;,')}, 'z': 'deep:2', 'V': 'deep:4'}


class Icon:
    """A 16 x 16 drawing: rows of KEY letters, round bodies lit from the upper left, and an outline to finish."""
    def __init__(self): self.px = {}

    def rows(self, x, y, rows):
        for j, row in enumerate(rows):
            for i, c in enumerate(row):
                if c != '.': assert 0 <= x + i < 16 and 0 <= y + j < 16, (x + i, y + j, row); self.px[x + i, y + j] = KEY[c]
        return self

    def body(self, cx, y, parts):
        """Stacked rows [(half width, ramp), ...] round the axis cx: light at the left, dark at the right, bright and dark ends."""
        for j, (w, ramp) in enumerate(parts):
            top, n = len(RAMPS[ramp]) - 1, max(1, round(2 * w))
            for i in range(n): k = (i + .5) / n; self.px[round(cx - w) + i, y + j] = f'{ramp}:{round(clamp(.72 if k < .18 else 1 if k < .42 else .62 if k < .72 else .32) * top)}'
        return self

    def ball(self, cx, cy, r, ramp):
        top = len(RAMPS[ramp]) - 1
        for y in range(16):
            for x in range(16):
                dx, dy = x + .5 - cx, y + .5 - cy; d = math.hypot(dx, dy)
                if d <= r: k = math.hypot(dx + r * .35, dy + r * .35) / r; self.px[x, y] = f'{ramp}:{round(clamp(1.05 - k * .62, .15, 1) * top)}'
        return self

    def rim(self, tone='tyre:0', gap=()):
        """A dark line round everything that leaves room for it."""
        for x, y in list(self.px):
            for a, b in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                q = (x + a, y + b)
                if q not in self.px and 0 <= q[0] < 16 and 0 <= q[1] < 16 and q not in gap: self.px[q] = None
        for q in [q for q, c in self.px.items() if c is None]: self.px[q] = tone
        return self

    def save(self, id):
        img = Image.new('RGBA', (16, 16))
        for (x, y), c in self.px.items(): img.putpixel((x, y), rgb(colour(c, 0) if ':' in c else c))
        save_tex(id, img, 'item'); write_json(f'models/item/{id}.json', {'parent': 'item/generated', 'textures': {'layer0': f'clamorworks:item/{id}'}})


PLUGS = {
    'plug_cell': ('....5443....', '...#eddb#...', '...#?`?@#...', '...#?`?@#...', '.54#?`?@#31.', '.4.#?`?@#.1.', '.4.#?`?@#.1.', '.43#?`?@#21.', '...#?`?@#...', '...#eddb#...', '....2110....'),
    'plug_big_cell': ('.54.54.54.54', '.`?.`?.`?.`?', '.`?.`?.`?.`?', '{]]]]]]]]])(', '.`@.`@.`@.`@', '.`@.`@.`@.`@', '.`@.`@.`@.`@', '{]]]]]]]]])(', '.`@.`@.`@.`@', '.`@.`@.`@.`@', '.cb.cb.cb.cb'),
    'plug_sun': ('...544444443', '...5QP3PO3O1', '..5PP3PO3N1.', '..533333331.', '.5QP3PO3O1..', '.5PO3OO3N1..', '5333333331..', '4PO3ON3N1...', '4222222211..', '....31......', '....31......', '..4433311...'),
    'plug_shield': ('.^^^^~~~~~=.', '.^54444332=.', '.^54443332=.', '.^444ee322=.', '.^4eeeedd2=.', '.~4eeeddc2=.', '.~444dc222=.', '..~44dc22=..', '..~443322=..', '...~4322=...', '....~32=....', '.....~=.....'),
    'plug_runner': ('....ttts....', '....tssg....', '....tssg....', '....tssg....', '....tsssg...', '....tssssgg.', 'ff..tsssssss', '.ae.gsssssgg', 'ff..gggggggg', '.ae.33333322', 'ff..........'),
    'plug_spring': ('ttttttttss..', 'tssssssssssg', 'gggggggggggg', '433333333222', '..ffeeddcb..', '.......aab..', '..ffeeddcb..', '..ba........', '..ffeeddcb..', '.......aab..', '..ffeeddcb..', '.4333333322.'),
    'plug_night': ('............', '............', '............', 's.544..544.g', 's5++*35++*3g', 'g5+*&35+*&3g', 'g4*&%34*&%2g', 'g4&&%24&&%2g', '..322..322..'),
    'plug_zapper': ('fc.......fc.', 'ec...`...ec.', 'ec..`?...ec.', 'ec.``??..ec.', 'ec...`?..ec.', 'ec..`?...ec.', 'ec..?@...ec.', 'eedddccccbc.', '.aaaacbaaaa.', '.....db.....', '.....qn.....', '.....qn.....'),
    'plug_dock': ('.555....555.', '..3......3..', '..3544443...', '...4^~~=2...', '...332221...', '....1..1....', '............', '............', '5ee444444ee3', '4dd3;:>:3dd2', '1bb222222bb0'),
    'plug_hush': ('....4443....', '..44....33..', '.4........3.', '.4........2.', 'YZZY....YZYX', 'ZZZYX..ZZZYX', 'ZZZYX..ZZZYX', 'ZZYYX..ZZYYX', 'YYYXW..YYYXW', '.XXW....XXW.'),
    'plug_cinder': ('...54443....', '...43332....', '...fedca....', '...43332....', '...433321...', '...4333332..', '...43333321.', '.x.#######.x', 'xwxwxyxwxxwx', 'wvwvwwvwvwwv', 'vuvvwvuvvvuv', 'uvuuvuuvuuvu'),
    'plug_echo': ('.....{[.....', '..].{][).]..', '.]..{][)..].', '].].{][).].]', '].].{][).].]', '].].{][).].]', '].].{][).].]', '.]..{][)..].', '..].{][).]..', '.....[).....', '...fedccb...', '..fedddccba.'),
}


def icons():
    t = Icon()
    for x, y in ((3, 1), (13, 1), (8, 3)): one = Icon().body(x, y, [(1, 'red')] + [(2, 'red')] * 7 + [(2, 'copper')] * 3); t.px.update(one.rim().px)      # three short tubes, the middle one in front
    t.save('scatter_shell')
    Icon().body(8, 1, [(1.5, 'iron'), (3, 'iron'), (4, 'iron'), (5, 'iron'), (5, 'copper'), (5, 'copper'), (5.5, 'lamp'), (5, 'copper'), (5, 'iron'), (5, 'iron'), (4.5, 'iron'), (4, 'iron'), (3, 'iron')]).rim().save('blast_shell')
    Icon().body(8, 0, [(1, 'iron'), (1, 'iron'), (2, 'iron'), (2, 'iron'), (3, 'iron'), (3, 'iron')] + [(4, 'iron')] * 6 + [(5, 'copper'), (5, 'copper'), (4, 'copper')]).rim().save('long_shell')
    f = Icon().ball(8, 9.5, 5.6, 'glass').ball(8, 9.8, 4.5, 'fuel').body(8, 2, [(1.5, 'glass'), (1.5, 'glass'), (1.5, 'glass')]); f.rows(4, 6, ('.LL', 'LL.', 'L..')).rows(7, 0, ('.w.Z', 'wxZY', '.ZYX')).rows(5, 13, ('B....B',)); f.rim().save('fire_flask')
    ball = lambda ramp: Icon().ball(7.5, 9.5, 5.5, ramp)
    b = ball('stone'); b.rows(2, 8, ('44333333211', '33222222110')).rows(6, 3, ('4431', '3321')).rows(9, 0, ('.XWyx.', 'XW.xyw', 'W..wv.')); b.rim(gap=((13, 0), (11, 1), (13, 3), (14, 2), (14, 0), (15, 1), (12, 3))).save('blast_charge')
    b = Icon().ball(7.5, 7.5, 5, 'honey').rows(6, 2, ('4431',)).rows(8, 0, ('.XW', 'XW.')); b.rows(3, 11, ('kk.jj..ii', 'kj..i..i.', 'k......h.', 'j........')); b.rim().save('slow_charge')
    b = Icon().ball(7.5, 9, 4.8, 'stone'); b.rows(3, 8, ('443333321', '332222210')).rows(4, 0, ('.ff..ec.', 'fe.fe.cb', '.eeddcb.', '...ed...', '...43...')).rows(2, 13, ('.43....43.', '4433..4432')); b.rim().save('swarm_charge')
    Icon().rows(0, 1, ('...........rp...', '..........rpn...', '..TTTSR..5pn....', '..TSSSR.5543....', '..SSSRR.55433...', '..ZYZYX.5443....', '..TTTSR..43.....', 'rqqqqqqqqqqqqqo.', 'qppppppppppppno.', 'nooooo5442oooom.', 'qpppp544432pppn.', 'qpppp443321pppn.', 'noooooo321ooomm.', 'mnnnnnnnnnnnnmm.')).rim().save('repair_kit')
    Icon().rows(0, 0, ('..544.....432...', '..543.....432...', '..543.....432...', '..543.....432...', '..5433...3432...', '..54433333322...', '...443333322....', '.....54331......', '.....44321......', '....ffeddcb.....', '....edcccba.....', '.....54321......', '.....44321......', '...554433221....', '...433322110....')).rim().save('swivel_mount')
    for id, rows in PLUGS.items(): plug(id, lambda i: i.rows(2, 1 + (12 - len(rows)) // 2, rows))
    def waves(i):
        for y in range(12):
            for x in range(12):
                r = math.hypot(x - 5.5, y - 5.5); c = ('copper:5' if x + y < 11 else 'copper:3') if 1.1 < r < 2.6 else 'sky:3' if 3.5 < r < 4.5 else 'sky:1' if 5.3 < r < 6.3 else None
                if c: i.px[x + 2, y + 1] = c
    plug('plug_pulse', waves)
    # the vehicles, nose to the left like a mine cart in the inventory
    b = Icon().rows(0, 2, ('.......5444443..', '.......4.....2..', '.......4.....2..', '...q...4qp...2qq', '....q..4qo...2po', '5444444qqqqo42qn', 'yx43333333333322', 'xw43322222222211', '.#1111111111111#'))
    for x in (4, 12): b.ball(x, 12.5, 3.4, 'tyre').rows(x - 1, 11, ('54.', '43.', '...')); [b.px.__setitem__(q, 'tyre:1') for q in ((x - 2, 12), (x + 1, 12), (x - 1, 10), (x, 10), (x - 1, 14), (x, 14))]
    b.rim().save('buggy')
    s = Icon().rows(1, 0, ('....ZdZZdZ....', '..ZZZdZYdoo.Z.', '.oooZdYYdoodZe', '.oonYcYYcnndYd', '.YXXXcnncXXcXc', '..WWXcnncWWbWb', '....WbWWbW....', '...,..DD..,...', '...,..EF..,...', '..,...{].,....', 'q.,...[(..,..q', 'qp,...0B..,.qo', 'qppooqBBpqpppn', '.jkkjjjkkjjji.', '..oooonooonn..', '...mnmmnmmm...'))
    s.rim().save('skyship')
    c = Icon().rows(0, 1, ('.......54444332.', '.......zVzzVzz2.', '54444444zzVzzVz.', '#3222221VzzVzzz.', '.......zzVzzVzz.', '.544444444333332', '.4yxVzzVzzVzzVz1', '.4xwzzVzzVzzVzz1', '5333333333333332'))
    for y in range(10, 16):
        for x in range(1, 16):
            if y in (10, 15) and x in (1, 15): continue
            edge = y in (10, 15) or x in (1, 15); c.px[x, y] = f'tyre:{4 if (x + (y > 12)) % 2 else 2}' if edge else 'tyre:0'
    c.rows(2, 11, ('54..43..43.54', '43..32..32.43')); c.px.update({(x, y): 'tyre:1' for x in range(2, 15) for y in (13, 14)}); c.rows(0, 10, ('5', '4', '4', '3', '2')); c.rim().save('crawler')
    Icon().rows(0, 0, ('..5444444443333.', '..4333333333222.', '...qo......qo...', '...qo.fedb.qo...', '...rqqqqqqqqp...', '...qo.edcb.qo...', '..5444444443332.', '..yx3zzzzzz3yx..', '..zV.z.22.z.zV..', '..zV.z....z.zV..', '..fc.d....d.fc..', '..ec.z....z.ec..', '.zV..z....z..zV.', '.zV..z....z..zV.', '.zV.433..433.zV.', '5443........5443')).rim().save('walker')


def plug(id, draw):
    """Every plug-in is a picture on the same iron plate with two copper pins at its foot."""
    i = Icon()
    for y in range(14):
        for x in range(16):
            if (x in (0, 15)) and (y in (0, 13)): continue
            i.px[x, y] = 'iron:4' if y == 0 or x == 0 else 'iron:1' if y == 13 or x == 15 else 'deep:1' if x == 1 or y == 1 else 'deep:2'
    i.rows(4, 14, ('ec....ec', 'db....db')); draw(i); i.save(id)


def howler():
    """A speaking trumpet for a giant: a great copper horn on the turrets' own foot, a bellows at its back, an echo crystal for a tongue."""
    m = Gear('howler', (1, 2, 1)); base = stand(m); base.name = 'root'; m.at['root'] = m.at.pop('base'); X, Y = 8, 23
    yaw = m.bone('yaw', None, (8, 15.5, 8)); m.box(yaw, (3, 12, 3), (13, 14, 13), 'iron'); m.box(yaw, (1, 14, 5), (15, 16, 11), 'iron')
    for x in (1, 13): m.box(yaw, (x, 16, 5), (x + 2, 26, 11), 'iron', skip='d')
    p = m.bone('pitch', yaw, (8, Y, 8))
    def ring(r, t, z0, z1, mat, skip=''):      # a square tube, t thick; its front edge shows, the back is open to the next one
        for a, b, off in (((X - r, Y + r - t), (X + r, Y + r), ''), ((X - r, Y - r), (X + r, Y - r + t), ''), ((X - r, Y - r + t), (X - r + t, Y + r - t), 'ud'), ((X + r - t, Y - r + t), (X + r, Y + r - t), 'ud')): m.box(p, (*a, z0), (*b, z1), mat, skip=off + skip)
    m.box(p, (X - 3, Y - 3, 9), (X + 3, Y + 3, 14), 'copper', skip='s'); m.box(p, (X - 4, Y - 4, 4), (X + 4, Y + 4, 9), 'copper', faces={'north': 'void'}); ring(5, 2, 0, 5, 'copper', 's'); ring(7, 2, -5, 1, 'copper'); ring(9, 2, -9, -4, 'copper'); ring(11, 2, -12, -8, 'basalt')
    for r, z in ((5, 3), (7.5, -3)): ring(r + .4, 1, z, z + 1, 'gold')      # bands
    for s in (-1, 1): a, b = sorted((X + s * 8.5, X + s * 10.5)); m.box(p, (a, Y + 8.5, -12.6), (b, Y + 10.5, -12), 'iron', skip='s'); m.box(p, (a, Y - 10.5, -12.6), (b, Y - 8.5, -12), 'iron', skip='s')      # bolts in the rim
    cr = m.bone('crystal', p, (8, Y, 4)); m.box(cr, (6, Y - 2, -1), (10, Y + 2, 4), 'echo', skip='s'); m.box(cr, (7, Y - 1, -5), (9, Y + 1, -1), 'echo', skip='s'); m.box(cr, (4.5, Y - 1, 1), (6, Y + 1, 4), 'echo', skip='es'); m.box(cr, (10, Y - 1, 0), (11.5, Y + 1, 4), 'echo', skip='ws')
    for s in (-1, 1):      # a tall glass on either side, filling from its foot
        a, b = sorted((X + s * 7, X + s * 10)); m.box(p, (a, Y - 7, 0), (b, Y - 5, 3), 'gold'); m.box(p, (a, Y + 7, 0), (b, Y + 9, 3), 'gold'); i0, i1 = sorted((X + s * 7.5, X + s * 9.4)); m.box(p, (i0, Y - 5, .6), (i1, Y + 7, 2.4), 'tube', skip='ud' + ('e' if s < 0 else 'w'))
    g = m.bone('charge', p, (8, Y - 5, 1.5))
    for s in (-1, 1): a, b = sorted((X + s * 7.6, X + s * 9.7)); m.box(g, (a, Y - 5, .3), (b, Y + 7, 2.7), 'echo', skip='d' + ('e' if s < 0 else 'w'))
    b = m.bone('bellows', p, (8, Y, 14))
    for i in range(6): r = 6 if i % 2 else 4.5; m.box(b, (X - r, Y - r, 14 + 2 * i), (X + r, Y + r, 16 + 2 * i), 'leather' if i % 2 else 'folds', skip='' if i % 2 else 'ns')
    m.box(b, (X - 7, Y - 7, 26), (X + 7, Y + 7, 28), 'planks'); m.box(b, (X - 2, Y - 2, 28), (X + 2, Y + 2, 30), 'copper', skip='n')      # its back board and the handle it is filled by
    m.bone('mouth', p, (8, Y, -12)); H = 13
    for k in (1, 2):      # the sound, as square hoops
        h = m.bone(f'hoop{k}', p, (8, Y, -14)); n = 2 * H; m.card(h, [''.join('5' if min(x, y, n - 1 - x, n - 1 - y) == 0 else '3' if min(x, y, n - 1 - x, n - 1 - y) == 1 else '.' for x in range(n)) for y in range(n)], (X - H, Y - H, -14), 'z', .2, ramp='copper', g=1)
    off = {'scale': (OFF,) * 3}
    def idle(t): b = math.sin(TAU * t / 3); return {'bellows': {'scale': (1 + .015 * b, 1 + .015 * b, 1 + .05 * b)}, 'crystal': {'scale': (1 + .03 * b,) * 3}, 'hoop1': off, 'hoop2': off}
    m.motion('idle', 3., idle, 24)
    def drink(t):      # hoops shrink into the mouth, the crystal shivers as each goes in
        q = {}
        for k in (0, 1): u = (t / 1.5 + k / 2) % 1; s = mix(1.15, .42, u ** .8); q[f'hoop{k + 1}'] = {'pos': (0, 0, mix(-17., 9., u ** 1.2)), 'scale': (s, s, 1)} if .02 < u < .9 else {**off, 'pos': (0, 0, 9. if u >= .9 else -17.)}
        a = TAU * t / .75; q['bellows'] = {'scale': (1 + .03 * math.sin(a), 1 + .03 * math.sin(a), 1 + .06 * math.sin(a + .5))}; k = 1 + .1 * max(0, math.sin(a)); q['crystal'] = {'scale': (k, k, 1 + .06 * math.sin(2 * a))}; q['pitch'] = {'pos': (.12 * math.sin(4 * a), 0, 0)}; return q
    m.motion('drink', 1.5, drink, 60)
    def fire(t):      # a breath in, then everything at once
        z = track(t, (0, 0), (.1, -.8), (.15, 3, line), (.3, 2.2), (.8, 0)); shut = track(t, (0, 1), (.1, 1.12), (.16, .3, line), (.5, .34), (1.2, 1)); q = {'pitch': {'pos': (.35 * ring_out(t, .15, 1, 14, 5), 0, z), 'rot': (1.6 * ring_out(t, .15, 1, 5, 5), 0, 0)}, 'bellows': {'scale': (2 - shut ** .3, 2 - shut ** .3, shut)}}
        k = track(t, (0, 1), (.12, .8), (.16, 1.6, rise), (.6, 1)); q['crystal'] = {'scale': (k, k, k)}
        for i in (0, 1): u = clamp((t - .15 - .09 * i) / .3); s = mix(.7, 1.9, rise(u)); q[f'hoop{i + 1}'] = {'pos': (0, 0, -34 * rise(u)), 'scale': (s, s, 1)} if 0 < u < 1 else {**off, 'pos': (0, 0, -34. if u >= 1 else 0.)}
        return q
    m.motion('fire', 1.2, fire, 96, loop=False, hit=.15)
    m.save(particle='ward_bricks'); facing(m.id)
    for n in ('hoop1', 'hoop2'): m.at[n].planes = []
    m.save_item()


def build():
    howler(); weapons(); flame_turret(); long_gun(); listening_post(); buggy(); crawler(); crawler_track(); walker(); tin_hopper(); icons()
    Gear.sheets.write()
    import skyship; skyship.build()
