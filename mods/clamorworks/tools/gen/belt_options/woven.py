"""Another look for the belts, not in use: put this in place of INSET, cloth, end_tone and body_tone in belts.py."""
RAMP['cloth'] = fine('352e29', '75685c', 12)
INSET = 1
ROLLER = ((.9, 2.6, 1.0), (2.5, 1.9, .8), (.9, .9, .2))


def cloth(t, x, y):
    """Warm grey-brown cloth: an even weave of two close tones, a soft rib every 4 px (every other one a little stronger, which
    keeps the eye from losing it at speed), a stitched hem, one small quiet arrowhead."""
    if x in (2, 13): return 'cloth', 1.4 + .8 * (y % 2)                       # the hem, in the rails' shade
    if x in (3, 12): return 'cloth', 7.4 if y % 4 in (1, 2) else 3.2          # its stitches
    tn = 4.2 + (.9 if (x + y) % 2 else 0) + wrap(f'slub {y}', amp=.8, share=.12, run=3)[x]
    patch = 4 <= x < 12 and 8 <= y < 14
    if patch:
        head = {9: 1, 10: 2, 11: 3, 12: 3}.get(y, 0)
        return 'cloth', 8.3 if 8 - head <= x < 8 + head and not (y == 12 and x in (7, 8)) else tn
    return 'cloth', tn + {0: 2.2, 1: -2.0, 4: 1.2, 5: -1.3, 8: 2.2, 9: -2.0, 12: 1.2, 13: -1.3}.get(y, 0)


def end_tone(t, x, row):
    return 'cloth', (7, 5.2, 2.4, 0)[max(0, min(3, row))] + (.9 if x % 2 and row < 2 else 0)


def body_tone(t, x, row):
    """A dark recess; in it the round end of a roller every 8 px."""
    a = x % 8 - 2
    if 0 <= a < 3: return 'rail_iron', ROLLER[row][a] - .9
    return 'deep', (.6, 1.3, 1.6)[row]
