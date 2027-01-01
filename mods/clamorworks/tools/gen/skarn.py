"""Skarn (living rock), their geode nest, the turrets, the great bell, lodes and seeps. Look: SPEC section 1, Minecraft first.

Function first: every thing is a plain picture of what it does (a hound with a saw, a crossbow, a bell). Boxes and extruded pixel
drawings, their faces painted for exactly their size from hand-drawn master tiles (16 px a block), then packed into shared 16x16 textures: skarn_NN_g0..g3 (rock), skarn_light_NN_g0..g3 (seams, eyes, crystal), ward_NN (works).

Creatures are authored as limbs (bones) plus pose functions: pose(t) -> {bone: {'pos','rot','scale'}}. motion() samples a pose
function, drops what does not move and thins the keys. Feet are solved against the ground, so they neither sink nor slide.
"""
import glob, math, os, re
from PIL import Image
from cwlib import ASSETS, Model, rgb, rng, save_tex, write_json, _face, FACES

# ------------------------------------------------------------------ small maths (3x3 matrices, model units are pixels)
TAU = 2 * math.pi
I3 = ((1, 0, 0), (0, 1, 0), (0, 0, 1))


def sin(d): return math.sin(math.radians(d))
def cos(d): return math.cos(math.radians(d))
def add(a, b): return tuple(p + q for p, q in zip(a, b))
def sub(a, b): return tuple(p - q for p, q in zip(a, b))
def mul(a, k): return tuple(p * k for p in a)
def mix(a, b, k): return tuple(p + (q - p) * k for p, q in zip(a, b)) if isinstance(a, tuple) else a + (b - a) * k
def clamp(x, a=0., b=1.): return max(a, min(b, x))
def mm(a, b): return tuple(tuple(sum(a[i][k] * b[k][j] for k in range(3)) for j in range(3)) for i in range(3))
def mv(m, v): return tuple(sum(m[i][k] * v[k] for k in range(3)) for i in range(3))
def tr(m): return tuple(zip(*m))


def rot(r):
    """Rz * Ry * Rx in degrees, as in the spec. +x swings hanging things forward (north), -x leans forward."""
    (sx, cx), (sy, cy), (sz, cz) = [(sin(k), cos(k)) for k in r]
    return mm(((cz, -sz, 0), (sz, cz, 0), (0, 0, 1)), mm(((cy, 0, sy), (0, 1, 0), (-sy, 0, cy)), ((1, 0, 0), (0, cx, -sx), (0, sx, cx))))


def euler(m, near=(0, 0, 0)):
    """Angles for rot(), picking the solution closest to `near` so that keys never take the long way round."""
    y = math.degrees(math.asin(clamp(-m[2][0], -1, 1)))
    if abs(m[2][0]) < .99999: x, z = math.degrees(math.atan2(m[2][1], m[2][2])), math.degrees(math.atan2(m[1][0], m[0][0]))
    else: x, z = near[0], near[2]
    best = None
    for c in ((x, y, z), (x + 180, 180 - y, z + 180)):
        c = tuple(k - 360 * round((k - n) / 360) for k, n in zip(c, near))
        d = sum(abs(k - n) for k, n in zip(c, near))
        if best is None or d < best[0]: best = (d, c)
    return best[1]


def ease(x): x = clamp(x); return x * x * (3 - 2 * x)
def fall(x): return clamp(x) ** 2
def rise(x): return 1 - (1 - clamp(x)) ** 2
def line(x): return clamp(x)


def track(t, *keys):
    """track(t, (0, a), (.5, b, fall), ...): value at t; the ease of a key shapes the way towards it (default smooth)."""
    if t <= keys[0][0]: return keys[0][1]
    for a, b in zip(keys, keys[1:]):
        if t <= b[0]: return mix(a[1], b[1], (b[2] if len(b) > 2 else ease)((t - a[0]) / (b[0] - a[0])))
    return keys[-1][1]


def ring_out(t, t0, amp, freq, damp):
    """A knock at t0 that rattles out."""
    return 0 if t < t0 else amp * math.exp(-damp * (t - t0)) * math.sin(TAU * freq * (t - t0))


# ------------------------------------------------------------------ pixels
# Tone ramps, dark to light, hue-shifted (cool shadows, warm lights). Skarn ramps are per grade: 'rock' and 'glow'.
RAMPS = {
    'deep': ['1d1c25', '2b2b31', '3a3a42', '4b4b54', '5e5f68', '73747d'], 'stone': ['55555a', '6b6b6b', '7f7f7f', '929292', 'a6a6a4', 'bab9b2'],
    'iron': ['55555c', '7e7e80', 'a8a8a8', 'c9c9c9', 'e6e6e6', 'f7f7f3'], 'copper': ['50241f', '7a3b28', 'a3543a', 'c56f4e', 'e08f68', 'f3b58d'],
    'green': ['35635a', '4f8f78', '6fb093', '93cbae'], 'planks': ['281a10', '3d2a18', '553b22', '6f4f2f', '86643d', 'a07c4e'],
    'lamp': ['8a3d14', 'c8641e', 'f09a32', 'ffd070', 'fff2c0'], 'void': ['0c0b10', '15141a', '201f27'],
    'bed': ['47463f', '5b5b54', '6e6f67', '80817a', '93938a', 'a8a79c'], 'oil': ['07070b', '101017', '1b1b26', '2b2c3d', '4a4d68', '8a8fb5'],
    'gold': ['5a3410', '8a571a', 'bd8226', 'e0ad3f', 'f6d672', 'fff3b8'], 'red': ['5e1416', '9c2320', 'd03a2c'], 'glass': ['1d4453', '2f6f86', '57a5b8', '8fd2da', 'c4f0ee', 'ffffff'], 'string': ['8a8471', 'c3bda4', 'e8e2cb'],
    'o_iron': ['54302c', '8b5345', 'b97c62', 'd9a384', 'f4d3b6'], 'o_copper': ['5a2a1c', '9c4b2d', 'cf7040', 'f0a066', 'ffd09a'],
    'o_coal': ['0c0c12', '1b1c24', '2d2f39', '484c57', '7a808b'], 'o_stone': ['5a5a5e', '85858a', 'aaaaab', 'cbcbc8', 'ebebe4'],
}
GRADES = [
    (['272d3e', '3c4659', '53616f', '69798a', '8394a0', 'a8b8b4'], ['a5470a', 'ea851b', 'ffbb45', 'fff0b4']),   # slate, amber
    (['381a1e', '532825', '713c2f', '8c513a', 'a96b4b', 'c98d66'], ['a59a8c', 'd9d2c4', 'f6f1e6', 'ffffff']),   # clay, white
    (['766b66', '978c80', 'b5ab9a', 'cdc4b1', 'e0d9c8', 'f4f0e3'], ['74081f', 'c41537', 'f03e58', 'ffa3a6']),   # chalk, crimson
    (['07060d', '110f1d', '1c1a2d', '2a2840', '3f3c58', '605c7c'], ['0e6734', '20bf5b', '60f38b', 'd6ffd9']),   # obsidian, green
]

# Master tiles, drawn by hand, 0 dark to 5 light; they wrap. ROCK has one old crack, GRIT is the quiet version.
ROCK = ('3332233322222333', '3443222332112233', '3433221222112223', '2222210122233222', '2112210123343322', '1122221012333222', '2233322101222112', '2334332210122112',
        '2333322221012222', '2222112222101133', '3322112332210133', '4332222343221023', '3322332333222112', '2223443222112122', '1122333221122332', '2112222211223343')
GRIT = ('2223332221122233', '2234432211122333', '1223322222233322', '1122222333233211', '2122112344322112', '3321112334322122', '3332222222221123', '2332233221122233',
        '2222344321123322', '1123343322222211', '1122332222333211', '2222222112343222', '2332211112333222', '3443211222222112', '3433222332211112', '2222233332222222')
# A long grain for metal: short runs along the sheet.
SHEET = ('2222333222222222', '2222222222233322', '2332222222222222', '2222222112222222', '2222222222222332', '2222332222222222', '1122222222222222', '2222222223322222')


def crop(tile, w, h, v=0, d=0):
    """A w x h piece of a master tile as a tone grid; v picks another corner of it."""
    ox, oy = ((0, 0), (7, 3))[v % 2]; H = len(tile)
    return [[int(tile[(y + oy) % H][(x + ox) % 16]) + d for x in range(w)] for y in range(h)]


def edges(g, hi=1, lo=1, frame=False):
    """Light falls from the top left: lit upper and left rim, dark lower and right rim, a few pixels worn away."""
    h, w = len(g), len(g[0])
    for x in range(w):
        worn = not frame and (x * 7 + w) % 5 == 0
        if h > 2 and not worn: g[0][x] = max(3, g[0][x] + hi) if frame is False else 4
        if h > 2: g[h - 1][x] = min(1, g[h - 1][x] - lo) if not worn or frame else g[h - 1][x] - lo
    for y in range(h):
        worn = not frame and (y * 5 + h) % 4 == 0
        if w > 2 and y < h - 1 and not worn: g[y][0] = max(3, g[y][0] + hi) if frame is False else 4
        if w > 2 and y > 0: g[y][w - 1] = min(1, g[y][w - 1] - lo) if not worn or frame else g[y][w - 1] - lo
    if h > 2 and w > 2: g[0][0] = 5; g[h - 1][w - 1] = 0
    return g


def toned(ramp, g): n = len(RAMPS.get(ramp, range(6) if ramp == 'rock' else range(4))) - 1; return [[f'{ramp}:{max(0, min(n, v))}' for v in row] for row in g]


def m_rock(w, h, v): return toned('rock', edges(crop(ROCK if w * h > 60 else GRIT, w, h, v)))


def m_plain(w, h, v): return toned('rock', edges(crop(GRIT, w, h, v)))


def m_strata(w, h, v):
    """Bedded rock: a dark parting every seven rows, lit just below."""
    g = crop(GRIT, w, h, v)
    for y in range(3, h - 2, 7):
        for x in range(w):
            k = (x * 5 + y + v * 3) % 11; s = y + (1 if (x + v * 4) % 16 > 9 else 0)
            if s < h - 1: g[s][x] = 1 if k in (0, 6) else 0
            if s + 1 < h - 1: g[s + 1][x] = 4 if k % 3 == 0 else 3
    return toned('rock', edges(g))


def m_cap(w, h, v): return toned('rock', edges([[max(2, min(4, k)) for k in row] for row in crop(GRIT, w, h, v, 1)]))
def m_under(w, h, v): return toned('rock', [[max(0, min(2, k)) for k in row] for row in crop(GRIT, w, h, v, -1)])


def m_seam(w, h, v):
    row = '2222332221122233'
    return [[f'glow:{max(0, min(3, int(row[(x + y * 5 + v * 3) % 16]) - (1 if y == h - 1 and h > 1 and x % 5 > 1 else 0)))}' for x in range(w)] for y in range(h)]


def m_crystal(w, h, v):
    """A crystal face: lit left edge, a bright slanting glint, deep right edge and foot."""
    g = [[1 if x >= w - max(1, w // 4) else 2 for x in range(w)] for _ in range(h)]
    for y in range(h):
        g[y][0] = 3; x = (y * 2 // 3 + v * 3) % (w + 5)
        if x < w - 1: g[y][x] = 3
        if (y + v) % 7 < 2 and w > 4: g[y][w - 2] = 2
        if (y * 3 + v) % 8 == 0 and w > 3: g[y][w // 2] = 1
        g[y][w - 1] = 0 if (y + v) % 5 else 1
    g[0] = [3] * w; g[-1] = [max(0, k - 1) for k in g[-1]]
    return [[f'glow:{k}' for k in row] for row in g]


def ashlar(w, h, v, courses=(5, 6, 5), joints=((6, 15), (2, 11), (7, 14))):
    """Cut stones in uneven courses: each lit on top and left, dark below and right, a mortar line between."""
    r = rng(f'ashlar{v}'); g = crop(GRIT, 16, 16, v); y0 = 0
    for c, js in zip(courses, joints):
        for x in range(16):
            j = min((p for p in js if p >= x), default=js[0] + 16); i = max((p for p in js if p < x), default=js[-1] - 16)
            for y in range(y0, y0 + c):
                top, bot = y == y0, y == y0 + c - 2
                if y == y0 + c - 1 or x == j % 16 and (x in js): g[y][x] = 0
                elif top: g[y][x] = 4 if (x * 3 + y) % 7 else 3
                elif x == (i + 1) % 16 or x == i + 1: g[y][x] = 3
                elif bot or x == j - 1: g[y][x] = 1 if (x + y) % 6 else 2
                else: g[y][x] = 2 if g[y][x] < 3 else 3
        y0 += c
    return [[g[y % 16][x % 16] for x in range(w)] for y in range(h)]


def m_bricks(w, h, v): return toned('deep', edges(ashlar(w, h, v), 0, 1))
def slabs(w, h, v, lo, hi):
    """Dressed stone: calm inside, a bevel round it; big faces are laid in 16 px slabs."""
    g = [[max(lo, min(hi, k)) for k in row] for row in crop(GRIT, w, h, v)]
    for y0 in range(0, h, 16):
        for x0 in range(0, w, 16):
            part = edges([row[x0:x0 + 16] for row in g[y0:y0 + 16]], frame=True)
            for y, row in enumerate(part): g[y0 + y][x0:x0 + len(row)] = row
    return g


def m_polished(w, h, v): return toned('deep', slabs(w, h, v, 2, 3))
def m_polished_top(w, h, v): return toned('deep', slabs(w, h, v, 3, 3) if max(w, h) > 16 else slabs(w, h, v, 3, 4))
def m_deep_under(w, h, v): return toned('deep', [[min(1, max(0, k - 1)) for k in row] for row in crop(GRIT, w, h, v)])


def rivets(t, ramp, at=2, hi=5, lo=0):
    h, w = len(t), len(t[0])
    if w < 8 or h < 6: return t
    for x, y in ((at, at), (w - 1 - at, at), (at, h - 1 - at), (w - 1 - at, h - 1 - at)):
        t[y][x] = f'{ramp}:{hi}'
        if y + 1 < h and x + 1 < w: t[y + 1][x] = f'{ramp}:{lo + 1}'
    return t


def m_iron(w, h, v): return rivets(toned('iron', edges(crop(SHEET, w, h, v), frame=True)), 'iron')


def m_copper(w, h, v):
    t = toned('copper', edges(crop(SHEET, w, h, v), frame=True)); r = rng(f'patina{w}x{h}{v}')
    for _ in range((w * h + 60) // 120):      # verdigris in a few patches, running down from where water sits
        x, y, n = r.randrange(w), r.randrange(max(1, h - 2)), r.randint(2, 4)
        for dx in range(r.choice((2, 3, 3))):
            for dy in range(n - (dx % 2) - (1 if dx == 2 else 0)):
                if x + dx < w and y + dy < h: t[y + dy][x + dx] = f'green:{2 if dy == 0 else (1, 0, 1)[(dx * 2 + dy) % 3]}'
    return t


def m_planks(w, h, v):
    """Boards four pixels wide, with grain, butt joints and a nail each."""
    g = [[2] * w for _ in range(h)]
    for y in range(h):
        b, k = divmod(y + v, 4)
        for x in range(w):
            n = (x * 3 + b * 7) % 16; joint = (x + b * 5 + 3) % 16 == 0
            g[y][x] = 0 if k == 3 else (4 if n not in (2, 3, 9) else 3) if k == 0 else 1 if joint else (3 if n in (1, 2, 3, 4, 10, 11) else 2) if k == 1 else (2 if n in (5, 6, 12, 13, 14) else 3)
            if k == 1 and (x + b * 5 + 1) % 16 == 0: g[y][x] = 1
    return toned('planks', g)


def m_planks_up(w, h, v): return [list(r) for r in zip(*m_planks(h, w, v))]
def m_pale(w, h, v): return toned('rock', edges([[max(3, k) for k in row] for row in crop(GRIT, w, h, v, 1)]))
def m_string(w, h, v): return [[f'string:{2 if (x + y) % 4 else 1}' for x in range(w)] for y in range(h)]
def m_fletch(w, h, v): return [[f'red:{2 if (x + y) % 3 else 1}' for x in range(w)] for y in range(h)]
def m_shaft(w, h, v): return [[f'planks:{5 if (x if w < h else y) == 0 else 4}' for x in range(w)] for y in range(h)]
def m_bowwood(w, h, v): return toned('planks', [[max(3, k) for k in r] for r in edges(crop(SHEET, w, h, v, 2), frame=True)])
def m_chalky(w, h, v): return toned('rock', [[5 if x + y < (w + h) * .55 and (x * 3 + y * 5) % 7 else 3 if (x == w - 1 or y == h - 1) else 4 for x in range(w)] for y in range(h)])
def m_horn(w, h, v): return toned('rock', [[4 if y == h - 1 else 5 for x in range(w)] for y in range(h)])
def m_groove(w, h, v): return [[f'planks:{4 if x in (0, w - 1) else 0 if x == 1 else 1}' for x in range(w)] for y in range(h)]      # the channel the arrow lies in
def m_dark(w, h, v): return toned('deep', edges(crop(SHEET, w, h, v, -1), frame=True))
def m_red(w, h, v): return toned('red', edges([[1] * w for _ in range(h)], frame=True))
def m_rope(w, h, v): return [[f'string:{(0, 1, 2)[(y + x * 2) % 3]}' for x in range(w)] for y in range(h)]


def m_logs(w, h, v):
    """A squared trunk: bark-dark grain along its length."""
    flip = h > w; W, H = (h, w) if flip else (w, h); g = edges([[1 if (y * 5 + (x // 5) * 3) % 7 in (0, 3) else 3 if (y * 3 + (x // 4)) % 5 == 0 else 2 for x in range(W)] for y in range(H)], frame=True)
    return toned('planks', [list(r) for r in zip(*g)] if flip else g)


def m_gold(w, h, v):
    """Cast bell metal: bright upper left, a long glint, a dark foot."""
    g = crop(SHEET, w, h, v, 1)
    for y in range(h):
        for x in range(w):
            k = x / max(1, w - 1); g[y][x] += 1 if .12 < k < .3 else -1 if k > .8 else 0
    return toned('gold', edges(g, frame=True))


def m_goldband(w, h, v):
    t = m_gold(w, h, v)
    for x in range(w):
        for y in (1, h - 2): t[y][x] = 'gold:1'
        if h > 6 and x % 4 in (1, 2): t[h // 2][x] = t[h // 2 - 1][x] = f"gold:{5 if x % 4 == 1 else 3}"
    return t


def m_limb(w, h, v): return toned('planks', edges(crop(SHEET, w, h, v, 1), frame=True))
def m_void(w, h, v): return [[f'void:{0 if y < 2 or x < 1 else 1 if (x * 3 + y * 5) % 7 else 2}' for x in range(w)] for y in range(h)]


def m_lamp(w, h, v):
    """A lit window: orange at the rim, hot in the middle."""
    if min(w, h) < 3: return [[f'lamp:{3 if x + y else 4}' for x in range(w)] for y in range(h)]
    return [[f'lamp:{min(4, min(x, y, w - 1 - x, h - 1 - y) + 1 + (1 if x + y < (w + h) // 2 - 1 else 0))}' for x in range(w)] for y in range(h)]


def m_bore(w, h, v): return [['void:0' if min(x, y, w - 1 - x, h - 1 - y) else f'copper:{5 if (x, y) == (0, 0) else 4 if y == 0 and x < w - 1 else 3 if x == 0 or y == 0 else 2}' for x in range(w)] for y in range(h)]


# material -> (sides, top, underside)
MATS = {
    'rock': (m_rock, m_cap, m_under), 'plain': (m_plain, m_cap, m_under), 'strata': (m_strata, m_cap, m_under), 'seam': (m_seam,) * 3, 'crystal': (m_crystal,) * 3,
    'bricks': (m_bricks, m_polished_top, m_deep_under), 'polished': (m_polished, m_polished_top, m_deep_under), 'iron': (m_iron,) * 3, 'copper': (m_copper,) * 3,
    'pale': (m_pale, m_pale, m_under),    'bowwood': (m_bowwood,) * 3, 'horn': (m_horn,) * 3, 'chalky': (m_chalky,) * 3, 'groove': (m_groove,) * 3, 'dark': (m_dark,) * 3, 'logs': (m_logs,) * 3, 'gold': (m_gold,) * 3, 'gold_band': (m_goldband,) * 3, 'rope': (m_rope,) * 3, 'red': (m_red,) * 3,
    'under': (m_under,) * 3, 'planks': (m_planks,) * 3, 'string': (m_string,) * 3, 'fletch': (m_fletch,) * 3, 'shaft': (m_shaft,) * 3, 'limb': (m_limb,) * 3, 'posts': (m_planks_up, m_planks, m_planks), 'void': (m_void,) * 3, 'lamp': (m_lamp,) * 3, 'bore': (m_bore,) * 3,
}
GLOWING = {'seam', 'crystal', 'lamp'}      # materials drawn full-bright, and the ramps that are
LIT = {'glow', 'lamp'}


def colour(token, grade):
    ramp, k = token.split(':'); return (GRADES[grade][0] if ramp == 'rock' else GRADES[grade][1] if ramp == 'glow' else RAMPS[ramp])[int(k)]


class Sheets:
    """Packs painted faces into 16x16 block textures: equal pieces are stored once. Graded ones are written four times."""
    def __init__(self): self.sheets, self.seen = {}, {}

    def put(self, px):
        key = tuple(map(tuple, px))
        if key in self.seen: return self.seen[key]
        h, w = len(px), len(px[0]); t = px[0][0].split(':')[0]; kind = 'skarn' if t == 'rock' else 'skarn_light' if t == 'glow' else 'ward_light' if t == 'lamp' else 'ward'
        pages = self.sheets.setdefault(kind, [])
        for n, page in enumerate(pages + [None]):
            if page is None: page = {'px': {}, 'rows': []}; pages.append(page)
            spot = None
            for row in page['rows']:       # shelves: [y, height, used width]
                if h <= row[1] <= h + 2 and row[2] + w <= 16: spot = (row[2], row[0]); row[2] += w; break
            if not spot:
                y = sum(r[1] for r in page['rows'])
                if y + h <= 16: page['rows'].append([y, h, w]); spot = (0, y)
            if spot: break
        for y in range(h):
            for x in range(w): page['px'][spot[0] + x, spot[1] + y] = px[y][x]
        self.seen[key] = out = (f'{kind}_{n:02d}' + ('_g0' if kind.startswith('skarn') else ''), *spot); return out

    def write(self):
        for old in glob.glob(os.path.join(ASSETS, 'textures/block/*.png')):      # pages from an earlier, longer run
            if re.fullmatch(r'(skarn|skarn_light|ward|ward_light)_\d\d+(_g\d)?\.png', os.path.basename(old)): os.remove(old)
        for kind, pages in self.sheets.items():
            for n, page in enumerate(pages):
                fill = page['px'][0, 0]
                for g in range(4 if kind.startswith('skarn') else 1):
                    save_tex(f'{kind}_{n:02d}' + (f'_g{g}' if kind.startswith('skarn') else ''), paint(lambda x, y: colour(page['px'].get((x, y), fill), g)))


SHEETS = Sheets()


def paint(fn, h=16):
    img = Image.new('RGBA', (16, h))
    for y in range(h):
        for x in range(16): img.putpixel((x, y), rgb(fn(x, y)))
    return img


# ------------------------------------------------------------------ shapes
class Art(Model):
    """A model of whole-pixel boxes, every face painted at 16 px a block for exactly its size."""

    def __init__(self, id, size=(1, 1, 1)):
        super().__init__(id, size); self.at = {}

    def bone(self, name, parent=None, pivot=(8, 0, 8), rot=(0, 0, 0), baked=False):
        b = self.at[name] = super().bone(name, parent, pivot, rot, baked); b.planes = []      # faces for block and item models
        return b

    def box(self, bone, a, b, mat='rock', skip='', faces=None, marks=None, v=0):
        """A cuboid. faces: {'north': material} for single faces. marks: {'north': [(x, y, rows)]}, painted over, from the face's
        top left; rows hold tone digits of the material's ramp, '.' leaves the pixel. v: which part of the master tiles to use."""
        a, b = tuple(map(float, a)), tuple(map(float, b))
        for f in FACES:
            if f[0] in skip: continue
            k = (faces or {}).get(f, mat); n, c, (w, h) = _face(f, a, b); w, h = round(w), round(h)
            px = MATS[k][1 if f == 'up' else 2 if f == 'down' else 0](w, h, v + (1 if f in ('west', 'east') else 0))
            for mx, my, rows in (marks or {}).get(f, ()):
                ramp = px[0][0].split(':')[0]
                for y, row in enumerate(rows):
                    for x, t in enumerate(row):
                        if t != '.' and my + y < h and mx + x < w: px[my + y][mx + x] = f'{ramp}:{t}' if t.isdigit() else {'a': 'glow:0', 'b': 'glow:1', 'c': 'glow:2', 'd': 'glow:3', 'x': 'void:0'}[t]
            self._paint(bone, f, a, b, px, 1 if k in GLOWING else 0)

    def _paint(self, bone, f, a, b, px, g=0):
        """Lays a painted tone grid on face f of the box a..b, cut into pieces of at most 16 px."""
        n, c, _ = _face(f, a, b); h, w = len(px), len(px[0])
        for y0 in range(0, h, 16):
            for x0 in range(0, w, 16):
                w1, h1 = min(16, w - x0), min(16, h - y0); t, u, t_v = SHEETS.put([row[x0:x0 + w1] for row in px[y0:y0 + h1]])
                q = lambda s, r: mix(mix(c[0], c[1], s / w), mix(c[3], c[2], s / w), 1 - r / h); e = .01
                p = [q(x0, y0 + h1), q(x0 + w1, y0 + h1), q(x0 + w1, y0), q(x0, y0)]; uv = (u + e, t_v + e, u + w1 - e, t_v + h1 - e)
                self._quad(bone, t, n, [(p[0], uv[0], uv[3]), (p[1], uv[2], uv[3]), (p[2], uv[2], uv[1]), (p[3], uv[0], uv[1])], g)
                lo, hi = [tuple(fn(k_[i] for k_ in p) for i in range(3)) for fn in (min, max)]; bone.planes.append((f, lo, hi, t, uv, g))

    def picture(self, bone, rows, at, axis='z', thick=2, ramp='rock', legend=None, only=None):
        """A pixel drawing given thickness, like a held item. rows: tone digits of `ramp`, legend characters, '.' for a hole.
        at: its low corner. axis 'z': drawn as seen from the front (north); 'x': as seen from the west side, front to the left;
        'y': as seen from above, front at the top. only: 'front' draws just the face that looks at the viewer."""
        legend = {**{'a': 'glow:0', 'b': 'glow:1', 'c': 'glow:2', 'd': 'glow:3', 'x': 'void:0'}, **(legend or {})}
        H, W = len(rows), len(rows[0]); tok = {(x, y): legend.get(t, f'{ramp}:{t}') for y, row in enumerate(rows) for x, t in enumerate(row) if t != '.'}; lit_ = lambda c: tok[c].split(':')[0] in LIT
        X, Y, Z = at; T = thick
        def span(x0, y0, x1, y1):      # picture rectangle -> box corners
            if axis == 'z': return (X + W - x1, Y + H - y1, Z), (X + W - x0, Y + H - y0, Z + T)
            if axis == 'x': return (X, Y + H - y1, Z + x0), (X + T, Y + H - y0, Z + x1)
            return (X + x0, Y, Z + y0), (X + x1, Y + T, Z + y1)
        front, back, left, right, top, bottom = {'z': ('north', 'south', 'east', 'west', 'up', 'down'), 'x': ('west', 'east', 'north', 'south', 'up', 'down'), 'y': ('up', 'down', 'west', 'east', 'north', 'south')}[axis]
        todo = set(tok)
        while todo:       # broad faces, merged into rectangles
            x0, y0 = min(todo, key=lambda c: (c[1], c[0])); g = lit_((x0, y0)); x1, y1 = x0 + 1, y0 + 1; ok = lambda c: c in todo and lit_(c) == g
            while ok((x1, y0)): x1 += 1
            while all(ok((x, y1)) for x in range(x0, x1)): y1 += 1
            todo -= {(x, y) for x in range(x0, x1) for y in range(y0, y1)}; px = [[tok[x, y] for x in range(x0, x1)] for y in range(y0, y1)]; a, b = span(x0, y0, x1, y1)
            self._paint(bone, front, a, b, px, int(g))
            if not only: self._paint(bone, back, a, b, [r[::-1] for r in px] if axis != 'y' else px[::-1], int(g))
        if only: return
        for f, dx, dy in ((left, -1, 0), (right, 1, 0), (top, 0, -1), (bottom, 0, 1)):       # rims, in runs
            for c in sorted(tok, key=lambda c: c if dx else c[::-1]):
                edge = lambda c: c in tok and (c[0] + dx, c[1] + dy) not in tok; step = (0, 1) if dx else (1, 0); prev = (c[0] - step[0], c[1] - step[1])
                if not edge(c) or (edge(prev) and lit_(prev) == lit_(c)): continue
                run = [c]
                while (k := (run[-1][0] + step[0], run[-1][1] + step[1])) and edge(k) and lit_(k) == lit_(c): run.append(k)
                a, b = span(c[0], c[1], run[-1][0] + 1, run[-1][1] + 1); _, _, (w, h) = _face(f, a, b); w, h = max(1, round(w)), max(1, round(h)); n = len(run); line_ = [tok[k] for k in run]
                if axis == 'y': px = [line_[::-1] if f in ('north', 'east') else line_] * h
                elif axis == 'z' and f in ('up', 'down'): px = [line_[::-1]] * h
                else: px = [[c_] * w for c_ in (line_[::-1] if f == 'down' else line_)]
                self._paint(bone, f, a, b, [list(r) for r in px], int(lit_(c)))

    def drum(self, bone, c, r, lo, hi, mat, skip='', cut_=None):
        """A chunky stepped octagon along z: three boxes, no faces in common. c: (x, y) of the axis."""
        x, y = c; k = cut_ or max(1, round(r * .35))
        self.box(bone, (x - r, y - r + k, lo), (x + r, y + r - k, hi), mat, skip=skip); self.box(bone, (x - r + k, y + r - k, lo), (x + r - k, y + r, hi), mat, skip=skip + 'd'); self.box(bone, (x - r + k, y - r, lo), (x + r - k, y - r + k, hi), mat, skip=skip + 'u')

    def turned(self, bone, axis, rings, mat, band=None):
        """A bell shape: stepped octagons round an upright axis, top ring first: (radius, from y, to y), each wider than the one above."""
        x, z = axis
        for i, (r, y0, y1) in enumerate(rings):
            k = max(2, round(r * .32)); t = (band or {}).get(i, mat); last = i == len(rings) - 1; f = {'down': 'void' if last else 'dark'}
            self.box(bone, (x - r, y0, z - r + k), (x + r, y1, z + r - k), t, faces=f)
            for a, b in ((z - r, z - r + k), (z + r - k, z + r)): self.box(bone, (x - r + k, y0, a), (x + r - k, y1, b), t, skip='s' if a < z - r + .5 else 'n', faces=f)

    def voxels(self, bone, cells, at, mat, c=4, big=(4, 2)):
        """A rounded rock as a set of c px cells. mat(cell, face) names the material of an open face, or None to leave it out.
        Neighbouring faces join into stones of at most big = (across, up) cells."""
        step = {'north': (0, 0, -1), 'south': (0, 0, 1), 'west': (-1, 0, 0), 'east': (1, 0, 0), 'up': (0, 1, 0), 'down': (0, -1, 0)}
        for f, n in step.items():
            u, v = {'x': (2, 1), 'y': (0, 2), 'z': (0, 1)}['xyz'[[abs(k) for k in n].index(1)]]; todo = {}
            for q in cells:
                if add(q, n) not in cells and mat(q, f): todo[q] = mat(q, f)
            while todo:
                q = min(todo, key=lambda k: (k[1], k[2], k[0])); m = todo[q]; go = lambda k, a, b: tuple(w + (a if i == u else b if i == v else 0) for i, w in enumerate(k)); w = h = 1
                lim = big[0] - (q[1] + q[u]) % 2, big[1] if f not in ('up', 'down') else big[0]
                while w < lim[0] and todo.get(go(q, w, 0)) == m: w += 1
                while h < lim[1] and all(todo.get(go(q, k, h)) == m for k in range(w)): h += 1
                for a in range(w):
                    for b in range(h): del todo[go(q, a, b)]
                lo, hi = add(at, mul(q, c)), add(at, mul(add(go(q, w - 1, h - 1), (1, 1, 1)), c)); _, _, (pw, ph) = _face(f, lo, hi); pw, ph = round(pw), round(ph)
                self._paint(bone, f, lo, hi, MATS[m][1 if f == 'up' else 2 if f == 'down' else 0](pw, ph, (q[0] + q[1] + q[2]) % 2), 1 if m in GLOWING else 0)

    def spike(self, name, at, lean, sizes, parent=None):
        """A crystal spike: stepped boxes along its own axis, leaning `lean` degrees (x, y, z) from upright."""
        b = self.bone(name, parent, at, lean); x, y, z = at; h = -2
        for w, l in sizes: self.box(b, (x - w / 2, y + h, z - w / 2), (x + w / 2, y + h + l, z + w / 2), 'crystal', skip='d'); h += l
        return b

    def ride(self, pose, name, on, turn=(0, 0, 0), k=1.):
        """Carries an unparented limb along with bone `on`, turned a little; k < 1 blends from where the pose has it."""
        M, o = self.world(pose, on); b = self.at[name]; was = dict(pose.get(name, {'rot': (0, 0, 0), 'pos': (0, 0, 0)}))
        self.place(pose, name, mm(M, rot(turn)), add(o, mv(M, sub(b.pivot, self.at[on].pivot))))
        if k < 1: now = pose[name]; pose[name] = {q: mix(tuple(was[q]), tuple(now[q]), max(0., k)) for q in ('rot', 'pos')}

    def eyes(self, bone, z, y, xs, rows=('##.', '###'), mat='seam'):
        """Two glowing slots on a north face: xs = their low x; rows drawn for the eye on the viewer's left and mirrored."""
        for i, x0 in enumerate(xs):
            for j, row in enumerate(rows):
                row = row[::-1] if i else row; on = [k for k, c in enumerate(row) if c == '#']      # x runs right to left for a viewer
                self.box(bone, (x0 + on[0], y + len(rows) - 1 - j, z - .05), (x0 + on[-1] + 1, y + len(rows) - j, z + .5), mat, skip='sweud', v=i + j)

    def _elements(self, bones):
        """Vanilla elements: one for each painted piece, flat, with the quads' own UVs."""
        out, texs = [], {}
        for bone in bones:
            for f, lo, hi, t, uv, g in bone.planes:
                e = {'from': [round(k, 3) for k in lo], 'to': [round(k, 3) for k in hi], 'faces': {f: {'uv': [round(k, 3) for k in uv], 'texture': '#' + texs.setdefault(t, f't{len(texs)}')}}}
                if g: e['shade'] = False
                out.append(e)
        return out, {v: f'clamorworks:block/{k}' for k, v in texs.items()}

    # -------------------------------------------------------------- posing
    def kids(self, name): return [b for b in self.bones if b.parent == name]

    def cloud(self, name, loose=()):
        """Vertices of a bone and all it carries (but not bones in `loose`), in its own space at rest, from its pivot."""
        b = self.at[name]
        pts = [sub(tuple(q['v'][i:i + 3]), b.pivot) for q in b.quads for i in (0, 5, 10, 15)]
        for k in self.kids(name):
            if k.name in loose: continue
            m, o = rot(k.rot), sub(k.pivot, b.pivot)
            pts += [add(mv(m, p), o) for p in self.cloud(k.name, loose)]
        return list(dict.fromkeys(tuple(round(c, 2) for c in p) for p in pts))

    def world(self, pose, name):
        """(matrix, origin of the pivot) of a bone under a pose."""
        b = self.at[name]; p = pose.get(name, {})
        m, o = rot(add(b.rot, p.get('rot', (0, 0, 0)))), add(b.pivot, p.get('pos', (0, 0, 0)))
        if b.parent:
            pm, po = self.world(pose, b.parent); pp = self.at[b.parent].pivot
            return mm(pm, m), add(mv(pm, sub(o, pp)), po)
        return m, o

    def place(self, pose, name, m, o, near=None):
        """Sets pose[name] so that the bone's world matrix is m with its pivot at o."""
        b = self.at[name]
        if b.parent:
            pm, po = self.world(pose, b.parent); pm = tr(pm)
            m, o = mm(pm, m), add(mv(pm, sub(o, po)), self.at[b.parent].pivot)
        r = sub(euler(m, add(b.rot, near or (0, 0, 0))), b.rot)
        pose.setdefault(name, {}).update(rot=r, pos=sub(o, b.pivot))
        return r

    def low(self, name, m, loose=()):
        """Height of the lowest vertex over the pivot when the bone has world matrix m (negative: hangs below)."""
        key = (name, bool(loose)); self._low = getattr(self, '_low', {})
        if key not in self._low: self._low[key] = self.cloud(name, loose)
        return min(m[1][0] * p[0] + m[1][1] * p[1] + m[1][2] * p[2] for p in self._low[key])

    def foot(self, pose, name, a, z=0., y=0., x=0., roll=0.):
        """Stands a one-piece leg: swung a degrees about x, its sole z further back than at rest and y over the ground."""
        b = self.at[name]; h = b.pivot[1]; m = rot((a, 0, roll))
        self.place(pose, name, m, (b.pivot[0] + x - h * sin(roll), y - self.low(name, m), b.pivot[2] + z + h * sin(a)))

    def step(self, pose, name, ph, duty, travel, lift, tilt, kick=0., roll=0.):
        """A walking leg: on the ground for `duty` of the cycle, sliding back with the earth, then swung forward."""
        ph %= 1
        if ph < duty: k = ph / duty; self.foot(pose, name, tilt * (1 - 2 * k), travel * (k - .5), roll=roll)
        else:
            k = (ph - duty) / (1 - duty); e = ease(k)
            self.foot(pose, name, tilt * (2 * e - 1) - kick * math.sin(math.pi * k), travel * (.5 - e), lift * math.sin(math.pi * k ** .8), roll=roll)

    def motion(self, name, length, pose, n=24, loop=True, **extra):
        """Samples pose(t), keeps the channels that move, and thins keys that a straight line already hits."""
        ts = [length * i / n for i in range(n + 1)]
        poses = [pose(t) for t in ts]
        ch = []
        for b in self.bones:
            for prop, rest, tol in (('rot', (0, 0, 0), .35), ('pos', (0, 0, 0), .05), ('scale', (1, 1, 1), .01)):
                v = [tuple(p.get(b.name, {}).get(prop, rest)) for p in poses]
                if all(abs(k - r) < tol * .6 for p in v for k, r in zip(p, rest)): continue
                if loop: v[-1] = tuple(a + 360 * round((e - a) / 360) for a, e in zip(v[0], v[-1])) if prop == 'rot' else v[0]
                keep, i = [0], 0
                while i < n:
                    k = n
                    while k > i + 1 and any(abs(mix(v[i][c], v[k][c], (q - i) / (k - i)) - v[q][c]) > tol for q in range(i + 1, k) for c in range(3)): k -= 1
                    keep.append(k); i = k
                ch.append((b, prop, [(round(ts[k], 3), *[round(c, 2) + 0. for c in v[k]]) for k in keep], 'linear'))
        self.anim(name, length, ch, loop)
        self.anims[name].update(extra)

    def collapse(self, length, order, spread=6., pop=4., snuff=(), flat=None, n=30, stagger=.25, g=420., delay=None):
        """Death: each stone in `order` (parents first) lets go in turn, drops, knocks on the ground and lies still.
        snuff: glowing bones that go out. flat: {bone: final world rotation}. delay: {bone: seconds before it lets go}."""
        r = rng('death:' + self.id); plan = {}; loose = set(order)
        for i, name in enumerate(order):
            m0, o0 = self.world({}, name); pts = self.cloud(name, loose)
            mid = mv(m0, mul(tuple(map(sum, zip(*pts))), 1 / len(pts))); cx, cz = o0[0] + mid[0] - 8, o0[2] + mid[2] - 8
            a = math.atan2(cz, cx) + r.uniform(-.4, .4) if math.hypot(cx, cz) > 1 else r.uniform(0, TAU)
            d = spread * r.uniform(.6, 1.2); e0 = euler(m0)
            end = (flat or {}).get(name) or (r.choice((-1, 1)) * r.uniform(5, 14) + r.choice((0, 0, 90, -90)), e0[1] + r.uniform(-50, 50), r.choice((-1, 1)) * r.uniform(3, 10))
            plan[name] = (o0, mid, e0, (math.cos(a) * d, math.sin(a) * d), end, (delay or {}).get(name, stagger * i / max(1, len(order) - 1)),
                          r.uniform(.6, 1.2) * pop * 8, r.uniform(0, 6))
        last = {}
        def pose(t):
            p = {}
            for name in order:
                o0, mid, e0, (dx, dz), end, t0, v, ph = plan[name]; s = max(0, t - t0); E = rot(end)
                rest = -self.low(name, E, loose); H = o0[1] - rest
                T = (v + math.sqrt(max(0, v * v + 2 * g * H))) / g; T2 = clamp(T * .6, .12, .34)
                f, f2 = clamp(s / T), clamp((s - T) / T2)
                f3 = clamp((s - T - T2) / (T2 * .6)); ang = mix(e0, end, f ** 1.2 * .86 + .14 * ease(f2))
                hop = math.sin(math.pi * f2) if f2 < 1 else -.4 * math.sin(math.pi * f3); ang = add(ang, (7 * hop, 0, -5 * hop))
                if s == 0 and t0 > 0: q = 2.5 * math.sin(t * 60 + ph) * t / t0; ang = add(ang, (q, 0, q * .6))   # shaken loose
                M = rot(ang); floor = -self.low(name, M, loose); k = .8 * f + .2 * rise(f2)
                y = o0[1] + v * s - g * s * s / 2 if s < T else floor + min(4.5, H * .13) * (4 * f2 * (1 - f2) + .8 * f3 * (1 - f3))
                # the middle of the stone flies, not its pivot
                c = add(add(o0, mid), (dx * k, 0, dz * k)); w = mv(mm(M, tr(rot(e0))), mid)
                last[name] = self.place(p, name, M, (c[0] - w[0], max(y, floor), c[2] - w[2]), last.get(name))
            for name in snuff:
                q = max(.01, 1 - ease((t - .1) / (length * .6))); p.setdefault(name, {})['scale'] = (q, q, q)
            return p
        self.motion('death', length, pose, n, loop=False)


# ------------------------------------------------------------------ creatures
CRACK = ('0......', '00.....', '.0a....', '..b0...', '...00..', '....0a.', '.....00')


def socket(w, h): return ['0' * w] * h      # dark stone round an eye


def saw(n, teeth, h):
    """A saw blade n px across, from its side: big hooked teeth h px deep that lean the way it turns, a pale plate, a dark axle."""
    rows = []; R = n / 2; gum = R - h
    for j in range(n):
        row = ''
        for i in range(n):
            x, y = R - i - .5, j + .5 - R; r = math.hypot(x, y); k = (math.atan2(y, x) / TAU * teeth + .5) % 1
            row += '.' if r > gum + (h + .45) * k ** .8 else '0' if r < 1.5 else '2' if r < 2.5 else '5' if r > gum - .2 else '3' if r > gum - 1.2 else '4'
        rows.append(row)
    return rows


def chipper():
    """A stone hound with a saw blade spinning in a groove along its back."""
    m = Art('skarn_chipper')
    for i, (x, z) in enumerate(((4.5, 3.5), (11.5, 3.5), (4.5, 14.5), (11.5, 14.5))):
        b = m.bone(f'leg{i + 1}', None, (x, 5.5, z)); m.box(b, (x - 1.5, 0, z - 2.5), (x + 1.5, 2, z + 1.5), 'strata')
        if i < 2: m.box(b, (x - 1.48, 2, z - 1.5), (x + 1.48, 5, z + 1.5), 'plain', skip='d')
        else: m.box(b, (x - 1.5, 2, z - .5), (x + 1.5, 4, z + 1.5), 'plain', skip='du'); m.box(b, (x - 1.5, 3.9, z - 2.5), (x + 1.5, 8.9, z + 2.4), 'plain')
    body = m.bone('body', None, (8, 6, 4))
    for a, b in ((3, 7), (9, 13)): m.box(body, (a, 4, 1), (b, 11, 9), 'rock')        # two halves of a back, the groove between them
    for a, b in ((4, 7), (9, 12)): m.box(body, (a, 4, 9), (b, 10, 17), 'strata', skip='n')
    m.box(body, (7, 4, 1), (9, 7, 17), 'under', skip='we', faces={'north': 'plain', 'south': 'plain'}); m.box(m.bone('core', body, (8, 7, 9)), (7, 7, 2), (9, 8, 16), 'seam', skip='dwe')
    m.picture(m.bone('disc', body, (8, 14, 10)), saw(18, 8, 3.2), (7.5, 5, 1), 'x', 1)
    head = m.bone('head', body, (8, 9, 2))
    m.box(head, (4, 6, -6), (12, 13, 1), 'plain', marks={'north': [(0, 0, ['44433444']), (0, 1, ['00000000', '00033000', '00033000'])]})
    m.box(head, (5, 5, -9), (11, 9, -6), 'plain', skip='s', marks={'north': [(2, 0, ['00']), (0, 2, ['000000'])], 'up': [(2, 2, ['00'])]}); m.box(head, (3, 12, -7), (13, 14, -3), 'strata')
    m.eyes(m.bone('eyes', head, (8, 10.5, -6)), -6, 9, (4, 9), ('#..', '##.', '.##'))
    for x, rows in ((10, ('4.', '44', '34')), (4, ('.4', '44', '43'))): m.picture(head, rows, (x, 14, -3), 'z', 2)
    m.picture(m.bone('tail', body, (8, 8, 17)), ('.....44', '.....44', '....443', '..4443.', '33333..', '3222...'), (7, 7, 16), 'x', 2)

    def idle(t):
        a = TAU * t / 2.4; p = {'body': {'pos': (0, .25 * math.sin(a), 0), 'rot': (1.2 * math.sin(a), 0, 0)}, 'disc': {'rot': (-150 * t, 0, 0)}}
        p['head'] = {'rot': (-3 * math.sin(a + .6), 14 * track(t, (0, 0), (.5, 1), (1.1, 1), (1.5, -1), (2.0, -1), (2.4, 0)), 0)}; p['tail'] = {'rot': (0, 16 * math.sin(2 * a), 0)}
        p['eyes'] = {'scale': (1, .1 if 1.5 < t < 1.62 else 1, 1)}; return p
    m.motion('idle', 2.4, idle)

    def walk(t):      # a bounding run: fore paws, then hind paws
        q = t / .6; a = TAU * q; p = {'disc': {'rot': (-600 * t, 0, 0)}}
        for name, ph in (('leg1', 0), ('leg2', .1), ('leg3', .48), ('leg4', .58)): m.step(p, name, q + ph, .34, 6.8, 2.6, 34, kick=10)
        p['body'] = {'pos': (0, .9 + .8 * math.sin(a + 1), 0), 'rot': (7 * math.sin(a - .6), 0, 0)}
        p['head'] = {'rot': (-6 * math.sin(a - 1), 0, 0)}; p['tail'] = {'rot': (18 * math.sin(a - 1.6), 0, 0)}; return p
    m.motion('walk', .6, walk, 24, stride=20)

    def attack(t):    # gathers itself, then pitches over its fore paws so that the saw comes down in front
        z = track(t, (0, 0), (.24, 3), (.42, -7, fall), (.58, -6), (.9, 0)); lean = track(t, (0, 0), (.24, 9), (.42, -44, fall), (.58, -38), (.9, 0)); y = track(t, (0, 0), (.24, -1.2), (.42, 1.5, fall), (.58, .8), (.9, 0))
        buzz = .6 * math.sin(t * 150) if .4 < t < .62 else 0
        p = {'body': {'rot': (lean, buzz * 3, 0), 'pos': (buzz * .4, y, z)}, 'disc': {'rot': (-(150 * t + 2400 * track(t, (0, 0), (.2, 0), (.42, .12, fall), (.62, .42, line), (.9, .6, rise))), 0, 0)}}
        p['head'] = {'rot': (track(t, (0, 0), (.24, -6), (.42, 30, fall), (.58, 26), (.9, 0)), 0, 0)}; p['tail'] = {'rot': (track(t, (0, 0), (.24, -10), (.42, 30), (.9, 0)), 0, 0)}
        fz = track(t, (0, 0), (.28, 0), (.42, -7, line), (.62, -7), (.84, 0)); hop = 2 * math.sin(math.pi * clamp((t - .28) / .14)) + 1.5 * math.sin(math.pi * clamp((t - .62) / .22))
        for i in range(4): m.foot(p, f'leg{i + 1}', clamp((z - fz) * 7, -28, 24), fz, hop)
        k = track(t, (0, 0), (.26, 0), (.36, 1), (.58, 1), (.74, 0))
        for n in ('leg3', 'leg4'): m.ride(p, n, 'body', (track(t, (0, 0), (.3, 0), (.42, -35), (.6, -20), (.8, 0)), 0, 0), k)
        return p
    m.motion('attack', .9, attack, 36, loop=False, hit=.42)
    m.collapse(1.3, ['body', 'disc', 'head', 'tail', 'leg1', 'leg2', 'leg3', 'leg4'], 5, 4, snuff=('core', 'eyes'), stagger=.25, g=330.,
               flat={'body': (4, 12, 9), 'disc': (0, 25, 86), 'head': (-8, -40, 70), 'tail': (0, 60, 88), 'leg1': (86, 30, 0), 'leg2': (84, -50, 0), 'leg3': (-88, 20, 0), 'leg4': (-86, -35, 0)})
    m.save(block_model=False)


def ram():
    """A bull of stone: heavy shoulders, wide horns, and a slab for a forehead."""
    m = Art('skarn_ram', (2, 2, 2))
    for i, (x, z, w) in enumerate(((2, 7, 3), (14, 7, 3), (2, 20, 2.5), (14, 20, 2.5))):
        b = m.bone(f'leg{i + 1}', None, (x, 9.5, z)); m.box(b, (x - w, 3, z - 3), (x + w, 11, z + 3), 'plain', skip='d'); m.box(b, (x - w, 0, z - 4), (x + w, 3, z + 3), 'strata', marks={'north': [(0, 0, ['111111'])]})
    body = m.bone('body', None, (8, 11, 12))
    m.box(body, (-3, 8, 2), (19, 21, 13), 'rock'); m.box(body, (0, 21, 3), (16, 25, 11), 'strata', skip='d')
    m.box(m.bone('rump', body, (8, 14, 15)), (-1, 9, 15), (17, 19, 24), 'rock')
    m.box(m.bone('core', body, (8, 14, 14)), (1, 10, 13), (15, 18, 15), 'seam', skip='ns')
    m.picture(m.bone('tail', body, (8, 17, 24)), ('33....', '.33...', '..33..', '..33..', '..33..', '.2332.', '.1221.', '..11..'), (7, 10, 23), 'x', 2)
    head = m.bone('head', body, (8, 16, 3))
    m.box(head, (1, 6, -7), (15, 17, 2), 'plain', marks={'north': [(0, 1, ['000000..000000', '000000..000000', '000000..000000', '000000..000000', '.0000....0000.'])]})
    m.box(head, (3, 3, -12), (13, 10, -6), 'plain', marks={'north': [(0, 1, ['..00..00..', '..00..00..', '..........', '.00000000.'])]})
    m.eyes(m.bone('eyes', head, (8, 13, -7)), -7, 11, (1, 9), ('###...', '#####.', '.#####', '..###.'))
    slab = m.bone('slab', head, (8, 20, -9))      # the forehead: one pale slab, cracked from use, horns growing from its ends
    m.box(slab, (0, 15, -12), (16, 25, -7), 'pale', marks={'north': [(7, 0, ['0...', '00..', '.00.', '..0.', '..00', '...0', '..00']), (0, 9, ['0' * 16])]})
    horn = ('..55......', '.555......', '5555......', '5555......', '5555......', '55555.....', '55555.....', '.55555....', '.555555555', '..55555555', '...5555555', '....444444')
    for x, rows, x0 in ((16, horn, 22), (-10, [r[::-1] for r in horn], -8)): m.picture(slab, rows, (x, 17, -12), 'z', 4, 'rock', {'5': 'rock:5'}); m.box(slab, (x0, 24, -15), (x0 + 2, 27, -12), 'horn', skip='s')

    def idle(t):
        a = TAU * t / 3.2; p = {'body': {'pos': (0, -.3 + .3 * math.sin(a), 0), 'rot': (.7 * math.sin(a), 0, 0)}, 'head': {'rot': (-4 + 3 * math.sin(a - .8), 9 * math.sin(a), 0)}, 'tail': {'rot': (0, 0, 20 * math.sin(3 * a))}}
        p['eyes'] = {'scale': (1, .1 if 2.2 < t < 2.34 else 1, 1)}; return p
    m.motion('idle', 3.2, idle)

    def walk(t):
        q = t / 1.2; p = {}; a = TAU * q
        for i, ph in enumerate((0, .5, .5, 0)): m.step(p, f'leg{i + 1}', q + ph + (.04 if i > 1 else 0), .6, 10, 3.2, 29, kick=8)
        p['body'] = {'pos': (.8 * math.sin(a), -.4 - .7 * math.cos(2 * a - .7), 0), 'rot': (1.8 * math.sin(2 * a), 2.5 * math.sin(a), -2.6 * math.sin(a))}
        p['head'] = {'rot': (-2 + 4 * math.sin(2 * a - 1.4), -2.5 * math.sin(a), 2.6 * math.sin(a))}; p['tail'] = {'rot': (0, 0, 14 * math.sin(2 * a))}; return p
    m.motion('walk', 1.2, walk, 30, stride=16.7)

    def attack(t):    # back on its haunches, head up; then head down and through
        z = track(t, (0, 0), (.45, 5), (.64, -8, fall), (.74, -6), (.9, -6.4), (1.3, 0)); y = track(t, (0, 0), (.45, -1), (.64, 1.5), (.74, .5), (1.3, 0))
        p = {'body': {'pos': (0, y, z), 'rot': (track(t, (0, 0), (.45, 6), (.64, -4, fall), (.78, -2), (1.3, 0)) + ring_out(t, .64, 2.5, 8, 7), 0, ring_out(t, .64, 2, 6, 6))}}
        p['head'] = {'rot': (track(t, (0, 0), (.42, 20), (.5, 20), (.64, -15, fall), (.8, 9), (1, -3), (1.3, 0)), 0, ring_out(t, .64, 2, 7, 6))}; p['tail'] = {'rot': (track(t, (0, 0), (.45, 30), (.64, 60), (1.3, 0)), 0, 0)}
        for i in range(4): m.foot(p, f'leg{i + 1}', math.degrees(math.asin(clamp(z / 9.5, -.84, .84))))
        paw = math.sin(math.pi * clamp((t - .12) / .26)); m.ride(p, 'leg2', 'body', (30 * paw, 0, 0), ease(paw * 1.4)) if 0 < paw and t < .4 else None      # one hoof scrapes the ground
        return p
    m.motion('attack', 1.3, attack, 52, loop=False, hit=.64)
    m.collapse(1.8, ['body', 'head', 'slab', 'rump', 'tail', 'leg1', 'leg2', 'leg3', 'leg4'], 8, 4, snuff=('core', 'eyes'), n=42, g=330.,
               delay={'slab': 0, 'head': .18, 'tail': .3, 'leg1': .36, 'leg2': .5, 'leg3': .58, 'leg4': .46, 'body': .5, 'rump': .56},
               flat={'slab': (80, 8, 0), 'head': (6, 30, 82), 'body': (6, 8, 7), 'rump': (-9, -12, 7), 'tail': (0, 50, 88), 'leg1': (86, 60, 0), 'leg2': (82, -40, 0), 'leg3': (-88, 30, 0), 'leg4': (-85, -70, 0)})
    m.save(block_model=False)


def boulder(m, b, c, r=5):
    """A round pale rock, split by light: what the lobber throws."""
    x, y, z = c; n = r // 2; cells = {(i, j, k) for i in range(-n, n) for j in range(-n, n) for k in range(-n, n) if math.hypot(i + .5, j + .5, k + .5) <= n + .1}
    m.voxels(b, cells, c, lambda q, f: 'chalky', 2, (3, 2))
    rows = ('c..', 'cc.', '.cc', '.c.', 'cc.', 'c..', 'cc.', '.c.')[:2 * n - 2]
    for f, at in (('z', (x - 1, y - n + 1, z - r - .1)), ('x', (x - r - .1, y - n + 1, z - 1))): m.picture(b, rows, at, f, .2, only='front')


def lobber():
    """A hunched thrower: one fist on the ground, the other arm raised behind it, a bowl for a hand with a boulder in it."""
    m = Art('skarn_lobber', (2, 2, 2)); COCK = 26.; PV = (-3, 15, 5)
    for side, x in (('l', 3), ('r', 13)): b = m.bone(f'leg_{side}', None, (x, 7, 12)); m.box(b, (x - 3, 0, 8), (x + 3, 3, 15), 'strata'); m.box(b, (x - 2.98, 3, 10), (x + 2.98, 8, 15), 'plain', skip='d')
    b = m.bone('arm_l', None, (19, 15, 3)); m.box(b, (16, 5, 1), (21, 18, 6), 'plain', skip='d'); m.box(b, (15, 0, -2), (22, 7, 7), 'rock')
    body = m.bone('body', None, (8, 9, 9)); m.box(body, (0, 7, 1), (16, 19, 12), 'rock'); m.box(body, (2, 5, 9), (14, 15, 17), 'strata'); m.box(body, (3, 19, 4), (13, 22, 12), 'plain', skip='d')
    head = m.bone('head', body, (8, 12, 2))
    m.box(head, (2, 8, -8), (14, 16, 1), 'plain', skip='s', marks={'north': [(0, 2, ['00000..00000', '00000..00000', '00000..00000'])]}); m.box(head, (1, 14, -9), (15, 17, -3), 'strata'); m.box(head, (3, 5, -9), (13, 8, -2), 'strata')
    m.box(m.bone('core', head, (8, 8.5, -6)), (4, 8, -8.5), (12, 9, -4), 'seam', skip='ud')
    m.eyes(m.bone('eyes', head, (8, 12.5, -8)), -8, 11, (3, 10), ('##.', '###', '.##'))
    arm = m.bone('bowl', body, PV, (COCK, 0, 0)); x, y, z = PV
    m.box(arm, (x - 3, y - 4, z - 3), (x + 3, y + 3, z + 3), 'rock'); m.box(arm, (x - 2, y + 3, z - 2), (x + 2, y + 15, z + 2), 'strata', skip='d'); y += 8
    m.box(arm, (x - 4, y + 7, z - 4), (x + 4, y + 9, z + 4), 'rock'); m.box(arm, (x - 6, y + 9, z - 6), (x + 6, y + 11, z + 6), 'plain')      # a round-bottomed bowl
    for a, b in (((-7, -7), (7, -5)), ((-7, 5), (7, 7))): m.box(arm, (x + a[0], y + 11, z + a[1]), (x + b[0], y + 14, z + b[1]), 'plain')
    for a in (-7, 5): m.box(arm, (x + a, y + 11, z - 5), (x + a + 2, y + 14, z + 5), 'plain', skip='ns')
    boulder(m, m.bone('load', arm, (x, y + 17, z)), (x, y + 17, z), 6)
    ring = m.bone('ring', None, (8, 24, 6)); R = 21
    for i in range(3): x = 8 + R; m.box(m.bone(f'stone{i + 1}', ring, (8, 24, 6), (0, 120 * i + 50, 0)), (x - 1.5, 22.5, 4.5), (x + 1.5, 25.5, 7.5), 'pale')

    def orbit(p, t, T, lift=0.):
        p['ring'] = {'pos': (0, lift, 0)}
        for i in range(3): p[f'stone{i + 1}'] = {'rot': (0, 360 * t / T, 0)}

    def idle(t):
        a = TAU * t / 2.8; p = {'body': {'pos': (0, -.3 + .3 * math.sin(a), 0), 'rot': (1.2 * math.sin(a), 0, 0)}, 'bowl': {'rot': (3 * math.sin(a - .7), 0, 2 * math.cos(a))}, 'head': {'rot': (-2 * math.sin(a), 9 * math.sin(a), 0)}, 'eyes': {'scale': (1, .1 if 1.7 < t < 1.82 else 1, 1)}}
        orbit(p, t, 2.8); return p
    m.motion('idle', 2.8, idle, 28)

    def walk(t):      # fist, foot, foot
        q = t / 1.4; a = TAU * q; p = {}
        m.step(p, 'arm_l', q, .58, 18.5, 3.5, 34, kick=6); m.step(p, 'leg_l', q + .15, .58, 9, 3, 36, kick=6); m.step(p, 'leg_r', q + .6, .58, 9, 3, 36, kick=6)
        p['body'] = {'pos': (1 * math.sin(a), -.4 - .7 * math.cos(2 * a - .6), 0), 'rot': (2 * math.sin(2 * a), 5 * math.sin(a), -3 * math.sin(a))}
        p['bowl'] = {'rot': (5 * math.sin(2 * a - 1.2), 0, 3 * math.sin(a - .8))}; p['head'] = {'rot': (-2 * math.sin(2 * a), -5 * math.sin(a), 2 * math.sin(a))}; orbit(p, t, 1.4); return p
    m.motion('walk', 1.4, walk, 28, stride=32)

    L, hit = 1.7, .95
    def attack(t):    # winds the arm back, heaves it over, lets go; the next rock gathers in the bowl
        w = track(t, (0, COCK), (.55, 72), (.78, 75), (hit, -26, fall), (1.02, -62, line), (1.16, -48), (1.3, -54), (L, COCK)); p = {}
        lean = track(t, (0, 0), (.55, 10), (.78, 11), (hit, -14, fall), (1.1, -10), (L, 0)); yaw = track(t, (0, 0), (.55, -14), (.78, -16), (hit, 12, fall), (1.15, 14), (L, 0)); y = track(t, (0, 0), (.55, -1.4), (.78, -1.6), (hit, .6, fall), (1.15, -1), (L, 0)); z = track(t, (0, 0), (.6, 2.5), (.78, 2.5), (hit, -3, fall), (L, 0))
        p['body'] = {'rot': (lean + ring_out(t, 1.02, 3, 6, 7), yaw, 0), 'pos': (0, y, z)}; p['bowl'] = {'rot': (w - COCK, 0, 0)}; p['head'] = {'rot': (-lean * .8, -yaw * .8, 0)}
        m.foot(p, 'arm_l', clamp(z * 3.6, -20, 20))
        for n in ('leg_l', 'leg_r'): m.foot(p, n, clamp(z * 7, -24, 24))
        orbit(p, t * 2.8 / 1.7, 2.8, track(t, (0, 0), (.6, -.5), (hit, 3, fall), (L, 0)))
        s = 1 if t < hit - .001 else OFF if t < 1.34 else max(OFF, ease((t - 1.34) / .3)); p['load'] = {'scale': (s, s, s)}
        return p
    m.motion('attack', L, attack, 68, loop=False, hit=hit)
    st = [f'stone{i + 1}' for i in range(3)]
    m.collapse(1.8, [*st, 'body', 'bowl', 'load', 'head', 'arm_l', 'leg_l', 'leg_r'], 6, 3, snuff=('eyes', 'core'), stagger=.5, n=40, g=300., delay={'load': .1, 'bowl': .2, 'head': .36, 'body': .46, 'arm_l': .4, 'leg_l': .55, 'leg_r': .6},
               flat={'body': (8, 8, 6), 'bowl': (88, 24, 0), 'load': (20, 40, 8), 'head': (6, -30, 76), 'arm_l': (84, 30, 0), 'leg_l': (86, -50, 0), 'leg_r': (-84, 40, 0), **{s: (180 * (i % 2), 90 * i + 20, 0) for i, s in enumerate(st)}})
    m.save(block_model=False)


def monolith():
    """A stone giant: two legs, a face under a heavy brow, arms like pillars, a light in its chest."""
    m = Art('skarn_monolith', (4, 5, 2)); HIP, SH = 26., 47.
    for side, s in (('l', -1), ('r', 1)):
        x = 8 + 8 * s; b = m.bone(f'leg_{side}', None, (x, HIP, 8)); m.box(b, (x - 6, 5, 2), (x + 6, 29, 14), 'strata', skip='d'); m.box(b, (x - 7, 0, -3), (x + 7, 6, 16), 'rock')
    body = m.bone('body', None, (8, HIP, 8))
    m.box(body, (-5, 24, 1), (21, 34, 15), 'strata'); m.box(body, (-10, 34, -1), (26, 52, 17), 'rock', marks={'north': [(12, 3, socket(12, 13))]})
    m.box(m.bone('core', body, (8, 42, 0)), (4, 38, -2), (12, 47, 0), 'crystal', skip='s')
    for side, s in (('l', -1), ('r', 1)):
        x = 8 + 24 * s; b = m.bone(f'arm_{side}', body, (x, SH, 8)); lo = lambda a, b_: (min(x + a * s, x + b_ * s), max(x + a * s, x + b_ * s))
        x0, x1 = lo(-6, 6); m.box(b, (x0, 38, 0), (x1, 55, 16), 'strata'); x0, x1 = lo(-5, 5); m.box(b, (x0, 17, 3), (x1, 38, 13), 'rock', skip='ud'); x0, x1 = lo(-6, 6); m.box(b, (x0, 4, 0), (x1, 17, 15), 'plain')
    head = m.bone('head', body, (8, 52, 6))
    m.box(head, (-3, 50, -6), (19, 62, 12), 'plain', marks={'north': [(1, 0, socket(9, 6)), (12, 0, socket(9, 6)), (4, 7, socket(14, 4))]})
    m.box(head, (-3, 62, -8), (19, 67, 12), 'strata')
    m.eyes(m.bone('eyes', head, (8, 59, -6)), -6, 57, (-2, 11), ('####...', '######.', '#######', '.######'))
    m.box(m.bone('mouth', head, (8, 53, -6)), (2, 52, -6.1), (14, 54, -5), 'seam', skip='sud')
    m.box(m.bone('crest1', head, (3, 67, 3)), (-3, 67, -5), (8, 72, 8), 'rock', skip='d'); m.box(m.at['crest1'], (10, 67, -2), (18, 70, 10), 'plain', skip='d')

    def idle(t):
        a = TAU * t / 4; p = {'body': {'pos': (0, -.6 + .4 * math.sin(a), 0), 'rot': (.8 * math.sin(a), 0, 0)}, 'head': {'rot': (-1.5 * math.sin(a), 9 * math.sin(a), 0)}, 'eyes': {'scale': (1, .1 if 2.6 < t < 2.8 else 1, 1)}}
        p['arm_l'] = {'rot': (2 * math.sin(a), 0, -1.5 + math.sin(a))}; p['arm_r'] = {'rot': (-2 * math.sin(a), 0, 1.5 - math.sin(a))}; k = 1 + .06 * math.sin(2 * a); p['core'] = {'scale': (k, k, 1)}; return p
    m.motion('idle', 4., idle, 32)

    T, duty, TR = 2.4, .62, 21.
    def walk(t):
        q = t / T; a = TAU * q; p = {}
        m.step(p, 'leg_l', q, duty, TR, 6, 24, kick=4); m.step(p, 'leg_r', q + .5, duty, TR, 6, 24, kick=4)
        mid = math.sin(a - TAU * (duty / 2 - .25)); knock = sum(ring_out((t - T * h) % T, 0, 1.3, 4, 5) for h in (0, .5))      # mid: +1 while the left leg stands alone
        p['body'] = {'pos': (-2.2 * mid, -1.6 + .8 * abs(mid) - knock, 0), 'rot': (-3 + math.sin(2 * a), -6 * math.cos(a - TAU * (duty / 2 - .25)), 3 * mid)}
        sw = math.cos(a - .15); p['arm_l'] = {'rot': (-17 * sw, 0, -2)}; p['arm_r'] = {'rot': (17 * sw, 0, 2)}; p['head'] = {'rot': (2, 5 * math.cos(a - TAU * (duty / 2 - .25)), -2 * mid)}; return p
    m.motion('walk', T, walk, 40, stride=round(TR / duty, 1))

    L, hit = 2.3, 1.3
    def attack(t):    # both pillars up over its head, then down on the ground before it
        lean = track(t, (0, 0), (.3, -4), (.9, 9), (1.1, 11), (hit, -30, fall), (1.6, -27), (L, 0)); y = track(t, (0, 0), (.3, -2), (.9, 0), (1.1, 0), (hit, -5, fall), (1.6, -4.5), (L, 0)); p = {}
        z = track(t, (0, 0), (1.1, 1.5), (hit, -4, fall), (1.6, -3.5), (L, 0)); p['body'] = {'rot': (lean + ring_out(t, hit, 1.6, 6, 5), 0, 0), 'pos': (0, y, z)}; p['head'] = {'rot': (-lean * .55, 0, 0)}
        m.foot(p, 'leg_l', track(t, (0, 0), (1.1, 2), (hit, 4), (1.6, 4), (L, 0)), 4 * track(t, (0, 0), (.6, 0), (1, 1), (1.7, 1), (L, 0)), 1.5 * math.sin(math.pi * clamp((t - .6) / .4)))
        m.foot(p, 'leg_r', track(t, (0, 0), (1.1, 6), (hit, -12, fall), (1.7, -12), (L, 0)), track(t, (0, 0), (.95, 0), (1.1, -2), (hit, -9, fall), (1.7, -9), (L, 0)), track(t, (0, 0), (.9, 0), (1.12, 7), (hit, 0, fall), (1.75, 0), (2., 2), (L, 0)))
        # world angle of the arms; on the ground it is whatever makes the fists just touch
        M, o = m.world(p, 'body'); sh = add(o, mv(M, sub(m.at['arm_l'].pivot, m.at['body'].pivot)))
        touch = next((g for g in range(85, 0, -1) if sh[1] + m.low('arm_l', rot((g, 0, 0))) <= 0), 25)
        w = track(t, (0, 0), (.25, -8), (.9, 158), (1.1, 166), (hit, touch, fall), (1.62, touch), (L, 0))
        for n, s in (('arm_l', -1), ('arm_r', 1)): p[n] = {'rot': (w - p['body']['rot'][0] * (1 if t > 1.1 else ease(t / 1.1)), 0, 0)}
        return p
    m.motion('attack', L, attack, 69, loop=False, hit=hit)
    m.collapse(2.6, ['body', 'head', 'crest1', 'arm_l', 'arm_r', 'leg_l', 'leg_r'], 12, 4, snuff=('core', 'eyes', 'mouth'), n=44, g=330., delay={'arm_l': .1, 'arm_r': .24, 'crest1': .3, 'head': .36, 'body': .6, 'leg_l': .72, 'leg_r': .8},
               flat={'body': (6, 10, 5), 'head': (-8, 26, 78), 'crest1': (-20, 30, 12), 'arm_l': (88, 24, 0), 'arm_r': (-86, -20, 0), 'leg_l': (-88, 20, 0), 'leg_r': (86, -28, 0)})
    m.save(block_model=False)


def shot():
    """The flung boulder, a small one."""
    m = Art('skarn_shot'); boulder(m, m.bone('shard', None, (8, 4, 8)), (8, 4, 8), 4)
    m.motion('idle', .6, lambda t: {'shard': {'rot': (-600 * t, 0, 25 * math.sin(TAU * t / .6))}}, 12)
    m.save(block_model=False)


TURN = (('north', 0), ('east', 90), ('south', 180), ('west', 270))
OFF = .01


def facing(id): write_json(f'blockstates/{id}.json', {'variants': {f'facing={d}': {'model': f'clamorworks:block/{id}', **({'y': y} if y else {})} for d, y in TURN}})


def geode():
    """The nest: a stone egg as big as a hut, cracked open. Eyes look out of the hole; crystal spikes burst from the cracks."""
    m = Art('geode', (3, 2, 3)); base = m.bone('base', baked=True); AT = (-16, 0, -16)
    RAD = (21, 23.5, 23.5, 23, 21.5, 19, 15); HOLE = {1: (-2, 14), 2: (-6, 18), 3: (-6, 14), 4: (-2, 14), 5: (2, 10), 6: (6, 14)}      # ragged, and running up into a crack
    inside = lambda x, y, z: (abs(x - 8) / RAD[y]) ** 2.2 + (abs(z - 8) / RAD[y]) ** 2.2 <= 1
    egg = {(i, j, k) for i in range(12) for j in range(7) for k in range(12) if inside(i * 4 - 14, j, k * 4 - 14)}
    hollow = {(i, j, k) for i, j, k in egg if j in HOLE and HOLE[j][0] <= i * 4 - 16 < HOLE[j][1] and k < (3 if j < 5 else 5)}
    hollow |= {(i, 6, k) for i, j, k in egg if j == 6 and (4 <= i <= 7 and 3 <= k <= 8 or (i + k) % 5 == 0)} | {(i, 5, k) for i in (5, 6) for k in range(4, 8)}      # the top is broken off
    egg -= hollow; egg |= {(3, 7, 4), (3, 7, 5), (4, 7, 3), (8, 7, 3), (8, 7, 4), (4, 7, 8), (7, 7, 8)}      # and stands up in teeth
    mat = lambda q, f: None if f == 'down' else 'void' if f == 'north' and add(q, (0, 0, -1)) in hollow and q[1] < 5 else 'under' if f in ('west', 'east') and add(q, (1 if f == 'east' else -1, 0, 0)) in hollow else 'rock' if (q[0] // 3 + q[1]) % 3 else 'strata'
    lid = [{q for q in egg if q[1] >= 5 and q[0] < 6}, {q for q in egg if q[1] >= 5 and q[0] >= 6}]; m.voxels(base, egg - lid[0] - lid[1], AT, mat)
    for n, part in enumerate(lid):
        p = m.bone(f'petal{n + 1}', None, (-4 + 24 * n, 20, 8)); m.voxels(p, part, AT, lambda q, f: None if f == 'down' else mat(q, f))
    for a, b in (((-15, 0, -15), (-9, 4, -10)), ((-8, 0, -16), (-5, 2, -13)), ((23, 0, -15), (30, 5, -10)), ((19, 0, -16), (22, 2, -13)), ((28, 0, 24), (32, 4, 29)), ((3, 0, -16), (6, 1, -14))): m.box(base, a, b, 'plain', skip='d')      # rubble
    for x, y in ((19, 5), (-5, 13)): m.picture(base, ('0..0..0', '0..0..0', '.0..0..', '.0..0..'), (x, y, min(q[2] for q in egg if q[1] == y // 4 and q[0] == (x + 16) // 4) * 4 - 16.06), 'z', .05, only='front')      # claw marks by the hole
    for i, (x, y, w, rows) in enumerate(((-2, 7, 13, ('###..', '#####', '.####')), (4, 14, 8, ('##.', '###')))): m.eyes(m.bone(f'eyes{i + 1}', None, (x + w / 2, y + len(rows) / 2, -4)), -4, y, (x, x + w - len(rows[0])), rows)
    BIG, MID, SMALL = ((7, 7), (6, 5), (4, 4), (2, 3)), ((5, 5), (4, 4), (3, 3), (1, 3)), ((4, 4), (3, 3), (1, 3)); sp = []
    for at, lean, k in (((8, 19, 8), (-10, 15, 9), BIG), ((4, 19, 10), (10, 0, 32), MID), ((13, 19, 7), (-14, 0, -30), MID), ((9, 20, 14), (34, 0, -8), MID),      # out of the broken top
                        ((27, 11, -3), (-28, 0, -50), MID), ((28, 8, 1), (4, 0, -72), SMALL), ((25, 15, 0), (-14, 0, -30), SMALL),                           # from its shoulder
                        ((-12, 2, -8), (-32, 0, 26), MID), ((-14, 2, -4), (-8, 0, 48), SMALL), ((-9, 2, -12), (-44, 0, -6), SMALL)): sp.append(m.spike(f'crystal{len(sp) + 1}', at, lean, k).name)

    def beat(t, T=1.6, lag=0.):   # lub-dub
        t = (t - lag) % T; return math.exp(-((t - .18) / .07) ** 2) + .6 * math.exp(-((t - .46) / .09) ** 2)
    def idle(t):      # the light beats; each pair of eyes blinks and shifts in its own time
        p = {n: {'scale': (1 + .06 * beat(t, lag=.02 * i), 1 + .08 * beat(t, lag=.02 * i), 1 + .06 * beat(t, lag=.02 * i))} for i, n in enumerate(sp)}
        for i, (b, dx) in enumerate(((1.1, 1), (2.3, 2))): p[f'eyes{i + 1}'] = {'scale': (1, .1 if b < t < b + .14 else 1, 1), 'pos': (dx * track(t, (0, 0), (.4 + .5 * i, 0), (.5 + .5 * i, 1), (1.9 + .3 * i, 1), (2. + .3 * i, 0)), 0, 0)}
        return p
    m.motion('idle', 3.2, idle, 64)
    def hurt(t):      # the broken top jumps, the eyes squeeze shut
        p = {f'petal{i + 1}': {'rot': (ring_out(t, .01 * i, 5, 8 + i, 6), 0, ring_out(t, .02 * i, 5, 9, 6)), 'pos': (0, abs(ring_out(t, 0, 2, 6, 6)), 0)} for i in range(2)}
        for i, n in enumerate(sp): s = track(t, (0, 1), (.08, .8, rise), (.25, 1.08), (.6, 1)); p[n] = {'scale': (s, s, s), 'rot': (ring_out(t, .01 * i, 4, 9, 6), 0, ring_out(t, .01 * i, 4, 8, 6))}
        for i in range(2): p[f'eyes{i + 1}'] = {'scale': (1, track(t, (0, 1), (.06, .1, rise), (.2, .1), (.4, 1)), 1)}
        return p
    m.motion('hurt', .6, hurt, 30, loop=False)
    m.save(block_model=False)
    els, texs = m._elements([base])
    for g in range(4):       # the still shell, one block model a grade
        write_json(f'models/block/geode_g{g}.json', {'parent': 'block/block', 'ambientocclusion': False, 'textures': {k: t.replace('_g0', f'_g{g}') for k, t in {'particle': 'clamorworks:block/skarn_rock_g0', **texs}.items()}, 'elements': els}, compact=True)
    write_json('blockstates/geode.json', {'variants': {f'facing={d},grade={g}': {'model': f'clamorworks:block/geode_g{g}', **({'y': y} if y else {})} for d, y in TURN for g in range(4)}})
    m.save_item()


# ------------------------------------------------------------------ turrets and the bell: deep stone, iron, copper, planks
def stand(m, top=12):
    """The stone foot both turrets share, with the mark of a target on its front."""
    b = m.bone('base', baked=True); m.box(b, (0, 0, 0), (16, 3, 16), 'polished', skip='d'); m.box(b, (2, 3, 2), (14, top - 2, 14), 'bricks', skip='ud'); m.box(b, (1, top - 2, 1), (15, top, 15), 'polished')
    m.picture(b, ('555555', '522225', '525525', '525525', '522225', '555555'), (5, 3, 1), 'z', 1, 'iron', {'2': 'red:2'})
    return b


def bolt_turret():
    """A big crossbow on a swivel: straight stock, one wide bow, a drawn string, one arrow in the groove, a box of spare ones."""
    m = Art('bolt_turret', (1, 2, 1)); stand(m, 11); Y = 24      # Y: the axis of the arrow
    yaw = m.bone('yaw', None, (8, 18, 8)); m.box(yaw, (3, 11, 3), (13, 14, 13), 'iron'); m.box(yaw, (5, 14, 5), (11, 17, 11), 'iron', skip='d')
    for x in (3, 11): m.box(yaw, (x, 14, 5), (x + 2, 23, 11), 'iron', skip='d')
    pitch = m.bone('pitch', yaw, (8, 25, 8)); bow = m.bone('bow', pitch, (8, 22, 9))
    m.box(bow, (6, 19, -12), (10, 23, 20), 'limb', faces={'up': 'groove'}); m.box(bow, (5, 17, 20), (11, 24, 25), 'planks'); m.box(bow, (7, 13, 14), (9, 19, 17), 'limb', skip='u')      # stock, butt, grip
    steps = ((4, 0, 5), (4, 2, 4), (4, 4, 4), (3, 6, 4)); tip = {}       # the bow: across, how far back, how deep; each box overlaps the last
    m.box(bow, (4, 18, -11), (12, 24, -6), 'iron')
    for s in (-1, 1):
        x = 8 + 4 * s
        for i, (w, back, deep) in enumerate(steps): x1 = x + w * s; m.box(bow, (min(x, x1), 19, -11 + back), (max(x, x1), 23, -11 + back + deep), 'copper' if i == 3 else 'bowwood'); x = x1
        m.box(bow, (min(x - s, x - 2 * s), 23, -3), (max(x - s, x - 2 * s), 25, -1), 'iron', skip='d'); tip[s] = (x - 1.5 * s, 24, -2)
    NOCK, LOOSE, LEN = (8, 24, 10), (8, 24, -3), 20
    def along(d, s):       # turns a bar lying along the x axis (towards the middle) onto d
        l = math.hypot(*d); u = mul(d, -s / l); return (0, math.degrees(math.asin(clamp(-u[2], -1, 1))), math.degrees(math.atan2(u[1], u[0]))), l / LEN
    for s in (-1, 1): x, y, z = tip[s]; m.box(m.bone(f'string{(s + 3) // 2}', bow, tip[s]), (min(x, x - LEN * s), y - .5, z - .5), (max(x, x - LEN * s), y + .5, z + .5), 'string')
    b = m.bone('bolt1', bow, (8, Y, -4))       # the arrow
    m.box(b, (7, Y - 1, -15), (9, Y + 1, 10), 'shaft', skip='n'); m.picture(b, ('......44', '....4444', '..444444', '55555555', '44444444', '..333333', '....3322', '......22'), (7, Y - 4, -23), 'x', 2, 'iron'); m.picture(b, ('...4..4...', '..44..44..', '..44..43..', '.444..433.', '.444..433.', '4444..4333'), (3, Y - 1, -21), 'y', 2, 'iron')      # a four-edged head
    for a, c in (((5, Y - .5), (7, Y + .5)), ((9, Y - .5), (11, Y + .5)), ((7.5, Y + 1), (8.5, Y + 3))): m.box(b, (*a, 4), (*c, 10), 'fletch')
    for x in (3, 11): m.box(bow, (x, 19, 12), (x + 2, 27, 18), 'limb', skip='u')      # the box of spare arrows, standing astride the stock
    m.box(bow, (3, 27, 11), (13, 32, 19), 'planks', faces={'up': 'void'})
    for i, (x, z) in enumerate(((5.5, 13), (10.5, 13), (5.5, 17), (10.5, 17))):
        b = m.bone(f'bolt{i + 2}', bow, (x, 32, z)); m.box(b, (x - .46, 31, z - .46), (x + .46, 37, z + .46), 'shaft', skip='d'); m.box(b, (x - 1.5, 33, z - .5), (x + 1.5, 36, z + .5), 'fletch'); m.box(b, (x - .48, 33.04, z - 1.5), (x + .48, 35.96, z + 1.5), 'fletch')
    for i in range(5): m.bone(f'tube{i + 1}', bow, (8, Y, -13))        # no quads: where the game starts arrow i's streak
    def string(p, k):       # k = 1 drawn, 0 loosed
        for s in (-1, 1): r, l = along(sub(mix(LOOSE, NOCK, k), tip[s]), s); p[f'string{(s + 3) // 2}'] = {'rot': r, 'scale': (l, 1, 1)}
    seq = (0, .07, .14, .21, .28)
    def fire(t):
        p = {}; kick = sum(track(t - t0, (0, 0), (.02, 1, rise), (.16, 0)) for t0 in seq if t > t0); n = max((i for i, t0 in enumerate(seq) if t0 <= t), default=0); s = t - seq[n]
        if s < .025: p['bolt1'] = {'pos': (0, 0, -22 * s / .025)}
        elif n < 4: k = clamp((s - .035) / .03); p['bolt1'] = {'pos': (0, 0, 6 * (1 - k)), 'scale': (1, 1, 1) if k > 0 else (OFF,) * 3}       # the next one slides out of the box
        else: k = clamp((t - .4) / .08); p['bolt1'] = {'pos': (0, 0, 6 * (1 - k)), 'scale': (1, 1, 1) if k > 0 else (OFF,) * 3}
        for i in range(4): p[f'bolt{i + 2}'] = {'pos': (0, -6 * (clamp((t - seq[i] - .02) / .04) - ease((t - .4 - .01 * i) / .07)), 0)}
        string(p, track(s, (0, 1), (.012, 0), (.03, 0), (.062, 1)) if n < 4 else track(s, (0, 1), (.012, 0), (.06, 0), (.13, 1))); p['bow'] = {'pos': (0, 0, 1.4 * kick), 'rot': (1.4 * kick, 0, 0)}; return p
    m.motion('fire', .5, fire, 100, loop=False, shots=list(seq))
    def idle(t): p = {}; string(p, 1); p['bow'] = {'rot': (.4 * math.sin(TAU * t / 3), 0, 0)}; return p
    m.motion('idle', 3., idle, 12)
    m.save(particle='ward_bricks'); facing(m.id)
    for n in ('string1', 'string2'): m.at[n].planes = []      # turned parts have no place in an item model
    m.save_item()


def lens_turret():
    """A cannon with a lens for a mouth: long copper barrel, dark muzzle, sight on top, wooden stock behind."""
    m = Art('lens_turret', (1, 2, 1)); stand(m); C = (8, 23)
    yaw = m.bone('yaw', None, (8, 15.5, 8)); m.box(yaw, (3, 12, 3), (13, 14, 13), 'iron'); m.box(yaw, (0, 14, 5), (16, 16, 11), 'iron')
    for x in (0, 14): m.box(yaw, (x, 16, 5), (x + 2, 26, 11), 'iron', skip='d')
    pitch = m.bone('pitch', yaw, (8, 23.2, 8)); back = m.bone('lens2', pitch, (8, 23, 10))
    m.drum(back, C, 6, 3, 13, 'copper'); m.drum(back, C, 4, 13, 15, 'iron', skip='n'); m.box(back, (6, 19, 15), (10, 25, 21), 'limb'); m.box(back, (5, 15, 21), (11, 25, 24), 'planks'); m.box(back, (7, 14, 15), (9, 19, 18), 'limb', skip='u')
    m.box(back, (7, 29, 4), (9, 31, 6), 'iron', skip='d'); m.box(back, (7, 29, 10), (9, 31, 12), 'iron', skip='d'); m.box(back, (6, 31, 1), (10, 34, 14), 'dark', faces={'north': 'bore'})      # the sight
    barrel = m.bone('lens1', pitch, (8, 23, -4)); m.drum(barrel, C, 5, -12, 3, 'copper', skip='n'); m.drum(barrel, C, 5.5, -3, -1, 'dark', cut_=2); m.box(barrel, (7.5, 28, -11), (8.5, 31, -10), 'dark', skip='d')
    def ring(n, c, t):      # a stepped ring n px across, corners cut c, t px thick
        rows = []
        for y in range(n):
            e = lambda v: min(v, n - 1 - v); rows.append(''.join('.' if e(x) + e(y) < c or (e(x) >= t and e(y) >= t and e(x) + e(y) >= c + t) else '4' if x + y < n - 1 and (e(x) == 0 or e(y) == 0 or e(x) + e(y) == c) else '1' if e(x) == 0 or e(y) == 0 or e(x) + e(y) == c else '2' for x in range(n)))
        return rows
    m.picture(barrel, ring(12, 4, 2), (2, 17, -16), 'z', 4, 'deep')
    glass = [''.join('.' if min(x, 7 - x) + min(y, 7 - y) < 2 else '4' if x + y in (4, 5) and x < 5 else '0' if x + y > 11 or x == 7 or y == 7 else '2' if x + y < 7 else '1' for x in range(8)) for y in range(8)]
    hot = [''.join('.' if min(x, 7 - x) + min(y, 7 - y) < 2 else '4' if 1 < x < 6 and 1 < y < 6 else '3' for x in range(8)) for y in range(8)]
    m.picture(barrel, glass, (4, 19, -13), 'z', 1, 'glass'); m.picture(m.bone('glow1', barrel, (8, 23, -13)), hot, (4, 19, -13.1), 'z', .1, 'lamp', only='front')
    m.motion('idle', 4., lambda t: {'glow1': {'pos': (0, 0, .6)}, 'lens1': {'pos': (0, 0, .3 * math.sin(TAU * t / 4))}}, 16)
    m.motion('fire', 1., lambda t: {'lens1': {'pos': (0, 0, 1 + .5 * math.sin(TAU * 2 * t))}, 'lens2': {'pos': (.1 * math.sin(TAU * 4 * t), 0, .4 + .2 * math.sin(TAU * 2 * t))}}, 24)
    m.save(particle='ward_bricks'); facing(m.id); m.at['glow1'].planes = []; m.save_item()


def great_bell():
    """The ending: a golden bell as tall as two people, hung from one great beam between two posts."""
    m = Art('great_bell', (5, 6, 5)); base = m.bone('base', baked=True); PY = 82
    m.box(base, (-16, 0, -16), (32, 3, 32), 'bricks', skip='d', faces={'up': 'polished'}); m.box(base, (-10, 3, -10), (26, 5, 26), 'planks', skip='d')
    fr = m.bone('frame')
    for s in (-1, 1):
        x = 8 + 35 * s; m.box(fr, (x - 5, 0, -24), (x + 5, 6, 40), 'logs', skip='d'); m.box(fr, (x - 4, 6, 3), (x + 4, 78, 13), 'posts', skip='d')
        for z0, z1, h in ((-10, -2, 14), (-2, 3, 26), (18, 26, 14), (13, 18, 26)): m.box(fr, (x - 3, 6, z0), (x + 3, h, z1), 'posts', skip='d')      # stepped struts
        m.box(fr, (x - 5, 24, 2), (x + 5, 28, 14), 'iron'); m.box(fr, (x - 5, 66, 2), (x + 5, 70, 14), 'iron')
        a, b = sorted((x - 4 * s, x - 12 * s)); m.box(fr, (a, 70, 4), (b, 78, 12), 'limb', skip='u')
    m.box(fr, (-32, 78, 2), (48, 90, 14), 'logs'); m.box(fr, (-30, 90, 4), (46, 93, 12), 'planks', skip='d')
    bell = m.bone('bell', None, (8, PY, 8)); axis = (8, 8)
    m.box(bell, (4, 70, 5), (12, 78, 11), 'iron', skip='u'); m.turned(bell, axis, ((8, 66, 70), (13, 60, 66), (15, 50, 60), (16, 42, 50), (18, 36, 42), (21, 31, 36), (23, 28, 31)), 'gold', band={3: 'gold_band'})
    cl = m.bone('clapper', bell, (8, 62, 8)); m.box(cl, (7, 32, 7), (9, 40, 9), 'iron', skip='u'); m.box(cl, (4, 24, 4), (12, 32, 12), 'dark')
    pull = m.bone('pull', None, (33, 40, 8)); m.box(pull, (32, 26, 7), (34, 78, 9), 'rope', skip='u'); m.box(pull, (31, 20, 6), (35, 26, 10), 'red')

    def swing(p, a, c): p['bell'] = {'rot': (a, 0, 0)}; p['clapper'] = {'rot': (c, 0, 0)}; p['pull'] = {'pos': (0, -11 * math.radians(a), 0)}; return p
    m.motion('idle', 5., lambda t: swing({}, 1.3 * math.sin(TAU * t / 5), 1.6 * math.sin(TAU * t / 5 - 1)), 20)
    P = 1.5; A = 17.
    def theta(t): return 42 * track(t, (0, 0), (1.5, 1), (3.9, 1), (6, 0)) * math.sin(TAU * t / P)
    def lag(t):      # the clapper hangs behind the bell until it lands on the far lip and rides with it
        rel = A * 50 / 27 * track(t, (0, 0), (1.5, 1), (4, 1), (6, 0)) * math.sin(TAU * t / P - 2.25); return max(-A, min(A, rel))
    ts = [i / 400 for i in range(2400)]; hits = [round(a, 2) for a, b_ in zip(ts, ts[1:]) if abs(lag(a)) < A <= abs(lag(b_))]
    m.motion('ring', 6., lambda t: swing({}, theta(t), lag(t)), 96, loop=False, hits=hits)
    m.save(particle='ward_bricks'); facing(m.id); m.save_item()


# ------------------------------------------------------------------ ground: lodes and the seep
# nuggets, tones 0 outline to 4 glint; 'g' is a fleck of green on copper
NUGGETS = {'big': ('.3332.', '344321', '334321', '232211', '.1100.'), 'wide': ('.33322', '344321', '122110'), 'tall': ('.33.', '3432', '2321', '2211', '.10.'),
           'mid': ('.33.', '3421', '2211', '.10.'), 'small': ('332', '211', '.0.'), 'bit': ('32', '10')}
VEINS = {     # (nugget, x, y) for the poorest to the richest look; each adds to the one before. Tops and sides differ.
    False: ((('mid', 9, 3), ('bit', 4, 11)), (('big', 2, 8), ('small', 12, 11)), (('wide', 1, 2), ('tall', 9, 9), ('bit', 7, 1), ('small', 13, 7)), (('mid', 5, 5), ('bit', 1, 14), ('small', 13, 0), ('wide', 4, 14), ('bit', 7, 12))),
    True: ((('small', 4, 4), ('bit', 11, 10)), (('big', 9, 2), ('mid', 2, 9)), (('tall', 11, 8), ('wide', 1, 1), ('small', 7, 12), ('bit', 7, 7)), (('mid', 4, 5), ('bit', 14, 14), ('small', 0, 6), ('bit', 1, 14), ('small', 13, 7)))}


def lode_face(ore, look, side):
    """Ore nuggets in two slanting veins on packed stone; poor lodes keep the empty sockets of what was dug."""
    g = edges(crop(GRIT, 16, 16, 2 if side else 1), 0, 0) if False else crop(GRIT, 16, 16, 2 if side else 1); px = [[f'bed:{max(0, min(5, k))}' for k in row] for row in g]
    for n, group in enumerate(VEINS[side]):
        for name, x0, y0 in group:
            rows = NUGGETS[name]; gone = n > look
            if gone and (n > look + 1 or name == 'bit'): continue
            for y, row in enumerate(rows):
                for x, t in enumerate(row):
                    X, Y = (x0 + x) % 16, (y0 + y) % 16
                    if t == '.': continue
                    px[Y][X] = ('bed:0' if int(t) > 2 else 'bed:1') if gone else f'o_{ore}:{t}'
            if not gone:       # the shadow it casts, and verdigris on copper
                w, h = len(rows[0]), len(rows)
                for x in range(1, w): X, Y = (x0 + x) % 16, (y0 + h) % 16; px[Y][X] = 'bed:0' if px[Y][X].startswith('bed') else px[Y][X]
                if ore == 'copper' and name in ('big', 'tall', 'wide'): px[(y0 + h - 2) % 16][(x0 + 1) % 16] = 'green:2'; px[(y0 + h - 2) % 16][(x0 + 2) % 16] = 'green:1'
    return paint(lambda x, y: colour(px[y][x], 0))


def cube(id, top, side, bottom):
    write_json(f'models/block/{id}.json', {'parent': 'block/cube_bottom_top', 'textures': {'top': f'clamorworks:block/{top}', 'side': f'clamorworks:block/{side}', 'bottom': f'clamorworks:block/{bottom}'}})
    quads = []
    for f in FACES: n, c, _ = _face(f, (0, 0, 0), (16, 16, 16)); quads.append({'t': {'up': top, 'down': bottom}.get(f, side), 'n': list(n), 'g': 0, 'v': [k for p, uv in zip(c, ((0, 16), (16, 16), (16, 0), (0, 0))) for k in (*p, *uv)]})
    write_json(f'cw_models/{id}.json', {'id': id, 'size': [1, 1, 1], 'bones': [{'name': 'root', 'parent': None, 'pivot': [8, 0, 8], 'rot': [0, 0, 0], 'baked': True, 'quads': quads}], 'anims': {}}, compact=True)


def lodes():
    save_tex('lode_bed', paint(lambda x, y: RAMPS['bed'][int(GRIT[y][x])]))
    for ore in ('iron', 'copper', 'coal', 'stone'):
        for look in range(4):
            id = f'lode_{ore}_{look}'; save_tex(id + '_top', lode_face(ore, look, False)); save_tex(id + '_side', lode_face(ore, look, True)); cube(id, id + '_top', id + '_side', 'lode_bed')
        write_json(f'blockstates/lode_{ore}.json', {'variants': {f'richness={n}': [{'model': f'clamorworks:block/lode_{ore}_{n // 2}', **({'y': y} if y else {})} for _, y in TURN] for n in range(8)}})
        write_json(f'models/item/lode_{ore}.json', {'parent': f'clamorworks:block/lode_{ore}_3'})


def seep():
    """A black pool in cracked stone. A bubble swells, shines and bursts, then another."""
    N = 24; pool = ('................', '................', '.....000000.....', '...0000000000...', '..000000000000..', '..0000000000000.', '.00000000000000.', '.00000000000000.',
                    '.00000000000000.', '.0000000000000..', '..000000000000..', '..00000000000...', '...0000000000...', '.....000000.....', '................', '................')
    grow = (('2',), ('32', '21'), ('.3.', '342', '.2.'), ('.33.', '3423', '3222', '.22.'), ('.333.', '34223', '32222', '32222', '.222.'), ('3...3', '.....', '.....', '.....', '2...2'))
    when = (0, 1, 2, 2, 3, 3, 4, 4, 5)
    def frame(f):
        g = [[f'bed:{max(0, int(GRIT[y][x]))}' for x in range(16)] for y in range(16)]
        for y in range(16):
            for x in range(16):
                if pool[y][x] == '0':
                    rim = pool[y - 1][x] == '.' or pool[y][x - 1] == '.'; w = (x * 2 + y * 3 + f // 3 * 5) % 23
                    g[y][x] = 'oil:0' if rim else 'oil:2' if w in (0, 1) else 'oil:1'
                elif any(pool[(y + a) % 16][(x + b) % 16] == '0' for a, b in ((-1, 0), (0, -1))): g[y][x] = 'bed:4'
                elif any(pool[(y + a) % 16][(x + b) % 16] == '0' for a, b in ((1, 0), (0, 1))): g[y][x] = 'bed:1'
        for cx, cy, t0 in ((5, 6, 0), (10, 9, 8), (7, 10, 16)):
            k = (f - t0) % N
            if k < len(when):
                s = grow[when[k]]; o = len(s) // 2
                for y, row in enumerate(s):
                    for x, t in enumerate(row):
                        if t != '.': g[cy - o + y][cx - o + x] = f'oil:{t}'
        return g
    frames = [frame(f) for f in range(N)]
    save_tex('seep_top', paint(lambda x, y: colour(frames[y // 16][y % 16][x], 0), 16 * N), mcmeta={'animation': {'frametime': 3}})
    drip = (4, 2, 0, 1, 3, 7, 8, 4, 2, 1, 0, 3, 6, 5, 2, 1)
    save_tex('seep_side', paint(lambda x, y: RAMPS['oil'][1 if y < drip[x] - 1 else 3] if y < drip[x] else RAMPS['bed'][int(GRIT[y][x])]))
    cube('seep', 'seep_top', 'seep_side', 'lode_bed'); write_json('blockstates/seep.json', {'variants': {'': {'model': 'clamorworks:block/seep'}}}); write_json('models/item/seep.json', {'parent': 'clamorworks:block/seep'})


# ------------------------------------------------------------------ items
def icons():
    def icon(name, rows, grade):
        img = Image.new('RGBA', (16, 16)); stone, glow = GRADES[grade]
        for y, row in enumerate(rows):
            for x, c in enumerate(row):
                if c != '.': img.putpixel((x, y), rgb(stone[int(c)] if c.isdigit() else glow['abcd'.index(c)]))
        save_tex(name, img, 'item'); write_json(f'models/item/{name}.json', {'parent': 'item/generated', 'textures': {'layer0': f'clamorworks:item/{name}'}})
    icon('skarn_shard', ('................', '..........000...', '.........05430..', '........054320..', '.......05432210.', '......0543322c0.', '.....05433bcb10.', '.....0543bdc210.',
                         '....0543bcb2110.', '...0543bb32110..', '...043ab32110...', '..0433a22110....', '..043222110.....', '..02221100......', '...011100.......', '....000.........'), 0)
    egg = ('................', '......0000......', '....00443300....', '...0454333220...', '...0443332210...', '..044333332210..', '..043333332210..', '.04333333322210.',
           '.04333333322210.', '.04333333222110.', '.03333332222110.', '.03333322222110.', '..033222222110..', '..002222211100..', '....00111100....', '......0000......')
    marks = {    # each one's face: saw teeth, a slab of a forehead, a boulder overhead, a brow and a mouth (from row 4, column 1)
        'chipper': ('...5..5..5....', '..55.55.55.5..', '..5555555555..', '..3333333333..', '..cb0....0bc..', '..ccb0..0bcc..', '...cb0..0bc...'),
        'ram': ('..5555555555..', '..5555005555..', '..4555500554..', '..0000000000..', '..ccb0..0bcc..', '...cb0..0bc...', '..............', '.....0..0.....'),
        'lobber': ('.....5555.....', '....55c555....', '....455c54....', '..0.0444400...', '..cb0....0bc..', '..ccb0..0bcc..', '..............', '...cbbccbbc...'),
        'monolith': ('.444444444444.', '.000000000000.', '.0cbb0..0bbc0.', '.0ccb0..0bcc0.', '..0000..0000..', '..............', '...bccbbccb...', '..............')}
    for g, (who, mark) in enumerate(marks.items()):
        rows = [list(r) for r in egg]
        for y, r in enumerate(mark):
            for x, c in enumerate(r):
                if c != '.' and rows[4 + y][1 + x] != '.': rows[4 + y][1 + x] = c
        icon(f'skarn_{who}_egg', rows, g)


def build():
    for n, t in (('skarn_rock', m_rock(16, 16, 0)),):
        for g in range(4): save_tex(f'{n}_g{g}', paint(lambda x, y: GRADES[g][0][int(ROCK[y][x])]))      # whole tiles, for particles
    bricks = [[f'deep:{k}' for k in row] for row in ashlar(16, 16, 0)]; save_tex('ward_bricks', paint(lambda x, y: colour(bricks[y][x], 0)))
    chipper(); ram(); lobber(); monolith(); shot(); geode()
    bolt_turret(); lens_turret(); great_bell()
    SHEETS.write(); lodes(); seep(); icons()
