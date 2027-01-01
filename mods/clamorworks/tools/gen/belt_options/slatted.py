"""Another look for the belts, not in use: put this in place of INSET, cloth, end_tone and body_tone in belts.py."""
RAMP.update({'slab_stone': fine('434245', '85837f', 9), 'slab_iron': fine('3d424b', '8b939b', 9), 'slab_diamond': fine('25242d', '5d5d69', 9)})
INSET = 1
ROLLER = ((.9, 2.6, 1.0), (2.5, 1.9, .8), (.9, .9, .2))


def cloth(t, x, y):
    """Four slats a block in the tier's own stuff, narrow joints between, a small arrow cut into every fourth."""
    ramp, row, k = f'slab_{t}', y % 4, y // 4
    if row == 3: return ramp, .6
    g = wrap(f'slat {t} {k}', amp=1.1, share=.35, run={'stone': 3, 'iron': 8, 'diamond': 4}[t])[x]
    tn = (6.2, 5.0, 3.9)[row] + (0, -.5, .2, -.2)[k] + g * (.9 if t == 'stone' else .6)
    if x in (2, 13): tn -= 2.2
    if t == 'diamond' and x in (4, 11): return 'rail_diamond', (2.6, 2.0, 1.2)[row]
    if k == 2 and 7 - row <= x < 9 + row: return ramp, (1.6, 2.0, 2.4)[row]
    return ramp, tn


def end_tone(t, x, row):
    return f'slab_{t}', (6, 4.4, 2.2, .2)[max(0, min(3, row))]


def body_tone(t, x, row):
    a = x % 8 - 2
    if 0 <= a < 3: return 'rail_iron', ROLLER[row][a] - .9
    return 'deep', (.6, 1.3, 1.6)[row]
