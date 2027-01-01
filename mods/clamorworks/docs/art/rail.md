# Art wanted: trains

## Wanted first: the Gun Wagon and hurt cars (SPEC4 section 10)

### `cw_models/gun_wagon.json`: size [1,2,2], plus `textures/item/gun_wagon.png` and `models/item/gun_wagon.json`

An open flat car of the `cargo_car` family with the **Crossbow Turret's head in the middle of it**: who knows the turret has to know this at once. It shoots all round while the train runs, so nothing on the car may stand higher than
y = 17 but the head itself. Low armour sides (slab stone and iron, 4-5 px over the floor), an open clip box at the front end with clips to be seen in it, at the back end a **stand for a gunner**: a step and a low iron shield left and right, open
to the front. z -6..22, 15 wide, as `cargo_car`.

| bone | parent | moves | what it is |
| --- | --- | --- | --- |
| `body`, `wheels_front`, `wheels_back` | | | as `cargo_car`'s, `roll` too |
| `yaw` | body | turned by code about y | the turret's turntable, pivot **[8,13,8]** |
| `pitch` | yaw | turned by code about x, -35..75 degrees | pivot **[8,20,8]**. Positive = up |
| `bow`, `string1`, `string2`, `bolt1`..`bolt5` | pitch / bow | `fire` | the head of `bolt_turret` as it is, moved down 5 px. A little smaller is fine: turned across, the bow may reach over the sides by up to 6 px, not more |
| `tube1`..`tube5` | bow | no quads | as `bolt_turret`'s: code draws the tracers from them |
| `clips` | body | shown by code | the clips in the box: hidden when it is empty |
| `clips_2`, `clips_3` | body | shown by code | *(added by the art)* more clips: show `clips_2` from a third full, `clips_3` from two thirds. Hide all three when it is empty |
| `seat` | body | no quads | where the gunner stands or sits, pivot about [8,8,19]: behind the head, eyes over it |

anims: `roll` as the other cars; `fire` one-shot, 0.5 s, `idle` 3.0 s, both as `bolt_turret`'s and touching **only** bones below `yaw`, so that code can run them on top of `roll`.

### Hurt cars: all of `engine`, `cargo_car`, `tank_car`, `gun_wagon`, `gun_car`

One more bone each, **shown by code** below half of a car's health:

| bone | parent | what it is |
| --- | --- | --- |
| `hurt_2` | body | *(added by the art)* the second step, **shown by code** below a quarter, on top of `hurt`: soot, holes, torn plates, more boards hanging. **Hide it above that, like `hurt`: a bone nobody hides is always drawn** |
| `hurt` | body | dents, cracks and bite marks laid over the sides and the frame, half a pixel out, a bent plate or two, one board hanging loose. No new outline to speak of, but seen from 15 blocks away. Dark slab stone and bare steel tones, nothing red |

*(added by the art)* anim `wreck`, one-shot 0.6 s, on all five: the car drops on a broken axle, leans and stays so. Play it in place of `roll` for a car that is done for, if it stands there for a moment before it goes.

Smoke (from a quarter of the health down) and sparks are code's. Where: no-quad bone `wound`, parent `body`, a place on top of the car where it may burn; the middle of the car if there is none.


## New and wanted first: `high_speed_rail` (SPEC3 section 1)

A real rail: a block of the game's own kind, flat on the ground, drawn from two flat pictures exactly as vanilla's `rail` is. It lies next to vanilla rails all the time, so it must fit them to the pixel
and still be **told apart at a glance from 20 blocks away**, from above and from a moving train.

| file | what |
| --- | --- |
| `textures/block/high_speed_rail.png` | 16x16, see-through between the parts. Straight piece as `textures/block/rail.png` has it: track runs **up and down the picture** (north-south). The two rails on the same columns as vanilla's (2-3 and 12-13), so that the pieces join up where the kinds meet. Top and bottom edges tile |
| `textures/block/high_speed_rail_corner.png` | 16x16. Bend as `textures/block/rail_corner.png` has it: joins the **bottom and the right** edge (south and east). Ends meet the straight piece and vanilla's |
| `blockstates/high_speed_rail.json` | ten `shape` variants, the same turns as vanilla's `blockstates/rail.json` has (`waterlogged` left out): flat `y=0/90`, corner `south_east` 0, `south_west` 90, `north_west` 180, `north_east` 270, `ascending_north` `_raised_ne` 0, `ascending_east` `_raised_ne` 90, `ascending_south` `_raised_sw` 0, `ascending_west` `_raised_sw` 90 |
| `models/block/high_speed_rail.json`, `_corner`, `_raised_ne`, `_raised_sw` | parents `minecraft:block/rail_flat`, `rail_curved`, `template_rail_raised_ne`, `template_rail_raised_sw`, texture key `rail`, cutout as our other see-through blocks |
| `models/item/high_speed_rail.json` | `item/generated` with an icon of its own, `textures/item/high_speed_rail.png` 16x16: the straight piece seen from above as vanilla's rail items are, or a short stack of it; readable in a slot next to the plain rail |

Idea: no wooden sleepers. A **bed of pale smooth stone slabs close together**, steel rails brighter and a pixel heavier than vanilla's, and a **golden strip down the middle** (on the bend it bends with them).
Dark, quiet gaps between the slabs, so the ground is hardly seen. It should look like something costly laid by a mason, not like a powered rail: no red stone, no dashes that read as a powered rail's.

Second, later: `gun_car`, see "Gun car" below.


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
- `cargo_car`: the tub begins at y = 6, above the wheels, or they can't be seen and it looks like a crate that slides. Floor at y = 6.5.
- `engine`: `seat` is at [8,11.25,18], the top of the bench; `smoke` at [8,26,0].

### High-speed rail (done)

- The strip is **diamond teal**, not gold: gold down the middle read as a line painted on a road, and teal is already the colour of the fast tier on belts. A diamond or a prismarine bit in the recipe would fit.
- The rails are 3 px wide with their bright heads on columns 2-3 and 12-13, so they run on into the game's own. The bed fills all 16 px.
- The four block models say `"render_type": "minecraft:cutout"`, which NeoForge reads. **Fabric needs one line in its client start-up**: `BlockRenderLayerMap.INSTANCE.putBlock(HIGH_SPEED_RAIL, RenderType.cutout())`, or the corner gets a black edge.

## Gun car (done): `cw_models/gun_car.json`, size [1,2,2], icon `textures/item/gun_car.png`

Drawn whole by code, like the other cars. z -6..22, 15 wide at rest.

| bone | parent | moves | what it is |
| --- | --- | --- | --- |
| `body`, `wheels_front`, `wheels_back` | | | as `cargo_car`'s. Ring, deck and a rack of three shells belong to `body` |
| `yaw` | body | turned by code about y | mount, pivot [8,14,8], as the long gun's |
| `pitch` | yaw | turned by code about x | cradle, pivot [8,26,8], as the long gun's. Positive = mouth up |
| `barrel` | pitch | slides | the barrel, level and to the north in the rest pose |
| `breech` | pitch | turns | door at the back, hinge [3,26,17] |
| `lamp` | yaw | glow | lit when a shell is loaded |
| `mouth` | barrel | no quads | pivot **[8,26,-22]**: 30 px ahead of `pitch`, the long gun's is 38. Take the distance from the bone |

anims: `roll` as the other cars; `fire` one-shot 1.6 s, same beats as the long gun's (barrel back 6 px).
**Never hold it lower than 30 degrees**, also while it travels: level, the barrel would go through the car in front. At 80 degrees the breech just clears the deck.

### Gun Wagon and hurt cars (done)

Names, pivots and anims are as asked at the top. What to know:

- The head is the crossbow turret's in the turret's own materials, shorter (stock z -9..18) and narrower: the bow is 26 px wide, 5.5 over each side. `tube1..5` are at [8,19,-10].
- The clip box holds three clips: `clips`, `clips_2`, `clips_3`. **Hide each one that isn't there**; all three when it is empty.
- Damage is two sheets of marks over the sides, clear between them, and loose boards: `hurt` = claws and cracks (below half), `hurt_2` = soot, holes, more loose boards (below a quarter, with `hurt`). **Both have to be hidden on a whole car.**
- `wound` is on all five: engine [8,22,6], cargo [5,13,15], tank [10,20,4], long gun [4,9,17], gun wagon [4,9,4].
- `seat` stands still, as asked. When the gun looks back, the bow goes through the gunner; turning the seat with the gun (11 px behind [8,8]) would avoid it.
- Pointed steeply down (under about -20) along its own car, the bow cuts into the clip box or the shields.
