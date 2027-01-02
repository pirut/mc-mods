#!/usr/bin/env python3
"""CI only: starts Clamorworks on a dedicated server (Gradle's runServer, for the loader in CLAMORWORKS_LOADER), builds every
part of the demo over RCON, waits until each does what it should, sends a big swarm and measures what it costs, makes every
recipe once, lets pipes and cables of other mods loose on our blocks and stops the server. Then it starts it in another new
world, builds the vault there, stops it in the middle of things, starts it once more and counts again. In both worlds it looks
whether the lodes near the spawn are there. Fails on a part that doesn't work, a slow swarm, a recipe that gives something else
than it says, a thing lost or doubled over the restart or by a pipe, a missing lode, a crash or any logged error that names the
mod.

Usage, from the repo root: python3 mods/clamorworks/neoforge/src/shots/server_smoke.py LOG_FILE
"""
import os
import re
import secrets
import signal
import socket
import struct
import subprocess
import sys
import threading
import time

HERE = os.path.dirname(os.path.abspath(__file__))
NEOFORGE = os.path.normpath(os.path.join(HERE, '../..'))
ROOT = os.path.normpath(os.path.join(NEOFORGE, '../../..'))
LOADER = os.environ.get('CLAMORWORKS_LOADER', 'neoforge')
sys.path.insert(0, os.path.join(ROOT, 'mods/clamorworks/shots'))
import traces  # noqa: E402

RUN = os.path.join(NEOFORGE, 'run') if LOADER == 'neoforge' else os.path.join(ROOT, 'mods/clamorworks/fabric/run-server')
PORT, RCON_PORT = 25599, 25598
START_LIMIT_S, STOP_LIMIT_S, WORKS_LIMIT_S, RECIPES_LIMIT_S = 900, 120, 420, 420
OTHERS_LIMIT_S = 150
TEAMS_LIMIT_S = 120
# For the gates a minute may pass until the land in the Nether is let go; the train goes there and back
GATES_LIMIT_S, CROSSING_LIMIT_S = 150, 240
CHOIR_LIMIT_S, SEAM_LIMIT_S = 240, 300
PARTS = ('factory', 'logic', 'heat', 'trains', 'drones', 'gear', 'express', 'nether', 'gates')
# What the swarm may take of a server tick on average, in milliseconds, with this many Skarn
SWARM, SWARM_LIMIT_MS = 800, 12.0
# The world of the demo and that of the vault; the lodes near the spawn are looked for in both
SEED, VAULT_SEED = 'clamor', '20270101' if LOADER == 'neoforge' else '-77'
VAULT_LIMIT_S = 90
LODES = ('lode_iron', 'lode_copper', 'lode_coal', 'lode_stone')
# From the spawn to the middle of each, in blocks: they lie within 190 of where the world starts, and the spawn is a few chunks from there
LODE_LIMIT = 240
# Seconds for an attack to walk from the nearest nests to the start of the world
WAVE_LIMIT_S = 240
# The same in the Nether, where the way through the caves is longer and partly has to be dug
CINDER_LIMIT_S = 300

# More lines for server.properties: worlds_smoke.py asks for other kinds of worlds
MORE = {}
# What a preset sets, and something else
SETTINGS = ('skarn', 'swarm', 'swarm_cap', 'reactor_blast', 'train_chunks', 'train_chunk_cap')

# In what a command answers
BAD = re.compile(r'Unknown|Incorrect|unexpected error|not loaded', re.IGNORECASE)


class Rcon:
    def __init__(self, password):
        # Long: a command may have to wait for new land
        self.sock = socket.create_connection(('127.0.0.1', RCON_PORT), timeout=300)
        self.n = 0
        if self._send(3, password)[0] == -1:
            raise RuntimeError('RCON login refused')

    def _send(self, kind, body):
        self.n += 1
        payload = struct.pack('<ii', self.n, kind) + body.encode() + b'\0\0'
        self.sock.sendall(struct.pack('<i', len(payload)) + payload)
        data = self._read(struct.unpack('<i', self._read(4))[0])
        return struct.unpack('<i', data[:4])[0], data[8:-2].decode('utf-8', 'replace')

    def _read(self, n):
        buf = b''
        while len(buf) < n:
            part = self.sock.recv(n - len(buf))
            if not part:
                raise RuntimeError('RCON connection closed')
            buf += part
        return buf

    def cmd(self, command):
        answer = self._send(2, command)[1]
        print(f'> {command}\n{answer}', flush=True)
        return answer


def prepare(seed, again):
    """A fresh normal world (so the ore and nest features run), or the one it made before; with RCON on for this run only."""
    os.makedirs(RUN, exist_ok=True)
    world = os.path.join(RUN, f'smoke{seed}')
    if os.path.isdir(world) != again: raise SystemExit(f'{world} is {"not there" if again else "there already: this needs new worlds"}')
    password = secrets.token_hex(12)
    with open(os.path.join(RUN, 'eula.txt'), 'w') as f:
        f.write('eula=true\n')
    props = {
        'online-mode': 'false', 'server-ip': '127.0.0.1', 'server-port': PORT, 'level-name': f'smoke{seed}', 'level-seed': seed,
        'enable-rcon': 'true', 'rcon.port': RCON_PORT, 'rcon.password': password, 'broadcast-rcon-to-ops': 'false',
        'view-distance': '6', 'simulation-distance': '6', 'max-tick-time': '-1', 'spawn-protection': '0',
    }
    props.update(MORE)
    with open(os.path.join(RUN, 'server.properties'), 'w') as f:
        f.writelines(f'{k}={v}\n' for k, v in props.items())
    return password


def demo(rcon, proc, problems):
    """Everything side by side, high above the terrain so nothing is cut: it lies north of the spot, x -117..118, z -202..-2."""
    # Several calls: one may cover 256 chunks at most
    rcon.cmd('forceload add -112 -96 63 15')
    rcon.cmd('forceload add -112 -224 63 -97')
    # The nether part lies to the right of the trains, x 64..118, z -130..-102, and the gates behind that, x 62..114, z -174..-142
    rcon.cmd('forceload add 64 -192 127 -97')
    time.sleep(30)
    # Whoever is left of the first wave, and what lives here, would be counted with the swarm
    rcon.cmd('kill @e[type=!player]')
    answer = rcon.cmd('execute positioned 0 200 0 rotated 180 0 run clamorworks demo all')
    if BAD.search(answer) or 'could not be built' in answer: problems.append(f'demo all: {answer}')
    # Ore has to travel the whole line before the first card reaches the reckoner; the others are quicker
    end, left, facts = time.monotonic() + WORKS_LIMIT_S, list(PARTS), {}
    while left and time.monotonic() < end and proc.poll() is None:
        time.sleep(15)
        for part in list(left):
            facts[part] = rcon.cmd(f'clamorworks demo check {part}')
            if 'works=true' in facts[part]: left.remove(part)
    for part in left: problems.append(f'the {part} part is not running as it should: {facts.get(part)}')
    # And all of them still do when the last one has got there
    for part in PARTS:
        if part not in left and 'works=true' not in rcon.cmd(f'clamorworks demo check {part}'):
            problems.append(f'the {part} part worked for a while and then stopped')


def swarm(rcon, problems):
    """What a big attack on the factory costs: it comes over the demo's floor, with the turrets firing."""
    answer = rcon.cmd(f'execute positioned 0 200 -40 run clamorworks swarm {SWARM} 36')
    if BAD.search(answer): problems.append(f'swarm: {answer}')
    time.sleep(15)
    answer = rcon.cmd('execute positioned 0 200 -40 run clamorworks din')
    found = dict(re.findall(r'(\w+)=(-?[\d.]+)', answer))
    print('swarm:', ' '.join(f'{k}={found.get(k)}' for k in ('skarn', 'swarm_ms', 'swarm_worst_ms', 'tick_ms')), flush=True)
    try:
        took = float(found['swarm_ms'])
    except (KeyError, ValueError):
        problems.append(f'no swarm_ms in: {answer}')
        return
    if took > SWARM_LIMIT_MS: problems.append(f'the swarm takes {took} ms a tick, more than {SWARM_LIMIT_MS}')


def recipes(rcon, proc, problems, lines):
    """Every recipe once, in a machine of its own, above the demo: x -33..33, z -2..-88. After everything else: it finishes research."""
    rcon.cmd('kill @e[type=!player]')
    answer = rcon.cmd('execute positioned 0 250 0 rotated 180 0 run clamorworks demo recipes')
    if BAD.search(answer) or 'could not be built' in answer:
        problems.append(f'demo recipes: {answer}')
        return
    end, facts = time.monotonic() + RECIPES_LIMIT_S, {}
    while time.monotonic() < end and proc.poll() is None:
        time.sleep(10)
        answer = rcon.cmd('clamorworks demo check recipes')
        facts = dict(re.findall(r'(\w+)=(\S+)', answer))
        if facts.get('waiting') == '0': break
    failed = [l.split('Recipe failed: ', 1)[1] for l in lines if 'Recipe failed: ' in l]
    problems += [f'recipe {f}' for f in failed]
    print(f"recipes: {facts.get('made')} of {facts.get('recipes')} came out as they should", flush=True)
    if facts.get('works') != 'true' and not failed: problems.append(f'the recipes are not all made: {answer}')


def lodes(rcon, seed, problems):
    """The four lodes near the spawn: in place, whole, near enough. One under water is only reported: there may be no land."""
    answer = rcon.cmd('clamorworks lodes check')
    found = dict(re.findall(r'(lode_\w+)=(\S+)', answer))
    for lode in LODES:
        m = re.fullmatch(r'at:\S+?;away:(\d+);blocks:(\d+)/(\d+);(dry|wet)', found.get(lode, ''))
        if not m:
            problems.append(f'seed {seed}: no {lode} near the spawn: {found.get(lode, answer)}')
            continue
        away, there, planned = (int(m[i]) for i in (1, 2, 3))
        # They close ravines, caves and lakes; only a building may keep a few blocks
        if there < planned * 0.9: problems.append(f'seed {seed}: only {there} of the {planned} blocks of {lode} are there')
        if away > LODE_LIMIT: problems.append(f'seed {seed}: {lode} is {away} blocks from the spawn')
        if m[4] == 'wet': print(f'::warning::seed {seed}: {lode} is under water, so there should be no dry land near the spawn', flush=True)


def growth(rcon, seed, problems):
    """Works at the start of the world, with the nests where the world has put them, and where five others would have: when would they come,
    how many, and does it grow as core/Growth.java wants it? Returns where the world starts."""
    answer = rcon.cmd('clamorworks forecast')
    found = dict(re.findall(r'(\w+)=(\S+)', answer))
    if found.get('forecast') != 'true': problems.append(f'seed {seed}: attacks do not come as they should: {answer}')
    return found.get('start')


def first_wave(rcon, seed, problems):
    """The same works: do those who come get there?"""
    start = growth(rcon, seed, problems)
    if not start: return
    x, z = (int(v) for v in start.split(','))
    land = f'{x - 48} {z - 48} {x + 48} {z + 48}'
    rcon.cmd(f'forceload add {land}')
    time.sleep(5)
    sent = int(re.search(r'sent=(\d+)|$', rcon.cmd(f'execute positioned {x} 80 {z} run clamorworks forecast send'))[1] or 0)
    if sent < 10: problems.append(f'seed {seed}: the nests near the start sent {sent} Skarn')
    # From 300 blocks and more off, at four blocks a second, and the columns one after the other
    end, most = time.monotonic() + WAVE_LIMIT_S, 0
    while sent and most < sent * 0.4 and time.monotonic() < end:
        time.sleep(5)
        most = max(most, int(re.search(r'skarn=(\d+)|$', rcon.cmd('clamorworks din'))[1] or 0))
    print(f'first wave: {sent} set out, {most} seen at the start', flush=True)
    if most < sent * 0.4: problems.append(f'seed {seed}: of {sent} Skarn only {most} reached the start of the world')
    rcon.cmd(f'forceload remove {land}')


def cinder(rcon, problems, level='minecraft:the_nether', height=64):
    """The Nether: its nests stand on the floors of real caves, each with its lode, attacks grow there as core/Growth.java wants it, and those who
    come find their way through the caves to a works."""
    there = f'execute in {level} positioned {{}} run clamorworks '
    answer = rcon.cmd(there.format(f'0 {height} 0') + 'lodes check')
    nests = re.findall(r'at:\S+?;geodes:(\d+)/(\d+);(\w+):(\d+)/(\d+)', answer)
    if not nests: problems.append(f'no nests in the Nether: {answer}')
    for geodes, planned, lode, blocks, whole in nests:
        if int(geodes) < max(5, int(planned) * 0.8): problems.append(f'only {geodes} of {planned} geodes of a nest in the Nether are there')
        if int(blocks) < int(whole) * 0.85: problems.append(f'only {blocks} of {whole} blocks of the {lode} of a nest in the Nether are there')
    camp = re.search(r'camp=(-?\d+),(-?\d+),(-?\d+)', answer)
    if not camp:
        problems.append(f'no cave floor near the middle of the Nether: {answer}')
        return
    x, y, z = (int(v) for v in camp.groups())
    answer = rcon.cmd(there.format(f'{x} {y} {z}') + 'forecast')
    if 'forecast_below=true' not in answer: problems.append(f'attacks in the Nether do not come as they should: {answer}')
    land = f'{x - 64} {z - 64} {x + 64} {z + 64}'
    rcon.cmd(f'execute in {level} positioned {x} {y} {z} run forceload add {land}')
    time.sleep(10)
    # A floor full of belts to break, so that it isn't over before the last of them is there
    sent = int(re.search(r'sent=(\d+)|$', rcon.cmd(there.format(f'{x} {y} {z}') + 'forecast send yard'))[1] or 0)
    began = time.monotonic()
    there_by, account, got, over = {}, '', 0, False
    while sent and got < sent and not over and time.monotonic() < began + CINDER_LIMIT_S:
        time.sleep(5)
        account = (re.search(r'attack: (.*)|$', rcon.cmd(there.format(f'{x} {y} {z}') + 'din'))[1] or '').strip()
        got, over = int(re.search(r'reached=(\d+)|$', account)[1] or 0), 'over=true' in account
        for share in (0.5, 0.9):
            if got >= sent * share: there_by.setdefault(share, round(time.monotonic() - began))
    print(f'the Nether: {sent} set out, {got} reached the works at {x}, {y}, {z}; half of them after {there_by.get(0.5)} s, nine in ten after {there_by.get(0.9)} s', flush=True)
    # Says of each that isn't there where it is and what it is about
    if got < sent: print(f'the Nether: the others: {account}', flush=True)
    if sent < 5: problems.append(f'the nests of the Nether sent {sent} Skarn')
    elif got < sent * 0.7: problems.append(f'of {sent} Cinder Skarn only {got} reached the works at {x} {y} {z}: {account}')
    rcon.cmd(f'execute in {level} run forceload remove {land}')


def settings(rcon, problems):
    """A preset, a single value and back, from the console: each has to be there at once, and in the file."""
    def now():
        # The console gets the lines without anything between them
        answer = rcon.cmd('clamorworks settings list')
        found = {n: re.search(rf'(?<![a-z]_){n}=(stations|never|always|true|false|[0-9.]+)', answer) for n in SETTINGS}
        return {n: m[1] for n, m in found.items() if m}

    before = now()
    if len(before) != len(SETTINGS): problems.append(f'not all settings are listed: {before}')
    rcon.cmd('clamorworks settings preset calm')
    calm = now()
    if calm.get('swarm') != '0.5' or calm.get('swarm_cap') != '300': problems.append(f'the preset calm did not hold: {calm}')
    rcon.cmd('clamorworks settings swarm_cap 450')
    with open(os.path.join(RUN, 'config', 'clamorworks.properties'), encoding='utf-8') as f: saved = f.read()
    if not re.search(r'^swarm_cap=450$', saved, re.M) or not re.search(r'^swarm=0.5$', saved, re.M): problems.append(f'the settings file has not what was set: {saved}')
    for wrong in ('swarm_cap lots', 'swarm 99999', 'nonsense 1'):
        rcon.cmd(f'clamorworks settings {wrong}')
    rcon.cmd('clamorworks settings preset normal')
    after = now()
    if after != before: problems.append(f'the settings were {before} and are {after}')


def others(rcon, proc, problems):
    """Our blocks as pipes and cables of other mods see them, between the demo and the recipes' floor: whatever goes in and out at random,
    nothing may be lost or doubled."""
    answer = rcon.cmd('execute positioned 0 225 0 rotated 180 0 run clamorworks demo others')
    if BAD.search(answer) or 'could not be built' in answer: problems.append(f'demo others: {answer}')
    answer = works(rcon, proc, 'clamorworks demo check others', OTHERS_LIMIT_S)
    if 'works=true' not in answer: problems.append(f"other mods' pipes and cables: {answer}")
    if 'energy=yes' not in answer: problems.append(f'there was no energy to try: {answer}')


def teams(rcon, proc, problems):
    """Two teams of made-up people, above the pipes' floor: research, ledger and machines apart, and together once one joins the other. Then the
    commands: the game's own teams taken over, and one of them ended."""
    answer = rcon.cmd('execute positioned 0 238 0 rotated 180 0 run clamorworks demo teams')
    if BAD.search(answer) or 'could not be built' in answer: problems.append(f'demo teams: {answer}')
    answer = works(rcon, proc, 'clamorworks demo check teams', TEAMS_LIMIT_S)
    if 'works=true' not in answer: problems.append(f'two teams: {answer}')
    for command, expected in (('team add cw_night "Night Shift"', ''), ('team join cw_night Somebody', ''), ('clamorworks team admin adopt', '1 teams'),
                              ('clamorworks team list', 'Night Shift'), ('clamorworks team admin rename "Night Shift" Early Birds', 'Early Birds'),
                              ('clamorworks team admin end Early Birds', 'Early Birds'), ('clamorworks team list', 'no teams'), ('team remove cw_night', '')):
        answer = rcon.cmd(command)
        if BAD.search(answer) or expected not in answer: problems.append(f'{command}: {answer}')


def below(rcon, proc, problems):
    """Into the real Nether and back, above all the others: a boat with a pig and a cow on a lead through two Echo Gates, then a train with its
    cargo through a portal. One after the other, as the gates wait until nobody keeps the land there loaded, and far enough apart."""
    for part, x, seconds in (('gates_nether', -80, GATES_LIMIT_S), ('trains_nether', 0, CROSSING_LIMIT_S)):
        answer = rcon.cmd(f'execute positioned {x} 265 0 rotated 180 0 run clamorworks demo {part}')
        if BAD.search(answer) or 'could not be built' in answer: problems.append(f'demo {part}: {answer}')
        answer = works(rcon, proc, f'clamorworks demo check {part}', seconds)
        if 'works=true' not in answer: problems.append(f'the {part} part is not as it should be: {answer}')


def choir(rcon, proc, problems):
    """A Howler and a pack, Stone Guards and another, a Mother Seam and its Colossus. Higher than all the others and after them: he wrecks what
    stands near. On land that only counts as nether, x -32..32, z -104..-2."""
    answer = rcon.cmd('execute positioned 0 290 0 rotated 180 0 run clamorworks demo choir')
    if BAD.search(answer) or 'could not be built' in answer: problems.append(f'demo choir: {answer}')
    answer = works(rcon, proc, 'clamorworks demo check choir', CHOIR_LIMIT_S)
    if 'works=true' not in answer: problems.append(f'the choir part is not as it should be: {answer}')


def everything(rcon, proc, problems, lines):
    settings(rcon, problems)
    lodes(rcon, SEED, problems)
    first_wave(rcon, SEED, problems)
    demo(rcon, proc, problems)
    swarm(rcon, problems)
    for command in ('clamorworks tech the_great_bell', 'execute positioned 0 200 0 run clamorworks wave 5'):
        answer = rcon.cmd(command)
        if BAD.search(answer): problems.append(f'{command}: {answer}')
    time.sleep(5)
    recipes(rcon, proc, problems, lines)
    others(rcon, proc, problems)
    teams(rcon, proc, problems)
    below(rcon, proc, problems)
    cinder(rcon, problems)
    choir(rcon, proc, problems)


def works(rcon, proc, command, seconds):
    """Asks again and again until the answer is that it works. Returns the last answer."""
    end = time.monotonic() + seconds
    while True:
        answer = rcon.cmd(command)
        if 'works=true' in answer or time.monotonic() > end or proc.poll() is not None: return answer
        time.sleep(5)


VAULT = 'execute positioned 0 200 0 rotated 180 0 run clamorworks demo'
# Above the vault
BETWEEN = 'execute positioned 0 225 0 rotated 180 0 run clamorworks demo'


def seam(rcon, proc, problems):
    """Has the nearest Mother Seam of the real Nether grow, and looks at its hall. In this world, as its seed differs by loader: two kinds of land."""
    answer = rcon.cmd('execute positioned 0 200 0 run clamorworks demo seam')
    if BAD.search(answer) or 'could not be built' in answer: problems.append(f'demo seam: {answer}')
    answer = works(rcon, proc, 'clamorworks demo check seam', SEAM_LIMIT_S)
    if 'works=true' not in answer: problems.append(f'seed {VAULT_SEED}: the hall of the Mother Seam is not as it should be: {answer}')


def fill_vault(rcon, proc, problems, lines):
    """Builds the vault and sees that all is there, twice. The server stops while drones, arms and belts are at it, somebody is making things by
    hand and a train is half through a portal."""
    lodes(rcon, VAULT_SEED, problems)
    growth(rcon, VAULT_SEED, problems)
    # Before the vault, which has to be stopped while it is busy
    seam(rcon, proc, problems)
    rcon.cmd('forceload add -48 -96 47 15')
    time.sleep(10)
    answer = rcon.cmd(f'{VAULT} vault')
    if BAD.search(answer) or 'could not be built' in answer: problems.append(f'demo vault: {answer}')
    time.sleep(10)
    works(rcon, proc, 'clamorworks demo check vault', VAULT_LIMIT_S)
    # A train on its way into the Nether: it stops the clock when it is half through, and so the game is closed
    answer = rcon.cmd(f'{BETWEEN} trains_between')
    if BAD.search(answer) or 'could not be built' in answer: problems.append(f'demo trains_between: {answer}')
    answer = works(rcon, proc, 'clamorworks demo check trains_between', CROSSING_LIMIT_S)
    if 'works=true' not in answer: problems.append(f'no train stands half in a portal: {answer}')
    answer = rcon.cmd('clamorworks demo check vault')
    if 'works=true' not in answer: problems.append(f'the vault is not as it was filled, before any restart: {answer}')


def count_vault(rcon, proc, problems, lines):
    """After the restart: the same again, at first and a while later. Then a reactor cracks, with reactor_blast on."""
    answer = works(rcon, proc, f'{VAULT} recount', VAULT_LIMIT_S)
    if 'works=true' not in answer: problems.append(f'after a restart something is missing or doubled: {answer}')
    else:
        time.sleep(20)
        answer = rcon.cmd(f'{VAULT} recount')
        if 'works=true' not in answer: problems.append(f'some time after a restart something is missing or doubled: {answer}')
    answer = works(rcon, proc, f'{BETWEEN} recount trains_between', CROSSING_LIMIT_S)
    if 'works=true' not in answer: problems.append(f'after a restart the train that was half through a portal is not whole, or does not go on: {answer}')
    answer = rcon.cmd('execute positioned 0 200 -60 rotated 180 0 run clamorworks demo crack')
    if BAD.search(answer) or 'could not be built' in answer: problems.append(f'demo crack: {answer}')
    answer = works(rcon, proc, 'clamorworks demo check crack', 60)
    if 'works=true' not in answer or 'blast=true' not in answer: problems.append(f'the reactor did not crack as it should: {answer}')


def setting(name, value):
    """Changes one line of the mod's settings file, which the first start has written."""
    path = os.path.join(RUN, 'config', 'clamorworks.properties')
    os.makedirs(os.path.dirname(path), exist_ok=True)
    old = open(path, encoding='utf-8').read() if os.path.exists(path) else ''
    kept = [l for l in old.splitlines() if not re.match(rf'\s*{name}\s*[=:]', l)]
    with open(path, 'w', encoding='utf-8') as f:
        f.write('\n'.join(kept + [f'{name}={value}']) + '\n')


def main():
    log = sys.argv[1]
    # Energy is a mod of its own on Fabric. Only this time, as most will play without
    problems = serve(SEED, log, 'w', everything, beside='energy')
    problems += serve(VAULT_SEED, log, 'a', fill_vault)
    setting('reactor_blast', 'true')
    try:
        problems += serve(VAULT_SEED, log, 'a', count_vault, again=True)
    finally:
        setting('reactor_blast', 'false')
    if problems:
        for p in problems:
            print(f'::error::{p}')
        sys.exit(1)
    print('ok: started, every part of the demo works, the swarm is quick enough, every recipe gives what it says, the lodes are near the '
          'spawn, nothing was lost over a restart, stopped, no errors')


def serve(seed, log_path, mode, work, again=False, beside=''):
    """Starts a server in a new world or, again, in one it made; does some work with it, stops it. Returns what went wrong.
    beside: other mods to start it with, as the loader's build.gradle knows them."""
    print(f'==== seed {seed}{", again" if again else ""}', flush=True)
    password = prepare(seed, again)
    lines, done, problems = [], threading.Event(), []
    # A session of its own, so a kill also ends the game Gradle started.
    proc = subprocess.Popen(['./gradlew', '--no-daemon', '--console=plain', f':clamorworks:{LOADER}:runServer'], cwd=ROOT,
                            stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True,
                            errors='replace', start_new_session=True, env={**os.environ, 'CLAMORWORKS_WITH': beside})

    def pump():
        with open(log_path, mode, encoding='utf-8') as log:
            for line in proc.stdout:
                lines.append(line.rstrip('\n'))
                log.write(line)
                log.flush()
                if 'Done (' in line:
                    done.set()

    reader = threading.Thread(target=pump, daemon=True)
    reader.start()
    try:
        end = time.monotonic() + START_LIMIT_S
        while not done.wait(1):
            if proc.poll() is not None:
                raise AssertionError(f'the server exited with {proc.returncode} before it finished starting')
            if time.monotonic() > end:
                raise AssertionError(f'the server did not start within {START_LIMIT_S} s')
        print('server started', flush=True)
        rcon = None
        for _ in range(30):
            try:
                rcon = Rcon(password)
                break
            except OSError:
                time.sleep(1)
        if rcon is None:
            raise AssertionError('RCON never accepted a connection')
        work(rcon, proc, problems, lines)
        rcon.cmd('save-all flush')
        try:
            rcon.cmd('stop')
        except (RuntimeError, OSError):
            pass
        try:
            proc.wait(STOP_LIMIT_S)
        except subprocess.TimeoutExpired:
            raise AssertionError(f'the server was still running {STOP_LIMIT_S} s after stop')
        if proc.returncode != 0:
            problems.append(f'Gradle ended with {proc.returncode}')
    except (AssertionError, RuntimeError, OSError) as e:
        problems.append(str(e))
    finally:
        if proc.poll() is None:
            os.killpg(proc.pid, signal.SIGKILL)
    reader.join(10)
    logged = traces.first_lines(lines)
    problems += logged
    if problems: print('\n'.join(lines[-80:]))
    if logged:
        print('--- errors that name the mod')
        traces.show(lines)
    return problems


if __name__ == '__main__':
    main()
