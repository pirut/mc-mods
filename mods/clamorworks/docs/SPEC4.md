# Clamorworks, part 4: the Nether, teams, hands, sound, and trains worth fighting for

JR's picks (2027-01-01): the Nether as a second world, crafting by hand, building from the map, teams, own sounds, a production planner, a settings screen, working with
other mods, Earth Platform worlds, Skarn that attack trains, and gun wagons. Left out: grades of quality for items. SPEC.md to SPEC3.md still hold: look, originality, vanilla first,
plain words, tiers stone/iron/diamond (netherite only through the Nether, see section 1), three ways to move things, one owner per system. Nobody but the lead commits, pushes or runs CI.

## 1. The Nether: the land that echoes (heat leads; skarn, rail, art)
A second world with rules of its own, not the same again in red. Everything is tied to **nether biomes** (tag `minecraft:is_nether`), never to the dimension's id or a height, so it
works in the vanilla Nether and in Axis Mundi's stacked world alike.
- **No water**, as in Minecraft: no boilers. The Water Pump also pumps **lava** (new fluid) from a lake. **Lava Engine** (`lava_engine`): power from piped lava, no steam.
- **Echo**: noise carries much farther there and lingers. **Echo Chamber** (`echo_chamber`, 3x3): works by sound: the louder it is around it, the faster it goes, from a quarter to four times. So here you
  want to be loud, and the Skarn of the Nether answer. That tension is the whole point.
- **Lodes**: quartz, glowstone, and small deep **ancient** ones (netherite scrap), each with Skarn near by. Drills there also mine vanilla nether ores, as they do now.
- **Goods**: `echo_crystal` (quartz, glowstone; Echo Chamber only) and what is made of it; `echo_card`, the seventh punch card, whose ingredients need trade between both worlds in each direction.
- **Techs**: about ten on Echo Cards, in rows of their own, each opening something new, among them: trains through portals, the **Hush Post** (`hush_post`: swallows noise in the chunks around it for echo crystals and
  power, so late Overworld works can go quiet), the **Echo Relay** (`echo_relay`: a pair carries cable signals between worlds), a better beam for turrets, one endless step. The Great Bell with an echo crystal clapper rings in both worlds.
- **Cinder Skarn** (skarn): nests in nether wastes, basalt and soul valleys; the four kinds in one more look, fireproof (fire, lava and the flame turret do nothing), setting alight what they hit. Beams hurt them double. They answer
  noise there, not in the Overworld.
- **Trains through portals** (rail): a rail that runs into a vanilla nether portal goes on at the portal it is linked to, if a rail runs out of that one. Routes find the way across; the far side counts as a section, so trains
  wait their turn; cars, cargo, riders and fuel arrive whole; works while one side is unloaded, and through save and load at any moment.
- It opens about when the reactor needs blaze rods anyway, and is worth it: pace check extended.

### What the Nether is for: the best things in the mod
JR (2027-01-01, second message): "Give the nether more. It should have some really good stuff to unlock." So every step on Echo Cards opens something a player shows to friends. Three rungs:

**First weeks there** (Echo Cards alone)
- Lava Engine, Echo Chamber, **trains through portals**, Echo Relay, as above.
- **Cinder Lining** (`plug_cinder`, armour plug-in, gear): walk on lava and through fire while the cells last. **Echo Sight** (`plug_echo`, gear): strike the tuning fork and see Skarn, nests and lodes through rock for some seconds.
- **Din Dynamo** (`din_dynamo`, heat): makes power out of the noise around it, up to four steam engines' worth in the loudest yard. It listens, it doesn't swallow.

**Settled there** (Echo Cards, netherite scrap from ancient lodes)
- **Netherite tier** (logistics: belt, tunnel, divider at 80 a second; skarn: `netherite_clip`; heat: `netherite_fabricator`, four times speed, four plate slots). The Overworld's tiers stay stone, iron, diamond; this one exists only through the Nether,
  and is an upgrade of the diamond piece, as in Minecraft.
- **Echo Gate** (`echo_gate`, logistics): a ring you walk through (riding too) and come out of another one of your team's, any distance, either world. Named, chosen on a small screen or by looking at it; power by distance from a battery in its foot. People and what they carry, never belts or trains: those are for goods.
- **Howler** (`howler`, choir): a turret without ammunition. It drinks the noise of your works and shouts it back: a cone that throws a whole pack of Skarn off its feet, shatters the small ones and breaks shards out of the air. The louder the works, the stronger. Loud works get a weapon out of what betrays them.
- **Deep Drill** (`deep_drill`, 5x5, heat): stands on bedrock and never runs dry: ore of your choice out of the world's floor, slow, hungry, and the loudest machine but the bell.

**After the Colossus** (needs `seam_heart`)
- **The Mother Seam and the Colossus** (choir): once per far Nether region, a nest as large as a hall, hundreds of guards, and when it is hurt the **Colossus** stands up: a Cinder Skarn twelve blocks tall, with phases that are readable and fair (stomp, sweep, a shard rain, a roar that turns turrets off for
  seconds), bar on top, beaten by a party with good gear, by long guns and Howlers brought there by train, or both. Drops the **Seam Heart** (one each time; the region grows a new one after many days).
- **Stone Guard** (`tuner`, choir): a tuning stand that wakes Skarn of your own from shards, echo crystals and one heart for the stand: tuned Rams and Monoliths with teal seams that guard a place, follow you or patrol a line given on the works map, and are mended with the repair kit. A few at a time (limit per team).
- **Skyship** (`skyship`, gear): a real airship lifted by lava heat: flies anywhere in both worlds, holds 54 stacks and a crew of four, lands on a mast, drops blast charges and ember shells, has two gunners. Fuel: lava drums or ember cells.
- The bell's echo clapper, and endless steps: Howler strength, gate range cost, guard health.

Owners: as named; **choir** is a new owner (packages `choir/`, `client/choir/`, `core/choir/`, `core/book/ChoirBook`). Art: art-machines does gate, dynamo, deep drill, netherite belts and fabricator, tuner; art-skarn does Howler, Colossus, Mother Seam, Stone Guard, Skyship.
Every one of them has its place in a fight or a factory of its own: nothing here only replaces an older thing by a bigger number, except the netherite tier, which is meant to.

**Note for the pace check** (heat to core; what it goes by): the order is hot_wind, singing_glass, echo_press with the Overworld's cards; then echo cards (`core/book/NetherBook` has the rungs as columns). An echo chamber's pace is `Echo.pace(noise of its
chunk, true)`: about 1 at 90, 2 at 320, 4 at 1,000, and a quarter anywhere but in the Nether. Six crystals and two logic cores make three cards, so both worlds are needed in each direction. Netherite scrap only comes from a bore on an ancient lode
(16 goes a piece) or, late, from a deep drill. The Colossus is a step without cards (`TechTree.deed`), and a heart each goes into the tuning stand and the skyship. A hush post eats a crystal for 16,000 noise; a din dynamo makes `240 * Echo.hum(noise, 1)`.

## 2. Crafting by hand (machines)
On a "How it's made" page: **Make 1, 5, as many as I can**. Takes from your pockets, makes what is missing on the way by itself (cogs for a motor), about as fast as a stone fabricator, in a **queue** you can see small at the edge of the
screen and take back one by one (ingredients come back). Goes on with the screen closed; stops when you log off or die, and nothing is lost. Only what is researched, and nothing that needs a fluid, heat or an Echo Chamber: the page says so.
Automation must stay the way to win: the hand does one thing at a time.

## 3. Building from the map (logic leads; drone for the server side)
- On the works map, "place a plan": pick one you carry or from your **library**, see its outline on the map to scale, turn and mirror it, click. It lies on the ground there (the height can be nudged), its ghosts are
  planned as if you stood there, and drones of a tower in reach build it. Also: box to take down, box to upgrade, undo.
- Shows before you click whether a tower reaches it, whether the stock has what it takes, and what it will cost in power.
- Works for land that isn't loaded: a tower with remote work keeps its square loaded until it is done (limit in the settings).
- **Library**: a page of your own plans kept with your game, not with the world, so they go from world to world. Put in, take out as text, sort, search.

## 4. Teams (core)
- Everybody starts in one team, "Everyone", as now. From the research board a player can found a team, name and colour it, invite, ask to join, leave, hand over. Operators can do it by command too. No other mod needed.
- A team has its own research, ledger, alerts, bell and advancements that depend on research. Machines, arms, turrets, trains and towers work with the research of the team of whoever built them (a drone builds for who planned it).
  Founding a team copies nothing; joining brings what you have placed along. Old worlds: everything belongs to "Everyone".
- Turrets and guns of different teams never shoot each other's people. No locks on blocks: that is for claim mods.

## 5. Sound (a new owner: sound)
The mod is about noise and has had none of its own. All made by our own generator (`tools/gen/sounds.py`, numpy, no samples from anywhere), OGG mono, small (all together under 4 MB), subtitles for every one, volume in its own right order, and
several variants so nothing machine-guns. Each machine is known with eyes shut: drill, arms, belts (a hum that grows with speed), fabricators per tier, kiln, still, pump, engine, turbine, reactor and its note when in tune, bell, trains (chuff with the wheels'
turning, wheels on joints, brakes, whistle at crossings), drones, turrets, guns, buggy, crawler, walker; the Skarn per kind and size, a horde far off as one rumble, the nest stirring, the warning before an attack. Loops start and stop
softly, follow speed and load, and only the nearest few play (32 at most, far fewer channels in a big factory: one voice for a field of the same machines). **What is loud in Din sounds loud.**

## 6. Production planner (core the sums, machines the screen)
Pick an item and an amount a minute: how many machines of which tier, arms, belts (and of which tier), drills on which lode, fluids, power and noise, as a tree and as a list; choose tiers, plates and which way where there are
several (oil cuts, cracking); what research is missing; a by-product that piles up is said. Opens from "How it's made" and from the ledger. Sums in plain Java, checked against machines' real rates, loops (oil, ember) included.

## 7. Settings (platform)
In the game: NeoForge's mod list button, Mod Menu on Fabric, and `/clamorworks settings` for operators. Presets **Peaceful, Calm, Normal, Brutal, Swarm**, then every setting with one plain line. What the server decides is changed on the
server by operators, takes hold at once where it can, and says where it needs a restart.

## 8. Other mods (platform)
- **JEI** (and EMI through it, or its own small plugin): all our recipes with their machines, fluids, time, power and research, our machines as catalysts, `+` fills where a grid exists. Without JEI nothing changes.
- **Pipes and cables of others**: items, fluids and energy, both ways, on both loaders (NeoForge capabilities, Fabric Transfer API; energy as FE, and Team Reborn Energy on Fabric if its jar is there), with the same rules as our arms and pipes. One unit of ours = 20 FE.

## 9. Worlds on Chunks3: Earth Platform and Axis Mundi (a new owner: worlds)
Lodes, oil seeps, nests, home ore, hordes, trains, drones, map and everything that asks for a height work in Earth Platform's worlds (real terrain, tall, cubic) and in Axis Mundi's. Compat code lives here in Clamorworks, optional,
and never changes their engine (if something can only be solved there, write it down for the lead). Tested by a real server run with them installed if that can be done without a download of real-world data, otherwise say what isn't.

## 10. Trains worth fighting for (rail; gear, skarn, art)
- **Skarn attack trains**: a train is loud (more so fast and heavy) and may draw a party; a standing or slow one is a target on the way like a wall is. Cars have health, show damage, smoke when badly hurt, are mended with the repair kit or by builder drones, and
  a car that breaks drops its cargo and uncouples what is behind it. At full speed a train runs over the small ones and is slowed by big ones. Signals, stations and **rails** on the way of a march can be broken too, and drones put them back.
- **Gun Wagon** (`gun_wagon`): an open car with a turret that **shoots on the move**, all round, with clips from its own box (arms load it at stations, all three tiers), using the crossbow turret's targeting and research. A player may ride it and aim. The car that exists,
  which shells nests while standing, is from now on called **Long Gun Wagon** (id stays `gun_car`).
- Ledger and map: a train under attack is an alert.

## 11. Leftover
Armour pieces with plug-ins combined in the automatic Crafter still lose them (gear).

## Order and checks
Bugs before features, and what exists must keep working: every demo part, recipe, vault and forecast check of the in-game run stays green. New demo parts or additions: `nether` (built with nether biome rules wherever it stands), gun wagon and an
attack on a moving train in `trains`, hand crafting and planner screens, a plan placed from the map, two teams. New items go through `recipes`. Keep the slowest CI job under 30 minutes.
