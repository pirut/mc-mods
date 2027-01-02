package io.github.pirut.clamorworks.core;

import io.github.pirut.clamorworks.core.book.Book;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Recipes, technology and the machine table, of the base game and of every {@link Book}. Each group goes through all of it and then lists
 * everything that is wrong, with the book it is in.
 */
final class DataChecks {
    /** What the base game brings and a recipe makes. */
    private static final String MADE = "stone_belt iron_belt diamond_belt stone_dive iron_dive diamond_dive stone_divider iron_divider diamond_divider "
            + "burner_arm swing_arm long_arm quick_arm bulk_arm line_post pylon pipe tank "
            + "burner_drill bore arc_kiln stone_fabricator iron_fabricator diamond_fabricator mixer still intake_pump seep_jack boiler "
            + "steam_engine sunplate flywheel reckoner great_bell bolt_turret lens_turret "
            + "cog wire_coil relay logic_core steel_blend steel_ingot motor tar resin sulfur cell frame bolt_clip hard_clip diamond_clip "
            + "brass_card verdigris_card iron_card tar_card volt_card star_card bell_cast spanner tuning_fork";
    /** And what is found: a broken geode leaves it. */
    private static final String SHARD = "clamorworks:skarn_shard";
    private static final String CARDS = "brass verdigris iron tar volt star echo";
    /** The rows of the tech grid: first and last, for each book. */
    private static final Map<String, int[]> ROWS = Map.of("base", new int[] {0, 7}, "RailBook", new int[] {8, 9}, "DroneBook", new int[] {10, 12},
            "LogicBook", new int[] {13, 14}, "GearBook", new int[] {15, 18}, "HeatBook", new int[] {19, 23}, "NetherBook", new int[] {24, 31});
    private static final int LAST_COLUMN = 17;
    private static final int HAND_BASE = 19;

    /** Things that are wrong, all at once. */
    private static final class Wrong {
        private final List<String> list = new ArrayList<>();

        void unless(boolean ok, String what) {
            Check.count++;
            if (!ok) list.add(what);
        }

        void done() {
            if (list.isEmpty()) return;
            int n = list.size();
            throw new AssertionError(n + (n == 1 ? " thing is" : " things are") + " wrong:\n  - " + String.join("\n  - ", n > 60 ? list.subList(0, 60) : list));
        }
    }

    // ---- what each book says, read straight from it ----

    private record RawRecipe(String book, String id, String tech, int ticks, String in, String fluids, String out, String fluidOut) {}

    private record RawTech(String book, String id, String name, String blurb, String icon, String needs, String cards, int units, int ticks, String bonus, int x, int y) {}

    private static final List<RawRecipe> RAW_RECIPES = new ArrayList<>();
    private static final List<RawTech> RAW_TECHS = new ArrayList<>();
    /** Our own ids (full) to the book that brings them, and those no recipe makes to what they take. */
    private static final Map<String, String> OWN = new LinkedHashMap<>();
    private static final Map<String, List<String>> GIVEN = new LinkedHashMap<>();
    private static final Map<String, String> BOOK_OF = new HashMap<>();
    private static final List<String> TWICE = new ArrayList<>();

    static {
        for (String id : MADE.split(" ")) OWN.put("clamorworks:" + id, "base");
        OWN.put(SHARD, "base");
        GIVEN.put(SHARD, List.of());
        for (Book b : Book.ALL) {
            String name = b.getClass().getSimpleName();
            for (String id : words(b.items())) {
                String had = OWN.putIfAbsent("clamorworks:" + id, name);
                if (had != null) TWICE.add(name + ": items() lists " + id + ", which " + had + " has already");
            }
            for (String g : b.given().split(";")) {
                if (g.isBlank()) continue;
                String[] sides = g.trim().split(":");
                GIVEN.put("clamorworks:" + sides[0].trim(), sides.length < 2 ? List.of() : words(sides[1]).stream().map(DataChecks::full).toList());
            }
            b.recipes(new Book.Recipes() {
                @Override
                public void craft(String id, String tech, int ticks, String in, String out) {
                    RAW_RECIPES.add(new RawRecipe(name, id, tech, ticks, in, "", out, null));
                }

                @Override
                public void smelt(String id, String tech, int ticks, String in, String out) {
                    RAW_RECIPES.add(new RawRecipe(name, id, tech, ticks, in, "", out, null));
                }

                @Override
                public void mix(String id, String tech, int ticks, String in, String fluids, String out, String fluidOut) {
                    RAW_RECIPES.add(new RawRecipe(name, id, tech, ticks, in, fluids, out, fluidOut));
                }

                @Override
                public void refine(String id, String tech, int ticks, String in, String fluids, String out, String fluidOut) {
                    RAW_RECIPES.add(new RawRecipe(name, id, tech, ticks, in, fluids, out, fluidOut));
                }
            });
            b.techs(new Book.Techs() {
                @Override
                public void tech(String id, String title, String blurb, String icon, String needs, String cards, int units, int ticks, String bonus, int x, int y) {
                    RAW_TECHS.add(new RawTech(name, id, title, blurb, icon, needs, cards, units, ticks, bonus, x, y));
                }

                @Override
                public void deed(String id, String title, String blurb, String icon, String needs, String what, int x, int y) {
                    RAW_TECHS.add(new RawTech(name, id, title, blurb, icon, needs, null, 0, 0, "", x, y));
                }

                @Override
                public void endless(String id, double growth) {
                    if (RAW_TECHS.stream().noneMatch(t -> t.id.equals(id)) || growth <= 1) TWICE.add(name + ": endless(" + id + ", " + growth + ") must follow its tech and grow");
                }
            });
        }
        for (RawRecipe r : RAW_RECIPES) BOOK_OF.put("recipe " + r.id, r.book);
        for (RawTech t : RAW_TECHS) BOOK_OF.put("tech " + t.id, t.book);
    }

    private static List<String> words(String text) {
        return text.isBlank() ? List.of() : Arrays.asList(text.trim().split("\\s+"));
    }

    /** As the core reads it: ours if we have it, else vanilla. */
    private static String full(String id) {
        return OWN.containsKey("clamorworks:" + id) ? "clamorworks:" + id : "minecraft:" + id;
    }

    private static boolean known(String full) {
        return OWN.containsKey(full) || Vanilla.ALL.containsKey(full);
    }

    private static String unknown(String full) {
        String bare = full.substring(full.indexOf(':') + 1), near = null;
        int best = 1 + bare.length() / 4;
        for (Collection<String> ids : List.of(OWN.keySet(), Vanilla.ALL.keySet())) for (String id : ids) {
            int d = distance(bare, id.substring(id.indexOf(':') + 1), best);
            if (d < best) {
                best = d;
                near = id;
            }
        }
        return "unknown item \"" + bare + "\"" + (near != null ? " (did you mean " + near + "?)" : "")
                + ": if it is ours, add it to items() of its book; if it is vanilla, add it to test/.../Vanilla.java";
    }

    /** Letters to change to get from a to b, or {@code limit} when that many or more. */
    private static int distance(String a, String b, int limit) {
        if (Math.abs(a.length() - b.length()) >= limit) return limit;
        int[] row = new int[b.length() + 1];
        for (int j = 0; j < row.length; j++) row[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            int corner = row[0];
            row[0] = i;
            for (int j = 1; j < row.length; j++) {
                int up = row[j];
                row[j] = Math.min(Math.min(row[j], row[j - 1]) + 1, corner + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
                corner = up;
            }
        }
        return Math.min(limit, row[b.length()]);
    }

    /** The texts of every book: anything that would trip the core up, or be read as something else. */
    static void books() {
        Wrong w = new Wrong();
        for (String t : TWICE) w.unless(false, t);
        for (Map.Entry<String, String> e : OWN.entrySet()) {
            String bare = e.getKey().substring(e.getKey().indexOf(':') + 1);
            w.unless(bare.matches("[a-z][a-z0-9_]*"), e.getValue() + ": \"" + bare + "\" in items() is no id");
            w.unless(!Vanilla.ALL.containsKey("minecraft:" + bare), e.getValue() + ": vanilla has a " + bare + " already, so recipes could not tell them apart. Use that one, or another name");
        }
        for (Map.Entry<String, List<String>> e : GIVEN.entrySet()) {
            w.unless(OWN.containsKey(e.getKey()), "given() names " + e.getKey() + ", which is in no items()");
            for (String n : e.getValue()) w.unless(known(n), "given(), " + e.getKey() + ": " + unknown(n));
        }
        Map<String, String> ids = new HashMap<>();
        for (RawRecipe r : RAW_RECIPES) {
            String at = r.book + ", recipe " + r.id + ": ";
            w.unless(r.id.matches("[a-z][a-z0-9_]*"), at + "the id may only have a-z, 0-9 and _");
            String had = ids.put(r.id, r.book);
            w.unless(had == null, at + "there is another one of that name in " + had);
            w.unless(r.ticks > 0, at + "takes no time");
            items(w, at, r.in);
            items(w, at, r.out);
            fluids(w, at, r.fluids);
            fluids(w, at, r.fluidOut == null ? "" : r.fluidOut);
        }
        Map<String, String> techs = new HashMap<>();
        for (RawTech t : RAW_TECHS) {
            String at = t.book + ", tech " + t.id + ": ";
            w.unless(t.id.matches("[a-z][a-z0-9_]*"), at + "the id may only have a-z, 0-9 and _");
            String had = techs.put(t.id, t.book);
            w.unless(had == null, at + "there is another one of that name in " + had);
            w.unless(!t.name.isBlank() && t.name.length() <= 34, at + "the name should have 1 to 34 letters");
            w.unless(!t.blurb.isBlank() && t.blurb.length() <= 140, at + "the blurb should be one line, up to 140 letters; it has " + t.blurb.length());
            // A deed takes no cards
            w.unless(t.cards == null || t.units > 0 && t.ticks > 0, at + "units and ticks must be above 0");
            w.unless(t.cards == null || !words(t.cards).isEmpty(), at + "needs cards");
            if (t.cards != null) for (String c : words(t.cards)) w.unless(words(CARDS).contains(c), at + "no such card \"" + c + "\"; there are " + CARDS);
            w.unless(known(t.icon.contains(":") ? t.icon : "clamorworks:" + t.icon), at + "icon: " + unknown(t.icon) + " (vanilla icons are written minecraft:...)");
            if (!t.bonus.isBlank()) for (String b : t.bonus.split(", ")) {
                w.unless(b.matches("[a-z_]+ -?[0-9]+(\\.[0-9]+)?"), at + "cannot read the bonus \"" + b + "\"; write \"arm_speed 0.1, felt 0.2\"");
            }
            int[] rows = ROWS.getOrDefault(t.book, new int[] {24, 99});
            w.unless(t.y >= rows[0] && t.y <= rows[1], at + "row " + t.y + " is not its own; " + t.book + " has " + rows[0] + " to " + rows[1]);
            w.unless(t.x >= 0 && t.x <= LAST_COLUMN, at + "column " + t.x + " is outside 0 to " + LAST_COLUMN);
        }
        w.done();
        // The texts are sound, so anything that still stops the core from loading is a clash with the base game.
        try {
            Check.that(!Recipes.all().isEmpty() && !TechTree.all().isEmpty(), "something to load");
        } catch (ExceptionInInitializerError e) {
            throw new AssertionError("the recipe or tech list does not load: " + e.getCause().getMessage(), e.getCause());
        }
    }

    private static void items(Wrong w, String at, String text) {
        if (text.isEmpty()) return;
        for (String part : text.split(", ")) {
            boolean ok = part.matches("[1-9][0-9]* [a-z][a-z0-9_]*");
            w.unless(ok, at + "cannot read \"" + part + "\" in \"" + text + "\"; write \"3 iron_ingot, 1 cog\"");
            if (ok) w.unless(known(full(part.split(" ")[1])), at + unknown(full(part.split(" ")[1])));
        }
    }

    private static void fluids(Wrong w, String at, String text) {
        if (text.isEmpty()) return;
        for (String part : text.split(", ")) {
            boolean ok = part.matches("[1-9][0-9]* [A-Z_]+");
            w.unless(ok, at + "cannot read the fluid \"" + part + "\"; write \"40 WATER\"");
            if (ok) w.unless(Arrays.stream(Fluid.values()).anyMatch(f -> f.name().equals(part.split(" ")[1])), at + "no such fluid: " + part + "; there are " + Arrays.toString(Fluid.values()));
        }
    }

    private static String bookOf(Recipe r) {
        return BOOK_OF.getOrDefault("recipe " + r.id(), "base");
    }

    private static String bookOf(Tech t) {
        return BOOK_OF.getOrDefault("tech " + t.id(), "base");
    }

    // ---- what can be had when ----

    /** "With all of these at hand, those can be had", once a tech is done (null: always). Things are numbered: items, "~WATER", "*CRAFT", "!power". */
    private record Rule(int[] in, int[] out, String tech) {}

    private static final class Reach {
        final Map<String, Integer> number = new HashMap<>();
        final List<String> name = new ArrayList<>();
        final List<Rule> rules = new ArrayList<>();
        final List<List<Integer>> usedBy = new ArrayList<>();
        final Map<String, Set<String>> closures = new HashMap<>();

        Reach() {
            for (Vanilla.Item v : Vanilla.ALL.values()) rule(null, v.from().stream().map(Ing::item).toList(), List.of(v.id()));
            GIVEN.forEach((id, takes) -> rule(null, takes, List.of(id)));
            rule(null, List.of("clamorworks:steam_engine", "~STEAM"), List.of("!power"));
            rule(null, List.of("clamorworks:sunplate"), List.of("!power"));
            for (MachineSpec m : MachineSpec.values()) {
                List<String> in = new ArrayList<>(List.of("clamorworks:" + m.id()));
                if (m.powerUse() > 0) in.add("!power");
                rule(null, in, List.of("*" + m.category()));
            }
            rule(null, List.of("minecraft:furnace"), List.of("*" + Category.SMELT));
            String pipe = "clamorworks:pipe";
            rule(null, List.of("*PUMP", pipe), List.of("~WATER", "~LAVA"));
            rule(null, List.of("*BOIL", "~WATER", pipe), List.of("~STEAM"));
            rule(null, List.of("*SEEP", pipe), List.of("~CRUDE"));
            rule(null, List.of("*EXCHANGE", "*REACTOR", "~WATER", pipe), List.of("~DRY_STEAM"));
            rule(null, List.of("*TURBINE", "~DRY_STEAM", pipe), List.of("~HOT_WATER"));
            for (Recipe r : Recipes.all()) {
                List<String> out = new ArrayList<>(r.out().stream().map(Ing::item).toList());
                if (r.fluidOut() != null) out.add("~" + r.fluidOut().fluid());
                rule(r.tech(), needs(r), out);
                if (Recipes.hand().contains(r)) rule(r.tech(), r.in().stream().map(Ing::item).toList(), out);
            }
            while (usedBy.size() < name.size()) usedBy.add(new ArrayList<>());
            for (int i = 0; i < rules.size(); i++) for (int n : rules.get(i).in) usedBy.get(n).add(i);
        }

        /** Everything a recipe takes in a machine, the machine too. */
        List<String> needs(Recipe r) {
            List<String> in = new ArrayList<>(List.of("*" + r.category()));
            for (Ing i : r.in()) in.add(i.item());
            for (FluidAmount f : r.fluidIn()) in.add("~" + f.fluid());
            return in;
        }

        private void rule(String tech, Collection<String> in, Collection<String> out) {
            rules.add(new Rule(in.stream().distinct().mapToInt(this::id).toArray(), out.stream().mapToInt(this::id).toArray(), tech));
        }

        int id(String thing) {
            return number.computeIfAbsent(thing, k -> {
                name.add(k);
                return name.size() - 1;
            });
        }

        boolean has(BitSet have, String thing) {
            Integer n = number.get(thing);
            return n != null && have.get(n);
        }

        /** All that can be had with these techs done. */
        BitSet with(Set<String> done) {
            BitSet have = new BitSet(name.size());
            int[] open = new int[rules.size()], queue = new int[name.size()];
            int top = 0;
            for (int i = 0; i < open.length; i++) {
                Rule r = rules.get(i);
                // One more than it takes: never, until its tech is done.
                open[i] = r.in.length + (r.tech == null || done.contains(r.tech) ? 0 : 1);
                if (open[i] == 0) for (int o : r.out) if (!have.get(o)) {
                    have.set(o);
                    queue[top++] = o;
                }
            }
            while (top > 0) for (int i : usedBy.get(queue[--top])) {
                if (--open[i] == 0) for (int o : rules.get(i).out) if (!have.get(o)) {
                    have.set(o);
                    queue[top++] = o;
                }
            }
            return have;
        }

        /** A tech and all it hangs on. */
        Set<String> closure(String tech) {
            Set<String> c = closures.get(tech);
            if (c != null) return c;
            c = new HashSet<>();
            closures.put(tech, c);
            c.add(tech);
            Tech t = TechTree.byId(tech);
            if (t != null) for (String n : t.needs()) c.addAll(closure(n));
            return c;
        }

        /** What is missing, and where it would come from. */
        String missing(BitSet have, Collection<String> wanted) {
            List<String> out = new ArrayList<>();
            for (String want : wanted) {
                if (has(have, want)) continue;
                Set<String> from = new LinkedHashSet<>();
                for (Rule r : rules) for (int o : r.out) if (name.get(o).equals(want) && r.tech != null) from.add(r.tech);
                String what = want.startsWith("*") ? "a machine that can " + want.substring(1) : want.startsWith("~") ? want.substring(1) : want;
                out.add(what + (from.isEmpty() ? "" : " (comes with " + String.join(" or ", from) + ")"));
            }
            return String.join(", ", out);
        }
    }

    // ---- the lists as the game sees them ----

    static void machines() {
        Wrong w = new Wrong();
        for (MachineSpec m : MachineSpec.values()) {
            w.unless(MachineSpec.byId(m.id()) == m, "byId " + m);
            w.unless(OWN.containsKey("clamorworks:" + m.id()), m + " is in MachineSpec, but no book lists " + m.id() + " in items()");
            w.unless(m.height() > 0 && m.speed() > 0 && m.din() >= 0, "numbers of " + m);
            w.unless(!(m.fuel() && m.powerUse() > 0), "fuel or power, not both: " + m);
        }
        w.unless(MachineSpec.STEAM_ENGINE.powerMake() == 60 && MachineSpec.FLYWHEEL.store() == 2000, "the numbers of the spec");
        w.unless(MachineSpec.byId("teapot") == null, "no teapot");
        for (String gone : "stone_kiln bulwark felt_panel".split(" ")) {
            w.unless(MachineSpec.byId(gone) == null && !OWN.containsKey("clamorworks:" + gone), gone + " is retired: vanilla does it");
        }
        w.done();
    }

    static void recipes() {
        Wrong w = new Wrong();
        Set<String> out = new HashSet<>();
        for (Recipe r : Recipes.all()) {
            String at = bookOf(r) + ", recipe " + r.id() + ": ";
            w.unless(Recipes.byId(r.id()) == r && Recipes.in(r.category()).contains(r), at + "the lists do not agree");
            w.unless(r.ticks() > 0 && !(r.out().isEmpty() && r.fluidOut() == null), at + "makes nothing");
            w.unless(!(r.in().isEmpty() && r.fluidIn().isEmpty()), at + "takes nothing");
            w.unless(r.tech() == null || TechTree.byId(r.tech()) != null, at + "there is no tech " + r.tech());
            Map<String, Integer> takes = new HashMap<>();
            for (Ing i : r.in()) {
                w.unless(known(i.item()), at + unknown(i.item()));
                w.unless(i.count() > 0 && i.count() <= 64, at + i.count() + " " + i.item() + " is more than a stack");
                w.unless(takes.put(i.item(), i.count()) == null, at + "lists " + i.item() + " twice");
            }
            Set<String> gives = new HashSet<>();
            for (Ing i : r.out()) {
                w.unless(known(i.item()), at + unknown(i.item()));
                w.unless(i.count() > 0 && i.count() <= 64, at + i.count() + " " + i.item() + " is more than a stack");
                w.unless(gives.add(i.item()), at + "makes " + i.item() + " twice");
                w.unless(takes.getOrDefault(i.item(), 99) >= i.count(), at + "makes " + i.item() + " out of less " + i.item());
                out.add(i.item());
            }
            int slots = 0, outs = 0, tank = 0, first = 99;
            for (MachineSpec m : MachineSpec.values()) if (m.category() == r.category()) {
                slots = Math.max(slots, m.inputs());
                first = Math.min(first, m.inputs());
                outs = Math.max(outs, m.outputs());
                tank = Math.max(tank, m.tank());
            }
            w.unless(r.in().size() <= slots, at + r.in().size() + " kinds of ingredient, but a " + r.category() + " machine has " + slots + " slots");
            w.unless(r.out().size() <= outs, at + r.out().size() + " kinds of result, but a " + r.category() + " machine has " + outs + " slots");
            w.unless(r.tech() != null || r.in().size() <= first, at + "open from the start, so it must fit the first machine: " + first + " kinds of ingredient");
            for (FluidAmount f : r.fluidIn()) w.unless(f.amount() > 0 && f.amount() * 2 <= tank, at + "a tank of " + tank + " must hold two goes of " + f);
            if (r.fluidOut() != null) w.unless(r.fluidOut().amount() * 2 <= tank, at + "a tank of " + tank + " must hold two goes of " + r.fluidOut());
        }
        for (Map.Entry<String, String> e : OWN.entrySet()) {
            boolean made = out.contains(e.getKey()), given = GIVEN.containsKey(e.getKey());
            w.unless(made || given, e.getValue() + ": nothing makes " + e.getKey() + ". If it is found in the world or comes out of a machine, name it in given()");
            w.unless(!(made && given), e.getValue() + ": " + e.getKey() + " has a recipe, so it does not belong in given()");
        }
        w.done();
    }

    /** The crafting table ones: small, known from the start, and not the same as each other or as a vanilla recipe. */
    static void hand() {
        Wrong w = new Wrong();
        Map<String, String> seen = new HashMap<>();
        for (Vanilla.Item v : Vanilla.ALL.values()) if (!v.from().isEmpty()) seen.put(mix(v.from()), v.id());
        int base = 0;
        for (Recipe r : Recipes.hand()) {
            String at = bookOf(r) + ", hand recipe " + r.id() + ": ";
            if (bookOf(r).equals("base")) base++;
            int n = 0;
            for (Ing i : r.in()) n += i.count();
            w.unless(n <= 9, at + n + " ingredient items, and a table holds 9");
            w.unless(r.tech() == null, at + "a crafting table does not wait for the tech " + r.tech());
            w.unless(r.category() == Category.CRAFT && r.fluidIn().isEmpty() && r.out().size() == 1, at + "a table makes one thing out of items");
            String had = seen.put(mix(r.in()), r.id());
            w.unless(had == null, at + "the same ingredients make " + had);
            // Anything made of one kind of thing is likely a vanilla shape already.
            w.unless(r.in().size() >= 2, at + "one kind of ingredient would clash with vanilla");
        }
        w.unless(base == HAND_BASE, "the base game has " + base + " hand recipes, not " + HAND_BASE);
        for (Recipe r : Recipes.all()) {
            if (r.tech() == null && r.category() == Category.CRAFT) w.unless(Recipes.hand().contains(r), bookOf(r) + ", recipe " + r.id() + ": open from the start, so it needs a hand recipe too (Book.hand())");
        }
        w.done();
        System.out.println("      " + Recipes.hand().size() + " hand recipes, " + base + " of them in the base game; " + Recipes.all().size() + " recipes in all");
    }

    private static String mix(List<Ing> in) {
        return in.stream().map(i -> i.item() + " " + i.count()).sorted().toList().toString();
    }

    static void techs() {
        Wrong w = new Wrong();
        Reach reach = new Reach();
        List<Tech> all = TechTree.all();
        Map<String, String> cells = new HashMap<>(), names = new HashMap<>();
        Set<String> before = new LinkedHashSet<>();
        BitSet start = reach.with(Set.of());
        w.unless(reach.has(start, "*RESEARCH") && reach.has(start, "clamorworks:brass_card"), "the start is not enough for research: "
                + reach.missing(start, List.of("clamorworks:reckoner", "!power", "clamorworks:brass_card")));
        int base = 0, web = 0;
        for (Tech t : all) {
            String book = bookOf(t), at = book + ", tech " + t.id() + ": ";
            if (book.equals("base")) {
                base++;
                w.unless(t.y() <= ROWS.get("base")[1], at + "row " + t.y() + " belongs to a book");
            }
            if (t.needs().size() > 1) web++;
            w.unless(TechTree.byId(t.id()) == t, at + "byId");
            String had = names.put(t.name(), t.id());
            w.unless(had == null, at + "has the same name as " + had);
            had = cells.put(t.x() + "," + t.y(), t.id());
            w.unless(had == null, at + "sits on " + had + " at column " + t.x() + ", row " + t.y());
            w.unless(before.isEmpty() || !t.needs().isEmpty(), at + "hangs on nothing");
            boolean sound = true;
            for (String n : t.needs()) {
                Tech other = TechTree.byId(n);
                w.unless(other != null, at + "needs a tech that is not there: " + n);
                sound &= other != null;
                if (other == null) continue;
                w.unless(before.contains(n), at + "comes before " + n + ", which it needs");
                w.unless(other.x() < t.x(), at + "must be right of " + n + ", which is in column " + other.x());
                for (String o : t.needs()) if (!o.equals(n)) w.unless(!reach.closure(o).contains(n), at + "needs " + n + " already through " + o + "; leave it out");
            }
            for (String b : t.bonus().keySet()) w.unless(TechTree.BONUSES.contains(b), at + "no such bonus: " + b + ". Add it to TechTree.BONUSES");
            List<Recipe> unlocks = Recipes.unlockedBy(t.id());
            w.unless(!unlocks.isEmpty() || !t.bonus().isEmpty() || TechTree.deed(t.id()) != null, at + "unlocks no recipe and has no bonus");
            before.add(t.id());
            if (!sound) continue;
            // With nothing but what it needs, its cards can be made; and once it is done, so can everything it unlocks.
            Set<String> done = new HashSet<>(reach.closure(t.id()));
            BitSet have = reach.with(done);
            for (Recipe r : unlocks) {
                String missing = reach.missing(have, reach.needs(r));
                w.unless(missing.isEmpty(), at + "unlocks " + r.id() + ", but it cannot be made yet. Missing: " + missing);
            }
            w.unless(reach.has(have, t.icon()), at + "shows " + t.icon() + ", which cannot be had yet");
            done.remove(t.id());
            String cards = reach.missing(reach.with(done), t.cards().keySet());
            w.unless(cards.isEmpty(), at + "wants cards too early: " + cards);
        }
        BitSet have = reach.with(before);
        for (Map.Entry<String, String> e : OWN.entrySet()) {
            if (reach.has(have, e.getKey())) continue;
            String why = "nothing gives it";
            for (Recipe r : Recipes.all()) if (r.out().stream().anyMatch(i -> i.item().equals(e.getKey()))) why = r.id() + " lacks " + reach.missing(have, reach.needs(r));
            w.unless(false, e.getValue() + ": " + e.getKey() + " can never be had, with every tech done: " + why);
        }
        w.unless(base >= 30 && base <= 40, "around 35 techs in the base game: " + base);
        w.unless("the_great_bell".equals(Recipes.byId("great_bell").tech()), "the ending unlocks the great bell");
        int road = reach.closure("the_great_bell").size();
        w.unless(road > base * 0.6, "the ending needs most of the base tree, not " + road + " of " + base);
        w.unless(web >= all.size() * 0.4, "a web, not a ladder: " + web + " of " + all.size() + " hang on more than one");
        w.done();
        System.out.println("      " + all.size() + " techs, " + base + " of them in the base game, in " + reach.rules.size() + " rules");
    }

    /** No chain of recipes gives more than went in, and each kind of punch card costs more than the one before. */
    static void costs() {
        Wrong w = new Wrong();
        Map<String, Double> price = new HashMap<>(Map.of("~WATER", 1e-6, "~LAVA", 1e-4, "~STEAM", 0.005, "~CRUDE", 0.02, SHARD, 8.0));
        for (Vanilla.Item v : Vanilla.ALL.values()) if (v.from().isEmpty()) price.put(v.id(), 1.0);
        GIVEN.forEach((id, takes) -> {
            if (takes.isEmpty()) price.putIfAbsent(id, 2.0);
        });
        Set<String> falling = new LinkedHashSet<>();
        int round = 0;
        do {
            falling.clear();
            for (Vanilla.Item v : Vanilla.ALL.values()) if (!v.from().isEmpty()) offer(price, falling, v.id(), sum(price, v.from(), List.of()) / v.makes());
            // What a machine gives costs what went into it: the cheapest thing it takes, as the machine itself stays.
            GIVEN.forEach((id, takes) -> {
                double least = takes.stream().mapToDouble(t -> price.getOrDefault(t, Double.NaN)).min().orElse(Double.NaN);
                offer(price, falling, id, least);
            });
            for (Recipe r : Recipes.all()) {
                // What is dug out of the floor is raw, like what comes out of a lode
                if (r.category() == Category.DEEP) continue;
                int parts = 0;
                for (Ing i : r.out()) parts += i.count();
                double cost = sum(price, r.in(), r.fluidIn());
                if (r.fluidOut() != null) offer(price, falling, "~" + r.fluidOut().fluid(), cost / (parts > 0 ? 2 : 1) / r.fluidOut().amount());
                for (Ing i : r.out()) offer(price, falling, i.item(), cost / parts);
            }
        } while (!falling.isEmpty() && ++round < 300);
        // If prices never stop falling, something can be made from itself at a gain.
        w.unless(falling.isEmpty(), "free lunch: these can be turned into more of themselves: " + falling);
        double last = 0;
        StringBuilder line = new StringBuilder("      raw cost of a card:");
        for (String c : CARDS.split(" ")) {
            double p = price.getOrDefault("clamorworks:" + c + "_card", 0.0);
            line.append(String.format(" %s %.1f", c, p));
            w.unless(p > last, c + " card must cost more than the one before: " + p + " after " + last);
            last = p;
        }
        w.done();
        System.out.println(line);
        double total = 0, ticks = 0;
        for (Tech t : TechTree.all()) {
            for (String c : t.cards().keySet()) total += price.get(c) * t.cards().get(c) * t.units();
            ticks += (double) t.units() * t.ticks();
        }
        System.out.printf("      the whole tree once: %,.0f raw items, %.1f hours of one reckoner; a great bell %,.0f, a bell cast %.0f%n",
                total, ticks / 72000, price.get("clamorworks:great_bell"), price.get("clamorworks:bell_cast"));
    }

    private static double sum(Map<String, Double> price, List<Ing> items, List<FluidAmount> fluids) {
        double sum = 0;
        for (Ing i : items) sum += price.getOrDefault(i.item(), Double.NaN) * i.count();
        for (FluidAmount f : fluids) sum += price.getOrDefault("~" + f.fluid(), Double.NaN) * f.amount();
        return sum;
    }

    private static void offer(Map<String, Double> price, Set<String> falling, String thing, double at) {
        if (!(at >= 0)) return;
        Double had = price.get(thing);
        if (had != null && at > had * (1 - 1e-6)) return;
        price.put(thing, at);
        falling.add(thing);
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
        Check.that(r.start("deeper_bite") && !r.work(3) && r.start("soft_walls") && r.progress == 0, "put aside");
        Check.that(r.start("deeper_bite") && r.progress == 3, "and picked up again");
        Check.equal(0.0, r.bonus(TechTree.FELT), "no bonus yet");
        for (Tech t : TechTree.all()) {
            if (r.has(t.id())) continue;
            if (TechTree.deed(t.id()) != null) {
                Check.that(!r.start(t.id()), "cards don't do it: " + t.id());
                r.done.add(t.id());
                continue;
            }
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
