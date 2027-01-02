package io.github.pirut.clamorworks.core;

import io.github.pirut.clamorworks.core.plate.Plate;
import io.github.pirut.clamorworks.core.works.Order;
import io.github.pirut.clamorworks.core.works.Plan;
import io.github.pirut.clamorworks.core.works.Planner;
import io.github.pirut.clamorworks.logistics.ArmKind;
import io.github.pirut.clamorworks.logistics.BeltTier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** The production planner: what goes in and comes out adds up, loops close, and the machines it names really make what it says. */
final class WorksChecks {
    private static String full(String id) {
        return id.indexOf(':') >= 0 || id.equals(Planner.POWER) ? id : "clamorworks:" + id;
    }

    private static Order order(String item, double n) {
        return new Order(full(item), n);
    }

    /** Everything that is made, brought, used, wanted and left over has to come to nothing. */
    private static void balance(Order o, Plan p, String what) {
        Map<String, Double> sum = new HashMap<>(), big = new HashMap<>();
        for (Plan.Step s : p.steps()) {
            for (Plan.Flow f : s.in()) sum.merge(f.item(), -f.perMinute(), Double::sum);
            for (Plan.Flow f : s.out()) sum.merge(f.item(), f.perMinute(), Double::sum);
            for (Plan.Flow f : s.out()) big.merge(f.item(), f.perMinute(), Double::sum);
            Check.that(s.count() > 0 && s.runs() > 0 || s.way().makers().get(0).ticks() == 0, what + ": " + s.product() + " without work");
            Check.that(s.whole() >= s.count() - 1e-5, what + ": too few machines for " + s.product());
        }
        for (Plan.Flow f : p.raw()) sum.merge(f.item(), f.perMinute(), Double::sum);
        for (Plan.Surplus f : p.surplus()) sum.merge(f.item(), -f.perMinute(), Double::sum);
        o.wants.forEach((i, n) -> sum.merge(i, -n, Double::sum));
        sum.forEach((i, n) -> Check.near(0, n, 1e-5 * (1 + big.getOrDefault(i, 0.0)), what + ": " + i + " doesn't add up"));
    }

    static void sums() {
        int made = 0;
        for (String item : new TreeSet<>(Ways.known())) {
            if (Ways.making(item).isEmpty()) continue;
            for (int mode = 0; mode < 3; mode++) {
                Order o = new Order(item, 12);
                o.useUp = mode == 1;
                o.power = mode == 2;
                Plan p = Planner.plan(o);
                String what = item + " (" + mode + ")";
                balance(o, p, what);
                Check.that(p.missing().isEmpty(), what + " lacks research though all is known");
                if (!p.empty()) made++;
                for (Plan.Flow f : p.raw()) {
                    Check.that(Ways.making(f.item()).isEmpty() || f.item().equals(item) || Ways.source(f.item()) != null || loops(f.item()), what + " asks for " + f.item() + ", which can be made");
                }
                double spare = p.surplus().stream().filter(f -> f.item().equals(Planner.POWER)).mapToDouble(Plan.Surplus::perMinute).sum();
                if (mode == 2) Check.near(p.totals().power() + p.totals().armPower() + spare, p.totals().made(), 1e-6 * (1 + p.totals().made()), what + ": its own power");
                tree(p, what, mode == 1);
            }
        }
        Check.that(made > 300, "only " + made + " plans had any work in them");

        // Each way of everything can be picked, and is then taken
        for (String item : new TreeSet<>(Ways.known())) {
            List<Planner.Choice> all = Planner.choices(item, new Order());
            Check.equal(Ways.making(item).size(), all.size(), "ways to " + item);
            if (all.size() < 2) continue;
            for (Planner.Choice c : all) {
                Order o = new Order(item, 5);
                o.ways.put(item, c.key());
                Plan p = Planner.plan(o);
                balance(o, p, item + " by " + c.key());
                if (loops(item) || c.way().makers().get(0).ticks() == 0) continue;
                Check.that(p.steps().stream().anyMatch(s -> Planner.key(s.way()).equals(c.key())), item + " isn't made by " + c.key() + ", as it was told");
                Check.equal(c.key(), Planner.choices(item, o).get(0).key(), "the picked way first");
            }
        }
    }

    /** Filled and emptied drums, and cells that only come out of a reactor. */
    private static boolean loops(String item) {
        return item.startsWith("clamorworks:drum_");
    }

    /** What each part of the tree takes comes to what the list says. */
    private static void tree(Plan p, String what, boolean usingUp) {
        Map<Plan.Step, Double> sum = new HashMap<>();
        boolean[] round = {false};
        for (Plan.Node n : p.trees()) count(n, sum, round);
        if (round[0]) return;
        for (Plan.Step s : p.steps()) {
            double mine = sum.getOrDefault(s, 0.0);
            // Work that is only done to use up what is left isn't for anything in the tree
            if (usingUp) Check.that(mine <= s.count() * 1.00001 + 1e-5, what + ": more in the tree than there is of " + s.product());
            else Check.near(s.count(), mine, 1e-5 * (1 + s.count()), what + ": the tree's share of " + s.product());
        }
    }

    private static void count(Plan.Node n, Map<Plan.Step, Double> sum, boolean[] round) {
        if (n.kind() == Plan.Kind.LOOP) round[0] = true;
        if (n.step() != null && n.kind() == Plan.Kind.MADE) sum.merge(n.step(), n.count(), Double::sum);
        for (Plan.Node i : n.in()) count(i, sum, round);
    }

    /** By hand, on paper. */
    static void paper() {
        Research r = new Research();
        Order o = order("cog", 60);
        o.research = r;
        Plan p = Planner.plan(o);
        // 4 cogs in 40 / 0.5 ticks are 60 a minute and machine; 45 iron and 15 coal
        Plan.Step cog = p.step("clamorworks:cog");
        Check.equal("clamorworks:stone_fabricator", cog.machine(), "a stone fabricator at the start");
        Check.near(1, cog.count(), 1e-9, "one stone fabricator makes 60 cogs a minute");
        Check.near(5, cog.power(), 1e-9, "its power");
        Plan.Step iron = p.step("minecraft:iron_ingot");
        Check.equal("minecraft:furnace", iron.machine(), "plain furnaces");
        Check.near(45 * 200 / 1200.0, iron.count(), 1e-9, "furnaces for 45 iron");
        Plan.Step drill = p.step("minecraft:raw_iron");
        Check.near(45 * 140 / 1200.0, drill.count(), 1e-9, "burner drills for 45 raw iron");
        // Coal: 15 in the cogs, an eighth for each ingot, 140 ticks of 1600 for each thing dug, itself included
        double coal = 15 + 45 / 8.0;
        coal = (coal + 45 * 140 / 1600.0) / (1 - 140 / 1600.0);
        Check.near(coal * 140 / 1200, p.step("minecraft:coal").count(), 1e-9, "coal for everything, and for digging it");
        Check.that(p.missing().isEmpty() && p.raw().isEmpty() && p.surplus().isEmpty(), "cogs need nothing else");
        Check.equal(BeltTier.STONE, p.belt(), "stone belts at the start");
        Check.near(60 / 600.0, p.flows().stream().filter(f -> f.item().equals("clamorworks:cog")).findFirst().orElseThrow().belts(), 1e-9, "a tenth of a stone belt");
        // Arms: 45 iron, 15 coal, 60 cogs, 50 each at best
        Check.equal(ArmKind.SWING, p.arm(), "swing arms");
        Check.equal(1 + 1 + 2, cog.arms(), "arms round the fabricator");

        // Research that is missing, with what comes before it
        o = order("motor", 10);
        o.research = r;
        p = Planner.plan(o);
        List<String> names = p.missing().stream().map(Tech::id).toList();
        Check.that(names.contains("turning_force") && names.contains("carbon_bath"), "what motors need: " + names);
        for (int i = 0; i < names.size(); i++) for (String need : TechTree.byId(names.get(i)).needs()) Check.that(names.indexOf(need) < i, need + " comes before " + names.get(i));
        Check.equal("turning_force", p.step("clamorworks:motor").missing(), "the motor's own research");

        // Plates and research: as MachineBlockEntity.tune has it
        r = new Research();
        for (Tech t : TechTree.all()) if (!TechTree.endless(t.id())) r.done.add(t.id());
        o = order("cog", 600);
        o.research = r;
        o.machines.add("clamorworks:iron_fabricator");
        o.plates.put("clamorworks:iron_fabricator", List.of(Plate.IRON_SWIFT, Plate.IRON_PLENTY, Plate.DIAMOND_SWIFT));
        p = Planner.plan(o);
        cog = p.step("clamorworks:cog");
        double finer = 1 + r.bonus(TechTree.PLATES), speed = (1 + 0.35 * finer - 0.14) * (1 + r.bonus(TechTree.WORK_SPEED)), extra = 0.08 * finer;
        Check.near(600 / (4 * (1 + extra)) * 40 / speed / 1200, cog.count(), 1e-6, "two plates in an iron fabricator, the third has no room");
        Check.near(cog.count() * 10 * (1 + 0.55 + 0.42), cog.power(), 1e-6, "and their power");
        Check.near(600 / (4 * (1 + extra)) * 3, cog.in().get(0).perMinute(), 1e-6, "a little less iron");
        Check.equal(BeltTier.values()[BeltTier.values().length - 1], p.belt(), "the best belt there is");

        // What somebody has already
        o = order("motor", 10);
        o.given.add("clamorworks:steel_ingot");
        p = Planner.plan(o);
        Check.that(p.rawOf("clamorworks:steel_ingot") > 0 && p.step("clamorworks:steel_ingot") == null && p.step("clamorworks:steel_blend") == null, "steel that is there isn't made");

        // The game's own recipes
        o = order("minecraft:piston", 6);
        Check.that(Planner.plan(o).empty(), "without the game nobody knows pistons");
        Recipe piston = new Recipe("minecraft:piston", Category.CRAFT, List.of(new Ing("minecraft:oak_planks", 3), new Ing("minecraft:cobblestone", 4), new Ing("minecraft:iron_ingot", 1),
                new Ing("minecraft:redstone", 1)), List.of(), List.of(new Ing("minecraft:piston", 1)), null, 60, null);
        Order more = o;
        more.more = id -> id.equals("minecraft:piston") ? List.of(new Ways.Way(Ways.table(piston), piston.in(), List.of(), piston.out(), null, null, piston, Ways.Note.NONE)) : List.of();
        p = Planner.plan(o);
        Check.near(18, p.rawOf("minecraft:oak_planks"), 1e-9, "planks for six pistons");
        Check.that(p.step("minecraft:piston").machine().endsWith("_fabricator"), "a fabricator makes them");
    }

    static void circles() {
        // Turbines: nine tenths of the water comes back hot, and that is used first
        Order o = order(Planner.POWER, 3600);
        o.ways.put(Planner.POWER, Planner.choices(Planner.POWER, o).stream().filter(c -> c.way().makers().get(0).item().endsWith("turbine")).findFirst().orElseThrow().key());
        Plan p = Planner.plan(o);
        balance(o, p, "turbines");
        Plan.Step turbine = p.steps().stream().filter(s -> s.spec() == MachineSpec.TURBINE).findFirst().orElseThrow();
        Check.near(10, turbine.count(), 1e-9, "ten turbines");
        double cold = 0, hot = 0, cells = 0, raw = 0;
        for (Plan.Step s : p.steps()) {
            for (Plan.Flow f : s.in()) {
                if (s.spec() == MachineSpec.HEAT_EXCHANGER && f.item().equals("fluid:water")) cold += f.perMinute();
                if (s.spec() == MachineSpec.HEAT_EXCHANGER && f.item().equals("fluid:hot_water")) hot += f.perMinute();
                if (s.spec() == MachineSpec.EMBER_REACTOR && f.item().endsWith("cell")) cells += f.perMinute();
            }
            if (s.product().equals("clamorworks:raw_ember")) raw += s.out().get(0).perMinute();
        }
        Check.near(120000 * 0.9, hot, 1e-3, "hot water goes round");
        Check.near(120000 * 0.1, cold, 1e-3, "and a tenth is topped up");
        // A cell takes 1.5 grains, and its ash gives two thirds of a grain back: the rest is dug, five raw ones for three
        Check.near((1.5 - 2 / 3.0) * cells * 5 / 3, raw, 1e-6 * raw, "ember that has to be dug for " + cells + " cells");
        Check.that(p.surplus().stream().anyMatch(s -> s.item().equals("clamorworks:bright_ember")), "bright ember is left over");

        // Its own power: a little more of everything
        o.power = true;
        Plan own = Planner.plan(o);
        balance(o, own, "turbines that feed the works");
        Check.near(3600 + own.totals().power() + own.totals().armPower(), own.totals().made(), 1e-4, "power for outside and for itself");

        // Steam for a still, whose tar makes coal for the boiler: nobody runs out
        o = order("fluid:vapor", 3000);
        o.useUp = true;
        p = Planner.plan(o);
        balance(o, p, "vapor");
        Check.that(p.surplus().stream().noneMatch(s -> s.item().equals("clamorworks:tar")) || p.steps().stream().anyMatch(s -> Planner.key(s.way()).equals("coke")), "tar has a use: " + p.surplus());

        // One cut and nothing for its tar: that is said, and that the still burns it
        o = order("fluid:vapor", 400);
        o.ways.put("fluid:vapor", "plain_cut");
        o.given.add("minecraft:coal");
        p = Planner.plan(o);
        Check.near(20, p.surplus().get(0).perMinute(), 1e-6, "tar that piles up");
        Check.that(p.surplus().get(0).burns(), "a still doesn't stand still for it");
        // Two cuts that share the work
        o = order("resin", 60);
        o.ways.put("clamorworks:tar", "long_soak");
        o.ways.put("fluid:vapor", "steam_cut");
        p = Planner.plan(o);
        Check.that(p.surplus().isEmpty(), "two cuts come out even: " + p.surplus());
        double a = 0, b = 0;
        for (Plan.Step s : p.steps()) {
            if (Planner.key(s.way()).equals("long_soak")) a = s.runs();
            if (Planner.key(s.way()).equals("steam_cut")) b = s.runs();
        }
        Check.near(30, 5 * a + b, 1e-6, "tar from both");
        Check.near(1200, 12 * a + 75 * b, 1e-4, "vapor from both");
        // Cracking: from heavy to vapor in two steps
        o = order("fluid:vapor", 580);
        o.ways.put("fluid:vapor", "light_break");
        o.ways.put("fluid:light", "heavy_break");
        p = Planner.plan(o);
        balance(o, p, "cracking");
        Check.near(10, p.steps().stream().filter(s -> Planner.key(s.way()).equals("light_break")).findFirst().orElseThrow().runs(), 1e-6, "light into vapor");
        Check.near(10, p.steps().stream().filter(s -> Planner.key(s.way()).equals("heavy_break")).findFirst().orElseThrow().runs(), 1e-6, "heavy into light");
    }

    // ------------------------------------------------------------------ built and run

    /**
     * One machine as RecipeWork, SmeltWork, DrillWork, PumpWork and BoilWork run it: a speed a tick towards a whole go, at the start of which everything has to be there,
     * and no more in stock than a few goes.
     */
    private static final class Machine {
        final Plan.Step step;
        final Map<String, Double> in = new LinkedHashMap<>(), out = new LinkedHashMap<>();
        final double ticks;
        double progress;
        long goes;

        Machine(Plan.Step s) {
            step = s;
            for (Plan.Flow f : s.in()) in.put(f.item(), f.perMinute() / s.runs());
            for (Plan.Flow f : s.out()) out.put(f.item(), f.perMinute() / s.runs());
            ticks = s.count() * 1200 / s.runs();
        }

        void tick(Map<String, Double> stock, Map<String, Double> room) {
            for (Map.Entry<String, Double> i : in.entrySet()) if (stock.getOrDefault(i.getKey(), 0.0) < i.getValue()) return;
            boolean full = true;
            for (String o : out.keySet()) full &= stock.getOrDefault(o, 0.0) >= room.getOrDefault(o, 0.0);
            if (full) return;
            progress += 1;
            if (progress < ticks) return;
            progress -= ticks;
            goes++;
            in.forEach((i, n) -> stock.merge(i, -n, Double::sum));
            out.forEach((o, n) -> stock.merge(o, n, Double::sum));
        }
    }

    /** Builds what a plan says, runs it for an hour, and counts what comes in the last third: until then the stores fill, which takes work too. */
    private static void build(Order o, String what) {
        Plan p = Planner.plan(o);
        balance(o, p, what);
        List<Machine> all = new ArrayList<>();
        Map<String, Double> stock = new HashMap<>(), room = new HashMap<>();
        for (Plan.Step s : p.steps()) {
            for (int i = 0; i < s.whole(); i++) all.add(new Machine(s));
            Machine m = new Machine(s);
            // A store between machines that lasts a good while either way
            m.out.forEach((i, n) -> room.merge(i, 20 * n * s.whole(), Double::sum));
            m.in.forEach((i, n) -> room.merge(i, 20 * n * s.whole(), Double::sum));
        }
        // Primed, as somebody starts a works: otherwise a loop never begins
        room.forEach((i, n) -> stock.put(i, n / 2));
        String target = o.wants.keySet().iterator().next();
        double got = 0, brought = 0, want = o.wants.get(target);
        for (int t = 0; t < 72_000; t++) {
            // Whoever brings things brings enough
            for (Plan.Flow f : p.raw()) if (stock.getOrDefault(f.item(), 0.0) < room.getOrDefault(f.item(), 0.0)) stock.merge(f.item(), f.perMinute() / 800, Double::sum);
            // Whoever is first this tick is last in another
            for (int i = 0; i < all.size(); i++) all.get((i + t) % all.size()).tick(stock, room);
            double take = Math.min(stock.getOrDefault(target, 0.0), want / 1200);
            stock.merge(target, -take, Double::sum);
            if (t >= 48_000) got += take;
        }
        Check.near(want * 20, got, want * 20 * 0.01, what + " in twenty minutes, built as planned");
        stock.forEach((i, n) -> Check.that(n > -1e-6, what + ": " + i + " ran below nothing"));
    }

    static void built() {
        for (String s : new String[] {"motor 20", "star_card 15", "volt_card 12", "frame 9", "fluid:vapor 900", "sulfur 40", "iron_belt 60", "ember_cell 4", "echo_card 6", "logic_core 10", "diamond_clip 9"}) {
            String[] x = s.split(" ");
            Order o = order(x[0], Double.parseDouble(x[1]));
            build(o, s);
            if (!Set.of("motor", "star_card", "fluid:vapor").contains(x[0])) continue;
            o.useUp = true;
            o.plates.put("clamorworks:mixer", List.of(Plate.IRON_SWIFT, Plate.IRON_PLENTY));
            o.plates.put("clamorworks:still", List.of(Plate.IRON_PLENTY, Plate.IRON_PLENTY, Plate.IRON_PLENTY));
            build(o, s + " with plates");
        }
        // With what is known after the third card, and with its own engines
        Research r = new Research();
        for (Tech t : TechTree.all()) if (t.cards().keySet().stream().allMatch(c -> c.contains("brass") || c.contains("verdigris") || c.contains("iron"))) r.done.add(t.id());
        Order o = order("iron_card", 20);
        o.research = r;
        o.power = true;
        Plan p = Planner.plan(o);
        Check.that(p.missing().isEmpty(), "iron cards are known: " + p.missing());
        Check.that(p.steps().stream().anyMatch(s -> s.spec() == MachineSpec.STEAM_ENGINE), "steam engines, as nobody asked for anything else");
        build(o, "iron cards with their own power");
    }

    /** Belts and arms against their own rules: {@link BeltChecks} measures the same on a belt that runs. */
    static void carriers() {
        Check.near(600, Planner.perMinute(BeltTier.STONE), 1e-9, "stone belt");
        Check.near(1200, Planner.perMinute(BeltTier.IRON), 1e-9, "iron belt");
        Check.near(2400, Planner.perMinute(BeltTier.DIAMOND), 1e-9, "diamond belt");
        Check.near(4800, Planner.perMinute(BeltTier.NETHERITE), 1e-9, "netherite belt");
        Check.near(50, Planner.perMinute(ArmKind.SWING, 0, 0), 1e-9, "a swing arm");
        Check.near(100, Planner.perMinute(ArmKind.SWING, 1, 0), 1e-9, "twice as fast");
        Check.near(900, Planner.perMinute(ArmKind.BULK, 0, 0), 1e-9, "a bulk arm");
        Check.that(Planner.sun() > 0.4 && Planner.sun() < 0.65, "sun over a day: " + Planner.sun());
    }

    private WorksChecks() {}
}
