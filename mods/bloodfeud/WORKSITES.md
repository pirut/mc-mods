# Works by biome

The second of the three parts the user chose before the Vendettas and the war room (TERRITORY.md): what a pack makes
of the ground it holds. A pack builds **worksites** on its own chunks, each where the land suits it: **farms** on open
fertile ground, **pens** with real animals on grassland, **fisheries** on coasts, rivers and lakes, and **lumber camps**
in forests. They are built with real blocks by the pack's builders, worked by its grunts in front of the player, and
they feed the pack: food from farms, pens and fisheries, and a new resource, **wood**, from the lumber camps. Players
can rob them (crops, animals, what is kept in their barrels) and wreck them; the pack loses what they give until it
repairs them, and it remembers who did it. Choices behind it: DECISIONS.md, D-46.

## The user's choices

- All four works in this part: farms, pens, fisheries, lumber camps.
- **Wood** is a sixth resource. Settlements and worksites cost wood; a pack without forest has to trade or fight for it.
- Workers **change real blocks**, nature included: farmers harvest and replant their crops, lumberjacks fell real trees
  on the pack's ground and plant a sapling where each stood.
- Players can **rob and wreck** worksites: the pack loses what the worksite gives until it repairs it, remembers the
  player and may come for revenge; a worker killed on the way home drops its load, as a miner does.

## Engine (`feud/`, no Minecraft)

- **Wood.** `Resource.WOOD`, appended (index 5: the save order is kept). The ground gives some (deadfall, foraging)
  everywhere trees grow; lumber camps give most of it. Uses: a settlement level costs wood
  (`Tuning.woodPerTier` × level), a settlement wears wood (`woodWear` × level a night), a worksite costs wood to build
  and to repair. Packs want it (`wantWood`), trade it and loot it like the other resources.
- **What a cell suits.** `CellInfo` gains the works the cell suits, as a strength per kind (0 = not at all, 1 = typical
  land for it, up to 2), read from the biome (and, for fisheries, the water in it): farms on plains, meadows, savanna
  and the edges of forests, with less on cold or dry land; pens on plains, meadows, savanna and windswept hills;
  fisheries on rivers, beaches, shallow seas, swamps; lumber camps in every forest, taiga and jungle, and the
  Nether's crimson and warped forests (nether wart farms on the Nether's soul ground). The lab's `NoiseGround`
  gives the same from its noise.
- **A worksite.** `Worksite`: kind, the chunk it stands on, how far it is built (`built`, 0 to 1), its state
  (`condition`, 0 to 1: what is left standing of it), what it holds waiting to be carried home (`stock`, per
  resource, like the miners' face), and for a pen its herd. It belongs to the pack that holds its chunk.
- **Choosing.** Once a night, after its income, a settled pack with fewer worksites than its settlement allows
  (camp 1, outpost 2, stronghold 4, town 6) and none being built, and with the wood, stone and food the kind costs,
  starts one: the kind whose resource it lacks most (`want − stores`) times how well its best free chunk suits it, on
  that chunk (the nearest to home among the best; never its home chunk, never a chunk that already has one, never one
  the game found no room on). Deterministic: ties go to the kind order, then the nearer chunk, then the lower key.
- **Building.** A worksite under way gets `buildPerNight` a night off screen; while the game builds it in front of a
  player, it moves by the blocks put down. Built, it yields; under way, it doesn't.
- **What it gives.** Each night a built worksite puts into its `stock`: its kind's base yield × how well its chunk
  suits it × its condition (a pen also × herd / herd size). Farms, pens: food; fisheries: food and some water;
  lumber camps: wood. A pen's herd grows by one a night up to its size. What is left in the stock is brought home at
  the start of the next night (as the miners' face): a pack nobody watches gets the same, one night later.
- **Robbed.** `Feud.robbed(pack, site, player, resource, amount)` takes from the stock (or the herd) what a player
  took, and the pack remembers it (a `Tie` event against the player, a line in its chronicle).
- **Wrecked.** `Feud.wrecked(pack, site, player, left)` sets its condition to what is left of it; below half it
  gives nothing. The pack remembers the player. Repair: a worksite not whole is mended by `repairPerNight` a night,
  at a wood cost for what is mended, if the pack has it.
- **Ground changes hands.** A worksite goes with its chunk: the pack that takes the chunk takes it, stock and all; a
  pack that loses all its ground, or dies, leaves its worksites to the world (forgotten, their blocks left as they
  are).
- **Saved** in `FeudData`, each pack's worksites, compactly. Optional (INV-8): an old save starts with none. Strategy
  off or territory off: no worksites, no wood use (INV-3); wood stays at 0 and nothing asks for it.

## Game (`game/works/`)

- **Where.** When a worksite has no spot yet and its chunk is loaded, the game looks for room in the chunk for its
  blueprint: natural ground (no block a player built within two blocks round it), level enough (farm and pen: the
  ground within one block up or down, levelled when built; fishery: a shore with open water in front of it; lumber
  camp: open ground with trees round it within its pack's ground). None in the chunk: the engine is told
  (`Feud.noRoom`) and chooses another chunk the next night.
- **The blueprints**, in the family's palette (as settlements and markers), with a standing banner in the pack's
  colour:
  - *Farm*, 9 × 9: tilled earth in rows with a water channel, crops by biome (wheat; carrots in cold land; potatoes in
    forest; beetroot in savanna; nether wart on soul sand in the Nether), fence round, a gate, a composter and a
    barrel.
  - *Pen*, 9 × 9: fence and gate, hay, a water trough, a barrel; animals by biome (cows on plains and meadows, sheep on
    hills and cold land, pigs by forests, chickens elsewhere), as many as its herd.
  - *Fishery*: a plank jetty from the shore out over the water, posts, a barrel, a lantern.
  - *Lumber camp*, 7 × 7: a chopping block, log piles, a saw (stonecutter), a barrel, a lean-to roof.
- **Built** block by block, like settlements and markers: by a crew of the pack's grunts walking to each spot while a
  player can see it, a few blocks a tick while its ground is loaded but unseen; never on unloaded ground and no
  ground is loaded for it (D-45). Every block a worksite put down is recorded and saved; taking a worksite down
  (never automatic, only the bridge) takes away only those, as they were put.
- **Barrels show the stock** as real items (wheat, beef, cod, logs): the game keeps the barrel's own items in step
  with the stock, never touching other items a player put in it.
- **Workers**, while a player can see the worksite (the miners' rules: the pack's own grunts, a tool in hand, no loot,
  a path budget shared with the miners, leaving when unseen; at most one worker a worksite, at most a third of the
  grunts out working in all):
  - *Farmers* walk to ripe crops, harvest them (the crop goes back to its first stage: a real block change) and take a
    share of the stock into their load; with nothing ripe they tend the rows.
  - *Herders* walk among the animals and take a share of the stock.
  - *Fishers* stand at the end of the jetty with a rod, cast (splashes, sound) and take a share of the stock.
  - *Lumberjacks* fell real trees on the pack's own ground near the camp: a natural tree (its logs touch natural
    leaves, it stands on earth, nothing a player built within three blocks, at most 64 logs), the whole trunk comes
    down, and a sapling of its kind is planted where it stood. Each tree takes a share of the stock into the load.
    Nothing is cut unseen, and nothing outside the pack's ground.
  - Each carries its load home and delivers it (as a miner); killed, it drops its load as items: wheat or potatoes,
    beef or mutton, cod or salmon, logs.
- **Against them.** A player who breaks a worksite's block wrecks it (the game sees it through a hook on a player
  breaking a block, and checks the recorded blocks of loaded worksites now and then for what went missing by other
  means). Breaking ripe crops, taking from the barrel, and killing or leading away the pen's animals is robbery. The
  missing blocks come back when the pack repairs (crew in sight, quickly unseen).
- **Seen.** The Ledger screen marks each worksite on its chunk; the pack's mind says what it is building and why;
  `/bloodfeud bridge works` (bridge servers) lists worksites, their state and their workers.

## As built (D-47, D-48)

- **Wood only where worksites are.** With territory off (no worksites), settlements cost no wood and wear none: the
  economy is the one before (INV-3).
- **Worksite food counts in the surplus** a settlement needs to grow, the night after it is made.
- **Pens** keep nothing against the fence (hay, trough and barrel stand inside, a block in): an animal that climbs onto
  something by the fence jumps it. Animals are born only once every block of the pen is down.
- **Room** is looked for one spot at a time; a spot whose ground round it isn't loaded is tried again later and doesn't
  count against the chunk.
- **Missing blocks.** Only new losses lower a worksite's condition; blocks still missing after the pack has mended it
  are on their way back (put back quickly unseen, by a crew in sight).
- **Levelled.** Farms, pens and lumber camps take ground that rises or falls up to two blocks: cut above, filled with
  earth below (only where there is nothing solid). No worksite goes up on, or by, another's.
- **Room** is tried spot by spot; a chunk with no room is given up and the pack chooses another the next night.
- **Robbery and wrecks by a player** are seen through a hook on a player breaking a block (`PlayerBreakMixin`): a ripe
  crop is the crop's share of the stock, the barrel everything in it (and a wreck), anything else a wreck. The pack's
  Brutes remember it (new memories `robbed_works`, `wrecked_works`, with lines in both languages).
- **Seen.** The Ledger's map draws a small square on each worksite (faint while it is being built); the pack's mind
  lists its worksites and why it builds the next one.

## Acceptance criteria

- **AC-41 Wood (engine).** Wood flows like the other resources: conservation holds with wood (AC-27 with six
  resources); settlements and worksites spend it; a pack with no forest gets it by trade or raid in the lab more than
  one with forest. An old save loads with no wood and no worksites.
- **AC-42 Choice (engine).** A pack short of food on fertile ground builds a farm; one short of wood near a forest, a
  lumber camp; on a chunk that suits the kind best, nearest home among equals; never where the game found no room;
  same seed, same choices.
- **AC-43 Yield and stock (engine).** A built worksite's yield follows its chunk, condition and herd; its stock reaches
  the stores within a night unwatched; conservation over many nights with robbery and wrecks.
- **AC-44 Built for real (game).** On a real server, a pack's worksites stand within a few minutes of being chosen,
  where the ground is loaded: the right kind on the right ground, never over or by a player's block, every block
  recorded, and they survive a restart (AC-38's way).
- **AC-45 Worked (game).** In sight, workers go out, work and deliver: farmers harvest real crops and replant them,
  lumberjacks fell natural trees on the pack's ground and plant saplings, no block outside a worksite or a felled tree
  changes; a killed worker drops its load.
- **AC-46 Against them (game).** Breaking a worksite's block lowers its condition and is remembered; breaking ripe crops,
  taking from its barrel or killing its animals takes from the stock or herd and is remembered; the pack repairs it.
- **AC-47 Cost (game).** The mod's part of the server tick stays under the C0.3 gate (p95 < 5 ms) with worksites,
  workers and markers busy; no chunk is loaded for them.
- **AC-48 Economy (lab).** With worksites and wood, packs grow, build and deal with each other in measure against the
  economy before (D-19, D-45); worksites are built and used.
- **Unchanged.** The existing tests pass; strategy off or territory off plays as before.

## Order of work

1. **W1 Engine:** wood, what cells suit, worksites (choice, building, yield, stock, herd, robbery, wrecks, repair,
   transfer), saving; tests AC-41 to AC-43; the lab (AC-48).
2. **W2 Built:** sites, blueprints, building (crew and unseen), records, barrels; AC-44.
3. **W3 Worked:** farmers, herders and their animals, fishers, lumberjacks; AC-45.
4. **W4 Against them, and seen:** the break hook, robbery, wreck checks, repair, news and lines in both languages,
   Ledger, bridge scenario on a real server; AC-46, AC-47.
