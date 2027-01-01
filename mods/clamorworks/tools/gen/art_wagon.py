"""The Gun Wagon: the crossbow turret's head on an open flat car, with a clip box in front and a stand for a gunner behind."""
import math
from artkit import *
from art_rail import Car, frame, save_icons, _wheels
from items import capsule, poly, rect
from skarn import Art, OFF, Sheets, TAU, clamp, ease, mix, mul, rise, sub, track


class Wagon(Car):
    """A car in the materials of the other cars, and a head in the turret's own (ward = a box painted as skarn.py does it)."""
    sheets, ward, _paint, picture, motion = Sheets('wagon'), Art.box, Art._paint, Art.picture, Art.motion

    def bone(self, *a, **kw):
        b = super().bone(*a, **kw); b.planes = []
        return b


def gun_wagon():
    m = Wagon('gun_wagon', 3, (1.3, 2.8)); b = m.body
    frame(m)
    m.box(b, (1, 5.9, -5), (15, 7, 21), {'side': 'iron', 'u': 'planks', 'd': 'deep'}); m.box(b, (4, 4, -4.5), (12, 5.9, 20.5), 'deep', 'u')
    # armour: slab stone with an iron rim, lower in the middle, where the gun looks out
    for x, i in ((.5, 'e'), (13.5, 'w')):
        for z0, z1, h in ((-5.5, 2, 11), (2, 14, 8.5), (14, 21.5, 11)): m.box(b, (x, 5, z0), (x + 2, h, z1), {'all': 'deep', 'u': 'iron'}, edge='udlr')
        for z0, z1 in ((-5.7, 2.2), (13.8, 21.7)): m.box(b, (x - .2, 11, z0), (x + 2.2, 12, z1), 'iron')
    m.box(b, (2.5, 5, -5.5), (13.5, 11, -4), 'deep', 'we'); m.box(b, (2.7, 11, -5.7), (13.3, 12, -3.8), 'iron', 'we')
    # the clip box: open on top, the clips stand in it
    m.box(b, (2.5, 7, -4), (13.5, 8, 1), 'chest_wood', 'd'); m.box(b, (2.5, 8, .0), (13.5, 11.5, 1), 'chest_wood', 'd')
    m.box(b, (2.6, 8.05, -4), (13.4, 8.05, 0), {'u': 'dark'}, 'nswed')
    for n, x in (('clips', 3), ('clips_2', 6.6), ('clips_3', 10.2)):
        q = m.bone(n, 'body'); m.box(q, (x, 8, -3.4), (x + 2.8, 11, -.6), 'planks', 'd'); m.box(q, (x - .1, 9, -3.5), (x + 2.9, 10, -.5), 'iron', 'ud')
        for i in (0, 1):
            for k in (0, 1): m.box(q, (x + .3 + 1.3 * i, 11, -3 + 1.4 * k), (x + 1.2 + 1.3 * i, 13.5, -2.1 + 1.4 * k), 'plate', 'd')
    # the gunner's stand: a step between two shields, open to the gun
    m.box(b, (2.5, 7, 15), (13.5, 8, 21.5), {'all': 'beam', 'u': 'planks'}, 'd'); m.box(b, (2.5, 5, 20), (13.5, 7, 21.5), 'deep', 'we')
    for x in (.7, 13.8): m.box(b, (x, 12, 15), (x + 1.5, 17, 21), 'iron', 'd')
    m.round(b, (8, 7.5, 8), 'y', 6, 1, 'iron', 1, skip='f')
    m.bone('seat', 'body', (8, 8, 19)); m.bone('wound', 'body', (4, 9, 4))

    # the head, pixel for pixel in the turret's own materials: shorter and a little narrower, 5 px lower
    Y = 19
    yaw = m.bone('yaw', 'body', (8, 13, 8)); m.ward(yaw, (4, 8, 4), (12, 10, 12), 'iron', skip='d')
    for x in (3, 11): m.ward(yaw, (x, 10, 5), (x + 2, 18, 11), 'iron', skip='d'); m.ward(yaw, (x - .5 if x < 8 else x + 1.5, 14, 7), (x if x < 8 else x + 2.5, 17, 9), 'copper')
    pitch = m.bone('pitch', yaw, (8, 20, 8)); bow = m.bone('bow', pitch, (8, 17, 9))
    m.ward(bow, (6, 14, -9), (10, 18, 14), 'limb', faces={'up': 'groove'}); m.ward(bow, (5, 12, 14), (11, 19, 18), 'planks'); m.ward(bow, (7, 9, 11), (9, 14, 13), 'limb', skip='u')
    m.ward(bow, (4, 13, -8), (12, 19, -4), 'iron')
    tip = {}
    for s in (-1, 1):
        x = 8 + 4 * s
        for i, (w, back, deep) in enumerate(((4, 0, 4), (3, 2, 4), (2, 4, 4))): x1 = x + w * s; m.ward(bow, (min(x, x1), 14, -8 + back), (max(x, x1), 18, -8 + back + deep), 'copper' if i == 2 else 'bowwood'); x = x1
        m.ward(bow, (min(x, x - s), 18, -3), (max(x, x - s), 20, -1), 'iron', skip='d'); tip[s] = (x - .5 * s, Y, -2)
    NOCK, LOOSE, LEN = (8, Y, 8), (8, Y, -3), 13

    def along(d, s):
        l = math.hypot(*d); u = mul(d, -s / l)
        return (0, math.degrees(math.asin(clamp(-u[2], -1, 1))), math.degrees(math.atan2(u[1], u[0]))), l / LEN
    for s in (-1, 1): x, y, z = tip[s]; m.ward(m.bone(f'string{(s + 3) // 2}', bow, tip[s]), (min(x, x - LEN * s), y - .5, z - .5), (max(x, x - LEN * s), y + .5, z + .5), 'string')
    a = m.bone('bolt1', bow, (8, Y, -4))
    m.ward(a, (7, Y - 1, -11), (9, Y + 1, 8), 'shaft', skip='n'); m.picture(a, ('....44', '..4444', '555555', '444444', '..3333', '....22'), (7, Y - 3, -17), 'x', 2, 'iron'); m.picture(a, ('..4..4..', '.44..43.', '444..433', '444..433'), (4, Y - 1, -15), 'y', 2, 'iron')
    for p, q in (((5, Y - .5), (7, Y + .5)), ((9, Y - .5), (11, Y + .5)), ((7.5, Y + 1), (8.5, Y + 3))): m.ward(a, (*p, 2), (*q, 8), 'fletch')
    for x in (4.9, 10.1): m.ward(bow, (x, 14, 5.2), (x + 1, 22, 10.8), 'limb', skip='u')
    m.ward(bow, (3, 22, 4), (13, 27, 12), 'planks', faces={'up': 'void'})
    for i, (x, z) in enumerate(((5.5, 6), (10.5, 6), (5.5, 10), (10.5, 10))):
        q = m.bone(f'bolt{i + 2}', bow, (x, 27, z)); m.ward(q, (x - .46, 26, z - .46), (x + .46, 32, z + .46), 'shaft', skip='d'); m.ward(q, (x - 1.5, 28, z - .5), (x + 1.5, 31, z + .5), 'fletch'); m.ward(q, (x - .48, 28.04, z - 1.5), (x + .48, 30.96, z + 1.5), 'fletch')
    for i in range(5): m.bone(f'tube{i + 1}', bow, (8, Y, -10))

    def string(p, k):
        for s in (-1, 1): r, l = along(sub(mix(LOOSE, NOCK, k), tip[s]), s); p[f'string{(s + 3) // 2}'] = {'rot': r, 'scale': (l, 1, 1)}
    seq = (0, .07, .14, .21, .28)

    def fire(t):
        """The turret's own beats: five shots, each bolt out of the box as the one before it leaves."""
        p, n = {}, max(i for i, t0 in enumerate(seq) if t0 <= t); s = t - seq[n]
        kick = sum(track(t - t0, (0, 0), (.02, 1, rise), (.16, 0)) for t0 in seq if t > t0)
        if s < .025: p['bolt1'] = {'pos': (0, 0, -22 * s / .025)}
        else: k = clamp((s - .035) / .03) if n < 4 else clamp((t - .4) / .08); p['bolt1'] = {'pos': (0, 0, 6 * (1 - k)), 'scale': (1, 1, 1) if k > 0 else (OFF,) * 3}
        for i in range(4): p[f'bolt{i + 2}'] = {'pos': (0, -5 * (clamp((t - seq[i] - .02) / .04) - ease((t - .4 - .01 * i) / .07)), 0)}
        string(p, track(s, (0, 1), (.012, 0), (.03, 0), (.062, 1)) if n < 4 else track(s, (0, 1), (.012, 0), (.06, 0), (.13, 1))); p['bow'] = {'pos': (0, 0, 1.2 * kick), 'rot': (1.4 * kick, 0, 0)}
        return p

    def idle(t):
        p = {}; string(p, 1); p['bow'] = {'rot': (.4 * math.sin(TAU * t / 3), 0, 0)}
        return p
    m.motion('fire', .5, fire, 100, loop=False, shots=list(seq)); m.motion('idle', 3., idle, 12)
    m.harm([('w', .1, (-5.5, 21.5), (5, 12)), ('e', 15.9, (-5.5, 21.5), (5, 12)), ('n', -5.95, (.5, 15.5), (5, 12)), ('s', 21.95, (.5, 15.5), (5, 12)), ('u', 7.25, (2, 14), (2, 14))],
           [((-.2, 8, 14.5), (.6, 13, 18.5), 'iron', [('x', 20), ('z', -14)]), ((15.3, 4, 4), (16.2, 8.5, 11), 'iron', [('x', -12), ('z', 18)])],
           [((-.4, 3, 3), (.5, 8, 11), 'iron', [('x', 18), ('z', -28)]), ((15.2, 11, 15), (16.1, 18, 20), 'iron', [('x', -26), ('z', -12)]), ((2.5, 7.4, 1.5), (5.5, 8.2, 6), 'planks', [('x', -20)])])
    m.done()
    m.sheets.write()


def icon(i):
    """The crossbow over a low armoured car, red fletching out of its box."""
    i.part(rect(0, 10, 16, 13), 'deep', 3.4); i.part(rect(0, 8, 5, 12), 'deep', 3); i.part(rect(11, 8, 16, 12), 'deep', 3); i.part(rect(6, 7, 10, 12), 'metal', 3)
    i.part(rect(1, 4, 14, 8), 'planks', 3.4); i.part(rect(7, 1, 12, 5), 'planks', 4.4)
    i.part(rect(3, 1, 6, 10), 'copper', 3); i.dots([(0, 5), (1, 5), (0, 6), (1, 6)], 'metal', 5); i.dots([(1, 4), (1, 7)], 'metal', 3)
    for x in (8, 10): i.dots([(x, 0), (x, 1)], 'spark', 2.6); i.dots([(x, 2)], 'spark', 1.4)
    _wheels(i)


def build():
    gun_wagon(); save_icons({'gun_wagon': icon})
