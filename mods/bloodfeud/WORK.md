# Visible work: miners

The blueprint's F8 asks for packs whose work the player can see: the strategic layer decides *what* (dig, build), the
game has mobs do it, the progress is kept in the pack, and getting in the way has real consequences. Builders already
do this (beta.2: a crew walks to each spot and puts the block; killing it stalls the build, whose progress is saved).
This part adds the miners. Choices behind it: DECISIONS.md, D-38.

## The rule in one paragraph

What a pack's ground gives in stone, ore and rare ore no longer goes straight into its stores: it is dug out *at the
face* (`Pack.face`), and must be brought home. While a player can see a pack's settlement, a few of its grunts go out
as miners, walk to real stone or ore near the camp, dig (an animation only: no block is ever removed or changed), and
carry what they dug home. A miner carries its load (`Pack.loads`) until it is home; killed on the way, it drops the
load where it falls and the pack has lost it. Whatever nobody carried home is brought home off screen at the start of
the next night, so a pack nobody watches gets the same stores as before, one night later.

## Engine (`feud/`, no Minecraft)

- **Night.** In a strategic pack's night (`Feud.growStrategic`), first everything still at the face is brought home
  (credited to the stores, so the caps apply as before). Then the night's stone, ore and rare ore income (after a
  vassal's tribute, which still goes straight to its King) goes to the face. Food and water go to the stores as
  before.
- **Loads.** `Feud.dig(pack, miner, resource, amount)` moves up to `amount` from the face into that miner's load and
  returns what it moved; a load holds at most `Feud.LOAD` (1.0) in all. `Feud.delivered(pack, miner)` puts the load in
  the stores. `Feud.loadLost(pack, miner)` takes the load out of the pack and returns it (the game drops it).
  `Feud.loadBack(pack, miner)` returns it to the face (a miner that left without dying). Each conserves the material:
  `stores + face + loads` changes only by what is delivered over the store cap or lost.
- **What to dig.** `Feud.digFor(pack)`: among stone, ore and rare ore with at least `Feud.DIG_MIN` (0.05) at the face,
  the one the pack lacks most, `max(0, want − stores) / want` with `Tuning.want`; ties go to the larger face, then to
  the resource order. None when nothing is at the face. The pack's mind says what its miners dig and why.
- **Saved** in `FeudData` under "strategy" as `face`, with every load out added to it: no miner survives a restart
  (see Game), so what they carried is back at the face after a load. Optional: a save without it loads with an empty
  face (INV-8).
- **Strategy off:** nothing changes. The legacy night has no resources, so no face, no miners (INV-3).

## Game (`game/Miners.java`)

- **When.** Once a second, for each pack with a settlement standing (built tier ≥ 1, not ruined), not on the move, with
  something to dig (`digFor`), whose site a player can see (the same test as the builders, `CampBuilder.Sight`; the
  bridge's `sight watchers` sets both).
- **Crew.** Up to 2 miners (3 from a Stronghold), never more than a third of its grunts, at least one grunt left home.
  They are the pack's own grunts, hired like builders: no loot, no experience, no burning in the sun, kept from
  despawning, tagged `bloodfeud.miner`, a pickaxe in hand (iron from a Stronghold, stone before).
- **Face.** A real block near home, natural stone for stone (`#base_stone_overworld`, `#base_stone_nether`) and ore
  for ore and rare ore (iron, copper and coal ores for ore; gold, lapis, redstone, diamond and emerald ores for rare
  ore), with a free side a mob can stand at. It is looked for a few columns a tick, on loaded ground only, nearest
  first: every column from 8 to 40 blocks of home, then, out to 96 blocks, one column in 3 each way (natural faces,
  cliffs and cave mouths, come in clusters; a lone face less than 3 blocks wide out there may be missed). At most
  `SCAN_COLUMNS_PER_TICK` (8) columns a tick for every pack together, shared in turn (a pack alone uses all 8); each
  column is read from the surface down 16 blocks, and a block is only checked for room to stand beside it if one of
  its sides is open (D-41). After reading them all, a pack rests its search a minute before it reads them again.
- **Which face.** The nearest of the kind the pack digs. Without that kind within 40 blocks, a stone face within 40
  beats ore farther out (a seam behind the rock); with nothing at all within 40 blocks, the miners go out to 96.
  Without any face they don't go out.
- **A shift.** Walk to the face (giving it up after 30 s plus 0.6 s a block of the way, or after 3 asks for a path
  that found none). Paths are asked for at most 2 a tick for every miner together (D-41). Dig: face the block,
  swing every 10 ticks, show cracks growing on it (`destroyBlockProgress`, cleared after) and its hit sound, and take
  `DIG_PER_SECOND` (0.1) from the face into the load each second, until the load is full or the face empty. Walk home
  (within 4 blocks of the home column) and deliver; a miner that can't get home within three times that walk, or
  finds no path 3 times, delivers anyway. Then dig again or, with nothing left, go back into the pack.
- **Leaving.** A miner whose site nobody has seen for 30 s, or which is unloaded, leaves the world and its load goes
  back to the face. At server stop every miner leaves this way, and an untracked mob with the miner tag found at load
  is removed.
- **Death.** A miner's death (any cause) drops its load as items where it died: 8 cobblestone a unit of stone, 2 raw
  iron a unit of ore, 1 diamond a unit of rare ore, the fraction rounded by chance. The pack loses the load; it also
  loses the grunt, and a player who killed it is remembered, as with any member.
- **Seen.** `/bloodfeud bridge mine` (bridge servers): per pack, the face, what it digs, miners out and their loads.

## Acceptance criteria

- **AC-27 Conservation (engine).** Over many nights with random digs, deliveries, returns and losses, for every pack
  and resource, `stores + face + loads` equals what the ground gave, less wear, upkeep and spending, less what went
  over the cap, less what was lost, to 1e-9. With no miners at all, after each night's settling the stores hold what
  they would without the face, one night later.
- **AC-28 What to dig (engine).** A pack short of ore digs ore before stone even with more stone at the face; with
  nothing at the face it digs nothing.
- **AC-29 Visible and harmless (game).** On a site a player can see, a pack with material at its face sends miners
  within 10 s; they reach a face of the right kind and dig; their loads reach the stores (stores up, face down); no
  block in the 81 × 81 area round the home changed.
- **AC-30 Getting in the way (game).** Killing a miner that carries a load drops that load as items at its feet, and
  the pack's `stores + face + loads` falls by that load. A miner that leaves without dying (site out of sight, server
  stop) loses nothing: its load is back at the face.
- **AC-31 Progress kept (game).** A load out when the server stops is back at the face after the restart, and the
  pack's miners go out again.
- **AC-32 Cost (game).** With 20 packs mining in sight at once, the mod's part of the tick keeps p95 under 5 ms (the
  C0.3 gate), and no tick reads more than `SCAN_COLUMNS_PER_TICK` columns for faces.
- **AC-33 Far faces (game).** A settled pack with nothing to dig within 40 blocks of home and a face 64 blocks out
  sends a miner there and gets its load home, with no block changed at the face.
- **Unchanged.** The existing tests pass. Saves without `face` or `loads` load (INV-8). With the strategy off there are
  no miners (INV-3).
