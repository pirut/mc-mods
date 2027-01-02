# Art wanted: gear, vehicles, more defence

Format, palette and the one-second test are in SPEC.md sections 1 and 3. Code runs with any of these missing, so land them in any order.
Most wanted first: `flame_turret`, `long_gun`, `listening_post` (they need blockstates), `repeater_rifle`, `scatter_gun`, `buggy`, the flat icons, `crawler` + `crawler_track`,
`walker` + `walker_leg`, `blast_launcher`, `flame_lance`, `tin_hopper`.

Idea for the family: **farm and workshop tools that were turned into weapons.** Iron, copper and spruce from a Minecraft smithy. Stubby, heavy, wooden grips. No
real-world firearms, no camouflage, no military markings, no chrome.

"No quads" means the bone is only a point for code. All coordinates are pixels, front north (-z).

## 0. Wanted first (part 4): the Skyship, for art-skarn

The top vehicle of the mod, and it has to look it from a hundred blocks away: **a wooden boat hanging under a patched balloon, lifted by a heart of lava.** Overworld carpentry (spruce, iron, copper, rope, white and brown wool patches)
round a piece of the Nether that should not be there: the **Seam Heart**, a fist of black rock with teal seams, sits in a copper cage over a lava burner amidships and glows. Heavy, hand-made, a little too big for its own ropes. Not a steamer, not a zeppelin,
no metal hull, no bombs painted on. y = 0 is the underside of the keel, centred on x = 8, z = 8, front north (-z), left is -x. Players stand on the deck and must show from the knees up.

### `cw_models/skyship.json`: size [6,9,12]

| part | from .. to |
| --- | --- |
| boat | x -16..32 (48 wide), z -56..72 (128 long), keel y 0, deck (what one stands on) **y = 12**, rails to y = 26, bow raised to y 34, stern to y 40 |
| balloon | x -36..52 (88 wide), z -84..100 (184 long), y 76..140: a long stepped egg of wool patches with copper ribs, a wool tail fin above and below at the back |
| between | nothing but ropes, the heart's cage and its chimney: riders are 32 px high and look out between deck and balloon (y 44..76 stays free round the edge) |

| bone | parent | moves | what it is |
| --- | --- | --- | --- |
| `hull` | | | boat, deck, rails, hatch of the trunk in the floor at z -36..-16, a stool for the passenger near the bow: [3,12,-45]..[13,18,-35], they sit on it and look out. Keep free, people stand there: the pilot round [8,60], the gunners round [-8,14] and [24,14] (x, z), 10 px each way |
| `helm` | hull | turned by code about z | steering wheel on its post, pivot [8,30,50]. The pilot stands behind it at [8,12,60] and looks north |
| `ropes` | hull | | eight thick ropes from the rails to the balloon, and the heart's cage |
| `balloon` | | moved a pixel or two by code, `idle` | the balloon, pivot [8,76,8] |
| `heart` | hull | glow, scaled by code 0.9..1.15 | the Seam Heart in its cage, pivot [8,46,8], about 12 px across |
| `flame` | hull | glow, scaled by code 0..1 in y | the burner's flame above it, pivot [8,54,8], up to 18 high, into the chimney under the balloon |
| `lava` | hull | scaled by code 0..1 in y | lava seen through the window of the tank below the heart, pivot [8,14,8] at its bottom, up to 16 high |
| `prop` | hull | turned by code about z | big four-bladed wooden propeller on a copper shaft behind the stern, pivot [8,26,82], 44 across |
| `rudder` | hull | turned by code about y, -30..30 | wooden board below and behind the prop, pivot [8,14,78] |
| `mount_l`, `mount_r` | hull | | an iron bracket out over the rail on each side, with a round plate for the gun: top of the plate at [-26,14,8] and [42,14,8]. Free below and outwards: the guns point straight down too |
| `rack` | hull | | iron rack for charges under the keel amidships, open below |
| `charges_1`, `charges_2` | rack | hidden by code | two blast charges hanging in it, and four more (shown from five on) |
| `lamps` | hull | glow | a lantern at the bow, one at the stern |
| `anchor` | hull | hidden by code | small iron anchor at the bow, left, pivot [-14,22,-44]. Code draws a rope from there when the ship is tied up |
| `hurt`, `hurt_2` | hull | shown by code | as on the train cars: below half, below a quarter |
| `torn`, `torn_2` | balloon | shown by code | the same for the balloon: a flapping patch, then holes with ribs showing |
| `wound` | hull | no quads | where it smokes |

anims: `idle` loop 4.0 s: ropes and balloon breathe by a pixel, the lanterns swing, the patches of `torn` flap. Nothing else: bank, pitch, sway and sinking are code's.

### `cw_models/skyship_gun.json`: size [1,2,2], drawn twice by code, on the plates of `mount_l` and `mount_r`
The head of the Crossbow Turret on a low swivel, the same as on the Gun Wagon, so that they read as one family. y = 0 stands on the plate.

| bone | parent | moves | what it is |
| --- | --- | --- | --- |
| `yaw` | | turned by code about y | swivel and yoke, pivot [8,2,8] |
| `pitch` | yaw | turned by code about x, -85..60 | pivot [8,10,8]; must be able to point straight down past its own yoke |
| `bow`, `string1`, `string2`, `bolt1`..`bolt5`, `tube1`..`tube5` | pitch / bow | | as on `gun_wagon` |

anims: `fire` 0.5 s and `idle` 3.0 s, as on `gun_wagon`.

**Done** (tools/gen/skyship.py, called by gear.py). All pivots, the deck at y 12 and the free spots as asked. What is different or more:
- The plates of `mount_l`, `mount_r` are **rings**, 16 across with a hole of 10, and so is the gun's own foot: that is how it points straight down through them.
- The charges hang in an open bay in the ship's bottom (y 1..7), not below the keel, so that nothing sinks into the ground when it stands on it. Six places: two amidships (`charges_1`), two before and two behind them (`charges_2`).
- `torn` has two loose flaps of its own (`flap`, `flap2`, children of `torn`): they go and come with it if hiding a bone hides its children; otherwise hide them too. `hurt` and `hurt_2` have small children `hurt_*` (boards torn loose), the same way.
- `smoke1` (no quads) at [8,72,8]: top of the burner, for a little smoke. `lamp1`, `lamp2` hang under `lamps` and swing. `rope1..8`, `stay1..4` hang under `ropes`.
- The bulwark is open from z -2 to 18 on both sides (rail at y 17 there), so the gunners see out and down. Tail fins reach y 146 and z 110, the rudder z 107, the bow lantern z -71.
- `skyship_far`: same bones and `idle`, about a third of the faces; take it from about 60 blocks.

**Icons** `skyship` (three-quarter view: balloon and boat), `plug_cinder` (the plug-in plate with an iron boot standing on lava; `plug_echo` is done).

## 1. Held weapons: vanilla item models `models/item/<id>.json`

They are drawn by the game, not by PartModel: an ordinary item model made of `elements` (axis-aligned boxes; you may use vanilla's single 22.5 / 45 degree element rotation), texels from the
block atlas as in the block models, with a `display` section. Nothing in them moves; code adds the kick, the muzzle light and the tracer. Barrel along -z, top is +y, grip near [8,5,11].

| id | spans z | about (w x h) | muzzle point | it is plainly... |
| --- | --- | --- | --- | --- |
| `repeater_rifle` | -8..18 | 4 x 10 | [8,10,-8] | a crossbow stock with an iron barrel, a square bolt magazine standing on top (the same magazine as on `bolt_turret`), a copper crank at the side |
| `scatter_gun` | -6..18 | 6 x 8 | [8,10,-6] | two fat short pipes side by side, flared at the mouth, spruce stock |
| `blast_launcher` | -6..18 | 8 x 11 | [8,10,-6] | a wide square iron tube like a small cannon held under the arm, one round charge showing in the open top |
| `flame_lance` | -12..16 | 6 x 12 | [8,10,-12] | a long copper pipe with a blowtorch nozzle and a small pilot flame (glow) at the tip, a glass flask of orange oil hanging under the middle |

`display` to start from (tune by eye): `firstperson_righthand` rotation [0,0,0], translation [1,3,-1], scale 0.75, and the left hand mirrored: the barrel must point away from the
viewer and its mouth end up right of and below the middle of the view. `thirdperson_righthand` rotation [72,0,0], translation [0,3,1], scale 0.85 (the arm hangs down, so this makes the barrel level). `gui`: from the side,
mouth to the upper left, filling 15 of the 16 px and readable. `ground`, `fixed` as for a block.

## 2. Flat icons: `textures/item/<id>.png`, 16x16, `item/generated`

| id | what |
| --- | --- |
| `scatter_shell` | three short copper-capped tubes in a bundle |
| `blast_shell` | fat iron egg with a copper band and a lit orange line round it |
| `long_shell` | the big brother: tall pointed iron shell, copper ring at the foot, standing upright, fills the icon |
| `fire_flask` | vanilla-sized round glass flask of thick orange oil, rag in the neck |
| `blast_charge` | round stone-and-iron ball, short fuse, spark |
| `slow_charge` | the same ball, in honey amber, dripping |
| `ember_shell` | the big brother of `blast_shell`: dark, with a star of bright ember glowing through its side |
| `swarm_charge` | the same ball with a wind-up key on top and two tiny feet sticking out below |
| `repair_kit` | small spruce box, open: trowel, brick and a dab of mortar |
| `swivel_mount` | iron fork on a stub of pole: what holds a rifle on a vehicle |
| `buggy`, `crawler`, `walker` | the vehicle, three-quarter view |
| `plug_cell`, `plug_big_cell` | one glowing cell in an iron clip / four in a diamond-cyan clip |
| `plug_sun` | small blue sun panel, tilted |
| `plug_shield` | a little iron shield with a pale blue glow on its rim |
| `plug_runner` | boot with two copper springs at the heel |
| `plug_spring` | one fat copper spring under a boot sole |
| `plug_night` | a pair of round goggles, green glass |
| `plug_zapper` | copper fork with a lightning spark between its prongs |
| `plug_pulse` | copper ring with two rings of waves round it |
| `plug_dock` | a tiny landing pad with a drone on it |
| `plug_hush` | an ear muffed in white wool |

Plug-ins are all 12 px icons on the same iron plate with two contact pins at the bottom edge, so they read as one family. In the plug-in screen code draws the same icon on a
plate as many cells big as the plug-in takes; nothing extra to draw.

## 3. Blocks (`cw_models/<id>.json`, blockstate with `facing`, item = block model)

### `flame_turret`: size [1,2,1]
A copper oil pot with a blowtorch on a swivel: the same foot, yoke and proportions as `bolt_turret`, so they read as one family.

| bone | parent | moves | what it is |
| --- | --- | --- | --- |
| `base` | | baked | foot and oil pot, y 0..16, a pipe collar (x/z 5..11, y 5..11) on all four sides: pipes join there |
| `window` | | scaled by code | the oil seen through a slot in the front of the pot, 2 deep into it, up to 8 high, `g`=0. Pivot at its bottom: [8,3,1]. Code scales y 0..1 and tints it, so draw it in near-white tones |
| `yaw` | | turned by code | swivel and yoke, pivot [8,18,8] |
| `pitch` | yaw | turned by code | torch: short fat pipe with a flared iron mouth to z = -8, pivot [8,25,8] |
| `pilot` | pitch | glow | small flame at the mouth, `g`=1 |
| `mouth` | pitch | no quads | pivot [8,25,-8]: the fire starts here |

anims: `idle` loop 2.0 s (pilot flickers), `fire` loop 0.4 s (pipe shivers, pilot big).

### `blast_charge`: a plain vanilla block model, no `facing` (`art_charge.py`)
The ball of the icon, buried to its belt: 8 px across, 4 high, the fuse with its spark on top up to y = 6. Small, but plain to see in grass. Turned at random.

### `long_gun`: size [3,3,3], spans -16..32, radius 1, 3 high
A huge mortar: plainly a cannon far too big for its stone ring. Sign on the foot's front: a falling shell over a broken stone.

| bone | parent | moves | what it is |
| --- | --- | --- | --- |
| `base` | | baked | stone-brick ring 3x3, y 0..14, iron rail on top, a shell hatch in the middle of the front; two or three long shells standing in a rack at one back corner |
| `yaw` | | turned by code | turntable and two thick cheeks, y 14..32, pivot [8,14,8] |
| `pitch` | yaw | turned by code | cradle, pivot [8,26,8] |
| `barrel` | pitch | slides | the barrel, 14 px square in steps, from z = 20 to z = -30 in the rest pose (level, pointing north). Code never holds it lower than 30 degrees |
| `breech` | pitch | turns | door at the back end, hinge at [2,26,20] |
| `lamp` | yaw | glow | 2x2 lamp on a cheek, lit when a shell is loaded |
| `mouth` | barrel | no quads | pivot [8,26,-30] |

anims: `fire` one-shot 1.6 s: `barrel` jumps back 10 px along +z in 0.08 s and creeps home, then `breech` opens 100 degrees and shuts. `idle` optional.

### `listening_post`: size [3,4,3], radius 1, 4 high
A giant ear trumpet on a watch hut: it listens for stone. Sign: an ear with two waves.

| bone | parent | moves | what it is |
| --- | --- | --- | --- |
| `base` | | baked | stone-brick hut, y 0..26, with a door and one window; posts at the corners |
| `window` | | glow | the window and a lamp over the door, `g`=1 |
| `yaw` | | turns | turntable and fork on the roof, pivot [8,28,8] |
| `horn` | yaw | turns | copper horn: stepped square rings, narrow at the back (z 20), 30 px wide at the mouth (z -14), tilted up; pivot [8,44,8] |
| `needle` | | turns | optional: a needle on a round dial on the hut's front |

anims: `work` loop 8.0 s: `yaw` turns 360; `horn` nods 6 degrees. `idle` optional.

## 4. Vehicles (`cw_models/<id>.json`): entities, drawn whole by code (nothing baked, no blockstate)

y = 0 is the ground, centred on x = 8, z = 8, front north. Left is -x. Riders are players and must show from the chest up.

### `buggy`: size [2,2,3]: x -7..23 (30 wide), z -14..30, y up to 30
A mine cart's tub on four big wheels: iron tub, spruce bench for two, bare front with two lamps, a roll bar behind the bench, a spruce chest strapped on the back.

| bone | parent | moves | what it is |
| --- | --- | --- | --- |
| `body` | | | tub, bench (seat top at y = 10; driver at [2,10,10], passenger at [14,10,10]), roll bar to y = 26, chest at the back |
| `lamps` | body | glow | two front lamps, `g`=1 |
| `steering` | body | turned by code about z | steering wheel in front of the driver, pivot [2,15,1] |
| `turn_l`, `turn_r` | | turned by code about y | no quads, pivots [-5,6,-5] and [21,6,-5] |
| `wheel_fl`, `wheel_fr` | turn_l, turn_r | rolled by code about x | stepped octagon wheels, 12 high, 5 wide, same pivots |
| `wheel_bl`, `wheel_br` | | rolled by code about x | the same, pivots [-5,6,21] and [21,6,21] |
| `gun_yaw` | body | turned by code | swivel fork on the roll bar, pivot [8,26,16]. Hidden until a rifle is mounted |
| `gun_pitch` | gun_yaw | turned by code | the repeater rifle on it, pivot [8,31,16], barrel to z = -2 |
| `gun_mouth` | gun_pitch | no quads | pivot [8,31,-2] |
| `exhaust` | body | no quads | pivot [18,10,30] |

anims: `idle` loop 0.4 s (body shivers half a pixel; runs while the engine is on).

### `crawler`: size [3,3,4]: x -14..30 (44 wide), z -20..36, y up to 44, and `crawler_track`
A stone-and-iron bunker on tracks, with a stepped plough blade in front for walking into Skarn.

| bone | parent | moves | what it is |
| --- | --- | --- | --- |
| `hull` | | | y 6..26 between the tracks, plough, two lamps, chest rack at the back |
| `lamps` | hull | glow | `g`=1 |
| `turret` | hull | turned by code about y | low stone turret, y 26..38, pivot [8,26,10], with an open hatch behind the gun: the driver stands in it at [8,24,16] (waist at y = 36), a second rider sits on the rear deck at [8,26,32] |
| `cannon` | turret | turned by code about x | pivot [8,32,2] |
| `barrel` | cannon | slides | short fat barrel to z = -24 |
| `mouth` | barrel | no quads | pivot [8,32,-24] |
| `sprayer` | hull | turned by code about y | blowtorch beside the plough, pivot [20,14,-14], nozzle to z = -22 |
| `spray_mouth` | sprayer | no quads | pivot [20,14,-22] |
| `exhaust` | hull | no quads | pivot [24,28,34] |

anim: `fire` one-shot 0.7 s (`barrel` back 6 px and home).

`crawler_track`, size [1,2,4]: **one** track, drawn twice by code (x moved by 0 and by +36). x -14..-6, y 0..18, z -18..34: 4 or 5 road wheels (any bones you like) inside a loop of pads.
anim: `roll` loop, length 1.0 = the loop moves on by exactly **8 px** forwards (bottom run goes to +z, top run to -z), wheels with it. Code runs it by distance, each side by itself.

### `walker`: size [3,3,3], and `walker_leg`
A wooden watchtower on four long iron stilts. It lifts its feet over buildings.

`walker`: the cabin only, **y = 0 is the underside of its floor** (code carries it 4.5 blocks up). x and z -12..28, y 0..40: iron and dark-stone floor, spruce rails with a gap at the back, a slab roof on four posts, a
boiler with a chimney at the back, hip sockets under the corners.

| bone | parent | moves | what it is |
| --- | --- | --- | --- |
| `cabin` | | | all of it. Rider one stands at [8,6,-2], rider two at [8,6,16] |
| `lamps` | cabin | glow | `g`=1, two under the front edge |
| `gun_yaw` | cabin | turned by code | hangs under the middle of the floor, pivot [8,0,8] |
| `gun_pitch` | gun_yaw | turned by code | two repeater barrels side by side, pivot [8,-5,8], to z = -8 |
| `gun_mouth` | gun_pitch | no quads | pivot [8,-5,-8] |
| `smoke` | cabin | no quads | top of the chimney |

`walker_leg`: size [1,7,1], drawn four times by code, which bends it. Rest pose: hanging straight down; it bends in the y/z plane with the knee towards -z.

| bone | parent | what it is |
| --- | --- | --- |
| `hip` | | joint block, pivot [8,100,8] |
| `thigh` | hip | y 52..100, pivot [8,100,8], 6-8 px thick |
| `shin` | thigh | y 4..52, pivot [8,52,8], a little thinner, a fat copper knee |
| `foot` | shin | y 0..4, 12x12, pivot [8,4,8]. Code keeps it flat |

Hips sit at [-8,4,-8], [24,4,-8], [-8,4,24], [24,4,24] of the cabin. No anims needed.

### `tin_hopper`: size [1,1,1], about 7 wide, 8 high
What a swarm charge lets out: a wind-up tin toy that hops at Skarn and butts them. Bones: `body` (tin box with two round eyes), `key` (on its back, pivot [8,5,12], turned by anim), `leg1`, `leg2` (fat spring legs).
anim: `hop` loop 0.5 s (crouch, stretch, land; key turns 180).

## 5. Notes

- Oil flames, goo puddles, tracers, arcs and shield flashes are drawn by code from vanilla sprites and particles.
- **Ember shell going off**: the same star nine times as big, a glow, smoke and sparks. All code.
- Shells in flight are drawn with their flat icons (`blast_shell`, `long_shell`).

## Muzzle flash (done): `textures/block/muzzle_flash_0.png`, `muzzle_flash_1.png`

16x16, see-through, in the block atlas (`clamorworks:block/muzzle_flash_0`), but code (`client/gear/Glow`) takes the files themselves and *adds* them to what is behind, as light
does: see-through pixels have to stay black (0,0,0,0), and the middle four pixels of frame 0 plain white, because glows are made from them. In one's own hand it is drawn over the barrel
at the muzzle point of the table in section 1 (`client/gear/Muzzle`), so those have to stay right.

- Frame 0 in the first tick, frame 1 in the second, then nothing. No fading, no tint.
- One square that faces the camera, its middle 1 px ahead of the muzzle point. Turn it by 0, 90, 180 or 270 degrees at random for each shot and swell it a little (0.9..1.1), so that quick fire doesn't look like a stamp.
- Side of the square in blocks: repeater rifle 0.4, scatter gun 0.7, blast launcher 0.8, turrets and the long guns 1.2 to 2. Keep it a little further forward in first person, or the barrel's end cuts it.

## Clips and shells (done): flat icons

`bolt_clip` is the stone clip (three blunt stone heads, wooden holder), `hard_clip` the iron one (four long points, iron holder), `diamond_clip` is new (three barbed diamond heads, deep stone holder): told apart by the shape of
the heads as well as by colour. `ember_shell` is new: a fat black shell, split, with the ember glaring out of it.
