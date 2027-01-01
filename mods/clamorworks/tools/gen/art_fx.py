"""Pictures that code throws into the air for a moment."""
from artkit import Px, tone
from cwlib import save_tex


def star(f):
    """16x16, the same in all four quarters. f(far, near): the longer and the shorter way from the middle, 0..7; gives (ramp, tone) or nothing."""
    c = Px(16, 16)
    for y in range(16):
        for x in range(16):
            dx, dy = (x - 8 if x > 7 else 7 - x), (y - 8 if y > 7 else 7 - y)
            q = f(max(dx, dy), min(dx, dy))
            if q: c.set(x, y, tone(*q))
    return c


def flash_0(a, b):
    """Frame one: a white heart, four long spikes and four short ones."""
    if a + b <= 2: return 'star', 5
    if b == 0: return ('ember', 5) if a <= 4 else ('ember', 4) if a <= 6 else ('ember', 3)
    if a == b: return ('ember', 4) if a <= 3 else ('ember', 3) if a <= 4 else None
    if b == 1 and a <= 3: return 'ember', 5
    if b == 1 and a == 4 or b == 2 and a == 3: return 'ember', 4


def flash_1(a, b):
    """Frame two: the heart is gone, the spikes have come loose and cool down."""
    if b == 0: return {3: ('ember', 5), 4: ('ember', 4), 5: ('ember', 3), 7: ('ember', 2)}.get(a)
    if b == 1: return {4: ('ember', 3)}.get(a)
    if a == b: return {3: ('ember', 4), 4: ('ember', 3)}.get(a)
    if (a, b) == (6, 3): return 'ember', 2


def build():
    for k, f in enumerate((flash_0, flash_1)): save_tex(f'muzzle_flash_{k}', star(f).image())
