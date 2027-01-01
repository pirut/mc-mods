"""Skarn (living rock), their geode nest, the turrets, the great bell, lodes and seeps. Look: SPEC section 1, Minecraft first.

Everything is a whole-pixel box whose faces are painted for exactly their size from hand-drawn master tiles (16 px a block),
then packed into shared 16x16 textures: skarn_NN_g0..g3 (rock), skarn_light_NN_g0..g3 (seams, eyes, crystal), ward_NN (works).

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
    'o_iron': ['54302c', '8b5345', 'b97c62', 'd9a384', 'f4d3b6'], 'o_copper': ['5a2a1c', '9c4b2d', 'cf7040', 'f0a066', 'ffd09a'],
    'o_coal': ['0c0c12', '1b1c24', '2d2f39', '484c57', '7a808b'], 'o_stone': ['6a675e', '94917f', 'b9b6a3', 'd8d5c4', 'f1efe3'],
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
    'planks': (m_planks,) * 3, 'posts': (m_planks_up, m_planks, m_planks), 'void': (m_void,) * 3, 'lamp': (m_lamp,) * 3, 'bore': (m_bore,) * 3,
}
GLOWING = {'seam', 'crystal', 'lamp'}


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
            g = 1 if k in GLOWING else 0
            for y0 in range(0, h, 16):
                for x0 in range(0, w, 16):
                    w1, h1 = min(16, w - x0), min(16, h - y0); t, u, t_v = SHEETS.put([row[x0:x0 + w1] for row in px[y0:y0 + h1]])
                    q = lambda s, r: mix(mix(c[0], c[1], s / w), mix(c[3], c[2], s / w), 1 - r / h); e = .01
                    p = [q(x0, y0 + h1), q(x0 + w1, y0 + h1), q(x0 + w1, y0), q(x0, y0)]; uv = (u + e, t_v + e, u + w1 - e, t_v + h1 - e)
                    self._quad(bone, t, n, [(p[0], uv[0], uv[3]), (p[1], uv[2], uv[3]), (p[2], uv[2], uv[1]), (p[3], uv[0], uv[1])], g)
                    lo, hi = [tuple(fn(k_[i] for k_ in p) for i in range(3)) for fn in (min, max)]; bone.planes.append((f, lo, hi, t, uv, g))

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


def chipper():
    """A squat block of a head on three stubs, a toothed stone disc spinning on top of it."""
    m = Art('skarn_chipper')
    for i, (x, z) in enumerate(((4, 5), (12, 5), (8, 13))):
        b = m.bone(f'leg{i + 1}', None, (x, 4.6, z)); m.box(b, (x - 1.98, 2, z - 1.98), (x + 1.98, 3.98, z + 1.98), skip='d'); m.box(b, (x - 3, 0, z - 3), (x + 3, 2, z + 3))
    body = m.bone('body', None, (8, 5, 8))
    m.box(m.bone('plinth', body, (8, 5, 8)), (4, 2, 4), (12, 4, 12), 'strata')
    up = m.bone('crown', body, (8, 8, 8)); m.box(up, (2, 4, 2), (14, 9, 14), 'rock', marks={'north': [(0, 0, ['444433334444']), (0, 1, ['.000....000.', '.0001..1000.', '.1111..1111.'])]})
    m.eyes(m.bone('eyes', up, (8, 7, 6)), 2, 6, (3, 10))
    m.box(m.bone('core', up, (8, 9, 8)), (3, 9, 3), (13, 10, 13), 'seam', skip='d')
    disc = m.bone('disc', body, (8, 10.5, 8)); m.box(disc, (3, 10, 3), (13, 13, 13), 'strata')
    for i in range(7): m.box(m.bone(f'flake{i + 1}', disc, (8, 11, 8), (0, 360 * i / 7, 0)), (12, 10.02, 6), (17, 12.02, 9), 'plain')
    m.box(m.bone('cap', disc, (8, 12.2, 8)), (5, 13, 5), (11, 14, 11), 'plain')

    def idle(t):
        a = TAU * t / 2.4; p = {'body': {'pos': (0, .2 * math.sin(2 * a), 0), 'rot': (2.2 * math.sin(a), 0, 2.2 * math.cos(a))}, 'disc': {'rot': (0, -150 * t, 0)}}
        p['eyes'] = {'scale': (1, .1 if 1.5 < t < 1.62 else 1, 1)}      # a blink
        return p
    m.motion('idle', 2.4, idle)

    def walk(t):
        # the weight rolls round from leg to leg like a settling coin; each leg is down for a third of the turn
        q = t / .6; p = {'disc': {'rot': (0, -600 * t, 0)}}
        lean = (0., 0.)
        for i, (name, ph) in enumerate((('leg1', 0), ('leg3', 1 / 3), ('leg2', 2 / 3))):
            m.step(p, name, q - ph, .34, 6.8, 3.2, 24, kick=10)
            x, z = m.at[name].pivot[0] - 8, m.at[name].pivot[2] - 8; w = max(0, math.cos(TAU * (q - ph - .17))); lean = (lean[0] + x * w, lean[1] + z * w)
        bob = math.cos(TAU * 3 * (q - .17))
        p['body'] = {'rot': (lean[1] * 2.1 - 5, 4 * math.sin(TAU * q), -lean[0] * 2.3), 'pos': (0, .9 - .8 * bob, 0)}
        p['crown'] = {'rot': (0, 5 * math.sin(TAU * q - .9), 0)}
        return p
    m.motion('walk', .6, walk, 24, stride=20)

    def attack(t):
        lean = track(t, (0, 0), (.24, 15), (.42, -33, fall), (.56, -24), (.9, 0)); z = track(t, (0, 0), (.24, 2.2), (.42, -4.5, fall), (.56, -3.6), (.9, 0))
        y = track(t, (0, 0), (.24, -1.1), (.36, 1.2), (.42, 0), (.9, 0)); buzz = .5 * math.sin(t * 150) * (1 if .4 < t < .62 else 0)
        spin = -(150 * t + 1500 * track(t, (0, 0), (.2, .0), (.42, .12, fall), (.62, .42, line), (.9, .6, rise)) * 1.6)
        p = {'body': {'rot': (lean, buzz * 3, ring_out(t, .42, 5, 7, 6)), 'pos': (buzz * .4, y, z)}, 'disc': {'rot': (0, spin, 0)}}
        fz = track(t, (0, 0), (.3, 0), (.42, -3.4, line), (.6, -3.4), (.8, 0)); hop = 1.6 * (math.sin(math.pi * clamp((t - .3) / .12)) + math.sin(math.pi * clamp((t - .6) / .2)))
        for i in range(3): m.foot(p, f'leg{i + 1}', clamp((z - fz) * 9, -24, 20) - (16 * track(t, (0, 0), (.33, 0), (.42, 1, fall), (.6, 1), (.75, 0)) if i == 2 else 0), fz, hop * (1.3 if i == 2 else 1))
        return p
    m.motion('attack', .9, attack, 36, loop=False, hit=.42)
    fl = [f'flake{i + 1}' for i in range(7)]
    m.collapse(1.3, ['disc', 'cap', *fl, 'crown', 'plinth', 'leg1', 'leg2', 'leg3'], 7, 5, snuff=('core', 'eyes'), stagger=.3, g=330.,
               flat={'plinth': (9, 20, 4), 'crown': (6, 15, 8), 'disc': (14, 40, -8), 'leg1': (88, 30, 0), 'leg2': (84, -50, 0), 'leg3': (-90, 20, 0),
                     **{f: (r_ * 1.5, 360 * i / 7 + r_ * 4, 0) for i, (f, r_) in enumerate(zip(fl, (3, -4, 6, -2, 5, -6, 2)))}})
    m.save(block_model=False)


def ram():
    """A boulder of a body on four pillars. Under its brow hangs the stone it swings."""
    m = Art('skarn_ram', (2, 2, 2))
    for i, (x, z) in enumerate(((2, 6), (14, 6), (2, 18), (14, 18))):
        b = m.bone(f'leg{i + 1}', None, (x, 9.5, z)); m.box(b, (x - 3, 3, z - 3), (x + 3, 10, z + 3), skip='d'); m.box(b, (x - 4, 0, z - 4), (x + 4, 3, z + 4))
    body = m.bone('body', None, (8, 10, 11))
    m.box(m.bone('hull', body, (8, 11, 12)), (-2, 9, 2), (18, 13, 22), 'strata')
    chest = m.bone('chest', body, (8, 15, 7)); m.box(chest, (-3, 15, 2), (19, 22, 13), 'rock')
    m.box(m.bone('core', chest, (8, 14, 12)), (-1, 13, 3), (17, 15, 21), 'seam', skip='ud')
    m.box(m.bone('rump', body, (8, 15, 17)), (-2, 15, 13), (18, 19, 23), 'rock')
    for i, (a, b) in enumerate((((0, 16, 19), (16, 18, 25)), ((-3, 19, 13), (19, 21, 21)), ((-5, 22, 1), (21, 24, 14)))): m.box(m.bone(f'plate{i + 1}', body, (8, a[1], b[2])), a, b, 'strata')
    yoke = m.bone('yoke', body, (8, 20, 3))
    m.box(yoke, (-4, 18, -9), (20, 26, 2), 'plain', marks={'north': [(3, 2, socket(7, 5)), (14, 2, socket(7, 5)), (3, 1, ['4444333']), (14, 1, ['3334444'])]})
    m.eyes(m.bone('eyes', yoke, (8, 21, -4)), -9, 20, (0, 11), ('##...', '####.', '#####'))
    slab = m.bone('slab', yoke, (8, 22.5, -6.1))
    for x in (1, 11): m.box(slab, (x, 12, -8), (x + 4, 19, -4), 'strata', skip='ud')
    m.box(slab, (-6, 3, -10), (22, 12, -3), 'plain', marks={'north': [(5, 1, CRACK), (19, 0, ['.0..', '00..', '.00.', '..b0', '...0'])]})
    plates = ('plate1', 'plate2', 'plate3')

    def rattle(p, t, t0, amp, per=None):
        for i, n in enumerate(plates):
            d = (t - t0 - .03 * i) % per if per else t - t0 - .03 * i
            p[n] = {'rot': (ring_out(d, 0, amp, 7, 9), 0, ring_out(d, .02, amp * .6, 6, 9)), 'pos': (0, abs(ring_out(d, 0, amp * .12, 7, 9)), 0)}

    def idle(t):
        a = TAU * t / 3.2; p = {'body': {'pos': (0, -.3 + .3 * math.sin(a), 0), 'rot': (.8 * math.sin(a), 0, 0)}, 'slab': {'rot': (4 * math.sin(a - .9), 0, 1.2 * math.sin(a))}}
        p['eyes'] = {'scale': (1, .1 if 2.2 < t < 2.34 else 1, 1)}
        for i, n in enumerate(plates): p[n] = {'rot': (.9 * math.sin(a + 1 + i * .8), 0, 0)}
        return p
    m.motion('idle', 3.2, idle)

    def walk(t):
        q = t / 1.2; p = {}; a = TAU * q
        for i, ph in enumerate((0, .5, .5, 0)): m.step(p, f'leg{i + 1}', q + ph + (.04 if i > 1 else 0), .6, 10, 3.4, 24, kick=8)
        drop = math.cos(2 * a - .7)
        p['body'] = {'pos': (1. * math.sin(a), -.5 - .8 * drop, 0), 'rot': (2.2 * math.sin(2 * a), 3 * math.sin(a), -3.2 * math.sin(a))}
        p['slab'] = {'rot': (9 * math.sin(2 * a - 1.9), 0, 3.4 * math.sin(a - .8))}
        rattle(p, t, .1, 4, .6)
        return p
    m.motion('walk', 1.2, walk, 30, stride=16.7)

    def attack(t):
        z = track(t, (0, 0), (.45, 4), (.64, -6.5, fall), (.72, -5), (.85, -5.4), (1.3, 0)); y = track(t, (0, 0), (.45, -1.6), (.64, -.4), (.74, -1.4), (1.3, 0))
        pitch = track(t, (0, 0), (.45, 7), (.64, -7, fall), (.75, -2), (1.3, 0))
        swing = track(t, (0, 0), (.45, -27), (.5, -27), (.64, 47, fall), (.84, -9), (1.06, 7), (1.3, 0))
        p = {'body': {'pos': (0, y, z), 'rot': (pitch + ring_out(t, .64, 2.5, 8, 7), 0, ring_out(t, .64, 2, 6, 6))}, 'slab': {'rot': (swing, 0, 0)}}
        for i in range(4): m.foot(p, f'leg{i + 1}', math.degrees(math.asin(clamp(z / 9.5, -.8, .8))))
        rattle(p, t, .64, 12)
        return p
    m.motion('attack', 1.3, attack, 52, loop=False, hit=.64)
    m.collapse(1.8, ['yoke', 'slab', 'plate3', 'plate2', 'plate1', 'chest', 'rump', 'hull', 'leg1', 'leg2', 'leg3', 'leg4'], 8, 4, snuff=('core', 'eyes'), n=42, g=330.,
               delay={'slab': 0, 'yoke': .22, 'leg1': .36, 'leg2': .5, 'leg3': .58, 'leg4': .46, 'hull': .5, 'rump': .54, 'chest': .48, 'plate1': .62, 'plate2': .58, 'plate3': .52},
               flat={'slab': (-86, 6, 0), 'yoke': (-12, 14, 5), 'plate3': (14, -22, 9), 'plate2': (-8, 30, -7), 'plate1': (-16, -15, 5), 'chest': (7, 8, -6), 'rump': (-9, -12, 7),
                     'hull': (3, 4, 3), 'leg1': (86, 60, 0), 'leg2': (82, -40, 0), 'leg3': (-88, 30, 0), 'leg4': (-85, -70, 0)})
    m.save(block_model=False)


def lobber():
    """A hovering basin with a face, seven stones circling it; now and then one drops in and is flung."""
    m = Art('skarn_lobber', (2, 2, 2)); Y = 22
    bowl = m.bone('bowl', None, (8, 15, 8)); m.box(bowl, (2, 12, 2), (14, 15, 14), 'strata')
    m.box(bowl, (1, 14, 1), (15, 21, 3), 'rock', marks={'north': [(1, 1, socket(5, 4)), (8, 1, socket(5, 4))]}); m.box(bowl, (1, 14, 13), (15, 21, 15), 'rock')
    for x in (1, 13): m.box(bowl, (x, 14, 3), (x + 2, 21, 13), 'rock', skip='ns')
    m.eyes(m.bone('eyes', bowl, (8, 17, 4)), 1, 16, (3, 10))
    m.box(m.bone('core', bowl, (8, 11, 8)), (4, 10, 4), (12, 12, 12), 'seam', skip='u')
    k1 = m.bone('keel1', bowl, (8, 11, 8)); k2 = m.bone('keel2', k1, (8, 7.2, 8)); m.box(k1, (3, 6, 3), (13, 10, 13), 'rock'); m.box(k2, (5, 3, 5), (11, 6, 11), 'strata')
    ring = m.bone('ring', None, (8, Y, 8)); R = 14
    for i, (w, h, l) in enumerate(((5, 5, 6), (4, 4, 5), (6, 5, 5), (4, 5, 6), (5, 4, 4), (5, 6, 5), (4, 4, 6))):
        s = m.bone(f'stone{i + 1}', ring, (8, Y, 8), (0, 360 * i / 7, 0)); x = 8 + R; m.box(s, (x - w / 2, Y - h / 2, 8 - l / 2), (x + w / 2, Y + h / 2, 8 + l / 2), 'plain', v=i)
    SP = 2.8   # seconds a stone takes for one round

    def orbit(p, t, tilt, rate=1.):
        p['ring'] = {'rot': tilt}
        for i in range(7): p[f'stone{i + 1}'] = {'rot': (0, 360 * t / SP * rate, 0), 'pos': (0, .5 * math.sin(TAU * (t / SP * 2 + i * 3 / 7)), 0)}

    def hang(p, a, amp=1.):
        p['keel1'] = {'rot': (2.5 * amp * math.sin(a - .8), 0, 2.5 * amp * math.cos(a - .8))}; p['keel2'] = {'rot': (5 * amp * math.sin(a - 1.6), 0, 5 * amp * math.cos(a - 1.6)), 'pos': (0, .3 * math.sin(a), 0)}

    def idle(t):
        a = TAU * t / SP; p = {'bowl': {'pos': (0, .6 * math.sin(a), 0), 'rot': (1.5 * math.cos(a), 0, 1.5 * math.sin(a))}}
        orbit(p, t, (11 + 3 * math.sin(a), 0, 15 + 3 * math.cos(a))); hang(p, a); p['eyes'] = {'scale': (1, .1 if 1.7 < t < 1.82 else 1, 1)}; return p
    m.motion('idle', SP, idle, 28)

    def walk(t):
        a = TAU * t / 1.4; p = {'bowl': {'pos': (.5 * math.sin(a), .8 * math.sin(2 * a), 0), 'rot': (-11 + 2 * math.sin(2 * a), 0, 4 * math.sin(a))}}
        orbit(p, t * 2, (7 + 3 * math.sin(2 * a - 1), 0, 7 * math.sin(a - .7)), 1)
        p['keel1'] = {'rot': (-9 + 4 * math.sin(2 * a - 1), 0, 3 * math.sin(a - .8))}; p['keel2'] = {'rot': (-15 + 7 * math.sin(2 * a - 1.8), 0, 5 * math.sin(a - 1.4))}
        return p
    m.motion('walk', 1.4, walk, 28, stride=32)

    L, hit = 1.7, .95
    def attack(t):
        a = TAU * t / L; p = {}
        y = track(t, (0, 0), (.3, 1.2), (.5, 1), (.62, -2.8, rise), (.84, -3.2), (hit, 4.2, fall), (1.15, -1), (1.4, .6), (L, 0))
        tip = track(t, (0, 0), (.5, 0), (.62, 5, rise), (.84, 21), (hit, -30, fall), (1.15, 9), (1.4, -4), (L, 0))
        p['bowl'] = {'pos': (0, y, track(t, (0, 0), (.62, 0), (.84, 2.2), (hit, -2.4, fall), (1.3, 0), (L, 0))), 'rot': (tip, 0, ring_out(t, .5, 4, 4, 5))}
        p['keel1'] = {'rot': (-tip * .5, 0, 0)}; p['keel2'] = {'rot': (-tip * .7 + ring_out(t, hit, 22, 3, 4), 0, 0)}
        turn = 360 / 7 * 2 * track(t, (0, 0), (.45, .8), (hit, 1.35, line), (L, 2))
        flare = track(t, (0, 0), (.45, -1.5), (.84, -2.5), (hit, 2.5, fall), (L, 0))   # the ring draws in, then is thrown wide
        p['ring'] = {'rot': (track(t, (0, 11), (.84, 17), (hit, -12, fall), (1.3, 6), (L, 11)), 0, track(t, (0, 18), (.84, 7), (hit, 12), (L, 18)))}
        for i in range(1, 8):
            b = m.at[f'stone{i}']; th = turn + b.rot[1]; d = mv(rot((0, th, 0)), (flare, 0, 0)); p[f'stone{i}'] = {'rot': (0, turn, 0), 'pos': d}
        # stone 1: lifted over the bowl, dropped in, flung; a new one gathers out of dust in its place
        home, M1 = m.world(p, 'stone1')[::-1]; c0 = (R, 0, 0); here = add(home, mv(M1, c0)); bm, bo = m.world(p, 'bowl')
        seat = add(bo, mv(bm, (0, 2.9, 0)))
        if t < hit:
            k, over = ease((t - .08) / .3), add(bo, (0, 11, 0))
            c = mix(here, over, k) if t < .38 else mix(over, seat, fall((t - .38) / .12))
            M1 = rot((300 * ease(t / .5), 50, 20)) if t < .5 else mm(bm, rot((300, 50, 20)))
            m.place(p, 'stone1', M1, sub(c, mv(M1, c0)))
        elif t < 1.12:
            k = (t - hit) / .17; c = add(seat, (0, 9 * k, -26 * k)); M1 = rot((300 - 400 * k, 50, 20)); m.place(p, 'stone1', M1, sub(c, mv(M1, c0)), p['stone1']['rot'])
            s = max(.01, 1 - k); p['stone1']['scale'] = (s, s, s); m.place(p, 'stone1', M1, sub(c, mul(mv(M1, c0), s)), p['stone1']['rot'])
        else:
            s = max(.01, ease((t - 1.16) / (L - 1.16))); p['stone1']['scale'] = (1, s, s) if s > .01 else (.01, .01, .01)
        return p
    m.motion('attack', L, attack, 68, loop=False, hit=hit)
    st = [f'stone{i + 1}' for i in range(7)]
    m.collapse(1.8, [*st, 'bowl', 'keel1', 'keel2'], 5, 3, snuff=('eyes', 'core'), stagger=.6, n=40, g=300., delay={'bowl': .42, 'keel1': .34, 'keel2': .22},
               flat={'bowl': (18, 20, -14), 'keel1': (160, 20, 8), 'keel2': (88, 40, 0), **{s: (180 * (i % 2) + 6, 360 * i / 7 + 20, 5) for i, s in enumerate(st)}})
    m.save(block_model=False)


def aim(d):
    """Rotation that points a limb hanging along -y at direction d, keeping its x axis level."""
    l = math.hypot(*d); y = mul(d, -1 / l); x = (1, 0, 0); k = sum(p * q for p, q in zip(x, y)); x = sub(x, mul(y, k)); x = mul(x, 1 / math.hypot(*x))
    z = (x[1] * y[2] - x[2] * y[1], x[2] * y[0] - x[0] * y[2], x[0] * y[1] - x[1] * y[0])
    return tr((x, y, z))


def monolith():
    """A walking stone arch: two towers of legs, a lintel with a face, a split keystone swinging between."""
    m = Art('skarn_monolith', (4, 5, 2)); HIP, KNEE, ANK = 55., 30., 6.; X = 17
    for side, s in (('l', -1), ('r', 1)):
        x = 8 + X * s; th = m.bone(f'thigh_{side}', None, (x, HIP, 8)); sh = m.bone(f'shin_{side}', th, (x, KNEE, 8)); ft = m.bone(f'foot_{side}', sh, (x, ANK, 8))
        m.box(th, (x - 6, 28, 2), (x + 6, 56, 14), 'strata'); m.box(sh, (x - 7, 5, 1), (x + 7, 25, 15), 'rock'); m.box(sh, (x - 8, 25, 0), (x + 8, 31, 16), 'strata')
        m.box(ft, (x - 9, 0, -3), (x + 9, 6, 17), 'plain')
    lint = m.bone('lintel', None, (8, HIP + 2, 8))
    m.box(lint, (-21, 55, -2), (37, 67, 18), 'plain', marks={'north': [(14, 2, socket(12, 7)), (34, 2, socket(12, 7)), (14, 1, ['444444333333']), (34, 1, ['333333444444']), (3, 2, CRACK), (48, 3, CRACK)]})
    m.eyes(m.bone('eyes', lint, (8, 61, 4)), -2, 59, (-7, 13), ('####......', '#######...', '#########.', '##########'))
    m.box(m.bone('crest1', lint, (-1, 67, 8)), (-15, 67, 0), (12, 72, 15), 'strata'); m.box(m.bone('crest2', lint, (22, 67, 8)), (14, 67, 2), (32, 70, 15), 'rock')
    link = m.bone('link', lint, (8, 55, 8)); m.box(link, (5, 48, 5), (11, 56, 11), 'strata')
    heart = m.bone('heart', link, (8, 49, 8)); m.box(m.bone('core', heart, (8, 40, 8)), (5, 32, 4), (11, 48, 12), 'crystal')
    for a, b in (((-2, 42), (7, 49)), ((0, 36), (7, 42)), ((3, 30), (7, 36))):
        k = (49 - b[1]) // 6; m.box(heart, (a[0], a[1], 1 + k), (b[0], b[1], 15 - k), 'plain'); m.box(heart, (16 - b[0], a[1], 1 + k), (16 - a[0], b[1], 15 - k), 'plain')
    L1, L2 = HIP - KNEE, KNEE - ANK

    def legs(p, feet):
        """feet: {side: (dx, y, dz, pitch)} from the rest stance. Thigh and shin are solved to reach."""
        for side, s in (('l', -1), ('r', 1)):
            dx, y, dz, pitch = feet[side]; M, o = m.world(p, 'lintel'); H = add(o, mv(M, (X * s, -2, 0))); F = rot((pitch, 0, 0))
            A = (8 + X * s + dx, y - m.low(f'foot_{side}', F), 8 + dz); d = sub(A, H); D = math.hypot(*d); e1 = mul(d, 1 / D)
            D_ = min(D, L1 + L2 - .05); fw = (0, 0, -1); k = sum(q * r for q, r in zip(fw, e1)); e2 = sub(fw, mul(e1, k)); e2 = mul(e2, 1 / math.hypot(*e2))
            c = clamp((L1 * L1 + D_ * D_ - L2 * L2) / (2 * L1 * D_), -1, 1); td = add(mul(e1, c), mul(e2, math.sqrt(1 - c * c))); K = add(H, mul(td, L1)); sd = sub(A, K)
            m.place(p, f'thigh_{side}', aim(td), H); m.place(p, f'shin_{side}', aim(sd), K); m.place(p, f'foot_{side}', F, A)

    def idle(t):
        a = TAU * t / 4; p = {'lintel': {'pos': (.5 * math.sin(a), -.7 + .4 * math.sin(2 * a), 0), 'rot': (0, 0, -.7 * math.sin(a))}}
        p['link'] = {'rot': (3 * math.sin(a), 0, 2.4 * math.cos(a))}; p['heart'] = {'rot': (2 * math.sin(a - .8), 0, 1.6 * math.cos(a - .8))}
        p['eyes'] = {'scale': (1, .1 if 2.6 < t < 2.8 else 1, 1)}
        legs(p, {'l': (0, 0, 0, 0), 'r': (0, 0, 0, 0)}); return p
    m.motion('idle', 4., idle, 32)

    T, duty, TR = 2.4, .62, 21.
    def walk(t):
        q = t / T; a = TAU * q; feet = {}
        for side, ph in (('l', 0), ('r', .5)):
            f = (q + ph) % 1
            if f < duty: feet[side] = (0, 0, TR * (f / duty - .5), 0)
            else:
                k = (f - duty) / (1 - duty); e = ease(k); up = math.sin(math.pi * k ** .75)
                feet[side] = (0, 5.5 * up, TR * (.5 - e), 9 * math.sin(TAU * k ** .8) * (1 - k))
        mid = math.sin(a - TAU * (duty / 2 - .25))    # +1 while the left leg stands alone
        knock = sum(ring_out((t - T * h) % T, 0, 1.3, 4, 5) for h in (0, .5))
        # like walking a wardrobe: tip the arch onto one leg, turn it about that leg, let it down on the other
        p = {'lintel': {'pos': (-5.5 * mid, -1.5 + 1.1 * abs(mid) - knock, 0), 'rot': (-2 + 1.2 * math.sin(2 * a), -11 * math.cos(a - TAU * (duty / 2 - .25)), 6.5 * mid)}}
        p['link'] = {'rot': (10 * math.sin(2 * a - 2.2), 0, 8 * math.sin(a - 1.6))}; p['heart'] = {'rot': (7 * math.sin(2 * a - 3), 0, 6 * math.sin(a - 2.3))}
        p['crest1'] = {'rot': (0, 0, knock * .9)}; p['crest2'] = {'rot': (0, 0, -knock * .8)}
        legs(p, feet); return p
    m.motion('walk', T, walk, 40, stride=round(TR / duty, 1))

    L, hit = 2.3, 1.3
    def attack(t):
        x = track(t, (0, 0), (.55, -8), (1.1, -10), (hit, -2.5, fall), (1.7, -4), (L, 0)); y = track(t, (0, 0), (.3, -2.5), (.8, -.6), (1.1, -.4), (hit, -6, fall), (1.55, -3.4), (1.9, -2.4), (L, 0))
        roll = track(t, (0, 0), (.55, 5), (.95, 14), (1.1, 15), (hit, -4, fall), (1.6, 0), (L, 0)); lean = track(t, (0, 0), (.95, 7), (1.1, 8), (hit, -7, fall), (1.7, -3), (L, 0))
        p = {'lintel': {'pos': (x, y + ring_out(t, hit, 1.6, 5, 5), track(t, (0, 0), (.95, 2.5), (hit, -4, fall), (1.7, -2.5), (L, 0))), 'rot': (lean, track(t, (0, 0), (.95, -7), (hit, 9, fall), (L, 0)), roll)}}
        ry = track(t, (0, 0), (.45, 0), (.95, 20), (1.1, 21), (hit, 0, fall), (1.75, 0), (1.98, 3), (L, 0)); rz = track(t, (0, 0), (.45, 0), (.95, -9), (1.1, -10), (hit, -15, fall), (1.75, -15), (L, 0))
        pitch = track(t, (0, 0), (.45, 0), (.95, 16), (1.1, 18), (hit - .05, 0), (L, 0))
        sway = track(t, (0, 0), (.95, -12), (1.1, -14), (hit + .06, 34, fall), (1.62, -18), (1.95, 9), (L, 0))
        p['link'] = {'rot': (sway * .6, 0, -roll * .7)}; p['heart'] = {'rot': (sway * .5, 0, -roll * .5)}
        p['crest1'] = {'rot': (ring_out(t, hit, 5, 5, 4), 0, ring_out(t, hit, 6, 4, 4))}; p['crest2'] = {'rot': (ring_out(t, hit, -6, 4, 4), 0, ring_out(t, hit, -5, 5, 4))}
        legs(p, {'l': (0, 0, 0, 0), 'r': (0, ry, rz, pitch)}); return p
    m.motion('attack', L, attack, 69, loop=False, hit=hit)
    m.collapse(2.6, ['lintel', 'crest1', 'crest2', 'link', 'heart', 'thigh_l', 'shin_l', 'foot_l', 'thigh_r', 'shin_r', 'foot_r'], 13, 4, snuff=('core', 'eyes'), n=44, stagger=.5, g=330.,
               delay={'heart': .05, 'link': .1, 'crest1': .3, 'crest2': .22, 'lintel': .5, 'thigh_l': .55, 'thigh_r': .48, 'shin_l': .7, 'shin_r': .62, 'foot_l': .8, 'foot_r': .8},
               flat={'lintel': (5, 7, 6), 'crest1': (-20, 30, 12), 'crest2': (18, -35, -10), 'link': (84, 30, 0), 'heart': (80, 14, 6), 'thigh_l': (92, 28, 0), 'thigh_r': (-88, 24, 0),
                     'shin_l': (-84, -30, 4), 'shin_r': (88, -36, 0), 'foot_l': (4, 12, -3), 'foot_r': (-4, -16, 4)})
    m.save(block_model=False)


def shot():
    """The flung stone, split by its light."""
    m = Art('skarn_shot'); b = m.bone('shard', None, (8, 4, 8))
    m.box(b, (5, 0, 5), (11, 3, 11), 'rock'); m.box(b, (6, 3, 6), (10, 5, 10), 'seam', skip='ud'); m.box(b, (5, 5, 5), (11, 8, 11), 'rock', v=1)
    m.motion('idle', .6, lambda t: {'shard': {'rot': (-600 * t, 0, 25 * math.sin(TAU * t / .6))}}, 12)
    m.save(block_model=False)


TURN = (('north', 0), ('east', 90), ('south', 180), ('west', 270))
OFF = .01


def lit(on): return (1, 1, 1 if on else .5)      # a lamp is a thin pane before a wall: squashed towards the middle it is hidden
def facing(id): write_json(f'blockstates/{id}.json', {'variants': {f'facing={d}': {'model': f'clamorworks:block/{id}', **({'y': y} if y else {})} for d, y in TURN}})


def geode():
    """The nest: cracked blocks standing round a growth of crystal that beats."""
    m = Art('geode', (3, 2, 3)); base = m.bone('base', baked=True)
    m.box(base, (-14, 0, -10), (30, 2, 26), 'rock', skip='d'); m.box(base, (-10, 0, -14), (26, 3, 30), 'strata', skip='d'); m.box(base, (-1, 3, -1), (17, 5, 18), 'plain', skip='d')
    for a, b in (((-13, 2, -12), (-7, 7, -6)), ((23, 2, 21), (29, 6, 28)), ((-12, 2, 20), (-7, 5, 26)), ((23, 2, -11), (28, 5, -7))): m.box(base, a, b, 'rock', skip='d')
    spec = (((-6, -13, 6, 5), 14, (0, -12, 9, 4), 7, (1, 0, 0)), ((24, -5, 6, 13), 16, (25, -3, 4, 8), 8, (0, 0, 1)), ((7, 23, 14, 6), 13, (8, 24, 8, 4), 6, (-1, 0, 0)),
            ((-14, 3, 6, 14), 18, (-13, 8, 4, 8), 7, (0, 0, -1)), ((12, -13, 10, 5), 8, (16, -12, 5, 3), 4, (1, 0, 0)))    # (x, z, w, d), height, upper block, height, way in
    spec = (((-7, -13, 13, 5), *spec[0][1:]),) + spec[1:]; into = []
    for i, ((x, z, w, d), h, (x2, z2, w2, d2), h2, way) in enumerate(spec):
        p = m.bone(f'petal{i + 1}', None, (x + w / 2, 3, z + d / 2)); inner = {(1, 0, 0): 'south', (-1, 0, 0): 'north', (0, 0, 1): 'west', (0, 0, -1): 'east'}[way]
        m.box(p, (x, 3, z), (x + w, 3 + h, z + d), 'rock', skip='d', marks={inner: [(2, 2, CRACK)]}); m.box(p, (x2, 3 + h, z2), (x2 + w2, 3 + h + h2, z2 + d2), 'strata', skip='d'); into.append(way)
    heart = m.bone('heart', None, (8, 4, 8))
    for (x, z, w, d, h), (x2, z2, w2, d2, h2) in (((3, 2, 7, 7, 19), (4, 3, 4, 5, 3)), ((9, 8, 6, 6, 13), (10, 10, 4, 3, 2)), ((1, 9, 6, 5, 8), (2, 10, 3, 3, 2)), ((11, 2, 4, 5, 7), (12, 3, 2, 3, 1)), ((5, 14, 4, 3, 5), (6, 14, 2, 2, 1))):
        m.box(heart, (x, 5, z), (x + w, 5 + h, z + d), 'crystal', skip='d'); m.box(heart, (x2, 5 + h, z2), (x2 + w2, 5 + h + h2, z2 + d2), 'crystal', skip='d')

    def beat(t, T=1.6, lag=0.):   # lub-dub
        t = (t - lag) % T; return math.exp(-((t - .18) / .07) ** 2) + .6 * math.exp(-((t - .46) / .09) ** 2)
    def idle(t): k = beat(t); return {'heart': {'scale': (1 + .1 * k, 1 + .05 * k, 1 + .1 * k)}}
    m.motion('idle', 1.6, idle, 32)
    def hurt(t):   # the blocks clench round the crystal, then shudder open
        p = {}
        for i, way in enumerate(into): a = track(t, (0, 0), (.09, 9, rise), (.2, 8), (.6, 0)) + ring_out(t, .1, 4, 8 + i * .4, 5); p[f'petal{i + 1}'] = {'rot': mul(way, a)}
        s = track(t, (0, 1), (.08, .8, rise), (.25, 1.08), (.6, 1)); p['heart'] = {'scale': (s, track(t, (0, 1), (.08, .9, rise), (.25, 1.04), (.6, 1)), s), 'rot': (0, ring_out(t, 0, 9, 6, 5), 0)}
        return p
    m.motion('hurt', .6, hurt, 30, loop=False)
    m.save(block_model=False)
    els, texs = m._elements([base])
    for g in range(4):       # the still base, one block model a grade
        write_json(f'models/block/geode_g{g}.json', {'parent': 'block/block', 'ambientocclusion': False, 'textures': {k: t.replace('_g0', f'_g{g}') for k, t in {'particle': 'clamorworks:block/skarn_rock_g0', **texs}.items()}, 'elements': els}, compact=True)
    write_json('blockstates/geode.json', {'variants': {f'facing={d},grade={g}': {'model': f'clamorworks:block/geode_g{g}', **({'y': y} if y else {})} for d, y in TURN for g in range(4)}})
    m.save_item()


# ------------------------------------------------------------------ turrets and the bell: deep stone, iron, copper, planks
def bolt_turret():
    """Five square copper pipes in a stone head. They speak one after another and kick back."""
    m = Art('bolt_turret', (1, 2, 1)); b = m.bone('base', baked=True)
    m.box(b, (0, 0, 0), (16, 3, 16), 'polished', skip='d'); m.box(b, (2, 3, 2), (14, 12, 14), 'bricks', skip='ud'); m.box(b, (1, 12, 1), (15, 15, 15), 'polished'); m.box(b, (5, 5, 1), (11, 9, 2), 'copper', skip='s')
    yaw = m.bone('yaw', None, (8, 18, 8)); m.box(yaw, (4, 15, 4), (12, 19, 12), 'iron', skip='ud')
    pitch = m.bone('pitch', yaw, (8, 25, 8)); chest = m.bone('chest', pitch, (8, 25, 10))
    m.box(chest, (1, 19, 2), (15, 29, 13), 'polished', marks={'north': [(1, 5, ['00', '00', '00', '00']), (11, 5, ['00', '00', '00', '00'])]})
    for x in (0, 14): m.box(chest, (x, 20, 3), (x + 2, 28, 12), 'iron')
    m.box(chest, (0, 29, 0), (16, 31, 15), 'polished')
    m.box(m.bone('bellows', chest, (8, 23, 13)), (3, 20, 13), (13, 28, 16), 'planks', skip='n')
    at = ((10, 24), (4, 20), (6, 24), (8, 20), (2, 24))
    for i, (x, y) in enumerate(at): m.box(m.bone(f'tube{i + 1}', pitch, (x + 2, y + 2, 6)), (x, y, -3), (x + 4, y + 4, 7), 'copper', skip='s', faces={'north': 'bore'})
    sl = m.bone('slit', chest, (8, 22, 8))
    for x in (2, 12): m.box(sl, (x, 21, 1.95), (x + 2, 23, 2.5), 'lamp', skip='sweud')
    seq = (0, .07, .14, .21, .28)
    def fire(t):
        p = {}; kick = 0
        for i, t0 in enumerate(seq):
            s = t - t0; z = track(s, (0, 0), (.025, 3, rise), (.06, 3), (.2, 0)) if s > 0 else 0; p[f'tube{i + 1}'] = {'pos': (0, 0, z)}; kick += z
        p['chest'] = {'pos': (0, 0, kick * .09), 'rot': (kick * .3, 0, 0)}; p['bellows'] = {'scale': (1, 1, track(t, (0, 1), (.3, .4, line), (.5, 1)))}; p['slit'] = {'scale': lit(t < .42)}
        return p
    m.motion('fire', .5, fire, 40, loop=False, shots=list(seq))
    m.motion('idle', 3., lambda t: {'slit': {'scale': lit(False)}, 'bellows': {'scale': (1, 1, .9 + .1 * math.cos(TAU * t / 3))}}, 12)
    m.save(particle='ward_bricks'); facing(m.id); sl.planes = []; m.save_item()


def lens_turret():
    """A stone post with one eye. The eye pushes out in three steps and burns."""
    m = Art('lens_turret', (1, 2, 1)); b = m.bone('base', baked=True); C = 23.2
    m.box(b, (1, 0, 1), (15, 3, 15), 'polished', skip='d'); m.box(b, (3, 3, 3), (13, 13, 13), 'bricks', skip='ud'); m.box(b, (2, 13, 2), (14, 15, 14), 'polished'); m.box(b, (5, 6, 2), (11, 10, 3), 'copper', skip='s')
    yaw = m.bone('yaw', None, (8, 15.5, 8)); m.box(yaw, (5, 15, 5), (11, 17, 11), 'iron', skip='ud')
    m.box(yaw, (1, 16, 3), (15, 18, 10), 'copper'); m.box(yaw, (1, 28, 3), (15, 30, 10), 'copper')
    for x in (1, 13): m.box(yaw, (x, 18, 3), (x + 2, 28, 10), 'copper', skip='ud')
    m.box(yaw, (1, 16, 10), (15, 30, 14), 'polished', faces={'north': 'void'}); m.box(yaw, (2, 30, 3), (14, 32, 13), 'polished')
    pitch = m.bone('pitch', yaw, (8, C, 8))
    for i, (r, z, k) in enumerate(((5, 4, 'iron'), (4, 3, 'copper'), (3, 2, 'iron'))):
        l = m.bone(f'lens{i + 1}', pitch, (8, 23, z)); m.box(l, (8 - r, 23 - r, z), (8 + r, 23 + r, 10), k, skip='s', marks={'north': [(1, 1, ['xxxx', 'x1xx', 'xxxx', 'xxxx'])]} if i == 2 else None)
        g = r if i < 2 else 2; m.box(m.bone(f'glow{i + 1}', l, (8, 23, z + 3)), (8 - g, 23 - g, z - .05), (8 + g, 23 + g, z + .4), 'lamp', skip='sweud')
    dark = {f'glow{i}': {'scale': lit(False)} for i in (1, 2)}
    m.motion('idle', 4., lambda t: {**dark, 'glow3': {'scale': (1, .5, 1)}}, 4)
    def fire(t):
        p = {}
        for i in range(3): s = .5 + .5 * math.sin(TAU * (t - .12 * i)); p[f'lens{i + 1}'] = {'pos': (0, 0, -(1.5, 3.5, 5.5)[i] - .5 * s)}
        return p
    m.motion('fire', 1., fire, 16)
    m.save(particle='ward_bricks'); facing(m.id)
    for i in (1, 2): m.at[f'glow{i}'].planes = []
    m.save_item()


def great_bell():
    """The ending: a stone gate with a stepped roof, and in it a copper bell two blocks wide."""
    m = Art('great_bell', (5, 6, 5)); base = m.bone('base', baked=True); PY = 68
    m.box(base, (-16, 0, -16), (32, 4, 32), 'polished', skip='d'); m.box(base, (-12, 4, -12), (28, 6, 28), 'planks', skip='d')
    fr = m.bone('frame')
    for a, c in (((-32, 0, -32), (48, 3, -16)), ((-32, 0, 32), (48, 3, 48)), ((-32, 0, -16), (-16, 3, 32)), ((32, 0, -16), (48, 3, 32))): m.box(fr, a, c, 'bricks', skip='d')
    for x in (-28, 32):
        m.box(fr, (x, 9, -8), (x + 12, 72, 24), 'bricks', skip='ud'); m.box(fr, (x - 2, 3, -10), (x + 14, 9, 26), 'polished', skip='d'); m.box(fr, (x - 2, 72, -10), (x + 14, 78, 26), 'polished', skip='u')
    m.box(fr, (-30, 78, -10), (46, 84, 26), 'bricks', skip='u'); m.box(fr, (-32, 84, -16), (48, 89, 32), 'polished'); m.box(fr, (-26, 89, -8), (42, 93, 24), 'bricks', faces={'up': 'polished'}, skip='d'); m.box(fr, (-18, 93, 0), (34, 96, 16), 'copper', skip='d')
    m.box(fr, (-25, 14, -9), (-19, 19, -8), 'copper', skip='s')
    sl = m.bone('slit', None, (8, 60, 8))
    for x in (-24, 36):
        for z, f in ((-8.05, 's'), (24.05, 'n')): m.box(sl, (x, 56, min(z, z - .5 if z > 0 else z)), (x + 4, 62, max(z, z + .5 if z < 0 else z)), 'lamp', skip=f + 'weud')
    bell = m.bone('bell', None, (8, PY, 8)); m.box(bell, (-14, 64, 4), (26, 72, 12), 'planks'); m.box(bell, (26, 66, 6), (31, 70, 10), 'iron', skip='w')
    for x in (-2, 14): m.box(bell, (x, 63, 3), (x + 4, 73, 13), 'iron')
    m.box(bell, (4, 60, 4), (12, 64, 12), 'copper', skip='ud')
    for (r, y0, y1) in ((6, 56, 60), (9, 48, 56), (12, 36, 48), (15, 31, 36)): m.box(bell, (8 - r, y0, 8 - r), (8 + r, y1, 8 + r), 'copper', faces={'down': 'void'} if r == 15 else None)
    cl = m.bone('clapper', bell, (8, 60, 8)); m.box(cl, (7, 31, 7), (9, 40, 9), 'iron', skip='ud'); m.box(cl, (5, 25, 5), (11, 31, 11), 'iron')
    wh = m.bone('wheel', None, (27, PY, 8))
    for z0, z1, h in ((4, 12, 9), (1, 4, 7), (12, 15, 7), (-1, 1, 4), (15, 17, 4)): m.box(wh, (26, PY - h, z0), (28, PY + h, z1), 'planks')
    pull = m.bone('pull', None, (27, 40, 18)); m.box(pull, (26, 24, 17), (28, 68, 19), 'posts', skip='d'); m.box(pull, (25, 17, 16), (29, 24, 20), 'iron')

    def swing(p, a, c, on):
        p['bell'] = {'rot': (a, 0, 0)}; p['wheel'] = {'rot': (a, 0, 0)}; p['clapper'] = {'rot': (c, 0, 0)}; p['pull'] = {'pos': (0, -9 * math.radians(a), 0)}; p['slit'] = {'scale': lit(on)}; return p
    m.motion('idle', 5., lambda t: swing({}, 1.3 * math.sin(TAU * t / 5), 1.6 * math.sin(TAU * t / 5 - 1), False), 20)
    P = 1.5; A = 17.
    def theta(t): return 54 * track(t, (0, 0), (1.5, 1), (3.9, 1), (6, 0)) * math.sin(TAU * t / P)
    def lag(t):      # the clapper hangs behind the bell until it lands on the far lip and rides with it
        rel = A * 50 / 27 * track(t, (0, 0), (1.5, 1), (4, 1), (6, 0)) * math.sin(TAU * t / P - 2.25); return max(-A, min(A, rel))
    ts = [i / 400 for i in range(2400)]; hits = [round(a, 2) for a, b_ in zip(ts, ts[1:]) if abs(lag(a)) < A <= abs(lag(b_))]
    m.motion('ring', 6., lambda t: swing({}, theta(t), lag(t), .1 < t < 5.8), 96, loop=False, hits=hits)
    m.save(particle='ward_bricks'); facing(m.id); sl.planes = []; m.save_item()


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
    marks = {    # each one's face: its eyes, and where its light runs (from row 4, column 1)
        'chipper': ('..............', '.acbbbbbbbbca.', '..............', '..00......00..', '..cb0....0bc..', '..ccb0..0bcc..'), 'ram': ('..000....000..', '..cb00..00bc..', '..ccb0..0bcc..', '..............', '..............', '0abbbccbbbbba0'),
        'lobber': ('..c..b..c..b..', '..b..a..b..a..', '..............', '..00......00..', '..cb0....0bc..', '..ccb0..0bcc..'), 'monolith': ('..000....000..', '..cb00..00bc..', '..ccb0..0bcc..', '......cb......', '......cb......', '......ba......', '......ba......')}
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
