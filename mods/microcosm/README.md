# Microcosm

A Shrink Ray that shrinks you, in plain sight and right where you stand, until every block is a landscape. The
grass block under your feet is a meadow 128 blocks wide, the sand next to it a desert, the stone a mountain range.
You never go anywhere: the cow beside you is still beside you, now the size of a hill, and the flower you stood next
to is a tower. Walk from block to block, climb the small hills, dig into them and build on them.

No loading screen, no other dimension and no other place. The small world is on the blocks of the normal world, 128
small blocks to a block, and you are simply 1/128 of your size in it.

**Early alpha.** Shrinking, walking, digging, building and growing back are run in a real client on every change,
but nobody has played it for long yet. Keep it out of worlds you care about.

## Needs

- Minecraft 1.21.1, NeoForge or Fabric (with Fabric API).
- [Chunks3](../chunks3) 0.1.0-beta.10 or newer, and a **Cubic** world. With Microcosm installed, new worlds are
  Cubic: the World Type button on the Create World screen is set to Cubic and the other types are gone. On a
  dedicated server set `level-type=chunks3\:cubic` in `server.properties` before the world is made.
- In a world that is not Cubic the mod stays quiet and the ray only tells you why it does nothing.

## Playing

| Item | Recipe | What it does |
|---|---|---|
| Shrink Ray | amethyst shard, copper ingots, redstone block, iron ingots | Use it to shrink where you stand. Use it again to grow back, on the same spot. |
| Dandelion Glider | dandelion, string, feather, sticks | Not working since the small world moved onto the blocks themselves; it comes back in a later version. |

Shrinking takes about eight seconds. The small world's ground, flowers and trees come up out of the blocks round you
as you shrink, and you end up standing on them. While small you walk, jump, fall and reach in proportion: a step is
a small block, and so is a jump. Full-size mobs do not shove you about, and nothing hurts you while you change size.

### Digging and building

The small block you look at is outlined. Click to break it; use a block from your hand to put one against it. Small
blocks are free for now: placing does not use up the block in your hand, and breaking gives nothing back. What you
place and dig stays, is saved with the world, and is solid to anyone small.

## Seen from full size

The small worlds are there before you ever shrink: on the blocks around you stand the trees of each block's small
world, 128 times smaller, and what small players built stands there as a tiny model: a tower 50 blocks tall is a
thing the size of a flower. Up to 8,192 placed or dug small blocks are kept for each block space.

## What a block becomes

| Normal block | Small world |
|---|---|
| Grass block | Meadow with flowers and trees |
| Dirt, coarse dirt, rooted dirt | Ploughed field, savanna, root country |
| Podzol, moss block, mycelium | Taiga, jungle, mushroom fields |
| Sand, red sand, sandstone, red sandstone, terracotta | Desert, badlands, canyons and mesas |
| Snow block, ice | Tundra, a glacier with ice spikes |
| Stone, deepslate, gravel, clay, mud | Mountains, dark peaks, gravel hills, river clay, mangrove swamp |
| Granite, basalt, obsidian and other rocks | Bare hills of that rock, with boulders or pillars |
| Logs | Bark country with moss and giant mushrooms |
| Netherrack, nylium, soul sand | Nether wastes, crimson and warped forests, a soul sand valley with bones |
| End stone, sculk | End highlands with obsidian pillars, the deep dark |
| Short grass, flowers, mushrooms, saplings and other small plants | Themselves, exactly as they look at full size, 128 times bigger (you walk through them) |
| Water, lava | A sea of it, filling the block |
| Stairs, slabs, fences and other shaped blocks | The same shape, 128 times bigger |
| Any other whole block (planks, wool, bricks...) | Gentle bare ground made of that block |

Valuable blocks do not multiply: an ore or a diamond block is a plain look-alike rock down there. Normal blocks from Y -64 to 191 are covered; anything higher is left out for now.

## Not in this version

- Close to you (the block you are on and those round it) the small world is real cubes of real blocks, lit and
  meshed by the Chunks3 cube mesher and drawn 128 times smaller. Further off it is drawn more coarsely by the mod
  itself, not yet by the Chunks3 far renderer, and digging there only shows from the top down.
- Breaking takes one click whatever the block, and tools make no difference.
- Seen from full size, a small player is not marked, and their footsteps are not heard from below as a giant's.
- You are not thrown out of a small world when its block is broken.
- Dedicated servers do not force the Cubic world type by themselves yet.
