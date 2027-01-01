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
4. **Burner arm, furnace, burner arm, chest.** An arm takes from behind it and puts down in front of it. Now you
   have ingots without lifting a finger, except for coal: a belt with ore in one lane and coal in the other fixes that.
5. **Steam.** An **water pump** at water, a **boiler** with coal, a **steam engine**, pipes between them. One pump
   feeds three boilers. **Power poles** carry the power.
6. **Stone fabricator.** Pick *Brass Card* on its screen and feed it copper, iron and coal with **swing arms**.
7. **Research desk.** Bring it the cards, open research and pick something. *Opening Bars* comes first.
8. **Listen.** Hold a **tuning fork** to see the Din, sneak and use it for the map. There are no Skarn nests near the world's
   spawn. Further out, put **crossbow turrets** and **reinforced walls** between the nearest nest and your works, and keep clips in the turrets.

The long goal is the **great bell**: sixty castings, a lot of power, one note, and the Skarn sleep for three days.

## Controls

- Belts run the way you look. Hold the button and walk to draw a line; turn and it curves. Place the next belt one
  block higher or lower and it slopes.
- Right-click a belt with an item to put it on, with an empty hand to take one off. A higher tier of belt replaces a lower one in place.
- Items dropped on a belt ride along. So do you, unless you sneak.
- An arm puts items on the far lane of a belt.
- **Spanner**: turns a block. Sneak and use to pick it up with its contents.
- Use an item on a **belt divider** to send that item straight on and the rest to the sides. Use one on a **quick arm** to move only that.
- Power poles wire themselves. Use one to see how the network is doing.
- Hoppers, chests and comparators work with the machines.

## Blocks

| Block | What it does |
| --- | --- |
| Stone, Iron, Diamond Belt | 10, 20, 40 items a second, two lanes |
| Stone, Iron, Diamond Belt Tunnel | takes a belt underground, up to 4, 6, 8 blocks |
| Stone, Iron, Diamond Belt Divider | one belt in, three out |
| Burner, Swing, Long, Quick Arm | moves items. Burns fuel; runs on power; reaches two blocks; twice as fast, with a filter |
| Power Pole, Tall Power Pole | power within 3 or 5 blocks, wires up to 8 or 20 |
| Pipe, Tank | one fluid per connected run |
| Burner Drill, Ore Drill | mines lodes and Minecraft's own ore below it: 3 by 3 and 4 deep on fuel, or 5 by 5 and 8 deep on power |
| Furnace, Blast Furnace, Smoker | Minecraft's own: arms put ore and fuel in and take the result out, from any side |
| Arc Kiln | smelts on power, five times as fast as a furnace |
| Stone, Iron, Diamond Fabricator | makes one chosen recipe, at half, full, double speed |
| Water Pump, Boiler, Steam Engine | water, steam, 60 power |
| Solar Panel, Battery | 6 power by day; stores 2000 |
| Oil Pump, Oil Still, Chemical Mixer | oil from an oil seep, then tar and vapor, then resin, sulfur, acid |
| Research Desk | eats punch cards, does research |
| Reinforced Wall, Sound Panel | wall; soaks up noise |
| Crossbow Turret, Beam Turret | shoots clips; burns with light, 20 power |
| Great Bell | the end |

Found in the world: iron, copper, coal and stone lodes, oil seeps, and Skarn nests.

## Din

- Each machine makes Din while it works. Ore drills and oil pumps are the loudest, apart from the bell. Solar panels are silent.
- Din belongs to a chunk. It spreads to the chunks around, and fades.
- Leaves, snow, moss and wool soak it up. So do **sound panels**, which are made for it. A factory in a forest carries less far than one on a plain.
- A **Skarn nest** in a chunk with 5 Din or more takes some in. When it is full, the ground beside it shakes for ten
  seconds and a wave comes out. It heads for the loudest works near it.
- The more Din the nests take in, the more awake the Skarn are, for good: **Slate**, **Clay**, **Chalk**, then **Obsidian**.
  Later grades are tougher and come in larger groups.
- Break a nest and it is gone, but the others sleep a little lighter.

Four kinds come: the small quick **chipper**, the **ram** that charges, the **lobber** that throws shards from afar, and the
**monolith**, a stone giant.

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
| `/clamorworks din` | the Din here, how awake the Skarn are, the nearest nest |

## Known gaps

- Not in yet: trains, flying carriers, wired logic, blueprints, and a gun of your own. Redstone stops an arm, and that is all the logic there is.
- Recipes and research are built in. Datapacks can't change them, and recipe viewers such as JEI don't show the fabricator's.
- Hoppers and our arms reach into every machine. Other mods' item pipes and cables don't yet.
- Nothing makes sure there is a lode near spawn. In a bad spot, walk a few hundred blocks.
- Lodes, oil seeps and nests are added to normal Overworld terrain. They are untested in Earth Platform worlds and other cubic worlds.
- The balance of research, waves and noise comes from calculation and short test runs, not from long play.
- The Fabric client has been compiled but not played. NeoForge is the tested one.
- An item that joins a belt from the side hops across in one step.

## For developers

- [docs/SPEC.md](docs/SPEC.md) is the blueprint: content, model format, code layout.
- `python3 tools/gen/build_all.py` writes every generated asset and data file (Pillow and a JDK needed). Recipes come from
  `core/Recipes.java`; names and tips from `tools/gen/data.py`.
- The **Clamorworks screenshots** workflow (label `screenshots:clamorworks`, or by hand) runs the demo in a real client and on a
  dedicated server, checks that it works and saves pictures of everything.
