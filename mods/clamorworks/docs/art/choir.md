# Art wanted: the Howler, the Mother Seam and its Colossus, the Stone Guard

Owner of the code: choir. Format, palette and the one-second test are in SPEC.md sections 1 and 3; look of the Nether things: docs/art/heat.md (nether brick, blackstone, basalt, quartz, copper) and
docs/art/skarn.md (Cinder). Everything runs without these files: a missing model draws nothing (big things get particles until then). Front is north (-z), creatures stand on y=0 centred on x=8, z=8.
Times are in seconds and **fixed** (the code hits at those moments); everything else is yours to improve. Most wanted first: `howler`, `colossus`, `mother_seam`, `guard_ram`, `guard_monolith`, `tuner`, icons.

Originality: our own shapes. Nothing that looks or moves like a boss or golem of another game, Minecraft's included.

| id | who | what |
| --- | --- | --- |
| `howler` | art-skarn | turret block, 1 wide, 2 high |
| `colossus` | art-skarn | creature, 12 blocks tall |
| `colossus_shard` | art-skarn | the stone it rains |
| `mother_seam` | art-skarn | block, 5x5, 5 high |
| `guard_ram`, `guard_monolith` (and `_far`) | art-skarn | creatures |
| `tuner` **machine** | art-machines | 3x3, 3 high |
| items `seam_heart`, `tuned_ram`, `tuned_monolith`, `colossus_egg` | art-machines (icons) | 16x16 |

## 1. `howler` (Howler): size [1,2,1], art-skarn
A great copper horn on a swivel, **as if a giant held a speaking trumpet to your wall**: same foot, yoke and proportions as `bolt_turret` and `flame_turret`, so they read as one family. The horn is the whole thing: narrow at the
back where a leather bellows sits, mouth 20 px square in front, blackstone rim, a small echo crystal in the throat. It may stick out over its block by up to 12 px on each side.
Blockstate `facing` as the other turrets; item model = the whole thing.

| bone | parent | moved by | what |
| --- | --- | --- | --- |
| `root` | | baked | foot |
| `yaw` | | **code**, degrees about y | yoke, pivot [8,y,8] |
| `pitch` | yaw | **code**, degrees about x, + is up | horn and bellows, pivot [8,23,8]: the same height as the crossbow turret's |
| `bellows` | pitch | anim, and **code** scales z 0.4 (empty) to 1 (full) | swells as it fills |
| `charge` | pitch | **code**, scale y 0..1 from its foot | a glass strip on the horn's side, turquoise `8ff0df`, g=1: how full it is, readable from 10 blocks |
| `crystal` | pitch | anim | g=1, in the throat |
| `mouth` | pitch | no quads | the middle of the mouth |

Anims: `idle` 3.0 loop (the bellows breathes); `drink` 1.5 loop (two square hoops travel **into** the mouth and are gone); `fire` 1.2 once, **hit 0.15** (bellows slams shut, horn jolts back 3 px, hoops burst **out**).
The cone of the shout is drawn by code.

**Done** (tools/gen/gear.py). Same foot and yoke as the crossbow and the lens turret. Mouth 22 px square with its rim, its middle (`mouth`) 1.25 blocks ahead of the block's middle and 1.44 up; the back board of the full bellows is 1.25 behind,
the handle 1.4. It sticks out 3 px to each side. The glasses (`charge`) stand on both sides of the horn. `hoop1`, `hoop2` are the travelling hoops. `fire`: the breath in is 0.0 to 0.1, the blow at 0.15, the horn is still at 0.8.
Inside 1.25 ahead and 0.7 to either side nothing else should stand, or the mouth cuts into it when it turns.

## 2. `colossus` (Colossus): art-skarn
Not a big Monolith: **a piece of the Nether's floor that stood up.** Blackstone and basalt like the Cinder Skarn, lava deep in the joints. 192 px high, shoulders about 96 px wide, 48 deep, hitbox 4.8 wide and 11.5 high.
Two legs like bridge piers. A trunk that is one cracked slab, split from top to bottom by a **seam** that glows from inside: its weak place, in front, plain to see. No neck: the head sits low between the shoulders, small, two eye slots and a jaw
like a gate. The **right arm (+x) is a whole basalt column**, its end a fist down by the knee; the left one is short and thick. On its back stand **seven basalt pipes like an organ**, the middle one tallest: they are
what it roars with and what it throws. Texels stay 16 a block: big faces are many quads. About 400 to 700 quads; there is only ever one of it. No grades. Bones whose anims scale them to 0 are gone.

| bone | parent | what |
| --- | --- | --- |
| `hips`, `leg_l`, `leg_r`, `shin_l`, `shin_r` | body tree | |
| `trunk`, `head`, `jaw`, `eyes` (g=1) | | `head` also takes **code**, degrees about y within -50..50, and x within -25..25: it looks at whom it is after |
| `seam` (g=1) | trunk | lava in the split. Scale x 1 at rest, 2.5 in `stagger` |
| `arm_r`, `fore_r`, `fist_r`, `arm_l`, `fore_l` | trunk | |
| `pipe1`..`pipe7`, `glow1`..`glow7` (g=1) | trunk | the organ and the light in the pipes' mouths |
| `crack2`, `crack3` (g=1) | trunk, legs | more lava in the joints: **code** shows `crack2` from its second phase on, `crack3` in its last |
| `at_fist`, `at_foot_l`, `at_foot_r`, `at_pipes`, `at_seam` | | no quads: points for particles |

| anim | length | what has to be seen |
| --- | --- | --- |
| `rise` | 6.0 once | 0: nothing above ground. Rubble heaps up, a shoulder, the long arm plants its fist at 2.5 and pushes, stands at 4.5, eyes open 4.8, pipes light one by one until 5.8 |
| `idle` | 5.0 loop | slow, heavy breath in the seam |
| `walk` | 3.2 loop | one round of both legs covers **6.0 blocks**; feet land at 0.0 (left) and 1.6 (right) |
| `stomp` | 2.8 once, **hit 1.5** | right foot goes up slowly, 3 blocks high by 1.1, waits, comes down. The warning is the lifted foot |
| `sweep` | 3.2 once, **hit 1.7 to 2.1** | the long arm goes back behind its right side (until 1.4, stays), then swings low and flat from right to left through everything in front, 9 blocks out from its middle, fist at knee height |
| `rain` | 5.0 once, **off 1.6** | goes down on one fist, its back to the sky, pipes lift out of their sockets one after the other until 1.4, glow, are shot up at 1.6 (gone), grow again from 3.6 |
| `roar` | 4.0 once, **hit 2.0 to 3.4** | rears up, jaw shut, all seven pipes light up from left to right until 1.9: a countdown one can read; then jaw and seam open and everything shakes |
| `stagger` | 4.0 once | drops to one knee at 0.5, head down, **seam wide open from 0.6 to 3.4**: the moment to hit it. Up again at 4.0 |
| `sink` | 2.0 once | comes apart into its stones, which roll into the ground. At the end nothing shows |
| `gather` | 3.0 once | the stones come up again and it stands: the end of `rise`, faster |
| `death` | 7.0 once | the light leaves the pipes, it turns to the seam in its chest, falls on its knees (2.0), then on its face (3.6), and breaks up into a field of stones; the last light goes out at 6.5 |

**Done** (tools/gen/colossus.py, called by skarn.py). All bones, lengths and hit times as above. `colossus`: 640 quads; `colossus_far`: about 260, same bones and anims, so just swap the model from about 40 blocks; one look, no grades.
Measured, in blocks from the middle between its feet, right / up / ahead:
- Height 12.5 with the pipes, top of the head 10.2; arms and all 9.7 wide, 5 deep. Your hitbox 4.8 x 11.5 is the body without the arms.
- `sweep`: middle of the fist **9.0** out (outer edge 10.5), between 0.5 and 3.8 up. It passes 90 degrees right at 1.7, 55 right at 1.8, straight ahead at 1.93, 26 left at 2.0, 57 left at 2.1. Who stands closer than about 7 to it is under the arm.
- `stomp`: foot lands centred at 1.3 / 0 / 1.9, 2.1 wide and 3.2 long; lifted exactly 3.0 at 1.1.
- `rise`: fist strikes at 5.6 / 0 / 2.6 at 2.5. `rain`: fist at 4.1 / 0 / 4.3, pipes leave from -0.6 / 9.5 / 3.9 straight up. `stagger`: seam at 0.5 / 5.3 / 2.1, so 5.3 up is where the weak place is; at rest it is 7.1 up.
- Mouth in `roar`: 0 / 7.6 / 4.0.

More bones than you asked for, nothing to do for most: `heart`, `rib_l`, `rib_r` (the seam's middle is a cage of ribs with the heart behind it; they swing open in `stagger` and `death`), `foot_l`, `foot_r`, `lit_*` (the lava in each
stone: goes dark while it dies), `rubble1..6` (lie underground, heave up in `rise`, and make the hill in `death`), `at_mouth`, and `glow1..7` hang on their pipes. **Last phase: show every bone whose name starts with `crack3`** (`crack3`, `crack3_head`,
`crack3_arm`, ...), not only `crack3`; hide them all until then, and `crack2` in the first phase. After `death` leave the model lying at its last moment as long as you like: it is a hill of cold stones about 3 high, 11 across.

`colossus_shard`: one of its pipes, 32 px long, 12 thick, tip down (-y), centred on [8,8,8], burning at the tip. Bone `shard`, anim `idle` (turns slowly about its length, 2.0 loop).

## 3. `mother_seam` (Mother Seam): size [5,5,5], art-skarn
The heart of a hall-sized nest: a long **split in a mound of blackstone, like a mouth of rock standing open**, and deep in it something turquoise and round that beats (the Seam Heart). Crystals and small cinder geodes have grown over its
back. 5x5 footprint (-32..48), up to 5 high. Draw what the chunk can't bake in the other bones, as for the great bell. Blockstate `facing` and `shut` (true: the split is closed, the heart hidden; it can't be hurt then).

| bone | what |
| --- | --- |
| `root` baked, `mound` | the heap |
| `lip_l`, `lip_r` | the two sides of the split. `shut` closes them |
| `heart` (g=1) | 14 px, beats |
| `veins` (g=1) | light that runs from the heart through the mound |
| `at_heart` | no quads |

Anims: `idle` 4.0 loop (two beats and a pause), `hurt` 0.6 once, `shut` 1.5 once (stays shut at its end), `open` 1.5 once.

**Done.** A stone egg as large as a house, split open: two shells of blackstone and basalt with crystal teeth, and between them the heart, held by one crystal from below and one from above. 558 quads, 27 of them baked in the chunk.
`blockstates/mother_seam.json` lists `facing` only, which covers every `grade` and `shut`.
- Heart's middle: 0 / 2.1 / 0.2 (right / up / ahead of the middle of its 5x5), 1.25 blocks across. The slit is 1.6 wide and opens to the front, from 0.9 up to the top, 4.9 high. Steps in front reach the edge of the 5x5.
- `shut`: the shells slide together until 1.05 (a good moment for the thud); `open` is the same backwards, done at 1.4. Three rings of light run out through the mound at every beat (`pulse1..3`), at 0.42 and 0.92 s of `idle`.
- More bones: `ties`, `den`, `vein_l`, `vein_r`, `pulse1..3`, `eyes1..3` (young nests on its back), `crystal1..4`; `smoke1`, `smoke2` without quads. `idle` runs while it is open only: play `shut` and hold its end.
- `cw_models/seam_heart.json`: the heart lying there, torn out, for the moment after the fall. Stands on y=0, 1 block. Bones `crust`, `heart`, `at_heart` (0 / 0.44 / 0); `idle` 1.6 loop, two beats at 0.2 and 0.5.

## 4. Stone Guards: `guard_ram`, `guard_monolith`, art-skarn
Skarn of your own, woken by a fork instead of by noise. **The bones, anims, lengths, hit times, strides, sizes and hitboxes of `skarn_ram` and `skarn_monolith`**, one look, no grades. Nobody may take one for an enemy, at night, in a fight, at 30 blocks:
plain grey stone bricks and smooth stone with **teal seams and eyes** (`2fb5ab`, g=1), a copper collar with a small tuning fork on the neck, and a flat copper plate on the chest. Far ones too: `guard_ram_far`, `guard_monolith_far`.
One more bone on the near ones, `cracks`: dark splits and missing corners, drawn over the rest. **Code** shows it below half health.
One more loop, `rest` 4.0: on guard. The Ram lies down with its head up, the Monolith stands with its fists together.

**Done** (the same builders as the Skarn's, in skarn.py, so a change to a Ram changes both). Bones, anims, lengths, hit times and strides are those of `skarn_ram` and `skarn_monolith`, plus `rest` and `cracks`; one look, give any grade.
Dressed grey stone with turquoise seams, copper collar, gold bell, and **a copper tuning fork as tall as a man on the back with two lit tips**: that is what tells them apart at 30 blocks and at night, so the far models have it too.
With the fork a Ram is 2.8 blocks high, a Monolith 5.5; leave the hitboxes as they are. Near 250 and 280 quads, far 28 and 34 (`cracks` and `rest` only on the near ones: let a resting guard keep `idle` when far).
`rest` of the Ram is 0.4 blocks lower than `idle`: blend over about 0.3 s. They have `hang` too, which you won't need.

## 5. `tuner` (Tuning Stand) **machine**: size [3,3,3], art-machines
Plainly a place where a stone beast is put together: **two thick iron prongs of a giant fork stand left and right of a round blackstone slab, and on the slab lies the half-made creature.** In the plinth in front, behind a small iron
grate, the Seam Heart glows. Not the tuning mast again: low, open in front, the slab is what counts.

| bone | what |
| --- | --- |
| `root` baked | plinth, slab, feet of the prongs |
| `fork_l`, `fork_r` | the prongs |
| `heart` (g=1) | turquoise `8ff0df`, in the plinth |
| `wave_0`, `wave_1` | thin square copper hoops between the prongs |
| `body` | no quads, in the middle of the slab's top: the game draws the guard there, growing |
| `sign` | as on the fabricators, empty plate in front |

Anims: `work` 2.0 loop (prongs shiver 1 px, hoops shrink towards the slab), `idle` 4.0 loop (the heart beats slowly).

## 6. Icons
- `seam_heart`: a fist-sized turquoise stone heart, a knot of crystal and blackstone with a bright crack, not a cartoon heart. The rarest thing in the mod: give it the best 256 pixels.
- `tuned_ram`, `tuned_monolith`: the guard curled up into a block, teal seams, a copper collar: what comes out of the stand and is set down to wake it.
- `colossus_egg`: the spawn egg, like those of the Cinder Skarn.

## Done by the art: `tuner` and icons (`tools/gen/art_relics.py`)

- `tuner`: bones and anims as in section 5. `body` has its pivot at **[8,18.2,8]**, the slab is 30 px across and the prongs leave about 30 px of height free (y 18..48). `sign` is at the front right, pivot [24,7,-16.2]; the heart is in the
  middle behind its grate. In `idle` the hoops are hidden.
- `seam_heart`, `tuned_ram`, `tuned_monolith` are in `textures/item` with their models. `colossus_egg`: asked of art-skarn, whose generator paints that family.
