"""Small 16x16 pictures the mock needs and the mod does not ship: the ground of the dioramas, and stand-ins for the vanilla items
(the game uses the real vanilla ones; their art is Mojang's, so it is not copied here). All drawn from scratch, seeded by name."""
import os, random, sys, zlib
from PIL import Image

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'gen'))
from cwlib import rgb


def _noise(name, cols, weights=None, size=16):
    r = random.Random(zlib.crc32(name.encode()))
    im = Image.new('RGBA', (size, size))
    for y in range(size):
        for x in range(size):
            im.putpixel((x, y), rgb(r.choices(cols, weights)[0]))
    return im, r


def tone(name, base, edge, d=3):
    """A calm surface: one tone, two close shades in flat patches, and a joint one shade off along two sides of the block."""
    r = random.Random(zlib.crc32(name.encode())); b = rgb(base); im = Image.new('RGBA', (16, 16), b)
    for _ in range(3):
        x, y, w, h, k = r.randrange(12), r.randrange(12), r.randint(3, 9), r.randint(2, 5), r.choice([-d, d])
        for i in range(x, min(16, x + w)):
            for j in range(y, min(16, y + h)): im.putpixel((i, j), tuple(c + k for c in b[:3]) + (255,))
    for i in range(16): im.putpixel((i, 15), rgb(edge)); im.putpixel((15, i), rgb(edge))
    return im


def slab():
    """The cut side of the ground."""
    im = Image.new('RGBA', (16, 16), rgb('a8a59e'))
    for x in range(16):
        im.putpixel((x, 0), rgb('c9c6bf'))
        for y in (5, 10): im.putpixel((x, y), rgb('a19e97'))
    return im


def water():
    im, r = _noise('water', ['2b2f33', '2e3236', '292d31'], [5, 2, 2])
    for _ in range(5):
        x, y = r.randrange(12), r.randrange(16)
        for k in range(4): im.putpixel((x + k, y), rgb('4a5056'))
    return im


def crate(top=False):
    """Plain store for the dioramas: a steel box, open at the top."""
    im = Image.new('RGBA', (16, 16), rgb('36383a'))
    for i in range(16):
        im.putpixel((i, 0), rgb('55585b'))
        if not top: im.putpixel((i, 15), rgb('232425'))
    if top:
        for y in range(16):
            for x in range(16): im.putpixel((x, y), rgb('1a1a1a' if 1 < x < 14 and 1 < y < 14 else '55585b'))
    return im


def flat(c, d): return _noise(c, [c, d], [3, 1])[0]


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
        'glass': _paint(['aaaaaaaaaaaa'] + ['a..b.......a', 'a.b.......ba', 'ab.......b.a', 'a.......b..a'] * 2 + ['aaaaaaaaaaaa'], dict(a='b9d6d8', b='e9f6f6')),
    }


def blocks():
    return {'mock_ground': tone('ground', 'd3d1cb', 'cbc9c2', 2), 'mock_slab': slab(), 'mock_water': water(), 'mock_crate': crate(), 'mock_crate_top': crate(True), 'mock_wire': flat('1a1a1a', '232425')}
