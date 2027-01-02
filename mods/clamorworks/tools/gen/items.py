"""Item icons (16x16), their models, and the mod icon. Drawn the way Minecraft draws items: a dark outline in the item's own
hue, light from the top left, four to six tones, a glint. Every icon is built from a few solid shapes laid over each other."""
import math, os
from PIL import Image
from artkit import CLEAR, MATS, Px, RAMP, clusters, tone
from cwlib import ASSETS, rng, save_tex, write_json

RAMP.update({
    'steel': ['20242e', '39404e', '596375', '808b9c', 'aeb9c4', 'e4edf0'], 'gold': ['4f2d0c', '8a5514', 'c08524', 'e6b53c', 'fbdf74', 'fffbd0'],
    'bitumen': ['060508', '121018', '211d2b', '383346', '615b78', 'b9b4d0'], 'amber': ['54210c', '8f430f', 'cc711a', 'f0a132', 'ffd172', 'fff6cf'],
    'sulfur': ['574609', '8c7414', 'c2a829', 'ead64b', 'fbf08c', 'ffffe0'], 'volt': ['2c1850', '4d2c8a', '7d4fd0', 'ab83f2', 'd6bdff', 'f8efff'],
    'star': ['5b5f78', '8b93ab', 'bfc8d6', 'e3eaee', 'fbfcf0', 'ffffff'],
})


class Icon(Px):
    def __init__(self, name, size=16):
        super().__init__(size, size)
        self.r = rng('item ' + name)

    def part(self, mask, ramp, base=3, outline=True, grain=.35):
        """One solid: mask is a set of pixels or a test of pixel centres. Outlined in its own dark tones (darker at the lower
        right), lit along the inside of the upper left edge, shaded along the inside of the lower right edge."""
        n = self.w
        m = mask if isinstance(mask, set) else {(x, y) for x in range(n) for y in range(n) if mask(x + .5, y + .5)}
        m = {(x, y) for x, y in m if 0 <= x < n and 0 <= y < n}
        inside = lambda x, y: (x, y) in m
        rim = {p for p in m if not all(inside(p[0] + a, p[1] + b) for a, b in ((0, -1), (-1, 0), (0, 1), (1, 0)))} if outline else set()
        g = clusters(self.r, n, n, grain, 3, .5)
        for x, y in sorted(m):
            tl, br = not inside(x - 1, y) or not inside(x, y - 1), not inside(x + 1, y) or not inside(x, y + 1)
            if (x, y) in rim: t = .2 if br else 1.2
            else:
                core = m - rim
                tl, br = (x - 1, y) not in core or (x, y - 1) not in core, (x + 1, y) not in core or (x, y + 1) not in core
                t = base + (1.1 if tl and not br else -.9 if br and not tl else 0) + g[y][x]
            self.set(x, y, tone(ramp, t))
        return self

    def dots(self, pts, ramp, t):
        for x, y in pts: self.set(x, y, tone(ramp, t))
        return self

    def rows(self, x0, y0, art, key):
        """Hand-placed pixels: key maps a character to (ramp, tone)."""
        for j, row in enumerate(art):
            for i, ch in enumerate(row):
                if ch in key: self.set(x0 + i, y0 + j, tone(*key[ch]))
        return self


def rect(x0, y0, x1, y1): return {(x, y) for x in range(x0, x1) for y in range(y0, y1)}


def disc(cx, cy, r): return lambda x, y: math.hypot(x - cx, y - cy) < r


def capsule(x0, y0, x1, y1, r):
    def f(x, y):
        dx, dy = x1 - x0, y1 - y0
        k = max(0, min(1, ((x - x0) * dx + (y - y0) * dy) / (dx * dx + dy * dy)))
        return math.hypot(x - x0 - k * dx, y - y0 - k * dy) < r
    return f


def poly(*pts):
    def f(x, y):
        c = False
        for (x0, y0), (x1, y1) in zip(pts, pts[1:] + pts[:1]):
            if (y0 > y) != (y1 > y) and x < (x1 - x0) * (y - y0) / (y1 - y0) + x0: c = not c
        return c
    return f


def either(*fs): return lambda x, y: any(f(x, y) for f in fs)


ITEMS = {}


def item(f):
    ITEMS[f.__name__] = f
    return f


@item
def cog(i):
    """An iron wheel with eight square teeth and a copper bush."""
    i.part((rect(3, 3, 13, 13) | rect(6, 0, 10, 16) | rect(0, 6, 16, 10) | rect(1, 1, 5, 5) | rect(11, 1, 15, 5) | rect(1, 11, 5, 15) | rect(11, 11, 15, 15)), 'metal', 2.9)
    i.part(rect(5, 5, 11, 11), 'copper', 3); i.part(rect(7, 7, 9, 9), 'deep', .6, outline=False)


@item
def wire_coil(i):
    """Copper wire wound on a wooden bobbin, the loose end hanging out."""
    i.part(rect(4, 3, 12, 13), 'copper', 3)
    for y in range(4, 12):
        for x in range(5, 11): i.set(x, y, tone('copper', (4, 2.4)[(y + x // 5) % 2] - (1 if x > 9 else 0)))
    i.part(rect(2, 1, 14, 4), 'planks', 3.2); i.part(rect(2, 12, 14, 15), 'planks', 3.2)
    i.dots([(12, 8), (13, 9), (14, 10)], 'copper', 3.4); i.dots([(12, 9), (13, 10), (14, 11)], 'copper', 1)


@item
def relay(i):
    """An iron arm over a copper winding, on a slab of dark stone; the contact sparks."""
    i.part(rect(0, 11, 16, 15), 'deep', 3.2); i.part(rect(2, 5, 9, 12), 'copper', 3)
    for x in range(3, 8):
        for y in range(6, 11): i.set(x, y, tone('copper', (4, 2.2)[x % 2] - (.9 if y > 9 else 0)))
    i.part(rect(11, 6, 15, 12), 'metal', 2.8); i.part(rect(1, 1, 15, 5), 'metal', 3.1)
    i.dots([(12, 5), (13, 5)], 'glow', 4); i.dots([(11, 5), (14, 5)], 'glow', 2)


@item
def logic_core(i):
    """A tile of deep stone in an iron rim with a diamond eye."""
    i.part(rect(1, 1, 15, 15), 'metal', 2.8); i.part(rect(3, 3, 13, 13), 'deep', 2.6)
    i.part(rect(5, 5, 11, 11), 'diamond', 3); i.dots([(7, 7)], 'diamond', 5)
    for x, y in ((8, 3), (8, 12), (3, 8), (12, 8), (7, 3), (7, 12), (3, 7), (12, 7)): i.set(x, y, tone('diamond', 3 if x + y < 15 else 2))


@item
def steel_blend(i):
    """A heap of iron filings mixed with coal, ready for the furnace."""
    i.part(poly((.4, 14), (3.6, 9.4), (7.6, 5), (11.4, 8.6), (15.6, 14), (13, 15.8), (3, 15.8)), 'metal', 2.6, grain=.9)
    for x, y in ((7, 7), (5, 10), (9, 9), (12, 12), (3, 13), (7, 12), (10, 14), (5, 14)): i.dots([(x, y), (x + 1, y)], 'pitch', 1.6); i.dots([(x, y + 1)], 'pitch', .4); i.set(x, y, tone('pitch', 4))
    for x, y in ((6, 9), (10, 11), (4, 12), (8, 14)): i.set(x, y, tone('metal', 5))


@item
def steel_ingot(i):
    """A heavy bar, seen from one corner."""
    i.part(poly((0, 9), (9, 2), (16, 5), (16, 9), (7, 15.5), (0, 13)), 'steel', 2.4)
    for x in range(16):
        for y in range(16):
            if poly((1.6, 9), (9, 3.2), (14.6, 5.3), (7, 11))(x + .5, y + .5): i.set(x, y, tone('steel', 4 + (.9 if x + y < 11 else 0) - (.7 if x > 10 else 0)))
    i.dots([(8, 6), (9, 6), (8, 7), (7, 7)], 'steel', 2)


@item
def motor(i):
    """Copper windings between two iron bells, a shaft to the side, a stone foot."""
    i.part(rect(2, 12, 13, 16), 'deep', 3); i.part(rect(11, 6, 16, 10), 'steel', 3)
    i.part(rect(4, 2, 11, 13), 'copper', 3)
    for x in range(5, 10):
        for y in range(3, 12): i.set(x, y, tone('copper', (3.9, 2.3)[(x + y) % 2] + (.5 if y < 6 else -.8 if y > 9 else 0)))
    i.part(rect(1, 1, 5, 14), 'metal', 3); i.part(rect(9, 1, 13, 14), 'metal', 3)


@item
def tar(i):
    """A black, heavy glob that shines."""
    i.part(lambda x, y: ((x - 8) / 7.6) ** 2 + ((y - 11) / 4.4) ** 2 < 1 or ((x - 7.5) / 5.4) ** 2 + ((y - 7.5) / 5.9) ** 2 < 1, 'bitumen', 1.9, grain=.5)
    i.dots([(5, 4), (6, 3), (5, 5)], 'bitumen', 5); i.dots([(7, 3), (4, 6), (6, 4), (3, 10)], 'bitumen', 4); i.dots([(10, 11), (11, 10), (12, 12)], 'bitumen', 3)


@item
def resin(i):
    """An amber tear with a bubble in it."""
    i.part(lambda x, y: math.hypot(x - 8, y - 10) < 5.7 or (y < 10 and y > 0 and abs(x - 8) < y * .58), 'amber', 3)
    i.dots([(8, 11), (9, 12), (9, 11), (10, 11), (9, 10), (10, 10), (8, 12)], 'amber', 4); i.dots([(5, 9), (6, 8)], 'amber', 5); i.dots([(10, 9)], 'amber', 1.6)


@item
def sulfur(i):
    """A cluster of yellow crystals on a bit of stone."""
    i.part(rect(1, 12, 15, 16) | rect(3, 11, 13, 12), 'tuff', 2.6)
    for a, b, c, d, e in (((1, 13), (1, 7), (3, 4), (6, 7), (6, 13)), ((10, 13), (10, 8), (13, 5), (15.5, 8), (15, 13)), ((5, 14), (5, 4), (8, 0), (11, 4), (11, 14))):
        i.part(poly(a, b, c, d, e), 'sulfur', 3)
        for y in range(int(c[1]) + 3, int(e[1]) - 1): i.set(int(c[0]) + 1, y, tone('sulfur', 2))
    i.dots([(7, 4), (7, 5), (3, 8), (12, 9)], 'sulfur', 5)


@item
def cell(i):
    """A copper jar with iron ends and a glowing window."""
    i.part(rect(6, 0, 10, 4), 'metal', 3.2); i.part(rect(3, 4, 13, 14), 'copper', 3); i.part(rect(2, 2, 14, 6), 'metal', 3); i.part(rect(2, 12, 14, 16), 'metal', 2.8)
    i.part(rect(6, 6, 10, 12), 'glow', 3); i.dots([(7, 7), (7, 8)], 'glow', 5); i.dots([(4, 9)], 'green', 2); i.dots([(4, 10), (11, 11)], 'green', 1)


@item
def frame(i):
    """A braced iron machine frame with bolted stone corners."""
    i.part(either(capsule(4, 12, 12, 4, 1.5), capsule(4, 4, 12, 12, 1.5)), 'steel', 3)
    i.part(rect(1, 1, 15, 15) - rect(5, 5, 11, 11), 'metal', 3)
    for x in (0, 11):
        for y in (0, 11): i.part(rect(x, y, x + 5, y + 5), 'deep', 3.2); i.dots([(x + 2, y + 2)], 'metal', 4)


def clip(i, heads, shaft, ramp, t, band):
    """Bolts standing in a holder, points up. heads: (left edge, top, rows of the head) for every bolt."""
    for x0, top, rows, key in heads:
        n = len(rows[0])
        i.part(rect(x0 + n // 2 - 1 - (n % 2 == 0) * 0, top + len(rows) - 1, x0 + n // 2 + 1 + n % 2, 13), *shaft, outline=False, grain=.2); i.rows(x0, top, rows, key)
    i.part(rect(0, 10, 16, 16), ramp, t)
    for x in range(1, 15): i.set(x, 12, tone(band[0], band[1] + (1 if x < 5 else 0))); i.set(x, 13, tone(band[0], band[1] - 1.6))


@item
def bolt_clip(i):
    """Stone: three bolts with blunt heads of knapped stone, in a wooden holder."""
    k = {'k': ('stone', 0), 'a': ('stone', 5), 'b': ('stone', 3), 'c': ('stone', 1.4)}
    clip(i, [(x, 4, ('.kkk', 'kabk', 'kbck', 'kbck', 'kkkk'), k) for x in (1, 6, 11)], ('planks', 3.4), 'planks', 3, ('stone', 3))


@item
def hard_clip(i):
    """Iron: four slim bolts with long bright points, in an iron holder."""
    k = {'k': ('metal', 0), 'a': ('metal', 5), 'b': ('metal', 3)}
    clip(i, [(x, 1, ('.a.', '.a.', 'kab', 'kab', 'kab', 'kab', 'kkk'), k) for x in (0, 4, 8, 12)], ('planks', 3), 'metal', 2.4, ('metal', 4))


@item
def diamond_clip(i):
    """Diamond: three big barbed arrow heads, in a holder of deep stone with a diamond band."""
    k = {'k': ('diamond', 0), 'a': ('diamond', 5), 'b': ('diamond', 3), 'c': ('diamond', 1.6)}
    clip(i, [(x, y, ('..k..', '.kak.', '.kak.', 'kabck', 'kabck', 'kabck', 'kkckk'), k) for x, y in ((0, 2), (11, 2), (5, 0))], ('steel', 3), 'deep', 2.4, ('diamond', 3.4))


@item
def netherite_clip(i):
    """Netherite: two broad leaf blades, near black, gold down the middle and hot at the edge, in a holder of gold."""
    k = {'k': ('scrap', 0), 'a': ('scrap', 4.6), 'b': ('scrap', 2.6), 'g': ('gild', 4), 'h': ('ember', 3.6), 'w': ('ember', 5)}
    clip(i, [(x, 0, ('...w...', '..hgh..', '.hagbh.', '.hagbh.', 'haagbbh', 'haagbbh', '.hagbh.', '..hgh..', '...k...'), k) for x in (1, 8)], ('gild', 2.4), 'scrap', 2.8, ('gild', 3.4))


@item
def ember_shell(i):
    """A fat pointed shell, black, on a copper foot. It has split, and the ember in its heart glares through the cracks."""
    i.part(poly((8, -.6), (10.2, 2), (13, 4.6), (14.6, 8), (14.6, 14), (1.4, 14), (1.4, 8), (3, 4.6), (5.8, 2)), 'basalt', 3.4)
    i.part(rect(2, 13, 14, 16), 'copper', 3)
    i.dots([(5, 4), (4, 5), (4, 6), (3, 7), (6, 3)], 'basalt', 5)
    hot = {(7, 7): 5, (8, 7): 5, (7, 8): 5, (8, 8): 5, (7, 9): 5, (8, 9): 5, (6, 8): 4, (9, 8): 4, (7, 6): 4, (8, 10): 4, (6, 7): 4, (9, 9): 4, (6, 9): 4, (9, 7): 4,       # the heart
           (7, 5): 4, (8, 4): 3, (8, 3): 2, (10, 7): 3, (11, 6): 3, (12, 6): 2, (10, 10): 3, (11, 11): 3, (12, 11): 2, (5, 9): 3, (4, 10): 3, (3, 10): 2, (7, 11): 3, (6, 12): 2, (5, 7): 3, (8, 5): 3}
    for (x, y) in hot:
        for a, b in ((1, 0), (0, 1), (-1, 0), (0, -1)):
            if (x + a, y + b) not in hot and hot[x, y] > 2 and 2 < x + a < 13 and y + b < 13: i.set(x + a, y + b, tone('ember', .6))
    for (x, y), t in hot.items(): i.set(x, y, tone('ember', t))
    i.dots([(7, 7), (8, 7), (7, 8), (8, 8)], 'star', 5)


CARDS = {  # material of the edge, its tone, holes in a 10 x 8 field
    'brass': ('gold', 2.9, ['..........', '.##....##.', '.##....##.', '..........', '..........', '....##....', '....##....', '..........']),
    'verdigris': ('green', 1.9, ['..........', '.########.', '..........', '..........', '.########.', '..........', '..........', '..........']),
    'iron': ('metal', 2.9, ['.##....##.', '.##....##.', '..........', '..........', '.##....##.', '.##....##.', '..........', '..........']),
    'tar': ('bitumen', 2.4, ['.##.##.##.', '.##.##.##.', '.##.##.##.', '.##.##.##.', '.##.##.##.', '.##.##.##.', '..........', '..........']),
    'volt': ('volt', 3, ['......##..', '.....##...', '....##....', '...#####..', '.....##...', '....##....', '...##.....', '..........']),
    'echo': ('echo', 2.6, ['..######..', '.##....##.', '.#..##..#.', '.#..##..#.', '.##....##.', '..######..', '..........', '..........']),
    'star': ('star', 3, ['....##....', '....##....', '.########.', '..######..', '...####...', '..##..##..', '..#....#..', '..........']),
}


def card(ramp, t, holes):
    """A stiff paper card with a clipped corner, its holes, and a bound edge of the material it is named for."""
    def draw(i):
        i.part(rect(2, 1, 14, 15) - {(13, 1), (12, 1), (13, 2)}, 'paper', 3, grain=.25)
        for y, row in enumerate(holes):
            for x, ch in enumerate(row):
                if ch == '#': i.set(3 + x, 3 + y, tone('leather', .3 if y and holes[y - 1][x] == '#' else 0))
                elif y and holes[y - 1][x] == '#': i.set(3 + x, 3 + y, tone('paper', 4.4))
        i.part(rect(1, 11, 15, 16), ramp, t); i.dots([(3, 13), (12, 13)], ramp, t + 1.9); i.dots([(4, 13), (13, 13)], ramp, t - 1.5)
    return draw


for _n, _c in CARDS.items(): ITEMS[_n + '_card'] = card(*_c)


@item
def bell_cast(i):
    """A raw bell, rough from the mould, with a mould seam and its clapper."""
    i.part(rect(6, 13, 10, 16), 'metal', 2.4); i.part(rect(6, 0, 10, 4), 'gold', 2.6)
    i.part(rect(4, 2, 12, 6) | rect(3, 4, 13, 11) | rect(1, 10, 15, 14), 'gold', 3)
    i.dots([(5, 4), (5, 5), (4, 6), (4, 7), (5, 8), (4, 8)], 'gold', 5); i.dots([(8, y) for y in range(3, 11)], 'gold', 2); i.dots([(x, 10) for x in range(4, 12)], 'gold', 1.6)


@item
def spanner(i):
    """An iron spanner with a wrapped grip."""
    i.part(capsule(3, 13, 10, 6, 1.9), 'metal', 3)
    i.part(lambda x, y: math.hypot(x - 11.2, y - 4.8) < 4.8 and not ((x - 11.2) - (y - 4.8) > -.4 and abs((x - 11.2) + (y - 4.8)) < 1.5), 'metal', 3)
    i.part(capsule(3, 13, 6.4, 9.6, 2.1), 'leather', 3); i.dots([(3, 11), (5, 10), (4, 13), (6, 11)], 'leather', 1)


@item
def tuning_fork(i):
    """An iron fork on a copper stem."""
    i.part(either(capsule(4.6, 7.4, 10.6, 1.4, 1.25), capsule(8.6, 11.4, 14.6, 5.4, 1.25), capsule(4.6, 7.4, 8.6, 11.4, 1.45)), 'metal', 3.2)
    i.part(capsule(2.2, 13.8, 5.6, 10.4, 1.7), 'copper', 3)


def icon():
    """128x128, painted at 64 and doubled: a gold bell in a stone arch over a diamond belt, on a wall of dark brick."""
    n, p = 64, Px(64, 64)
    lay = lambda m, x0, y0, w, h, soft=(1, 1): _lay(p, m, x0, y0, w, h, soft)
    lay('deep_bricks', 0, 0, n, n)
    lay('dark', 14, 12, 36, 36); lay('tuff_bricks', 6, 10, 8, 38); lay('tuff_bricks', 50, 10, 8, 38); lay('stone', 2, 2, 60, 10); lay('iron', 28, 10, 8, 6)
    half = lambda y: 6 + 7 * min(1, max(0, (y - 16) / 6)) ** .6 + 5 * max(0, (y - 26) / 14) ** 2.4
    for y in range(16, 41):
        h = int(half(y))
        for x in range(32 - h, 32 + h):
            u = (x + .5 - 32) / h
            t = 2.9 + (1.9 if -.62 < u < -.3 else .9 if -.75 < u < -.15 else 0) - (1.6 if u > .62 else .8 if u > .3 else 0) + (.9 if y in (22, 36) else -1 if y in (23, 37) else 0)
            if x in (32 - h, 31 + h) or y in (16, 40): t = .3 if u > 0 or y == 40 else 1.1
            p.set(x, y, tone('gold', t))
    lay('iron', 29, 41, 6, 5)
    lay('belt', 0, 48, n, 6); lay('deep', 0, 54, n, 8); lay('diamond', 0, 52, n, 3)
    for x in range(4, 64, 16):
        for k in range(3): lay('diamond', x + k * 4, 57, 2, 2)
    for x0 in range(2, 64, 16): lay('diamond', x0, 48, 5, 4)
    lay('copper', 38, 42, 9, 7)
    for k in range(n):  # a dark border
        for q in (0, 63): p.set(k, q, tone('deep', 0)); p.set(q, k, tone('deep', 0))
    p.image().resize((128, 128), Image.NEAREST).save(os.path.join(ASSETS, 'icon.png'))


def _lay(p, m, x0, y0, w, h, soft):
    """Paints a block material straight onto the icon, with its edges lit."""
    c = MATS[m](w, h, x0 % 16, y0 % 16, rng(f'icon {m} {x0} {y0}'))
    for x in range(w): c.add(x, 0, soft[0]); c.add(x, h - 1, -soft[1])
    for y in range(h): c.add(0, y, soft[0] * .7); c.add(w - 1, y, -soft[1] * .8)
    q = c.px()
    for y in range(h):
        for x in range(w): p.set(x0 + x, y0 + y, q.p[y][x])


def build():
    for name, paint in ITEMS.items():
        i = Icon(name)
        paint(i)
        save_tex(name, i.image(), 'item')
        parent = 'item/handheld' if name in ('spanner', 'tuning_fork') else 'item/generated'
        write_json(f'models/item/{name}.json', {'parent': parent, 'textures': {'layer0': f'clamorworks:item/{name}'}})
    icon()
