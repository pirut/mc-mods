# Changelog

## 0.1.0-beta.1

An opt-in API for worlds stacked from several bands (Axis Mundi's Nether, Overworld and End in one dimension). A
dimension that doesn't use it behaves as before.

- Sky ceilings: `CubicDimension.skylight(SkylightPolicy)` bounds skylight to a band of heights, in the server's
  gameplay light, the client's meshes and the plain brightness fallback alike; blocks above the ceiling never count
  as a column's sky top. Block light is unchanged.
- `CubeWorld.heightTop(type, x, z, minY, maxY)`: a heightmap query bounded to one band.
- `CubicDimension.spawnBands(...)`: natural spawning samples round a player picked by band and nearest in 3D, inside
  that player's band; a band without skylight doesn't need or use the sky top.
- Cube leases: `ServerCubeWorld.lease(...)` requests cubes from the workers, completes a future once they are
  loaded and keeps them loaded until released (released before then, the future is cancelled).
- Generator extras: `CubeGenerator.generate(..., CubeExtras)` hands over scheduled block and fluid ticks and
  post-processing marks. They are saved with the cube, through `pregenerate`, unloads and reloads, until it is
  first ready (its 26 neighbors loaded, its carrier chunk ticking); then, once, post-processing runs and the ticks
  are scheduled through the level's own tick lists.
  Block entity tags with the id `DUMMY` are made through the block's own entity factory.
  `CubeGenerator.handlesInitialPopulation()` skips the engine's extra first-animals pass.
- `loadNow` on the server thread makes the cube on its own thread and runs the server's task queue (with every
  level's chunk source, polled explicitly) while it waits, so a generator may wait on server-thread work; it never waits for a worker
  pool slot. Once the server is asked to stop, nothing new is generated and the wait ends; when its stop event
  comes, before the levels save, `serverExecutor()` stops taking tasks, waiting leases fail and
  `CubeGenerator.serverStopping()` is called.
- `PortalIndex` (public, replacing the package-private portal registry) with reciprocal frame links keyed by full
  frame anchors, and `CubicPortals.frame`, `anchor`, `linkedFrame`, `aligned`, `exitPoint` and `exit` for exits
  that keep an entity's X and Z.

## 0.1.0-alpha.1

The first release: Earth Platform's cubic engine (as of Earth Platform build 69) as its own library mod, for
NeoForge and Fabric on Minecraft 1.21.1.

- Cubic dimensions from Y -16,384 to 16,383, registered by other mods with `Cubic.register`.
- Vanilla play in cubes: mining, building, light, mobs, pathfinding, redstone, pistons, structures, portals.
- The distant terrain renderer, with Sodium and Iris shader pack support.
- The mod compatibility layer (Create, Mekanism, AE2, Waystones, maps, Chunky, CC: Tweaked, WorldEdit, Axiom
  and more) and Lithium settings.
- An example mod with one cubic dimension, kept in the repo and never released.
