# Chunks3

Cubic chunks for Minecraft 1.21.1, on NeoForge and Fabric. A dimension's blocks live in 16-block cubes from
Y -16,384 to 16,383 (32,768 blocks of height), with vanilla gameplay working on top (mining, building, light, mobs,
redstone, structures, portals) and a distant terrain renderer that draws to the horizon.

## The Cubic world type

Make a world, press **World Type** on the World tab until it says **Cubic**, and create it. The overworld is then
cubic: vanilla's terrain, sea level and biomes at vanilla's heights, from the world's seed, but with no floor at
Y -64. The rock, caves and ores go on down for thousands of blocks to a bedrock floor at Y -4,096. Vanilla's lava
still fills the caves from Y -54 to -64, a few blocks of rock seal it from below, the caves under that are open,
and lava lakes lie just above the bedrock. The Nether and the End are vanilla's. The far terrain draws the land
out to the horizon (about 94 km at the default detail).

- The ground's shape and the biomes are vanilla's for the seed. The cover (grass, sand, snow, trees, plants),
  the caves and the ores are Chunks3's own, made to look vanilla, so a Cubic world is not block for block the
  vanilla world of the same seed. Vanilla structures generate through the engine as in other cubic dimensions (none with Generate Structures
  off).
- `-Dchunks3.cubic.bedrockY=<y>` moves the bedrock floor (default -4096) for new ground; set it before making a
  world and keep it, since ground made with another value will not match.
- A Cubic world opened without Chunks3 is an empty world: its blocks live in Chunks3's cube files.
- The world type only adopts dimensions no mod registered. A mod's own cubic dimension (`Cubic.register`) works
  the same in a Cubic world as in any other.

## Settings

Mods > Chunks3 > Config (NeoForge), Mod Menu's config button (Fabric, with Mod Menu installed), or the Chunks3
page in Sodium's Video Settings: the far terrain's distance (37 to 397 km, default 94 km) and sharpness, which
apply at once while playing, a frame rate to hold, and the engine's switches. In a cubic world the distance and
sharpness are on the pause menu too. Zoomed in (a spyglass, a zoom mod, a narrow field of view), the far terrain
where you look sharpens down to single blocks. The settings are kept in `config/chunks3-client.properties`.

## Using it from another mod

It is the engine of [Earth Platform](https://github.com/pirut/earth-platform), split out so other mods can build
on it. It is early: the API below can still change between beta versions.

1. Depend on it: the `chunks3` jar for your loader on your build's classpath, and a dependency on `chunks3` in
   your `neoforge.mods.toml` or `fabric.mod.json` (or bundle it jar-in-jar).
2. Add a dimension whose dimension type is a 16-block "carrier": `min_y` 0, `height` 16, `logical_height` 16.
   Vanilla chunks still exist there, empty; the blocks live in cubes.
3. Register it once, from your mod's constructor or initializer, on both client and server:

```java
Cubic.register(MY_LEVEL, (level, folder) -> new MyGenerator(level.getSeed()));
```

The [`example/`](example) mod does exactly this in one class, with the library's Highlands test generator:
`./gradlew :chunks3:example:runClient`, make a world and type `/cubes enter`. The example is NeoForge only and is
never released.

A generator implements `io.github.pirut.chunks3.gen.CubeGenerator`. The required part is small: `id`, `generate`
(one 16³ cube), `surfaceY`, `farColumn` (the distant terrain at a level of detail) and `seaLevel`. Everything
else (structures, biome lookup, data prefetching, landing spots, the far renderer's map scale) has a default.
A generator whose data is slow to come throws `CubePending` rather than block a worker, and fetches ahead in
`prepareAround`.
`gen.SurfaceGenerator` and `gen.HighlandsGenerator` show a complete heightmap world with caves, ores, trees and
vanilla structures; `gen.OverworldGenerator` (the Cubic world type's) reads vanilla's own terrain noise and biomes.

The rest of the API:

| Call | What it does |
| --- | --- |
| `Cubic.register(key, generators)` | Makes a dimension cubic. The first one registered is the "home" that vanilla's Nether and End portals lead back to (a Cubic world's overworld when none is) |
| `Cubic.CUBIC_TYPE`, `Cubic.adopt(...)` | Any dimension of type `chunks3:cubic` that no mod registered is cubic, made by `gen.OverworldGenerator`, for as long as its world is played. A registered dimension is never adopted or dropped, and keeps its options |
| `CubicDimension.cloudHeight(...)` | Where shader packs' clouds float in that dimension |
| `Cubic.addTransit(test)` | Entities passing far above the terrain (a glider on a jet stream, a fast boat) get no generated cubes loaded around them; above `Cubic.CLEAR_SKY` they still get what players built |
| `Cubic.onArrival(listener)` | Told when a player sent with `CubicEvents.arriveWhenReady` has landed |
| `CubicLevel.of(level)` | The level's `CubeWorld` (null for vanilla levels): read and write blocks and light; on the server a `ServerCubeWorld`, with `loadAround` to make the cubes about a spot now |
| `CubicEvents.arriveWhenReady(...)` | Moves a player to a column once its cubes are made, landing on the ground |
| `CubicDimension.skylight(...)`, `spawnBands(...)` | For a world stacked from bands: skylight only within a band of heights, and natural spawning sampled per band |
| `CubeWorld.heightTop(type, x, z, minY, maxY)` | A heightmap query within one band |
| `ServerCubeWorld.lease(...)` | Readies cubes on the workers and holds them loaded until released (`CubeLease`) |
| `CubeGenerator.generate(..., CubeExtras)` | Scheduled ticks and post-processing a fresh cube owes the world, applied once; `DUMMY` block entities |
| `ServerCubeWorld.serverExecutor()` | Server-thread work a generator may wait on, run even while `loadNow` waits |
| `gen.CubePending` | Thrown from `generate` with a future when the cube's data is on its way: the cube is parked off the workers and made again once the future completes, with no failure, log or fixed wait |
| `ServerCubeWorld.generateFresh(keys)` | Cubes as the generator makes them unvisited, neither loaded nor saved (WorldEdit's `//regen` uses it), waiting out pending data |
| `CubeGenerator.prepareAround(PlayerMotion)` | Called on the server thread every `prepareAroundTicks()` ticks for each player, with their cube, velocity, look and the reach cubes are made in, so data can be fetched ahead of them in 3D. Must not block; costs nothing when left out |
| `CubeGenerator.generationMark()` | Advance the calling thread's counter whenever generation uses a stand-in for missing data, including on cache hits. The cube stays playable and is remade after unload unless edited. `SurfaceGenerator` uses its existing `lackMark()` |
| `CubeGenerator.missingData(...)` | Failures it claims are retried sooner (5 s doubling to 60 s) than other failures (30 s to 5 min) |
| `CubeGenerator.askAgain(...)` | Failures it claims only ask to be asked again in a moment (data on its way, with no future to give): `loadNow` then tries up to 20 times within a second, running the server's tasks in between, rather than give no cube. The worlds of a server share that second. They count as `missingData` too |
| `portal.CubicPortals`, `portal.PortalIndex` | The cubic world's portal blocks, frames and reciprocal frame links |
| `util.DataWaits` | A generator that downloads its data marks the waits, so the far workers start other columns meanwhile |
| `/cubes enter`, `leave`, `where`, `status`, `light`, `find`, `locate`, `structures` | Debug commands |

## Compatibility

Sodium and Iris, with shader packs that support Voxy-style far terrain (Photon is the one it is tested with, but
any Voxy-compatible pack should work), and packs with Distant Horizons support or neither, drawn through the pack's
own programs. Lithium: Chunks3 turns off the Lithium features that read chunk sections directly. FerriteCore. Many
content mods: Create (machines, contraptions and schematics at any height, elevators whose floors are thousands of blocks apart, Flywheel's moving parts), Mekanism, AE2,
Waystones, Xaero's maps, JourneyMap, vanilla filled maps, Chunky, Cobblemon, Twilight Forest, the Aether, Sable
(ships far from the origin), CC: Tweaked, WorldEdit (NeoForge), Axiom (Fabric, and NeoForge through Sinytra
Connector), ProtoManly's Weather, Cold Sweat, Homeostatic, Tough as Nails, Ragdollified, Bloody Bits, Wakes, Superb Warfare,
Immersive Vehicles and Grassier Grass (NeoForge and Fabric); ores and trees other mods add to biomes, and biome mods' blocks. `/forceload`, portal tickets and
chunk-loader mods keep their cubes loaded (`chunkLoaderCubeLimit` in `config/chunks3-server.properties`). Distant
Horizons is paused in cubic dimensions, since Chunks3 draws its own distant terrain. On Fabric most mod-compat
mixins are skipped for now, as in Earth Platform.

Not compatible: Earth Platform (below 0.2.0), which carries its own copy of this engine; remove one of the two.
Also C2Chunk, another cubic-chunks engine. It overrides the world's height and the dimension types
Chunks3 builds on, so the game refuses to start with both installed (an "incompatible" dependency on NeoForge,
"breaks" on Fabric).

Developer flags are `-Dchunks3.*` system properties (for example `-Dchunks3.far.fade=false`), listed in
[`FLAGS.md`](FLAGS.md): Earth Platform's engine flags, renamed from `earthplatform.*`. The local performance log is
`chunks3/perf/latest.jsonl` in the game folder.

## Building

Java 21. From the repo root:

```sh
./gradlew :chunks3:build                      # both loaders' jars, and the engine tests
./gradlew :chunks3:example:runClient          # a dev game with the example dimension
```

The far renderer compiles against Iris, which Gradle fetches from Modrinth's Maven (the tested build's version
ids are in `gradle.properties`). It is never bundled. The engine's tests live in `common/src/test` and run in the
NeoForge project as NeoForge unit tests, so the mixins they check are applied.

## Following Earth Platform

Chunks3 is the home of the cubic engine. Any change to the cubic engine that Earth Platform needs (cube storage,
generation pipeline, far terrain/LOD renderer, lighting, networking, engine mixins, engine flags and settings) is
made in Chunks3 first, in a Chunks3 PR. Earth Platform then takes the same change in its own copy of the engine
(until it depends on Chunks3), and its PR links the Chunks3 PR. Earth Platform must never have an engine feature
that Chunks3 lacks. Earth-only work (Earth data and terrain look, jet stream, Earth travel, Earth's own compat)
stays in Earth.

If an engine change somehow lands in Earth first, port it to Chunks3 in the same session — the port tool is only
the catch-up path.
`tools/port_from_earth.py` turns the engine part of an Earth commit range into a patch here (renamed, Earth-only
files left out) and applies it; hunks that no longer fit are left in `.rej` files. 0.1.0-alpha.1 was made from
Earth Platform build 69 (`59fdd45`); the engine now follows Earth up to build 87 (`9960621f`, which also has build
88's Create fixes), so the next port starts there. [`MIGRATING-EARTH.md`](MIGRATING-EARTH.md) lists what Earth needs to do to
switch over.

## License

LGPL-3.0-only (see the repo's `COPYING` and `COPYING.LESSER`). Mods of any license may depend on Chunks3; changes
to Chunks3 itself stay under the LGPL. The far terrain renderer is built on ideas from Voxy (Cortex) and Distant
Horizons (James Seibel and contributors) and contains no code from either.
