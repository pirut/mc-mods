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


def flower(petal, mid):
    im = Image.new('RGBA', (16, 16), (88, 122, 59, 0))
    for y in range(8, 16): im.putpixel((7, y), rgb(GREEN[1]))
    for x, y in ((6, 12), (5, 11), (8, 13), (9, 12)): im.putpixel((x, y), rgb(GREEN[3]))
    for x, y in ((6, 4), (7, 4), (8, 4), (5, 5), (9, 5), (5, 6), (9, 6), (5, 7), (9, 7), (6, 8), (7, 8), (8, 8), (6, 5), (8, 5), (6, 7), (8, 7)): im.putpixel((x, y), rgb(petal[(x + y) % 2]))
    for x, y in ((7, 5), (6, 6), (7, 6), (8, 6), (7, 7)): im.putpixel((x, y), rgb(mid))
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


def blocks():
    return {'mock_grass_a': grass_top('a'), 'mock_grass_b': grass_top('b'), 'mock_grass_side': grass_side(), 'mock_dirt': dirt(), 'mock_stone': stone(), 'mock_tile_a': tile('a'), 'mock_tile_b': tile('b'), 'mock_tile_c': tile('c'),
            'mock_gravel': gravel(), 'mock_log': log(), 'mock_log_top': log_top(), 'mock_leaves': leaves(), 'mock_blades': blades(), 'mock_flower_a': flower(['e6e6e6', 'ffffff'], 'f0c040'), 'mock_flower_b': flower(['d0563c', 'e27052'], '2b2b31'),
            'mock_water': water(), 'mock_cloud': cloud(), 'mock_planks': planks(), 'mock_crate': crate(), 'mock_crate_top': crate(True), 'mock_lantern': lantern(), 'mock_deep_tiles': deep_tiles(), 'mock_wire': flat('5a4238', '4e3830')}
