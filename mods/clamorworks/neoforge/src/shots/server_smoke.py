#!/usr/bin/env python3
"""CI only: starts Clamorworks on a dedicated NeoForge server (Gradle's runServer), builds the demo over RCON, asks it how
it is running, stops the server, and fails on a crash or any logged error that names the mod.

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
START_LIMIT_S, STOP_LIMIT_S, WORKS_LIMIT_S = 900, 120, 300

# The game says this about every modded entity type; it means nothing.
NOISE = re.compile(r'No data fixer registered')
ERROR = re.compile(r'[/\[]ERROR\]|^\s*(?:Caused by: |Exception in thread "[^"]+" )?[\w.$]+(?:Exception|Error)(?:[: ]|$)')
OURS = re.compile(r'clamorworks|pirut', re.IGNORECASE)
# Data packs report broken recipes, loot tables and tags at these loggers without always naming a class of ours.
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
        # High above the terrain, so the demo's platform cuts nothing. It lies north of the spot: x -46..48, z -78..-2.
        rcon.cmd('forceload add -64 -96 63 15')
        time.sleep(20)
        answer = rcon.cmd('execute positioned 0 200 0 rotated 180 0 run clamorworks demo')
        if re.search(r'Unknown|Incorrect|error|not loaded', answer, re.IGNORECASE):
            raise AssertionError(f'the demo command failed: {answer}')
        # Ore has to travel the whole line before the first card reaches the reckoner
        end, facts = time.monotonic() + WORKS_LIMIT_S, ''
        while 'works=true' not in facts and time.monotonic() < end and proc.poll() is None:
            time.sleep(10)
            facts = rcon.cmd('clamorworks demo check')
        if 'works=true' not in facts:
            problems.append(f'the demo is not running as it should: {facts}')
        for command in ('clamorworks din', 'clamorworks tech the_great_bell', 'execute positioned 0 200 0 run clamorworks wave 5'):
            answer = rcon.cmd(command)
            if re.search(r'Unknown|Incorrect|unexpected error', answer, re.IGNORECASE): problems.append(f'{command}: {answer}')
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
    print('ok: started, built the demo, stopped, no errors')


if __name__ == '__main__':
    main()
