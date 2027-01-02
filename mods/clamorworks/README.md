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
- **By hand**: on a page of "How it's made" (**H**) you can make one, five or as many as you have stuff for. Missing parts are made first. It is as slow as a
  stone fabricator, does one thing at a time, and can't do what takes heat, a fluid or an echo chamber. Taken off the queue, the ingredients come back.
- **Planner**: from the same page, or from the ledger. Say how many a minute, and it lists the machines, arms, power and research that takes, as a list or as a tree.
- Power poles wire themselves. Use one to see how the network is doing.
- Hoppers, chests, comparators and redstone work with the machines.

Keys, all of which can be changed: **H** how it's made: a page for the item under the pointer or in your hand, or a list of everything. **M** works map, **O** works ledger, **C** copies the settings of the block you look at, **X** puts them on another, **G** armour plug-ins. With a plan in hand **R** turns it,
**V** mirrors it and **U** takes the last one back.

## Blocks

| Block | What it does |
| --- | --- |
| Stone, Iron, Diamond, Netherite Belt | 10, 20, 40, 80 items a second, two lanes. Netherite only comes out of the Nether |
| Stone, Iron, Diamond, Netherite Belt Tunnel | takes a belt underground, up to 4, 6, 8, 10 blocks |
| Stone, Iron, Diamond, Netherite Belt Divider | one belt in, three out |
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
| Howler | a turret without ammunition: the noise round it fills it, the louder the faster, and it shouts that back at packs of Skarn |
| Tuning Stand | makes Stone Guards out of shards and echo crystals |
| Echo Gate | walk or ride into one and come out of another of your team's, any distance, in either world. Power by distance, out of its own battery. People and what they carry, ride and lead; goods go by train |
| Great Bell | the end |

Found in the world: iron, copper, coal and stone lodes, ember lodes far out, oil seeps, and Skarn nests. In the Nether: quartz, glowstone and ancient lodes, the last of them netherite scrap; every nest there sits round one.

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
- Rails that lead into a **nether portal** go on at the rails that lead out of the portal on the other side, once that is researched. Trains pass
  with everybody and everything on board, and routes find their way through both worlds. Station names count in both. Two rails side by side go
  through as two tracks.
- Better fuel pulls harder and runs a little faster: fuel bricks, blaze rods, and best of all lava.
- A **gun wagon** has a crossbow turret that shoots while the train runs. Arms and hoppers load it with clips at a station, or get on and
  aim yourself. A **long gun wagon** shells nests far away: it loads with the steam of the engine and fires while the train stands.
- Trains are loud, and Skarn bite what is slow. A car that is badly hurt smokes; a **repair kit** or a builder drone mends it. One that breaks
  drops its load and lets go of what is behind it.

## Plans and drones

- A **plan** copies a piece of your factory: use it on two corners, then put it down elsewhere. The **plan book** keeps 45. Markers mark
  blocks to be taken down, or to be changed for better ones.
- **Library**: your own plans, kept with your game and not with the world, so they go with you from world to world. Open it from a plan or a
  plan book. Each is a text file in `config/clamorworks/plans`, to be handed on as it is.
- **Build from the map**: press *Build* on the works map, or open the map with a plan or marker in hand. A plan hangs on the pointer, to
  scale; before you click you see whether a tower reaches it, what isn't in stock and what it takes in power. You can also drag a box to
  take things down, upgrade them or forget plans. It works far away, wherever somebody has been before: the towers there stay awake until
  it is done, or until nothing has moved for two minutes. They need their power from close by.
- A **drone tower** sends out drones, 32 blocks each way. Towers of a team that touch work as one, and build what that team has planned.
- **Carrier drones** work between chests with tags: *supply* gives, *request* keeps a stock of what you choose, *store* takes what is
  left over, *buffer* does a bit of both. With a **drone radio** they bring things to you.
- **Builder drones** build plans, take down what is marked, and put back what the Skarn broke.
- Drones pay **power for every block they fly**, more with a load, and they buzz: ten items a second over 30 blocks takes two steam
  engines. The tower and the tags say what an item costs. Small drones from an armour dock pay from the armour's cells.
- So use **belts** for a lot over short ways (they run for nothing), **trains** for a lot over long ways (a little coal), and **drones** for
  a little of everything, to anywhere, and for building.

## Teams

Everybody works together until somebody founds a team: the small banner on the research board, or `/clamorworks team found <name>`.

- A team has research, a ledger, alerts and a bell of its own, and starts from nothing. Machines, arms, turrets, trains and drone towers work with what the
  team of whoever placed them knows.
- **What you have built is yours.** It goes with you when you join a team and when you leave one. What drones build belongs to whoever planned it.
- Invite people or let those in who ask. Whoever leads can hand the team over.
- Guns don't hurt players who are in a team. Blocks aren't locked: that is for claim mods. Noise is everybody's problem.
- Operators: `/clamorworks team admin` puts people into teams, and `admin adopt` takes over the teams of Minecraft's own `/team`.

## Signal cable

A cable carries numbers: how much is in a chest, on a belt, in a tank. Click one block, then another up to 12 blocks away.

- A **sensor** reads what it sits on. A **number board** says numbers of your own. A **calculator** does sums.
- A **comparer** goes on at one amount and off at another. It gives redstone, and can say something on a cable itself.
- Arms, belts, machines, turrets, signals, and Minecraft's lamps, signs and note blocks can be tied to a cable. Give them a
  condition ("iron less than 200"), or let a sign show a number.
- The **works ledger** keeps what is made and used. The **works map** shows machines, noise, trains, drones and what is
  planned, with a sheet for each world you have been to: the Nether is drawn by the floor of its caves. With teams it shows whose works are where.

## Heavy industry

- **Tuning plates** go into machines: swift, thrifty, plenty and quiet, each in stone, iron and diamond. One swift plate also fits a
  furnace. A **tuning mast** shares its plates with the machines around it.
- A still draws one cut at a time from oil: vapor, heavy oil or light oil. Heavy oil can be cracked into light, and light into vapor.
  **Drums** carry any fluid by hand. A **pump** pushes it along, and is a valve without power.
- The **ember reactor** burns ember cells. Heat runs through **heat pipes** to a **heat exchanger**, which makes dry steam, and a
  **turbine** makes up to 360 power from that. Kept between 560 and 760 degrees the reactor finds its note: cells last longer and come out
  glowing. At 1150 it cracks. Steam that nobody uses does not cool it, so use the power or turn it down.

## The Nether

The best things in the mod come out of the Nether. Go there with the first big research behind you: it has Skarn of its own, and they don't burn.

- **First weeks there.** Quartz and glowstone lodes, the **lava engine** (150 power out of a lava lake), and the **echo chamber**, which makes echo crystals by sound: a
  quarter of its pace in silence, four times in the loudest yard. Crystals become echo cards, with parts from the Overworld, so both works need each other. The
  cards open **trains through portals**, the **echo relay** (signal cable from one world to the other), the **hush post** (swallows noise), the
  **Din Dynamo** (up to 240 power out of the noise itself), and two plug-ins: **Cinder Lining** to walk on lava, **Echo Plug-in** to see Skarn, nests and lodes through rock.
- **Settled there.** Ancient lodes give netherite scrap, slowly. From that come **netherite belts** and the **netherite fabricator**, twice as fast as diamond,
  and **netherite clips**. Also **Echo Gates** between your works, the **Howler**, and the **deep drill**: it stands on bedrock and never runs dry.
- **After the Colossus.** Every Mother Seam in the far Nether has one under it. His **Seam Heart** makes **Stone Guards**, and the **Skyship**: it flies anywhere, in both worlds, with a
  crew of four, two guns, a large hold and charges to drop.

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

**In the Nether** live the **Cinder Skarn**: the same four kinds, in the wastes, the soul valleys and on basalt, never in the fungus woods.

- Fire and lava do nothing to them, and what they hit may burn. Beam turrets hurt them double.
- They only hear what is loud in the Nether. Noise carries much farther there, so they come soon after a works goes up, and as a band from the first time.
  You are told twenty minutes before the first attack, and once more when five are left.
- Players who only pass through are left alone, as long as they keep away from the nests: Skarn gather for things that are built, not for guns, buggies or blasts.
- They walk on every floor of a cave, climb cliffs and dig through walls. A roof or a ledge over lava is no protection.

**Trains** are heard too. One that runs close past a nest, within some 30 blocks, now and then draws a party: it tears up rails, breaks signals and goes for the
next train. Guard such a stretch or clear the nest away. Chippers and rams bite into the side of a car that runs past and hang on until they are shot or
scraped off; lobbers throw at it. Builder drones put the rails back.

To play without them, set `skarn=false`, or play on Peaceful. Those on their way lie down at once.

## The Colossus and the Stone Guard

- Once in every region of the far Nether, 420 blocks and more from where it begins, lies a **Mother Seam** in a hall of its own, with some hundred sleeping Skarn round it. You
  hear it beat. The tuning fork points to it, the listening post hears it 450 blocks off, and with *Something Larger* researched the works map shows the nearest one.
- It grows while you are still on your way, and only where nobody has built and no portal is near. Where somebody stays within 120 blocks it goes elsewhere in the region.
- When it is hurt, by you, by an explosion, by a long gun or by a turret that has it in sight, it shuts, and the **Colossus** stands up. Everything he does is announced. He lifts his foot: jump when the ring comes through the
  ground, or be far off. He draws back his long arm: step back, to his left side, or right under it. Seven pipes leave his back: get off the rings on the ground. Seven pipes light up one
  after the other: he roars, and every turret within 48 blocks is deaf for six seconds.
- Hit him from the front, where his seam is: his back takes half. Twice he goes down on his knee, and then every hit counts double.
- Walls don't stop him, and nobody is out of his reach for long. If you leave he goes back into the ground, and after a minute begins to mend.
- Everybody who took part gets a **Seam Heart**; more people make him tougher. The next Mother Seam of that region grows after 20 days, somewhere else.
- A Seam Heart makes a **Tuning Stand**, and that makes **Stone Guards**. Use one with an empty hand to have it guard the place where it is, follow you, or walk its patrol; a spanner
  (crouching) takes it up, a repair kit mends it. On the works map you send guards to a place or click the points of a patrol. They fight Skarn, hurt nobody else, break nothing,
  and come along through portals.

## Settings

On a screen: on NeoForge from the list of mods, on Fabric from [Mod Menu](https://modrinth.com/mod/modmenu) if you have it, on either by
`/clamorworks settings`. On a server only operators can change what counts for everybody; others can read it. Every change holds at once.

Five presets set `skarn`, `swarm`, `swarm_cap` and `reactor_blast` together: **Peaceful** (no Skarn), **Calm**, **Normal**, **Brutal** and **Swarm**.

The world's settings are in `config/clamorworks.properties` on the server, and can be changed there too while it is stopped:

| Setting | | |
| --- | --- | --- |
| `skarn` | `true` | `false`: no new nests, and the ones there never wake |
| `swarm` | `1` | how many Skarn come: 0.5 is half as many, 2 twice as many. 0 to 5 |
| `swarm_cap` | `800` | the most that are out at any one time, in all worlds together. Lower it if the server can't keep up. 0 to 3000 |
| `colossus` | `1` | how much the Colossus stands and how hard he hits. 0.25 to 4 |
| `seam_days` | `20` | days until a region grows a new Mother Seam |
| `stone_guards` | `12` | the most Stone Guards of one team. A Monolith counts as three |
| `reactor_blast` | `false` | `true`: a reactor that cracks blows up what stands round it |
| `train_chunks` | `stations` | which land trains keep loaded: `stations`, `always` or `never`. They run on either way |
| `train_chunk_cap` | `400` | the most chunks kept loaded for trains in each dimension; a station takes 25 to 40. If that is not enough, trains take turns. 0 to 2000 |
| `drone_chunk_cap` | `200` | the same for drones that build what was planned from the map; one tower takes 49. With 0 they only build where somebody is |

Each player's own are on the same screen: which notes pop up in the corner, such as "under attack" or "out of fuel".

## With other mods

None of them is needed.

- **Just Enough Items** shows everything our machines make, with fluids, time, power and research. Click the arrow on a machine's screen to
  get there. The **+** over a fabricator, mixer, still, echo chamber or deep drill sets it to that recipe and puts in what you carry for it (with
  Shift as much as fits); over your inventory it makes one by hand. Drag things from the list into the tags of chests and into the settings on signal cable.
- **Pipes of other mods** put items into belts, machines and cargo cars and take them out, and the same for fluids with pipes, tanks, machines and
  tank cars. For a train, lead them to the **sign of the station** it stands at: that is all of its cars as one box and one tank. 200 on our
  screens is one bucket. Filled drums only come out of a tank by our arms.
- **Cables of other mods** go to a **power pole** or a **battery**, not to machines: machines get theirs from poles. 1 power is 20 FE, or 20 E on
  Fabric. A pole lets up to 200 power a tick through each way. Where cables only carry what is given to them, as most on Fabric do, take the
  power from a battery: it gives to every cable or machine of another mod that touches it.

## Tall worlds

It works in worlds built on [Chunks3](../chunks3): its own **Cubic** worlds, [Axis Mundi](../axismundi) and Earth Platform.

- On the **Earth** and in **Cubic** worlds ore, oil and nests appear the first time land is loaded, in land from before the mod too. They keep out of
  water, off cliffs and away from buildings. Everybody has the four lodes near where they first set foot, and calm round it, also if that is on
  another continent.
- In **Axis Mundi** the Nether, the Overworld and the End lie over one another. Each has its own noise and its own sheet of the works map.
  Trains pass its nether portals once somebody has walked through.
- Trains can't go through nether portals between the **Earth** and the Nether.

## Commands

For operators, all but `/clamorworks lodes`.

| Command | |
| --- | --- |
| `/clamorworks demo` | builds a working factory in front of you, about 100 by 80 blocks. **It clears everything in the way.** |
| `/clamorworks demo <part>` | builds a small working piece of one system: `logic`, `heat`, `trains`, `express` (high-speed rail), `nether`, `gates` (Echo Gates and netherite belts), `drones` or `gear`. `factory` is the one above |
| `/clamorworks demo all` | all of them side by side, about 240 by 200 blocks |
| `/clamorworks demo recipes` | a test: makes every recipe once, each in a machine of its own, and finishes the research they need |
| `/clamorworks demo vault` | a test: a bit of everything that holds something. Close the game, open it, and `/clamorworks demo recount` from the same spot, looking the same way, says whether all is still there |
| `/clamorworks demo others` | a test: takes things, oil and energy in and out of our blocks as another mod's pipes do, 900 times at random, and counts |
| `/clamorworks demo crack` | a test: an ember reactor that cracks within seconds. Stand back |
| `/clamorworks demo gates_nether` | a test: sends a pig in a boat, with a cow on a lead, through an Echo Gate to one down in the Nether. Builds a small hall down there |
| `/clamorworks demo trains_nether` | a test: a train that carries iron through a portal into the Nether and back. The same kind of hall |
| `/clamorworks demo trains_between` | a test: the same, but the clock stops (`/tick unfreeze` starts it) when the train is half through. Close the game, open it, and `/clamorworks demo recount trains_between` says whether it has gone on with all it had |
| `/clamorworks demo check [part]` | says how they are running |
| `/clamorworks settings` | the screen of settings. From the console it lists them |
| `/clamorworks settings preset <name>` | `peaceful`, `calm`, `normal`, `brutal` or `swarm` |
| `/clamorworks settings <name> [value]` | reads or sets a single one |
| `/clamorworks zoo` | every kind of Skarn in every grade, and those of the Nether, standing still |
| `/clamorworks wave <count> [grade]` | sends Skarn to where you stand. Grade 0 to 3 |
| `/clamorworks swarm <count> [distance]` | sends up to 1000, from all sides |
| `/clamorworks tech all`, `none`, `<id>` | research: everything, nothing, or one with all it needs |
| `/clamorworks lodes` | where the nearest lode of each kind is, as far as the land is known. This one is for every player |
| `/clamorworks lodes check` | where the four lodes near the spawn should be, and whether they are whole. In the Nether: the two nearest nests, how many geodes stand, and the lodes in them. Makes that land if it isn't there yet |
| `/clamorworks forecast` | what would attack works at the start of this world in a day of play, hour by hour, and whether it grows as it should; also with the nests of five other seeds. Takes some seconds. In the Nether: for a works right there, begun early and begun late |
| `/clamorworks forecast send` | the nearest nests send their attack now. With `yard`: a test floor full of belts is laid where you stand first, over whatever is there |
| `/clamorworks world` | how this world keeps its land, and what has been put into it |
| `/clamorworks din` | the Din here, how awake the Skarn are, the nearest nest, and what the swarm costs the server |
| `/clamorworks seam` | in the Nether: where the nearest Mother Seam lies and how it is doing |
| `/clamorworks demo choir` | a test: a Howler against a pack, Stone Guards against another, and a Colossus that is brought down in about two minutes |
| `/clamorworks demo seam` | a test: has the nearest Mother Seam of the Nether grow, and says whether its hall is as it should be. Builds nothing where you stand |

## Known gaps

- This is a first alpha. It is tested by short automatic runs. Nobody has played a whole game yet.
- How often nests go after trains comes from calculation.
- Busy, unplanned railways can jam. Signals keep trains from ever hitting each other, not from waiting on each other.
- The balance of research, waves and noise comes from calculation and short test runs, not from long play.
- Both loaders are played by automatic runs, in a game window and on a server. Fabric's run in the window takes fewer pictures than NeoForge's.
- Recipes and research are built in. Datapacks can't change them.
- Pipes and cables of other mods have been tried by a test that uses the same doors, not with any particular mod.
- The four lodes near the start of a world lie on the sea bed if there is no land near by.
- On Earth Platform's Earth it has not been played yet: the automatic runs use worlds of Chunks3 and Axis Mundi, as the Earth needs its maps from the
  network. In Axis Mundi the Skarn of the open land don't climb down to the Nether, nor the other way round.
- An item that comes onto a belt from the side is only seen once it has reached its lane.

## For developers

- [docs/SPEC.md](docs/SPEC.md), [SPEC2](docs/SPEC2.md), [SPEC3](docs/SPEC3.md) and [SPEC4](docs/SPEC4.md) are the blueprints, one for each round of building: content, model format, code layout.
- `python3 tools/gen/build_all.py` writes every generated asset and data file (Pillow and a JDK needed). Recipes come from
  `core/Recipes.java` and the books in `core/book`; names and tips from `tools/gen/data.py` and `tools/gen/names`.
- Sounds are made by `python3 tools/gen/sounds.py` (numpy, scipy, ffmpeg), nothing is recorded, and measured by `tools/gen/check_sounds.py`. Which there are and how
  to play them: [docs/art/sound.md](docs/art/sound.md).
- Some worlds are 32,768 blocks high and keep their land in cubes, or have the Nether under the Overworld. So ask `world/Lands` for heights,
  `world/Chunks` for blocks and block entities out of a chunk, and `world/Spot` for positions as numbers, never a chunk itself. `TallChecks`
  looks for that.
- The **Clamorworks screenshots** workflow (label `screenshots:clamorworks`, or by hand) builds every part of the demo in a real
  client and on a dedicated server of each loader, checks that each does what it should and saves pictures of everything. The
  servers also time a swarm of 800, make every recipe once, look for the lodes near the spawn, and count after a restart whether
  anything was lost or doubled. Two short runs have Just Enough Items installed and look whether all our recipes are in it. To start the
  game yourself with other mods beside ours: `CLAMORWORKS_WITH=jei` (on Fabric also `energy`) before the Gradle command. Each part is a class in the `demo` package, the driver that takes the pictures is in `shots`.
