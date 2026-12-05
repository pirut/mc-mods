# Microcosm

A Shrink Ray that shrinks you, in plain sight, until every block is a landscape. The grass block you were standing
on becomes a meadow 128 blocks wide, the sand next to it a desert, the stone a mountain range. It is one continuous
world: walk from block to block, jump down a block's side (a 128 block cliff), or glide across the gap. The normal
world you came from stands around you at giant size.

No loading screen and no other dimension. The small world is the normal world at 128 times the size, built from real
blocks in a far part of the same world, so everything Minecraft can do works there.

**Early alpha.** The whole trip (shrink, look around, glide, grow back) is run in a real client on every change,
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
| Shrink Ray | amethyst shard, copper ingots, redstone block, iron ingots | Use it to shrink where you stand. Use it again in the small world to grow back to the matching spot. |
| Dandelion Glider | dandelion, string, feather, sticks | Hold it while falling in the small world to glide, the way elytra do. Look where you want to go. Bumping into things does not hurt. |

Shrinking takes about eight seconds. You shrink to a sixteenth of your size where you stand, the view of one world melts into the
same view of the other with no flash, and you finish shrinking in the small world. Nothing hurts you while you change
size, and falls hurt far less down there: you are tiny.

## The giants

While you are small, the players, mobs and dropped items of the normal world round your block are still there,
128 times your size and moving: a cow is a hill that walks, a friend's boot comes down like a building. The normal
world round your block is kept loaded and running while you are down there. They do not notice you, but you notice them: one
that walks over you flings you clear of its foot, unhurt. Hostile mobs with no full-size player near them despawn as usual.

You hear and feel them too. Each step a giant takes is a deep thud, louder the nearer it is, and the ground shakes
under you. Dust hangs in the air around you, each mote the size of your fist.

## Seen from full size

The small worlds are there to be seen before you ever shrink: on the blocks around you stand the trees of each
block's small world, 128 times smaller, exactly where they are for someone down there. They grow round you as you
shrink, and they are the trees you arrive among.

It goes both ways. A small player is a speck on their block to everyone at full size, with a glint now and then so
they can be found. And what you build while small stays in the normal world as a tiny model standing on its block:
a tower 50 blocks tall is a thing the size of a flower. Only blocks placed by players are shown this way (up to
8,192 for each block space), and holes dug into the small ground are not.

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

- A block placed or broken in the normal world reshapes the small world within a few seconds, except in parts of
  the small world that someone has built in or dug: those are kept as they were left.
- Building in the small world shows in the normal world as a tiny model, but does not change its blocks.
- The small world's own terrain is not shown on top of blocks at full size, and you are not thrown out when your
  block is broken: later steps.
- Dedicated servers do not force the Cubic world type by themselves yet.
