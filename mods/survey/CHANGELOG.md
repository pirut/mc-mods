# Changelog

## 0.1.0-alpha.1

- First version: loads points from datapacks (`data/<namespace>/survey/discrepancy/*.json`), places `sign` and
  `structure` points at their real latitude and longitude when a player comes near, and records each player's finds
  with a title card and a code.
- Per-player codes from a datapack key (HMAC-SHA256, `<id>-XXXX-XXXX`), or a point's fixed code.
- `site` points: terrain shapes (ring, cylinder, sphere, dome, cone, box) with mixed blocks and decay, structures, and
  lecterns and shelves of written books, built a slice at a time. `anchor` builds a point inside another one.
- Optional public list file (`remoteListUrl`, off unless set) and a Bug Courier report link (`reportUrl`).
