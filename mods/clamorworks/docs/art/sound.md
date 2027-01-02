# Sound: what there is and how to use it

Every sound of the mod is ours, made by `tools/gen/sounds.py`. **Java: `world/Sounds.java`.** Everything in the list below exists (event, files, subtitle): use it, don't add
vanilla sounds for things that are ours. Keep vanilla's where the vanilla thing sounds: chests, buckets, placing and breaking blocks, the button click.

```java
Sounds.TOOL_SPANNER.at(level, pos);          // server: everybody near hears it. Client: only this one
Sounds.TRAIN_HIT.from(car);                  // where an entity is
Sounds.NOTICE_ALERT.to(player);              // one player alone
Sounds.LONG_GUN_FIRE.at(level, x, y, z, 1, 0.9f);   // volume and pitch, if you need them
Sounds.RAM.land().from(this);                // the voice of one kind of Skarn
```

- **Play at volume 1.** How loud it is next to the others is in the file, and how far it carries is in the event. Lower only for a smaller one of the same. Above 1 does nothing.
- Without a pitch it varies by itself. Repeated things have 2 to 5 files, picked at random.
- **Loops** are never played with `at` or `from`. A machine with an id in the first table hums by itself as soon as its block entity is a `MachineBlockEntity` that runs
  (`MachineClientState`), and so do belts, trains, drones and nests. Anything else says so on the client, from its own tick, for as long as it goes on, and that is all (`world/Hum.java`):

```java
Hum.block(level, worldPosition, Sounds.GATE_VEIL, 1, 1);          // pitch, loudness 0..1. Stop calling and it fades out
Hum.entity(this, Sounds.SHIP_BURNER, 0.9f + 0.2f * lift, lift);   // several at once are fine
```

- Missing something? Add a line to the table in `tools/gen/sounds.py` with a comment saying what it is, and the event to `Sounds.java`. The sound owner makes it. Until then the check says so.

## For those who build new things now

| Thing | Use |
| --- | --- |
| Lava Engine, Echo Chamber, Hush Post | nothing to do: they hum by themselves. The Echo Chamber gets higher and louder with its pace (the rate in `MachineClientState`). `ECHO_RING` when a craft is done |
| Echo Relay | hums by itself if it is a machine; `ECHO_SEND` when a signal comes through |
| Cinder Skarn | the kind's own voice, and on top of it `SKARN_CINDER_IDLE`, `SKARN_CINDER_STRIKE` when it sets something alight, `SKARN_CINDER_DEATH` |
| Gun Wagon | `TURRET_WAGON` for a volley, `TURRET_LOAD` for clips |
| Cars that are hurt | `TRAIN_HIT`, `TRAIN_BREAK`, `TOOL_REPAIR`. A car that smokes burns by itself (loop) |
| Trains through portals | `TRAIN_PORTAL` at both ends, once for each car; `TRAIN_WHISTLE` before it |
| Train runs over Skarn | `VEHICLE_CRUSH` |
| Crafting by hand | `NOTICE_CRAFT_STEP` for each piece, `NOTICE_CRAFT` when the queue is through |
| Great Bell with an echo crystal | `BELL_ECHO` to everyone in the other world |
| Refused, no room, wrong thing | `TOOL_REFUSE` |
| Netherite belts | nothing to do: from 128 units a tick on they get `BELT_RUSH` by themselves. Netherite Fabricator, Din Dynamo, Deep Drill: nothing to do either |
| Echo Gate | `GATE_OPEN` (charging and the veil coming up are one sound, 1.1 s), `GATE_CLOSE`, `GATE_PASS` at both ends, `Hum.block(.., GATE_VEIL, ..)` while it is up |
| Howler | `Hum.block(.., HOWL_DRINK, 0.7 to 1.3 by how fast it fills, ..)`, `HOWL_FULL`, `HOWL_SHOUT` |
| Mother Seam, Colossus | `SEAM_*`, `COLOSSUS_*`. What ends in `_UP` is the warning before the blow and is as long as the table says |
| Stone Guard | `GUARD_WAKE`, `GUARD_ORDER`, `GUARD_IDLE`; step, hurt and death from `RAM` and `MONOLITH` at pitch 1.15 to 1.25; `GUARD_STRIKE` on top of their `land()`. Tuner: hums by itself as a machine, else `Hum.block(.., Sounds.machine("tuner"), ..)` |
| Skyship | `Hum.entity` with `SHIP_BURNER` (loudness by lift), `SHIP_PROPS` (pitch by speed), `SHIP_WIND` (only for those on board); `SHIP_CREAK`, `SHIP_MOOR`, `SHIP_DROP`; hull: `VEHICLE_HIT`, `VEHICLE_BREAK` |
| Cinder Lining, Echo Sight | `SUIT_LAVA_STEP` for each step on lava, `SUIT_ECHO_SIGHT` when the fork is struck |

## How it is made and checked

- `tools/gen/soundkit.py` is what sounds are made of (struck metal, stone, bells, steam, loops), `tools/gen/sounds.py` has the table and one recipe for each event. `python3 sounds.py train.` makes
  those with that in their name. It also writes `sounds.json`, the subtitles and the list below. A machine's loudness follows its Din in `MachineSpec`: after changing that, make its sound again.
- `python3 check_sounds.py -v` measures every file: loudness, peaks, where in the spectrum it lies, seams of loops, silence. `SoundChecks` in the normal tests checks files, subtitles, size and `Sounds.java`.
- **Loops:** `core/sound/Chorus` decides who is heard (32 voices at most, 3 of a kind, one for a field of equal things within 11 blocks), `client/sound/Loops` plays them. Both are fed by `Hum`.
  A player's own settings: `hum` and `hum_voices`.

## The list

In `Sounds.java` by these names. "Heard" is how many blocks away it is just gone.

<!-- written by tools/gen/sounds.py from here on -->

### Machines at work (loops; the client starts and stops them by itself for every machine whose id is here)

| Sound | Heard | Subtitle | When |
| --- | --- | --- | --- |
| `machine("burner_drill")` | 20 | Burner drill grinds | loop |
| `machine("bore")` | 28 | Ore drill grinds | loop |
| `machine("arc_kiln")` | 18 | Arc kiln crackles | loop |
| `machine("stone_fabricator")` | 16 | Stone fabricator hammers | loop |
| `machine("iron_fabricator")` | 20 | Iron fabricator hammers | loop |
| `machine("diamond_fabricator")` | 24 | Diamond fabricator hammers | loop |
| `machine("mixer")` | 20 | Chemical mixer churns | loop |
| `machine("still")` | 22 | Oil still bubbles | loop |
| `machine("intake_pump")` | 10 | Water pump splashes | loop |
| `machine("seep_jack")` | 24 | Oil pump clanks | loop |
| `machine("boiler")` | 18 | Boiler simmers | loop |
| `machine("steam_engine")` | 22 | Steam engine beats | loop |
| `machine("flywheel")` | 12 | Battery hums | loop |
| `machine("reckoner")` | 12 | Research desk ticks | loop |
| `machine("tuning_mast")` | 16 | Tuning mast hums | loop |
| `machine("pump")` | 11 | Pump whirs | loop |
| `machine("ember_reactor")` | 24 | Ember reactor rumbles | loop |
| `machine("heat_exchanger")` | 16 | Heat exchanger hisses | loop |
| `machine("turbine")` | 32 | Turbine howls | loop |
| `machine("great_bell")` | 40 | Great bell is tuned | loop: while it takes power |
| `machine("lava_engine")` | 32 | Lava engine thuds | loop |
| `machine("echo_chamber")` | 24 | Echo chamber rings | loop: louder and higher the faster it goes |
| `machine("hush_post")` | 16 | Hush post draws breath | loop |
| `machine("echo_relay")` | 12 | Echo relay murmurs | loop |
| `machine("netherite_fabricator")` | 28 | Netherite fabricator hammers | loop |
| `machine("din_dynamo")` | 22 | Din dynamo thrums | loop: higher and louder the more noise it hears |
| `machine("deep_drill")` | 48 | Deep drill gnaws at the bedrock | loop: the loudest but the bell |
| `machine("tuner")` | 20 | Tuning stand hums | loop |
| `REACTOR_SONG` | 28 | Ember reactor sings | loop: on top of its rumble while it is in tune |

### Machines, moments

| Sound | Heard | Subtitle | When |
| --- | --- | --- | --- |
| `REACTOR_TUNE` | 32 | Ember reactor finds its note | it comes in tune |
| `REACTOR_ALARM` | 48 | Reactor alarm rings | too hot, every 16 ticks |
| `REACTOR_CRACK` | 96 | Ember reactor cracks |  |
| `REACTOR_MEND` | 18 | Reactor is mended | every 30 ticks while mended |
| `BELL_RING` | 192 | Great bell rings | one stroke |
| `BELL_FAR` | 32 | A bell rings far away | to players who are out of reach of the stroke |
| `BELL_ECHO` | 32 | The bell answers from the other world | the echo crystal clapper, in the other world |
| `BELL_CAST` | 20 | Casting is hung | a casting goes into the bell |
| `ECHO_RING` | 20 | Echo crystal rings | an Echo Chamber has finished something; an echo crystal is used |
| `ECHO_SEND` | 18 | Echo relay answers | a signal comes through from the other world |

### Moving things

| Sound | Heard | Subtitle | When |
| --- | --- | --- | --- |
| `BELT_RUN` | 9 | Belt hums | loop, by itself |
| `BELT_RUSH` | 12 | Netherite belt rushes | loop, by itself: the fourth tier |
| `BELT_PUT` | 10 | Item laid on a belt |  |
| `BELT_TAKE` | 10 | Item taken off a belt |  |
| `ARM_BURNER` | 18 | Burner arm creaks | one swing (the client does it) |
| `ARM_SWING` | 12 | Swing arm turns | one swing |
| `ARM_LONG` | 14 | Long arm turns | one swing |
| `ARM_QUICK` | 11 | Quick arm snaps | one swing |
| `ARM_BULK` | 16 | Bulk arm heaves | one swing |
| `POLE_ON` | 14 | Power pole switched on |  |
| `POLE_OFF` | 14 | Power pole switched off |  |
| `WIRE_JOIN` | 12 | Wire joined | power wires and signal cables |
| `WIRE_CUT` | 12 | Wire cut | power wires and signal cables |
| `SEEP_BUBBLE` | 10 | Oil bubbles |  |

### Tools, plans, notices

| Sound | Heard | Subtitle | When |
| --- | --- | --- | --- |
| `TOOL_PLACE` | 16 | Heavy thing set down | machines, cars and vehicles |
| `TOOL_SPANNER` | 14 | Spanner turns |  |
| `TOOL_COPY` | 8 | Settings copied |  |
| `TOOL_PASTE` | 12 | Settings put on |  |
| `TOOL_REFUSE` | 8 | Won't go | something is refused: no room, wrong thing |
| `TOOL_PLATE` | 12 | Tuning plate put in |  |
| `TOOL_REPAIR` | 18 | Something is mended | repair kit on walls, vehicles and train cars |
| `TOOL_FORK` | 14 | Tuning fork rings | pitch by the noise here |
| `PLAN_RUSTLE` | 8 | Plan rustles |  |
| `TAG_ON` | 10 | Tag stuck on |  |
| `TAG_OFF` | 10 | Tag pulled off |  |
| `NOTICE_RESEARCH` | 16 | Research done |  |
| `NOTICE_CRAFT` | 16 | Crafting done | the whole queue of hand crafting is through |
| `NOTICE_CRAFT_STEP` | 16 | Something is put together | one piece of it is done |
| `NOTICE_ALERT` | 16 | Alert | something wants a look |
| `NOTICE_ALARM` | 16 | Alarm | the works are under attack |

### Turrets and the long gun

| Sound | Heard | Subtitle | When |
| --- | --- | --- | --- |
| `TURRET_SHOOT` | 32 | Crossbow turret shoots |  |
| `TURRET_LOAD` | 14 | Clips put in |  |
| `TURRET_BEAM` | 24 | Beam turret burns | loop: pitch by its heat |
| `TURRET_BEAM_START` | 24 | Beam turret lights up |  |
| `TURRET_FLAME` | 24 | Flame turret roars | loop |
| `TURRET_WAGON` | 40 | Gun wagon fires |  |
| `LONG_GUN_LOAD` | 24 | Long gun loads |  |
| `LONG_GUN_FIRE` | 160 | Long gun fires |  |
| `LONG_GUN_FALL` | 80 | Shell howls down | a second before it lands |
| `LONG_GUN_LAND` | 96 | Shell lands | on top of blast.big |
| `POST_WARN` | 64 | Listening post warns |  |

### Guns, charges, armour

| Sound | Heard | Subtitle | When |
| --- | --- | --- | --- |
| `GUN_REPEATER` | 32 | Repeater fires |  |
| `GUN_SCATTER` | 48 | Scatter gun fires |  |
| `GUN_LAUNCHER` | 40 | Blast launcher fires |  |
| `GUN_LANCE` | 20 | Flame lance spits |  |
| `GUN_EMPTY` | 10 | Gun clicks |  |
| `GUN_LOAD` | 12 | Gun is loaded |  |
| `HIT_MARK` | 8 | Shot hits |  |
| `HIT_KILL` | 8 | Skarn falls |  |
| `CHARGE_THROW` | 14 | Something is thrown |  |
| `CHARGE_SET` | 14 | Charge is set |  |
| `CHARGE_TAKE` | 10 | Charge is taken up |  |
| `GOO_SPLASH` | 22 | Goo splashes |  |
| `BLAST_SMALL` | 48 | Blast |  |
| `BLAST_BIG` | 80 | Big blast |  |
| `BLAST_EMBER` | 192 | Ember shell goes off |  |
| `SUIT_ZAP` | 18 | Zapper crackles |  |
| `SUIT_PULSE` | 24 | Pulse thuds |  |
| `SUIT_LAVA_STEP` | 14 | Lava crusts over | a step on lava with the Cinder Lining |
| `SUIT_ECHO_SIGHT` | 24 | Echo sight rings | the tuning fork is struck and answers through rock |
| `SUIT_SHIELD` | 16 | Shield holds |  |
| `SUIT_SHIELD_BREAK` | 20 | Shield gives out |  |
| `SUIT_PLUG_IN` | 10 | Plug-in goes in |  |
| `SUIT_PLUG_OUT` | 10 | Plug-in comes out |  |
| `HOPPER_BUTT` | 12 | Tin hopper butts |  |
| `HOPPER_DONE` | 12 | Tin hopper runs down |  |

### Vehicles

| Sound | Heard | Subtitle | When |
| --- | --- | --- | --- |
| `VEHICLE_BUGGY` | 32 | Buggy rattles | loop |
| `VEHICLE_CRAWLER` | 40 | Crawler growls | loop |
| `VEHICLE_WALKER` | 28 | Walker hums | loop |
| `VEHICLE_GET_IN` | 14 | Hatch closes |  |
| `VEHICLE_STOW` | 14 | Vehicle folds up |  |
| `VEHICLE_START` | 20 | Engine starts |  |
| `VEHICLE_STALL` | 20 | Engine dies |  |
| `VEHICLE_SKID` | 18 | Wheels slide |  |
| `VEHICLE_BUMP` | 24 | Vehicle bumps |  |
| `VEHICLE_HIT` | 22 | Vehicle is hit |  |
| `VEHICLE_BREAK` | 36 | Vehicle breaks down |  |
| `VEHICLE_CRUSH` | 24 | Stone is crushed | vehicles and trains that run over Skarn |
| `VEHICLE_CANNON` | 80 | Crawler cannon fires |  |
| `VEHICLE_STEP` | 28 | Walker steps |  |

### Trains

| Sound | Heard | Subtitle | When |
| --- | --- | --- | --- |
| `TRAIN_ROLL` | 40 | Train rolls | loop |
| `TRAIN_RUSH` | 56 | Train rushes | loop: high speed |
| `TRAIN_BRAKE` | 32 | Train brakes | loop |
| `TRAIN_BURN` | 22 | Train car burns | loop: a badly hurt car smokes |
| `TRAIN_CHUFF` | 40 | Engine puffs | one beat of its pistons, in time with the wheels |
| `TRAIN_CLACK` | 24 | Wheels clack | a pair of wheels goes over a joint |
| `TRAIN_STEAM` | 24 | Engine lets off steam | it sets off or has stopped |
| `TRAIN_WHISTLE` | 128 | Train whistles | crossings, portals, leaving a station |
| `TRAIN_COUPLE` | 18 | Cars are coupled |  |
| `TRAIN_UNCOUPLE` | 18 | Cars are uncoupled |  |
| `TRAIN_HIT` | 26 | Train car is hit |  |
| `TRAIN_BREAK` | 64 | Train car breaks up |  |
| `TRAIN_PORTAL` | 40 | Train goes through a portal | once for each car, both sides |
| `RAIL_SIGNAL` | 14 | Rail signal drops |  |
| `RAIL_SWITCH` | 14 | Rails are switched |  |

### Drones

| Sound | Heard | Subtitle | When |
| --- | --- | --- | --- |
| `DRONE_FLY` | 20 | Drone buzzes | loop, by itself |
| `DRONE_TOWER` | 18 | Drone tower charges | loop, by itself |
| `DRONE_CLAW` | 12 | Drone grabs | takes up or puts down |
| `DRONE_GIVE` | 12 | Drone delivers | to a player |
| `DRONE_TOWER_PUT` | 12 | Drone put into its tower |  |

### The Skarn

| Sound | Heard | Subtitle | When |
| --- | --- | --- | --- |
| `CHIPPER.step()` | 14 | Chipper skitters |  |
| `CHIPPER.idle()` | 16 | Chipper chitters |  |
| `CHIPPER.strike()` | 16 | Chipper winds up | starts its blow |
| `CHIPPER.land()` | 16 | Chipper bites | the blow lands, the stone flies |
| `CHIPPER.hurt()` | 18 | Chipper chips |  |
| `CHIPPER.death()` | 20 | Chipper falls apart |  |
| `RAM.step()` | 24 | Ram stamps |  |
| `RAM.idle()` | 24 | Ram grumbles |  |
| `RAM.strike()` | 32 | Ram charges | starts its blow |
| `RAM.land()` | 36 | Ram slams | the blow lands, the stone flies |
| `RAM.hurt()` | 26 | Ram cracks |  |
| `RAM.death()` | 32 | Ram falls apart |  |
| `LOBBER.step()` | 20 | Lobber treads |  |
| `LOBBER.idle()` | 24 | Lobber mutters |  |
| `LOBBER.strike()` | 24 | Lobber winds up | starts its blow |
| `LOBBER.land()` | 28 | Lobber throws | the blow lands, the stone flies |
| `LOBBER.hurt()` | 24 | Lobber cracks |  |
| `LOBBER.death()` | 28 | Lobber falls apart |  |
| `MONOLITH.step()` | 56 | Monolith treads |  |
| `MONOLITH.idle()` | 48 | Monolith groans |  |
| `MONOLITH.strike()` | 56 | Monolith lifts its foot | starts its blow |
| `MONOLITH.land()` | 72 | Monolith stamps | the blow lands, the stone flies |
| `MONOLITH.hurt()` | 36 | Monolith cracks |  |
| `MONOLITH.death()` | 72 | Monolith comes down |  |
| `SPIRE.idle()` | 24 | Spire hums |  |
| `SPIRE.strike()` | 40 | Spire winds up |  |
| `SPIRE.land()` | 48 | Spire throws |  |
| `SPIRE.hurt()` | 28 | Spire cracks |  |
| `SPIRE.death()` | 56 | Spire comes down |  |
| `SKARN_CINDER_IDLE` | 20 | Cinder Skarn smoulders | on top of the kind's own voice |
| `SKARN_CINDER_STRIKE` | 26 | Cinder Skarn flares up | on top of land, when what it hits is set alight |
| `SKARN_CINDER_DEATH` | 28 | Cinder Skarn goes out | on top of death |
| `SKARN_CRUMBLE` | 24 | Skarn goes back to rubble |  |
| `SKARN_SHARD` | 36 | Thrown stone shatters |  |
| `SKARN_GROW` | 36 | Spire pushes out of the ground |  |
| `SKARN_QUAKE` | 72 | The ground shakes | while a column comes up, every 40 ticks |
| `SKARN_RISE` | 112 | Skarn break out of the ground |  |
| `SKARN_HORN` | 192 | A horn of stone | an attack sets out |
| `SKARN_HEARD` | 64 | Something has heard you | the first nest is half full |
| `SKARN_HORDE` | 96 | The ground rumbles | loop, by itself: many of them, far off or near |
| `NEST_HUM` | 18 | Nest hums | loop, by itself |
| `NEST_STIR` | 32 | Nest stirs | it wakes, or takes in a lot of noise |
| `NEST_HIT` | 24 | Nest chips |  |
| `NEST_BREAK` | 56 | Nest bursts |  |
| `NEST_GROW` | 32 | A new nest grows |  |
| `NEST_BEATEN` | 64 | The land falls quiet | the last nest of a field is gone |

### Echo Gate

| Sound | Heard | Subtitle | When |
| --- | --- | --- | --- |
| `GATE_OPEN` | 32 | Echo gate charges | somebody stands in it: it winds up and the veil is there. 1.1 seconds |
| `GATE_CLOSE` | 24 | Echo gate goes dark |  |
| `GATE_PASS` | 40 | Somebody goes through the gate | at both ends |
| `GATE_VEIL` | 18 | Echo gate shimmers | loop: while the veil is up |

### The Howler

| Sound | Heard | Subtitle | When |
| --- | --- | --- | --- |
| `HOWL_DRINK` | 16 | Howler draws breath | loop: pitch by how fast it fills |
| `HOWL_FULL` | 16 | Howler is full | once, when it is ready |
| `HOWL_SHOUT` | 160 | Howler shouts | 1.2 seconds |

### The Mother Seam and the Colossus

| Sound | Heard | Subtitle | When |
| --- | --- | --- | --- |
| `SEAM_BEAT` | 48 | Something beats in the rock | one beat, every 4 seconds; faster when it is hurt |
| `SEAM_HIT` | 32 | Mother Seam chips |  |
| `SEAM_SHUT` | 48 | Mother Seam grinds shut |  |
| `SEAM_BREAK` | 96 | Mother Seam breaks open |  |
| `COLOSSUS_RISE` | 192 | Colossus stands up | 6 seconds, in one piece |
| `COLOSSUS_STEP` | 64 | Colossus treads |  |
| `COLOSSUS_STOMP_UP` | 48 | Colossus lifts its foot | the warning |
| `COLOSSUS_STOMP` | 96 | Colossus stomps |  |
| `COLOSSUS_SWEEP_UP` | 48 | Colossus draws back its arm | the warning |
| `COLOSSUS_SWEEP` | 72 | Colossus sweeps |  |
| `COLOSSUS_RAIN_UP` | 64 | Seven pipes ring | the warning: one after the other within 1.4 seconds |
| `COLOSSUS_RAIN` | 48 | Basalt shatters | one shard lands |
| `COLOSSUS_ROAR_UP` | 96 | Colossus draws breath | the warning: seven notes that climb within 1.9 seconds |
| `COLOSSUS_ROAR` | 192 | Colossus roars | 1.4 seconds |
| `COLOSSUS_STAGGER` | 72 | Colossus staggers |  |
| `COLOSSUS_SINK` | 64 | Colossus sinks into the lava |  |
| `COLOSSUS_GATHER` | 64 | Colossus gathers stone |  |
| `COLOSSUS_HURT` | 32 | Colossus cracks |  |
| `COLOSSUS_DEATH` | 192 | Colossus comes down | 7 seconds, in one piece |

### The Stone Guard (step, hurt and death: RAM and MONOLITH a little higher)

| Sound | Heard | Subtitle | When |
| --- | --- | --- | --- |
| `GUARD_WAKE` | 24 | Stone guard wakes |  |
| `GUARD_ORDER` | 16 | Stone guard listens | a short fork note; three pitches for three orders |
| `GUARD_IDLE` | 20 | Stone guard hums | now and then |
| `GUARD_STRIKE` | 28 | Stone guard strikes | on top of land() |

### The Skyship

| Sound | Heard | Subtitle | When |
| --- | --- | --- | --- |
| `SHIP_BURNER` | 40 | Burner roars | loop: while it rises |
| `SHIP_PROPS` | 56 | Propellers beat | loop: by its speed |
| `SHIP_WIND` | 16 | Wind in the ropes | loop: for those on board, by its speed |
| `SHIP_CREAK` | 20 | Ropes creak | now and then, and when it turns hard |
| `SHIP_MOOR` | 36 | Skyship is moored | it takes hold of the mast, and lets go |
| `SHIP_DROP` | 28 | Something is dropped | a charge or a shell leaves the rack |
