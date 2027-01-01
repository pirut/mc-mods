"""Skarn (living rock), their geode nest, the turrets, the great bell, lodes and seeps.

Creatures are authored as stones (bones) plus pose functions: pose(t) -> {bone: {'pos','rot','scale'}}. rig() samples a pose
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
FITTED = {'turret_bore', 'turret_lens', 'turret_lens_lit', 'turret_lamp', 'turret_plate'}   # round pictures, scaled to the cap they sit on

class Art(Model):
    """Model plus rock-shaped quads. Textures written as '~edge' mean skarn_edge_g0."""

    def __init__(self, id, size=(1, 1, 1)):
        super().__init__(id, size)
        self.r = rng('shape:' + id)
        self.at = {}

    def bone(self, name, parent=None, pivot=(8, 0, 8), rot=(0, 0, 0), baked=False):
        b = self.at[name] = super().bone(name, parent, pivot, rot, baked)
        return b

    def poly(self, bone, tex, pts, glow=0, uv=None):
        """One planar quad from 3 or 4 corners, counter-clockwise from outside; u,v measured along the first edge."""
        tex = 'skarn_' + tex[1:] + '_g0' if tex[0] == '~' else tex
        if len(pts) == 3: pts = list(pts) + [pts[2]]
        if uv is None:
            o, ux = pts[0], sub(pts[1], pts[0]); l = math.hypot(*ux) or 1; ux = mul(ux, 1 / l)
            d3 = sub(pts[2], o); k = sum(p * q for p, q in zip(d3, ux)); vy = sub(d3, mul(ux, k)); l = math.hypot(*vy) or 1; vy = mul(vy, 1 / l)
            uv = [(sum(p * q for p, q in zip(sub(c, o), ux)), sum(p * q for p, q in zip(sub(c, o), vy))) for c in pts]
            lo = [min(k[i] for k in uv) for i in (0, 1)]; hi = [max(k[i] for k in uv) for i in (0, 1)]
            f = min(1, 16 / max(hi[0] - lo[0], hi[1] - lo[1], 1e-6))
            ou, ov = [self.r.randint(0, max(0, int(16 - (hi[i] - lo[i]) * f))) for i in (0, 1)]
            uv = [((a - lo[0]) * f + ou, 16 - ov - (b - lo[1]) * f) for a, b in uv]
        self.quad(bone, tex, [(p, *c) for p, c in zip(pts, uv)], glow=glow)

    def stone(self, bone, a, b, side='~rock_layered', top='~top', under='~under', t=0, u=0, j=.25, turn=None, at=None, glow=0, skip=''):
        """A chipped block from a to b. t / u: how far the top / bottom is drawn in, a number or (west, east, north, south).
        j: corner jitter. turn: degrees about `at` (default its centre). skip: letters of hidden faces, e.g. 'ud'."""
        (x0, y0, z0), (x1, y1, z1) = a, b
        t, u = [k if isinstance(k, tuple) else (k,) * 4 for k in (t, u)]
        jit = lambda: self.r.uniform(-j, j) if j else 0
        c = {}
        for yi, y, (w, e, n, s) in ((0, y0, u), (1, y1, t)):
            for xi, zi in ((0, 0), (1, 0), (0, 1), (1, 1)):
                c[xi, yi, zi] = ((x1 - e if xi else x0 + w) + jit(), y + jit() * .5, (z1 - s if zi else z0 + n) + jit())
        if turn:
            m, at = rot(turn), at or mul(add(a, b), .5)
            c = {k: add(mv(m, sub(v, at)), at) for k, v in c.items()}
        names = {'up': top, 'down': under}; out = {}
        for f in FACES:
            _, idx, (w, h) = _face(f, (0, 0, 0), (1, 1, 1))
            w, h = {'n': (x1 - x0, y1 - y0), 's': (x1 - x0, y1 - y0), 'w': (z1 - z0, y1 - y0), 'e': (z1 - z0, y1 - y0)}.get(f[0], (x1 - x0, z1 - z0))
            p = out[f] = [c[i] for i in idx]
            if f[0] in skip: continue
            self._patch(bone, names.get(f, side), p, w, h, glow)
        bone.elements.append((tuple(map(float, a)), tuple(map(float, b)), {'up': self._n(top), 'down': self._n(under), 'side': self._n(side)},
                              tuple(f for f in FACES if f[0] in skip), ('all',) if glow else (), False))
        return out

    @staticmethod
    def _n(t): return 'skarn_' + t[1:] + '_g0' if t and t[0] == '~' else t

    def _patch(self, bone, tex, p, w, h, glow):
        nu, nv = -int(-w // 16.01), -int(-h // 16.01)
        lerp2 = lambda s, r: mix(mix(p[0], p[1], s), mix(p[3], p[2], s), r)
        for i in range(nu):
            for k in range(nv):
                s0, s1, r0, r1 = i / nu, (i + 1) / nu, k / nv, (k + 1) / nv
                uw, vh = min(16, w / nu), min(16, h / nv)
                ou, ov = self.r.randint(0, int(16 - uw)), self.r.randrange(0, int(16 - vh) + 1, 4)
                self.quad(bone, self._n(tex), [(lerp2(s0, r0), ou, ov + vh), (lerp2(s1, r0), ou + uw, ov + vh),
                                               (lerp2(s1, r1), ou + uw, ov), (lerp2(s0, r1), ou, ov)], glow=glow)

    def prism(self, bone, axis, c, r, lo, hi, side, cap=None, cap2=None, n=8, r2=None, glow=0, phase=None, capglow=0, elements=True, plain=False):
        """An n-sided column round `axis` ('x','y','z') through c, from lo to hi; r2 = radius at hi."""
        r2 = r if r2 is None else r2; phase = 180 / n if phase is None else phase
        k = 'xyz'.index(axis); i, j = (k + 1) % 3, (k + 2) % 3
        def pt(a, rad, h):
            p = [0, 0, 0]; p[i], p[j], p[k] = c[i] + rad * cos(a), c[j] + rad * sin(a), h; return tuple(p)
        w = 2 * math.pi * max(r, r2) / n
        for s in range(n):
            a0, a1 = phase + 360 * s / n, phase + 360 * (s + 1) / n
            p = [pt(a1, r, lo), pt(a0, r, lo), pt(a0, r2, hi), pt(a1, r2, hi)]
            p = [p[1], p[0], p[3], p[2]]
            self._patch(bone, side, p, w, min(16 if plain else 999, math.hypot(hi - lo, r2 - r)), glow)
        for rad, h, tx, up in ((r, lo, cap2 or cap, False), (r2, hi, cap, True)):
            if not tx or rad < .2: continue
            ring = [pt(phase + 360 * s / n, rad, h) for s in range(n)]
            f = 8 / rad if self._n(tx) in FITTED else min(1, 8 / rad); q = lambda s: (ring[s % n], 8 + (ring[s % n][i] - c[i]) * f, 8 - (ring[s % n][j] - c[j]) * f)
            for s in range(1, n - 1, 2):
                v = [q(0), q(s), q(s + 1), q(min(s + 2, n))]
                if not up: v = v[::-1]
                if v[0][0] == v[1][0]: v = v[1:] + [v[-1]]
                self.quad(bone, self._n(tx), v, glow=capglow or glow)
        if elements:
            R = max(r, r2); d = R * .7
            for p, q in ((R, d * .6), (d * .6, R), (d, d)):
                a, b = [0] * 3, [0] * 3; a[i], b[i], a[j], b[j], a[k], b[k] = c[i] - p, c[i] + p, c[j] - q, c[j] + q, lo, hi
                f = {'x': ('west', 'east'), 'y': ('down', 'up'), 'z': ('north', 'south')}[axis]
                t = {'all': self._n(side), f[0]: self._n(cap2 or cap or side), f[1]: self._n(cap or side)}
                bone.elements.append((tuple(map(float, a)), tuple(map(float, b)), t, (), ('all',) if glow else (), False))

    def lathe(self, bone, c, prof, n=8, phase=None, axis='y'):
        """Turned shape: prof = [(radius, height, tex, glow), ...], outside upwards then inside downwards; the tex of a point
        covers the band that leads to the next point."""
        phase = 180 / n if phase is None else phase; k = 'xyz'.index(axis); i, j = (k + 1) % 3, (k + 2) % 3
        def pt(a, r, h):
            p = [0, 0, 0]; p[i], p[j], p[k] = c[i] + r * cos(a), c[j] + r * sin(a), c[k] + h; return tuple(p)
        for (r0, h0, tx, gl), (r1, h1, *_) in zip(prof, prof[1:]):
            if not tx: continue
            w, h = 2 * max(r0, r1) * sin(180 / n), math.hypot(r1 - r0, h1 - h0)
            for s in range(n):
                a1, a0 = phase + 360 * s / n, phase + 360 * (s + 1) / n
                if r0 < .05: self.poly(bone, tx, [pt(a0, 0, h0), pt(a0, r1, h1), pt(a1, r1, h1)], glow=gl)
                elif r1 < .05: self.poly(bone, tx, [pt(a1, r0, h0), pt(a0, r0, h0), pt(a0, 0, h1)], glow=gl)
                else: self._patch(bone, tx, [pt(a1, r0, h0), pt(a0, r0, h0), pt(a0, r1, h1), pt(a1, r1, h1)], w, h, gl)

    def crack(self, bone, face, pts, w=1.1, lift=.06, tex='~seam'):
        """A glowing fracture laid on a face returned by stone(): pts = (along, up) in 0..1 seen from outside, tapering at the ends."""
        q = lambda s, r: mix(mix(face[0], face[1], s), mix(face[3], face[2], s), r)
        e, f = sub(face[1], face[0]), sub(face[3], face[0])
        nrm = (e[1] * f[2] - e[2] * f[1], e[2] * f[0] - e[0] * f[2], e[0] * f[1] - e[1] * f[0]); nrm = mul(nrm, 1 / math.hypot(*nrm))
        pts = [q(*p) for p in pts]; n = len(pts); L, R_ = [], []
        for i, p in enumerate(pts):
            d = sub(pts[min(i + 1, n - 1)], pts[max(i - 1, 0)]); l = math.hypot(*d) or 1; d = mul(d, 1 / l)
            s = (nrm[1] * d[2] - nrm[2] * d[1], nrm[2] * d[0] - nrm[0] * d[2], nrm[0] * d[1] - nrm[1] * d[0])
            k = w / 2 * (.35 if i in (0, n - 1) else 1); p = add(p, mul(nrm, lift))
            L.append(add(p, mul(s, k))); R_.append(sub(p, mul(s, k)))
        for i in range(n - 1): self.poly(bone, tex, [R_[i], R_[i + 1], L[i + 1], L[i]], glow=1)

    # -------------------------------------------------------------- posing
    def raise_(self, dy):
        """Lifts every bone that is not baked (before any animation is written)."""
        for b in self.bones:
            if b.baked: continue
            b.pivot = add(b.pivot, (0, dy, 0))
            for q in b.quads: q['v'] = [round(v + dy, 3) if i % 5 == 1 else v for i, v in enumerate(q['v'])]
            b.elements = [(add(a, (0, dy, 0)), add(c, (0, dy, 0)), *e) for a, c, *e in b.elements]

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
# five rock tones dark to light, four glow tones deep to white-hot
GRADES = [
    (['22272d', '363d45', '515b65', '717d88', '9aa6ae'], ['a8480c', 'ff8c1f', 'ffc04d', 'fff0b8']),   # slate, amber
    (['3a1c10', '5e3118', '8a4a22', 'b46c34', 'd99a58'], ['a9a79c', 'dedfd6', 'f6f7f0', 'ffffff']),   # ochre, white
    (['0f1a3d', '1b2e68', '2c4a96', '4a6fc0', '82a3e0'], ['9c1f62', 'f2489e', 'ff8cc6', 'ffdcee']),   # cobalt, pink
    (['0a0910', '171521', '292537', '433d57', '726b8c'], ['12803a', '33e36b', '8dffa0', 'e6ffe2']),   # obsidian, green
]


def tone(fn, pal):
    img = Image.new('RGBA', (16, 16))
    for y in range(16):
        for x in range(16): img.putpixel((x, y), rgb(pal[max(0, min(len(pal) - 1, fn(x, y)))]))
    return img


def grid(v=0): return [[v] * 16 for _ in range(16)]


def strata(name, bands, rough=1):
    """Layered stone. Each band: lit chipped lip, body with flat blotches, dark undercut. Tiles left to right and up and down."""
    r = rng(name); g = grid(1); y = 0
    edges = []
    for h in bands:
        o, line_ = 0, []
        for x in range(16):
            if r.random() < .22 * rough: o = max(-1, min(1, o + r.choice((-1, 1))))
            line_.append(o)
        if abs(line_[0] - line_[-1]) > 1: line_[-1] = line_[0]
        edges.append([y + k if h > 3 else y for k in line_]); y += h
    for x in range(16):
        for i, h in enumerate(bands):
            top, end = edges[i][x], edges[(i + 1) % len(bands)][x] + (16 if i == len(bands) - 1 else 0)
            base = 2 if i % 2 == 0 else 1
            for yy in range(top, end):
                d, last = yy - top, yy == end - 1
                g[yy % 16][x] = base + 2 if d == 0 and i % 2 == 0 else base + 1 if d == 0 else base - 1 if last else base
    for _ in range(5):   # blotches: short flat runs one tone up or down
        x, yy, l, d = r.randrange(16), r.randrange(16), r.randint(2, 4), r.choice((-1, 1))
        for k in range(l):
            if g[yy][(x + k) % 16] in (1, 2): g[yy][(x + k) % 16] += d if g[yy][(x + k) % 16] + d in (1, 2, 3) else 0
    for _ in range(2):   # upright cracks with a lit right side
        x, yy, l = r.randrange(16), r.randrange(16), r.randint(2, 4)
        for k in range(l): g[(yy + k) % 16][x] = 0; g[(yy + k) % 16][(x + 1) % 16] = min(4, g[(yy + k) % 16][(x + 1) % 16] + 1)
    return g


def facets(name, n=6, base=(1, 2, 2, 3), lit=1, skew=.6):
    """Broken faces: cells with a lit upper left rim and a dark lower right one."""
    r = rng(name); pts = [(r.uniform(0, 16), r.uniform(0, 16), base[i % len(base)], r.uniform(-skew, skew)) for i in range(n)]
    def cell(x, y):
        best = None
        for i, (px, py, _, k) in enumerate(pts):
            dx, dy = (x - px + 8) % 16 - 8, (y - py + 8) % 16 - 8
            d = abs(dx + k * dy) + abs(dy) * 1.15
            if best is None or d < best[0]: best = (d, i)
        return best[1]
    c = [[cell(x + .5, y + .5) for x in range(16)] for y in range(16)]; g = grid()
    for y in range(16):
        for x in range(16):
            i = c[y][x]; v = pts[i][2]
            if c[(y + 1) % 16][x] != i or c[y][(x + 1) % 16] != i: v -= 1
            elif c[y - 1][x] != i or c[y][x - 1] != i: v += lit
            g[y][x] = v
    for _ in range(7):
        x, y = r.randrange(16), r.randrange(16); g[y][x] += r.choice((-1, 1)); g[y][(x + 1) % 16] += r.choice((-1, 0))
    return g


def skarn_tiles():
    rock = facets('skarn_rock', 6); layered = strata('skarn_rock_layered3', (5, 3, 5, 3)); edge = strata('skarn_edge', (4, 4, 4, 4), .5)
    top = facets('skarn_top2', 5, (2, 3, 3, 2), 1); under = facets('skarn_under', 6, (1, 1, 0, 1), 0)
    r = rng('skarn_flake'); flake = grid(2)
    for y in range(16):           # struck flint: ripples running away from the blow, bright cutting rim
        for x in range(16):
            d = math.hypot(x - 2, (y - 8) * 1.3); w = (d + .6 * math.sin(y * 1.1)) % 4.6
            flake[y][x] = 3 if w < 1 else 1 if w > 3.7 else 2
            if x < 3: flake[y][x] = 0
            elif x >= 14 or y in (5, 10): flake[y][x] = 4 if x >= 14 or r.random() < .8 else 3
            elif y < 5 or y > 10: flake[y][x] = 3
    seam = grid(1); r = rng('skarn_seam')
    for y in range(16):
        for x in range(16):
            w = math.sin(x * TAU / 16 + y * .9) + math.sin(x * TAU / 8 - y * .55) * .7
            seam[y][x] = 2 if w > .55 else 0 if w < -1.15 else 1
            if w > 1.35: seam[y][x] = 3
    core = facets('skarn_core', 7, (1, 2, 1, 2), 1, .9)
    vein = [row[:] for row in rock]; cut = grid()
    for x0, y0 in ((2, 0), (9, 5)):
        x, rr = x0, rng(f'vein{x0}')
        for y in range(y0, 16):
            cut[y][x % 16] = 2 if rr.random() < .7 else 3; x += rr.choice((0, 1, 1, -1))
            cut[y][x % 16] = max(cut[y][x % 16], 1)
    for g, (stone, glow) in enumerate(GRADES):
        for name, t in (('rock', rock), ('rock_layered', layered), ('edge', edge), ('top', top), ('under', under), ('flake', flake)):
            save_tex(f'skarn_{name}_g{g}', tone(lambda x, y: t[y][x], stone))
        save_tex(f'skarn_seam_g{g}', tone(lambda x, y: seam[y][x], glow))
        save_tex(f'skarn_core_g{g}', tone(lambda x, y: core[y][x], glow))
        img = tone(lambda x, y: vein[y][x], stone)
        for y in range(16):
            for x in range(16):
                if cut[y][x]: img.putpixel((x, y), rgb(glow[cut[y][x]]))
                elif cut[y][x - 1] or cut[y - 1][x]: img.putpixel((x, y), rgb(stone[0]))
        save_tex(f'skarn_vein_g{g}', img)


# ------------------------------------------------------------------ creatures
def blade(m, b, y, h, L, pitch):
    """A struck stone flake lying flat, swept back against the spin, sharp at the tip."""
    top = [(8 + 2.6, y + h, 8 + 1.6), (8 + 2.6, y + h, 8 - 2.1), (8 + L * .74, y + h * .6 + pitch * .5, 8 - 1.7), (8 + L + .5, y + h * .4 + pitch * .6, 8 + 2.1)]
    bot = [(p[0], y if i < 2 else p[1] - .25, p[2]) for i, p in enumerate(top)]
    uv = lambda ps: [(clamp((p[0] - 8 - 2.6) / (L - 2.6), 0, 1) * 16, 8 + (p[2] - 8) * 1.5) for p in ps]
    m.poly(b, '~flake', top[::-1], uv=uv(top)[::-1]); m.poly(b, '~under', bot)
    for i in range(4):
        k = (i + 1) % 4
        m.poly(b, '~flake', [bot[k], bot[i], top[i], top[k]], uv=[(15, 12), (15, 3), (14.2, 3), (14.2, 12)])


def chipper():
    """A top-heavy plinth that tumbles along on three stub legs, a disc of struck flakes spinning on its head."""
    m = Art('skarn_chipper')
    for i, (x, z, out) in enumerate(((4, 4.8, (10, 0, -11)), (12, 4.8, (10, 0, 11)), (8, 13, (-13, 0, 0)))):
        b = m.bone(f'leg{i + 1}', None, (x, 4.6, z))
        m.stone(b, (x - 1.9, 1.9, z - 1.9), (x + 1.9, 6, z + 1.9), '~rock_layered', t=.2, turn=out, at=(x, 2, z))
        m.stone(b, (x - 2.5, 0, z - 2.5), (x + 2.5, 2.4, z + 2.5), '~edge', t=.7, j=.15)
    body = m.bone('body', None, (8, 5, 8))
    low = m.bone('plinth', body, (8, 5, 8))
    m.stone(low, (3.8, 4.2, 4), (12.2, 6.3, 12.4), '~edge', u=1.4)
    m.stone(low, (4.8, 6.2, 5), (11.2, 7.1, 11.6), '~seam', '~seam', glow=1, j=0, skip='d')
    up = m.bone('crown', body, (8, 8, 8))
    m.stone(up, (2.4, 6.9, 6), (13.6, 9.8, 13.6), u=(2, 2, 0, 2), t=.4)
    m.stone(up, (2, 7, 2.2), (6.9, 10.1, 6.3), u=(2, .2, 2, 0), t=(.4, 0, .4, 0))
    m.stone(up, (9.1, 7, 2.7), (14, 9.9, 6.3), u=(.2, 2, 2, 0), t=(0, .4, .4, 0))
    core = m.bone('core', up, (8, 8.3, 5))
    m.stone(core, (6.7, 7.1, 3.5), (9.3, 9.6, 6.2), '~core', '~core', '~core', glow=1, j=0, skip='s')
    disc = m.bone('disc', body, (8, 10.5, 8))
    m.stone(disc, (5.4, 9.7, 5.4), (10.6, 10.6, 10.6), '~seam', under='~seam', glow=1, j=0, skip='u')
    m.stone(disc, (4.6, 10.4, 4.6), (11.4, 12.2, 11.4), '~edge', t=1)
    for i in range(7):
        f = m.bone(f'flake{i + 1}', disc, (8, 11.1, 8), (0, 360 * i / 7, 0))
        blade(m, f, (10.5, 11.3)[i % 2], 1.3, (8.6, 7.8, 8.9, 7.5, 8.3, 8.8, 7.7)[i], (1.3, -1.3)[i % 2])
    cap = m.bone('cap', disc, (8, 12.2, 8))
    m.stone(cap, (6.6, 12, 6.6), (9.4, 13.7, 9.4), '~core', '~core', glow=1, t=.9, j=.2, skip='d', turn=(0, 30, 0))

    def idle(t):
        a = TAU * t / 2.4; p = {'body': {'pos': (0, .2 * math.sin(2 * a), 0), 'rot': (2.2 * math.sin(a), 0, 2.2 * math.cos(a))}, 'disc': {'rot': (0, -150 * t, 0)}}
        k = 1 + .08 * math.sin(2 * a); p['core'] = {'scale': (k, k, 1)}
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
        k = track(t, (0, 1), (.24, 1.3), (.42, 1.1), (.9, 1)); p['core'] = {'scale': (k, k, 1)}
        return p
    m.motion('attack', .9, attack, 36, loop=False, hit=.42)
    fl = [f'flake{i + 1}' for i in range(7)]
    m.collapse(1.3, ['disc', 'cap', *fl, 'crown', 'plinth', 'leg1', 'leg2', 'leg3'], 7, 5, snuff=('core', 'cap'), stagger=.3, g=330.,
               flat={'plinth': (9, 20, 4), 'crown': (172, 15, 6), 'disc': (14, 40, -8), 'leg1': (88, 30, 0), 'leg2': (84, -50, 0), 'leg3': (-90, 20, 0),
                     **{f: (r_ * 1.5, 360 * i / 7 + r_ * 4, 0) for i, (f, r_) in enumerate(zip(fl, (3, -4, 6, -2, 5, -6, 2)))}})
    m.save(block_model=False)


def ram():
    """A slab of hillside on four pillars, a battering stone swinging in the yoke before it."""
    m = Art('skarn_ram', (2, 2, 2))
    for i, (x, z, k) in enumerate(((1.8, 5.5, 3.3), (14.2, 5.5, 3.3), (2.4, 18, 2.9), (13.6, 18, 2.9))):
        b = m.bone(f'leg{i + 1}', None, (x, 9.5, z))
        m.stone(b, (x - k, 2.6, z - k), (x + k, 11, z + k), t=.3, u=.4, skip='d')
        m.stone(b, (x - k - .9, 0, z - k - .9), (x + k + .9, 3.1, z + k + .9), '~edge', t=.9)
    body = m.bone('body', None, (8, 10, 11))
    hull = m.bone('hull', body, (8, 11, 12))
    m.stone(hull, (1.2, 8.6, 3.5), (14.8, 12.4, 21.5), '~rock_layered', u=1.6, t=.2)
    m.stone(hull, (.8, 12.2, 3.2), (15.2, 13.5, 21.4), '~seam', '~seam', '~seam', glow=1, j=0)
    chest = m.bone('chest', body, (8, 15, 7))
    m.stone(chest, (-1.8, 13.3, 2.6), (4.2, 20.6, 12.5), t=(1.2, 0, .6, 0), u=(.6, 0, 0, 0))
    m.stone(chest, (11.8, 13.3, 2.6), (17.8, 20.6, 12.5), t=(0, 1.2, .6, 0), u=(0, .6, 0, 0))
    m.stone(chest, (4, 13.3, 5), (12, 20.4, 12.5), t=.1)
    core = m.bone('core', chest, (8, 16.6, 4))
    m.stone(core, (4, 13.8, 3.6), (12, 19.4, 5.2), '~core', '~core', glow=1, j=0, skip='s')
    for k, w, a in ((6.5, .95, 9), (10.3, .55, -6)): m.stone(chest, (k - w, 13.4, 2.8), (k + w, 20.2, 4.3), '~edge', j=.3, turn=(0, 0, a))   # slivers jammed in the cleft
    rump = m.bone('rump', body, (8, 15, 17))
    m.stone(rump, (.2, 13.3, 11.8), (15.8, 17.6, 22.6), t=(.9, .9, 0, 1.6))
    # three roof slates lapped from rump to shoulder, each free to rattle
    for i, (a, b, turn) in enumerate((((2, 16.6, 15.8), (14, 18.9, 24), 13), ((.6, 18.3, 9), (15.4, 20.9, 18), 11), ((-1.2, 20.3, 1.4), (17.2, 23.1, 11.4), 6))):
        p = m.bone(f'plate{i + 1}', body, (8, a[1], b[2]))
        m.stone(p, a, b, '~edge', t=.8, j=.35, turn=(turn, 0, 0))
    spine = m.at['plate3']
    m.stone(spine, (1, 21.5, 5.4), (6.8, 28.6, 8.2), t=(.6, 2.4, .5, .7), turn=(17, 14, 9), skip='d')    # a leaning stone and its broken neighbour
    m.stone(spine, (7.6, 22, 7.6), (11.4, 25.4, 9.8), t=(1.5, .3, .4, .4), turn=(20, -8, -5), skip='d')
    yoke = m.bone('yoke', body, (8, 20, 3))
    for s in (-1, 1):
        x = 8 + 6.4 * s
        m.stone(yoke, (x - 2, 17.6, -7.4), (x + 2, 21.8, 6), '~rock_layered', t=.3, u=(.5, .5, 2.6, 0))
    m.stone(yoke, (-1.5, 21.2, -8.8), (17.5, 25.9, -3.4), t=.7, u=.5)
    for s in (-1, 1): m.stone(yoke, (8 + 11.3 * s - 2.9, 21.8 - .5 * s, -8.3), (8 + 11.3 * s + 2.3, 24.9 - .6 * s, -3.9), '~edge', t=.8, u=.6)
    slab = m.bone('slab', yoke, (8, 22.5, -6.1))
    for s in (-1, 1):
        x = 8 + 5.4 * s
        m.stone(slab, (x - 1.3, 17.8, -7.5), (x + 1.3, 21.6, -4.7), '~edge', j=.15)
        m.stone(slab, (x - .9, 15.8, -7), (x + .9, 17.9, -5.2), '~seam', glow=1, j=0, skip='ud')
        m.stone(slab, (x - 1.5, 13, -7.7), (x + 1.5, 15.9, -4.5), '~edge', j=.15, skip='d')
    face = m.stone(slab, (-.6, 5, -9.6), (16.6, 13.4, -3), t=.5, u=.7)['north']
    m.stone(slab, (-5, 6, -9), (.8, 12.6, -3.5), t=(1.3, 0, .5, .5), u=(.9, 0, .5, .5))
    m.stone(slab, (15.2, 5.6, -9.1), (20.6, 12.9, -3.6), t=(0, .8, .5, .5), u=(0, 1.5, .5, .5))
    m.crack(slab, face, [(.24, 1), (.31, .74), (.27, .6), (.43, .42), (.4, .25), (.52, 0)], 1.2)
    m.crack(slab, face, [(.43, .42), (.56, .5), (.63, .38), (.78, .44)], .9)
    plates = ('plate1', 'plate2', 'plate3')

    def rattle(p, t, t0, amp, per=None):
        for i, n in enumerate(plates):
            d = (t - t0 - .03 * i) % per if per else t - t0 - .03 * i
            p[n] = {'rot': (ring_out(d, 0, amp, 7, 9), 0, ring_out(d, .02, amp * .6, 6, 9)), 'pos': (0, abs(ring_out(d, 0, amp * .12, 7, 9)), 0)}

    def idle(t):
        a = TAU * t / 3.2; p = {'body': {'pos': (0, -.3 + .3 * math.sin(a), 0), 'rot': (.8 * math.sin(a), 0, 0)}, 'slab': {'rot': (4 * math.sin(a - .9), 0, 1.2 * math.sin(a))}}
        k = 1 + .05 * math.sin(2 * a); p['core'] = {'scale': (1, k, 1)}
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
        k = track(t, (0, 1), (.45, 1.12), (.64, 1.05), (1.3, 1)); p['core'] = {'scale': (1, k, k)}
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
    bowl = m.bone('bowl', None, (8, 15, 8))
    m.lathe(bowl, (8, 0, 8), [(2.6, 11.5, '~under', 0), (7.2, 14.4, '~rock_layered', 0), (8.6, 18.2, '~top', 0), (7, 18.4, '~under', 0), (5, 15.4, '~core', 1), (0, 15.2, None, 0)], 8)
    for i, (h, w) in enumerate(((3.6, 2), (1.6, 1.6), (2.6, 2.2), (4.6, 1.8), (1.8, 2), (3, 1.7), (2.2, 2.3), (4, 1.6))):   # broken rim
        a = 45 * i; x, z = 8 + 7.6 * cos(a), 8 + 7.6 * sin(a)
        m.stone(bowl, (x - .9, 17.4, z - w), (x + .9, 18.2 + h, z + w), '~edge', t=(.2, .4, w * .5, w * .25), turn=(0, -a, 0), at=(x, 18, z))
    m.lathe(bowl, (8, 0, 8), [(0, 10.7, '~seam', 1), (2.7, 10.7, '~seam', 1), (2.7, 11.7, None, 0)], 6)
    for i, (lo, hi, r0, r1, piv) in enumerate(((7.6, 10.8, 2.3, 4.2, 11), (3, 6.8, .5, 2.5, 7.2))):
        k = m.bone(f'keel{i + 1}', bowl if i == 0 else 'keel1', (8, piv, 8))
        m.stone(k, (8 - r1, lo, 8 - r1), (8 + r1, hi, 8 + r1), '~rock_layered', u=r1 - r0, turn=(0, 20 + 30 * i, 0), j=.3)
        if i == 0: m.stone(k, (6.6, 6.7, 6.6), (9.4, 7.7, 9.4), '~seam', under='~seam', glow=1, j=0, skip='u')
    ring = m.bone('ring', None, (8, Y, 8)); R = 14.2; r = rng('lobber ring')
    for i in range(7):
        s = m.bone(f'stone{i + 1}', ring, (8, Y, 8), (0, 360 * i / 7, 0)); x = 8 + R
        w, h, l = r.uniform(1.7, 2.2), r.uniform(1.5, 2.1), r.uniform(2.3, 2.9); tn = (r.uniform(-25, 25), r.uniform(-15, 15), r.uniform(-25, 25)); at = (x, Y, 8)
        m.stone(s, (x - w, Y - h, 8 - l), (x + w, Y + h * .2, 8 + l), '~rock_layered', u=(w * .6, w * .4, l * .5, l * .3), turn=tn, at=at, j=.3)
        m.stone(s, (x - w + .3, Y + h * .2, 8 - l + .4), (x + w - .3, Y + h * .2 + .7, 8 + l - .4), '~seam', glow=1, j=0, turn=tn, at=at, skip='ud')
        m.stone(s, (x - w, Y + h * .2 + .6, 8 - l), (x + w, Y + h + .7, 8 + l), '~edge', t=(w * .4, w * .6, l * .3, l * .6), turn=tn, at=at, j=.3)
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
    """A walking stone arch. Its keystone hangs loose between the legs and swings like a clapper."""
    m = Art('skarn_monolith', (4, 5, 2)); HIP, KNEE, ANK = 55., 30., 6.; X = 17.
    for side, s in (('l', -1), ('r', 1)):   # balanced stones, no two quite in line
        x = 8 + X * s; r = rng('mono' + side); tw = lambda k=4: (r.uniform(-1, 1), r.choice((-1, 1)) * r.uniform(k * .5, k), r.uniform(-1, 1)); o = lambda: r.uniform(-.7, .7)
        th = m.bone(f'thigh_{side}', None, (x, HIP, 8)); q = o()
        m.stone(th, (x - 6.4 + q, 43.4, 1.4), (x + 6.4 + q, 57, 14.6), t=.5, u=.5, turn=tw(), j=.4)
        m.stone(th, (x - 4.9, 42.4, 2.9), (x + 4.9, 43.6, 13.1), '~seam', glow=1, j=0, skip='ud'); q = o()
        m.stone(th, (x - 5.7 + q, 36, 2.2), (x + 5.7 + q, 42.6, 13.9), '~edge', t=.5, u=.3, turn=tw(7), j=.4); q = o()
        m.stone(th, (x - 5.2 + q, 29.2, 2.8), (x + 5.2 + q, 36.3, 13.3), t=.2, u=.9, turn=tw(), j=.4)
        sh = m.bone(f'shin_{side}', th, (x, KNEE, 8))
        m.stone(sh, (x - 4, 28.2, 3.9), (x + 4, 30.2, 12.1), '~seam', '~seam', glow=1, j=0, skip='d'); q = o()
        m.stone(sh, (x - 6.3 + q, 20.4, 1.5), (x + 6.3 + q, 28.8, 14.6), t=.9, u=.3, turn=tw(5), j=.4); q = o()
        f = m.stone(sh, (x - 5.7 + q, 6.2, 2.1), (x + 5.7 + q, 20.6, 13.9), t=.5, u=.2, turn=tw(3), j=.4)['north']
        if s < 0: m.stone(sh, (x - 8, 22.4, -.2), (x + 3.4, 26.6, 4.4), '~edge', t=.8, u=1, turn=(4, 6, 7), j=.4)    # a slab that slipped and stuck
        m.crack(sh, f, [(.3, .98), (.42, .74), (.35, .6), (.62, .34), (.55, .12)] if s > 0 else [(.75, .6), (.6, .42), (.68, .28), (.5, .02)], 1.3)
        ft = m.bone(f'foot_{side}', sh, (x, ANK, 8))
        m.stone(ft, (x - 7.2, 3.2, -.2), (x + 7.2, 7, 15.6), '~edge', t=1.2, u=.3, skip='d', turn=(0, 3 * s, 0))
        m.stone(ft, (x - 8.4, 0, -2.6), (x + 8.4, 3.4, 17), '~rock_layered', t=.9)
    lint = m.bone('lintel', None, (8, HIP + 2, 8))
    f = m.stone(lint, (-16.5, 55.5, -1), (32.5, 65.6, 17), t=.8, u=.8, j=.5)['north']
    m.stone(lint, (-15, 54.6, .6), (31, 55.6, 15.4), '~seam', under='~seam', glow=1, j=0, skip='u')
    for s in (-1, 1):   # corbels that turn the gap into an arch
        x = 8 + 8 * s; m.stone(lint, (x - 2.8, 47.5, 2.4), (x + 2.8, 55.7, 13.6), u=(0, 4.2, .6, .6) if s < 0 else (4.2, 0, .6, .6), skip='u')
    m.stone(lint, (-21, 56.4, 1), (-15.6, 63.6, 15), '~edge', t=(1.8, 0, 1, 1), u=(1, 0, 1, 1)); m.stone(lint, (31.6, 58, .2), (37, 65.2, 14.2), '~edge', t=(0, 2.2, 1, 1), u=(0, 1, 1, 1))
    m.crack(lint, f, [(.2, 1), (.24, .78), (.3, .7), (.33, .44), (.41, .36), (.44, .12), (.5, 0)], 1.5); m.crack(lint, f, [(.33, .44), (.27, .34), (.24, .16)], 1)
    c1 = m.bone('crest1', lint, (-1, 65, 8)); c2 = m.bone('crest2', lint, (22, 65, 8))   # a lopsided cap of fallen slabs
    m.stone(c1, (-14, 65, .6), (13, 69.4, 15.6), '~edge', t=1.2, j=.4, turn=(0, 3, 1.5)); m.stone(c1, (-9.5, 69, 2.6), (8, 72.4, 13.4), '~rock_layered', t=1, j=.4, turn=(0, -7, 3), skip='d')
    m.stone(c2, (13.4, 65, 1.6), (31, 68, 15.2), '~edge', t=1, j=.4, turn=(0, -5, -1.5))
    link = m.bone('link', lint, (8, 55, 8))
    m.stone(link, (6, 48.8, 6), (10, 56, 10), '~edge', u=.5)
    heart = m.bone('heart', link, (8, 49, 8))
    core = m.bone('core', heart, (8, 40, 8))
    m.stone(core, (2.6, 32.6, 4.4), (13.4, 47.4, 11.6), '~core', '~core', '~core', glow=1, j=0, u=(2.6, 2.6, .6, .6))
    for s in (-1, 1):   # the keystone is split down the middle; the heart shows through
        a, b = (.2, 7.1) if s < 0 else (8.9, 15.8)
        m.stone(heart, (a, 31.6, 2.4), (b, 47, 13.6), '~rock_layered', u=(4.2, .5, .8, .8) if s < 0 else (.5, 4.2, .8, .8), t=.3)
    m.stone(heart, (-.6, 46.6, 1.8), (16.6, 49.6, 14.2), '~edge', t=1.4, u=.3); m.stone(heart, (5, 29.4, 4.4), (11, 32.2, 11.6), '~edge', u=1.4, t=.2)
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
    """The flung shard: a lopsided double point, split by a glowing waist."""
    m = Art('skarn_shot'); b = m.bone('shard', None, (8, 4, 8))
    m.lathe(b, (8, 4, 8), [(0, -4.2, '~flake', 0), (2.5, -.9, '~edge', 0), (2.9, -.45, None, 0)], 5); m.lathe(b, (8, 4, 8), [(2.5, -.6, '~seam', 1), (2.5, .6, None, 0)], 5)
    m.lathe(b, (8, 4, 8), [(2.9, .45, '~edge', 0), (2.2, 1.6, '~flake', 0), (0, 4.6, None, 0)], 5); m.lathe(b, (8, 4, 8), [(0, .45, '~under', 0), (2.9, .45, None, 0)], 5); m.lathe(b, (8, 4, 8), [(2.9, -.45, '~top', 0), (0, -.45, None, 0)], 5)
    m.motion('idle', .6, lambda t: {'shard': {'rot': (-600 * t, 0, 25 * math.sin(TAU * t / .6))}}, 12)
    m.save(block_model=False)


def crystal(m, b, c, r, h, n=6, waist=.35, tex='~core'):
    """A glowing double-tapered crystal standing at c."""
    x, y, z = c; m.lathe(b, (x, y, z), [(r * .7, 0, tex, 1), (r, h * waist, tex, 1), (r * .62, h * .8, tex, 1), (0, h, None, 0)], n, phase=m.r.uniform(0, 60))


def geode():
    """The nest: a stone egg cracked open like a flower round a beating crystal."""
    m = Art('geode', (3, 2, 3))
    base = m.bone('base', baked=True)
    rock, lay, edge, top, core = [f'skarn_{k}_g0' for k in ('rock', 'rock_layered', 'edge', 'top', 'core')]
    sk = {'up': top, 'side': edge}; wall = {'up': top, 'side': lay}
    for a, b in (((-13, 0, -7), (29, 1.6, 21)), ((-7, 0, -13), (22, 1.9, 30)), ((-15.5, 0, 2), (-12, 1, 12)), ((24, 0, 20), (30, 2.6, 26)), ((-12, 0, -12.5), (-6, 2.4, -7)), ((20, 0, -11), (26, 1.3, -5)), ((-10, 0, 20), (-5, 1.2, 25))):
        m.box(base, a, b, sk, skip=('down',))
    for a, b in (((0, 0, -9), (16, 6, -4)), ((1, 0, 20), (15, 7, 25)), ((-9, 0, 0), (-4, 7, 16)), ((20, 0, 1), (25, 6, 15)),
                 ((-5.5, 0, -5.5), (1, 5, 1)), ((15, 0, -5), (21.5, 5.6, 1.5)), ((-5, 0, 15), (1.5, 5.6, 21.5)), ((14.5, 0, 14.5), (21, 5, 21))):
        m.box(base, a, b, wall, skip=('down',))
    m.box(base, (-4, 1, -4), (20, 3.4, 20), {'up': core}, skip=('down',), glow=('up',))
    N = 7; hs = (13.5, 11, 14.5, 10, 13, 11.5, 14); ups = (10, 7, 12, 6, 10, 7.5, 7)
    for i in range(N):
        a = 360 * i / N - 90 + 360 / 14
        p = m.bone(f'petal{i + 1}', None, (8 + 11.5 * cos(a), 4, 8 + 11.5 * sin(a)), (0, -a, 0)); X, _, Z = p.pivot
        h, u, lean = hs[i], ups[i], 30; w = 5.6
        at = (X, 4, Z)
        m.stone(p, (X - .8, 2.5, Z - w), (X + 2.6, 4 + h, Z + w), '~rock_layered', t=(0, 0, -.9, -.9), u=(0, 0, 1, 1), turn=(0, 0, -lean), at=at, j=.35)
        f = m.stone(p, (X - 1.3, 4.5, Z - w * .62), (X - .6, 3.2 + h, Z + w * .62), '~seam', glow=1, j=0, turn=(0, 0, -lean), at=at, t=(0, 0, 1.6, .8), skip='eud')   # glowing lining
        tip = (X + sin(lean) * h, 4 + cos(lean) * h, Z)
        m.stone(p, (tip[0] - .9, tip[1] - 1, Z - w - .6), (tip[0] + 2, tip[1] + u, Z + w + .6), '~edge', t=(.3, .5, 1.5 + 3.2 * (i % 2), 4.6 - 3 * (i % 2)), turn=(0, 0, -8), at=tip, j=.5)
    heart = m.bone('heart', None, (8, 3, 8)); crystal(m, heart, (8, 2.5, 8), 5.2, 25, 6, .42)
    spec = ((20, 7.4, 15.5, 2.5, -20), (78, 6.8, 11, 2.1, -26), (140, 7.6, 17, 2.4, -17), (200, 7, 10, 2.2, -30), (255, 7.5, 14, 2.6, -22), (312, 7.2, 12, 2, -25))
    for i, (a, r, h, w, lean) in enumerate(spec):
        x, z = 8 + r * cos(a), 8 + r * sin(a); c = m.bone(f'crystal{i + 1}', None, (x, 3, z), (0, -a, lean)); crystal(m, c, (x, 2.5, z), w, h, 5, .5)

    def beat(t, T=1.6, lag=0.):   # lub-dub
        t = (t - lag) % T; return math.exp(-((t - .18) / .07) ** 2) + .6 * math.exp(-((t - .46) / .09) ** 2)
    def idle(t):
        k = beat(t); p = {'heart': {'scale': (1 + .13 * k, 1 + .05 * k, 1 + .13 * k), 'rot': (0, 0, 0)}}
        for i in range(6): k = beat(t, lag=.1 + .03 * i); p[f'crystal{i + 1}'] = {'scale': (1 + .1 * k, 1 + .14 * k, 1 + .1 * k)}
        for i in range(N): k = beat(t, lag=.2 + .02 * i); p[f'petal{i + 1}'] = {'rot': (0, 0, -1.6 * k)}
        return p
    m.motion('idle', 1.6, idle, 32)
    def hurt(t):   # the shell clenches round the heart, then shudders open
        p = {}
        for i in range(N): p[f'petal{i + 1}'] = {'rot': (ring_out(t, .05, 4, 9, 6) * (-1) ** i, 0, track(t, (0, 0), (.09, 14, rise), (.2, 12), (.6, 0)) + ring_out(t, .1, 5, 8 + i * .4, 5))}
        for i in range(6): p[f'crystal{i + 1}'] = {'rot': (ring_out(t, .02 * i, 9, 10, 6), 0, ring_out(t, .02 * i + .02, 9, 9, 6)), 'scale': (1, track(t, (0, 1), (.08, .78, rise), (.6, 1)), 1)}
        s = track(t, (0, 1), (.08, .82, rise), (.25, 1.12), (.6, 1)); p['heart'] = {'scale': (s, track(t, (0, 1), (.08, .9, rise), (.25, 1.05), (.6, 1)), s), 'rot': (ring_out(t, 0, 5, 9, 6), ring_out(t, 0, 16, 6, 5), 0)}
        return p
    m.motion('hurt', .6, hurt, 30, loop=False)
    m.save(particle='skarn_rock_g0')
    icon = Art('geode', (3, 2, 3)); b = icon.bone('b')
    for a_, b_, t, *_ in base.elements: icon.box(b, a_, b_, t, skip=('down',))
    for a_, b_ in (((-3, 3, -14), (8, 17, -9)), ((9, 3, -14), (18, 12, -9)), ((-14, 3, -4), (-9, 15, 7)), ((-14, 3, 8), (-9, 20, 19)), ((25, 3, -3), (30, 19, 8)), ((25, 3, 9), (30, 13, 19)), ((-2, 3, 25), (8, 21, 30)), ((9, 3, 25), (19, 15, 30))):
        icon.box(b, a_, b_, wall, skip=('down',))
    for a_, b_ in (((4, 3, 4), (12, 15, 12)), ((5.5, 15, 5.5), (10.5, 20, 10.5)), ((7, 20, 7), (9, 23, 9)), ((-1, 3, 2), (3, 12, 6)), ((13, 3, 10), (17, 14, 14)), ((3, 3, 13), (7, 11, 17)), ((11, 3, -1), (15, 10, 3))): icon.box(b, a_, b_, core, skip=('down',), glow=('all',))
    icon.save_item()


# ------------------------------------------------------------------ turrets and the bell: brass, enamel, walnut, teal
def works_tiles():
    br, wa, en, te, ir, le = PAL['brass'], PAL['walnut'], PAL['enamel'], PAL['teal'], PAL['iron'], PAL['leather']
    r = rng('turret_brass'); g = [[2 if (y + (x > 9)) % 7 else 1 for x in range(16)] for y in range(16)]   # rolled sheet, faint courses
    for _ in range(9):
        x, y, l = r.randrange(16), r.randrange(16), r.randint(2, 5)
        for k in range(l): g[y][(x + k) % 16] = r.choice((1, 3, 3))
    save_tex('turret_brass', tone(lambda x, y: g[y][x], [br[0], br[1], br[1], br[2]]))
    save_tex('turret_gilt', tone(lambda x, y: 3 if (x * 3 + y * 5) % 16 == 0 else 1 if g[y][x] == 1 else 2, br))
    def plate(x, y):
        e = min(x, y, 15 - x, 15 - y)
        if (x, y) in ((2, 2), (13, 2), (2, 13), (13, 13)): return 3
        if (x, y) in ((3, 3), (14, 3), (3, 14), (14, 14)): return 0
        if e == 0: return 3 if x == 0 or y == 0 else 0
        return 2 if g[y][x] > 1 or e == 1 else 1
    save_tex('turret_plate', tone(plate, br))
    def panel(x, y):   # cream enamel in a brass frame, a fine teal line inside
        e = min(x, y, 15 - x, 15 - y)
        if e == 0: return br[2] if x == 0 or y == 0 else br[0]
        if e == 1: return br[1]
        if e == 3: return te[2]
        if e == 2: return en[2] if x == 2 or y == 2 else en[1]
        return en[2] if (x + y) in (11, 12) and e > 3 else en[0] if x + y > 23 else en[1]
    def paint(fn):
        img = Image.new('RGBA', (16, 16))
        for y in range(16):
            for x in range(16): img.putpixel((x, y), rgb(fn(x, y)))
        return img
    save_tex('turret_panel', paint(panel))
    rw = rng('turret_walnut'); col = [rw.choice((0, 1, 1, 1, 2)) for _ in range(16)]; w = [[col[x] for x in range(16)] for _ in range(16)]
    for _ in range(10):
        x, y, l, d = rw.randrange(16), rw.randrange(16), rw.randint(3, 7), rw.choice((-1, 1))
        for k in range(l): w[(y + k) % 16][x] = max(0, min(2, w[(y + k) % 16][x] + d))
    for cx, cy in ((4, 5), (11, 12)): w[cy][cx] = 0; w[cy - 1][cx] = w[cy + 1][cx] = 2; w[cy][cx - 1] = w[cy][(cx + 1) % 16] = 0
    save_tex('turret_walnut', tone(lambda x, y: w[y][x], wa))
    save_tex('turret_walnut_flat', tone(lambda x, y: w[x][y], wa))
    save_tex('bell_timber', tone(lambda x, y: [0, 1, 2][w[(y + 5) % 16][x]] if x not in (0, 15) else (2 if x == 0 else 0), [te[0], te[1], te[2]]))
    save_tex('bell_timber_flat', tone(lambda x, y: [0, 1, 2][w[(x + 5) % 16][y]] if y not in (0, 15) else (2 if y == 0 else 0), [te[0], te[1], te[2]]))
    rt = rng('turret_teal'); q = [[1 if rt.random() < .72 else rt.choice((0, 2)) for _ in range(16)] for _ in range(16)]
    save_tex('turret_teal', tone(lambda x, y: 2 if y % 8 == 0 else 0 if y % 8 == 7 else max(q[y][x], q[y][x - 1]) if q[y][x] else 0, te))
    def bore(x, y):
        d = math.hypot(x - 7.5, y - 7.5); return br[3] if 5.6 < d < 7 and x + y < 15 else br[1] if d >= 5.2 else '120d0c' if d < 4 else '2a1c12'
    save_tex('turret_bore', paint(bore))
    save_tex('turret_mouth', paint(lambda x, y: br[3] if y < 4 else '17100c' if y < 11 else br[0]))
    save_tex('turret_bellows', tone(lambda x, y: (0, 1, 1, 0)[x % 4] if y not in (0, 15) else 1, [le[0], le[1]]))
    lil, pl = PAL['lilac'][0], PAL['plum']
    def lens(x, y, lit):
        d = math.hypot(x - 7.5, y - 7.5); hi = math.hypot(x - 4.6, y - 4.6) < 1.7
        if lit: return 'ffffff' if d < 2.6 or hi else 'efe2ff' if d < 4.6 else lil if d < 6.6 or (x + y) % 2 else 'a77be6'
        return 'e9dcff' if hi else pl[2] if d < 2.4 else '85709c' if d < 5 else 'a08bbd' if (x + y) % 3 else pl[2]
    save_tex('turret_lens', paint(lambda x, y: lens(x, y, False))); save_tex('turret_lens_lit', paint(lambda x, y: lens(x, y, True)))
    la = PAL['lamp']; save_tex('turret_lamp', paint(lambda x, y: br[1] if x in (0, 15) or y in (0, 15) else 'fff6dc' if 5 <= x <= 10 and 4 <= y <= 12 else la[1] if 3 <= x <= 12 and 2 <= y <= 13 else la[0]))
    # the bell: cast bands, one with a row of ripples (the sound going out), one of bosses
    rb = rng('bell_cast'); n = [[2 if rb.random() < .82 else rb.choice((1, 3)) for _ in range(16)] for _ in range(16)]
    save_tex('bell_cast', tone(lambda x, y: n[y][x] if (x + y * 3) % 13 else 3, [br[0], br[1], 'cda143', br[2]]))
    def band(x, y):
        if y in (0, 15): return br[3]
        if y in (1, 14): return br[0]
        d = math.hypot((x % 8) - 3.5, y - 13); k = d % 3.2
        return br[3] if k < 1 else br[0] if k > 2.5 else br[2] if d < 11 else br[1]
    save_tex('bell_band', paint(band))
    save_tex('bell_boss', paint(lambda x, y: br[3] if y % 8 == 0 else br[0] if y % 8 == 7 else (br[3] if (x % 4, y % 8) == (1, 2) else br[0] if (x % 4, y % 8) in ((2, 4), (3, 4), (3, 3)) else br[2] if x % 4 in (1, 2) and 2 <= y % 8 <= 4 else br[1])))
    save_tex('bell_dark', tone(lambda x, y: n[y][x] - 1, ['3a2810', '533a14', br[0], br[1]]))


def turret_base(m):
    """The walnut plinth both turrets can share in spirit; boxes only, drawn with the chunk."""
    b = m.bone('base', baked=True); W, P, B = {'up': 'turret_walnut_flat', 'side': 'turret_walnut'}, 'turret_plate', 'turret_brass'
    return b, W, P, B


def bolt_turret():
    """Five organ pipes on a wind chest. They speak one after another and kick back."""
    m = Art('bolt_turret', (1, 2, 1)); b, W, P, B = turret_base(m)
    m.box(b, (1, 0, 1), (15, 2.5, 15), W); m.box(b, (.5, 2.5, .5), (15.5, 3.5, 15.5), 'turret_gilt')
    m.box(b, (2.5, 3.5, 2.5), (13.5, 11, 13.5), W, skip=('down',))
    for f, a, c in (('north', (4, 4.2, 2), (12, 10.3, 2.5)), ('south', (4, 4.2, 13.5), (12, 10.3, 14)), ('west', (2, 4.2, 4), (2.5, 10.3, 12)), ('east', (13.5, 4.2, 4), (14, 10.3, 12))): m.box(b, a, c, {'all': B, f: 'turret_panel'}, stretch=True)
    m.box(b, (2, 11, 2), (14, 12, 14), 'turret_gilt'); m.box(b, (5, 12, 5), (11, 17, 11), 'turret_teal', skip=('down',)); m.box(b, (4.3, 13.7, 4.3), (11.7, 15, 11.7), 'turret_gilt'); m.box(b, (4, 17, 4), (12, 17.8, 12), B)
    yaw = m.bone('yaw', None, (8, 14, 8))
    m.prism(yaw, 'y', (8, 0, 8), 5.6, 13.9, 15.4, 'turret_gilt', 'turret_brass')
    m.box(yaw, (1.6, 15.2, 5.4), (14.4, 17, 10.6), {'up': 'turret_walnut_flat', 'side': 'turret_walnut_flat'})
    for x in (.8, 13):
        m.box(yaw, (x, 15.2, 5), (x + 2.2, 23, 11), {'all': 'turret_brass', 'west': 'turret_panel', 'east': 'turret_panel'}, stretch=True); m.box(yaw, (x - .15, 23, 6), (x + 2.35, 24.2, 10), 'turret_gilt')
    pitch = m.bone('pitch', yaw, (8, 21, 8))
    m.prism(pitch, 'x', (0, 21, 8), 1.5, .2, 15.8, 'turret_gilt', 'turret_brass', n=6)
    chest = m.bone('chest', pitch, (8, 21, 10))
    m.box(chest, (3.2, 18, 6), (12.8, 24, 13), {'up': 'turret_panel', 'side': 'turret_walnut_flat', 'down': 'turret_walnut_flat'}, stretch=True)
    m.box(chest, (2.9, 17.7, 5.4), (13.1, 24.3, 6.4), {'all': 'turret_gilt', 'north': 'turret_plate'}, stretch=True); m.box(chest, (2.9, 17.7, 12.6), (13.1, 24.3, 13.4), 'turret_gilt')
    bel = m.bone('bellows', chest, (8, 21, 13.4)); m.box(bel, (4, 18.8, 13.4), (12, 23.2, 16.6), {'all': 'turret_bellows', 'south': 'turret_walnut'}, stretch=True)
    m.box(bel, (3.6, 18.4, 16.4), (12.4, 23.6, 17.2), 'turret_walnut')
    ends = (-.5, -3, -5.5, -3.8, -1.2); ys = (20, 21.3, 22.4, 21.3, 20)
    for i in range(5):
        x, y, z = 8 + (i - 2) * 2.45, ys[i], ends[i]; t = m.bone(f'tube{i + 1}', pitch, (x, y, 6))
        m.prism(t, 'z', (x, y, 0), 1.15, z + 1.2, 8, 'turret_brass', None, None, n=6)
        m.prism(t, 'z', (x, y, 0), 1.6, z, z + 1.2, 'turret_gilt', 'turret_gilt', 'turret_bore', n=6)
        m.box(t, (x - .55, y + .8, z + 3), (x + .55, y + 1.25, z + 4.6), {'all': 'turret_gilt', 'up': 'turret_mouth'}, stretch=True)   # the pipe's mouth
    m.raise_(4)
    seq = (0, .07, .14, .21, .28)
    def fire(t):
        p = {}; kick = 0
        for i, t0 in enumerate(seq):
            s = t - t0; z = track(s, (0, 0), (.025, 3.4, rise), (.06, 3.1), (.2, 0)) if s > 0 else 0; p[f'tube{i + 1}'] = {'pos': (0, 0, z)}; kick += z
        p['chest'] = {'pos': (0, 0, kick * .09), 'rot': (kick * .3, 0, 0)}; p['bellows'] = {'scale': (1, 1, track(t, (0, 1), (.3, .45, line), (.5, 1)))}
        return p
    m.motion('fire', .5, fire, 40, loop=False, shots=list(seq))
    m.motion('idle', 3., lambda t: {'bellows': {'scale': (1, 1, .88 + .12 * math.cos(TAU * t / 3))}}, 12)
    m.save(particle='turret_walnut'); m.save_item()


def lens_turret():
    """A brass candlestick whose flame is a stack of lenses."""
    m = Art('lens_turret', (1, 2, 1)); b, W, P, B = turret_base(m); G = 'turret_gilt'
    m.box(b, (1.5, 0, 1.5), (14.5, 2, 14.5), W); m.box(b, (2.5, 2, 2.5), (13.5, 3.2, 13.5), G); m.box(b, (4, 3.2, 4), (12, 4.6, 12), 'turret_teal'); m.box(b, (5, 4.6, 5), (11, 5.6, 11), G)
    m.box(b, (6.7, 5.6, 6.7), (9.3, 14.4, 9.3), B, skip=('up', 'down')); m.box(b, (5.4, 7.4, 5.4), (10.6, 9.6, 10.6), G); m.box(b, (6, 6.8, 6), (10, 10.2, 10), B); m.box(b, (5.9, 12, 5.9), (10.1, 13, 10.1), 'turret_teal')
    m.box(b, (4.4, 14, 4.4), (11.6, 14.8, 11.6), G); m.box(b, (3.4, 14.8, 3.4), (12.6, 15.5, 12.6), {'all': G, 'up': B})
    yaw = m.bone('yaw', None, (8, 15.5, 8)); m.prism(yaw, 'y', (8, 0, 8), 2.6, 15.4, 17.4, G, B)
    m.box(yaw, (1.4, 16.6, 6.8), (14.6, 17.8, 9.2), B)
    for s in (-1, 1): x = 8 + 6 * s; m.box(yaw, (x - .7, 17.4, 6.6), (x + .7, 25, 9.4), {'all': G}); m.box(yaw, (x - 1, 24.8, 6.3), (x + 1, 25.8, 9.7), 'turret_teal')
    pitch = m.bone('pitch', yaw, (8, 23.2, 8)); Y = 23.2
    m.prism(pitch, 'x', (0, Y, 8), 1, 1, 15, G, B, n=6)
    m.prism(pitch, 'z', (8, Y, 0), 4.8, 8, 11.6, B, None, None); m.prism(pitch, 'z', (8, Y, 0), 4.8, 11.6, 13.4, 'turret_teal', None, None, r2=2.6); m.prism(pitch, 'z', (8, Y, 0), 2.6, 13.4, 14.4, G, B, None); m.prism(pitch, 'z', (8, Y, 0), 1, 14.4, 15.8, B, G, None, n=6)
    m.prism(pitch, 'z', (8, Y, 0), 4.8, 7.9, 8.1, G, None, 'turret_lamp', capglow=1)
    for i, (r, z) in enumerate(((5.3, 6.1), (4.3, 4.5), (3.3, 2.9))):
        l = m.bone(f'lens{i + 1}', pitch, (8, Y, z)); m.prism(l, 'z', (8, Y, 0), r, z - .8, z + .9, G if i != 1 else 'turret_teal', B, B)
        m.prism(l, 'z', (8, Y, 0), r * .5, z - 1.6, z - .75, 'turret_lens', None, 'turret_lens', r2=r * .84)
        for k in range(3): a = 120 * k + 90; m.box(l, (8 + r * cos(a) - .5, Y + r * sin(a) - .5, z - .5), (8 + r * cos(a) + .5, Y + r * sin(a) + .5, z + .6), 'turret_gilt')
        g = m.bone(f'glow{i + 1}', l, (8, Y, z - 1)); m.prism(g, 'z', (8, Y, 0), r * .53, z - 1.75, z - .7, 'turret_lens_lit', None, 'turret_lens_lit', r2=r * .87, glow=1, elements=False)
    OFF = .01
    m.motion('idle', 4., lambda t: {**{f'glow{i + 1}': {'scale': (OFF,) * 3} for i in range(3)}, **{f'lens{i + 1}': {'rot': (0, 0, (4, -7, 10)[i] * math.sin(TAU * t / 4)), 'pos': (0, 0, .25 * (i + 1) * math.sin(TAU * t / 4 + i))} for i in range(3)}}, 24)
    def fire(t):
        p = {}
        for i in range(3):
            a = TAU * (t - .12 * i); s = .5 + .5 * math.sin(a); p[f'lens{i + 1}'] = {'pos': (0, 0, -(1.6, 4.1, 6.8)[i] - .7 * s), 'rot': (0, 0, (120, -120, 120)[i] * t)}; k = .82 + .18 * s; p[f'glow{i + 1}'] = {'scale': (k, k, .9 + .5 * s)}
        return p
    m.motion('fire', 1., fire, 24)
    m.save(particle='turret_brass'); m.save_item()


def beam(m, b, p, q, w, d, tex, cap=None, ref=(1, 0, 0), plain=False):
    """A squared timber from p to q; w across (along ref), d deep. plain: one quad a side, the texture stretched."""
    y = sub(q, p); l = math.hypot(*y); y = mul(y, 1 / l); k = sum(i * j for i, j in zip(ref, y)); x = sub(ref, mul(y, k)); x = mul(x, 1 / math.hypot(*x)); z = (x[1] * y[2] - x[2] * y[1], x[2] * y[0] - x[0] * y[2], x[0] * y[1] - x[1] * y[0])
    W, D, H = (min(w, 16), min(d, 16), min(l, 16)) if plain else (w, d, l)
    at = lambda i, j, k: add(add(p, mul(y, j)), add(mul(x, i * w / 2), mul(z, k * d / 2))); u = lambda *c: [at(*i) for i in c]
    m._patch(b, tex, u((1, 0, -1), (-1, 0, -1), (-1, l, -1), (1, l, -1)), W, H, 0); m._patch(b, tex, u((-1, 0, 1), (1, 0, 1), (1, l, 1), (-1, l, 1)), W, H, 0)
    m._patch(b, tex, u((-1, 0, -1), (-1, 0, 1), (-1, l, 1), (-1, l, -1)), D, H, 0); m._patch(b, tex, u((1, 0, 1), (1, 0, -1), (1, l, -1), (1, l, 1)), D, H, 0)
    if cap: m._patch(b, cap, u((-1, l, 1), (1, l, 1), (1, l, -1), (-1, l, -1)), W, D, 0); m._patch(b, cap, u((-1, 0, -1), (1, 0, -1), (1, 0, 1), (-1, 0, 1)), W, D, 0)


def great_bell():
    """The ending: a bell three blocks wide in a teal and walnut belfry."""
    m = Art('great_bell', (5, 6, 5)); W, WF, T, TF, G, B = 'turret_walnut', 'turret_walnut_flat', 'bell_timber', 'bell_timber_flat', 'turret_gilt', 'turret_brass'
    base = m.bone('base', baked=True); wood = {'up': WF, 'side': WF}
    m.box(base, (-16, 0, -16), (32, 4, 32), wood, skip=('down',)); m.box(base, (-13, 4, -13), (29, 5, 29), G, skip=('down',)); m.box(base, (-12, 5, -12), (28, 9, 28), {'up': TF, 'side': TF}, skip=('down',))
    m.box(base, (-8, 9, -8), (24, 10, 24), G, skip=('down',)); m.box(base, (-4, 10, -8.5), (20, 11.5, 24.5), {'up': B, 'side': G}, skip=('down',)); m.box(base, (-8.5, 10, -4), (24.5, 11.5, 20), {'up': B, 'side': G}, skip=('down',))
    fr = m.bone('frame'); PY = 76.
    for a, c in (((-32, 0, -32), (48, 3, -16)), ((-32, 0, 32), (48, 3, 48)), ((-32, 0, -16), (-16, 3, 32)), ((32, 0, -16), (48, 3, 32))): m.box(fr, a, c, wood, skip=('down',))
    for x in (-25., 41.):
        m.box(fr, (x - 4.5, 3, -30), (x + 4.5, 9, 46), {'side': WF, 'up': WF}, skip=('down',))
        for s in (-1, 1):
            beam(m, fr, (x, 8, 8 + 31 * s), (x, 86, 8 + 5 * s), 7, 7, T); m.stone(fr, (x - 4.6, 8, 8 + 31 * s - 4.6), (x + 4.6, 13, 8 + 30 * s + 4.6), G, G, G, j=0, t=.4, skip='d')
            beam(m, fr, (x, 34, 8), (x, 52, 8 + 15 * s), 4, 4.5, W)          # curved-looking braces under the tie
        beam(m, fr, (x, 33, -15), (x, 33, 31), 5, 6, W, W); m.prism(fr, 'x', (0, 33, 8), 3.6, x - 3.4, x + 3.4, G, B)
        beam(m, fr, (x, 64, -5), (x, 64, 21), 5.5, 5, W, W); m.box(fr, (x - 4.2, 71, 2), (x + 4.2, 81, 14), {'all': B, 'west': 'turret_plate', 'east': 'turret_plate'})   # bearing block
    # roof: ridge beam, two slopes of teal planks, brass verge and finials
    m.box(fr, (-31, 84, 4.5), (47, 89, 11.5), {'all': WF, 'west': W, 'east': W})
    for s in (-1, 1):
        beam(m, fr, (8, 84.2, 8 + 21 * s), (8, 93.4, 8 + .6 * s), 80, 1.8, TF); beam(m, fr, (8, 83.2, 8 + 21.8 * s), (8, 84.8, 8 + 20.2 * s), 80.6, 2.6, G, G, plain=True)
        for x in (-31, 47): beam(m, fr, (x, 83.4, 8 + 21.4 * s), (x, 94, 8 + .4 * s), 2.2, 2.8, G, G, plain=True)
    m.box(fr, (-32, 92.8, 6.4), (48, 95, 9.6), G, skip=('down',), stretch=True)
    for x in (-25., 41.): m.prism(fr, 'y', (x, 0, 8), 2.6, 94.6, 96, G, G, n=6)
    for x in (-27., 43.):      # corner lanterns
        for z in (-27., 43.):
            m.box(fr, (x - 3.2, 9, z - 3.2), (x + 3.2, 10.6, z + 3.2), G, skip=('down',)); m.box(fr, (x - 2.3, 10.6, z - 2.3), (x + 2.3, 16.6, z + 2.3), 'turret_lamp', glow=('all',), stretch=True); m.stone(fr, (x - 3.3, 16.6, z - 3.3), (x + 3.3, 19, z + 3.3), 'turret_teal', G, B, t=2.2, j=0); m.box(fr, (x - .7, 19, z - .7), (x + .7, 20.6, z + .7), G, skip=('down',))
    bell = m.bone('bell', None, (8, PY, 8)); O = (8, 0, 8)
    m.lathe(bell, O, [(0, 70.4, 'bell_cast', 0), (8.5, 69.6, 'bell_cast', 0), (12.4, 66.6, 'bell_boss', 0), (13.4, 61, 'bell_cast', 0), (14.6, 53.6, 'bell_cast', 0), (17, 46.6, 'bell_band', 0), (20.6, 41, 'bell_cast', 0), (24, 37.4, G, 0), (24, 35.6, 'bell_dark', 0), (21.4, 35.8, 'bell_dark', 0),
                          (16, 44, 'bell_dark', 0), (12.4, 56, 'bell_dark', 0), (10.6, 65, 'bell_dark', 0), (0, 67.4, None, 0)][::-1], 12)
    m.box(bell, (-7, 71, 3.4), (23, 80, 12.6), {'up': WF, 'side': WF, 'down': WF}); m.box(bell, (-10, 73.4, 4.4), (26, 78.6, 11.6), {'side': WF, 'up': WF, 'down': WF})
    for x in (-3, 7, 17): m.box(bell, (x, 69.4, 3), (x + 2, 80.5, 13), G)
    m.prism(bell, 'x', (0, PY, 8), 2.4, -30, 46, G, B, plain=True)
    cl = m.bone('clapper', bell, (8, 65.5, 8)); m.prism(cl, 'y', (8, 0, 8), 1.3, 38, 66, 'turret_teal', None, n=6)
    m.lathe(cl, O, [(1.6, 29.6, G, 0), (3.2, 31, G, 0), (5, 34.6, B, 0), (3.6, 38.4, G, 0), (1.2, 40.4, None, 0)], 8); m.prism(cl, 'y', (8, 0, 8), 1.6, 28.4, 29.7, G, G, G)
    wh = m.bone('wheel', None, (46.5, PY, 8)); R = 16.5
    m.lathe(wh, (45, PY, 8), [(R - 2.4, 0, W, 0), (R, 0, G, 0), (R, 3, W, 0), (R - 2.4, 3, WF, 0), (R - 2.4, 0, None, 0)], 12, axis='x'); m.prism(wh, 'x', (0, PY, 8), 3.4, 44.6, 48.4, G, 'turret_plate')
    for k in range(3): a = 60 * k; d = (0, sin(a) * (R - 1.6), cos(a) * (R - 1.6)); c = (46.5, PY, 8); beam(m, wh, sub(c, d), add(c, d), 1.5, 2.2, 'bell_timber')
    pull = m.bone('pull', None, (46.5, 40, 8 + R)); m.box(pull, (46, 22, 7.6 + R), (47, 76, 8.6 + R), 'turret_bellows'); m.prism(pull, 'y', (46.5, 0, 8.1 + R), 1.9, 18, 26, 'turret_bellows', G, G, n=6)

    def swing(p, a, c):
        p['bell'] = {'rot': (a, 0, 0)}; p['wheel'] = {'rot': (a, 0, 0)}; p['clapper'] = {'rot': (c, 0, 0)}; p['pull'] = {'pos': (0, -R * math.radians(a) * .8, 0)}; return p
    m.motion('idle', 5., lambda t: swing({}, 1.3 * math.sin(TAU * t / 5), 1.6 * math.sin(TAU * t / 5 - 1)), 20)
    P = 1.5
    def theta(t): return 54 * track(t, (0, 0), (1.5, 1), (3.9, 1), (6, 0)) * math.sin(TAU * t / P)
    def lag(t):      # the clapper hangs behind the bell until it lands on the far lip and rides with it
        rel = 50 * track(t, (0, 0), (1.5, 1), (4, 1), (6, 0)) * math.sin(TAU * t / P - 2.25); return max(-27, min(27, rel))
    ts = [i / 400 for i in range(2400)]; hits = [round(a, 2) for a, b_ in zip(ts, ts[1:]) if abs(lag(a)) < 27 <= abs(lag(b_))]
    m.motion('ring', 6., lambda t: swing({}, theta(t), lag(t)), 96, loop=False, hits=hits)
    m.save(particle='bell_cast')
    icon = Art('great_bell', (5, 6, 5)); b = icon.bone('b')
    for a_, c_, t, *_ in base.elements: icon.box(b, a_, c_, t)
    for x in (-29, 37):
        for z in (-24, 32): icon.box(b, (x, 0, z), (x + 8, 84, z + 8), T)
        icon.box(b, (x + 1, 62, -16), (x + 7, 68, 32), WF); icon.box(b, (x + 1, 30, -16), (x + 7, 36, 32), WF)
    icon.box(b, (-31, 84, -26), (47, 88, 42), {'all': TF}); icon.box(b, (-31, 88, -14), (47, 92, 30), {'all': TF}); icon.box(b, (-32, 92, -2), (48, 96, 18), G)
    icon.box(b, (-25, 73, 5), (41, 79, 11), G); icon.box(b, (-6, 70, 3), (22, 80, 13), WF)
    for r_, lo, hi, t in ((9, 66, 70, 'bell_cast'), (12.5, 60, 66, 'bell_boss'), (14, 50, 60, 'bell_cast'), (17, 43, 50, 'bell_band'), (21, 39, 43, 'bell_cast'), (24, 36, 39, G)): icon.box(b, (8 - r_, lo, 8 - r_ * .75), (8 + r_, hi, 8 + r_ * .75), t); icon.box(b, (8 - r_ * .75, lo, 8 - r_), (8 + r_ * .75, hi, 8 + r_), t)
    icon.box(b, (5, 29, 5), (11, 36, 11), 'turret_teal'); icon.save_item()


# ------------------------------------------------------------------ ground: lodes and the seep
EARTH = ['3d342d', '52463b', '6b5c4d', '83735f', '9d8c75']
ORES = {   # dark line, body, light, glint
    'iron': ['5b2f2a', 'a4604f', 'd39479', 'f4cdb0'], 'copper': ['7c3416', 'd0692f', 'f29a5b', '8fd0bf'],
    'coal': ['08090c', '1c1f26', '363c48', '7f8b9e'], 'stone': ['4f5a5c', '8a9794', 'b7c1ba', 'e4e9df'],
}


def paint16(px):
    img = Image.new('RGBA', (16, 16))
    for y in range(16):
        for x in range(16): img.putpixel((x, y), rgb(px[y][x]))
    return img


def earth(name):
    """Packed earth with flat pebbles, the bed every lode sits in."""
    r = rng(name); g = [[2 if r.random() < .6 else r.choice((1, 1, 3)) for _ in range(16)] for _ in range(16)]
    for _ in range(6):
        x, y, w = r.randrange(16), r.randrange(16), r.randint(2, 4)
        for k in range(w): g[y][(x + k) % 16] = 3; g[(y + 1) % 16][(x + k) % 16] = 2; g[(y + 2) % 16][(x + k) % 16] = 0
        g[y][x] = 4
    return g


def nuggets(name, side):
    """Chunks along two slanting veins: (x, y, half width, half height, skew), largest and longest-lived first."""
    r = rng(name); out = []
    for i in range(11):
        t = i / 11 * 32; vein = i % 2
        x, y = (t * .5 + 9 * vein + r.uniform(-1.5, 1.5)) % 16, (t + r.uniform(-1, 1)) % 16
        if side: y = 1.5 + (i * 1.35 + r.uniform(-.5, .5)) % 14
        out.append((x, y, r.uniform(1.6, 2.7), r.uniform(1.3, 2.2), r.uniform(-.5, .5)))
    r.shuffle(out); return out


def lode_face(ore, look, side):
    """One face, and the boxes of its biggest chunks. Spent lodes keep the empty sockets."""
    pal = ORES[ore]; g = earth('lode' + str(side)); px = [[EARTH[v] for v in row] for row in g]; spots = []
    for i, (cx, cy, w, h, k) in enumerate(nuggets(f'lode_{ore}{side}', side)):
        alive = (3, 5, 8, 11)[look]; size = (.62, .8, .95, 1.12)[look] * (1 if i < alive else .8)
        w, h = w * size, h * size; cells = {}
        for dy in range(-4, 5):
            for dx in range(-4, 5):
                x, y = math.floor(cx) + dx, math.floor(cy) + dy; u, v = x + .5 - cx, y + .5 - cy
                d = max(abs(u + k * v) / w, abs(v) / h, (abs(u + k * v) / w + abs(v) / h) / 1.45)
                if d <= 1: cells[x, y] = (u, v)
        if i >= alive + 3 or not cells: continue
        for (x, y), (u, v) in cells.items():
            if side and not 0 <= y < 16: continue
            low, high = (x, y + 1) not in cells or (x + 1, y) not in cells, (x, y - 1) not in cells or (x - 1, y) not in cells
            if i >= alive: c = EARTH[0] if high or not low else EARTH[3]          # an empty socket
            else: c = pal[0] if low else pal[2] if high else pal[1]
            px[y % 16][x % 16] = c
        if i < alive:
            x, y = min(cells, key=lambda c: c[0] + c[1] * 1.1); x, y = x + 1, y + 1
            if (x, y) in cells and (not side or 0 <= y < 16): px[y % 16][x % 16] = pal[3]
            if not side:
                xs, ys = [c[0] for c in cells], [c[1] for c in cells]
                if min(xs) >= 0 and max(xs) < 16 and min(ys) >= 0 and max(ys) < 16 and len(cells) > 8:
                    box = (min(xs), min(ys), max(xs) + 1, max(ys) + 1)
                    if all(box[0] >= o[2] or box[2] <= o[0] or box[1] >= o[3] or box[3] <= o[1] for o in spots): spots.append(box)
    return paint16(px), spots


def cube_model(id, boxes, particle):
    """Axis-aligned boxes with hand-set UVs, written for the chunk (vanilla elements) and the mock page (cw_models).
    boxes: [(from, to, {face: (texture, (u1, v1, u2, v2))}, glow)]"""
    texs, els, quads = {}, [], []
    for a, b, faces, glow in boxes:
        out = {}
        for f, (t, (u1, v1, u2, v2)) in faces.items():
            key = texs.setdefault(t, f't{len(texs)}'); out[f] = {'uv': [u1, v1, u2, v2], 'texture': '#' + key}
            full = {'up': (1, 1), 'down': (1, 0), 'north': (2, 0), 'south': (2, 1), 'west': (0, 0), 'east': (0, 1)}[f]
            if (b if full[1] else a)[full[0]] == (16 if full[1] else 0): out[f]['cullface'] = f
            n, c, _ = _face(f, a, b)
            quads.append({'t': t, 'n': list(n), 'g': int(glow), 'v': [round(k, 3) for p, uv in zip(c, ((u1, v2), (u2, v2), (u2, v1), (u1, v1))) for k in (*p, *uv)]})
        e = {'from': list(a), 'to': list(b), 'faces': out}
        els.append(e)
    write_json(f'models/block/{id}.json', {'parent': 'block/block', 'textures': {'particle': f'clamorworks:block/{particle}', **{v: f'clamorworks:block/{k}' for k, v in texs.items()}}, 'elements': els}, compact=True)
    write_json(f'cw_models/{id}.json', {'id': id, 'size': [1, 1, 1], 'bones': [{'name': 'root', 'parent': None, 'pivot': [8, 0, 8], 'rot': [0, 0, 0], 'baked': True, 'quads': quads}], 'anims': {}}, compact=True)


FULL = (0, 0, 16, 16)
def turned(model): return [{'model': model, 'y': y} if y else {'model': model} for y in (0, 90, 180, 270)]


def lodes():
    save_tex('lode_earth', paint16([[EARTH[max(0, v - 1)] for v in row] for row in earth('lode_bottom')]))
    for ore in ORES:
        for look in range(4):
            top, spots = lode_face(ore, look, False); side, _ = lode_face(ore, look, True); id = f'lode_{ore}_{look}'; t, s = id + '_top', id + '_side'
            save_tex(t, top); save_tex(s, side)
            boxes = [((0, 0, 0), (16, 16, 16), {'up': (t, FULL), 'down': ('lode_earth', FULL), **{f: (s, FULL) for f in FACES[:4]}}, 0)]
            r = rng(id)
            for x0, y0, x1, y1 in spots[:(0, 1, 3, 5)[look]]:      # the same chunks, standing proud of the ground
                h = round(r.uniform(.6, 1.1) + .25 * look, 2)
                boxes.append(((x0, 16, y0), (x1, 16 + h, y1), {'up': (t, (x0, y0, x1, y1)), 'north': (t, (x0, y0, x1, y0 + h)), 'south': (t, (x0, y1 - h, x1, y1)),
                                                              'west': (t, (x0, y1 - h, x1, y1)), 'east': (t, (x0, y1 - h, x1, y1))}, 0))
            cube_model(id, boxes, s)
        write_json(f'blockstates/lode_{ore}.json', {'variants': {f'richness={n}': turned(f'clamorworks:block/lode_{ore}_{n // 2}') for n in range(8)}})
        write_json(f'models/item/lode_{ore}.json', {'parent': f'clamorworks:block/lode_{ore}_3'})


def seep():
    """A well of crude in cracked stone. Bubbles swell, strain and pop."""
    stone = ['23262b', '3a3f45', '565c61', '747a7c', '949a98']; oil = ['07060a', '0e0c14', '1b1826', '332d47', '6e5a80', 'b9a5d6']
    rock = facets('seep_rock', 6); N = 24; r = rng('seep')
    rim = [[0] * 16 for _ in range(16)]; wob = [r.uniform(-.9, .9) for _ in range(12)]
    def edge(a): k = (a / TAU * 12) % 12; i = int(k); return 6.5 + wob[i] + (wob[(i + 1) % 12] - wob[i]) * (k - i)
    for y in range(16):
        for x in range(16):
            dx, dy = x - 7.5, y - 7.5; rim[y][x] = edge(math.atan2(dy, dx)) - math.hypot(dx, dy)
    bub = [(5, 5.5, 0, 2.2), (10.5, 5, 8, 1.7), (8.5, 10, 15, 2.6), (5, 9.5, 19, 1.2)]
    sheet = Image.new('RGBA', (16, 16 * N))
    for f in range(N):
        for y in range(16):
            for x in range(16):
                d = rim[y][x]
                if d < 0: c = stone[max(0, min(4, rock[y][x] + (1 if d > -1.1 and y + x > 15 else -1 if d > -1.1 else 0)))]
                elif d < .9: c = oil[0]
                else:
                    w = math.sin(x * .7 + y * .45 + TAU * f / N) + math.sin(y * .8 - x * .3 - TAU * f / N)
                    c = oil[3] if w > 1.62 else oil[2] if w > .95 else oil[1]
                    for bx, by, t0, R_ in bub:
                        k = ((f - t0) % N) / 9; q = math.hypot(x - bx, y - by)
                        if k < .8:
                            rad = .5 + R_ * math.sqrt(k / .8)
                            if q <= rad: c = oil[3] if q > rad - 1 and rad > 1.3 else oil[2]
                            if rad > 1.9 and abs(x - bx + 1) <= .5 and abs(y - by + 1) <= .5: c = oil[5]
                        elif k < 1.3 and abs(q - R_ * (k + .5)) < .6: c = oil[3] if k < 1 else oil[2]
                sheet.putpixel((x, f * 16 + y), rgb(c))
    save_tex('seep_top', sheet, mcmeta={'animation': {'frametime': 3, 'interpolate': False}})
    side = [[stone[max(0, min(4, v))] for v in row] for row in strata('seep_side', (6, 4, 6))]; rs = rng('seep drips')
    for x in range(16):
        n = rs.choice((0, 0, 1, 2, 3, 5, 7)) if x % 2 else rs.choice((1, 2, 3))
        for y in range(n): side[y][x] = oil[1] if y < n - 1 else oil[2]
        if n > 3: side[n - 1][x] = oil[4]
    save_tex('seep_side', paint16(side))
    cube_model('seep', [((0, 0, 0), (16, 16, 16), {'up': ('seep_top', FULL), 'down': ('seep_side', FULL), **{f: ('seep_side', FULL) for f in FACES[:4]}}, 0)], 'seep_side')
    write_json('blockstates/seep.json', {'variants': {'': {'model': 'clamorworks:block/seep'}}}); write_json('models/item/seep.json', {'parent': 'clamorworks:block/seep'})


# ------------------------------------------------------------------ items
def icons():
    def icon(name, rows, pal):
        img = Image.new('RGBA', (16, 16))
        for y, row in enumerate(rows):
            for x, c in enumerate(row):
                if c != '.': img.putpixel((x, y), rgb(pal[c]))
        save_tex(name, img, 'item'); write_json(f'models/item/{name}.json', {'parent': 'item/generated', 'textures': {'layer0': f'clamorworks:item/{name}'}})
    st, gl = GRADES[0]
    icon('skarn_shard', ['............44..', '...........4330.', '..........43320.', '.........433a20.', '........4332b10.', '.......4332bc10.', '.....443321b210.', '....433321ab210.',
                         '...4333a1ab2210.', '..43322bab22100.', '..3322abb21110..', '..322ab121100...', '.322a1211100....', '.21a111100......', '.0110000........', '..00............'],
         {**{str(i): c for i, c in enumerate(st)}, 'a': gl[1], 'b': gl[2], 'c': gl[3]})
    marks = {   # 6x6: a spinning tripod, a hanging slab, a ring round a bowl, an arch with its keystone
        'chipper': ('b...b.', '.bccb.', '..cc..', '.bccb.', 'b..b..', '......'), 'ram': ('bbbbbb', '..bb..', '..bb..', 'cccccc', 'cccccc', '......'),
        'lobber': ('..b.b.', 'b.....', '..cc.b', 'b.cc..', '.....b', '.b.b..'), 'monolith': ('bbbbbb', 'bbbbbb', 'bb.cbb', 'b..c.b', 'b....b', 'b....b')}
    for i, (who, mark) in enumerate(marks.items()):
        st, gl = GRADES[i]; r = rng('egg' + who); img = Image.new('RGBA', (16, 16)); inside = {}
        for y in range(16):
            for x in range(16):
                v = (y + .5 - 8.6) / 7.3; w = 6.2 * math.sqrt(max(0, 1 - v * v)) * (1 + .13 * v)     # narrow at the top
                if abs(x + .5 - 8) <= w: inside[x, y] = (x + .5 - 8) / max(w, .1), v
        for (x, y), (u, v) in inside.items():
            rimmed = any((x + a, y + b) not in inside for a, b in ((1, 0), (-1, 0), (0, 1), (0, -1)))
            k = 3 - (u * .9 + v * 1.1) * 1.2; k = 4 if k > 4 else k
            if (y + (x > 9) - (x < 5)) % 4 == 3: k -= 1                  # strata
            c = st[0] if rimmed and u + v > -.5 else st[3] if rimmed else st[max(1, min(4, round(k)))]
            img.putpixel((x, y), rgb(c))
        for y, row in enumerate(mark):     # a broken window in the shell, the emblem glowing in it
            for x, c in enumerate(row):
                img.putpixel((5 + x, 6 + y), rgb(st[0] if c == '.' else gl[1] if c == 'b' else gl[3]))
        for x, y in ((4, 7), (4, 8), (11, 7), (11, 9), (11, 10), (6, 5), (7, 5), (9, 5), (5, 12), (8, 12), (9, 12)): img.putpixel((x, y), rgb(st[0]))
        for x, y in ((8, 4), (9, 3), (9, 2), (10, 12), (11, 13), (3, 9)):      # seams running out from it
            if (x, y) in inside: img.putpixel((x, y), rgb(gl[2] if (x + y) % 2 else gl[1]))
        save_tex(f'skarn_{who}_egg', img, 'item'); write_json(f'models/item/skarn_{who}_egg.json', {'parent': 'item/generated', 'textures': {'layer0': f'clamorworks:item/skarn_{who}_egg'}})


def facing(id):
    write_json(f'blockstates/{id}.json', {'variants': {f'facing={d}': {'model': f'clamorworks:block/{id}', **({'y': y} if y else {})} for d, y in (('north', 0), ('east', 90), ('south', 180), ('west', 270))}})


def build():
    skarn_tiles(); works_tiles()
    chipper(); ram(); lobber(); monolith(); shot(); geode()
    bolt_turret(); lens_turret(); great_bell()
    for id in ('geode', 'bolt_turret', 'lens_turret', 'great_bell'): facing(id)
    lodes(); seep(); icons()
