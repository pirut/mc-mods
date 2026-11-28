# Changelog

## 0.1.0-beta.1

<!-- [verify] Portal and dragon lines below describe the planned behaviour. Check each against the shipped jar before release and cut it if the behaviour changed. -->

First beta of Axis Mundi. The Nether, the Overworld and the End are stacked in one world.

- New world type, **Axis Mundi**, on the Create World screen. On a server, set `level-type=axismundi:axis_mundi`.
- The real vanilla Nether sits below (Y -400 to -273), the Overworld in the middle (Y -64 to 319) and the End above (Y 640 to 895). Terrain and structures are full-scale vanilla for your seed.
- Between the layers are blended bands you can dig or fly through: Nether rock turns into deepslate below the Overworld, and the sky darkens into end-stone islets above it. [verify]
- Four advancements: Axis Mundi, Through the Floor, Above the Clouds and Dragon Overhead.
- Nether portals take you straight down to the same X and Z, and back. [verify]
- The End portal launches you up to the End. [verify]
- The dragon fight happens in the End layer of the same world. [verify]
- Needs Chunks3 `0.1.0-beta.1` or newer. The floor rises to `0.1.0-beta.2` once the Cubic world type ships. Runs on NeoForge and Fabric for Minecraft 1.21.1.
- Known: do not install it with Earth Platform builds that bundle their own cubic engine (`0.1.0-alpha.76` and earlier). See the README.
