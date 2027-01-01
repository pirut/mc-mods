package io.github.pirut.clamorworks.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Recipes, technology and the machine table. */
final class DataChecks {
    /** Every item and block of the spec that a player makes. */
    private static final String MADE = "stone_belt iron_belt diamond_belt stone_dive iron_dive diamond_dive stone_divider iron_divider diamond_divider "
            + "burner_arm swing_arm long_arm quick_arm line_post pylon pipe tank "
            + "burner_drill bore stone_kiln arc_kiln stone_fabricator iron_fabricator diamond_fabricator mixer still intake_pump seep_jack boiler "
            + "steam_engine sunplate flywheel reckoner great_bell bulwark felt_panel bolt_turret lens_turret "
            + "cog wire_coil relay logic_core steel_ingot motor tar resin sulfur cell frame bolt_clip hard_clip "
            + "brass_card verdigris_card iron_card tar_card volt_card star_card bell_cast spanner tuning_fork";
    /** Found in the world: dug, sheared, or left by a broken geode. The vanilla furnace, table, bucket and blocks are made by hand from these. */
    private static final String FOUND = "minecraft:raw_iron minecraft:raw_copper minecraft:raw_gold minecraft:coal minecraft:diamond minecraft:cobblestone minecraft:stone "
            + "minecraft:sand minecraft:redstone minecraft:stick minecraft:string minecraft:white_wool minecraft:furnace minecraft:crafting_table "
            + "clamorworks:skarn_shard";
    private static final Map<String, Ing> VANILLA = Map.of("minecraft:bucket", new Ing("minecraft:iron_ingot", 3),
            "minecraft:iron_block", new Ing("minecraft:iron_ingot", 9));

    private static List<String> made() {
        return Arrays.stream(MADE.split(" ")).map(s -> "clamorworks:" + s).toList();
    }

    static void machines() {
        for (MachineSpec m : MachineSpec.values()) {
            Check.that(MachineSpec.byId(m.id()) == m, "byId " + m);
            Check.that(made().contains("clamorworks:" + m.id()), "a machine that is not in the spec: " + m);
            Check.that(m.height() > 0 && m.speed() > 0 && m.din() >= 0, "numbers of " + m);
            Check.that(!(m.fuel() && m.powerUse() > 0), "fuel or power, not both: " + m);
        }
        Check.equal(17, MachineSpec.values().length, "machines");
        Check.equal(60.0, MachineSpec.STEAM_ENGINE.powerMake(), "steam engine");
        Check.equal(2000.0, MachineSpec.FLYWHEEL.store(), "flywheel");
        Check.that(MachineSpec.byId("teapot") == null, "no teapot");
    }

    static void recipes() {
        Set<String> out = new HashSet<>(), known = new HashSet<>(made());
        known.addAll(List.of(FOUND.split(" ")));
        known.addAll(VANILLA.keySet());
        known.addAll(List.of("minecraft:iron_ingot", "minecraft:copper_ingot", "minecraft:gold_ingot", "minecraft:glass"));
        for (Recipe r : Recipes.all()) {
            Check.that(Recipes.byId(r.id()) == r && Recipes.in(r.category()).contains(r), "lists agree on " + r.id());
            Check.that(r.ticks() > 0 && !(r.out().isEmpty() && r.fluidOut() == null), r.id() + " makes something");
            Check.that(!(r.in().isEmpty() && r.fluidIn().isEmpty()), r.id() + " takes something");
            Check.that(r.tech() == null || TechTree.byId(r.tech()) != null, r.id() + " belongs to a tech that exists");
            Set<String> names = new HashSet<>();
            for (Ing i : r.in()) {
                Check.that(known.contains(i.item()), r.id() + " needs the unknown " + i.item());
                Check.that(i.count() > 0 && i.count() <= 64, r.id() + ": a stack at most");
                Check.that(names.add(i.item()), r.id() + " lists " + i.item() + " twice");
            }
            for (Ing i : r.out()) {
                Check.that(known.contains(i.item()), r.id() + " makes the unknown " + i.item());
                Check.that(names.add(i.item()), r.id() + " needs what it makes");
                out.add(i.item());
            }
            int slots = 0, outs = 0, tank = 0;
            for (MachineSpec m : MachineSpec.values()) if (m.category() == r.category()) {
                slots = Math.max(slots, m.inputs());
                outs = Math.max(outs, m.outputs());
                tank = Math.max(tank, m.tank());
                if (r.tech() == null) Check.that(r.in().size() <= m.inputs(), r.id() + " fits the first machine");
            }
            Check.that(r.in().size() <= slots && r.out().size() <= outs, r.id() + " fits a machine");
            for (FluidAmount f : r.fluidIn()) Check.that(f.amount() > 0 && f.amount() * 2 <= tank, r.id() + ": room for two goes");
            if (r.fluidOut() != null) Check.that(r.fluidOut().amount() * 2 <= tank, r.id() + ": room for two goes");
        }
        for (String id : made()) Check.that(out.contains(id), "nothing makes " + id);
    }

    /** The crafting table ones: small, known from the start, and not the same as each other or as a vanilla recipe. */
    static void hand() {
        Set<String> seen = new HashSet<>();
        for (Recipe r : Recipes.hand()) {
            int n = 0;
            List<String> key = new ArrayList<>();
            for (Ing i : r.in()) {
                n += i.count();
                key.add(i.item() + i.count());
            }
            key.sort(null);
            Check.that(n <= 9, r.id() + " has " + n + " ingredients");
            Check.that(r.tech() == null && r.category() == Category.CRAFT && r.fluidIn().isEmpty(), r.id() + " can be made by hand");
            Check.that(seen.add(key.toString()), r.id() + " looks like another one");
            // Anything made of one kind of ingot, or sticks and one ingot, is likely a vanilla shape already.
            Check.that(r.in().size() >= 2, r.id() + " would clash with vanilla");
        }
        Check.equal(21, Recipes.hand().size(), "hand recipes");
        for (Recipe r : Recipes.all()) if (r.tech() == null && r.category() == Category.CRAFT) Check.that(Recipes.hand().contains(r), r.id() + " is open from the start, so it needs a hand recipe");
    }

    /** What can be had with some techs done: items, fluids ("~WATER") and machine kinds. */
    private static Set<Object> reach(Set<String> done) {
        Set<Object> have = new HashSet<>(List.of(FOUND.split(" ")));
        Map<MachineSpec, Fluid> sources = Map.of(MachineSpec.INTAKE_PUMP, Fluid.WATER, MachineSpec.BOILER, Fluid.STEAM, MachineSpec.SEEP_JACK, Fluid.CRUDE);
        for (boolean more = true; more; ) {
            more = false;
            for (Map.Entry<String, Ing> e : VANILLA.entrySet()) if (have.contains(e.getValue().item())) more |= have.add(e.getKey());
            for (MachineSpec m : MachineSpec.values()) {
                if (!have.contains("clamorworks:" + m.id())) continue;
                // Anything that runs on power needs something that makes it.
                if (m.powerUse() > 0 && !(have.contains("clamorworks:steam_engine") && have.contains("clamorworks:boiler"))) continue;
                more |= have.add(m.category());
                Fluid f = sources.get(m);
                if (f != null && (f != Fluid.STEAM || have.contains(Fluid.WATER)) && have.contains("clamorworks:pipe")) more |= have.add(f);
            }
            for (Recipe r : Recipes.all()) {
                if (r.tech() != null && !done.contains(r.tech())) continue;
                // A vanilla furnace does for the first ingots, and the crafting table for the first parts.
                boolean byHand = Recipes.hand().contains(r) || r.category() == Category.SMELT && r.in().size() == 1;
                if (!have.contains(r.category()) && !byHand) continue;
                if (!canMake(r, have)) continue;
                for (Ing i : r.out()) more |= have.add(i.item());
                if (r.fluidOut() != null) more |= have.add(r.fluidOut().fluid());
            }
        }
        return have;
    }

    private static boolean canMake(Recipe r, Set<Object> have) {
        for (Ing i : r.in()) if (!have.contains(i.item())) return false;
        for (FluidAmount f : r.fluidIn()) if (!have.contains(f.fluid())) return false;
        return true;
    }

    private static Set<String> closure(Iterable<String> ids) {
        Set<String> all = new HashSet<>();
        for (String id : ids) {
            all.add(id);
            all.addAll(closure(TechTree.byId(id).needs()));
        }
        return all;
    }

    static void techs() {
        List<Tech> all = TechTree.all();
        Set<String> before = new LinkedHashSet<>(), cells = new HashSet<>(), names = new HashSet<>();
        Check.that(all.size() >= 30 && all.size() <= 36, "around 32 techs: " + all.size());
        Set<Object> start = reach(Set.of());
        Check.that(start.contains(Category.RESEARCH) && start.contains("clamorworks:brass_card"), "the start is enough for research");
        for (Tech t : all) {
            Check.that(TechTree.byId(t.id()) == t && names.add(t.name()), "names " + t.id());
            Check.that(before.containsAll(t.needs()), t.id() + " comes after what it needs, so there are no circles");
            Check.that(before.isEmpty() || !t.needs().isEmpty(), t.id() + " hangs on something");
            Check.that(cells.add(t.x() + "," + t.y()), t.id() + " sits on another tech");
            for (String n : t.needs()) {
                Check.that(TechTree.byId(n).x() < t.x(), t.id() + " is right of " + n);
                for (String o : t.needs()) if (!o.equals(n)) Check.that(!closure(List.of(o)).contains(n), t.id() + " needs " + n + " already through " + o);
            }
            Check.that(t.units() > 0 && t.ticks() > 0 && !t.cards().isEmpty() && !t.blurb().isEmpty(), "numbers of " + t.id());
            Check.that(!Recipes.unlockedBy(t.id()).isEmpty() || !t.bonus().isEmpty(), t.id() + " gives something");
            // With nothing but what it needs, its cards can be made; and once done, so can everything it unlocks.
            Set<Object> have = reach(closure(t.needs()));
            for (String c : t.cards().keySet()) Check.that(have.contains(c), t.id() + " wants " + c + " too early");
            have = reach(closure(List.of(t.id())));
            for (Recipe r : Recipes.unlockedBy(t.id())) Check.that(canMake(r, have) && have.contains(r.category()), t.id() + " unlocks " + r.id() + ", which cannot be made yet");
            Check.that(have.contains(t.icon()), t.id() + ": icon " + t.icon());
            for (String b : t.bonus().keySet()) {
                Check.that(Set.of(TechTree.ARM_SPEED, TechTree.BORE_YIELD, TechTree.TURRET_DAMAGE, TechTree.FELT).contains(b), "bonus " + b);
            }
            before.add(t.id());
        }
        Set<Object> have = reach(before);
        for (String id : made()) Check.that(have.contains(id), "never to be had: " + id);
        Tech last = all.get(all.size() - 1);
        Check.equal("the_great_bell", Recipes.byId("great_bell").tech(), "the ending");
        Check.equal("the_great_bell", last.id(), "the last tech");
        Check.that(closure(List.of(last.id())).size() > all.size() * 0.75, "the ending needs most of the tree");
        int web = 0;
        for (Tech t : all) if (t.needs().size() > 1) web++;
        Check.that(web >= 15, "a web, not a ladder: " + web);
    }

    /** Nothing is made, by any road, from itself; and each kind of punch card costs more than the one before. */
    static void costs() {
        Map<String, Integer> state = new HashMap<>();
        for (Recipe r : Recipes.all()) for (Ing i : r.out()) noCircle(i.item(), state);

        Map<String, Double> price = new TreeMap<>();
        for (String f : FOUND.split(" ")) price.put(f, f.endsWith("shard") ? 8.0 : 1.0);
        price.put("~WATER", 0.0);
        price.put("~STEAM", 0.005);
        price.put("~CRUDE", 0.02);
        for (int round = 0; round < 40; round++) {
            for (Map.Entry<String, Ing> e : VANILLA.entrySet()) {
                Double p = price.get(e.getValue().item());
                if (p != null) price.put(e.getKey(), p * e.getValue().count());
            }
            for (Recipe r : Recipes.all()) {
                double sum = 0;
                boolean ok = true;
                for (Ing i : r.in()) {
                    ok &= price.containsKey(i.item());
                    sum += price.getOrDefault(i.item(), 0.0) * i.count();
                }
                for (FluidAmount f : r.fluidIn()) {
                    ok &= price.containsKey("~" + f.fluid());
                    sum += price.getOrDefault("~" + f.fluid(), 0.0) * f.amount();
                }
                if (!ok) continue;
                int parts = 0;
                for (Ing i : r.out()) parts += i.count();
                if (r.fluidOut() != null) price.merge("~" + r.fluidOut().fluid(), sum / (parts > 0 ? 2 : 1) / r.fluidOut().amount(), Math::min);
                for (Ing i : r.out()) price.merge(i.item(), sum / parts, Math::min);
            }
        }
        double last = 0;
        StringBuilder line = new StringBuilder("      raw cost of a card:");
        for (String c : "brass verdigris iron tar volt star".split(" ")) {
            double p = price.get("clamorworks:" + c + "_card");
            line.append(String.format(" %s %.1f", c, p));
            Check.that(p > last, c + " card costs more than the one before: " + p + " after " + last);
            last = p;
        }
        System.out.println(line);
        double total = 0, ticks = 0;
        for (Tech t : TechTree.all()) {
            for (String c : t.cards().keySet()) total += price.get(c) * t.cards().get(c) * t.units();
            ticks += (double) t.units() * t.ticks();
        }
        System.out.printf("      the whole tree: %,.0f raw items, %.1f hours of one reckoner; a great bell %,.0f, a bell cast %.0f%n",
                total, ticks / 72000, price.get("clamorworks:great_bell"), price.get("clamorworks:bell_cast"));
    }

    private static void noCircle(String item, Map<String, Integer> state) {
        Integer s = state.get(item);
        if (s != null) {
            Check.that(s == 2, item + " is made from itself");
            return;
        }
        state.put(item, 1);
        for (Recipe r : Recipes.all()) {
            boolean makes = item.startsWith("~") ? r.fluidOut() != null && item.equals("~" + r.fluidOut().fluid())
                    : r.out().stream().anyMatch(i -> i.item().equals(item));
            if (!makes) continue;
            for (Ing i : r.in()) noCircle(i.item(), state);
            for (FluidAmount f : r.fluidIn()) noCircle("~" + f.fluid(), state);
        }
        state.put(item, 2);
    }

    static void research() {
        Research r = new Research();
        Check.that(r.has(null) && !r.has("opening_bars") && !r.work(1), "a fresh start");
        Check.that(!r.start("carbon_bath") && !r.start("no_such_thing") && r.start("opening_bars"), "only what is open can start");
        int units = TechTree.byId("opening_bars").units();
        for (int i = 1; i < units; i++) Check.that(!r.work(1), "not yet");
        Check.near((units - 1.0) / units, r.fraction(), 1e-9, "fraction");
        Check.that(r.work(1) && r.has("opening_bars") && r.current == null, "done");
        Check.that(!r.start("opening_bars"), "once is enough");
        Check.that(r.start("deeper_bite") && !r.work(3) && r.start("warm_felt") && r.progress == 0, "put aside");
        Check.that(r.start("deeper_bite") && r.progress == 3, "and picked up again");
        Check.equal(0.0, r.bonus(TechTree.FELT), "no bonus yet");
        for (Tech t : TechTree.all()) {
            if (r.has(t.id())) continue;
            Check.that(r.start(t.id()), "start " + t.id());
            // Small steps must add up in spite of rounding.
            int steps = 0;
            while (!r.work(0.1)) if (++steps > 10 * t.units() + 1) throw new AssertionError(t.id() + " never ends");
        }
        Check.equal(TechTree.all().size(), r.done.size(), "all done");
        Check.that(r.bonus(TechTree.FELT) > 0.5 && r.bonus("nonsense") == 0, "bonuses add up");
        for (Recipe x : Recipes.all()) Check.that(r.knows(x), "knows " + x.id());
    }

    private DataChecks() {}
}
