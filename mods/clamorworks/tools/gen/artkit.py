"""Materials and a richer model builder for machines.py, belts.py and items.py.

The look: poured concrete, blackened steel, voids, one line of light, one ultramarine mark (docs/SPEC.md section 1).
A *material* is a little painter: give it a face size in pixels and it draws exactly that face: nearly flat, the top edge a
tone lighter, the bottom edge a tone darker, faint board-form lines that line up across every box of a model. Faces over
16 px are cut into 16 px tiles; equal tiles are written once.

`Mk` is cwlib.Model with: automatic material tiles, one-letter face lists, rotated boxes (moving bones only), discs, room
linings, and item models that keep every rotation that a vanilla element can express.
"""
import math, zlib
from PIL import Image
from cwlib import Model, FACES, PAL, _face, rng, save_tex, write_json

CLEAR = (0, 0, 0, 0)


def mix(a, b, k): return tuple(round(p + (q - p) * k) for p, q in zip(a, b))


def tone(name, t):
    """Colour at a (fractional) tone of a palette ramp."""
    r = [tuple(int(h[i:i + 2], 16) for i in (0, 2, 4)) for h in PAL[name]]
    t = max(0, min(len(r) - 1, t))
    return mix(r[int(t)], r[min(len(r) - 1, int(t) + 1)], t % 1) + (255,)


def shift(c, d): return tuple(max(0, min(255, k + d)) for k in c[:3]) + (255,)


class Px:
    """A small canvas."""

    def __init__(self, w, h, c=CLEAR):
        self.w, self.h, self.p = w, h, [[c] * w for _ in range(h)]

    def set(self, x, y, c):
        if 0 <= x < self.w and 0 <= y < self.h: self.p[y][x] = c

    def get(self, x, y): return self.p[max(0, min(self.h - 1, y))][max(0, min(self.w - 1, x))]

    def rect(self, x0, y0, x1, y1, c):
        for y in range(y0, y1):
            for x in range(x0, x1): self.set(x, y, c)

    def each(self, f):
        for y in range(self.h):
            for x in range(self.w):
                c = f(x, y)
                if c is not None: self.p[y][x] = c
        return self

    def blit(self, o, x0, y0):
        for y in range(o.h):
            for x in range(o.w):
                if o.p[y][x][3]: self.set(x0 + x, y0 + y, o.p[y][x])

    def image(self):
        im = Image.new('RGBA', (self.w, self.h))
        im.putdata([c for row in self.p for c in row])
        return im


# -------------------------------------------------------------------------------------------------------------- materials
MATS = {}


def mat(f):
    MATS[f.__name__.rstrip('_')] = f
    return f


LIFT, BOARD = 16, 4  # a pour is one block high, a form board a quarter of that


def poured(w, h, oy, edge, t, hi=.8, lo=1.0, holes=True):
    """Board-formed concrete. oy is the height of the face's lower edge, so that boards and pours line up between boxes."""
    px, base = Px(w, h), tone('concrete', t)
    for y in range(h):
        up = oy + h - 1 - y                      # height of this row of pixels
        board = rng(f'board {(up // BOARD) % 12}').choice((-2, 0, 0, 2))
        d = board - (4 if up % BOARD == BOARD - 1 else 0) - (7 if up % LIFT == LIFT - 1 else 0)
        for x in range(w): px.set(x, y, shift(base, d))
    if holes and w >= 20 and h >= 12:            # tie holes: one row in the middle of each pour, near the ends only
        for y in range(2, h - 2):
            if (oy + h - 1 - y) % LIFT == 7:
                for x in (5, w - 6): px.set(x, y, tone('concrete', t - 1.1)); px.set(x, y + 1, shift(base, 5))
    if h > 1:
        for x in range(w):
            if 'u' in edge: px.set(x, 0, tone('concrete', t + hi))
            if 'd' in edge: px.set(x, h - 1, tone('concrete', t - lo))
    return px


@mat
def concrete(w, h, oy=0, edge='ud'): return poured(w, h, oy, edge, 2.6)


@mat
def pale(w, h, oy=0, edge='ud'): return poured(w, h, oy, edge, 3.2)


@mat
def grey(w, h, oy=0, edge='ud'): return poured(w, h, oy, edge, 1.7)


def deck(t):
    """The top of a mass: flat, a joint at every block, no edges."""
    def f(w, h, oy=0, edge=''):
        b = tone('concrete', t)
        return Px(w, h).each(lambda x, y: shift(b, -5 if (x % 16 == 15 and w > 16) or (y % 16 == 15 and h > 16) else 0))
    return f


MATS['concrete_top'], MATS['pale_top'], MATS['grey_top'] = deck(2.9), deck(3.5), deck(1.9)
MATS['concrete_under'], MATS['pale_under'], MATS['grey_under'] = deck(1.9), deck(2.2), deck(1.1)


@mat
def steel(w, h, oy=0, edge='ud'):
    px = Px(w, h, tone('steel', 1))
    if h > 1:
        for x in range(w):
            if 'u' in edge: px.set(x, 0, tone('steel', 1.9))
            if 'd' in edge: px.set(x, h - 1, tone('steel', .2))
    return px


@mat
def steel_top(w, h, oy=0, edge=''): return Px(w, h, tone('steel', 1.35))


@mat
def steel_under(w, h, oy=0, edge=''): return Px(w, h, tone('steel', .3))


@mat
def cells(w, h, oy=0, edge=''):
    """The face of a sunplate: black, ruled into a few large squares."""
    return Px(w, h).each(lambda x, y: tone('steel', 1.2 if x in (w // 3, w - 1 - w // 3) or y in (h // 3, h - 1 - h // 3) else 0) if 0 < x < w - 1 and 0 < y < h - 1 else tone('steel', .7))


@mat
def cast(w, h, oy=0, edge=''):
    """One precast wall block: a joint on two sides, four tie holes."""
    px = poured(w, h, 0, '', 2.9, holes=False)
    for k in range(16): px.set(k, 0, tone('concrete', 3.6)); px.set(k, 15, tone('concrete', 1.6)); px.set(15, k, tone('concrete', 2))
    for x in (3, 11):
        for y in (3, 11): px.set(x, y, tone('concrete', .8)); px.set(x, y + 1, tone('concrete', 3.3))
    return px


@mat
def felt(w, h, oy=0, edge=''):
    """Charcoal felt in soft upright folds."""
    return Px(w, h).each(lambda x, y: tone('steel', (1.35, 1.75, 1.35, .55)[x % 4] - (.35 if y == h - 1 else 0)))


@mat
def felt_top(w, h, oy=0, edge=''): return Px(w, h, tone('steel', 1.45))


@mat
def fluid(w, h, oy=0, edge=''):
    """Near white, so that code can tint it; a few long slow streaks."""
    return Px(w, h).each(lambda x, y: (232, 232, 234, 255) if (x // 6 + y // 3 * 2) % 7 else (246, 246, 248, 255))


@mat
def void(w, h, oy=0, edge=''): return Px(w, h, tone('void', 0))


@mat
def light(w, h, oy=0, edge=''): return Px(w, h, tone('light', 0))


@mat
def signal(w, h, oy=0, edge=''): return Px(w, h, tone('signal', 0))


@mat
def line(w, h, oy=0, edge=''): return Px(w, h, tone('paper', 0))


FLAT = {'void', 'light', 'signal', 'line', 'steel_top', 'steel_under'}  # one colour, so one tile fits every face


# ------------------------------------------------------------------------------------------------------- texture tile cache
_seen, _tiles = {}, {}


def _save_tile(name, px):
    """Writes a 16x16 tile; the picture sits in the bottom left corner and its edge pixels fill the rest (clean mipmaps)."""
    full = Px(16, 16).each(lambda x, y: px.get(x, y - 16 + px.h))
    key = tuple(c for row in full.p for c in row)
    if key not in _seen:
        _seen[key] = name
        save_tex(name, full.image())
    return _seen[key]


def tiles(m, w, h, oy=0, edge='ud', marks=()):
    """Rows (top first) of (texture, width, height) tiles that cover a w x h face whose lower edge is at height oy.
    marks: flat inlays (x0, y0, x1, y1, material) in face pixels from the lower left corner."""
    if m.startswith('@'):
        return [[(m[1:], min(16, w - x), min(16, h - y)) for x in range(0, w, 16)] for y in range(0, h, 16)]
    if m in FLAT: oy, edge = 0, ''
    oy %= BOARD * 12
    key = (m, w, h, oy, edge, tuple(marks))
    if key not in _tiles:
        px, out = MATS[m](w, h, oy, edge), []
        for x0, y0, x1, y1, c in marks:
            px.rect(x0, h - y1, x1, h - y0, MATS[c](1, 1).p[0][0])
        for y in range(0, h, 16):
            row = []
            for x in range(0, w, 16):
                tw, th = min(16, w - x), min(16, h - y)
                part = Px(tw, th).each(lambda i, j: px.p[y + j][x + i])
                name = m if key == (m, 16, 16, 0, 'ud', ()) or (m in FLAT and not marks) else \
                    f'{m}_{w}x{h}' + (f'_y{oy}' if oy else '') + {'ud': '', '': '_n', 'u': '_u', 'd': '_d'}.get(edge, '') \
                    + (f'_m{zlib.crc32(repr(marks).encode()) % 4096:03x}' if marks else '') + ('' if w <= 16 and h <= 16 else f'_{x // 16}{y // 16}')
                row.append((_save_tile(name, part), tw, th))
            out.append(row)
        _tiles[key] = out
    return _tiles[key]


def tex(m, w=16, h=16, oy=0):
    """Name of the 16x16 texture that holds material m drawn for a w x h face (both at most 16)."""
    return tiles(m, w, h, oy)[0][0][0]


tex_ = tex  # for methods that have a parameter called tex


# ----------------------------------------------------------------------------------------------------------------- matrices
def mul(a, b): return [[sum(a[i][k] * b[k][j] for k in range(3)) for j in range(3)] for i in range(3)]


def app(m, v): return tuple(sum(m[i][k] * v[k] for k in range(3)) for i in range(3))


def axis_rot(axis, deg):
    c, s = math.cos(math.radians(deg)), math.sin(math.radians(deg))
    return {'x': [[1, 0, 0], [0, c, -s], [0, s, c]], 'y': [[c, 0, s], [0, 1, 0], [-s, 0, c]], 'z': [[c, -s, 0], [s, c, 0], [0, 0, 1]]}[axis]


ID = [[1, 0, 0], [0, 1, 0], [0, 0, 1]]


def euler(r): return mul(axis_rot('z', r[2]), mul(axis_rot('y', r[1]), axis_rot('x', r[0])))


_cube = []
for _a in range(4):
    for _b in range(4):
        for _c in range(4):
            _m = [[round(k) for k in row] for row in mul(axis_rot('x', 90 * _a), mul(axis_rot('y', 90 * _b), axis_rot('z', 90 * _c)))]
            if _m not in _cube: _cube.append(_m)
_turns = [(ax, an, mul(axis_rot(ax, an), c), c) for ax in 'yxz' for an in (0, 22.5, -22.5, 45, -45) for c in _cube]


def vanilla_rot(m):
    """Nearest (axis, angle, cube rotation) a vanilla element can show for rotation m."""
    return min(_turns, key=lambda t: round(sum((m[i][j] - t[2][i][j]) ** 2 for i in range(3) for j in range(3)), 4))


LETTER = {'n': 'north', 's': 'south', 'w': 'west', 'e': 'east', 'u': 'up', 'd': 'down'}
NORMAL = {'north': (0, 0, -1), 'south': (0, 0, 1), 'west': (-1, 0, 0), 'east': (1, 0, 0), 'up': (0, 1, 0), 'down': (0, -1, 0)}


def rot_error(m, t): return math.sqrt(sum((m[i][j] - t[2][i][j]) ** 2 for i in range(3) for j in range(3)))


def _names(s): return [LETTER[c] for c in ('nsweud' if s in ('a', 'all') else s)]


class Mk(Model):
    """Model with material tiles. tex is a material name, '@name' for a ready texture, or a dict with keys n s w e u d,
    side, all. A material's top and underside come by themselves. skip, glow: strings of face letters ('du'; 'a' = all)."""

    def box(self, bone, a, b, tex, skip='', glow='', rot=None, org=None, edge='ud', marks=None):
        """edge: which ends of the side faces are real edges (leave out the one where another box carries on).
        marks: {face letter: [(x0, y0, x1, y1, material), ...]}, inlays in face pixels from the lower left corner."""
        a, b = [list(map(float, p)) for p in (a, b)]
        a, b = [min(p, q) for p, q in zip(a, b)], [max(p, q) for p, q in zip(a, b)]
        t = tex if isinstance(tex, dict) else {'all': tex}
        sk, gl, marks = _names(skip), _names(glow), marks or {}
        R = ID
        for ax, an in ([rot] if rot and isinstance(rot[0], str) else rot or []): R = mul(axis_rot(ax, an), R)
        assert R is ID or not bone.baked, (self.id, 'rotated box in a baked bone')
        org = org or [(p + q) / 2 for p, q in zip(a, b)]
        put = lambda p: tuple(o + k for o, k in zip(org, app(R, [i - o for i, o in zip(p, org)]))) if R is not ID else p
        faces = []
        for f in FACES:
            if f in sk: continue
            m = t.get(f[0]) or (t.get('side') if f not in ('up', 'down') else None)
            if not m:
                m = t.get('all')
                if m and f in ('up', 'down') and m + {'up': '_top', 'down': '_under'}[f] in MATS: m += {'up': '_top', 'down': '_under'}[f]
            if not m: continue
            n, c, (w, h) = _face(f, a, b)
            if w <= 0 or h <= 0: continue
            iw, ih = math.ceil(w - 1e-6), math.ceil(h - 1e-6)
            top, rows = h, tiles(m, iw, ih, 0 if f in ('up', 'down') else math.floor(a[1]), edge, marks.get(f[0], ()))
            for row in rows:
                left, th = 0, 0
                for name, tw, th in row:
                    x1, y0 = min(w, left + tw), max(0, top - th)
                    lerp = lambda s, r: tuple(c[0][k] + (c[1][k] - c[0][k]) * s / w + (c[3][k] - c[0][k]) * r / h for k in range(3))
                    pts = [lerp(left, y0), lerp(x1, y0), lerp(x1, top), lerp(left, top)]
                    uv = (0, 16 - (top - y0), x1 - left, 16)
                    self._quad(bone, name, app(R, n), [(put(p), u, v) for p, (u, v) in
                                                       zip(pts, ((uv[0], uv[3]), (uv[2], uv[3]), (uv[2], uv[1]), (uv[0], uv[1])))], int(f in gl))
                    lo, hi = [min(p[k] for p in pts) for k in range(3)], [max(p[k] for p in pts) for k in range(3)]
                    faces.append((f, name, uv, lo, hi, f in gl, len(row) > 1 or ih > 16, 0))
                    left = x1
                top -= th
        bone.elements.append((a, b, R, org, faces))

    def room(self, bone, a, b, open='n', tex='void', back=None):
        """The inside of a hollow: walls that face inwards, except on the open sides. back: another material for the far wall."""
        (x0, y0, z0), (x1, y1, z1) = a, b
        for f, p, q, wall in (('n', (x0, y0, z1), (x1, y1, z1), 's'), ('s', (x0, y0, z0), (x1, y1, z0), 'n'), ('e', (x0, y0, z0), (x0, y1, z1), 'w'),
                              ('w', (x1, y0, z0), (x1, y1, z1), 'e'), ('u', (x0, y0, z0), (x1, y0, z1), 'd'), ('d', (x0, y1, z0), (x1, y1, z1), 'u')):
            if wall not in open: self.box(bone, p, q, {f: back if back and f == 'n' else tex}, 'nsweud'.replace(f, ''), edge='')

    def face(self, bone, f, a, b, name, uv, turn=0, glow=False):
        """One face with its own UV rectangle (u0, v0, u1, v1) from a ready texture, turned clockwise by turn degrees."""
        a, b = list(map(float, a)), list(map(float, b))
        f, k = LETTER.get(f, f), turn // 90
        n, c, _ = _face(f, a, b)
        u0, v0, u1, v1 = uv
        base = [(u0, v1), (u1, v1), (u1, v0), (u0, v0)]
        self._quad(bone, name, n, [(c[i], *base[(i + k) % 4]) for i in range(4)], int(glow))
        lo, hi = [min(p[i] for p in c) for i in range(3)], [max(p[i] for p in c) for i in range(3)]
        bone.elements.append((a, b, ID, (8, 8, 8), [(f, name, tuple(uv), lo, hi, glow, True, turn)]))

    def _polar(self, c, axis, r, an, d):
        """Point at radius r, angle an (degrees), offset d along the axis, round c."""
        u, v = r * math.sin(math.radians(an)), r * math.cos(math.radians(an))
        return {'x': (c[0] + d, c[1] + v, c[2] + u), 'y': (c[0] + u, c[1] + d, c[2] + v), 'z': (c[0] - u, c[1] + v, c[2] + d)}[axis]

    def _solid(self, bone, tex, pts, uv, glow, axis, flip):
        """Quad wound so that it faces away from `flip` (a point inside)."""
        n = [0, 0, 0]
        for i in range(4):
            p, q = pts[i], pts[(i + 1) % 4]
            n[0] += (p[1] - q[1]) * (p[2] + q[2]); n[1] += (p[2] - q[2]) * (p[0] + q[0]); n[2] += (p[0] - q[0]) * (p[1] + q[1])
        ctr = [sum(p[k] for p in pts) / 4 for k in range(3)]
        order = range(4) if sum(a * (b - f) for a, b, f in zip(n, ctr, flip)) >= 0 else (1, 0, 3, 2)
        l = math.sqrt(sum(k * k for k in n)) or 1
        s = (1 if order == range(4) else -1) / l
        self._quad(bone, tex, [k * s for k in n], [(pts[i], *uv[j]) for j, i in enumerate(order)], glow)

    def _ghost(self, bone, a, b, tex, rot=None, org=None):
        """An element that only the item model sees."""
        keep = len(bone.quads)
        self.box(bone, a, b, tex, rot=rot, org=org)
        del bone.quads[keep:]

    def disc(self, bone, c, axis, r, d, tex, n=16, skip=''):
        """A solid n-sided disc with plain faces. skip: f / b leaves out the face at the low / high end of the axis, s the rim."""
        k, step, h, wo = 1 / math.cos(math.pi / n), 360 / n, d / 2, 2 * r * math.tan(math.pi / n)
        cap = tex + '_top' if tex + '_top' in MATS else tex
        Ts, Tc = tex_(tex, math.ceil(wo), min(16, math.ceil(d))), tex_(cap)
        for i in range(n):
            if 's' in skip: break
            a, b = i * step - step / 2, i * step + step / 2
            self._solid(bone, Ts, [self._polar(c, axis, r * k, q, e) for q, e in ((a, -h), (b, -h), (b, h), (a, h))],
                        [(0, 16), (min(16, wo), 16), (min(16, wo), 16 - min(16, d)), (0, 16 - min(16, d))], 0, axis, c)
        for s, e in (('f', -h), ('b', h)):
            if s in skip: continue
            ps = [self._polar(c, axis, r * k, i * step + step / 2, e) for i in range(n)]
            uv = [(8 + 7 * math.sin(math.radians(i * step + step / 2)), 8 - 7 * math.cos(math.radians(i * step + step / 2))) for i in range(n)]
            for i in range(1, n // 2):
                q = [i - 1, i, n - 1 - i, n - i]
                self._cap(bone, Tc, [ps[j] for j in q], [uv[j] for j in q], 0, c)
        x, y, z = c
        for i in range(n // 2):  # for the item model: the same disc as n / 2 crossed slabs
            u = wo / 2
            self._ghost(bone, *{'y': ((x - u, y - h, z - r), (x + u, y + h, z + r)), 'z': ((x - u, y - r, z - h), (x + u, y + r, z + h)),
                                'x': ((x - h, y - r, z - u), (x + h, y + r, z + u))}[axis], tex, (axis, i * step), c)

    def _cap(self, bone, tex, pts, uv, g, inside):
        n = [0, 0, 0]
        for i in range(4):
            p, q = pts[i], pts[(i + 1) % 4]
            n[0] += (p[1] - q[1]) * (p[2] + q[2]); n[1] += (p[2] - q[2]) * (p[0] + q[0]); n[2] += (p[0] - q[0]) * (p[1] + q[1])
        l = math.sqrt(sum(k * k for k in n)) or 1
        out = sum(a * (b - f) for a, b, f in zip(n, pts[0], inside)) >= 0
        if not out: pts, uv, n = pts[::-1], uv[::-1], [-k for k in n]
        self._quad(bone, tex, [k / l for k in n], [(p, *u) for p, u in zip(pts, uv)], g)

    # ------------------------------------------------------------------------------------------------------------- export
    def _rest(self, bone):
        """Rest pose of a bone as (rotation, translation)."""
        by = {b.name: b for b in self.bones}
        R, T = ID, (0, 0, 0)
        chain = []
        while bone: chain.append(bone); bone = by.get(bone.parent)
        for b in reversed(chain):
            Q = euler(b.rot)
            off = tuple(p - q for p, q in zip(b.pivot, app(Q, b.pivot)))
            T = tuple(t + k for t, k in zip(T, app(R, off)))
            R = mul(R, Q)
        return R, T

    def _elements(self, bones, posed=False):
        out, texs = [], {}
        key = lambda name: '#' + texs.setdefault(name, f't{len(texs)}')
        r3 = lambda p: [round(k, 3) + 0.0 for k in p]
        for bone in bones:
            BR, BT = self._rest(bone) if posed else (ID, (0, 0, 0))
            for a, b, R, org, faces in bone.elements:
                M = mul(BR, R)
                # each tile (or the whole box, if no face is tiled) becomes one element
                groups = {}
                for f, name, uv, lo, hi, g, split, turn in faces:
                    k = ((tuple(lo), tuple(hi)) if split else (tuple(a), tuple(b))) + (g,)
                    groups.setdefault(k, []).append((f, name, uv, turn))
                for (lo, hi, g), fs in groups.items():
                    ctr = [(p + q) / 2 for p, q in zip(lo, hi)]
                    half = [(q - p) / 2 for p, q in zip(lo, hi)]
                    if M is ID or all(abs(M[i][j] - ID[i][j]) < 1e-9 for i in range(3) for j in range(3)):
                        e = {'from': r3(p + t for p, t in zip(lo, BT)), 'to': r3(p + t for p, t in zip(hi, BT)), 'faces': {}}
                        for f, name, uv, turn in fs:
                            e['faces'][f] = {'uv': r3(uv), 'texture': key(name), **({'rotation': turn} if turn else {})}
                    else:
                        best = vanilla_rot(M)
                        ax, an, _, C = best
                        w = [o + k for o, k in zip(org, app(R, [i - o for i, o in zip(ctr, org)]))]
                        w = [k + t for k, t in zip(app(BR, w), BT)]
                        long = half.index(max(half))
                        if rot_error(M, best) > .2 and max(half) > 2.2 * sorted(half)[1] and len(fs) > 2:
                            out += self._steps(M, w, half, long, fs, key, r3, g)  # a slanted post: a stair of short pieces
                            continue
                        h2 = [abs(k) for k in app(C, half)]
                        nlo, nhi = [p - q for p, q in zip(w, h2)], [p + q for p, q in zip(w, h2)]
                        e = {'from': r3(nlo), 'to': r3(nhi), 'faces': {}}
                        if an: e['rotation'] = {'origin': r3(w), 'axis': ax, 'angle': an}
                        for f, name, uv, turn in fs:
                            n2 = app(C, NORMAL[f])
                            f2 = next(k for k, v in NORMAL.items() if v == tuple(n2))
                            old = [q - o for q, o in zip(_face(f, lo, hi)[1][0], ctr)]
                            cn = [p + q for p, q in zip(app(C, old), w)]
                            new = _face(f2, nlo, nhi)[1]
                            k = min(range(4), key=lambda i: sum((p - q) ** 2 for p, q in zip(new[i], cn)))
                            d = {'uv': r3(uv), 'texture': key(name)}
                            if (turn // 90 - k) % 4: d['rotation'] = (turn // 90 - k) % 4 * 90
                            e['faces'][f2] = d
                    if g: e['shade'] = False
                    out.append(e)
        return out, {v: f'clamorworks:block/{k}' for k, v in texs.items()}

    def _steps(self, M, w, half, long, fs, key, r3, g):
        out, d = [], [M[i][long] for i in range(3)]
        up = max(range(3), key=lambda i: abs(d[i]))
        thick = sorted(half)[1]
        n = max(2, math.ceil(half[long] / thick))
        h = [thick] * 3
        h[up] = half[long] * abs(d[up]) / n + .01
        name = {f: (t, uv) for f, t, uv, _ in fs}
        for i in range(n):
            o = [p + q * half[long] * (2 * (i + .5) / n - 1) for p, q in zip(w, d)]
            e = {'from': r3(p - q for p, q in zip(o, h)), 'to': r3(p + q for p, q in zip(o, h)), 'faces': {}}
            for f in FACES:
                t, uv = name.get(f) or next(iter(name.values()))
                e['faces'][f] = {'uv': [0, 8, min(16, round(2 * thick, 2)), min(16, round(8 + 2 * h[up], 2))], 'texture': key(t)}
            if g: e['shade'] = False
            out.append(e)
        return out

    def save(self, block_model=True, particle='concrete', cutout=False, item=True, fit=None, lift=0.0):
        """Writes the cw_model, the chunk model of the baked bones and the item model."""
        self.cutout = cutout
        if particle in MATS: particle = tex(particle)
        super().save(block_model, particle)
        if item: self.save_item(fit, lift, particle)

    def _save_block_model(self, particle):
        els, texs = self._elements([b for b in self.bones if b.baked])
        for e in els:
            assert min(e['from']) >= -16 and max(e['to']) <= 32, f'{self.id}: baked box outside -16..32: {e["from"]} {e["to"]}'
        o = {'parent': 'block/block', 'ambientocclusion': False, 'textures': {'particle': f'clamorworks:block/{particle}', **texs}}
        if self.cutout: o['render_type'] = 'minecraft:cutout'
        o['elements'] = els
        write_json(f'models/block/{self.id}.json', o, compact=True)

    def save_item(self, fit=None, lift=0.0, particle='concrete', id=None):
        """Item model: every bone in its rest pose, centred and scaled so that it fills an inventory slot. fit: extra scale."""
        els, texs = self._elements(self.bones, posed=True)
        lo = [min(e['from'][k] for e in els) for k in range(3)]
        hi = [max(e['to'][k] for e in els) for k in range(3)]
        wide, tall = (hi[0] - lo[0] + hi[2] - lo[2]) / 16, (hi[1] - lo[1]) / 16
        s = min(1, 15.2 / (7.07 * wide), 15.2 / (8.66 * tall + 3.54 * wide)) * (fit or 1)
        mid = [(p + q) / 2 for p, q in zip(lo, hi)]
        put = lambda p: [round(8 + (c - o) * s + (lift if k == 1 else 0), 3) for k, (c, o) in enumerate(zip(p, mid))]
        for e in els:
            e['from'], e['to'] = put(e['from']), put(e['to'])
            if 'rotation' in e: e['rotation']['origin'] = put(e['rotation']['origin'])
        o = {'parent': 'block/block', 'textures': {'particle': f'clamorworks:block/{particle}', **texs}}
        if getattr(self, 'cutout', False): o['render_type'] = 'minecraft:cutout'
        o['elements'] = els
        write_json(f'models/item/{id or self.id}.json', o, compact=True)


# ------------------------------------------------------------------------------------------------------------- blockstates
TURN = {'north': 0, 'east': 90, 'south': 180, 'west': 270}


def variant(model, y=0, x=0):
    v = {'model': f'clamorworks:block/{model}'}
    if x: v['x'] = x
    if y: v['y'] = y
    return v


def facing_state(id, model=None):
    write_json(f'blockstates/{id}.json', {'variants': {f'facing={f}': variant(model or id, y) for f, y in TURN.items()}})
