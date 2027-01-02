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

**The look: Minecraft first, brutalist second.** (JR's call. The brass version was too ornate; the bare concrete version went too far and
stopped looking like Minecraft.) The test for every asset: put it next to a furnace, a piston, a blast furnace, a crafter and a golem. It must look as if
it shipped with the game, just heavier and plainer than its neighbours.

- **Pixels.** 16x16 textures with real Minecraft pixel craft: every face has visible pixel clusters, 4-6 hue-shifted tones, a lit top/left edge and a
  dark bottom/right edge, a frame round panels, seams between stones. Never a flat fill, smooth gradient, thin line or large blank plane. Texel
  density is always 16 px a block: never stretch a texture. Draw our own pixels; do not copy Mojang's textures.
- **Blocks.** Everything snaps to whole pixels, mostly to multiples of 2. Parts are chunky cuboids (2 px thinnest). A 3x3 machine still reads as blocks
  put together: corner posts, a plinth, a cap, a clear front face with a mouth. Rotated parts only where something moves. No smooth cylinders, thin
  slivers, sloped planes or low-poly facets; a wheel is a chunky stepped octagon.
- **Materials, in this order:** dark slab stone (deepslate-like, bricks and polished), lighter smooth stone and tuff-like bricks, iron, copper
  (fresh, with a little green), spruce-like planks for decks, handles and belts' sides. Warm and a bit worn, not white and grey.
- **Still brutalist:** big simple masses, one strong void, one main moving part, little ornament. 15 to 45 boxes a 3x3 machine.
- **Light means working:** a warm furnace/lamp glow (2-4 px wide windows, not hairlines) on a part that is off when idle. Front mark: a small copper plate.
- **Tiers are stone, iron and diamond** (JR), by name, recipe and material: cobble and stone brick; framed iron plate; deep stone with diamond-cyan
  plates (1f7a78/2fb5ab/5de0d3/b5fff4). Readable at a glance, like the tools.
- **Belts:** calm, so that the items stand out: slate hide in two lanes with a slim seam in the tier's colour, soft swells with a lit front edge that show motion
  and direction, low seamless rails in the tier's material on a plank skirt, truly round bends.
- **Skarn:** built like Minecraft mobs: a few axis-aligned cuboids per limb, pixel stone textures, and a face: two glowing eye slots plus the seam. Body parts stay
  boxes; no shards or facets. Grades: Slate (blue-grey, amber) -> Clay (red-brown, white) -> Chalk (bone white, crimson) -> Obsidian (near black, green).
- **Items:** 16x16 icons with the shading, outline and hue-shift of Minecraft items, readable at inventory size.
- **Screens:** Minecraft container screens: the familiar raised panel and sunken 18 px slots in a stone tone, the game's font with its usual label colour,
  pixel progress arrows and flames of our own, buttons drawn with the game's own button widget. Keep the clean layouts and empty space.

Palette guide (ramps, use in-between tones): deep stone 2b2b31/3a3a42/4b4b54/5e5f68/73747d, stone 6b6b6b/7f7f7f/929292/a6a6a4, tuff 4f5148/62655a/787b6e/8f9283,
iron 7e7e80/a8a8a8/c9c9c9/e6e6e6, copper 7a3b28/a3543a/c56f4e/e08f68 with green 4f8f78/6fb093, planks 3d2a18/553b22/6f4f2f/86643d,
belt 1e1c1d/2b292a/3a3738, glow c8641e/f09a32/ffd070/fff2c0.

### Function first (JR: "I can't tell what anything does"). This outranks every style rule above.

**The one-second test:** someone who has only played vanilla Minecraft sees the block with no name and says what it does. If they can't, the
shape is wrong, not the texture. Three layers, all required:

1. **Shape: the machine is a big, obvious version of a thing everyone knows, caught doing its job.** The working part is large (a third to a half
   of the silhouette), out in the open at the front or top, and touches the thing it works on. No plain boxes, frames or towers with a small moving block.
2. **Real stuff in view.** Use things players already read: pick-like drill points, furnace mouths and fire, chimneys, cauldrons, water, hammers and a crafting
   grid, books, bolts, lightning. Show the actual item where it is being worked on (bone `item`, no quads: the game hangs the real item there).
3. **Sign.** A 10-12 px pictogram plate on the front and the same on top for the 3x3 ones, bold, 2-3 colours: pick = mines, flame = smelts, hammer = makes,
   drop = water, bolt = power, flask = chemistry, card = research, arrow = moves. Fabricators and kilns leave the plate empty and carry bone `sign`
   (no quads), where the game shows the item being made.

| Machine | It is plainly a... |
| --- | --- |
| burner_drill | squat iron drill: fire box with flame on the back, one fat stepped spiral point turning into the ground, chute at the front with ore chips |
| bore | the big one: three-legged rig, a drill point nearly 2 blocks long, 1.5 wide at the top, spiral edges, turning and plunging into the lode; ore tray in front |
| stone_kiln | stone oven: wide arched mouth full of fire, an item sitting in the fire, tall chimney |
| arc_kiln | iron oven, twice the mouth, two fat copper electrodes with a lightning arc jumping over the item tray |
| fabricators | a workshop table: 3x3 crafting-grid top, the item on it, a big hammer on an arm that swings down and hits it, a saw blade at the side; stone / iron / diamond hammer head and corners |
| mixer | giant copper cauldron, open top, liquid to the brim, a big paddle stirring it |
| still | copper pot still: fat round-ish kettle over a fire, long neck going up and over, down into a barrel, dripping |
| intake_pump | village pump: spout pouring water into a trough, long handle going up and down |
| seep_jack | well head over a black pool: bucket chain lifting black buckets, tipping into a barrel |
| boiler | big copper water tank lying over a wide fire, glass strip with the water level, fat steam pipe puffing on top |
| steam_engine | a large piston pushing a crank on a wheel as tall as the machine, copper coil at the other side with a lightning sign |
| sunplate | tilted blue panel on a post that follows the sun, sun sign |
| flywheel | a battery: four tall glass-and-redstone cells that fill with glow as it charges (bone `charge`, scaled by code), plus and minus studs |
| reckoner | research desk: big open book, a card feeding into a slot, a row of bookshelves behind, a turning globe |
| tank | glass barrel: liquid in view on all sides, iron hoops |
| bolt_turret | a big crossbow on a swivel with bolts visible in a magazine on top |
| lens_turret | a spyglass-like cannon: fat glass lens in a copper tube on a swivel, glowing when it fires |
| great_bell | a huge bell, shaped and coloured like a bell, hung in an open frame |
| arms | a crane arm with a two-finger grabber that closes on the item; the long one longer, the quick one with two springs |
| belts | two lanes of dark hide between slim rails; lit swells run the way it goes |
| divider | one belt in, three short belts out in a Y, a pointer that flips |
| dive | the belt visibly going down a ramp into a dark tunnel mouth, arrow above the mouth (down / up) |
| line_post, pylon | a wooden utility pole / tall iron one with cross-arm, glass knobs and wires, lightning sign |
| pipe | fat copper pipe with a flow window |
| geode | a cracked stone nest with glowing eyes looking out and crystal inside: clearly where monsters come from |
| Skarn | clearly creatures: head, eyes, legs and a front. Chipper = a stone hound with a spinning saw-disc on its back; Ram = a bull with a slab for a forehead; Lobber = a hunched thrower with a bowl for a catapult arm and stones circling; Monolith = a giant with two legs, arms-like pillars and a face |

The look stays Minecraft: chunky whole-pixel boxes, real pixel textures, stone / iron / diamond tiers.

## 2. Content ids (namespace `clamorworks`)

Footprint is `radius` (0 = 1x1, 1 = 3x3, 2 = 5x5) x height in blocks. The controller block is bottom centre.

### Logistics
| id | notes |
| --- | --- |
| stone_belt, iron_belt, diamond_belt | speed 16 / 32 / 64 units per tick (256 units = 1 block), 2 lanes, 4 items per lane per block: 10 / 20 / 40 items a second. Slopes up/down one block |
| stone_dive, iron_dive, diamond_dive | belt goes underground; up to 4 / 6 / 8 blocks between the ends. Blockstate `exit=true/false` |
| stone_divider, iron_divider, diamond_divider | 1 block: in from behind, out front/left/right in turn, lanes kept; optional filter item always goes front |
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
| stone_fabricator, iron_fabricator, diamond_fabricator | 1x2 | 5/10/20 | crafts a chosen recipe; speed 0.5/1/2 |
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
           "quads":[{"t":"deep_bricks","n":[0,1,0],"g":0,"v":[x,y,z,u,v, x,y,z,u,v, x,y,z,u,v, x,y,z,u,v]}]}],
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
  model, `models/block/<id>.json`, which is what the chunk draws. Its elements are not turned, with one exception: belt slopes lean by
  exactly 45 degrees about x (a vanilla element angle), so that rails and cloth run straight up; the quads in `cw_models` already have
  the turn in them. The game's renderer draws only the other bones; the mock draws all of them.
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
