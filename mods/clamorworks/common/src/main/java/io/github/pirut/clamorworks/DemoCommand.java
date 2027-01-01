package io.github.pirut.clamorworks;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import io.github.pirut.clamorworks.core.Tech;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.core.Research;
import io.github.pirut.clamorworks.core.Waking;
import io.github.pirut.clamorworks.core.belt.BeltGraph;
import io.github.pirut.clamorworks.logistics.BeltBlockEntity;
import io.github.pirut.clamorworks.logistics.DiveBlock;
import io.github.pirut.clamorworks.logistics.PipeBlock;
import io.github.pirut.clamorworks.logistics.Ports;
import io.github.pirut.clamorworks.logistics.PowerGrid;
import io.github.pirut.clamorworks.machine.MachineBlockEntity;
import io.github.pirut.clamorworks.machine.TechState;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.Din;
import io.github.pirut.clamorworks.skarn.GeodeBlock;
import io.github.pirut.clamorworks.skarn.LodeBlock;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.skarn.SkarnKind;
import io.github.pirut.clamorworks.skarn.SkarnWorld;
import io.github.pirut.clamorworks.skarn.Swarm;
import io.github.pirut.clamorworks.world.ItemPort;
import io.github.pirut.lib.ServerEvents;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Operator commands: {@code /clamorworks demo} builds a working factory in front of you, {@code zoo} lines up the Skarn,
 * {@code wave} sends some, {@code tech} hands out research and {@code din} says how loud it is.
 *
 * <p>The whole demo is laid out in {@link Plan#demo()}, in its own axes: x to the right, z away from you, y up from the floor.
 */
public final class DemoCommand {
    /** The demo's own directions, turned to the way the player looks by {@link Site#turn}. */
    private static final Direction AHEAD = Direction.NORTH, RIGHT = Direction.EAST, BACK = Direction.SOUTH, LEFT = Direction.WEST;

    /** Something to do once the blocks have settled. */
    private record Later(int tick, Runnable run) {}

    private static final List<Later> LATER = new ArrayList<>();
    private static Site last;

    static void init() {
        ServerEvents.onRegisterCommands((dispatcher, context, selection) -> register(dispatcher));
        ServerEvents.onTick(DemoCommand::tick);
        ServerEvents.onStopped(server -> {
            LATER.clear();
            last = null;
        });
    }

    private static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("clamorworks").requires(s -> s.hasPermission(2))
                .then(Commands.literal("demo")
                        .executes(c -> demo(c.getSource()))
                        .then(Commands.literal("check").executes(c -> check(c.getSource()))))
                .then(Commands.literal("zoo").executes(c -> zoo(c.getSource())))
                .then(Commands.literal("wave")
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 60))
                                .executes(c -> wave(c.getSource(), IntegerArgumentType.getInteger(c, "count"), -1))
                                .then(Commands.argument("grade", IntegerArgumentType.integer(0, 3))
                                        .executes(c -> wave(c.getSource(), IntegerArgumentType.getInteger(c, "count"),
                                                IntegerArgumentType.getInteger(c, "grade"))))))
                .then(Commands.literal("swarm")
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 1000))
                                .executes(c -> swarm(c.getSource(), IntegerArgumentType.getInteger(c, "count"), 48))
                                .then(Commands.argument("distance", IntegerArgumentType.integer(8, 160))
                                        .executes(c -> swarm(c.getSource(), IntegerArgumentType.getInteger(c, "count"),
                                                IntegerArgumentType.getInteger(c, "distance"))))))
                .then(Commands.literal("tech")
                        .then(Commands.literal("all").executes(c -> techAll(c.getSource())))
                        .then(Commands.literal("none").executes(c -> techNone(c.getSource())))
                        .then(Commands.argument("id", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(TechTree.all().stream().map(Tech::id), b))
                                .executes(c -> tech(c.getSource(), StringArgumentType.getString(c, "id")))))
                .then(Commands.literal("din").executes(c -> din(c.getSource()))));
    }

    private static void tick(MinecraftServer server) {
        if (LATER.isEmpty()) return;
        List<Later> due = LATER.stream().filter(l -> server.getTickCount() >= l.tick).toList();
        LATER.removeAll(due);
        due.forEach(l -> l.run.run());
    }

    // ------------------------------------------------------------------ commands

    private static Direction look(CommandSourceStack source) {
        return Direction.fromYRot(source.getRotation().y);
    }

    private static int demo(CommandSourceStack source) {
        demo(source.getLevel(), BlockPos.containing(source.getPosition()), look(source));
        source.sendSuccess(() -> Txt.of("demo.built", "Demo built in front of you. It needs about a minute to run at full pace."), true);
        return 1;
    }

    private static int check(CommandSourceStack source) {
        if (last == null || last.level != source.getLevel()) {
            source.sendFailure(Txt.of("demo.none", "No demo here yet. Build one with /clamorworks demo"));
            return 0;
        }
        String line = facts(last).entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining(" "));
        Clamorworks.LOG.info("Demo: {}", line);
        source.sendSuccess(() -> Component.literal(line), false);
        return 1;
    }

    private static int zoo(CommandSourceStack source) {
        zoo(source.getLevel(), BlockPos.containing(source.getPosition()), look(source));
        source.sendSuccess(() -> Txt.of("demo.zoo", "Every Skarn of every grade. These stand still."), true);
        return 1;
    }

    private static int wave(CommandSourceStack source, int count, int grade) {
        ServerLevel level = source.getLevel();
        BlockPos target = BlockPos.containing(source.getPosition()), at = target.relative(look(source), 34);
        int came = SkarnWorld.spawn(level, at, target, wave(count, grade < 0 ? SkarnWorld.of(level).grade() : grade), 4);
        source.sendSuccess(() -> Txt.of("demo.wave", "%s Skarn on their way to you", came), true);
        return came;
    }

    /** An attack of {@code count} from several sides at once, for a look at how the level bears it: see {@link #din} for the timing. */
    private static int swarm(CommandSourceStack source, int count, int distance) {
        int came = SkarnWorld.of(source.getLevel()).swarm(BlockPos.containing(source.getPosition()), count, distance);
        source.sendSuccess(() -> Txt.of("demo.swarm", "%s Skarn on their way here from %s blocks off", came, distance), true);
        return came;
    }

    /** A mixed group of about {@code count}. */
    public static Waking.Wave wave(int count, int grade) {
        int monoliths = count / 20, rams = (count - monoliths) / 5, lobbers = (count - monoliths) / 7;
        return new Waking.Wave(count - monoliths - rams - lobbers, rams, lobbers, monoliths, grade);
    }

    private static int techAll(CommandSourceStack source) {
        TechState.get(source.getServer()).finishAll();
        source.sendSuccess(() -> Txt.of("demo.tech_all", "All research done"), true);
        return TechTree.all().size();
    }

    private static int techNone(CommandSourceStack source) {
        TechState.get(source.getServer()).reset();
        source.sendSuccess(() -> Txt.of("demo.tech_none", "All research forgotten"), true);
        return 1;
    }

    private static int tech(CommandSourceStack source, String id) {
        Tech tech = TechTree.byId(id);
        if (tech == null) {
            source.sendFailure(Txt.of("demo.tech_unknown", "No research called %s", id));
            return 0;
        }
        int n = learn(TechState.get(source.getServer()), tech);
        source.sendSuccess(() -> Txt.of("demo.tech", "Done: %s, with everything it needs (%s new)", tech.name(), n), true);
        return n;
    }

    /** Finishes a tech and all it needs; returns how many were new. */
    private static int learn(TechState state, Tech tech) {
        if (state.has(tech.id())) return 0;
        int n = 1;
        for (String need : tech.needs()) n += learn(state, TechTree.byId(need));
        state.finish(tech.id());
        return n;
    }

    private static int din(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        BlockPos pos = BlockPos.containing(source.getPosition());
        SkarnWorld skarn = SkarnWorld.of(level);
        BlockPos geode = skarn.nearestGeode(pos);
        Swarm.Stats s = skarn.swarm().stats();
        double tick = source.getServer().getAverageTickTimeNanos() / 1e6;
        // One line for people, the same numbers as words=values for scripts
        String timing = String.format(Locale.ROOT, "skarn=%d asleep=%d far=%d swarm_ms=%.2f swarm_worst_ms=%.2f tick_ms=%.2f", s.awake(), s.asleep(), s.far(), s.average(), s.worst(), tick);
        Clamorworks.LOG.info("Swarm: {}", timing);
        source.sendSuccess(() -> Component.literal(timing), false);
        source.sendSuccess(() -> Txt.of("demo.din", "Noise here: %s. Geodes stir at %s. Skarn %s%% awake, grade %s of 4.",
                number(Din.at(level, pos)), number(SkarnWorld.WAKES_AT), Math.round(skarn.waking() * 100), skarn.grade() + 1), false);
        source.sendSuccess(() -> geode == null ? Txt.of("demo.no_geode", "No nest found yet")
                : Txt.of("demo.geode", "Nearest nest: %s %s %s, %s blocks away", geode.getX(), geode.getY(), geode.getZ(),
                Math.round(Math.sqrt(geode.distSqr(pos)))), false);
        return (int) Din.at(level, pos);
    }

    private static String number(double d) {
        return String.format(Locale.ROOT, "%.1f", d);
    }

    // ------------------------------------------------------------------ building

    /** Builds the demo in front of a spot. Everything in the way is removed. */
    public static Site demo(ServerLevel level, BlockPos at, Direction ahead) {
        Site site = new Site(level, at.relative(ahead, 4).immutable(), ahead);
        new Plan(site).demo();
        last = site;
        return site;
    }

    /** All the Skarn side by side: kinds from left to right, grades from front to back, geodes at the right. They stand still. */
    public static Site zoo(ServerLevel level, BlockPos at, Direction ahead) {
        Site site = new Site(level, at.relative(ahead, 4).immutable(), ahead);
        new Plan(site).zoo();
        return site;
    }

    /** One built demo: where it is, how its axes lie, and the parts worth looking at again. */
    public static final class Site {
        public final ServerLevel level;
        public final BlockPos origin;
        public final Direction ahead;
        /** Every belt, dive and divider. */
        public final List<BlockPos> belts = new ArrayList<>();
        /** The barrels at the ends of the lines. */
        public final List<BlockPos> boxes = new ArrayList<>();
        /** Controllers of the machines, by a short name. */
        public final Map<String, BlockPos> machines = new LinkedHashMap<>();
        /** A post of the power network. */
        public BlockPos post;
        /** What the reckoner works on, and how far that was when the demo was built. */
        private String tech;
        private double unitsBefore;

        Site(ServerLevel level, BlockPos origin, Direction ahead) {
            this.level = level;
            this.origin = origin;
            this.ahead = ahead;
        }

        public BlockPos at(int x, int y, int z) {
            return origin.relative(ahead, z).relative(ahead.getClockWise(), x).above(y);
        }

        /** The same for any point; whole numbers are the middle of a block's floor. */
        public Vec3 point(double x, double y, double z) {
            Direction right = ahead.getClockWise();
            return Vec3.atBottomCenterOf(origin).add(right.getStepX() * x + ahead.getStepX() * z, y, right.getStepZ() * x + ahead.getStepZ() * z);
        }

        /** How far back a grade stands in the zoo: far enough apart to walk between. */
        public static int zooRow(int grade) {
            return 12 + 16 * grade;
        }

        /** From the demo's own directions to the world's. */
        public Direction turn(Direction own) {
            return Direction.from2DDataValue(own.get2DDataValue() + ahead.get2DDataValue() + 2);
        }
    }

    private static Block block(String id) {
        return BuiltInRegistries.BLOCK.getOptional(Clamorworks.id(id)).orElseThrow(() -> new IllegalStateException("no block " + id));
    }

    /** Puts things at a {@link Site}. */
    private static final class Plan {
        /** No neighbour updates, no drops: for clearing and floors. */
        private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;

        private final Site site;
        private final ServerLevel level;
        private final List<BlockPos> pipes = new ArrayList<>();

        Plan(Site site) {
            this.site = site;
            level = site.level;
        }

        // ---------------------------------------------------------------- the demo

        void demo() {
            floor(-46, 48, -2, 74, 12);
            loops();
            ore();
            line();
            byHand();
            power();
            crude();
            defence();

            // The end of the road, cast and tuned: use it to ring it
            CompoundTag work = new CompoundTag(), tag = new CompoundTag();
            work.putInt("casts", 60);
            work.putDouble("tuned", 1);
            tag.put("work", work);
            machine("great_bell", "great_bell", -38, 8, BACK).loadWithComponents(tag, level.registryAccess());
            MachineBlockEntity diamond = machine("diamond_fabricator", "diamond_fabricator", 38, 8, BACK);
            diamond.choose("relay");
            fill(diamond, "wire_coil", 64);
            fill(diamond, "cog", 64);
            fill(diamond, "minecraft:coal", 64);

            pylons();
            for (BlockPos p : pipes) level.setBlock(p, Block.updateFromNeighbourShapes(level.getBlockState(p), level, p), Block.UPDATE_ALL);
            research();
        }

        /** One closed loop of each tier, full of items: a dive in front, a bridge behind, four curves. */
        private void loops() {
            loop("stone", -28, 4, "minecraft:iron_ingot", "minecraft:copper_ingot");
            loop("iron", -7, 6, "cog", "wire_coil");
            loop("diamond", 14, 8, "relay", "brass_card");
        }

        private void loop(String tier, int x, int reach, String left, String right) {
            int from = site.belts.size();
            belt(tier, true, x, 6, x + 14, 6, x + 14, 11, x, 11, x, 6);
            int in = x + (13 - reach) / 2;
            dive(tier, in, 6, in + reach + 1, 6, RIGHT);
            bridge(tier, x + 10, 11, x + 4, LEFT);
            List<BlockPos> belts = List.copyOf(site.belts.subList(from, site.belts.size()));
            later(5, () -> {
                for (BlockPos p : belts) {
                    if (!(level.getBlockEntity(p) instanceof BeltBlockEntity be) || be.cell() == null) continue;
                    for (int at : new int[] {190, 62}) {
                        be.cell().insert(BeltGraph.LEFT, at, ModItems.stack(left, 1));
                        be.cell().insert(BeltGraph.RIGHT, at, ModItems.stack(right, 1));
                    }
                }
            });
        }

        /** Two bores on each ore, one on either side of the belt, so each fills a lane. */
        private void ore() {
            lode("lode_copper", -35, -29, 17, 27);
            machine("bore", "bore_copper_1", -32, 24, BACK);
            machine("bore", "bore_copper_2", -32, 20, AHEAD);
            belt("stone", false, -33, 22, -9, 22);
            bridge("stone", -25, 22, -20, RIGHT);

            lode("lode_iron", -35, -29, 35, 45);
            machine("bore", "bore_iron_1", -32, 42, BACK);
            machine("bore", "bore_iron_2", -32, 38, AHEAD);
            belt("stone", false, -33, 40, -9, 40);
            dive("stone", -25, 40, -20, 40, RIGHT);
            // Something for the dive to go under
            for (int x = -24; x <= -21; x++) for (int z = 39; z <= 41; z++) for (int y = 0; y < 3; y++) bricks(x, y, z);

            lode("lode_coal", -1, 5, 50, 56);
            machine("bore", "bore_coal", 2, 53, BACK);
        }

        /** Ore to kilns, two ingot belts onto one, a lane each, past the fabricators and the reckoner to the boxes. */
        private void line() {
            for (int x : new int[] {-16, -9}) {
                arm("swing_arm", x, 23, AHEAD);
                machine("arc_kiln", "arc_kiln_copper_" + (x == -16 ? 1 : 2), x, 25, BACK);
                arm("swing_arm", x, 27, AHEAD);
                arm("swing_arm", x, 39, BACK);
                machine("arc_kiln", "arc_kiln_iron_" + (x == -16 ? 1 : 2), x, 37, BACK);
                arm("swing_arm", x, 35, BACK);
            }
            belt("stone", false, -16, 28, -2, 28, -2, 30);
            belt("stone", false, -16, 34, -2, 34, -2, 32);
            belt("iron", false, -3, 31, 32, 31);
            belt("stone", false, 2, 51, 2, 37, 21, 37);

            fabricator("stone_fabricator", "fabricator_cards", 6, "brass_card");
            arm("swing_arm", 7, 32, BACK);
            fabricator("stone_fabricator", "fabricator_cogs", 14, "cog");
            arm("swing_arm", 16, 34, RIGHT);
            box(17, 34);
            fabricator("iron_fabricator", "fabricator_clips", 22, "bolt_clip");
            arm("swing_arm", 23, 36, AHEAD);

            arm("swing_arm", 28, 30, BACK);
            MachineBlockEntity reckoner = machine("reckoner", "reckoner", 28, 28, BACK);
            fill(reckoner, "brass_card", CARDS_AT_START);
            fill(reckoner, "verdigris_card", 64);
            fill(reckoner, "iron_card", 64);

            divider("iron", 33, 31, RIGHT);
            belt("iron", false, 34, 31, 35, 31);
            arm("swing_arm", 36, 31, RIGHT);
            box(37, 31);
            put(33, 0, 32, "iron_belt", AHEAD);
            arm("swing_arm", 33, 33, AHEAD);
            box(33, 34);
            put(33, 0, 30, "iron_belt", BACK);
            arm("swing_arm", 33, 29, BACK);
            box(33, 28);
            site.belts.add(site.at(33, 0, 32));
            site.belts.add(site.at(33, 0, 30));
        }

        /** In at the left end, coal from the other belt behind. The way out differs. */
        private void fabricator(String id, String name, int x, String recipe) {
            arm("swing_arm", x - 1, 32, AHEAD);
            machine(id, name, x, 34, BACK).choose(recipe);
            arm("swing_arm", x - 1, 36, BACK);
        }

        /** The first evening: no wires, everything burns coal. */
        private void byHand() {
            lode("lode_iron", -37, -35, 51, 53);
            fuel(machine("burner_drill", "burner_drill", -36, 52, RIGHT));
            belt("stone", false, -35, 52, -32, 52);
            burner(-31, 52);
            furnace(-30, 52);
            burner(-29, 52);
            box(-28, 52);
        }

        /** The game's own, with coal in it. */
        private void furnace(int x, int z) {
            BlockPos p = site.at(x, 0, z);
            level.setBlock(p, face(Blocks.FURNACE, BACK), Block.UPDATE_ALL);
            if (level.getBlockEntity(p) instanceof Container c) c.setItem(1, new ItemStack(Items.COAL, 64));
        }

        private void burner(int x, int z) {
            CompoundTag tag = new CompoundTag();
            tag.putInt("fuel", 24000);
            BlockEntity arm = arm("burner_arm", x, z, RIGHT);
            if (arm != null) arm.loadWithComponents(tag, level.registryAccess());
        }

        /** Water to three boilers, steam to three engines, a tank between, a flywheel and sunplates behind. */
        private void power() {
            for (int x = -36; x <= -32; x++) for (int z = 58; z <= 62; z++) level.setBlock(site.at(x, -2, z), FLOOR, QUIET);
            for (int x = -35; x <= -33; x++) for (int z = 59; z <= 61; z++) level.setBlock(site.at(x, -1, z), Blocks.WATER.defaultBlockState(), QUIET);
            machine("intake_pump", "intake_pump", -34, 60, BACK);
            pipe(-33, 60, -13, 60);
            pipe(-27, 64, -6, 64);
            for (int i = 0; i < 3; i++) {
                fuel(machine("boiler", "boiler_" + (i + 1), -26 + 6 * i, 62, BACK));
                machine("steam_engine", "steam_engine_" + (i + 1), -26 + 6 * i, 66, BACK);
            }
            put(-4, 0, 64, "tank", BACK);
            machine("flywheel", "flywheel", 4, 64, BACK);
            int n = 0;
            for (int x : new int[] {11, 17}) for (int z : new int[] {62, 66}) machine("sunplate", "sunplate_" + ++n, x, z, BACK);
            // Wool round the loud end: it takes the edge off the noise
            for (int x = -28; x <= -12; x++) for (int y = 0; y < 2; y++) level.setBlock(site.at(x, y, 57), Blocks.LIGHT_GRAY_WOOL.defaultBlockState(), Block.UPDATE_ALL);
        }

        /** A seep, the jack on it, the still, and the mixer that turns its tar and vapor into resin. */
        private void crude() {
            for (int x = 29; x <= 31; x++) for (int z = 59; z <= 61; z++) put(x, -1, z, "seep", null);
            machine("seep_jack", "seep_jack", 30, 60, BACK);
            pipe(32, 60, 35, 60);
            machine("still", "still", 37, 60, BACK).choose("plain_cut");
            pipe(37, 62, 37, 64);
            arm("long_arm", 36, 63, AHEAD);
            machine("mixer", "mixer", 37, 66, BACK).choose("resin");
            arm("swing_arm", 39, 66, RIGHT);
            box(40, 66);
        }

        /** The clip belt splits along the turrets; a wall in front of them. */
        private void defence() {
            belt("stone", false, 23, 37, 39, 37);
            divider("stone", 40, 37, RIGHT);
            belt("stone", false, 40, 38, 40, 47);
            belt("stone", false, 40, 36, 40, 21);
            for (int z : new int[] {21, 27, 41, 47}) {
                arm("swing_arm", 41, z, RIGHT);
                put(42, 0, z, "bolt_turret", RIGHT);
                ItemPort turret = Ports.at(level, site.at(42, 0, z));
                if (turret != null) turret.insert(ModItems.stack("bolt_clip", 10), 0, 0, false);
            }
            put(42, 0, 34, "lens_turret", RIGHT);
            // Too high to step over, and low enough to shoot over
            for (int z = 15; z <= 53; z++) level.setBlock(site.at(46, 0, z), Blocks.DEEPSLATE_BRICK_WALL.defaultBlockState(), Block.UPDATE_ALL);
            for (int z : new int[] {24, 31, 37, 44}) put(41, 0, z, "line_post", null);
        }

        private void pylons() {
            int[][] at = {{-28, 25}, {-28, 37}, {-12, 25}, {-12, 37}, {-4, 40}, {10, 34}, {18, 34}, {31, 34}, {38, 34}, {6, 50},
                    {1, 68}, {-11, 69}, {-23, 69}, {14, 64}, {24, 64}, {34, 64}, {-33, 12}, {34, 20}, {34, 10}};
            for (int[] p : at) put(p[0], 0, p[1], "pylon", null);
            site.post = site.at(18, 0, 34);
        }

        /** What the demo's recipes need, and something for the reckoner to work on. */
        private void research() {
            TechState state = TechState.get(level.getServer());
            learn(state, TechTree.byId("stirring_rods"));
            Research research = state.research();
            if (research.current == null && !state.start("second_shift")) {
                for (Tech t : TechTree.all()) if (state.start(t.id())) break;
            }
            site.tech = research.current;
            site.unitsBefore = research.progress;
        }

        // ---------------------------------------------------------------- the zoo

        void zoo() {
            floor(-18, 22, -2, 68, 9);
            SkarnKind[] kinds = SkarnKind.values();
            for (int grade = 0; grade < 4; grade++) {
                int z = Site.zooRow(grade);
                for (int k = 0; k < kinds.length; k++) {
                    Vec3 p = site.point(-14 + 8 * k, 0, z);
                    SkarnEntity e = SkarnEntity.create(level, kinds[k], grade, p.x, p.y, p.z, site.ahead.getOpposite().toYRot());
                    if (e == null) continue;
                    e.setNoAi(true);
                    e.setSilent(true);
                    e.setPersistenceRequired();
                    level.addFreshEntity(e);
                }
                level.setBlock(site.at(18, 0, z), face(block("geode"), BACK).setValue(GeodeBlock.GRADE, grade), Block.UPDATE_ALL);
            }
        }

        // ---------------------------------------------------------------- pieces

        /** Clears the room above and lays the floor. */
        private void floor(int x0, int x1, int z0, int z1, int height) {
            for (int y = height; y >= 0; y--) {
                for (int x = x0; x <= x1; x++) {
                    for (int z = z0; z <= z1; z++) {
                        BlockPos p = site.at(x, y, z);
                        if (!level.getBlockState(p).isAir()) level.setBlock(p, Blocks.AIR.defaultBlockState(), QUIET);
                    }
                }
            }
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    boolean edge = x == x0 || x == x1 || z == z0 || z == z1;
                    level.setBlock(site.at(x, -1, z), edge ? BRICKS : FLOOR, QUIET);
                }
            }
            AABB box = new AABB(site.point(x0 - 1, -1, z0 - 1), site.point(x1 + 1, height, z1 + 1));
            level.getEntitiesOfClass(ItemEntity.class, box).forEach(ItemEntity::discard);
            level.getEntitiesOfClass(SkarnEntity.class, box).forEach(SkarnEntity::discard);
        }

        private void bricks(int x, int y, int z) {
            level.setBlock(site.at(x, y, z), BRICKS, Block.UPDATE_ALL);
        }

        /** Our block by id, turned if it can be. */
        private BlockPos put(int x, int y, int z, String id, Direction facing) {
            BlockPos p = site.at(x, y, z);
            level.setBlock(p, face(block(id), facing), Block.UPDATE_ALL);
            return p;
        }

        private BlockState face(Block b, Direction facing) {
            BlockState s = b.defaultBlockState();
            return facing != null && s.hasProperty(BlockStateProperties.HORIZONTAL_FACING)
                    ? s.setValue(BlockStateProperties.HORIZONTAL_FACING, site.turn(facing)) : s;
        }

        private MachineBlockEntity machine(String id, String name, int x, int z, Direction facing) {
            BlockPos p = put(x, 0, z, id, facing);
            site.machines.put(name, p);
            if (level.getBlockEntity(p) instanceof MachineBlockEntity m) return m;
            throw new IllegalStateException(id + " made no machine at " + p);
        }

        private BlockEntity arm(String id, int x, int z, Direction to) {
            return level.getBlockEntity(put(x, 0, z, id, to));
        }

        private void box(int x, int z) {
            BlockPos p = site.at(x, 0, z);
            level.setBlock(p, Blocks.BARREL.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.UP), Block.UPDATE_ALL);
            site.boxes.add(p);
        }

        /** Belts from corner to corner (x, z, x, z, ...). {@code closed}: the last corner is the first one again. */
        private void belt(String tier, boolean closed, int... corners) {
            for (int i = 0; i + 3 < corners.length; i += 2) {
                int x = corners[i], z = corners[i + 1], dx = Integer.signum(corners[i + 2] - x), dz = Integer.signum(corners[i + 3] - z);
                Direction to = dx > 0 ? RIGHT : dx < 0 ? LEFT : dz > 0 ? AHEAD : BACK;
                boolean end = i + 5 >= corners.length && !closed;
                while (true) {
                    boolean there = x == corners[i + 2] && z == corners[i + 3];
                    if (there && !end) break;
                    site.belts.add(put(x, 0, z, tier + "_belt", to));
                    if (there) break;
                    x += dx;
                    z += dz;
                }
            }
        }

        private void divider(String tier, int x, int z, Direction to) {
            site.belts.add(put(x, 0, z, tier + "_divider", to));
        }

        /** Takes the belt between two of its blocks underground. */
        private void dive(String tier, int x0, int z0, int x1, int z1, Direction to) {
            int dx = Integer.signum(x1 - x0), dz = Integer.signum(z1 - z0);
            for (int x = x0 + dx, z = z0 + dz; x != x1 || z != z1; x += dx, z += dz) {
                level.setBlock(site.at(x, 0, z), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                site.belts.remove(site.at(x, 0, z));
            }
            BlockState end = face(block(tier + "_dive"), to);
            level.setBlock(site.at(x0, 0, z0), end.setValue(DiveBlock.EXIT, false), Block.UPDATE_ALL);
            level.setBlock(site.at(x1, 0, z1), end.setValue(DiveBlock.EXIT, true), Block.UPDATE_ALL);
        }

        /** Lifts the belt one block between {@code x0} and {@code x1}, which are the slopes. Belts find their own slopes. */
        private void bridge(String tier, int x0, int z, int x1, Direction to) {
            int dx = Integer.signum(x1 - x0);
            for (int x = x0 + dx; x != x1; x += dx) {
                bricks(x, 0, z);
                site.belts.remove(site.at(x, 0, z));
                site.belts.add(put(x, 1, z, tier + "_belt", to));
            }
        }

        private void pipe(int x0, int z0, int x1, int z1) {
            int dx = Integer.signum(x1 - x0), dz = Integer.signum(z1 - z0);
            for (int x = x0, z = z0; ; x += dx, z += dz) {
                pipes.add(put(x, 0, z, "pipe", null));
                if (x == x1 && z == z1) return;
            }
        }

        private void lode(String id, int x0, int x1, int z0, int z1) {
            BlockState s = block(id).defaultBlockState().setValue(LodeBlock.RICHNESS, LodeBlock.MAX_RICHNESS);
            for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) level.setBlock(site.at(x, -1, z), s, QUIET);
        }

        private static void fuel(MachineBlockEntity m) {
            m.setItem(m.fuelSlot(), new ItemStack(Items.COAL, 64));
        }

        /** Into the first input that takes it. */
        private static void fill(MachineBlockEntity m, String item, int count) {
            ItemStack stack = ModItems.stack(item, count);
            for (int i = 0; i < m.inputSlots(); i++) {
                if (!m.canPlaceItem(i, stack) || !m.getItem(i).isEmpty()) continue;
                m.setItem(i, stack);
                return;
            }
        }

        private void later(int ticks, Runnable run) {
            LATER.add(new Later(level.getServer().getTickCount() + ticks, run));
        }
    }

    private static final BlockState FLOOR = Blocks.SMOOTH_STONE.defaultBlockState(), BRICKS = Blocks.STONE_BRICKS.defaultBlockState();
    /** Brass cards in the reckoner before any have been made. */
    private static final int CARDS_AT_START = 5;

    // ------------------------------------------------------------------ checking

    /** Belts of the demo that are there, and the items on them, in a level: the server's or a client's copy of it. */
    public static int[] beltItems(Level level, Site site) {
        int belts = 0, items = 0;
        for (BlockPos p : site.belts) {
            if (!(level.getBlockEntity(p) instanceof BeltBlockEntity be) || be.cell() == null) continue;
            belts++;
            items += be.cell().count(BeltGraph.LEFT) + be.cell().count(BeltGraph.RIGHT);
        }
        return new int[] {belts, items};
    }

    /** How a demo is running. {@code works} is true once cards have reached the reckoner and goods the boxes, on enough power. */
    public static Map<String, String> facts(Site site) {
        ServerLevel level = site.level;
        Map<String, String> out = new LinkedHashMap<>();
        int[] belts = beltItems(level, site);
        out.put("belts", belts[0] + "/" + site.belts.size());
        out.put("belt_items", String.valueOf(belts[1]));

        int boxed = 0;
        for (BlockPos p : site.boxes) {
            if (!(level.getBlockEntity(p) instanceof Container box)) continue;
            for (int i = 0; i < box.getContainerSize(); i++) boxed += box.getItem(i).getCount();
        }
        out.put("boxed_items", String.valueOf(boxed));

        PowerGrid.Stats power = PowerGrid.statsAt(level, site.post);
        out.put("power_made", number(power.supply()));
        out.put("power_wanted", number(power.demand()));
        out.put("power_satisfied", number(power.satisfaction() * 100) + "%");
        out.put("power_stored", number(power.stored()));
        out.put("machines_wired", String.valueOf(power.machines()));

        List<String> still = new ArrayList<>();
        int running = 0;
        for (Map.Entry<String, BlockPos> e : site.machines.entrySet()) {
            boolean runs = level.getBlockEntity(e.getValue()) instanceof MachineBlockEntity m
                    && m.getUpdateTag(level.registryAccess()).getCompound("sync").getByte("rate") > 0;
            if (runs) running++;
            else still.add(e.getKey());
        }
        out.put("machines_running", running + "/" + site.machines.size());
        out.put("machines_idle", still.isEmpty() ? "none" : String.join(",", still));

        Research research = TechState.get(level.getServer()).research();
        out.put("research", research.current == null ? "none" : research.current);
        double units = site.tech == null ? 0 : research.has(site.tech) ? TechTree.byId(site.tech).units()
                : site.tech.equals(research.current) ? research.progress : 0;
        out.put("research_units", number(units));
        int cards = 0;
        if (level.getBlockEntity(site.machines.get("reckoner")) instanceof MachineBlockEntity m) cards = m.getItem(0).getCount();
        // Each unit of the demo's research eats one; what is there beyond those it started with came over the belts
        int arrived = Mth.ceil(units - site.unitsBefore - 1e-6) + cards - CARDS_AT_START;
        out.put("cards_arrived", String.valueOf(arrived));
        out.put("din", number(Din.at(level, site.at(0, 0, 31))));
        boolean works = belts[0] == site.belts.size() && belts[1] > 200 && boxed > 0 && arrived > 0 && power.satisfaction() > 0.5;
        out.put("works", String.valueOf(works));
        return out;
    }

    private DemoCommand() {}
}
