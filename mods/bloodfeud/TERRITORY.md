# Organic territory

A pack's ground stops being a circle round its home (D-5, A4). It is a set of chunks it has won, grown out from home
across the land the way the land allows: along valleys and coasts, stopped by mountains, wide rivers and the sea,
drawn toward water, ore and game, pushed back by stronger neighbours. Its borders are marked in the world, block by
block, and they move: a pack that grows reaches further, one that loses a raid loses ground, one that weakens shrinks
at the edges. Choices behind it: DECISIONS.md, D-44.

This is the first of three parts the user chose to do before the Vendettas and the war room:

1. **Territory** (this file).
2. **Works by biome** inside it: farms, pens, fisheries, lumber, built with real blocks by the builders.
3. **Crafts**: what a pack can make once it has the land and the stores for it (forge, granary, walls, siege).

## The model (engine, `feud/territory/`, no Minecraft)

- **Cells.** A cell is one chunk (16 × 16 blocks), keyed by dimension and chunk x, z. A cell belongs to at most one
  pack.
- **What a cell is.** `CellInfo`: the cost to cross it (plains and forest cheap; hills dearer; mountains, wide rivers,
  deep water and lava very dear or closed) and what it gives (food, water, stone, ore, rare ore, as the yields do
  now). The game reads it from the biomes and the ground's height, away from the server thread and without loading
  chunks (the same sampling as `BiomeTerrain`, D-5, D-23), and keeps it; until a cell is read it counts as closed.
- **Power.** Each pack projects `power = f(grunts, Brutes, settlement level, fame)`. Its **reach** is how far, in
  crossing cost, that power carries from its home cell. A cell's **influence** for a pack is its power less the
  cheapest crossing cost from home to it (Dijkstra over cells, stopped at the reach), plus a pull for what the cell
  gives that the pack lacks.
- **Growth, once a night.** A pack claims the cells next to its ground where its influence is positive and higher
  than anyone else's, a few cells a night (it grows, it doesn't jump). A cell held by another pack goes over only if
  the newcomer's influence beats the holder's by a margin (no flicker at even borders). Cells beyond its reach, or cut
  off from home, are let go. A pack holds at most `maxCells` cells.
- **War.** A raid won takes the defender's border cells nearest the attacker. A pack that loses ground, or sees a
  neighbour grow into it, remembers it (a new `Tie` event). A vassal's ground stays its own; a King's power reaches
  through its vassals' ground.
- **What ground is worth.** A pack's yields are the sum of what its cells give (with diminishing returns), not a sample
  of a circle. Crowding (`Tuning.crowd`) is replaced by the competition for cells.
- **Deterministic.** Everything comes from the saved state, the cells' info and the engine's seeded random; ties go to
  the holder, then to the lower pack id.
- **Saved.** Each pack's cells, compactly (INV-8: a save without them starts every pack on its home cell and grows from
  there). With the strategy off, nothing changes: packs keep the old radius (INV-3).

## The game

- **Border markers.** A marker on each border chunk, at most one per chunk, at a natural surface spot near the chunk's
  outer side: the family's pillar block, a fence and a standing banner in the pack's colour. Never on or within two
  blocks of anything a player built (only natural ground round it). They go up as their ground is loaded. When a cell changes hands its marker is taken down
  and the new holder's goes up; markers are recorded like a settlement's placed blocks, so only the pack's own are ever
  removed.
- **Entering.** Walking into a pack's ground shows "Terra do Clã da Ravina Musgosa" on the action bar (once a minute).
- **Seen.** The Map of the Feuds and the Ledger screen draw each known pack's cells in its colour.
- **Works and patrols.** Miners, and later the works by biome, work inside the pack's own cells. Patrols roam its
  ground, not a radius.

## As built (D-45)

Three things came out differently from the design above, each for a measured reason:

- **Reading the land.** A cell is read from the noise world generation picks biomes with, not from the ground's
  height: its biome (what it gives, and rivers, mountains, hills, forests, swamps, oceans), and three climate values,
  continentalness (sea or land: the deep sea is closed, the sea dear), erosion (low is rugged ground) and peaks and
  valleys (ridges). Asking the generator for heights cost about 11 ms a chunk; this costs about 28 µs, and a pack's
  whole surroundings are read within the first night.
- **Distances.** Steps go in eight directions (a diagonal costs the square root of 2, and only between two open
  cells), so even ground spreads round instead of in a diamond; each pack's distances are kept from night to night,
  worked out a little beyond its power, and only worked out again when its home, the known land or its power past
  that margin change.
- **Markers.** They go up and come down only on loaded ground, read straight from the loaded chunk: players load the
  ground round them, so markers stand before anyone can see that far. No ground is loaded for them.

- **Settling in.** A pack with next to no ground (under 20 chunks: new, or from a world before territory) takes its
  first share by day, as soon as its land is read: ring after ring, up to 40 chunks, as far as the land and its power
  allow (`Feud.settleIn`, every 10 seconds near players, a few tries each). Its ground shows the day it settles,
  not a chunk a night. After that it grows by night as above.

And the numbers the economy settled on (Tuning): a pack's yields are what its cells give on average, times
`cells / 400` kept between 0.25 and 1.2; crowding no longer cuts income (the fight for cells does that now); a
neighbour's rich land at the border draws raids with the weight of a raid's own gain (`wGround` 1.6).

## Acceptance criteria

- **AC-34 Organic (engine).** On even ground a pack's territory is close to round; with a ridge or a wide river across
  it, it doesn't cross while it has cheaper ground (it fills the valley first); two packs of equal power on different
  ground end with different shapes. Measured: the shape's irregularity (perimeter against a circle of the same area)
  is higher on varied ground than on even ground.
- **AC-35 Power projects (engine).** A stronger pack ends with more cells; a pack that loses grunts or a raid loses
  border cells; at a border between equals nothing changes hands night after night (no flicker over 100 nights).
- **AC-36 One holder, same history (engine).** No cell has two holders; every pack's ground is connected to its home;
  the same seed gives the same map.
- **AC-37 Cost (engine and game).** With 1000 packs awake, a night's territory update stays within the strategic
  layer's budget (F7, AC-26), off the server thread; cell reads never load a chunk; the server thread's part stays
  under the C0.3 gate (p95 < 5 ms).
- **AC-38 Kept (game).** Territories survive a real restart unchanged; an old world without them loads and its packs
  grow from home.
- **AC-39 Marked (game).** In a real world, border cells in sight get markers within a minute; none on or next to a
  player's block; a cell taken by another pack swaps markers; no marker is left for ground the pack no longer holds.
- **AC-40 Ground matters (engine, lab).** Yields follow the cells held; on varied ground, border cells with what a
  neighbour lacks are fought over more than others (raids and pacts aimed at them), against an ablation with
  even ground.
- **Unchanged.** The existing tests pass, with the territory on and off; the strategy off plays the original feud.

## Order of work

1. **T1 Engine:** cells, info, power, growth, war, saving; tests AC-34 to AC-36 and the engine side of AC-37, AC-40.
2. **T2 Reading the ground:** `CellInfo` from biomes and height off the server thread; yields from cells; the economy
   recalibrated in the lab (D-19).
3. **T3 Markers** in the world (AC-39), off-screen too; restart (AC-38).
4. **T4 Seeing it:** map, Ledger screen, entering message, patrols in the ground.
