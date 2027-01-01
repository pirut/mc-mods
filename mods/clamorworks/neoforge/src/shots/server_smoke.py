#!/usr/bin/env python3
"""CI only: starts Clamorworks on a dedicated server (Gradle's runServer, for the loader in CLAMORWORKS_LOADER), builds every
part of the demo over RCON, waits until each does what it should, sends a big swarm and measures what it costs, stops the
server, and fails on a part that doesn't work, a slow swarm, a crash or any logged error that names the mod.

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
START_LIMIT_S, STOP_LIMIT_S, WORKS_LIMIT_S = 900, 120, 420
PARTS = ('factory', 'logic', 'heat', 'trains', 'drones', 'gear')
# What the swarm may take of a server tick on average, in milliseconds, with this many Skarn
SWARM, SWARM_LIMIT_MS = 400, 12.0

# The game says this about every modded entity type; it means nothing.
NOISE = re.compile(r'No data fixer registered')
ERROR = re.compile(r'[/\[]ERROR\]|^\s*(?:Caused by: |Exception in thread "[^"]+" )?[\w.$]+(?:Exception|Error)(?:[: ]|$)')
OURS = re.compile(r'clamorworks|pirut', re.IGNORECASE)
# Data packs report broken recipes, loot tables and tags at these loggers without always naming a class of ours.
BAD = re.compile(r'Unknown|Incorrect|unexpected error|not loaded', re.IGNORECASE)
DATA = re.compile(r"Parsing error loading|Couldn't parse|Couldn't load|Failed to parse|Unbound values|Missing data pack", re.IGNORECASE)


class Rcon:
    def __init__(self, password):
        self.sock = socket.create_connection(('127.0.0.1', RCON_PORT), timeout=120)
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


def prepare():
    """A fresh normal world (so the ore and nest features run), with RCON on for this run only."""
    os.makedirs(RUN, exist_ok=True)
    password = secrets.token_hex(12)
    with open(os.path.join(RUN, 'eula.txt'), 'w') as f:
        f.write('eula=true\n')
    props = {
        'online-mode': 'false', 'server-ip': '127.0.0.1', 'server-port': PORT, 'level-name': 'smoke', 'level-seed': 'clamor',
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
    """Everything side by side, high above the terrain so nothing is cut: it lies north of the spot, x -104..48, z -202..-2."""
    # Two calls: one may cover 256 chunks at most
    rcon.cmd('forceload add -112 -96 63 15')
    rcon.cmd('forceload add -112 -224 63 -97')
    time.sleep(30)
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


def main():
    log_path = sys.argv[1]
    password = prepare()
    lines, done, problems = [], threading.Event(), []
    # A session of its own, so a kill also ends the game Gradle started.
    proc = subprocess.Popen(['./gradlew', '--no-daemon', '--console=plain', f':clamorworks:{LOADER}:runServer'], cwd=ROOT,
                            stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True,
                            errors='replace', start_new_session=True)

    def pump():
        with open(log_path, 'w', encoding='utf-8') as log:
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
        demo(rcon, proc, problems)
        swarm(rcon, problems)
        for command in ('clamorworks tech the_great_bell', 'execute positioned 0 200 0 run clamorworks wave 5'):
            answer = rcon.cmd(command)
            if BAD.search(answer): problems.append(f'{command}: {answer}')
        time.sleep(5)
        rcon.cmd('save-all')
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
    if problems:
        print('\n'.join(lines[-80:]))
        for p in problems:
            print(f'::error::{p}')
        sys.exit(1)
    print('ok: started, every part of the demo works, the swarm is quick enough, stopped, no errors')


if __name__ == '__main__':
    main()
