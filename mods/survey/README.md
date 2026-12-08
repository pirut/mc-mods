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
| `kind` | yes | `sign`, `structure`, `site` or `sound`. (`terrain` and `far` are refused until they exist.) |
| `payload` | yes | `sign`: `text`, 1 to 4 lines. `structure`: `structure`, a structure template id (`data/<ns>/structure/<path>.nbt`), centred on the point. `site`: `steps` (below). `sound`: none (it builds nothing and needs `sound`). |
| `anchor` | no | Another point's id. This point is built at that point's base (plus `anchor_offset`, `[x, y, z]`) once that point is built, and may leave out `lat` and `lon`. |
| `find_offset` | no | `[x, y, z]` from the base where a player logs it (default the base itself). |
| `find_radius` | no | How close, in blocks, a player must come to log it (1 to 64, default 6). |
| `code` | no | A fixed code for this point, used only when no code key is loaded (see below). |
| `sound` | no (yes for `sound`) | A sound the point makes once it is in the world, heard at its heart (base plus `find_offset`). `id` (any sound event id, including one only a resource pack defines), `every` (seconds, 2 to 3600, default 30), `radius` (blocks, 1 to 256, default 48), `volume` (above 0 to 16, default 1; above 1 carries further), `pitch` (0.5 to 2, default 1), `until_found` (default true: silent for a player once they have logged it). It sounds only while `conditions` let the point be logged. |
| `compass` | no | `false` keeps the Survey compass from leading anyone here (default `true`). A compass given for this id still points at it. |
| `conditions` | no | When it shows itself. `after` (a UTC date like `2026-12-18` or an instant like `2026-12-18T17:00:00Z`) holds the whole point back: it is not built or found before then. `time` (`day` or `night`) and `weather` (`clear`, `rain` or `thunder`) only gate the find: the point stands there, but is logged only then. `found` (a list of point ids) chains points per player: the point is not built until a player who has logged all of them comes near, and nobody logs it, hears its sound or is led to it by a compass before they have logged them too. Other keys are an error (older builds of this mod refuse `found`). |

### Sites

A `site` is built in order from the ground at its place (or its `elevation_m`, or its anchor), a slice per tick while
a player is within 256 blocks. Each step is laid one 16-block cube at a time: cubes that are loaded are built at once,
and a cube that is not loaded keeps its steps for later and gets them, in order, when a player brings it in. So a site
larger than the view distance still builds near the player and fills in as they walk round it. The point counts as
placed (and can be found) once every step has gone through. Every step is safe to repeat, so a restart only redoes
the cube it was on. Offsets are `[x, y, z]` from the base.

**Built with the terrain.** With an Earth Platform that can decorate cubes as they generate (`EarthPlaces.decorateCubes`),
a site that stands on its own (no `anchor`) and is always there (no `after` date and no `found`), loaded from a
datapack, has its shapes built into the ground as it generates. Players never see the plain terrain first, and the
site is there however fast they arrive. Its base is the block above the generated ground (or its `elevation_m`).
Its structures, lecterns and shelves are still placed once the ground is loaded. `fill_below` fills each column
under the shape's lowest row down to the first solid block. Ground generated before the site was added (or before
this version) is left as it is.

| Step | Fields |
| --- | --- |
| Shape | `shape`: `box` (`size`), `cylinder`, `ring` (`inner` required), `sphere`, `dome` (upper half sphere), `cone` (narrows to a point `height` above, or below if negative). `radius`, `inner` (hollows it), `height`, `offset` (centre of the bottom; a box's lowest corner). `block`: a block state (`"minecraft:ladder[facing=north]"`) or a weighted mix `["minecraft:sandstone", {"block": "minecraft:sand", "weight": 3}]`. `mode`: `fill` (default), `carve` (air) or `replace_solid` (only where there is already a block). `decay`: 0 to under 1, the share of blocks left out, the same every time, for ruins. `fill_below`: fill each column down to the ground. At most 4,000,000 blocks per shape. |
| Structure | `structure` (template id), `offset` (lowest corner), `rotation` (`none`, `clockwise_90`, `180`, `counterclockwise_90`). |
| Lectern | `lectern` (`[x, y, z]`), `facing`, `book`. |
| Shelf | `shelf` (`[x, y, z]`), `facing`, `books` (up to 6): a chiseled bookshelf. |

A book is written in place, `{"title": "...", "author": "...", "pages": ["text", ...]}`, or names a datapack book:
`"pack:catalogue"` is `data/pack/survey/book/catalogue.json` in the same format. Everything except structures fits in
the entry itself, so a remote list can carry whole sites.

A bad file is skipped and the log says why; the others still load. Ids are unique ignoring case. `/reload` reloads
them.

## Codes

With a key in a datapack at `data/<namespace>/survey/code_key.json` (`{"key": "..."}`, at least 16 characters), every
player gets their own code for each point: `<id>-XXXX-XXXX`, where `XXXXXXXX` is the first 40 bits of
HMAC-SHA256(key, `survey/v1/<id>/<player name in lower case>`) in Crockford base32
(`0123456789ABCDEFGHJKMNPQRSTVWXYZ`). A site holding the same key can check a code against a player name. Without a
key, a point's own `code` is shown, or no code at all.

## Config

`config/survey.properties`:

| Setting | Default | What it does |
| --- | --- | --- |
| `remoteList` | `true` | Fetch extra points from `remoteListUrl`. Set `false` to never fetch. |
| `remoteListUrl` | empty | An `https://` link to a public list file. Empty means nothing is ever fetched. |
| `remoteListMinutes` | `30` | How often to look for a new list (at least 5). |
| `reportUrl` | empty | With Bug Courier installed, where Survey reports go: an `https://` link with `{title}` and `{body}` in it, or `post:https://...` for Bug Courier 0.2.0+. |
| `findUrl` | empty | When a player logs a point, POST `{"format":1,"player":"<name>","code":"<their code>"}` here (`https://` only), in the background. Empty sends nothing. A pack that sets it should say so on its page. |

The list file is `{"format": 1, "discrepancies": [<points in the format above>]}`. Its points join the datapacks'
points; a datapack point wins over a list point with the same id. The fetch is a plain GET that sends nothing about
the player or the world. A pack that sets `remoteListUrl` should say on its page that it does.

## How it behaves

- Once a second, for each player in an Earth world: each point not yet placed in this world is placed once a player
  is within 64 blocks and its ground is loaded. A point is placed once per world and stays like any built block. A
  sign is waxed so nobody edits it.
- A player who comes within `find_radius` of a placed point logs it: a title card, and a chat line with the code.
  Finds are per player, so everyone on a server gets their own. Both are saved in `data/survey.dat`.
- Without `remoteListUrl` set, the mod contacts no site. It reads no files outside the game's datapacks and its config.

## Commands

| Command | Who | What it does |
| --- | --- | --- |
| `/survey log` | anyone | Your logged points and their codes. |
| `/survey admin list` | operators | Every loaded point and where it was placed. |
| `/survey admin where <id>` | operators | Its block x and z in this world, and an `/earth goto` to get there. |
| `/survey admin build <id>` | operators | Builds it where you stand, in any world, without recording it: for checking content. Parts that are not loaded fill in when they load. |
| `/survey admin unplace <id>` | operators | Places it again next time (its old blocks stay). |
| `/survey admin forget <player> <id>` | operators | Lets that player log it again. |
| `/survey admin compass <players> [<id>]` | operators, functions | Gives a Survey compass (below). |

## The Survey compass

`/survey admin compass <players> [<id>]` gives each player a compass that points, like a lodestone compass, at `<id>`
or at the nearest point they have not logged yet (in their world, released, not `"compass": false`, built or not: an unbuilt point inside
another is aimed at through that one). When the player logs the point it aims at, every Survey compass they carry turns
to the next nearest; with nothing left, the needle spins. It is a plain compass with custom data `survey_compass`, so a
pack can hand it out from a function, quest reward or loot table command. Name and lore are the translation keys
`survey.compass.name`, `survey.compass.lore` and `survey.compass.dead`.

## Advancements

Packs can reward finds with the criterion `survey:found`. Both conditions are optional: `id` matches one point and
`count` needs that many points logged in all.

```json
{"criteria": {"found": {"trigger": "survey:found", "conditions": {"id": "001"}}}}
```

## Building

```sh
./gradlew :survey:build
```
