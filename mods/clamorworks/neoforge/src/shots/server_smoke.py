#!/usr/bin/env python3
"""CI only: starts Clamorworks on a dedicated server (Gradle's runServer, for the loader in CLAMORWORKS_LOADER), builds every
part of the demo over RCON, waits until each does what it should, sends a big swarm and measures what it costs, makes every
recipe once and stops the server. Then it starts it in another new world, builds the vault there, stops it in the middle of
things, starts it once more and counts again. In both worlds it looks whether the lodes near the spawn are there. Fails on a part
that doesn't work, a slow swarm, a recipe that gives something else than it says, a thing lost or doubled over the restart, a
missing lode, a crash or any logged error that names the mod.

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
RUN = os.path.join(NEOFORGE, 'run') if LOADER == 'neoforge' else os.path.join(ROOT, 'mods/clamorworks/fabric/run-server')
PORT, RCON_PORT = 25599, 25598
START_LIMIT_S, STOP_LIMIT_S, WORKS_LIMIT_S, RECIPES_LIMIT_S = 900, 120, 420, 420
PARTS = ('factory', 'logic', 'heat', 'trains', 'drones', 'gear', 'express')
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

# The game says this about every modded entity type; it means nothing.
NOISE = re.compile(r'No data fixer registered')
ERROR = re.compile(r'[/\[]ERROR\]|^\s*(?:Caused by: |Exception in thread "[^"]+" )?[\w.$]+(?:Exception|Error)(?:[: ]|$)')
OURS = re.compile(r'clamorworks|pirut', re.IGNORECASE)
# Data packs report broken recipes, loot tables and tags at these loggers without always naming a class of ours.
BAD = re.compile(r'Unknown|Incorrect|unexpected error|not loaded', re.IGNORECASE)
DATA = re.compile(r"Parsing error loading|Couldn't parse|Couldn't load|Failed to parse|Unbound values|Missing data pack", re.IGNORECASE)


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
    with open(os.path.join(RUN, 'server.properties'), 'w') as f:
        f.writelines(f'{k}={v}\n' for k, v in props.items())
    return password


def errors(lines):
    out = []
    for i, line in enumerate(lines):
        if NOISE.search(line) or not (ERROR.search(line) or DATA.search(line)):
            continue
        if OURS.search('\n'.join(lines[i:i + 15])):
            out.append(line.strip()[:400])
    return list(dict.fromkeys(out))


def demo(rcon, proc, problems):
    """Everything side by side, high above the terrain so nothing is cut: it lies north of the spot, x -117..48, z -202..-2."""
    # Two calls: one may cover 256 chunks at most
    rcon.cmd('forceload add -112 -96 63 15')
    rcon.cmd('forceload add -112 -224 63 -97')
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
        # Trees, a village or a cave may take a few of its blocks
        if there < planned * 0.6: problems.append(f'seed {seed}: only {there} of the {planned} blocks of {lode} are there')
        if away > LODE_LIMIT: problems.append(f'seed {seed}: {lode} is {away} blocks from the spawn')
        if m[4] == 'wet': print(f'::warning::seed {seed}: {lode} is under water, so there should be no dry land near the spawn', flush=True)


def first_wave(rcon, seed, problems):
    """Works at the start of the world, with the nests where the world has put them: when would they come, and do they get there?"""
    answer = rcon.cmd('clamorworks forecast')
    found = dict(re.findall(r'(\w+)=(\S+)', answer))
    if found.get('forecast') != 'true':
        problems.append(f'seed {seed}: attacks do not come as they should: {answer}')
        return
    x, z = (int(v) for v in found['start'].split(','))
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


def everything(rcon, proc, problems, lines):
    lodes(rcon, SEED, problems)
    first_wave(rcon, SEED, problems)
    demo(rcon, proc, problems)
    swarm(rcon, problems)
    for command in ('clamorworks tech the_great_bell', 'execute positioned 0 200 0 run clamorworks wave 5'):
        answer = rcon.cmd(command)
        if BAD.search(answer): problems.append(f'{command}: {answer}')
    time.sleep(5)
    recipes(rcon, proc, problems, lines)


def works(rcon, proc, command, seconds):
    """Asks again and again until the answer is that it works. Returns the last answer."""
    end = time.monotonic() + seconds
    while True:
        answer = rcon.cmd(command)
        if 'works=true' in answer or time.monotonic() > end or proc.poll() is not None: return answer
        time.sleep(5)


VAULT = 'execute positioned 0 200 0 rotated 180 0 run clamorworks demo'


def fill_vault(rcon, proc, problems, lines):
    """Builds the vault and sees that all is there, twice. The server stops while drones, arms and belts are at it."""
    lodes(rcon, VAULT_SEED, problems)
    rcon.cmd('forceload add -48 -96 47 15')
    time.sleep(10)
    answer = rcon.cmd(f'{VAULT} vault')
    if BAD.search(answer) or 'could not be built' in answer: problems.append(f'demo vault: {answer}')
    time.sleep(10)
    works(rcon, proc, 'clamorworks demo check vault', VAULT_LIMIT_S)
    time.sleep(10)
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
    problems = serve(SEED, log, 'w', everything)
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


def serve(seed, log_path, mode, work, again=False):
    """Starts a server in a new world or, again, in one it made; does some work with it, stops it. Returns what went wrong."""
    print(f'==== seed {seed}{", again" if again else ""}', flush=True)
    password = prepare(seed, again)
    lines, done, problems = [], threading.Event(), []
    # A session of its own, so a kill also ends the game Gradle started.
    proc = subprocess.Popen(['./gradlew', '--no-daemon', '--console=plain', f':clamorworks:{LOADER}:runServer'], cwd=ROOT,
                            stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True,
                            errors='replace', start_new_session=True)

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
    problems += errors(lines)
    if problems: print('\n'.join(lines[-80:]))
    return problems


if __name__ == '__main__':
    main()
