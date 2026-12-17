# Changelog

## Unreleased

- Picking up an amethyst shard unlocks the Shrink Ray recipe. Landscape names and five advancements
  guide your first trips.
- Crouch and use the ray in empty air at either size to open the illustrated field journal. Aiming at
  ordinary ground still changes your size. Wait for the ten-second travel cooldown before using the ray again.
- Collect stamps for 32 landscapes and earn eight optional advancements. The journal counts visits from
  this update onward. You keep your progress on the original five advancements. Only the eighth expedition
  requires a Lava Sea stamp, which you can earn with Fire Resistance active.
- Break blue Dewbell heads on open grass or dirt for Dew Silk and amber Sunbell heads on sand or red
  sand for Sun Resin. Press **G** in the journal for recipes, flight controls and your next launch goal.
- Hold Use while falling to glide with a Petal Sail. Upgrade to a Sun Sail to launch from solid ground.
  You can glide during the four-second launch cooldown. Release Use and normal fall damage
  resumes from that height. Both sails work only in the mapped tiny world.
- Complete any two journal chapters for more lift and any four for maximum lift. All eight add a prismatic
  trail. Your progress works with borrowed sails too.
- While tiny, crouch and use the ray on a Field Lantern or banner to mark camp. Hold the ray to find it at
  either size in the Overworld. The mark stays with the ray even if you give it away or break the marker.
- Bees and fish now appear among the real small blocks. They're scenery. Each player can turn them off
  with the `bees` and `fish` settings.
- Lost your ray in Survival or Adventure? Empty both hands, look straight up and crouch for three seconds.
  The countdown resets if you stop. This works only when you have no ray in your inventory or on the cursor.
- Fixed holes in Treetops so you can shrink onto leaves and walk across the hollow crowns.
- Travel waits for loaded ground and checks for hazards and headroom. Interrupted trips check for a safe
  return nearby, then near world spawn in the Cubic Overworld. Travel sounds respect `small_sounds`.
- Giant footsteps now follow moving creatures in the small world. Large raindrops splash on exposed surfaces.
  Use `giant_steps` and `small_rain` to switch these effects off independently.
- Giant footsteps no longer cause fall damage on level ground or interrupt a fall or glide.
- Fixed a bug that could freeze giants when you shrank.
- On Fast or Fancy graphics without Iris, distant water stays behind giant vanilla mobs, non-block
  items and solid block drops. Glass, ice, plants, torches and other non-solid blocks still use the
  regular item renderer.
- Distant meadows keep their grass color when the view skips over the thin grass surface.
- Fixed dark lines that appeared on open water when viewed from above.
- Changes to normal blocks wait to reshape occupied cubes until players move clear. Edited cubes and block
  entities retain Chunks3's existing protection.
- New slot tables include a checksum. Microcosm saves new mappings before use and writes normal block edits
  and miniature models with level saves. See [Save recovery](README.md#save-recovery) before restoring a world.
- Requires Chunks3 0.1.0-beta.17 or newer. The test packs exclude the Fabric smoke and NeoForge screenshot drivers.

## 0.1.0-alpha.1

First version.

- The Shrink Ray shrinks you to 1/128 of your size right where you stand, in one unbroken view, and grows you back
  where the small ground you stand on belongs. No loading screen, no other dimension, no menu on the way.
- Every block is a small world, 128 small blocks to a block. About thirty kinds of block are each their own biome
  (meadow, taiga, mushroom fields, glacier, canyons, crimson and warped forests, a soul sand valley, End highlands
  and more) with their own trees and plants; water and lava are seas with shores; the plants of the normal world
  stand in it as towers; stairs, slabs, fences and every other shaped block are themselves, 128 times bigger.
- The small world is made of real blocks. Once you are small you are playing the game itself: digging and building
  by its own rules in survival and creative, water and lava that flow, redstone, crafting tables, chests and
  furnaces, mobs, light. What you build is saved with the world and has no size limit of its own.
- It is kept in a hidden part of the same Cubic world and handed out as it is needed, a piece 2,048 normal blocks
  wide and 256 high at a time; pieces next to each other join into one unbroken stretch, at any height and anywhere
  in the world, however far from its middle. You are handed into it at the end of the shrink and out of it at
  the start of growing, without a break in what you see.
- The side of a full block next to you is a rough cliff of small blocks of the block's own kind (a grass lip over
  dirt, sand over sandstone, stone with its veins), and the small worlds of neighbouring blocks run into each other
  without a seam.
- The small world follows the normal one: put down, break or change a block and its small world is made again from
  the new block.
- Seen from below, the players, mobs and dropped things of the normal world are giants, and their steps are felt.
  A giant that walks over you flings you clear of its foot, unhurt.
- Seen from full size, each block's small trees stand on it, tiny; a small player is a speck with a glint; and what
  small players built is a tiny model on the block.
- Being small looks small. A small eye sees as the cameras of films about tiny people do: sharp close up with the
  giant world behind it soft, as through a macro lens (look at something far and it comes into focus); a wider view,
  so that what is near towers and runs out of the top of the picture; air between you and big things, which pale and
  loom; motes of dust drifting by. It all comes on as you shrink. Blocks within building distance stay sharp.
- Valuable blocks do not multiply: an ore or a diamond block is a plain look-alike rock in its small world.
- The ray will not grow you where there is no room to be full size, and moves you a step aside where that is all it
  takes. Dying while small brings you back at your own size. A small player who ends up where there is no small world
  (the Nether, say) grows back.
- Name tags of small players shrink with them. A small player does not shove, and is not shoved by, full-size
  players and mobs while they change size.
- New worlds are Cubic while the mod is installed, on a dedicated server too (a `level-type` left at the default is
  taken as Cubic). Needs Chunks3 0.1.0-beta.13.
- Every extra has its own switch in `config/microcosm.properties`: grown plants, small animals and monsters, small
  items, sounds and falls, small rain, fish, bees, giants' steps, shadows, and each of the small eye's effects
  (`macro_focus`, `wide_lens`, `looming_haze`, `dust_motes`, and `lens_edges`, which starts off).
  `vanilla_friendly=true` turns them all off at once. A server's switches for the small world itself reach its
  players' games, so both make the same world.
- Nothing is generated on the small worlds that somebody "built long ago": they are the land itself.
