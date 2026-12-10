# Microcosm

A Shrink Ray that shrinks you, in plain sight and right where you stand, until every block is a landscape. The
grass block under your feet is a meadow 128 blocks wide, the sand next to it a desert, the stone a mountain range.
The cow beside you is still beside you, now the size of a hill, and the flower you stood next to is a tower. Walk
from block to block, climb the hills, dig into them and build on them.

Down there it is simply Minecraft. The small world is made of real blocks, 128 to each block of the normal world, so
everything works as it does anywhere: digging and building, water and lava, redstone, crafting tables, chests and
furnaces, mobs, light, falling sand. There is no loading screen, no other dimension and no menu on the way: you
shrink in one unbroken view, and the world you were standing in stays round you, huge.

**Early alpha.** Shrinking, walking, digging, building and growing back are run in a real client on every change,
alone and with two players on a dedicated server, but nobody has played it for long yet. Keep it out of worlds you
care about.

## Needs

- Minecraft 1.21.1, NeoForge or Fabric (with Fabric API).
- [Chunks3](../chunks3) 0.1.0-beta.13 or newer, and a **Cubic** world. With Microcosm installed, new worlds are
  Cubic: the World Type button on the Create World screen is set to Cubic and the other types are gone. A
  dedicated server makes its new world Cubic too, unless `server.properties` names another level type on purpose.
- In a world that is not Cubic the mod stays quiet and the ray only tells you why it does nothing.

## Playing

| Item | Recipe | What it does |
|---|---|---|
| Shrink Ray | amethyst shard, copper ingots, redstone block, iron ingots | Use it to shrink where you stand. Use it again to grow back, where the small ground you stand on belongs. |

Shrinking takes about eight seconds. The small world's ground, flowers and trees come up out of the blocks round you
as you shrink, and you end up standing on them, 1/128 of your size. Nothing hurts you while you change size, and
the ray will not grow you where there is no room for you (under a low roof, say).

Walk as far as you like. The small world of the next block is simply there, and the one after it, all one piece.

### Digging and building

Everything is the game's own. Break and place blocks, in survival or creative, with any tool and any block; craft,
smelt, store, farm, wire redstone. What you build is saved with the world like anything else, and it has no size
limit of its own: build a city on a single block, as tall and as wide as you can be bothered to.

### How it is kept

The small world is far too big to keep whole (one block of the normal world is two million small blocks), so it is
kept in a hidden part of the same Cubic world and handed out as it is needed: the first time anyone shrinks
somewhere, a piece 2,048 normal blocks wide and long and 256 high gets its place there (the normal heights -64 to
191 are one piece). Pieces next to each other join into one unbroken stretch of real blocks. Which piece is where is
saved with the world, in `microcosm-slots.txt`.

## Seen from full size

The small worlds are there before you ever shrink: on the blocks around you stand the trees of each block's small
world, 128 times smaller. A small player is a speck where they are, with a glint now and then to say so. What small
players built stands there as a tiny model: a tower 50 blocks tall is a thing the size of a flower. (The model shows
up to 32,768 blocks for each block space; the build itself is all there.)

From below, the players, mobs and dropped things of the normal world are giants: seen, and felt when they walk by.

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

Valuable blocks do not multiply: an ore or a diamond block is a plain look-alike rock down there.

Every block has its small world, at any height from Y -2048 to 2047 and anywhere in the world, however far from
its middle (a world as wide as an Earth at one block to the metre is covered to its edges). Change a block of the normal world and its small world is made again from the new block.

## Turning the extras off

Everything Microcosm adds that the game has nothing like has its own switch in `config/microcosm.properties` (written
the first time the game starts; read when it starts). `vanilla_friendly=true` turns them all off at once.

- The server's say, the same for everybody on it: `grown_plants`, `animals`, `monsters`, `small_items`,
  `small_sounds`, `small_falls`, `deep_shade`.
- Each player's own: `small_rain`, `fish`, `bees`, `giant_steps`, `shadows`.
- How a small eye sees, each player's own too: `macro_focus` (sharp close up, the giant world far behind soft, and
  what you look at comes into focus), `wide_lens` (a wider view, so near things stand taller), `looming_haze` (big
  things pale into the air with distance), `dust_motes`, and `lens_edges` (the picture's edges bend and darken;
  this one starts off). They come on as you shrink and go as you grow.

Shrinking, the small world with its seas and cliffs, and digging and building in it are not extras and are always
there. The small worlds are the land itself: nothing is generated on them that somebody "built long ago".

## Not in this version

- F3 and commands show where you are in the hidden part of the world, not the normal world's coordinates.
- Some switches above were made when the small world was only drawn on the blocks (small rain, fish, bees, small
  animals and monsters) and have not all been carried over to the real blocks yet.
- What the game spawns by itself in the small world is not settled.
- Changing a block of the normal world makes its small world again from the new block, whoever is standing in it.
- Far up or down (past the normal heights -64 to 191), and where two stretches of small world that began far apart
  grow into each other, the small world has an edge that you are handed across.
