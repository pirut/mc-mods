"""Skarn (living rock), their geode nest, the turrets, the great bell, lodes and seeps. Look: SPEC section 1, brutalist.

Rock is hewn(): a plain block with a corner or two struck off, flat planes, next to no texture. Concrete and steel are slab():
axis-aligned, one quad a side where the surface allows it. Each Skarn has one seam of light.

Creatures are authored as stones (bones) plus pose functions: pose(t) -> {bone: {'pos','rot','scale'}}. motion() samples a pose
function, drops what does not move and thins the keys. Feet are solved against the ground, so they neither sink nor slide.
"""
import math
from PIL import Image
from cwlib import PAL, Model, rgb, rng, save_tex, write_json, _face, FACES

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


# ------------------------------------------------------------------ shapes
def dot(a, b): return sum(p * q for p, q in zip(a, b))
def cross(a, b): return (a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
def unit(a): return mul(a, 1 / (math.hypot(*a) or 1))


def clip(pts, n, d):
    """The part of a polygon with n.p <= d, and the points where its outline crosses the plane."""
    out, hit = [], []
    for p, q in zip(pts, pts[1:] + pts[:1]):
        a, b = dot(n, p) - d, dot(n, q) - d
        if a <= 1e-6: out.append(p)
        if (a < -1e-6 and b > 1e-6) or (a > 1e-6 and b < -1e-6): c = mix(p, q, a / (a - b)); out.append(c); hit.append(c)
        elif abs(a) <= 1e-6: hit.append(p)
    return out, hit


LIPPED = {'~stone', '~cut', 'ward_concrete', 'ward_steel'}     # tiles with a lit first row; `_low` is the same without it


class Art(Model):
    """Model plus hewn rock and poured slabs. Textures written as '~cut' mean skarn_cut_g0."""

    def __init__(self, id, size=(1, 1, 1)):
        super().__init__(id, size)
        self.r = rng('shape:' + id)
        self.at = {}

    def bone(self, name, parent=None, pivot=(8, 0, 8), rot=(0, 0, 0), baked=False):
        b = self.at[name] = super().bone(name, parent, pivot, rot, baked)
        b.planes = []      # axis-aligned faces for the block and item models: (face, from, to, texture, uv, glow)
        return b

    @staticmethod
    def _n(t): return 'skarn_' + t[1:] + '_g0' if t[0] == '~' else t

    def facet(self, bone, pts, tex, glow=0, move=None):
        """A flat polygon, counter-clockwise from outside. The texture's top row lies along its upper edge; what is more than
        16 px below that edge continues in `<tex>_low`; sideways it is stretched if need be (the tiles are near plain)."""
        p = [a for a, b in zip(pts, pts[1:] + pts[:1]) if math.dist(a, b) > 1e-3]
        if len(p) < 3: return
        n = unit(tuple(map(sum, zip(*[cross(sub(p[i], p[0]), sub(p[i + 1], p[0])) for i in range(1, len(p) - 1)]))))
        v = (0, 0, -1) if abs(n[1]) > .93 else unit(sub((0, 1, 0), mul(n, n[1]))); u = cross(v, n)
        hi, lo = max(dot(v, q) for q in p), min(dot(v, q) for q in p); flat = abs(n[1]) > .93 or glow
        s0, s1 = min(dot(u, q) for q in p), max(dot(u, q) for q in p); fu = min(1, 16 / (s1 - s0)); ou = self.r.randint(0, int(16 - (s1 - s0) * fu))
        rows = 1 if flat else max(1, math.ceil((hi - lo) / 16 - .03)); fv = min(1, 16 / (hi - lo)) if rows == 1 else 1
        for k in range(rows):
            c = p
            if rows > 1:
                if k: c, _ = clip(c, v, hi - 16 * k)
                if k < rows - 1: c, _ = clip(c, mul(v, -1), -(hi - 16 * (k + 1)))
            if len(c) < 3: continue
            c = [a for a, b in zip(c, c[1:] + c[:1]) if math.dist(a, b) > 1e-3]
            uv = [((dot(u, q) - s0) * fu + ou, clamp((hi - 16 * k - dot(v, q)) * fv, 0, 16)) for q in c]
            w = [move(q) for q in c] if move else c; t = self._n(tex + '_low' if k and tex in LIPPED else tex)
            for i in range(1, len(c) - 1, 2):
                j = (0, i, i + 1, min(i + 2, len(c) - 1)); self.quad(bone, t, [(w[a], *uv[a]) for a in j], n=move(n, True) if move else n, glow=glow)

    def hewn(self, bone, a, b, cuts=(), t=0, u=0, turn=None, at=None, mat=('~stone', '~cut', '~top', '~under'), glow=0):
        """A block from a to b with pieces struck off. cuts: [(direction, depth)], depth measured in from the furthest corner.
        t / u: how far the top / bottom is drawn in, a number or (west, east, north, south). turn: degrees about `at`."""
        (x0, y0, z0), (x1, y1, z1) = a, b; t, u = [k if isinstance(k, tuple) else (k,) * 4 for k in (t, u)]; c = {}
        for yi, y, (w, e, n, s) in ((0, y0, u), (1, y1, t)):
            for xi, zi in ((0, 0), (1, 0), (0, 1), (1, 1)): c[xi, yi, zi] = (x1 - e if xi else x0 + w, y, z1 - s if zi else z0 + n)
        side, chip, top, under = mat
        faces = [([c[i] for i in _face(f, (0, 0, 0), (1, 1, 1))[1]], {'up': top, 'down': under}.get(f, side)) for f in FACES]
        for n, depth in cuts:
            n = unit(n); d = max(dot(n, p) for p in c.values()) - depth; kept, ring = [], []
            for p, tx in faces:
                p, hit = clip(p, n, d); ring += hit
                if len(p) > 2: kept.append((p, tx))
            ring = list({tuple(round(k, 3) for k in p): p for p in ring}.values())
            if len(ring) > 2:
                mid = mul(tuple(map(sum, zip(*ring))), 1 / len(ring)); e1 = unit(sub(ring[0], mid)); e2 = cross(n, e1)
                ring.sort(key=lambda p: math.atan2(dot(sub(p, mid), e2), dot(sub(p, mid), e1))); kept.append((ring, chip))
            faces = kept
        move = None
        if turn: m, o = rot(turn), at or mul(add(a, b), .5); move = lambda p, d=False: mv(m, p) if d else add(mv(m, sub(p, o)), o)
        for p, tx in faces: self.facet(bone, p, tx, glow, move)

    def lathe(self, bone, c, prof, n=8, axis='y', turn=0):
        """Turned shape: prof = [(radius, height, tex, glow), ...], outside upwards (inside downwards); the tex of a point
        covers the band that leads to the next point. Flats face the axes."""
        k = 'xyz'.index(axis); i, j = (k + 1) % 3, (k + 2) % 3; R = 1 / cos(180 / n)
        def pt(a, r, h):
            p = [0, 0, 0]; p[i], p[j], p[k] = c[i] + r * R * cos(a), c[j] + r * R * sin(a), c[k] + h; return tuple(p)
        for (r0, h0, tx, gl), (r1, h1, *_) in zip(prof, prof[1:]):
            if not tx: continue
            for s in range(n):
                a1, a0 = turn + 360 * (s + .5) / n, turn + 360 * (s + 1.5) / n
                self.facet(bone, [pt(a1, r0, h0), pt(a0, r0, h0), pt(a0, r1, h1), pt(a1, r1, h1)], tx, gl)

    def slab(self, bone, a, b, mat='concrete', skip='', lip=True, ties=False, faces=None, glow=0):
        """A poured or rolled box. mat: concrete, steel, void, light, signal, or 'stone' and 'glow' for Skarn. lip: a lit upper edge.
        ties: leave the holes of the form ties, so tile instead of stretching. faces: {'north': mat} for single faces."""
        a, b = tuple(map(float, a)), tuple(map(float, b))
        for f in FACES:
            if f[0] in skip: continue
            k = (faces or {}).get(f, mat); n, c, (w, h) = _face(f, a, b); q = lambda s, r: mix(mix(c[0], c[1], s), mix(c[3], c[2], s), r)
            plain = k in ('void', 'light', 'signal', 'bore', 'glow'); rock = k == 'stone'; name = '~' if rock else 'ward_'
            if plain or f in ('up', 'down'):
                t = '~light' if k == 'glow' else f'ward_{k}' if plain else name + ({'up': 'top', 'down': 'under'}[f] if rock else k + {'up': '_top', 'down': '_under'}[f])
                tiles = [(0, 1, 0, 1, t, (0, 0, 16, 16))]
            else:
                nv = max(1, math.ceil(h / 16 - 1e-6)); nu = max(1, math.ceil(w / 16 - 1e-6)) if ties else 1; tiles = []
                for i in range(nu):
                    for j in range(nv):
                        s0, s1, r1, r0 = i * 16 / w if ties else 0, min(1, (i + 1) * 16 / w) if ties else 1, 1 - j * 16 / h, max(0, 1 - (j + 1) * 16 / h)
                        t = name + k + ('_low' if j or not lip else '')
                        if ties and (s1 - s0) * w > 10 and (r1 - r0) * h > 9: t += '_tie'
                        tiles.append((s0, s1, r0, r1, t, (0, 0, min(16, (s1 - s0) * w), min(16, (r1 - r0) * h))))
            for s0, s1, r0, r1, t, (u0, v0, u1, v1) in tiles:
                g = 1 if glow or k in ('light', 'glow') else 0; t = self._n(t); p = [q(s0, r0), q(s1, r0), q(s1, r1), q(s0, r1)]
                self._quad(bone, t, n, [(p[0], u0, v1), (p[1], u1, v1), (p[2], u1, v0), (p[3], u0, v0)], g)
                lo, hi = [tuple(fn(k_[i] for k_ in p) for i in range(3)) for fn in (min, max)]; bone.planes.append((f, lo, hi, t, (u0, v0, u1, v1), g))

    def _elements(self, bones):
        """Vanilla elements: one for each face, flat, with the quads' own UVs."""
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


# ------------------------------------------------------------------ textures
# Skarn: underside, body, struck face, top, and the light (plain, and one tone deeper for the sides of a crystal)
GRADES = [
    (['39434d', '55626f', '687684', '7f8d9a'], ['ffab2e', 'f08a12']),   # slate, amber
    (['4a302a', '74493e', '895a4d', 'a3705f'], ['fffaf0', 'dcd3c6']),   # clay, white
    (['9b9486', 'cbc4b4', 'dcd6c8', 'efebe1'], ['d81e42', 'a81233']),   # chalk, crimson
    (['0b0c0f', '1a1b21', '27292f', '3a3d45'], ['35e57a', '1fb65a']),   # obsidian, green
]


def blend(a, b, k): return ''.join(f'{round(int(a[i:i + 2], 16) * (1 - k) + int(b[i:i + 2], 16) * k):02x}' for i in (0, 2, 4))


def paint(fn, h=16):
    img = Image.new('RGBA', (16, h))
    for y in range(h):
        for x in range(16): img.putpixel((x, y), rgb(fn(x, y)))
    return img


def strokes(name, n, long=(4, 9)):
    """A few faint flat strokes: {(x, y): -1 or 1}. All the grain a stone gets."""
    r = rng(name); out = {}
    for i in range(n):
        x, y, l, d = r.randrange(16), 2 + int(i * 13 / n) + r.randint(0, 1), r.randint(*long), r.choice((-1, 1))
        for k in range(l): out[(x + k) % 16, y] = d
    return out


def skarn_tiles():
    grain = {k: strokes('skarn ' + k, n) for k, n in (('stone', 4), ('stone_low', 4), ('cut', 2), ('cut_low', 2), ('top', 3), ('under', 0))}
    for g, ((under, body, cut, top), (light, deep)) in enumerate(GRADES):
        base = {'stone': body, 'stone_low': body, 'cut': cut, 'cut_low': cut, 'top': top, 'under': under}
        for name, c in base.items():
            lit, dim = blend(c, top, .3) if c != top else blend(c, 'ffffff', .12), blend(c, under, .22)
            edge = blend(c, top, .75)
            save_tex(f'skarn_{name}_g{g}', paint(lambda x, y: edge if y == 0 and name in ('stone', 'cut') else {0: c, 1: lit, -1: dim}[grain[name].get((x, y), 0)]))
        save_tex(f'skarn_light_g{g}', paint(lambda x, y: light)); save_tex(f'skarn_light_deep_g{g}', paint(lambda x, y: deep))


def conc(t):
    """Concrete at tone t, 0 dark to 4 light, between the palette's steps."""
    p = PAL['concrete']; i = min(3, int(t)); return blend(p[i], p[i + 1], t - i)


def ward_tiles():
    """Board-formed concrete and blackened steel for the turrets and the bell."""
    st, void = PAL['steel'], PAL['void'][0]; boards = (2.04, 1.94, 2.1, 1.98)
    def wall(lip, tie):
        def f(x, y):
            if lip and y == 0: return conc(3.1)
            if tie and (x, y) in ((4, 9), (5, 9)): return conc(.9)
            if tie and (x, y) in ((4, 10), (5, 10)): return conc(1.3)
            return conc(boards[y // 4] - (.22 if y % 4 == 3 else 0))
        return paint(f)
    for lip in (1, 0):
        for tie in (0, 1): save_tex('ward_concrete' + ('' if lip else '_low') + ('_tie' if tie else ''), wall(lip, tie))
    save_tex('ward_concrete_top', paint(lambda x, y: conc(2.9))); save_tex('ward_concrete_under', paint(lambda x, y: conc(.9)))
    save_tex('ward_steel', paint(lambda x, y: st[2] if y == 0 else st[1])); save_tex('ward_steel_low', paint(lambda x, y: st[1]))
    save_tex('ward_steel_top', paint(lambda x, y: blend(st[1], st[2], .7))); save_tex('ward_steel_under', paint(lambda x, y: st[0]))
    save_tex('ward_void', paint(lambda x, y: void)); save_tex('ward_light', paint(lambda x, y: PAL['light'][0])); save_tex('ward_signal', paint(lambda x, y: PAL['signal'][0]))
    save_tex('ward_bore', paint(lambda x, y: st[2] if min(x, y, 15 - x, 15 - y) < 3 else '0c0c0c'))


# ------------------------------------------------------------------ creatures
LIGHT = ('~light', '~light_deep', '~light', '~light_deep')


def tooth(m, b, L):
    """One flat triangular tooth of the chipper's disc, swept back against the spin."""
    A, B, C = (10.4, 12, 5.6), (10.4, 12, 10.4), (8 + L, 11.3, 10.1); a, b_, c = (10.4, 10.5, 5.6), (10.4, 10.5, 10.4), (8 + L, 10.9, 10.1)
    for p, t in (((A, B, C), '~top'), ((a, c, b_), '~under'), ((a, A, C, c), '~cut'), ((c, C, B, b_), '~cut'), ((b_, B, A, a), '~under')): m.facet(b, list(p), t)


def chipper():
    """A top-heavy plinth that tumbles along on three stub legs, a stone saw turning on its head."""
    m = Art('skarn_chipper')
    for i, (x, z, top) in enumerate(((4, 4.8, (1.5, -.7, 1.3, -.7)), (12, 4.8, (-.7, 1.5, 1.3, -.7)), (8, 13, (.5, .5, -.9, 1.7)))):
        m.hewn(m.bone(f'leg{i + 1}', None, (x, 4.6, z)), (x - 2.6, 0, z - 2.6), (x + 2.6, 6.2, z + 2.6), t=top)
    body = m.bone('body', None, (8, 5, 8))
    m.hewn(m.bone('plinth', body, (8, 5, 8)), (3.4, 4.3, 3.6), (12.6, 6.5, 12.6), u=1.5)
    up = m.bone('crown', body, (8, 8, 8))
    m.hewn(up, (1.4, 6.3, 1.7), (14.6, 9.7, 14.3), [((1, 0, -1), 2.6), ((-1, 0, 1), 3.2), ((-1, 0, -1), 1.2)], u=2.6)
    m.slab(m.bone('core', up, (8, 10.1, 8)), (3.6, 9.5, 3.6), (12.4, 10.7, 12.4), 'glow')
    disc = m.bone('disc', body, (8, 10.5, 8))
    m.hewn(disc, (3.9, 10.5, 3.9), (12.1, 12.7, 12.1), [((x, 0, z), 1.9) for x in (-1, 1) for z in (-1, 1)], t=.7)
    for i in range(7): tooth(m, m.bone(f'flake{i + 1}', disc, (8, 11.1, 8), (0, 360 * i / 7, 0)), 9.1)
    m.hewn(m.bone('cap', disc, (8, 12.2, 8)), (5.8, 12.6, 5.8), (10.2, 14, 10.2), t=.8, turn=(0, 20, 0))

    def idle(t):
        a = TAU * t / 2.4; p = {'body': {'pos': (0, .2 * math.sin(2 * a), 0), 'rot': (2.2 * math.sin(a), 0, 2.2 * math.cos(a))}, 'disc': {'rot': (0, -150 * t, 0)}}
        k = 1 + .2 * math.sin(2 * a); p['core'] = {'scale': (1, k, 1)}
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
        k = track(t, (0, 1), (.24, 1.7), (.42, 1.3), (.9, 1)); p['core'] = {'scale': (1, k, 1)}
        return p
    m.motion('attack', .9, attack, 36, loop=False, hit=.42)
    fl = [f'flake{i + 1}' for i in range(7)]
    m.collapse(1.3, ['disc', 'cap', *fl, 'crown', 'plinth', 'leg1', 'leg2', 'leg3'], 7, 5, snuff=('core',), stagger=.3, g=330.,
               flat={'plinth': (9, 20, 4), 'crown': (172, 15, 6), 'disc': (14, 40, -8), 'leg1': (88, 30, 0), 'leg2': (84, -50, 0), 'leg3': (-90, 20, 0),
                     **{f: (r_ * 1.5, 360 * i / 7 + r_ * 4, 0) for i, (f, r_) in enumerate(zip(fl, (3, -4, 6, -2, 5, -6, 2)))}})
    m.save(block_model=False)


def ram():
    """A stepped mass on four pillars, a battering stone hung from the lintel before it."""
    m = Art('skarn_ram', (2, 2, 2))
    for i, (x, z) in enumerate(((2.6, 6), (13.4, 6), (2.6, 18.4), (13.4, 18.4))):
        m.hewn(m.bone(f'leg{i + 1}', None, (x, 9.5, z)), (x - 3.6, 0, z - 3.6), (x + 3.6, 10.4, z + 3.6), t=.5)
    body = m.bone('body', None, (8, 10, 11))
    m.hewn(m.bone('hull', body, (8, 11, 12)), (-1.8, 9, 1.8), (17.8, 13.4, 22.6), u=.5)
    chest = m.bone('chest', body, (8, 15, 7))
    m.hewn(chest, (-2.6, 15, 1.2), (18.6, 21.6, 13), [((1, 0, -1), 3), ((-1, 0, -1), 1.6)])
    m.slab(m.bone('core', chest, (8, 13.9, 12)), (-.4, 13.2, 3), (16.4, 15.2, 21.4), 'glow', skip='ud')
    m.hewn(m.bone('rump', body, (8, 15, 17)), (-1.8, 15, 12.6), (17.8, 18.6, 23), [((-1, 0, 1), 3), ((0, -1, 1), 1.4)])
    for i, (a, b, c) in enumerate((((-1, 17, 17.4), (17, 19.4, 24.4), ((1, 0, 1), 3.4)), ((-2.2, 18.3, 10.6), (18.2, 22.1, 18.8), ((-1, 1, 0), 1.8)), ((-3.4, 21.4, .4), (19.4, 25.2, 12.2), ((1, 1, 0), 2)))):
        m.hewn(m.bone(f'plate{i + 1}', body, (8, a[1], b[2])), a, b, [c])
    yoke = m.bone('yoke', body, (8, 20, 3))
    m.hewn(yoke, (-4.6, 20, -9.6), (20.6, 26.8, 1.6), [((1, 0, -1), 3), ((0, 1, -1), 1.6), ((-1, -1, 0), 2)])
    slab = m.bone('slab', yoke, (8, 22.5, -6.1))
    for x in (3, 13): m.hewn(slab, (x - 1.9, 12.6, -7.8), (x + 1.9, 21.4, -4.4))
    m.hewn(slab, (-5.6, 3.6, -10), (21.6, 13, -2.6), [((-1, 0, -1), 2), ((1, 0, -1), 3.4), ((1, 1, 0), 2), ((-1, -1, 0), 1.6)])
    plates = ('plate1', 'plate2', 'plate3')

    def rattle(p, t, t0, amp, per=None):
        for i, n in enumerate(plates):
            d = (t - t0 - .03 * i) % per if per else t - t0 - .03 * i
            p[n] = {'rot': (ring_out(d, 0, amp, 7, 9), 0, ring_out(d, .02, amp * .6, 6, 9)), 'pos': (0, abs(ring_out(d, 0, amp * .12, 7, 9)), 0)}

    def idle(t):
        a = TAU * t / 3.2; p = {'body': {'pos': (0, -.3 + .3 * math.sin(a), 0), 'rot': (.8 * math.sin(a), 0, 0)}, 'slab': {'rot': (4 * math.sin(a - .9), 0, 1.2 * math.sin(a))}}
        k = 1 + .15 * math.sin(2 * a); p['core'] = {'scale': (1, k, 1)}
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
        k = track(t, (0, 1), (.45, 1.5), (.64, 1.2), (1.3, 1)); p['core'] = {'scale': (1, k, 1)}
        rattle(p, t, .64, 12)
        return p
    m.motion('attack', 1.3, attack, 52, loop=False, hit=.64)
    m.collapse(1.8, ['yoke', 'slab', 'plate3', 'plate2', 'plate1', 'chest', 'rump', 'hull', 'leg1', 'leg2', 'leg3', 'leg4'], 8, 4, snuff=('core',), n=42, g=330.,
               delay={'slab': 0, 'yoke': .22, 'leg1': .36, 'leg2': .5, 'leg3': .58, 'leg4': .46, 'hull': .5, 'rump': .54, 'chest': .48, 'plate1': .62, 'plate2': .58, 'plate3': .52},
               flat={'slab': (84, 6, 0), 'yoke': (-12, 14, 5), 'plate3': (14, -22, 9), 'plate2': (-8, 30, -7), 'plate1': (-16, -15, 5), 'chest': (7, 8, -6), 'rump': (-9, -12, 7),
                     'hull': (3, 4, 3), 'leg1': (86, 60, 0), 'leg2': (82, -40, 0), 'leg3': (-88, 30, 0), 'leg4': (-85, -70, 0)})
    m.save(block_model=False)


def lobber():
    """Seven stones circling a hovering bowl; now and then one drops in and is flung."""
    m = Art('skarn_lobber', (2, 2, 2)); Y = 21
    bowl = m.bone('bowl', None, (8, 15, 8)); O = (8, 0, 8)
    m.lathe(bowl, O, [(0, 12.1, '~under', 0), (3.9, 12.1, '~stone', 0), (8.8, 16, '~stone', 0), (9.4, 20.4, '~top', 0), (7, 20.4, '~stone', 0), (4.6, 15.2, '~under', 0), (0, 15.2, None, 0)], 6)
    m.lathe(bowl, O, [(0, 10.4, '~light', 1), (3.5, 10.4, '~light', 1), (3.5, 12.2, None, 0)], 6)
    k1 = m.bone('keel1', bowl, (8, 11, 8)); k2 = m.bone('keel2', k1, (8, 7.2, 8))
    m.hewn(k1, (3, 6.2, 3), (13, 10.6, 13), [((1, 0, 1), 3), ((-1, 0, -1), 2.4)], u=2.4); m.hewn(k2, (5, 3.1, 5), (11, 6.3, 11), u=2.1)
    ring = m.bone('ring', None, (8, Y, 8)); R = 14.2; r = rng('lobber stones')
    for i in range(7):
        s = m.bone(f'stone{i + 1}', ring, (8, Y, 8), (0, 360 * i / 7, 0)); x = 8 + R
        w, h, l = r.uniform(2.2, 2.7), r.uniform(1.9, 2.4), r.uniform(2.7, 3.3); tn = (r.uniform(-25, 25), r.uniform(-15, 15), r.uniform(-25, 25))
        m.hewn(s, (x - w, Y - h, 8 - l), (x + w, Y + h, 8 + l), [((1, 1, r.choice((-1, 1))), 2), ((-1, -1, r.choice((-1, 0, 1))), 1.4)], turn=tn, at=(x, Y, 8))
    SP = 2.8   # seconds a stone takes for one round

    def orbit(p, t, tilt, rate=1.):
        p['ring'] = {'rot': tilt}
        for i in range(7): p[f'stone{i + 1}'] = {'rot': (0, 360 * t / SP * rate, 0), 'pos': (0, .5 * math.sin(TAU * (t / SP * 2 + i * 3 / 7)), 0)}

    def hang(p, a, amp=1.):
        p['keel1'] = {'rot': (2.5 * amp * math.sin(a - .8), 0, 2.5 * amp * math.cos(a - .8))}; p['keel2'] = {'rot': (5 * amp * math.sin(a - 1.6), 0, 5 * amp * math.cos(a - 1.6)), 'pos': (0, .3 * math.sin(a), 0)}

    def idle(t):
        a = TAU * t / SP; p = {'bowl': {'pos': (0, .6 * math.sin(a), 0), 'rot': (1.5 * math.cos(a), 0, 1.5 * math.sin(a))}}
        orbit(p, t, (-9 + 3 * math.sin(a), 0, 15 + 3 * math.cos(a))); hang(p, a); return p
    m.motion('idle', SP, idle, 28)

    def walk(t):
        a = TAU * t / 1.4; p = {'bowl': {'pos': (.5 * math.sin(a), .8 * math.sin(2 * a), 0), 'rot': (-11 + 2 * math.sin(2 * a), 0, 4 * math.sin(a))}}
        orbit(p, t * 2, (-20 + 3 * math.sin(2 * a - 1), 0, 7 * math.sin(a - .7)), 1)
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
        p['ring'] = {'rot': (track(t, (0, -9), (.84, 6), (hit, -22, fall), (1.3, -5), (L, -9)), 0, track(t, (0, 18), (.84, 7), (hit, 12), (L, 18)))}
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
    m.collapse(1.8, [*st, 'bowl', 'keel1', 'keel2'], 5, 3, snuff=(), stagger=.6, n=40, g=300., delay={'bowl': .42, 'keel1': .34, 'keel2': .22},
               flat={'bowl': (18, 20, -14), 'keel1': (160, 20, 8), 'keel2': (88, 40, 0), **{s: (180 * (i % 2) + 6, 360 * i / 7 + 20, 5) for i, s in enumerate(st)}})
    m.save(block_model=False)


def aim(d):
    """Rotation that points a limb hanging along -y at direction d, keeping its x axis level."""
    l = math.hypot(*d); y = mul(d, -1 / l); x = (1, 0, 0); k = sum(p * q for p, q in zip(x, y)); x = sub(x, mul(y, k)); x = mul(x, 1 / math.hypot(*x))
    z = (x[1] * y[2] - x[2] * y[1], x[2] * y[0] - x[0] * y[2], x[0] * y[1] - x[1] * y[0])
    return tr((x, y, z))


def monolith():
    """A walking portal of three stones. Its split keystone hangs loose between the legs and swings like a clapper."""
    m = Art('skarn_monolith', (4, 5, 2)); HIP, KNEE, ANK = 55., 30., 6.; X = 17.
    for side, s in (('l', -1), ('r', 1)):
        x = 8 + X * s; th = m.bone(f'thigh_{side}', None, (x, HIP, 8)); sh = m.bone(f'shin_{side}', th, (x, KNEE, 8)); ft = m.bone(f'foot_{side}', sh, (x, ANK, 8))
        m.hewn(th, (x - 6.6, 29, 1.2), (x + 6.6, 57, 14.8), [((s, 0, -1), 2.2)])
        m.hewn(sh, (x - 7.3, 5.6, .6), (x + 7.3, 31, 15.4), [((-s, 0, -1), 2.4 if s < 0 else 1.4), ((s, 1, 0), 2.4)], t=.3)
        m.hewn(ft, (x - 8.6, 0, -2.8), (x + 8.6, 7, 17.4), [((0, 1, -1), 2.2)], t=.9)
    lint = m.bone('lintel', None, (8, HIP + 2, 8))
    m.hewn(lint, (-20.6, 55, -1.8), (36.6, 68.4, 17.8), [((1, 1, 0), 4.2), ((-1, 0, -1), 3.4), ((-1, -1, 0), 3.6), ((1, 0, -1), 1.8)])
    m.hewn(m.bone('crest1', lint, (-1, 68, 8)), (-15.4, 68.2, .4), (12.6, 72.8, 15.4), [((1, 1, 0), 2.6), ((-1, 0, 1), 3)], turn=(0, 2, 0))
    m.hewn(m.bone('crest2', lint, (22, 68, 8)), (15, 68.2, 2), (32, 70.6, 14.8), [((1, 0, -1), 3)], turn=(0, -4, 0))
    link = m.bone('link', lint, (8, 55, 8)); m.hewn(link, (5.6, 48, 5.6), (10.4, 56, 10.4))
    heart = m.bone('heart', link, (8, 49, 8))
    m.hewn(m.bone('core', heart, (8, 40, 8)), (3.4, 31.4, 3.4), (12.6, 48.6, 12.6), u=(3, 3, .6, .6), mat=LIGHT, glow=1)
    for a, b, c in ((-1, 7.1, (5.2, 0, .8, .8)), (8.9, 17, (0, 5.2, .8, .8))): m.hewn(heart, (a, 30.6, 2), (b, 49.6, 14), u=c)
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
        k = 1 + .05 * math.sin(2 * a); p['core'] = {'scale': (1, k, k * 1.02)}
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
        k = track(t, (0, 1), (1.1, 1.14), (hit, 1.2), (L, 1)); p['core'] = {'scale': (1, 1, k)}
        p['crest1'] = {'rot': (ring_out(t, hit, 5, 5, 4), 0, ring_out(t, hit, 6, 4, 4))}; p['crest2'] = {'rot': (ring_out(t, hit, -6, 4, 4), 0, ring_out(t, hit, -5, 5, 4))}
        legs(p, {'l': (0, 0, 0, 0), 'r': (0, ry, rz, pitch)}); return p
    m.motion('attack', L, attack, 69, loop=False, hit=hit)
    m.collapse(2.6, ['lintel', 'crest1', 'crest2', 'link', 'heart', 'thigh_l', 'shin_l', 'foot_l', 'thigh_r', 'shin_r', 'foot_r'], 13, 4, snuff=('core',), n=44, stagger=.5, g=330.,
               delay={'heart': .05, 'link': .1, 'crest1': .3, 'crest2': .22, 'lintel': .5, 'thigh_l': .55, 'thigh_r': .48, 'shin_l': .7, 'shin_r': .62, 'foot_l': .8, 'foot_r': .8},
               flat={'lintel': (5, 7, 6), 'crest1': (-20, 30, 12), 'crest2': (18, -35, -10), 'link': (84, 30, 0), 'heart': (80, 14, 6), 'thigh_l': (92, 28, 0), 'thigh_r': (-88, 24, 0),
                     'shin_l': (-84, -30, 4), 'shin_r': (88, -36, 0), 'foot_l': (4, 12, -3), 'foot_r': (-4, -16, 4)})
    m.save(block_model=False)


def shot():
    """The flung shard: two blunt points and the light between them."""
    m = Art('skarn_shot'); b = m.bone('shard', None, (8, 4, 8)); O = (8, 4, 8)
    m.lathe(b, O, [(0, -4.2, '~stone', 0), (2.6, -.6, '~top', 0), (0, -.6, None, 0)], 4); m.lathe(b, O, [(1.9, -.6, '~light', 1), (1.9, .6, None, 0)], 4)
    m.lathe(b, O, [(0, .6, '~under', 0), (2.6, .6, '~stone', 0), (0, 4.6, None, 0)], 4)
    m.motion('idle', .6, lambda t: {'shard': {'rot': (-600 * t, 0, 25 * math.sin(TAU * t / .6))}}, 12)
    m.save(block_model=False)


def geode():
    """The nest: a few big slabs broken outwards round one column of light."""
    m = Art('geode', (3, 2, 3)); base = m.bone('base', baked=True)
    m.slab(base, (-15, 0, -9), (31, 2.5, 26), 'stone', skip='d'); m.slab(base, (-9, 0, -15), (24, 4, 31), 'stone', skip='d'); m.slab(base, (1.5, 4, 1.5), (14.5, 5.5, 14.5), 'stone', skip='d')
    N = 5; spec = ((23, 7.4, 17, 3, 8), (15, 7, 24, -2, 5), (27, 7.6, 14, 2, 9), (12, 7.2, 27, -3, 3), (20, 7, 19, 3, 7))   # height, half width, lean, twist, slope of the break
    for i, (h, w, lean, twist, br) in enumerate(spec):
        a = 72 * i - 54; p = m.bone(f'petal{i + 1}', None, (8 + 11.5 * cos(a), 3, 8 + 11.5 * sin(a)), (0, -a, 0)); X, _, Z = p.pivot; s = (-1) ** i
        m.hewn(p, (X - 1.5, 0, Z - w), (X + 4, 3 + h, Z + w), [((0, 1, s * .9), br), ((1, .8, 0), 1.6)], turn=(twist, 0, -lean), at=(X, 3, Z))
    heart = m.bone('heart', None, (8, 4, 8))
    m.hewn(heart, (3.8, 4, 3.8), (12.2, 28, 12.2), [((1, 0, 1), 2.6), ((-1, 0, -1), 2.6), ((.5, 1, -.6), 4)], t=1, mat=LIGHT, glow=1)

    def beat(t, T=1.6, lag=0.):   # lub-dub
        t = (t - lag) % T; return math.exp(-((t - .18) / .07) ** 2) + .6 * math.exp(-((t - .46) / .09) ** 2)
    def idle(t):
        k = beat(t); p = {'heart': {'scale': (1 + .11 * k, 1 + .05 * k, 1 + .11 * k)}}
        for i in range(N): p[f'petal{i + 1}'] = {'rot': (0, 0, -1.6 * beat(t, lag=.12))}
        return p
    m.motion('idle', 1.6, idle, 32)
    def hurt(t):   # the slabs clench round the light, then shudder open
        p = {}
        for i in range(N): p[f'petal{i + 1}'] = {'rot': (ring_out(t, .05, 3, 9, 6) * (-1) ** i, 0, track(t, (0, 0), (.09, 10, rise), (.2, 9), (.6, 0)) + ring_out(t, .1, 4, 8 + i * .4, 5))}
        s = track(t, (0, 1), (.08, .78, rise), (.25, 1.1), (.6, 1)); p['heart'] = {'scale': (s, track(t, (0, 1), (.08, .88, rise), (.25, 1.04), (.6, 1)), s), 'rot': (ring_out(t, 0, 4, 9, 6), ring_out(t, 0, 12, 6, 5), 0)}
        return p
    m.motion('hurt', .6, hurt, 30, loop=False)
    m.save(block_model=False)
    els, texs = m._elements([base])
    for g in range(4):       # the still base, one block model a grade
        write_json(f'models/block/geode_g{g}.json', {'parent': 'block/block', 'ambientocclusion': False, 'textures': {k: t.replace('_g0', f'_g{g}') for k, t in {'particle': 'clamorworks:block/skarn_stone_g0', **texs}.items()}, 'elements': els}, compact=True)
    write_json('blockstates/geode.json', {'variants': {f'facing={d},grade={g}': {'model': f'clamorworks:block/geode_g{g}', **({'y': y} if y else {})} for d, y in TURN for g in range(4)}})
    icon = Art('geode', (3, 2, 3)); b = icon.bone('b'); b.planes += base.planes
    for p, q in (((-3, 4, -14), (11, 19, -8)), ((-15, 4, -5), (-9, 27, 9)), ((-13, 4, 12), (-7, 15, 26)), ((25, 4, -6), (31, 21, 8)), ((23, 4, 12), (29, 30, 26)), ((3, 4, 25), (17, 16, 31))): icon.slab(b, p, q, 'stone', skip='d')
    icon.slab(b, (4, 6, 4), (12, 27, 12), 'glow', skip='d'); icon.save_item()


# ------------------------------------------------------------------ turrets and the bell: concrete, steel, one line of light
TURN = (('north', 0), ('east', 90), ('south', 180), ('west', 270))
OFF = .01


def lit(k): return (max(OFF, k), 1 if k > OFF else OFF, 1)      # a slit of light opening from the middle


def facing(id):
    write_json(f'blockstates/{id}.json', {'variants': {f'facing={d}': {'model': f'clamorworks:block/{id}', **({'y': y} if y else {})} for d, y in TURN}})


CONCRETE = ('ward_concrete', 'ward_concrete', 'ward_concrete_top', 'ward_concrete_under')


def bolt_turret():
    """A wedge-topped block on a steel neck. Five square bores speak one after another and kick back."""
    m = Art('bolt_turret', (1, 2, 1)); b = m.bone('base', baked=True)
    m.slab(b, (1, 0, 1), (15, 14, 15), skip='d'); m.slab(b, (6.5, 2, .8), (9.5, 3.4, 1), 'signal', skip='s')
    yaw = m.bone('yaw', None, (8, 18, 8)); m.slab(yaw, (4, 14, 4), (12, 20, 12), 'steel', skip='ud')
    pitch = m.bone('pitch', yaw, (8, 25, 8)); chest = m.bone('chest', pitch, (8, 25, 10))
    m.slab(chest, (.5, 19, .5), (15.5, 22.6, 15.5), lip=False, faces={'up': 'void'})
    m.slab(chest, (.5, 22.6, 6), (15.5, 25.6, 15.5), lip=False, skip='ud', faces={'north': 'void'})
    for x, f in ((.5, 'east'), (14, 'west')): m.slab(chest, (x, 22.6, .5), (x + 1.5, 25.6, 6), lip=False, skip='uds', faces={f: 'void'})
    m.hewn(chest, (.5, 25.6, .5), (15.5, 32, 15.5), [((0, 15, -4.6), 4.6 * cos(math.degrees(math.atan2(4.6, 15))))], mat=CONCRETE)
    m.slab(m.bone('bellows', chest, (8, 23, 15.5)), (4, 20.6, 15.5), (12, 24.6, 17.2), 'steel', skip='n')
    for i in range(5):
        x = 8 + (i - 2) * 2.4; m.slab(m.bone(f'tube{i + 1}', pitch, (x, 24.1, 6)), (x - 1, 23.1, -1), (x + 1, 25.1, 7.5), 'steel', skip='s', faces={'north': 'bore'})
    m.slab(m.bone('slit', chest, (8, 26.4, .4)), (1.8, 26.1, .3), (14.2, 26.7, .6), 'light', skip='s')
    seq = (0, .07, .14, .21, .28)
    def fire(t):
        p = {}; kick = 0
        for i, t0 in enumerate(seq):
            s = t - t0; z = track(s, (0, 0), (.025, 3.4, rise), (.06, 3.1), (.2, 0)) if s > 0 else 0; p[f'tube{i + 1}'] = {'pos': (0, 0, z)}; kick += z
        p['chest'] = {'pos': (0, 0, kick * .09), 'rot': (kick * .3, 0, 0)}; p['bellows'] = {'scale': (1, 1, track(t, (0, 1), (.3, .3, line), (.5, 1)))}
        p['slit'] = {'scale': lit(track(t, (0, .2), (.3, 1, line), (.36, 1), (.5, OFF)))}
        return p
    m.motion('fire', .5, fire, 40, loop=False, shots=list(seq))
    m.motion('idle', 3., lambda t: {'slit': {'scale': lit(0)}, 'bellows': {'scale': (1, 1, .9 + .1 * math.cos(TAU * t / 3))}}, 12)
    m.save(particle='ward_concrete'); facing(m.id)
    m.at['slit'].planes = []
    for k in range(3): m.slab(chest, (.5, 25.6 + 2.1 * k, .5 + 4.5 * k), (15.5, 27.7 + 2.1 * k, 15.5), skip='d')      # the wedge, stepped, for the item
    m.save_item()


def lens_turret():
    """A square column with one eye. The eye pushes out in three steps and opens."""
    m = Art('lens_turret', (1, 2, 1)); b = m.bone('base', baked=True); C = 23.2
    m.slab(b, (2, 0, 2), (14, 15.5, 14), skip='d'); m.slab(b, (6.5, 2, 1.8), (9.5, 3.4, 2), 'signal', skip='s')
    yaw = m.bone('yaw', None, (8, 15.5, 8)); m.slab(yaw, (4, 15.5, 4), (12, 17, 12), 'steel', skip='ud')
    lo, hi = C - 4.4, C + 4.4
    m.slab(yaw, (2, 17, 2), (14, lo, 10), lip=False, faces={'up': 'void'}); m.slab(yaw, (2, hi, 2), (14, 32, 10), skip='s', faces={'down': 'void'})
    m.slab(yaw, (2, lo, 2), (3.6, hi, 10), lip=False, skip='ud', faces={'east': 'void'}); m.slab(yaw, (12.4, lo, 2), (14, hi, 10), lip=False, skip='ud', faces={'west': 'void'})
    m.slab(yaw, (2, 17, 10), (14, 32, 14), faces={'north': 'void'})
    pitch = m.bone('pitch', yaw, (8, C, 8))
    for i, (r, z) in enumerate(((3.7, 3.4), (2.7, 3), (1.75, 2.6))):
        l = m.bone(f'lens{i + 1}', pitch, (8, C, z)); m.slab(l, (8 - r, C - r, z), (8 + r, C + r, 9.6), 'steel', skip='s')
        g = r - .55; m.slab(m.bone(f'glow{i + 1}', l, (8, C, z)), (8 - g, C - g, z - .2), (8 + g, C + g, z + .1), 'light', skip='s')
    dark = {f'glow{i}': {'scale': (OFF, OFF, OFF)} for i in (1, 2)}
    m.motion('idle', 4., lambda t: {**dark, 'glow3': {'scale': (1, .17 + .05 * math.sin(TAU * t / 4), 1)}}, 16)
    def fire(t):
        p = {}
        for i in range(3): s = .5 + .5 * math.sin(TAU * (t - .12 * i)); p[f'lens{i + 1}'] = {'pos': (0, 0, -(1.6, 4.1, 6.8)[i] - .7 * s)}; k = .9 + .1 * s; p[f'glow{i + 1}'] = {'scale': (k, k, 1)}
        return p
    m.motion('fire', 1., fire, 24)
    m.save(particle='ward_concrete'); facing(m.id)
    for i in (1, 2): m.at[f'glow{i}'].planes = []      # the item has the one small eye
    m.save_item()


def great_bell():
    """The ending: a concrete tower with one tall void, and in it a plain square bell of steel."""
    m = Art('great_bell', (5, 6, 5)); base = m.bone('base', baked=True); PY = 76.
    m.slab(base, (-16, 0, -16), (32, 8, 32), ties=True, skip='d')
    fr = m.bone('frame')
    for a, c in (((-32, 0, -32), (48, 5, -16)), ((-32, 0, 32), (48, 5, 48)), ((-32, 0, -16), (-16, 5, 32)), ((32, 0, -16), (48, 5, 32))): m.slab(fr, a, c, skip='d')
    for x, f in ((-26, 'east'), (28, 'west')): m.slab(fr, (x, 5, -14), (x + 14, 76, 30), ties=True, lip=False, skip='ud')
    m.slab(fr, (-26, 76, -14), (42, 80, 30), lip=False, skip='u'); m.slab(fr, (-26, 80, -20), (42, 96, 36), ties=True)
    m.slab(fr, (-21, 9, -14.3), (-17, 11, -14), 'signal', skip='s')
    sl = m.bone('slit', None, (8, 78, 8)); m.slab(sl, (-12, 77.4, -14.3), (28, 78.4, -14), 'light', skip='s'); m.slab(sl, (-12, 77.4, 30), (28, 78.4, 30.3), 'light', skip='n')
    bell = m.bone('bell', None, (8, PY, 8)); O = (8, 0, 8); S, V = 'ward_steel', 'ward_void'
    m.lathe(bell, O, [(0, 62, V, 0), (7, 62, V, 0), (12, 33, 'ward_steel_under', 0), (14.5, 33, S, 0), (14.5, 39, 'ward_steel_top', 0), (12.6, 39, S, 0), (8.5, 66, 'ward_steel_top', 0), (0, 66, None, 0)], 4)
    m.slab(bell, (3, 66, 4), (13, 76, 12), 'steel', skip='du'); m.slab(bell, (-12, 74, 6), (28, 78, 10), 'steel', skip='we')
    cl = m.bone('clapper', bell, (8, 65.5, 8)); m.slab(cl, (7, 36, 7), (9, 63, 9), 'steel', skip='ud'); m.slab(cl, (4.5, 28, 4.5), (11.5, 36, 11.5), 'steel')
    wh = m.bone('wheel', None, (25, PY, 8)); W = 12
    m.lathe(wh, (23.6, PY, 8), [(0, 0, 'ward_steel_low', 0), (W, 0, 'ward_steel_top', 0), (W, 2.6, 'ward_steel_low', 0), (0, 2.6, None, 0)], 8, axis='x')
    pull = m.bone('pull', None, (25, 40, 7.4 + W)); m.slab(pull, (24.5, 24, 6.9 + W), (25.5, 76, 7.9 + W), 'steel', skip='ud'); m.slab(pull, (23.4, 18, 5.8 + W), (26.6, 24, 9 + W), 'steel')

    def swing(p, a, c, k):
        p['bell'] = {'rot': (a, 0, 0)}; p['wheel'] = {'rot': (a, 0, 0)}; p['clapper'] = {'rot': (c, 0, 0)}; p['pull'] = {'pos': (0, -W * math.radians(a) * .8, 0)}; p['slit'] = {'scale': lit(k)}; return p
    m.motion('idle', 5., lambda t: swing({}, 1.3 * math.sin(TAU * t / 5), 1.6 * math.sin(TAU * t / 5 - 1), OFF), 20)
    P = 1.5; A = 15.
    def theta(t): return 54 * track(t, (0, 0), (1.5, 1), (3.9, 1), (6, 0)) * math.sin(TAU * t / P)
    def lag(t):      # the clapper hangs behind the bell until it lands on the far lip and rides with it
        rel = A * 50 / 27 * track(t, (0, 0), (1.5, 1), (4, 1), (6, 0)) * math.sin(TAU * t / P - 2.25); return max(-A, min(A, rel))
    ts = [i / 400 for i in range(2400)]; hits = [round(a, 2) for a, b_ in zip(ts, ts[1:]) if abs(lag(a)) < A <= abs(lag(b_))]
    m.motion('ring', 6., lambda t: swing({}, theta(t), lag(t), track(t, (0, OFF), (1.2, 1), (5, 1), (6, OFF))), 96, loop=False, hits=hits)
    m.save(particle='ward_concrete'); facing(m.id)
    icon = Art('great_bell', (5, 6, 5)); b = icon.bone('b'); b.planes += base.planes + fr.planes
    for p, q in (((-6.5, 33, -6.5), (22.5, 39, 22.5)), ((-4, 39, -4), (20, 53, 20)), ((-1, 53, -1), (17, 66, 17)), ((3, 66, 4), (13, 76, 12))): icon.slab(b, p, q, 'steel')
    icon.save_item()


# ------------------------------------------------------------------ ground: lodes and the seep
BED = ['4b4a47', '605f5b', '6d6c67', '7c7a74']          # under, body, faint stroke, lit edge
ORES = {   # dark edge, body, lit edge
    'iron': ['7d4a3c', 'bd8571', 'dcae9b'], 'copper': ['7a3d1c', 'c96f35', 'e99a5f'], 'coal': ['08090a', '17181b', '34373d'], 'stone': ['918e86', 'c8c5bc', 'e6e4dc'],
}
# blunt plates of ore, biggest and longest-lived first: (x, y, w, h). They do not touch.
PLATES = {False: ((2, 3, 6, 5), (9, 9, 6, 5), (10, 2, 5, 5), (2, 10, 5, 5)), True: ((8, 1, 6, 5), (1, 4, 5, 6), (8, 8, 5, 4), (2, 12, 5, 3), (14, 9, 2, 5))}


def lode_face(ore, look, side):
    """Flat ground with one to five plates of ore (four on top). A spent plate leaves a flat dark bed behind."""
    dark, mid, lit = ORES[ore]; gr = strokes(f'lode bed {side}', 3); px = {(x, y): BED[2] if (x, y) in gr else BED[1] for x in range(16) for y in range(16)}; raised = []
    if side:
        for x in range(16): px[x, 0] = BED[3]
    for i, (x0, y0, w, h) in enumerate(PLATES[side]):
        alive = i < (1, 2, 3, 5)[look]
        if look == 0 and alive: w, h = w - 2, h - 2        # nearly spent
        for x in range(x0, x0 + w):
            for y in range(y0, y0 + h):
                if (x, y) in ((x0, y0), (x0 + w - 1, y0 + h - 1)) and min(w, h) > 2 and i % 2 == 0: continue     # one struck corner
                px[x, y] = BED[0] if not alive else lit if y == y0 else dark if y == y0 + h - 1 else mid
        if alive and not side and min(w, h) > 2 and i % 2: raised.append((x0, y0, x0 + w, y0 + h))
        elif alive and not side and min(w, h) > 2: raised.append((x0 + 1, y0, x0 + w - 1, y0 + h))
    return paint(lambda x, y: px[x, y]), raised


def cube_model(id, boxes, particle):
    """Axis-aligned boxes with hand-set UVs, written for the chunk (vanilla elements) and the mock page (cw_models).
    boxes: [(from, to, {face: (texture, (u1, v1, u2, v2))})]"""
    texs, els, quads = {}, [], []
    for a, b, faces in boxes:
        out = {}
        for f, (t, (u1, v1, u2, v2)) in faces.items():
            out[f] = {'uv': [u1, v1, u2, v2], 'texture': '#' + texs.setdefault(t, f't{len(texs)}')}
            axis, far = {'up': (1, 1), 'down': (1, 0), 'north': (2, 0), 'south': (2, 1), 'west': (0, 0), 'east': (0, 1)}[f]
            if (b if far else a)[axis] == (16 if far else 0): out[f]['cullface'] = f
            n, c, _ = _face(f, a, b); quads.append({'t': t, 'n': list(n), 'g': 0, 'v': [round(k, 3) for p, uv in zip(c, ((u1, v2), (u2, v2), (u2, v1), (u1, v1))) for k in (*p, *uv)]})
        els.append({'from': list(a), 'to': list(b), 'faces': out})
    write_json(f'models/block/{id}.json', {'parent': 'block/block', 'textures': {'particle': f'clamorworks:block/{particle}', **{v: f'clamorworks:block/{k}' for k, v in texs.items()}}, 'elements': els}, compact=True)
    write_json(f'cw_models/{id}.json', {'id': id, 'size': [1, 1, 1], 'bones': [{'name': 'root', 'parent': None, 'pivot': [8, 0, 8], 'rot': [0, 0, 0], 'baked': True, 'quads': quads}], 'anims': {}}, compact=True)


FULL = (0, 0, 16, 16)


def lodes():
    save_tex('lode_bed', paint(lambda x, y: BED[1]))
    for ore in ORES:
        for look in range(4):
            top, raised = lode_face(ore, look, False); side, _ = lode_face(ore, look, True); id = f'lode_{ore}_{look}'; t, s = id + '_top', id + '_side'; save_tex(t, top); save_tex(s, side)
            boxes = [((0, 0, 0), (16, 16, 16), {'up': (t, FULL), 'down': ('lode_bed', FULL), **{f: (s, FULL) for f in FACES[:4]}})]
            for k, (x0, y0, x1, y1) in enumerate(raised[:(0, 1, 2, 4)[look]]):      # the plates stand proud of the ground
                h = (1.5, 1, 1, .5)[k] if look == 3 else (1, .5)[k]; row = lambda y: (t, (x0 + 1, y, x1 - 1, y + h))
                boxes.append(((x0, 16, y0), (x1, 16 + h, y1), {'up': (t, (x0, y0, x1, y1)), 'north': row(y0 + 1), 'south': row(y0 + 1), 'west': row(y0 + 1), 'east': row(y0 + 1)}))
            cube_model(id, boxes, s)
        write_json(f'blockstates/lode_{ore}.json', {'variants': {f'richness={n}': [{'model': f'clamorworks:block/lode_{ore}_{n // 2}', **({'y': y} if y else {})} for _, y in TURN] for n in range(8)}})
        write_json(f'models/item/lode_{ore}.json', {'parent': f'clamorworks:block/lode_{ore}_3'})


def seep():
    """A square black pool in a plain kerb of stone. One slow ring at a time."""
    N = 20; oil, ring, glint = '0b0b0d', '24252b', '3b3d46'
    def top(x, f):
        f, y = divmod(f, 16); d = min(x, y, 15 - x, 15 - y)
        if d < 2: return BED[3] if d == 0 and (y == 0 or x == 0) else BED[2] if d == 0 else BED[1]
        if d == 2: return '000000' if y == 2 or x == 2 else oil
        cx, cy, k = (7, 8, f) if f < 10 else (9, 7, f - 10); r = max(abs(x - cx), abs(y - cy))       # square ripples
        if k == 0: return ring if r == 0 else oil
        if k == 1: return glint if r <= 1 else oil
        return (ring if k < 5 else '18191d') if r == k // 2 + 1 and k < 8 else oil
    save_tex('seep_top', paint(top, 16 * N), mcmeta={'animation': {'frametime': 4}})
    gr = strokes('seep side', 3); save_tex('seep_side', paint(lambda x, y: BED[3] if y == 0 else oil if x in (6, 7, 8) and y < 9 or x == 9 and y < 5 else BED[2] if (x, y) in gr else BED[1]))
    cube_model('seep', [((0, 0, 0), (16, 16, 16), {'up': ('seep_top', FULL), 'down': ('lode_bed', FULL), **{f: ('seep_side', FULL) for f in FACES[:4]}})], 'lode_bed')
    write_json('blockstates/seep.json', {'variants': {'': {'model': 'clamorworks:block/seep'}}}); write_json('models/item/seep.json', {'parent': 'clamorworks:block/seep'})


# ------------------------------------------------------------------ items
def icons():
    def icon(name, rows, pal):
        img = Image.new('RGBA', (16, 16))
        for y, row in enumerate(rows):
            for x, c in enumerate(row):
                if c != '.': img.putpixel((x, y), rgb(pal[c]))
        save_tex(name, img, 'item'); write_json(f'models/item/{name}.json', {'parent': 'item/generated', 'textures': {'layer0': f'clamorworks:item/{name}'}})
    pal = lambda g: {**{str(i): c for i, c in enumerate(GRADES[g][0])}, 'a': GRADES[g][1][0], 'b': GRADES[g][1][1]}
    icon('skarn_shard', ['................', '..........333...', '.........33322..', '........333222..', '.......3332222..', '......33322221..', '.....33322221...', '....aaaaaaaa1...',
                         '...2222211110...', '...222211110....', '..222211110.....', '..22211110......', '.22211110.......', '.1111100........', '.10000..........', '................'], pal(0))
    stone = ['................', '.....333333.....', '....33333322....', '...3222222211...', '..322222222211..', '..322222222211..', '.32222222222211.', '.32222222222211.',
             '.32222222222211.', '.32222222222211.', '.32222222222211.', '.22222222222110.', '..222222222110..', '..211111111100..', '...0000000000...', '................']
    marks = {   # the creature in six pixels, cut in light: saw over its legs, hung slab, ring round a stone, portal
        'chipper': ('aaaaaa', '......', '.aaaa.', '.aaaa.', '.a..a.', '.a..a.'), 'ram': ('aaaaaa', '..aa..', '..aa..', 'aaaaaa', 'aaaaaa', 'aaaaaa'),
        'lobber': ('aaaaaa', 'a....a', 'a.aa.a', 'a.aa.a', 'a....a', 'aaaaaa'), 'monolith': ('aaaaaa', 'aaaaaa', 'aa..aa', 'aa..aa', 'aa..aa', 'aa..aa')}
    for g, (who, mark) in enumerate(marks.items()):
        rows = [list(r) for r in stone]
        for y, r in enumerate(mark):
            for x, c in enumerate(r):
                if c != '.': rows[5 + y][5 + x] = c
        icon(f'skarn_{who}_egg', rows, pal(g))


def build():
    skarn_tiles(); ward_tiles()
    chipper(); ram(); lobber(); monolith(); shot(); geode()
    bolt_turret(); lens_turret(); great_bell()
    lodes(); seep(); icons()
