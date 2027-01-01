# Art wanted: trains

Format, palette and the one-second test are in SPEC.md sections 1 and 3. Code runs with any of these missing, so land them in any order.
Most wanted first: `engine`, `cargo_car`, `rail_signal` (its blockstate!), `tank_car`, `station_post`, `chain_signal`, item icons.

Idea for the family: **a mine railway grown up.** Everything rides on vanilla rails and has to look right coupled to a vanilla minecart: iron tub metal, spruce, dark
slab stone, a little copper. Short, tall, chunky. No streamlining, no real-world locomotive livery.

## Cars (`cw_models/<id>.json`): entities, drawn whole by code (no baked bones, no blockstate)

y = 0 is where the wheels touch the rail. Centred on x = 8, z = 8, front north (-z). **At most 15 wide (x 0.5..15.5)**: rails lie side by side. Code puts the
model between two points of the track and turns and tilts it, so it goes round curves and up slopes as one stiff piece: keep the underside above y = 3
except for the wheels, which stand at z = 8 -/+ 8 (axles at z 0 and z 16). Every car takes exactly two rails, so gaps between coupled cars are 2-4 px.

| id | z from..to | height | size field |
| --- | --- | --- | --- |
| `engine` | -7..23 (30 long) | up to 26 | [1,2,2] |
| `cargo_car` | -6..22 (28 long) | up to 18 empty, 24 loaded | [1,2,2] |
| `tank_car` | -6..22 (28 long) | up to 22 | [1,2,2] |

### `engine`
Plainly a furnace on wheels pulling the rest: a **furnace mouth with fire at the back of a fat iron boiler**, a tall square chimney near the front, a slab-stone ram
plate at the very front, a low wooden driver's stand with a bench and two levers at the back (open, the player sits there and must show).

| bone | parent | moves | what it is |
| --- | --- | --- | --- |
| `body` | | | frame, boiler, chimney, ram plate, stand. The fire and the two front lamps are `g`=1 quads: code dims them when it has no fuel |
| `wheels_front`, `wheels_back` | body | turns about x | two wheels and the axle each, stepped octagon 8 high, pivots [8,4,0] and [8,4,16] |
| `rod` | body | moves | a copper rod along each side joining the wheels, outside them |
| `smoke` | body | no quads | pivot on the top of the chimney: code puffs smoke here |
| `seat` | body | no quads | pivot on the bench: the driver sits here (keep it at about [8,11,18]) |

anim `roll`, loop, length 1.0 = **one full turn of the wheels forwards** (the top of a wheel moves to -z), `rod` going round with it. Code runs it by distance: 1.6 blocks a turn.
anim `idle`, loop, 1.5 s, optional: chimney or boiler shivers by half a pixel.

### `cargo_car`
An open wagon: iron-framed spruce tub. The load is in view.

| bone | parent | moves | what it is |
| --- | --- | --- | --- |
| `body` | | | frame, tub with 2 px walls, floor at y = 5, coupling hooks at both ends |
| `wheels_front`, `wheels_back` | body | turns | as above, 6 high, pivots [8,3,0] and [8,3,16] |
| `load_1` .. `load_4` | body | shown by code | crates and sacks: one more group for every quarter it is full; `load_4` heaps over the rim |

anim `roll` as above.

### `tank_car`
A lying barrel of glass and iron hoops on the same frame, a brass-free copper lid on top, liquid in view from both sides.

| bone | parent | moves | what it is |
| --- | --- | --- | --- |
| `body`, `wheels_front`, `wheels_back` | | | as above |
| `fluid` | body | scaled by code | the liquid: **1 px high**, pivot at its bottom, [8,6,8]. Code stretches it up to 11 times and tints it, so use the same pale texture as the tank's `fluid` bone |

anim `roll` as above.

## Posts beside the track: blocks, 1x1, `facing` = the side that looks at the coming train (north = front)

Block collision is a 4x16x4 post in the middle. May stand up to y = 30 as long as the baked part stays inside -16..32.

### `station_post`: size [1,2,1], `blockstates/station_post.json` by `facing`
A station sign: spruce post on a stone foot, a lantern on top, and a board on the front like a wide wooden sign, on which a cart on rails is drawn (sign, 10-12 px).
| bone | moves | what it is |
| --- | --- | --- |
| `root` | baked | all of it but the pennant |
| `flag` | waves | a pennant 9x6x1 at the top, near-white wool texture: **code tints it in the station's colour**. Hinged at the post, pivot [8,26,8] |

anim `idle`, loop, 2.0 s: the pennant swings 8 degrees or so.

### `rail_signal` and `chain_signal`: size [1,2,1], baked only, no moving bones
`blockstates/<id>.json` with variants for `facing` (north, east, south, west) x `light` (red, amber, green): models `block/<id>_red`, `block/<id>_amber`, `block/<id>_green`
(write `cw_models/` files with the same names, one root bone each). The lit lamp is bright (`g`=1 in the cw_model; in the block model use `"shade": false` and the brightest tones),
the other two are dark panes. The blocks also have a `powered` property; leave it out of the variants. Each lamp 5x5 px or bigger and with a shade over it, and its **shape tells the colour too**: red = square, amber = diamond, green = cross or tick.
Lamps on the back: one small pale dot, so you see which way it looks from behind.

| id | what it is |
| --- | --- |
| `rail_signal` | one slab-stone head with three lamps in a column on an iron post |
| `chain_signal` | lower, two posts' worth wide (12 px), the three lamps in a row, and a **big iron chain link** hanging under the head (the vanilla chain is the reference for the reader) |

## Items
| id | what |
| --- | --- |
| `textures/item/engine.png`, `cargo_car.png`, `tank_car.png` | 16x16 icons from the side, like the vanilla minecart icons but ours: chimney and fire / a heap in a tub / a glass barrel on wheels. Plus the flat `models/item/<id>.json` |
| `station_post`, `rail_signal`, `chain_signal` | `models/item/<id>.json` from the block model (signals: the green one) |

## Changed by the art

Ids, bones and anims are as asked. What differs, and why:

- `chain_signal`: the three lamps stand in a triangle, red on top, amber and green side by side below it. Three 5 px lamps with their frames do not fit in a
  12 px row. The head is 15 px wide and the signal as tall as 28 px.
- `engine`: `seat` is at [8,11.25,18], the top of the bench; `smoke` at [8,26,0].
