# Clamorworks: the blueprint

Clamorworks is an original factory-automation mod for Minecraft 1.21.1 (NeoForge + Fabric, Java 21, Mojang names +
Parchment). You lay belts, feed machines, research with punch cards, and defend the works from the Skarn.

**Originality rule (applies to every file).** This is its own game. Do not copy any other game's names, creature
designs, item icons, machine silhouettes, UI layout, colour coding, recipes, ratios, numbers, tech tree or text. Genre mechanics
(belts with lanes, loader arms, crafting machines, research, tower defence) are fine; the expression must be ours.

## 1. Theme and look

*Loudness* is the core twist. Machines make **Din**. Din spreads through the land, is soaked up by wool, leaves, snow
and Felt Panels, and wakes the **Skarn**: dormant living rock. They are stone, never insects or worms, and never
spit, burrow or bite.

**The look is brutalist and minimalist** (JR's call; it replaces the earlier brass-and-enamel look everywhere).

- Poured concrete masses, blackened steel, one line of light. Each machine is a still monolith with a deep void cut into it, and
  exactly one thing that moves inside that void. If a detail does not explain what the machine does, it goes.
- Form: big plain slabs, portals, cantilevers, fins, stepped overhangs, square columns. Blunt right angles. 6 to 25 boxes
  a machine, not 100. No rivets, trim, gauges, pipes-as-decoration, filigree, wood, brass, rust or hazard stripes.
- Surface: near-flat concrete, two or three close tones, faint horizontal board-form lines and a rare tie hole. Edges one tone
  lighter on top, one darker underneath. Calm: no busy noise or dither.
- **Light means working.** A thin white slit glows when a machine runs (in the model: on the moving or non-baked part). Nothing else glows.
- **One accent, ultramarine**, used only as a small mark on the front (input/output side) and for the live item in a screen.
- Tiers are read by count, never by colour: Canvas / Link / Glide and Bench / Line / Prime carry one / two / three
  fine white inlaid lines, and get heavier in form.
- Belts: thin concrete kerbs, a matte black surface with the tier's fine white lines and small cross ticks so the motion reads.
- Skarn stay living rock, now as few large, blunt, fractured stones with one clean seam of light: nature's answer to the concrete.
  Smooth calm planes, little texture noise. Grades: Slate (blue-grey, amber seam) -> Clay (muted red-brown, white seam) -> Chalk
  (bone white, crimson seam) -> Obsidian (near black, green seam).
- Screens: flat concrete-white panels, black type, 1px black rules, strict grid, square corners, no bevels, gradients or
  textures. Empty space does the work. Ultramarine marks the one active thing.

Palette: concrete 5f5e5a/86847e/a8a59e/c9c6bf/dedbd4, void 1a1a1a, steel 232425/36383a/55585b, light f4f6ff, signal 2438e0,
paper f2f1ed, ink 111111.

Silhouettes: bore = a tall slab portal, steel shaft dropping through a square hole; burner_drill = one thick column with a slot and a
falling steel weight; stone_kiln = tapered block with one glowing slit; arc_kiln = low wide bunker with a long slit, light
travelling along it; fabricators = heavy roof slab floating over a base on inset columns, a steel block pressing in the gap;
mixer = plain octagonal silo with one tall window, blade turning; still = three square towers of falling height, lids lifting;
intake_pump = cube with a square mouth, one paddle; seep_jack = two fins with a concrete weight sliding between them; boiler = long low
vault of repeated fins, a lid breathing; steam_engine = cantilevered slab over one thick steel disc wheel; sunplate = black slab hinged on
a wedge; flywheel = heavy disc lying between two piers; reckoner = inverted stepped pyramid (wider at the top) with a grid of
slots, one shutter row moving; great_bell = a concrete tower with a tall rectangular void and a plain square steel bell; bolt_turret =
wedge-topped block with five square bores; lens_turret = square column with one eye of light; arms = a flat steel bar in two
segments on a concrete cube, square suction pad; line_post = a thin fin with a notch; pylon = a T-shaped mast.

## 2. Content ids (namespace `clamorworks`)

Footprint is `radius` (0 = 1x1, 1 = 3x3, 2 = 5x5) x height in blocks. The controller block is bottom centre.

### Logistics
| id | notes |
| --- | --- |
| canvas_belt, link_belt, glide_belt | speed 16 / 32 / 64 units per tick (256 units = 1 block), 2 lanes, 4 items per lane per block: 10 / 20 / 40 items a second. Slopes up/down one block |
| canvas_dive, link_dive, glide_dive | belt goes underground; up to 4 / 6 / 8 blocks between the ends. Blockstate `exit=true/false` |
| canvas_divider, link_divider, glide_divider | 1 block: in from behind, out front/left/right in turn, lanes kept; optional filter item always goes front |
| burner_arm, swing_arm, long_arm, quick_arm | moves items from behind it to in front of it. long reaches 2. Redstone stops an arm. Swing time 40 / 24 / 24 / 12 ticks. Filter slot on quick_arm |
| line_post, pylon | power poles. Wire reach 8 / 20 blocks, supply square radius 3 / 5. Auto-connect when placed |
| pipe, tank (r1 h3) | fluids. One fluid per connected network |

### Machines
| id | r x h | power | role |
| --- | --- | --- | --- |
| burner_drill | 0x2 | fuel | mines lodes in 3x3 under it |
| bore | 1x3 | 6 | mines lodes in 5x5 under it |
| stone_kiln | 0x2 | fuel | smelts |
| arc_kiln | 1x2 | 12 | smelts, 2.5x |
| bench_fabricator, line_fabricator, prime_fabricator | 1x2 | 5/10/20 | crafts a chosen recipe; speed 0.5/1/2 |
| mixer | 1x3 | 14 | chemistry (fluids) |
| still | 1x4 | 24 | refines crude into vapor + tar |
| intake_pump | 0x1 | none | water, placed next to water |
| seep_jack | 1x3 | 8 | pumps crude, placed on a seep |
| boiler | 1x2 | fuel | water -> steam |
| steam_engine | 1x2 | makes 60 | steam -> power |
| sunplate | 1x1 | makes 6 by day | |
| flywheel | 1x2 | stores 2000 | spins faster the fuller it is |
| reckoner | 1x2 | 8 | eats punch cards, does research |
| great_bell | 2x6 | 200 | the ending: 60 bell_cast, then ring it |

### Defence and ground
bulwark (wall block), felt_panel (soaks Din), bolt_turret (r0 h2, ammo), lens_turret (r0 h2, power 20 while firing),
geode (Skarn nest, r1 h2), lode_iron, lode_copper, lode_coal, lode_stone (each with `richness` 0..7),
seep (crude source block), filler (invisible footprint block).

### Items
cog, wire_coil, relay, logic_core, steel_ingot, motor, tar, resin, sulfur, cell, frame, bolt_clip, hard_clip,
skarn_shard, brass_card, verdigris_card, iron_card, tar_card, volt_card, star_card (punch cards), bell_cast,
spanner (rotate; sneak = pick up), tuning_fork (reads Din), skarn_chipper_egg, skarn_ram_egg, skarn_lobber_egg,
skarn_monolith_egg. Vanilla iron/copper/gold ingots, raw ores, coal, stone, redstone, glass and planks are used as they are.

### Entities
skarn_chipper (small, quick, three-legged spinning plinth), skarn_ram (heavy slab on four pillar legs, charges),
skarn_lobber (floating ring of stones round a bowl, lobs shards), skarn_monolith (walking stone arch, huge),
skarn_shot (lobbed shard projectile), bolt (turret tracer, client effect only if simpler).

### Fluids (enum in core, not Minecraft fluids)
WATER, STEAM, CRUDE, VAPOR, ACID.

## 3. Model format (one source for the mock page and the game)

`tools/gen/` (Python, PIL) writes everything under `common/src/main/resources/assets/clamorworks/`.
Each model is `cw_models/<id>.json`:

```
{"id":"bore","size":[3,3,3],
 "bones":[{"name":"root","parent":null,"pivot":[8,0,8],"rot":[0,0,0],"baked":true,
           "quads":[{"t":"concrete","n":[0,1,0],"g":0,"v":[x,y,z,u,v, x,y,z,u,v, x,y,z,u,v, x,y,z,u,v]}]}],
 "anims":{"work":{"length":2.0,"loop":true,"channels":[
           {"bone":"bit","prop":"rot","ease":"linear","keys":[[0,0,0,0],[2,0,360,0]]}]}}}
```

- Units are pixels (16 = 1 block), y up, the controller block is x,z 0..16 (so a 3x3 machine spans -16..32). Front is
  north (-z). Quads are counter-clockwise seen from outside; u,v are 0..16 inside texture `t`
  (`textures/block/<t>.png`, 16x16, drawn from the block atlas). `g`=1 is full-bright.
- `pivot` is absolute model space. A bone's matrix is parent * T(pivot+pos) * Rz * Ry * Rx * S(scale) * T(-pivot), where
  rot = bone.rot + animated rot (degrees), pos and scale come from the anims (default 0 and 1).
- `ease` is `linear` or `smooth` (smoothstep) between keys. keys are [time, x, y, z].
- `baked:true` bones never move and lie inside -16..32 on every axis: the generator also writes them as a vanilla block
  model, `models/block/<id>.json` (elements, no rotation), which is what the chunk draws. The game's renderer draws only the
  other bones; the mock draws all of them.
- Creatures use the same format, feet at y=0, centred on x=8,z=8, facing north. Textures that change by grade are named with
  the suffix `_g0`; the renderer swaps `_g0` for `_g1`.. `_g3` (all four files must exist).

Animation names: machines `work` (loop), optional `idle`. Arms: `swing` (length 1.0: 0 = over the pickup behind (south),
0.5 = over the drop in front (north), 1 = back). Turrets: bone `yaw` and bone `pitch` are turned by code, `fire` one-shot. Skarn: `idle`, `walk`,
`attack`, `death` (`death` one-shot). geode: `idle`, `hurt`. great_bell: `idle`, `ring`. flywheel: `work` is one turn.

Belts: `cw_models/<tier>_belt_{straight,left,right,up,down}.json` hold only the frame (rails, rollers, legs); the moving
surface is drawn by code/mocks from `textures/block/<tier>_surface.png` (32x32 = the 16x16 pattern tiled 2x2, moving towards
-v) at y=4px, x 2..14. `<tier>_surface_anim.png` + `.mcmeta` is the same pattern as a vanilla animated texture at the same speed, used by
the baked model at y=3.8px for distant belts. `left` means the belt's input comes from its left side.

## 4. Code layout (`common/src/main/java/io/github/pirut/clamorworks/`)

- `core/**`: plain Java, **no Minecraft imports**. Tested with plain `javac`/`java` here, and by JUnit in CI.
- everything else: Minecraft code for both loaders. Only APIs both loaders share; loader-only things go through `Platform`.
- `client/**`: client-only classes, never referenced from common classes outside `client/` (dedicated servers must start).
- Registration only through `Reg` (see Reg.java). No DeferredRegister, no static `new Block` outside a Reg factory.
- Networking through Pirut Lib's `Net.toClient / toServer` (CompoundTag messages), server hooks through `ServerEvents`, saved
  data through `Stores` (per-level data: `level.getDataStorage()`).
- This container cannot compile against Minecraft (the Maven hosts are blocked). Write 1.21.1 signatures with care; use the
  other mods in this repo as references; CI compiles.

## 5. Shared interfaces (agree on these exactly)

```java
// core.belt (plain Java)
final class BeltGraph<T> {
  static final int UNIT=256, SPACING=64, PER_LANE=4, LEFT=0, RIGHT=1;
  enum Kind { BELT, DIVE_IN, DIVE_OUT, DIVIDER }   enum Slope { FLAT, UP, DOWN }   enum Shape { STRAIGHT, LEFT, RIGHT }
  record Spec(Kind kind, int dir, Slope slope, int speed, int reach)   // dir: 0 north(-z) 1 east(+x) 2 south(+z) 3 west(-x)
  Cell<T> put(int x,int y,int z, Spec s);  void remove(int x,int y,int z);  Cell<T> get(int x,int y,int z);  void tick();  int size();
  void dividerFilter(Predicate) is per cell: Cell.filter
  static final class Cell<T> {
    int x,y,z; Spec spec; Predicate<T> filter;
    Shape shape();                 // from the belts feeding it: one side feeder and none behind = curve
    int count(int lane); T item(int lane,int i); int pos(int lane,int i); int prevPos(int lane,int i);  // i=0 is furthest along; pos 0..255
    boolean insert(int lane,int pos,T item);   // false if it would overlap
    T take(int lane,int i);                    // removes and returns
    boolean moving(int lane);                  // false when backed up
    int version();                             // +1 on any change that is not plain flow (insert, take, topology)
    void set(int lane,int[] pos,List<T> items); // replaces contents (sync, load)
  }
}
final class BeltPath { static void sample(Shape shape, Slope slope, int lane, double t /*0..1*/, float[] out /*x,y,z,yawDeg, pitchDeg in block units, facing north*/); }

// core (plain Java)
enum Fluid { WATER, STEAM, CRUDE, VAPOR, ACID; int color(); }
enum MachineSpec { BURNER_DRILL, BORE, ...; String id(); int radius(); int height(); double powerUse(); double powerMake(); double din();
                   double speed(); Category category(); int inputs(); int outputs(); boolean fuel(); int tank(); static MachineSpec byId(String) }
enum Category { NONE, DRILL, SMELT, CRAFT, CHEM, REFINE, PUMP, SEEP, BOIL, ENGINE, SUN, FLYWHEEL, RESEARCH, BELL }
record Ing(String item, int count) {}            // full ids: "minecraft:iron_ingot", "clamorworks:cog"
record FluidAmount(Fluid fluid, int amount) {}
record Recipe(String id, Category category, List<Ing> in, List<FluidAmount> fluidIn, List<Ing> out, FluidAmount fluidOut /*or null*/, int ticks, String tech /*or null*/) {}
final class Recipes { static List<Recipe> all(); static List<Recipe> in(Category c); static Recipe byId(String id); }
record Tech(String id, String name, String blurb, String icon /*item id*/, List<String> needs, Map<String,Integer> cards /*per unit*/, int units, int ticks, Map<String,Double> bonus, int x, int y) {}
final class TechTree { static List<Tech> all(); static Tech byId(String id); }
final class Research { Set<String> done; String current; double progress; boolean has(String); double bonus(String key); boolean start(String id);
                       boolean work(double units); /*adds progress; true when a tech finished*/ }
final class PowerNet { static Result solve(double demand,double supply,double stored,double capacity); record Result(double satisfaction,double used,double storedDelta) }
final class FluidNet { ... one fluid, amount, capacity (100 per pipe, 2500 per tank) ... }
final class DinField { void add(int cx,int cz,double din); double at(int cx,int cz); void soak(int cx,int cz,double perStep); void step(); iterate/save }
final class Waking { double level /*0..1*/; int grade(); wave composition from level and absorbed Din }

// Minecraft side
class FillerBlock { static BlockPos controllerPos(BlockState filler, BlockPos pos); }           // machine package
final class Ports { static ItemPort at(Level level, BlockPos pos); }                             // logistics package: belts, machines (through fillers), vanilla Containers
final class PowerGrid { static PowerGrid of(ServerLevel level); add/remove nodes and posts }     // logistics package
final class FluidGrid { static FluidGrid of(ServerLevel level); int pull(BlockPos machinePart, Fluid f, int max); int push(BlockPos machinePart, Fluid f, int amount); } // logistics package
final class Din { static void emit(ServerLevel level, BlockPos pos, double amount); static double at(ServerLevel, BlockPos); } // skarn package
final class TechState extends SavedData { static TechState get(MinecraftServer s); Research research(); }   // machine package
final class ClientTech { static Research research(); }                                           // client package, synced copy
final class PartModel { static PartModel get(String id);                                         // client package (machine agent)
   void render(PoseStack ps, MultiBufferSource buf, int light, int overlay, String anim, float timeSeconds, Options o);
   static class Options { int grade=0; boolean skipBaked=true; Map<String,float[]> extraRot; float alpha=1; int tint=-1; } }
final class ModItems { static final Reg<Item> COG, ...; static void init(); static ItemStack stack(String id,int n); }  // machine agent
```

## 6. Ownership

| Area | Owner | Paths |
| --- | --- | --- |
| Machine, belt, item art | art-machines | `tools/gen/{machines,belts,items}.py` |
| Skarn, geode, turret, bell, lode art | art-skarn | `tools/gen/skarn.py` |
| Mock page | mock | `tools/mock/**` |
| Plain-Java core + tests | core | `core/**`, `common/src/test/java/**` |
| Belts, arms, posts, pipes | logistics | `logistics/**`, `client/Logistics*`, `client/logistics/**` |
| Machines, menus, screens, tech, items | machines | `machine/**`, `ModItems.java`, `client/Machine*`, `client/PartModel.java`, `client/screen/**`, `client/ClientTech.java` |
| Skarn, nests, turrets, Din, lodes, worldgen | skarn | `skarn/**`, `client/Skarn*`, `client/skarn/**` |
| Loaders, demo, data files, CI, docs | platform | `neoforge/**`, `fabric/**`, `DemoCommand.java`, `tools/gen/data.py`, `.github/workflows/clamorworks-screenshots.yml`, README, CHANGELOG |
