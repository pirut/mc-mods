# Skarn art: far models and nest shapes (made by tools/gen/skarn.py)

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
