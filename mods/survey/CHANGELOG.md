# Changelog

## 0.1.0-alpha.1

- First version: loads points from datapacks (`data/<namespace>/survey/discrepancy/*.json`), places `sign` and
  `structure` points at their real latitude and longitude when a player comes near, and records each player's finds
  with a title card and a code.
- Per-player codes from a datapack key (HMAC-SHA256, `<id>-XXXX-XXXX`), or a point's fixed code.
- `site` points: terrain shapes (ring, cylinder, sphere, dome, cone, box) with mixed blocks and decay, structures, and
  lecterns and shelves of written books, built a slice at a time. `anchor` builds a point inside another one.
- Optional public list file (`remoteListUrl`, off unless set) and a Bug Courier report link (`reportUrl`).
- Sites build cube by cube, so the parts out of view distance fill in later instead of stalling the whole site.
- `conditions`: `after` (a release date), `time` (day or night) and `weather` (clear, rain or thunder), and `found` (other points a player must have logged first).
- Advancement criterion `survey:found` (optional `id` and `count`), so a pack can reward finds.
- Optional find reports (`findUrl`): the player's name and code are posted when they log a point.
- `sound`: any point can make a sound at its heart every so often, and a `sound` point is nothing but that sound.
- The Survey compass (`/survey admin compass`): points at the nearest point a player has not logged, and turns to the next one after each find. A point can opt out with `"compass": false`.
- Placed and building points save their position as three numbers, so a point above Y 2047 or below -2048 (high
  mountains on an Earth world) loads at the right height after a restart instead of thousands of blocks off.
- Sites are built into Earth's terrain as it generates (needs an Earth Platform with `EarthPlaces.decorateCubes`), for
  sites with no anchor, date or finds to wait on. Arriving players no longer see the ground load and then change.
