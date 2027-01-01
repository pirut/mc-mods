# Skarn art (made by tools/gen/skarn.py)

## Cinder: the Skarn of the Nether
Blackstone and basalt with lava in the cracks. **Models of their own, not a fifth colour of the old ones**, because lava has to glow in the dark and only whole faces can glow. So nothing changes in `PartModel`:
take another id and keep everything else. Same bones, anims, lengths, hit times, strides, sizes and hitboxes as the plain ones.

```java
/** grade 4 = Cinder. Works for near, far, shots, shards and nests. */
static String model(String id, int grade) { return grade == 4 ? id + "_cinder" : id; }        // then + "_far" as before
```

| plain id | Cinder id | | plain id | Cinder id |
| --- | --- | --- | --- | --- |
| `skarn_chipper` | `skarn_chipper_cinder`, `.._cinder_far` | | `skarn_shot` | `skarn_shot_cinder` (burning boulder) |
| `skarn_ram` | `skarn_ram_cinder`, `.._cinder_far` | | `spire_shard` | `spire_shard_cinder` (burning shard) |
| `skarn_lobber` | `skarn_lobber_cinder`, `.._cinder_far` | | `geode` | `geode_cinder`, `.._cinder_far` |
| `skarn_monolith` | `skarn_monolith_cinder`, `.._cinder_far` | | `geode_small` | `geode_small_cinder`, `.._cinder_far` |
| `spire` | `spire_cinder`, `spire_cinder_far` | | `geode_tall` | `geode_tall_cinder`, `.._cinder_far` |

- They have one look, no `_g0`..`_g3`. Give `PartModel` and `SkarnMesh` any grade from 0 to 3 for them (their arrays end at 3): 0 is fine.
- Nest block: `blockstates/geode.json` has `grade=4` for the Cinder shells, three shapes by position as ever. `GeodeBlock.GRADE` has to go to 4; until it does the game logs one warning a variant and carries on.
- Eggs (item icons and models): `skarn_chipper_cinder_egg`, `skarn_ram_cinder_egg`, `skarn_lobber_cinder_egg`, `skarn_monolith_cinder_egg`, `spire_cinder_egg`.
- The flames (bones `flame1..`) flicker by themselves and go out in `death`; code does nothing for them.

**Where smoke rises and cinders fall** (the code's particles): bones without quads, `smoke1..` and `ember1..`, in the near models; the far ones have none (beyond 20 blocks: one puff at the height of `smoke1` is plenty).
At rest, in blocks from the middle of its feet: right (+x) / up / ahead (-z).

| model | smoke, one wisp every 10 to 20 ticks at one of them | cinders, two or three on each footfall, falling |
| --- | --- | --- |
| chipper | 0 / 0.75 / 0, 0 / 0.7 / 0.4 | 0 / 0.25 / 0.2, 0 / 0.25 / -0.4 |
| ram | 0 / 1.25 / -0.4, nose 0 / 0.3 / 1.2 (snorts) | 0 / 0.55 / 0.1, 0 / 0.55 / -0.7 |
| lobber | the burning load -0.75 / 2.7 / -0.6 (none while it is thrown), 0 / 1.25 / -0.2 | 0 / 0.35 / 0.1, 0 / 0.3 / -0.4 |
| monolith | crown 0 / 4.85 / 0.45, shoulders -1.05 and 1.05 / 3.3 / 0 | fists -1.5 and 1.5 / 0.45 / 0.1, chest 0 / 1.45 / 0.45 |
| spire (turn with `yaw`) | 0 / 1.8 / -0.4, 0 / 1.15 / -0.3, 0 / 3.25 / -0.35 | -0.5 / 1.75 / 0, 0.25 / 1.9 / 0 |
| geode (turn with `facing`) | top 0 / 1.75 / 0 (small 1.0, tall 2.5), door 0 / 1.5 / 1.1 (small 1.0, tall 1.75) | door 0 / 0.5 / 1.0 |

## Hanging on a train: `hang`, `hang_left`, `hang_right` (chipper and ram, every grade, near and far)
Loops. The creature faces the car (north = into its side); put its middle at this distance from the car's side plane and carry it along with the car. `hang` for a car that stands or creeps, the other two when it runs:
the body trails to the creature's left (`hang_left`, -x) or right (`hang_right`, +x), so take the one that points to the train's rear.

| | length | what | middle to the car's side | holds on at | does damage |
| --- | --- | --- | --- | --- | --- |
| chipper | 0.6 | jaws shut on the rim, paws against the side, tugs like a dog while the saw runs; running: hind legs in the air, body 38 degrees back | 0.94 blocks | 0.88 up | all the time |
| ram | 1.1 | horns round the car's ends, heaves as if to tip it; running: gallops along, 24 degrees back | 1.25 blocks | 0.6 to 1.0 up | 0.45 (the heave; a good moment to rock the car a few degrees) |

Feet stand on the height the rails lie on. The grip fits the rims of `cargo_car`, `tank_car` and the sides of `gun_wagon`. To let go: switch to `idle`, `walk` or `death`, no transition needed.

## Textures: one sheet a grade
`textures/block/skarn_sheet_g0..g3`, `skarn_cinder_sheet`, `ward_sheet`, `gear_sheet`: 256 x 256, made of 16 x 16 cells, in place of 1131 small files. `cinder_rock` is a particle tile. tools/mock/build.py cuts sheets for itself.
The later sets have sheets of their own: `skarn_guard_sheet`, `skarn_colossus_sheet*` (Colossus and Mother Seam, 10), `skyship_sheet*` (6). In those a face may span many cells.

## Spire: `spire`, `spire_far`, `spire_shard`
A leaning tower of living rock with a face, a long crystal shard loaded over its head like a spear and spare shards standing behind it. Centred on x=8, z=8, y=0 is the ground, front north, graded
(`_g0`..`_g3`) like all Skarn. Nothing is baked: it is an entity-style model, drawn whole. Textures have holes: cut out, both sides.
Hitbox: 1.6 wide, 3.5 high. Anim names are the family's (`attack`, `death`), so the code for the other Skarn can play them.

| bone | parent | moved by | what it is |
| --- | --- | --- | --- |
| `collar` | | anim | the rubble round its foot, about 2.5 blocks across |
| `trunk` | | anim | the thick lower trunk. Never turns |
| `yaw` | trunk | **code**, degrees about y | everything above the waist, pivot [8,18,8]. 0 = north |
| `neck`, `core` | yaw.. | anim | upper trunk, leaning, and the crystal in its joints: rears back and snaps |
| `pitch` | neck | **code**, degrees about x | the head, + is up, pivot [8,38,6]. Keep it within -35..40. **Ease it back to 0 when it dies**, or the pieces sink |
| `head`, `jaw`, `eyes` | pitch.. | anim | the face. Eyes shut in `grow`, go dark in `death` |
| `shot` | head | anim | the loaded shard. Gone from the moment of the throw until a new one has grown |
| `spare1`..`spare4` | head | anim | the shards behind it |
| `crystal1`, `crystal2` | trunk | anim | two growths on the lower trunk |
| `launch` | head | no quads | the tip of the loaded shard. With yaw and pitch 0 it is 3.55 blocks up and 2.0 ahead of the middle at the moment of the throw (3.7 up, 1.6 ahead at rest) |

| anim | length, s | |
| --- | --- | --- |
| `idle` | 4.0 loop | slow sway, the light breathes |
| `attack` | 2.0 once, `hit` 1.2 | 0 to 1.2 rears back (the warning a player sees), snaps, lets go at **1.2**, then a new shard grows. Aim with `yaw` and `pitch` until about 1.0, then hold them |
| `hurt` | 0.5 once | a jolt and a shiver; mix it over the others |
| `grow` | 3.0 once | comes up out of the ground: rubble first, trunk, head, eyes open at 2.3, shards last. At 0 nothing shows above ground |
| `death` | 2.4 once | cracks from the top and falls apart into its stones |

- `spire`: 196 quads. `spire_far`: 28, same size, from about 24 blocks. Bones `trunk`, `yaw` (code), `neck`, `shot`; no `pitch`, no `hurt`. Anims `idle`, `attack` (same length and `hit`), `grow`, `death`.
- `spire_shard`: what it throws, tip to north (-z), centred on [8,8,8], 1.6 blocks long. Bone `shard`, anim `idle` (spins about its length). Turn it along its flight.

## Far models: `<id>_far`
`skarn_chipper_far`, `skarn_ram_far`, `skarn_lobber_far`, `skarn_monolith_far`: 19 quads or less, graded (`_g0`..`_g3`) like the near ones, same size and feet.
Use them from about 20 blocks. Textures have holes: draw cut out, both sides.

- Bones: `body`, `step1`, `step2`. The two steps are the halves of a walk; one of them is scaled to 0.01.
- Anims: `walk` (same length and stride as the near model's) and `idle` (stands on `step1`).
- For cached meshes: pose A = `walk` at 0, pose B = `walk` at half its length, leaving out bones scaled below 0.05 (13 to 17 quads a pose). Swap every half stride.

## Nests: `geode`, `geode_small`, `geode_tall`
Same block, same 3x3x2 footprint. `blockstates/geode.json` lists the three shells for every `facing` + `grade`, equal weights, so **the chunk picks by position by itself** and no block
property is needed. The renderer has to make the same pick for the moving parts:

```java
private static final String[] SHAPES = {"geode", "geode_small", "geode_tall"};
static int shape(BlockPos pos) { return Math.abs((int) RandomSource.create(Mth.getSeed(pos)).nextLong()) % SHAPES.length; }   // what vanilla's WeightedBakedModel does
```

- Moving bones: `petal1..2`, `eyes1` (and `eyes2`, not on the small one), `crystal1..`. Anims `idle` 3.2 s, `hurt` 0.6 s.
- `geode_far`, `geode_small_far`, `geode_tall_far`: what the chunk does not draw, in 10 quads (bone `live`), for far nests. Their `base` bone is marked baked, so skipBaked leaves it out.
- Heights with crystals, in blocks: 2.3, 1.5, 3.1. The tall one needs a render box 4 high.
