# Chunks3 client play-test (CI only)

The **Chunks3 client play-test** workflow (`.github/workflows/chunks3-client-playtest.yml`) runs an automated
in-game play-test of Chunks3 in a real NeoForge client on a GitHub-hosted `ubuntu-24.04` runner under Xvfb with
Mesa `llvmpipe`.

It is strictly **CI-only** and **dev-only**:
- The driver mod (`chunks3playtest`) lives in the `playtest` source set under `mods/chunks3/neoforge/src/playtest`.
- Only the `:chunks3:neoforge:runPlaytestClient` run loads it; `:chunks3:neoforge:jar`, `runClient`, and `runServer`
  never include or load it (the workflow inspects the built jar to enforce this).
- The driver does nothing unless both `GITHUB_ACTIONS=true` and `C3_PLAYTEST_OUT` are set, and `supervisor.py`
  refuses to run anywhere except a Linux GitHub Actions runner. Never launch the client on a workstation.

## How to run it

### Manual dispatch (`workflow_dispatch`)

From the Actions tab (**Chunks3 client play-test -> Run workflow**) or with the GitHub CLI:

```bash
gh workflow run chunks3-client-playtest.yml --ref <branch>
```

Optional inputs:
- `scenarios` (default `join,travel,zoom,forceload,zoomcubes`; also accepts `all`): comma-separated subset of
  scenarios to run. `join` always runs first to create the singleplayer world.
- `zoom_cubes` (default `auto`, choices `auto`, `on`, `off`): controls the second client launch with
  `-Dchunks3.zoom.cubes=true`. In `auto` and `on`, the pass skips cleanly with status `skipped` when `ZoomPatch`
  is not present in the branch (e.g. on `main` before PR #60 merges).

Example running only cold join and zoom without the second launch:

```bash
gh workflow run chunks3-client-playtest.yml --ref main \
  -f scenarios=join,zoom -f zoom_cubes=off
```

### Pull request label

Add the label `playtest:chunks3` to a pull request whose branch contains `.github/workflows/chunks3-client-playtest.yml`.
The workflow runs when the label is added and on subsequent pushes (`synchronize`) or `reopened` events while the
label remains present (adding unrelated labels does not re-trigger it).

## Scenarios

All scenarios share one freshly created singleplayer **Cubic** world (seed `20261129`, Creative, cheats enabled,
daylight/weather/mob spawning frozen after join) within a ~20-30 minute budget:

1. **Cold join (`join`, check `1-cold-join`)**: opens Create World, picks the `chunks3:cubic` preset, measures time
   to in-world, time to first rendered world frame, and time until far terrain settles (`50%`, `90%`, `99%` overall
   and in view). Requires at least 90% in view within the sampling window.
   Verifies the player is on solid ground and takes four flawless-frame screenshots (yaw 0/90/180/270).
2. **Travel and arrival (`travel`, checks `2a-quit-while-arriving`, `2b-arrival`)**: triggers a 2 km
   `CubicEvents.arriveWhenReady` trip, saves and quits while the arrival is still waiting, reopens the world, and
   verifies the player lands on solid ground with zero `residentHolders` and zero queued arrivals. Then runs the same
   2 km arrival to completion, checks landing/holds/far terrain, and captures east/west screenshots.
   The destination is selected on dry land before either request. Open water allows swimming arrivals,
   which are outside the solid-ground check.
   - **Chunky (`2-chunky`)**: recorded as `skipped` because Chunky is not present in the dev environment.
3. **Zoom profile (`zoom`, check `3-zoom`)**: picks an elevated vantage point with 1-3 km of varied terrain in view,
   waits for far terrain to settle, then narrows the FOV via `ViewportEvent.ComputeFov` from 70 deg to 7 deg (the same
   projection path used by spyglasses and zoom mods so Chunks3's `FarZoom` engages naturally). Captures non-flawless
   timed screenshots before zoom and at 1 s, 6 s, and 15 s, then pans 30 deg over 6 s, holds 10 s, and zooms back out.
   After the measured hold, a second screenshot at the same camera pose temporarily disables clouds and restores
   their prior setting. This control helps diagnose low contrast and never replaces the normal image check.
   Records per-phase frame-time percentiles, frames > 50 ms / > 100 ms, and Chunks3 stage timings (`far_plan`,
   `far_horizon`, `far_decode`, `far_decode_tick`, `far_upload`, `far_mesh`, `far_draw`, `far_walk`, `cube_mesh`,
   `frame`) plus `far_uploads` from the perf log. The log itself also has `far_evict` (letting far columns go) and
   `far_work` (far columns installed, freed and meshed by frame, and meshes a column while loading). In `far`,
   `keptColumns`, `keptBytes` and `keepBudget` are what is held for going back, `askedAgain` the columns asked for once
   more as they may have been built on meanwhile, and `unchanged` those of them that were not.
4. **Forceload near the cube limit (`forceload`, check `2c-forceload`)**: runs after zoom so extra cubes cannot perturb
   zoom timings. Forces 384 chunks, then 640 chunks past `chunkLoaderCubeLimit`, samples average server tick time and
   loaded cubes, verifies Chunks3 warns about `chunkLoaderCubeLimit`, and runs `/forceload remove all`.
5. **Zoom cubes (`zoomcubes`, check `4-zoom-cubes`, optional second launch)**: when `ZoomPatch` exists in the build
   and `zoom_cubes` is not `off`, launches the client a second time with both `-Dchunks3.zoom.cubes=true` and
   `-Dchunks3.zoom.cubes.patch=true`. It reopens the saved world at the same `zoomSpot` from `state.json` and
   captures the F3 `Zoom patch:` line. The second pass uses a 1° vertical FOV to fit the full viewport inside the
   patch at 2 km. The main pass keeps its 7° FOV. Compare timings across runs of the same pass.

## Downloading and reading the report

Download the workflow artifact `chunks3-client-playtest-neoforge`:

```bash
gh run download <run-id> -n chunks3-client-playtest-neoforge -D /tmp/chunks3-playtest
```

Key files in the artifact:
- `playtest-report.json`: merged report across launches:
  - `summary`: counts of check statuses (`pass`, `fail`, `needs-eyes`, `inconclusive`, `skipped`).
  - `checks`: one entry per check with `status`, `summary`, `evidence` (including any `logHits` attributed to that
    scenario), and `screenshots`.
  - `phases`: timed stretches (`join-load`, `join-settle`, `arrival`, `zoom-in`, `pan`, `pan-hold`, `zoom-out`,
    `forceload`) with both direct driver frame/stage counters (`frames`, `stages`) and overlapping 5-second windows
    aggregated from Chunks3's `chunks3/perf/latest*.jsonl` (`perfLog`, including `far_uploads`).
  - `launches` and `logHits`: per-launch wall time, shutdown time after quit request, exit code, crash reports, and
    deduplicated Chunks3/mixin error lines.
- `screenshots/*.png`: PNG captures for every scenario (`1-join-*`, `2a-rejoin`, `2b-arrival-*`, `3-zoom-*`, and
  `4-zoomcubes-*` when run).
- `latest-<launch>.log`, `debug-<launch>.log`, `client-console-<launch>.log`: Minecraft and Gradle logs.
- `perf-<launch>-latest*.jsonl`: raw Chunks3 local performance logs.

### Interpreting results

- **Software rendering caveat**: Mesa `llvmpipe` renders on CPU, so absolute FPS and frame times are much slower than
  a real GPU. Use frame-time percentiles, > 50 ms frame counts, and stage totals as **relative evidence** (comparing
  the same phase before and after a PR), not against hardware FPS targets.
- **`needs-eyes` status**: zoom checks verify that `FarZoom` engaged and screenshots are not black/flat, then mark
  `needs-eyes` so a human or reviewer inspects the `0-before`, `1s`, `6s`, `15s`, `pan-end`, and `pan-hold-10s` images
  to judge terrain sharpening and visual quality.
- **Flawless frames**: the driver registers `PlaytestFlawless` via `frex:flawless_frames_handler` in
  `neoforge.mods.toml`. Settlement screenshots (`1-join-*`, `2a-rejoin`, `2b-arrival-*`) enable flawless frames so the
  frame shows complete terrain; zoom timeline screenshots leave flawless frames off to capture what a player sees at
  1 s / 6 s / 15 s.
- **Exit status**: the GitHub Actions job fails only if the harness itself crashes or times out before completing, or
  if the release jar contains harness files. Individual scenario failures appear in the step summary, as workflow
  warnings, and inside `playtest-report.json`.
