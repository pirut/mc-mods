"""The Colossus, its shard, the Mother Seam and the Stone Guards: see docs/art/choir.md. Called by skarn.build().

The Colossus is a piece of the Nether's floor that stood up. Its faces are far bigger than a texture, so they are painted whole, as cliffs of
stacked boulders and bundles of basalt, and then cut into 16 px cells. Lava is a second, bright skin with holes just over the rock."""
import glob, math, os, re
from PIL import Image
from cwlib import ASSETS, rgb, rng, save_tex, _face, write_json
from skarn import (Art, Sheets, FACES, GRIT, TAU, OFF, clamp, mix, ease, fall, rise, line, track, ring_out, rot, mm, mv, tr, add, sub, mul, euler, colour, c_lava, c_eye, FLAME, TURN)


class Panels(Sheets):
    """Whole faces up to 128 px packed into sheets of 256 x 256, each in its own block of 16 px cells."""
    def put(self, px):
        key = tuple(map(tuple, px))
        if key in self.seen: return self.seen[key]
        h, w = len(px), len(px[0]); W, H = -(-w // 16), -(-h // 16); pages = self.sheets.setdefault(self.works, []); N = self.side; spot = None
        while spot is None:
            for n, page in enumerate(pages):
                spot = next(((n, x, y) for y in range(N - H + 1) for x in range(N - W + 1) if not any((x + i, y + j) in page['used'] for i in range(W) for j in range(H))), None)
                if spot: break
            else: pages.append({'px': {}, 'used': set()})
        n, x, y = spot; page = pages[n]; page['used'] |= {(x + i, y + j) for i in range(W) for j in range(H)}
        for j in range(H * 16):
            for i in range(W * 16): page['px'][x * 16 + i, y * 16 + j] = px[min(j, h - 1)][min(i, w - 1)] if i < w and j < h else None
        self.seen[key] = (f'{self.works}_sheet{n + 1 if n else ""}', x * 16, y * 16, N * 16); return self.seen[key]

    def tone(self, tex, u, v): k = re.fullmatch(r'.+_sheet(\d*)', tex)[1]; return self.sheets[self.works][int(k or 1) - 1]['px'].get((int(u * self.side), int(v * self.side)))

    def write(self):
        for old in glob.glob(os.path.join(ASSETS, f'textures/block/{self.works}_sheet*.png')): os.remove(old)
        for n, page in enumerate(self.sheets.get(self.works, [])):
            img = Image.new('RGBA', (self.side * 16,) * 2)
            for (cx, cy) in page['used']:
                cell = {(i, j): page['px'].get((cx * 16 + i, cy * 16 + j)) for i in range(16) for j in range(16)}; fill = next((c for c in cell.values() if c), None)
                for (i, j), c in cell.items(): img.putpixel((cx * 16 + i, cy * 16 + j), rgb(colour(c or fill, 4), 255 if c else 0) if fill else (0, 0, 0, 0))
            save_tex(f'{self.works}_sheet{n + 1 if n else ""}', img)


BIG = Panels('skarn_colossus', side=16)
dot = lambda a, b: sum(i * j for i, j in zip(a, b))
cross = lambda a, b: (a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
def unit(a): n = math.sqrt(dot(a, a)) or 1e-9; return tuple(k / n for k in a)


# ------------------------------------------------------------------ painting
def field(name, w, h, size):
    """Smooth noise 0..1 over w x h dots with lumps of about `size` dots."""
    r = rng(name); W, H = int(w / size) + 3, int(h / size) + 3; g = [[r.random() for _ in range(W)] for _ in range(H)]
    def at(x, y): u, v = x / size, y / size; i, j = int(u), int(v); a, b = ease(u - i), ease(v - j); return mix(mix(g[j][i], g[j][i + 1], a), mix(g[j + 1][i], g[j + 1][i + 1], a), b)
    return at


def cliff(name, w, h, hot=.3, lump=0, pale=0):
    """Boulders pressed together: every stone lit from its upper left, black joints between, lava deep in a share (`hot`) of them."""
    r = rng('cliff ' + name); pts = []; lump = lump or (19 if min(w, h) > 24 else 14 if min(w, h) > 12 else 10)
    for j in range(-1, int(h / lump * 1.25) + 2):
        for i in range(-1, int(w / lump) + 2): pts.append(((i + .5 + (j % 2) * .5 + r.uniform(-.34, .34)) * lump, (j + .5 + r.uniform(-.3, .3)) * lump * .8, r.choice((-1, 0, 0, 1)), r.random()))
    heat, grit = field(name + ' heat', w, h, 22), [[int(k) for k in row] for row in GRIT]; t = [[None] * w for _ in range(h)]
    for y in range(h):
        for x in range(w):
            near = sorted(((x + .5 - p[0]) ** 2 + ((y + .5 - p[1]) * 1.3) ** 2, n) for n, p in enumerate(pts))[:2]; (a, i), (b, k) = near; a, b = math.sqrt(a), math.sqrt(b); gap = b - a; px, py, tone, mark = pts[i]
            lit = ((px - x) + 1.6 * (py - y)) / lump        # + on the side that looks to the light
            g = 2.4 + tone * .6 + (grit[(y + i * 5) % 16][(x + i * 3) % 16] - 2) * .6 + (1.2 if gap < 3.4 and lit > .35 else -1. if gap < 3.6 and lit < -.25 else .35 * lit) + pale
            if gap < 1.25:
                q = heat(x, y); edge = min(i, k) * 31 + max(i, k) * 17
                t[y][x] = 'rock:0' if q > hot + .12 or edge % 7 == 0 else f'glow:{(3 if (x * 3 + y * 5) % 7 < 2 else 2) if gap < .75 and q < hot - .08 else 1 if gap < 1.05 and q < hot else 0}'
            else: t[y][x] = f'rock:{max(1, min(5, round(g)))}'
    return t


def pipes(name, w, h, hot=.25, wide=(5, 6, 7, 8)):
    """A bundle of basalt columns, each with a bright left edge and its own joints; embers glow low in the gaps."""
    r = rng('pipes ' + name); t, x = [[None] * w for _ in range(h)], -r.randint(0, 3)
    while x < w:
        cw = r.choice(wide); tone = r.choice((1, 2, 2, 3)); js = [r.randint(6, 30)]; burn = r.random() < hot; y1 = r.uniform(.2, .7) * h
        while js[-1] < h: js.append(js[-1] + r.randint(14, 34))
        for i in range(cw):
            if not 0 <= x + i < w: continue
            for y in range(h):
                if i == cw - 1: k = f'glow:{min(2, int((y - y1) / 7))}' if burn and y > y1 and (y * 3 + x) % 11 > 1 else 'rock:0'
                else:
                    g = tone + (1 if i == 0 else 0 if i < cw - 3 else -1) + (int(GRIT[(y + x * 3) % 16][(i * 5 + x) % 16]) - 2) * .5 + (1 if y == 0 or y - 1 in js else 0)
                    k = f'ash:{max(0, min(5, round(g - (1.3 if y in js else 0))))}'
                t[y][x + i] = k
        x += cw
    return t


def ash(name, w, h):
    """Flat tops under pale ash, blown into drifts."""
    f, g = field(name, w, h, 9), field(name + ' fine', w, h, 2.2); return [[f'ash:{max(1, min(5, int(1.2 + 3.6 * (.6 * f(x, y) + .4 * g(x, y)))))}' if f(x, y) > .25 else f'rock:{3 + (g(x, y) > .5)}' for x in range(w)] for y in range(h)]


def shade(t, k): return [[c if not c or c[:4] == 'glow' else f'{c[:-1]}{max(0, min(5, int(c[-1]) + k))}' for c in row] for row in t]


def bolt(name, w, h, n=1, thick=3.4):
    """A rift full of lava on a sheet with holes: n of them wander from top to foot, each with short side cracks that run out into nothing."""
    r = rng('rift ' + name); heat = {}
    def run(x, y, dx, k, left, main):
        x0, turn = x, 0
        while left > 0 and 0 <= y < h and k > .5:
            for q in range(-3, 4):
                c = k - abs(q + .5) * 1.25
                if c > 0 and 0 <= int(x) + q < w: heat[int(x) + q, int(y)] = max(heat.get((int(x) + q, int(y)), 0), c)
            turn -= 1
            if turn < 0: dx = (r.choice((-1.1, -.6, 0, .6, 1.1)) - (x - x0) * .09) if main else dx * .8 + r.uniform(-.5, .5); turn = r.randint(2, 5)
            x = clamp(x + dx, 1, w - 2); y += 1; left -= 1; k += r.uniform(-.35, .33) if main else -.09
            k = min(k, thick)
            if main and r.random() < .13: a = r.choice((-1, 1)); run(x + a, y, a * r.uniform(.8, 1.3), 1.9, r.randint(6, 15), False)
    for i in range(n): run((i + r.uniform(.35, .65)) * w / n, 0, 0, thick * .7, h, True)
    return [[f'glow:{min(3, int(heat[x, y] * 1.1))}' if (x, y) in heat else None for x in range(w)] for y in range(h)]


class Rock(Art):
    """Art whose faces are as big as they like, with the lava as a skin of its own."""
    sheets = BIG
    def skinof(self, bone): return bone

    def _paint(self, bone, f, a, b, px, g=0):
        lit = lambda c: bool(c) and c.split(':')[0] in ('glow', 'teal', 'lamp')
        some = [c for row in px for c in row if c]; n, c, _ = _face(f, a, b); h, w = len(px), len(px[0])
        if g or not any(map(lit, some)): parts = [(px, g, 0.)]
        elif all(map(lit, some)): parts = [(px, 1, 0.)]
        else: parts = [([['rock:0' if lit(k) else k for k in row] for row in px], 0, 0.), ([[k if lit(k) else None for k in row] for row in px], 1, .12)]
        for part, g, up in parts:
            ys = [y for y, row in enumerate(part) if any(row)]; xs = [x for x in range(w) if any(row[x] for row in part)]; x0, x1, y0, y1 = xs[0], xs[-1] + 1, ys[0], ys[-1] + 1       # no more than what is painted
            t, u, v, size = self.sheets.put([row[x0:x1] for row in part[y0:y1]]); z = 16 / size; e = .01
            q = lambda s, r: add(mix(mix(c[0], c[1], s / w), mix(c[3], c[2], s / w), 1 - r / h), mul(n, up)); uv = ((u + e) * z, (v + e) * z, (u + x1 - x0 - e) * z, (v + y1 - y0 - e) * z)
            on = self.skinof(bone) if up else bone; p = [q(x0, y1), q(x1, y1), q(x1, y0), q(x0, y0)]; self._quad(on, t, n, [(p[0], uv[0], uv[3]), (p[1], uv[2], uv[3]), (p[2], uv[2], uv[1]), (p[3], uv[0], uv[1])], g)
            on.planes.append((f, *[tuple(fn(k[i] for k in p) for i in range(3)) for fn in (min, max)], t, uv, g))

    def solid(self, bone, a, b): self.solids = getattr(self, 'solids', {}); self.solids.setdefault(bone.name, []).append((tuple(map(min, a, b)), tuple(map(max, a, b))))

    def box(self, bone, a, b, mat='rock', *more, **k): self.solid(bone, a, b); super().box(bone, a, b, mat, *more, **k)

    def prune(self):
        """Leaves out every face that lies wholly inside other boxes of its own bone."""
        for b in self.bones:
            inside = getattr(self, 'solids', {}).get(b.name, []); keep = []
            for i, q in enumerate(b.quads):
                P = [tuple(q['v'][k:k + 3]) for k in (0, 5, 10, 15)]; n = q['n']; seen = False
                for s in (.02, .25, .5, .75, .98):
                    for t in (.02, .25, .5, .75, .98):
                        p = add(add(mix(mix(P[0], P[1], s), mix(P[3], P[2], s), t), mul(tuple(n), .06)), (0, 0, 0))
                        if not any(all(lo[k] < p[k] < hi[k] for k in range(3)) for lo, hi in inside): seen = True; break
                    if seen: break
                if seen or not inside: keep.append(i)
            if len(b.planes) == len(b.quads): b.planes = [b.planes[i] for i in keep]
            b.quads = [b.quads[i] for i in keep]

    def save(self, **k): self.prune(); super().save(**k)

    def rock(self, bone, a, b, mat='cliff', skip='', hot=.3, marks=None, **k):
        """A cuboid painted whole. mat: cliff | pipes."""
        a, b = tuple(map(float, a)), tuple(map(float, b)); self.solid(bone, a, b)
        for f in FACES:
            if f[0] in skip: continue
            _, _, (w, h) = _face(f, a, b); w, h = max(1, round(w)), max(1, round(h)); name = f'{self.id} {bone.name} {a} {f}'
            if f == 'up': px = ash(name, w, h)
            elif f == 'down': px = shade(cliff(name, w, h, hot + .1, **k), -1) if mat == 'cliff' else shade(cliff(name, w, h, hot), -1)
            else: px = (cliff if mat == 'cliff' else pipes)(name, w, h, hot, **k)
            for mx, my, rows in (marks or {}).get(f, ()):
                for y, row in enumerate(rows):
                    for x, t in enumerate(row):
                        if t != '.' and my + y < h and mx + x < w: px[my + y][mx + x] = f'rock:{t}' if t.isdigit() else {'a': 'glow:0', 'b': 'glow:1', 'c': 'glow:2', 'd': 'glow:3', 'x': 'void:0'}[t]
            self._paint(bone, f, a, b, px)


# ------------------------------------------------------------------ the Colossus
PIPES = ((-32, 176, 14), (-19, 187, 9), (-6, 196, 4), (8, 202, 0), (22, 197, -4), (35, 188, -9), (48, 177, -14))      # x of the middle, top, how far it leans out


class Giant(Rock):
    """Two-bone limbs for a thing with knees and elbows, and poses that fall apart."""
    def skinof(self, bone):
        """Where a part's lava is drawn: `lit_<part>`, which the death lets go dark."""
        if bone.name.startswith(('pipe', 'rubble', 'rib')): return bone
        return self.at.get('lit_' + bone.name) or self.bone('lit_' + bone.name, bone, bone.pivot)

    LIMBS = {'leg_l': ('leg_l', 'shin_l', 'foot_l'), 'leg_r': ('leg_r', 'shin_r', 'foot_r'), 'arm_r': ('arm_r', 'fore_r', 'fist_r')}

    def limb(self, p, name, to, pole, turn=(0, 0, 0), side=(1, 0, 0)):
        """Reaches with the end joint of a limb (ankle, wrist) for point `to`; the middle joint bends towards `pole`. turn: how the foot or fist lies in the world."""
        A, B, C = self.LIMBS[name]; a, b, c = [self.at[k] for k in (A, B, C)]; L1, L2 = [math.dist(u.pivot, v.pivot) for u, v in ((a, b), (b, c))]
        pm, po = self.world(p, a.parent); o = add(po, mv(pm, sub(a.pivot, self.at[a.parent].pivot))); d = sub(to, o); D = clamp(math.sqrt(dot(d, d)), abs(L1 - L2) + .5, L1 + L2 - .05); u = unit(d)
        q = unit(sub(pole, mul(u, dot(pole, u)))); k = clamp((L1 * L1 + D * D - L2 * L2) / (2 * L1 * D), -1, 1); elbow = add(o, add(mul(u, L1 * k), mul(q, L1 * math.sqrt(1 - k * k)))); end = add(o, mul(u, D))
        for bone, s, e in ((A, o, elbow), (B, elbow, end)):
            Y = unit(sub(s, e)); X = cross(q, Y); X = unit(X) if dot(X, X) > 1e-4 else side; X = mul(X, -1) if dot(X, side) < 0 else X; Z = cross(X, Y); self.place(p, bone, tr((X, Y, Z)), s)
        self.place(p, C, tr((X, Y, Z)) if turn is None else turn if isinstance(turn[0], tuple) else rot(turn), end); return end

    def feet(self, p, l=(0, 0, 0, 0), r=(0, 0, 0, 0), pole=(0, 0, -1)):
        """Stands both feet: each (right, up, back, toes up in degrees) from where it rests; up counts from the ground to its lowest edge."""
        for n, (x, y, z, a) in (('l', l), ('r', r)): M = rot((a, 0, 0)); b = self.at['foot_' + n]; self.limb(p, 'leg_' + n, (b.pivot[0] + x, y - self.low('foot_' + n, M), b.pivot[2] + z), pole, M)

    def crumble(self, p, parts, t, spread, sink=False, g=330., seed='crumble'):
        """From pose p on: every part lets go, drops, knocks and lies still; sink: and is swallowed by the ground. parts: {name: seconds before it lets go}."""
        r = rng(seed); loose = set(parts); base = {k: dict(v) for k, v in p.items()}; out = {}
        for name, t0 in parts.items():
            m0, o0 = self.world(base, name); pts = self.cloud(name, loose); lo, hi = [tuple(fn(q[i] for q in pts) for i in range(3)) for fn in (min, max)]; mid = mul(add(lo, hi), .5); big = max(sub(hi, lo)) / 2
            c0 = add(o0, mv(m0, mid)); a = math.atan2(c0[2] - 8, c0[0] - 8) + r.uniform(-.7, .7); d = spread * r.uniform(.5, 1.3); e0 = euler(m0); tall = lambda E: (lambda M: max(h := [M[1][0] * q[0] + M[1][1] * q[1] + M[1][2] * q[2] for q in pts]) - min(h))(rot(E)); flat = (90 * round(e0[0] / 90), e0[1] + r.uniform(-50, 50), 90 * round(e0[2] / 90)); tries = [add(flat, (a_, 0, b_)) for a_, b_ in ((0, 0), (90, 0), (-90, 0), (0, 90), (0, -90))]
            E = add(min(tries, key=lambda E: tall(E) + r.uniform(0, 9)), (r.uniform(-9, 9), 0, r.uniform(-9, 9)))      # it comes to lie on a broad side
            M1 = rot(E); rel = lambda M: -min(M[1][0] * (q[0] - mid[0]) + M[1][1] * (q[1] - mid[1]) + M[1][2] * (q[2] - mid[2]) for q in pts); H = max(0., c0[1] - rel(M1)); T = math.sqrt(2 * H / g) + .12; s = t - t0
            f = clamp(s / T); f2 = clamp((s - T) / .34); M = rot(mix(e0, E, f ** 1.3 * .88 + .12 * ease(f2))); floor = rel(M); y = c0[1] if s <= 0 else max(floor, c0[1] - H * f * f) if f < 1 else floor + min(5., H * .06) * 4 * f2 * (1 - f2)
            if sink: y -= (2 * big + 12) * clamp((s - T * .9) / .62) ** 1.6
            if 0 > s > -.25: q = 1.2 * math.sin(t * 70 + big); M = mm(rot((q, 0, q)), M)
            k = .85 * f + .15 * rise(f2); c = (c0[0] + math.cos(a) * d * k, y, c0[2] + math.sin(a) * d * k); self.place(out, name, M, sub(c, mv(M, mid)))
        for k, v in base.items():
            if k not in out: out[k] = v
            elif 'scale' in v: out[k]['scale'] = v['scale']
        return out

    def motion(self, name, length, pose, n=24, loop=True, **extra):
        """Keeps every angle on the short way from the key before."""
        was = {}
        def smooth(t):
            p = pose(t)
            for b, v in p.items():
                if 'rot' not in v: continue
                r0 = self.at[b].rot; r, near = add(r0, v['rot']), was.get(b, (0, 0, 0)); best = min((tuple(k - 360 * round((k - q) / 360) for k, q in zip(c, near)) for c in (r, (r[0] + 180, 180 - r[1], r[2] + 180))), key=lambda c: sum(abs(k - q) for k, q in zip(c, near)))
                was[b] = best; v['rot'] = sub(best, r0)
            return p
        super().motion(name, length, smooth, n, loop, **extra)


def organ_mouth(w):
    """The top of a pipe: a thick rim round a black hole."""
    return [['rock:0' if min(x, y, w - 1 - x, w - 1 - y) == 2 else 'void:0' if 2 < min(x, w - 1 - x) + 0 and 2 < min(y, w - 1 - y) else f'ash:{4 if x + y < w - 1 else 2}' for x in range(w)] for y in range(w)]


def rib(w, h):
    """A curved bar of pale basalt: lit above, dark below."""
    return [[f'ash:{max(0, min(5, (5 if y == 0 else 4 if y == 1 else 3 if y < h - 2 else 2 if y < h - 1 else 0) - (1 if (x * 5 + y) % 9 == 0 else 0)))}' for x in range(w)] for y in range(h)]


def colossus_body(m):
    def plain(b, a, c, paint, skip='', g=0):
        for f in FACES:
            if f[0] not in skip: _, _, (w, h) = _face(f, a, c); m._paint(b, f, tuple(map(float, a)), tuple(map(float, c)), paint(f, round(w), round(h)), g)
    hips = m.bone('hips', None, (8, 64, 8)); m.rock(hips, (-20, 55, -6), (36, 74, 24), hot=.35); m.rock(hips, (-6, 46, -10), (22, 60, 10), skip='u', hot=.4)
    for s, n in ((-1, 'l'), (1, 'r')):
        x = 8 + 20 * s; b = m.bone(f'leg_{n}', hips, (x, 64, 8)); m.rock(b, (x - 13, 34, -7), (x + 13, 62, 21), skip='u', hot=.25)
        b = m.bone(f'shin_{n}', b, (x, 36, 8)); m.rock(b, (x - 14, 9, -6), (x + 14, 42, 24), 'pipes', skip='d'); m.rock(b, (x - 10, 29, -12), (x + 10, 45, -4), skip='s', hot=.2)      # knee cap
        b = m.bone(f'foot_{n}', b, (x, 12, 8)); m.rock(b, (x - 17, 0, -12), (x + 17, 13, 27), hot=.3)
        for i, (w0, w1, z, h) in enumerate(((-16.5, -6, -20, 9), (-5, 6, -23, 10), (7, 16.5, -19, 8))): m.rock(b, (x + w0, 0, z), (x + w1, h, -11), 'pipes', skip='s', hot=.1)
    t = m.bone('trunk', hips, (8, 72, 8))
    for x0, x1, k in ((-22, 5, 'e'), (11, 38, 'w')): m.rock(t, (x0, 72, -12), (x1, 104, 26), skip='d', hot=.3)
    m.rock(t, (5, 72, -5), (11, 104, 26), skip='dwe', hot=.9)
    m.rock(t, (-36, 102, -16), (-5, 145, 28), hot=.28); m.rock(t, (21, 102, -16), (52, 145, 28), hot=.28)      # two halves of a cliff
    m.rock(t, (-5, 102, 8), (21, 145, 28), skip='dwe', hot=.9); m.rock(t, (-5, 134, -14), (21, 145, 8), skip='swe', hot=.5); m.rock(t, (-5, 96, -14), (21, 103, 8), skip='swe', hot=.6)
    m.rock(t, (-42, 104, 24), (58, 117, 42), 'pipes', hot=.5)      # the sill the organ stands on
    for s, n in ((-1, 'l'), (1, 'r')):      # ribs: four bars a side, shut over the heart like a gate
        h = 8 + 14 * s; b = m.bone(f'rib_{n}', t, (h, 118, -15))
        for i in range(4):
            y = 104 + 8 * i
            for x0, x1, dy, z in ((1, 7, 0, -20), (7, 12, 2, -19), (12, 19, 4, -17)): a, c = sorted((8 + s * x0, 8 + s * x1)); plain(b, (a, y + dy, z), (c, y + dy + 5, z + 5), lambda f, w, h: rib(w, h), skip='s')
    b = m.bone('heart', t, (8, 118, -3))
    for i, (a, c) in enumerate((((0, 110, -11), (16, 126, 5)), ((-2, 113, -8), (18, 123, 2)), ((3, 108, -9), (13, 128, 3)))): plain(b, a, c, lambda f, w, h: c_magmatic(f'heart{i}{f}', w, h), g=1)
    b = m.bone('seam', t, (8, 104, -8)); m.card(b, split(8, 31), (4, 72, -12.6), 'z', .1, back=False, g=1); m._paint(b, 'north', (3., 103., 7.), (13., 134., 7.6), c_lava(10, 31, 2), 1)

    head = m.bone('head', t, (8, 142, -4)); eye = ['x' * 11] * 7
    m.rock(head, (-7, 138, -31), (23, 160, -2), hot=.2, marks={'north': [(2, 5, eye), (17, 5, eye)]}); m.rock(head, (-10, 155, -35), (26, 163, -8), 'pipes', hot=.15); m.rock(head, (1.5, 139, -35), (14.5, 148, -30), skip='s', hot=0., lump=9)
    jaw = m.bone('jaw', head, (8, 142, -9)); m.rock(jaw, (-5, 127, -33), (21, 138, -8), hot=.35, skip='u'); m._paint(jaw, 'up', (-5., 137.9, -33.), (21., 138., -8.), c_lava(26, 25, 1), 1)
    m._paint(head, 'north', (-3., 127., -13.), (19., 138.4, -12.9), c_lava(22, 11, 3), 1)      # its throat: behind the jaw until that drops
    for i in range(5): x = -4 + 5 * i; plain(jaw, (x, 135, -35.6), (x + 4, 143 + (i % 2) * 3, -31.6), lambda f, w, h: [[f'ash:{max(0, min(5, (5 if x_ == 0 else 3 if x_ < w - 1 else 1) - (y > h - 3)))}' for x_ in range(w)] for y in range(h)], skip='d')      # the gate's bars
    b = m.bone('eyes', head, (8, 151, -31)); m.eyes(b, -31.2, 149, (-3, 12), ('##.......', '#####....', '########.', '.########', '...######'))

    for n, s, x, w, z0, z1, y0 in (('arm_r', 1, 64, 11, -5, 17, 90), ('arm_l', -1, -50, 13, -7, 21, 102)):
        b = m.bone(n, t, (x, 136, 7)); m.rock(b, (x - w, y0, z0), (x + w, 146, z1), 'pipes' if s > 0 else 'cliff', hot=.35)
        k = 3; m.rock(b, (x - w - k, 133, z0 - 4), (x + w + k, 151, z1 + 4), hot=.3)
    b = m.bone('fore_r', 'arm_r', (64, 92, 7)); m.rock(b, (52, 44, -6), (76, 94, 18), 'pipes', hot=.45); m.rock(b, (48, 78, -2), (53, 102, 12), 'pipes', hot=0., skip='e'); m.rock(b, (75, 66, 0), (80, 98, 14), 'pipes', hot=0., skip='w')      # broken columns along it
    b = m.bone('fist_r', b, (64, 45, 7)); m.rock(b, (47, 17, -11), (81, 47, 23), hot=.4)
    for i in range(3): m.rock(b, (48 + 11 * i, 15 + i % 2, -16), (58 + 11 * i, 35 + 2 * (i % 2), -10), 'pipes', hot=.2, skip='s')      # knuckles
    b = m.bone('fore_l', 'arm_l', (-50, 102, 7)); m.rock(b, (-66, 68, -11), (-34, 104, 25), hot=.35)
    for i in range(3): m.rock(b, (-65 + 11 * i, 56 + 2 * (i % 2), -9), (-57 + 11 * i, 70, 6), 'pipes', hot=.15, skip='u')

    for i, (x, top, lean) in enumerate(PIPES):
        b = m.bone(f'pipe{i + 1}', t, (x, 110, 34), (0, 0, lean)); o = .5 * (i % 2); a, c = (x - 6., 110., 28. + o), (x + 6., float(top), 40. + o)
        for f in ('north', 'south', 'west', 'east'):
            px = pipes(f'pipe{i}{f}', 12, top - 110, .0, (4,)); ring = ('5', '4', '1')
            for yy, k in enumerate(ring): px[yy] = [f'ash:{max(0, int(k) - (xx > 9))}' for xx in range(12)]      # a thick lip
            if f in ('north', 'south'):
                for yy in range(7, 13):
                    for xx in range(2, 10): px[yy][xx] = 'void:0' if yy < 12 else 'ash:5'
            m._paint(b, f, a, c, px)
        m._paint(b, 'up', a, c, organ_mouth(12)); g = m.bone(f'glow{i + 1}', b, (x, top - 9, 34))
        for f, aa, cc in (('north', (x - 4., top - 12., o + 27.8), (x + 4., top - 7., o + 27.9)), ('south', (x - 4., top - 12., o + 40.1), (x + 4., top - 7., o + 40.2)), ('up', (x - 3., top + .1, 31.), (x + 3., top + .2, 37.))): _, _, (w, h) = _face(f, aa, cc); m._paint(g, f, aa, cc, c_eye(round(w), round(h), 0), 1)

    for n, k, parent, cards in (('crack2', 1, 'trunk', (('north', (-34, 104, -16), (-6, 144, -16)), ('north', (23, 104, -16), (50, 144, -16)), ('south', (-22, 72, 26), (38, 103, 26)), ('west', (-36, 104, -14), (-36, 144, 24)), ('east', (52, 104, -14), (52, 144, 24)))),
                                ('crack3', 1, 'trunk', (('north', (-34, 104, -16), (-6, 144, -16)), ('north', (23, 104, -16), (50, 144, -16)), ('north', (-20, 72, -12), (4, 102, -12)), ('north', (12, 72, -12), (36, 102, -12)))),
                                ('crack3_head', 1, 'head', (('north', (-6, 139, -31), (22, 150, -31)),)), ('crack3_arm', 1, 'arm_r', (('north', (54, 91, -5), (74, 133, -5)), ('east', (75, 91, -4), (75, 133, 16)))),
                                ('crack3_fore', 1, 'fore_r', (('north', (53, 46, -6), (75, 92, -6)), ('west', (52, 46, -5), (52, 92, 17)))),
                                ('crack3_leg_l', 1, 'leg_l', (('north', (-24, 44, -7), (0, 62, -7)), ('west', (-25, 36, -6), (-25, 62, 20)))), ('crack3_leg_r', 1, 'leg_r', (('north', (16, 44, -7), (40, 62, -7)), ('east', (41, 36, -6), (41, 62, 20))))):
        b = m.bone(n, parent, m.at[parent].pivot)
        for i, (f, a, c) in enumerate(cards):
            nrm = _face(f, a, c)[0]; _, _, (w, h) = _face(f, a, c); w, h = round(w), round(h); o = mul(nrm, .25 if n == 'crack2' else .35); a, c = add(tuple(map(float, a)), o), add(tuple(map(float, c)), o)
            m._paint(b, f, a, c, bolt(f'{n} {i}', w, h, k), 1)
    for n, parent, at in (('at_fist', 'fist_r', (64, 17, 7)), ('at_foot_l', 'foot_l', (-12, 0, 0)), ('at_foot_r', 'foot_r', (28, 0, 0)), ('at_pipes', t, (8, 190, 34)), ('at_seam', t, (8, 118, -16)), ('at_mouth', head, (8, 136, -34))): m.bone(n, parent, at)


def split(w, h):
    """The seam down its front: a jagged, bright split."""
    r = rng(f'split{w}x{h}'); rows, c = [], w / 2
    for y in range(h): c = clamp(c + r.choice((-1, -.5, 0, .5, 1)), 2.5, w - 2.5); k = 1.4 + .9 * math.sin(y * .9); rows.append(''.join('.' if abs(x + .5 - c) > k + .8 else 'd' if abs(x + .5 - c) < k * .55 else 'c' if abs(x + .5 - c) < k else 'b' for x in range(w)))
    return rows


def c_magmatic(name, w, h):
    """The heart: white-hot, black scabs floating on it."""
    f, g = field(name, w, h, 4.5), field(name + 'b', w, h, 7); return [['rock:1' if f(x, y) > .74 else 'glow:0' if f(x, y) > .66 else f'glow:{min(3, int(1.2 + 2.6 * g(x, y)))}' for x in range(w)] for y in range(h)]


RUBBLE = ((-34, -30, 11), (52, -38, 13), (-52, 16, 12), (70, 30, 10), (8, -52, 14), (16, 52, 13))      # x, z, half a side: lie underground, heave up in `rise`


def colossus():
    Art.skin = 'cinder'; m = Giant('colossus', (6, 12, 4)); m.id = m.base = 'colossus'; colossus_body(m); Art.skin = ''
    for i, (x, z, r) in enumerate(RUBBLE): b = m.bone(f'rubble{i + 1}', None, (x, -24, z), (0, 37 * i, 0)); m.rock(b, (x - r, -24 - r * .7 // 1, z - r), (x + r, -24 + r * .7 // 1, z + r), skip='d', hot=.5)
    LOOSE = ['hips', 'trunk', 'head', 'jaw', 'arm_r', 'fore_r', 'fist_r', 'arm_l', 'fore_l', 'leg_l', 'shin_l', 'foot_l', 'leg_r', 'shin_r', 'foot_r', *[f'pipe{i}' for i in range(1, 8)]]
    WR = (64, 45, 7); BACK = (.35, .1, 1.)      # the right wrist at rest; where its elbow points
    S = lambda x, y=None, z=None: {'scale': (x, x if y is None else y, x if z is None else z)}
    def light(p, seam=1., heart=1., eyes=1., glow=1., jaw=0., ribs=0.):
        p['seam'] = S(seam, 1, 1); p['heart'] = S(heart); p['eyes'] = S(1, max(OFF, eyes), 1); p['jaw'] = p.get('jaw', {}) if jaw is None else {'rot': (-jaw, 0, 0)}
        p['rib_l'], p['rib_r'] = {'rot': (0, 115 * ribs, 0)}, {'rot': (0, -115 * ribs, 0)}
        for i in range(7): k = max(OFF, glow(i) if callable(glow) else glow); p[f'glow{i + 1}'] = S(min(1.25, k))
        return p
    def arms(p, r=(0, 0, 0), fr=(0, 0, 0), l=(0, 0, 0), fl=(0, 0, 0)): p['arm_r'] = {'rot': r}; p['fore_r'] = {'rot': fr}; p['arm_l'] = {'rot': l}; p['fore_l'] = {'rot': fl}

    def idle(t):
        a = TAU * t / 5; b = math.sin(a); p = {'hips': {'pos': (0, -3 + .8 * b, 0)}, 'trunk': {'rot': (-2 + 1.4 * b, 0, 0)}, 'head': {'rot': (-2 - 1.5 * b, 7 * math.sin(a + 1), 0)}}
        light(p, 1 + .25 * max(0, b), 1 + .1 * math.sin(2 * a), .1 if 3.1 < t < 3.3 else 1, lambda i: .8 + .2 * math.sin(a * 2 - i * .8)); arms(p, (1.5 * b, 0, 1 + b), (3 + b, 0, 0), (2 - b, 0, -2 - b), (5, 0, 0)); m.feet(p); return p
    m.motion('idle', 5., idle, 50)

    W, duty, ROUND = 3.2, .62, 96.
    def walk(t):
        q = t / W; a = TAU * q; p = {}; f = []
        for ph in (q % 1, (q + .5) % 1):
            if ph < duty: k = ph / duty; f.append((0, 0, ROUND * duty * (k - .5), 9 * (1 - k / .12) if k < .12 else -16 * ease((k - .7) / .3)))
            else: k = (ph - duty) / (1 - duty); e = ease(k); f.append((0, 17 * math.sin(math.pi * k ** .85), ROUND * duty * (.5 - e), mix(-16., 9., ease(k * 1.3)) + 6 * math.sin(math.pi * k)))
        side = math.sin(a - .35); knock = sum(ring_out((t - W * h) % W, 0, 2.2, 2.6, 4.5) for h in (0, .5))      # +1: all its weight on the left foot
        p['hips'] = {'pos': (-7 * side, -10 + 1.5 * abs(side) - abs(knock), 0), 'rot': (0, -5 * math.cos(a - .2), 3.5 * side)}
        p['trunk'] = {'rot': (-5 + .6 * knock, 9 * math.cos(a - .5), -2.5 * side)}; p['head'] = {'rot': (3 - knock, -5 * math.cos(a - .5), -side)}
        light(p, 1.1, 1 + .1 * math.sin(2 * a), 1, lambda i: .8 + .2 * math.sin(2 * a - i * .8), 1.5 + 1.5 * abs(knock)); sw = math.cos(a - .5)
        arms(p, (17 * sw, 0, 3 - 2 * side), (7 + 6 * math.cos(a - 1.2), 0, 0), (-22 * sw, 0, -3 - 2 * side), (12 - 8 * math.cos(a - 1.1), 0, 0)); m.feet(p, *f); return p
    m.motion('walk', W, walk, 64, stride=round(ROUND / duty * duty, 1))

    L = 2.8
    def stomp(t):
        h = 1.5; up = track(t, (0, 0), (.3, 0), (1.1, 48), (1.34, 50), (h, 0, fall), (2.05, 0), (2.4, 7), (L, 0)); z = track(t, (0, 0), (.3, 0), (1.1, -30), (h, -24, line), (2.05, -24), (L, 0)); w = track(t, (0, 0), (.45, 1), (1.34, 1), (h, .1, fall), (2., .25), (2.35, .6), (L, 0))
        p = {'hips': {'pos': (-13 * w, track(t, (0, -3), (.6, -7), (1.2, -3), (h, -15, fall), (1.9, -11), (L, -3)) + ring_out(t, h, 2.5, 5, 5), track(t, (0, 0), (1.2, 3), (h, -9, fall), (2, -8), (L, 0))), 'rot': (0, 0, 7 * w)}}
        p['trunk'] = {'rot': (track(t, (0, -2), (1.1, 12), (1.34, 13), (h, -20, fall), (1.95, -15), (L, -2)) + ring_out(t, h, 2.5, 5, 5), 0, -4 * w)}; p['head'] = {'rot': (track(t, (0, 0), (1.1, -14), (h, 4, fall), (L, 0)), 0, 0)}; o = track(t, (0, 0), (1.1, 1), (1.34, 1.1), (h, .2, fall), (L, 0))
        light(p, 1 + .5 * o, 1, 1, .9, 14 * track(t, (0, 0), (1.3, 0), (h, 1, fall), (2.1, .5), (L, 0))); arms(p, (-14 * o, 0, 2 + 24 * o), (10 + 14 * o, 0, 0), (-16 * o, 0, -2 - 38 * o), (5 + 30 * o, 0, 0)); m.feet(p, (0, 0, 0, 0), (0, up, z, track(t, (0, 0), (.6, -14), (1.1, 12), (1.36, 14), (h, 0, fall), (L, 0)))); return p
    m.motion('stomp', L, stomp, 70, loop=False, hit=1.5)

    def sweep(t):
        L = 3.2; az = track(t, (0, 35), (.9, 128), (1.4, 136), (1.7, 92, fall), (2.1, -62, line), (2.35, -92, rise), (2.6, -92), (L, 35)); R = track(t, (0, 62), (.9, 96), (1.4, 96), (1.7, 130), (2.1, 130), (2.45, 104), (L, 62)); y = track(t, (0, 46), (.9, 74), (1.4, 80), (1.68, 47, fall), (2.1, 46), (2.45, 52), (L, 46))
        yaw = track(t, (0, 0), (.9, -48), (1.4, -54), (1.7, -18, fall), (2.1, 66, line), (2.4, 74, rise), (2.55, 72), (L, 0)); low = track(t, (0, 0), (.9, .5), (1.4, .55), (1.72, 1, fall), (2.3, 1), (L, 0)); on = min(ease(t / .5), ease((L - t) / .5))
        p = {'hips': {'pos': (track(t, (0, 0), (1.4, 7), (2.1, -6), (L, 0)), -3 - 15 * low, -6 * low), 'rot': (0, .3 * yaw, 0)}, 'trunk': {'rot': (-2 - 36 * low, .7 * yaw, 0)}, 'head': {'rot': (26 * low, clamp(-.45 * yaw, -40, 40), 0)}}
        light(p, 1 + .6 * low, 1, 1, .9, 16 * track(t, (0, 0), (1.5, 0), (1.75, 1), (2.3, .8), (L, 0))); arms(p, (0, 0, 0), (0, 0, 0), (track(t, (0, 0), (1.4, 30), (2.1, -34), (L, 0)), 0, -2 - 30 * low), (5 + 30 * low, 0, 0))
        m.feet(p, (-4 * low, 0, track(t, (0, 0), (.9, -16), (2.6, -16), (L, 0)), 0), (4 * low, 0, track(t, (0, 0), (.9, 16), (2.6, 16), (L, 0)), 0))
        aim = (8 + R * math.sin(math.radians(az)), y, 8 - R * math.cos(math.radians(az))); q = {k: dict(v) for k, v in p.items()}; m.limb(q, 'arm_r', aim, (.3, 1., .3), None)
        for k in ('arm_r', 'fore_r', 'fist_r'): a0 = p.get(k, {}).get('rot', (0, 0, 0)); p[k] = {'rot': q[k]['rot'] if on >= 1 else mix(tuple(a0), tuple(q[k]['rot']), on), 'pos': mul(q[k]['pos'], on)}
        return p
    m.motion('sweep', 3.2, sweep, 80, loop=False, hit=1.7, hit_end=2.1)

    def prop(p, k, at, turn=(0, 0, 0)):
        """Plants the long arm's fist: wrist over `at`, k = 0..1 how far it has got from where the pose has it."""
        o = {n: dict(p.get(n, {'rot': (0, 0, 0)})) for n in ('arm_r', 'fore_r', 'fist_r')}; m.limb(p, 'arm_r', at, BACK, turn)
        if k < 1:
            for n, v in o.items(): p[n] = {'rot': mix(tuple(v.get('rot', (0, 0, 0))), tuple(p[n]['rot']), k), 'pos': mul(p[n]['pos'], k)}

    def rain(t):
        L = 5.; k = track(t, (0, 0), (.55, 1, fall), (3.5, 1), (4.7, 0), (L, 0)); off = 1.6; kick = ring_out(t, off, 5, 3.2, 4)
        p = {'hips': {'pos': (0, -3 - 17 * k - .5 * abs(kick), 4 * k)}, 'trunk': {'rot': (-2 - 44 * k + .5 * kick, 8 * k, 0)}, 'head': {'rot': (26 * k, -6 * k, 0)}}; light(p, 1 + .5 * k, 1, 1, 1., 6 * k); arms(p, (0, 0, 1), (4, 0, 0), (34 * k, 0, -2 - 20 * k), (5 + 20 * k, 0, 0)); m.feet(p, (-3 * k, 0, -10 * k, 0), (3 * k, 0, 12 * k, 0))
        if k > 0: prop(p, ease(k * 1.15), (74, 30.5, -62))
        M, _ = m.world(p, 'trunk'); up = mv(tr(M), (0, 1, 0))
        for i in range(7):
            j = (0, 6, 1, 5, 2, 4, 3)[i]; a = ease((t - .5 - .13 * j) / .22); b = f'pipe{i + 1}'; lean = m.at[b].rot[2]; shake = .5 * math.sin(t * 90 + i) * a * (t < off)
            if t < off: p[b] = {'pos': add((0, 15 * a, 0), (shake, 0, shake)), 'rot': (38 * k * a, 0, -.45 * lean * a)}; p[f'glow{i + 1}'] = S(.7 + .5 * a)
            elif t < 1.86: q = (t - off) / .26; p[b] = {'pos': add((0, 15, 0), mul(up, 330 * q)), 'rot': (38 * k, 0, -.45 * lean), 'scale': (1, 1, 1) if t < 1.8 else (OFF,) * 3}; p[f'glow{i + 1}'] = S(1.2)
            else: n = max(OFF, ease((t - 3.6 - .09 * j) / .65)); p[b] = {'scale': (n, n, n)}; p[f'glow{i + 1}'] = S(max(OFF, ease((t - 4.3 - .06 * j) / .3)))
        return p
    m.motion('rain', 5., rain, 125, loop=False, hit=1.6)

    def roar(t):
        L = 4.; r = track(t, (0, 0), (1.5, 1), (1.9, 1.08), (2.05, 0, fall), (L, 0)); o = track(t, (0, 0), (1.95, 0), (2.06, 1, fall), (3.35, 1), (3.7, 0), (L, 0)); s = o * .9
        p = {'hips': {'pos': (s * math.sin(t * 61), -3 - 4 * r - 7 * o, 3 * r - 5 * o)}, 'trunk': {'rot': (-2 + 15 * r - 13 * o + s * math.sin(t * 71), s * math.sin(t * 53), 0)}, 'head': {'rot': (9 * r + 14 * o + 1.5 * s * math.sin(t * 83), 0, 1.5 * s * math.sin(t * 67))}}
        light(p, 1 + .2 * r + 1.1 * o + .15 * s * math.sin(t * 40), 1 + .25 * o, 1, lambda i: max(.35 * (1 - ease(t / .3)) if t < .3 else OFF, track(t, (0, 0), (.3 + .25 * i, 0), (.4 + .25 * i, 1.2), (3.3, 1.2), (L, .9))), 36 * o + 2 * s * math.sin(t * 59))
        arms(p, (-20 * r + 12 * o, 0, 2 + 16 * r + 26 * o), (10 + 16 * r, 0, 0), (-26 * r + 10 * o, 0, -2 - 22 * r - 36 * o), (5 + 26 * r, 0, 0)); m.feet(p, (-4 * o, 0, 0, 0), (4 * o, 0, 0, 0))
        for i in range(7): p[f'pipe{i + 1}'] = {'pos': (0, 2.2 * o * (.5 + .5 * math.sin(t * 47 + i * 1.7)), 0)}
        return p
    m.motion('roar', 4., roar, 112, loop=False, hit=2., hit_end=3.4)

    KNEEL = (0, 0, 31, -62)      # a foot behind a knee that lies on the ground
    def kneel(p, l, r):      # l, r: 0 stands, 1 that knee is down; each with the pose of its foot
        f = [tuple(mix(0., float(c), ease(k)) for c in q) for k, q in (l, r)]; m.feet(p, *f, pole=(0, -.5 * max(l[0] if l[1] is KNEEL else 0, r[0] if r[1] is KNEEL else 0), -1))

    def stagger(t):
        L = 4.; k = track(t, (0, 0), (.5, 1, fall), (3.3, 1), (L, 0)); w = track(t, (0, 0), (.5, 0), (.6, 1, fall), (3.4, 1), (3.62, 0), (L, 0)); b = math.sin(TAU * t * 1.3); kn = ring_out(t, .5, 3, 4, 4.5)
        p = {'hips': {'pos': (4 * k, -3 - 20 * k + .6 * b * w - .5 * abs(kn), 3 * k), 'rot': (0, -8 * k, -5 * k)}, 'trunk': {'rot': (-2 - 15 * k + 1.5 * b * w + kn, 4 * k, 3 * k)}, 'head': {'rot': (-20 * k - 3 * b * w, 8 * k, -6 * k)}}
        light(p, 1 + 1.5 * w, 1 + w * (.22 + .12 * math.sin(TAU * t * 2)), 1 - .6 * w, 1 - .75 * w, 12 * w, w); arms(p, (0, 0, 1), (4, 0, 0), (-10 * k, 0, -2 - 16 * k), (5 + 14 * k, 0, 0)); kneel(p, (k, (-3, 0, -20, 0)), (k, KNEEL)); prop(p, ease(k), (80, 30.5, -40)) if k > 0 else None; return p
    m.motion('stagger', 4., stagger, 100, loop=False)

    def climb(t):      # `rise`: the hill it lies under swells, a shoulder breaks out, the long arm plants its fist and pushes the rest up
        h = track(t, (0, -214), (1.3, -150), (1.9, -126), (2.5, -122), (3.1, -96), (4., -26), (4.5, -3, rise)); out = track(t, (0, 1), (2.6, 1), (4.3, 0)); hit = ring_out(t, 2.5, 3, 3.5, 4); stand = ring_out(t, 4.5, 1.6, 3, 4); sh = .7 * math.sin(t * 55) * (t < 2.4 or 2.6 < t < 4) * clamp(t * 3)
        p = {'hips': {'pos': (-8 * out + sh, h - abs(stand), 10 * out), 'rot': (0, 0, 8 * out)}, 'trunk': {'rot': (-2 - 30 * out + hit + stand, -10 * out, 9 * out)}, 'head': {'rot': (track(t, (0, -18), (3.4, -18), (4.4, 2), (4.8, 10), (5.3, 0)), 0, 0)}}
        light(p, 1, 1, ease((t - 4.68) / .14), lambda i: ease((t - 4.9 - .13 * i) / .12)); arms(p, (0, 0, 1), (4, 0, 0), (track(t, (0, 0), (2.7, 0), (3.2, 40), (4.2, 10), (4.6, 0)), 0, track(t, (0, -2), (2.5, -2), (3.1, -64), (3.8, -40), (4.5, -2))), (5, 0, 0)); y = min(0., h + 14); m.feet(p, (0, y, 0, 0), (0, y, 0, 0))
        r = track(t, (0, 0), (1.5, 0), (1.95, 1), (4., 1), (4.5, 0))
        if r > 0: at = track(t, (1.5, (76., -60., 0.)), (2.05, (100., 62., 4.)), (2.25, (106., 74., 0.)), (2.5, (98., 30.5, -34.), fall), (4., (98., 30.5, -34.)), (4.25, (84., 44., -20.)), (4.5, (66., 42., 5.))); prop(p, ease(r), at)
        for i in range(6): a = track(t, (0, 0), (.15 + .12 * i, 0), (.7 + .14 * i, 1, rise), (4., 1), (5.6, 0)); p[f'rubble{i + 1}'] = {'pos': (0, (26 + 4 * (i % 3)) * a, 0), 'rot': (14 * a * (-1) ** i, 0, 9 * a)}
        return p
    m.motion('rise', 6., climb, 120, loop=False, hit=2.5)

    still = idle(0); ps = {n: .05 + .018 * i for i, n in enumerate(reversed(LOOSE))}; order = {n: ps[n] for n in LOOSE}; order.update(hips=.34, trunk=.3, leg_l=.4, leg_r=.42)
    def sunk(t):
        q = {k: dict(v) for k, v in still.items()}; d = 1 - ease(t / .5); light(q, 1, 1, d, d); return m.crumble(q, order, t, 16, True, 460., 'sink') if t > 0 else q
    m.motion('sink', 2., sunk, 50, loop=False)
    def gather(t):
        q = sunk(2 * clamp(1 - t / 2.45)) if t < 2.45 else {k: dict(v) for k, v in still.items()}; e = ease((t - 2.5) / .12); light(q, 1, 1, e, lambda i: ease((t - 2.5 - .055 * i) / .1)); return q
    m.motion('gather', 3., gather, 75, loop=False)

    def dying(t):
        k = track(t, (0, 0), (1.3, 0), (2., 1, fall)); f = track(t, (2.5, 0), (3.6, 1, fall)); look = track(t, (0, 0), (.9, 1), (2.6, 1), (3.3, 0)); b = math.sin(t * 9) * (1 - f); kn = ring_out(t, 2., 3, 4, 4)
        p = {'hips': {'pos': (-2 * k, -3 - 21 * k - 6 * f - .5 * abs(kn), 2 * k - 10 * f), 'rot': (-34 * f, 0, 3 * k * (1 - f))}, 'trunk': {'rot': (-2 - 9 * look - 48 * f + 1.2 * b * (t > .3) + kn, 9 * look, 0)}, 'head': {'rot': (-26 * look + 40 * f, 0, 0)}}
        light(p, 1 + 1.5 * look * (1 - .5 * f) + .2 * b, 1 + .25 * look + .08 * b, 1 - .7 * ease((t - .6) / 2), lambda i: 1 - ease((t - .1 - .11 * i) / .15), 10 * look, look); arms(p, (track(t, (0, 0), (2., 10), (3.5, 62)), 0, 4 + 10 * f), (10 + 8 * look, 0, 0), (track(t, (0, 0), (1., 34), (2.6, 38), (3.5, 66)), 0, -2 + 22 * look - 26 * f), (5 + 52 * look, 0, 20 * look)); kneel(p, (k, KNEEL), (k, KNEEL)); a = ease((t - 2.5) / .7)
        if a > 0: prop(p, a, (84, 30.5, mix(-60., -128., f)))
        return p
    apart = {n: .02 * i for i, n in enumerate(LOOSE)}
    def death(t):
        if t <= 3.6: p = dying(t)
        else:
            p = m.crumble(dying(3.6), apart, t - 3.6, 34, False, 300., 'apart'); d = lambda a, b: max(OFF, 1 - ease((t - a) / (b - a))); light(p, 1, 1, 0, 0., None, .25)
            p['seam'] = S(d(4.6, 6.), d(4.6, 6.)); p['heart'] = S(1.1 * d(5.6, 6.5) * (1 + .1 * math.sin(t * 8)))
        for i, n in enumerate([b.name for b in m.bones if b.name.startswith(('lit_', 'crack'))]): p[n] = S(1 if t < 4.4 + (i * 7 % 20) * .095 else OFF)
        for i in range(6): a = ease((t - 3.55 - .05 * i) / .5); p[f'rubble{i + 1}'] = {'pos': (0, (25 + 3 * (i % 3)) * a, 0), 'rot': (14 * a * (-1) ** i, 0, 9 * a)}
        return p
    m.motion('death', 7., death, 140, loop=False)
    m.save(block_model=False); distant(m)
    c = Giant('colossus_shard', (1, 2, 1)); b = c.bone('shard', None, (8, 8, 8)); px = lambda f, w, h: pipes(f'shard{f}{w}', w, h, 0., (4,))      # one of its pipes, tip down, alight
    for a, d, hot in (((2, 4, 2), (14, 24, 14), 0), ((3, -2, 3), (13, 4, 13), 5), ((5, -8, 5), (11, -2, 11), 9)):
        for f in FACES:
            if f == 'up' and hot: continue
            _, _, (w, h) = _face(f, a, d); g = px(f, w, h) if f not in ('up', 'down') else organ_mouth(w) if f == 'up' else c_magmatic('shard foot', w, h)
            if hot and f != 'down': r = rng(f'tip{f}{h}'); g = [[f'glow:{min(3, max(0, int((y + hot - 3) / 3 + r.random())))}' if y + r.uniform(-1.5, 1.5) > 7 - hot and (x + y) % 9 else 'rock:1' for x in range(w)] for y in range(h)]
            c._paint(b, f, tuple(map(float, a)), tuple(map(float, d)), g)
    for i, (x, z) in enumerate(((2, 2), (14, 14), (14, 2))): f = c.bone(f'flame{i + 1}', b, (x, 4, z)); k = FLAME; c.card(f, k, (x - 3.5, 0, z - .05), 'z', .1, g=1); c.card(f, k, (x - .05, 0, z - 3.5), 'x', .1, g=1)
    c.bone('smoke1', b, (8, 24, 8)); c.motion('idle', 2., lambda t: {'shard': {'rot': (0, 180 * t, 0)}}, 8); c.save(block_model=False)


def distant(m, least=230, much=90, drop=('rubble', 'smoke', 'at_', 'flame')):
    """`<id>_far`: the same bones and anims with only the big faces (least: px of area; much: for lava)."""
    f = type(m)(m.id + '_far', m.size); f.sheets = m.sheets
    def area(q): v = q['v']; a, b, c = v[0:3], v[5:8], v[15:18]; return math.dist(a, b) * math.dist(a, c)
    for b in m.bones:
        if b.name.startswith(drop): continue
        keep = lambda q: q['n'][1] >= 0 and not (b.name == 'head' and q['g'] and area(q) > 200) and (b.name.startswith(('eyes', 'seam', 'crack')) or q['n'][2] < 0 and b.name.startswith(('glow', 'rib', 'heart')) and area(q) > 24 or area(q) > (much if q['g'] else least))
        quads = [q for q in b.quads if keep(q)]
        if quads or not b.name.startswith('lit_'): f.bone(b.name, b.parent, b.pivot, b.rot).quads += quads
    have = {b.name for b in f.bones}
    for k, a in m.anims.items(): f.anims[k] = {**a, 'channels': [c for c in a['channels'] if c['bone'] in have]}
    f.save(block_model=False)


# ------------------------------------------------------------------ the Mother Seam
def heartstone(name, w, h):
    """The Seam Heart: turquoise, white-hot in the middle, chips of black rock still on it."""
    f, g = field(name, w, h, 2.6), field(name + 'b', w, h, 3.5); d = lambda x, y: math.hypot((x + .5) / w - .5, (y + .5) / h - .5) * 1.7
    return [['rock:1' if f(x, y) > .8 and d(x, y) > .62 else f'teal:{max(1, min(4, int(4.3 - 2.2 * d(x, y) - 1.3 * g(x, y) + .6 * (x + y < (w + h) * .4))))}' for x in range(w)] for y in range(h)]


def knot(m, b, c, r):
    """The Seam Heart as a shape: four boxes through one another, r px from its middle to its farthest side."""
    for i, k in enumerate(((.8, .6, .7), (.6, .9, .6), (1, .4, .5), (.5, .5, .9))):
        d = tuple(max(1., round(r * q)) + .07 * i for q in k); lo, hi = sub(c, d), add(c, d)
        for f in FACES: _, _, (w, h) = _face(f, lo, hi); m._paint(b, f, lo, hi, heartstone(f'heart {i} {f}', round(w), round(h)), 1)
    for i, (x, y, z, w, l) in enumerate(((-.35, .8, -.2, .36, .65), (.3, .85, .25, .3, .4), (-.95, .1, .2, .3, .35), (.95, .25, -.25, .3, .45), (.1, -.2, -.9, .32, .4))):      # crystals that stand out of it
        d = (w, l, w) if y > .5 else (l, w, w) if abs(x) > .9 else (w, w, l); d = tuple(max(1., round(r * q)) for q in d); lo = tuple(round(c_ + r * q - e / 2 * (1 if q > 0 else 1)) * 1. for c_, q, e in zip(c, (x, y, z), d)); hi = add(lo, d)
        for f in FACES: _, _, (w_, h) = _face(f, lo, hi); m._paint(b, f, lo, hi, shard_(round(w_), round(h), i), 1)


def seam_heart():
    """The Seam Heart lying there, torn out: it still beats."""
    m = Giant('seam_heart', (1, 1, 1)); m.skinof = lambda b: b; b = m.bone('crust', None, (8, 0, 8)); fl = lambda *c: tuple(map(float, c))
    for a, c in (((3, 0, 4), (13, 3, 13)), ((2, 0, 6), (5, 5, 11)), ((11, 0, 5), (14, 6, 9)), ((6, 0, 11), (11, 7, 14))): m.rock(b, a, c, skip='d', hot=0., lump=6)      # the rock it came out of
    h = m.bone('heart', None, (8, 7, 8)); knot(m, h, (8., 7., 8.), 5); m.bone('at_heart', h, (8, 7, 8))
    def idle(t):
        b = sum(k * math.exp(-((t - a) / .07) ** 2) for a, k in ((.2, 1), (.5, .7))); k = 1 + .13 * b; return {'heart': {'scale': (k, k, k), 'rot': (0, 3 * math.sin(TAU * t / 1.6), 0)}}
    m.motion('idle', 1.6, idle, 40); m.save(block_model=False)


def dim(t, k): return [[f'{c[:-1]}{max(0, int(c[-1]) - k)}' for c in row] for row in t]


def shard_(w, h, v=0):
    """A turquoise crystal face: lit left edge, a slanting glint, dark foot."""
    return [[f"teal:{max(0, min(4, (3 if x == 0 else 1 if x == w - 1 else 2) + (1 if (x + y + v * 3) % 7 == 0 else 0) - (2 if y > h - 3 else 1 if y > h * .6 and (x + y) % 3 else 0) + (1 if y < 2 else 0)))}" for x in range(w)] for y in range(h)]


def river(name, w, h, start, reach, tone=1):
    """Thin turquoise veins that run outward from `start` (x, y on the sheet), kept to rings between reach[0] and reach[1] (px from it)."""
    r = rng('river ' + name); out = {}
    for k in range(7):
        x, y = start; a = TAU * (k + r.uniform(-.3, .3)) / 7; bend = 0
        for step in range(int(w + h)):
            d = math.dist((x, y), start); bend -= 1
            if bend < 0: turn = r.uniform(-.9, .9); bend = r.randint(3, 7)
            if 0 <= x < w and 0 <= y < h and reach[0] <= d < reach[1]: out[int(x), int(y)] = tone if (step + k) % 5 else max(0, tone - 1)
            x += math.cos(a + turn); y += math.sin(a + turn) * .8
    return [[f'teal:{out[x, y]}' if (x, y) in out else None for x in range(w)] for y in range(h)]


def mother_seam():
    """A stone egg as large as a house, split open: two great shells of basalt and blackstone, crystal teeth inside, and between them the Seam Heart."""
    Art.skin = 'cinder'; m = Giant('mother_seam', (5, 5, 5)); m.id = m.base = 'mother_seam'; Art.skin = ''
    root = m.bone('root', baked=True); mound = m.bone('mound'); m.skinof = lambda b: mound if b is root else b; fl = lambda *c: tuple(map(float, c))
    def plain(b, a, c, paint, skip='', g=0):
        for f in FACES:
            if f[0] not in skip: _, _, (w, h) = _face(f, a, c); m._paint(b, f, fl(*a), fl(*c), paint(f, round(w), round(h)), g)
    m.rock(root, (-16, 0, -12), (32, 14, 32), skip='d', hot=.3); m.rock(root, (-8, 0, -16), (24, 7, -12), skip='ds', hot=.5)
    m.rock(mound, (-32, 0, -8), (-16, 24, 40), skip='de'); m.rock(mound, (32, 0, -12), (48, 20, 36), skip='dw'); m.rock(mound, (-22, 0, 32), (38, 30, 45), skip='dn'); m.rock(mound, (-26, 0, -27), (-7, 11, -8), skip='d', hot=.4); m.rock(mound, (22, 0, -30), (43, 8, -12), skip='d', hot=.4)
    m.rock(mound, (-3, 0, -32), (17, 4, -16), 'pipes', skip='d', hot=.2); m.rock(mound, (1, 0, -24), (15, 6, -12), 'pipes', skip='d', hot=0.)      # steps up to it
    for x, z, w, h, mat in ((-29, 34, 11, 52, 0), (-20, 40, 9, 68, 0), (-10, 38, 10, 78, 0), (1, 40, 11, 66, 0), (13, 39, 9, 80, 0), (23, 40, 10, 61, 0), (33, 35, 11, 46, 0), (-31, 20, 9, 38, 0), (38, 21, 9, 33, 0), (-32, -14, 8, 17, 0), (40, -18, 8, 14, 0)): m.rock(mound, (x, 0, z + (h % 3) * .4), (x + w, h, z + (h % 3) * .4 + min(w, 47 - z)), 'pipes', skip='d', hot=.35)      # an organ of basalt at its back
    for s, n in ((-1, 'l'), (1, 'r')):      # the shells: fat below, broken off above, each with teeth of crystal along its edge
        X = lambda a, b: sorted((8 + s * a, 8 + s * b)); inner, outer = ('e', 'w') if s < 0 else ('w', 'e'); lip = m.bone(f'lip_{n}', None, (8 + 30 * s, 13, 10))
        for a, b, y0, y1, z0, z1, mat in ((13, 38, 13, 36, -13, 34, 'cliff'), (11, 35, 36, 54, -10, 31, 'cliff'), (9, 29, 54, 69, -5, 25, 'cliff')): x0, x1 = X(a, b); m.rock(lip, (x0, y0, z0), (x1, y1, z1), mat, skip='d', hot=.25)
        for a, b, y0, y1, z0, z1 in ((15, 23, 13, 46, -18, -11), (24, 32, 13, 31, -17, -11), (12, 20, 50, 79 if s < 0 else 73, -2, 8), (20, 28, 50, 66, -7, 2), (18, 26, 50, 75, 12, 21)): x0, x1 = X(a, b); m.rock(lip, (x0, y0, z0), (x1, y1, z1), 'pipes', skip='d', hot=0.)
        for i, (y, z, k, l, at) in enumerate(((15, -11, 4, 6, 13), (21, -9, 3, 4, 13), (47, -8, 4, 5, 11), (53, -3, 5, 6, 9), (61, 0, 4, 5, 9), (24, 16, 5, 7, 13), (36, 18, 4, 6, 11), (46, 15, 5, 7, 11))):      # teeth: they fit into the gaps of the other side
            y += 3 * (s > 0); x0, x1 = X(at - l + 2, at + 1); plain(lip, (x0, y, z), (x1, y + k, z + k), lambda f, w, h: dim(shard_(w, h, i), i % 2), skip=outer[0], g=1); x0, x1 = X(at - l, at - l + 2); plain(lip, (x0, y + 1, z + 1), (x1, y + k - 1, z + k - 1), lambda f, w, h: shard_(w, h, i + 1), skip=outer[0], g=1)
        b = m.bone(f'vein_{n}', lip, lip.pivot)
        x0, x1 = X(13, 38); m._paint(b, 'north', fl(x0, 13, -13.25), fl(x1, 36, -13.2), river(f'lip {n}', 25, 23, (25 if s > 0 else 0, 8), (0, 60)), 1); x0, x1 = X(11, 35); m._paint(b, 'north', fl(x0, 36, -10.25), fl(x1, 54, -10.2), river(f'lip2 {n}', 24, 18, (24 if s > 0 else 0, 20), (0, 60)), 1)
    den = m.bone('den'); m._paint(den, 'north', fl(-6, 14, 28.), fl(22, 62, 28.1), [[f'void:{1 if (x * 5 + y * 3) % 11 else 2}' for x in range(28)] for y in range(48)]); m._paint(den, 'up', fl(-4, 14., -12), fl(20, 14.1, 28), [[f'rock:{1 + (x + y) % 2}' if (x - 12) ** 2 + (y - 18) ** 2 > 90 + 40 * math.sin(x * .9) else f"teal:{2 if (x - 12) ** 2 + (y - 18) ** 2 < 40 else 1}" for x in range(24)] for y in range(40)])
    H = m.bone('heart', None, (8, 34, 5))
    knot(m, H, (8, 34, 5), 10)
    ties = m.bone('ties')      # one crystal from below and one from above hold it
    for i, (r, y0, y1) in enumerate(((5, 14, 18), (4, 18, 23), (3, 23, 27), (2, 41, 46), (3, 46, 52), (4, 52, 60))): plain(ties, (8 - r, y0, 7 - r), (8 + r, y1, 7 + r), lambda f, w_, h: dim(shard_(w_, h, i), 1), skip='d' if i < 3 else 'u', g=1)
    veins = m.bone('veins')
    for i, (f, a, c, start) in enumerate((('north', (-16, 0, -12.25), (32, 14, -12.2), (24, 2)), ('up', (-16, 14.2, -12), (32, 14.25, 32), (24, 20)), ('north', (-26, 0, -27.25), (-7, 11, -27.2), (0, 0)), ('north', (22, 0, -30.25), (43, 8, -30.2), (21, 0)), ('west', (-32.25, 0, -8), (-32.2, 24, 40), (16, 4)), ('east', (48.2, 0, -12), (48.25, 20, 36), (32, 4)))): _, _, (w, h) = _face(f, a, c); m._paint(veins, f, fl(*a), fl(*c), river(f'mound {i}', round(w), round(h), start, (0, 70)), 1)
    for k, (lo, hi) in enumerate(((0, 13), (13, 27), (27, 46))):      # the beat running outward: three rings, lit one after the other
        b = m.bone(f'pulse{k + 1}')
        for i, (f, a, c, start) in enumerate((('north', (-16, 0, -12.4 - .05 * k), (32, 14, -12.3), (24, 2)), ('north', (-26, 0, -27.4 - .05 * k), (-7, 11, -27.3), (0, 0)), ('north', (22, 0, -30.4 - .05 * k), (43, 8, -30.3), (21, 0)))):
            _, _, (w, h) = _face(f, a, c); px = river(f'mound {(0, 2, 3)[i]}', round(w), round(h), start, (lo, hi), 4)
            if any(map(any, px)): m._paint(b, f, fl(*a), fl(*c), px, 1)
    for i, (x, y, z, r) in enumerate(((-25, 24, 14, 6), (42, 20, 4, 5), (30, 30, 39, 5))):      # young nests on its back, something awake in each
        m.rock(mound, (x - r, y, z - r), (x + r, y + r * 1.5 // 1, z + r), skip='d', hot=.6, lump=7); m._paint(mound, 'north', fl(x - r + 2, y + 2, z - r - .1), fl(x + r - 2, y + 6, z - r), [['void:0'] * (2 * r - 4)] * 4); m.eyes(m.bone(f'eyes{i + 1}', None, (x, y + 4, z - r - .1)), z - r - .15, y + 3, (x - 3, x + 1), ('##', '##'))
    for i, (at, lean) in enumerate((((-22, 22, 34), (-14, 0, 24)), ((40, 18, 30), (-18, 0, -26)), ((-20, 10, -18), (20, 0, 22)), ((36, 7, -22), (24, 0, -18)))): m.spike(f'crystal{i + 1}', at, lean, ((6, 10), (4, 6), (2, 3)))
    m.bone('at_heart', None, (8, 34, 5)); m.bone('smoke1', None, (8, 74, 40)); m.bone('smoke2', None, (-20, 60, 42))

    L, EY = 4., ['eyes1', 'eyes2', 'eyes3']; beat = lambda t: sum(k * math.exp(-((t - a) / .09) ** 2) for a, k in ((.45, 1), (.95, .75)))
    def lips(p, shut, t=0.):
        for n, s in (('lip_l', -1), ('lip_r', 1)): p[n] = {'rot': (0, 0, s * (-1.5 + 4.5 * shut) + s * .6 * t), 'pos': (-s * 9.5 * shut, 0, 0)}
        return p
    def idle(t):
        b = beat(t); p = lips({}, 0, b); k = 1 + .16 * b; p['heart'] = {'scale': (k, k, k), 'rot': (0, 4 * math.sin(TAU * t / L), 0)}; p['ties'] = {'scale': (1, 1 + .03 * b, 1)}
        for i in range(3): on = any(a + .16 * i < t < a + .16 * i + .3 for a in (.42, .92)); p[f'pulse{i + 1}'] = {'scale': ((1,) * 3 if on else (OFF,) * 3)}
        for i, n in enumerate(EY): p[n] = {'scale': (1, .1 if 1.9 + .5 * i < t < 2.05 + .5 * i else 1, 1)}
        for i in range(4): k = 1 + .05 * beat((t - .1 * i) % L); p[f'crystal{i + 1}'] = {'scale': (k, k, k)}
        return p
    m.motion('idle', L, idle, 80); dark = {f'pulse{i}': {'scale': (OFF,) * 3} for i in (1, 2, 3)}
    def hurt(t):
        p = lips(dict(dark), 0, 0); k = track(t, (0, 1), (.07, .72, rise), (.24, 1.12), (.6, 1)); p['heart'] = {'scale': (k, k, k), 'rot': (ring_out(t, 0, 9, 7, 6), 0, ring_out(t, .02, 9, 6, 6))}
        for n, s in (('lip_l', -1), ('lip_r', 1)): p[n]['rot'] = add(p[n]['rot'], (0, 0, ring_out(t, 0, 2.4, 7, 6)))
        for n in EY: p[n] = {'scale': (1, track(t, (0, 1), (.06, .1, rise), (.25, .1), (.5, 1)), 1)}
        return p
    m.motion('hurt', .6, hurt, 30, loop=False)
    def shut(t):
        k = track(t, (0, 0), (.25, -.08), (1.05, 1, fall), (1.18, .965), (1.3, 1)); p = lips(dict(dark), k); h = 1 - .55 * ease(t / 1.1); p['heart'] = {'scale': (h, h, h)}; p['ties'] = {'scale': (h, h, h)}; v = max(OFF, 1 - ease((t - .7) / .5)); p['veins'] = {'scale': (1, 1, 1) if v > .5 else (OFF,) * 3}
        for i, n in enumerate(EY): p[n] = {'scale': (1, max(.1, 1 - ease((t - .2 * i) / .12)), 1)}
        return p
    m.motion('shut', 1.5, shut, 45, loop=False); m.motion('open', 1.5, lambda t: shut(1.3 * (1 - ease(t / 1.4))), 45, loop=False)
    m.save(particle='cinder_rock'); write_json('blockstates/mother_seam.json', {'variants': {f'facing={d}': {'model': 'clamorworks:block/mother_seam', **({'y': y} if y else {})} for d, y in TURN}}); m.save_item()


def build():
    colossus(); mother_seam(); seam_heart(); BIG.write()
