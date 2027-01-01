# Skarn art (made by tools/gen/skarn.py)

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
