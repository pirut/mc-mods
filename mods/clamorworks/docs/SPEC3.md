# Clamorworks, part 3: fast rails, honest drones, polish and parity

JR's asks (2027-01-01): trains are really slow; regular track at regular speed and a high-speed track to build for going faster; drones need a running cost, power or
the like, so that nobody uses them for everything; attacks stay brutal without research; then a whole polish and parity pass. SPEC.md and SPEC2.md still hold: look,
originality, vanilla first, plain words, working rules, one owner per system. Nobody but the lead commits, pushes or runs CI.

## Three ways to move things
Each has a job it is best at. The numbers must make that true, and the screens must show it.

| | Good at | Costs |
| --- | --- | --- |
| Belt | a lot, all the time, over short and middle distances | iron once, room, your time. Nothing to run |
| Train | a lot, over long distances | track, stations, a little fuel |
| Drone | a little of everything, to anywhere, and building | power for every block flown, and noise |

## 1. High-speed rail (rail, art-machines)
- New block `high_speed_rail`, "High-Speed Rail": a real rail (straight, curved, sloped), in `minecraft:rails`, vanilla minecarts run on it. Laying it on a plain rail replaces it in place and
  gives the old one back; the upgrade marker and plans do the same. Own tech and recipe (rails, steel, stone, something golden), for the middle of the game.
- Plain rails (powered, detector and activator rails count as plain): top 0.9 blocks a tick (18 a second), sharp bends 0.6. High-speed: top 2.0 (40 a second) before research, sharp bends 1.3. Research multiplies both;
  hard caps 1.2 plain and 3.0 high-speed. A train goes fast only while all of it is on high-speed rail, and brakes in time before plain track.
- It must feel quick everywhere: one engine with two full cars reaches plain top speed in about 4 s, high-speed top in about 9 s. Brakes get stronger to match (a stop from 2.0 in 45-50 blocks). Stations: brisk in, brisk out.
- Better fuel, better pull: coal and charcoal 1.0; fuel brick, blaze rod, lava and better up to 1.3 pull and 1.15 top.
- Routes are chosen by time, not length. Signals, look-ahead, sweeping up Skarn, riders, drawing between ticks and loaded land all hold at 3 blocks a tick.
- A rider sees the speed in blocks a second. The label at the crosshair says what a rail allows.
- Then, in this order: a stop may be marked **only when low on fuel** or only on a signal (skipped otherwise); a **Gun Car** (`gun_car`), a long gun on wheels that fires while its train stands (uses gear's LongGun code).

## 2. What a drone costs (drone)
- Energy is spent per block flown, more with a load: about 18 power per block empty, 30 with a full load. Research makes drones faster and lets them lift more, never cheaper per block by more than a third overall.
- Yardstick, checked in DroneChecks: 10 items a second over 30 blocks costs 110-140 power a tick without research (two steam engines) and never under 60 with everything researched. A chest of odds and ends
  for a builder now and then costs next to nothing.
- Charging is where it is paid: a pad draws about 45 a tick, a full battery takes about 9 s. So pads are a natural limit too: one tower carries about 15 items a second over 30 blocks. Resting drones sip a little.
- Little power: slow charging, then a queue, never a lost drone or item.
- Noise: drones buzz. A tower that flies all the time is about as loud as an ore drill.
- **Show it where the choice is made**: the tower's screen says power now and power per item; a request tag's screen says about how much power one item costs from the nearest supply; the ledger has drones as their own line under power;
  and when one item goes between the same two chests all the time, tower and ledger say so: "Cobblestone: 480 a minute by drone, 96 power. A belt would do it for nothing."
- Drones from the armour dock pay from the armour's cells by the same rule.

## 3. Arms that can load a train (logistics, art-machines)
- New `bulk_arm`, "Bulk Arm": the diamond tier of arms. Takes up to 12 of one kind at a swing, cycle 16 ticks, has a filter, draws real power. Waits a moment for a fuller hand when taking from a belt, never for ever. Shows the pile it carries.
- Research lets every arm carry more: plain arms 1, then 2, then 3; the bulk arm 12, 18, 24. Endless arm speed is not needed.
- **Power poles can be switched**: redstone on a pole, or a cable condition, takes it off the network: its wires go slack and dark, and come back after. A spanner on one pole and then another cuts or joins the wire between them, and that is remembered.

## 4. Knowing things (machines, core, logic)
- **How it's made** (machines): with the cursor on any item in any screen, a key (default H) opens its page: what it is, how it is made (machine, what goes in, what comes out, time, research needed), what it is used for, what it costs to run. Every item on a page can be clicked;
  back, search, and a link to and from the research board. Works for vanilla items that our recipes use. No other mod needed.
- **Advancements** (core): vanilla's own screen, one Clamorworks tab, about 30 steps that lead a new player from the first drill to the Great Bell, each saying plainly what to do next. Generated from one table.
- **Settings** (logic): look at a block, one key copies its settings and another puts them on the next one (defaults C and X, changeable), through `world/Builder`. A recipe copied onto a request tag asks for what the recipe needs.

## 5. The Skarn and the land (skarn, art-skarn, gear)
- **Ore near home**: iron, copper, coal and stone lodes within about 200 blocks of spawn, always, in every seed, on dry land if there is any.
- **Spire** (`spire`), "Skarn Spire": grows at nests and never moves; throws shards far at whoever comes near, in all four grades. Old nests have more. Shelling or a crawler deals with them, a sword hardly does.
- Three tiers of clips: stone, iron, diamond, in name, look and punch. What is there now becomes stone and iron; the diamond clip comes late.
- Attacks stay brutal without research. Don't soften them.
- A **blast charge** can be set into the ground (sneak and use) and goes off under Skarn. An **ember shell** for the blast launcher is the one truly big bang. Muzzle flashes are pixel stars for two frames, not yellow squares.

## 6. Tested for real (platform, reviewers)
- The same picture and check run on a **Fabric** client.
- A demo part `recipes` (not in `all`): every recipe of every machine is made once in a real machine in the game, and the result counted. Same for every furnace recipe.
- Three reviewers who have not seen the code look for bugs: lost or doubled items, bad packets, saving and loading, chunks coming and going, several players, leaks. Owners fix what they find.

## Left out on purpose
Grades of quality for items, other planets and space.
