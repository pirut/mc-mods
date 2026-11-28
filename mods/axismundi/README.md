<!-- The header lives in the branding kit (branding/export/repo/), which lands with the kit's own PR. -->
![Axis Mundi: The Nether below. The End above. One world.](branding/export/repo/readme-header.png)

# Axis Mundi

**The Nether below. The End above. One world.**

*Dig to the Nether. Climb to the End.*

Axis Mundi stacks the real Nether, Overworld and End into one world. Dig down through the deepslate and you reach the Nether. Climb high enough and the sky darkens into the End. Each layer uses the real vanilla generator at full vanilla scale, on cubic chunks from [Chunks3](../chunks3). Minecraft 1.21.1, NeoForge and Fabric.

## The layers

| Band | World Y |
| --- | --- |
| Nether (vanilla 0..127) | -400 to -273 |
| Lower transition (Nether rock into deepslate) | -272 to -65 |
| Overworld (vanilla -64..319) | -64 to 319 |
| Upper transition (darkening sky, end-stone islets) | 320 to 639 |
| End (vanilla 0..255) | 640 to 895 |
| End portal platform | 689 |

Terrain and structures are full-scale vanilla for your seed. The Nether's roof and the Overworld's floor are replaced by the transition bands, so you can dig or fly from one layer to the next.

## How to start

- **Singleplayer:** on the Create World screen, set the world type to **Axis Mundi**.
- **Server:** in `server.properties`, set `level-type=axismundi\:axis_mundi` before the first start. The world type cannot be switched on an existing world.

The world type has no tooltip on the picker (Minecraft 1.21.1 only shows one for Amplified). In short: the Nether below, the End above, one world, every layer full-scale.

Install [Chunks3](../chunks3) `0.1.0-beta.1` or newer next to Axis Mundi. On Fabric, you also need Fabric API.

## How portals work

<!-- [verify] Check each portal line against the shipped jar and cut it if the behaviour changed. -->

- A Nether portal lit in the Overworld takes you straight down to the same X and Z in the Nether, and back. **[verify]**
- The End portal launches you up to the End, which starts at Y 640. **[verify]**
- The dragon fight happens in the End layer of the same world. **[verify]**

## Advancements

Axis Mundi adds a tab with four advancements: **Axis Mundi** (root), **Through the Floor** (reach Y -273 or lower, the top of the Nether), **Above the Clouds** (reach Y 320 or higher) and **Dragon Overhead** (kill the Ender Dragon). They are plain datapack JSON with vanilla triggers and only count inside an Axis Mundi world.

## Compatibility

- Minecraft 1.21.1, NeoForge and Fabric. Requires Chunks3 `0.1.0-beta.1` or newer.
- **Earth Platform (`0.1.0-alpha.76` and earlier bundled-engine builds):** these builds boot alongside `chunks3` and `axismundi`, but they ship their own pre-extraction copy of the cubic engine (`io.earthplatform.minecraft.cubic.mixin.*`). Two `@Redirect` mixins collide directly with Chunks3 (`CubicSpawnInfoWireMixin` on `CommonPlayerSpawnInfo.write` during player login and respawn, and `CubicPredictionMixin` on `BlockStatePredictionHandler.endPredictionsUpTo` on the client), and `CubicBlockPosWireMixin` duplicates the block-position wire hook. Do not install Axis Mundi and Chunks3 together with those builds until Earth Platform moves onto standalone Chunks3.

## Known limits

- Vanilla `minecraft:overworld`, `minecraft:the_nether` and `minecraft:the_end` stay in the world as hidden source levels that Axis Mundi reads terrain from. They are never loaded as playable levels.
- Features whose placement depends on chunk generation order (such as chorus flowers at the outer End island borders) match vanilla only when chunks are requested in the same order.
- The Nether's roof and the Overworld's floor are not vanilla. The transition bands replace them.
- The advancement tab is English only for now.
- Portal and dragon behaviour is marked **[verify]** above until it is checked against the released jar.

## Generation parity

For each requested chunk column, Axis Mundi holds nine raw level-34 chunk tickets (the column and its eight horizontal neighbours), schedules vanilla `ChunkStatus.FEATURES` across all nine, and captures a detached snapshot on the source level's executor before releasing the tickets.

- **Vanilla schedule parity:** block states, biomes, block entities, entities, scheduled ticks, post-processing marks and serialized structure starts match the vanilla `FEATURES` output produced under the same request schedule, outside the explicit Nether-roof and Overworld-floor bedrock seam substitutions.
- **Initial animal spawning:** Overworld chunk-generation animals are generated during snapshot extraction with vanilla's `NaturalSpawner.spawnMobsForChunkGeneration` over a read-only 3×3 region and vanilla random streams. They are stored in the detached snapshot and replayed into cubes with Y-translated coordinates. Chunks3 does not populate them a second time.

## Building

```sh
./gradlew :axismundi:build
```

## Credits

- Axis Mundi by JR Bussard.
- Built on Chunks3, a cubic-chunks engine (in this repo).
- Fonts in the brand kit: Jersey 15 (Sarah Cadigan-Fried), Inter (Rasmus Andersson) and JetBrains Mono (JetBrains), all under the SIL Open Font License 1.1.
- Brand kit: hand-written SVG, pixel maps and scripted renders. The code, the kit scripts and the copy were written with AI coding agents.

Licensed under LGPL-3.0-only. See the repo's `COPYING` and `COPYING.LESSER`.
