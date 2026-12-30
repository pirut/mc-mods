# Trade

Packs already trade (D-8): once a night a pack may swap a lot of one resource for a lot of another with a neighbour,
both sides better off, at once and out of sight. With eight resources spread over the land by biome, worksites and
crafts, trade is now worth making real: goods that travel, prices that come from need, routes over the land that
others can tax or rob. Choices behind it: DECISIONS.md, D-51.

## The user's choices

- **Caravans are loaded mules with an escort:** one or two mules with chests, led by the pack's grunts. Kill the
  escort and the mules are yours, with the load in their chests.
- **Prices are barter at a rate:** no money; how much of one resource buys another comes from what each side lacks and
  from who haggles harder.
- **Roads are real blocks** (second phase): a trail of packed earth or gravel along a route used often, only over
  natural ground, never through a player's build.
- Order: caravans and prices first (R1), then routes, roads and tolls (R2), then the player as a trader (R3, after
  the owner's answer on vendettas, pirut/mc-mods#112).

## R1: caravans and prices

### Engine (`feud/`, no Minecraft)

- **The deal.** The strategic layer still decides who trades what with whom (`Action.TRADE`, give and take). The engine
  then settles the terms: the **rate**, how many units of what it gives for one of what it takes, lies between what
  each side would accept, read from how much each lacks each resource (the same diminishing worth the choice uses),
  nearer the greedier side's end. The pack takes `tradeLot` units and pays for them at that rate, as far as its
  stores go. No deal if no rate suits both.
- **A caravan** (`Caravan`) carries the deal: it leaves the buyer's camp with what it pays, walks to the seller's camp,
  hands it over and takes the goods, and walks back. What it carries is out of both packs' stores while it travels
  (the books balance: stores, loads, caravans). It knows its **route**: the cheapest way over the land from camp to
  camp, chunk by chunk, by the same crossing cost as territory (rivers, mountains and the sea cost more; land not read
  yet counts as open ground of middling cost).
- **Travel.** A caravan moves at a walking pace in game time (`caravanSpeed` blocks a minute) whether anyone sees it
  or not; while players see it, the game moves it and tells the engine where it got to. A pack sends at most one
  caravan at a time.
- **Arrival.** At the seller: its payment goes into the seller's stores and the goods out of them (as far as it still
  has them: a seller robbed or starved in the meantime gives less, and the price is kept). Back home: the goods go
  into the buyer's stores. Both sides then take the trade to heart (`Tie.Event.TRADED`), and the chronicles say so.
- **Robbed.** `Feud.caravanRobbed(caravan, player, share)`: a share of the load is gone, and the buyer remembers the
  player (`ROBBED`). **Broken:** the escort dead, the whole load is lost to the pack (it is in the mules' chests for
  whoever killed them), and the buyer remembers the player who did it, harder (`WRECKED_WORKS`' weight).
- **Gone:** a pack that disbands or moves away loses its caravans and what they carry.
- **Saved,** caravans with their route and progress (INV-8: an old save has none). With territory off, trades are
  settled at once as before (INV-3).

### Game (`game/Caravans.java`)

- **In sight**, a caravan is real: one mule a few units of load (two at most), with chests holding the load as items
  (cobblestone, raw iron, diamonds, logs, leather, wool, bread), leashed to the leading grunt; two to four grunts of the
  buyer as its escort, more for a bigger load. They walk the route, waypoint by waypoint (each chunk's middle), on
  loaded ground only; out of sight for half a minute they leave the world and the caravan goes on in the engine.
- **Getting in the way.** Take from a mule's chest while its escort lives and you rob it; kill the escort and the
  caravan is broken: its mules stay, tamed and ownerless, their chests yours. Killing a mule drops its chest.
- **Seen in the Ledger:** caravans on the map, on their route; the pack's mind says what it is buying and at what rate.

### As built (D-52)

- **The price** is the geometric mean of what each side would accept, leaning to the greedier side's end: a plain
  midpoint sat at the buyer's end whenever one side lacked a resource and the other had plenty.
- **Mules** are made with their chest already on (as the game loads a chested mule), on safe ground near the caravan's
  spot, never inside the camp it is leaving.
- **Pace:** 90 blocks a minute out of sight; in sight, the escort walks on to the next waypoint at once.
- **Measured** on a real server: caravans seen on the road with mules and escort, one home with its goods, all kept
  across a restart; the mod's part of the tick at 0.88 ms (p95).

## R2: routes, roads and tolls (after R1)

- Routes used often become roads, cheaper to cross, drawn on the land as trails of real blocks over natural ground.
- A route through a third pack's ground pays it a toll or is robbed by it, as the third pack's character goes: the pack
  astride a crossing grows rich or becomes a target.

## Acceptance criteria (R1)

- **AC-56 Prices (engine).** The rate lies between what each side would accept; the greedier side gets the better end;
  a pack never pays more than it has; no deal when no rate suits both.
- **AC-57 Caravans (engine).** Stores plus caravans conserve every resource through departure, arrival and return;
  robbery and a broken caravan take out exactly what was lost; a pack has at most one caravan out; the route avoids
  closed land; same seed, same caravans.
- **AC-58 Real caravans (game).** In sight, a caravan's mules carry its load in their chests and walk its route with
  their escort; killing the escort leaves the mules and their load; taking from a chest is robbery; caravans survive a
  restart.
- **AC-59 Cost (game).** The mod's part of the tick stays under the C0.3 gate (p95 < 5 ms) with caravans on the road.
- **AC-60 Economy (lab).** With prices and caravans, packs grow and trade in measure (D-47, D-50).
