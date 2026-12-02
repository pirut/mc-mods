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

Terrain and structures are full-scale vanilla for your seed, and `/locate` works across all three layers. The Nether's roof and the Overworld's floor are replaced by the transition bands, so you can dig or fly from one layer to the next. Nothing in them is unbreakable.

- **Lower transition (Y -272 to -65):** netherrack and blackstone give way to basalt, magma and sealed lava pockets, then to tuff and deepslate. Natural vents lined with climbable twisting vines run through it, so you can climb back up.
- **Upper transition (Y 320 to 639):** floating end-stone and obsidian islets, sparse near Y 336 and denser the higher you go.
- **Far terrain:** the distant-terrain view shows Overworld terrain, and floating End islands from the End layer.

## Atmosphere and rules by height

The whole world is one dimension, so Axis Mundi applies each layer's look and rules by height.

- **Look (client, by camera height):** the Nether and End layers use vanilla's own Nether and End sky, fog, clouds and light. The transitions blend between them and the Overworld. Going down, the fog turns red and closes in, and the sky and stars fade out. Going up, the sky darkens to black, the stars come out, and the fog and light move toward the End's. Over the last 32 blocks below the End, the End skybox fades in. Rain fades out within 64 blocks of leaving the Overworld layer.
- **Rules (server, by block height):**

| Rule | Nether | Lower transition | Overworld | Upper transition | End |
| --- | --- | --- | --- | --- | --- |
| Water evaporates, wet sponge dries, broken ice leaves no water | yes | no | no | no | no |
| Lava is fast and far | yes | no | no | no | no |
| Beds | explode | work | work | work | explode |
| Respawn anchors | work | explode | explode | explode | explode |
| Void damage | below Y -464 only | no | no | no | no |
| Rain, snow, lightning | no | no | yes | no | no |
| Piglins and hoglins zombify | no | yes | yes | yes | yes |
| Monster spawn light | Nether rule | Overworld rule | Overworld rule | Overworld rule | Overworld rule |
| Phantoms (still need night and open sky) | no | no | yes | yes | no |

Compass and clock behaviour by layer and per-layer music are not in this beta. Shader packs that draw their own sky pick it by dimension, so with Iris they show one sky for the whole world.

## How to start

- **Singleplayer:** on the Create World screen, set the world type to **Axis Mundi**.
- **Server:** in `server.properties`, set `level-type=axismundi\:axis_mundi` before the first start. The world type cannot be switched on an existing world. Commands typed in the server console (or sent over RCON) run in `minecraft:overworld`, which in an Axis Mundi world is a hidden source level. Prefix them with `execute in axismundi:world run`, for example `execute in axismundi:world run locate structure minecraft:fortress`. Commands run by a player already run in the right world.
- **Force-loading:** `/forceload` keeps the cubes around the height it was run from, and each chunk keeps up to four such heights. To keep a farm loaded in the Nether or End layer, run it while standing there, or with `execute positioned <x> <y> <z> run forceload add <x> <z>`.

The world type has no tooltip on the picker (Minecraft 1.21.1 only shows one for Amplified). In short: the Nether below, the End above, one world, every layer full-scale.

Install [Chunks3](../chunks3) `0.1.0-beta.4` or newer next to Axis Mundi. On Fabric, you also need Fabric API.

## How portals work

- A Nether portal lit in the Overworld searches for an exit near the same X and Z in the Nether. The linked exit brings you back.
- The End portal launches you up to the End, which starts at Y 640.
- The dragon fight happens in the End layer of the same world.

There are no separate dimensions to travel to, so portals become shafts within the one world.

- **Nether portals** use the same X and Z as their target in the opposite band. Existing frames link both ways. New exits use vanilla’s 16-block site search, checking solid footing and side clearance before falling back to a carved obsidian platform. Stored links bring you back to the entry frame. On Fabric with Immersive Portals 6.0.6, lighting a frame prepares a see-through shaft in the same world. Frames in the transition bands and End band cannot be lit.
- **End portals** below the End band lead to the End platform at `(100, 689, 0)`: obsidian at 688, with your feet at 689 facing west. This is vanilla's own placement, raised 640 blocks.
- **The exit fountain** (any End portal in the End band) plays the real credits the first time. Then, and on every later trip, you respawn at your bed or anchor, else at the world spawn in the Overworld band.
- **End gateways** work only in the End band. Return gateways lead to `(100, 690, 0)`. A gateway without an exit runs vanilla's search for the outer islands, using End-band terrain only.

Before a trip, every cube the portal will read or write is loaded through a Chunks3 lease, so the server thread never waits on generation. On a cold first trip you may stay in the portal for a moment until the cubes are ready.

## Advancements

Axis Mundi adds a tab with four advancements: **Axis Mundi** (root), **Through the Floor** (reach Y -273 or lower, the top of the Nether), **Above the Clouds** (reach Y 320 or higher) and **Dragon Overhead** (kill the Ender Dragon). They are plain datapack JSON with vanilla triggers and only count inside an Axis Mundi world.

## Compatibility

- Minecraft 1.21.1, NeoForge and Fabric. Requires Chunks3 `0.1.0-beta.4` or newer.
- **Earth Platform (`0.1.0-alpha.76` and earlier bundled-engine builds):** these builds boot alongside `chunks3` and `axismundi`, but they ship their own pre-extraction copy of the cubic engine (`io.earthplatform.minecraft.cubic.mixin.*`). Two `@Redirect` mixins collide directly with Chunks3 (`CubicSpawnInfoWireMixin` on `CommonPlayerSpawnInfo.write` during player login and respawn, and `CubicPredictionMixin` on `BlockStatePredictionHandler.endPredictionsUpTo` on the client), and `CubicBlockPosWireMixin` duplicates the block-position wire hook. Do not install Axis Mundi and Chunks3 together with those builds until Earth Platform moves onto standalone Chunks3.

## Known limits

- Vanilla `minecraft:overworld`, `minecraft:the_nether` and `minecraft:the_end` stay in the world as hidden source levels that Axis Mundi reads terrain from. They are never loaded as playable levels.
- Features whose placement depends on chunk generation order (such as chorus flowers at the outer End island borders) match vanilla only when chunks are requested in the same order.
- The Nether's roof and the Overworld's floor are not vanilla. The transition bands replace them.
- The advancement tab is English only for now.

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

### Windows release packs

Download the `axis-release-packs` artifact from the **Axis Mundi Windows packs** workflow and unzip it. In Prism Launcher, choose **Add Instance → Import** and select the `.mrpack` you want. Use Java 21 and select **Axis Mundi** as the world type. The Fabric packs download their pinned Fabric API and optional Immersive Portals jar during import.

For the Pirut Pack maps, HUD, inventory and performance mods, import `Axis-Mundi-Pirut-QOL-<sha>.mrpack`. This variant installs pinned release jars for Axis Mundi and Chunks3, alongside the QOL mods on NeoForge 21.1.267. Shader and resource packs can be added separately.

The workflow builds release jars and standalone test drivers separately, then runs the installed clients on Windows with Mesa llvmpipe. It exercises Prism's ForgeWrapper entry point and installer processors for NeoForge. The two diagnostic instances use the original hand-built archive and an empty mods folder, respectively. Their artifacts contain the launch arguments, console, and NeoForge discovery logs. The release tests also save a pause-menu screenshot and require the player to walk clear of a generated portal exit.

**If Prism reports Minecraft as `[MISSING]` followed by a `LoadingOverlay` error:** close the game. In Prism's launcher data folder, rename `libraries/net/neoforged/neoforge/21.1.259/neoforge-21.1.259-client.jar` to `neoforge-21.1.259-client.jar.damaged`, then launch the same instance again. ForgeWrapper rebuilds the missing processor output. This repair leaves the instance and saves in place.

The Windows test reproduces that error pair with the original pack by truncating the generated jar. ForgeWrapper's processor cache reports a hit even for the damaged file. With a clean cache, both the original pack and an empty NeoForge instance register Minecraft through the production client locator. The patched jar is discovered from the libraries directory and can be absent from the launcher's printed JVM classpath on a successful launch.
