# Blood Feud test bridge

A dedicated Minecraft server with Blood Feud, no window and no client, that a script drives over RCON. It is for
checking in the real game what the unit tests can't: the mod's choices on a live server, what reading the ground costs
the server thread, and whether a settlement build survives a real restart.

```bash
tools/bridge/bridge start --world mine --fresh --strategy on
tools/bridge/bridge cmd "bloodfeud bridge watch 0 0"
tools/bridge/bridge cmd "bloodfeud bridge pack rotten 300 200 2 6"
tools/bridge/bridge wait-nights 5
tools/bridge/bridge cmd "bloodfeud bridge minds"
tools/bridge/bridge read-log --check
tools/bridge/bridge stop
```

## Running it

- **Guix:** `tools/bridge/bridge` runs itself in `guix shell -m tools/bridge/manifest.scm` (JDK 21, Python). Nothing
  graphical is needed: the server runs headless (`nogui`).
- **Elsewhere:** it uses the `python3` on PATH and the JDK that `./gradlew` finds. `BRIDGE_NO_GUIX=1` skips guix.
- The server is `./gradlew --no-daemon :bloodfeud:fabric:runBridge`: a Fabric dev server in
  `mods/bloodfeud/fabric/run-bridge/` (git-ignored), started with `-Dbloodfeud.bridge=true`. The bridge accepts the
  Minecraft EULA in that folder only, writes its `server.properties` (offline mode, RCON on, a random RCON password)
  on every start, and its own `config/bloodfeud.properties` lines.
- Ports: 25590 (game) and 25591 (RCON), or `BRIDGE_SERVER_PORT` / `BRIDGE_RCON_PORT`.
- A start fails with the last log lines if Gradle fails, Minecraft fails, the server isn't ready in 15 minutes, or the
  mod throws while starting. `read-log --check` and every scenario fail on a stack trace that goes through the mod.

## Commands of the bridge script

| Command | What it does |
| --- | --- |
| `start [--world W] [--seed N] [--fresh] [--strategy on\|off]` | Starts the server and waits for "Done" and RCON |
| `stop` | `/stop` over RCON (the world is saved), waits, kills only if it hangs |
| `cmd "<command>"` | Runs one command and prints the answer (long answers are read whole) |
| `wait-nights N` | `/time add 24000` N times, waiting each time until the mod has played the night |
| `read-log [--all] [--check] [--debug]` | Errors, warnings and the mod's lines; `--debug` adds `logs/debug.log` |
| `status` | `/bloodfeud bridge status` as a dictionary |
| `scenario base\|terrain\|restart\|army\|mine` | See below; results go to `tools/bridge/out/<time>-<name>/` (git-ignored) |

`wait-nights` moves the clock with `/time add` rather than `/time set`: always forward, so the mod never sees time
turned back (it treats that as a reset).

## `/bloodfeud bridge` (only on a server started with `-Dbloodfeud.bridge=true`)

| Subcommand | |
| --- | --- |
| `status` | Spawn, nights played, longest night, packs, Brutes, strategy, pending decisions, actions |
| `watch <x> <z>` / `watch clear` | A place that counts as a player at night, so packs wake with nobody online |
| `pack <family> <x> <z> <brutes> <grunts> [tier]` | A pack living at (x, z) |
| `camp <family> <x> <z> <tier>` | A pack and a command build at (x, z), like `/bloodfeud camp` without a player |
| `packs`, `minds`, `works` | One line per pack; every pack's mind (what `/bloodfeud mind` shows, plus its last decision's factors); builds |
| `land` / `land map <cx> <cz> <r>` | Territory (TERRITORY.md): the land reader, each pack's ground and markers; a text map, a letter a chunk |
| `lang <code>` | What a player reading in that language sees of every pack (names, settlements, chronicles, minds) |
| `mine` / `mine who` | Miners (WORK.md): each pack's face, stores and loads, what it digs, its miners; then each miner's state |
| `perf` / `perf reset` | Tick times (the server's record plus the mod's own part), longest night, terrain reads |
| `terrain clear` | Forget every reading of the ground (to measure reading it again) |
| `log debug\|info` | The mod's log level |

`/bloodfeud mind` needs a player; from the console it answers "A player is required", so the scenarios save
`bridge minds` instead (and the console refusal, once).

## Scenarios

- **base**: the same new world (fixed seed, the same 12 packs round spawn), 10 nights with the strategy on and then
  off. Every pack's mind is saved after each night; `compare.txt` sets the two side by side.
- **terrain** (AC-25, game side): 60 packs read their ground on the same night. Passes if no read ran on the server
  thread and at most one call into the terrain (the first of the server's life) held it for 1 ms or more. Also saves
  tick times with and without reads.
- **restart** (AC-24, a real restart): a pack's camp is built slowly (`campBlocksPerMinute=6`); the server stops part
  way, starts again, and the build must resume from the same step and finish.

- **army** (war-room feasibility test C0.3): a flat world; 100, 300 and 600 real mobs in bands of 20, commanded once
  a second by the general and every band leader at once, off the server thread, in Java and in Kawa; tick times
  with and without the war room (`--sizes`, `--window`).

- **mine** (miners, WORK.md): camps round spawn on real ground, a night to fill their faces, a watcher by each; then
  the tick cost with every pack mining in sight (AC-32, `--window`), a miner killed (AC-30) and a real stop and start
  (AC-31). `--packs` camps (20).

- **territory** (TERRITORY.md): packs live nights on real land; their ground must grow, organic in shape; the tick
  between nights; markers round the three biggest packs; a real stop and start (AC-37 to AC-39).
- **lang** (TRANSLATING.md): everything a Portuguese player would read of the packs, with no bare key and no English.

## Real servers

`tools/bridge/bridge prod-check fabric|neoforge` builds the mod's jar, installs a real dedicated server from the
loader's own installer in `mods/bloodfeud/<loader>/run-prod/` (EULA accepted there only), puts the jar in `mods/`
exactly as a player would, and runs the Lisp (Kawa) probe and the doctrine check (C0.1) over RCON.

The C0.2 benchmark, with no Minecraft: `./gradlew :bloodfeud:fabric:tacticsLab` (table printed, CSV in
`mods/bloodfeud/fabric/build/tactics-lab.csv`).

What each scenario found, and the choices behind the bridge, are in `mods/bloodfeud/DECISIONS.md` (D-21 onward).
