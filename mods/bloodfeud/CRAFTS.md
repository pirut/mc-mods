# Crafts

The third of the three parts the user chose before the Vendettas and the war room (TERRITORY.md, WORKSITES.md): what a
pack makes once it has the land and the stores for it. A settled pack raises **craft halls** on chunks of its ground
near its settlement, with real blocks, as it raises worksites: a **granary**, a **tannery and loom**, a **forge**, and
**watchtowers**. They turn what its land gives into strength you can see: grunts in dyed leather or iron, Brutes better
armed, stores that last, a settlement that holds out against raids. Pens now also give **leather** (cows) and **wool**
(sheep), two new resources. Players can rob the halls and wreck them; the pack loses what they give until it mends
them, and remembers who did it. Choices behind it: DECISIONS.md, D-49.

## The user's choices

- All four crafts: forge, granary, tannery and loom, walls and towers.
- **Leather** and **wool** are new resources (seventh and eighth), from pens.
- Crafts are **built as worksites** on the pack's ground, near its settlement, with real blocks, and worked by its
  grunts in sight.
- Players can **rob and wreck** them, as worksites.

## Engine (`feud/`, no Minecraft)

- **Leather and wool.** `Resource.LEATHER` and `Resource.WOOL`, appended (indexes 6 and 7). No ground gives them: only
  pens do, by their animal (cows leather, sheep wool, pigs and chickens more food). Wanted (`wantLeather`, `wantWool`),
  traded and looted like the rest. Kept, like wood, only where worksites are (with territory off, nothing changes:
  INV-3).
- **Craft halls are worksites** of four new kinds (`Worksite.Kind`, appended): `GRANARY`, `TANNERY`, `FORGE`, `TOWER`.
  They share everything worksites have (being built, condition, stock, robbery, wrecks, repair, going with their
  chunk, saving), with three differences:
  - **Where:** on a chunk of the pack's own ground three chunks from its settlement, nearest first (the settlement
    itself grows over the chunks round home, up to a town's 29 blocks); no land suits them more than another.
  - **When:** each needs a settlement level and its cost: granary from a camp; tannery and forge from an outpost;
    towers from an outpost (2) and a stronghold (4). One hall of each kind, towers aside.
  - **Counted apart** from farms, pens, fisheries and lumber camps: halls don't take a worksite's place.
  - Choosing a hall is part of the night's worksite choice: a hall the pack can have and pay for comes first when
    what it gives is what the pack needs most (a granary when its stores overflow or it starves; a forge or tannery
    when it has the ore, leather or wool for them and grunts to arm; towers when neighbours have raided it).
- **What each does,** while whole (half standing or less, it does nothing):
  - *Granary:* the pack's store caps rise by half; its food rots less.
  - *Tannery and loom:* each night it turns leather and wool into armour for grunts (`Pack.armoured`), a set at a
    time, as far as the pack has grunts without one.
  - *Forge:* each night it turns ore and wood into weapons for grunts (`Pack.armed`), and with a tannery's leather
    into heavier armour; with rare ore it arms the Boss.
  - *Towers:* a pack defending at home is stronger by a share per tower (at most four).
- **Strength.** Armed and armoured grunts count for more in raids (`Feud.strength`); a grunt lost takes its kit with
  it (the kit counts never pass the grunts). With worksites off, no pack has kit, so strength is as before.
- **Robbed.** A hall's barrel holds a share of what the pack keeps for that craft (grain, hides and wool, iron): taking
  from it takes from the pack's stores. Wrecks and repair as worksites.
- **Saved:** the kit counts, with every pack (INV-8: old saves have none).

## Game

- **Blueprints**, in the family's palette with the pack's banner: *granary*, a timber barn on a stone footing with hay
  and barrels; *tannery and loom*, an open shed with drying racks (fences and leather-coloured carpets), a loom and a
  cauldron; *forge*, a stone hearth with a blast furnace, an anvil, a grindstone and a chimney; *watchtower*, a
  timber tower with a lookout platform and a ladder. Built, levelled and mended as worksites.
- **Workers** in sight: a smith at the anvil (sparks and the anvil's ring), a tanner at the racks, a lookout on each
  tower (a grunt standing guard, who calls out when a player comes near).
- **Seen in the fight.** A pack's grunts come out in its kit: with armour from the tannery, dyed leather in the pack's
  colour; with the forge's, chainmail and iron; with its weapons, stone then iron swords and axes. Its Brutes are a
  tier better armed with a forge.
- **Seen in the Ledger:** the map marks the halls; the pack's mind says what it has and makes.

## As built (D-50)

- **Clear of the settlement.** No worksite or hall stands within 32 blocks of the settlement's middle (a town's 29,
  and a margin), so a settlement growing never builds over one; land worksites start from the second ring of chunks,
  halls go in the third.
- **Keepers.** A hall's keeper carries nothing; it is there to be seen at work. The lookout goes straight up its
  tower from the foot of the ladder.
- **Measured** on a real server (10 outposts, 5 nights): 29 halls standing, grunts in their pack's armour, the mod's
  part of the tick at 1.24 ms (p95).

## Acceptance criteria

- **AC-49 Leather and wool (engine).** Pens with cows give leather, with sheep wool; both conserve like the other
  resources; old saves load with none.
- **AC-50 Halls chosen and built (engine).** A pack that can pay for a hall and needs it builds it near its settlement,
  at the right level; never two of a kind (towers aside); same seed, same choices.
- **AC-51 What halls do (engine).** A granary raises the caps; a tannery and a forge kit grunts only as far as the
  stores go and never past the grunts; towers make the pack stronger at home; a hall half wrecked does nothing.
- **AC-52 Strength (engine, lab).** Kitted packs win more raids than the same packs without kit; with worksites off,
  strength and the legacy feud are unchanged (LegacyEquivalenceTest).
- **AC-53 Built and worked (game).** Halls stand on real ground, survive a restart; smiths and tanners work in sight.
- **AC-54 Seen (game).** A kitted pack's grunts spawn in its kit.
- **AC-55 Economy (lab).** With crafts, packs grow, build and deal with each other in measure (D-47).
- **Unchanged:** the existing tests pass; strategy or territory off plays as before.

## Order of work

1. **C1 Engine:** leather and wool, the hall kinds, choosing, effects, kit, strength, saving; tests AC-49 to AC-52;
   the lab (AC-55).
2. **C2 In the world:** blueprints, workers, kit on the grunts, the Ledger; game tests and a bridge scenario (AC-53,
   AC-54).
