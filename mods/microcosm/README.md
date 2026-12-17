# Microcosm

<img src="common/src/main/resources/assets/microcosm/logo.png" alt="Microcosm" width="512">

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

Pack **1 string, 2 sticks, 2 spare copper ingots and 1 glass block**. That's enough to make both
sails in turn and a lantern with the flowers you'll find along the way.

1. Find a grass block on dry ground. Make a level row by adding sand, dirt and oak planks in that order.
   Leave the space above each block clear. The sand keeps grass from spreading directly onto the dirt.
2. Stand on the grass block and use the ray. Shrinking takes about eight seconds, sometimes longer while
   the ground loads. **Each trip starts a ten-second cooldown.** Wait for it to finish before using the ray again.
3. Look for blue **Dewbells** near the middle of the meadow. Break two glowing flower heads by hand for
   two Dew Silk. Climb onto a low leaf to reach a tall one. Make a Petal Sail, hold **Use** as you step
   off a ledge and keep holding until you land.
4. Cross onto the sand. Break two amber **Sunbell** heads for two Sun Resin. Upgrade your sail, then
   walk across the dirt to the oak planks. Spend about a second in each landscape, even if its name
   doesn't appear. Those four stamps finish **Open Country**.
5. Set a Field Lantern on the rolling hills. Crouch and use the ray on it to mark camp. Take out the
   Sun Sail and hold **Use** on open ground to launch. Look back for the light. Once you land, use
   the ray without crouching to grow back where you are.

### What to craft

Use your inventory's **2×2 grid** in any order. Give each stick its own square. Picking up Dew Silk
unlocks the Petal Sail recipe, Sun Resin unlocks the Sun Sail, and either unlocks the Field Lantern.

| Gear | Ingredients |
|---|---|
| Petal Sail | 1 Dew Silk, 1 string, 2 sticks |
| Sun Sail | 1 Petal Sail, 1 Sun Resin, 1 copper ingot |
| Field Lantern | 1 Dew Silk, 1 Sun Resin, 1 copper ingot, 1 glass block |

Look for Dewbells on open grass blocks or dirt and Sunbells on open sand or red sand. Each head
drops one material, even with Fortune or Silk Touch. You can't replant the head. For a fresh patch,
place another suitable block at full size in a spot you haven't built on or dug up while tiny.

### Field journal

At either size, **aim into empty air**, crouch and use the ray to open the illustrated journal. If you
aim at ordinary ground, you'll change size even while crouching. Browse with the mouse or keyboard and
press Escape to close.

Click **Gear** or press **G** to see the flowers, recipes, your current launch and the next goal.
Choose a recipe with the mouse, arrow keys or **1–3**. Press **G** again to return to your entry.

Pictures and clues suggest blocks to try next. Collect all 32 stamps over as many trips as you like.
Each of the eight expeditions earns you an optional advancement when you find all four landscapes.

Stamps belong to you, even if you lose the ray. The journal counts visits from this update onward.
You keep your progress on the five original advancements for shrinking, visiting two landscapes in one
trip, placing a block while tiny, growing back and shrinking again.

Only the eighth expedition requires the Lava Sea, and its stamp requires **Fire Resistance**. Shrink on
dry ground nearby, drink the potion and build a cobblestone bridge over the lava. Pause on the bridge
while the effect is active. You can earn all five original advancements without going near lava.

### Flying over camp

Both sails work only while you're tiny in a loaded, mapped part of the Cubic Overworld. They need
no fuel. With a **Petal Sail**, hold **Use** before stepping off a ledge or while falling. Look where
you want to go. Turning steers you, and looking up won't make you climb. Keep holding the same
sail as you cross a terrace. It folds when you land and opens again at the next drop. If you
brush a vine in midair, keep holding. The sail reopens once you're falling in clear air.

With a **Sun Sail**, press **Use** on solid ground with two clear blocks above your head. You get
one upward push. Keep holding to glide all the way to the ground. You can't launch in midair, and
holding through landing won't launch you again. Each launch starts a **four-second cooldown (80 ticks)**
across all your Sun Sails. You can still start a glide during that time. To launch again, release
Use and press it again on solid ground after the cooldown.

**Hold until you land.** If you release Use or switch hands during a glide, normal fall damage
resumes from that height. You can glide between adjoining regions, but the sail closes if the game
has to transfer you or you change size. Sails won't open in liquid, on a mount, while climbing or
during other flight.

Your journal sets the launch height, even on a borrowed sail. Finish chapters in any order. Only
chapters with all four stamps count.

| Complete chapters | Sun Sail launch |
|---|---|
| 0–1 | Short hop |
| 2–3 | Higher launch |
| 4–7 | Maximum lift |
| All 8 (32 stamps) | Same maximum lift with a prismatic trail only you see |

For your second chapter after Open Country, try **Canyon Country**. Lay out red sand, sandstone,
red sandstone and terracotta at full size. Survey all four while tiny for a higher launch. You can
reach maximum lift without visiting the Lava Sea.

### Finding your way back

While tiny, crouch and use the ray on a **Field Lantern** or a standing or wall banner. This marks
camp without changing size or starting a cooldown. Hold that ray in either hand to see the compass.
A lantern gives you an amber marker. The compass measures distance in normal blocks at full size and
small blocks when tiny. The needle only points in the Overworld. The ray won't teleport you to the mark.

Each ray remembers one spot. Give it to another player and the mark goes with it. Repeat the gesture
on the same marker to clear it, or mark another spot to move it. Breaking the marker leaves the mark
in place. To clear it, put the lantern or a banner of the original colour back in the same spot and
mark it again. You can place a lantern at either size and break it to get one lantern back.

### Room to grow

The ray checks the floor and headroom, and can move you up to one normal block sideways to grow. If it
can't find a safe spot, move away from low ceilings, water or hazards and try again.

In Survival and Adventure, you can't change size with the ray while your head is underwater, you're in
lava or you're on fire. After a mob or another player hits you, wait about five seconds before trying again.
A refusal won't start the cooldown. During a trip, you stop falling and ordinary damage pauses, including
damage from poison and Wither. The effects themselves keep counting down.

### Lost your ray?

While tiny in **Survival or Adventure**, empty both hands, look straight up and hold crouch for three
seconds. Keep looking up until the countdown ends. Letting go or looking away resets it. A ray anywhere
in your inventory or on the inventory cursor blocks the gesture. Rescue uses the same landing checks as
the ray and gives you no replacement item. If there's no room to grow, release crouch before trying
again. In Creative, take another ray from the inventory.

If you disconnect halfway through a change, rejoin and let the ground load. Microcosm checks for room to
restore full size nearby. If that fails in the Cubic Overworld, it looks for safe ground near world spawn.
An ordinary logout while exploring leaves you in the small world.

### Digging and building

Choose your ground at full size. Put down stone for a mine or sand for a glassworks. Stone Peaks
can hide coal and iron ore. Bring a stone pickaxe or better for the iron. Generated terrain gives
real vanilla drops under the usual Survival tool rules, and you keep what you gather when you grow.

In Survival or Creative, you can build with ordinary blocks, fill chests, craft, smelt, farm or wire
up redstone. The world saves your work like any other build. A city on one block has no separate
size limit.

### How it is kept

The small world is far too big to keep whole (one block of the normal world is two million small blocks), so it is
kept in a hidden part of the same Cubic world and handed out as it is needed: the first time anyone shrinks
somewhere, a piece 2,048 normal blocks wide and long and 256 high gets its place there (the normal heights -64 to
191 are one piece). Pieces next to each other join into one unbroken stretch of real blocks. Which piece is where is
saved with the world, in `microcosm-slots.txt`.

When someone changes a normal block, the untouched terrain it supplies can change too. Loaded 16×16×16
cubes around a player wait until everyone moves clear. The surrounding terrain can change immediately.
Chunks3 never regenerates edited cubes or cubes with block entities such as chests. Replacing the
full-size block won't refill a tunnel or regrow harvested bells in an edited cube.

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

Before you shrink, look for tiny trees and gardens of Dewbells and Sunbells on nearby blocks. You can watch
small players move among them and see their builds at 1/128 scale. A 50-block tower is about as tall as a flower.
The model keeps up to 32,768 changes per normal block space. The full build stays in the small world.

From below, the players, mobs and dropped things of the normal world are giants: seen, and felt when they walk by.
A giant can sweep you sideways without hurting you on level ground. A fall off a cliff still hurts.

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

A full-size ore block becomes ordinary rock and a diamond block becomes light blue concrete. A
full-size Field Lantern takes its shape in unlit orange terracotta when you shrink.

## Settings

Edit `config/microcosm.properties` after the first launch and restart the game or server. Options default to
`true` except `lens_edges` and `vanilla_friendly`. Set `vanilla_friendly=true` to turn off the extras on that
installation. On a dedicated server, each player still controls their own client effects. The ray, journal,
compass marks, sails, rescue gesture, landscape names, advancements and real terrain still work in a
Cubic Overworld. Turn off `dust_motes` to hide the flower motes and prismatic launch trail.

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
