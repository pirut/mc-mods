"""Runs the Chunks3 client play-test on a GitHub Actions runner and collects its results.

Launches the NeoForge dev client (the playtestClient run, which alone loads the chunks3playtest driver) under Xvfb
with Mesa llvmpipe, once for the main scenarios and, when the build has PR #60's zoom cubes, once more with
the opt-in real-cube patch enabled. For each launch it enforces a time budget, times the shutdown after the driver asks the
game to quit, copies the logs and the Chunks3 perf log, and scans the log for errors section by section. Then it
merges the launches into playtest-report.json, with the perf-log windows of each timed phase.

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
from datetime import datetime, timedelta
from pathlib import Path

REPO = Path(__file__).resolve().parents[5]
GAME = REPO / "mods/chunks3/neoforge/run-playtest"
ZOOM_PATCH = REPO / "mods/chunks3/common/src/main/java/io/github/pirut/chunks3/client/ZoomPatch.java"
SHUTDOWN_LIMIT_S = 90

OPTIONS = {
    "renderDistance": "6",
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
    "bobView": "false",
    "chatVisibility": "0",
}

BASE_JVM = "-Xmx6G -XX:+UseG1GC"

# Which report checks each driver section's log lines belong to.
SECTION_CHECKS = {
    "join": ["1-cold-join"],
    "setup": ["1-cold-join"],
    "travel": ["2a-quit-while-arriving", "2b-arrival"],
    "forceload": ["2c-forceload"],
    "zoom": ["3-zoom"],
    "zoomcubes": ["4-zoom-cubes"],
}


def _pgroup_alive(pgid):
    """True while any process in process group pgid still exists."""
    try:
        os.killpg(pgid, 0)
        return True
    except ProcessLookupError:
        return False
    except PermissionError:
        return True


def _reap_if_exited(process):
    if process.poll() is not None:
        try:
            process.wait(timeout=0)
        except subprocess.TimeoutExpired:
            pass


def stop(process, grace_s=15.0):
    """Stops the entire process group created for this launch (xvfb-run, Gradle and the game JVM)."""
    pgid = process.pid
    _reap_if_exited(process)
    if _pgroup_alive(pgid):
        try:
            os.killpg(pgid, signal.SIGTERM)
        except ProcessLookupError:
            pass
        deadline = time.monotonic() + grace_s
        while time.monotonic() < deadline:
            _reap_if_exited(process)
            if not _pgroup_alive(pgid):
                break
            time.sleep(0.2)
    # Even if the wrapper exited on SIGTERM, kill any surviving descendants in the process group.
    if _pgroup_alive(pgid):
        try:
            os.killpg(pgid, signal.SIGKILL)
        except ProcessLookupError:
            pass
        deadline = time.monotonic() + 5.0
        while time.monotonic() < deadline:
            _reap_if_exited(process)
            if not _pgroup_alive(pgid):
                break
            time.sleep(0.1)
    try:
        process.wait(timeout=5)
    except subprocess.TimeoutExpired:
        pass


def read_report(path):
    return json.loads(path.read_text()) if path.is_file() else {"checks": [], "meta": {}, "phases": []}


def harness_completed(report_meta):
    """True when the driver reached finish() without aborting on an unexpected exception."""
    return bool(report_meta) and "finished" in report_meta and not report_meta.get("aborted")


def scan_log(path):
    """ERROR lines and exceptions that point at chunks3 or a mixin, each with the driver section it fell in."""
    hits = []
    if not path.is_file():
        return hits
    pattern = re.compile(r"chunks3|mixin|cubic", re.IGNORECASE)
    # Runner noise that names no mod (the narrator's missing text-to-speech library) and the driver's own lines.
    noise = re.compile(r"flite|Narrator|libflite|\[playtest\]", re.IGNORECASE)
    section_line = re.compile(r"\[playtest\] == (section|end) (\S+)")
    lines = path.read_text(errors="replace").splitlines()
    section = "startup"
    for i, line in enumerate(lines):
        m = section_line.search(line)
        if m:
            section = m.group(2) if m.group(1) == "section" else "between"
            continue
        error = "/ERROR]" in line or "[ERROR]" in line or " ERROR " in line
        exception = re.search(r"\b[\w.$]+(Exception|Error)\b(:|$)", line) and not line.lstrip().startswith("at ")
        if not (error or exception) or noise.search(line):
            continue
        # The line itself, or the stack frames right after it, must point at our code. File paths do not count.
        window = "\n".join(lines[i:i + 12])
        window = re.sub(r"(/[\w.+-]+)+(\.jar|/main)?", "<path>", window)
        if pattern.search(window):
            hits.append({"file": path.name, "line": i + 1, "section": section, "text": line.strip()[:400]})
    seen, unique = set(), []
    for h in hits:
        key = (h["section"], re.sub(r"\d+", "#", h["text"])[:200])
        if key in seen:
            continue
        seen.add(key)
        unique.append(h)
    return unique


def parse_utc(text):
    return datetime.fromisoformat(text.replace("Z", "+00:00"))


def perf_windows(out, launch_name):
    windows = []
    rotated = sorted(out.glob(f"perf-{launch_name}-latest.*.jsonl"), reverse=True)
    current = out / f"perf-{launch_name}-latest.jsonl"
    files = rotated + ([current] if current.is_file() else [])
    for path in files:
        for line in path.read_text(errors="replace").splitlines():
            try:
                record = json.loads(line)
            except ValueError:
                continue
            if record.get("type") == "window":
                windows.append(record)
    return windows


def aggregate(windows, start, end):
    """Sums the 5 s perf-log windows that overlap [start, end]: stages, far uploads, frames over 50 ms."""
    chosen = []
    for w in windows:
        try:
            w_end = parse_utc(w["utc"])
        except (KeyError, ValueError):
            continue
        w_start = w_end - timedelta(seconds=float(w.get("window_seconds", 5)))
        if w_end >= start and w_start <= end:
            chosen.append(w)
    out = {"windows": len(chosen)}
    if not chosen:
        return out
    stages = {}
    for name in ("far_plan", "far_horizon", "far_decode", "far_decode_tick", "far_upload", "far_mesh", "far_draw", "frame"):
        calls = sum(w.get("stages", {}).get(name, {}).get("calls", 0) for w in chosen)
        total = sum(w.get("stages", {}).get(name, {}).get("cpu_ms_total", 0) for w in chosen)
        stages[name] = {"calls": calls, "cpuMsTotal": round(total, 2), "cpuMsMean": round(total / calls, 3) if calls else 0}
    out["stages"] = stages
    ups = [w.get("far_uploads", {}) for w in chosen if w.get("far_uploads")]
    if ups:
        out["far_uploads"] = {
            "count": sum(u.get("count", 0) for u in ups),
            "bytes": sum(u.get("bytes", 0) for u in ups),
            "largestBytes": max(u.get("largestBytes", 0) for u in ups),
            "largestMs": round(max(u.get("largestMs", 0) for u in ups), 2),
            "decodeQueuedPeak": max(u.get("decodeQueuedPeak", 0) for u in ups),
            "longestDecodeTickMs": round(max(u.get("longestDecodeTickMs", 0) for u in ups), 2),
        }
    frames = [w.get("frames", {}) for w in chosen]
    out["frames"] = {
        "frames": sum(f.get("frames", 0) for f in frames),
        "over50": sum(f.get("over50", 0) for f in frames),
        "over100": sum(f.get("over100", 0) for f in frames),
        "worstWindowP95UpperMs": max(f.get("p95UpperMs", 0) for f in frames),
        "worstWindowP99UpperMs": max(f.get("p99UpperMs", 0) for f in frames),
        "maxMs": round(max(f.get("maxMs", 0) for f in frames), 1),
    }
    return out


def launch(name, out, jvm, scenarios, zoom_cubes, budget_min, wall_min):
    """One client launch; returns the supervisor's facts about it."""
    GAME.mkdir(parents=True, exist_ok=True)
    (GAME / "options.txt").write_text("".join(f"{k}:{v}\n" for k, v in OPTIONS.items()))
    for stale in ("logs/latest.log", "logs/debug.log"):
        p = GAME / stale
        if p.exists():
            p.unlink()
    perf_dir = GAME / "chunks3" / "perf"
    if perf_dir.is_dir():
        shutil.rmtree(perf_dir)
    quit_flag = out / "quit-requested"
    if quit_flag.exists():
        quit_flag.unlink()
    env = dict(os.environ)
    env.update(
        C3_PLAYTEST_OUT=str(out),
        C3_PLAYTEST_LAUNCH=name,
        C3_PLAYTEST_SCENARIOS=scenarios,
        C3_PLAYTEST_ZOOM_CUBES=zoom_cubes,
        C3_PLAYTEST_BUDGET_MIN=str(budget_min),
        LIBGL_ALWAYS_SOFTWARE="1",
        GALLIUM_DRIVER="llvmpipe",
        ALSOFT_DRIVERS="null",
    )
    command = [
        "xvfb-run", "-a", "-s", "-screen 0 1280x720x24",
        "./gradlew", "--no-daemon", "--console=plain", ":chunks3:neoforge:runPlaytestClient",
        f"-PplaytestJvmArgs={jvm}",
    ]
    print(f"[{name}] +", " ".join(command), flush=True)
    start = time.monotonic()
    budget = wall_min * 60
    facts = {"launch": name, "jvm": jvm, "scenarios": scenarios}
    with (out / f"client-console-{name}.log").open("w") as log:
        process = subprocess.Popen(command, cwd=REPO, env=env, stdout=log, stderr=subprocess.STDOUT, start_new_session=True)
        quit_seen = None
        hung = False
        while process.poll() is None:
            now = time.monotonic()
            if quit_seen is None and quit_flag.is_file():
                quit_seen = now
                print(f"[{name}] driver asked the game to quit", flush=True)
            if quit_seen is not None and now - quit_seen > SHUTDOWN_LIMIT_S:
                hung = True
                print(f"[{name}] game still running {SHUTDOWN_LIMIT_S} s after the quit request; killing it", flush=True)
                break
            if now - start > budget:
                print(f"[{name}] wall-clock budget of {budget} s spent; killing the game", flush=True)
                break
            time.sleep(1)
        exit_time = time.monotonic()
        stop(process)
    facts["exitCode"] = process.returncode
    facts["wallSeconds"] = round(exit_time - start)
    facts["shutdownSeconds"] = round(exit_time - quit_seen, 1) if quit_seen is not None else None
    facts["hungOnQuit"] = hung
    for log_name in ("latest.log", "debug.log"):
        src = GAME / "logs" / log_name
        if src.is_file():
            shutil.copy(src, out / log_name.replace(".log", f"-{name}.log"))
    if perf_dir.is_dir():
        for f in perf_dir.glob("latest*.jsonl"):
            shutil.copy(f, out / f"perf-{name}-{f.name}")
    crashes = sorted((GAME / "crash-reports").glob("*.txt")) if (GAME / "crash-reports").is_dir() else []
    if crashes:
        (out / "crash-reports").mkdir(exist_ok=True)
        for c in crashes:
            shutil.copy(c, out / "crash-reports" / c.name)
    facts["crashReports"] = [c.name for c in crashes]
    facts["logHits"] = scan_log(out / f"latest-{name}.log")
    return facts


def main():
    if os.environ.get("GITHUB_ACTIONS") != "true" or not sys.platform.startswith("linux"):
        sys.exit("The Chunks3 client play-test runs only on Linux GitHub Actions runners.")
    out = Path(sys.argv[1]).resolve()
    out.mkdir(parents=True, exist_ok=True)
    scenarios = os.environ.get("C3_PLAYTEST_SCENARIOS", "join,travel,zoom,forceload,zoomcubes").strip().lower().replace(" ", "")
    if not scenarios or scenarios == "all":
        scenarios = "join,travel,zoom,forceload,zoomcubes"
    wanted = {s for s in scenarios.split(",") if s}
    zoom_cubes = os.environ.get("C3_PLAYTEST_ZOOM_CUBES", "auto").strip().lower()

    main_jvm = BASE_JVM + (" -Dchunks3.zoom.cubes=false" if zoom_cubes == "off" else "")
    launches = [launch("main", out, main_jvm, scenarios, zoom_cubes, budget_min=22, wall_min=30)]
    main_report = read_report(out / "report-main.json")
    skipped_cubes = None
    if zoom_cubes == "off" or (zoom_cubes == "auto" and "zoomcubes" not in wanted):
        skipped_cubes = "not selected for this run"
    elif not ZOOM_PATCH.is_file():
        skipped_cubes = "this build has no ZoomPatch (PR #60's zoom cubes are not in it)"
    elif not harness_completed(main_report.get("meta", {})):
        skipped_cubes = "the main launch did not complete cleanly"
    elif not (out / "state.json").is_file():
        skipped_cubes = "the main launch left no world or zoom spot to reuse"
    if skipped_cubes is None:
        launches.append(launch("zoomcubes", out, BASE_JVM + " -Dchunks3.zoom.cubes=true -Dchunks3.zoom.cubes.patch=true", scenarios, zoom_cubes, budget_min=10, wall_min=14))

    checks, phases, meta = [], [], {}
    for facts in launches:
        report = read_report(out / f"report-{facts['launch']}.json")
        report_meta = report.get("meta", {})
        facts["aborted"] = report_meta.get("aborted")
        facts["finished"] = harness_completed(report_meta)
        meta[facts["launch"]] = report_meta
        checks.extend(report.get("checks", []))
        windows = perf_windows(out, facts["launch"])
        for p in report.get("phases", []):
            try:
                p["perfLog"] = aggregate(windows, parse_utc(p["startUtc"]), parse_utc(p["endUtc"]))
            except (KeyError, ValueError) as e:
                p["perfLog"] = {"error": str(e)}
            p["launch"] = facts["launch"]
            phases.append(p)
    if skipped_cubes is not None and not any(c["id"] == "4-zoom-cubes" for c in checks):
        checks.append({"id": "4-zoom-cubes", "title": "Zoom cubes pass (-Dchunks3.zoom.cubes=true)", "status": "skipped",
                       "summary": skipped_cubes, "evidence": {}, "screenshots": []})

    by_id = {c["id"]: c for c in checks}
    # Each scenario's log errors go with its checks; an error fails the check.
    for facts in launches:
        for hit in facts["logHits"]:
            for cid in SECTION_CHECKS.get(hit["section"], []):
                c = by_id.get(cid)
                if c is not None:
                    c.setdefault("evidence", {}).setdefault("logHits", []).append(hit)
    for c in checks:
        hits = c.get("evidence", {}).get("logHits", [])
        if hits and c["status"] != "skipped":
            c["status"] = "fail"
            c["summary"] = f"{len(hits)} chunks3/mixin error line(s) in the log during this scenario; " + c.get("summary", "")
    for facts in launches:
        q = by_id.get(f"quit-{facts['launch']}")
        if q is not None:
            q.setdefault("evidence", {}).update({"processShutdownSeconds": facts["shutdownSeconds"], "hung": facts["hungOnQuit"]})
            if facts["hungOnQuit"]:
                q["status"] = "fail"
                q["summary"] += f"; the game was still running {SHUTDOWN_LIMIT_S} s after the quit request"
            elif facts["shutdownSeconds"] is not None:
                q["summary"] += f"; the game process exited {facts['shutdownSeconds']} s after the quit request"
    for facts in launches:
        other = [h for h in facts["logHits"] if h["section"] not in SECTION_CHECKS]
        checks.append({
            "id": f"log-{facts['launch']}", "title": f"No crashes, and no chunks3/mixin errors outside the scenarios ({facts['launch']} launch)",
            "status": "pass" if not other and not facts["crashReports"] else "fail",
            "summary": f"{len(other)} distinct error line(s) outside the scenarios (startup, between sections, shutdown); "
                       f"{len(facts['crashReports'])} crash report(s); {len(facts['logHits'])} in all",
            "evidence": {"hits": other[:60], "crashReports": facts["crashReports"]}, "screenshots": [],
        })

    counts = {}
    for c in checks:
        counts[c["status"]] = counts.get(c["status"], 0) + 1
    merged = {"summary": counts, "checks": checks, "phases": phases, "launches": [{k: v for k, v in f.items() if k != "logHits"} for f in launches],
              "logHits": {f["launch"]: f["logHits"][:120] for f in launches}, "meta": meta,
              "settings": {"options": OPTIONS, "xvfb": "1280x720x24", "gl": "Mesa llvmpipe (LIBGL_ALWAYS_SOFTWARE=1)"}}
    (out / "playtest-report.json").write_text(json.dumps(merged, indent=2))

    complete = all(f["finished"] for f in launches)
    lines = ["## Chunks3 client play-test (NeoForge, Mesa llvmpipe)", "",
             "Frame and stage numbers come from a software renderer: compare them between runs, not with targets.", "",
             *[f"- {f['launch']}: harness {'completed' if f['finished'] else 'ABORTED (' + str(f['aborted']) + ')' if f.get('aborted') else 'did NOT complete'}, "
               f"wall {f['wallSeconds']} s, shutdown {f['shutdownSeconds']} s, {len(f['logHits'])} log hit(s)" for f in launches],
             f"- summary {counts}", "",
             "| Check | Status | Summary |", "| --- | --- | --- |"]
    for c in checks:
        summary = str(c.get("summary", "")).replace("|", "/").replace("\n", " ")[:400]
        lines.append(f"| {c['id']} {c.get('title', '')} | {c['status']} | {summary} |")
    lines += ["", "| Phase | Seconds | Frames p50/p95/p99/max ms | > 50 ms | far_plan ms | far_horizon ms | far_decode ms | far_decode_tick ms | uploads |",
              "| --- | --- | --- | --- | --- | --- | --- | --- | --- |"]
    for p in phases:
        fr, st = p.get("frames", {}), p.get("stages", {})
        up = p.get("perfLog", {}).get("far_uploads", {})
        lines.append(f"| {p['launch']}/{p['name']} | {p.get('seconds')} | {fr.get('p50Ms')}/{fr.get('p95Ms')}/{fr.get('p99Ms')}/{fr.get('maxMs')} | "
                     f"{fr.get('over50ms')} of {fr.get('count')} | {st.get('far_plan', {}).get('cpuMsTotal')} | {st.get('far_horizon', {}).get('cpuMsTotal')} | "
                     f"{st.get('far_decode', {}).get('cpuMsTotal')} | {st.get('far_decode_tick', {}).get('cpuMsTotal')} | "
                     f"{up.get('count', '-')} ({up.get('bytes', 0) >> 20} MiB) |")
    summary_file = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary_file:
        with open(summary_file, "a") as f:
            f.write("\n".join(lines) + "\n")
    print("\n".join(lines))
    for c in checks:
        if c["status"] == "fail":
            print(f"::warning title=Chunks3 play-test {c['id']}::{str(c.get('summary', ''))[:500]}")
    if not complete:
        for f in launches:
            if not f["finished"]:
                log_path = out / f"client-console-{f['launch']}.log"
                if log_path.is_file():
                    print(f"=== tail of {log_path.name} ===", file=sys.stderr)
                    print("\n".join(log_path.read_text(errors="replace").splitlines()[-150:]), file=sys.stderr)
        sys.exit("The play-test harness did not finish; see the artifact's logs.")


if __name__ == "__main__":
    main()
