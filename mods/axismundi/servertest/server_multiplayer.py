#!/usr/bin/env python3
"""Two-player dedicated-server test for Axis Mundi (CI only).

Boots a real dedicated server with the release jars on an Axis Mundi world and joins two headless players (bot.js,
mineflayer as an offline-mode vanilla client). Drives them over RCON through every layer crossing a server sees:
players in different layers at once, a Nether portal both ways with the second player following the first, an End
portal, a disconnect and rejoin in the End, a death in the Nether, then a restart with both players saved in other
layers. Fails on a crash report, an error in the log that names Axis Mundi, Chunks3 or a mixin, a kick, or a player
who lands in the wrong place or never gets the cubes round its feet.

Usage: server_multiplayer.py <server dir> <report dir> <bot dir> -- <command that starts the server ...>
<bot dir> holds bot.js and its node_modules (npm install mineflayer@4.39.0).

Fabric servers only: the players are vanilla clients, which NeoForge turns away at its network handshake.
"""
import json
import math
import queue
import subprocess
import sys
import threading
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from server_smoke import IN_AXIS, PROPERTIES, RCON_PASSWORD, RCON_PORT, Rcon, Report, Server, scan_log, until  # noqa: E402

BANDS = {"nether": (-400, -273), "overworld": (-64, 319), "end": (640, 895)}
GAME_PORT = 25565
# Where the test builds its Nether portal, in the Overworld band above the terrain near spawn.
PORTAL_X, PORTAL_Y, PORTAL_Z = 120, 200, 40
# Where the first boot's Nether trip came out, for the second boot's trip back through the saved link.
NETHER_EXIT = {}


class Bot:
    def __init__(self, bot_dir, name, log_path):
        self.name = name
        self.events = []
        self.answers = queue.Queue()
        self.log = open(log_path, "a", encoding="utf-8")
        self.proc = subprocess.Popen(["node", str(Path(bot_dir) / "bot.js"), "127.0.0.1", str(GAME_PORT), name],
                                     cwd=bot_dir, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                                     stderr=subprocess.STDOUT, text=True, bufsize=1)
        threading.Thread(target=self._pump, daemon=True).start()

    def _pump(self):
        for line in self.proc.stdout:
            self.log.write(line)
            self.log.flush()
            try:
                msg = json.loads(line)
            except ValueError:
                continue
            if "ev" in msg:
                self.events.append(msg)
            else:
                self.answers.put(msg)

    def ask(self, command, timeout=30):
        if self.proc.poll() is not None:
            raise AssertionError(f"{self.name}'s client exited")
        self.proc.stdin.write(command + "\n")
        self.proc.stdin.flush()
        return self.answers.get(timeout=timeout)

    def status(self):
        return self.ask("status")

    def wait(self, test, seconds, what):
        deadline = time.monotonic() + seconds
        while True:
            s = self.status()
            if test(s):
                return s
            if time.monotonic() > deadline:
                raise AssertionError(f"{self.name}: {what} not within {seconds} s (last {s})")
            time.sleep(0.5)

    def feet_cube(self, s=None):
        p = (s or self.status())["pos"]
        return tuple(math.floor(p[k]) >> 4 for k in "xyz")

    def has_feet_cube(self, s=None):
        cx, cy, cz = self.feet_cube(s)
        return self.ask(f"has {cx} {cy} {cz}")["has"]

    def kicks(self):
        return [e for e in self.events if e["ev"] == "kicked"]

    def quit(self):
        if self.proc.poll() is None:
            try:
                self.ask("quit", timeout=5)
            except (queue.Empty, AssertionError, OSError):
                pass
            try:
                self.proc.wait(10)
            except subprocess.TimeoutExpired:
                self.proc.kill()


def band(y):
    for name, (low, high) in BANDS.items():
        if low <= y <= high:
            return name
    return "transition"


def where(s):
    p = s["pos"]
    return f"({p['x']:.1f}, {p['y']:.1f}, {p['z']:.1f}) {s['dim']}"


class Session:
    """One server boot with its players."""

    def __init__(self, root, launch, out, bot_dir, label, report):
        self.root, self.out, self.bot_dir, self.label, self.report = root, out, bot_dir, label, report
        self.server = Server(root, launch, out / f"server-{label}.log")
        self.bots = {}
        self.rcon = None
        self.marks = 0
        # Where each player was last teleported, for settled() to repeat a teleport the server lost (see there).
        self.sent = {}

    def start(self):
        seconds = self.server.wait_started()
        self.report.check(f"{self.label}: server starts", True, f"Done after {seconds:.0f} s")
        for _ in range(30):
            try:
                self.rcon = Rcon(RCON_PORT, RCON_PASSWORD)
                break
            except OSError:
                time.sleep(1)
        if self.rcon is None:
            raise AssertionError("RCON never accepted a connection")

    def cmd(self, command):
        return self.rcon.cmd(command)

    def join(self, name):
        bot = Bot(self.bot_dir, name, self.out / f"bot-{name}.log")
        self.bots[name] = bot
        s = bot.wait(lambda s: s["spawned"] and s["ready"], 300, "spawn with its cubes ready")
        return bot, s

    def leave(self, name):
        bot = self.bots.pop(name)
        bot.quit()
        self.report.check(f"{self.label}: {name} was never kicked", not bot.kicks(), str(bot.kicks())[:200])

    def tp(self, name, x, y, z):
        self.sent[name] = (x, y, z)
        return self.cmd(f"{IN_AXIS} tp {name} {x} {y} {z}")

    def server_pos(self, name):
        """Where the server has the player, or None."""
        answer = self.cmd(f"data get entity {name} Pos")
        try:
            x, y, z = (float(v.strip().rstrip("d")) for v in answer[answer.index("[") + 1:answer.index("]")].split(","))
        except ValueError:
            return None
        return {"x": x, "y": y, "z": z}

    def settled(self, name, what, test, seconds=120):
        """Waits until the player's position passes test on its client and on the server, and the cube at its feet has
        reached its client.

        The headless client sends its position every tick, so one sent just before a teleport reaches the server
        after it. Vanilla turns such a move away ("moved too quickly") but on a server many seconds behind it can
        take one, and the player is then back where it was while its client stands where it was sent. A teleport the
        server lost that way is sent again (a player's own client would do the same: it ends up where the server
        has it)."""
        bot = self.bots[name]
        disagree = []

        def ok(s):
            if s["pos"] is None or not test(s) or not bot.has_feet_cube(s):
                return False
            pos = self.server_pos(name)
            if pos is not None and test(dict(s, pos=pos)):
                return True
            disagree.append(time.monotonic())
            target = self.sent.get(name)
            if (target and disagree[-1] - disagree[0] > 10
                    and test(dict(s, pos={"x": target[0], "y": target[1], "z": target[2]}))):
                print(f"{self.label}: {name} is at {pos} on the server, not where its client is: teleporting again",
                      flush=True)
                self.tp(name, *target)
                disagree.clear()
            return False
        try:
            s = bot.wait(ok, seconds, what)
            self.report.check(f"{self.label}: {name} {what}", True, where(s))
            return s
        except AssertionError as error:
            self.report.check(f"{self.label}: {name} {what}", False, str(error)[:300])
            return None

    def can_build_at(self, name, layer):
        """A block placed near the player from the console lands (the cube is loaded on the server). It goes three
        blocks off on both sides so it never lands in a portal the player stands in."""
        self.marks += 1
        block = ("glass", "sea_lantern")[self.marks % 2]
        answer = until(lambda: self.cmd(f"execute in axismundi:world positioned as {name} run setblock ~3 ~1 ~3 "
                                        f"minecraft:{block}"),
                       lambda a: "changed the block" in a.lower(), 60)
        self.report.check(f"{self.label}: server has {name}'s cubes in the {layer}", "changed the block" in answer.lower(),
                          answer.strip()[:160] or "(no answer)")

    def stop(self):
        for name in list(self.bots):
            self.leave(name)
        stop_at = time.monotonic()
        try:
            self.cmd("stop")
        except (OSError, RuntimeError):
            pass
        code = self.server.wait_stopped()
        self.report.check(f"{self.label}: server stops", code == 0, f"exit {code} after {time.monotonic() - stop_at:.1f} s")

    def close(self):
        for bot in self.bots.values():
            bot.quit()
        if self.rcon:
            self.rcon.close()
        if self.server.proc.poll() is None:
            self.server.kill()
        self.server.proc.wait()
        hits = scan_log(self.server.lines)
        self.report.check(f"{self.label}: no errors naming Axis Mundi, Chunks3 or a mixin", not hits,
                          f"{len(hits)} distinct: " + " || ".join(hits[:5]) if hits else "none")


def in_band(name):
    low, high = BANDS[name]
    return lambda s: low <= s["pos"]["y"] <= high


def near(x, y, z, dist):
    return lambda s: (s["pos"]["x"] - x) ** 2 + (s["pos"]["y"] - y) ** 2 + (s["pos"]["z"] - z) ** 2 <= dist * dist


def build(s, command, what):
    """Runs a fill or setblock until the server takes it, and reports it. A block set is lost when its spot is not
    loaded: vanilla's /fill and /setblock then answer 'That position is not loaded' (on a busy server the column's
    chunk can trail the player's cubes by many seconds), and a later step would test the world as generated."""
    answer = until(lambda: s.cmd(f"{IN_AXIS} {command}"),
                   lambda a: any(done in a.lower() for done in ("filled", "changed the block", "could not set")), 90)
    s.report.check(f"{s.label}: {what}", any(done in answer.lower() for done in ("filled", "changed the block", "could not set")),
                   answer.strip()[:120])


def die(s, name, deaths, what, where_test):
    s.sent.pop(name, None)
    s.cmd(f"kill {name}")
    try:
        s.bots[name].wait(lambda st: st["deaths"] >= deaths, 30, "death")
    except AssertionError as error:
        s.report.check(f"{s.label}: {name} dies", False, str(error)[:200])
        return
    s.settled(name, what, where_test, 120)


def first_boot(s):
    report = s.report
    for name in ("AxisA", "AxisB"):
        bot, st = s.join(name)
        report.check(f"{s.label}: {name} joins in the Overworld band with its cubes", in_band("overworld")(st)
                     and st["dim"] == "axismundi:world", where(st))
        s.cmd(f"gamemode creative {name}")

    # Two players in different layers at the same time.
    s.tp("AxisA", 400.5, -330, 400.5)
    s.tp("AxisB", 0.5, 720, 0.5)
    s.settled("AxisA", "gets its Nether cubes", in_band("nether"))
    s.settled("AxisB", "gets its End cubes", in_band("end"))
    s.can_build_at("AxisA", "Nether")
    s.can_build_at("AxisB", "End")

    # A console tp without "execute in" runs in the hidden source level; players must stay in the Axis world.
    answer = s.cmd("tp AxisB 96 120 30")
    time.sleep(3)
    st = s.bots["AxisB"].status()
    report.check(f"{s.label}: a plain console tp keeps AxisB in axismundi:world", st["dim"] == "axismundi:world",
                 f"{answer.strip()[:100]} / {where(st)}")

    # A Nether portal in the Overworld band: A goes through, B follows, A comes back.
    px, py, pz = PORTAL_X, PORTAL_Y, PORTAL_Z
    # Both players stand by the site first, so its cubes are loaded before it is built.
    for name in ("AxisA", "AxisB"):
        s.tp(name, px + 1.5, py + 1, pz + 2.5)
    s.settled("AxisA", "stands by the portal site", near(px + 1.5, py + 1, pz + 2.5, 2), 60)
    s.settled("AxisB", "stands by the portal site", near(px + 1.5, py + 1, pz + 2.5, 2), 60)
    build(s, f"fill {px - 3} {py - 1} {pz - 3} {px + 4} {py + 5} {pz + 3} minecraft:air", "the portal site is cleared")
    build(s, f"fill {px - 3} {py - 1} {pz - 3} {px + 4} {py - 1} {pz + 3} minecraft:stone", "the portal site gets a floor")
    build(s, f"fill {px - 1} {py} {pz} {px + 2} {py + 4} {pz} minecraft:obsidian", "the portal frame is built")
    build(s, f"fill {px} {py + 1} {pz} {px + 1} {py + 3} {pz} minecraft:air", "the portal frame is hollowed")
    s.cmd(f"{IN_AXIS} setblock {px} {py + 1} {pz} minecraft:fire")
    lit = until(lambda: s.cmd(f"execute in axismundi:world if block {px} {py + 1} {pz} minecraft:nether_portal"),
                lambda a: "passed" in a.lower(), 20)
    report.check(f"{s.label}: the Overworld frame lights", "passed" in lit.lower(), lit.strip()[:120])

    s.tp("AxisA", px + 1.0, py + 1, pz + 0.5)
    a = s.settled("AxisA", "goes through the Nether portal to the Nether band", in_band("nether"), 120)
    if a:
        report.check(f"{s.label}: the Nether exit keeps X and Z", abs(a["pos"]["x"] - px) <= 20 and abs(a["pos"]["z"] - pz) <= 20,
                     where(a))
        s.tp("AxisB", px + 1.0, py + 1, pz + 0.5)
        s.settled("AxisB", "follows AxisA to the same exit", near(a["pos"]["x"], a["pos"]["y"], a["pos"]["z"], 3), 120)
        s.can_build_at("AxisA", "Nether")
        # Out of the exit frame until the portal cooldown has passed, then back into it.
        ax, ay, az = a["pos"]["x"], a["pos"]["y"], a["pos"]["z"]
        NETHER_EXIT.update(x=ax, y=ay, z=az)
        s.tp("AxisA", ax + 3, ay, az + 3)
        time.sleep(16)
        s.tp("AxisA", ax, ay, az)
        s.settled("AxisA", "comes back through the same frame", near(px + 1, py + 1, pz + 0.5, 4), 120)

    # An End portal in the Overworld band leads to the End platform at (100, 689, 0).
    ex, ey, ez = px + 10, py, pz
    build(s, f"fill {ex - 1} {ey - 1} {ez - 1} {ex + 1} {ey - 1} {ez + 1} minecraft:stone", "the End portal gets a floor")
    build(s, f"setblock {ex} {ey} {ez} minecraft:end_portal", "the End portal is placed")
    # Off the frame A came back through, and past the portal cooldown (vanilla renews it while one stands in a portal).
    s.tp("AxisA", ex + 0.5, ey, ez + 3.5)
    time.sleep(16)
    s.tp("AxisA", ex + 0.5, ey, ez + 0.5)
    s.settled("AxisA", "lands on the End platform", near(100.5, 689, 0.5, 3), 120)
    s.can_build_at("AxisA", "End")

    # Leave in the End, come back to the same place.
    s.leave("AxisA")
    time.sleep(2)
    _, st = s.join("AxisA")
    s.settled("AxisA", "rejoins on the End platform", near(100.5, 689, 0.5, 3), 120)

    # B dies in the Nether and respawns at the world spawn in the Overworld band (no bed set).
    b = s.bots["AxisB"]
    s.sent.pop("AxisB", None)
    s.cmd("kill AxisB")
    try:
        b.wait(lambda st: st["deaths"] >= 1, 30, "death")
        s.settled("AxisB", "respawns in the Overworld band after dying in the Nether", in_band("overworld"), 120)
    except AssertionError as error:
        report.check(f"{s.label}: AxisB dies", False, str(error)[:200])

    # B sets a bed at the portal site in the Overworld band, dies in the Nether, and wakes at the bed.
    bx, by, bz = px - 2, py, pz + 2
    build(s, f"setblock {bx} {by} {bz} minecraft:red_bed[facing=south,part=foot]", "the bed is placed")
    build(s, f"setblock {bx} {by} {bz + 1} minecraft:red_bed[facing=south,part=head]", "the bed's head is placed")
    s.cmd(f"{IN_AXIS} spawnpoint AxisB {bx} {by} {bz}")
    s.tp("AxisB", -300.5, -330, 200.5)
    if s.settled("AxisB", "gets its Nether cubes again", in_band("nether")):
        die(s, "AxisB", 2, "respawns at its bed in the Overworld band after dying in the Nether", near(bx + 0.5, by + 0.6, bz + 1, 3))

    # B charges a respawn anchor in the Nether band, dies in the End, and wakes at the anchor.
    # Far from where B just died: going back near there right after a respawn can leave the chunks unloaded for
    # minutes (a separate bug, tracked on its own), and then nothing can be built there.
    ax, ay, az = -298, -330, 700
    s.tp("AxisB", ax + 0.5, ay, az - 2.5)
    if s.settled("AxisB", "is back in the Nether", in_band("nether")):
        # Room to stand by the anchor: the Nether here can be basalt deltas, and an anchor with nowhere to stand up is
        # no respawn point (as in vanilla).
        build(s, f"fill {ax - 4} {ay} {az - 4} {ax + 4} {ay + 3} {az + 4} minecraft:air", "the anchor site is cleared")
        build(s, f"fill {ax - 4} {ay - 1} {az - 4} {ax + 4} {ay - 1} {az + 4} minecraft:netherrack", "the anchor site gets a floor")
        build(s, f"setblock {ax} {ay} {az} minecraft:respawn_anchor[charges=4]", "the anchor is placed")
        s.cmd(f"{IN_AXIS} spawnpoint AxisB {ax} {ay} {az}")
        s.tp("AxisB", 0.5, 720, 0.5)
        if s.settled("AxisB", "is in the End", in_band("end")):
            die(s, "AxisB", 3, "respawns at its anchor in the Nether band after dying in the End", near(ax + 0.5, ay, az + 0.5, 3))
    answer = s.cmd("tick query")
    report.check(f"{s.label}: tick query answers", bool(answer.strip()), answer.strip().replace("\n", " ")[:200])
    s.cmd("save-all flush")
    s.stop()


def second_boot(s):
    _, a = s.join("AxisA")
    s.settled("AxisA", "is still in the End after a restart", in_band("end"), 120)
    _, b = s.join("AxisB")
    s.settled("AxisB", "is still in the Nether after a restart", in_band("nether"), 120)
    s.can_build_at("AxisA", "End")
    s.can_build_at("AxisB", "Nether")
    if NETHER_EXIT:
        # The portal link was saved: B walks into the Nether exit frame and comes out at the Overworld frame.
        e = NETHER_EXIT
        s.tp("AxisB", e["x"] + 3, e["y"], e["z"] + 3)
        if s.settled("AxisB", "reaches the Nether exit frame", in_band("nether")):
            time.sleep(16)
            s.tp("AxisB", e["x"], e["y"], e["z"])
            s.settled("AxisB", "goes back through the saved portal link", near(PORTAL_X + 1, PORTAL_Y + 1, PORTAL_Z + 0.5, 4), 120)
    s.stop()


def main():
    if "--" not in sys.argv:
        sys.exit(__doc__)
    split = sys.argv.index("--")
    root, out, bot_dir = (Path(p).resolve() for p in sys.argv[1:4])
    launch = sys.argv[split + 1:]
    out.mkdir(parents=True, exist_ok=True)
    (root / "eula.txt").write_text("eula=true\n")
    props = dict(PROPERTIES, **{"allow-flight": "true", "enforce-secure-profile": "false", "server-port": str(GAME_PORT)})
    (root / "server.properties").write_text("".join(f"{k}={v}\n" for k, v in props.items()))

    report = Report()
    for label, steps in (("first boot", first_boot), ("second boot", second_boot)):
        session = Session(root, launch, out, bot_dir, label, report)
        try:
            session.start()
            steps(session)
        except (AssertionError, queue.Empty, OSError, RuntimeError) as error:
            report.check(f"{label}: run", False, f"{type(error).__name__}: {error}"[:300])
        finally:
            session.close()
            time.sleep(1)
    crashes = sorted((root / "crash-reports").glob("*.txt")) if (root / "crash-reports").is_dir() else []
    report.check("no crash reports", not crashes, ", ".join(c.name for c in crashes) or "none")

    (out / "server-multiplayer.json").write_text(json.dumps(report.checks, indent=1))
    if report.failed:
        for c in report.failed:
            print(f"::error::{c['check']}: {c['detail']}")
        sys.exit(1)
    print("AXIS SERVER MULTIPLAYER PASS")


if __name__ == "__main__":
    main()
