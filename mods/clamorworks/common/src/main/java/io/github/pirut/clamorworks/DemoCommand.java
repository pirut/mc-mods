package io.github.pirut.clamorworks;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.github.pirut.clamorworks.core.Growth;
import io.github.pirut.clamorworks.core.Tech;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.choir.SeamWorld;
import io.github.pirut.clamorworks.core.Waking;
import io.github.pirut.clamorworks.demo.DemoTech;
import io.github.pirut.clamorworks.demo.Demos;
import io.github.pirut.clamorworks.demo.Facts;
import io.github.pirut.clamorworks.demo.Part;
import io.github.pirut.clamorworks.demo.Zoo;
import io.github.pirut.clamorworks.logic.Finds;
import io.github.pirut.clamorworks.machine.TechState;
import io.github.pirut.clamorworks.machine.TuningForkItem;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.settings.SettingsCommand;
import io.github.pirut.clamorworks.skarn.Din;
import io.github.pirut.clamorworks.skarn.LodeScan;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.skarn.SkarnWorld;
import io.github.pirut.clamorworks.skarn.Swarm;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Lands;
import io.github.pirut.clamorworks.world.Nether;
import io.github.pirut.lib.ServerEvents;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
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
 * {@code swarm} send some, {@code tech} hands out research, {@code lodes check} looks for the ore near the spawn and {@code din} says how
 * loud it is. What is built is in the demo package. {@code lodes} is for everybody: where the nearest of each kind lies, as far as the land is known.
 */
public final class DemoCommand {
    static void init() {
        ServerEvents.onRegisterCommands((dispatcher, context, selection) -> register(dispatcher));
        Demos.init();
    }

    private static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("clamorworks")
                .then(operator("demo")
                        .executes(c -> demo(c.getSource(), Demos.FACTORY))
                        .then(Commands.literal("all").executes(c -> demoAll(c.getSource())))
                        .then(Commands.literal("check")
                                .executes(c -> checkAll(c.getSource()))
                                .then(Commands.literal("all").executes(c -> checkAll(c.getSource())))
                                .then(Commands.argument("part", StringArgumentType.word())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(Demos.ids(), b))
                                        .executes(c -> check(c.getSource(), StringArgumentType.getString(c, "part")))))
                        .then(Commands.literal("recount").executes(c -> recount(c.getSource(), "vault"))
                                .then(Commands.argument("part", StringArgumentType.word()).executes(c -> recount(c.getSource(), StringArgumentType.getString(c, "part")))))
                        .then(Commands.argument("part", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(Demos.ids(), b))
                                .executes(c -> demo(c.getSource(), StringArgumentType.getString(c, "part")))))
                .then(operator("zoo").executes(c -> zoo(c.getSource())))
                .then(operator("wave")
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 60))
                                .executes(c -> wave(c.getSource(), IntegerArgumentType.getInteger(c, "count"), -1))
                                .then(Commands.argument("grade", IntegerArgumentType.integer(0, 3))
                                        .executes(c -> wave(c.getSource(), IntegerArgumentType.getInteger(c, "count"),
                                                IntegerArgumentType.getInteger(c, "grade"))))))
                .then(operator("swarm")
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 1000))
                                .executes(c -> swarm(c.getSource(), IntegerArgumentType.getInteger(c, "count"), 48))
                                .then(Commands.argument("distance", IntegerArgumentType.integer(8, 160))
                                        .executes(c -> swarm(c.getSource(), IntegerArgumentType.getInteger(c, "count"),
                                                IntegerArgumentType.getInteger(c, "distance"))))))
                .then(operator("tech")
                        .then(Commands.literal("all").executes(c -> techAll(c.getSource())))
                        .then(Commands.literal("none").executes(c -> techNone(c.getSource())))
                        .then(Commands.argument("id", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(TechTree.all().stream().map(Tech::id), b))
                                .executes(c -> tech(c.getSource(), StringArgumentType.getString(c, "id")))))
                .then(Commands.literal("lodes").executes(c -> lodes(c.getSource()))
                        .then(operator("check").executes(c -> lodesCheck(c.getSource()))))
                .then(operator("forecast").executes(c -> forecast(c.getSource()))
                        .then(operator("send").executes(c -> hurry(c.getSource(), false)).then(operator("yard").executes(c -> hurry(c.getSource(), true)))))
                .then(SettingsCommand.under(operator("settings")))
                .then(operator("world").executes(c -> world(c.getSource())))
                .then(operator("seam").executes(c -> seam(c.getSource())))
                .then(operator("din").executes(c -> din(c.getSource()))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> operator(String name) {
        return Commands.literal(name).requires(s -> s.hasPermission(2));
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
        return tell(source, id, Demos.check(part));
    }

    /** The same for a vault that was built from here before the game was last closed. */
    private static int recount(CommandSourceStack source, String id) {
        Part part = Demos.find(id, source.getLevel(), BlockPos.containing(source.getPosition()), look(source));
        return part == null ? 0 : tell(source, id, Demos.check(part));
    }

    private static int tell(CommandSourceStack source, String id, Facts facts) {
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
        int came = SkarnWorld.spawn(level, at, target, wave(count, grade < 0 ? SkarnWorld.at(level, at).grade() : grade), 4);
        source.sendSuccess(() -> Txt.of("demo.wave", "%s Skarn on their way to you", came), true);
        return came;
    }

    /** An attack of {@code count} from several sides at once, for a look at how the level bears it: see {@link #din} for the timing. */
    private static int swarm(CommandSourceStack source, int count, int distance) {
        int came = SkarnWorld.at(source.getLevel(), BlockPos.containing(source.getPosition())).swarm(BlockPos.containing(source.getPosition()), count, distance);
        source.sendSuccess(() -> Txt.of("demo.swarm", "%s Skarn on their way here from %s blocks off", came, distance), true);
        return came;
    }

    /** A mixed group of about {@code count}. */
    public static Waking.Wave wave(int count, int grade) {
        int monoliths = count / 20, rams = (count - monoliths) / 5, lobbers = (count - monoliths) / 7;
        return new Waking.Wave(count - monoliths - rams - lobbers, rams, lobbers, monoliths, grade);
    }

    /** That of the team of whoever gives the command; from the console, Everyone's. */
    private static TechState research(CommandSourceStack source) {
        return Teams.research(source.getLevel(), source.getEntity());
    }

    private static int techAll(CommandSourceStack source) {
        research(source).finishAll();
        source.sendSuccess(() -> Txt.of("demo.tech_all", "All research done"), true);
        return TechTree.all().size();
    }

    private static int techNone(CommandSourceStack source) {
        research(source).reset();
        source.sendSuccess(() -> Txt.of("demo.tech_none", "All research forgotten"), true);
        return 1;
    }

    private static int tech(CommandSourceStack source, String id) {
        Tech tech = TechTree.byId(id);
        if (tech == null) {
            source.sendFailure(Txt.of("demo.tech_unknown", "No research called %s", id));
            return 0;
        }
        int n = DemoTech.learn(research(source), id);
        source.sendSuccess(() -> Txt.of("demo.tech", "Done: %s, with everything it needs (%s new)", tech.name(), n), true);
        return n;
    }

    /** The nearest of each kind, as the tuning fork points to them. Returns how many kinds are known. */
    private static int lodes(CommandSourceStack source) {
        BlockPos from = BlockPos.containing(source.getPosition());
        Finds.Find[] near = Finds.nearest(source.getLevel(), from);
        int n = 0;
        for (int i = 0; i < near.length; i++) {
            Component name = Finds.name(i);
            if (near[i] == null) {
                source.sendSuccess(() -> Txt.of("lodes.unknown", "%s: none found yet", name), false);
                continue;
            }
            n++;
            BlockPos at = near[i].at();
            int away = (int) Math.round(Math.hypot(at.getX() - from.getX(), at.getZ() - from.getZ()));
            source.sendSuccess(() -> Txt.of("lodes.at", "%s: %s blocks %s, at %s, %s", name, away, TuningForkItem.way(at.getX() - from.getX(), at.getZ() - from.getZ()),
                    at.getX(), at.getZ()), false);
        }
        return n;
    }

    /** The level in which the world begins: the Overworld, or if the command is given in a level on Chunks3 or on the Earth, that one. */
    private static ServerLevel land(CommandSourceStack source) {
        return Lands.cubic(source.getLevel()) ? source.getLevel() : source.getServer().overworld();
    }

    /** How a level's land is kept, and how much of what has to be sown in it has been. For looking into problems, and for tests. */
    private static int world(CommandSourceStack source) {
        String line = Lands.describe(source.getLevel()) + SkarnWorld.describe(source.getLevel());
        Clamorworks.LOG.info("World {}: {}", source.getLevel().dimension().location(), line);
        source.sendSuccess(() -> Component.literal(line), false);
        return 1;
    }

    /** In the Nether, the nearest nests and the lodes in them. Elsewhere the four lodes every world has near its spawn: where, how far, and whether they are really there. */
    private static int lodesCheck(CommandSourceStack source) {
        BlockPos here = BlockPos.containing(source.getPosition());
        Map<String, String> found = Nether.at(source.getLevel(), here) ? LodeScan.below(source.getLevel(), here) : LodeScan.home(land(source));
        String line = found.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining(" "));
        Clamorworks.LOG.info("Lodes: {}", line);
        source.sendSuccess(() -> Component.literal(line), false);
        return found.size();
    }

    /** As many more sets of nests are tried on the same land, as other seeds would have laid them. */
    private static final int OTHERS = 5;

    /**
     * What would attack works at the start of the world in the course of a day of play: the first, when each grade comes and how many at a time,
     * with the nests of this world and with those of some others. Returns 1 if all of it is as {@link Growth} wants it. Takes some seconds.
     */
    private static int forecast(CommandSourceStack source) {
        if (Nether.at(source.getLevel(), BlockPos.containing(source.getPosition()))) return below(source);
        ServerLevel level = land(source);
        BlockPos start = SkarnWorld.start(level);
        StringBuilder out = new StringBuilder();
        boolean well = true;
        for (int other = 0; other <= OTHERS; other++) {
            SkarnWorld.Forecast f = SkarnWorld.at(level, start).forecast(start, Growth.game(Growth.HOURS), other, -1);
            // Another seed may have put none at all within reach
            if (other > 0 && f.fields() == 0) continue;
            List<String> faults = Growth.faults(f.attacks(), f.fields());
            well &= faults.isEmpty();
            String wrong = faults.isEmpty() ? "nothing" : String.join(",", faults);
            int largest = f.attacks().stream().mapToInt(Growth.Attack::size).max().orElse(0);
            String said = other == 0 ? String.format(Locale.ROOT, "attacks=%d first=%s grade2=%s grade3=%s over_300=%s largest=%d wrong=%s fields=%d loud=%s", f.attacks().size(),
                    when(f, 0, 0), when(f, 1, 0), when(f, 2, 0), when(f, 0, 301), largest, wrong, f.fields(), Arrays.stream(f.loud()).mapToObj(DemoCommand::number).collect(Collectors.joining(",")))
                    : String.format(Locale.ROOT, "other_%d=%s;%s;%s;%s;%d;wrong:%s", other, when(f, 0, 0), when(f, 1, 0), when(f, 2, 0), when(f, 0, 301), largest, wrong);
            out.append(' ').append(said);
        }
        String line = "forecast=" + well + out + " start=" + start.getX() + "," + start.getZ();
        Clamorworks.LOG.info("Forecast: {}", line);
        source.sendSuccess(() -> Component.literal(line), false);
        return well ? 1 : 0;
    }

    /** The same for a works in the Nether, right where the command is given: begun early, and begun late. */
    private static int below(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        StringBuilder out = new StringBuilder();
        boolean well = true;
        int fields = 0;
        for (double above : Growth.ABOVE) {
            SkarnWorld.Forecast f = SkarnWorld.at(level, at).forecast(at, Growth.below(), 0, above * Growth.AS_ABOVE);
            fields = f.fields();
            // No nest within reach: a quiet corner, and nothing to say about it
            List<String> faults = fields == 0 ? List.of() : Growth.faultsBelow(f.attacks(), above);
            well &= faults.isEmpty();
            out.append(String.format(Locale.ROOT, " above_%.0f=%s;%s;%s;%d;wrong:%s", above * 100, when(f, 0, 0), when(f, 2, 0), when(f, 0, 301),
                    f.attacks().stream().mapToInt(Growth.Attack::size).max().orElse(0), faults.isEmpty() ? "nothing" : String.join(",", faults)));
        }
        String line = "forecast_below=" + well + " cinder_fields=" + fields + out + " at=" + at.getX() + "," + at.getY() + "," + at.getZ();
        Clamorworks.LOG.info("Forecast: {}", line);
        source.sendSuccess(() -> Component.literal(line), false);
        return well ? 1 : 0;
    }

    /** Hours and size of the first attack of a grade and a size. */
    private static String when(SkarnWorld.Forecast f, int grade, int size) {
        Growth.Attack a = Growth.first(f.attacks(), grade, size);
        return a == null ? "never" : String.format(Locale.ROOT, "%.1fh:%d", a.hours(), a.size());
    }

    /** The nests round here have heard enough, now: the attack they would send sets out from where they lie. {@code yard}: with something here for them to break, which a test needs to see all of them arrive. */
    private static int hurry(CommandSourceStack source, boolean yard) {
        if (yard) LodeScan.yard(source.getLevel(), BlockPos.containing(source.getPosition()));
        int sent = SkarnWorld.at(source.getLevel(), BlockPos.containing(source.getPosition())).hurry(BlockPos.containing(source.getPosition()));
        source.sendSuccess(() -> Component.literal("sent=" + sent), true);
        return sent;
    }

    /** Where the nearest Mother Seam lies or will lie, and how it is doing. */
    private static int seam(CommandSourceStack source) {
        String line = SeamWorld.describe(source.getLevel(), BlockPos.containing(source.getPosition()));
        Clamorworks.LOG.info("Mother Seam: {}", line);
        source.sendSuccess(() -> Component.literal(line), false);
        return 1;
    }

    private static int din(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        BlockPos pos = BlockPos.containing(source.getPosition());
        SkarnWorld skarn = SkarnWorld.at(level, pos);
        BlockPos geode = skarn.nearestGeode(pos);
        Swarm.Stats s = skarn.swarm().stats();
        double tick = source.getServer().getAverageTickTimeNanos() / 1e6;
        // One line for people, the same numbers as words=values for scripts
        String timing = String.format(Locale.ROOT, "skarn=%d asleep=%d far=%d near=%d swarm_ms=%.2f swarm_worst_ms=%.2f tick_ms=%.2f", s.awake(), s.asleep(), s.far(), skarn.swarm().near(pos.getX(), pos.getZ(), 14, new SkarnEntity[500]), s.average(), s.worst(), tick);
        Clamorworks.LOG.info("Swarm: {}", timing);
        source.sendSuccess(() -> Component.literal(timing), false);
        String attack = skarn.swarm().account(pos);
        if (attack != null) {
            Clamorworks.LOG.info("Attack: {}", attack);
            source.sendSuccess(() -> Component.literal(" attack: " + attack), false);
        }
        source.sendSuccess(() -> Txt.of("demo.din", "Noise here: %s. Geodes stir at %s. Skarn %s%% awake, grade %s of 4.",
                number(Din.at(level, pos)), number(skarn.stirsAt()), Math.round(skarn.waking() * 100), skarn.grade() + 1), false);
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
