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
    'teal': ['0d4a4c', '17807c', '2fb5ab', '8ff0df', 'dcfff7'],      # the Seam Heart and everything of it
    'bed': ['47463f', '5b5b54', '6e6f67', '80817a', '93938a', 'a8a79c'], 'oil': ['07070b', '101017', '1b1b26', '2b2c3d', '4a4d68', '8a8fb5'],
    'gold': ['5a3410', '8a571a', 'bd8226', 'e0ad3f', 'f6d672', 'fff3b8'], 'red': ['5e1416', '9c2320', 'd03a2c'], 'glass': ['1d4453', '2f6f86', '57a5b8', '8fd2da', 'c4f0ee', 'ffffff'], 'string': ['8a8471', 'c3bda4', 'e8e2cb'],
    'ash': ['2a2625', '423b39', '5d5450', '7c726c', 'a0958d', 'cbc1b7'],
    'o_iron': ['54302c', '8b5345', 'b97c62', 'd9a384', 'f4d3b6'], 'o_copper': ['5a2a1c', '9c4b2d', 'cf7040', 'f0a066', 'ffd09a'],
    'o_coal': ['0c0c12', '1b1c24', '2d2f39', '484c57', '7a808b'], 'o_stone': ['5a5a5e', '85858a', 'aaaaab', 'cbcbc8', 'ebebe4'],
}
GRADES = [
    (['272d3e', '3c4659', '53616f', '69798a', '8394a0', 'a8b8b4'], ['a5470a', 'ea851b', 'ffbb45', 'fff0b4']),   # slate, amber
    (['381a1e', '532825', '713c2f', '8c513a', 'a96b4b', 'c98d66'], ['a59a8c', 'd9d2c4', 'f6f1e6', 'ffffff']),   # clay, white
    (['766b66', '978c80', 'b5ab9a', 'cdc4b1', 'e0d9c8', 'f4f0e3'], ['74081f', 'c41537', 'f03e58', 'ffa3a6']),   # chalk, crimson
    (['07060d', '110f1d', '1c1a2d', '2a2840', '3f3c58', '605c7c'], ['0e6734', '20bf5b', '60f38b', 'd6ffd9']),   # obsidian, green
    (['0c0908', '171211', '241c1a', '352a27', '4f413c', '75655d'], ['a31c04', 'f04a08', 'ffa01e', 'ffee8c']),   # cinder: charred blackstone, lava. Models of its own, see CINDER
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
def m_horn(w, h, v): return toned('rock', [[3 if x == w - 1 or y == h - 1 else 4 if (x + y * 2) % 5 == 0 or x == w - 2 else 5 for x in range(w)] for y in range(h)])
def m_groove(w, h, v): return [[f'planks:{4 if x in (0, w - 1) else 0 if x == 1 else 1}' for x in range(w)] for y in range(h)]      # the channel the arrow lies in
def m_dark(w, h, v): return rivets(toned('deep', edges([[2 if (c + (x * 5 + y * 3) % 7 // 6) < 3 else 3 if c == 3 else 1 for x, c in enumerate(row)] for y, row in enumerate(crop(SHEET, w, h, v))], frame=True)), 'deep')      # blackened iron, riveted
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
    if min(w, h) < 3: return [[f'lamp:{max(2, 4 - (h - 1 - y) - x // 2)}' for x in range(w)] for y in range(h)]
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
LIT = {'glow', 'lamp', 'teal'}


# Cinder, the Skarn of the Nether: coal that still burns. Lava runs in a net of cracks; a face that shows any is drawn bright as a whole
# (its rock is so dark that this only reads as heat). Backs and tops lie under pale ash, so it stands out from basalt and obsidian alike.
VEINS_ = ('.....b..........', '.....cb......a..', '......c......b..', '.....bc.....bb..', 'b...bd......c...', 'cb.bcdcb...bc...', '.ccc...ccbbcd...', '..........cdccb.',
          '..........b...cc', '.........bb....c', 'b........c......', 'cb......bc......', '.cb.....c.......', '..cbbccd........', '.....bc.........', '.....b..........')


def veined(t, w, h, v, all_=False):
    """Draws the net of cracks over a face; faces too small for it stay plain rock."""
    if not w or not all_ and (w * h < 24 or min(w, h) < 3): return t
    ox, oy = ((3, 4), (9, 0), (0, 8), (6, 11))[(v + w) % 4]
    for y in range(h):
        for x in range(w):
            c = VEINS_[(y + oy) % 16][(x + ox) % 16]
            if c != '.': t[y][x] = f'glow:{"abcd".index(c)}'
            elif VEINS_[(y + oy - 1) % 16][(x + ox) % 16] in 'cd': t[y][x] = 'rock:0'
            elif VEINS_[(y + oy + 1) % 16][(x + ox) % 16] in 'cd' and t[y][x].startswith('rock'): t[y][x] = 'rock:3'
    return t


def c_char(w, h, v): return veined(toned('rock', edges([[max(0, k - 1) for k in row] for row in crop(GRIT, w, h, v)])), w, h, v)
def c_ash(w, h, v): return [[f'ash:{k}' if k > 1 else f'rock:{k + 2}' for k in row] for row in edges([[min(5, k + 1) for k in row] for row in crop(GRIT, w, h, v)])]
def c_belly(w, h, v): return [[c if c.startswith('glow') and c < 'glow:2' else 'glow:1' if c.startswith('glow') else f'rock:{min(1, int(c[-1]))}' for c in row] for row in c_char(w, h, v)]


def c_basalt(w, h, v):
    """Columns three or four pixels wide, lit on their left, broken off at different heights; embers deep in some of the gaps."""
    t, x, n = [[None] * w for _ in range(h)], -(v % 2), v
    while x < w:
        cw = (4, 3, 4, 3, 5)[n % 5]; tone = (2, 1, 3, 2)[n % 4]; hot = n % 2 == 0 and h > 5
        for i in range(cw):
            if not 0 <= x + i < w: continue
            for y in range(h):
                k = 'rock:0' if i == cw - 1 else f'ash:{min(5, max(0, tone + (1 if i == 0 else -1 if i == cw - 2 and cw > 3 else 0) + (1 if y == 0 else -1 if (y * 3 + n * 5) % 11 == 0 else 0)))}'
                if i == cw - 1 and hot and y > h * .3: k = f'glow:{0 if y < h * .55 else 1 if y < h * .85 or h < 8 else 2}'
                t[y][x + i] = k
        x += cw; n += 1
    return t


def c_lava(w, h, v):
    """Running lava: bright streams, a few rafts of black crust."""
    g, k = crop(GRIT, w, h, v), crop(ROCK, w, h, v + 1); return [['rock:1' if k[y][x] < 1 else f'glow:{min(3, max(1, g[y][x]))}' for x in range(w)] for y in range(h)]


def c_eye(w, h, v): return [[f'glow:{3 if y < h - 1 else 2}' for x in range(w)] for y in range(h)]


def c_magma(w, h, v, crust=.5):
    """A lance of lava with a skin of black crust that has burst open."""
    t = m_crystal(w, h, v); gone = lambda x, y: int(GRIT[((y + (x % 2)) // 2 + v * 5) % 16][(x // 2 + v * 3) % 16]) + 2.2 * (1 - (y + .5) / h)      # bare at the tip, whole at the root
    for y in range(h):
        for x in range(w):
            if gone(x, y) < 1.3 + 2 * crust: t[y][x] = f'rock:{1 + (x + 2 * y) % 2 * (gone(x, y - 1) >= 1.3 + 2 * crust)}'
    return t


def c_hot(w, h, v):
    """A basalt horn whose tip has been in the fire."""
    t = c_basalt(w, h, v); d = lambda x, y: y + (x * 5 + v * 3) % 3 - (2 if h < 6 else 0)
    if h == 4: return t
    return [[f'glow:{3 if d(x, y) < 1 else 2 if d(x, y) < 3 else 1 if d(x, y) < 4 else 0}' if d(x, y) < 5 else t[y][x] for x in range(w)] for y in range(h)]


def c_den(w, h, v): k = crop(ROCK, w, h, v); return [['glow:0' if k[y][x] < 1 and (x * 7 + y * 3) % 4 == 0 else f'void:{1 if k[y][x] > 2 else 0}' for x in range(w)] for y in range(h)]


CINDER = {**MATS, 'rock': (c_char, c_ash, c_belly), 'plain': (c_char, c_ash, c_belly), 'strata': (c_basalt, c_ash, c_belly), 'under': (c_belly,) * 3, 'pale': (lambda w, h, v: veined(c_basalt(w, h, v), w, h, v), c_ash, c_belly),
          'chalky': (lambda w, h, v: veined(c_char(w, h, v), w, h, v + 1, True),) * 3, 'face': (lambda w, h, v: toned('rock', edges([[max(0, k - 1) for k in row] for row in crop(GRIT, w, h, v)])),) * 3, 'horn': (c_hot, c_hot, c_basalt), 'seam': (c_lava,) * 3, 'eye': (c_eye,) * 3, 'crystal': (c_magma,) * 3, 'tip': (lambda w, h, v: c_magma(w, h, v, 0),) * 3, 'void': (c_den,) * 3}
def g_bricks(w, h, v):
    """Dressed stone in uneven courses; here and there the joint between two stones shines."""
    t = toned('rock', edges(ashlar(w, h, v), 0, 1))
    for y in range(h):
        for x in range(w):
            if t[y][x] == 'rock:0' and 1 < x < w - 2 and 1 < y < h - 1 and (((x + 3 * (y // 5)) // 9) * 5 + (y // 5) * 2 + v) % 3 == 0: t[y][x] = f'glow:{1 if (x * 3 + y) % 5 else 2}'
    return t


def g_smooth(w, h, v): return toned('rock', slabs(w, h, v, 2, 3))
def g_light(w, h, v): return toned('rock', slabs(w, h, v, 3, 4))
def g_top(w, h, v): return toned('rock', slabs(w, h, v, 3, 4))
GUARD = {**MATS, 'rock': (g_bricks, g_top, m_under), 'plain': (g_smooth, g_top, m_under), 'strata': (g_bricks, g_top, m_under), 'pale': (g_light, g_light, m_under), 'horn': (g_light,) * 3, 'face': (g_smooth,) * 3}

SPARK = ('..b..', '.b...', '.bc.b', 'bccb.', 'bcdcb', '.cdc.')
FLAME = ('...b...', '..b....', '..bb.b.', '.bcb.b.', '.bccbb.', 'bbcdcb.', 'bcddccb', 'bcdddcb', '.cdddc.')

def colour(token, grade):
    ramp, k = token.split(':'); return (GRADES[grade][0] if ramp == 'rock' else GRADES[grade][1] if ramp == 'glow' else RAMPS[ramp])[int(k)]


BIG_SHEETS = True       # a set is one sheet of up to 256 x 256 px a grade, not hundreds of files of 16 x 16. The game shows the same
                        # either way; the mock page (tools/mock/build.py) cuts the sheets into tiles for itself.


class Sheets:
    """Packs painted faces into 16 px cells: equal pieces are stored once. Graded ones are written four times.
    A tone of None is a hole (alpha 0): entities are drawn cut out, so a thin thing can be one drawing instead of many boxes.
    side: cells along one side of a big sheet."""
    def __init__(self, works='ward', side=4): self.works, self.side, self.sheets, self.seen = works, side, {}, {}

    def kind(self, px):
        if self.works.startswith('skarn_'): return self.works      # sets with one look, no grades
        ramps = [c.split(':')[0] for row in px for c in row if c]
        if 'rock' in ramps or 'glow' in ramps: return 'skarn' if 'rock' in ramps or BIG_SHEETS else 'skarn_light'
        return self.works + '_light' if ramps[0] == 'lamp' and not BIG_SHEETS else self.works

    def put(self, px):
        """Stores a piece: (texture, x, y, size of the texture in px)."""
        key = tuple(map(tuple, px))
        if key in self.seen: return self.seen[key]
        h, w = len(px), len(px[0]); kind = self.kind(px); pages = self.sheets.setdefault(kind, [])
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
        g = '_g0' if kind in ('skarn', 'skarn_light') else ''
        if BIG_SHEETS: N = self.side; k, c = divmod(n, N * N); out = (f'{kind}_sheet{k + 1 if k else ""}{g}', c % N * 16 + spot[0], c // N * 16 + spot[1], N * 16)
        else: out = (f'{kind}_{n:02d}{g}', *spot, 16)
        self.seen[key] = out; return out

    def tone(self, tex, u, v):
        """The tone painted at a point of a texture."""
        if BIG_SHEETS:
            kind, k = re.fullmatch(r'(.+)_sheet(\d*)(?:_g0)?', tex).groups(); N = self.side; x, y = int(u * N), int(v * N); return self.sheets[kind][(int(k or 1) - 1) * N * N + y // 16 * N + x // 16]['px'].get((x % 16, y % 16))
        kind, n = re.fullmatch(r'(.+)_(\d+)(?:_g0)?', tex).groups(); return self.sheets[kind][int(n)]['px'].get((int(u), int(v)))

    def write(self):
        names = {'ward': 'skarn|skarn_light|ward|ward_light', 'skarn_cinder': 'skarn_cinder'}.get(self.works, f'{self.works}|{self.works}_light')
        for old in glob.glob(os.path.join(ASSETS, 'textures/block/*.png')):      # from an earlier run
            if re.fullmatch(rf'({names})_(\d\d+|sheet\d*)(_g\d)?\.png', os.path.basename(old)): os.remove(old)
        for kind, pages in self.sheets.items():
            graded = kind in ('skarn', 'skarn_light'); N = self.side if BIG_SHEETS else 1
            for k in range(0, len(pages), N * N):
                for g in range(4) if graded else (4,):
                    img = Image.new('RGBA', (N * 16, N * 16))
                    for c, page in enumerate(pages[k:k + N * N]):
                        fill = next(c_ for c_ in page['px'].values() if c_)      # a hole keeps its neighbours' colour: no dark fringes from afar
                        for y in range(16):
                            for x in range(16): t = page['px'].get((x, y), fill); img.putpixel((c % N * 16 + x, c // N * 16 + y), rgb(colour(t or fill, g), 255 if t else 0))
                    save_tex(f'{kind}_' + (f'sheet{k // (N * N) + 1 if k else ""}' if BIG_SHEETS else f'{k:02d}') + (f'_g{g}' if graded else ''), img)

SHEETS = Sheets(side=16)
CINDERS = Sheets('skarn_cinder', side=16)
GUARDS = Sheets('skarn_guard', side=16)


def paint(fn, h=16):
    img = Image.new('RGBA', (16, h))
    for y in range(h):
        for x in range(16): c = fn(x, y); img.putpixel((x, y), rgb(c[:6], 0 if c.endswith('-') else 255))
    return img


# ------------------------------------------------------------------ shapes
class Art(Model):
    """A model of whole-pixel boxes, every face painted at 16 px a block for exactly its size."""
    sheets = SHEETS
    skin = ''        # 'cinder' while the Nether's models are made: the same builders, other materials, a few shapes more

    guard = False    # True while the Stone Guards are made: the same again in dressed stone with turquoise seams

    def __init__(self, id, size=(1, 1, 1)):
        self.base = id
        if self.guard: id = id.replace('skarn_', 'guard_'); self.sheets = GUARDS
        if self.skin and isinstance(self.sheets, Sheets) and self.sheets is SHEETS: self.sheets = CINDERS
        super().__init__(id.removesuffix('_far') + '_cinder' + ('_far' if id.endswith('_far') else '') if self.skin and not id.removesuffix('_far').endswith('_cinder') else id, size); self.at = {}

    def _quad(self, bone, tex, n, pts, g):
        r = lambda k, d=3: int(k) if float(k).is_integer() else round(float(k), d)
        bone.quads.append({'t': tex, 'n': [r(k) for k in n], 'g': g, 'v': [k for p, u, v in pts for k in (*map(r, p), r(u, 5), r(v, 5))]})

    # ---- what only Cinder has
    def columns(self, bone, at, mat='strata'):
        """Basalt columns of different heights: at = [(x, z, width, depth, from y, to y)]."""
        for x, z, w, d, y0, y1 in at: self.box(bone, (x, y0, z), (x + w, y1, z + d), mat, skip='d')

    def flame(self, parent, at, up=True, small=False):
        """A tongue of fire: two crossed drawings. up False: it streams back from `at` (to the south). motion() lets it flicker."""
        x, y, z = at; n = sum(b.name.startswith('flame') for b in self.bones) + 1; b = self.bone(f'flame{n}', parent, at); F = SPARK if small else FLAME; W, H = len(F[0]), len(F)
        if up: self.card(b, F, (x - W / 2, y, z - .05), 'z', .1, g=1); self.card(b, F, (x - .05, y, z - W / 2), 'x', .1, g=1)
        else: back = [''.join(r[i] for r in F[::-1]) for i in range(W)]; self.card(b, back, (x - .05, y - W / 2, z), 'x', .1, g=1); self.card(b, F[::-1], (x - W / 2, y - .05, z), 'y', .1, g=1)

    def marks_(self, **at):
        """Bones without quads where smoke rises and embers fall: smoke1=('parent', (x, y, z))."""
        for n, (parent, p) in at.items(): self.bone(n, parent, p)

    def bone(self, name, parent=None, pivot=(8, 0, 8), rot=(0, 0, 0), baked=False):
        b = self.at[name] = super().bone(name, parent, pivot, rot, baked); b.planes = []      # faces for block and item models
        return b

    def box(self, bone, a, b, mat='rock', skip='', faces=None, marks=None, v=0):
        """A cuboid. faces: {'north': material} for single faces. marks: {'north': [(x, y, rows)]}, painted over, from the face's
        top left; rows hold tone digits of the material's ramp, '.' leaves the pixel. v: which part of the master tiles to use."""
        a, b = tuple(map(float, a)), tuple(map(float, b))
        for f in FACES:
            if f[0] in skip: continue
            k = (faces or {}).get(f, mat)
            if getattr(self, 'skin', '') and k in ('plain', 'rock') and any(len(row.strip('.')) > 5 for _, _, rows in (marks or {}).get(f, ()) for row in rows): k = 'face'
            n, c, (w, h) = _face(f, a, b); w, h = max(1, round(w)), max(1, round(h))
            px = (CINDER if getattr(self, 'skin', '') else GUARD if getattr(self, 'guard', False) else MATS)[k][1 if f == 'up' else 2 if f == 'down' else 0](w, h, v + (1 if f in ('west', 'east') else 0))
            for mx, my, rows in (marks or {}).get(f, ()):
                ramp = 'rock' if getattr(self, 'skin', '') else px[0][0].split(':')[0]
                for y, row in enumerate(rows):
                    for x, t in enumerate(row):
                        if t != '.' and my + y < h and mx + x < w: px[my + y][mx + x] = f'{ramp}:{t}' if t.isdigit() else {'a': 'glow:0', 'b': 'glow:1', 'c': 'glow:2', 'd': 'glow:3', 'x': 'void:0'}[t]
            self._paint(bone, f, a, b, px, 1 if k in GLOWING else 0)

    def _paint(self, bone, f, a, b, px, g=0):
        """Lays a painted tone grid on face f of the box a..b, cut into pieces of at most 16 dots."""
        n, c, _ = _face(f, a, b); h, w = len(px), len(px[0])
        if getattr(self, 'guard', False):      # stone for rock, turquoise for the glow, and where a face has both the light is a skin of its own
            px = [[c_ and ('stone:' + c_[-1] if c_[:4] == 'rock' else f'teal:{min(4, int(c_[-1]) + 1)}' if c_[:4] == 'glow' else c_) for c_ in row] for row in px]; lit = lambda c_: bool(c_) and c_[:4] == 'teal'; some = [c_ for row in px for c_ in row if c_]
            if not g and any(map(lit, some)) and not all(map(lit, some)):
                o = mul(n, .1); self._paint(bone, f, add(a, o), add(b, o), [[c_ if lit(c_) else None for c_ in row] for row in px], 1); px = [['stone:0' if lit(c_) else c_ for c_ in row] for row in px]
        if getattr(self, 'skin', ''): g = g or int(any(c_ and c_[:4] == 'glow' for row in px for c_ in row))
        for y0 in range(0, h, 16):
            for x0 in range(0, w, 16):
                w1, h1 = min(16, w - x0), min(16, h - y0); part = [row[x0:x0 + w1] for row in px[y0:y0 + h1]]
                if not any(map(any, part)): continue
                t, u, t_v, size = self.sheets.put(part); z = 16 / size
                q = lambda s, r: mix(mix(c[0], c[1], s / w), mix(c[3], c[2], s / w), 1 - r / h); e = .01
                p = [q(x0, y0 + h1), q(x0 + w1, y0 + h1), q(x0 + w1, y0), q(x0, y0)]; uv = ((u + e) * z, (t_v + e) * z, (u + w1 - e) * z, (t_v + h1 - e) * z)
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

    def card(self, bone, rows, at, axis='z', thick=1, ramp='rock', legend=None, back=True, g=0):
        """A drawing with holes as two sheets `thick` px apart, two quads in all. Same rows and sides as picture(); moving bones only."""
        legend = {**{'a': 'glow:0', 'b': 'glow:1', 'c': 'glow:2', 'd': 'glow:3', 'x': 'void:0', '.': None}, **({'5': 'glow:2', '4': 'ash:1', '3': 'glow:0', '1': 'glow:1'} if self.skin and ramp == 'rock' else {}), **(legend or {})}
        px = [[legend[t] if t in legend else f'{ramp}:{t}' for t in row] for row in rows]; h, w = len(px), len(px[0])
        size = {'z': (w, h, thick), 'x': (thick, h, w), 'y': (w, thick, h)}[axis]; b = add(at, size); one, two = {'z': ('north', 'south'), 'x': ('west', 'east'), 'y': ('up', 'down')}[axis]
        self._paint(bone, one, at, b, px, g)
        if back: self._paint(bone, two, at, b, [r[::-1] for r in px] if axis != 'y' else px[::-1], g)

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

    def voxels(self, bone, cells, at, mat, c=4, big=(4, 4)):
        """A rounded rock as a set of c px cells. mat(cell, face) names the material of an open face, or None to leave it out.
        Neighbouring faces join into stones of at most big = (across, up) cells."""
        step = {'north': (0, 0, -1), 'south': (0, 0, 1), 'west': (-1, 0, 0), 'east': (1, 0, 0), 'up': (0, 1, 0), 'down': (0, -1, 0)}
        for f, n in step.items():
            u, v = {'x': (2, 1), 'y': (0, 2), 'z': (0, 1)}['xyz'[[abs(k) for k in n].index(1)]]; todo = {}
            for q in cells:
                if add(q, n) not in cells and mat(q, f): todo[q] = mat(q, f)
            while todo:
                q = min(todo, key=lambda k: (k[1], k[2], k[0])); m = todo[q]; go = lambda k, a, b: tuple(w + (a if i == u else b if i == v else 0) for i, w in enumerate(k)); w = h = 1
                lim = big
                while w < lim[0] and todo.get(go(q, w, 0)) == m: w += 1
                while h < lim[1] and all(todo.get(go(q, k, h)) == m for k in range(w)): h += 1
                for a in range(w):
                    for b in range(h): del todo[go(q, a, b)]
                lo, hi = add(at, mul(q, c)), add(at, mul(add(go(q, w - 1, h - 1), (1, 1, 1)), c)); _, _, (pw, ph) = _face(f, lo, hi); pw, ph = round(pw), round(ph)
                self._paint(bone, f, lo, hi, (CINDER if self.skin else MATS)[m][1 if f == 'up' else 2 if f == 'down' else 0](pw, ph, (q[0] + q[1] + q[2]) % 2), 1 if m in GLOWING else 0)

    def spike(self, name, at, lean, sizes, parent=None):
        """A crystal spike: stepped boxes along its own axis, leaning `lean` degrees (x, y, z) from upright."""
        b = self.bone(name, parent, at, lean); x, y, z = at; h = -2
        for i, (w, l) in enumerate(sizes): self.box(b, (x - w / 2, y + h, z - w / 2), (x + w / 2, y + h + l, z + w / 2), 'tip' if self.skin and i and i == len(sizes) - 1 else 'crystal', skip='d'); h += l
        return b

    def ride(self, pose, name, on, turn=(0, 0, 0), k=1.):
        """Carries an unparented limb along with bone `on`, turned a little; k < 1 blends from where the pose has it."""
        M, o = self.world(pose, on); b = self.at[name]; was = dict(pose.get(name, {'rot': (0, 0, 0), 'pos': (0, 0, 0)}))
        self.place(pose, name, mm(M, rot(turn)), add(o, mv(M, sub(b.pivot, self.at[on].pivot))))
        if k < 1: now = pose[name]; pose[name] = {q: mix(tuple(was[q]), tuple(now[q]), max(0., k)) for q in ('rot', 'pos')}

    def spin(self, pose, deg, centre):
        """Turns the whole pose about an upright line through centre."""
        M = rot((0, deg, 0))
        for b in self.bones:
            if b.parent or not b.quads and not self.kids(b.name): continue
            m, o = self.world(pose, b.name); self.place(pose, b.name, mm(M, m), add(centre, mv(M, sub(o, centre))))

    def hanging(self, length, pose, n):
        """Three loops on a train's side: `hang` (it stands or creeps), `hang_left` and `hang_right` (it runs; the body trails to that side)."""
        for name, side in (('hang', 0), ('hang_left', -1), ('hang_right', 1)): self.motion(name, length, lambda t: pose(t, side), n)

    def eyes(self, bone, z, y, xs, rows=('##.', '###'), mat='seam'):
        """Two glowing slots on a north face: xs = their low x; rows drawn for the eye on the viewer's left and mirrored."""
        for i, x0 in enumerate(xs):
            h, w = len(rows), len(rows[0]); px = CINDER['eye'][0](w, h, i) if self.skin else MATS[mat][0](w, h, i)
            self._paint(bone, 'north', (x0, y, z - .05), (x0 + w, y + h, z), [[c if k == '#' else None for c, k in zip(a, b if i else b[::-1])] for a, b in zip(px, rows)], 1)

    def _elements(self, bones):
        """Vanilla elements: one for each painted piece, flat, with the quads' own UVs."""
        out, texs = [], {}
        for bone in bones:
            for f, lo, hi, t, uv, g in bone.planes:
                e = {'from': [round(k, 3) for k in lo], 'to': [round(k, 3) for k in hi], 'faces': {f: {'uv': [round(k, 5) for k in uv], 'texture': '#' + texs.setdefault(t, f't{len(texs)}')}}}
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
        for i, f in enumerate(b.name for b in self.bones if b.name.startswith('flame')):
            for t, p in zip(ts, poses): k = max(1, round(length * (3 + i % 2))); q = TAU * k * t / length + i * 2; a = max(.01, 1 - t / length * 1.6) if name == 'death' else ease((t - 2) / .5) + .01 if name == 'grow' else 1; p[f] = {**p.get(f, {}), 'scale': (a * (1 + .1 * math.sin(q * 2)), a * (1 + .22 * math.sin(q)), a * (1 + .1 * math.sin(q * 2)))}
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

    def moment(self, anim, t):
        """The pose an animation has at time t."""
        p = {}
        for c in self.anims[anim]['channels']: p.setdefault(c['bone'], {})[c['prop']] = track(t, *[(k[0], tuple(map(float, k[1:])), line) for k in c['keys']])
        return p

    def seen(self, pose, bones, f, a, b, most=16):
        """What face f of the box a..b would show of these bones from outside: (tones with holes, glowing tones). At most `most` dots a side."""
        n, c, (w, h) = _face(f, a, b); W, H = [max(1, round(k * min(1, most / max(w, h)))) for k in (w, h)]; o, U, V = c[3], sub(c[2], c[3]), sub(c[0], c[3]); du, dv = (sum(k * k for k in q) for q in (U, V))
        dot = lambda p, q: sum(i * j for i, j in zip(p, q)); best = {}
        for name in bones:
            M, at = self.world(pose, name); k = self.at[name]; size = pose.get(name, {}).get('scale', (1, 1, 1))
            for q in k.quads:
                if dot(mv(M, tuple(q['n'])), n) < .2 or min(size) < .1: continue
                P = [add(mv(M, sub(tuple(q['v'][i:i + 3]), k.pivot)), at) for i in (0, 5, 15)]; uv = [q['v'][i + 3:i + 5] for i in (0, 5, 15)]
                S = [(dot(sub(p, o), U) / du * W, dot(sub(p, o), V) / dv * H, dot(p, n)) for p in P]; (x0, y0, z0), e, g = S[0], sub(S[1], S[0]), sub(S[2], S[0]); det = e[0] * g[1] - e[1] * g[0]
                if abs(det) < 1e-6: continue
                xs, ys = [(S[0][i], S[1][i], S[2][i], S[1][i] + S[2][i] - S[0][i]) for i in (0, 1)]
                for y in range(max(0, math.floor(min(ys))), min(H, math.ceil(max(ys)) + 1)):
                    for x in range(max(0, math.floor(min(xs))), min(W, math.ceil(max(xs)) + 1)):
                        dx, dy = x + .5 - x0, y + .5 - y0; i, j = (dx * g[1] - dy * g[0]) / det, (e[0] * dy - e[1] * dx) / det
                        if not (-1e-6 <= i <= 1 and -1e-6 <= j <= 1): continue
                        z = z0 + e[2] * i + g[2] * j; c_ = self.sheets.tone(q['t'], *[uv[0][r] + (uv[1][r] - uv[0][r]) * i + (uv[2][r] - uv[0][r]) * j for r in (0, 1)])
                        if c_ and z > best.get((x, y), (-1e9,))[0]: best[x, y] = (z, c_, q['g'])
        grid_ = lambda ok: [[best[x, y][1] if (x, y) in best and ok(best[x, y]) else None for x in range(W)] for y in range(H)]
        return grid_(lambda q: True), grid_(lambda q: q[2])

    def far(self, parts, steps=(), step_from=(), half=.5, glow=()):
        """`<id>_far`: a few plain boxes that wear pictures of the near model. parts: [(from, to, bones, faces, solid)]; solid fills holes.
        steps: a skirt (from, to, faces) round the legs, once for each half of the walk: bones step1 and step2 take turns.
        glow: (from, to, bones) north faces whose light is drawn again at full brightness."""
        f = Art(self.id + '_far', self.size); body = f.bone('body'); letter = {k[0]: k for k in FACES}; rest = self.moment('idle', 0)
        for a, b, bones, faces, solid in parts:
            for k in faces:
                px, _ = self.seen(rest, bones, letter[k], a, b)
                if solid: px = [[c or 'rock:2' for c in row] for row in px]
                f._paint(body, letter[k], a, b, px, 0)
        for a, b, bones in glow: f._paint(body, 'north', (a[0], a[1], a[2] - .1), b, self.seen(rest, bones, 'north', a, b)[1], 1)
        L = self.anims['walk']['length']
        for i in (0, 1):
            g = f.bone(f'step{i + 1}', None, (8, 0, 8)); pose = self.moment('walk', L * half * i)
            for a, b, faces in steps:
                for k in faces: f._paint(g, letter[k], a, b, self.seen(pose, step_from, letter[k], a, b)[0], 0)
        off, on = (.01,) * 3, (1, 1, 1); keys = lambda p, q: [(0, *p), (L / 2 - .001, *p), (L / 2, *q), (L - .001, *q), (L, *p)]
        f.anim('walk', L, [('step1', 'scale', keys(on, off), 'linear'), ('step2', 'scale', keys(off, on), 'linear'), ('body', 'pos', [(0, 0, 0, 0), (L / 4, 0, .8, 0), (L / 2, 0, 0, 0), (3 * L / 4, 0, .8, 0), (L, 0, 0, 0)], 'smooth')])
        f.anims['walk']['stride'] = self.anims['walk']['stride']
        f.anim('idle', 1., [('step2', 'scale', [(0, *off), (1, *off)], 'linear')]); b0 = self.at['body']
        for n in ('hang', 'hang_left', 'hang_right'):
            if n not in self.anims: continue
            T = self.anims[n]['length']; keys = {'body': ([], []), 'step1': ([], [])}
            for t in (0, T / 2, T):
                p = {}; m, o = self.world(self.moment(n, t % T), 'body')
                for k, c in (('body', f.at['body'].pivot), ('step1', f.at['step1'].pivot)): f.place(p, k, m, add(o, mv(m, sub(c, b0.pivot)))); keys[k][0].append((t, *p[k]['rot'])); keys[k][1].append((t, *p[k]['pos']))
            f.anim(n, T, [(k, c, v, 'linear') for k, (r_, q_) in keys.items() for c, v in (('rot', r_), ('pos', q_))] + [('step2', 'scale', [(0, *off), (T, *off)], 'linear')])
        f.save(block_model=False)

    def collapse(self, length, order, spread=6., pop=4., snuff=(), flat=None, n=30, stagger=.25, g=420., delay=None, also=None):
        """Death: each stone in `order` (parents first) lets go in turn, drops, knocks on the ground and lies still.
        snuff: glowing bones that go out. flat: {bone: final world rotation}. delay: {bone: seconds before it lets go}.
        also(t): a pose for bones outside `order`."""
        r = rng('death:' + self.base); plan = {}; loose = set(order)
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
            p = also(t) if also else {}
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
            row += '.' if r > gum + (h + .45) * k ** .8 else '0' if r < 1.5 else '5' if r > gum - .2 else '1' if r > gum - 1.1 and (i + j) % 3 == 0 else '5' if abs(x + y) < 1.6 else '4' if x - y > -3 else '3'
        rows.append(row)
    return rows


def fork(m, b, x, y, z, w, h, t=2):
    """A copper tuning fork standing on its stem, seen from the front: what every guard carries."""
    m.box(b, (x - t / 2, y, z - t / 2), (x + t / 2, y + h * .22, z + t / 2), 'copper', skip='d'); m.box(b, (x - w / 2, y + h * .22, z - t / 2), (x + w / 2, y + h * .22 + t, z + t / 2), 'copper')
    for s in (-1, 1): a, c = sorted((x + s * w / 2, x + s * (w / 2 - t))); m.box(b, (a, y + h * .22 + t, z - t / 2), (c, y + h, z + t / 2), 'copper', skip='d'); m.box(b, (a - .3, y + h, z - t / 2 - .3), (c + .3, y + h + t, z + t / 2 + .3), 'seam', skip='d')


def bell(m, b, x, y, z, r):
    """A small gold bell hanging from (x, y, z)."""
    m.box(b, (x - 1, y - 1, z - 1), (x + 1, y, z + 1), 'iron', skip='ud'); m.box(b, (x - r + 1, y - r - 1, z - r + 1), (x + r - 1, y - 1, z + r - 1), 'gold'); m.box(b, (x - r, y - r - 3, z - r), (x + r, y - r - 1, z + r), 'gold_band'); m.box(b, (x - 1, y - r - 4, z - 1), (x + 1, y - r - 3, z + 1), 'dark', skip='u')


def split_(w, h, seed):
    """A dark crack with a few chips out of its edges, on a sheet with holes."""
    r = rng(f'split {seed}'); g = [[None] * w for _ in range(h)]; x = w * r.uniform(.3, .7)
    for y in range(h):
        x = clamp(x + r.choice((-1.6, -.8, 0, .8, 1.6)), 1, w - 2)
        for q in range(-1, 2):
            if q == 0 or r.random() < .45: g[y][int(x) + q] = 'void:0' if q == 0 else 'stone:0'
        if r.random() < .14: k = r.choice((-1, 1)); [g[min(h - 1, y + j // 2)].__setitem__(int(clamp(x + k * j, 0, w - 1)), 'void:0') for j in range(1, r.randint(4, 7))]
    return g


def battered(m, faces):
    """`cracks`: splits and missing corners drawn over the stone; the game shows it on a badly hurt guard. faces: (face, from, to)."""
    b = m.bone('cracks', 'body', m.at['body'].pivot)
    for i, (f, a, c) in enumerate(faces):
        n, _, (w, h) = _face(f, a, c); o = mul(n, .22); px = split_(round(w), round(h), f'{m.id} {i}')
        for k in range(3 + i % 2):       # a corner gone
            for j in range(4 + i % 2 - k): px[k][j if i % 3 else round(w) - 1 - j] = 'void:0' if j + k < 3 else 'stone:0'
        m._paint(b, f, add(tuple(map(float, a)), o), add(tuple(map(float, c)), o), px)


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
    disc = m.bone('disc', body, (8, 14, 10)); m.card(disc, saw(16, 8, 3.2), (7.5, 6, 2), 'x', 1); m.box(disc, (7.5, 10, 6), (8.5, 18, 14), 'plain', skip='we')      # teeth are a cut-out; the rim gives the plate its thickness
    head = m.bone('head', body, (8, 9, 2))
    m.box(head, (4, 6, -6), (12, 13, 1), 'plain', marks={'north': [(0, 0, ['44433444']), (0, 1, ['00000000', '00033000', '00033000'])]})
    m.box(head, (5, 5, -9), (11, 9, -6), 'plain', skip='s', marks={'north': [(2, 0, ['00']), (0, 2, ['000000'])], 'up': [(2, 2, ['00'])]}); m.box(head, (3, 12, -7), (13, 14, -3), 'strata')
    m.eyes(m.bone('eyes', head, (8, 10.5, -6)), -6, 9, (4, 9), ('#..', '##.', '.##'))
    for x in (4, 10): m.box(head, (x, 14, -3), (x + 2, 17, -1), 'plain', skip='d')
    tail = m.bone('tail', body, (8, 8, 17)); m.box(tail, (7, 7, 16), (9, 9, 21), 'plain', skip='n'); m.box(tail, (7, 9, 19), (9, 14, 21), 'pale', skip='d')

    if m.skin:      # a mane of basalt, a tail that burns
        m.columns(body, ((3, 11, 3, 3, 10, 13), (10, 12, 3, 3, 10, 14))); m.flame(tail, (8, 13, 20), small=True)
        m.marks_(smoke1=(body, (8, 12, 8)), smoke2=(body, (8, 11, 2)), ember1=(body, (8, 4, 5)), ember2=(body, (8, 4, 14)))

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

    def hang(t, side):      # jaws shut on the car's edge, fore paws against its side; it tugs like a dog while the saw runs
        a = TAU * t / .6; p = {'disc': {'rot': (-1800 * t, 0, 0)}}; tug = math.sin(2 * a); lift = 20 if not side else 10
        B = rot((lift + 3 * tug, (0 if side else 5) * math.sin(a), 4 * math.sin(a) - 9 * side)); H = (-lift * .8 - 3 * tug, 7 * math.sin(a), 8 * math.sin(a)); hp = m.at['head'].pivot; P = m.at['body'].pivot
        rel = mv(B, add(sub(hp, P), mv(rot(H), sub((8, 7, -9), hp)))); m.place(p, 'body', B, sub((8, 14, -8.5), rel)); p['head'] = {'rot': H}; p['tail'] = {'rot': (-20 * side * side + 14 * math.sin(a - 1), 18 * math.sin(a), 0)}
        for i in (0, 1): m.ride(p, f'leg{i + 1}', 'body', (62 - lift + 14 * math.sin(a + math.pi * i), 0, 0))
        for i in (2, 3):
            m.ride(p, f'leg{i + 1}', 'body', (-62 + 26 * math.sin(a + math.pi * i), 0, 0))
            if not side: y = p[f'leg{i + 1}']['pos'][1] + 5.5; w = math.degrees(math.acos(clamp(y / 6.2, .2, 1))); k = math.sin(a + math.pi * i); m.ride(p, f'leg{i + 1}', 'body', (-lift + (-w if k < 0 else -w - 30 * k), 0, 0))
        if side: m.spin(p, 38 * side + 5 * math.sin(a), (8, 0, -8.5))
        return p
    m.hanging(.6, hang, 24)
    m.collapse(1.3, ['body', 'disc', 'head', 'tail', 'leg1', 'leg2', 'leg3', 'leg4'], 5, 4, snuff=('core', 'eyes'), stagger=.25, g=330.,
               flat={'body': (4, 12, 9), 'disc': (0, 25, 86), 'head': (-8, -40, 70), 'tail': (0, 60, 88), 'leg1': (86, 30, 0), 'leg2': (84, -50, 0), 'leg3': (-88, 20, 0), 'leg4': (-86, -35, 0)})
    m.save(block_model=False); near = ['body', 'head', 'tail', 'core']; legs = ['leg1', 'leg2', 'leg3', 'leg4']
    m.far([((3, 4, 1), (13, 11, 17), near, 'weus', 1), ((4, 5, -9), (12, 14, 1), ['head', 'eyes'], 'nweu', 1), ((7.5, 6, 2), (8.5, 22, 18), ['disc'], 'we', 0)],
          [((3, 0, 1), (13, 5, 17), 'nswe')], legs, half=.45, glow=[((4, 5, -9), (12, 14, 1), ['eyes'])])


def ram():
    """A bull of stone: heavy shoulders, wide horns, and a slab for a forehead."""
    m = Art('skarn_ram', (2, 2, 2))
    for i, (x, z, w) in enumerate(((2, 7, 3), (14, 7, 3), (2, 20, 2.5), (14, 20, 2.5))):
        b = m.bone(f'leg{i + 1}', None, (x, 9.5, z)); m.box(b, (x - w, 3, z - 3), (x + w, 11, z + 3), 'plain', skip='d'); m.box(b, (x - w, 0, z - 4), (x + w, 3, z + 3), 'strata', marks={'north': [(0, 0, ['111111'])]})
    body = m.bone('body', None, (8, 11, 12))
    m.box(body, (-3, 8, 2), (19, 21, 13), 'rock'); m.box(body, (0, 21, 3), (16, 25, 11), 'strata', skip='d')
    m.box(m.bone('rump', body, (8, 14, 15)), (-1, 9, 15), (17, 19, 24), 'rock')
    m.box(m.bone('core', body, (8, 14, 14)), (1, 10, 13), (15, 18, 15), 'seam', skip='ns')
    tail = m.bone('tail', body, (8, 17, 24)); m.box(tail, (7, 12, 24), (9, 18, 26), 'plain', skip='nd'); m.box(tail, (6, 9, 24), (10, 12, 27), 'strata')
    head = m.bone('head', body, (8, 16, 3))
    m.box(head, (1, 6, -7), (15, 17, 2), 'plain', marks={'north': [(0, 1, ['000000..000000', '000000..000000', '000000..000000', '000000..000000', '.0000....0000.'])]})
    m.box(head, (3, 3, -12), (13, 10, -6), 'plain', marks={'north': [(0, 1, ['..00..00..', '..00..00..', '..........', '.00000000.'])]})
    m.eyes(m.bone('eyes', head, (8, 13, -7)), -7, 11, (1, 9), ('###...', '#####.', '.#####', '..###.'))
    slab = m.bone('slab', head, (8, 20, -9))      # the forehead: one pale slab, cracked from use, horns growing from its ends
    m.box(slab, (0, 15, -12), (16, 25, -7), 'pale', marks={'north': [(7, 0, ['0...', '00..', '.00.', '..0.', '..00', '...0', '..00']), (0, 9, ['0' * 16])]})
    for s in (-1, 1):       # out, up, and a tip turned forward
        for x0, x1, a, b, off in ((8, 12, (18, -12), (22, -8), 'we'), (12, 16, (18, -12), (28, -8), ''), (13, 16, (28, -16), (31, -9), '')):
            x = sorted((8 + s * x0, 8 + s * x1)); m.box(slab, (x[0], *a), (x[1], *b), 'horn', skip=off)

    if m.skin:      # a ridge of basalt where the plain one has a hump
        m.columns(body, ((1, 3, 5, 5, 25, 30), (6, 5, 5, 4, 25, 33), (11, 3, 4, 5, 25, 28)))
        m.flame(body, (8.5, 32, 7)); m.marks_(smoke1=(body, (8, 20, 14)), smoke2=('head', (8, 7, -12)), ember1=(body, (8, 9, 6)), ember2=(body, (8, 9, 19)))
    if m.guard:      # collar, bell, a fork on its back, a copper plate on each flank
        m.box(head, (-.4, 5.4, -1.5), (16.4, 18.5, 1.6), 'copper'); m.box(head, (16.4, 14, -1), (19.6, 15.5, 1), 'iron', skip='w'); bell(m, head, 18.8, 14.2, 0, 2.5); fork(m, body, 8, 25, 7, 12, 17, 2.5)
        for s in (-1, 1): a, c = sorted((8 + s * 11, 8 + s * 11.6)); m.box(body, (a, 10, 4), (c, 19, 11), 'copper', skip='e' if s < 0 else 'w'); a, c = sorted((8 + s * 11.6, 8 + s * 12)); m.box(body, (a, 13, 6), (c, 16, 9), 'seam', skip='e' if s < 0 else 'w')
        m.box(m.at['slab'], (5, 18, -12.5), (11, 22, -12), 'copper', skip='s')
        battered(m, (('west', (-3, 8, 2), (-3, 21, 13)), ('east', (19, 8, 2), (19, 21, 13)), ('up', (-3, 21, 2), (19, 21, 13)), ('west', (-1, 9, 15), (-1, 19, 24)), ('east', (17, 9, 15), (17, 19, 24)), ('south', (-1, 9, 24), (17, 19, 24))))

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

    def hang(t, side):      # horns hooked under the frame: it heaves, lets go, and heaves again, as if to tip the car over
        T = 1.1; q = t / T; a = TAU * q; h = track(t, (0, 0), (.3, -.4, ease), (.45, 1, fall), (.62, .8), (T, 0)); p = {}
        p['head'] = {'rot': (2 + 15 * h, 4 * math.sin(a), 5 * math.sin(a) * (h > 0))}; p['tail'] = {'rot': (25 * h, 0, 18 * math.sin(2 * a))}
        p['body'] = {'rot': (-3 + 4 * h, 0, 2 * math.sin(a) - 3 * side), 'pos': (0, -1 + 1.2 * h, 1 - 1.6 * h)}
        for i in range(4):
            if side: m.step(p, f'leg{i + 1}', 2 * q + (0, .5, .5, 0)[i], .6, 10, 3, 29, kick=8)
            else: m.foot(p, f'leg{i + 1}', -13 - 5 * h + (i % 2) * 5, 1.5 + (i % 2) * 2)
        if side: m.spin(p, 24 * side + 4 * math.sin(a), (8, 0, -12))
        return p
    m.hanging(1.1, hang, 33)
    if m.guard:
        def rest(t):      # lies on its folded legs, head up, watching
            a = TAU * t / 4; b = math.sin(a); p = {'body': {'pos': (0, -6.6 + .3 * b, 0), 'rot': (.5 * b, 0, 0)}, 'head': {'rot': (19 - b, 13 * math.sin(a + .6), 0)}, 'tail': {'rot': (0, 0, 8 * math.sin(2 * a))}, 'eyes': {'scale': (1, .1 if 2.5 < t < 2.64 else 1, 1)}}
            for i in range(4): m.foot(p, f'leg{i + 1}', 80 if i < 2 else 76, -9. if i < 2 else -11.)
            return p
        m.motion('rest', 4., rest, 32)
    m.collapse(1.8, ['body', 'head', 'slab', 'rump', 'tail', 'leg1', 'leg2', 'leg3', 'leg4'], 8, 4, snuff=('core', 'eyes'), n=42, g=330.,
               delay={'slab': 0, 'head': .18, 'tail': .3, 'leg1': .36, 'leg2': .5, 'leg3': .58, 'leg4': .46, 'body': .5, 'rump': .56},
               flat={'slab': (80, 8, 0), 'head': (6, 30, 82), 'body': (6, 8, 7), 'rump': (-9, -12, 7), 'tail': (0, 50, 88), 'leg1': (86, 60, 0), 'leg2': (82, -40, 0), 'leg3': (-88, 30, 0), 'leg4': (-85, -70, 0)})
    m.save(block_model=False); legs = ['leg1', 'leg2', 'leg3', 'leg4']
    m.far([*([((1, 25, 6.9), (15, 45, 7.1), ['body'], 'ns', 0)] if m.guard else []), ((-3, 8, 2), (19, 23, 24), ['body', 'rump', 'core', 'tail'], 'weus', 1), ((0, 3, -12), (16, 25, 2), ['head', 'slab', 'eyes'], 'nweu', 1), ((-8, 18, -11), (24, 31, -9), ['slab'], 'n', 0), ((-8, 18, -11), (24, 31, -9), ['slab'], 's', 0)],
          [((-1, 0, 3), (17, 9, 23), 'nswe')], legs, glow=[((0, 3, -12), (16, 25, 2), ['eyes'])])


def boulder(m, b, c, r=5, sunk=False):
    """A round pale rock, split by light: what the lobber throws. sunk: it sits in the bowl, so its foot is not drawn."""
    x, y, z = c; k = r - 2; rows = ('c..', 'cc.', '.cc', '.c.', 'cc.', 'c..', 'cc.', '.c.')[:2 * k]
    m.box(b, (x - r, y - k, z - k), (x + r, y + k, z + k), 'chalky')
    for s, f, g in ((-1, 's', 'u'), (1, 'n', 'd')): p, q = sorted((s * k, s * r)); m.box(b, (x - k, y - k, z + p), (x + k, y + k, z + q), 'chalky', skip=f); m.box(b, (x - k, y + p, z - k), (x + k, y + q, z + k), 'chalky', skip='udnswe' if sunk and s < 0 else g)
    for f, at in (('z', (x - 1, y - k, z - r - .1)), ('x', (x - r - .1, y - k, z - 1))): m.card(b, rows, at, f, .1, back=False, g=1)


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
    m.box(arm, (x - 4, y + 7, z - 4), (x + 4, y + 9, z + 4), 'rock', skip='u'); m.box(arm, (x - 6, y + 9, z - 6), (x + 6, y + 11, z + 6), 'plain', skip='u'); m.box(arm, (x - 7, y + 11, z - 7), (x + 7, y + 14, z + 7), 'plain', marks={'up': [(2, 2, ['0' * 10] * 10)]})      # a round-bottomed bowl
    boulder(m, m.bone('load', arm, (x, y + 17, z)), (x, y + 17, z), 6, sunk=True)
    ring = m.bone('ring', None, (8, 24, 6)); R = 21
    for i in range(3): x = 8 + R; m.box(m.bone(f'stone{i + 1}', ring, (8, 24, 6), (0, 120 * i + 50, 0)), (x - 1.5, 22.5, 4.5), (x + 1.5, 25.5, 7.5), 'pale')

    if m.skin:      # columns on its hump, and the rock in its bowl is alight
        m.columns(body, ((3, 5, 4, 4, 22, 27), (8, 7, 4, 4, 22, 25))); m.flame('load', (-3, 45, 5))
        m.marks_(smoke1=('load', (-3, 46, 5)), smoke2=(body, (8, 20, 11)), ember1=(body, (8, 6, 6)), ember2=(body, (8, 5, 14)))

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
    m.save(block_model=False); legs = ['leg_l', 'leg_r', 'arm_l']; rest = m.moment('idle', 0)
    m.far([((0, 6, 1), (16, 20, 16), ['body'], 'weus', 1), ((2, 5, -9), (14, 17, 1), ['head', 'eyes', 'core'], 'nweu', 1), ((-10, 14, -8), (4, 48, 20), ['bowl', 'load'], 'n', 0), ((-4, 14, -20), (-2, 48, 12), ['bowl', 'load'], 'w', 0), ((-9, 32, -14), (3, 46, -2), ['load'], 'u', 0)],
          [((0, 0, -2), (22, 18, 15), 'nswe')], legs, glow=[((2, 5, -9), (14, 17, 1), ['eyes', 'core'])])


def monolith():
    """A stone giant: two legs, a face under a heavy brow, arms like pillars, a light in its chest."""
    m = Art('skarn_monolith', (4, 5, 2)); HIP, SH = 26., 47.
    for side, s in (('l', -1), ('r', 1)):
        x = 8 + 9 * s; b = m.bone(f'leg_{side}', None, (x, HIP, 8)); m.box(b, (x - 6, 9, 2), (x + 6, 25, 14), 'strata', skip='du'); m.box(b, (x - 7, 0, -2), (x + 7, 9, 14), 'rock')
    body = m.bone('body', None, (8, HIP, 8))
    m.box(body, (-4, 22, 1), (20, 36, 15), 'strata', skip='u'); m.box(body, (-8, 36, -1), (24, 52, 15), 'rock', marks={'north': [(10, 2, socket(12, 12))]})
    m.box(m.bone('core', body, (8, 43, 0)), (4, 39, -2), (12, 48, 0), 'crystal', skip='s')
    for side, s in (('l', -1), ('r', 1)):
        x = 8 + 23 * s; b = m.bone(f'arm_{side}', body, (x, SH, 8))
        m.box(b, (x - 6, 39, 0), (x + 6, 55, 15), 'strata'); m.box(b, (x - 4, 20, 3), (x + 4, 39, 12), 'under', skip='ud'); m.box(b, (x - 6, 5, -2), (x + 6, 20, 13), 'pale')
    head = m.bone('head', body, (8, 52, 6))
    m.box(head, (-2, 50, -6), (18, 63, 10), 'plain', skip='u', marks={'north': [(0, 1, socket(9, 6)), (11, 1, socket(9, 6)), (3, 8, socket(14, 4))]})
    m.box(head, (-4, 62, -8), (20, 67, 8), 'strata', skip='s')
    m.eyes(m.bone('eyes', head, (8, 59, -6)), -6, 57, (-1, 10), ('####...', '######.', '#######', '.######'))
    m.box(m.bone('mouth', head, (8, 53, -6)), (2, 52, -6.1), (14, 54, -5), 'seam', skip='sud')
    m.box(m.bone('crest1', head, (3, 67, 3)), (-2, 67, -5), (8, 72, 7), 'rock', skip='d'); m.box(m.at['crest1'], (10, 67, -2), (18, 70, 8), 'plain', skip='d')

    if m.skin:      # a crown of columns, more on its shoulders
        m.columns(m.at['crest1'], ((-3, -5, 4, 5, 67, 76), (1, 0, 5, 5, 72, 80), (6, -3, 5, 5, 67, 78), (12, 1, 5, 5, 70, 75)))
        for s in (-1, 1): x = 8 + 22 * s; m.columns(m.at['arm_l' if s < 0 else 'arm_r'], ((x - 4 + s, 4, 5, 5, 55, 61 + s),))
        m.flame('head', (8, 78, 1)); m.marks_(smoke1=('head', (8, 78, 1)), smoke2=(body, (-9, 53, 8)), smoke3=(body, (25, 53, 8)), ember1=('arm_l', (-15, 8, 6)), ember2=('arm_r', (31, 8, 6)), ember3=(body, (8, 24, 1)))

    if m.guard:      # a yoke of copper round its neck with a bell, a plate on its chest, and a great fork on its back
        m.box(body, (-5, 50, -2.6), (21, 53, 16.6), 'copper'); bell(m, body, -2, 50, -5, 3.5); m.box(body, (-3.5, 50, -6), (-.5, 52, -2.6), 'iron', skip='s'); fork(m, body, 8, 50, 18, 18, 36, 3.5)
        for a, c in (((1, 36, -1.7), (15, 39, -1)), ((1, 48, -1.7), (15, 50, -1)), ((1, 39, -1.7), (4, 48, -1)), ((12, 39, -1.7), (15, 48, -1))): m.box(body, a, c, 'copper', skip='s')
        for n, s in (('arm_l', -1), ('arm_r', 1)): x = 8 + 23 * s; m.box(m.at[n], (x - 6.5, 16, -2.5), (x + 6.5, 19, 13.5), 'copper')
        battered(m, (('north', (-8, 36, -1), (0, 52, -1)), ('north', (16, 36, -1), (24, 52, -1)), ('south', (-8, 36, 15), (24, 52, 15)), ('west', (-8, 36, -1), (-8, 52, 15)), ('east', (24, 36, -1), (24, 52, 15)), ('north', (-4, 22, 1), (20, 36, 1)), ('south', (-4, 22, 15), (20, 36, 15))))

    def idle(t):
        a = TAU * t / 4; p = {'body': {'pos': (0, -.6 + .4 * math.sin(a), 0), 'rot': (.8 * math.sin(a), 0, 0)}, 'head': {'rot': (-1.5 * math.sin(a), 9 * math.sin(a), 0)}, 'eyes': {'scale': (1, .1 if 2.6 < t < 2.8 else 1, 1)}}
        p['arm_l'] = {'rot': (2 * math.sin(a), 0, -1.5 + math.sin(a))}; p['arm_r'] = {'rot': (-2 * math.sin(a), 0, 1.5 - math.sin(a))}; k = 1 + .06 * math.sin(2 * a); p['core'] = {'scale': (k, k, 1)}; return p
    m.motion('idle', 4., idle, 32)

    if m.guard:
        def rest(t):      # on guard: fists together before it, only its head turns
            a = TAU * t / 4; b = math.sin(a); p = {'body': {'pos': (0, -.4 + .3 * b, 0)}, 'head': {'rot': (-3 - b, 16 * math.sin(a + .4), 0)}, 'eyes': {'scale': (1, .1 if 1.4 < t < 1.55 else 1, 1)}, 'core': {'scale': (1 + .05 * b, 1 + .05 * b, 1)}}
            p['arm_l'] = {'rot': (31 + .5 * b, 0, 23)}; p['arm_r'] = {'rot': (31 + .5 * b, 0, -23)}; return p
        m.motion('rest', 4., rest, 32)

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
    m.save(block_model=False); legs = ['leg_l', 'leg_r']
    m.far([*([((-2, 53, 17.9), (18, 89, 18.1), ['body'], 'ns', 0)] if m.guard else []), ((-8, 22, -1), (24, 52, 15), ['body', 'core'], 'nswe', 1), ((-2, 50, -2), (18, 71, 9), ['head', 'eyes', 'mouth', 'crest1'], 'nsweu', 1), ((-20, 5, 2), (36, 54, 13), ['arm_l', 'arm_r'], 'nswe', 0)],
          [((-5, 0, 0), (21, 23, 13), 'ns')], legs, glow=[((-2, 50, -2), (18, 71, 9), ['eyes', 'mouth']), ((-8, 22, -1), (24, 52, 15), ['core'])])


def spire():
    """A leaning tower of rock with a face. A long shard lies over its head like a spear; it rears back, snaps, and lets go."""
    m = Art('spire', (3, 4, 3)); col = m.bone('collar'); LEAN = (11, 0, 7)
    for a, b, k in (((-10, 0, -7), (-1, 8, 3), 'plain'), ((-4, 0, -12), (7, 4, -2), 'rock'), ((9, 0, -10), (20, 6, 0), 'plain'), ((15, 0, 3), (25, 10, 13), 'rock'), ((6, 0, 15), (18, 6, 25), 'plain'), ((-9, 0, 9), (3, 9, 21), 'rock')): m.box(col, a, b, k, skip='d')
    tr_ = m.bone('trunk', None, (8, 0, 8)); m.box(tr_, (-1, 0, 2), (15, 10, 18), 'rock', skip='d'); m.box(tr_, (1, 10, 1), (16, 18, 15), 'strata')
    for i, (at, lean) in enumerate((((-1, 8, 8), (8, 0, 40)), ((16, 12, 10), (-16, 0, -40)))): m.spike(f'crystal{i + 1}', at, lean, SPIKES[1], tr_)
    yaw = m.bone('yaw', tr_, (8, 18, 8)); neck = m.bone('neck', yaw, (8, 18, 8), LEAN); glow = m.bone('core', neck, (8, 27, 8))
    m.box(glow, (3, 17, 3), (13, 21, 13), 'crystal', skip='ud'); m.box(neck, (1, 21, 1), (15, 29, 15), 'rock'); m.box(glow, (4, 29, 3), (12, 32, 12), 'crystal', skip='ud'); m.box(neck, (2, 32, 1), (14, 39, 13), 'strata', skip='u')
    pitch = m.bone('pitch', neck, (8, 38, 6), mul(LEAN, -1)); head = m.bone('head', pitch, (8, 38, 6))
    m.box(head, (1, 38, -6), (15, 49, 10), 'plain', marks={'north': [(0, 2, ['000000..000000'] * 4)]}); m.box(head, (-1, 47, -9), (17, 51, 3), 'strata'); m.box(head, (1, 38, -10), (15, 42, -6), 'rock', skip='s')      # skull, brow, lip
    m.eyes(m.bone('eyes', head, (8, 45, -6)), -6, 43, (1, 9), ('###...', '#####.', '.#####', '..###.'))
    m.card(head, ('55.55..55.55', '55.55..55.55', '5..5....5..5'), (2, 35, -10), 'z', .5)                   # fangs
    jaw = m.bone('jaw', head, (8, 38, 2)); m.box(jaw, (2, 33, -9), (14, 38, 3), 'plain', skip='s'); m.card(jaw, ('cbbcccbbcc', 'bbccdcccbb', 'bcccddccbb', 'bccdddccbb', 'bbccddcccb', 'cbbccccbbc'), (3, 38, -8), 'y', .05, back=False, g=1)      # light in the throat
    for x in (-2, 12): m.box(head, (x, 51, -4), (x + 6, 56, 8), 'pale', skip='d'); m.box(head, (x + (0 if x < 0 else 2), 56, 2), (x + (4 if x < 0 else 6), 59, 8), 'pale', skip='d')      # the cradle the shard lies in: low and broad, so it never looks like ears
    m.spike('shot', (8, 56, 18), (-85, 0, 0), ((5, 6), (8, 15), (6, 11), (4, 7), (2, 3)), head); m.bone('launch', head, (8, 59, -22))
    for i, (at, lean, k) in enumerate((((1, 46, 9), (34, 0, 32), 2), ((15, 46, 9), (34, 0, -32), 2), ((5, 46, 10), (56, 0, 10), 2), ((11, 46, 10), (56, 0, -12), 2))): m.spike(f'spare{i + 1}', at, lean, SPIKES[k], head)
    if m.skin:      # it stands in a ring of basalt, and its spears burn at the butt
        m.columns(col, ((-7, 1, 5, 5, 7, 13), (17, 5, 5, 5, 9, 16), (1, 18, 5, 4, 6, 12), (12, -8, 4, 4, 5, 9))); m.flame('shot', (8, 56, 18)); m.at['flame1'].rot = (85, 0, 0); m.flame(head, (8, 50, 10))
        m.marks_(smoke1=(neck, (8, 30, 12)), smoke2=(neck, (8, 19, 13)), smoke3=(head, (8, 52, 9)), ember1=(neck, (2, 29, 5)), ember2=(neck, (14, 29, 5)))
    SP = [f'spare{i}' for i in range(1, 5)]; CR = ['crystal1', 'crystal2']; same = lambda k: {'scale': (k, k, k)}

    def idle(t):
        a = TAU * t / 4; k = 1 + .05 * math.sin(2 * a); p = {n: same(k) for n in SP + CR}; p['core'] = {'scale': (1 + .06 * math.sin(2 * a), 1, 1 + .06 * math.sin(2 * a))}
        p['neck'] = {'rot': (2.5 * math.sin(a), 0, 2.5 * math.cos(a))}; p['head'] = {'rot': (-3 * math.sin(a - .7), 0, -3 * math.cos(a - .5))}; p['jaw'] = {'rot': (-3 - 3 * math.sin(a), 0, 0)}
        p['eyes'] = {'scale': (1, .1 if 2.5 < t < 2.66 else 1, 1)}; return p
    m.motion('idle', 4., idle, 32)

    L, hit = 2., 1.2
    def attack(t):
        sh = .8 * math.sin(t * 70) * clamp((t - .6) / .3) * (t < 1.04); p = {}
        p['neck'] = {'rot': (track(t, (0, 0), (.15, -3), (.8, 27), (1.04, 30), (hit, -9, fall), (1.27, -31, line), (1.42, -25), (1.85, 2), (L, 0)) + sh, 0, sh)}
        p['head'] = {'rot': (track(t, (0, 0), (.8, 24), (1.04, 27), (hit, 6, fall), (1.28, -24, line), (1.45, -18), (1.85, 2), (L, 0)), 0, 0)}
        p['jaw'] = {'rot': (track(t, (0, 0), (.9, -26), (1.04, -28), (1.24, 0, fall), (1.5, -6), (L, 0)), 0, 0)}; p['trunk'] = {'rot': (track(t, (0, 0), (.9, 2), (1.24, -3, fall), (1.6, .8), (L, 0)), 0, 0)}
        p['collar'] = {'pos': (0, abs(ring_out(t, hit, 1.2, 5, 7)), 0)}; k = track(t, (0, 1), (1.04, 1.3), (1.4, 1)); p['core'] = {'scale': (k, 1, k)}
        s_ = track(t, (0, 1), (1.04, 1.12)) if t < hit - .001 else max(OFF, ease((t - 1.5) / .45)); p['shot'] = same(s_)
        for i, n in enumerate(SP): p[n] = same(1 + .18 * math.sin(math.pi * clamp((t - 1.4 - .05 * i) / .3)))
        return p
    m.motion('attack', L, attack, 80, loop=False, hit=hit)

    def hurt(t):
        sq = track(t, (0, 1), (.05, .15, rise), (.25, .15), (.38, 1)); return {'neck': {'rot': (ring_out(t, 0, 12, 3, 7), 0, ring_out(t, 0, 9, 4, 7))}, 'head': {'rot': (ring_out(t, .03, -10, 4, 7), ring_out(t, 0, 12, 4, 7), 0)}, 'eyes': {'scale': (1, sq, 1)}, 'jaw': {'rot': (track(t, (0, 0), (.07, -16, rise), (.5, 0)), 0, 0)}}
    m.motion('hurt', .5, hurt, 25, loop=False)

    def grow(t):      # rubble heaves, the trunk shoves up through it, the head lifts and looks, the shards come last
        q = .7 * math.sin(t * 55) * (1 if .05 < t < 1.75 else 0); up = track(t, (0, -72), (.35, -72), (1.1, -34, ease), (1.25, -36), (1.8, 1.5, ease), (1.95, 0)); p = {}
        p['collar'] = {'pos': (q * .4, track(t, (0, -11), (.5, 1, rise), (.7, 0)) + abs(ring_out(t, 1.8, 1.4, 5, 6)), 0), 'rot': (0, 0, q)}; p['trunk'] = {'pos': (q, up, 0), 'rot': (0, track(t, (.35, -40), (1.8, 0)), 0)}
        p['neck'] = {'rot': (track(t, (0, -16), (1.6, -16), (2.1, 8), (2.5, 0)), 0, 0)}; p['head'] = {'rot': (track(t, (0, -30), (1.7, -30), (2.2, 12), (2.6, 0)), track(t, (0, 0), (2.2, 0), (2.4, 14), (2.7, -12), (3, 0)), 0)}; p['jaw'] = {'rot': (track(t, (0, 0), (2., 0), (2.3, -24), (2.7, 0)), 0, 0)}
        p['eyes'] = {'scale': (1, track(t, (0, .05), (2.15, .05), (2.35, 1)), 1)}; p['shot'] = same(max(OFF, ease((t - 2.45) / .45)))
        for i, n in enumerate(SP + CR): p[n] = same(max(OFF, ease((t - 2. - .1 * i) / .4)))
        return p
    m.motion('grow', 3., grow, 90, loop=False)

    D = 2.4      # the stump stays upright, so the pieces fall right whichever way the top was turned
    def stump(t): q = .6 * math.sin(t * 60) * (t < .5); return {'trunk': {'pos': (q, -9 * ease((t - .5) / .9), 0)}, 'core': same(max(OFF, 1 - ease(t / .7))), 'crystal1': same(max(OFF, 1 - ease((t - .2) / .8))), 'crystal2': same(max(OFF, 1 - ease((t - .3) / .8))), 'collar': {'pos': (0, abs(ring_out(t, .7, 1.5, 4, 5)), 0)}}
    m.collapse(D, ['neck', 'head', 'jaw', 'shot', *SP], 15, 3, snuff=('eyes',), stagger=.3, n=60, g=330., also=stump, delay={'shot': .05, 'spare1': .12, 'spare2': .2, 'spare3': .16, 'spare4': .26, 'head': .34, 'jaw': .3, 'neck': .55},
               flat={'neck': (84, 30, 0), 'head': (-10, 40, 78), 'jaw': (14, -50, 6), 'shot': (-88, 24, 0), 'spare1': (88, 70, 0), 'spare2': (-86, 30, 0), 'spare3': (86, -60, 0), 'spare4': (-88, -40, 0)})
    m.save(block_model=False)

    # far: the same shapes as plain boxes that wear pictures of the near one
    f = Art('spire_far', m.size); rest = m.moment('idle', 0); letter = {k[0]: k for k in FACES}; t_ = f.bone('trunk'); fy = f.bone('yaw', t_, (8, 18, 8)); fn = f.bone('neck', fy, (8, 18, 8)); fs = f.bone('shot', fn, (8, 56, 18))
    def wear(b, faces, lo, hi, bones, solid=True, lit_=False):
        for k in faces: px = m.seen(rest, bones, letter[k], lo, hi)[1 if lit_ else 0]; f._paint(b, letter[k], lo, hi, [[c or 'rock:2' for c in row] for row in px] if solid else px, 1 if lit_ else 0)
    wear(t_, 'nswe', (-1, 4, 1), (16, 18, 18), ['trunk']); wear(t_, 'nsweu', (-9, 0, -11), (24, 6, 24), ['collar'], False)
    wear(fn, 'nswe', (1, 18, 2), (15, 38, 18), ['neck', 'core']); wear(fn, 'nswed', (1, 33, -5), (15, 50, 13), ['head', 'jaw', 'eyes']); wear(fn, 'n', (1, 33, -5.1), (15, 50, 13), ['eyes'], False, True); wear(fn, 'n', (1, 18, 1.9), (15, 38, 18), ['core'], False, True); wear(fn, 'ns', (-2, 50, 2), (18, 60, 6), ['head'], False)
    wear(fs, 'we', (7.9, 50, -20), (8.1, 66, 21), ['shot'], False, True); wear(fs, 'ud', (2, 58.9, -20), (14, 59.1, 21), ['shot'], False, True); wear(fn, 'ns', (-10, 44, 17.9), (26, 64, 18.1), SP, False, True)
    f.motion('idle', 4., lambda t: {'neck': {'rot': (2.5 * math.sin(TAU * t / 4), 0, 2.5 * math.cos(TAU * t / 4))}}, 16)
    def fa(t): p = attack(t); return {'neck': {'rot': (p['neck']['rot'][0] + .5 * p['head']['rot'][0], 0, 0)}, 'shot': p['shot']}
    f.motion('attack', L, fa, 40, loop=False, hit=hit); f.motion('grow', 3., lambda t: {'trunk': {'pos': (0, track(t, (0, -72), (.35, -72), (1.8, 0)), 0)}, 'shot': grow(t)['shot']}, 30, loop=False)
    f.motion('death', D, lambda t: {'trunk': {'pos': (0, -68 * fall(t / 1.8), 0)}, 'neck': {'rot': (0, 0, 70 * fall(t / 1.5))}, 'shot': same(max(OFF, 1 - t / .4))}, 24, loop=False); f.save(block_model=False)

    q = Art('spire_shard', (1, 1, 2)); b = q.bone('shard', None, (8, 8, 8)); q.spike('point', (8, 8, 17), (-90, 0, 0), ((5, 5), (7, 9), (5, 6), (3, 5)), b)      # what it throws, tip to the north
    if q.skin: q.flame(None, (8, 8, 15), up=False); q.marks_(smoke1=(None, (8, 8, 20)))
    q.motion('idle', .8, lambda t: {'shard': {'rot': (0, 0, 450 * t)}}, 8); q.save(block_model=False)


def shot():
    """The flung boulder, a small one."""
    m = Art('skarn_shot'); boulder(m, m.bone('shard', None, (8, 4, 8)), (8, 4, 8), 4)
    if m.skin: m.flame(None, (8, 4, 10), up=False); m.marks_(smoke1=(None, (8, 4, 16)))
    m.motion('idle', .6, lambda t: {'shard': {'rot': (-600 * t, 0, 25 * math.sin(TAU * t / .6))}}, 12)
    m.save(block_model=False)


TURN = (('north', 0), ('east', 90), ('south', 180), ('west', 270))
OFF = .01


def facing(id): write_json(f'blockstates/{id}.json', {'variants': {f'facing={d}': {'model': f'clamorworks:block/{id}', **({'y': y} if y else {})} for d, y in TURN}})


NESTS = {
    # radius of each 4 px course from the ground up; the hole's span in each course; where the loose top begins; how deep the top is broken
    'geode': dict(rad=(22, 22, 22, 22, 18, 18, 13), hole={1: (-2, 14), 2: (-6, 18), 3: (-6, 14), 4: (-2, 14), 5: (2, 10)}, loose=5, gone=lambda i, j, k: j == 6 and (4 <= i <= 7 or (i + k) % 5 == 0) or j == 5 and i in (5, 6) and k > 3,
                  eyes=((-2, 7, 13, ('###..', '#####', '.####')), (4, 14, 8, ('##.', '###'))),
                  spikes=(((8, 19, 8), (-10, 15, 9), 3), ((4, 19, 11), (12, 0, 34), 2), ((13, 20, 8), (-10, 0, -32), 2), ((27, 11, -3), (-28, 0, -50), 2), ((25, 15, 1), (-14, 0, -30), 1), ((-12, 2, -9), (-32, 0, 26), 2), ((-9, 2, -12), (-44, 0, -6), 1)),
                  rubble=(((-15, 0, -15), (-9, 4, -10)), ((23, 0, -15), (30, 5, -10)), ((28, 0, 24), (32, 4, 29)))),
    'geode_small': dict(rad=(18, 18, 15, 11), hole={1: (-2, 14), 2: (2, 14), 3: (6, 10)}, loose=3, gone=lambda i, j, k: j == 3 and (i + k) % 4 == 0,
                  eyes=((0, 5, 12, ('##..', '####', '.###')),), spikes=(((10, 13, 10), (10, 0, -18), 2), ((3, 12, 9), (-6, 0, 32), 1), ((22, 5, 2), (-24, 0, -48), 1), ((-8, 2, -7), (-38, 0, 20), 2)),
                  rubble=(((-13, 0, -12), (-8, 3, -7)), ((20, 0, -11), (24, 4, -7)), ((19, 0, 22), (26, 3, 27)))),
    'geode_tall': dict(rad=(22, 22, 19, 19, 16, 16, 13, 13, 10, 10), hole={1: (-2, 14), 2: (-2, 18), 3: (-2, 14), 4: (2, 14), 5: (2, 10), 6: (6, 10)}, loose=6, gone=lambda i, j, k: j == 9 and i < 6 or j == 8 and i < 5 and k < 6,
                  eyes=((-1, 6, 13, ('##..', '####', '.###')), (3, 15, 9, ('##.', '###'))),
                  spikes=(((6, 32, 6), (-14, 0, 24), 3), ((13, 36, 9), (0, 0, -14), 2), ((20, 22, 2), (-20, 0, -46), 2), ((-6, 14, 2), (-10, 0, 50), 1), ((-13, 2, -8), (-30, 0, 30), 2), ((24, 2, -10), (-36, 0, -22), 2)),
                  rubble=(((-16, 0, -14), (-10, 5, -9)), ((20, 0, -16), (26, 3, -11)), ((-16, 0, 22), (-10, 3, 28)))),
}
SPIKES = {3: ((7, 8), (5, 7), (3, 5)), 2: ((5, 7), (3, 6)), 1: ((4, 5), (2, 5))}


def geode(id):
    """A nest: a stone egg, cracked open. Eyes look out of the hole; crystal spikes burst from the cracks."""
    N = NESTS[id]; tall = max(2, math.ceil(len(N['rad']) / 4)); m = Art(id, (3, tall, 3)); base = m.bone('base', baked=True); AT = (-16, 0, -16); RAD, HOLE, LOOSE = N['rad'], N['hole'], N['loose']
    inside = lambda x, y, z: (abs(x - 8) / RAD[y]) ** 2.6 + (abs(z - 8) / RAD[y]) ** 2.6 <= 1
    egg = {(i, j, k) for i in range(12) for j in range(len(RAD)) for k in range(12) if inside(i * 4 - 14, j, k * 4 - 14)}; face = {j: min(k for i, y, k in egg if y == j) for j in range(len(RAD))}
    deep = max(face[j] for j in HOLE if j < LOOSE) + 1; hollow = {(i, j, k) for i, j, k in egg if j in HOLE and HOLE[j][0] <= i * 4 - 16 < HOLE[j][1] and k < max(deep, face[j] + 1)}
    egg -= hollow; egg = {q for q in egg if not N['gone'](*q)}
    mat = lambda q, f: None if f == 'down' else 'void' if f == 'north' and add(q, (0, 0, -1)) in hollow else 'under' if f in ('west', 'east') and add(q, (1 if f == 'east' else -1, 0, 0)) in hollow else 'rock' if (q[0] // 4 + q[1] // 2) % 3 else 'strata'
    m.voxels(base, {q for q in egg if q[1] < LOOSE}, AT, mat); lid = []
    for n, side in enumerate((lambda i: i < 6, lambda i: i >= 6)): lid.append(m.bone(f'petal{n + 1}', None, (-4 + 24 * n, LOOSE * 4, 8)).name); m.voxels(m.at[lid[n]], {q for q in egg if q[1] >= LOOSE and side(q[0])}, AT, mat)
    for a, b in N['rubble']: m.box(base, a, b, 'plain', skip='d')
    Z = deep * 4 - 16; HOLE_TOP = max(HOLE) + 1
    for i, (x, y, w, rows) in enumerate(N['eyes']): m.eyes(m.bone(f'eyes{i + 1}', None, (x + w / 2, y + len(rows) / 2, Z)), Z, y, (x, x + w - len(rows[0])), rows)
    if m.skin:      # basalt grows all round it, and lava has run out of the door
        top = {'geode': ((-15, -2, 5, 5, 0, 15), (-16, 4, 5, 6, 0, 22), (27, 8, 5, 5, 0, 19), (26, 14, 5, 5, 0, 12), (21, -11, 5, 5, 0, 9)), 'geode_small': ((-12, 0, 5, 5, 0, 13), (-13, 6, 5, 5, 0, 18), (23, 9, 5, 5, 0, 14), (20, -8, 4, 4, 0, 7)),
               'geode_tall': ((-16, -3, 5, 5, 0, 18), (-15, 3, 5, 6, 0, 27), (26, 7, 5, 5, 0, 30), (25, 13, 5, 5, 0, 16), (21, -11, 5, 5, 0, 10))}[id]
        m.columns(base, top); m.box(base, (1, 0, -15), (13, 1, -6), 'seam', skip='d'); m.box(base, (4, 0, -16), (9, 1, -15), 'seam', skip='ds')
        m.flame(None, (8, LOOSE * 4 + 5, 8)); m.marks_(smoke1=(None, (8, len(RAD) * 4, 8)), smoke2=(None, (8, HOLE_TOP * 4, -10)), ember1=(None, (8, 8, -8)))
    sp = [m.spike(f'crystal{i + 1}', at, lean, SPIKES[k]).name for i, (at, lean, k) in enumerate(N['spikes'])]; EY = [f'eyes{i + 1}' for i in range(len(N['eyes']))]

    def beat(t, T=1.6, lag=0.):   # lub-dub
        t = (t - lag) % T; return math.exp(-((t - .18) / .07) ** 2) + .6 * math.exp(-((t - .46) / .09) ** 2)
    def idle(t):      # the light beats; each pair of eyes blinks and shifts in its own time
        p = {n: {'scale': (1 + .06 * beat(t, lag=.02 * i), 1 + .08 * beat(t, lag=.02 * i), 1 + .06 * beat(t, lag=.02 * i))} for i, n in enumerate(sp)}
        for i, n in enumerate(EY): b, dx = (1.1, 2.3)[i], i + 1; p[n] = {'scale': (1, .1 if b < t < b + .14 else 1, 1), 'pos': (dx * track(t, (0, 0), (.4 + .5 * i, 0), (.5 + .5 * i, 1), (1.9 + .3 * i, 1), (2. + .3 * i, 0)), 0, 0)}
        return p
    m.motion('idle', 3.2, idle, 64)
    def hurt(t):      # the broken top jumps, the eyes squeeze shut
        p = {n: {'rot': (ring_out(t, .01 * i, 5, 8 + i, 6), 0, ring_out(t, .02 * i, 5, 9, 6)), 'pos': (0, abs(ring_out(t, 0, 2, 6, 6)), 0)} for i, n in enumerate(lid)}
        for i, n in enumerate(sp): s = track(t, (0, 1), (.08, .8, rise), (.25, 1.08), (.6, 1)); p[n] = {'scale': (s, s, s), 'rot': (ring_out(t, .01 * i, 4, 9, 6), 0, ring_out(t, .01 * i, 4, 8, 6))}
        for n in EY: p[n] = {'scale': (1, track(t, (0, 1), (.06, .1, rise), (.2, .1), (.4, 1)), 1)}
        return p
    m.motion('hurt', .6, hurt, 30, loop=False)
    m.save(block_model=False)
    els, texs = m._elements([base])
    for g in range(4) if not m.skin else ('cinder',):       # the still shell, one block model a grade
        part = 'clamorworks:block/' + ('cinder_rock' if m.skin else 'skarn_rock_g0'); name = f'{id}_cinder' if m.skin else f'{id}_g{g}'
        write_json(f'models/block/{name}.json', {'parent': 'block/block', 'ambientocclusion': False, 'textures': {k: t if m.skin else t.replace('_g0', f'_g{g}') for k, t in {'particle': part, **texs}.items()}, 'elements': els}, compact=True)
    if id == 'geode' and not m.skin: m.save_item()
    # far away: the chunk still draws the shell (here a plain `base`, baked, for whoever draws the whole thing), so only the top, the eyes and the crystals are left
    f = Art(id + '_far', m.size); H, r, r2 = LOOSE * 4, RAD[1], RAD[LOOSE]; rest = m.moment('idle', 0); letter = {k[0]: k for k in FACES}; top = len(RAD) * 4; shell = f.bone('base', baked=True); live = f.bone('live')
    solid = lambda b, k, lo, hi, bones: f._paint(b, letter[k], lo, hi, [[c or 'rock:1' for c in row] for row in m.seen(rest, bones, letter[k], lo, hi)[0]])
    for k in 'nsweu': solid(shell, k, (8 - r, 0, 8 - r), (8 + r, H, 8 + r), ['base'])
    for k in 'nsweu': solid(live, k, (8 - r2, H, 8 - r2), (8 + r2, top, 8 + r2), lid)
    a, b = (-8, 4, 8 - r), (24, H, Z); f._paint(live, 'north', (a[0], a[1], a[2] - .2), b, m.seen(rest, EY, 'north', a, b)[1], 1)
    for one, two, a, b in (('north', 'south', (-20, 0, 7.9), (36, top + 14, 8.1)), ('west', 'east', (7.9, 0, -20), (8.1, top + 14, 36))):      # the crystals as two crossed cut-outs
        for k in (one, two): f._paint(live, k, a, b, m.seen(rest, sp, k, a, b)[1], 1)
    f.anim('idle', 3.2, []); f.save(block_model=False)
    return m, f


def nests():
    for id in NESTS: geode(id)
    # which nest stands where is vanilla's own pick by position, so the chunk and the renderer agree (docs/art/skarn.md)
    write_json('blockstates/geode.json', {'variants': {f'facing={d},grade={g}': [{'model': f'clamorworks:block/{id}_' + (f'g{g}' if g < 4 else 'cinder'), **({'y': y} if y else {})} for id in NESTS] for d, y in TURN for g in range(5)}})      # 4 is Cinder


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
        'monolith': ('.444444444444.', '.000000000000.', '.0cbb0..0bbc0.', '.0ccb0..0bcc0.', '..0000..0000..', '..............', '...bccbbccb...', '..............'),
        'spire': ('......cd......', '.....bccd.....', '.4...bcc...4..', '.444.0bc0.444.', '..cb0....0bc..', '..ccb0..0bcc..', '..............', '..0c0cc0c0c0..')}
    for g, (who, mark) in enumerate(marks.items()):
        rows = [list(r) for r in egg]
        for y, r in enumerate(mark):
            for x, c in enumerate(r):
                if c != '.' and rows[4 + y][1 + x] != '.': rows[4 + y][1 + x] = c
        icon('spire_egg' if who == 'spire' else f'skarn_{who}_egg', rows, g % 4)
        for x, y in ((3, 10), (4, 10), (4, 11), (5, 12), (5, 13), (11, 12), (12, 11), (12, 10), (10, 3), (11, 4)):      # Cinder: the same face in a cracked, glowing shell
            if rows[y][x] not in '.0': rows[y][x] = 'b'
        icon('spire_cinder_egg' if who == 'spire' else f'skarn_{who}_cinder_egg', rows, 4)
    rows = [list(r) for r in egg]      # the Colossus: organ pipes on top, a seam of lava from brow to foot
    for y, r in enumerate(('..0.4.0.5.0.4.', '.4.5.0.5.0.5..', '.3.4.0.4.0.4..', '.000000000000.', '..cd0.0.0dc...', '.0000.bb.0000.', '.....0cc0.....', '....0bdc0.....', '.....0cdb0....', '.....0bc0.....', '......cb0.....')):
        for x, c in enumerate(r):
            if c != '.' and rows[2 + y][1 + x] != '.': rows[2 + y][1 + x] = c
    icon('colossus_egg', rows, 4)


def build():
    for n, t in (('skarn_rock', m_rock(16, 16, 0)),):
        for g in range(4): save_tex(f'{n}_g{g}', paint(lambda x, y: GRADES[g][0][int(ROCK[y][x])]))      # whole tiles, for particles
    cinder = veined(toned('rock', crop(GRIT, 16, 16, 0, -1)), 16, 16, 0); bricks = [[f'deep:{k}' for k in row] for row in ashlar(16, 16, 0)]; save_tex('ward_bricks', paint(lambda x, y: colour(bricks[y][x], 0)))
    save_tex('cinder_rock', paint(lambda x, y: colour(cinder[y][x], 4)))
    for skin in ('', 'cinder'): Art.skin = skin; chipper(); ram(); lobber(); monolith(); spire(); shot(); nests()
    Art.skin = ''; Art.guard = True; ram(); monolith(); Art.guard = False
    bolt_turret(); lens_turret(); great_bell()
    SHEETS.write(); CINDERS.write(); GUARDS.write(); lodes(); seep(); icons()
    import colossus; colossus.build()      # the Nether's great ones and the Stone Guards
