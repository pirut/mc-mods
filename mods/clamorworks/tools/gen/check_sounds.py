"""Measures every sound, since whoever makes them here can't hear them: python3 check_sounds.py [-v] [part of a name ...]

Fails (exit 1) if an event has no file or a file no event, an event no subtitle, sounds.json and world/Sounds.java don't say the same; if a file
clips, isn't heard, isn't as loud as it should be next to the others, is a bare beep or a bare hiss, has silence at an end, clicks where it
loops, or all together are too big. -v prints a line for each file. Needs ffmpeg, as sounds.py does; the JUnit test SoundChecks does the
part without audio in every build.
"""
import glob
import json
import os
import re
import sys

import numpy as np

import sounds as S
from cwlib import ASSETS, HERE
from soundkit import SR, click, decode, loudness, n

MOST = 4_000_000
JAVA = os.path.join(HERE, '../../common/src/main/java/io/github/pirut/clamorworks/world/Sounds.java')
# What is meant to be mostly one clear tone
TONES = {'tool.fork', 'guard.order'}


def third_octaves(x):
    """Share of the energy in bands a third of an octave wide, from 25 Hz up, weighted as the ear does for quiet sounds (A)."""
    f = np.fft.rfftfreq(len(x), 1 / SR)
    p = np.abs(np.fft.rfft(x * np.hanning(len(x)) if len(x) > 8 else x)) ** 2
    g = f ** 2 + 1e-9
    a = 12194 ** 2 * g ** 2 / ((g + 20.6 ** 2) * np.sqrt((g + 107.7 ** 2) * (g + 737.9 ** 2)) * (g + 12194 ** 2))
    p = p * a * a
    edges = 25 * 2 ** (np.arange(0, 30) / 3)
    e = np.array([p[(f >= lo) & (f < hi)].sum() for lo, hi in zip(edges, edges[1:])])
    return edges, e / (e.sum() + 1e-20), (f, p)


def measure(id, x):
    m = {'sec': len(x) / SR, 'peak': np.abs(x).max(), 'lufs': loudness(x, id in S.LOOPS)}
    _, bands, (f, p) = third_octaves(x)
    c = np.cumsum(p) / p.sum()
    m['lo'], m['mid'], m['hi'] = (f[np.searchsorted(c, q)] for q in (0.1, 0.5, 0.9))
    # How many bands it would take if it were spread evenly: 1 is a beep, 15 and more is a hiss over everything
    b = bands[bands > 0]
    m['wide'] = float(np.exp(-(b * np.log(b)).sum()))
    # Of the strongest band, how much sits in its three strongest lines: 1 for a beep, near 0 for noise
    env = np.sqrt(np.convolve(x * x, np.ones(441) / 441, 'same'))
    loud = np.nonzero(env > env.max() * 0.1)[0]
    m['start'], m['tail'] = loud[0] / SR, (len(x) - 1 - loud[-1]) / SR
    m['still'] = float(np.std(env) / (np.mean(env) + 1e-9))
    peaks = np.sort(p)[::-1]
    m['lines'] = float(peaks[:12].sum() / p.sum())
    if id in S.LOOPS:
        m['click'] = click(x)
    return m


def problems(id, m):
    out, loop = [], id in S.LOOPS
    if m['peak'] > 0.985: out.append(f'clips: peak {m["peak"]:.3f}')
    if m['peak'] < 0.02: out.append(f'hardly there: peak {m["peak"]:.3f}')
    if abs(m['lufs'] - S.LOUD[id]) > 1.0: out.append(f'{m["lufs"]:.1f} LUFS, should be {S.LOUD[id]:.1f}')
    if m['wide'] < 1.8 and id not in TONES: out.append(f'a beep: {m["wide"]:.1f} bands')
    if m['lines'] < 0.002 and m['still'] < 0.12: out.append('only an even hiss')
    if m['hi'] < 90: out.append(f'too low for small speakers: 90% under {m["hi"]:.0f} Hz')
    if loop:
        if m['click'] > 1.6: out.append(f'clicks where it loops: {m["click"]:.2f}')
        if m['sec'] < 1.5: out.append('a loop that short is heard as one')
    else:
        if m['start'] > 0.12 and id not in LATE: out.append(f'silent for {m["start"]:.2f} s at the start')
        if m['tail'] > 0.45 + 0.5 * m['sec']: out.append(f'{m["tail"]:.2f} s of next to nothing at the end')
    return out


# These begin softly on purpose
LATE = {'bell.echo', 'skarn.horn', 'skarn.heard', 'skarn.quake', 'colossus.rise', 'colossus.sink', 'colossus.gather', 'howl.full', 'gate.open', 'long_gun.fall', 'colossus.death', 'gate.pass',
        'nest.grow', 'skarn.spire.strike', 'skarn.monolith.idle', 'train.portal', 'echo.send', 'long_gun.load'}


def lists():
    """Events, files, subtitles and Java against each other."""
    out = []
    with open(os.path.join(ASSETS, 'sounds.json'), encoding='utf-8') as f: have = json.load(f)
    with open(os.path.join(ASSETS, 'lang/en_us.json'), encoding='utf-8') as f: lang = json.load(f)
    used = set()
    for id, e in have.items():
        if not e['sounds']: out.append(f'{id}: no files')
        for s in e['sounds']:
            path = os.path.join(ASSETS, 'sounds', s['name'].split(':')[1] + '.ogg')
            used.add(os.path.normpath(path))
            if not os.path.exists(path): out.append(f'{id}: {s["name"]} is missing')
        if not lang.get(e.get('subtitle')): out.append(f'{id}: no subtitle in en_us.json')
    files = {os.path.normpath(p) for p in glob.glob(os.path.join(ASSETS, 'sounds/**/*.ogg'), recursive=True)}
    out += [f'{os.path.relpath(p, ASSETS)}: nobody plays it' for p in sorted(files - used)]
    java, text = {}, open(JAVA, encoding='utf-8').read()
    slider = {'BLOCKS': 'B', 'HOSTILE': 'H', 'PLAYERS': 'P', 'NEUTRAL': 'N', 'MASTER': 'M'}
    for kind, id, source, far in re.findall(r'= (sound|loop)\("([\w.]+)", SoundSource\.(\w+), (\d+)\)', text): java[id] = (kind == 'loop', slider[source], int(far))
    for id, far in re.findall(r'machine\("(\w+)", (\d+)\)', text): java['machine.' + id] = (True, 'B', int(far))
    for kind, *far in re.findall(r'voice\("(\w+)", (\d+), (\d+), (\d+), (\d+), (\d+), (\d+)\)', text):
        for word, f in zip(('step', 'idle', 'strike', 'land', 'hurt', 'death'), far):
            if int(f): java[f'skarn.{kind}.{word}'] = (False, 'H', int(f))
    table = {id: (id in S.LOOPS, S.SLIDER[id], S.RANGE[id]) for id in S.SUBTITLE}
    for id in sorted(set(java) | set(table) | set(have)):
        if id not in java: out.append(f'{id}: not in Sounds.java')
        elif id not in table: out.append(f'{id}: not in the table of sounds.py')
        elif id not in have: out.append(f'{id}: not in sounds.json')
        elif java[id] != table[id]: out.append(f'{id}: Sounds.java says {java[id]}, sounds.py {table[id]}')
    total = sum(os.path.getsize(p) for p in files)
    if total > MOST: out.append(f'{total} bytes together, more than {MOST}')
    print(f'{len(have)} events, {len(files)} files, {total / 1e6:.2f} MB')
    # Loud in Din is loud in the ear
    order = sorted((d, id) for id, d in S.DIN.items() if d > 0 and 'machine.' + id in S.LOUD)
    for (d0, a), (d1, b) in zip(order, order[1:]):
        if d1 > d0 and S.LOUD['machine.' + b] <= S.LOUD['machine.' + a]: out.append(f'{b} makes more Din than {a}, but is no louder')
    return out


def main(args):
    loud = '-v' in args
    only = [a for a in args if a != '-v']
    bad = [] if only else lists()
    for id in S.MAKE:
        if only and not any(o in id for o in only): continue
        for f in S.files(id):
            path = os.path.join(ASSETS, 'sounds', f + '.ogg')
            if not os.path.exists(path): continue
            m = measure(id, decode(path))
            p = problems(id, m)
            bad += [f'{f}: {q}' for q in p]
            if loud:
                print(f'{f:32} {m["sec"]:5.2f} s  peak {m["peak"]:.2f}  {m["lufs"]:6.1f} LUFS  {m["lo"]:5.0f} {m["mid"]:5.0f} {m["hi"]:5.0f} Hz  {m["wide"]:4.1f} bands  lines {m["lines"]:.2f}'
                      + (f'  seam {m["click"]:.2f}' if 'click' in m else '') + ('   <-- ' + '; '.join(p) if p else ''))
    for b in bad: print('  ' + b)
    print('sounds are fine' if not bad else f'{len(bad)} problems')
    return 1 if bad else 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
