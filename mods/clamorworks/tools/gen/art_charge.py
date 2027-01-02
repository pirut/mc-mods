"""The blast charge set into the ground (docs/art/gear.md): the same round ball as its icon, buried to its belt, with the fuse sticking out."""
from cwlib import write_json
from skarn import Art, Sheets


class Charge(Art):
    sheets = Sheets('charge')


def build():
    m = Charge('blast_charge'); b = m.bone('b')
    m.box(b, (4, 0, 5), (12, 2, 11), 'iron', skip='d'); m.box(b, (5, 0, 4), (11, 2, 12), 'iron', skip='d')                # the belt, rounded at its corners
    m.box(b, (5, 2, 5), (11, 4, 11), 'bricks', skip='d', faces={'up': 'polished'})                                        # the ball's top
    m.box(b, (7, 4, 7), (9, 5, 9), 'dark', skip='d'); m.box(b, (8, 5, 8), (9, 6, 10), 'rope', skip='d'); m.box(b, (8, 5, 10), (9, 6, 11), 'lamp')      # the fuse and its spark
    els, texs = m._elements(m.bones)
    write_json('models/block/blast_charge.json', {'ambientocclusion': False, 'textures': {'particle': next(iter(texs.values())), **texs}, 'elements': els}, compact=True)
    write_json('blockstates/blast_charge.json', {'variants': {'': [{'model': 'clamorworks:block/blast_charge', **({'y': y} if y else {})} for y in (0, 90, 180, 270)]}})
    Charge.sheets.write()
