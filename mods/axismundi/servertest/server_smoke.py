#!/usr/bin/env python3
"""Dedicated-server smoke test for Axis Mundi (CI only).

Boots a real dedicated server with the release jars on an Axis Mundi world, drives it over RCON, stops it, then
boots the same world again. Fails on a crash report, an error in the log that names Axis Mundi, Chunks3 or a mixin,
a server that does not start or stop in time, or a command whose answer is wrong.

Usage: server_smoke.py <server dir> <report dir> -- <command that starts the server ...>
The server dir must already hold the server install and the mods. This script writes eula.txt and
server.properties itself.
"""
import json
import os
import re
import signal
import socket
import struct
import subprocess
import sys
import threading
import time
from pathlib import Path

START_LIMIT_S = 900
STOP_LIMIT_S = 120
RCON_PORT = 25575
RCON_PASSWORD = "axis-smoke"
# The console and RCON run in minecraft:overworld, which in an Axis Mundi world is a hidden source level.
IN_AXIS = "execute in axismundi:world run"

PROPERTIES = {
    "level-type": "axismundi\\:axis_mundi",
    "level-seed": "1729",
    "online-mode": "false",
    "enable-rcon": "true",
    "rcon.port": str(RCON_PORT),
    "rcon.password": RCON_PASSWORD,
    "broadcast-rcon-to-ops": "false",
    "spawn-protection": "0",
    "view-distance": "6",
    "simulation-distance": "4",
    "max-tick-time": "-1",
    "sync-chunk-writes": "true",
}

# Lines in the server log that count as a failure: ERROR level, or a stack trace, that names our code.
OURS = re.compile(r"axismundi|chunks3|mixin", re.IGNORECASE)
NOISE = re.compile(r"Narrator|flite", re.IGNORECASE)


class Rcon:
    def __init__(self, port, password):
        self.sock = socket.create_connection(("127.0.0.1", port), timeout=120)
        self.next_id = 1
        if self._send(3, password)[0] == -1:
            raise RuntimeError("RCON login refused")

    def _send(self, kind, body):
        rid = self.next_id
        self.next_id += 1
        payload = struct.pack("<ii", rid, kind) + body.encode("utf-8") + b"\x00\x00"
        self.sock.sendall(struct.pack("<i", len(payload)) + payload)
        size = struct.unpack("<i", self._read(4))[0]
        data = self._read(size)
        got_id, _ = struct.unpack("<ii", data[:8])
        return got_id, data[8:-2].decode("utf-8", "replace")

    def _read(self, n):
        buf = b""
        while len(buf) < n:
            chunk = self.sock.recv(n - len(buf))
            if not chunk:
                raise RuntimeError("RCON connection closed")
            buf += chunk
        return buf

    def cmd(self, command):
        return self._send(2, command)[1]

    def close(self):
        try:
            self.sock.close()
        except OSError:
            pass


class Server:
    def __init__(self, root, launch, log_path):
        self.root = root
        self.launch = launch
        self.lines = []
        self.done = threading.Event()
        self.log = open(log_path, "w", encoding="utf-8")
        # A session of its own, so kill() also ends the java a launch script (NeoForge's run.sh) started.
        self.proc = subprocess.Popen(launch, cwd=root, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                                     stderr=subprocess.STDOUT, text=True, errors="replace", bufsize=1,
                                     start_new_session=True)
        threading.Thread(target=self._pump, daemon=True).start()

    def _pump(self):
        for line in self.proc.stdout:
            self.lines.append(line.rstrip("\n"))
            self.log.write(line)
            self.log.flush()
            if re.search(r"\]: Done \([0-9.]+s\)!", line):
                self.done.set()
        self.log.close()

    def wait_started(self):
        start = time.monotonic()
        while not self.done.wait(1):
            if self.proc.poll() is not None:
                raise AssertionError(f"server exited with {self.proc.returncode} before it finished starting")
            if time.monotonic() - start > START_LIMIT_S:
                raise AssertionError(f"server did not finish starting within {START_LIMIT_S} s")
        return time.monotonic() - start

    def kill(self):
        try:
            os.killpg(self.proc.pid, signal.SIGKILL)
        except ProcessLookupError:
            pass

    def wait_stopped(self):
        try:
            self.proc.wait(STOP_LIMIT_S)
        except subprocess.TimeoutExpired:
            self.kill()
            raise AssertionError(f"server still running {STOP_LIMIT_S} s after /stop")
        return self.proc.returncode


class Report:
    def __init__(self):
        self.checks = []

    def check(self, name, ok, detail):
        self.checks.append({"check": name, "status": "pass" if ok else "fail", "detail": detail})
        print(f"| {name} | {'pass' if ok else 'fail'} | {detail} |", flush=True)

    @property
    def failed(self):
        return [c for c in self.checks if c["status"] != "pass"]


def located(answer):
    """Parses '... is at [x, y, z] (n blocks away)' or the biome form; returns the coordinates or None."""
    m = re.search(r"\[(-?\d+), (~|-?\d+), (-?\d+)\]", answer)
    if not m:
        return None
    y = None if m.group(2) == "~" else int(m.group(2))
    return int(m.group(1)), y, int(m.group(3))


def scan_log(lines):
    hits = []
    for i, line in enumerate(lines):
        error = "/ERROR]" in line or "[ERROR]" in line
        exception = re.match(r"(?:Caused by: |Exception in thread \"[^\"]+\" )?[\w.$]+(?:Exception|Error)(?:[: ]|$)",
                             line.lstrip())
        if not (error or exception) or NOISE.search(line):
            continue
        window = "\n".join(lines[i:i + 12])
        window = re.sub(r"(/[\w.+-]+)+(\.jar)?", "<path>", window)
        if OURS.search(window):
            hits.append(line.strip()[:300])
    seen, unique = set(), []
    for h in hits:
        key = re.sub(r"\d+", "#", h)
        if key not in seen:
            seen.add(key)
            unique.append(h)
    return unique


# One column per layer, each in its own chunk (Chunks3 keeps at most four forced heights per chunk).
LAYERS = (("nether", -330, 8), ("lower transition", -150, 72), ("overworld", 100, 136), ("upper transition", 500, 200),
          ("end", 750, 264))


def until(ask, done, seconds=90):
    """Asks again each second until the answer is done (a cube still loading answers 'not loaded'), or time is up."""
    deadline = time.monotonic() + seconds
    while True:
        answer = ask()
        if done(answer) or time.monotonic() > deadline:
            return answer
        time.sleep(1)


def first_boot(rcon, report):
    """Generation and lookups in every layer from the console, with no player online."""
    # Structures and biomes resolve in the layer they belong to, at that layer's heights.
    lookups = [
        ("structure minecraft:village_plains", -64, 319),
        ("structure minecraft:fortress", -400, -273),
        ("structure minecraft:bastion_remnant", -400, -273),
        ("structure minecraft:end_city", 640, 895),
        ("biome minecraft:nether_wastes", -400, -273),
        ("biome minecraft:end_highlands", 640, 895),
    ]
    for what, low, high in lookups:
        answer = rcon.cmd(f"{IN_AXIS} locate {what}")
        pos = located(answer)
        ok = pos is not None and (pos[1] is None or low <= pos[1] <= high)
        report.check(f"locate {what}", ok, answer.strip()[:200])

    # Force-load the column at each layer's height (Chunks3 keeps the cubes round the height /forceload was run
    # from), then place a marker there once the cube is in, and read it back.
    for name, y, x in LAYERS:
        rcon.cmd(f"execute in axismundi:world positioned {x} {y} 8 run forceload add {x} 8")
    for name, y, x in LAYERS:
        placed = until(lambda: rcon.cmd(f"{IN_AXIS} setblock {x} {y} 8 minecraft:gold_block"),
                       lambda a: "changed the block" in a.lower())
        answer = rcon.cmd(f"execute in axismundi:world if block {x} {y} 8 minecraft:gold_block")
        report.check(f"marker in {name} layer (Y {y})", "passed" in answer.lower(),
                     f"{placed.strip()[:120]} / {answer.strip()[:120]}")
    answer = rcon.cmd("save-all flush")
    report.check("save-all flush", "saved" in answer.lower() or answer.strip() == "", answer.strip()[:200])


def second_boot(rcon, report):
    """The saved world loads again with the markers in place (the forced columns are saved with the world)."""
    for name, y, x in LAYERS:
        answer = until(lambda: rcon.cmd(f"execute in axismundi:world if block {x} {y} 8 minecraft:gold_block"),
                       lambda a: "passed" in a.lower())
        report.check(f"marker kept after restart in {name} layer", "passed" in answer.lower(), answer.strip()[:200])
    answer = rcon.cmd(f"{IN_AXIS} locate structure minecraft:fortress")
    report.check("locate after restart", located(answer) is not None, answer.strip()[:200])


def run_boot(root, launch, out, label, steps, report):
    server = Server(root, launch, out / f"server-{label}.log")
    rcon = None
    try:
        seconds = server.wait_started()
        report.check(f"{label}: server starts", True, f"Done after {seconds:.0f} s")
        for attempt in range(30):
            try:
                rcon = Rcon(RCON_PORT, RCON_PASSWORD)
                break
            except OSError:
                time.sleep(1)
        if rcon is None:
            raise AssertionError("RCON never accepted a connection")
        steps(rcon, report)
        stop_at = time.monotonic()
        try:
            rcon.cmd("stop")
        except (OSError, RuntimeError):
            pass  # The server may close the connection while it shuts down.
        code = server.wait_stopped()
        report.check(f"{label}: server stops", code == 0, f"exit {code} after {time.monotonic() - stop_at:.1f} s")
    except AssertionError as error:
        report.check(f"{label}: boot", False, str(error))
        if server.proc.poll() is None:
            server.kill()
    finally:
        if rcon:
            rcon.close()
        server.proc.wait()
        time.sleep(1)
    hits = scan_log(server.lines)
    report.check(f"{label}: no errors naming Axis Mundi, Chunks3 or a mixin", not hits,
                 f"{len(hits)} distinct: " + " || ".join(hits[:5]) if hits else "none")


def main():
    if "--" not in sys.argv:
        sys.exit(__doc__)
    split = sys.argv.index("--")
    root, out = Path(sys.argv[1]).resolve(), Path(sys.argv[2]).resolve()
    launch = sys.argv[split + 1:]
    out.mkdir(parents=True, exist_ok=True)
    (root / "eula.txt").write_text("eula=true\n")
    (root / "server.properties").write_text("".join(f"{k}={v}\n" for k, v in PROPERTIES.items()))

    report = Report()
    run_boot(root, launch, out, "first boot", first_boot, report)
    run_boot(root, launch, out, "second boot", second_boot, report)
    crashes = sorted((root / "crash-reports").glob("*.txt")) if (root / "crash-reports").is_dir() else []
    report.check("no crash reports", not crashes, ", ".join(c.name for c in crashes) or "none")

    (out / "server-smoke.json").write_text(json.dumps(report.checks, indent=1))
    if report.failed:
        for c in report.failed:
            print(f"::error::{c['check']}: {c['detail']}")
        sys.exit(1)
    print("AXIS SERVER SMOKE PASS")


if __name__ == "__main__":
    main()
