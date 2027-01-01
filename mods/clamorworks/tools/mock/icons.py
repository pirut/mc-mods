"""16x16 pictures of blocks for the GUI mocks, drawn from their cw_models the way the game shows a block in a slot (from above, corner on).
The game draws these itself from the item models; this is only for the page."""
import math
from PIL import Image, ImageDraw


def _mul(a, b): return [[sum(a[i][k] * b[k][j] for k in range(4)) for j in range(4)] for i in range(4)]


def _bone(b):
    (rx, ry, rz), (px, py, pz) = [math.radians(v) for v in b['rot']], b['pivot']
    cx, sx, cy, sy, cz, sz = math.cos(rx), math.sin(rx), math.cos(ry), math.sin(ry), math.cos(rz), math.sin(rz)
    R = [[cz * cy, cz * sy * sx - sz * cx, cz * sy * cx + sz * sx, 0], [sz * cy, sz * sy * sx + cz * cx, sz * sy * cx - cz * sx, 0], [-sy, cy * sx, cy * cx, 0], [0, 0, 0, 1]]
    for r, p in zip(R, (px, py, pz)): r[3] = p - (r[0] * px + r[1] * py + r[2] * pz)
    return R


def icon(model, tex, size=16, over=8, flat=False):
    """tex(name) -> RGBA image. flat: from the side and tilted, for things that are held."""
    mats, faces, mean = {}, [], {}
    by = {b['name']: b for b in model['bones']}

    def mat(b):
        if b['name'] not in mats: mats[b['name']] = _mul(mat(by[b['parent']]), _bone(b)) if b['parent'] in by else _bone(b)
        return mats[b['name']]
    a, e = (math.radians(90), 0) if flat else (math.radians(225), math.radians(30))
    for b in model['bones']:
        M = mat(b)
        for q in b['quads']:
            v, pts, depth = q['v'], [], 0
            for k in range(0, 20, 5):
                x, y, z = [M[r][0] * v[k] + M[r][1] * v[k + 1] + M[r][2] * v[k + 2] + M[r][3] for r in range(3)]
                X, Z = (x - 8) * math.cos(a) + (z - 8) * math.sin(a), -(x - 8) * math.sin(a) + (z - 8) * math.cos(a)
                pts.append((X, -(y * math.cos(e) - Z * math.sin(e))) if not flat else (.8 * X + .6 * y, .6 * X - .8 * y)); depth += Z * math.cos(e) + y * math.sin(e)
            area = sum(pts[i][0] * pts[(i + 1) % 4][1] - pts[(i + 1) % 4][0] * pts[i][1] for i in range(4))
            if area >= 0: continue
            us, vs = v[3::5], v[4::5]; key = (q['t'], min(us), min(vs), max(us), max(vs))
            if key not in mean:
                im = tex(q['t']); px = list(im.crop((int(key[1]), int(key[2]), max(int(key[1]) + 1, math.ceil(key[3])), max(int(key[2]) + 1, math.ceil(key[4])))).get_flattened_data()) if im else []
                px = [p for p in px if p[3] > 90]; mean[key] = tuple(sum(p[i] for p in px) / len(px) for i in range(3)) if px else None
            if not mean[key]: continue
            n = [sum(M[r][c] * q['n'][c] for c in range(3)) for r in range(3)]
            shade = 1.1 if q['g'] else min(1, n[0] ** 2 * .6 + n[1] ** 2 * ((3 + n[1]) / 4) + n[2] ** 2 * .8)
            faces.append((depth, pts, tuple(min(255, int(c * shade)) for c in mean[key]) + (255,)))
    if not faces: return None
    xs, ys = [p[0] for f in faces for p in f[1]], [p[1] for f in faces for p in f[1]]
    S = size * over; k = S * .96 / max(max(xs) - min(xs), max(ys) - min(ys)); ox, oy = S / 2 - k * (min(xs) + max(xs)) / 2, S / 2 - k * (min(ys) + max(ys)) / 2
    im = Image.new('RGBA', (S, S), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
    for _, pts, c in sorted(faces, key=lambda f: f[0]): d.polygon([(x * k + ox, y * k + oy) for x, y in pts], fill=c)
    im = im.convert('RGBa').resize((size, size), Image.BOX).convert('RGBA')
    im.putdata([(r, g, b, 255 if al > 110 else 0) for r, g, b, al in im.get_flattened_data()]); return im
