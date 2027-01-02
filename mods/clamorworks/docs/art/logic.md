# Art wanted: logic and numbers

Format, palette and the one-second test are in SPEC.md sections 1 and 3. Code runs with any of these missing, so land them in any order.
Most wanted first: `sensor`, `comparer`, `calculator`, `constant_board`, the two cable items, `ledger_board`.

Idea for the family: **a clerk's desk next to the machines.** Tools people used to count and weigh before there were computers: scales, an abacus, a
chalk board, a big eye, a ledger. Spruce, dark slab stone, a little copper and redstone. No circuit boards, screens, chips or LEDs in rows.

All are 1x1 blocks with **no moving bones**: a factory can have thousands, so nothing here is drawn by code. What changes is a second baked model
picked by the blockstate. Write `cw_models/<id>.json` (all bones `baked`), `models/block/<id>.json`, the `_on` variant where asked, `blockstates/<id>.json`
and `models/item/<id>.json`.

## The two studs

Cables end on small studs: 2x2 px posts from the top of the base up to y = 6, with a coloured cap 2 px high: **blue** (2f4f9e/3f6fd0/79a6f0) and **yellow**
(a8791a/e0ae34/f8dc7a). Code strings the cable to the middle of the cap. They sit at the same places on calculator, comparer and constant board:

| stud | pixel (x, y, z), front north | on |
| --- | --- | --- |
| in, blue / yellow | (3, 6, 14) / (13, 6, 14) | the back (south): calculator, comparer |
| out, blue / yellow | (3, 6, 2) / (13, 6, 2) | the front (north): calculator, comparer, constant board |
| sensor, blue / yellow | (4, 13, 9) / (12, 13, 9) | on top of its box |

## Blocks

| id | blockstate | size | it is plainly a... |
| --- | --- | --- | --- |
| `sensor` | `facing` = all six (the side it looks at, north = as drawn), `on` = true/false | x 2..14, y 2..14, z 0..10: a box stuck on the block it reads, its eye against it | **a big eye.** A round-ish stepped glass pupil in an iron lid, seen from the sides and the back too (an eye drawn on the back plate), a copper rim. `sensor_on`: the pupil glows |
| `calculator` | `facing` = horizontal (north = the way numbers come out) | base 16x4x16 dark slab, abacus up to y = 14 | **an abacus** standing across the block: spruce frame, three iron rods, fat coloured beads (blue, yellow, red). One bold pale arrow on the base from back to front |
| `comparer` | `facing` = horizontal, `on` = true/false | base 16x4x16, scales up to y = 15 | **a pair of scales**: one post, a beam, two pans with a weight in each. Off: the left pan is down. `comparer_on`: the right pan is down and a redstone lamp on the base in front glows. Same arrow on the base |
| `constant_board` | `facing` = horizontal (north = the written side), `on` = true/false | foot 16x4x8 at the front half (z 0..8) with the studs on it; board 16x12 standing at z 8..11, up to y = 15 | **a school slate** in a spruce frame: chalk tally marks and a big chalk "1 2 3", a piece of chalk on the ledge. `constant_board` with `on=false`: wiped, only smears left (`constant_board_off`) |
| `ledger_board` | `facing` = horizontal (north = the side you read) | x 0..16, y 0..16, z 10..16: hangs on the wall behind it | **a big open book on a board**: two pages with a stepped bar graph in copper and blue on one and lines of writing on the other, a ribbon, a quill |

## Items (16x16 icons)

| id | it is plainly |
| --- | --- |
| `blue_cable` | a small wooden spool wound with fat blue cable, a loose end |
| `yellow_cable` | the same, yellow |

## Not needed

- The alarm is a vanilla note block, lights are redstone lamps, displays are signs. No speaker and no display block.
- Cables in the world, the little coloured knobs where they meet a machine or a sign, the letter and colour signals in the screens, the map and its
  marks: drawn by code.

## Changed by the art

Ids, studs and blockstates are as asked. What differs, and why:

- `constant_board`: the chalk `1 2 3` is the big thing, with one row of short tally strokes under it. Crossed bundles of five were a smudge at this size.
- `ledger_board`: a quill lies over the writing page, in front of it, so the model starts at z = 10.5. No ink pot.
- `comparer`: post and beam are copper and the pans iron, so the scales stand out from the studs. Left and right are as seen from the front.
