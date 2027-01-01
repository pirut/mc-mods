# Clamorworks

Build a factory. Keep it quiet, or defend it.

Belts, arms and machines turn ore into parts and parts into punch cards. Cards buy research, research unlocks bigger
machines. Every machine makes noise, called **Din**. Din spreads over the land, and where it gets loud it wakes the
**Skarn**: living rock that walks to the noise and takes it apart.

Minecraft 1.21.1, NeoForge and Fabric. Needs [Pirut Lib](../pirutlib); on Fabric also Fabric API.
Install it on the server and on every player's game.

## Start playing

1. **Find lodes.** Flat patches of iron, copper, coal and stone at the surface. A lode block gives a lot before it is
   spent. Mine the first ore by hand and smelt it in a furnace.
2. **Make cogs.** 3 iron ingots and 1 coal in a crafting table make 4. Most early recipes start with them, and the
   recipe book shows each one as soon as you hold a part of it.
3. **Burner drill on a lode, coal in it.** It hands ore out of its front. Put a **stone belt** there.
4. **Burner arm, furnace, burner arm, chest.** Any furnace of the game will do. An arm takes from behind it and puts down in
   front of it. Now you have ingots without lifting a finger, except for coal: a belt with ore in one lane and coal in the other
   fixes that.
5. **Steam.** A **water pump** at water, a **boiler** with coal, a **steam engine**, pipes between them. One pump
   feeds three boilers. **Power poles** carry the power.
6. **Stone fabricator.** Pick *Brass Card* on its screen and feed it copper, iron and coal with **swing arms**.
7. **Research desk.** Bring it the cards, open research and pick something. *Opening Bars* comes first. Drag and zoom the
   board, or show one system at a time.
8. **Listen.** Hold a **tuning fork** to hear how loud it is. There are no Skarn nests near the world's spawn. Further out, put
   **crossbow turrets** between the nearest nest and your works, and keep clips in them.

After that, research opens one system after the other: trains, plans, drones, signal cable, weapons and vehicles, oil, and the
ember reactor. The long goal is the **great bell**: sixty castings, a lot of power, one note, and the Skarn sleep for three days.
It can be rung again, and some research never ends.

## Controls

- Belts run the way you look. Hold the button and walk to draw a line; turn and it curves. Place the next belt one
  block higher or lower and it slopes.
- Right-click a belt with an item to put it on, with an empty hand to take one off. A higher tier of belt replaces a lower one in place.
- Items dropped on a belt ride along. So do you, unless you sneak.
- An arm puts items on the far lane of a belt.
- **Spanner**: turns a block. Sneak and use to pick it up with its contents: items go to you, and fluid, charge and a reactor's cell stay
  in it until you put it down. (A machine that is mined drops its items, but its fluid and charge are lost.) On one power pole and then
  another it cuts or joins the wire between them.
- Use a **belt divider** to say which way goes first, and which item goes where. Use an item on a **quick arm** to move only that.
- Power poles wire themselves. Use one to see how the network is doing.
- Hoppers, chests, comparators and redstone work with the machines.

Keys, all of which can be changed: **H** how it's made: a page for the item under the pointer or in your hand, or a list of everything. **M** works map, **O** works ledger, **C** copies the settings of the block you look at, **X** puts them on another, **G** armour plug-ins. With a plan in hand **R** turns it,
**V** mirrors it and **U** takes the last one back.

## Blocks

| Block | What it does |
| --- | --- |
| Stone, Iron, Diamond Belt | 10, 20, 40 items a second, two lanes |
| Stone, Iron, Diamond Belt Tunnel | takes a belt underground, up to 4, 6, 8 blocks |
| Stone, Iron, Diamond Belt Divider | one belt in, three out |
| Burner, Swing, Long, Quick Arm | moves items. Burns fuel; runs on power; reaches two blocks; twice as fast, with a filter. Research lets them carry two, then three |
| Bulk Arm | moves 12 of one kind at a swing, 15 a second, with a filter. Research makes that 18, then 24. For trains, big chests and fast belts |
| Power Pole, Tall Power Pole | power within 3 or 5 blocks, wires up to 8 or 20. Hold one to see what it would power. Redstone or a signal cable switches one off |
| Pipe, Pipe Tunnel, Tank | one fluid per connected run |
| Burner Drill, Ore Drill | mines lodes and Minecraft's own ore below it: 3 by 3 and 4 deep on fuel, or 5 by 5 and 8 deep on power |
| Furnace, Blast Furnace, Smoker | Minecraft's own: arms put ore and fuel in and take the result out, from any side |
| Arc Kiln | smelts on power, five times as fast as a furnace |
| Stone, Iron, Diamond Fabricator | makes one chosen recipe, at half, full, double speed |
| Water Pump, Boiler, Steam Engine | water, steam, 60 power |
| Solar Panel, Battery | 6 power by day; stores 2000 |
| Oil Pump, Oil Still, Chemical Mixer | oil from an oil seep, then what is in it |
| Research Desk | eats punch cards, does research |
| Crossbow, Beam, Flame Turret | shoots clips; burns with light, 20 power; burns oil from a pipe |
| Great Bell | the end |

Found in the world: iron, copper, coal and stone lodes, ember lodes far out, oil seeps, and Skarn nests.

## Trains

They run on Minecraft's rails. Put an **engine** on a rail, **cargo cars** and **tank cars** behind it, coal in the engine, and get in
to drive. Minecraft's own minecarts can be hitched on too.

- On plain rails a train does 18 blocks a second, on **high-speed rail** 40, and with research up to 24 and 60. It goes fast only while all
  of it is on high-speed rail, and slower round sharp bends. Use a high-speed rail on a plain one to swap the two.

- A **station post** beside the rail has a name. Give the train a route of stations and say when it may leave each: full, empty,
  after a time, when nothing moves any more, or on a signal. A stop can also be one it only makes when it is low on fuel, or on a signal.
- Arms and hoppers load and unload a train that stands at a station. Pipes at the post fill and empty tank cars.
- A **rail signal** lets one train at a time into the track behind it. Put a **chain signal** before a crossing: a train only goes in if it
  can get out again.
- A train finds its own way at junctions and turns them: the quickest, not the shortest. It runs over Skarn.
- Better fuel pulls harder and runs a little faster: fuel bricks, blaze rods, and best of all lava.
- A **gun car** carries a long gun. It loads with the steam of the engine and fires while the train stands.

## Plans and drones

- A **plan** copies a piece of your factory: use it on two corners, then put it down elsewhere. The **plan book** keeps 45. Markers mark
  blocks to be taken down, or to be changed for better ones.
- A **drone tower** sends out drones, 32 blocks each way. Towers that touch work as one.
- **Carrier drones** work between chests with tags: *supply* gives, *request* keeps a stock of what you choose, *store* takes what is
  left over, *buffer* does a bit of both. With a **drone radio** they bring things to you.
- **Builder drones** build plans, take down what is marked, and put back what the Skarn broke.
- Drones pay **power for every block they fly**, more with a load, and they buzz: ten items a second over 30 blocks takes two steam
  engines. The tower and the tags say what an item costs. Small drones from an armour dock pay from the armour's cells.
- So use **belts** for a lot over short ways (they run for nothing), **trains** for a lot over long ways (a little coal), and **drones** for
  a little of everything, to anywhere, and for building.

## Signal cable

A cable carries numbers: how much is in a chest, on a belt, in a tank. Click one block, then another up to 12 blocks away.

- A **sensor** reads what it sits on. A **number board** says numbers of your own. A **calculator** does sums.
- A **comparer** goes on at one amount and off at another. It gives redstone, and can say something on a cable itself.
- Arms, belts, machines, turrets, signals, and Minecraft's lamps, signs and note blocks can be tied to a cable. Give them a
  condition ("iron less than 200"), or let a sign show a number.
- The **works ledger** keeps what is made and used. The **works map** shows machines, noise, trains and drones.

## Heavy industry

- **Tuning plates** go into machines: swift, thrifty, plenty and quiet, each in stone, iron and diamond. One swift plate also fits a
  furnace. A **tuning mast** shares its plates with the machines around it.
- A still draws one cut at a time from oil: vapor, heavy oil or light oil. Heavy oil can be cracked into light, and light into vapor.
  **Drums** carry any fluid by hand. A **pump** pushes it along, and is a valve without power.
- The **ember reactor** burns ember cells. Heat runs through **heat pipes** to a **heat exchanger**, which makes dry steam, and a
  **turbine** makes up to 360 power from that. Kept between 560 and 760 degrees the reactor finds its note: cells last longer and come out
  glowing. At 1150 it cracks. Steam that nobody uses does not cool it, so use the power or turn it down.

## Weapons and vehicles

- **Repeater rifle, scatter gun, blast launcher, flame lance**, and charges to throw. Blasts hurt Skarn and nests, never your blocks.
- **Plug-ins** go into ordinary armour: shields, speed, jumping, night sight and more. Better armour has more room.
- The **buggy** is fast, the **crawler** has a cannon and drives over Skarn, the **walker** steps over everything and walks by itself.
- The **long gun** shells nests up to 128 blocks away. The **listening post** shows nests and Skarn on the works map.

## Din

- Each machine makes Din while it works. Ore drills and oil pumps are the loudest, apart from the bell. Solar panels are silent.
- Din belongs to a chunk. It spreads to the chunks around, and fades.
- Leaves, snow, moss and wool soak it up. A factory in a forest carries less far than one on a plain.
- A **Skarn nest** in a chunk with 5 Din or more takes some in. When it is full, the ground beside it shakes for ten
  seconds and a wave comes out. It heads for the loudest works near it. Late waves are hundreds strong and come from several sides.
- The more Din the nests take in, the more awake the Skarn are, for good: **Slate**, **Clay**, **Chalk**, then **Obsidian**.
  Later grades are tougher and come in larger groups.
- Break a nest and it is gone, but the others sleep a little lighter.

Four kinds come: the small quick **chipper**, the **ram** that charges, the **lobber** that throws shards from afar, and the
**monolith**, a stone giant.

To play without them, set `skarn=false`, or play on Peaceful.

## Settings

In `config/clamorworks.properties`, written when the game first starts. Restart after a change.

| Setting | | |
| --- | --- | --- |
| `skarn` | `true` | `false`: no new nests, and the ones there never wake |
| `swarm` | `1.0` | how many Skarn come: 0.5 is half as many, 2 twice as many. 0 to 5 |
| `swarm_cap` | `800` | the most that are out at any one time. Lower it if the server can't keep up. 0 to 3000 |
| `reactor_blast` | `false` | `true`: a reactor that cracks blows up what stands round it |
| `train_chunks` | `stations` | which land trains keep loaded: `stations`, `always` or `never`. They run on either way |
| `train_chunk_cap` | `200` | the most chunks kept loaded for trains. 0 to 2000 |

## Commands

For operators, all but `/clamorworks lodes`.

| Command | |
| --- | --- |
| `/clamorworks demo` | builds a working factory in front of you, about 100 by 80 blocks. **It clears everything in the way.** |
| `/clamorworks demo <part>` | builds a small working piece of one system: `logic`, `heat`, `trains`, `express` (high-speed rail), `drones` or `gear`. `factory` is the one above |
| `/clamorworks demo all` | all of them side by side, about 160 by 200 blocks |
| `/clamorworks demo recipes` | a test: makes every recipe once, each in a machine of its own, and finishes the research they need |
| `/clamorworks demo vault` | a test: a bit of everything that holds something. Close the game, open it, and `/clamorworks demo recount` from the same spot, looking the same way, says whether all is still there |
| `/clamorworks demo crack` | a test: an ember reactor that cracks within seconds. Stand back |
| `/clamorworks demo check [part]` | says how they are running |
| `/clamorworks zoo` | every kind of Skarn in every grade, standing still |
| `/clamorworks wave <count> [grade]` | sends Skarn to where you stand. Grade 0 to 3 |
| `/clamorworks swarm <count> [distance]` | sends up to 1000, from all sides |
| `/clamorworks tech all`, `none`, `<id>` | research: everything, nothing, or one with all it needs |
| `/clamorworks lodes` | where the nearest lode of each kind is, as far as the land is known. This one is for every player |
| `/clamorworks lodes check` | where the four lodes near the spawn should be, and whether they are whole |
| `/clamorworks forecast` | what would attack works at the start of this world in a day of play, hour by hour, and whether it grows as it should; also with the nests of five other seeds. Takes some seconds |
| `/clamorworks forecast send` | the nearest nests send their attack now |
| `/clamorworks din` | the Din here, how awake the Skarn are, the nearest nest, and what the swarm costs the server |

## Known gaps

- This is a first alpha. It is tested by short automatic runs. Nobody has played a whole game yet.
- Skarn walk past a train on their way to the works; they don't hunt trains on purpose.
- Busy, unplanned railways can jam. Signals keep trains from ever hitting each other, not from waiting on each other.
- The balance of research, waves and noise comes from calculation and short test runs, not from long play.
- Both loaders are played by automatic runs, in a game window and on a server. Fabric's run in the window takes fewer pictures than NeoForge's.
- Recipes and research are built in. Datapacks can't change them, and recipe viewers such as JEI don't show the fabricator's.
- Hoppers and our arms reach into every machine. Other mods' item pipes and cables don't yet.
- The four lodes near the start of a world lie on the sea bed if there is no land near by.
- Lodes, oil seeps and nests are added to normal Overworld terrain. They are untested in Earth Platform worlds and other cubic worlds.
- An item that comes onto a belt from the side is only seen once it has reached its lane.

## For developers

- [docs/SPEC.md](docs/SPEC.md) and [docs/SPEC2.md](docs/SPEC2.md) are the blueprints: content, model format, code layout.
- `python3 tools/gen/build_all.py` writes every generated asset and data file (Pillow and a JDK needed). Recipes come from
  `core/Recipes.java` and the books in `core/book`; names and tips from `tools/gen/data.py` and `tools/gen/names`.
- The **Clamorworks screenshots** workflow (label `screenshots:clamorworks`, or by hand) builds every part of the demo in a real
  client and on a dedicated server of each loader, checks that each does what it should and saves pictures of everything. The
  servers also time a swarm of 800, make every recipe once, look for the lodes near the spawn, and count after a restart whether
  anything was lost or doubled. Each part is a class in the `demo` package, the driver that takes the pictures is in `shots`.
