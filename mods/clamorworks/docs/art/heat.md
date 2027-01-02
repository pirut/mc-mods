# Heavy industry: what the code needs from the art

Owner of the code: heat. Generator: `tools/gen/works2.py`. Look rules: SPEC.md section 1 ("Function first", Minecraft pixels). Everything runs without these
files; a missing model draws nothing. Front is north. Names in the game are in brackets.

Blocks marked **machine** go through the same block and renderer as the boiler: blockstate variants `facing=north|east|south|west` (front as given), baked model
`block/<id>`, item model with the whole thing in view, bones drawn by `MachineRenderer`. Bones with a fixed meaning there, all optional:
`fluid` (scaled up from its pivot at the bottom, tinted with the fluid's colour: draw it white-grey), `charge` (scaled up from its pivot, 0..1),
`sign` and `item` (no quads: the game hangs an item there). `g`=1 quads are dark while the machine stands still.

## Nether (part 4): names everybody builds on

Ids are fixed from here on. Lodes keep the form of the others: `lode_<what>`, not `<what>_lode`. Code: package `nether/` (`NetherContent` registers everything below but the machines,
which come from `core/MachineSpec` like all others), recipes and techs in `core/book/NetherBook`.

| id | what | size (w, h, d) | for |
| --- | --- | --- | --- |
| `lava_engine` (Lava Engine) **machine** | power from piped lava | 3, 2, 3 | art-machines |
| `echo_chamber` (Echo Chamber) **machine** | makes things by sound, recipes like the mixer's | 3, 3, 3 | art-machines |
| `hush_post` (Hush Post) **machine** | swallows noise for crystals and power | 1, 3, 1 | art-machines |
| `din_dynamo` (Din Dynamo) **machine** | power out of the noise around it | 3, 3, 3 | art-machines |
| `deep_drill` (Deep Drill) **machine** | any ore out of bedrock, for ever | 5, 6, 5 | art-machines |
| `netherite_fabricator` (Netherite Fabricator) **machine** | twice as fast as the diamond one | 3, 2, 3 | art-machines |
| `echo_relay` (Echo Relay) plain block | cable signals to its twin, also in another world | 1, 1, 1 | art-machines |
| `lode_quartz`, `lode_glow`, `lode_ancient` (Quartz, Glowstone, Ancient Lode) | as the other lodes, `richness` 0..7 | 1, 1, 1 | **art-machines** (the lead gave it to them; being made in `art_nether.py`); placing: skarn |
| items `echo_crystal`, `echo_card`, `crystal_clapper`, `drum_lava` | Echo Crystal, Echo Card (the 7th punch card), Crystal Clapper, Drum of Lava | icons | art-machines |
| fluid `LAVA`, id `lava`, colour `e2501a`, last in `core/Fluid` | pipe looks come out of `belts.pipes()` by themselves (heat runs it) | | |

**Models** (front is north; look: nether brick, blackstone, quartz and copper, so that they plainly belong to the other world; no purple amethyst)

| id | what it plainly is | bones | anims |
| --- | --- | --- | --- |
| `lava_engine` | a squat nether-brick furnace with no chimney: a wide window in front full of lava, two fat copper pistons on top that drive an iron wheel on the right side | `root` baked; `fluid` the lava behind the window (white-grey, tinted by the game); `piston_0`, `piston_1`; `wheel` turns about x; `glow` (g=1) the hot rim of the window | `work` 2 s loop: pistons in turn, wheel once round |
| `echo_chamber` | a quartz and blackstone drum with a round window; on top a great copper ear trumpet, its mouth wide open to the sky; in the window a crystal that stands in a clamp | `root` baked; `horn` the trumpet; `wave_0..2` flat square copper hoops inside its mouth; `crystal` (g=1) pale turquoise `8ff0df`, scaled by `charge` with what is done; `fluid` low in the window | `work` 2 s loop: hoops travel down into the horn one after the other, crystal trembles. The game plays it as fast as the chamber works: a quarter to four times |
| `hush_post` | a thick post wrapped in bands of white wool, on top a small horn turned DOWN into the wool, a crystal in an iron cage halfway up | `root` baked; `crystal` (g=1); `wave_0`, `wave_1` hoops outside the post | `work` 3 s loop: hoops shrink towards the post and are gone |
| `din_dynamo` | a copper horn that feeds a dynamo | `root` baked; `horn`; `rotor` turns about x; `wave_0..2` rings running into the horn; `arc` (g=1) sparks at the brushes | `work` 2 s loop, played faster the louder it is; `idle`: rotor still, no rings |
| `deep_drill` | a derrick over a bore hole | `root` baked (what fits -16..32); `frame` still; `glow` (g=1); `string` the drill pipe and `block` what it hangs from: down slowly while the string turns, up fast; `pulley`, `wheel`; `bucket_0..2` bring ore up; `item` (no quads) the chosen ore in the bin in front; `sign` (no quads) | `work` 6 s loop; `idle` |
| `netherite_fabricator` | like the other three, with a second hammer | as they have, and `hammer_2` | `work` 1.2 s loop |
| `echo_relay` | a crystal held between the two prongs of a small copper fork on a blackstone foot | blockstate `facing` (4) and `link`: `none` crystal dark, `away` crystal dim (its twin is not loaded: old numbers), `on` crystal bright. Models `echo_relay_none`, `echo_relay_away`, `echo_relay_on` | none |
| `lode_quartz`, `lode_glow`, `lode_ancient` | same set-up as `lode_iron` (`_0.._3`): in netherrack, white shards; in netherrack, yellow clumps; in blackstone, brown swirled lumps like ancient debris | | |

**Icons**: `echo_crystal` (a slim pale turquoise crystal), `echo_card` (a punch card like the six others, turquoise), `crystal_clapper` (a copper rod with a crystal ball at its end), `drum_lava` (the keg with a band `e2501a`).
**Signs**: lava engine = drop with a flame, and a bolt; echo chamber = an ear with two arcs; hush post = a crossed-out bell.

**Hooks for the other owners**
- Is this place nether? `world/Nether.at(level, pos)`; for a biome at hand, also on world generation's threads, `Nether.is(biome)`. Never ask for a dimension or a height.
- Noise: `DinField` comes in two kinds, `new DinField()` and `new DinField(true)` for nether land (fades slower, goes farther). A level has one of each in `skarn/DinData`; `Din.emit`, `Din.at`, `Din.heard` pick by place (done).
  To do by skarn: `SkarnWorld.listen`, per nest field, `din().in(Nether.at(level, n.centre))` where it says `din().field` now. `Din.swallow` is the hush post's.
- Ancient lodes: `LodeBlock.toil()` says how many goes a piece takes (16 there, 1 elsewhere); `DrillWork` minds it.
- Techs: all of them, everybody's, are in `core/book/NetherBook` on rows 24 to 31 of the research board; its top says who owns which line. The way in (`hot_wind`, `singing_glass`, `echo_press`), the first weeks (echo cards alone), the black metal
  (behind `old_bones`, with scrap from ancient lodes), the way to the Colossus (`something_larger` puts the Mother Seam on the map, `the_colossus` is done by bringing him down), and what his heart opens (`ours_now`, `hot_air`, `one_note_two_worlds`).
  Trains through portals: `research.bonus(NetherBook.PORTAL_RAIL) > 0`. Beams: `NetherBook.BEAM`. Gate price: `GATE_COST`.
- A **deed** is a step without cards: `Techs.deed(...)` in a book, `TechState.deed(server, id)` when it is done.
- The bell with its clapper calls `SkarnWorld.hush` for every level.

## Models

| id | size (w, h, d) | what it plainly is | bones | anims |
| --- | --- | --- | --- | --- |
| `tuning_mast` (Tuning Mast) **machine** | 3, 4, 3 | a giant two-pronged iron tuning fork standing in a stone plinth, copper collar round its foot, three empty plate frames on the front | `root` baked; `fork` the two prongs; `wave_0`, `wave_1` two flat square copper hoops round the fork; `sign` in the middle frame on the front | `work` 2 s loop: prongs shiver (1 px, fast), hoops travel up the fork and shrink |
| `pump` (Pump) **machine** | 1, 1, 1 | a fat copper pipe housing, in at the back (south), out at the front (north), a window in each side with a paddle wheel, a bold arrow on top pointing north | `root` baked, pipe ends 8x8 px at the middle of the north and south faces to meet `pipe`; `wheel` turns about x; `fluid` behind the window | `work` 1 s loop: one turn of `wheel` |
| `ember_reactor` (Ember Reactor) **machine** | 3, 3, 3 | a heavy deepslate-brick furnace chamber with an iron grate in front; behind the grate a block of glowing ember cells; four thick iron damper rods stick out of the roof; a thermometer column on the front right | `root` baked; `core` the cells (g=1, orange-white); `rods` the four dampers; `charge` the red thermometer column, 16 px at full, g=1 | `idle` 4 s loop: rods down in the roof, core still; `work` 4 s loop: rods up 10 px, core pulses slowly 0.96..1.04 |
| `heat_exchanger` (Heat Exchanger) **machine** | 3, 2, 3 | a copper water tank with a thick iron coil winding through it, seen through a long window; steam valve on top | `root` baked, iron stubs 6x6 px at the middle of the east and west faces, y 5..11, to meet `heat_pipe`; `coil` the hot coil (g=1, orange); `fluid` the water round it; `valve` a small wheel on top | `work` 2 s loop: valve turns, coil pulses |
| `turbine` (Turbine) **machine** | 3, 2, 3 | a big open-fronted fan: stepped iron ring, eight chunky blades, copper generator with a lightning sign behind it, thick pipe on top | `root` baked; `rotor` blades and hub, turns about z, pivot [8,16,8] | `work` 2 s loop: one turn of `rotor` |

## Plain blocks (block models and blockstates only)

| id | blockstate properties | models |
| --- | --- | --- |
| `heat_pipe` (Heat Pipe) | `north east south west up down` = true/false, `glow` = 0, 1, 2 | like `pipe` (same multipart, straight, core and arm pieces) but plainly not a water pipe: 6 px square dark iron bar with ribs, no window. `glow` 0 cold iron, 1 dull red seams, 2 bright orange seams. Item: a straight piece at glow 1 |
| `pipe_dive` (Pipe Tunnel) | `facing` = the side where a pipe joins it (north, east, south, west); both ends of a tunnel are this same block | stone kerb with a dark hole, a copper pipe coming in at `facing` (8x8 px at the middle of that face, to meet `pipe`) and bending straight down into it. Down arrow on the kerb |
| `lode_ember` (Ember Lode) | `richness` 0..7, like the other lodes | same set-up as `lode_iron` (models `lode_ember_0..3`): near-black basalt with glowing orange-red veins, richer = more veins. Nobody should take it for a coal or magma block |

## Items, 16x16 icons (`textures/item/<id>.png`, flat item models)

- Tuning plates: `stone_swift_plate`, `stone_thrifty_plate`, `stone_plenty_plate`, `stone_quiet_plate`, and the same with `iron_` and `diamond_`. One engraved square
  plate with a hole in each corner, in the tier's material (cobble, framed iron, deep stone with diamond), and one bold mark filling the middle:
  swift = two arrow heads to the right (red), thrifty = a half-full cell (green), plenty = a plus (gold), quiet = a crossed-out bell (wool white-blue).
  The mark must be readable in an 18 px slot; the tier by the rim.
- Drums: `drum` (empty: iron-hooped wooden keg, lid off) and the same keg closed, with a wide band in the fluid's colour: `drum_water` 4c86b8, `drum_crude` 33261f, `drum_heavy` 6b3f22,
  `drum_light` e0912f, `drum_vapor` c9a6ff, `drum_acid` a9c23f, `drum_grease` d8c98f.
- Ember: `raw_ember` (black rock with a glowing crack), `ember_grain` (a pile of glowing grains), `bright_ember` (one white-hot pebble),
  `ember_cell` (glass tube in two iron caps, orange core), `bright_cell` (the same, yellow-white core), `spent_cell` (the same, grey ash core), `glowing_cell` (grey ash with bright specks).
- `fuel_brick` (Fuel Brick): a pressed black block of tar with a flame stamped in it.

## Signs (10-12 px pictograms on the machines)

mast = tuning fork with two arcs; pump = drop and arrow; reactor = flame inside a ring; exchanger = flame over drop; turbine = bolt and three blades.

## Changed by the art

Ids and blockstates are as asked. What differs, and why:

- `tuning_mast`: **no hoops round the fork.** They looked like a fence and hid the one shape that says what it is. `wave_0` and `wave_1` are copper brackets to the left and
  right of the prongs that run outwards, one after the other, as sound is drawn in a comic. `fork` has two child bones, `prong_l` and `prong_r`, that shiver against each
  other. The fork sign is on both sides of the plinth, because the front belongs to the three sockets.
- `ember_reactor`: the four dampers hang in one frame (all in `rods`), so nobody takes them for chimneys. `charge` has its pivot at [-12,9.5,-15] and is 16 px high.
- `pump`: the sign lies on top; its arrow points to the front, where the fluid comes out. Six paddles on both sides of one wall.
- `turbine`: the lightning sign is on the back of the generator, the turbine sign on both sides of the ring.
- `heat_exchanger`: sign on both sides and on the top edge in front; the front itself is all window.
- `heat_pipe`: models `heat_pipe_{straight,core,arm_north}_{0,1,2}`, the last number is `glow`.
- `pipe_dive`: the kerb is a thin rim round a wide hole, so that the hole shows from a distance; the down arrows are on three sides of the bend.

## Added in part 3

- `pipe` (made in `belts.py`) has a property `fluid`: 0 is empty, the others are core's `Fluid` in order, one up. The strip behind the glass is `flow_<fluid>.png` in that fluid's
  colour, made from `flow.png`; the models `pipe_straight_<fluid>` and `pipe_arm_north_<fluid>` only change that texture. Only looks: plans and the grid pass over it.
- A still makes tar and a fluid. It only stops when there is no room for either; what alone has no room is burnt off above its chimney (flame and smoke particles, twice as loud).

## How it behaves

- **Power**: turbines are loaded first, then solar panels, then steam engines, so engines beside a reactor never take its load away.
- **Reactor**: up to drive 3 it holds itself back from 720 degrees on and makes nothing new at 880. With up to a quarter less load than its drive is for it stays in tune; with less it is safe but dull.
  At 4 and 5 it can't hold back: with too little load it cracks.
- **Pipes**: what there is goes to everybody in equal shares, every 4 ticks. Pipes that run dry stay pipes for their fluid as long as a machine on them uses it.
- **Lava**: a pump beside at least 12 blocks of still lava has a lake, which never runs dry: 240 a second in the Nether, 40 anywhere else. A lava engine takes up to 120 a second for 150 power, no water, and is louder than steam for the same power.
- **Echo chamber**: once a second it listens to its chunk. Every doubling of the noise makes it half as fast again, from a quarter of its recipe's pace to four times. Its screen has a line for it: noise, a gauge, the pace; under the pointer what twice as loud would give. Outside the Nether it stays at a quarter.
- **Din dynamo**: 240 power at 1,000 noise, 121 at 320, 57 at 90, in any land. It only listens. Dynamos within 24 blocks of each other share. It goes before engines that burn fuel, like solar panels.
- **Hush post**: takes up to 400 a second out of its chunk and the eight around it, in proportion to what each has, and a crystal for every 16,000. Quiet plates are the cheaper way where machines take plates; engines and turbines don't, and a big yard is more than plates can do.
- **Deep drill**: bedrock within 6 blocks below its middle. Ores are recipes of their own (category DEEP) that take only grease. Better crowns (`bore_yield`) count for it.
- **Echo relay**: using one on another ties the two. `nether/Relays` keeps for the whole server what each of them heard last, so a twin passes on old numbers while nobody is at the other one; its crystal is dim then, and its label says so.
- **The bell's clapper** is hung by using it on the bell, stays with it, and comes back when it is taken down. Without it only the bell's own land rests.
- **Plates**: swift costs more power and noise for each thing made, thrifty time and noise, plenty time, power and noise, quiet time and power. The numbers are in `core/plate/Plate.java`; `HeatChecks.plates` holds them to it.

## Nether: done by the art (`tools/gen/art_nether.py`)

Ids, bones, blockstates and icons are as listed above. What differs, or has to be known:

- `lava_engine`: `fluid` is not a glowing quad. Those go nearly black while a machine rests, and then a full window looks empty. What says "working" is `glow`, the rim. Copper coil on the wheel's side and a lightning sign on the
  back, as at the other engines.
- `echo_chamber`: the crystal **hangs** from its clamp and swings, which shows from farther off than a tremble. `charge` is its parent, pivot [8,17,-8] at the clamp, so it grows downwards from there with what is done.
  Two anims: `idle` (4 s, sways by 4 degrees, no hoops) and `work` (2 s, swings by 24 degrees, hoops run down). `MachineRenderer` mixes them by `activity` already, so **activity = loudness gives a crystal that swings wider the louder
  it is**, on top of the faster pace. The hoops are turquoise, not copper: copper on copper couldn't be seen.
- `hush_post`: has `idle` too (hoops hidden, crystal still). Hoops turquoise as well.
- `echo_relay`: studs for cables as on the calculator's back, blue (3,6,14), yellow (13,6,14). On the foot's front and back the pair is drawn: two crystals and a dotted line between them, dark, dim or bright with the rest. Item = `on`.
- Lodes: poor ones show the empty sockets of what was dug last, as the others do. Lumps differ in shape as well as colour: leaning white shards, round yellow clumps, brown rings.
- `echo_card`: a ring round a dot.

## Nether rewards: done by the art (`tools/gen/art_relics.py`, fabricator in `machines.py`)

- `deep_drill`: bones as agreed. `frame` holds all that is still and outside a chunk model's reach. The string is the child of `block` and goes 44 px down; its lower end is always under the floor. In `idle` the buckets stand still in the lift.
  The chosen ore (`item`) stands on the full bin at the front right, the plate for the product (`sign`) in the middle of the front. Ember light in the shaft is `glow`.
- `din_dynamo`: as agreed. `rotor` makes two turns in a loop. Sparks (`arc`) only in `work`.
- `netherite_fabricator`: two hammers that strike in turn (`hammer`, `hammer_2`); all else as the diamond one.
