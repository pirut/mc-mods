"""Small 16x16 pictures the mock needs and the mod does not ship: the ground of the dioramas, and stand-ins for the vanilla items
(the game uses the real vanilla ones; their art is Mojang's, so it is not copied here). All drawn from scratch, seeded by name."""
import os, random, sys, zlib
from PIL import Image

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'gen'))
from cwlib import rgb


def _rng(name): return random.Random(zlib.crc32(name.encode()))


def grain(name, ramp, weights, w=16, h=16, stretch=(2, 1), rough=.35):
    """Pixel clusters: two blocky lattices added up, ranked, and given the ramp's tones by weight. Tiles on every side."""
    r = _rng(name); sx, sy = stretch
    A = [[r.random() for _ in range(w // (2 * sx))] for _ in range(h // (2 * sy))]; B = [[r.random() for _ in range(w // sx)] for _ in range(h // sy)]
    v = {(x, y): A[y // (2 * sy) % len(A)][(x + (y // 2 % 2)) // (2 * sx) % len(A[0])] + .8 * B[y // sy % len(B)][(x + y % 2) // sx % len(B[0])] + rough * r.random() for x in range(w) for y in range(h)}
    order = sorted(v, key=v.get); im = Image.new('RGBA', (w, h)); tot = sum(weights); i = 0; acc = 0
    for c, k in zip(ramp, weights):
        acc += k
        while i < len(order) and i < round(len(order) * acc / tot): im.putpixel(order[i], rgb(c)); i += 1
    return im


GREEN = ['587a3b', '658a43', '72994c', '81a957', '91b866']
DIRT = ['5b3f2b', '6b4a32', '7a563a', '886344', '977252']
STONE = ['5f6062', '6d6e6f', '7b7c7c', '8a8b8a', '999a98']
BARK = ['33241a', '453020', '573e29', '6a4d33', '7b5c3e']
PLANK = ['3d2a18', '553b22', '6f4f2f', '86643d', '9a774b']
WARM = ['6f6e69', '83817b', '95938c', 'a6a49c', 'b7b5ac']


def grass_top(n=''): return grain('grass_top' + n, GREEN, [2, 5, 7, 5, 2], stretch=(1, 1), rough=.6)


def dirt():
    im = grain('dirt', DIRT, [2, 5, 7, 4, 1]); r = _rng('dirt stones')
    for _ in range(4):
        x, y = r.randrange(14), r.randrange(14); im.putpixel((x, y), rgb('a98d6e')); im.putpixel((x + 1, y), rgb('977b5e')); im.putpixel((x + 1, y + 1), rgb('5b3f2b'))
    return im


def grass_side():
    im = dirt(); t = grass_top('side'); r = _rng('grass side'); depth = [r.choice([3, 3, 4, 4, 5, 6]) for _ in range(16)]
    for x in range(16):
        d = max(3, min(depth[x], depth[x - 1] + 2))
        for y in range(d): im.putpixel((x, y), t.getpixel((x, y)))
        im.putpixel((x, d - 1), rgb(GREEN[0])); im.putpixel((x, d), rgb('4b3423'))
        if r.random() < .6: im.putpixel((x, 0), rgb(GREEN[4]))
    return im


def stone(): return grain('stone', STONE, [2, 5, 8, 5, 2], stretch=(2, 1), rough=.25)


def tile(n):
    """Floor slab of the works: two big stones a block, each with a lit and a dark edge and its own grain."""
    im = grain('tile' + n, WARM[1:], [3, 7, 6, 1], stretch=(2, 1), rough=.3)
    cuts = {'a': [(0, 0, 16, 8), (0, 8, 8, 16), (8, 8, 16, 16)], 'b': [(0, 0, 8, 8), (8, 0, 16, 8), (0, 8, 16, 16)], 'c': [(0, 0, 16, 16)]}[n]
    for x0, y0, x1, y1 in cuts:
        for x in range(x0, x1): im.putpixel((x, y0), rgb(WARM[4])); im.putpixel((x, y1 - 1), rgb(WARM[0]))
        for y in range(y0, y1): im.putpixel((x0, y), rgb(WARM[4] if y < y1 - 1 else WARM[0])); im.putpixel((x1 - 1, y), rgb(WARM[0]))
        im.putpixel((x1 - 1, y0), rgb(WARM[2])); im.putpixel((x0, y1 - 1), rgb(WARM[2]))
    return im


def gravel():
    im = grain('gravel', WARM[:4], [4, 5, 5, 3], stretch=(1, 1), rough=.5); r = _rng('gravel stones')
    for _ in range(9):
        x, y = r.randrange(14), r.randrange(14)
        for a, b, c in ((0, 0, 4), (1, 0, 3), (0, 1, 3), (1, 1, 2), (2, 1, 0), (1, 2, 0)): im.putpixel((x + a, min(15, y + b)), rgb(WARM[c]))
    return im


def log():
    im = Image.new('RGBA', (16, 16)); r = _rng('log'); col = []
    while len(col) < 16: col += [r.randrange(4)] * r.choice([1, 2, 2, 3])
    for x in range(16):
        k = col[x]
        for y in range(16):
            j = k + (1 if r.random() < .16 else 0) - (1 if r.random() < .14 else 0); im.putpixel((x, y), rgb(BARK[max(0, min(4, j))]))
    for _ in range(5):
        x, y = r.randrange(15), r.randrange(13)
        for q in range(3): im.putpixel((x, y + q), rgb(BARK[0]))
    return im


def log_top():
    im = Image.new('RGBA', (16, 16)); r = _rng('log top')
    for x in range(16):
        for y in range(16):
            d = max(abs(x - 7.5), abs(y - 7.5)); c = BARK[1] if d > 7 else ['b08a57', '9a774b', 'b08a57', '8a683f', 'a5804f', '9a774b', '8a683f', 'b08a57'][int(d)]
            if d <= 7 and r.random() < .15: c = '9a774b'
            im.putpixel((x, y), rgb(c))
    return im


def leaves():
    im = grain('leaves', ['2f4a24', '3b5c2c', '486f35', '57823f', '69964b'], [4, 6, 6, 4, 2], stretch=(1, 1), rough=.5); r = _rng('leaf holes')
    for _ in range(13):
        x, y = r.randrange(16), r.randrange(16)
        for a, b in ((0, 0), (1, 0)) if r.random() < .6 else ((0, 0),): im.putpixel(((x + a) % 16, y), (47, 74, 36, 0))
    return im


def blades():
    im = Image.new('RGBA', (16, 16), (88, 122, 59, 0)); r = _rng('blades')
    for x in (1, 3, 4, 6, 8, 9, 11, 13, 14):
        h, lean, X = r.randint(5, 12), r.choice([-1, 0, 1]), x
        for i in range(h):
            if i and i % 4 == 0: X = max(0, min(15, X + lean))
            im.putpixel((X, 15 - i), rgb(GREEN[min(4, 1 + i * 4 // h)]))
    return im


def flower(rows, key):
    """A head on a stem. Solid petals: a checkered head with a dark middle looked like a little face."""
    im = Image.new('RGBA', (16, 16), (88, 122, 59, 0))
    for y in range(8, 16): im.putpixel((7, y), rgb(GREEN[1]))
    for x, y in ((6, 12), (5, 11), (8, 13), (9, 12)): im.putpixel((x, y), rgb(GREEN[3]))
    for y, row in enumerate(rows):
        for x, c in enumerate(row):
            if c != '.': im.putpixel((5 + x, 4 + y), rgb(key[c]))
    return im


def water():
    im = grain('water', ['2f5a94', '3767a5', '4073b3', '4a7fbf', '6b9bd2'], [3, 7, 7, 4, 1], stretch=(4, 1), rough=.15); return im


def cloud(): return grain('cloud', ['dfeafa', 'e8f0fb', 'eff5fc'], [2, 4, 9], stretch=(4, 2), rough=.1)


def planks():
    im = grain('planks', PLANK[1:], [3, 8, 7, 2], stretch=(4, 1), rough=.15); r = _rng('planks')
    for k in range(4):
        y = k * 4 + 3; j = r.randrange(2, 14)
        for x in range(16): im.putpixel((x, y), rgb(PLANK[0])); im.putpixel((x, y - 3), rgb(PLANK[4] if r.random() < .7 else PLANK[3]))
        for q in range(3): im.putpixel((j, y - q - 1), rgb(PLANK[1]))
    return im


def deep_tiles():
    """Dark tiles behind the loom; the game uses its own deepslate tiles there."""
    im = grain('deep tiles', ['33333a', '3d3d45', '474750', '52525c'], [2, 6, 6, 2], stretch=(2, 1), rough=.3)
    for y in range(16):
        for x in range(16):
            j = (x + (4 if (y // 4) % 2 else 0)) % 8
            if y % 4 == 3 or j == 7: im.putpixel((x, y), rgb('1f1f24'))
            elif y % 4 == 0: im.putpixel((x, y), rgb('5e5f68'))
    return im


def crate(top=False):
    """Loading box of the dioramas: planks in an iron frame. The top is open."""
    im = planks(); I = ['5f6062', '7e7e80', 'a8a8a8', 'c9c9c9']
    for i in range(16):
        for k, c in ((0, 3), (1, 1), (14, 2), (15, 0)):
            im.putpixel((i, k), rgb(I[c])); im.putpixel((k, i), rgb(I[c]))
    for a in (0, 14):
        for b in (0, 14):
            for q, c in (((0, 0), 3), ((1, 0), 2), ((0, 1), 2), ((1, 1), 0)): im.putpixel((a + q[0], b + q[1]), rgb(I[c]))
    if top:
        for y in range(2, 14):
            for x in range(2, 14): im.putpixel((x, y), rgb('1e1c1d' if y > 4 and x > 3 else '2b292a'))
    return im


def lantern():
    im = Image.new('RGBA', (16, 16), rgb('2b292a'))
    for y in range(16):
        for x in range(16):
            d = max(abs(x - 7.5), abs(y - 7.5)); c = '4b4b54' if d > 7 and (x == 0 or y == 0) else '2b2b31' if d > 5.6 else 'c8641e' if d > 5 else 'f09a32' if d > 3.6 else 'ffd070' if d > 1.6 else 'fff2c0'
            im.putpixel((x, y), rgb(c))
    for i in range(16): im.putpixel((i, 7), rgb('3a3a42' if i % 15 else '2b2b31'))
    return im


STEEL = ['3a3d40', '5d6265', '868b8d', 'b4b8b8', 'dcdedc']
SLATE = ['26262b', '33333a', '40404a', '4d4d58', '5c5d68']
WOOL = ['a9a79c', 'c9c6b9', 'dcd9cc', 'e8e5da', 'f4f2ea']


def cobble(name='cobble', ramp=('47494b', '5f6163', '76787a', '8d8f8f', 'a3a5a4'), n=9):
    """Round stones in dark mortar: every pixel belongs to its nearest stone; each stone has a lit top left and a dark foot."""
    r = _rng(name); pts = [(r.randrange(16), r.randrange(16)) for _ in range(n)]; im = Image.new('RGBA', (16, 16))
    gap = lambda a, b: min(abs(a - b), 16 - abs(a - b))
    tone = [r.choice([2, 2, 3]) for _ in pts]
    def near(x, y): return sorted((gap(x, a) ** 2 + 1.3 * gap(y, b) ** 2, i) for i, (a, b) in enumerate(pts))[:2]
    for x in range(16):
        for y in range(16):
            (d0, i), (d1, _) = near(x, y); k = tone[i]
            if d1 - d0 < 4: k = 0 if r.random() < .8 else 1
            elif near(x, (y - 1) % 16)[0][1] != i or near(x, (y - 2) % 16)[0][1] != i: k = min(4, k + 1)
            elif near(x, (y + 2) % 16)[0][1] != i: k -= 1
            im.putpixel((x, y), rgb(ramp[k]))
    return im


def furnace(face):
    """A furnace of our own: cobble with a slab rim; the front has a flue slit and an arched mouth with a fire in it."""
    im = cobble('furnace' + face, n=8)
    for i in range(16):
        for k, c in ((0, STONE[4]), (1, STONE[2]), (14, STONE[2]), (15, STONE[0])): im.putpixel((i, k), rgb(c))
    if face == 'top':
        for i in range(16):
            for k, c in ((0, STONE[4]), (1, STONE[3]), (14, STONE[1]), (15, STONE[0])): im.putpixel((k, i), rgb(c))
        for x in range(5, 11):
            for y in range(5, 11): im.putpixel((x, y), rgb('1c1b1d' if 5 < x < 10 and 5 < y < 10 else '47494b'))
    if face == 'front':
        for x in range(4, 12): im.putpixel((x, 4), rgb('1c1b1d')); im.putpixel((x, 5), rgb(STONE[4]))
        fire = {13: 'c8641e', 12: 'f09a32', 11: 'f09a32', 10: 'c8641e', 9: '4a2312', 8: '2a1c18', 7: '1c1b1d'}
        for y in range(7, 14):
            for x in range(3, 13):
                if y == 7 and x in (3, 12): continue
                edge = x in (3, 12) or y == 7; im.putpixel((x, y), rgb('2a2a2e' if edge else fire[y]))
        for x, y, c in ((5, 11, 'ffd070'), (6, 12, 'fff2c0'), (6, 10, 'ffd070'), (8, 11, 'ffd070'), (9, 12, 'fff2c0'), (9, 10, 'f09a32'), (10, 11, 'ffd070'), (7, 9, 'c8641e'), (8, 12, 'ffd070')): im.putpixel((x, y), rgb(c))
    return im


def deep_bricks():
    im = grain('deep bricks', SLATE[1:], [3, 7, 6, 1], stretch=(3, 1), rough=.25)
    for y in range(16):
        for x in range(16):
            j = (x + (4 if (y // 4) % 2 else 0)) % 8
            if y % 4 == 3 or j == 7: im.putpixel((x, y), rgb('1d1d22'))
            elif y % 4 == 0: im.putpixel((x, y), rgb('6b6c78' if j < 5 else '5c5d68'))
    return im


def wool(ramp=WOOL):
    """Short curls in rows that wander by a pixel."""
    im = grain('wool' + ramp[0], ramp, [1, 4, 7, 5, 2], stretch=(2, 1), rough=.35); r = _rng('wool rows')
    for y in range(1, 16, 4):
        for x in range(16):
            if r.random() < .55: im.putpixel((x, (y + (x // 4) % 2) % 16), rgb(ramp[1]))
    return im


def rails(curve=False):
    """Two iron rails on spruce sleepers, clear in between. The curve runs from the south edge to the east edge."""
    import math
    im = Image.new('RGBA', (16, 16), (60, 42, 26, 0)); r = _rng('rails')
    def put(x, y, c):
        if 0 <= x < 16 and 0 <= y < 16: im.putpixel((x, y), rgb(c))
    for x in range(16):
        for y in range(16):
            if curve:
                R, a = math.hypot(x - 15.5, y - 15.5), math.degrees(math.atan2(15.5 - y, 15.5 - x)); R += .0
                if 1.5 < R < 14.5 and abs((a % 30) - 15) < 90 / max(R, 3) * .62 + 2: put(x, y, [PLANK[1], PLANK[2], PLANK[2], PLANK[3]][r.randrange(4)])
                for q in (3, 13):
                    if abs(R - q) < 1.02: put(x, y, STEEL[3] if R > q else STEEL[2])
            else:
                if 1 <= x <= 14 and y % 4 in (1, 2): put(x, y, PLANK[3] if y % 4 == 1 else PLANK[1] if r.random() < .5 else PLANK[2])
                if x in (2, 13): put(x, y, STEEL[3])
                if x in (3, 12): put(x, y, STEEL[1] if y % 4 in (1, 2) else STEEL[2])
    return im


def powered_rail():
    im = rails(); gold = ['7a5414', 'eac24a']
    for y in range(16):
        for x, c in ((2, 1), (3, 0), (12, 0), (13, 1)): im.putpixel((x, y), rgb(gold[c]))
        if y % 4 in (1, 2):
            for x in (7, 8): im.putpixel((x, y), rgb('c23a2c' if y % 4 == 1 else '8f2018'))
    return im


def chest(face):
    """A plank chest with dark iron bands and a clasp."""
    im = grain('chest' + face, ['7a5228', '8f6330', 'a27239', 'b48143', 'c49252'], [1, 4, 8, 5, 2], stretch=(4, 1), rough=.2); I = ['26262b', '3a3a42', '5e5f68', '8a8b92']
    for i in range(16):
        for k, c in ((0, 'c49252'), (15, '553b22')): im.putpixel((i, k), rgb(c)); im.putpixel((k, i), rgb(c))
    for i in range(16):
        for k in (3, 12): im.putpixel((k, i), rgb(I[2])); im.putpixel((k + 1, i) if k == 3 else (k - 1, i), rgb(I[0]))
    if face != 'top':
        for x in range(16): im.putpixel((x, 5), rgb('2a1a10')); im.putpixel((x, 6), rgb('c49252'))
    if face == 'front':
        for x in range(6, 10):
            for y in range(4, 9): im.putpixel((x, y), rgb(I[3] if x == 6 or y == 4 else I[0] if x == 9 or y == 8 else I[2]))
        im.putpixel((7, 6), rgb(I[0])); im.putpixel((8, 6), rgb(I[0]))
    return im


def glass():
    im = Image.new('RGBA', (16, 16), (200, 225, 232, 0))
    for i in range(16):
        for k in (0, 15): im.putpixel((i, k), rgb('a8c4cc')); im.putpixel((k, i), rgb('a8c4cc'))
    for x, y in ((3, 6), (4, 5), (5, 4), (6, 3), (3, 7), (4, 6), (5, 5), (10, 13), (11, 12), (12, 11), (13, 10)): im.putpixel((x, y), rgb('e6f3f5'))
    return im


def roof():
    """Spruce shingles."""
    im = grain('roof', ['2f2117', '3d2c1f', '4b3727', '5b4431', '6c523b'], [2, 5, 7, 4, 1], stretch=(2, 1), rough=.3)
    for y in range(16):
        for x in range(16):
            if y % 4 == 3: im.putpixel((x, y), rgb('231810'))
            elif (x + (2 if (y // 4) % 2 else 0)) % 4 == 3: im.putpixel((x, y), rgb('2f2117'))
            elif y % 4 == 0: im.putpixel((x, y), rgb('6c523b'))
    return im


def steel_plate():
    im = grain('steel plate', STEEL[2:], [3, 8, 3], stretch=(3, 1), rough=.2)
    for i in range(16):
        for k, c in ((0, STEEL[4]), (15, STEEL[1])): im.putpixel((i, k), rgb(c)); im.putpixel((k, i), rgb(c))
    for a in (2, 13):
        for b in (2, 13): im.putpixel((a, b), rgb(STEEL[1]))
    return im


def ore(name, a, b, c, base=0):
    im = grain('ore ' + name, ['4a1c1c', '5c2424', '6e2e2c', '803a36', '8f4742'], [2, 5, 8, 5, 2], stretch=(2, 1), rough=.35) if base else stone(); r = _rng('ore' + name)
    for x, y in ((3, 2), (10, 1), (6, 6), (12, 7), (2, 10), (8, 12), (13, 13)):
        for dx, dy, k in ((0, 0, a), (1, 0, b), (0, 1, b), (1, 1, c), (2, 0, c) if r.random() < .6 else (-1, 1, c)): im.putpixel(((x + dx) % 16, (y + dy) % 16), rgb(k))
    return im


def smooth():
    im = grain('smooth', ['8f9090', '999a98', 'a3a4a2'], [3, 8, 4], stretch=(4, 2), rough=.15)
    for i in range(16):
        for k, c in ((0, 'b4b5b2'), (15, '7b7c7c')): im.putpixel((i, k), rgb(c)); im.putpixel((k, i), rgb(c))
    return im


def iso(top, left, right):
    """A block as it looks in a slot: corner on, from above. Each texel is drawn as a little slanted tile, then the whole is brought down to 16x16."""
    from PIL import ImageDraw
    K = 16; im = Image.new('RGBA', (16 * K, 16 * K), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
    P = lambda x, y, z: ((8 + (x - z) / 16 * 7) * K, (4.2 + (x + z) / 16 * 3.6 + (16 - y) / 16 * 8) * K)
    for tex, shade, at in ((top, 1, lambda u, v: P(u, 16, v)), (left, .8, lambda u, v: P(u, 16 - v, 16)), (right, .62, lambda u, v: P(16, 16 - v, 16 - u))):
        for u in range(16):
            for v in range(16):
                c = tex.getpixel((u, v))
                if c[3] > 90: d.polygon([at(u, v), at(u + 1, v), at(u + 1, v + 1), at(u, v + 1)], fill=tuple(int(q * shade) for q in c[:3]) + (255,))
    im = im.convert('RGBa').resize((16, 16), Image.BOX).convert('RGBA'); im.putdata([(r, g, b, 255 if a > 110 else 0) for r, g, b, a in im.get_flattened_data()]); return im


def face(base, rows, key):
    """A 16x16 side with a pattern painted on its middle."""
    im = base.copy(); im.alpha_composite(_paint(rows, key)); return im


def flat(c, d): return grain(c, [c, d], [3, 1])


def _paint(rows, key):
    im = Image.new('RGBA', (16, 16), (0, 0, 0, 0))
    oy = (16 - len(rows)) // 2
    for y, row in enumerate(rows):
        ox = (16 - len(row)) // 2
        for x, c in enumerate(row):
            if c != '.': im.putpixel((ox + x, oy + y), rgb(key[c]))
    return im


INGOT = ["....aaaaaaa...", "...abbbbbbda..", "..abbbbbbbdda.", ".abbbbbbbdddda", ".accccccceddda", ".acccccccceda.", ".accccccccea..", ".aaaaaaaaaa..."]
LUMP = ["....aaaa....", "..aabbbcaa..", ".abbbbccdda.", "abbccbbcddda", "abccccbbcdda", "abcdccccddda", ".acddcccdda.", ".aadddcddda.", "...aaaaaaa.."]


def ingot(a, b, c, d, e): return _paint(INGOT, dict(a=a, b=b, c=c, d=d, e=e))
def lump(a, b, c, d): return _paint(LUMP, dict(a=a, b=b, c=c, d=d))


def items():
    return {
        'iron_ingot': ingot('5d6166', 'f0f0ec', 'cfd1cf', 'a3a7a8', '84898c'),
        'copper_ingot': ingot('6b3320', 'f2b08a', 'dd8258', 'b9613f', '9a4b31'),
        'raw_iron': lump('6d5544', 'e3c6ac', 'c9a486', '9b7a62'),
        'raw_copper': lump('5f3a2a', 'e59a72', 'c26e49', '5d8f7c'),
        'coal': lump('17171a', '55565c', '36373c', '232428'),
        'stone': lump('4f5153', 'aeb0b0', '8d9091', '6c6f71'),
        'redstone': lump('4a1512', 'd8604c', 'a93428', '7a2019'),
        'gold_ingot': ingot('6e4a12', 'fbe58a', 'eac24a', 'bd8f2c', '97701f'),
        'raw_gold': lump('6b4714', 'f8dc86', 'dfb043', 'a87b2a'), 'sand': lump('8f7a4e', 'efe0ae', 'decb93', 'c2ab73'), 'cobblestone': lump('3f4143', 'a2a4a4', '7c7f80', '5c5f61'),
        'acid': lump('4f5d1c', 'd5e57e', 'a9c23f', '7d9430'),
        'white_wool': _paint(['.aaaaaaaaaa.', 'abbbbbbbbbba'] + ['abbcbbbbcbba', 'abbbbcbbbbba', 'abcbbbbbbcba'] * 2 + ['accccccccdda', '.aaaaaaaaaa.'], dict(a='a9a79c', b='f2f0e6', c='dcd9cc', d='c4c1b3')),
        'iron_block': _paint(['aaaaaaaaaaaa'] + ['abbbbbbbbbca', 'abccccccccda'] * 5 + ['aaaaaaaaaaaa'], dict(a='7d8183', b='f0f0ec', c='d5d7d5', d='b3b6b6')),
        'furnace': _paint(['aaaaaaaaaaaa', 'abbbbbbbbbba', 'abccccccccba', 'abbbbbbbbbba', 'abddddddddba', 'abdeeeeeedba', 'abdeffffedba', 'abddddddddba', 'abbbbbbbbbba', 'aaaaaaaaaaaa'], dict(a='4f5153', b='8d9091', c='a9acac', d='2b2c2e', e='c0622a', f='ffb347')),
        'crafting_table': _paint(['aaaaaaaaaaaa', 'abbbabbbabba', 'abbbabbbabba', 'aaaaaaaaaaaa', 'acccccccccca', 'acdccccccdca', 'acddccccddca', 'acdccccccdca', 'acccccccccca', 'aaaaaaaaaaaa'], dict(a='4a3022', b='b98b56', c='8f6540', d='cfd1cf')),
        'bucket': _paint(['.aaaaaaaa.', 'abbbbbbbba', 'acddddddba', 'accccccbba', '.acccccba.', '.accccbba.', '..accccba.', '..accbba..', '...aaaa...'], dict(a='53575b', b='c9cccb', c='9da1a2', d='33373a')),
        'stick': _paint(['..........ab', '.........abc', '........abc.', '.......abc..', '......abc...', '.....abc....', '....abc.....', '...abc......', '..abc.......', '.abc........', 'abc.........', 'bc..........'], dict(a='a9774a', b='80562f', c='4f331c')),
        'string': _paint(['a.........aa', '.aa......a..', '...a....a...', '....aaaa....', '...a....a...', '..a......a..', '..a.....a...', '...aaaaa....'], dict(a='e9e6da')),
        'diamond': _paint(['..aaaaaaaa..', '.abbccccbba.', 'abbccddccbba', 'addddddddeea', '.addccbdeea.', '..adcbbeea..', '...adbeea...', '....adea....', '.....aa.....'], dict(a='17585c', b='d9fffb', c='8cf0e6', d='4fd0c8', e='2c9a98')),
        'glass': _paint(['aaaaaaaaaaaa'] + ['a..b.......a', 'a.b.......ba', 'ab.......b.a', 'a.......b..a'] * 2 + ['aaaaaaaaaaaa'], dict(a='b9d6d8', b='e9f6f6')),
    }


RACK = ['3a1618', '4b1d1e', '5d2624', '70302b', '853f35']
DARK = ['17151a', '211f25', '2c2a31', '393740', '4a4851']


def netherrack(n=''): return grain('netherrack' + n, RACK, [2, 5, 8, 5, 2], stretch=(1, 1), rough=.55)


def nether_bricks():
    im = grain('nether bricks', ['2a1216', '35171b', '411d21', '4f2629'], [2, 6, 6, 2], stretch=(2, 1), rough=.3)
    for y in range(16):
        for x in range(16):
            j = (x + (4 if (y // 4) % 2 else 0)) % 8
            if y % 4 == 3 or j == 7: im.putpixel((x, y), rgb('190a0d'))
            elif y % 4 == 0: im.putpixel((x, y), rgb('5c2f31'))
    return im


def blackstone(): return grain('blackstone', DARK, [2, 6, 8, 4, 1], stretch=(2, 1), rough=.35)


def black_tile(n):
    """Floor of the Nether works: cut blackstone, a slab or four to a block."""
    im = grain('black tile' + n, DARK[1:], [3, 8, 5, 1], stretch=(2, 1), rough=.3)
    for x0, y0, x1, y1 in ([(0, 0, 16, 16)] if n == 'a' else [(0, 0, 8, 8), (8, 0, 16, 8), (0, 8, 8, 16), (8, 8, 16, 16)]):
        for x in range(x0, x1): im.putpixel((x, y0), rgb('54525c')); im.putpixel((x, y1 - 1), rgb('121015'))
        for y in range(y0, y1): im.putpixel((x0, y), rgb('54525c' if y < y1 - 1 else '121015')); im.putpixel((x1 - 1, y), rgb('121015'))
    return im


def basalt(top=False):
    if top:
        im = grain('basalt top', ['3b3b42', '4a4a52', '5a5a63', '6c6c75'], [3, 6, 5, 2], stretch=(1, 1), rough=.5)
        for i in range(16):
            for k in (0, 15): im.putpixel((i, k), rgb('2e2e34')); im.putpixel((k, i), rgb('2e2e34'))
        return im
    im = Image.new('RGBA', (16, 16)); r = _rng('basalt'); col = []
    while len(col) < 16: col += [r.randrange(4)] * r.choice([1, 2, 2, 3])
    for x in range(16):
        for y in range(16): im.putpixel((x, y), rgb(['34343a', '43434b', '54545d', '66666f'][max(0, min(3, col[x] + (r.random() < .14) - (r.random() < .14)))]))
    return im


def glowstone(): return grain('glowstone', ['8a5424', 'b87a34', 'e0a94e', 'f8d784', 'fff3c4'], [3, 5, 6, 4, 2], stretch=(2, 2), rough=.35)
def magma_block(): return grain('magma', ['2b1214', '431a16', '7a2c16', 'd4661f', 'ffb347'], [7, 5, 3, 2, 1], stretch=(2, 1), rough=.3)
def obsidian(): return grain('obsidian', ['0f0b17', '181224', '231a35', '33264d', '4b3a6e'], [5, 7, 4, 2, 1], stretch=(2, 1), rough=.35)


def lava():
    """Slow blobs, dark skin between them. Tiles on every side and runs downwards."""
    return grain('lava', ['b8380e', 'd4520f', 'e8721a', 'f5962c', 'ffc45a'], [3, 6, 6, 4, 2], stretch=(3, 2), rough=.12)


def portal():
    """Our own shimmer: rings that run into each other, violet."""
    import math
    im = Image.new('RGBA', (16, 16)); ramp = ['3b1466', '5a1f96', '7c35c4', 'a35fe0', 'd6a8f7']; tau = math.tau
    for x in range(16):
        for y in range(16):
            v = math.sin(x / 16 * tau + 1.3 * math.sin(y / 16 * tau)) + math.sin(y / 16 * tau * 2 + 1.7 * math.cos(x / 16 * tau)) + .35 * _rng(f'portal{x},{y}').random()
            im.putpixel((x, y), rgb(ramp[max(0, min(4, int((v + 2) / 4.35 * 5)))]))
    return im


def more_items():
    """Pictures for the research cards that show a vanilla thing. Drawn here, not copied."""
    wood, slab, cob, iron = planks(), grain('slab', STONE, [1, 3, 8, 6, 2], stretch=(3, 1), rough=.2), cobble(), steel_plate()
    copper = grain('copper block', ['9a4b31', 'b9613f', 'c97250', 'dd8258', 'ec9a72'], [1, 4, 8, 5, 1], stretch=(3, 2), rough=.25)
    obs = grain('obsidian', ['0f0b17', '181224', '231a35', '33264d', '4b3a6e'], [5, 7, 4, 2, 1], stretch=(2, 1), rough=.35)
    magma = grain('magma', ['3a1712', '5b2116', '8f3418', 'd4661f', 'ffb347'], [7, 5, 3, 2, 1], stretch=(2, 1), rough=.3)
    hole = ['aaaaaaaa', 'abbbbbba', 'abccccba', 'abccccba', 'abccccba', 'abbbbbba', 'aaaaaaaa']; dark = dict(a='3a3d40', b='26262b', c='121214')
    lampy = grain('lamp', ['8a4a1c', 'c8641e', 'f09a32', 'ffd070', 'fff2c0'], [2, 3, 5, 4, 2], stretch=(2, 2), rough=.3)
    note = face(wood, ['...aaaa', '...a..a', '...a..a', '.aaa.aa', 'aaaaaaa', '.a...a.'], dict(a='2a1a10'))
    eye = face(cob, ['aaaaaaaaaa', 'abbaaaabba', 'abcbaabcba', 'abbaaaabba', 'aaaaaaaaaa', '..dddddd..'], dict(a='3a3d40', b='8d8f8f', c='c23a2c', d='26262b'))
    dye = lambda a, b, c: _paint(['....aaaa....', '..aabbbbaa..', '.abbcbbbbba.', 'abcbbbbbbbba', 'abbbbbcbbbba', 'aabbbbbbbbaa', '.aaaaaaaaaa.'], dict(a=a, b=b, c=c))
    sheet = ['aaaaaaaaaa.', 'abbbbbbbbaa', 'abccccbbbba', 'abbbbbbbbba', 'abccccccbba', 'abbbbbbbbba', 'abcccccbbba', 'abbbbbbbbba', 'abccccccbba', 'abbbbbbbbba', 'aaaaaaaaaaa']
    torch = lambda f, g: _paint(['.fff.', 'fgggf', 'fgggf', '.fgf.', '.aab.', '.aab.', '.aab.', '.aab.', '.aab.', '.aab.', '.aab.'], dict(a='a9774a', b='6f4f2f', f=f, g=g))
    return {
        'chest': iso(chest('top'), chest('front'), chest('side')), 'barrel': iso(face(wood, ['aaaaaaaaaa'] + ['abbbbbbbba'] * 7 + ['aaaaaaaaaa'], dict(a='553b22', b='6f4f2f')), planks(), planks()),
        'furnace': iso(furnace('top'), furnace('front'), furnace('side')), 'blast_furnace': iso(iron, face(iron, ['aaaaaaaaaa', 'abbbbbbbba', 'abcdcddcba', 'abbbbbbbba', 'aaaaaaaaaa'], dict(a='3a3d40', b='c8641e', c='ffd070', d='f09a32')), iron),
        'copper_block': iso(copper, copper, copper), 'oak_planks': iso(wood, wood, wood), 'obsidian': iso(obs, obs, obs), 'magma_block': iso(magma, magma, magma), 'note_block': iso(note, note, note), 'redstone_lamp': iso(lampy, lampy, lampy),
        'dispenser': iso(slab, face(cob, hole, dark), cob), 'observer': iso(slab, eye, cob), 'piston': iso(wood, cob, cob), 'stone': iso(slab, slab, slab), 'cobblestone': iso(cob, cob, cob), 'white_wool': iso(wool(), wool(), wool()), 'iron_block': iso(iron, iron, iron), 'deepslate_bricks': iso(deep_bricks(), deep_bricks(), deep_bricks()), 'glass': iso(glass(), glass(), glass()),
        'blaze_rod': _paint(['.........aaa', '........abba', '.......abca.', '......abca..', '.....abca...', '....abca....', '...abca.....', '..abca......', '.abca.......', 'abca........', 'aca.........', 'aa..........'], dict(a='8a4a12', b='ffd76a', c='e59a22')),
        'book': _paint(['.aaaaaaaaaa.', 'abbbbbbbbbda', 'abcccccccbda', 'abcbbbbbcbda', 'abcbbbbbcbda', 'abcccccccbda', 'abbbbbbbbbda', 'abbbbbbbbbda', 'aeeeeeeeeeda', 'aeeeeeeeeea.', '.aaaaaaaaaa.'], dict(a='3a1f14', b='8f4a2c', c='d9a25c', d='6e3520', e='ece6d2')),
        'paper': _paint(sheet, dict(a='a7a596', b='f2f0e6', c='bdbaab')), 'map': _paint(['aaaaaaaaaaaa', 'abbbbbccbbba', 'abddbbccbbba', 'abdddbbccbba', 'abbddbbbccba', 'abbbbbebbcca', 'abbbbbbbbbca', 'abbddbbbbbba', 'abdddddbbbba', 'abbbbbbbbbba', 'aaaaaaaaaaaa'], dict(a='8a6a3e', b='e6d9b0', c='4f86b8', d='72994c', e='c23a2c')),
        'campfire': _paint(['.....a......', '....aba.....', '...abba.a...', '..abccbaba..', '..abcccbba..', '...acccca...', 'dee.acca.eed', 'dfeeeeeeeefd', '.dddfeefddd.', 'deee.dd.eeed', 'dfd......dfd'], dict(a='c8641e', b='f09a32', c='ffe08a', d='3d2a18', e='7b5c3e', f='a5804f')),
        'cauldron': _paint(['aaaaaaaaaaaa', 'abccccccccba', 'abccccccccba', 'adddddddddda', 'addeeeeeedda', 'addddddddd' + 'da', 'adddddddddda', 'adddddddddda', 'aaaaaaaaaaaa', '.aa......aa.'], dict(a='2b2c2e', b='8b8f91', c='4c86b8', d='55595c', e='6b6f72')),
        'chain': _paint(['.aaa.', 'ab.ba', 'ab.ba', 'ab.ba', '.aca.', '..c..', '.aca.', 'ab.ba', 'ab.ba', 'ab.ba', '.aaa.'], dict(a='3a3d48', b='7a7f90', c='5a5f70')),
        'comparator': _paint(['......aa......', '......bb......', '......bb......', 'cccccccccccccc', 'cddddddddddddc', 'cdaddddddddadc', 'cdbddddddddbdc', 'cccccccccccccc'], dict(a='ff7a5c', b='8f2018', c='6d6e6f', d='b7b8b6')),
        'repeater': _paint(['...aa....aa...', '...bb....bb...', '...bb....bb...', 'cccccccccccccc', 'cddddddddddddc', 'cddeeeeeeeeddc', 'cddddddddddddc', 'cccccccccccccc'], dict(a='ff7a5c', b='8f2018', c='6d6e6f', d='b7b8b6', e='a93428')),
        'crossbow': _paint(['aab......baa', '.aabb..bbaa.', '..c.abba.c..', '..c..dd..c..', '...c.dd.c...', '....cddc....', '.....dd.....', '.....de.....', '.....de.....', '.....ee.....', '....eeee....'], dict(a='5d4128', b='8b6a42', c='dcd9cc', d='a9774a', e='553b22')),
        'green_dye': dye('2f4a1c', '5f8f34', '8fbf5a'), 'red_dye': dye('5a1712', 'b03a2c', 'dd6a55'), 'orange_dye': dye('7a3c10', 'dd7a22', 'f6ac5c'), 'yellow_dye': dye('7a5c10', 'e0b62c', 'f8e07a'),
        'gunpowder': lump('2f3032', '8d8f8f', '6d6e6f', '4b4c4e'), 'lapis_lazuli': lump('1b2a5c', '7c9ae6', '3f62c2', '2a4592'),
        'hopper': _paint(['aaaaaaaaaaaa', 'abbbbbbbbbba', 'accccccccccа'.replace('а', 'a'), '.accccccccа.'.replace('а', 'a'), '..acccccca..', '..acccccca..', '...acccca...', '....acca....', '....acca....', '.....aa.....'], dict(a='26282b', b='1c1b1d', c='5a5e62')),
        'iron_bars': _paint(['a.b.a.b.a.b.'] * 3 + ['bbbbbbbbbbbb'] + ['a.b.a.b.a.b.'] * 4 + ['bbbbbbbbbbbb'] + ['a.b.a.b.a.b.'] * 3, dict(a='b4b8b8', b='6d7173')),
        'iron_pickaxe': _paint(['..aaaaa.....', '.abbbbcaae..', '..aaaccbae..', '....aeacba..', '...aef.acba.', '..aef..acba.', '.aef....aca.', 'aef.....aca.', 'ef.......a..'], dict(a='4b4f52', b='f0f0ec', c='b4b8b8', e='8b6a42', f='553b22')),
        'lectern': _paint(['..........aa', '.......aabba', '....aabbbba.', '.aabbbbaa...', 'abbbaa......', 'aaaacca.....', '....acca....', '....acca....', '....acca....', '..aaaccaaa..', '.abbbbbbbba.', '.aaaaaaaaaa.'], dict(a='4a3022', b='b98b56', c='8f6540')),
        'lightning_rod': _paint(['aaaa', 'abca', 'abca', 'aaaa', '.bc.', '.bc.', '.bc.', '.bc.', '.bc.', '.bc.', '.bc.', '.bc.', 'abca'], dict(a='7a3b28', b='e9a17c', c='b9613f')),
        'minecart': _paint(['ab........ba', 'abcccccccc' + 'ba', 'abddddddddba', 'abdeeeeeedba', 'abddddddddba', 'aabbbbbbbbaa', '.aaaaaaaaaa.', '..ff....ff..'], dict(a='3a3d40', b='b4b8b8', c='1c1b1d', d='868b8d', e='9da2a3', f='26282b')),
        'oak_sign': _paint(['aaaaaaaaaaaa', 'abbbbbbbbbba', 'abccccccbbba', 'abbbbbbbbbba', 'abcccccccbba', 'aaaaaaaaaaaa', '.....dd.....', '.....dd.....', '.....dd.....', '.....dd.....'], dict(a='553b22', b='b98b56', c='4a3022', d='6f4f2f')),
        'rail': rails(), 'redstone_torch': torch('8f2018', 'ff7a5c'), 'torch': torch('f09a32', 'fff2c0'),
        **{f'{k}_ore': iso(*[ore(k, *c, base=b)] * 3) for k, (c, b) in {'iron': (('e3c6ac', 'c9a486', '9b7a62'), 0), 'copper': (('e59a72', 'c26e49', '5d8f7c'), 0), 'coal': (('55565c', '36373c', '232428'), 0), 'gold': (('fbe58a', 'eac24a', 'bd8f2c'), 0), 'diamond': (('d9fffb', '8cf0e6', '2c9a98'), 0),
           'redstone': (('ff7a5c', 'c23a2c', '8f2018'), 0), 'lapis': (('7c9ae6', '3f62c2', '2a4592'), 0), 'emerald': (('a8f0b8', '3fbf6a', '1f7a40'), 0), 'nether_gold': (('fbe58a', 'eac24a', 'bd8f2c'), 1), 'nether_quartz': (('ffffff', 'e6ddd2', 'b9a99c'), 1)}.items()},
        'smooth_stone': iso(*[smooth()] * 3), 'gold_nugget': _paint(['.aaaa.', 'abbcca', 'abccda', 'accdda', '.aaaa.'], dict(a='6e4a12', b='fbe58a', c='eac24a', d='bd8f2c')),
        'emerald': _paint(['...aaaa...', '..abccba..', '.abccccda.', 'abbccccdda', 'abccccccda', 'abccccccda', 'aeccccccea', 'aeeccccdea', '.aeccccea.', '..aeddea..', '...aaaa...'], dict(a='14532c', b='c8ffd6', c='3fbf6a', d='2a9a52', e='1f7a40')),
        'quartz': _paint(['......aaa.', '.....abba.', '....abbca.', '..aaabbca.', '.abbacbca.', '.abbcacca.', '..abbccda.', '..abccdda.', '...acdda..', '....aaa...'], dict(a='8f8178', b='ffffff', c='ece4da', d='c9bcb0')),
        'blackstone': iso(*[blackstone()] * 3), 'nether_bricks': iso(*[nether_bricks()] * 3), 'glowstone_dust': _paint(['.....aa.....', '...aabbaa...', '..abcbbcba..', '.abbccbbbba.', 'abcbbbcbbcda', 'abbbcbbbbbda', '.aaddddddaa.', '...aaaaaa...'], dict(a='7a4a1c', b='e0a94e', c='fff3c4', d='b87a34')),
        'netherite_ingot': ingot('17141a', '6f6a72', '4c474f', '36323a', '27242b'), 'netherite_scrap': lump('2b1a16', '8f6a58', '6b4a3e', '4a322b'), 'powered_rail': powered_rail(),
        'bell': _paint(['....aa....', '...abba...', '..abccba..', '..abccda..', '..abccda..', '..abccda..', '.abbccdda.', '.abcccdda.', 'abbbccddda', 'aaaaaaaaaa', '...aeea...', '....aa....'], dict(a='6e4a12', b='fbe58a', c='eac24a', d='bd8f2c', e='8a6a24')),
        'sponge': iso(*[grain('sponge', ['8f8a2a', 'b5ae3a', 'd0c84e', 'e2dc72'], [3, 5, 7, 3], stretch=(1, 1), rough=.6)] * 3), 'white_banner': _paint(['aaaaaaaaaa', 'abbbbbbbba', 'abccccccba', 'abcddddcba', 'abcddddcba', 'abccccccba', 'abccccccba', 'abccccccba', 'abccccccba', 'abccccccba', 'acccccccca', 'accc..ccca', 'ac......ca'], dict(a='8f8d84', b='ffffff', c='ece9dd', d='b0532f')),
        'feather': _paint(['.........aa.', '.......abba.', '.....abbcba.', '....abbcba..', '...abbcbba..', '..abbcbba...', '..abcbba....', '..acbaa.....', '.acaa.......', '.c..........', 'c...........'], dict(a='b9b7ac', b='f4f2ea', c='8b8a80')),
    }


def blocks():
    return {'mock_rack_a': netherrack('a'), 'mock_rack_b': netherrack('b'), 'mock_nether_bricks': nether_bricks(), 'mock_blackstone': blackstone(), 'mock_black_a': black_tile('a'), 'mock_black_b': black_tile('b'), 'mock_basalt': basalt(), 'mock_basalt_top': basalt(True),
            'mock_glowstone': glowstone(), 'mock_magma': magma_block(), 'mock_obsidian': obsidian(), 'mock_lava': lava(), 'mock_portal': portal(), 'mock_cobble': cobble(), 'mock_furnace_front': furnace('front'), 'mock_furnace_side': furnace('side'), 'mock_furnace_top': furnace('top'), 'mock_deep_bricks': deep_bricks(), 'mock_wool': wool(), 'mock_wool_red': wool(['6e231c', '8d3026', 'a33a2e', 'b5483a', 'c95f4e']), 'mock_rail': rails(), 'mock_rail_curve': rails(True),
            'mock_chest_front': chest('front'), 'mock_chest_side': chest('side'), 'mock_chest_top': chest('top'), 'mock_glass': glass(), 'mock_roof': roof(), 'mock_iron': steel_plate(),
            'mock_grass_a': grass_top('a'), 'mock_grass_b': grass_top('b'), 'mock_grass_side': grass_side(), 'mock_dirt': dirt(), 'mock_stone': stone(), 'mock_tile_a': tile('a'), 'mock_tile_b': tile('b'), 'mock_tile_c': tile('c'),
            'mock_gravel': gravel(), 'mock_log': log(), 'mock_log_top': log_top(), 'mock_leaves': leaves(), 'mock_blades': blades(), 'mock_flower_a': flower(['.aaa.', 'aabaa', 'abbba', 'aabaa', '.ccc.'], dict(a='ffffff', b='f0c040', c='d8dad6')), 'mock_flower_b': flower(['a.a.a', 'abaaa', 'abaac', 'aaaac', '.acc.'], dict(a='d0563c', b='ee8a6c', c='a33a2e')),
            'mock_water': water(), 'mock_cloud': cloud(), 'mock_planks': planks(), 'mock_crate': crate(), 'mock_crate_top': crate(True), 'mock_lantern': lantern(), 'mock_deep_tiles': deep_tiles(), 'mock_wire': flat('5a4238', '4e3830'), 'mock_wire_off': flat('1c1b1d', '26262b')}
