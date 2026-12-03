#!/usr/bin/env python3
"""Blood Feud test bridge: a dedicated Minecraft server with the mod, no window, driven over RCON.

    bridge.py start [--world NAME] [--seed N] [--fresh] [--strategy on|off] [--timeout S]
    bridge.py stop
    bridge.py cmd "<command>"            (no leading slash needed)
    bridge.py wait-nights N
    bridge.py read-log [--all] [--check]
    bridge.py status
    bridge.py scenario base|terrain|restart [options]

The server is `./gradlew :bloodfeud:fabric:runBridge` (a Fabric dev server in mods/bloodfeud/fabric/run-bridge, with
-Dbloodfeud.bridge=true so the /bloodfeud bridge commands exist). The EULA is accepted in that folder only. Standard
library only; see README.md (Guix: tools/bridge/bridge wraps this in `guix shell -m manifest.scm`).
"""
import argparse
import datetime
import json
import os
import random
import re
import secrets
import signal
import socket
import struct
import subprocess
import sys
import time

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
RUN_DIR = os.path.join(ROOT, "mods", "bloodfeud", "fabric", "run-bridge")
OUT_DIR = os.path.join(ROOT, "tools", "bridge", "out")
STATE = os.path.join(RUN_DIR, "bridge-state.json")
GRADLE_LOG = os.path.join(RUN_DIR, "bridge-gradle.log")
DEBUG_LOG = os.path.join(RUN_DIR, "logs", "debug.log")  # the dev server's DEBUG lines (the mod's site searches...)
SERVER_PORT = int(os.environ.get("BRIDGE_SERVER_PORT", "25590"))
RCON_PORT = int(os.environ.get("BRIDGE_RCON_PORT", "25591"))
MOD_TRACE = re.compile(r"^\s+at (io\.github\.pirut\.(bloodfeud|lib)\.)")
TRACE_START = re.compile(r"(Exception|Error)(:|$| )")


class BridgeError(Exception):
    pass


def find_jdk():
    """Gradle needs a JDK (with javac), not just a Java runtime. If JAVA_HOME doesn't point to one, use the JDK whose
    javac is on PATH (inside `guix shell -m tools/bridge/manifest.scm`, the openjdk@21:jdk output)."""
    home = os.environ.get("JAVA_HOME")
    if home and os.path.exists(os.path.join(home, "bin", "javac")):
        return
    import shutil
    javac = shutil.which("javac")
    if javac:
        os.environ["JAVA_HOME"] = os.path.dirname(os.path.dirname(os.path.realpath(javac)))
    else:
        print("[bridge] warning: no javac on PATH and no JDK in JAVA_HOME; Gradle may not build", flush=True)


find_jdk()


def say(msg):
    print(f"[bridge] {msg}", flush=True)


# ---------------------------------------------------------------- state and files

def load_state():
    if not os.path.exists(STATE):
        return {}
    with open(STATE) as f:
        return json.load(f)


def save_state(st):
    os.makedirs(RUN_DIR, exist_ok=True)
    with open(STATE, "w") as f:
        json.dump(st, f, indent=2)


def write_properties(world, seed, password, run_dir=None, extra=None):
    """server.properties for the bridge: RCON on, offline, small view distance. Kept apart from any real server."""
    props = {
        "enable-rcon": "true",
        "rcon.port": str(RCON_PORT),
        "rcon.password": password,
        "broadcast-rcon-to-ops": "false",
        "server-port": str(SERVER_PORT),
        "online-mode": "false",
        "level-name": world,
        "level-seed": str(seed),
        "spawn-protection": "0",
        "view-distance": "6",
        "simulation-distance": "6",
        "max-players": "4",
        "motd": "Blood Feud test bridge",
        "sync-chunk-writes": "true",
        "enable-command-block": "false",
        "white-list": "false",
    }
    props.update(extra or {})
    path = os.path.join(run_dir or RUN_DIR, "server.properties")
    with open(path, "w") as f:
        f.write("# Written by tools/bridge/bridge.py. Overwritten on every start.\n")
        for k, v in props.items():
            f.write(f"{k}={v}\n")


def set_mod_config(key, value):
    """Sets one line of config/bloodfeud.properties in the bridge folder (read when the server starts)."""
    cfg_dir = os.path.join(RUN_DIR, "config")
    os.makedirs(cfg_dir, exist_ok=True)
    path = os.path.join(cfg_dir, "bloodfeud.properties")
    lines = []
    if os.path.exists(path):
        with open(path) as f:
            lines = [l for l in f.read().splitlines() if not l.startswith(key + "=")]
    lines.append(f"{key}={value}")
    with open(path, "w") as f:
        f.write("\n".join(lines) + "\n")


# ---------------------------------------------------------------- RCON (Source RCON protocol, as Minecraft speaks it)

class Rcon:
    def __init__(self, password, port=RCON_PORT, host="127.0.0.1", timeout=30):
        self.sock = socket.create_connection((host, port), timeout=timeout)
        self.next_id = 1
        self._send(3, password)
        rid, _, _ = self._read()
        if rid == -1:
            raise BridgeError("RCON refused the password")

    def _send(self, kind, body):
        rid = self.next_id
        self.next_id += 1
        data = struct.pack("<ii", rid, kind) + body.encode("utf-8") + b"\x00\x00"
        self.sock.sendall(struct.pack("<i", len(data)) + data)
        return rid

    def _recv(self, n):
        buf = b""
        while len(buf) < n:
            chunk = self.sock.recv(n - len(buf))
            if not chunk:
                raise BridgeError("RCON connection closed")
            buf += chunk
        return buf

    def _read(self):
        (length,) = struct.unpack("<i", self._recv(4))
        payload = self._recv(length)
        rid, kind = struct.unpack("<ii", payload[:8])
        return rid, kind, payload[8:-2].decode("utf-8", "replace")

    def command(self, cmd):
        """Runs a command; long answers come in several packets, so a marker command follows and ends the answer."""
        rid = self._send(2, cmd)
        marker = self._send(2, "seed")  # any cheap command: its answer marks the end of the first one
        parts = []
        while True:
            got, _, body = self._read()
            if got == marker:
                return "".join(parts)
            if got == rid:
                parts.append(body)

    def close(self):
        try:
            self.sock.close()
        except OSError:
            pass


def rcon():
    st = load_state()
    if not st.get("password"):
        raise BridgeError("the bridge server isn't running (no state); run `bridge.py start` first")
    return Rcon(st["password"])


def cmd(command, quiet=False, tries=3):
    """One command over a fresh RCON connection; a dropped connection is retried (the command is read-only or
    idempotent in every use here, except `stop`, which goes through stop())."""
    for attempt in range(tries):
        try:
            r = rcon()
            try:
                out = r.command(command.lstrip("/"))
            finally:
                r.close()
            break
        except (OSError, BridgeError) as e:
            if attempt == tries - 1 or "isn't running" in str(e):
                raise BridgeError(f"RCON failed for `{command}`: {e}")
            time.sleep(1)
    if not quiet:
        print(out)
    return out


# ---------------------------------------------------------------- the log

def read_lines(path):
    if not os.path.exists(path):
        return []
    with open(path, errors="replace") as f:
        return f.read().splitlines()


def stacktraces(lines):
    """Groups stack traces: (header line, frames, whether a frame is in the mod or Pirut Lib)."""
    out = []
    i = 0
    while i < len(lines):
        if TRACE_START.search(lines[i]) and i + 1 < len(lines) and lines[i + 1].lstrip().startswith("at "):
            head, frames, j = lines[i], [], i + 1
            while j < len(lines) and (lines[j].lstrip().startswith(("at ", "...", "Caused by", "Suppressed")) or lines[j].startswith("\t")):
                frames.append(lines[j])
                j += 1
            out.append((head, frames, any(MOD_TRACE.match(f) for f in frames)))
            i = j
        else:
            i += 1
    return out


def read_log(show_all=False, check=False, debug=False):
    if debug:  # the mod's DEBUG lines go only to logs/debug.log
        for line in read_lines(DEBUG_LOG):
            if "(bloodfeud)" in line or "Blood Feud" in line:
                print(line)
    lines = read_lines(GRADLE_LOG)
    if not lines:
        say("no log yet (" + GRADLE_LOG + ")")
        return 0
    keep = re.compile(r"(WARN|ERROR|FATAL|Exception|bloodfeud|Blood Feud|\[pirut)", re.I)
    for line in lines if show_all else [l for l in lines if keep.search(l)]:
        print(line)
    traces = stacktraces(lines)
    mod = [t for t in traces if t[2]]
    say(f"{len(lines)} log lines, {len(traces)} stack traces, {len(mod)} through the mod")
    for head, frames, _ in mod:
        print("MOD STACKTRACE: " + head)
        for f in frames[:12]:
            print(f)
    if check and mod:
        raise BridgeError(f"{len(mod)} stack trace(s) through the mod in the server log")
    return len(mod)


# ---------------------------------------------------------------- start and stop

def server_pids():
    """The bridge server's JVM, found by its arguments (it is forked by Gradle, outside our process group)."""
    pids = []
    for d in os.listdir("/proc"):
        if not d.isdigit():
            continue
        try:
            with open(f"/proc/{d}/cmdline", "rb") as f:
                c = f.read().replace(b"\x00", b" ")
        except OSError:
            continue
        if b"-Dbloodfeud.bridge=true" in c and b"java" in c:
            pids.append(int(d))
    return pids


def alive(pid):
    """Whether a process is running. A zombie (it ended, nobody reaped it yet) is not; if it is ours, reap it."""
    try:
        if os.waitpid(pid, os.WNOHANG)[0] == pid:
            return False
    except ChildProcessError:
        pass
    try:
        with open(f"/proc/{pid}/stat") as f:
            return f.read().rsplit(")", 1)[1].split()[0] != "Z"
    except (OSError, IndexError):
        return False


def start(world="bridge", seed=20261129, fresh=False, strategy=None, timeout=900, config=None, props=None):
    """Starts the server. `config` sets lines of config/bloodfeud.properties first; every scenario passes its own, so
    one scenario's settings never leak into the next (defaults: campBlocksPerMinute=60, language=auto)."""
    if load_state().get("pgid") and alive(load_state()["pgid"]):
        raise BridgeError("a bridge server is already running; `bridge.py stop` first")
    os.makedirs(RUN_DIR, exist_ok=True)
    with open(os.path.join(RUN_DIR, "eula.txt"), "w") as f:  # this folder only, for the test server
        f.write("# Accepted by tools/bridge/bridge.py for the Blood Feud test server in this folder only.\neula=true\n")
    if fresh:
        import shutil
        shutil.rmtree(os.path.join(RUN_DIR, world), ignore_errors=True)
    password = secrets.token_hex(12)
    write_properties(world, seed, password, extra=props)
    if strategy is not None:
        set_mod_config("strategy", "true" if strategy == "on" else "false")
    for k, v in {"campBlocksPerMinute": "60", "buildCamps": "true", "language": "auto", **(config or {})}.items():
        set_mod_config(k, v)
    log = open(GRADLE_LOG, "w")
    gradle = os.path.join(ROOT, "gradlew")
    proc = subprocess.Popen([gradle, "--no-daemon", "--console=plain", ":bloodfeud:fabric:runBridge"], cwd=ROOT,
                            stdin=subprocess.DEVNULL, stdout=log, stderr=subprocess.STDOUT, start_new_session=True)
    save_state({"pgid": proc.pid, "password": password, "world": world, "seed": seed,
                "started": datetime.datetime.now().isoformat(timespec="seconds")})
    say(f"starting the server (world {world}, seed {seed}); log: {GRADLE_LOG}")
    t0 = time.time()
    while True:
        lines = read_lines(GRADLE_LOG)
        text = "\n".join(lines)
        if re.search(r"Done \([0-9.]+s\)! For help", text):
            break
        failed = None
        if "BUILD FAILED" in text or "FAILURE: Build failed" in text:
            failed = "the Gradle build failed"
        elif "Failed to start the minecraft server" in text or "Encountered an unexpected exception" in text:
            failed = "Minecraft failed to start"
        elif proc.poll() is not None:
            failed = f"the server process ended (exit {proc.returncode}) before it was ready"
        elif time.time() - t0 > timeout:
            failed = f"the server wasn't ready after {timeout} s"
        if failed:
            say("last log lines:")
            for l in lines[-40:]:
                print("  " + l)
            stop(quiet=True)
            raise BridgeError(failed)
        time.sleep(2)
    say(f"ready after {time.time() - t0:.0f} s")
    # wait for RCON to listen
    for _ in range(30):
        try:
            Rcon(password).close()
            break
        except (OSError, BridgeError):
            time.sleep(1)
    else:
        stop(quiet=True)
        raise BridgeError("RCON didn't answer")
    traces = [t for t in stacktraces(read_lines(GRADLE_LOG)) if t[2]]
    if traces:
        stop(quiet=True)
        raise BridgeError("the mod threw while starting: " + traces[0][0])
    if "nights=" not in cmd("bloodfeud bridge status", quiet=True):
        stop(quiet=True)
        raise BridgeError("the /bloodfeud bridge commands are missing (was -Dbloodfeud.bridge=true passed?)")


def stop(quiet=False, timeout=180):
    st = load_state()
    if not st:
        if not quiet:
            say("no bridge server running")
        return
    try:
        r = Rcon(st["password"], timeout=10)
        r._send(2, "stop")
        r.close()
        if not quiet:
            say("asked the server to stop (it saves the world first)")
    except (OSError, BridgeError):
        pass
    t0 = time.time()
    pgid = st.get("pgid")
    while time.time() - t0 < timeout:
        if (not pgid or not alive(pgid)) and not server_pids():
            break
        time.sleep(1)
    else:
        say("the server didn't stop in time: killing it")
        for pid in server_pids():
            os.kill(pid, signal.SIGKILL)
        if pgid:
            try:
                os.killpg(pgid, signal.SIGKILL)
            except OSError:
                pass
    st.pop("pgid", None)
    st.pop("password", None)
    save_state(st)
    if not quiet:
        say("stopped")


# ---------------------------------------------------------------- reading answers

def kv(line):
    """`a=1 b="x y"` -> {'a': '1', 'b': 'x y'}"""
    return {m.group(1): (m.group(3) if m.group(3) is not None else m.group(2))
            for m in re.finditer(r'(\w+)=(?:"([^"]*)"|(\S+))', line)}


def status():
    return kv(cmd("bloodfeud bridge status", quiet=True))


def wait_nights(n, per_night_timeout=120, on_night=None):
    """Moves the clock on a full day N times (/time add 24000: always forward, so the mod never sees time turned
    back) and waits each time until the mod has played the night and any off-thread decisions are applied."""
    for i in range(n):
        before = int(status()["nights"])
        cmd("time add 24000", quiet=True)
        t0 = time.time()
        while True:
            s = status()
            if int(s["nights"]) > before and s["pending"] == "false":
                break
            if time.time() - t0 > per_night_timeout:
                raise BridgeError(f"night {i + 1} didn't play within {per_night_timeout} s: {s}")
            time.sleep(0.5)
        if on_night:
            on_night(i + 1)
    return status()


def check_log():
    traces = [t for t in stacktraces(read_lines(GRADLE_LOG)) if t[2]]
    if traces:
        raise BridgeError("stack trace through the mod: " + traces[0][0] + " / " + (traces[0][1][0] if traces[0][1] else ""))


# ---------------------------------------------------------------- scenarios

def out_dir(name):
    d = os.path.join(OUT_DIR, datetime.datetime.now().strftime("%Y%m%d-%H%M%S") + "-" + name)
    os.makedirs(d, exist_ok=True)
    return d


def write(path, text):
    with open(path, "w") as f:
        f.write(text if text.endswith("\n") else text + "\n")


def spawn_point():
    out = cmd("bloodfeud bridge status", quiet=True)
    s = kv(out)
    return int(s.get("spawnX", 0)), int(s.get("spawnZ", 0))


def seed_packs(count, rng, cx, cz, min_r, max_r, grunts=6):
    families = ["rotten", "bones", "illagers", "spiders", "witches"]
    made = []
    for i in range(count):
        import math
        a = rng.random() * 2 * math.pi
        r = min_r + (max_r - min_r) * math.sqrt(rng.random())
        x, z = cx + int(math.cos(a) * r), cz + int(math.sin(a) * r)
        fam = families[i % len(families)]
        out = cmd(f"bloodfeud bridge pack {fam} {x} {z} {2 + i % 2} {grunts}", quiet=True)
        if "error=" in out or not out.startswith("pack "):
            raise BridgeError("couldn't make a pack: " + out)
        made.append(out)
    return made


def summary(packs_text, status_kv):
    rows = [kv(l) for l in packs_text.splitlines() if l.startswith("pack ")]
    tiers = {}
    for r in rows:
        tiers[r["tier"]] = tiers.get(r["tier"], 0) + 1
    return {
        "packs": len(rows),
        "grunts": sum(int(r["grunts"]) for r in rows),
        "brutes": sum(int(r["members"]) for r in rows),
        "vassals": sum(1 for r in rows if r["liege"] != "-"),
        "tiers": tiers,
        "builtTiers": sum(1 for r in rows if int(r["builtTier"]) > 0),
        "actions": status_kv.get("actions"),
        "splits": status_kv.get("splits"),
        "longestNightMs": status_kv.get("longestNightMs"),
    }


def scenario_base(args):
    """The same new world (fixed seed and packs) with the strategy on and then off: N nights each, every pack's mind
    saved after each night, and a side-by-side summary."""
    d = out_dir("base")
    results = {}
    for mode in ("on", "off"):
        world = f"base-{mode}"
        start(world=world, seed=args.seed, fresh=True, strategy=mode)
        try:
            cmd("gamerule doDaylightCycle false", quiet=True)
            cmd("gamerule doMobSpawning false", quiet=True)
            sx, sz = spawn_point()
            cmd(f"bloodfeud bridge watch {sx} {sz}", quiet=True)
            write(os.path.join(d, f"{mode}-created.txt"), "\n".join(seed_packs(args.packs, random.Random(args.seed), sx, sz, 250, 1200)))
            write(os.path.join(d, f"{mode}-mind-from-console.txt"), cmd("bloodfeud mind", quiet=True) or "(no answer)")
            cmd("bloodfeud bridge perf reset", quiet=True)

            def each(n, mode=mode):
                write(os.path.join(d, f"{mode}-night{n:02d}-minds.txt"), cmd("bloodfeud bridge minds", quiet=True))
                check_log()

            st = wait_nights(args.nights, on_night=each)
            packs_text = cmd("bloodfeud bridge packs", quiet=True)
            write(os.path.join(d, f"{mode}-packs.txt"), packs_text)
            write(os.path.join(d, f"{mode}-status.txt"), cmd("bloodfeud bridge status", quiet=True))
            write(os.path.join(d, f"{mode}-perf.txt"), cmd("bloodfeud bridge perf", quiet=True))
            results[mode] = summary(packs_text, st)
            check_log()
        finally:
            stop()
    lines = [f"{'':16}{'strategy on':>28}{'strategy off':>28}"]
    for k in results["on"]:
        lines.append(f"{k:16}{str(results['on'][k]):>28}{str(results['off'][k]):>28}")
    write(os.path.join(d, "compare.txt"), "\n".join(lines))
    print("\n".join(lines))
    say("saved in " + d)


def scenario_terrain(args):
    """AC-25 in the game: many packs read their ground at once; does any tick wait for it? A window with the reads,
    then a window with the same night work and the ground already known, for comparison."""
    d = out_dir("terrain")
    start(world="terrain", seed=args.seed, fresh=True, strategy="on")
    report = []
    try:
        cmd("gamerule doDaylightCycle false", quiet=True)
        cmd("gamerule doMobSpawning false", quiet=True)
        sx, sz = spawn_point()
        cmd(f"bloodfeud bridge watch {sx} {sz}", quiet=True)
        seed_packs(args.packs, random.Random(args.seed + 1), sx, sz, 200, 1900)
        time.sleep(5)  # let the world settle after the packs are made

        def window(label, clear):
            if clear:
                cmd("bloodfeud bridge terrain clear", quiet=True)
            cmd("bloodfeud bridge perf reset", quiet=True)
            wait_nights(1)
            t0 = time.time()
            while True:  # every read asked for this night comes back
                p = kv(cmd("bloodfeud bridge perf", quiet=True).splitlines()[1])
                if p["pending"] == "0" and p["asked"] == p["done"]:
                    break
                if time.time() - t0 > 60:
                    raise BridgeError("terrain reads didn't finish: " + str(p))
                time.sleep(0.2)
            time.sleep(3)  # a few more ticks in the window
            perf = cmd("bloodfeud bridge perf", quiet=True)
            write(os.path.join(d, f"{label}.txt"), perf)
            report.append(f"[{label}]\n{perf}")
            return [kv(l) for l in perf.splitlines()]

        reads = window("with-reads", clear=True)
        base = window("ground-known", clear=False)
        t = reads[1]
        verdict = []
        verdict.append(f"reads asked={t['asked']} done={t['done']} failed={t['failed']} on the server thread={t['readsOnServerThread']}")
        verdict.append(f"server thread spent in BiomeTerrain.yields: total {t['callerTotalMs']} ms, max {t['callerMaxMs']} ms per call")
        verdict.append(f"the reads themselves took {t['readTotalMs']} ms in all (max {t['readMaxMs']} ms), off the server thread")
        verdict.append(f"tick with reads: p50 {reads[0]['tickP50Ms']} p99 {reads[0]['tickP99Ms']} max {reads[0]['tickMaxMs']} ms"
                       f" (night {reads[0]['longestNightMs']} ms); ground known: p50 {base[0]['tickP50Ms']} p99 {base[0]['tickP99Ms']}"
                       f" max {base[0]['tickMaxMs']} ms (night {base[0]['longestNightMs']} ms)")
        verdict.append(f"calls into the terrain: {t['calls']}, of which {t['slowCalls']} held the server thread 1 ms or more"
                       f" ({t['slowCallsInGc']} of them during a garbage collection); most CPU the server thread spent in"
                       f" one call: {t['callerMaxCpuMs']} ms")
        # The criterion (DECISIONS.md, D-23): no read on the server thread, and at most one call of 1 ms or more (the
        # first call of a server's life warms the thread pool up), none of them as long as a tick (50 ms).
        ok = (int(t["asked"]) > 0 and t["readsOnServerThread"] == "0" and int(t["slowCalls"]) <= 1
              and float(t["callerMaxMs"]) < 50)
        verdict.append("AC-25 (game side): " + ("PASS" if ok else "FAIL")
                       + " — reads never on the server thread; at most one call (the warm-up) of 1 ms or more")
        report.extend(verdict)
        write(os.path.join(d, "verdict.txt"), "\n".join(report))
        print("\n".join(verdict))
        check_log()
        if not ok:
            raise BridgeError("AC-25 failed; see " + d)
    finally:
        stop()
        say("saved in " + d)


def scenario_restart(args):
    """AC-24 for real: a pack's camp is being built; the server stops mid-build and starts again; the build must pick
    up where it stopped and finish."""
    d = out_dir("restart")
    log = []

    def works_of(pid):
        for line in cmd("bloodfeud bridge works", quiet=True).splitlines():
            if line.startswith("works id=" + pid):
                return kv(line)
        return None

    slow = {"campBlocksPerMinute": "6"}  # a camp then takes minutes, so the stop lands part way through
    start(world="restart", seed=args.seed, fresh=True, strategy="on", config=slow)
    try:
        cmd("gamerule doDaylightCycle false", quiet=True)
        cmd("gamerule doMobSpawning false", quiet=True)
        sx, sz = spawn_point()
        # Out of everyone's sight a build goes up off screen in a few ticks, with no crew and no saved works; in sight
        # its crew builds it step by step and its works are saved. A watcher by each home stands in for a player.
        cmd("bloodfeud bridge sight watchers", quiet=True)
        # Not every spot has ground a settlement can stand on: try several.
        ids = []
        for dx, dz in [(450, -350), (650, 150), (-650, -150), (-150, 650), (150, -650), (-500, 500)]:
            cmd(f"bloodfeud bridge watch {sx + dx} {sz + dz}", quiet=True)
            made = cmd(f"bloodfeud bridge pack illagers {sx + dx} {sz + dz} 2 8", quiet=True)
            ids.append(kv(made)["id"])
            log.append("made: " + made)
        t0 = time.time()
        pid, w = None, None
        while time.time() - t0 < args.timeout and pid is None:  # stop as soon as one is part way through
            for line in cmd("bloodfeud bridge works", quiet=True).splitlines():
                k = kv(line)
                if line.startswith("works id=") and k.get("done") and args.min_done <= int(k["done"]) < int(k["total"]):
                    pid, w = k["id"], k
                    break
            time.sleep(0.5)
        if pid is None:
            raise BridgeError(f"no build got part way in {args.timeout} s: " + cmd("bloodfeud bridge works", quiet=True))
        log.append("before stop: " + str(w))
        before = int(w["done"])
    finally:
        stop()
    start(world="restart", seed=args.seed, fresh=False, strategy="on")  # back to the usual speed to finish
    try:
        w2 = works_of(pid)
        log.append("after restart: " + str(w2))
        if not w2 or w2.get("works") == "none":
            raise BridgeError("the works were lost across the restart: " + str(w2))
        resumed = int(w2["done"])
        if resumed < before:
            raise BridgeError(f"the build went back: {before} before the stop, {resumed} after")
        sx, sz = spawn_point()
        cmd("bloodfeud bridge sight watchers", quiet=True)  # as before the stop: the crew finishes it in sight
        for dx, dz in [(450, -350), (650, 150), (-650, -150), (-150, 650), (150, -650), (-500, 500)]:
            cmd(f"bloodfeud bridge watch {sx + dx} {sz + dz}", quiet=True)
        t0 = time.time()
        looked_away = False
        while time.time() - t0 < args.timeout:
            w3 = works_of(pid)
            if w3 and int(w3["builtTier"]) >= int(w["to"]) and w3.get("works") == "none":
                log.append(f"finished after {time.time() - t0:.0f} s: " + str(w3))
                break
            if w3 and w3.get("done") and int(w3["done"]) >= resumed + 100:
                log.append(f"moving again after restart: done={w3['done']}")
                resumed = int(w3["done"])
            if w3 and w3.get("done") and int(w3["done"]) >= int(w3["total"]) and not looked_away:
                # Steps the crew had to leave for later go up off screen only once nobody watches (by design), so
                # the watchers look away once every step in view is done.
                cmd("bloodfeud bridge sight real", quiet=True)
                looked_away = True
                log.append(f"every step done in view ({w3['done']} of {w3['total']}); the watchers look away")
            time.sleep(2)
        else:
            raise BridgeError("the build didn't finish after the restart: " + str(works_of(pid)))
        check_log()
        log.append(f"AC-24 (real restart): PASS — {before} steps done before the stop, {int(w2['done'])} after, then finished")
    finally:
        write(os.path.join(d, "restart.txt"), "\n".join(log))
        print("\n".join(log))
        stop()
        say("saved in " + d)


def scenario_showcase(args):
    """A world to play in, made by the mod itself: packs of several families round spawn, left to settle, build their
    camps and spend a few nights scheming. It is then made a single-player world (cheats on, Creative) and zipped,
    ready to drop in .minecraft/saves. The packs only act within 2000 blocks of a player, so they all live near spawn."""
    import shutil
    import zipfile
    import nbt
    world = "showcase"
    start(world=world, seed=args.seed, fresh=True, strategy="on")
    packs_text = ""
    try:
        cmd("gamerule doDaylightCycle false", quiet=True)
        cmd("gamerule doMobSpawning false", quiet=True)
        sx, sz = spawn_point()
        cmd(f"bloodfeud bridge watch {sx} {sz}", quiet=True)
        # Three Rotten packs close together (rivals of one family: one may end up King), and other families round them.
        layout = [("rotten", 420, 80, 3, 10), ("rotten", 640, -260, 2, 8), ("rotten", 380, -520, 2, 6),
                  ("bones", -120, -560, 3, 10), ("bones", -520, -380, 2, 6),
                  ("illagers", 300, 520, 3, 10), ("illagers", -700, 300, 2, 8),
                  ("spiders", -320, 640, 2, 8), ("witches", -620, -40, 2, 6),
                  ("rotten", 820, 260, 2, 6), ("bones", 120, -900, 2, 6), ("spiders", 700, 650, 2, 6)]
        for fam, dx, dz, brutes, grunts in layout:
            out = cmd(f"bloodfeud bridge pack {fam} {sx + dx} {sz + dz} {brutes} {grunts}", quiet=True)
            if not out.startswith("pack "):
                raise BridgeError("couldn't make a pack: " + out)
        say("packs made; letting them settle and build (this takes a few minutes)")
        t0 = time.time()
        nights = 0
        while time.time() - t0 < args.timeout:
            time.sleep(20)  # real time for site searches and builds between nights
            if nights < args.nights:
                wait_nights(1)
                nights += 1
                check_log()
            works = cmd("bloodfeud bridge works", quiet=True)
            building = "building=true" in works
            if nights >= args.nights and not building:
                break
        packs_text = cmd("bloodfeud bridge packs", quiet=True)
        minds = cmd("bloodfeud bridge minds", quiet=True)
        status_text = cmd("bloodfeud bridge status", quiet=True)
        say(status_text)
        # Hand it over as a world to play: day, mobs, the default game mode Creative.
        cmd("gamerule doDaylightCycle true", quiet=True)
        cmd("gamerule doMobSpawning true", quiet=True)
        cmd("defaultgamemode creative", quiet=True)
        day = int(kv(status_text)["dayTime"])
        cmd(f"time add {(24000 - day % 24000 + 1000) % 24000 or 24000}", quiet=True)  # next morning, never back
        cmd("save-all flush", quiet=True)
        check_log()
    finally:
        stop()
    src = os.path.join(RUN_DIR, world)
    level = os.path.join(src, "level.dat")
    root, name = nbt.load(level)
    data = root["Data"].value
    data["allowCommands"] = nbt.Tag(nbt.BYTE, 1)
    data["GameType"] = nbt.Tag(nbt.INT, 1)
    data["LevelName"] = nbt.Tag(nbt.STRING, args.world_name)
    nbt.save(level, root, name)
    os.makedirs(os.path.join(ROOT, "dist"), exist_ok=True)
    folder = args.world_name.replace("/", "-")
    zpath = os.path.join(ROOT, "dist", args.zip)
    rows = [kv(l) for l in packs_text.splitlines() if l.startswith("pack ")]
    readme = [f"{args.world_name} — um mundo do Blood Feud para Minecraft Java 1.21.1 (semente {args.seed}).",
              "",
              f"Copia a pasta \"{folder}\" para .minecraft/saves/ e abre-a no Minecraft 1.21.1 com o Blood Feud",
              "(Fabric + Fabric API, ou NeoForge). Cheats ligados, modo Criativo.",
              "",
              f"Packs à volta do spawn ({sx}, {sz}); os que têm tier construído já têm acampamento:",
              ""]
    for r in rows:
        readme.append(f"  {r['name']:<28} {r['family']:<9} casa {r['home']:<12} tier {r['tier']:<10} "
                      f"construído {r['builtTier']}  grunts {r['grunts']}  Brutes {r['members']}")
    readme += ["", "O que pensam ao fim destas noites (/bloodfeud mind mostra o mesmo, junto de cada pack):", "", minds]
    with zipfile.ZipFile(zpath, "w", zipfile.ZIP_DEFLATED) as z:
        for base, _, files in os.walk(src):
            for f in files:
                if f == "session.lock":
                    continue
                full = os.path.join(base, f)
                z.write(full, os.path.join(folder, os.path.relpath(full, src)))
        z.writestr("LEIA-ME.txt", "\n".join(readme) + "\n")
    say(f"world: {zpath} ({os.path.getsize(zpath) // 1024} KB)")


def mine_rows():
    """`bloodfeud bridge mine` as (head, {pack id prefix: row})."""
    lines = cmd("bloodfeud bridge mine", quiet=True).splitlines()
    head = kv(lines[0]) if lines else {}
    rows = {}
    for line in lines[1:]:
        m = re.match(r"pack (\S+)", line)
        if m:
            rows[m.group(1)[:8]] = {"line": line, **kv(line)}
    return head, rows


def scenario_mine(args):
    """WORK.md: AC-30, AC-31 and AC-32 on a real server, on real ground. Camps are built round spawn, a night fills
    their faces, a watcher by each makes it seen; the miners go out on their own. Then: the tick cost with every pack
    mining in sight (AC-32), a miner killed (its load leaves the pack, AC-30), and a real stop and start (what they
    carried is back at the face, and they go out again, AC-31)."""
    d = out_dir("mine")
    log = []
    sites = []
    # /forceload on new ground generates its chunks right away on the server thread; on a small machine one command can
    # take over a minute, and the watchdog would stop the server for it. Setup only: the cost is measured after.
    no_watchdog = {"max-tick-time": "-1"}
    start(world="mine", seed=args.seed, fresh=True, strategy="on", props=no_watchdog)
    try:
        for rule in ("doMobSpawning false", "doDaylightCycle false", "doFireTick false"):
            cmd("gamerule " + rule, quiet=True)
        cmd("time set 1000", quiet=True)
        sx, sz = spawn_point()
        import math
        # camps on a ring round spawn, 130 blocks apart and more: built off screen (no one watches yet), so quickly
        # spots on rings round spawn, 130 blocks apart and more, until enough have ground for a camp (water has none)
        spots = [(sx + int(math.cos(2 * math.pi * i / 24 + ring * 0.13) * (400 + 160 * ring)),
                  sz + int(math.sin(2 * math.pi * i / 24 + ring * 0.13) * (400 + 160 * ring)))
                 for ring in range(4) for i in range(24)]
        for x, z in spots:
            if len(sites) >= args.packs:
                break
            # a camp asked for by command (like /bloodfeud camp) builds on ground a player keeps loaded; with nobody
            # on the server the scenario keeps it loaded, which the miners need anyway
            cmd(f"forceload add {x - 48} {z - 48} {x + 48} {z + 48}", quiet=True)
            out = cmd(f"bloodfeud bridge camp illagers {x} {z} camp", quiet=True)
            if "error=" in out or "id=" not in out:
                log.append(f"no camp at {x},{z}: {out}")
                continue
            sites.append((kv(out)["id"][:8], x, z))
        log.append(f"camps asked for: {len(sites)} of {args.packs}")
        # a watcher by each camp from now on: packs sleep with nobody within 2000 blocks, and a sleeping pack's ground
        # gives nothing in the night
        cmd("bloodfeud bridge sight watchers", quiet=True)
        for _, x, z in sites:
            cmd(f"bloodfeud bridge watch {x} {z}", quiet=True)
        t0 = time.time()
        while time.time() - t0 < args.timeout:
            built = [l for l in cmd("bloodfeud bridge works", quiet=True).splitlines()
                     if l.startswith("works id=") and int(kv(l)["builtTier"]) >= 1]
            if len(built) >= len(sites):
                break
            time.sleep(2)
        built_ids = {kv(l)["id"] for l in cmd("bloodfeud bridge works", quiet=True).splitlines()
                     if l.startswith("works id=") and int(kv(l)["builtTier"]) >= 1}
        sites = [s_ for s_ in sites if s_[0] in built_ids]
        log.append(f"camps built: {len(sites)}")
        if len(sites) < 5:
            raise BridgeError("fewer than 5 camps got built: " + cmd("bloodfeud bridge works", quiet=True))
        wait_nights(1)  # what the ground gave lies at the face
        cmd("time set 1000", quiet=True)
        # packs with somewhere to dig send miners at once; packs with nothing near search out to 96 blocks first, which
        # takes minutes with 20 packs: wait until every pack has had miners out once, or --settle seconds
        t0 = time.time()
        ever = set()
        checkpoints = {}
        while time.time() - t0 < args.settle:
            head, rows = mine_rows()
            ever |= {k for k, _, _ in sites if int(rows.get(k, {}).get("miners", 0)) > 0}
            for mark in (60, 180, 300, 480):
                if time.time() - t0 >= mark and mark not in checkpoints:
                    checkpoints[mark] = len(ever)
            if len(ever) >= len(sites):
                break
            time.sleep(3)
        head, rows = mine_rows()
        out_now = len(ever)
        far_faces = sum(int(rows.get(k, {}).get("farFaces", 0)) for k, _, _ in sites)
        far_packs = sum(1 for k, _, _ in sites if int(rows.get(k, {}).get("farFaces", 0)) > 0)
        log.append(f"after {time.time() - t0:.0f} s: {head.get('miners')} miners out; packs that sent miners: {out_now} of {len(sites)} "
                   f"(by 60/180/300/480 s: {checkpoints}); far faces (past 40 blocks): {far_faces} in {far_packs} packs")
        write(os.path.join(d, "mine-start.txt"), cmd("bloodfeud bridge mine", quiet=True) + "\n" + cmd("bloodfeud bridge mine who", quiet=True))
        # AC-32: the tick with every pack's miners at work in sight
        cmd("bloodfeud bridge perf reset", quiet=True)
        time.sleep(args.window)
        perf_lines = cmd("bloodfeud bridge perf", quiet=True).splitlines()
        perf = {**kv(perf_lines[0]), **kv(perf_lines[2])}
        head, rows = mine_rows()
        log.append("perf: " + " ".join(f"{k}={perf[k]}" for k in ("tickP50Ms", "tickP95Ms", "tickMaxMs", "modTickP50Ms",
                                                                  "modTickP95Ms", "longestModTickMs")))
        log.append("mine: " + " ".join(f"{k}={v}" for k, v in head.items()))
        parts = kv(perf_lines[3]) if len(perf_lines) > 3 else {}
        log.append("parts (miners on): " + " ".join(f"{k}={v}" for k, v in parts.items()))
        # A/B on the same world and camps: the same window with the miners sent back in and none sent out
        cmd("bloodfeud bridge mine off", quiet=True)
        time.sleep(5)
        cmd("bloodfeud bridge perf reset", quiet=True)
        time.sleep(args.window)
        off_lines = cmd("bloodfeud bridge perf", quiet=True).splitlines()
        off = {**kv(off_lines[0]), **kv(off_lines[2])}
        log.append("perf (miners off): " + " ".join(f"{k}={off[k]}" for k in ("tickP50Ms", "tickP95Ms", "tickMaxMs", "modTickP50Ms",
                                                                              "modTickP95Ms", "longestModTickMs")))
        log.append("parts (miners off): " + (off_lines[3] if len(off_lines) > 3 else ""))
        cmd("bloodfeud bridge mine on", quiet=True)
        ab = (f"miners on: mod p50 {perf['modTickP50Ms']} p95 {perf['modTickP95Ms']} ms; off: p50 {off['modTickP50Ms']} "
              f"p95 {off['modTickP95Ms']} ms; the miners' own part: p50 {parts.get('minersP50Ms')} p95 {parts.get('minersP95Ms')} "
              f"max {parts.get('minersMaxMs')} ms")
        log.append("A/B: " + ab)
        write(os.path.join(d, "cost.txt"), "\n".join(l for l in log if l.startswith(("perf", "parts", "mine:", "A/B"))))
        mining = int(head["miners"]) > 0 and int(head["delivered"]) > 0
        cost_ok = mining and float(perf["modTickP95Ms"]) < 5 and int(head["mostColumnsInATick"]) <= 8
        columns = head["mostColumnsInATick"]
        # AC-30: a miner killed with something in its load
        victim = None
        t0 = time.time()
        while victim is None and time.time() - t0 < 240:  # one that carries something (after "mine on" they look for faces anew)
            loaded = [kv(l) | {"id": l.split()[1]} for l in cmd("bloodfeud bridge mine who", quiet=True).splitlines()
                      if l.startswith("miner ") and float(kv(l).get("load", 0)) >= 0.1]
            if loaded:
                victim = max(loaded, key=lambda r: float(r["load"]))
            else:
                time.sleep(2)
        if victim is None:
            raise BridgeError("no miner carried anything in 240 s: " + cmd("bloodfeud bridge mine who", quiet=True))
        before_head, before = mine_rows()
        killed = cmd(f"kill {victim['id']}", quiet=True) + f" (load {victim['load']})"
        time.sleep(2)
        after_head, after = mine_rows()
        lost_one = int(after_head["lost"]) > int(before_head["lost"])
        drops = []
        for k in before:
            if k in after and abs(float(after[k]["held"]) - float(before[k]["held"])) > 1e-3:
                drops.append(f"{k}: held {before[k]['held']} -> {after[k]['held']}")
        log.append(f"killed: {killed.strip()}; lost loads {before_head['lost']} -> {after_head['lost']}; {drops}")
        # a miner killed with a load: exactly one pack holds less (an empty-handed one would prove nothing: then FAIL)
        kill_ok = lost_one and len(drops) == 1
        held_before = {k: float(r["held"]) for k, r in after.items()}
        miners_before = int(after_head["miners"])
        check_log()
    finally:
        stop()
    # AC-31: a real stop and start. The clock stands still (no night), so nothing should change what each pack holds.
    start(world="mine", seed=args.seed, fresh=False, strategy="on", props=no_watchdog)
    try:
        head, rows = mine_rows()
        moved = [f"{k}: {held_before[k]} -> {rows[k]['held']}" for k in held_before
                 if k in rows and abs(float(rows[k]["held"]) - held_before[k]) > 1e-3]
        missing = [k for k in held_before if k not in rows]
        log.append(f"after the restart: {len(rows)} packs with something at the face, moved {moved}, missing {missing}")
        cmd("bloodfeud bridge sight watchers", quiet=True)
        for _, x, z in sites:
            cmd(f"bloodfeud bridge watch {x} {z}", quiet=True)
        t0 = time.time()
        while time.time() - t0 < 120 and int(mine_rows()[0].get("miners", 0)) == 0:
            time.sleep(3)
        again = int(mine_rows()[0].get("miners", 0))
        log.append(f"miners out again after the restart: {again} (before the stop: {miners_before})")
        check_log()
        restart_ok = bool(held_before) and not moved and not missing and again > 0
        verdicts = [
            f"AC-32: {'PASS' if cost_ok else 'FAIL'} (miners at work; mod p95 {perf['modTickP95Ms']} ms < 5, at most {columns} columns a tick)",
            f"AC-30: {'PASS' if kill_ok else 'FAIL'} (a miner killed: loads lost {before_head['lost']} -> {after_head['lost']}, held changed in {len(drops)} pack)",
            f"AC-31: {'PASS' if restart_ok else 'FAIL'} (held unchanged across a real restart in {len(held_before) - len(moved) - len(missing)} of {len(held_before)} packs; {again} miners out again)",
            f"miners out at once: {miners_before}; packs that sent miners: {out_now} of {len(sites)}; far faces in {far_packs} packs",
            "A/B: " + ab,
        ]
        log += verdicts
        write(os.path.join(d, "verdict.txt"), "\n".join(verdicts))
    finally:
        write(os.path.join(d, "mine.txt"), "\n".join(log))
        print("\n".join(log))
        stop()
        say("saved in " + d)


def scenario_territory(args):
    """TERRITORY.md on a real server (T2): packs live nights on real generated land; their ground must grow as chunks
    read from the land, organic in shape, without loading chunks or holding the server thread."""
    d = out_dir("territory")
    start(world="territory", seed=args.seed, fresh=True, strategy="on")
    log = []
    try:
        cmd("gamerule doMobSpawning false", quiet=True)
        sx, sz = spawn_point()
        import random
        seed_packs(args.packs, random.Random(args.seed), sx, sz, 250, 700, grunts=8)
        cmd(f"bloodfeud bridge watch {sx} {sz}", quiet=True)
        cmd("gamerule doDaylightCycle false", quiet=True)
        # by day, before any night: packs settle into their first ground as soon as their land is read
        time.sleep(40)
        first = cmd("bloodfeud bridge land", quiet=True)
        firstCells = sorted(int(kv(l)["cells"]) for l in first.splitlines() if l.startswith("pack "))
        log.append(f"day 1, before any night: cells {firstCells}")
        say(f"day 1, before any night: cells {firstCells}")
        cmd("gamerule doDaylightCycle true", quiet=True)
        cmd("bloodfeud bridge perf reset", quiet=True)

        def each(n):
            head = cmd("bloodfeud bridge land", quiet=True).splitlines()[0]
            log.append(f"night {n}: {head}")
            say(f"night {n}: {head}")
        wait_nights(args.nights, on_night=each)
        night_perf = kv(cmd("bloodfeud bridge perf", quiet=True).splitlines()[0])
        # the server's own pace between nights (a night comes once every 24000 ticks in play, not every few seconds)
        cmd("bloodfeud bridge perf reset", quiet=True)
        time.sleep(30)
        land = cmd("bloodfeud bridge land", quiet=True)
        rows = [kv(l) for l in land.splitlines() if l.startswith("pack ")]
        cmd("gamerule doDaylightCycle false", quiet=True)  # no night from here on: nothing should move but markers
        # markers: load the ground round the three biggest packs (as a player there would), and let them go up
        big = sorted(rows, key=lambda r: -int(r["cells"]))[:3]
        for r in big:
            hx, hz = (int(v) for v in r["home"].split(","))
            out = cmd(f"forceload add {(hx - 7) * 16} {(hz - 7) * 16} {(hx + 7) * 16} {(hz + 7) * 16}", quiet=True)  # 15 x 15: the most one command takes is 256
            log.append("forceload: " + out.strip())
        time.sleep(40)
        before = cmd("bloodfeud bridge land", quiet=True)
        mk_before = kv(before.splitlines()[0])
        cells_before = {l.split()[1]: (kv(l)["cells"], kv(l)["sum"])
                        for l in before.splitlines() if l.startswith("pack ")}
        log.append("markers before the restart: " + before.splitlines()[0])
        world = cmd(f"bloodfeud bridge land map {sx >> 4} {sz >> 4} 60", quiet=True)
        perf = cmd("bloodfeud bridge perf", quiet=True).splitlines()
        write(os.path.join(d, "land.txt"), land)
        write(os.path.join(d, "map.txt"), world)
        write(os.path.join(d, "perf.txt"), "\n".join(perf))
        check_log()
    finally:
        stop()
    # AC-38: a real stop and start; every pack's ground and every marker as they were
    start(world="territory", seed=args.seed, fresh=False, strategy="on")
    try:
        time.sleep(20)
        after = cmd("bloodfeud bridge land", quiet=True)
        mk_after = kv(after.splitlines()[0])
        cells_after = {l.split()[1]: (kv(l)["cells"], kv(l)["sum"]) for l in after.splitlines() if l.startswith("pack ")}
        log.append("markers after the restart: " + after.splitlines()[0])
        check_log()
    finally:
        stop()
    same_ground = cells_before == cells_after
    # every marker recorded before the stop is still recorded, and every loaded one stands (more may go up after it)
    markers_kept = (int(mk_after.get("markers", 0)) >= int(mk_before.get("markers", 1)) and int(mk_after.get("loaded", 0)) > 0
                    and int(mk_after.get("standing", 0)) == int(mk_after.get("loaded", -1)))
    log.append(f"AC-38: {'PASS' if same_ground else 'FAIL'} (every pack's ground the same after a real restart: {same_ground})")
    log.append(f"AC-39: {'PASS' if markers_kept and int(mk_before.get('markers', 0)) > 0 else 'FAIL'} "
               f"({mk_before.get('markers')} markers up round the three biggest packs, {mk_after.get('standing')} of "
               f"{mk_after.get('loaded')} loaded ones standing after the restart)")
    grown = [r for r in rows if int(r["cells"]) >= 20]
    irr = sorted(float(r["irregularity"]) for r in grown)
    p = {**kv(perf[0]), **kv(perf[2])} if len(perf) > 2 else {}
    ok = bool(rows) and len(grown) * 2 >= len(rows) and float(p.get("modTickP95Ms", 99)) < 5
    verdict = (f"territory: {'PASS' if ok else 'FAIL'} ({len(grown)} of {len(rows)} packs hold 20 chunks or more; "
               f"cells {sorted(int(r['cells']) for r in rows)}; irregularity {irr}; longest night {night_perf.get('longestNightMs')} ms, "
               f"mod p95 {p.get('modTickP95Ms')} ms, longest mod tick {p.get('longestModTickMs')} ms)")
    log.append(verdict)
    write(os.path.join(d, "verdict.txt"), "\n".join(log))
    print(world)
    for line in log[-2:]:
        say(line)
    say(verdict + "; saved in " + d)


def site_rows():
    """The worksites as the bridge lists them: (head, {site id: row})."""
    lines = cmd("bloodfeud bridge sites", quiet=True).splitlines()
    head = kv(lines[0]) if lines else {}
    rows = {l.split()[1]: kv(l) for l in lines[1:] if l.startswith("site ")}
    return head, rows


def scenario_sites(args):
    """WORKSITES.md on a real server, on real ground: camps round spawn hold ground, are given what a worksite costs, and
    live nights; they choose worksites by their land and needs, which go up on loaded ground (AC-44); in sight, workers
    work them (AC-45); the tick cost with all of it (AC-47); and a real stop and start keeps them (AC-44)."""
    d = out_dir("sites")
    log = []
    sites = []
    no_watchdog = {"max-tick-time": "-1"}
    start(world="sites", seed=args.seed, fresh=True, strategy="on", props=no_watchdog)
    try:
        for rule in ("doMobSpawning false", "doDaylightCycle false", "doFireTick false"):
            cmd("gamerule " + rule, quiet=True)
        cmd("time set 1000", quiet=True)
        sx, sz = spawn_point()
        import math
        spots = [(sx + int(math.cos(2 * math.pi * i / 16 + ring * 0.2) * (300 + 220 * ring)),
                  sz + int(math.sin(2 * math.pi * i / 16 + ring * 0.2) * (300 + 220 * ring)))
                 for ring in range(4) for i in range(16)]
        for x, z in spots:
            if len(sites) >= args.packs:
                break
            # the pack's ground reaches some 4 to 6 chunks from its camp, and its worksites stand anywhere on it
            cmd(f"forceload add {x - 88} {z - 88} {x + 88} {z + 88}", quiet=True)
            out = cmd(f"bloodfeud bridge camp illagers {x} {z} {args.tier}", quiet=True)
            if "error=" in out or "id=" not in out:
                cmd(f"forceload remove {x - 88} {z - 88} {x + 88} {z + 88}", quiet=True)
                continue
            sites.append((kv(out)["id"][:8], x, z))
        log.append(f"camps asked for: {len(sites)} of {args.packs}")
        cmd("bloodfeud bridge sight watchers", quiet=True)
        for _, x, z in sites:
            cmd(f"bloodfeud bridge watch {x} {z}", quiet=True)
        t0 = time.time()
        while time.time() - t0 < args.timeout:
            built = [l for l in cmd("bloodfeud bridge works", quiet=True).splitlines()
                     if l.startswith("works id=") and int(kv(l)["builtTier"]) >= 1]
            if len(built) >= len(sites):
                break
            time.sleep(3)
        time.sleep(30)  # the land read, and every pack settled into its first ground by day
        land = cmd("bloodfeud bridge land", quiet=True)
        log.append("ground: " + str(sorted(int(kv(l)["cells"]) for l in land.splitlines() if l.startswith("pack "))))
        cmd("bloodfeud bridge sites fund", quiet=True)
        # nights: packs choose worksites (one each at a camp) and build them off screen; their stock fills
        def each(n):
            head, rows = site_rows()
            kinds = {}
            for r in rows.values():
                kinds[r["kind"]] = kinds.get(r["kind"], 0) + 1
            line = (f"night {n}: {len(rows)} worksites {kinds}; sited {head.get('sited')} noRoom {head.get('noRoom')} "
                    f"siteCalls {head.get('siteCalls')} unloadedSkips {head.get('unloadedSkips')} refusals {head.get('refusals')}")
            log.append(line)
            say(line)
            cmd("bloodfeud bridge sites fund", quiet=True)
            # a day passes in a second here; in play it is 20 minutes: give the game a while to find room and build
            cmd("time set 1000", quiet=True)
            time.sleep(args.day)
        wait_nights(args.nights, on_night=each)
        cmd("time set 1000", quiet=True)
        # what is standing on loaded ground
        t0 = time.time()
        while time.time() - t0 < 240:
            head, rows = site_rows()
            placed = [r for r in rows.values() if r["pos"] != "-" and r["done"].split("/")[0] == r["done"].split("/")[1] != "0"]
            if rows and len(placed) >= len([r for r in rows.values() if r["pos"] != "-"]):
                break
            time.sleep(5)
        head, rows = site_rows()
        write(os.path.join(d, "sites.txt"), cmd("bloodfeud bridge sites", quiet=True))
        sited = [r for r in rows.values() if r["pos"] != "-"]
        standing = [r for r in sited if r["done"].split("/")[0] == r["done"].split("/")[1] != "0"]
        kinds = {}
        for r in standing:
            kinds[r["kind"]] = kinds.get(r["kind"], 0) + 1
        halls = sum(v for k, v in kinds.items() if k in ("granary", "tannery", "forge", "tower"))
        minds = cmd("bloodfeud bridge minds", quiet=True)
        kit_lines = [l.strip() for l in minds.splitlines() if "Kit:" in l]
        log.append(f"halls standing: {halls}; kit: {kit_lines[:6]}")
        variants = sorted({f"{r['kind']}:{r['variant']}" for r in standing})
        log.append(f"worksites: {len(rows)} chosen, {len(sited)} sited, {len(standing)} standing {kinds}; "
                   f"no room on {head.get('noRoom')} chunks; {variants}")
        # AC-45/AC-47: workers in sight, and what it costs
        cmd("bloodfeud bridge perf reset", quiet=True)
        time.sleep(args.window)
        perf_lines = cmd("bloodfeud bridge perf", quiet=True).splitlines()
        perf = {**kv(perf_lines[0]), **kv(perf_lines[2])}
        parts = kv(perf_lines[3]) if len(perf_lines) > 3 else {}
        wk = cmd("bloodfeud bridge workers", quiet=True)
        write(os.path.join(d, "workers.txt"), wk)
        wh = kv(wk.splitlines()[0])
        log.append("workers: " + wk.splitlines()[0])
        log.append("perf: " + " ".join(f"{k}={perf.get(k)}" for k in ("tickP50Ms", "tickP95Ms", "tickMaxMs", "modTickP50Ms",
                                                                      "modTickP95Ms", "longestModTickMs")))
        log.append("parts: " + " ".join(f"{k}={v}" for k, v in parts.items() if k.startswith(("works", "markers", "miners"))))
        head, rows = site_rows()
        # what was put down stays put down: where each standing worksite is, and that it stands whole
        before = {k: (r["pos"], r["done"]) for k, r in rows.items() if r["pos"] != "-" and r["done"].split("/")[0] == r["done"].split("/")[1]}
        check_log()
    finally:
        stop()
    start(world="sites", seed=args.seed, fresh=False, strategy="on", props=no_watchdog)
    try:
        time.sleep(30)
        head, rows = site_rows()
        after = {k: (r["pos"], r["done"]) for k, r in rows.items() if r["pos"] != "-"}
        kept = before == {k: v for k, v in after.items() if k in before} and set(before) <= set(after)
        log.append(f"after a real restart: {len(after)} worksites sited, the same as before: {kept}")
        check_log()
    finally:
        stop()
    work_ok = int(wh.get("delivered", 0)) > 0 and (int(wh.get("harvested", 0)) + int(wh.get("felled", 0)) + int(wh.get("casts", 0))) > 0
    verdicts = [
        f"AC-44: {'PASS' if standing and kept else 'FAIL'} ({len(standing)} worksites standing {kinds}, kept across a real restart: {kept})",
        f"AC-45: {'PASS' if work_ok else 'FAIL'} (workers: delivered {wh.get('delivered')}, harvested {wh.get('harvested')}, felled {wh.get('felled')} "
        f"trees ({wh.get('logs')} logs, {wh.get('saplings')} saplings), casts {wh.get('casts')}, animals born {wh.get('born')})",
        f"AC-47: {'PASS' if float(perf.get('modTickP95Ms', 99)) < 5 else 'FAIL'} (mod p95 {perf.get('modTickP95Ms')} ms, longest mod tick "
        f"{perf.get('longestModTickMs')} ms; works p95 {parts.get('worksP95Ms')} ms, max {parts.get('worksMaxMs')} ms)",
    ]
    log += verdicts
    write(os.path.join(d, "verdict.txt"), "\n".join(log))
    print("\n".join(log))
    say("saved in " + d)


def scenario_trade(args):
    """TRADE.md on a real server: camps near each other, half rich in wood and half in ore, live nights with day
    between them; their trades go out as caravans that players' watchers can see on the road (AC-58), and what it
    costs (AC-59)."""
    d = out_dir("trade")
    log = []
    sites = []
    no_watchdog = {"max-tick-time": "-1"}
    start(world="trade", seed=args.seed, fresh=True, strategy="on", props=no_watchdog)
    try:
        for rule in ("doMobSpawning false", "doDaylightCycle false", "doFireTick false"):
            cmd("gamerule " + rule, quiet=True)
        cmd("time set 1000", quiet=True)
        sx, sz = spawn_point()
        import math
        spots = [(sx + int(math.cos(2 * math.pi * i / 10) * (260 + 90 * ring)), sz + int(math.sin(2 * math.pi * i / 10) * (260 + 90 * ring)))
                 for ring in range(3) for i in range(10)]
        for x, z in spots:
            if len(sites) >= args.packs:
                break
            cmd(f"forceload add {x - 40} {z - 40} {x + 40} {z + 40}", quiet=True)
            out = cmd(f"bloodfeud bridge camp illagers {x} {z} {args.tier}", quiet=True)
            if "error=" in out or "id=" not in out:
                cmd(f"forceload remove {x - 40} {z - 40} {x + 40} {z + 40}", quiet=True)
                continue
            sites.append((kv(out)["id"][:8], x, z))
        log.append(f"camps: {len(sites)}")
        cmd("bloodfeud bridge sight watchers", quiet=True)
        for _, x, z in sites:
            cmd(f"bloodfeud bridge watch {x} {z}", quiet=True)
        # watchers along the road too: between every camp and the next, so caravans are seen walking
        for i in range(len(sites)):
            (_, x1, z1), (_, x2, z2) = sites[i], sites[(i + 1) % len(sites)]
            cmd(f"bloodfeud bridge watch {(x1 + x2) // 2} {(z1 + z2) // 2}", quiet=True)
        time.sleep(60)
        cmd("bloodfeud bridge perf reset", quiet=True)

        def each(n):
            cmd("bloodfeud bridge caravans fund", quiet=True)
            cmd("time set 1000", quiet=True)
            time.sleep(args.day)
            head = cmd("bloodfeud bridge caravans", quiet=True).splitlines()[0]
            log.append(f"night {n}: {head}")
            say(f"night {n}: {head}")
        cmd("bloodfeud bridge caravans fund", quiet=True)
        wait_nights(args.nights, on_night=each)
        perf_lines = cmd("bloodfeud bridge perf", quiet=True).splitlines()
        perf = {**kv(perf_lines[0]), **kv(perf_lines[2])}
        rep = cmd("bloodfeud bridge caravans", quiet=True)
        write(os.path.join(d, "caravans.txt"), rep)
        head = kv(rep.splitlines()[0])
        log.append("perf: " + " ".join(f"{k}={perf.get(k)}" for k in ("tickP50Ms", "tickP95Ms", "tickMaxMs", "modTickP50Ms", "modTickP95Ms", "longestModTickMs")))
        before = {l.split()[1]: kv(l)["progress"] for l in rep.splitlines() if l.startswith("caravan ")}
        check_log()
    finally:
        stop()
    start(world="trade", seed=args.seed, fresh=False, strategy="on", props=no_watchdog)
    try:
        time.sleep(15)
        after_rep = cmd("bloodfeud bridge caravans", quiet=True)
        after = {l.split()[1] for l in after_rep.splitlines() if l.startswith("caravan ")}
        kept = set(before) <= after
        log.append(f"after a real restart: {len(after)} caravans on the road (before the stop: {len(before)}); all kept: {kept}")
        check_log()
    finally:
        stop()
    ok = int(head.get("sent", 0)) > 0 and int(head.get("spawned", 0)) > 0 and int(head.get("home", 0)) > 0
    verdicts = [
        f"AC-58: {'PASS' if ok and kept else 'FAIL'} (caravans sent {head.get('sent')}, home {head.get('home')}, seen on the road "
        f"{head.get('spawned')} times; kept across a real restart: {kept})",
        f"AC-59: {'PASS' if float(perf.get('modTickP95Ms', 99)) < 5 else 'FAIL'} (mod p95 {perf.get('modTickP95Ms')} ms, longest mod tick "
        f"{perf.get('longestModTickMs')} ms; caravans max {head.get('maxMs')} ms)",
    ]
    log += verdicts
    write(os.path.join(d, "verdict.txt"), "\n".join(log))
    print("\n".join(log))
    say("saved in " + d)


def lang_keys(code):
    """Every key of a language's tables (all parts)."""
    keys = set()
    d = os.path.join(ROOT, "mods", "bloodfeud", "common", "src", "main", "resources", "bloodfeud", "lang")
    for part in ("", ".game", ".commands", ".ledger", ".screen"):
        f = os.path.join(d, code + part + ".lang")
        if os.path.exists(f):
            for line in open(f, encoding="utf-8"):
                if "=" in line and not line.strip().startswith("#"):
                    keys.add(line.split("=", 1)[0].strip())
    return keys


def lang_problems(text):
    """Bare keys a player would see, and lines that look English, in text meant to be Portuguese."""
    keys = lang_keys("en_us")
    bare = sorted({t for t in re.findall(r"\b[a-z_]+(?:\.[a-z_]+)+\b", text) if t in keys})
    english = [l for l in text.splitlines()
               if re.search(r"\b(the|has|have|with|its|Pack|Nest|Coven|raided|kneels|Mood|Plan|Stores)\b", l)]
    return bare, english


def scenario_lang(args):
    """TRANSLATING.md on a real server: packs live a few nights; then everything a Portuguese player would read of
    them (names, settlements, chronicles, minds) must be Portuguese, with no bare key and no English sentence."""
    d = out_dir("lang")
    start(world="lang", seed=args.seed, fresh=True, strategy="on", config={"language": "pt_pt"})
    try:
        cmd("gamerule doMobSpawning false", quiet=True)
        sx, sz = spawn_point()
        import random
        seed_packs(args.packs, random.Random(args.seed), sx, sz, 300, 900)
        cmd(f"bloodfeud bridge watch {sx} {sz}", quiet=True)
        wait_nights(args.nights)
        pt = cmd("bloodfeud bridge lang pt_pt", quiet=True)
        en = cmd("bloodfeud bridge lang en_us", quiet=True)
        console = cmd("bloodfeud mind", quiet=True)
        write(os.path.join(d, "pt_pt.txt"), pt + "\n\n" + console)
        write(os.path.join(d, "en_us.txt"), en)
        check_log()
    finally:
        stop()
    bare, english = lang_problems(pt)
    lines = [l for l in pt.splitlines() if l.strip()]
    verdict = (f"lang: {'PASS' if not bare and not english and len(lines) > args.packs else 'FAIL'} "
               f"({len(lines)} lines in Portuguese; bare keys {bare}; English-looking lines {len(english)})")
    for l in english[:10]:
        verdict += "\n  english? " + l
    verdict += "\n  console: " + console.strip()
    write(os.path.join(d, "verdict.txt"), verdict)
    print("\n".join(pt.splitlines()[:40]))
    say(verdict + "; saved in " + d)


def prod_check(loader, keep=False):
    """Against the real thing: a dedicated server installed from the loader's own installer, with the mod's
    built jar in mods/ exactly as a player installs it, checked over RCON.
    Uses mods/bloodfeud/<loader>/run-prod/ (git-ignored)."""
    import shutil
    import urllib.request
    mc, fabric_loader, fabric_api, neo = "1.21.1", "0.16.14", "0.116.17+1.21.1", "21.1.259"
    d = os.path.join(ROOT, "mods", "bloodfeud", loader, "run-prod")
    os.makedirs(os.path.join(d, "mods"), exist_ok=True)

    def fetch(url, dest):
        if not os.path.exists(dest):
            say("downloading " + url)
            with urllib.request.urlopen(url) as r, open(dest, "wb") as f:
                shutil.copyfileobj(r, f)
        return dest

    say(f"building the {loader} jar")
    subprocess.run([os.path.join(ROOT, "gradlew"), "--console=plain", "-q", f":bloodfeud:{loader}:build", "-x", "test"],
                   cwd=ROOT, check=True)
    libs = os.path.join(ROOT, "mods", "bloodfeud", loader, "build", "libs")
    jar = [f for f in os.listdir(libs) if f.endswith(".jar") and not f.endswith("-sources.jar")][0]
    for f in os.listdir(os.path.join(d, "mods")):
        if f.startswith("bloodfeud-"):
            os.remove(os.path.join(d, "mods", f))
    shutil.copy(os.path.join(libs, jar), os.path.join(d, "mods", jar))
    java = os.path.join(os.environ["JAVA_HOME"], "bin", "java") if os.environ.get("JAVA_HOME") else "java"
    if loader == "fabric":
        launcher = fetch(f"https://meta.fabricmc.net/v2/versions/loader/{mc}/{fabric_loader}/1.1.2/server/jar",
                         os.path.join(d, "fabric-server-launch.jar"))
        fetch(f"https://maven.fabricmc.net/net/fabricmc/fabric-api/fabric-api/{fabric_api}/fabric-api-{fabric_api}.jar",
              os.path.join(d, "mods", f"fabric-api-{fabric_api}.jar"))
        command = [java, "-Dbloodfeud.bridge=true", "-Xmx2G", "-jar", launcher, "nogui"]
    else:
        args = os.path.join(d, "libraries", "net", "neoforged", "neoforge", neo, "unix_args.txt")
        if not os.path.exists(args):
            inst = fetch(f"https://maven.neoforged.net/releases/net/neoforged/neoforge/{neo}/neoforge-{neo}-installer.jar",
                         os.path.join(d, "neoforge-installer.jar"))
            say("installing the NeoForge server")
            subprocess.run([java, "-jar", inst, "--installServer", d], cwd=d, check=True, stdout=subprocess.DEVNULL)
        command = [java, "-Dbloodfeud.bridge=true", "-Xmx2G", "@" + args, "nogui"]
    with open(os.path.join(d, "eula.txt"), "w") as f:
        f.write("# Accepted by tools/bridge/bridge.py for this test server folder only.\neula=true\n")
    password = secrets.token_hex(12)
    world = "prodcheck"
    shutil.rmtree(os.path.join(d, world), ignore_errors=True)
    write_properties(world, 20261129, password, d)
    log_path = os.path.join(d, "prod-check.log")
    log = open(log_path, "w")
    proc = subprocess.Popen(command, cwd=d, stdin=subprocess.PIPE, stdout=log, stderr=subprocess.STDOUT, start_new_session=True)
    results = []
    try:
        t0 = time.time()
        while True:
            text = "\n".join(read_lines(log_path))
            if re.search(r"Done \([0-9.]+s\)! For help", text):
                break
            if proc.poll() is not None or time.time() - t0 > 900:
                for l in read_lines(log_path)[-40:]:
                    print("  " + l)
                raise BridgeError(f"the {loader} server didn't start (log: {log_path})")
            time.sleep(2)
        say(f"{loader} server ready after {time.time() - t0:.0f} s")
        for c in ("bloodfeud bridge status", "bloodfeud bridge form",
                  "bloodfeud bridge pack rotten 200 200 2 6", "bloodfeud bridge lang pt_pt"):
            r = Rcon(password)  # one connection per command: NeoForge's RCON closes a reused one
            try:
                out = r.command(c)
            finally:
                r.close()
            results.append(f"{c}: {out}")
            print(out)
        traces = [t for t in stacktraces(read_lines(log_path)) if t[2]]
        if traces:
            raise BridgeError("stack trace through the mod: " + traces[0][0])
        form = kv(results[1])
        want = {"packZombieTurning": "false", "packSkeletonTurning": "false", "wildZombieTurning": "true", "wildSkeletonTurning": "true"}
        if any(form.get(k) != v for k, v in want.items()):
            raise BridgeError("the feud's mobs don't keep their form in the jar (D-39): " + results[1])
        say(f"real {loader} server started with {jar}")
        say(f"D-39 on a real {loader} server: PASS (the feud's zombie and skeleton refuse to turn, wild ones turn)")
        bare, english = lang_problems(results[3])
        if "Clã" not in results[3] or bare or english:
            raise BridgeError(f"the jar doesn't speak Portuguese (bare keys {bare}, English {english}): " + results[3])
        say(f"Portuguese on a real {loader} server: PASS (the jar's language tables are there and complete)")
    finally:
        try:
            proc.stdin.write(b"stop\n")
            proc.stdin.flush()
            proc.wait(timeout=120)
        except Exception:
            try:
                os.killpg(proc.pid, signal.SIGKILL)
            except ProcessLookupError:
                pass  # it had already ended (a server that failed to start, say)
    return results


# ---------------------------------------------------------------- command line

def main(argv):
    p = argparse.ArgumentParser(prog="bridge", description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = p.add_subparsers(dest="what", required=True)
    s = sub.add_parser("start")
    s.add_argument("--world", default="bridge")
    s.add_argument("--seed", type=int, default=20261129)
    s.add_argument("--fresh", action="store_true", help="delete the world first")
    s.add_argument("--strategy", choices=["on", "off"])
    s.add_argument("--timeout", type=int, default=900)
    sub.add_parser("stop")
    c = sub.add_parser("cmd")
    c.add_argument("command")
    w = sub.add_parser("wait-nights")
    w.add_argument("n", type=int)
    r = sub.add_parser("read-log")
    r.add_argument("--all", action="store_true")
    r.add_argument("--check", action="store_true", help="fail if a stack trace goes through the mod")
    r.add_argument("--debug", action="store_true", help="also the mod's DEBUG lines (logs/debug.log)")
    sub.add_parser("status")
    pc = sub.add_parser("prod-check", help="C0.1 on real Fabric/NeoForge servers with the built jar")
    pc.add_argument("loader", choices=["fabric", "neoforge"])
    sc = sub.add_parser("scenario")
    sc.add_argument("name", choices=["base", "terrain", "restart", "showcase", "mine", "lang", "territory", "sites", "trade"])
    sc.add_argument("--seed", type=int, default=20261129)
    sc.add_argument("--packs", type=int, default=None)
    sc.add_argument("--nights", type=int, default=10)
    sc.add_argument("--timeout", type=int, default=600)
    sc.add_argument("--min-done", type=int, default=20)
    sc.add_argument("--window", type=int, default=20, help="seconds measured per perf window")
    sc.add_argument("--day", type=int, default=45, help="sites: seconds of day after each night")
    sc.add_argument("--tier", default="camp", help="sites: the settlement every pack starts with (camp, outpost...)")
    sc.add_argument("--settle", type=int, default=480, help="mine: seconds to wait for every pack to send miners")
    sc.add_argument("--world-name", dest="world_name", default="Blood Feud - guerra dos clas", help="showcase: the world's name and folder")
    sc.add_argument("--zip", default="blood-feud-guerra-dos-clas-1.21.1.zip", help="showcase: the zip in dist/")
    a = p.parse_args(argv)
    try:
        if a.what == "start":
            start(a.world, a.seed, a.fresh, a.strategy, a.timeout)
        elif a.what == "stop":
            stop()
        elif a.what == "cmd":
            cmd(a.command)
        elif a.what == "wait-nights":
            print(wait_nights(a.n))
            check_log()
        elif a.what == "read-log":
            read_log(a.all, a.check, a.debug)
        elif a.what == "status":
            print(status())
        elif a.what == "prod-check":
            prod_check(a.loader)
        elif a.what == "scenario":
            if a.packs is None:
                a.packs = {"base": 12, "terrain": 60, "restart": 1, "showcase": 12, "mine": 20, "lang": 12, "territory": 12, "sites": 10, "trade": 10}[a.name]
            {"base": scenario_base, "terrain": scenario_terrain, "restart": scenario_restart,
             "showcase": scenario_showcase, "mine": scenario_mine, "lang": scenario_lang,
             "territory": scenario_territory, "sites": scenario_sites, "trade": scenario_trade}[a.name](a)
    except BridgeError as e:
        say("FAILED: " + str(e))
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
