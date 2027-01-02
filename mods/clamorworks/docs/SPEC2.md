# Clamorworks, part 2: the full factory

JR's asks (2027-01-01): better belts, enemies in great numbers, every kind of system a big factory game has, and vanilla blocks wherever they make sense.
Part 1 (SPEC.md) still holds: look ("Function first", Minecraft pixels), model format, registration, networking, no Minecraft in `core/`.

**Originality.** Cover the whole genre, but as our own game: our own names, recipes, numbers, tech, art and screens. Never look up or reproduce another
game's recipes, ratios, costs, stats, layouts, icons or text, and never name one in a file. If a value or design comes to mind "because that is
what it is there", pick something else that fits our own economy.

**Vanilla first.** Before adding a block or item, ask whether Minecraft already has it. If yes, use it: furnace, blast furnace, chest, barrel, hopper, rails, minecarts,
redstone, comparator, redstone lamp, note block, doors, wool, obsidian, armour, crossbow, maps, TNT, cauldron. Our machines and arms must work with them. New blocks only
for what vanilla can't do. Recipes lean on vanilla parts.

**Plain words.** Names say what a thing is ("Rail Signal", "Builder Drone"). Every block and item has one plain line, used by the tooltip and the look-at label (`machine/Look`, `Txt`).

## Retired (vanilla does it)
- `stone_kiln`: use the furnace, smoker-speed blast furnace; arms feed ore from any side into the top slot, fuel into the fuel slot, and take the result. Steel: craft
  `steel_blend`, then smelt it in any furnace (vanilla smelting + blasting recipe JSON). `arc_kiln` stays as the powered upgrade.
- `bulwark`: Skarn break blocks by vanilla hardness and blast resistance, so obsidian, deepslate and iron blocks are the walls. - `felt_panel`: wool (all colours), carpets, leaves, snow and moss soak noise.
- Drills also mine vanilla ore blocks in their area (wearing each out after a fair number of units).

## Systems
| Package | System | What it covers |
| --- | --- | --- |
| skarn | **Swarm** | hundreds at once. See below |
| rail | **Trains** on vanilla rails | Engine (fuel, later powered), cargo car, tank car, couples vanilla minecarts too; long trains; drives itself by a route of named stations with leave rules (full, empty, time, signal); Station post; Rail Signal and Chain Signal with block sections, no collisions, no deadlock at a simple crossing; picks its way at junctions and flips them; arms, hoppers and pipes load at stations; manual driving; runs over Skarn |
| drone | **Drones and plans** | Drone Tower (range, charging pads), Carrier Drone, Builder Drone; **tags** stuck on any chest or barrel: Supply, Request (with amounts), Store (with filter), Buffer; player delivery and trash; **Plan** item: copy an area, rotate, mirror, ghost preview, paste, book of plans, text export/import; Take-down marker; Upgrade marker; builders place, remove and repair from stock; works by hand without drones too; any block, vanilla included |
| logic | **Logic and numbers** | Signal Cable linking blocks, carrying a count per item or named signal; Sensor (chest, belt, tank, power, train, drone stock); Calculator; Comparer; Constant; memory by looping; display on signs and lamps; note block alarm; outputs redstone; arms, belts, dividers, machines, signals, pumps take a condition; **Works Ledger** screen: made/used per minute graphs, power graph, alerts; **Works Map** screen: chunks, noise, nests, trains, drones, damage alerts |
| gear | **Player gear, vehicles, more turrets** | Repeater Rifle, Scatter Gun, Blast Launcher, Flame Lance, throwing charges, slow goo; plug-ins that fit into vanilla armour (shield, runner, night eyes, cells, mini drone dock, zapper, jump) with a small grid screen; Buggy and Crawler (armoured, cannon) and a late Walker on legs; Flame Turret (fed with oil), Long Gun (artillery: shells, scouts, clears far nests), Listening Post (radar) |
| heat | **Heavy industry** | tuning plates in machine slots: Swift, Thrifty, Plenty, Quiet, in stone/iron/diamond; Tuning Mast that shares plates with machines around it; oil in depth: heavy, light, grease, cracking, solid fuel, barrels; Pump and underground pipe; Ember lode and fuel cells, Ember Reactor, heat pipes, Heat Exchanger, Turbine, reprocessing; bigger sun and battery research; endless research steps (damage, yield, speed, quiet); faster crafting of everything; the Great Bell as the finish, repeatable |

### Swarm
The land is full of them. Nests come in fields of 6-20 geodes, each field guarded by 50-120 idle Skarn. Early attacks bring 15-35; mid 90-220; late 300-600 in
several columns from different sides, often. Chippers are many and weak alone; grades and big ones mix in. Nests spread in groups when ignored. They march together by a
shared flow field (core/swarm, plain Java), not by per-mob pathfinding; cheap crowd separation instead of entity pushing; AI work spread over ticks; dormant when far.
Goal: 400 marching Skarn under 12 ms a tick on a CI runner, drawn from cached meshes with a far LOD. Turret numbers, ammo and targeting follow. Config `swarm` (multiplier) and
`swarm_cap` (most alive, default 800).

## Working together
- Each system is one vertical owner: its own `core/<pkg>` (plain Java, tested), `<pkg>/**`, `client/<pkg>/**`, `client/<Name>Client.java`, its recipes and techs in
  `core/book/<Name>Book.java`, its names in `tools/gen/names/<pkg>.json`, its checks in `common/src/test/java/.../core/<Name>Checks.java` (add them to CoreChecks with a one-line Edit).
- Shared files (Content, ClientContent, ModItems, MachineSpec, Ports, Look, CoreChecks, CoreTest, data.py, README): only small Edits, re-read right before, never Write over them. Never undo others' work.
- Content classes `RailContent, DroneContent, LogicContent, GearContent, HeatContent` have `init()` and `List<Reg<? extends Item>> ITEMS`; client classes `RailClient, DroneClient, LogicClient, GearClient, HeatClient`
  have `init()`, `register(ClientSink)`, `tick()`. Non-living entities register through Reg; living ones also through the class's `attributes(BiConsumer)`.
- Cross-system hooks (small interfaces in `world/`): `SignalPort` (logic), `EntityPorts` (arms reaching into train cars), `Builder` (plans asking how to copy/restore a block's settings: default = block state + chosen safe NBT), `PlateHolder` (tuning). Owner named first defines
  it early; others code to it.
- Tech grid: each book lays out its techs in its own rows: rail y 8-9, drone 10-12, logic 13-14, gear 15-18, heat 19-23; x 0-11; hang them off existing techs (any row). CoreChecks verifies.
- Art owners: art-machines (belts, rail, drone, logic, heat: `tools/gen/{machines,belts,items,works2}.py`), art-skarn (Skarn, gear, vehicles, turrets: `tools/gen/{skarn,gear}.py`). Until a model lands, code must run with a missing model (PartModel draws nothing, no crash). Code owners list the model ids, bones and anims
  they need at the top of `docs/art/<pkg>.md` FIRST THING, so the art agents can start.
- Nobody but the lead commits, pushes or runs CI. `/tmp/machine-stubs`, `/tmp/skarn-stubs` have hand-written 1.21.1 stubs and check scripts for type-checking offline; copy them, don't edit the originals.
