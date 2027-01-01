"""Item icons (16x16), their models, and the mod icon: flat pictograms in concrete, steel and ink, one accent at most."""
import os
from PIL import Image
from artkit import Px, CLEAR, tone
from cwlib import ASSETS, rng, save_tex, write_json


def hexa(h): return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4)) + (255,)


INK, STEEL, STEEL_LT, STEEL_DK = tone('ink', 0), tone('steel', 1), tone('steel', 2), tone('steel', 0)
STONE, PALE, WHITE, GREY = tone('concrete', 2), tone('concrete', 4), tone('paper', 0), tone('concrete', 1)
SIGNAL, LIGHT = tone('signal', 0), tone('light', 0)
ITEMS = {}


def item(f):
    ITEMS[f.__name__] = f
    return f


def block(px, x0, y0, x1, y1, c, foot=None):
    """A flat block, its lowest row a tone darker."""
    px.rect(x0, y0, x1, y1, c)
    if foot: px.rect(x0, y1 - 1, x1, y1, foot)


@item
def cog(p):
    """A wheel of square teeth round a square hole."""
    p.rect(4, 4, 12, 12, STEEL); p.rect(6, 1, 10, 15, STEEL); p.rect(1, 6, 15, 10, STEEL)
    for x in (2, 11):
        for y in (2, 11): p.rect(x, y, x + 3, y + 3, STEEL)
    p.rect(6, 6, 10, 10, CLEAR)


@item
def wire_coil(p):
    """One wire wound into a square."""
    for a, b, c, d in ((1, 1, 15, 3), (13, 1, 15, 15), (1, 13, 15, 15), (1, 5, 3, 15), (1, 5, 11, 7), (9, 5, 11, 11), (5, 9, 11, 11)): p.rect(a, b, c, d, STEEL)
    p.rect(1, 1, 3, 3, SIGNAL)


@item
def relay(p):
    """Two contacts and the bar that joins them."""
    block(p, 1, 9, 6, 15, STEEL, INK); block(p, 10, 9, 15, 15, STEEL, INK)
    p.rect(2, 7, 5, 9, STEEL_LT); p.rect(11, 7, 14, 9, STEEL_LT)
    block(p, 1, 2, 15, 5, STONE, GREY); p.rect(7, 5, 9, 7, GREY)


@item
def logic_core(p):
    """Nine cells, one awake."""
    block(p, 1, 1, 15, 15, INK)
    for i in range(3):
        for j in range(3): p.rect(3 + 4 * i, 3 + 4 * j, 5 + 4 * i, 5 + 4 * j, SIGNAL if i == j == 1 else STONE)
    p.rect(6, 6, 10, 10, SIGNAL)


@item
def steel_ingot(p):
    """A short length of beam, end on."""
    block(p, 2, 2, 14, 6, STEEL_LT, STEEL); p.rect(6, 6, 10, 10, STEEL); block(p, 2, 10, 14, 14, STEEL_LT, STEEL_DK)


@item
def motor(p):
    """A round rotor in a square housing, the shaft out to the side."""
    block(p, 1, 2, 12, 14, STONE, GREY)
    p.rect(3, 5, 10, 11, STEEL); p.rect(4, 4, 9, 12, STEEL); p.rect(6, 7, 8, 9, WHITE); p.rect(12, 6, 15, 10, STEEL)


@item
def tar(p):
    """Black, and running."""
    for a, b, c, d in ((1, 2, 15, 7), (2, 7, 5, 12), (7, 7, 10, 15), (12, 7, 14, 10)): p.rect(a, b, c, d, INK)


@item
def resin(p):
    """One drop, set hard."""
    c, d = hexa('b9842f'), hexa('8f6220')
    for a, b, e, f in ((7, 1, 9, 15), (6, 3, 10, 15), (5, 5, 11, 15), (4, 8, 12, 14), (3, 9, 13, 13)): p.rect(a, b, e, f, c)
    for a, b, e, f in ((8, 1, 9, 15), (8, 3, 10, 15), (8, 5, 11, 15), (8, 8, 12, 14), (8, 9, 13, 13)): p.rect(a, b, e, f, d)


@item
def sulfur(p):
    """Three square crystals."""
    y, d = hexa('d8c44a'), hexa('a8952c')
    for x0, y0, x1 in ((1, 8, 5), (6, 2, 10), (11, 6, 15)):
        p.rect(x0, y0, x1, 15, y); p.rect((x0 + x1) // 2, y0, x1, 15, d)


@item
def cell(p):
    """A sealed block with a slit that shows the charge."""
    p.rect(6, 1, 10, 3, STONE); block(p, 3, 3, 13, 15, STEEL, INK); p.rect(7, 5, 9, 13, LIGHT)


@item
def frame(p):
    """A cross-braced window."""
    block(p, 1, 1, 15, 15, STEEL, INK)
    for x in (4, 9):
        for y in (4, 9): p.rect(x, y, x + 3, y + 3, CLEAR)


def bolts(p, xs, w, top, body, tip, clip):
    for x in xs: p.rect(x, top, x + w, 12, body); p.rect(x, top, x + w, top + 3, tip)
    block(p, 1, 11, 15, 15, clip, INK if clip == STEEL else GREY)


@item
def bolt_clip(p): bolts(p, (2, 7, 12), 2, 2, STEEL, STEEL, STONE)


@item
def hard_clip(p): bolts(p, (1, 6, 11), 4, 1, INK, WHITE, STEEL)


CARDS = {  # edge colour and holes (x0, y0, x1, y1) in a 10 x 14 card
    'brass': ('b8892f', [(3, 4, 7, 8)]),
    'verdigris': ('3f9183', [(2, 3, 8, 5), (2, 7, 8, 9)]),
    'iron': ('6c757c', [(2, 3, 4, 5), (6, 3, 8, 5), (2, 7, 4, 9), (6, 7, 8, 9)]),
    'tar': ('111111', [(2, 2, 4, 10), (6, 2, 8, 10)]),
    'volt': ('9b7be0', [(6, 2, 8, 4), (4, 4, 6, 7), (2, 7, 4, 10)]),
    'star': ('e0c56a', [(4, 2, 6, 10), (1, 5, 9, 7)]),
}


def card(edge, holes):
    """A plain paper card with a cut corner, square holes, and a thin edge of its material along the foot."""
    def paint(p):
        p.rect(2, 0, 14, 15, STONE); p.rect(3, 1, 13, 15, WHITE)
        for k in range(3): p.rect(11 + k, k, 14, k + 1, CLEAR); p.set(10 + k, k, STONE) if k else None
        p.set(12, 2, STONE); p.set(13, 3, STONE); p.rect(2, 13, 14, 16, hexa(edge))
        for a, b, c, d in holes: p.rect(3 + a, 1 + b, 3 + c, 1 + d, INK)
    return paint


for _n, _c in CARDS.items(): ITEMS[_n + '_card'] = card(*_c)


@item
def bell_cast(p):
    """A square steel bell."""
    p.rect(6, 1, 10, 3, STEEL_DK); p.rect(4, 3, 12, 11, STEEL); p.rect(4, 3, 12, 4, STEEL_LT); block(p, 2, 10, 14, 13, STEEL, INK); p.rect(7, 13, 9, 15, INK)


@item
def spanner(p):
    """A flat bar with a square jaw."""
    p.rect(6, 5, 10, 15, STEEL); p.rect(3, 1, 6, 8, STEEL); p.rect(10, 1, 13, 8, STEEL); p.rect(5, 5, 11, 8, STEEL); p.rect(7, 12, 9, 14, PALE)


@item
def tuning_fork(p):
    """Two tines and a stem."""
    p.rect(3, 1, 5, 9, STEEL); p.rect(11, 1, 13, 9, STEEL); p.rect(3, 8, 13, 10, STEEL); p.rect(7, 10, 9, 15, STEEL); p.rect(7, 13, 9, 15, SIGNAL)


def icon():
    """128x128, painted at 32: a wall with one tall opening, a square bell hanging in it, a belt at its foot."""
    p = Px(32, 32, tone('concrete', 3))
    for y in range(0, 32, 4): p.rect(0, y, 32, y + 1, tone('concrete', 2.8))
    p.rect(0, 0, 32, 1, tone('concrete', 4)); p.rect(3, 9, 4, 10, tone('concrete', 1.4)); p.rect(28, 9, 29, 10, tone('concrete', 1.4))
    p.rect(8, 4, 24, 25, tone('void', 0))
    p.rect(15, 4, 17, 9, STEEL_LT)                                                       # the hanger
    p.rect(11, 9, 21, 17, tone('concrete', .1)); p.rect(11, 9, 21, 10, tone('concrete', 1.6)); p.rect(9, 17, 22, 19, tone('concrete', 1)); p.rect(15, 19, 17, 21, STEEL_LT)
    p.rect(22, 6, 23, 24, LIGHT)                                                         # the slit
    p.rect(0, 25, 32, 26, tone('concrete', 4)); p.rect(0, 26, 32, 31, STEEL_DK); p.rect(0, 28, 32, 29, tone('concrete', 3)); p.rect(0, 31, 32, 32, tone('concrete', 1))
    for x in (4, 20): p.rect(x, 27, x + 1, 30, WHITE)
    p.rect(9, 25, 14, 30, SIGNAL)
    p.image().resize((128, 128), Image.NEAREST).save(os.path.join(ASSETS, 'icon.png'))


def build():
    for name, paint in ITEMS.items():
        p = Px(16, 16)
        paint(p)
        save_tex(name, p.image(), 'item')
        write_json(f'models/item/{name}.json', {'parent': 'item/generated', 'textures': {'layer0': f'clamorworks:item/{name}'}})
    icon()
