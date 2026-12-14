# Changelog

## 0.1.0-beta.17

- **Terrain can be made again without holding the server.** `ServerCubeWorld.beginRemake(keys)` starts making
  stale cubes again on the engine's threads and returns at once; `finishRemake` puts them in when
  `Remake.ready()` says so. `remakeStale` still waits, for callers that want it done on the spot.
- **The server no longer waits in line to ask whether a block shuts out the sky.** `CubeWorld.blocksSky` keeps
  its answer for each block state. For states Minecraft keeps none for, every asking went through one locked
  cache, and with many workers busy the server thread stood there for seconds.
- **A zone of its own terrain in a Cubic world, for mods.** `Cubic.worldTypeZone(generators)` gives a Cubic
  world's overworld a far-off zone made by a mod's own generator, while the rest stays the Cubic world type's. The
  zone's generator is handed the main one, so it can build from the main world's terrain. `gen.ZonedGenerator` is
  the generator that splits a world this way. Microcosm keeps its small world there.
- **The world says where the zone goes.** The zone lies where the world's own generator leaves room:
  `CubeGenerator.zoneArea()`, a `gen.ZoneArea`, by default the bands from block Z 16,777,216 out to the world's
  edge, north and south, at every X. A world that reaches further from Z 0 than that declares bands past its own
  edge with `ZoneArea.beyond(reach)` (a Web Mercator Earth at one metre a block reaches Z 20,037,508 both ways), so
  a mod's zone never lies on the world's own ground. A dimension a mod registers itself carries the zone when it is
  registered with `Cubic.zoned(generators)`.
- **A quiet wait, for mods.** `client.CubicClient.quiet` lets a mod say when the "Loading terrain" line is not to
  be shown to a player waiting for the cubes round them (they are held in place all the same). Microcosm covers the
  moment a shrunken player is put into the small world with the last picture of the view they had.
- **The cube mesher, for mods.** `client.CubeMeshes.build` lights and meshes one cube of blocks a mod keeps for
  itself, exactly as the world's own cubes are lit and meshed, and hands back the meshes measured from the cube's
  corner, to be drawn wherever and at whatever size the mod likes. Microcosm draws the small world near a small
  player with it: real cubes of real blocks, 128 times smaller.
- **Blocks left undrawn, for mods.** `client.CubeMeshes.hide` leaves a set of the world's blocks out of its meshes
  (they stay in the world, only unseen) for a mod that draws something of its own in their place. Microcosm hides
  the flat giant grass and flowers beside a small player, where it grows towering ones of small blocks instead.
- **Terrain that follows what it is made from, for mods.** A generator can give each cube a `revision`. A cube saved
  untouched under one revision is generated again when it is next loaded under another, and
  `ServerCubeWorld.remakeStale` remakes loaded ones in place. Cubes players changed are never remade. Microcosm uses
  it so the small world follows blocks placed and broken in the normal one. `ServerCubeWorld.terrainChanged`
  is for a change that lies above or below every loaded cube: the columns' sky tops are read from the generator
  again (`retop`), so the sky light under it follows, and the far terrain over them is made again.
- **Light let in from elsewhere, for mods.** `Cubic.ambientLight` lets a mod say how bright the air of a place is
  besides what the sky over it and the lamps in it make it (`AmbientLight`): the light is seeded into the cube light
  on the server and in the client's meshes alike, falls straight down through clear air as the sky's does, and
  spreads from there as any light. `ServerCubeWorld.relight` and `client.CubeMeshes.relight` light a cube again
  when what is let in changes (the cube goes to the head of the server's line, and `ServerCubeWorld.lightFirst`
  moves a cube waiting for its light there without making any light out of date). Microcosm lights the small world under an overhang or by a torch of the normal world
  with it: a block there is 128 blocks across, far more than the 15 blocks light travels.

## 0.1.0-beta.16

- Chunks3: zero depth lines at any altitude and shallow water LOD fixes (#205)

## 0.1.0-beta.15

- Chunks3 0.1.0-beta.15: L0 near LODs, view-ray occluded zoom, high-alt water fix, and GPU/streaming turbo (#203)

## 0.1.0-beta.14

- **Seamless full-frustum progressive zoom (no visible circle):** Widened `FarZoom` cone (`FOCUS=0.55`, `FOCUS_WEIGHT=3.0`, `SHARPER=2.5`) so zoomed views stream uniform Level-0 1-block regular blocks across the entire viewport; disabled the mismatched 24-bit `depthtex0` `ZoomPatch` cutout under Iris/Photon by default and gated plain-mode `ZoomPatch` (`RADIUS=96`) to full-viewport coverage + center readiness so a circular boundary never appears inside the screen.
- **LOD consistency & NVIDIA GL 4.6 fix:** Fixed `earth_faceShare()` / `earth_slopeDepth()` voxel-vs-block derivative collapse under `EARTH_BLOCK_TEXTURES`, removed the `prepassReady()` vs `compiledTexArray` shader-variant race, guarded 14-bit `FarLooks` palette overflow, smoothed L4↔L5 AO, and made `LocalPipe` pending far keys visible to `FarRenderer` to eliminate duplicate request floods.
- **Fixed singleplayer `LocalPipe` dimension-entry & respawn cube stranding:** Added monotonic `cubeEpoch` synchronization between `LocalPipe` and `ServerCubeWorld` so near cubes pushed during shader compilation before `ClientCubeWorld.reset()` are immediately re-streamed instead of stranding the player with `"Loading terrain at Y ..."`.
- **Photon / GL FPS & throughput improvements:** Switched `FarLod` shadow FBOs from `GL_RGBA16F` to `GL_RGBA8`, removed `macroDetail` / `cliffStrata` / `EARTH_CROWNS` noise from Photon's Voxy shader path, cached `FarLod` & `FarHiddenCull` uniform locations and FBOs, added `FarGpu.Kept.replay()` to avoid GPU buffer copy on resize, and restored full `FarWorkers` concurrency (`FarServer` no longer halves workers).
- **Java 21 G1GC & Windows stability hardening:** Ignored Java 21 `G1 Concurrent GC` notifications in `MemoryPressure` (preventing false 30 s cache sheds), inherited heavy-slot permits across child virtual threads, added Windows AV file-lock retry (`SafeFiles.replace`), bounded & coalesced `FarStore.writeQueue` and `epochs`, made `ZoomServer.Session.closed` `volatile`, isolated `FarServer` session skips, and handled Windows CRLF in `PhotonCompat`.

## 0.1.0-beta.13

- **6.9x faster terrain generation & 2x+ faster live horizon fill:** Fixed live NeoForge `HOLDER_HELPER_CODEC` wrapping so `CompiledOverworld` activates in real worlds, added O(1) 5D `CompiledBiomes` (100% vanilla parity), branchless pre-baked `FastOctave`, band-limited noise, zero-copy singleplayer `LocalPipe`, async `FarDecodeQueue`, zero-alloc primitive far meshing, lock-free `FarStore`, and Apple Silicon P-core scheduling (`0.308 ms/col` mean in `CubeGenBench`; cold 360° horizon settle in ~11–12 s at ~4,500 cols/s).
- **True-block zoom overhaul:** Zero-copy `ZoomLocalPipe`, single-flight `ZoomSource` halo/column deduplication, 4096-entry cache, up to 8 workers, 400 km ray reach with binary ridge refinement, `64x64` `GL_RG16I` `ZoomMask` cutout, per-vertex curvature + Rayleigh/Mie haze + Fresnel water lightmap fix, and full Iris/Photon shader-pack drawing so zoomed distant terrain renders as real Minecraft blocks.
- **100x distant LOD visuals, 32-bit water & shaders:** 16x anisotropic sRGB-mipmapped `FarTextureArray` with default 1-block UV tiling, 2-octave macro detail, sedimentary cliff strata, two-pass grass sides, zero-VRAM 4-corner baked AO + neighbor cliff skylight + emissives, physically-based sunrise/sunset/midnight Rayleigh/Mie lighting, 32-bit depth merged distant water (Beer-Lambert absorption, scrolling waves, Schlick Fresnel reflections, GGX sun glint, 0 horizon cracks), and smooth Iris/Photon integration with `GL_RGBA16F` depth-disocclusion shadows.

## 0.1.0-beta.12

- **Far terrain is read as fast as it arrives.** Each far column taken in was still charged the time its
  unpacking took on another thread, so a tick let about 85 through. On a fast machine thousands waited to be
  read, the server ran short of requests, and far loading used three cores of fourteen. A column is now charged
  only the time it takes on the render thread.
- **Far forests show tree crowns before their trees load.** While far terrain is loading, a forest is drawn from
  voxels 64 blocks wide or more, and it wore one leaf texture stretched over many blocks, so it looked like a flat
  painted slab. Without a shader pack those leaves are now drawn block by block as tree crowns with dark gaps
  between, in the leaves' own color, so the stand-in already reads as a forest seen from above and meets the real
  trees in front of it. The same goes for far forests past where single trees are drawn.
  Loading grass, stone, sand and snow get the same care: where blocks can be told apart they show the block's
  average color, a touch lighter or darker from block to block, instead of one texture stretched over many blocks.
  `-Dchunks3.far.crowns=false` brings the old look back.
- **Far block colors blend into each other.** Far terrain is drawn from blocks 8 to 256 blocks wide, and each one
  ended in a hard square of its own color, so far grass, sand, stone and snow looked like a mosaic. Without a
  shader pack their colors now run into each other across the edges, the way biome colors blend up close; the
  blocks themselves keep their shape, and trees keep their outline. `-Dchunks3.far.gradient=false` turns it off.
- **Cubic worlds make their ground and far trees faster.** Reading how high the ground stands went through
  vanilla's terrain from the top of the world down, working out its costly 3D noise in every cell of air on the way.
  It now skips the cells that can be proven air without that noise: where the terrain without it, plus the most
  the noise can be there, is still below zero. The far terrain with trees in it, the two levels nearest the
  player, is made about 2.4 times as fast (5.7 ms instead of 14 and 12 ms instead of 30 per column on the test
  machine), and cubes about a quarter faster. The world is the same block for block.
  `-Dchunks3.gen.airBound=false` reads every cell as before.
  The far columns of 4-block voxels now also take their ground from those same height reads, where they read
  each voxel's column a second time on its own: their ground is the block the real ground has at each voxel's
  middle (most were already; nearly all the rest move by one block), their trees stand on it, and they are made a
  further 30% faster. `-Dchunks3.cubic.sharedGround=false` gives the separate reads back. With both, making the
  whole far view of a new place takes about a third less work than before.

## 0.1.0-beta.11

- **Far terrain loads up to three times as fast on a fast machine.** The game read at most 32 far columns a tick
  from the server, 640 a second, however fast the machine. Thousands then waited to be read, the server ran out
  of requests and sat idle between bursts. The limit is now 512 a tick. On a 14-core M4 Pro a Cubic world's whole
  far view filled in 28 seconds instead of 78 (measured with this and three other limits raised together;
  `-Dchunks3.far.decodeAhead=32` gives the old limit).
- **Far terrain follows your view as you turn and move.** The server used to make far terrain in the order it was
  asked for, so after a turn it first worked through what you had been looking at before. It now keeps each
  player's waiting far terrain in a schedule ordered by that player's latest view: every half second, and at once
  on a turn, the game tells the server its new order, and the next free worker takes whatever is wanted most at
  that moment. Players on a server take turns. `-Dchunks3.far.schedule=false` on the server gives the old queue,
  `-Dchunks3.far.refresh=0` on the client stops the updates. Old clients and old servers still work together.

## 0.1.0-beta.10

- **Far terrain loads outward from you.** Every detail level used to fill its own ring at the same time, so the
  middle distance often stood finished while the ground in front of you was still a flat coarse slab. Real far
  terrain is now asked for, made and meshed by how many blocks away it is, nearest first, with what you are looking
  at ahead of what is behind you. On a 14-core M4 Pro the ground under the player turned real about 5 seconds
  after arriving in both test runs, where the old order took 3 seconds in one run and 10 in the other. The quick stand-ins
  still draw the horizon first. `-Dchunks3.far.ringOrder=false` gives the old order.
- **Coarse slabs near you give way sooner.** A coarse far column is only replaced once every finer column under it
  is in, including the ones behind you. Those used to be asked for and meshed last, and the coarsest stand-in could
  stand over ground that was all there for another seven seconds. A coarse column's pieces now come together, just
  before the finer ones that replace them, and are meshed in the order they were asked for.
- **Coarse far terrain sharpens in one step.** When a coarse far column gave way, each level under it first faded
  in and only then gave way to the next, one level every half second, even with every level long since loaded:
  about three seconds from the coarsest stand-in letting go to the ground at its finest. It now fades straight to
  the finest terrain loaded under it. `-Dchunks3.far.fadeThrough=false` gives the old steps.
- **No fade while a far view is still loading.** After a travel or on joining, far terrain now appears the moment
  it is ready instead of fading in over 0.6 seconds. Once three quarters of the view is loaded, levels fade into
  each other as before, so flying on does not pop. `-Dchunks3.far.instantLoad=false` fades always.
- **What you are looking at loads first.** About a third of the far terrain is in view, and it used to share
  the server with the rest almost evenly. Far terrain behind you now counts as sixteen times as far (it was four),
  except within 512 blocks, where the ground fills in all round. `-Dchunks3.far.behind=4` gives the old weight.
- **No more strips of missing ground on open hillsides.** Cave culling leaves out the near cubes the camera cannot
  see into. Past 60 blocks it also asked that the line from a cube's middle back to the camera run through cubes
  it had reached, and on a slope that middle is often under the ground: whole strips of hillside in plain sight
  were left undrawn, with far terrain already cut away under them, so a trench showed with the far terrain's side
  across it. The line is now also tried from each corner of the cube.
- For mods that move players far (as Earth Platform's travel does): `FarServer.warmGround` makes the first real
  far columns round a landing during the wait for it, and `sendWarmed` sends them and the backdrop with the
  landing instead of waiting for the client to ask (`far.warmGround`, `far.pushBackdrop`).
- The share of far terrain "settled" in F3 and the performance log counts real terrain only. Stand-ins counted
  too, so it could read 100% over a view still drawn in stand-ins.
- **Far terrain loads about twice as fast on machines with many cores.** The client kept at most 192 far columns
  asked for at a time and the server sent at most 64 a tick, which left a fast machine's far workers idle between
  ticks. The client now keeps about a second of the server's own pace asked for (up to 4,096) and the server sends
  up to 1,024 a tick. On a 14-core M4 Pro the whole far view was loaded about 20 seconds after arriving, against 37.
- Sorting the list of missing far columns no longer looks two ranks up in a map at every comparison (about a seventh
  of the render thread while a far view filled).
- **`/cubes enter` and Nether portals into a cubic world no longer stall the server.** `/cubes enter`, which any
  player may run, searched for a landing and made the cubes there on the server thread; in a new place, with a
  generator that fetches its data, that could hold the server for many seconds. The search now runs aside and the
  player lands once the cubes are made, as `CubicEvents.arriveWhenReady` does ("Finding ground in the cubic
  world..." meanwhile). A Nether portal leading back into a cubic world also made the cubes at its exit, and read the
  ground there, on the server thread, often where nobody had been at eight times the Nether's scale. Now the player
  stays in the portal ("Loading the ground past the portal...") while they are made off the server thread, and goes
  through once they are in; one whose ground can't be had in five minutes is told to step out and try again.
  `CubicPortals.fromNether` returns an `Exit`, whose move is null while it waits.

- **Far terrain is blocks all the way out again.** In Cubic worlds far hills from 32-block voxels out were drawn as
  smooth ramps by default, which read as a flat height map next to the blocks nearer in. Smooth far ground is now
  off unless you turn it on ("Smooth far ground" in the settings, or `-Dchunks3.far.smooth=true`); a settings file
  that still says `cubic_worlds` reads as off.
- **Far blocks are lit like blocks.** Without a shader pack, far blocks keep their lit tops and shaded sides until
  a voxel is about a pixel wide. Before, from ten pixels down, a stepped hillside was lit as one slope, so far hills
  looked like a smooth surface with a texture on it. Under a shader pack nothing changes.
  `-Dchunks3.far.faceLight=false` brings the old lighting back.
- **Far forests stand up.** In Cubic worlds a forest too far to show single trees was a flat slab or sheet of
  leaves. It now stands a tree's height above the ground round it, each 8-block square by its own height, so it
  has an edge and an uneven top like the trees nearer in. Leaf textures' holes on far voxels are filled with shaded
  leaf color instead of black.
- **Ships stay precise however far they fly.** Sable's physics works in 32-bit floats, so Chunks3 keeps its scene near
  zero by subtracting an origin from every position. That origin was set by the first ship and only moved once the
  scene was empty, so a ship that flew or was teleported far from where the first one was built lost precision: at
  2,000 km out, a ship pushed sideways at a block a second did not move at all. The origin now follows what is in
  the scene: once a ship, box or contraption is more than 4,096 blocks from it, the scene moves so the origin is in
  the middle of everything again, keeping ships' speed and spin, and moving the ground under them, constraints held
  to the world, ropes and contraptions fixed in the world with it. The same ship now drifts 3.2 blocks in 3.8
  seconds, and ships resting on the ground stay where they are through the move. Ships far apart in one world share
  the middle between them. Collision sounds and particles where a ship hits the ground now play at the ship, not
  thousands of blocks away. `-Dchunks3.sable.followShips=false` turns the following off.
- **Chests and signs no longer cost a walk through every loaded cube each frame.** To draw block entities the
  renderer went through all loaded cubes every frame, about 6,400 at the default distance, to find the few holding
  a chest or a sign; on a fast machine that walk was up to a third of the render thread's time. The world now keeps a
  list of the cubes that hold a block entity and the renderer reads that.
- Four tuning flags for testing how the pipeline scales on a machine: `chunks3.cubes.threads`,
  `chunks3.cubes.meshThreads`, `chunks3.far.meshThreads` and `chunks3.far.sendPerTick`. Defaults are unchanged.

## 0.1.0-beta.9

- **Far forests stay forests.** For worlds whose far trees are worked out from the seed (Axis Mundi), only the
  closest far ring drew separate trees; past it a forest was one flat sheet of leaves at a single height, which read as
  bare green ground, and trees seemed to come and go on the way in. The same seeded trees are now drawn out to
  16-block far voxels: separate crowns, clearings and uneven tree tops, in the same places at every distance. Trees
  taller than one far voxel reach their full height.
- **Flashback replays play back.** Opening a Flashback replay of a cubic world (Axis Mundi's, for one) hung: the
  replay's own server tried to generate the world's cubes, which it cannot, thousands of times a second. A replay
  server now makes and sends no cubes; the recorded cube packets rebuild the world. Flashback's snapshots (taken when
  a recording starts and every few minutes, and played when you jump through a replay) now hold every cube, sky top
  and far terrain column the client has, so a replay shows the whole world from any point. Replays recorded before
  this version have no cubes in their snapshots: they play from the start, and jumps of under five minutes keep
  what came before. With Flashback installed, far columns keep the packet they came in for those snapshots
  (`-Dchunks3.far.replaySnapshots=false` turns that off).
- **Chunks load again when you come straight back.** Respawning far away and returning at once (a teleport back to
  where you died, say) could leave the chunks round you unloaded for minutes while the cubes were there: blocks
  answered "That position is not loaded" and nothing ticked. Vanilla's player chunk tickets judged the return against
  a copy of the chunk's state that the busy worker pool had not brought up to date yet, so no ticket was asked for and
  the old one was then removed. It is now judged against what the server thread last did.

## 0.1.0-beta.8

- **Far terrain looks right while it loads.** A coarse far voxel's texture spans half the voxel, so far away each
  voxel reads as one block. Seen close, where coarse levels stand in until the finer ones arrive, that drew walls of
  smeared giant pixels, black panels and leaf checkerboards. The texture now repeats twice as often for each doubling
  of its size on screen, down to one block, with or without a shader pack (`chunks3.far.closeTextures`).
- **Sun-lit far hills and haze.** Without a shader pack, far ground too small on screen to show its blocks' faces is
  lit by the sun (or, fainter, the moon) across its slope, hazes toward the horizon's color with distance (far water hazes with it), and its
  textures fade to their average color where a repeat shrinks under a pixel, which calms the horizon. Setting
  "Sun-lit far hills and haze" (`chunks3.far.relief`).
- **Curved horizon from high up, on by default.** From 1,500 blocks above the ground far terrain drops away as on a
  planet (`chunks3.far.curvature`, now a setting; never under a shader pack). The haze from high up
  (`chunks3.far.atmosphere`) is a setting too and stays off by default: it washed the planet view out.
- **Sharper by default.** Far terrain sharpness defaults to Balanced instead of Fast. A saved choice is kept.

## 0.1.0-beta.7

- **One biome search, not two.** A generator's own biome search (`/locate biome`) now runs before the generic spiral
  instead of never running.
- **Issue fixes from Earth Platform's build 89.** A tree another mod builds with a null root placer no longer fails
  the cube (it left a square hole); each hook into another mod is checked against the installed mod and left out with
  one log line when it no longer fits (`MixinTargetCheck`); ProtoManly's Weather storms no longer stop the game;
  Twilight Forest 4.8 portals light again; HBM Nuclear Tech nuclear blasts carve their crater in a cubic world;
  Xaero's maps draw on Fabric; the game starts with Embeddium installed; with Sable, the sea is not drawn inside a
  sealed hull; a chunk loader that still would not fit no longer lets go of lapsed portal exits; biomes carry the
  `minecraft:overworld` biome tag some mods' spawn rules ask for; a generator can set how deep cave lava starts
  (`SurfaceGenerator.caveLavaDepth`).
- **Stability pass.** A cube whose read or generation ends in an error is tried again instead of staying pending for
  good; the periodic save hands regions to the writer instead of waiting on the disk (a flushing save still waits) and
  `/save-off` holds the cube files still; one region that cannot be written no longer stops the others; a failed far
  mesh is retried; terrain rebuilds after a resource reload or a change of Graphics, Smooth Lighting or Biome Blend;
  hooks into other mods sit in their own config that is not required, so another mod's update leaves one hook out
  instead of stopping the game; the Axiom rewrite takes only calls on level types. `/cubes find` is for operators and
  the singleplayer owner.
- **More shader packs work.** Complementary Reimagined and Unbound r5.10 load (Iris 1.8's 16 render targets raised to 32,
  from Earth Platform #337). Far terrain near by under a Distant Horizons pack, and far terrain after a pack's Voxy code
  fails to build, use the pack's own terrain program instead of plain colors, which packs read as purple or green
  terrain (Earth Platform #348, #308). Hidden-range culling after the depth pre-pass sizes its depth pyramid itself:
  Mesa answered textureSize wrongly for small levels, and BSL and Complementary showed sky-colored holes in far hills.
  The Photon adapter (Macs, software GL) handles Photon 1.4 and 1.2a.
- **Credits page.** Chunks3's settings screen has a Credits button: the projects the engine learned from (Voxy,
  Distant Horizons, Horizon, SeedGen, Cubic Chunks, Earth Platform), everyone who reported a Chunks3 issue and everyone
  whose Chunks3 pull request was merged. The lists come from `CREDITS.md` and GitHub through `tools/update_credits.py`,
  which each Chunks3 release runs before it builds.
- **Far trees from the seed.** A generator whose far columns come from noise can lay trees over them without generating
  chunks (`FarFeatures`, `FarOverlay`). Each biome's own tree features give the leaves, logs, heights, crowns and trees
  per chunk, worked out once on the server thread (`FarFeatures.Profiles`). Near far terrain (2-block voxels) shows
  each tree as a crown on its trunk; further out the canopy stands in groves at the trees' height. No tree is guessed
  into cube columns players edited (`FarColumn.edited`), by the edit signals far terrain already keeps.
  `CubeGenerator.farFingerprint` puts a generator's far mode in the stamp of far columns kept on disk.
- **Known limitation:** a cleared forest can still show canopy from very far away (level 5+) until a build exists there.

## 0.1.0-beta.6

- Zoom in on distant terrain to see real blocks. The area under the crosshair sharpens first, including on supported multiplayer servers.
- Panning while zoomed is smoother. Terrain planning and decoding run in the background, and large meshes upload a piece at a time.

## 0.1.0-beta.5

- Chunks3: far terrain shows trees worked out from the seed (#70)

## 0.1.0-beta.4

The engine follows Earth Platform up to build 87 (`9960621f`, with build 88's Create fixes), from build 74. Nothing
here changes how a world made with 0.1.0-beta.3 is saved, and client and server still speak `cubic-3`.

- **Vertical view.** Opt-in per-dimension vertical view window for stacked or layered worlds. Dimensions that do not set
  one behave as before with no overhead.
  - `VerticalView` and `VerticalView.Policy`, configured on a `CubicDimension` via `verticalView(Policy)`: describes the
    visible world-Y window and fade margins for near cubes and far terrain as a function of camera height.
  - Near and far terrain clip hidden heights and smoothly dissolve fragments across the fade zone (fog + screen-space
    dither for opaque/cutout terrain, smooth alpha fade for translucent terrain and water), evaluated per fragment.
  - Far water tracks and culls by its own water-mesh Y bounds across colour and depth passes and clips straddling water
    to the active vertical view.
  - Cave occlusion culling treats cubes outside the fully shown vertical window as open so hidden rock never occludes
    visible cubes behind it.
  - Entities, block entities (using render bounding boxes so tall visuals like beacon beams remain visible when overlapping
    the window), and particles are render-culled against the active vertical view without affecting simulation.
- **Arriving somewhere.** `CubicEvents.arriveWhenReady` lands a player once the cubes about the spot are in and the
  structures there are known, so the first lookups there answer right; the cubes stay loaded while the arrival waits,
  it never lands in a cube not yet loaded (which only looks like air), and it gives up with a message after about six
  minutes. A player who dies or goes to another dimension first is not moved. It can name its level now, not only the
  home one. The server thread never makes those cubes, nor the ones for a first join or a respawn.
- **Chunk loaders.** `/forceload`, Nether portal tickets and NeoForge chunk-loader mods keep their cubes loaded and
  ticking with nobody near: a forced chunk about 96 blocks up and down from where `/forceload` was run (`/forceload
  query` says which), kept through restarts, and crops and saplings grow there away from its edges. They share a cap,
  first come, first served: `chunkLoaderCubeLimit` (8,192 cubes) in the new `config/chunks3-server.properties`, or
  `-Dchunks3.chunkLoaderCubeLimit`. Operators are told when loaders go past it. Weather in a column held that way waits
  for its height to be known instead of reading the terrain on the server thread.
- **Structures.** YUNG's structures, Aquamirae and others that failed in cubic worlds generate; the Generate
  Structures option is honored, and surface structures stay off steep walls. Structure work no longer runs on the
  server thread or waits behind another structure's lock, so big ones (ancient cities, trial chambers) no longer
  freeze a server. Water, lava and redstone in a new structure flow on first load (the ticks it scheduled are handed
  over as `CubeExtras`). Deep Dark blocks get their block entities, passengers ride their vehicles, geodes are whole.
- **Generation.** Ores and trees other mods add to biomes generate, under the local floor. `SurfaceGenerator` can grow
  regional tree shapes (`customTrees`, `regionalTree`), leave coarse dirt out (`disableCoarseDirt`), knows biome mods'
  blocks (`gen.ModdedBiomes`), and keeps cave lava below sea level by default. Tree and biome caches are safe across
  workers. A failure whose data is missing or pending is never counted against a structure or column.
- **Saving and loading.** Saved cubes are read on reader threads, with their columns' sky tops, so the server thread
  never reads terrain to take a cube in or to light one. Cubes saved as generated are written from a queue that a save
  never waits on and the last save finishes; a region read that hangs can't hold up shutdown past 30 seconds without
  progress, and an interrupted shutdown keeps its edits. Pregeneration (Chunky) fails a column as the server stops
  rather than counting it done.
- **Memory.** Near a full heap only a few heavy pieces of work run at once, a collection that leaves less than a
  512 MB reserve counts as short, and caches give memory back on a thread of their own. `MemoryPressure` keeps that
  512 MiB reserve (an eighth of the heap on heaps over 4 GB), so a 2 to 4 GB heap counts as tight much of the time and
  runs with the limit on; give a big modpack more heap.
- **Far terrain.** No gap where near cubes meet far terrain looking downhill, and no holes at cave entrances. Without a
  shader pack far terrain always draws in its own finer depth (no z-fighting through a spyglass); `FarRenderer.preciseDepth`
  is no longer read. Near cubes sort camera-relative far from the origin. Shader packs with neither Voxy nor Distant
  Horizons support draw far terrain through their own terrain program (`far.terrainPacks`, a new switch); Iris looks up a
  cubic dimension's shaders as the Overworld's unless the pack maps it (`-Dchunks3.iris.overworld`); Voxy outputs go to
  the targets a pack names, with legacy texture calls and the lightmap. The depth pre-pass is off on AMD by default. On
  Fabric, far terrain draws on the OpenGL 3.2 context Fabric and Sodium open. When far terrain can't draw, a chat line
  says why once. The far cache's log says why it was emptied.
- **Zooming in.** Zooming in no longer makes far terrain hitch. Far columns and stand-ins are read a few milliseconds
  a tick (`far.decodeMs`), real columns before stand-ins, not a thousand at once. Nothing is dropped, and a real column
  waiting to be read still counts as asked for. Far mesh uploads need only one a frame (it was eight). Every result
  taken, thrown-away and empty ones too, stops at the deadline, and uploads stop at a byte limit (`far.uploadKb`) that
  grows with the frame time, so one big mesh can't run past the deadline. The deadline and the meshers' queue follow a
  smoothed frame time, not the last frame, and the queue grows at most 128 a tick. A zoomed view that turns plans at
  most every few ticks (`far.zoomPlanTicks`); zooming in still plans at once. While a zoom settles the frame rate target
  no longer steps the far sharpness down (`far.zoomSettleMs`, at most `far.zoomHoldMaxMs`), which used to leave the view
  blurrier for minutes. Turning or flying while zoomed does not hold it. The performance log times far plans, horizons
  and reads, and counts uploads, their bytes and the biggest one.
- **Zoom cubes (test, off by default).** With `-Dchunks3.zoom.cubes=true`, in singleplayer and without a shader
  pack, a zoomed view draws the ground it looks at in real blocks, about 48 blocks round the aim, rather than far
  terrain: read-only copies from the game's own server (live, then saved, then generated, never kept or saved), with
  ores no face shows hidden. Far terrain stays under it and is only left out inside each tile once all its cubes are in,
  so it never shows a hole; zooming out and back draws them again at once. The debug screen's `Zoom patch` line says how
  much is real and how long it took, or why it is off (shader pack, under water, multiplayer). Block entities and
  entities are left out. For in-game testing before the server side and multiplayer come; flags in `FLAGS.md`.
- **Near cubes.** Dynamic lights (with Sodium too) update cubic terrain as they move. Create's machines show after a
  rejoin or reload, and relight, since Flywheel reads cubes from its own threads.
- **Mods.** Vanilla filled maps draw the cubes, not the empty carrier chunk. Create's arms, pulleys, elevators,
  scaffolding and schematics work at any height; Sable ships stay put far from the origin. Axiom on NeoForge through
  Sinytra Connector. ProtoManly's Weather, Cold Sweat, Homeostatic and Tough as Nails work with cubic heights, and take
  a generator's climate where it gives one (`CubeGenerator.latitude`, `climate`, `airTemperature`; a Web Mercator world
  has latitudes by default). Ragdollified, Bloody Bits, Wakes and Immersive Vehicles.
- API note for stacked-world mods: end an arrival with `CubicEvents.cancelArrival(player)` (or let it land or give
  up), never by removing it from the queue yourself. The engine now also releases an arrival's hold that has no
  queued arrival, but only on the next tick of that world. Holds are keyed on a type of the engine's own, so a mod's
  `keepAround` holder, whatever it is named, is never released by that pass.
- `/cubes status` counts chunk-ticket holds. Generation failures go to the performance log as near generation.
- A list of the engine's developer flags, [`FLAGS.md`](FLAGS.md).

Left in Earth Platform, as its own: its map data, forest type map, projections (BTE Dymaxion), sun and seasons by
place, travel, fares, the `reached_place` advancement, bug reports, and its world settings (forest types, coarse
dirt, regional trees and biome mods for the Earth).

## 0.1.0-beta.3

Near cubes for generators whose data is slow to come (downloads, a source level still making a column). All of it is
opt-in: a generator that uses none of it behaves as before, but for the retry timing below.

- Pending cubes: `generate` may throw `CubePending.until(future)` when the cube's data is on its way. The engine
  parks the cube and frees the worker for other cubes. The tick after the future completes (normally or not), the
  cube goes back to the normal request passes, so players' cubes are asked for again within their per-tick budget,
  nearest first. It is no failure: nothing is logged or counted, and there is no fixed wait. A parked cube is let go
  once nothing wants it, as checked at the time: no player near it, no lease holding it, no arrival still asking for
  it. Nothing is attached to the future, so a stalled one holds nothing. When the server starts to stop, parked cubes
  are let go and never made. `loadNow`, `pregenerate` and WorldEdit's `//regen` wait for the future and generate
  again instead; `//regen` keeps running the server's tasks while it waits. A `CubePending` wrapped in another
  exception counts too.
- `ServerCubeWorld.generateFresh(keys)`: cubes generated as unvisited ones are, neither loaded nor saved, for tools
  that remake terrain in place. As many at once as there are near workers, on Chunks3's own threads; the first
  failure ends the batch, and the stop ends it too, with nothing entering the generator after. A cube still being
  generated when the batch ends is dropped when it comes back.
- Leases share one allowance a tick per world, new and waiting leases alike: at most 64 cubes, fewer as the pending
  requests fill, and never past the pending cap. Players' cubes stop 16 short of the cap, so those slots stay the
  leases' however busy players keep the workers. A big lease comes over several ticks.
- `CubeGenerator.prepareAround(PlayerMotion)`: every `prepareAroundTicks()` ticks (5 by default), on the server
  thread, for each player near the cubes: their cube and position (a rider's vehicle's), velocity in blocks per tick,
  look vector, and the horizontal and vertical reach cubes are made in, so the generator can fetch ahead of them and
  toward the next band up or down. It must not block. A generator that leaves it out costs nothing.
- Failed cubes back off (from Earth Platform #309): a failure `missingData` claims (now asked of each cause in the
  chain) waits 5 s, then 10, 20, 40 and 60 s; any other failure 30 s, 2 min, then 5 min. Previously every failure
  waited a fixed 5 s. A cube made at last starts over, and logging is limited per kind of failure rather than overall.
- `/cubes status` shows how many cubes are parked on data.

## 0.1.0-beta.2

- A **Cubic** world type on the Create World screen, on NeoForge and Fabric. Before, Chunks3 on its own made
  every new world a vanilla one, and the far terrain never ran, since no dimension was cubic unless another mod
  registered one. A Cubic world's overworld is cubic: vanilla's terrain, sea and biomes at vanilla's heights from
  the seed, with the ground going on down past Y -64 to a bedrock floor at Y -4,096
  (`-Dchunks3.cubic.bedrockY`), and the far terrain out to the horizon.
- Cubic worlds show more continuous forests, steadier shores and better-preserved ridges at a distance.
  Far terrain reuses height samples across neighbouring voxels and levels, with cheaper noise from 32-block
  voxels out (`-Dchunks3.cubic.smoothLevel`). Filling far levels straight from the seed was inspired by
  SeedGen by MobiusMeansBusiness.
- New players and players respawning with no bed land on the ground in a cubic overworld, within the spawn radius.
- A dimension a mod registers with `Cubic.register` is never adopted or dropped by the Cubic world type, so its
  0.1.0-beta.1 options (sky ceilings, spawn bands) and leases stay as the mod set them.
- Creating a Cubic world skips the experimental settings warning when nothing else is experimental (both
  loaders), and so does opening one on Fabric (NeoForge remembers the answer itself).
- `SurfaceGenerator` subclasses can set a fixed rock datum, the bedrock floor and what fills caves at each height.
- **Settings, with a far distance slider.** Mods > Chunks3 > Config on NeoForge, Mod Menu's config button on
  Fabric (Mod Menu optional), and a Chunks3 page in Sodium's Video Settings when Sodium is installed: the far
  terrain's distance (37 to 397 km, default 94 km), its sharpness (Fast, as before, to Ultra), a frame rate to
  hold, smooth far ground, textured levels, and the engine's switches (one-block textures, experimental and off;
  fading between levels; zoom sharpening; cave and shadow culling; shader pack options). The distance and
  sharpness are also on the pause menu in cubic worlds, and apply at once while playing; the switches apply at
  the next start. Saved in `config/chunks3-client.properties`; `-Dchunks3.*` on the command line still wins.
- **Smooth far ground in Cubic worlds.** From 32-block voxels out a Cubic world's far ground is drawn as a smooth
  surface, not stairs of voxels; the four finer levels, which show what players built, keep their blocks. The
  Smooth far ground setting (Cubic worlds, the default; On; Off) also turns it on or off everywhere; a dimension
  another mod registers keeps its blocks unless it is On.
- **Zooming in shows the ground's blocks.** A zoomed view (spyglass, zoom mod, narrow field of view) now spends
  its far columns on the spot it looks at first, down to a new far level of single blocks (the near ground's own
  heights, cover, trees and edits), then on the rest of the view: through a spyglass, single blocks 1 km off and
  two-block voxels 8 km off, where a block is a pixel. It used to count less of the zoom until the whole view
  fitted its budget, under three times for a spyglass, so far ground stayed in 16-block voxels 8 km off however
  far it zoomed. `-Dchunks3.far.zoomSharpness` (default 2) sets how fine zoomed far terrain goes.
- The far terrain engine follows Earth Platform up to build 74: far distance changes while playing, a frame rate
  to hold, quick stand-ins for every far level (the whole far view stands within seconds of arriving; on in Cubic
  worlds), far terrain kept on disk with the world, ground columns sent as vertical runs, faster zoom
  sharpening, far trunks no longer brown posts, giant groves, near cube and far culling, shader packs made for
  Distant Horizons, making room when memory runs short, and a fix for 20 or more cores. Earth's vanilla caves are
  in for generators that ask for them; worlds keep the caves they were made with. The wire version is now
  `cubic-3`, so client and server need the same build. On Fabric a server now refuses a client whose Chunks3 speaks
  another version, saying so, as NeoForge does; either side without Chunks3 joins as before.
- The performance report command is `/chunks3perf export` (was `/earthperf`), and it now finds the log Chunks3
  writes (`chunks3/perf`); reports are named `chunks3-performance-*.zip`.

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
