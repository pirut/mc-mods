# Microcosm

Stand on a grass block and use the Shrink Ray. As you shrink to 1/128 of your size, the grass under your
feet becomes a meadow 128 blocks wide. The cow beside you is now the size of a hill. Walk onto the next
block and you could be crossing a desert.

You're still in the Overworld. Dig into a hillside, build a cabin out of real blocks and plant a banner
outside so you can find it again. Grow back and look down to see what you built.

**Early alpha.** Use a fresh world or a copy of a save. Keep a backup of the whole world before updating.

## Needs

- Minecraft 1.21.1, Java 21 and either NeoForge or Fabric with Fabric API.
- [Chunks3](../chunks3) 0.1.0-beta.17 or newer, and a **Cubic** world. With Microcosm installed, new worlds are
  Cubic: the World Type button on the Create World screen is set to Cubic and the other types are gone. A
  dedicated server makes its new world Cubic too, unless `server.properties` names another level type on purpose.
- You can only change size in the Cubic Overworld.

The test packs match the standard Axis Mundi loader versions for consistent Chunks3 testing
across packs. NeoForge 21.1.259 matches the build. The Fabric pack pins Loader 0.20.1 and uses the same Fabric API
download as Axis Mundi. Microcosm still builds against Fabric Loader 0.16.14, its declared minimum.

## Playing

Pick up an amethyst shard to unlock the Shrink Ray in your recipe book. At a crafting table, use one shard,
four copper ingots, one redstone block and one iron ingot. In Creative, look under Tools & Utilities.

### Your first expedition

1. Find a grass block on dry ground. Make a level row of four blocks by adding sand, dirt and oak planks
   in that order. The sand keeps grass from spreading directly onto the dirt.
2. Stand on the grass block and use the ray. Shrinking takes about eight seconds, sometimes longer while
   the ground loads. **Each trip starts a ten-second cooldown.** Wait for it to finish before using the ray again.
3. Walk from the meadow across the dunes and fields to the rolling hills on the oak planks. Spend about a
   second in each landscape to earn a stamp, even if its name doesn't appear. Try placing a block while tiny.
4. Check your stamps in the field journal, then use the ray without crouching to grow back where you are.

### Field journal

At either size, **aim into empty air**, crouch and use the ray to open the illustrated journal. If you
aim at ordinary ground, you'll change size even while crouching. Browse with the mouse or keyboard and
press Escape to close.

Pictures and clues suggest blocks to try next. Collect all 32 stamps over as many trips as you like.
Each of the eight expeditions earns you an optional advancement when you find all four landscapes.

Stamps belong to you, even if you lose the ray. The journal counts visits from this update onward.
You keep your progress on the five original advancements for shrinking, visiting two landscapes in one
trip, placing a block while tiny, growing back and shrinking again.

Only the eighth expedition requires the Lava Sea, and its stamp requires **Fire Resistance**. Shrink on
dry ground nearby, drink the potion and build a cobblestone bridge over the lava. Pause on the bridge
while the effect is active. You can earn all five original advancements without going near lava.

### Finding your way back

Once you're tiny, place a standing or wall banner in the small world. Crouch and use the ray on it to
mark the spot without changing size or starting a cooldown. Hold that ray in either hand to see a compass.
It measures distance in normal blocks at full size and small blocks when tiny. The needle only points in
the Overworld. The ray won't teleport you to the mark.

Each ray remembers one spot. Give it to another player and the mark goes with it. Crouch and use it on
the same banner again to clear the mark, or on another banner to move it. Breaking the banner leaves
the mark in place. To clear it, put a banner of the same colour back in the same spot and mark it again.

### Room to grow

The ray checks the floor and headroom, and can move you up to one normal block sideways to grow. If it
can't find a safe spot, move away from low ceilings, water or hazards and try again.

In Survival and Adventure, you can't change size with the ray while your head is underwater, you're in
lava or you're on fire. After a mob or another player hits you, wait about five seconds before trying again.
A refusal won't start the cooldown. During a trip, you stop falling and ordinary damage pauses, including
damage from poison and Wither. The effects themselves keep counting down.

### Lost your ray?

In **Survival**, empty both hands, look straight up and hold crouch for three seconds. Keep looking up until
the countdown ends. Letting go or looking away resets it. A ray anywhere in your inventory or on the inventory
cursor blocks the gesture. It uses the same landing checks as the ray and gives you no replacement item.
If there’s no room to grow, release crouch before trying again. In Creative, take another ray from the inventory.

If you disconnect halfway through a change, rejoin and let the ground load. Microcosm checks for room to
restore full size nearby. If that fails in the Cubic Overworld, it looks for safe ground near world spawn.
An ordinary logout while exploring leaves you in the small world.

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

When someone changes a normal block, the untouched terrain it supplies can change too. Loaded 16×16×16
cubes around a player wait until everyone moves clear. The surrounding terrain can change immediately.
Chunks3 leaves edited cubes and cubes with block entities such as chests alone.

### Save recovery

Back up the entire save with the game or server stopped. Keep the Chunks3 data together with these files.

- `microcosm-slots.txt` maps normal ground to the hidden world. New entries are written before use. A damaged
  table blocks new assignments. Never delete it to make room. A valid table for a different layout is kept
  as `.old` or `.old.N`, without migrating its builds.
- `microcosm-edits.nbt` records changes to normal blocks that shape the small world.
- `microcosm-builds.nbt` records the tiny models visible from above. Chunks3 saves the actual blocks.

Autosaves and `/save-all` include changed Microcosm data. If a write fails, check disk space and permissions,
then save again and check the server log. If a file cannot be read, stop the server, keep a copy of the damaged
world and restore a matching whole-world backup. An unreadable NBT file stays in place. Changes to that index
during the session are held only in memory.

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
| Stone, deepslate, gravel, clay, packed mud | Mountains, dark peaks, gravel hills, river clay, mangrove swamp |
| Granite, basalt, obsidian and other rocks | Bare hills of that rock, with boulders or pillars |
| Logs | Bark country with moss and giant mushrooms |
| Leaves | Treetops |
| Netherrack, nylium, soul soil | Nether wastes, crimson and warped forests, a soul sand valley with bones |
| End stone, sculk | End highlands with obsidian pillars, the deep dark |
| Short grass, flowers, mushrooms, saplings and other small plants | Themselves, exactly as they look at full size, 128 times bigger (you walk through them) |
| Water, lava | A sea of it, filling the block |
| Stairs, slabs, fences and other shaped blocks | The same shape, 128 times bigger |
| Any other whole block (planks, wool, bricks...) | Gentle bare ground made of that block |

Valuable blocks do not multiply: an ore or a diamond block is a plain look-alike rock down there.

## Settings

Edit `config/microcosm.properties` after the first launch and restart the game or server. Options default to
`true` except `lens_edges` and `vanilla_friendly`. Set `vanilla_friendly=true` to turn off the extras on that
installation. On a dedicated server, each player still controls their own client effects. The ray, journal,
banner marks, rescue gesture, landscape names, advancements and real terrain still work in a Cubic Overworld.

- **Server** — `grown_plants` controls tall plants and `deep_shade` darkens roofed areas. `small_sounds` controls
  ray activation, private travel chimes and the shorter range of small players' sounds. Ray sounds use the
  Players volume slider.
- **Client** — `small_rain` adds large drops and splashes in rain. `giant_steps` adds directional thuds and
  camera movement when giants walk nearby. Use the Weather and Friendly Creatures sliders for those sounds
  and Distortion Effects for the camera movement.
- **Wildlife** — Look for bees near flowers on dry days and fish in the water. Turn off `bees` or `fish`
  in your client settings to hide them.
- **View** — `macro_focus`, `wide_lens`, `looming_haze`, `dust_motes`, `lens_edges` and `shadows` control
  individual visual effects.

## Limits

- The small world covers normal heights Y -2048 through 2047. The hidden storage bands and the world border
  limit horizontal travel. Each world has a finite number of slots. A custom border can block a landing.
- F3 and commands show the hidden coordinates while you are small. Moving between height bands or between
  distant regions that meet can involve a brief wait for the next piece of terrain.
- The extra bees and fish are scenery. You can't catch them, and other players may see different ones.
  Their settings leave ordinary mobs alone.
- `animals`, `monsters`, `small_items` and `small_falls` apply to the original scaled view or entities.
  They don't control ordinary spawning, item physics or fall damage among the real small blocks.
- There are no generated settlements or other structures that somebody "built long ago".
