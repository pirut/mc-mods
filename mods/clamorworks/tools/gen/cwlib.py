"""Shared helpers for the Clamorworks asset generator: palette, textures, and the model format in docs/SPEC.md section 3.

Each art module (machines.py, belts.py, skarn.py, ...) exposes build(); build_all.py runs them all.
Output must be deterministic: seed every random generator from a name with rng(name).
"""
import json, os, random, zlib
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.normpath(os.path.join(HERE, '../../common/src/main/resources/assets/clamorworks'))

PAL = {
    # The look (SPEC section 1). The older names below go once nothing uses them.
    'concrete': ['5f5e5a', '86847e', 'a8a59e', 'c9c6bf', 'dedbd4'], 'void': ['1a1a1a'], 'steel': ['232425', '36383a', '55585b'],
    'light': ['f4f6ff'], 'signal': ['2438e0'], 'paper': ['f2f1ed'], 'ink': ['111111'],
    'walnut': ['3b2a20', '5a3f2c', '7a5638'], 'brass': ['7d5a1e', 'b8892f', 'e0b954', 'f6dd8f'],
    'enamel': ['cfc3a4', 'e9dfc4', 'f7f1de'], 'teal': ['1f4f4c', '2f7a72', '56a89a', '8fd0bf'],
    'iron': ['2b2f33', '474e54', '6c757c', '9aa4ab'], 'leather': ['5b3420', '83502f'],
    'plum': ['2c2233', '493a57', '6e5a80'], 'lamp': ['ffb347', 'ffe2a0'], 'lilac': ['c9a6ff'],
}


def rgb(h, a=255):
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4)) + (a,)


def rng(name):
    return random.Random(zlib.crc32(name.encode()))


def write_json(rel, obj, compact=False):
    path = os.path.join(ASSETS, rel)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, 'w') as f:
        if compact: json.dump(obj, f, separators=(',', ':'))
        else: json.dump(obj, f, indent=2)
        f.write('\n')


def save_tex(name, img, kind='block', mcmeta=None):
    path = os.path.join(ASSETS, 'textures', kind, name + '.png')
    os.makedirs(os.path.dirname(path), exist_ok=True)
    img.save(path)
    if mcmeta is not None:
        with open(path + '.mcmeta', 'w') as f: json.dump(mcmeta, f); f.write('\n')


# face -> (normal, corner builder). Corners are counter-clockwise seen from outside, first corner = texture (u0, v1) bottom-left.
def _face(face, a, b):
    x0, y0, z0 = a; x1, y1, z1 = b
    return {
        'north': ((0, 0, -1), [(x1, y0, z0), (x0, y0, z0), (x0, y1, z0), (x1, y1, z0)], (x1 - x0, y1 - y0)),
        'south': ((0, 0, 1), [(x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1)], (x1 - x0, y1 - y0)),
        'west': ((-1, 0, 0), [(x0, y0, z0), (x0, y0, z1), (x0, y1, z1), (x0, y1, z0)], (z1 - z0, y1 - y0)),
        'east': ((1, 0, 0), [(x1, y0, z1), (x1, y0, z0), (x1, y1, z0), (x1, y1, z1)], (z1 - z0, y1 - y0)),
        'up': ((0, 1, 0), [(x0, y1, z1), (x1, y1, z1), (x1, y1, z0), (x0, y1, z0)], (x1 - x0, z1 - z0)),
        'down': ((0, -1, 0), [(x0, y0, z0), (x1, y0, z0), (x1, y0, z1), (x0, y0, z1)], (x1 - x0, z1 - z0)),
    }[face]


FACES = ('north', 'south', 'west', 'east', 'up', 'down')


class Bone:
    def __init__(self, name, parent, pivot, rot, baked):
        self.name, self.parent, self.pivot, self.rot, self.baked = name, parent, pivot, rot, baked
        self.quads, self.elements = [], []


class Model:
    """m = Model('bore', (3,3,3)); b = m.bone('root', baked=True); m.box(b, (x0,y0,z0), (x1,y1,z1), 'brass_plate')"""

    def __init__(self, id, size=(1, 1, 1)):
        self.id, self.size, self.bones, self.anims = id, size, [], {}

    def bone(self, name, parent=None, pivot=(8, 0, 8), rot=(0, 0, 0), baked=False):
        b = Bone(name, parent if parent is None or isinstance(parent, str) else parent.name, pivot, rot, baked)
        self.bones.append(b)
        return b

    def box(self, bone, a, b, tex, skip=(), glow=(), stretch=False):
        """Axis-aligned box. tex: a texture name, or {'up': .., 'side': .., 'down': .., 'north': .., 'all': ..}.
        skip: hidden faces. glow: faces drawn full-bright ('all' for every face). Faces over 16 px are tiled."""
        a, b = tuple(map(float, a)), tuple(map(float, b))
        a, b = tuple(min(p, q) for p, q in zip(a, b)), tuple(max(p, q) for p, q in zip(a, b))
        t = tex if isinstance(tex, dict) else {'all': tex}
        for f in FACES:
            if f in skip: continue
            name = t.get(f) or (t.get('side') if f not in ('up', 'down') else None) or t.get('all')
            if not name: continue
            g = 1 if ('all' in glow or f in glow) else 0
            n, c, (w, h) = _face(f, a, b)
            nu = 1 if stretch or w <= 16 else -int(-w // 16)
            nv = 1 if stretch or h <= 16 else -int(-h // 16)
            lerp = lambda p, q, k: tuple(pi + (qi - pi) * k for pi, qi in zip(p, q))
            for i in range(nu):
                for j in range(nv):
                    s0, s1 = (0, 1) if nu == 1 else (i * 16 / w, min(1, (i + 1) * 16 / w))
                    r0, r1 = (0, 1) if nv == 1 else (j * 16 / h, min(1, (j + 1) * 16 / h))
                    p = lambda s, r: lerp(lerp(c[0], c[1], s), lerp(c[3], c[2], s), r)
                    uw = 16 if stretch else min(16, (s1 - s0) * w)
                    vh = 16 if stretch else min(16, (r1 - r0) * h)
                    pts = [(p(s0, r0), 0, 16), (p(s1, r0), uw, 16), (p(s1, r1), uw, 16 - vh), (p(s0, r1), 0, 16 - vh)]
                    self._quad(bone, name, n, pts, g)
        bone.elements.append((a, b, t, tuple(skip), tuple(glow), stretch))

    def quad(self, bone, tex, pts, n=None, glow=0):
        """A free quad: pts = four ((x,y,z), u, v), counter-clockwise from outside. Only for bones that are not baked."""
        assert not bone.baked, 'baked bones take boxes only'
        if n is None:
            (ax, ay, az), (bx, by, bz), (cx, cy, cz) = pts[0][0], pts[1][0], pts[2][0]
            ux, uy, uz, vx, vy, vz = bx - ax, by - ay, bz - az, cx - ax, cy - ay, cz - az
            n = (uy * vz - uz * vy, uz * vx - ux * vz, ux * vy - uy * vx)
            l = sum(k * k for k in n) ** .5 or 1
            n = tuple(k / l for k in n)
        self._quad(bone, tex, n, pts, glow)

    def _quad(self, bone, tex, n, pts, g):
        r = lambda k: int(k) if float(k).is_integer() else round(float(k), 3)
        bone.quads.append({'t': tex, 'n': [r(k) for k in n], 'g': g,
                           'v': [r(k) for p, u, v in pts for k in (*p, u, v)]})

    def anim(self, name, length, channels, loop=True):
        """channels: [(bone, 'rot'|'pos'|'scale', [(t,x,y,z),...], 'linear'|'smooth'), ...]"""
        self.anims[name] = {'length': length, 'loop': loop, 'channels': [
            {'bone': b if isinstance(b, str) else b.name, 'prop': p, 'ease': e, 'keys': [list(k) for k in keys]}
            for b, p, keys, e in channels]}

    def save(self, block_model=True, particle=None):
        names = {b.name for b in self.bones}
        for b in self.bones: assert b.parent is None or b.parent in names, (self.id, b.name, b.parent)
        for a in self.anims.values():
            for c in a['channels']: assert c['bone'] in names, (self.id, c['bone'])
        write_json(f'cw_models/{self.id}.json', {'id': self.id, 'size': list(self.size), 'bones': [
            {'name': b.name, 'parent': b.parent, 'pivot': list(b.pivot), 'rot': list(b.rot), 'baked': b.baked, 'quads': b.quads}
            for b in self.bones], 'anims': self.anims}, compact=True)
        if block_model: self._save_block_model(particle)

    def _elements(self, bones):
        """Vanilla elements with the same UVs as the quads (big faces are split into tiles)."""
        out, texs = [], {}
        for bone in bones:
            for a, b, t, skip, glow, stretch in bone.elements:
                cuts = [[p] for p in a]
                for k in range(3):
                    while not stretch and b[k] - cuts[k][-1] > 16: cuts[k].append(cuts[k][-1] + 16)
                    cuts[k].append(b[k])
                X, Y, Z = cuts
                for i in range(len(X) - 1):
                    for j in range(len(Y) - 1):
                        for k in range(len(Z) - 1):
                            lo, hi, faces = (X[i], Y[j], Z[k]), (X[i + 1], Y[j + 1], Z[k + 1]), {}
                            edge = {'west': i == 0, 'east': i == len(X) - 2, 'down': j == 0, 'up': j == len(Y) - 2,
                                    'north': k == 0, 'south': k == len(Z) - 2}
                            for f in FACES:
                                if f in skip or not edge[f]: continue
                                name = t.get(f) or (t.get('side') if f not in ('up', 'down') else None) or t.get('all')
                                if not name: continue
                                _, _, (w, h) = _face(f, lo, hi)
                                uv = [0, 0, 16, 16] if stretch else [0, 16 - h, w, 16]
                                key = texs.setdefault(name, f't{len(texs)}')
                                faces[f] = {'uv': [round(q, 3) for q in uv], 'texture': '#' + key}
                            if faces:
                                e = {'from': list(lo), 'to': list(hi), 'faces': faces}
                                if glow: e['shade'] = False
                                out.append(e)
        return out, {v: f'clamorworks:block/{k}' for k, v in texs.items()}

    def _save_block_model(self, particle):
        baked = [b for b in self.bones if b.baked]
        els, texs = self._elements(baked)
        for e in els:
            assert min(e['from']) >= -16 and max(e['to']) <= 32, f'{self.id}: baked box outside -16..32: {e["from"]} {e["to"]}'
        p = particle or (next(iter(texs.values())).split('/')[-1] if texs else 'brass_plate')
        write_json(f'models/block/{self.id}.json', {'parent': 'block/block', 'ambientocclusion': False,
                   'textures': {'particle': f'clamorworks:block/{p}', **texs}, 'elements': els}, compact=True)

    def save_item(self, scale=None):
        """An item model from every bone's rest boxes (rotations dropped), shrunk to fit one block."""
        els, texs = self._elements(self.bones)
        big = max(self.size) * 16
        s = scale or 16 / big
        cx, cz = 8, 8
        for e in els:
            for key in ('from', 'to'):
                x, y, z = e[key]
                e[key] = [round(8 + (x - cx) * s, 3), round(y * s, 3), round(8 + (z - cz) * s, 3)]
        write_json(f'models/item/{self.id}.json', {'parent': 'block/block', 'textures': {
            'particle': next(iter(texs.values()), 'clamorworks:block/brass_plate'), **texs}, 'elements': els}, compact=True)
