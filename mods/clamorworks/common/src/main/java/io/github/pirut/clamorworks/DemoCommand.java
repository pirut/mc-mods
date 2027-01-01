package io.github.pirut.clamorworks;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import io.github.pirut.clamorworks.core.Tech;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.core.Waking;
import io.github.pirut.clamorworks.demo.DemoTech;
import io.github.pirut.clamorworks.demo.Demos;
import io.github.pirut.clamorworks.demo.Facts;
import io.github.pirut.clamorworks.demo.Part;
import io.github.pirut.clamorworks.demo.Zoo;
import io.github.pirut.clamorworks.machine.TechState;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.Din;
import io.github.pirut.clamorworks.skarn.SkarnWorld;
import io.github.pirut.clamorworks.skarn.Swarm;
import io.github.pirut.lib.ServerEvents;
import java.util.List;
import java.util.Locale;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

/**
 * Operator commands: {@code /clamorworks demo} builds a working factory in front of you, {@code demo <part>} a working piece of one other
 * system, {@code demo all} everything, and {@code demo check} says how they do. {@code zoo} lines up the Skarn, {@code wave} and
 * {@code swarm} send some, {@code tech} hands out research and {@code din} says how loud it is. What is built is in the demo package.
 */
public final class DemoCommand {
    static void init() {
        ServerEvents.onRegisterCommands((dispatcher, context, selection) -> register(dispatcher));
        Demos.init();
    }

    private static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("clamorworks").requires(s -> s.hasPermission(2))
                .then(Commands.literal("demo")
                        .executes(c -> demo(c.getSource(), Demos.FACTORY))
                        .then(Commands.literal("all").executes(c -> demoAll(c.getSource())))
                        .then(Commands.literal("check")
                                .executes(c -> checkAll(c.getSource()))
                                .then(Commands.literal("all").executes(c -> checkAll(c.getSource())))
                                .then(Commands.argument("part", StringArgumentType.word())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(Demos.ids(), b))
                                        .executes(c -> check(c.getSource(), StringArgumentType.getString(c, "part")))))
                        .then(Commands.argument("part", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(Demos.ids(), b))
                                .executes(c -> demo(c.getSource(), StringArgumentType.getString(c, "part")))))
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

    // ------------------------------------------------------------------ the demo

    private static Direction look(CommandSourceStack source) {
        return Direction.fromYRot(source.getRotation().y);
    }

    private static int demo(CommandSourceStack source, String id) {
        return built(source, List.of(Demos.build(id, source.getLevel(), BlockPos.containing(source.getPosition()), look(source))));
    }

    private static int demoAll(CommandSourceStack source) {
        return built(source, Demos.buildAll(source.getLevel(), BlockPos.containing(source.getPosition()), look(source)));
    }

    /** Says what stands and what doesn't; returns how many parts stand. */
    private static int built(CommandSourceStack source, List<Demos.Built> parts) {
        int n = 0;
        for (Demos.Built b : parts) {
            if (b.part() == null) {
                source.sendFailure(Txt.of("demo.failed", "The %s part could not be built: %s", b.id(), b.trouble()));
                continue;
            }
            n++;
            source.sendSuccess(() -> Txt.of("demo.built", "Built in front of you: %s. Give it a minute or two to get going.", b.id()), true);
        }
        return n;
    }

    private static int checkAll(CommandSourceStack source) {
        int n = 0, working = 0;
        for (String id : Demos.ids()) {
            if (Demos.standing(id) == null) continue;
            n++;
            working += check(source, id);
        }
        if (n == 0) source.sendFailure(Txt.of("demo.none", "No demo here yet. Build one with /clamorworks demo"));
        return working;
    }

    /** One line of words and values, for people and for scripts. Returns 1 if the part does all it should. */
    private static int check(CommandSourceStack source, String id) {
        Part part = Demos.standing(id);
        if (part == null) {
            source.sendFailure(Txt.of("demo.no_part", "No demo of %s here. Build it with /clamorworks demo %s", id, id));
            return 0;
        }
        Facts facts = Demos.check(part);
        String line = id + ": " + facts;
        Clamorworks.LOG.info("Demo {}", line);
        source.sendSuccess(() -> Component.literal(line), false);
        return facts.works() ? 1 : 0;
    }

    // ------------------------------------------------------------------ the rest

    private static int zoo(CommandSourceStack source) {
        Zoo.build(source.getLevel(), BlockPos.containing(source.getPosition()), look(source));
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
        int n = DemoTech.learn(TechState.get(source.getServer()), id);
        source.sendSuccess(() -> Txt.of("demo.tech", "Done: %s, with everything it needs (%s new)", tech.name(), n), true);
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

    private DemoCommand() {}
}
