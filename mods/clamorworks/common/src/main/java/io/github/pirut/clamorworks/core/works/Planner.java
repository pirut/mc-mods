package io.github.pirut.clamorworks.core.works;

import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.FluidAmount;
import io.github.pirut.clamorworks.core.Ing;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Recipes;
import io.github.pirut.clamorworks.core.Tech;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.core.Ways;
import io.github.pirut.clamorworks.core.book.NetherBook;
import io.github.pirut.clamorworks.core.heat.Exchange;
import io.github.pirut.clamorworks.core.heat.Reactor;
import io.github.pirut.clamorworks.core.plate.Plate;
import io.github.pirut.clamorworks.core.plate.Tuning;
import io.github.pirut.clamorworks.logistics.ArmKind;
import io.github.pirut.clamorworks.logistics.BeltTier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The production planner's sums: a thing and an amount a minute in, machines, arms, belts, power, noise and missing research out.
 *
 * <h2>How to use it (for the screen)</h2>
 * <pre>
 * Order o = new Order("clamorworks:motor", 30);        // thirty a minute; o.wants takes more than one thing, and "fluid:vapor" too
 * o.research = ClientTech.research();                  // what the viewer's team knows: picks the machines, adds the bonuses, says what is missing
 * o.more = id -> ...;                                  // the game's own recipes as Ways.Way, as HandbookScreen.ofTheGame makes them; the id first in
 *                                                      // out(), an ingredient with several items as any one of them. Without it those things are brought in
 * Plan p = Planner.plan(o);                            // a few milliseconds, so not in every frame: once whenever the order changes
 *
 * p.trees().get(0)      the tree: Node.item, perMinute, step (null: brought in), count of machines for just this, in (what goes into it)
 * p.steps()             the list: Step.machine, whole() to build, busy(), in, out, power, noise, arms, missing
 * p.raw(), p.surplus(), p.missing(), p.flows() (with belts: 1.3 are two belts, or one of the next tier), p.totals()
 * </pre>
 * What a player can change, each by setting one thing in the order and planning again:
 * <pre>
 * Planner.choices(item, o)        the ways to an item, best first; o.ways.put(item, choice.key()) takes one
 * Planner.machines(way)           who can do it; o.machineFor.put(item, machine) for one product, o.machines.add(machine) for all
 * o.plates.put(machine, plates)   tuning plates, as many as it has room for; o.masts for tuning masts near by
 * o.given.add(item)               "I have that already"
 * o.belt, o.arm, o.fuel, o.power (plan the power as well), o.useUp (find a use for what piles up), o.echo (pace of echo chambers)
 * </pre>
 * Din dynamos are not among the ways to power: what they make hangs on how loud it is, and nobody can order that.
 * {@link #POWER} and {@link #HEAT} turn up among the things like items do: name them yourself. Ways with {@code makers()} of the steam engine, the lava
 * engine or the sunplate and nothing in {@code out()} make power.
 *
 * <h2>How it works</h2>
 * Every thing is made one way: the one picked, or else the cheapest in machine time that is researched. How often each has to run is then one set of sums
 * ({@link Simplex}), not one thing after the other, so what comes along with something else is used, and what goes round in a circle (hot water, ember,
 * greased motors) comes out right. If something piles up that another known way could turn into something needed, that way is offered too, and taken
 * if it saves work. The numbers are those of the machines themselves, at full power; tested against {@code CoreChecks}.
 */
public final class Planner {
    /** As things: power (one a tick, for a minute, is 1200), and heat units. In {@link Order#wants} and in a {@link Plan.Node} power is a tick. */
    public static final String POWER = "power", HEAT = "heat";

    /** A way to get something. {@code missing} is the research it, or its machine, still takes; null if none. */
    public record Choice(Ways.Way way, String key, String missing) {}

    private static final int MINUTE = 1200, GO = 20;
    private static final String NS = "clamorworks:", MC = "minecraft:";
    /** What a thing counts for that somebody has to bring, and what it counts against a way that isn't researched. */
    private static final double BRING = 500, BRING_FLUID = 5, UNKNOWN = 1e7;
    /** How warm it is where a reactor and its exchangers work, and the drive it runs at. */
    private static final double WARM = 650;
    private static final int DRIVE = Reactor.GENTLE;
    private static final int MOST_THINGS = 6000, MOST_NODES = 4000;

    private static final List<Ways.Way> POWERS = new ArrayList<>(), HEATS = new ArrayList<>();

    static {
        POWERS.add(power(MachineSpec.STEAM_ENGINE, new FluidAmount(Fluid.STEAM, (int) (MachineSpec.STEAM_ENGINE.speed() * GO))));
        POWERS.add(power(MachineSpec.LAVA_ENGINE, new FluidAmount(Fluid.LAVA, (int) (MachineSpec.LAVA_ENGINE.speed() * GO))));
        for (Ways.Way w : Ways.all()) {
            if (by(w, MachineSpec.TURBINE)) POWERS.add(w);
            if (by(w, MachineSpec.EMBER_REACTOR)) HEATS.add(w);
        }
        POWERS.add(power(MachineSpec.SUNPLATE, null));
    }

    private static Ways.Way power(MachineSpec by, FluidAmount in) {
        return new Ways.Way(List.of(new Ways.Maker(NS + by.id(), GO)), List.of(), in == null ? List.of() : List.of(in), List.of(), null, null, null, Ways.Note.NONE);
    }

    private static boolean by(Ways.Way w, MachineSpec m) {
        return w.makers().size() == 1 && w.makers().get(0).item().equals(NS + m.id());
    }

    // ------------------------------------------------------------------ from outside

    public static Plan plan(Order order) {
        return new Planner(order).plan();
    }

    /** Every way to get something, the one the planner would take first. */
    public static List<Choice> choices(String item, Order order) {
        Planner p = new Planner(order);
        // All of them, whichever the order has picked: what the others take needs a price too
        List<Run> all = new ArrayList<>();
        Set<String> in = new LinkedHashSet<>();
        for (Ways.Way w : p.candidates(item, false)) {
            Run r = p.run(w, item);
            all.add(r);
            in.addAll(r.in.keySet());
        }
        p.value(in);
        Map<Run, Double> cost = new HashMap<>();
        String pin = order.ways.get(item);
        for (Run r : all) cost.put(r, key(r.way).equals(pin) ? -1 : p.costs(r, item));
        all.sort((a, b) -> Double.compare(cost.get(a), cost.get(b)));
        List<Choice> out = new ArrayList<>();
        for (Run r : all) out.add(new Choice(r.way, key(r.way), p.missing(r)));
        return out;
    }

    /** A name for a way that stays the same from one game to the next. */
    public static String key(Ways.Way w) {
        if (w.recipe() != null) return w.recipe().id();
        StringBuilder s = new StringBuilder(bare(w.makers().get(0).item()));
        for (Ing i : w.in()) s.append('+').append(bare(i.item()));
        for (FluidAmount f : w.fluidIn()) s.append('+').append(f.fluid().id());
        for (Ing i : w.out()) s.append('=').append(bare(i.item()));
        if (w.fluidOut() != null) s.append('=').append(w.fluidOut().fluid().id());
        return s.toString();
    }

    /** Full ids of the machines that can do it, from the smallest up; the crafting table only if nothing else can. */
    public static List<String> machines(Ways.Way w) {
        List<String> out = new ArrayList<>();
        for (Ways.Maker m : w.makers()) if (!m.item().equals(MC + "crafting_table") || w.makers().size() == 1) out.add(m.item());
        return out;
    }

    /** Things a minute that fit on a belt with both lanes full. */
    public static double perMinute(BeltTier belt) {
        return 2.0 * belt.speed / 64 * MINUTE;
    }

    /** Things a minute that an arm moves at best: a full hand every time. */
    public static double perMinute(ArmKind arm, double speedBonus, double loadBonus) {
        return (double) MINUTE / cycle(arm, speedBonus) * Math.min(64, arm.hand(loadBonus));
    }

    private static int cycle(ArmKind arm, double speedBonus) {
        return 2 * Math.max(1, (int) Math.round(arm.cycle / 2.0 / (1 + Math.max(0, speedBonus))));
    }

    /** 0..1, what a sunplate makes over a whole day without rain, against noon. */
    public static double sun() {
        double sum = 0;
        for (int t = 0; t < 24000; t += 20) {
            // The game's own: how far the sun is round, how bright that makes the sky, and how dark in steps of a light level
            double part = (t / 24000.0 - 0.25) - Math.floor(t / 24000.0 - 0.25), bent = 0.5 - Math.cos(part * Math.PI) / 2, turn = (part * 2 + bent) / 3;
            double bright = Math.max(0, Math.min(1, Math.cos(turn * 2 * Math.PI) * 2 + 0.5));
            sum += 1 - (int) ((1 - bright) * 11) / 11.0;
        }
        return sum / 1200;
    }

    // ------------------------------------------------------------------ one plan

    private final Order order;
    private final BeltTier belt;
    private final ArmKind arm;
    /** Power it takes an arm to move one thing, and noise. */
    private final double lift, clatter, armRate;
    private final Map<String, List<Ways.Way>> candidates = new HashMap<>();
    private final Map<String, Double> value = new HashMap<>();
    private final Map<String, Run> runs = new HashMap<>();

    private Planner(Order order) {
        this.order = order;
        belt = order.belt != null ? order.belt : done("black_belts") ? BeltTier.NETHERITE : done("cut_and_polished") ? BeltTier.DIAMOND : done("iron_stride") ? BeltTier.IRON : BeltTier.STONE;
        arm = order.arm != null ? order.arm : done("steady_hands") ? ArmKind.QUICK : ArmKind.SWING;
        int cycle = cycle(arm, bonus(TechTree.ARM_SPEED)), hand = Math.min(64, arm.hand(bonus(TechTree.ARM_LOAD)));
        lift = arm.power * cycle / hand;
        clatter = arm.din / hand;
        armRate = perMinute(arm, bonus(TechTree.ARM_SPEED), bonus(TechTree.ARM_LOAD));
    }

    private boolean done(String tech) {
        return order.research == null || order.research.has(tech);
    }

    private double bonus(String key) {
        return order.research == null ? 0 : Math.max(0, order.research.bonus(key));
    }

    private static String bare(String id) {
        return id.substring(id.indexOf(':') + 1);
    }

    /** One kind of machine doing one way: what a single go takes, in full. */
    private static final class Run {
        final String key, machine;
        final Ways.Way way;
        final MachineSpec spec;
        Tuning tuning = Tuning.NONE;
        /** Ticks for one go; power and noise a tick while it lasts. */
        double ticks, power, noise;
        final Map<String, Double> in = new LinkedHashMap<>(), out = new LinkedHashMap<>();
        double cost;
        /** What the arms round it move in one go. */
        double moved;

        Run(String key, Ways.Way way, String machine, MachineSpec spec) {
            this.key = key;
            this.way = way;
            this.machine = machine;
            this.spec = spec;
        }

        /** How many more of a thing there are after a go. */
        double net(String item) {
            return out.getOrDefault(item, 0.0) - in.getOrDefault(item, 0.0);
        }
    }

    private static String techOf(String machine) {
        Recipe r = machine.startsWith(NS) ? Recipes.byId(bare(machine)) : null;
        return r == null ? null : r.tech();
    }

    private boolean known(Run r) {
        return missing(r) == null;
    }

    private String missing(Run r) {
        return !done(r.way.tech()) ? r.way.tech() : done(techOf(r.machine)) ? null : techOf(r.machine);
    }

    private Ways.Maker maker(Ways.Way w, String product) {
        List<Ways.Maker> all = new ArrayList<>();
        for (String id : machines(w)) for (Ways.Maker m : w.makers()) if (m.item().equals(id)) all.add(m);
        String want = order.machineFor.get(product);
        for (Ways.Maker m : all) if (m.item().equals(want)) return m;
        for (Ways.Maker m : all) if (order.machines.contains(m.item())) return m;
        Ways.Maker best = null;
        for (Ways.Maker m : all) {
            // A plain furnace will do until there are arc kilns; a blast furnace is for those who ask for it
            if (m.item().equals(MC + "blast_furnace") || !done(techOf(m.item()))) continue;
            if (best == null || m.ticks() < best.ticks()) best = m;
        }
        return best != null ? best : all.get(0);
    }

    private Run run(Ways.Way w, String product) {
        Ways.Maker maker = maker(w, product);
        String key = key(w) + "@" + maker.item();
        Run had = runs.get(key);
        if (had != null) return had;
        MachineSpec spec = maker.item().startsWith(NS) ? MachineSpec.byId(bare(maker.item())) : null;
        Run r = new Run(key, w, maker.item(), spec);
        Category c = spec == null ? Category.NONE : spec.category();
        r.ticks = maker.ticks();
        for (Ing i : w.in()) if (i.count() > 0) r.in.merge(i.item(), (double) i.count(), Double::sum);
        for (FluidAmount f : w.fluidIn()) r.in.merge(Ways.id(f.fluid()), (double) f.amount(), Double::sum);
        for (Ing i : w.out()) r.out.merge(i.item(), (double) i.count(), Double::sum);
        if (w.fluidOut() != null) r.out.merge(Ways.id(w.fluidOut().fluid()), (double) w.fluidOut().amount(), Double::sum);
        double burnt = 0;
        if (spec != null) {
            if (spec.plates() > 0) {
                List<Plate> own = order.plates.getOrDefault(r.machine, List.of());
                r.tuning = Tuning.of(own.subList(0, Math.min(own.size(), spec.plates())), order.masts, bonus(TechTree.PLATES));
                r.ticks /= r.tuning.speed() * (1 + bonus(TechTree.WORK_SPEED));
            }
            if (c == Category.ECHO) r.ticks /= Math.max(0.01, order.echo) * (1 + bonus(NetherBook.ECHO));
            if (r.ticks > 0) r.ticks = Math.max(1, r.ticks);
            r.power = spec.powerUse() * r.tuning.power();
            r.noise = spec.din() * r.tuning.noise() / (1 + bonus(TechTree.HUSH));
            double more = more(c, r);
            if (more > 0) r.out.replaceAll((k, n) -> n * (1 + more));
            if (c == Category.DRILL && spec.fuel()) burnt = r.ticks * r.tuning.power();
            if (c == Category.BOIL) burnt = r.ticks;
        } else if (r.machine.endsWith("furnace")) {
            // It burns twice as fast in a blast furnace
            burnt = r.ticks * (r.machine.endsWith("blast_furnace") ? 2 : 1);
        }
        switch (c) {
            case ENGINE, LAVA, TURBINE -> r.out.merge(POWER, spec.powerMake() * r.ticks, Double::sum);
            case SUN -> r.out.merge(POWER, spec.powerMake() * (1 + bonus(TechTree.SUN)) * sun() * r.ticks, Double::sum);
            case EXCHANGE -> {
                FluidAmount f = w.fluidIn().get(0);
                r.in.merge(HEAT, f.amount() * (f.fluid() == Fluid.HOT_WATER ? Exchange.FROM_HOT : Exchange.FROM_COLD), Double::sum);
                r.ticks /= Exchange.pace(WARM);
            }
            case REACTOR -> {
                boolean sings = w.note() == Ways.Note.IN_TUNE;
                r.ticks = Reactor.lasts(DRIVE, sings, w.in().get(0).item().endsWith("bright_cell"));
                r.out.merge(HEAT, Reactor.heatAt(DRIVE, WARM) * r.ticks, Double::sum);
                r.noise = Reactor.noiseAt(DRIVE, sings);
            }
            default -> {
            }
        }
        if (burnt > 0) r.in.merge(order.fuel, burnt / Math.max(1, order.fuelTicks), Double::sum);
        if (spec != null || burnt > 0) {
            r.in.forEach((i, n) -> r.moved += solid(i) ? n : 0);
            if (c != Category.DRILL) r.out.forEach((i, n) -> r.moved += solid(i) ? n : 0);
        }
        double energy = r.power * r.ticks + r.moved * lift;
        if (order.power && energy > 0) r.in.merge(POWER, energy, Double::sum);
        // An engine makes 60 a tick, and a boiler and a pump stand behind it
        r.cost = 1 + r.ticks * toil(w) + (order.power ? 0 : energy / 40);
        // A small works shouldn't start with a reactor: engines and boilers, unless somebody picks something else
        if (r.out.containsKey(POWER) && c != Category.ENGINE) r.cost += 1e6;
        runs.put(key, r);
        return r;
    }

    /** What comes on top of everything it makes, as the machines do it. */
    private double more(Category c, Run r) {
        Recipe recipe = r.way.recipe();
        return switch (c) {
            case DRILL, DEEP -> Math.min(1, bonus(TechTree.BORE_YIELD) + r.tuning.extra());
            case PUMP, SEEP -> r.tuning.extra();
            case SMELT, CRAFT, CHEM, REFINE, ECHO, TUNE -> recipe != null && Recipes.byId(recipe.id()) == recipe && Tuning.stretches(recipe) ? r.tuning.extra() : 0;
            default -> 0;
        };
    }

    /** How much more trouble it is than a machine at home: ore far out, in the Nether, or the game's own, which runs out. */
    private static double toil(Ways.Way w) {
        // A lode is near enough, as long as it lasts: nobody starts with a deep drill
        if (w.recipe() != null && w.recipe().category() == Category.DEEP) return 20;
        if (w.note() != Ways.Note.ON_TOP) return 1;
        Ways.Source s = w.in().isEmpty() ? null : Ways.source(w.in().get(0).item());
        if (s == null) return 20;
        return switch (s) {
            case FAR_GROUND -> 3;
            case NETHER_GROUND, NETHER_DEEP -> 4;
            default -> 1;
        };
    }

    private static boolean solid(String item) {
        return Ways.fluid(item) == null && !item.equals(POWER) && !item.equals(HEAT);
    }

    // ------------------------------------------------------------------ which way

    /** @param pinned only the one the order says, if it says one */
    private List<Ways.Way> candidates(String item, boolean pinned) {
        List<Ways.Way> all = candidates.computeIfAbsent(item, k -> {
            List<Ways.Way> out = new ArrayList<>(k.equals(POWER) ? POWERS : k.equals(HEAT) ? HEATS : Ways.making(k));
            if (order.more != null && solid(k)) {
                List<Ways.Way> more = order.more.apply(k);
                if (more != null) out.addAll(more);
            }
            Set<String> seen = new HashSet<>();
            out.removeIf(w -> w.makers().isEmpty() || !seen.add(key(w)));
            return out;
        });
        String pin = pinned ? order.ways.get(item) : null;
        if (pin != null) for (Ways.Way w : all) if (key(w).equals(pin)) return List.of(w);
        return all;
    }

    private double costs(Run r, String item) {
        double sum = r.cost;
        for (Map.Entry<String, Double> i : r.in.entrySet()) sum += i.getValue() * value.getOrDefault(i.getKey(), Double.POSITIVE_INFINITY);
        return sum / Math.max(1e-9, r.out.getOrDefault(item, 0.0)) + (known(r) ? 0 : UNKNOWN);
    }

    private static double bring(String item) {
        return solid(item) ? BRING : BRING_FLUID;
    }

    /** What everything costs that may have to do with these things, each made the cheapest way. */
    private void value(Collection<String> wanted) {
        Map<String, List<Run>> to = new LinkedHashMap<>();
        Deque<String> open = new ArrayDeque<>(wanted);
        while (!open.isEmpty()) {
            String item = open.poll();
            if (to.containsKey(item)) continue;
            List<Run> all = new ArrayList<>();
            to.put(item, all);
            if (order.given.contains(item) || to.size() > MOST_THINGS) continue;
            for (Ways.Way w : candidates(item, true)) {
                Run r = run(w, item);
                all.add(r);
                open.addAll(r.in.keySet());
            }
        }
        value.clear();
        to.forEach((item, all) -> value.put(item, all.isEmpty() ? order.given.contains(item) ? 1 : bring(item) : Double.POSITIVE_INFINITY));
        settle(to);
        // What only comes out of itself has to be brought, such as a template that takes one to copy
        for (String item : to.keySet()) {
            if (!value.get(item).isInfinite() || !itself(item, item, to, new HashSet<>())) continue;
            stuck.add(item);
            value.put(item, bring(item));
            settle(to);
        }
    }

    private final Set<String> stuck = new HashSet<>();

    /** Whether one of the ways to it takes, somewhere down the line, the thing itself. */
    private boolean itself(String item, String from, Map<String, List<Run>> to, Set<String> seen) {
        for (Run r : to.getOrDefault(from, List.of())) {
            for (String i : r.in.keySet()) {
                if (i.equals(item)) return true;
                if (value.getOrDefault(i, 0.0).isInfinite() && seen.add(i) && itself(item, i, to, seen)) return true;
            }
        }
        return false;
    }

    private void settle(Map<String, List<Run>> to) {
        for (int round = 0; round < 200; round++) {
            boolean same = true;
            for (Map.Entry<String, List<Run>> e : to.entrySet()) {
                double best = value.get(e.getKey());
                for (Run r : e.getValue()) best = Math.min(best, costs(r, e.getKey()));
                if (best < value.get(e.getKey()) * (1 - 1e-12)) {
                    value.put(e.getKey(), best);
                    same = false;
                }
            }
            if (same) return;
        }
    }

    /** The way a thing is made, or null if it is brought. */
    private Run pick(String item) {
        if (order.given.contains(item)) return null;
        Run best = null;
        double least = Double.POSITIVE_INFINITY;
        for (Ways.Way w : candidates(item, true)) {
            Run r = run(w, item);
            double c = costs(r, item);
            if (c < least) {
                least = c;
                best = r;
            }
        }
        return !stuck.contains(item) || order.ways.containsKey(item) ? best : null;
    }

    // ------------------------------------------------------------------ how often

    /** Columns: runs first, then things that are brought. */
    private final Map<String, Run> used = new LinkedHashMap<>();
    private final Map<String, Integer> rows = new LinkedHashMap<>();
    private final Set<String> brought = new LinkedHashSet<>();
    private final Map<String, Double> times = new LinkedHashMap<>(), price = new HashMap<>(), bought = new HashMap<>();

    private void want(Collection<String> first) {
        Deque<String> open = new ArrayDeque<>(first);
        while (!open.isEmpty()) {
            String item = open.poll();
            if (rows.containsKey(item)) continue;
            rows.put(item, rows.size());
            Run r = pick(item);
            if (r == null) brought.add(item);
            else take(r, open);
        }
    }

    private void take(Run r, Deque<String> open) {
        if (used.putIfAbsent(r.key, r) == null) open.addAll(r.in.keySet());
    }

    private boolean solve(Map<String, Double> wants, boolean anything) {
        // What comes along gets a row too, so that it can be seen piling up
        for (Run r : used.values()) for (String o : r.out.keySet()) rows.putIfAbsent(o, rows.size());
        if (anything) brought.addAll(rows.keySet());
        List<Run> cols = new ArrayList<>(used.values());
        List<String> bring = new ArrayList<>(brought);
        double[][] a = new double[rows.size()][cols.size() + bring.size()];
        double[] b = new double[rows.size()], cost = new double[cols.size() + bring.size()], waste = order.useUp ? new double[rows.size()] : null;
        for (int j = 0; j < cols.size(); j++) {
            Run r = cols.get(j);
            cost[j] = r.cost;
            r.in.forEach((i, n) -> a[rows.get(i)][index(cols, r)] -= n);
            r.out.forEach((i, n) -> a[rows.get(i)][index(cols, r)] += n);
        }
        for (int j = 0; j < bring.size(); j++) {
            String item = bring.get(j);
            a[rows.get(item)][cols.size() + j] = 1;
            cost[cols.size() + j] = anything && pick(item) != null ? wants.containsKey(item) ? 1000 * UNKNOWN : UNKNOWN : order.given.contains(item) ? 1 : bring(item);
        }
        wants.forEach((i, n) -> b[rows.get(i)] = n);
        if (waste != null) for (Map.Entry<String, Integer> e : rows.entrySet()) waste[e.getValue()] = e.getKey().equals(POWER) || e.getKey().equals(HEAT) ? 0 : solid(e.getKey()) ? 2000 : 40;
        Simplex.Answer x = Simplex.solve(a, b, cost, waste);
        if (x == null) return false;
        times.clear();
        bought.clear();
        price.clear();
        double most = 0;
        for (int j = 0; j < cols.size(); j++) most = Math.max(most, x.x()[j]);
        for (int j = 0; j < cols.size(); j++) if (x.x()[j] > most * 1e-10) times.put(cols.get(j).key, x.x()[j]);
        for (int j = 0; j < bring.size(); j++) if (x.x()[cols.size() + j] > 1e-9) bought.put(bring.get(j), x.x()[cols.size() + j]);
        rows.forEach((i, at) -> price.put(i, x.price()[at]));
        return true;
    }

    private final Map<Run, Integer> at = new HashMap<>();

    private int index(List<Run> cols, Run r) {
        if (at.size() != cols.size()) {
            at.clear();
            for (int j = 0; j < cols.size(); j++) at.put(cols.get(j), j);
        }
        return at.get(r);
    }

    /** What there is too much of, with the amount. */
    private Map<String, Double> over(Map<String, Double> wants) {
        Map<String, Double> sum = new LinkedHashMap<>(), big = new HashMap<>();
        times.forEach((key, n) -> {
            Run r = used.get(key);
            r.out.forEach((i, k) -> {
                sum.merge(i, k * n, Double::sum);
                big.merge(i, k * n, Double::sum);
            });
            r.in.forEach((i, k) -> sum.merge(i, -k * n, Double::sum));
        });
        bought.forEach((i, n) -> sum.merge(i, n, Double::sum));
        wants.forEach((i, n) -> sum.merge(i, -n, Double::sum));
        sum.entrySet().removeIf(e -> e.getValue() <= 1e-7 * (1e-3 + big.getOrDefault(e.getKey(), 0.0)));
        return sum;
    }

    /** Known ways that turn something into what is needed here, in up to three goes. */
    private boolean uses(String item, int deep, Set<String> needed, Set<String> seen, List<Run> out) {
        boolean any = false;
        for (Ways.Way w : Ways.using(item)) {
            if (w.makers().size() == 1 && w.makers().get(0).ticks() <= 0 || w.recipe() == null && w.note() == Ways.Note.NONE) continue;
            if (w.in().stream().noneMatch(i -> i.count() > 0 && i.item().equals(item)) && w.fluidIn().stream().noneMatch(f -> Ways.id(f.fluid()).equals(item))) continue;
            Run r = run(w, item);
            if (!known(r)) continue;
            boolean good = false;
            for (String o : r.out.keySet()) {
                if (order.ways.containsKey(o) || order.given.contains(o)) continue;
                if (needed.contains(o)) good = true;
                else if (deep > 1 && Ways.fluid(o) != null && seen.add(o) && uses(o, deep - 1, needed, seen, out)) good = true;
            }
            if (good && !out.contains(r)) out.add(r);
            any |= good;
        }
        return any;
    }

    private Plan plan() {
        Map<String, Double> wants = new LinkedHashMap<>();
        order.wants.forEach((i, n) -> {
            if (n > 0) wants.put(i, i.equals(POWER) ? n * MINUTE : n);
        });
        value(wants.keySet());
        want(wants.keySet());
        if (!solve(wants, false)) {
            // Some circle that never gives more than it takes
            if (!solve(wants, true)) throw new IllegalStateException("no plan for " + order.wants);
        }
        boolean helped = !brought.containsAll(rows.keySet());
        for (int round = 0; helped && round < 6; round++) {
            Set<String> needed = new HashSet<>();
            times.keySet().forEach(k -> needed.addAll(used.get(k).in.keySet()));
            needed.addAll(wants.keySet());
            Map<String, Double> over = over(wants);
            needed.removeAll(over.keySet());
            List<Run> more = new ArrayList<>();
            for (String o : over.keySet()) uses(o, 3, needed, new HashSet<>(Set.of(o)), more);
            more.removeIf(r -> used.containsKey(r.key));
            if (more.isEmpty()) break;
            Set<String> in = new LinkedHashSet<>();
            more.forEach(r -> in.addAll(r.in.keySet()));
            in.removeAll(value.keySet());
            if (!in.isEmpty()) {
                // What the new ones take has to have its price first
                in.addAll(wants.keySet());
                in.addAll(rows.keySet());
                value(in);
            }
            Deque<String> open = new ArrayDeque<>();
            for (Run r : more) take(r, open);
            want(open);
            if (!solve(wants, false)) throw new IllegalStateException("no plan any more for " + order.wants);
        }
        return new Writer(wants).write();
    }

    // ------------------------------------------------------------------ writing it down

    private final class Writer {
        private final Map<String, Double> wants;
        private final Map<String, Plan.Step> steps = new LinkedHashMap<>();
        /** Runs in the order they are needed: from the ground up. */
        private final Set<String> order = new LinkedHashSet<>();
        private final Map<String, List<Run>> makers = new HashMap<>();
        private final Map<String, Double> total = new HashMap<>();
        private int nodes;

        Writer(Map<String, Double> wants) {
            this.wants = wants;
            times.forEach((key, n) -> {
                Run r = used.get(key);
                r.out.forEach((i, k) -> {
                    makers.computeIfAbsent(i, x -> new ArrayList<>()).add(r);
                    total.merge(i, n * k, Double::sum);
                });
            });
            bought.forEach((i, n) -> total.merge(i, n, Double::sum));
        }

        private double belts(String item, double n) {
            return solid(item) ? n / perMinute(belt) : 0;
        }

        private Plan.Flow flow(String item, double n) {
            return new Plan.Flow(item, item.equals(POWER) ? n / MINUTE : n, belts(item, n));
        }

        private List<Plan.Flow> flows(Map<String, Double> of, double times) {
            List<Plan.Flow> out = new ArrayList<>();
            of.forEach((i, n) -> out.add(flow(i, n * times)));
            return out;
        }

        /** What part of a go is done for one of the things that come out of it. */
        private double part(Run r, String item) {
            double sum = 0;
            for (Map.Entry<String, Double> o : r.out.entrySet()) sum += o.getValue() * price.getOrDefault(o.getKey(), 0.0);
            return sum <= 0 ? item.equals(r.out.keySet().iterator().next()) ? 1 : 0 : r.out.get(item) * price.getOrDefault(item, 0.0) / sum;
        }

        private void visit(String item, Set<String> seen) {
            if (!seen.add(item)) return;
            List<Run> by = new ArrayList<>(makers.getOrDefault(item, List.of()));
            by.sort((a, b) -> Double.compare(times.get(b.key) * b.out.get(item), times.get(a.key) * a.out.get(item)));
            for (Run r : by) {
                for (String i : r.in.keySet()) visit(i, seen);
                order.add(r.key);
            }
        }

        private Plan.Step step(Run r) {
            double n = times.get(r.key), count = n * r.ticks / MINUTE;
            String product = null;
            double best = -1;
            for (String o : r.out.keySet()) {
                double p = part(r, o);
                if (p > best + 1e-9) {
                    best = p;
                    product = o;
                }
            }
            int arms = 0;
            if (r.moved > 0 && r.ticks > 0) {
                double each = MINUTE / r.ticks / armRate;
                for (Map.Entry<String, Double> i : r.in.entrySet()) if (solid(i.getKey())) arms += (int) Math.ceil(i.getValue() * each - 1e-9);
                if (r.spec == null || r.spec.category() != Category.DRILL) {
                    for (Map.Entry<String, Double> o : r.out.entrySet()) if (solid(o.getKey())) arms += (int) Math.ceil(o.getValue() * each - 1e-9);
                }
            }
            double made = r.out.getOrDefault(POWER, 0.0) * n / MINUTE;
            return new Plan.Step(product, r.way, r.machine, r.spec, r.tuning, count, n, flows(r.in, n), flows(r.out, n), made > 0 ? -made : r.power * count, r.noise * count,
                    arms, missing(r));
        }

        private List<Plan.Node> nodes(String item, double amount, Map<String, Plan.Step> path) {
            List<Plan.Node> out = new ArrayList<>();
            double all = total.getOrDefault(item, 0.0);
            if (all <= 0) return out;
            double shown = item.equals(POWER) ? 1.0 / MINUTE : 1;
            Double buy = bought.get(item);
            for (Run r : makers.getOrDefault(item, List.of())) {
                double made = times.get(r.key) * r.out.get(item), mine = amount * made / all, part = part(r, item);
                Plan.Step step = steps.get(r.key);
                nodes++;
                if (part < 1e-9 || path.containsKey(r.key) || nodes > MOST_NODES) {
                    out.add(new Plan.Node(item, mine * shown, step, 0, part < 1e-9 ? Plan.Kind.BESIDE : Plan.Kind.LOOP, List.of()));
                    continue;
                }
                double share = mine / made * part;
                path.put(r.key, step);
                List<Plan.Node> in = new ArrayList<>();
                r.in.forEach((i, n) -> in.addAll(nodes(i, n * times.get(r.key) * share, path)));
                path.remove(r.key);
                out.add(new Plan.Node(item, mine * shown, step, step.count() * share, Plan.Kind.MADE, List.copyOf(in)));
            }
            if (buy != null) {
                nodes++;
                out.add(new Plan.Node(item, amount * buy / all * shown, null, 0, Plan.Kind.RAW, List.of()));
            }
            return out;
        }

        private void learn(String tech, Set<Tech> into) {
            Tech t = TechTree.byId(tech);
            if (t == null || done(tech) || into.contains(t)) return;
            for (String need : t.needs()) learn(need, into);
            into.add(t);
        }

        Plan write() {
            Set<String> seen = new HashSet<>();
            for (String w : wants.keySet()) visit(w, seen);
            // Anything that runs only to get rid of something
            order.addAll(times.keySet());
            for (String key : order) steps.put(key, step(used.get(key)));
            List<Plan.Node> trees = new ArrayList<>();
            wants.forEach((i, n) -> trees.addAll(nodes(i, n, new HashMap<>())));

            List<Plan.Flow> raw = new ArrayList<>(), flows = new ArrayList<>();
            bought.forEach((i, n) -> raw.add(flow(i, n)));
            Map<String, Double> goes = new LinkedHashMap<>(wants);
            for (String key : order) used.get(key).in.forEach((i, n) -> goes.merge(i, n * times.get(key), Double::sum));
            goes.forEach((i, n) -> {
                if (!i.equals(POWER) && !i.equals(HEAT)) flows.add(flow(i, n));
            });
            List<Plan.Surplus> surplus = new ArrayList<>();
            Map<String, Double> over = over(wants);
            over.forEach((i, n) -> {
                boolean burns = true;
                for (Run r : makers.getOrDefault(i, List.of())) burns &= r.spec == MachineSpec.STILL && !over.keySet().containsAll(r.out.keySet());
                surplus.add(new Plan.Surplus(i, i.equals(POWER) ? n / MINUTE : n, burns));
            });

            Set<Tech> missing = new LinkedHashSet<>();
            Map<String, Integer> machines = new LinkedHashMap<>();
            int arms = 0;
            double power = 0, armPower = 0, most = 0, made = 0, noise = 0;
            for (String key : order) {
                Run r = used.get(key);
                Plan.Step s = steps.get(key);
                learn(r.way.tech(), missing);
                learn(techOf(r.machine), missing);
                machines.merge(r.machine, s.whole(), Integer::sum);
                arms += s.arms() * s.whole();
                if (s.power() < 0) made -= s.power();
                else power += s.power();
                most += s.whole() * r.power;
                armPower += r.moved * times.get(key) * lift / MINUTE;
                noise += s.noise() + r.moved * times.get(key) * clatter / MINUTE;
            }
            most += arms * arm.power;
            return new Plan(List.copyOf(steps.values()), List.copyOf(trees), List.copyOf(raw), List.copyOf(surplus), List.copyOf(missing), List.copyOf(flows),
                    new Plan.Totals(machines, arms, power, armPower, most, made, noise), belt, arm);
        }
    }
}
