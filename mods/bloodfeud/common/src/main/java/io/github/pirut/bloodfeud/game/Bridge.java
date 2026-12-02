package io.github.pirut.bloodfeud.game;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import io.github.pirut.bloodfeud.BloodFeud;
import io.github.pirut.bloodfeud.feud.Brute;
import io.github.pirut.bloodfeud.feud.Family;
import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.Pack;
import io.github.pirut.bloodfeud.feud.SettlementTier;
import io.github.pirut.bloodfeud.feud.strategy.Report;
import io.github.pirut.bloodfeud.feud.strategy.Strategist;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.UUID;

/**
 * The test bridge: operator commands under {@code /bloodfeud bridge} that let a script drive and read the feud on a
 * dedicated server nobody has joined, from the console or over RCON (tools/bridge). They exist only when the server
 * runs with {@code -Dbloodfeud.bridge=true} (the {@code runBridge} Gradle task sets it): a normal server never has
 * them. Every answer is one message of plain {@code key=value} lines, so a script can read it.
 */
public final class Bridge {
    private Bridge() {
    }

    /** How far from a watcher a site counts as seen with {@code sight watchers}: a 6-chunk view. */
    static final int SIGHT_RANGE = 96;

    public static boolean enabled() {
        return Boolean.getBoolean("bloodfeud.bridge");
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        if (!enabled()) return;
        dispatcher.register(Commands.literal("bloodfeud").then(Commands.literal("bridge").requires(s -> s.hasPermission(2))
                .then(Commands.literal("status").executes(c -> reply(c, status(live(c)))))
                .then(Commands.literal("watch")
                        .executes(c -> reply(c, watchers(live(c))))
                        .then(Commands.literal("clear").executes(c -> {
                            live(c).watchers.clear();
                            return reply(c, watchers(live(c)));
                        }))
                        .then(Commands.argument("x", IntegerArgumentType.integer())
                                .then(Commands.argument("z", IntegerArgumentType.integer()).executes(c -> {
                                    Live l = live(c);
                                    l.watchers.add(new Feud.PlayerSpot(new UUID(0xB1D6E, l.watchers.size()),
                                            Live.dim(c.getSource().getServer().overworld()),
                                            IntegerArgumentType.getInteger(c, "x"), IntegerArgumentType.getInteger(c, "z")));
                                    return reply(c, watchers(l));
                                }))))
                .then(Commands.literal("pack").then(Commands.argument("family", StringArgumentType.word())
                        .then(Commands.argument("x", IntegerArgumentType.integer())
                                .then(Commands.argument("z", IntegerArgumentType.integer())
                                        .then(Commands.argument("brutes", IntegerArgumentType.integer(1, Feud.MAX_MEMBERS))
                                                .then(Commands.argument("grunts", IntegerArgumentType.integer(0, Feud.MAX_GRUNTS))
                                                        .executes(c -> pack(c, null))
                                                        .then(Commands.argument("tier", StringArgumentType.word())
                                                                .executes(c -> pack(c, StringArgumentType.getString(c, "tier"))))))))))
                .then(Commands.literal("camp").then(Commands.argument("family", StringArgumentType.word())
                        .then(Commands.argument("x", IntegerArgumentType.integer())
                                .then(Commands.argument("z", IntegerArgumentType.integer())
                                        .then(Commands.argument("tier", StringArgumentType.word()).executes(Bridge::camp))))))
                .then(Commands.literal("packs").executes(c -> reply(c, packs(live(c)))))
                .then(Commands.literal("army")
                        .then(Commands.literal("spawn").then(Commands.argument("bands", IntegerArgumentType.integer(1, 200))
                                .then(Commands.argument("size", IntegerArgumentType.integer(1, 100))
                                        .then(Commands.argument("x", IntegerArgumentType.integer())
                                                .then(Commands.argument("z", IntegerArgumentType.integer()).executes(c -> {
                                                    Live l = live(c);
                                                    if (l.army != null) l.army.clear();
                                                    l.army = new ArmyTest(c.getSource().getServer().overworld());
                                                    int made = l.army.spawn(IntegerArgumentType.getInteger(c, "bands"),
                                                            IntegerArgumentType.getInteger(c, "size"),
                                                            IntegerArgumentType.getInteger(c, "x"), IntegerArgumentType.getInteger(c, "z"));
                                                    return reply(c, List.of("army spawned=" + made));
                                                }))))))
                        .then(Commands.literal("run").then(Commands.argument("how", StringArgumentType.word()).executes(c -> {
                            Live l = live(c);
                            String how = StringArgumentType.getString(c, "how");
                            if (l.army == null) return fail(c, "no army: /bloodfeud bridge army spawn first");
                            if (!List.of("java", "kawa", "off").contains(how)) return fail(c, "run java|kawa|off");
                            l.army.run(how);
                            return reply(c, l.army.status());
                        })))
                        .then(Commands.literal("status").executes(c -> {
                            Live l = live(c);
                            return l.army == null ? fail(c, "no army") : reply(c, l.army.status());
                        }))
                        .then(Commands.literal("clear").executes(c -> {
                            Live l = live(c);
                            if (l.army != null) l.army.clear();
                            l.army = null;
                            return reply(c, List.of("army=cleared"));
                        })))
                .then(Commands.literal("lisp").executes(c -> {
                    // Feasibility test C0.1: the Kawa runtime and classes compiled from Scheme, inside the mod.
                    List<String> out = new ArrayList<>();
                    for (java.util.function.Supplier<String> part : List.<java.util.function.Supplier<String>>of(
                            io.github.pirut.bloodfeud.feud.tactics.LispProbe::run,
                            io.github.pirut.bloodfeud.feud.tactics.LispProbe::doctrine)) {
                        try {
                            out.add(part.get());
                        } catch (Throwable e) { // each part on its own: one failing doesn't hide the other
                            BloodFeud.LOG.error("Blood Feud: part of the Lisp probe failed", e);
                            out.add("error=" + e);
                        }
                    }
                    return reply(c, out);
                }))
                .then(Commands.literal("sight")
                        .then(Commands.literal("watchers").executes(c -> {
                            // A site near a watcher counts as seen: its crew builds it in the open, at the configured
                            // rate, as in front of a player (CampBuilder.Sight is the seam meant for tests).
                            Live l = live(c);
                            io.github.pirut.bloodfeud.game.camp.CampBuilder.Sight watched = (server, level, origin, radius) -> {
                                for (Feud.PlayerSpot w : l.watchers) {
                                    if (Math.hypot(w.x() - origin.getX(), w.z() - origin.getZ()) <= SIGHT_RANGE + radius) return true;
                                }
                                return false;
                            };
                            l.campBuilder().setSight(watched);
                            l.miners.setSight(watched); // the miners go out under the same eyes
                            l.works.setSight(watched); // and the worksites' crews and workers (WORKSITES.md)
                            l.workers.setSight(watched);
                            return reply(c, List.of("sight=watchers range=" + SIGHT_RANGE));
                        }))
                        .then(Commands.literal("real").executes(c -> {
                            live(c).campBuilder().setSight(io.github.pirut.bloodfeud.game.camp.CampBuilder::seenByPlayer);
                            live(c).miners.setSight(io.github.pirut.bloodfeud.game.camp.CampBuilder::seenByPlayer);
                            return reply(c, List.of("sight=real"));
                        })))
                .then(Commands.literal("log").then(Commands.argument("level", StringArgumentType.word()).executes(c -> {
                    String level = StringArgumentType.getString(c, "level").toUpperCase(Locale.ROOT);
                    org.apache.logging.log4j.core.config.Configurator.setLevel(BloodFeud.MOD_ID,
                            org.apache.logging.log4j.Level.toLevel(level, org.apache.logging.log4j.Level.INFO));
                    return reply(c, List.of("log=" + level));
                })))
                .then(Commands.literal("minds").executes(c -> reply(c, minds(live(c)))))
                .then(Commands.literal("lang").then(Commands.argument("code", StringArgumentType.word()).executes(c ->
                        reply(c, speak(live(c), io.github.pirut.bloodfeud.feud.Lang.of(StringArgumentType.getString(c, "code")))))))
                .then(Commands.literal("land").executes(c -> reply(c, land(live(c))))
                        .then(Commands.literal("map").then(Commands.argument("x", IntegerArgumentType.integer())
                                .then(Commands.argument("z", IntegerArgumentType.integer())
                                        .then(Commands.argument("radius", IntegerArgumentType.integer(4, 120)).executes(c ->
                                                reply(c, landMap(live(c), IntegerArgumentType.getInteger(c, "x"),
                                                        IntegerArgumentType.getInteger(c, "z"), IntegerArgumentType.getInteger(c, "radius")))))))))
                .then(Commands.literal("form").executes(c -> reply(c, List.of(form(c.getSource().getServer().overworld())))))
                .then(Commands.literal("mine").executes(c -> reply(c, live(c).miners.report()))
                        .then(Commands.literal("off").executes(c -> {
                            live(c).miners.setEnabled(c.getSource().getServer(), false);
                            return reply(c, List.of("mine enabled=false"));
                        }))
                        .then(Commands.literal("on").executes(c -> {
                            live(c).miners.setEnabled(c.getSource().getServer(), true);
                            return reply(c, List.of("mine enabled=true"));
                        }))
                        .then(Commands.literal("who").executes(c -> reply(c, live(c).miners.who()))))
                .then(Commands.literal("works").executes(c -> reply(c, works(live(c)))))
                .then(Commands.literal("workers").executes(c -> reply(c, live(c).workers.report())))
                .then(Commands.literal("sites").executes(c -> reply(c, live(c).works.report()))
                        .then(Commands.literal("fund").executes(c -> {
                            // every pack gets what starting a worksite takes, so a scenario needn't wait weeks for it
                            Live l = live(c);
                            for (io.github.pirut.bloodfeud.feud.Pack p : l.feud().packs.values()) {
                                p.stores[io.github.pirut.bloodfeud.feud.strategy.Resource.WOOD.ordinal()] = Math.max(10, p.stores[io.github.pirut.bloodfeud.feud.strategy.Resource.WOOD.ordinal()]);
                                p.stores[io.github.pirut.bloodfeud.feud.strategy.Resource.STONE.ordinal()] = Math.max(6, p.stores[io.github.pirut.bloodfeud.feud.strategy.Resource.STONE.ordinal()]);
                                // short of food, as a pack that hasn't worked its land yet is: it wants food more than anything
                                p.stores[io.github.pirut.bloodfeud.feud.strategy.Resource.FOOD.ordinal()] = 4;
                            }
                            l.changed();
                            return reply(c, List.of("funded=" + l.feud().packs.size()));
                        }))
                        .then(Commands.literal("add").then(Commands.argument("kind", StringArgumentType.word())
                                .then(Commands.argument("x", IntegerArgumentType.integer()).then(Commands.argument("z", IntegerArgumentType.integer())
                                        .then(Commands.argument("built", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(0, 1)).executes(c ->
                                                reply(c, addSite(live(c), StringArgumentType.getString(c, "kind"), IntegerArgumentType.getInteger(c, "x"),
                                                        IntegerArgumentType.getInteger(c, "z"), com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(c, "built"))))))))))
                .then(Commands.literal("terrain").then(Commands.literal("clear").executes(c -> {
                    live(c).terrain().clear();
                    return reply(c, List.of("terrain=cleared"));
                })))
                .then(Commands.literal("perf")
                        .executes(c -> reply(c, perf(live(c))))
                        .then(Commands.literal("reset").executes(c -> {
                            Live l = live(c);
                            l.tickSamples = new long[4096];
                            l.tickSampleCount = 0;
                            l.longestNightNanos = 0;
                            l.longestLiveTickNanos = 0;
                            l.modTickSampleCount = 0;
                            l.minerSamples.reset();
                            l.builderSamples.reset();
                            l.restSamples.reset();
                            l.markerSamples.reset();
                            l.worksSamples.reset();
                            l.markers.slowest = 0;
                            l.miners.resetStats();
                            l.terrain().stats.reset();
                            return reply(c, List.of("perf=reset"));
                        })))));
    }

    private static Live live(CommandContext<CommandSourceStack> c) {
        return Live.get(c.getSource().getServer());
    }

    private static int reply(CommandContext<CommandSourceStack> c, List<String> lines) {
        String text = String.join("\n", lines);
        c.getSource().sendSuccess(() -> Component.literal(text), false);
        return 1;
    }

    // ---------------------------------------------------------------- answers

    static List<String> status(Live l) {
        Feud f = l.feud();
        long alive = f.brutes.values().stream().filter(b -> b.alive).count();
        net.minecraft.core.BlockPos spawn = l.serverRef().overworld().getSharedSpawnPos();
        return List.of(String.format(Locale.ROOT,
                "spawnX=%d spawnZ=%d nights=%d longestNightMs=%.2f dayTime=%d packs=%d brutes=%d alive=%d strategy=%s async=%s pending=%s watchers=%d stale=%d splits=%d actions=%s",
                spawn.getX(), spawn.getZ(), l.nightsPlayed, l.longestNightNanos / 1e6, l.now(), f.packs.size(), f.brutes.size(), alive,
                f.strategist != null ? "on" : "off", BloodFeud.config().strategyAsync, l.strategyPending(),
                l.watchers.size(), f.staleDecisions, f.splits.size(), f.strategyStats.toString().replace(" ", "")));
    }

    static List<String> watchers(Live l) {
        List<String> out = new ArrayList<>();
        out.add("watchers=" + l.watchers.size());
        for (Feud.PlayerSpot s : l.watchers) out.add("watch x=" + s.x() + " z=" + s.z() + " dim=" + s.dimension());
        return out;
    }

    private static int pack(CommandContext<CommandSourceStack> c, String tierKey) {
        Family family = Family.byKey(StringArgumentType.getString(c, "family"));
        if (family == null) return fail(c, "unknown family; families: " + families());
        SettlementTier tier = tierKey == null ? null : SettlementTier.byKey(tierKey);
        if (tierKey != null && (tier == null || tier == SettlementTier.NONE)) return fail(c, "tiers: camp, outpost, stronghold, town");
        Live l = live(c);
        Pack p = l.bridgePack(family, IntegerArgumentType.getInteger(c, "x"), IntegerArgumentType.getInteger(c, "z"),
                IntegerArgumentType.getInteger(c, "brutes"), IntegerArgumentType.getInteger(c, "grunts"));
        if (tier != null) l.feud().upgradeSettlement(p, tier, l.now());
        l.feud().drainNews();
        return reply(c, List.of(line(l.feud(), p)));
    }

    private static int camp(CommandContext<CommandSourceStack> c) {
        Family family = Family.byKey(StringArgumentType.getString(c, "family"));
        if (family == null) return fail(c, "unknown family; families: " + families());
        SettlementTier tier = SettlementTier.byKey(StringArgumentType.getString(c, "tier"));
        if (tier == null || tier == SettlementTier.NONE) return fail(c, "tiers: camp, outpost, stronghold, town");
        Live l = live(c);
        Pack p = l.bridgeCamp(family, IntegerArgumentType.getInteger(c, "x"), IntegerArgumentType.getInteger(c, "z"), tier);
        if (p == null) return fail(c, "no surface there");
        return reply(c, List.of(line(l.feud(), p)));
    }

    private static int fail(CommandContext<CommandSourceStack> c, String why) {
        c.getSource().sendFailure(Component.literal("error=" + why));
        return 0;
    }

    private static String families() {
        return String.join(",", Arrays.stream(Family.values()).map(Family::key).toList());
    }

    /** One line about a pack, for scripts: who it is, where, how strong, what it has built and has in store. */
    static String line(Feud f, Pack p) {
        Brute boss = f.brute(p.boss);
        StringBuilder sb = new StringBuilder(String.format(Locale.ROOT,
                "pack id=%s family=%s home=%d,%d grunts=%d members=%d boss=%s level=%d strength=%.1f tier=%s builtTier=%d ruined=%s liege=%s fame=%.2f",
                p.id.toString().substring(0, 8), p.family.key(), p.homeX, p.homeZ, p.grunts, f.members(p).size(),
                boss == null ? "none" : boss.name, boss == null ? 0 : boss.level, f.strength(p),
                p.tier == null ? "none" : p.tier.key, p.builtTier, p.ruined, p.liege == null ? "-" : p.liege.toString().substring(0, 8),
                p.fame));
        sb.append(" stores=");
        for (int r = 0; r < p.stores.length; r++) sb.append(r == 0 ? "" : ",").append(String.format(Locale.ROOT, "%.1f", p.stores[r]));
        double[] y = p.yields;
        sb.append(" yields=").append(y == null ? "unread" : String.join(",", Arrays.stream(y).mapToObj(v -> String.format(Locale.ROOT, "%.2f", v)).toList()));
        if (p.works != null) sb.append(String.format(Locale.ROOT, " works=%d/%d", p.works.done, p.works.total));
        sb.append(" name=\"").append(Feud.cap(p.title())).append('"');
        return sb.toString();
    }

    static List<String> packs(Live l) {
        List<String> out = new ArrayList<>();
        out.add("packs=" + l.feud().packs.size());
        for (Pack p : l.feud().packs.values()) out.add(line(l.feud(), p));
        return out;
    }

    /** What {@code /bloodfeud mind} says, for every pack, without needing a player; and the last decision's factors. */
    static List<String> minds(Live l) {
        Feud f = l.feud();
        List<String> out = new ArrayList<>();
        out.add("minds=" + f.packs.size() + " strategy=" + (f.strategist != null ? "on" : "off"));
        for (Pack p : f.packs.values()) {
            out.add("mind id=" + p.id.toString().substring(0, 8) + " name=\"" + Feud.cap(p.title()) + "\"");
            for (String s : Report.of(f, p, null)) out.add("  " + s);
            for (Strategist.Decision d : f.lastDecisions) {
                if (d.pack().equals(p.id)) out.add("  decision action=" + d.action() + " why=\"" + d.why() + "\" factors=\"" + d.factors() + "\"");
            }
        }
        return out;
    }

    static List<String> works(Live l) {
        Feud f = l.feud();
        List<String> out = new ArrayList<>();
        int n = 0;
        for (Pack p : f.packs.values()) {
            boolean building = l.campBuilder().isBuilding(p.id);
            if (p.works == null && !building && p.builtTier == 0) continue;
            n++;
            Pack.Works w = p.works;
            out.add(String.format(Locale.ROOT,
                    "works id=%s site=%s,%d,%d,%d tier=%s builtTier=%d building=%s%s",
                    p.id.toString().substring(0, 8), p.siteSet, p.siteX, p.siteY, p.siteZ, p.tier == null ? "none" : p.tier.key,
                    p.builtTier, building,
                    w == null ? " works=none" : String.format(Locale.ROOT, " from=%d to=%d done=%d total=%d placed=%d stalledUntil=%d repair=%s",
                            w.fromTier, w.toTier, w.done, w.total, w.placedCount, w.stalledUntil, w.repair)));
        }
        out.add(0, "works=" + n);
        return out;
    }

    static List<String> perf(Live l) {
        List<String> out = new ArrayList<>();
        long[] s = l.tickSamples == null ? new long[0] : Arrays.copyOf(l.tickSamples, l.tickSampleCount);
        Arrays.sort(s);
        long[] m = l.modTickSamples == null ? new long[0] : Arrays.copyOf(l.modTickSamples, l.modTickSampleCount);
        Arrays.sort(m);
        out.add(String.format(Locale.ROOT, "ticks=%d tickMeanMs=%.3f tickP50Ms=%.3f tickP95Ms=%.3f tickP99Ms=%.3f tickMaxMs=%.3f longestModTickMs=%.3f longestNightMs=%.2f",
                s.length, s.length == 0 ? 0 : Arrays.stream(s).average().orElse(0) / 1e6, pct(s, 0.50), pct(s, 0.95), pct(s, 0.99),
                s.length == 0 ? 0 : s[s.length - 1] / 1e6, l.longestLiveTickNanos / 1e6, l.longestNightNanos / 1e6));
        BiomeTerrain.Stats t = l.terrain().stats;
        out.add(String.format(Locale.ROOT,
                "terrain asked=%d done=%d pending=%d failed=%d readsOnServerThread=%d calls=%d slowCalls=%d slowCallsInGc=%d callerMaxCpuMs=%.3f callerTotalMs=%.3f callerMaxMs=%.3f readTotalMs=%.2f readMaxMs=%.2f",
                t.asked.get(), t.done.get(), l.terrain().pending(), t.failed.get(), t.readsOnCaller.get(), t.calls.get(), t.slowCalls.get(),
                t.slowCallsInGc.get(), t.callerMaxCpuNanos.get() / 1e6, t.callerNanos.get() / 1e6,
                t.callerMaxNanos.get() / 1e6, t.readNanos.get() / 1e6, t.readMaxNanos.get() / 1e6));
        // Kept last, so scripts reading the lines above by position still find them.
        out.add(String.format(Locale.ROOT, "mod modTickP50Ms=%.3f modTickP95Ms=%.3f modTickP99Ms=%.3f", pct(m, 0.50), pct(m, 0.95), pct(m, 0.99)));
        // the mod's part split up (D-41): miners, builder, the rest; each a percentile of its own, so they don't add up
        StringBuilder parts = new StringBuilder("parts");
        for (Object[] part : new Object[][]{{"miners", l.minerSamples}, {"markers", l.markerSamples}, {"works", l.worksSamples}, {"builder", l.builderSamples},
                {"rest", l.restSamples}}) {
            double[] v = ((Samples) part[1]).millis();
            parts.append(String.format(Locale.ROOT, " %sP50Ms=%.3f %sP95Ms=%.3f %sP99Ms=%.3f %sMaxMs=%.3f",
                    part[0], v[0], part[0], v[1], part[0], v[2], part[0], v[3]));
        }
        out.add(parts.toString());
        return out;
    }

    /** A worksite of a kind on the chunk at block (x, z), for the pack that holds it, built that far (WORKSITES.md). */
    private static List<String> addSite(Live l, String kindKey, int x, int z, double built) {
        io.github.pirut.bloodfeud.feud.Worksite.Kind kind = io.github.pirut.bloodfeud.feud.Worksite.Kind.byKey(kindKey);
        if (kind == null) return List.of("error=unknown kind " + kindKey);
        io.github.pirut.bloodfeud.feud.Pack p = l.feud().holder("minecraft:overworld", x, z);
        if (p == null) return List.of("error=nobody holds " + x + "," + z);
        long cell = io.github.pirut.bloodfeud.feud.territory.Territory.key(x >> 4, z >> 4);
        io.github.pirut.bloodfeud.feud.Worksite w = new io.github.pirut.bloodfeud.feud.Worksite(l.feud().nextWorksite++, kind, cell);
        w.built = built;
        if (w.whole() && kind == io.github.pirut.bloodfeud.feud.Worksite.Kind.PEN) w.herd = io.github.pirut.bloodfeud.feud.Worksite.HERD_START;
        p.worksites.add(w);
        l.changed();
        return List.of("site=" + w.id + " pack=" + p.id + " kind=" + kind.key());
    }

    private static double pct(long[] sorted, double q) {
        if (sorted.length == 0) return 0;
        return sorted[Math.min(sorted.length - 1, (int) Math.floor(q * (sorted.length - 1)))] / 1e6;
    }

    /**
     * D-39 on a real server: a zombie and a skeleton of the feud, and a wild one of each, are each told to start
     * turning (into a drowned, a stray), the way the game does when it loads one that was turning. The feud's must
     * refuse, the wild ones must start. Then all four go.
     */
    static String form(net.minecraft.server.level.ServerLevel level) {
        net.minecraft.core.BlockPos at = level.getSharedSpawnPos();
        StringBuilder out = new StringBuilder("form");
        for (boolean kept : new boolean[]{true, false}) {
            for (net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.Mob> type
                    : List.<net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.Mob>>of(
                    net.minecraft.world.entity.EntityType.ZOMBIE, net.minecraft.world.entity.EntityType.SKELETON)) {
                net.minecraft.world.entity.Mob m = type.create(level);
                if (m == null) return "form error=no " + type;
                m.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
                if (kept) m.addTag(Live.TAG_GRUNT);
                net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
                m.saveWithoutId(tag);
                tag.putInt("DrownedConversionTime", 300);
                tag.putInt("StrayConversionTime", 300);
                m.load(tag);
                boolean turning = m instanceof net.minecraft.world.entity.monster.Zombie z ? z.isUnderWaterConverting()
                        : ((net.minecraft.world.entity.monster.Skeleton) m).isFreezeConverting();
                String name = type == net.minecraft.world.entity.EntityType.ZOMBIE ? "zombie" : "skeleton";
                out.append(' ').append(kept ? "pack" : "wild").append(Character.toUpperCase(name.charAt(0))).append(name.substring(1))
                        .append("Turning=").append(turning);
                m.discard();
            }
        }
        return out.toString();
    }

    /** What a player reading in {@code lang} would see of every pack: its name, settlement, chronicle and mind. */
    static List<String> speak(Live l, io.github.pirut.bloodfeud.feud.Lang lang) {
        Feud f = l.feud();
        List<String> out = new ArrayList<>();
        out.add("lang=" + lang.code + " packs=" + f.packs.size());
        for (Pack p : f.packs.values()) {
            Brute boss = f.brute(p.boss);
            out.add("pack " + Feud.cap(lang.title(p)) + " | " + p.settlementLabel(true, lang) + " | "
                    + (boss == null ? "-" : lang.name(boss) + ", " + f.standing(boss, lang)));
            int n = 0;
            for (Pack.Event e : p.chronicle) if (n++ < 4) out.add("  chronicle " + e.text(lang));
            for (String s : Report.of(f, p, null, lang)) out.add("  mind " + s);
        }
        return out;
    }

    /** TERRITORY.md: the land reader's state, and each pack's ground. */
    static List<String> land(Live l) {
        Feud f = l.feud();
        List<String> out = new ArrayList<>();
        CellGround g = l.land;
        int standing = 0, loaded = 0;
        for (Map.Entry<String, Map<Long, Markers.Marker>> d : l.data().markers.entrySet()) {
            net.minecraft.server.level.ServerLevel level = l.level(d.getKey());
            if (level == null) continue;
            for (Markers.Marker m : d.getValue().values()) {
                net.minecraft.core.BlockPos at = net.minecraft.core.BlockPos.of(m.pos());
                if (!level.hasChunk(at.getX() >> 4, at.getZ() >> 4)) continue;
                loaded++;
                if (level.getBlockState(at.above(2)).getBlock() instanceof net.minecraft.world.level.block.BannerBlock) standing++;
            }
        }
        out.add(String.format(Locale.ROOT, "land territorial=%s known=%d waiting=%d asked=%d read=%d readMs=%.1f markers=%d up=%d down=%d loaded=%d standing=%d slowestMarkerMs=%.2f slowestMarker=%s",
                f.territorial(), g.known(), g.waiting(), g.asked.get(), g.read.get(), g.readNanos.get() / 1e6,
                l.markers.count(), l.markers.up, l.markers.down, loaded, standing, l.markers.slowest / 1e6, l.markers.slowestWhat));
        for (Pack p : f.packs.values()) {
            long sum = 0;
            for (long k : p.cells) sum = sum * 31 + k;
            out.add(String.format(Locale.ROOT, "pack %s cells=%d sum=%d power=%.1f irregularity=%.2f home=%d,%d",
                    p.id.toString().substring(0, 8), p.cells.size(), p.cells.stream().mapToLong(Long::longValue).sum(), f.power(p),
                    io.github.pirut.bloodfeud.feud.territory.Territory.irregularity(p.cells),
                    Feud.homeCell(p.campX()), Feud.homeCell(p.campZ())));
        }
        return out;
    }

    /**
     * The packs' ground round a chunk, one character a chunk: a letter for each pack (capital at its home), '~' for
     * water nobody crosses, '^' for ground dearer than 3 to cross, '.' for open ground, '?' for not read yet.
     */
    static List<String> landMap(Live l, int cx0, int cz0, int r) {
        Feud f = l.feud();
        Map<Long, Character> who = new HashMap<>();
        List<Pack> packs = new ArrayList<>(f.packs.values());
        packs.sort(java.util.Comparator.comparing(p -> p.id));
        List<String> legend = new ArrayList<>();
        for (int i = 0; i < packs.size(); i++) {
            Pack p = packs.get(i);
            char c = (char) ('a' + i % 26);
            for (long k : p.cells) who.put(k, c);
            who.put(io.github.pirut.bloodfeud.feud.territory.Territory.key(Feud.homeCell(p.campX()), Feud.homeCell(p.campZ())),
                    Character.toUpperCase(c));
            legend.add(c + "=" + p.title() + " (" + p.cells.size() + ")");
        }
        List<String> out = new ArrayList<>();
        out.add("map " + cx0 + "," + cz0 + " r=" + r + " " + String.join("; ", legend));
        for (int z = cz0 - r; z <= cz0 + r; z++) {
            StringBuilder row = new StringBuilder();
            for (int x = cx0 - r; x <= cx0 + r; x++) {
                long k = io.github.pirut.bloodfeud.feud.territory.Territory.key(x, z);
                Character c = who.get(k);
                if (c != null) {
                    row.append(c);
                    continue;
                }
                io.github.pirut.bloodfeud.feud.territory.Territory.CellInfo info = f.territory.info(null, "minecraft:overworld", k);
                row.append(info == null ? '?' : !info.open() ? '~' : info.cost() > 3 ? '^' : '.');
            }
            out.add(row.toString());
        }
        return out;
    }
}
