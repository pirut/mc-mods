# Changelog

## 0.1.0-beta.5

- **Flashback replays open.** Opening a Flashback replay of an Axis Mundi world sat on "Loading terrain..." forever:
  the loading screen waits for the server to say the player has landed, and a replay's server never does. In a replay
  (Flashback's or Replay Mod's) the screen no longer waits for it. Needs Chunks3 0.1.0-beta.9 for the world to show.

## 0.1.0-beta.4

- **Chunks3 is listed as a required download** on Modrinth and CurseForge, so launchers install it with Axis Mundi.
- **`/locate` finds biomes in every layer.** Axis Mundi's own biome search now runs before the generic one: End biomes
  can be located, and Nether biomes are no longer found thousands of blocks away in the lower blend band (fixed in
  Chunks3 0.1.0-beta.7, so update Chunks3 too).
- Tested on dedicated servers (NeoForge and Fabric), including two players crossing between layers through Nether and
  End portals, bed and respawn-anchor respawns, a rejoin and a restart.

## 0.1.0-beta.3

- Ease dragon fog when flying into the Axis Mundi End (#74)

## 0.1.0-beta.2

- Chunks3: far terrain shows trees worked out from the seed (#70)

## 0.1.0-beta.1

<!-- [verify] Dragon lines below describe the planned behaviour. Check each against the shipped jar before release and cut it if the behaviour changed. The portal lines are covered by AxisPortalsIntegrationTest. -->

First beta of Axis Mundi. The Nether, the Overworld and the End are stacked in one world.

- New world type, **Axis Mundi**, on the Create World screen. On a server, set `level-type=axismundi:axis_mundi`.
- The real vanilla Nether sits below (Y -400 to -273), the Overworld in the middle (Y -64 to 319) and the End above (Y 640 to 895). Terrain and structures are full-scale vanilla for your seed.
- Between the layers are blended bands you can dig or fly through, with nothing unbreakable. Below the Overworld, Nether rock (netherrack, blackstone, basalt and magma, with sealed lava pockets) turns into tuff and deepslate. Natural vents, lined with climbable twisting vines, run through the band so you can climb back up. Above the Overworld, floating end-stone and obsidian islets get denser the higher you go, up to the End. [verify]
- Structures and `/locate` work across all three layers, and the distant-terrain view shows Overworld terrain and floating End islands. [verify]
- Each layer looks and plays like its own dimension. In the Nether and End layers the sky, fog, clouds and light are vanilla's Nether and End looks. Digging down, the fog turns red and thickens and the sky fades out. Flying up, the sky darkens to black and the stars come out. [verify]
- Rules change by height. In the Nether layer, water evaporates, lava flows fast and far, and beds explode. Respawn anchors work only in the Nether layer. Rain and snow fall only in the Overworld layer. Piglins and hoglins zombify outside the Nether layer. Phantoms spawn over the Overworld and upper transition only. The void starts below Y -464. [verify]
- Not in this beta: compass and clock behaviour by layer, and per-layer music. Shader packs that draw their own sky show one sky for the whole world.
- Four advancements: Axis Mundi, Through the Floor, Above the Clouds and Dragon Overhead.
- Nether portals target the same X and Z in the opposite layer, search within 16 blocks for a new exit site, and bring you back to the original frame. There is no 8:1 shortcut. Stacked frames keep their own exits, and frames can only be lit in the Overworld and Nether layers.
- The End portal launches you up to the End platform at Y 689. The exit fountain plays the credits, then returns you to your bed, anchor or the world spawn. End gateways work in the End layer.
- The dragon fight happens in the End layer of the same world. [verify]
- On a first join, or a respawn at a spawn that is not loaded yet, you wait in clear sky above the Overworld layer, unable to fall or be hurt, until your landing is ready, then land on the surface. You are never placed inside blocks.
- Needs Chunks3 `0.1.0-beta.4` or newer. Runs on NeoForge and Fabric for Minecraft 1.21.1.
- Known: do not install it with Earth Platform builds that bundle their own cubic engine (`0.1.0-alpha.76` and earlier). See the README.
