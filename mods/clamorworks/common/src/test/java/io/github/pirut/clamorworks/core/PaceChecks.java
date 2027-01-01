package io.github.pirut.clamorworks.core;

import io.github.pirut.clamorworks.core.echo.Echo;
import io.github.pirut.clamorworks.core.book.NetherBook;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;

/**
 * Plays a whole game in numbers: one player with a sensible build order, the real recipes, machine speeds, power, noise and attacks, and
 * a guess at how long each thing takes a person. It prints when each card colour, trains, drones, oil, the reactor and the bell are reached,
 * and fails when a step is over at once, takes absurdly long, or asks for what can't be had yet. Nothing of this is in the game.
 *
 * <p>What is made lies in one big store, and each second every group of machines turns what it can take from there into something else. So belts
 * and arms cost what they cost and take their time to lay, but nothing ever jams.
 */
final class PaceChecks {
    // ---- what a person needs, in seconds: all that is assumed is here

    /** Working out where things go, looking for things, tidying up: on top of everything done by hand. */
    private static final double DITHER = 1.4;
    /** One ore or cobblestone by hand, one craft at the table and the walk to it, one belt, arm, pole or pipe laid. */
    private static final double DIG = 1.4, CRAFT = 0.3, TABLE = 4, LAY = 0.9;
    /** A new kind of product: thinking up the line, and its belts to and from the rest. */
    /** Seconds of the hand-crafting queue that one still waits for, rather than walk to the table. */
    private static final double LONG_QUEUE = 40;
    private static final double NEW_DRILLS = 45, NEW_LINE = 120, NEW_CHEMISTRY = 300;
    private static final int TRUNK = 30;
    /** Putting down one machine and seeing that it runs. */
    private static final Map<String, Double> PLACE = Map.ofEntries(Map.entry("burner_drill", 12.0), Map.entry("bore", 18.0), Map.entry("furnace", 6.0), Map.entry("arc_kiln", 10.0),
            Map.entry("fabricator", 18.0), Map.entry("mixer", 40.0), Map.entry("still", 50.0), Map.entry("intake_pump", 20.0), Map.entry("seep_jack", 45.0),
            Map.entry("boiler", 20.0), Map.entry("steam_engine", 20.0), Map.entry("reckoner", 12.0), Map.entry("bolt_turret", 10.0), Map.entry("echo_chamber", 30.0));
    /** Seconds the machines run at a time: they needn't be looked at every second. */
    private static final int STEP = 3;
    /** An attack: getting there, and mending afterwards. */
    private static final double ATTACK = 100;
    /** Wood, stone tools, food, a first shelter, and the lodes found. */
    private static final double START = 15 * 60;

    /** Found close by, seconds for one. */
    private static final Map<String, Double> NEARBY = Map.ofEntries(Map.entry("raw_iron", DIG), Map.entry("raw_copper", DIG), Map.entry("coal", DIG), Map.entry("cobblestone", DIG),
            Map.entry("sand", 0.5), Map.entry("gravel", 0.5), Map.entry("clay_ball", 0.6), Map.entry("stick", 0.3), Map.entry("oak_planks", 0.4), Map.entry("sugar_cane", 1.5),
            Map.entry("white_wool", 4.0), Map.entry("leather", 12.0), Map.entry("string", 14.0), Map.entry("feather", 8.0), Map.entry("wheat", 3.0), Map.entry("ink_sac", 10.0),
            Map.entry("flint", 4.0), Map.entry("red_dye", 2.0), Map.entry("yellow_dye", 2.0), Map.entry("orange_dye", 2.0), Map.entry("green_dye", 6.0),
            Map.entry("gunpowder", 20.0), Map.entry("slime_ball", 20.0));

    /** A way out for what isn't lying about: minutes the first time and later, and what comes back. */
    private record Trip(String name, double first, double again, Map<String, Integer> brings) {}

    private static final List<Trip> TRIPS = List.of(
            new Trip("down into the caves", 25, 20, Map.of("redstone", 110, "raw_gold", 28, "lapis_lazuli", 26, "diamond", 8, "amethyst_shard", 8)),
            new Trip("the Nether", 45, 25, Map.of("blaze_rod", 16, "magma_block", 48, "quartz", 64, "glowstone_dust", 48, "magma_cream", 6, "blackstone", 64, "nether_bricks", 64)),
            new Trip("obsidian at a lava lake", 12, 8, Map.of("obsidian", 36)),
            new Trip("breaking nests", 12, 10, Map.of("skarn_shard", 70)),
            new Trip("a drill on an ember lode", 35, 8, Map.of("raw_ember", 400)),
            new Trip("the End", 150, 40, Map.of("ender_pearl", 16, "shulker_shell", 6, "chorus_fruit", 32, "end_stone", 64)));

    /** What the game is played by. Targets are a minute, and stay as they are until a later stage raises them. */
    private record Stage(String name, String after, String targets, int desks, String build, double minutes, String research) {}

    private static final List<Stage> GAME = List.of(
            new Stage("drills and furnaces", null, "iron_ingot 24, copper_ingot 16, coal 12, cobblestone 8", 0, "", 0, ""),
            new Stage("steam and a desk", null, "brass_card 10, cog 10", 1, "", 0, "opening_bars deeper_bite carbon_bath"),
            new Stage("a line of brass cards", "opening_bars", "brass_card 30, cog 30, relay 8, wire_coil 24, stone_belt 20, swing_arm 3, line_post 3, bolt_clip 4", 4, "", 0,
                    "honest_patina millstones soft_walls under_the_boards spare_elbow hard_points open_books paper_works bolt_by_bolt"),
            new Stage("steel", "carbon_bath", "steel_ingot 16, pipe 12", 3, "", 0, ""),
            new Stage("green cards", "honest_patina", "verdigris_card 30", 5, "", 0, "turning_force heavy_type iron_road long_wires red_and_green scattershot riding_shotgun"),
            new Stage("iron cards", "heavy_type", "iron_card 30, motor 4, hard_clip 4", 7, "", 0,
                    "black_water second_shift iron_stride steady_hands bell_wire white_heat stirring_rods four_wheels harder_teeth sun_and_wheel"),
            new Stage("a first train", "iron_road", "", 5, "1 engine, 3 cargo_car, 1 gun_wagon, 2 station_post, 260 rail", 14, ""),
            new Stage("oil", "black_water", "tar 30", 5, "", 8, "tar_press sour_bath burning_oil whirligigs rolling_barrels second_thoughts"),
            new Stage("chemistry", "stirring_rods", "resin 30, sulfur 20", 6, "", 0, "extra_hands sparks_in_the_lining spun_wool black_powder bottled_thunder"),
            new Stage("tar cards", "tar_press", "tar_card 24, motor 20", 10, "", 0, "counting_house good_bones second_cut tail_wind throwing_weight stone_plates volt_press"),
            new Stage("drones", "whirligigs", "", 6, "1 drone_tower, 6 carrier_drone, 2 supply_tag, 2 request_tag", 8, ""),
            new Stage("cores, frames and cells", "good_bones", "logic_core 6, frame 6, cell 16", 8, "", 0, "warm_ground heavy_and_light ear_to_the_ground iron_plates standing_orders"),
            new Stage("volt cards", "volt_press", "volt_card 18", 12, "", 0,
                    "star_press third_shift burning_glass cut_and_polished ember_reactor over_the_hills iron_hide deep_crates"),
            new Stage("an ember reactor", "ember_reactor", "", 8, "1 ember_reactor, 2 heat_exchanger, 2 turbine, 12 heat_pipe, 8 ember_cell", 35, ""),
            new Stage("star cards", "star_press", "star_card 15", 14, "", 0, "bell_metal perfect_pitch the_great_bell"),
            new Stage("castings", "bell_metal", "bell_cast 2", 10, "", 0, ""),
            new Stage("the great bell", "the_great_bell", "", 10, "1 great_bell, 60 bell_cast", 6, ""));

    /**
     * The same game with the Nether in it: the way in while the volt cards run, a foothold once the reactor has sent somebody there for blaze rods anyway, and
     * its best things before the bell.
     */
    private static final List<Stage> BEYOND = new ArrayList<>();

    static {
        for (Stage s : GAME) {
            BEYOND.add(!s.name.equals("volt cards") ? !s.name.equals("star cards") ? s
                    : new Stage(s.name, s.after, s.targets + ", diamond_clip 4", s.desks, s.build, s.minutes, "diamond_points " + s.research + " old_bones heavy_words shout_back fourth_shift black_belts here_and_there down_to_the_floor")
                    : new Stage(s.name, s.after, s.targets, s.desks, s.build, s.minutes, s.research + " hot_wind singing_glass echo_press"));
            if (s.name.equals("an ember reactor")) {
                BEYOND.add(new Stage("a foothold in the Nether", "singing_glass", "echo_crystal 12", 10, "", 30, ""));
                BEYOND.add(new Stage("echo cards", "echo_press", "echo_card 12", 12, "", 0, "through_the_fire word_from_below a_good_listener black_glass bottled_blaze the_quiet_machine crystal_garden"));
                BEYOND.add(new Stage("trains through the fire", "through_the_fire", "", 12, "1 engine, 3 cargo_car, 2 gun_wagon, 2 station_post, 160 rail", 14, ""));
                BEYOND.add(new Stage("quiet at home", "the_quiet_machine", "", 12, "3 hush_post", 5, ""));
            }
            if (s.name.equals("star cards")) {
                BEYOND.add(new Stage("ancient lodes", "old_bones", "netherite_scrap 3", 14, "", 10, ""));
                BEYOND.add(new Stage("the black metal", "here_and_there", "", 14, "2 howler, 2 echo_gate, 1 netherite_fabricator", 15, ""));
                BEYOND.add(new Stage("a deep drill", "down_to_the_floor", "", 14, "1 deep_drill", 10, ""));
            }
        }
    }

    /** Which of several recipes a player takes. */
    private static final Map<String, String> PREFER = new HashMap<>(Map.of("tar", "plain_cut", "~VAPOR", "plain_cut", "coal", "", "redstone", "red_salt", "raw_gold", "", "gold_ingot", "gold_rinse", "star_card", "star_card",
            "white_wool", "spun_wool", "iron_belt", "iron_belt", "motor", "motor"));

    static {
        // Dug in the Nether, whatever else there is
        for (String dug : new String[] {"quartz", "glowstone_dust", "netherite_scrap", "cobblestone", "raw_iron", "raw_copper", "lapis_lazuli"}) PREFER.put(dug, "");
        PREFER.put("echo_crystal", "echo_crystal");
        PREFER.put("diamond", "pressed_diamond");
    }

    // ---- one game

    /** One way of making things on one kind of machine. Amounts are for one go. */
    private static final class Way {
        String id, machine;
        /** Goes a second on one machine; power and noise each tick while it works. */
        double pace, power, din;
        final Map<String, Double> in = new LinkedHashMap<>(), out = new LinkedHashMap<>();
        int built;
        double use;
        /** It stands in the Nether: what it makes noise for is another people of Skarn. */
        boolean nether;
    }

    private static final class Job {
        final String what;
        final Stage stage;
        /** Still to be got; seconds in a spare fabricator or furnace; seconds by hand; seconds in the queue of things made in one's pockets, which goes on beside. */
        final Map<String, Double> lacks = new LinkedHashMap<>();
        double shop, hands, queue;
        boolean open;
        /** Seconds it has held everything up for want of something the works make too slowly. */
        int held;
        Runnable done = () -> {};

        Job(String what, Stage stage) {
            this.what = what;
            this.stage = stage;
        }
    }

    private record Hit(double at, double level, Waking.Wave wave, double need, double bare, int have, double clips, boolean nether) {}

    private static final class Game {
        final List<Stage> plan;
        final Map<String, Double> store = new HashMap<>(), target = new LinkedHashMap<>();
        final Map<String, Way> ways = new LinkedHashMap<>();
        final Research research = new Research();
        final Deque<String> subjects = new ArrayDeque<>();
        final List<Job> jobs = new ArrayList<>();
        final Map<String, Double> reached = new LinkedHashMap<>(), finished = new LinkedHashMap<>(), began = new HashMap<>();
        final Map<String, String> trips = new LinkedHashMap<>();
        final Map<String, Integer> tripped = new HashMap<>();
        final List<String> wrong = new ArrayList<>();
        /** What the time went to, for the stage that is being built: by hand, waiting for things, waiting for research. */
        final Map<String, double[]> spent = new LinkedHashMap<>();
        final Map<String, Double> waitedFor = new HashMap<>();
        final Map<String, Double> dug = new TreeMap<>();
        /** Every half hour: the time, noise a second, and the loudest it is at a nest. */
        final List<double[]> noises = new ArrayList<>();
        final List<Hit> hits = new ArrayList<>();
        final DinField din = new DinField();
        final Waking waking = new Waking();
        final List<int[]> nests = new ArrayList<>();
        double time, desks, engines, turrets, flames, arms, power = 1, drawn, sat = 1, fill, truce, busy, loudest, made;
        int stage = -1, machines;
        /** Made by the player this once, although the works make it too. */
        String byHand;
        final Map<String, Double> chores = new TreeMap<>(), short_ = new TreeMap<>(), spilt = new TreeMap<>();
        final Random random;
        /** The works in the Nether: their noise, the nests there, how awake they are, and how fast the echo makes a chamber. */
        final DinField hot = new DinField(true);
        final Waking cinder = new Waking();
        final List<int[]> hotNests = new ArrayList<>();
        final List<double[]> echoes = new ArrayList<>();
        double echo = Echo.SLOWEST, hotNoise, hotFill, hotTruce, hotTurrets, carried;
        /** Hush posts at home, and the crystals they have eaten. */
        double hush, eaten;
        /** A train goes through the portal: nobody has to carry things across any more. */
        boolean crossing;

        Game(long seed, List<Stage> plan) {
            this.plan = plan;
            random = new Random(seed);
            for (int x = -40; x < 40; x++) for (int z = -40; z < 40; z++) din.soak(x, z, LAND * random.nextDouble());
            // As the world lays them: a field in three of four squares of 18 chunks, none within 294 blocks of spawn
            for (int x = -3; x < 3; x++) for (int z = -3; z < 3; z++) {
                int cx = x * 18 + 4 + random.nextInt(10), cz = z * 18 + 4 + random.nextInt(10);
                if (random.nextDouble() < 0.75 && Math.hypot(cx, cz) * 16 > 294) nests.add(new int[] {cx, cz});
            }
            // There they live close to the lodes, and nobody has kept them off
            for (int x = -2; x < 2; x++) for (int z = -2; z < 2; z++) {
                int cx = x * 18 + 4 + random.nextInt(10), cz = z * 18 + 4 + random.nextInt(10);
                if (random.nextDouble() < 0.75) hotNests.add(new int[] {cx, cz});
            }
        }

        double have(String item) {
            return store.getOrDefault(item, 0.0);
        }

        void put(String item, double n) {
            store.merge(item, n, Double::sum);
        }

        // ---- what makes what

        /** The best way known now of making something that is worth a line of machines; null if there is none. */
        Way way(String item) {
            boolean power = engines > 0 || stage > 0;
            boolean hotOre = Set.of("quartz", "glowstone_dust").contains(item) && research.has("singing_glass") || item.equals("netherite_scrap") && research.has("old_bones");
            if (Set.of("raw_iron", "raw_copper", "coal", "cobblestone").contains(item) || hotOre) {
                MachineSpec drill = research.has("deeper_bite") && power ? MachineSpec.BORE : MachineSpec.BURNER_DRILL;
                Way w = new Way();
                w.id = item + " in a " + drill.id();
                w.machine = drill.id();
                w.pace = 20 * drill.speed() / MachineSpec.DRILL_TICKS;
                w.power = drill.powerUse();
                w.din = drill.din();
                if (drill.fuel()) w.in.put("coal", 1 / 1600.0 * 20 / w.pace);
                w.out.put(item, 1 + research.bonus(TechTree.BORE_YIELD));
                w.nether = hotOre;
                if (item.equals("netherite_scrap")) w.pace /= Echo.ANCIENT_TOIL;
                return w;
            }
            if (item.equals("~WATER")) return source(item, MachineSpec.INTAKE_PUMP, Map.of());
            if (item.equals("~CRUDE")) return source(item, MachineSpec.SEEP_JACK, Map.of());
            if (item.equals("~STEAM")) return source(item, MachineSpec.BOILER, Map.of("~WATER", 140.0, "coal", 20 / 1600.0));
            Recipe r = recipe(item);
            if (r == null) return null;
            Way w = new Way();
            MachineSpec spec = switch (r.category()) {
                case SMELT -> research.has("white_heat") ? MachineSpec.ARC_KILN : null;
                case CRAFT -> research.has("third_shift") ? MachineSpec.DIAMOND_FABRICATOR : research.has("second_shift") ? MachineSpec.IRON_FABRICATOR : MachineSpec.STONE_FABRICATOR;
                case CHEM -> MachineSpec.MIXER;
                case ECHO -> MachineSpec.ECHO_CHAMBER;
                default -> MachineSpec.STILL;
            };
            w.nether = r.category() == Category.ECHO;
            w.machine = spec == null ? "furnace" : spec.id();
            w.id = r.id() + " in a " + w.machine;
            w.pace = spec == null ? 0.1 : 20 * spec.speed() / r.ticks();
            w.power = spec == null ? 0 : spec.powerUse();
            w.din = spec == null ? 0.08 : spec.din();
            for (Ing i : r.in()) w.in.put(bare(i.item()), (double) i.count());
            for (FluidAmount f : r.fluidIn()) w.in.put("~" + f.fluid(), (double) f.amount());
            for (Ing i : r.out()) w.out.put(bare(i.item()), (double) i.count());
            if (r.fluidOut() != null) w.out.put("~" + r.fluidOut().fluid(), (double) r.fluidOut().amount());
            if (spec == null) w.in.merge("coal", 0.125, Double::sum);
            return w;
        }

        private Way source(String fluid, MachineSpec spec, Map<String, Double> in) {
            Way w = new Way();
            w.id = fluid + " in a " + spec.id();
            w.machine = spec.id();
            w.pace = 1;
            w.power = spec.powerUse();
            w.din = spec.din();
            w.in.putAll(in);
            w.out.put(fluid, spec.speed() * 20);
            return w;
        }

        Recipe recipe(String item) {
            String like = PREFER.get(item);
            if (like != null) {
                Recipe r = like.isEmpty() ? null : Recipes.byId(like);
                return r != null && research.knows(r) ? r : null;
            }
            Recipe best = null;
            for (Recipe r : Recipes.all()) {
                boolean makes = item.startsWith("~") ? r.fluidOut() != null && item.equals("~" + r.fluidOut().fluid()) : r.out().stream().anyMatch(i -> bare(i.item()).equals(item));
                if (makes && research.knows(r) && (best == null || r.id().equals(item))) best = r;
            }
            return best;
        }

        /** Whether the works turn this out by themselves. */
        boolean lined(String item) {
            for (Way w : ways.values()) if (w.built > 0 && w.out.containsKey(item)) return true;
            return false;
        }

        /** Goes a second of every way that are needed for so much of everything a second. */
        Map<String, Double> needs(Map<String, Double> wanted, Map<String, Way> by) {
            Map<String, Double> goes = new LinkedHashMap<>();
            for (int round = 0; round < 40; round++) {
                Map<String, Double> want = new LinkedHashMap<>(wanted);
                goes.forEach((id, n) -> by.get(id).in.forEach((i, k) -> want.merge(i, n * k, Double::sum)));
                Map<String, Double> next = new LinkedHashMap<>();
                want.forEach((item, rate) -> {
                    Way w = by.values().stream().filter(x -> x.out.containsKey(item)).findFirst().orElse(null);
                    if (w == null) {
                        w = way(item);
                        if (w == null) return;
                        by.put(w.id, w);
                    }
                    next.merge(w.id, rate / w.out.get(item), Math::max);
                });
                boolean same = next.keySet().equals(goes.keySet()) && next.entrySet().stream().allMatch(e -> Math.abs(goes.get(e.getKey()) - e.getValue()) < 1e-9 * (1 + e.getValue()));
                goes.clear();
                goes.putAll(next);
                if (same) break;
            }
            return goes;
        }

        // ---- building

        /** Puts the jobs in the list that bring the works up to what the stage wants. */
        void expand(Stage s) {
            for (String t : s.targets.isEmpty() ? new String[0] : s.targets.split(", ")) target.merge(t.split(" ")[0], Double.parseDouble(t.split(" ")[1]) / 60, Math::max);
            Map<String, Way> by = new LinkedHashMap<>();
            Map<String, Double> wanted = new LinkedHashMap<>(target);
            // What goes into building, beside the cards: plates and stone for machines
            if (stage > 1) wanted.merge("iron_ingot", 0.5, Double::sum);
            Map<String, Double> goes = needs(wanted, by);
            // Power for all of it, and steam for the power
            double draw = s.desks * MachineSpec.RECKONER.powerUse() + arms * 0.5;
            for (Map.Entry<String, Double> e : goes.entrySet()) {
                Way w = by.get(e.getKey());
                draw += e.getValue() / w.pace * w.power * 1.15;
            }
            if (stage > 0) {
                wanted.merge("~STEAM", draw / 60 * 100, Double::sum);
                goes = needs(wanted, by);
            }
            List<Job> out = new ArrayList<>();
            int more = (int) Math.ceil(draw * 1.1 / 60) - (int) engines;
            if (stage > 0 && more > 0) {
                Job j = job(s, more + " steam engines", Map.of("steam_engine", (double) more, "pipe", 4.0 * more, "line_post", (double) more), more * PLACE.get("steam_engine") + more * 6 * LAY);
                j.done = () -> engines += more;
                out.add(j);
            }
            // The ground first, then what stands on it
            List<String> order = new ArrayList<>(goes.keySet());
            Map<String, Integer> depth = new HashMap<>();
            for (String id : order) depth(id, by, depth);
            order.sort((a, b) -> depth.get(a) - depth.get(b));
            for (String id : order) {
                Way w = by.get(id);
                double lack = goes.get(id) * 1.05;
                String main = w.out.keySet().iterator().next();
                boolean fresh = true;
                for (Way h : ways.values()) if (h.out.containsKey(main) && h.in.keySet().stream().filter(k -> !k.equals("coal")).allMatch(w.in::containsKey)) {
                    lack -= h.built * h.pace * h.out.get(main) / w.out.get(main);
                    fresh &= h.built == 0;
                }
                int n = (int) Math.ceil(lack / w.pace - 1e-6);
                if (n <= 0) continue;
                Way into = ways.computeIfAbsent(id, k -> w);
                for (int at = 0; at < n; at += 6) {
                    int k = Math.min(6, n - at);
                    Job j = machines(s, w, k, goes.get(id) / w.pace, fresh && at == 0);
                    j.done = () -> {
                        into.built += k;
                        machines += k;
                    };
                    out.add(j);
                }
            }
            int desk = s.desks - (int) desks;
            if (desk > 0) {
                Job j = job(s, desk + " research desks", Map.of("reckoner", (double) desk, "swing_arm", 2.0 * desk, "stone_belt", 5.0 * desk, "line_post", (double) desk), desk * (PLACE.get("reckoner") + 8 * LAY));
                j.done = () -> desks = Math.max(desks, s.desks);
                out.add(j);
            }
            if (s.name.contains("foothold")) {
                // Nobody sets up a drill there before there is something to hide behind
                Job j = job(s, "the first turrets in the Nether", Map.of("bolt_turret", 6.0, clip(), 24.0), 6 * PLACE.get("bolt_turret"));
                j.done = () -> hotTurrets += 6;
                out.add(0, j);
            }
            if (!s.build.isEmpty()) {
                Map<String, Double> bill = new LinkedHashMap<>();
                for (String b : s.build.split(", ")) bill.put(b.split(" ")[1], Double.parseDouble(b.split(" ")[0]));
                Job j = job(s, s.name, bill, s.minutes * 60);
                j.done = () -> {
                    reached.putIfAbsent(s.name, time);
                    if (s.name.equals("trains through the fire")) crossing = true;
                    if (s.build.contains("hush_post")) hush += 3;
                };
                out.add(j);
            } else if (s.minutes > 0) {
                out.add(0, job(s, "looking round for " + s.name, Map.of(), s.minutes * 60));
            }
            jobs.addAll(out);
        }

        private int depth(String id, Map<String, Way> by, Map<String, Integer> known) {
            Integer d = known.get(id);
            if (d != null) return d;
            known.put(id, 0);
            int most = -1;
            for (String in : by.get(id).in.keySet()) for (Way o : by.values()) if (o.out.containsKey(in)) most = Math.max(most, depth(o.id, by, known));
            known.put(id, most + 1);
            return most + 1;
        }

        private Job job(Stage s, String what, Map<String, Double> bill, double hands) {
            Job j = new Job(what, s);
            j.lacks.putAll(bill);
            j.hands = hands * DITHER;
            return j;
        }

        /** Some machines of a kind with the arms, belts, poles and pipes they take. */
        private Job machines(Stage s, Way w, int n, double inUse, boolean fresh) {
            String m = w.machine;
            boolean chemistry = m.equals("mixer") || m.equals("still");
            double itemsIn = 0, itemsOut = 0;
            int kinds = 0;
            for (Map.Entry<String, Double> e : w.in.entrySet()) if (!e.getKey().startsWith("~")) {
                itemsIn += e.getValue() * w.pace;
                kinds++;
            }
            for (Map.Entry<String, Double> e : w.out.entrySet()) if (!e.getKey().startsWith("~")) itemsOut += e.getValue() * w.pace;
            boolean drill = m.equals("bore") || m.equals("burner_drill");
            double in = drill || kinds == 0 ? 0 : Math.max(Math.ceil(kinds / 2.0), Math.ceil(itemsIn / 0.83)), out = drill || itemsOut == 0 ? 0 : Math.ceil(itemsOut / 0.83);
            Map<String, Double> bill = new LinkedHashMap<>();
            bill.put(m, (double) n);
            double arm = (in + out) * n, belt = (kinds + itemsOut > 0 ? 5 : 0) * n + (fresh && !m.contains("pump") && !m.equals("boiler") ? TRUNK : 0);
            double pipe = chemistry ? 8 * n : m.equals("boiler") || m.equals("intake_pump") || m.equals("seep_jack") ? 6 * n + (fresh ? 16 : 0) : 0;
            String arms = engines > 0 || stage > 0 ? "swing_arm" : "burner_arm", belts = "stone_belt";
            if (arm > 0) bill.put(arms, arm);
            if (belt > 0) bill.put(belts, belt);
            if (pipe > 0) bill.put("pipe", pipe);
            if (w.power > 0 || arm > 0 && arms.equals("swing_arm")) bill.put("line_post", Math.ceil(n * 0.6));
            double place = PLACE.getOrDefault(m.endsWith("fabricator") ? "fabricator" : m, 15.0);
            Job j = job(s, n + " " + w.id.replace(" in a ", ": "), bill, n * place + (arm + belt + pipe) * LAY + (fresh ? chemistry ? NEW_CHEMISTRY : m.endsWith("fabricator") ? NEW_LINE : NEW_DRILLS : 0));
            this.arms += arm * Math.min(1, inUse);
            return j;
        }

        /** Breaks a thing that the works don't make down into what has to be made, dug or fetched. */
        private void take(Job j, String item, double n, int deep) {
            double had = Math.min(n, have(item));
            put(item, -had);
            n -= had;
            if (n <= 1e-9) return;
            if (lined(item) && !item.equals(byHand)) {
                j.lacks.merge(item, n, Double::sum);
                return;
            }
            if (deep > 14) throw new IllegalStateException(j.what + " never ends: " + item);
            Double near = NEARBY.get(item);
            if (near != null) {
                j.hands += n * near * (near > 10 ? 1 : DITHER);
                return;
            }
            Trip trip = trip(item);
            Recipe own = recipe(item);
            if (own != null && !own.fluidIn().isEmpty() && !chemistryRuns(own)) own = null;
            if (trip != null && own == null) {
                while (n > 0) {
                    j.hands += go(trip, item, j.what + " (" + j.stage.name + ")");
                    had = Math.min(n, have(item));
                    put(item, -had);
                    n -= had;
                }
                return;
            }
            if (own != null) {
                int makes = 1;
                for (Ing i : own.out()) if (bare(i.item()).equals(item)) makes = i.count();
                double goes = Math.ceil(n / makes);
                put(item, goes * makes - n);
                MachineSpec spec = own.category() == Category.CHEM ? MachineSpec.MIXER : own.category() == Category.REFINE ? MachineSpec.STILL : own.category() == Category.ECHO ? MachineSpec.ECHO_CHAMBER
                        : research.has("second_shift") ? MachineSpec.IRON_FABRICATOR : MachineSpec.STONE_FABRICATOR;
                if (own.category() == Category.SMELT) {
                    // A row of eight furnaces
                    j.shop += goes * 10 / 8;
                    take(j, "coal", goes / 8, deep + 1);
                } else if (Recipes.hand().contains(own)) {
                    // A click, and the pockets do it, at the pace of a stone fabricator; for a big pile the crafting table is quicker
                    double queue = goes * own.ticks() / 20 / MachineSpec.STONE_FABRICATOR.speed();
                    j.hands += queue <= LONG_QUEUE ? 1 : TABLE + goes * CRAFT;
                    if (queue <= LONG_QUEUE) j.queue += queue;
                } else {
                    j.shop += goes * own.ticks() / 20 / spec.speed();
                    j.hands += 6;
                }
                for (FluidAmount f : own.fluidIn()) j.lacks.merge("~" + f.fluid(), f.amount() * goes, Double::sum);
                for (Ing i : own.in()) take(j, bare(i.item()), i.count() * goes, deep + 1);
                return;
            }
            Vanilla.Item v = Vanilla.ALL.get("minecraft:" + item);
            if (v == null || v.from().isEmpty()) {
                wrong.add(clock(time) + ", " + j.stage.name + ": " + j.what + " takes " + item + ", which can't be had then");
                return;
            }
            double goes = Math.ceil(n / v.makes());
            put(item, goes * v.makes() - n);
            j.hands += TABLE / 2 + goes * CRAFT;
            for (Ing i : v.from()) take(j, bare(i.item()), i.count() * goes, deep + 1);
        }

        private static Trip trip(String item) {
            for (Trip t : TRIPS) if (t.brings.containsKey(item)) return t;
            return null;
        }

        /** Goes out and brings everything back; returns how long it takes. */
        private double go(Trip trip, String item, String why) {
            int times = tripped.merge(trip.name, 1, Integer::sum);
            trips.put(trip.name + " #" + times, clock(time) + " for " + item + ", for " + why);
            trip.brings.forEach((i, k) -> put(i, k));
            return 60 * (times == 1 ? trip.first : trip.again);
        }

        private boolean chemistryRuns(Recipe r) {
            for (FluidAmount f : r.fluidIn()) if (!lined("~" + f.fluid())) return false;
            for (Ing i : r.in()) if (!lined(bare(i.item())) && !NEARBY.containsKey(bare(i.item())) && trip(bare(i.item())) == null) return false;
            return r.category() == Category.CHEM && research.has("stirring_rods");
        }

        // ---- a second

        /** Plays until the bell is rung. */
        void play() {
            time = START;
            while (!reached.containsKey(plan.get(plan.size() - 1).name) && time < 120 * 3600) {
                if (jobs.isEmpty() && stage + 1 < plan.size()) {
                    Stage next = null;
                    for (int i = stage + 1; next == null && i < plan.size(); i++) next = plan.get(i);
                    if (next.after == null || research.has(next.after)) {
                        stage++;
                        began.put(next.name, time);
                        for (String t : next.research.isEmpty() ? new String[0] : next.research.split(" ")) ask(t);
                        expand(next);
                        if (next.build.isEmpty()) markWhenBuilt(next);
                    }
                }
                work();
                if ((int) time % STEP == 0) {
                    run();
                    study();
                }
                if ((int) time % 10 == 0) {
                    listen();
                    echo();
                }
                time++;
            }
        }

        private void markWhenBuilt(Stage s) {
            if (jobs.isEmpty()) {
                reached.put(s.name, time);
                return;
            }
            Job last = jobs.get(jobs.size() - 1);
            Runnable then = last.done;
            last.done = () -> {
                then.run();
                reached.put(s.name, time);
            };
        }

        /** Puts a subject on the list, after what it hangs on. */
        private void ask(String tech) {
            if (research.has(tech) || subjects.contains(tech)) return;
            Tech t = TechTree.byId(tech);
            if (t == null) throw new AssertionError("PaceChecks asks for a tech that is not there: " + tech);
            for (String n : t.needs()) ask(n);
            subjects.add(tech);
        }

        /** The player: gets things together for the next few jobs, and does the first that is ready. */
        private void work() {
            double[] sum = spent.computeIfAbsent(stage < 0 ? "start" : plan.get(stage).name, k -> new double[3]);
            if (busy > 0) {
                busy--;
                sum[0]++;
                return;
            }
            Job now = null;
            int seen = 0;
            for (Job j : jobs) {
                if (++seen > 5) break;
                if (!j.open) {
                    j.open = true;
                    Map<String, Double> bill = new LinkedHashMap<>(j.lacks);
                    j.lacks.clear();
                    bill.forEach((item, n) -> take(j, item, n, 0));
                }
                for (Iterator<Map.Entry<String, Double>> i = j.lacks.entrySet().iterator(); i.hasNext(); ) {
                    Map.Entry<String, Double> e = i.next();
                    double got = Math.min(e.getValue(), have(e.getKey()));
                    put(e.getKey(), -got);
                    if (e.getValue() - got < 1e-6) i.remove();
                    else e.setValue(e.getValue() - got);
                }
                j.shop -= seen == 1 ? 2 : 0;
                if (j.queue > 0 && seen == 1) j.queue--;
                if (now == null && j.hands > 0) now = j;
            }
            if (now != null) {
                now.hands--;
                sum[0]++;
            } else if (!jobs.isEmpty()) {
                sum[1]++;
                Job first = jobs.get(0);
                String lack = first.lacks.isEmpty() ? "the workshop" : first.lacks.keySet().iterator().next();
                waitedFor.merge(lack, 1.0, Double::sum);
                // Nothing better to do than to dig some
                if (have("coal") < 5) put("coal", 1 / DIG);
                else if (NEARBY.containsKey(lack)) put(lack, 1 / NEARBY.get(lack));
                // Nor to wait for ever for what can be made at the table
                if (++first.held > 90 && !first.lacks.isEmpty() && !lack.startsWith("~")) {
                    first.held = 0;
                    double n = first.lacks.remove(lack);
                    byHand = lack;
                    take(first, lack, n, 0);
                    byHand = null;
                }
            } else {
                sum[2]++;
            }
            for (Iterator<Job> i = jobs.iterator(); i.hasNext(); ) {
                Job j = i.next();
                if (!j.open || j.hands > 0 || j.shop > 0 || j.queue > 0 || !j.lacks.isEmpty()) continue;
                i.remove();
                j.done.run();
                break;
            }
        }

        private double cap(String item) {
            if (item.startsWith("~")) return 20_000;
            return item.endsWith("_card") ? 300 : Set.of("bell_cast", "motor", "frame", "logic_core", "swing_arm").contains(item) ? 60 : 400;
        }

        /** All machines for a second: who wants the same thing gets the same share of it. */
        private void run() {
            Map<String, Double> wanted = new HashMap<>();
            for (Way w : ways.values()) {
                w.use = 0;
                if (w.built == 0) continue;
                // A machine stops once there is enough of everything it makes; a still burns off what there is too much of
                boolean full = true;
                for (String o : w.out.keySet()) full &= have(o) >= cap(o);
                if (full) continue;
                w.use = w.power > 0 ? sat : 1;
                for (Map.Entry<String, Double> i : w.in.entrySet()) wanted.merge(i.getKey(), i.getValue() * w.pace * w.built * w.use * STEP * (w.machine.equals("echo_chamber") ? echo : 1), Double::sum);
            }
            // What no machine makes the player brings by the stack
            for (Map.Entry<String, Double> e : wanted.entrySet()) {
                Double near = NEARBY.get(e.getKey());
                if (have(e.getKey()) >= e.getValue() || lined(e.getKey())) continue;
                if (near == null) {
                    short_.merge(e.getKey(), 1.0, Double::sum);
                    Trip t = trip(e.getKey());
                    if (t != null && busy <= 0) busy += go(t, e.getKey(), "the machines");
                    continue;
                }
                put(e.getKey(), 64);
                busy += 64 * near + 10;
                chores.merge(e.getKey(), 64 * near + 10, Double::sum);
            }
            double draw = desks * 8 * (research.current != null ? 1 : 0) + arms * 0.4, noise = arms * 0.02;
            hotNoise = 0;
            boolean there = false;
            for (Way w : ways.values()) there |= w.nether && w.built > 0;
            // Crystals one way, cores and frames the other, until a train does it
            if (there && !crossing && (carried += STEP) > 1800) {
                carried = 0;
                busy += 300;
                chores.merge("carrying through the portal", 300.0, Double::sum);
            }
            for (Way w : ways.values()) {
                if (w.use == 0) continue;
                double share = 1;
                for (String i : w.in.keySet()) share = Math.min(share, have(i) / Math.max(1e-9, wanted.get(i)));
                w.use *= Math.max(0, share);
            }
            for (Way w : ways.values()) {
                if (w.use == 0) continue;
                double goes = w.pace * w.built * w.use * STEP * (w.machine.equals("echo_chamber") ? echo : 1);
                w.in.forEach((i, n) -> put(i, -n * goes));
                w.out.forEach((o, n) -> {
                    if (have(o) < cap(o) * 1.5) put(o, n * goes);
                    else spilt.merge(o, n * goes, Double::sum);
                    if (w.machine.equals("bore") || w.machine.equals("burner_drill")) dug.merge(o, goes, Double::sum);
                });
                draw += w.power * w.built * (sat > 0 ? w.use / sat : 1);
                if (w.nether) hotNoise += w.din * w.built * w.use;
                else noise += w.din * w.built * w.use;
                made += goes;
            }
            // The engines
            double steam = Math.min(have("~STEAM") / STEP, draw / 60 * 100);
            double can = Math.min(engines * 60, steam / 100 * 60);
            sat = draw <= 0 ? 1 : Math.min(1, can / draw);
            put("~STEAM", -Math.min(steam, can / 60 * 100) * STEP);
            noise += MachineSpec.STEAM_ENGINE.din() * can / 60;
            drawn = draw;
            loudest = noise;
        }

        private void study() {
            while (research.current == null && !subjects.isEmpty()) {
                String next = subjects.poll();
                if (research.has(next)) continue;
                if (!research.start(next)) throw new AssertionError(next + " can't be started");
                began.put(next, time);
            }
            if (research.current == null || desks == 0) return;
            Tech t = TechTree.byId(research.current);
            double units = desks * sat * 20 / t.ticks() * STEP;
            for (Map.Entry<String, Integer> c : t.cards().entrySet()) units = Math.min(units, have(bare(c.getKey())) / c.getValue());
            if (units <= 0) return;
            // Waiting for the first card of a new kind isn't thinking
            if (research.progress == 0) began.put(t.id(), time);
            for (Map.Entry<String, Integer> c : t.cards().entrySet()) put(bare(c.getKey()), -units * c.getValue());
            if (research.work(units)) finished.put(t.id(), time);
        }

        // ---- noise and who hears it

        private static final int SOUNDS = 4;
        /** They have been heard for the first time, and the player told. */
        private boolean warned;
        /** What the plants and the snow of a chunk soak up at most, as in skarn.DinData. */
        private static final double LAND = 5;
        private static final int[][] GROUNDS = {{0, 0}, {7, 2}, {-3, 7}, {-7, -2}, {3, -8}};

        /** Every ten seconds: the noise spreads, the nests listen, and may send an attack. */
        private void listen() {
            // Drills stand at the lodes, a few chunks off; the works take a chunk for every six machines
            double dig = 0;
            for (Way w : ways.values()) if (w.machine.equals("bore") || w.machine.equals("burner_drill")) dig += w.din * w.built * w.use;
            int chunks = Math.max(1, machines / 6), side = (int) Math.ceil(Math.sqrt(chunks));
            waking.timePassed(200);
            truce -= 10;
            double full = waking.fill(), heard = 0, stirs = Waking.wakesAt(time * 20), most = 0;
            double[] loud = new double[nests.size()];
            // Some of the ten seconds stand for all
            for (int k = 0; k < SOUNDS; k++) {
                for (int i = 1; i < 5; i++) din.add(GROUNDS[i][0], GROUNDS[i][1], dig * 20 / 4);
                for (int i = 0; i < chunks; i++) din.add(i % side - side / 2, i / side - side / 2, (loudest - dig) * 20 / chunks);
                for (int i = 0; i < hush && have("echo_crystal") > 5; i++) {
                    double left = MachineSpec.HUSH_POST.speed();
                    for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) left -= din.absorb(x, z, left);
                    // One second in four is reckoned with, but all ten are paid for
                    double ate = (MachineSpec.HUSH_POST.speed() - left) * 10 / SOUNDS / Echo.DIN_PER_CRYSTAL;
                    put("echo_crystal", -ate);
                    eaten += ate;
                }
                din.step();
                for (int i = 0; i < loud.length; i++) {
                    int[] n = nests.get(i);
                    double beside = 0;
                    for (int[] ear : new int[][] {{0, 0}, {1, 0}, {0, 1}, {1, 1}}) {
                        double here = din.at(n[0] + ear[0], n[1] + ear[1]);
                        beside = Math.max(beside, here);
                        if (here >= stirs) din.absorb(n[0] + ear[0], n[1] + ear[1], here * 0.25);
                    }
                    loud[i] = beside;
                }
            }
            for (int i = 0; i < loud.length; i++) {
                int[] n = nests.get(i);
                if (Math.hypot(n[0], n[1]) < 30) loud[i] += din.rumble(n[0], n[1]);
                heard = Math.max(heard, loud[i]);
                if (loud[i] < stirs) continue;
                most = Math.max(most, Waking.feels(loud[i]));
                fill += Waking.fills(Waking.feels(loud[i])) * 10;
            }
            waking.stir(most, 10);
            if ((int) time % 1800 == 0) noises.add(new double[] {time, loudest * 20, heard, waking.level});
            guard();
            if (!warned && fill > full * 0.4) {
                warned = true;
                truce = 300;
            }
            if (fill < full || truce > 0) return;
            long seed = random.nextLong();
            Waking.Wave w = waking.wave(fill, seed);
            fill = 0;
            truce = waking.pause(seed) / 20.0;
            double need = turretsFor(w);
            hits.add(new Hit(time, waking.level, w, need, turretsFor(w, 3), (int) guns(), health(w) / bolt() / 80 * 1.3, false));
            busy += holds(guns(), need);
            String clip = clip();
            put(clip, -Math.min(have(clip), health(w) / bolt() / 80 * 1.3));
            put("skarn_shard", w.chippers() / 7.0 + w.rams() * 2.5 + w.lobbers() * 2.5 + w.monoliths() * 8);
        }

        /** Whether the works turn out diamond clips. */
        private boolean cut() {
            return research.has("diamond_points") && lined("diamond_clip") && have("diamond_clip") > 20;
        }

        /** The same ten seconds in the Nether, where it echoes: that drives the chambers, and wakes the Cinder Skarn. */
        private void echo() {
            if (hotNoise <= 0 && hot.size() == 0) return;
            for (int i = 0; i < 10; i++) {
                hot.add(0, 0, hotNoise * 20 / 2);
                hot.add(1, 0, hotNoise * 20 / 2);
                hot.step();
            }
            echo = Echo.pace(Math.max(hot.at(0, 0), hot.at(1, 0)), true) * (1 + research.bonus(NetherBook.ECHO));
            if ((int) time % 1800 == 0) echoes.add(new double[] {time, hot.at(0, 0), echo});
            cinder.timePassed(200);
            hotTruce -= 10;
            double full = cinder.fill(), most = 0;
            for (int[] n : hotNests) {
                double loud = hot.at(n[0], n[1]) + (Math.hypot(n[0], n[1]) < 30 ? hot.rumble(n[0], n[1]) : 0);
                // They have only known these works for so long, but the world is as old as it is
                if (loud < Waking.wakesAt(time * 20)) continue;
                most = Math.max(most, Waking.feels(loud));
                hotFill += Waking.fills(Waking.feels(loud)) * 10;
            }
            cinder.stir(most, 10);
            double want = Math.min(120, Math.ceil(turretsFor(Waking.wave(Math.min(1, cinder.level + 0.04), cinder.fill(), 1)) * 1.25));
            int more = (int) (want - hotTurrets);
            boolean coming = false;
            for (Job j : jobs) coming |= j.what.endsWith("turrets in the Nether");
            if (more >= 2 && !coming && hotNoise > 0) {
                Job j = job(plan.get(stage), more + " turrets in the Nether", Map.of("bolt_turret", (double) more, clip(), 2.0 * more, "stone_belt", 3.0 * more, "swing_arm", (double) more), more * (PLACE.get("bolt_turret") + 4 * LAY));
                j.done = () -> hotTurrets += more;
                jobs.add(0, j);
            }
            if (hotFill < full || hotTruce > 0) return;
            long seed = random.nextLong();
            Waking.Wave w = cinder.wave(hotFill, seed);
            hotFill = 0;
            hotTruce = cinder.pause(seed) / 20.0;
            hits.add(new Hit(time, cinder.level, w, turretsFor(w), turretsFor(w, 3), (int) hotTurrets, health(w) / bolt() / 80 * 1.3, true));
            busy += holds(hotTurrets, turretsFor(w));
            put(clip(), -Math.min(have(clip()), health(w) / bolt() / 80 * 1.3));
            put("skarn_shard", w.chippers() / 7.0 + w.rams() * 2.5 + w.lobbers() * 2.5 + w.monoliths() * 8);
        }

        /** Seconds an attack costs: somebody has to go and mend, unless there are half as many turrets again as it takes and drones that put things back. */
        private double holds(double guns, double need) {
            return guns >= need * 1.5 && reached.containsKey("drones") ? ATTACK / 4 : ATTACK;
        }

        private String clip() {
            if (cut()) return "diamond_clip";
            return research.has("hard_points") ? first("iron_clip", "hard_clip") : first("stone_clip", "bolt_clip");
        }

        /** Damage of one bolt, with research. */
        double bolt() {
            return (cut() ? 10 : research.has("hard_points") ? 6 : 3) * (1 + research.bonus(TechTree.TURRET_DAMAGE));
        }

        /**
         * Crossbow turrets that hold a wave, and never fewer than four, for four sides. Two in five reach the side it comes to, and a large one
         * takes longer to arrive. This agrees with a simulation of the fight itself, turret by turret and Skarn by Skarn.
         */
        double turretsFor(Waking.Wave w) {
            return turretsFor(w, bolt());
        }

        private static double turretsFor(Waking.Wave w, double bolt) {
            return Math.max(4, health(w) / (bolt * 5 / 0.6) / 0.4 / (4 + w.size() / 60.0));
        }

        /** What stands there, in crossbow turrets: flames burn a whole crowd at once. */
        double guns() {
            return turrets + flames * 7;
        }

        /** Keeps a few more turrets than the next attack takes. */
        private void guard() {
            if (!research.has("deeper_bite") || fill <= 0 && hits.isEmpty()) return;
            for (Job j : jobs) if (j.what.endsWith(" turrets")) return;
            double want = Math.min(120, Math.ceil(turretsFor(Waking.wave(Math.min(1, waking.level + 0.04), waking.fill(), 1)) * 1.25));
            int more = (int) (want - guns());
            if (more < 2) return;
            if (research.has("burning_oil") && turrets >= 12 && flames < 8 && more > 5) {
                Job f = job(plan.get(stage), "2 flame turrets", Map.of("flame_turret", 2.0, "pipe", 30.0), 2 * 60);
                f.done = () -> flames += 2;
                jobs.add(0, f);
                return;
            }
            Job j = job(plan.get(stage), more + " turrets", Map.of("bolt_turret", (double) more, clip(), 2.0 * more, "stone_belt", 3.0 * more, "swing_arm", (double) more), more * (PLACE.get("bolt_turret") + 4 * LAY));
            j.done = () -> turrets += more;
            jobs.add(0, j);
        }
    }

    /** All the life in a wave. */
    private static double health(Waking.Wave w) {
        double[] tougher = {1, 1.7, 2.7, 3.9};
        return (w.chippers() * 6 + w.rams() * 44 + w.lobbers() * 22 + w.monoliths() * Math.min(1000 / tougher[w.grade()], 300)) * tougher[w.grade()];
    }

    private static String first(String... ids) {
        for (String id : ids) if (Recipes.byId(id) != null) return id;
        throw new AssertionError("none of " + Arrays.toString(ids));
    }

    private static String bare(String id) {
        return id.substring(id.indexOf(':') + 1);
    }

    private static String clock(double seconds) {
        return String.format("%d:%02d", (int) seconds / 3600, (int) seconds / 60 % 60);
    }

    // ---- what is printed and checked

    /** To the bell without more of the Nether than the reactor takes, and with all it has before the Colossus. */
    static void game() {
        Game plain = play(GAME, 30, 45);
        // Ten hours more of noise, and no beams, howlers or netherite clips reckoned with
        Game hot = play(BEYOND, 40, 60);
        nether(plain, hot);
        byHand();
    }

    /** @param longest hours until the bell. @param turrets crossbow turrets that an attack may take at most */
    private static Game play(List<Stage> plan, double longest, int turrets) {
        Game g = new Game(3, plan);
        g.play();
        StringBuilder out = new StringBuilder();
        out.append("      one player who never dawdles         begun   done  by hand  waiting for things  for research\n");
        for (Stage s : plan) {
            double[] t = g.spent.getOrDefault(s.name, new double[3]);
            out.append(String.format("      %-34s  %6s %6s  %5.0f m  %16.0f m  %10.0f m%n", s.name, g.began.containsKey(s.name) ? clock(g.began.get(s.name)) : "-",
                    g.reached.containsKey(s.name) ? clock(g.reached.get(s.name)) : "-", t[0] / 60, t[1] / 60, t[2] / 60));
        }
        g.trips.forEach((k, v) -> out.append("      trip: ").append(k).append(", ").append(v).append('\n'));
        out.append(String.format("      at the end: %d machines, %.0f steam engines, %.0f desks, %.0f crossbow and %.0f flame turrets; dug%s; burnt off%s%n", g.machines, g.engines, g.desks,
                g.turrets, g.flames, list(g.dug), list(g.spilt)));
        out.append("      subjects, minutes each:");
        for (Map.Entry<String, Double> e : g.finished.entrySet()) out.append(String.format(" %s %.0f", e.getKey(), (e.getValue() - g.began.get(e.getKey())) / 60));
        out.append("\n      noise a second (at the loudest nest):");
        for (double[] n : g.noises) if (n[0] % 3600 == 0) out.append(String.format(" %s %.0f (%.1f)", clock(n[0]), n[1], n[2]));
        if (g.research.has("diamond_points")) out.append(String.format("%n      diamond clips in store: %.0f; echo crystals eaten by hush posts: %.0f; carried through the portal by hand for %.0f minutes", g.have("diamond_clip"), g.eaten, g.chores.getOrDefault("carrying through the portal", 0.0) / 60));
        if (!g.echoes.isEmpty()) {
            out.append("\n      noise in the Nether works and the pace of an echo chamber:");
            for (double[] e : g.echoes) if (e[0] % 3600 == 0) out.append(String.format(" %s %.0f x%.1f", clock(e[0]), e[1], e[2]));
        }
        out.append("\n      ").append(g.hits.size()).append(" attacks:\n");
        for (int i = 0; i < g.hits.size(); i++) {
            Hit h = g.hits.get(i);
            if (i > 0 && i < g.hits.size() - 1 && i % 8 != 0 && (h.nether || h.wave.grade() == g.hits.get(i - 1).wave.grade())) continue;
            out.append(String.format("        %s: %d Skarn of grade %d, awake %.2f: takes %.0f turrets and %.0f clips, %.0f without any research; there are %d%s%n", clock(h.at), h.wave.size(),
                    h.wave.grade() + 1, h.level, h.need, Math.ceil(h.clips), h.bare, h.have, h.nether ? ", in the Nether" : ""));
        }
        System.out.print(out);

        List<String> wrong = new ArrayList<>(g.wrong);
        if (!g.reached.containsKey("the great bell")) wrong.add("the bell is never reached");
        double end = g.reached.getOrDefault("the great bell", 0.0) / 3600;
        if (end < 10 || end > longest) wrong.add(String.format("the whole game takes %.1f hours, not 10 to %.0f: see TechTree.PACE", end, longest));
        for (Stage s : plan) {
            if (!g.reached.containsKey(s.name)) continue;
            double m = (g.reached.get(s.name) - g.began.get(s.name)) / 60;
            if (m < 5) wrong.add(s.name + " is over at once: " + Math.round(m) + " minutes");
            if (m > 210) wrong.add(s.name + " takes absurdly long: " + Math.round(m) + " minutes");
        }
        g.finished.forEach((t, at) -> {
            if (at - g.began.get(t) > 90 * 60) wrong.add("finding out about " + t + " takes " + Math.round((at - g.began.get(t)) / 60) + " minutes");
        });
        // Attacks: not before one can have turrets, but not never either; and research has an answer before it is needed
        for (Hit h : g.hits) if (h.at > 5 * 3600 && h.have < h.need) wrong.add(String.format("at %s there are %d turrets and it takes %.0f%s", clock(h.at), h.have, h.need, h.nether ? ", in the Nether" : ""));
        if (g.hits.isEmpty()) wrong.add("nobody ever attacks");
        else if (g.hits.get(0).at < 2 * 3600 || g.hits.get(0).at > 8 * 3600) wrong.add("the first attack comes at " + clock(g.hits.get(0).at) + ", not between 2 and 8 hours");
        for (Hit h : g.hits) {
            if (h.need > turrets) wrong.add(String.format("at %s it takes %.0f turrets to hold %s", clock(h.at), h.need, h.wave));
            if (h.wave.grade() >= 1 && g.finished.getOrDefault("hard_points", 1e9) > h.at - 3600) wrong.add("grade 2 comes at " + clock(h.at) + ", less than an hour after better clips");
            if (h.wave.grade() >= 2 && g.finished.getOrDefault("burning_oil", 1e9) > h.at - 3600) wrong.add("grade 3 comes at " + clock(h.at) + ", less than an hour after the flame turret");
        }
        Check.count += plan.size() + g.finished.size() + g.hits.size();
        if (!wrong.isEmpty()) throw new AssertionError(wrong.size() + " wrong with the pace:\n  - " + String.join("\n  - ", wrong.subList(0, Math.min(30, wrong.size()))));
        return g;
    }

    /** The Nether opens when somebody has to go there anyway, leads somewhere within an evening, and what it gives is worth more than the same work at home. */
    private static void nether(Game plain, Game hot) {
        List<String> wrong = new ArrayList<>();
        double rods = hot.began.get("an ember reactor"), foot = hot.reached.getOrDefault("a foothold in the Nether", 1e9), cards = hot.reached.getOrDefault("echo cards", 1e9);
        double train = hot.reached.getOrDefault("trains through the fire", 1e9), metal = hot.reached.getOrDefault("the black metal", 1e9), bell = hot.reached.get("the great bell");
        double echo = hot.echoes.isEmpty() ? 0 : hot.echoes.get(hot.echoes.size() - 1)[2];
        System.out.printf("      the Nether: blaze rods are wanted at %s, a foothold stands at %s, echo cards come at %s, trains cross at %s, the black metal at %s; the bell at %s instead of %s%n", clock(rods),
                clock(foot), clock(cards), clock(train), clock(metal), clock(bell), clock(plain.reached.get("the great bell")));
        for (String t : new String[] {"hot_wind", "singing_glass"}) {
            double at = hot.finished.getOrDefault(t, 1e9);
            if (Math.abs(at - rods) > 3.5 * 3600) wrong.add(t + " is known at " + clock(at) + ", and the reactor wants blaze rods at " + clock(rods));
        }
        if (cards - foot > 3 * 3600) wrong.add("from the foothold to echo cards it takes " + clock(cards - foot));
        if (metal - cards > 8 * 3600) wrong.add("from echo cards to the black metal it takes " + clock(metal - cards));
        if (echo < 0.8 || echo > 4) wrong.add("an echo chamber in such works goes at " + echo);
        // What it gives against the same from home
        double trip = 16 / (25 * 60.0), bottled = 20.0 / Recipes.byId("bottled_blaze").ticks() * echo;
        if (bottled < trip * 4) wrong.add(String.format("a chamber makes %.3f blaze rods a second, a player who fetches them %.3f", bottled, trip));
        Recipe crystal = Recipes.byId("echo_crystal"), garden = Recipes.byId("crystal_garden");
        double each = crystal.in().stream().mapToInt(Ing::count).sum() / (double) crystal.out().get(0).count(), later = garden.in().stream().mapToInt(Ing::count).sum() / (double) garden.out().get(0).count();
        if (later > each * 0.75) wrong.add("the crystal garden saves too little: " + later + " for a crystal instead of " + each);
        if (MachineSpec.LAVA_ENGINE.powerMake() < 2 * MachineSpec.STEAM_ENGINE.powerMake()) wrong.add("a lava engine isn't worth a trip");
        // For one more hour of crystals a hush post should take away at least the noise of a good third of the works
        double swallowed = MachineSpec.HUSH_POST.speed(), crystals = swallowed * 60 / Echo.DIN_PER_CRYSTAL;
        if (crystals > 2.5) wrong.add(String.format("a hush post eats %.1f crystals a minute", crystals));
        double deep = Recipes.byId("deep_iron").out().get(0).count() * 1200.0 / Recipes.byId("deep_iron").ticks(), bore = 1200 * MachineSpec.BORE.speed() / MachineSpec.DRILL_TICKS;
        if (deep < 1.5 * bore) wrong.add(String.format("a deep drill brings up %.0f iron a minute, a bore %.0f", deep, bore));
        Check.count += 12;
        if (!wrong.isEmpty()) throw new AssertionError(wrong.size() + " wrong with the Nether's pace:\n  - " + String.join("\n  - ", wrong));
    }

    /** The pockets' queue is for odds and ends: whoever made the cards with it would sit there for days. */
    private static void byHand() {
        Map<String, Double> cards = new HashMap<>();
        for (Stage s : GAME) for (String t : s.research.isEmpty() ? new String[0] : s.research.split(" ")) {
            Tech tech = TechTree.byId(t);
            tech.cards().forEach((c, n) -> cards.merge(bare(c), (double) n * tech.units(), Double::sum));
        }
        double hours = 0;
        for (String c : new String[] {"brass_card", "verdigris_card", "iron_card"}) hours += cards.get(c) * seconds(c) / 3600;
        double brass = 60 / seconds("brass_card");
        System.out.printf("      by hand: a brass card every %.0f seconds, %.0f hours for the first three kinds of cards%n", seconds("brass_card"), hours);
        Check.that(hours > 30, "the first three kinds of cards could be made in one's pockets, in " + hours + " hours");
        Check.that(brass < 12, "a player alone makes " + brass + " brass cards a minute, as good as a line of machines");
        Check.that(seconds("burner_arm") < 30 && seconds("stone_belt") < 30, "small things are quick to make: " + seconds("burner_arm") + " and " + seconds("stone_belt"));
    }

    /** In the pockets' queue, with all parts that are missing; ingots, glass and the like are there. */
    private static double seconds(String item) {
        Recipe r = Recipes.all().stream().filter(x -> x.category() == Category.CRAFT && x.out().get(0).item().equals("clamorworks:" + item)).findFirst().orElse(null);
        if (r == null) return 0;
        double sum = r.ticks() / 20.0 / MachineSpec.STONE_FABRICATOR.speed();
        for (Ing i : r.in()) if (i.item().startsWith("clamorworks:")) sum += i.count() * seconds(bare(i.item()));
        return sum / r.out().get(0).count();
    }

    private static String list(Map<String, Double> m) {
        StringBuilder out = new StringBuilder();
        m.forEach((k, v) -> out.append(String.format(" %s %,.0f", k, v)));
        return out.toString();
    }

    /** What nothing is made of is there to be placed, worn, thrown, driven, burnt or fed to something. */
    private static final Set<String> ENDS = Set.of("""
            arc_kiln bell_cast blast_charge blast_shell blue_cable bolt_turret bore bright_cell buffer_tag buggy bulk_arm burner_arm burner_drill
            calculator chain_signal comparer constant_board crawler diamond_clip diamond_dive diamond_divider diamond_fabricator diamond_plenty_plate
            diamond_quiet_plate diamond_swift_plate diamond_thrifty_plate drone_radio drone_tower drum drum_acid drum_crude drum_grease drum_heavy
            drum_light drum_vapor drum_water ember_cell ember_reactor ember_shell engine fire_flask flame_lance flame_turret flywheel fuel_brick
            great_bell gun_car heat_exchanger high_speed_rail intake_pump iron_dive iron_divider ledger_board lens_turret line_post listening_post
            long_arm long_gun long_shell mixer pipe_dive plan_book plug_big_cell plug_dock plug_hush plug_night plug_pulse plug_runner plug_shield
            plug_spring plug_sun plug_zapper pump pylon reckoner repair_kit scatter_gun scatter_shell seep_jack sensor slow_charge spanner station_post
            still stone_dive stone_divider store_tag sunplate swarm_charge swivel_mount takedown_marker tank tank_car tuning_mast turbine upgrade_marker
            walker yellow_cable
            crystal_clapper deep_drill drum_lava echo_chamber echo_gate echo_relay gun_wagon howler hush_post lode_ancient lode_glow lode_quartz netherite_belt
            netherite_clip netherite_dive netherite_divider netherite_fabricator plug_cinder plug_echo skyship tuned_monolith tuned_ram tuner
            """.trim().split("\\s+"));

    /** Vanilla things that take a trip: none for what is open from the start, never the End, and a list of what sends one where, and for what. */
    static void trips() {
        List<String> wrong = new ArrayList<>();
        Set<String> used = new HashSet<>();
        Map<String, Map<String, Set<String>>> who = new LinkedHashMap<>();
        for (Recipe r : Recipes.all()) {
            Deque<String> open = new ArrayDeque<>();
            Set<String> seen = new HashSet<>();
            for (Ing i : r.in()) {
                used.add(i.item());
                open.add(i.item());
            }
            while (!open.isEmpty()) {
                String id = open.poll();
                if (!seen.add(id)) continue;
                for (Trip t : TRIPS) {
                    if (!t.brings.containsKey(bare(id)) || id.startsWith("clamorworks:")) continue;
                    if (r.tech() == null && r.category() == Category.CRAFT) wrong.add(r.id() + " is open from the start, but takes " + t.name + " for " + bare(id));
                    if (t.name.equals("the End")) wrong.add(r.id() + " takes a trip to the End for " + bare(id));
                    who.computeIfAbsent(t.name, k -> new LinkedHashMap<>()).computeIfAbsent(bare(id), k -> new LinkedHashSet<>()).add(r.tech() == null ? r.id() : r.tech());
                }
                if (r.tech() == null && Set.of("string", "leather", "gunpowder", "slime_ball").contains(bare(id)) && r.category() == Category.CRAFT) {
                    wrong.add(r.id() + " is open from the start, but takes hunting for " + bare(id));
                }
                Vanilla.Item v = Vanilla.ALL.get(id);
                if (v != null) for (Ing i : v.from()) open.add(i.item());
            }
        }
        for (Tech t : TechTree.all()) used.addAll(t.cards().keySet());
        who.forEach((trip, things) -> System.out.println("      " + trip + ": " + things));
        List<String> idle = new ArrayList<>();
        for (String id : Recipes.items()) if (!used.contains(id) && !ENDS.contains(bare(id))) idle.add(bare(id));
        // A note, not a mistake: whoever adds something knows what it is for
        if (!idle.isEmpty()) System.out.println("      nothing is made of these. Fine if they are placed, worn, thrown, burnt or fed to something, else a dead end: " + idle);
        Check.count += Recipes.all().size();
        if (!wrong.isEmpty()) throw new AssertionError(wrong.size() + " wrong with what recipes take:\n  - " + String.join("\n  - ", wrong));
    }

    private PaceChecks() {}
}
