# Survey

A small, pack-only mod for the [Pirut Pack](https://github.com/pirut). It reads points from datapacks, places each
one at its real latitude and longitude in an [Earth Platform](https://github.com/pirut/earth-platform) world when a
player comes near, and records which players have found which points. It holds no content of its own: every point,
text and structure comes from the datapack that ships with the pack.

It is never released on its own (no store pages, never tagged). NeoForge only.

Needs Pirut Lib. Uses Earth Platform's public place API (`io.earthplatform.api.EarthPlaces`, see Earth Platform's
`docs/API.md`), looked up at run time: without Earth Platform, or with a version that predates the API, points load
but nothing is placed.

## The point format

One JSON file per point, at `data/<namespace>/survey/discrepancy/<name>.json` in any datapack:

```json
{
  "id": "001",
  "season": 1,
  "lat": 48.8584,
  "lon": 2.2945,
  "kind": "sign",
  "payload": { "text": ["First line", "Second line"] },
  "find_radius": 6,
  "code": "EXAMPLE"
}
```

| Field | Required | What it is |
| --- | --- | --- |
| `id` | yes | 1 to 32 letters, digits, `-` or `_`, unique across all datapacks. |
| `season` | no | A number, recorded for the archive. |
| `lat`, `lon` | yes | Degrees, as `earthplatform:reached_place` uses them. |
| `elevation_m` | no | Real metres above sea level for the point's base. Without it the point sits on the ground. |
| `kind` | yes | `sign` or `structure`. (`terrain`, `far` and `sound` are refused until they exist.) |
| `payload` | yes | `sign`: `text`, 1 to 4 lines. `structure`: `structure`, a structure template id (`data/<ns>/structure/<path>.nbt`), centred on the point. |
| `find_radius` | no | How close, in blocks, a player must come to log it (1 to 64, default 6). |
| `code` | yes | Shown to the player when they log it, with a click-to-copy link. |
| `conditions` | no | Not supported yet: ignored with a warning. |

A bad file is skipped and the log says why; the others still load. `/reload` reloads them.

## How it behaves

- Once a second, for each player in an Earth world: each point not yet placed in this world is placed once a player
  is within 64 blocks and its ground is loaded. A point is placed once per world and stays like any built block. A
  sign is waxed so nobody edits it.
- A player who comes within `find_radius` of a placed point logs it: a title card, and a chat line with the code.
  Finds are per player, so everyone on a server gets their own. Both are saved in `data/survey.dat`.
- The mod sends nothing over the network beyond normal game packets and reads no files outside the game's datapacks.

## Commands

| Command | Who | What it does |
| --- | --- | --- |
| `/survey log` | anyone | Your logged points and their codes. |
| `/survey admin list` | operators | Every loaded point and where it was placed. |
| `/survey admin where <id>` | operators | Its block x and z in this world, and an `/earth goto` to get there. |
| `/survey admin unplace <id>` | operators | Places it again next time (its old blocks stay). |
| `/survey admin forget <player> <id>` | operators | Lets that player log it again. |

## Building

```sh
./gradlew :survey:build
```
