# Changelog

## 0.1.0-beta.2

- **The creative inventory no longer crashes on multiplayer servers.** Broccolium 1.4.6, bundled in Turtlematic and
  UnlimitedPeripheralWorks, looked registries up through the integrated server, which a client on a dedicated
  server doesn't have. Tweakium then failed to start, so opening the creative inventory crashed the game and JEI
  left out every Turtlematic item. On the client it now uses the registries the server sent.

## 0.1.0-beta.1

First release on its own, moved here from the Pirut Pack. Every fix only applies when its mod is installed, and a
mixin that needs exact internals is skipped (with one WARN) on any version other than the one it was checked on.
Those versions ship in the jar as `pirutcompat-pins.json`.

- **Earth Platform heights and cubes.** Create Big Cannons, Create: Radars, Create: Diesel Generators, Steam 'n'
  Rails handcars, Create Propulsion, the Throwable Rope Connector, Create Ore Excavation, Artifacts' Chorus Totem,
  Traveler's Backpack, The Aether's zephyrs, Deeper and Darker and Quark's Totem of Holding use Earth's real cubic
  height range instead of the vanilla carrier's. Multi-block placements are refused, and the item kept, when a part would land in an unloaded cube.
- **Warps into Earth wait for the ground.** Ars Nouveau warp portals, Warp Scrolls, Blink and the Ritual of Warping,
  plus Deeper and Darker's Otherside portal, ask Earth Platform's workers for the destination's cubes instead of
  loading them on the server thread, and tell the player when a trip fails. Ars Nouveau pathfinding reads Earth's
  cubes, and random teleports (Chorus Fruit, Endermen) accept loaded cubes.
- **WorldEdit 7.3.8 no longer freezes the server after "Done".** Its state maps are hashed properly and linked
  lazily, which cuts the block-state registration from 5 to 13 minutes to well under a minute.
- **Neruina 3.3.5 no longer keeps a dedicated server alive after `stop`.** Its `ConditionalRunnable` scheduler runs
  on daemon threads scoped to the server, and pending schedulers shut down when the server stops.
- **Fresh Animations stays smooth far from the origin.** Entity Model Features 3.3.12's position variables stay
  precise beyond 1,048,576 blocks out, so fish, squid, guardians and tadpoles keep swimming normally.
- **Create: Radars' compass re-equip rule works next to Earth Platform's.**
- **Dedicated-server crash fixes:** Mowzie's Mobs' elokosa paw particle, Create Jetpack's config sync, and Create:
  Misc and Things' arrow saving.
