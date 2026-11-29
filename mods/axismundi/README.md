# Axis Mundi

One cubic world: Nether below (`-400..-273`), Overworld in the middle (`-64..319`), and the End above (`640..895`), with exact vanilla generation inside each layer. Built on [Chunks3](../chunks3) for Minecraft 1.21.1 (NeoForge and Fabric).

## World Layout

| Band | World Y |
| --- | --- |
| Nether (vanilla `0..127`) | `-400..-273` |
| Lower transition | `-272..-65` |
| Overworld (vanilla `-64..319`) | `-64..319` |
| Upper transition | `320..639` |
| End (vanilla `0..255`) | `640..895` |

## Usage

Select the **Axis Mundi** world preset when creating a singleplayer world, or set `level-type=axismundi\:axis_mundi` in `server.properties` on a dedicated server.

## Generation Parity

Vanilla `minecraft:overworld`, `minecraft:the_nether`, and `minecraft:the_end` remain hidden source levels in the Axis Mundi world preset and are never promoted to `FULL` status. For each requested chunk column, Axis Mundi holds nine raw level-34 chunk tickets (`C` and its eight horizontal neighbors), schedules vanilla `ChunkStatus.FEATURES` across all nine, and captures a detached snapshot on the source level's executor before releasing the tickets.

- **Vanilla schedule parity (S2):** Block states, biomes, block entities, entities, scheduled ticks, post-processing marks, and serialized structure starts match the vanilla `ChunkStatus.FEATURES` output produced under the same request schedule (outside the explicit Nether-roof and Overworld-floor bedrock seam substitutions). Features whose cross-chunk placement depends on chunk generation order (such as chorus flowers at outer End island borders) match vanilla under the same request order.
- **Initial animal spawning (N4):** Overworld chunk-generation animals are generated during snapshot extraction using `NaturalSpawner.spawnMobsForChunkGeneration` over a read-only 3×3 `SnapshotAnimalRegion` with vanilla `WorldgenRandom.setDecorationSeed` and `WorldGenRegion`-equivalent random streams, serialized into the detached `SourceColumnSnapshot`, and replayed with Y-translated coordinates into cubes. `AxisGenerator.handlesInitialPopulation()` returns `true` so Chunks3 does not double-populate.

## Atmosphere and Rules by Height

The whole world is one dimension, so Axis Mundi applies each layer's look and rules by height.

- **Look (client, by camera height):** the Nether and End layers use vanilla's own Nether and End sky, fog, clouds and lightmap. The transitions blend between them and the Overworld. Going down, the fog turns red and closes in, and the sky and stars fade out. Going up, the sky darkens to black, the stars come out, and the fog and lightmap move toward the End's; over the last 32 blocks below the End the End skybox fades in. Rain fades out within 64 blocks of leaving the Overworld layer.
- **Rules (server, by block height):**

| Rule | Nether | Lower transition | Overworld | Upper transition | End |
| --- | --- | --- | --- | --- | --- |
| Water evaporates, wet sponge dries, broken ice leaves no water | yes | no | no | no | no |
| Lava is fast and far (tick 10, drop-off 1, slope 4) | yes | no | no | no | no |
| Beds | explode | work | work | work | explode |
| Respawn anchors | work | explode | explode | explode | explode |
| Void damage | below Y -464 only | no | no | no | no |
| Rain, snow, lightning | no | no | yes | no | no |
| Piglins and hoglins zombify | no | yes | yes | yes | yes |
| Monster spawn light | Nether rule (block light allowed, light 7 or less) | Overworld rule | Overworld rule | Overworld rule | Overworld rule |
| Phantoms (still need night and open sky) | no | no | yes | yes | no |

Compass and clock behaviour by layer and per-layer music are not in this beta. Shader packs that draw their own sky pick it by dimension, so with Iris they show one sky for the whole world.

## Known Incompatibilities

- **Earth Platform (`0.1.0-alpha.76` and earlier bundled-engine builds, N10):** Co-installing `earthplatform` (`0.1.0-alpha.76`) alongside `chunks3` (`0.1.0-beta.1`) and `axismundi` boots on both NeoForge and Fabric, but `earthplatform` currently ships its own pre-extraction copy of the cubic engine (`io.earthplatform.minecraft.cubic.mixin.*`). Two `@Redirect` mixins collide directly with `chunks3` (`CubicSpawnInfoWireMixin` on `CommonPlayerSpawnInfo.write` during player login/respawn, and `CubicPredictionMixin` on `BlockStatePredictionHandler.endPredictionsUpTo` on the client), and `CubicBlockPosWireMixin` duplicates the `FriendlyByteBuf` block-position wire hook. Do not install `axismundi` / `chunks3` together with bundled-engine builds of Earth Platform until Earth Platform migrates onto standalone `chunks3`.

## Building

```sh
./gradlew :axismundi:build
```
