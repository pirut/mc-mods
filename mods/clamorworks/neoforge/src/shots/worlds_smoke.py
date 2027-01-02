#!/usr/bin/env python3
"""CI only: the same as server_smoke.py in worlds whose land is kept in cubes, with Chunks3 and Axis Mundi as this repo builds them in
run/mods. NeoForge only.

- An Axis Mundi world, where the Nether, the Overworld and the End are one level: the ore near the start, when attacks come and whether they
  arrive, the same down in its Nether, every part of the demo, a swarm, a stop and a start.
- A Cubic world of Chunks3, whose land is made without asking mods, as on Earth Platform's: whether ore, oil and nests have been sown in it, the same
  attacks, and the vault 3000 blocks up, counted again after a restart: a height at which two places 4096 blocks apart must not be mixed up.

Earth Platform itself needs the real Earth's maps from the network, and isn't started here.

Usage, from the repo root, with the jars in mods/clamorworks/neoforge/run/mods: python3 mods/clamorworks/neoforge/src/shots/worlds_smoke.py LOG_FILE
"""
import os
import re
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import server_smoke as s  # noqa: E402

AXIS, CUBIC = 'axismundi:world', 'minecraft:overworld'
AXIS_SEED, CUBIC_SEED = '1729', 'cubes'
# About the height of the ground, and where the demo and the vault stand
GROUND, HIGH, PEAK = 80, 200, 3000
# In the caves of Axis Mundi's Nether, which lies from -400 to -273
DEEP = -350
LAND_LIMIT_S, SOWN_LIMIT_S = 420, 420


class In:
    """Gives every command in one level, and has land loaded round a height: these worlds don't load whole columns."""

    def __init__(self, rcon, level, y):
        self.rcon, self.level, self.y = rcon, level, y

    def cmd(self, command):
        if command.startswith('forceload'): command = f'execute positioned 0 {self.y} 0 run {command}'
        return self.rcon.cmd(f'execute in {self.level} run {command}')


def world(land, problems, *wanted):
    answer = land.cmd('clamorworks world')
    for w in wanted:
        if w not in answer: problems.append(f'{land.level}: no {w} in: {answer}')
    return answer


def boxes(answer):
    """Where the lodes near the start should be, as corners for forceload."""
    return [f'{int(x) - 12} {int(z) - 12} {int(x) + 12} {int(z) + 12}' for x, z in re.findall(r'at:(-?\d+),-?\d+,(-?\d+);', answer)]


def ore(land, proc, seed, problems):
    """Has the land of the four lodes loaded, waits until they are there, and looks at them as in any other world."""
    end = time.monotonic() + LAND_LIMIT_S
    while True:
        places = boxes(land.cmd('clamorworks lodes check'))
        if len(places) == 4 or time.monotonic() > end or proc.poll() is not None: break
        time.sleep(5)
    for p in places: land.cmd(f'forceload add {p}')
    while time.monotonic() < end and proc.poll() is None:
        time.sleep(10)
        found = re.findall(r'blocks:(\d+)/(\d+)', land.cmd('clamorworks lodes check'))
        if len(found) == 4 and all(int(a) >= int(b) * 0.9 for a, b in found): break
    s.lodes(land, seed, problems)
    for p in places: land.cmd(f'forceload remove {p}')


def nether(rcon, proc, problems):
    """The nests in the Nether under the Overworld: has the land of the nearest ones loaded first, as only what is there can be looked at."""
    land = In(rcon, AXIS, DEEP)
    check = f'execute positioned 0 {DEEP} 0 run clamorworks lodes check'
    nests = re.findall(r'nest_\d=at:(-?\d+),-?\d+,(-?\d+);', land.cmd(check))
    places = ['-48 -48 48 48'] + [f'{int(x) - 52} {int(z) - 52} {int(x) + 52} {int(z) + 52}' for x, z in nests]
    for p in places: land.cmd(f'forceload add {p}')
    end = time.monotonic() + LAND_LIMIT_S
    while time.monotonic() < end and proc.poll() is None:
        time.sleep(10)
        answer = land.cmd(check)
        found = re.findall(r';geodes:(\d+)/(\d+);\w+:(\d+)/(\d+)', answer)
        if 'camp=' in answer and found and all(int(a) >= max(5, int(b) * 0.8) and int(c) >= int(d) * 0.85 for a, b, c, d in found): break
    s.cinder(rcon, problems, AXIS, DEEP)
    for p in places: land.cmd(f'forceload remove {p}')


def axis(rcon, proc, problems, lines):
    land = In(rcon, AXIS, GROUND)
    world(land, problems, 'land=cubes', 'lands=3', 'nests=true')
    ore(land, proc, AXIS_SEED, problems)
    s.first_wave(land, AXIS_SEED, problems)
    nether(rcon, proc, problems)
    land.y = HIGH
    s.demo(land, proc, problems)
    s.swarm(land, problems)


def axis_again(rcon, proc, problems, lines):
    """The demo's land is still to be loaded: it has to come back without an error, and run."""
    time.sleep(60)
    world(In(rcon, AXIS, HIGH), problems, 'land=cubes', 'lands=3', 'nests=true')


def sown(land, proc, problems):
    """Land round the start, 32 by 32 chunks of it: among so many there are ore and at least one field of nests."""
    start = re.search(r'start=(-?\d+),(-?\d+)|$', land.cmd('clamorworks forecast'))
    if not start[1]: return problems.append('no start in the forecast')
    x, z = (int(start[i]) >> 4 for i in (1, 2))
    squares = [f'{(x + dx) * 16} {(z + dz) * 16} {(x + dx + 15) * 16} {(z + dz + 15) * 16}' for dx in (-32, 16) for dz in (-32, 16)]
    put, kinds = {}, set()
    for q in squares:
        land.cmd(f'forceload add {q}')
        before, still, end = -1, 0, time.monotonic() + SOWN_LIMIT_S / len(squares)
        while time.monotonic() < end and proc.poll() is None and still < 3:
            time.sleep(8)
            answer = land.cmd('clamorworks world')
            n = int(re.search(r'chunks_sown=(\d+)|$', answer)[1] or 0)
            still = still + 1 if n == before else 0
            before = n
            put = dict(re.findall(r'(\w+)=(\d+)', re.search(r'put=\{(.*?)\}|$', answer)[1] or ''))
        land.cmd(f'forceload remove {q}')
        kinds |= set(put)
    print(f'sown: {put}', flush=True)
    for kind in ('home_lodes', 'geode'):
        if kind not in kinds: problems.append(f'no {kind} has been sown in a thousand chunks: {put}')
    if sum(k in kinds for k in ('lode_iron', 'lode_copper', 'lode_coal', 'lode_stone', 'seep')) < 3: problems.append(f'hardly any ore has been sown in a thousand chunks: {put}')
    world(land, problems, 'nests=true')


VAULT = s.VAULT.replace(f' {HIGH} ', f' {PEAK} ')


def cubic(rcon, proc, problems, lines):
    land = In(rcon, CUBIC, GROUND)
    world(land, problems, 'land=cubes', 'lands=1', 'starts=1')
    ore(land, proc, CUBIC_SEED, problems)
    sown(land, proc, problems)
    s.first_wave(land, CUBIC_SEED, problems)
    land.y = PEAK
    land.cmd('forceload add -48 -96 47 15')
    time.sleep(15)
    answer = land.cmd(f'{VAULT} vault')
    if s.BAD.search(answer) or 'could not be built' in answer: problems.append(f'demo vault: {answer}')
    time.sleep(10)
    s.works(land, proc, 'clamorworks demo check vault', s.VAULT_LIMIT_S)
    time.sleep(10)
    answer = land.cmd('clamorworks demo check vault')
    if 'works=true' not in answer: problems.append(f'the vault {PEAK} blocks up is not as it was filled, before any restart: {answer}')


def cubic_again(rcon, proc, problems, lines):
    land = In(rcon, CUBIC, PEAK)
    answer = world(land, problems, 'land=cubes', 'starts=1', 'nests=true')
    if int(re.search(r'chunks_sown=(\d+)|$', answer)[1] or 0) < 500: problems.append(f'after a restart nobody knows which land has been sown: {answer}')
    answer = s.works(land, proc, f'{VAULT} recount', s.VAULT_LIMIT_S)
    if 'works=true' not in answer: problems.append(f'{PEAK} blocks up, after a restart something is missing or doubled: {answer}')
    land.y = GROUND
    ore(land, proc, CUBIC_SEED, problems)


def main():
    log = sys.argv[1]
    config = os.path.join(s.RUN, 'config')
    os.makedirs(config, exist_ok=True)
    # Room for a thousand chunks with nobody there
    with open(os.path.join(config, 'chunks3-server.properties'), 'w', encoding='utf-8') as f:
        f.write('chunkLoaderCubeLimit=30000\n')
    s.MORE['level-type'] = 'axismundi\\:axis_mundi'
    problems = s.serve(AXIS_SEED, log, 'w', axis)
    problems += s.serve(AXIS_SEED, log, 'a', axis_again, again=True)
    s.MORE['level-type'] = 'chunks3\\:cubic'
    problems += s.serve(CUBIC_SEED, log, 'a', cubic)
    problems += s.serve(CUBIC_SEED, log, 'a', cubic_again, again=True)
    if problems:
        for p in problems: print(f'::error::{p}')
        sys.exit(1)
    print('ok: in an Axis Mundi and a Cubic world the ore near the start is there, attacks come and arrive, the demo works, land is sown, and '
          'nothing was lost over a restart')


if __name__ == '__main__':
    main()
