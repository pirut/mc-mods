"""Runs the Axis Mundi client play-test on a GitHub Actions runner and collects its results.

Launches the NeoForge dev client (the playtestClient run, which alone loads the axismundiplaytest driver) under
Xvfb with Mesa llvmpipe, enforces a time budget, times the shutdown after the driver asks the game to quit, copies
the logs, scans them for errors, and merges those results into playtest-report.json.

It refuses to run anywhere but a Linux GitHub Actions runner: the client is never launched on a workstation.
"""

import json
import os
import re
import shutil
import signal
import subprocess
import sys
import time
from pathlib import Path

REPO = Path(__file__).resolve().parents[5]
LOADER = os.getenv("AXIS_PLAYTEST_LOADER", "neoforge")
VARIANT = os.getenv("AXIS_PLAYTEST_VARIANT", "plain")
GAME = REPO / "mods/axismundi" / LOADER / "run-playtest"
BUDGET_S = int(os.environ.get("AXIS_PLAYTEST_WALL_MIN", "34")) * 60
SHUTDOWN_LIMIT_S = 90

OPTIONS = {
    "renderDistance": "5",
    "simulationDistance": "5",
    "pauseOnLostFocus": "false",
    "onboardAccessibility": "false",
    "tutorialStep": "none",
    "narrator": "0",
    "joinedFirstServer": "true",
    "skipMultiplayerWarning": "true",
    "realmsNotifications": "false",
    "soundCategory_master": "0.0",
    "maxFps": "60",
    "enableVsync": "false",
    "graphicsMode": "0",
    "guiScale": "2",
    "fov": "0.0",
    "chatVisibility": "0",
}

JVM_ARGS = "-Xmx6G -XX:+UseG1GC -Dchunks3.far.detail=4"


def stop(process):
    """Stops the process group created for this launch (xvfb-run, Gradle and the game JVM)."""
    for sig in (signal.SIGTERM, signal.SIGKILL):
        try:
            os.killpg(process.pid, sig)
        except ProcessLookupError:
            return
        try:
            process.wait(timeout=15)
            return
        except subprocess.TimeoutExpired:
            continue


def scan_logs(paths):
    """Record mod errors and exceptions. Every ERROR in a graphics run is also a failure."""
    hits = []
    pattern = re.compile(r"axismundi|chunks3|mixin|iris|sodium|shader", re.IGNORECASE)
    # Known runner noise: the narrator's missing text-to-speech library, and Iris's online update check
    # (a GitHub download that sometimes answers 500 on runners; it changes nothing in the game).
    noise = re.compile(r"flite|Narrator|libflite|Iris Update Check|Iris-Update-Index", re.IGNORECASE)
    for path in paths:
        if not path.is_file():
            continue
        lines = path.read_text(errors="replace").splitlines()
        for i, line in enumerate(lines):
            error = "/ERROR]" in line or "[ERROR]" in line or " ERROR " in line
            # WARN-level optional-mixin lookups mention ClassNotFoundException inline. A standalone
            # throwable or cause begins a stack trace, while an ERROR-level message always counts.
            exception = re.match(r"(?:Caused by: |Exception in thread \"[^\"]+\" )?[\w.$]+(?:Exception|Error)(?:[: ]|$)", line.lstrip())
            if not (error or exception) or noise.search(line):
                continue
            # The line itself, or the stack frames right after it, must point at our code. File paths (a
            # classpath in a native-library message) and the dev source folders do not count.
            window = "\n".join(lines[i:i + 12])
            window = re.sub(r"(/[\w.+-]+)+(\.jar|/main)?", "<path>", window)
            if pattern.search(window) or (error and VARIANT in ("shader", "sodium-iris")):
                hits.append({"file": path.name, "line": i + 1, "text": line.strip()[:400]})
    # The same message repeats a lot; keep the first of each.
    seen, unique = set(), []
    for h in hits:
        key = re.sub(r"\d+", "#", h["text"])[:200]
        if key in seen:
            continue
        seen.add(key)
        unique.append(h)
    return unique


def main():
    if os.environ.get("GITHUB_ACTIONS") != "true" or not sys.platform.startswith("linux"):
        sys.exit("The Axis Mundi client play-test runs only on Linux GitHub Actions runners.")
    out = Path(sys.argv[1]).resolve()
    out.mkdir(parents=True, exist_ok=True)
    GAME.mkdir(parents=True, exist_ok=True)
    (GAME / "options.txt").write_text("".join(f"{k}:{v}\n" for k, v in OPTIONS.items()))
    env = dict(os.environ)
    env.update(
        AXIS_PLAYTEST_OUT=str(out),
        LIBGL_ALWAYS_SOFTWARE="1",
        GALLIUM_DRIVER="llvmpipe",
        ALSOFT_DRIVERS="null",
    )
    task = "runGraphicsClient" if LOADER == "fabric" and VARIANT in ("shader", "sodium-iris") else "runPlaytestClient"
    command = [
        "xvfb-run", "-a", "-s", "-screen 0 1280x720x24",
        "./gradlew", "--configure-on-demand", "--console=plain", f":axismundi:{LOADER}:{task}",
        f"-PplaytestJvmArgs={JVM_ARGS}",
    ]
    if VARIANT in ("shader", "sodium-iris"):
        command.append("-PplaytestShaders")
    print("+", " ".join(command), flush=True)
    start = time.monotonic()
    result = {"settings": {"options": OPTIONS, "jvm": JVM_ARGS, "xvfb": "1280x720x24", "gl": "Mesa llvmpipe (LIBGL_ALWAYS_SOFTWARE=1)"}}
    with (out / "client-console.log").open("w") as log:
        process = subprocess.Popen(command, cwd=REPO, env=env, stdout=log, stderr=subprocess.STDOUT, start_new_session=True)
        quit_seen = None
        hung = False
        while process.poll() is None:
            now = time.monotonic()
            if quit_seen is None and (out / "quit-requested").is_file():
                quit_seen = now
                print("driver asked the game to quit", flush=True)
            if quit_seen is not None and now - quit_seen > SHUTDOWN_LIMIT_S:
                hung = True
                print(f"game still running {SHUTDOWN_LIMIT_S} s after the quit request; killing it", flush=True)
                break
            if now - start > BUDGET_S:
                print(f"wall-clock budget of {BUDGET_S} s spent; killing the game", flush=True)
                break
            time.sleep(1)
        exit_time = time.monotonic()
        marker = out / "quit-requested"
        if quit_seen is None and marker.is_file():
            # A clean client can write the marker and exit between two polls.
            quit_seen = exit_time - max(0, time.time() - marker.stat().st_mtime)
        stop(process)
    result["exitCode"] = process.returncode
    result["wallSeconds"] = round(exit_time - start)
    result["shutdownSeconds"] = round(exit_time - quit_seen, 1) if quit_seen is not None else None
    result["hungOnQuit"] = hung

    for name in ("latest.log", "debug.log"):
        src = GAME / "logs" / name
        if src.is_file():
            shutil.copy(src, out / name)
    crashes = sorted((GAME / "crash-reports").glob("*.txt")) if (GAME / "crash-reports").is_dir() else []
    if crashes:
        (out / "crash-reports").mkdir(exist_ok=True)
        for c in crashes:
            shutil.copy(c, out / "crash-reports" / c.name)
    hits = scan_logs([out / "latest.log", out / "debug.log"])

    report_path = out / "playtest-report.json"
    report = json.loads(report_path.read_text()) if report_path.is_file() else {"checks": [], "meta": {}}
    checks = report.setdefault("checks", [])

    def upsert(entry):
        for i, c in enumerate(checks):
            if c["id"] == entry["id"]:
                merged = dict(c)
                merged["evidence"] = {**c.get("evidence", {}), **entry.get("evidence", {})}
                for k in ("status", "summary"):
                    if k in entry:
                        merged[k] = entry[k]
                checks[i] = merged
                return
        checks.append(entry)

    quit_ok = quit_seen is not None and not hung
    quit_check = next((c for c in checks if c["id"] == "6.4-quit"), None)
    in_game_ok = quit_check is not None and quit_check.get("status") == "pass"
    upsert({
        "id": "6.4-quit", "title": "Quitting the world doesn't hang",
        "status": "pass" if quit_ok and in_game_ok else ("fail" if hung or (quit_check and quit_check.get("status") == "fail") else "inconclusive"),
        "summary": (quit_check or {}).get("summary", "the driver never reached the final quit")
        + (f"; the game process exited {result['shutdownSeconds']} s after the quit request" if quit_seen is not None and not hung
           else (f"; the game was still running {SHUTDOWN_LIMIT_S} s after the quit request" if hung else "")),
        "evidence": {"processShutdownSeconds": result["shutdownSeconds"], "hung": hung, "exitCode": result["exitCode"]},
        "screenshots": [],
    })
    upsert({
        "id": "6.5-log", "title": "No crashes, and no red errors mentioning axismundi, chunks3 or mixin in the logs",
        "status": "pass" if not hits and not crashes else "fail",
        "summary": f"{len(hits)} distinct mod, mixin or graphics errors; {len(crashes)} crash report(s)",
        "evidence": {"hits": hits[:80], "crashReports": [c.name for c in crashes]},
        "screenshots": [],
    })
    report["supervisor"] = result
    counts = {}
    for c in checks:
        counts[c["status"]] = counts.get(c["status"], 0) + 1
    report["summary"] = counts
    report_path.write_text(json.dumps(report, indent=2))

    complete = "finished" in report.get("meta", {}) and "aborted" not in report["meta"] and result["exitCode"] == 0
    lines = [f"## Axis Mundi client play-test ({LOADER}, {VARIANT})", "",
             f"Harness {'completed' if complete else 'did NOT complete'}; wall {result['wallSeconds']} s; "
             f"shutdown {result['shutdownSeconds']} s; summary {counts}", "",
             "| Check | Status | Summary |", "| --- | --- | --- |"]
    for c in sorted(checks, key=lambda c: c["id"]):
        summary = str(c.get("summary", "")).replace("|", "/").replace("\n", " ")[:300]
        lines.append(f"| {c['id']} {c.get('title', '')} | {c['status']} | {summary} |")
    summary_file = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary_file:
        with open(summary_file, "a") as f:
            f.write("\n".join(lines) + "\n")
    print("\n".join(lines))
    for c in checks:
        if c["status"] == "fail":
            print(f"::error title=Axis Mundi play-test {c['id']}::{str(c.get('summary', ''))[:500]}")
    if not complete:
        tail = (out / "client-console.log").read_text(errors="replace").splitlines()[-120:]
        print("\n".join(tail), file=sys.stderr)
        sys.exit("The play-test harness did not finish; see the artifact's logs.")

    unresolved = [c["id"] for c in checks if c["status"] in {"fail", "inconclusive", "not-automated"}
                  and c.get("summary") != "skipped: section not selected"]
    if unresolved:
        sys.exit("Unresolved checks: " + ", ".join(unresolved))


if __name__ == "__main__":
    main()
