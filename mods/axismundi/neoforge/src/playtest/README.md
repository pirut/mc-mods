# Axis Mundi client play-test (CI only)

The **Axis Mundi client play-test** workflow (`.github/workflows/axismundi-client-playtest.yml`) runs the
play-test checklist in a real NeoForge client on a GitHub-hosted Linux runner, under Xvfb with Mesa llvmpipe.
Never run it on a workstation: the driver is inert without the CI supervisor, and the supervisor refuses to start
outside GitHub Actions.

- `java/.../playtest/` is the `axismundiplaytest` driver mod. It lives in this `playtest` source set, so no release
  jar contains it (the workflow checks the jars). Only the `playtestClient` run loads it; `runClient` does not.
- `supervisor.py` writes `options.txt`, launches `runPlaytestClient` under `xvfb-run`, enforces the time budget,
  times the shutdown after the final quit, copies the logs and scans them, and merges the results into the report.
- The driver creates a world with the Axis Mundi preset (seed 1729, Creative, cheats on), walks the stations,
  waits for the cubes with `AxisReadiness` and for Chunks3's meshes, and turns on Chunks3's flawless frames for each
  screenshot. It writes `playtest-report.json` with pass, fail, inconclusive, needs-eyes or not-automated per check.

The artifact `axismundi-client-playtest-neoforge` holds `screenshots/`, `playtest-report.json`, `latest.log`,
`debug.log` and the console log. The job fails only when the harness does not finish; mod failures show in the run
summary, as warnings, and in the report.
