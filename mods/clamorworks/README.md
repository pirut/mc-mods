# Clamorworks

Build a factory. Keep it quiet, or defend it.

Belts, arms and machines turn ore into parts and parts into punch cards. Cards buy research, research unlocks bigger
machines. Every machine makes noise, called **Din**. Din spreads over the land, and where it gets loud it wakes the
**Skarn**: living rock that walks to the noise and takes it apart.

Minecraft 1.21.1, NeoForge and Fabric. Needs [Pirut Lib](../pirutlib); on Fabric also Fabric API.
Install it on the server and on every player's game.

## Start playing

1. **Find lodes.** Flat patches of iron, copper, coal and stone at the surface. A lode block gives a lot before it is
   spent. Mine the first ore by hand.
2. **Make cogs.** 3 iron ingots and 1 coal in a crafting table make 4. Most early recipes start with them, and the
   recipe book shows each one as soon as you hold a part of it.
3. **Burner drill on a lode, coal in it.** It hands ore out of its front. Put a **stone belt** there.
4. **Burner arm, stone kiln, burner arm, chest.** An arm takes from behind it and puts down in front of it. Now you
   have ingots without lifting a finger, except for coal: a belt with ore in one lane and coal in the other fixes that.
5. **Steam.** An **intake pump** at water, a **boiler** with coal, a **steam engine**, pipes between them. One pump
   feeds three boilers. **Line posts** carry the power.
6. **Stone fabricator.** Pick *Brass Card* on its screen and feed it copper, iron and coal with **swing arms**.
7. **Reckoner.** Bring it the cards, open the loom (the research board) and pick something. *Opening Bars* comes first.
8. **Listen.** Hold a **tuning fork** to see the Din, sneak and use it for the map. There are no geodes near the world's
   spawn. Further out, put **bolt turrets** and **bulwarks** between the nearest geode and your works, and keep clips in the turrets.

The long goal is the **great bell**: sixty castings, a lot of power, one note, and the Skarn sleep for three days.

## Controls

- Belts run the way you look. Hold the button and walk to draw a line; turn and it curves. Place the next belt one
  block higher or lower and it slopes.
- Right-click a belt with an item to put it on, with an empty hand to take one off. A higher tier of belt replaces a lower one in place.
- Items dropped on a belt ride along. So do you, unless you sneak.
- An arm puts items on the far lane of a belt.
- **Spanner**: turns a block. Sneak and use to pick it up with its contents.
- Use an item on a **divider** to send that item straight on and the rest to the sides. Use one on a **quick arm** to move only that.
- Power poles wire themselves. Use one to see how the network is doing.
- Hoppers, chests and comparators work with the machines.

## Blocks

| Block | What it does |
| --- | --- |
| Stone, Iron, Diamond Belt | 10, 20, 40 items a second, two lanes |
| Stone, Iron, Diamond Dive | takes a belt underground, up to 4, 6, 8 blocks |
| Stone, Iron, Diamond Divider | one belt in, three out |
| Burner, Swing, Long, Quick Arm | moves items. Burns fuel; runs on power; reaches two blocks; twice as fast, with a filter |
| Line Post, Pylon | power within 3 or 5 blocks, wires up to 8 or 20 |
| Pipe, Tank | one fluid per connected run |
| Burner Drill, Bore | mines the lode below, 3 by 3 on fuel or 5 by 5 on power |
| Stone Kiln, Arc Kiln | smelts, on fuel or on power and 2.5 times as fast |
| Stone, Iron, Diamond Fabricator | makes one chosen recipe, at half, full, double speed |
| Intake Pump, Boiler, Steam Engine | water, steam, 60 power |
| Sunplate, Flywheel | 6 power by day; stores 2000 |
| Seep Jack, Still, Mixer | crude from a seep, then tar and vapor, then resin, sulfur, acid |
| Reckoner | eats punch cards, does research |
| Bulwark, Felt Panel | wall; soaks up Din |
| Bolt Turret, Lens Turret | shoots clips; burns with light, 20 power |
| Great Bell | the end |

Found in the world: iron, copper, coal and stone lodes, seeps, and geodes.

## Din

- Each machine makes Din while it works. Bores and seep jacks are the loudest, apart from the bell. Sunplates are silent.
- Din belongs to a chunk. It spreads to the chunks around, and fades.
- Leaves, snow, moss and wool soak it up. So do **felt panels**, which are made for it. A factory in a forest carries less far than one on a plain.
- A **geode** in a chunk with 5 Din or more takes some in. When it is full, the ground beside it shakes for ten
  seconds and a wave comes out. It heads for the loudest works near it.
- The more Din geodes take in, the more awake the Skarn are, for good: **Slate**, **Clay**, **Chalk**, then **Obsidian**.
  Later grades are tougher and come in larger groups.
- Break a geode and it is gone, but the others sleep a little lighter.

Four kinds come: the small quick **chipper**, the **ram** that charges, the **lobber** that throws shards from afar, and the
**monolith**, a walking arch.

To play without them, set `skarn=false` in `config/clamorworks.properties`, or play on Peaceful.

## Commands

For operators.

| Command | |
| --- | --- |
| `/clamorworks demo` | builds a working factory in front of you, about 100 by 80 blocks. **It clears everything in the way.** |
| `/clamorworks demo check` | says how that factory is running |
| `/clamorworks zoo` | every kind of Skarn in every grade, standing still |
| `/clamorworks wave <count> [grade]` | sends Skarn to where you stand. Grade 0 to 3 |
| `/clamorworks tech all`, `none`, `<id>` | research: everything, nothing, or one with all it needs |
| `/clamorworks din` | the Din here, how awake the Skarn are, the nearest geode |

## Known gaps

<!-- For the lead to fill in before release. -->

## For developers

- [docs/SPEC.md](docs/SPEC.md) is the blueprint: content, model format, code layout.
- `python3 tools/gen/build_all.py` writes every generated asset and data file (Pillow and a JDK needed). Recipes come from
  `core/Recipes.java`; names and tips from `tools/gen/data.py`.
- The **Clamorworks screenshots** workflow (label `screenshots:clamorworks`, or by hand) runs the demo in a real client and on a
  dedicated server, checks that it works and saves pictures of everything.
