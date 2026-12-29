# Row 3 CAVES consumer contract

Base: mc-mods origin/main `8a4a02ad0c9721bb7248b497bf5a1e05060f4548`.
Audit: 1B-0066, 1B-0882–0883, 1B-0914, 1B-0916–0919, plan v7 row 3 CAVES.

Earth's production adapter must supply both overrides below. Chunks3 cannot implement the real
EarthGenerator or its settings reader; the external-package test consumer demonstrates the public API.

```java
@Override protected boolean vanillaCaves() { return true; }
@Override protected boolean mineshaftShortcut() { return false; }
```

`vanillaCaves()` runs during superclass construction and must return a constant, without reading
subclass fields. For a missing or legacy cave key, CubicSettings.open must call `legacyCaves()` before
any generation. A vanilla-pinned Earth must leave it enabled. Do not rewrite generator.properties on
normal open. Highlands keeps its explicit legacy call; default SurfaceGenerator caves remain legacy.

`mineshaftShortcut()` opts the consumer into the existing reach shortcut. It defaults to true to
preserve existing native and Axis behavior. Earth's false override bypasses the shortcut and its
terrain probes, retaining the full overlay after the ordinary padded-reach check. This is independent
of Generate Structures, cave mode, and the LevelStem. No global property or dimension-name check is
introduced. No codec, storage, population or tick-dispatch contract changes here.

## Owner-run checks

The isolated suite is added to both loader test source sets, without enabling NeoForge-specific
common tests on Fabric. The consumer compiles outside the engine package. It checks constant hook
selection, downgrade, native/Highlands defaults, real mineshaft shortcut decisions at the audited
padded edge and chain-anchor cube, disabled structure-manager behavior, all blocks/biome cells and
entity/extras output across generation orders at signed coordinates, differing cave-mode output,
and both generations of Underground's cave cache plus a downgrade after a cached field.

```sh
./gradlew :chunks3:fabric:test :chunks3:neoforge:test --tests '*EarthCavesContractTest'
./gradlew :chunks3:neoforge:test --tests '*UndergroundTest' --tests '*UndergroundAuditRegressionTest' --tests '*VanillaStructuresTest'
```

These are deterministic contract/regression fixtures, not frozen old-Earth goldens. No assertion of
full optimized-overlay parity is made; Earth's adapter must keep the shortcut off.

## Remaining release evidence

- Compile the real Earth adapter against each packaged loader jar, then prove its overrides are
  present. Exercise vanilla-pinned Earth, missing cave key, explicit Highlands and saved-cubes/no-pin
  Highlands outside the saved footprint. Preserve pin bytes and unsupported-pin failure behavior
  (Save §5); run the separate configuration/legacy JVM alias matrix before static reads (Save §6).
- Run row 1A frozen old-vs-old and old-vs-candidate goldens with the coordinate manifest, registries,
  offline inputs, generation order and JVM pinned. Include signed/cache edges, caves/lava and
  structures. Compare every block/biome, heightmaps/tops, semantic block entities, generated entities,
  ordered ticks/extras, population state and restart effects. Keep a real Earth LevelStem with
  Generate Structures off. The isolated empty structure-registry control is not this fixture.
- If Earth ever enables the shortcut, first prove complete full-overlay equality at padded edges,
  supports and chain anchors: blocks, biomes, block entities, entities, owed ticks and population.
  The existing support-only test and the new decision tests do not satisfy that gate.
- Both retail loaders: Earth alone and Earth + Axis/newer standalone Chunks3, packaged mixin/private
  target checks, a second player observing generation/ticks above and below vanilla bounds, and
  save/reopen. Retain all plan v7 multiplayer and intended-delta acceptance gates; this patch does
  not certify them. Native/Axis default preservation here is source/contract evidence only.

No owner tests, retail builds, private save or multiplayer runs were executed during patch authoring.
