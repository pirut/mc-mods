# Art wanted: drones and plans

Format, palette and the one-second test are in SPEC.md sections 1 and 3. Code runs with any of these missing (a stand-in is drawn), so land them in any order.
Most wanted first: `drone_tower`, `carrier_drone`, `builder_drone`, the four tag plates, then the item icons.

Idea for the family: **a bird house for machines.** Spruce and copper, a stone foot, four perches with a drone sitting on each. Drones are small, sturdy wooden crates
with a copper cap and spinning wooden blades: nothing sleek, no white plastic, no camera gimbals.

## Models (`cw_models/<id>.json`)

### `drone_tower`: size [3,4,3], spans x,z -16..32, y 0..64, front north
| bone | parent | moves | what it is |
| --- | --- | --- | --- |
| `root` | | baked | stone-brick foot 3x3 one block tall with a dark doorway in the front (16 wide, 12 high) where crates go in; a fat spruce trunk with copper bands up the middle; a 48x48 deck, its top face exactly at y = 48 |
| `pad_0` .. `pad_3` | root | no quads | where a resting drone sits: pivots [-6,49,-6], [22,49,-6], [22,49,22], [-6,49,22]. Draw a 14x14 copper-rimmed pad with a bold pale ring on the deck under each (part of `root`) |
| `lamp_0` .. `lamp_3` | root | glow | 2x2x2 lamp at the outer corner of each pad, `g`=1. Code lights it when that pad is charging |
| `mast` | root | turns | middle of the deck, y 48..64: a short pole with a weather-vane arrow shaped like a drone, or a small turning dish. Pivot [8,48,8] |
| `hatch` | root | turns | wooden flap over the doorway, hinged at its top edge |

anims: `work` loop 4.0 s: `mast` turns 360 about y; `hatch` swings open to -50 and shut once. `idle` optional.
Front sign: parcel with two little blades over it, 12 px, on the foot above the doorway; the same on the deck's middle if it shows.

### `carrier_drone`: size [1,1,1], centred on x=8, z=8, feet at y=0, front north, about 12 wide, 7 tall, 12 deep
| bone | parent | moves | what it is |
| --- | --- | --- | --- |
| `body` | | | spruce crate 8x4x8, copper cap, two amber eye lamps at the front (`g`=1), y 3..7 |
| `rotor_0` .. `rotor_3` | body | spins | one blade bar 6x1x2 over each corner at y 7..8, pivots [3,7.5,3], [13,7.5,3], [13,7.5,13], [3,7.5,13] |
| `claw_l`, `claw_r` | body | turns | two iron fingers under the crate, hinged at y=3, x=5 and x=11 |
| `item` | body | no quads | pivot [8,0,8]: code hangs the carried item or block here |

anims: `fly` loop 0.25 s (rotors 360 about y, neighbours turn opposite ways); `idle` loop 2.0 s (rotors still, body bobs 0.3 px at most); `grab` one-shot 0.5 s (claws open 35 degrees, then close).

### `builder_drone`: same size and the same `body`, `rotor_0` .. `rotor_3`, `item` bones; must read as the other one at a glance
Copper-green cap instead of copper, a yellow-striped belt around the crate, and a tool: bone `arm` (parent body, under the front, pivot [8,3,3]) ending in a small hammer head.
anims: `fly` and `idle` as above; `build` loop 0.5 s (the arm strikes down twice).

### Tag plates: `tag_supply`, `tag_request`, `tag_store`, `tag_buffer`: size [1,1,1]
One bone `plate`: a plate 8x8x1 px lying against the north face of the block space: x 4..12, y 4..12, z -1..0. Code turns it to the face it was stuck on. Iron rim, coloured
field, bold pale sign 4-6 px. Shape must tell them apart as well as colour:
| id | field | sign |
| --- | --- | --- |
| `tag_supply` | copper c56f4e | arrow up, out of a tray |
| `tag_request` | green 4f8f78 | arrow down, into a tray |
| `tag_store` | planks 86643d | a chest front |
| `tag_buffer` | amber f09a32 | two arrows, one up, one down |

## Item icons (`textures/item/<id>.png`, 16x16)
| id | what |
| --- | --- |
| `rotor` | two crossed wooden blades on a copper hub |
| `carrier_drone`, `builder_drone` | the drone from the front, three-quarter view |
| `supply_tag`, `request_tag`, `store_tag`, `buffer_tag` | the plate with a bit of string through its top, same signs |
| `drone_radio` | small wooden box radio, copper aerial, one amber lamp |
| `plan` | rolled sheet, blue-grey paper, pale drawing of a 3x3 block on it |
| `plan_book` | book, blue-grey cover, same 3x3 mark, copper corners |
| `takedown_marker` | red-and-pale striped stake with a small pickaxe head |
| `upgrade_marker` | green-and-pale striped stake with an up arrow head |

`drone_tower` uses the block model as its item, like the other big machines.

## Drawn by code, nothing to make
Ghost blocks (the real block models, see-through), plan and marker boxes, the tower's range square, cargo under a drone, screens.

## Changed by the art

Ids, bones and anims are as asked. What differs, and why:

- `drone_tower`: `hatch` opens at **+50** about x, not -50: that is the way out of the doorway. The parcel sign hangs on the trunk above the door, because the foot
  has only 4 px over a 12 px doorway. The pads are 1 px thick, so their tops are at y = 49, where the `pad_*` pivots are.
- Tags are 1.5 px thick (z -1.5..0): at 1 px a chest's latch came out through the sign.
- Tags: the whole 8x8 front is the coloured field with a lit edge, iron only round the sides. With an iron rim the field was so thin that the pale sign read as the field.
- `builder_drone`: the `arm` pivot is [8,2,4] and the hammer head 4x3.5x2, slung under the crate. Any bigger and it hid the eyes and the belt.
