"""Art for trains, drones, logic and heavy industry (docs/art/{rail,drone,logic,heat}.md). One file each: art_*.py."""
import importlib

PARTS = ('art_rail', 'art_wagon', 'art_drone', 'art_logic', 'art_heat', 'art_nether', 'art_relics', 'art_fx', 'art_charge')


def build():
    for p in PARTS: importlib.import_module(p).build()
