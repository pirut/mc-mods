# Heavy industry: what the code needs from the art

Owner of the code: heat. Generator: `tools/gen/works2.py`. Look rules: SPEC.md section 1 ("Function first", Minecraft pixels). Everything runs without these
files; a missing model draws nothing. Front is north. Names in the game are in brackets.

Blocks marked **machine** go through the same block and renderer as the boiler: blockstate variants `facing=north|east|south|west` (front as given), baked model
`block/<id>`, item model with the whole thing in view, bones drawn by `MachineRenderer`. Bones with a fixed meaning there, all optional:
`fluid` (scaled up from its pivot at the bottom, tinted with the fluid's colour: draw it white-grey), `charge` (scaled up from its pivot, 0..1),
`sign` and `item` (no quads: the game hangs an item there). `g`=1 quads are dark while the machine stands still.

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
- **Plates**: swift costs more power and noise for each thing made, thrifty time and noise, plenty time, power and noise, quiet time and power. The numbers are in `core/plate/Plate.java`; `HeatChecks.plates` holds them to it.
