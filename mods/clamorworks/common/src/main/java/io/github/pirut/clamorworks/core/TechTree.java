package io.github.pirut.clamorworks.core;

import io.github.pirut.clamorworks.core.book.Book;
import io.github.pirut.clamorworks.core.book.DroneBook;
import io.github.pirut.clamorworks.core.book.GearBook;
import io.github.pirut.clamorworks.core.book.NetherBook;
import io.github.pirut.clamorworks.core.book.RailBook;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * All research. What a tech unlocks is written at the recipe ({@link Recipe#tech()}); what it improves is in {@link Tech#bonus()},
 * as fractions that add up (0.2 = 20 percent more).
 */
public final class TechTree {
    /** Arms swing this much faster. */
    public static final String ARM_SPEED = "arm_speed";
    /** Steps, not a fraction: with each, every arm carries more at a swing. See {@link Hand}. */
    public static final String ARM_LOAD = "arm_load";
    /** Drills and bores bring up this much more for the same richness. */
    public static final String BORE_YIELD = "bore_yield";
    /** Turrets hit this much harder. */
    public static final String TURRET_DAMAGE = "turret_damage";
    /** Wool and carpets soak up this much more noise. */
    public static final String FELT = "felt";
    /** Machines work this much faster, for no more power. */
    public static final String WORK_SPEED = "work_speed";
    /** Tuning plates are this much better at what they are for. */
    public static final String PLATES = "plates";
    /** Machines are quieter: their noise is divided by one and this. */
    public static final String HUSH = "hush";
    /** Batteries hold, and solar panels make, this much more. */
    public static final String BATTERY = "battery", SUN = "sun";
    /** Every bonus there is. A system with one of its own adds it here. */
    public static final Set<String> BONUSES = Set.of(ARM_SPEED, ARM_LOAD, BORE_YIELD, TURRET_DAMAGE, FELT, WORK_SPEED, PLATES, HUSH, BATTERY, SUN,
            GearBook.GUN_DAMAGE, GearBook.GUN_SPEED, GearBook.LONG_REACH, DroneBook.DRONE_SPEED, DroneBook.DRONE_LOAD,
            RailBook.TRAIN_SPEED, RailBook.TRAIN_PULL, RailBook.TRAIN_BRAKE, NetherBook.PORTAL_RAIL, NetherBook.BEAM, NetherBook.ECHO,
            NetherBook.GATE_COST, NetherBook.SEAM_FINDER, NetherBook.HOWL, NetherBook.GUARD);

    private static final Map<String, Tech> BY_ID = new LinkedHashMap<>();
    private static final List<Tech> ALL;
    /** Endless techs, and how much dearer each round is than the last. */
    private static final Map<String, Double> ENDLESS = new LinkedHashMap<>();
    /** Techs that are done by a deed: what it is. */
    private static final Map<String, String> DEEDS = new LinkedHashMap<>();
    /**
     * One knob for how long a whole game takes: the units written in the lists are times this, but for the first few steps of ten or less.
     * PaceChecks plays a game and prints the hours.
     */
    private static final double PACE = 2.5;
    /** No round takes more units than this. */
    private static final int MOST_UNITS = 20_000;

    static {
        // Brass cards only: an evening by hand.
        add("opening_bars", "Opening Bars", "One belt in, three belts out. The works find a rhythm.",
                "stone_divider", "", "brass", 5, 60, "", 0, 2);
        add("under_the_boards", "Under the Boards", "Let a belt duck below whatever is in its way.",
                "stone_dive", "opening_bars", "brass", 8, 80, "", 2, 0);
        add("deeper_bite", "A Deeper Bite", "A powered bore takes a wider mouthful of the lode, and says so loudly.",
                "bore", "opening_bars", "brass", 10, 80, "", 1, 3);
        add("spare_elbow", "The Spare Elbow", "An extra joint lets an arm reach over its neighbour.",
                "long_arm", "opening_bars", "brass", 8, 80, "", 2, 1);
        add("soft_walls", "Soft Walls", "Wool on the walls, packed so that it drinks more of the noise. What the rock cannot hear, it sleeps through.",
                "minecraft:white_wool", "opening_bars", "brass", 10, 80, "felt 0.1", 2, 5);
        add("carbon_bath", "Carbon Bath", "Iron that sat long enough in hot coal stops bending.",
                "steel_ingot", "deeper_bite", "brass", 16, 100, "", 2, 3);
        add("millstones", "Millstones", "Grind stone to sand, and never dig a beach again.",
                "minecraft:sand", "deeper_bite", "brass", 12, 90, "", 2, 4);
        add("honest_patina", "Honest Patina", "Copper that has seen some weather holds a finer punch.",
                "verdigris_card", "deeper_bite", "brass", 18, 110, "", 2, 2);
        add("hard_points", "Hard Points", "Steel tips for the bolts, for visitors made of rock.",
                "hard_clip", "carbon_bath soft_walls", "brass", 26, 120, "turret_damage 0.15", 3, 6);

        // Verdigris.
        add("turning_force", "Turning Force", "Wind a coil round a steel heart and it will not sit still.",
                "motor", "carbon_bath honest_patina", "brass verdigris", 24, 140, "", 3, 2);
        add("long_wires", "Long Wires", "Steel towers carry the hum across a valley.",
                "pylon", "carbon_bath honest_patina", "brass verdigris", 20, 140, "", 3, 3);
        add("heavy_type", "Heavy Type", "Cards stamped from plate, for thoughts with some weight to them.",
                "iron_card", "carbon_bath honest_patina millstones", "brass verdigris", 32, 150, "", 3, 4);
        add("steady_hands", "Steady Hands", "A motor at the wrist. The arm stops trembling and starts hurrying.",
                "quick_arm", "turning_force spare_elbow", "brass verdigris", 36, 160, "arm_speed 0.15", 4, 1);
        add("iron_stride", "Iron Stride", "Stone rolls. Iron runs. Belts at twice the pace.",
                "iron_belt", "turning_force under_the_boards", "brass verdigris", 45, 160, "", 4, 0);

        // Iron.
        add("second_shift", "Second Shift", "A fabricator that keeps going while the first one rests.",
                "iron_fabricator", "turning_force heavy_type", "brass verdigris iron", 40, 200, "", 5, 3);
        add("two_at_a_time", "Two at a Time", "Why go back for the second one? Every arm carries one more.",
                "swing_arm", "steady_hands second_shift", "brass verdigris iron", 60, 220, "arm_load 1", 6, 1);
        add("black_water", "Black Water", "Something thick and dark wells up from below. Boil it and see.",
                "still", "turning_force heavy_type", "brass verdigris iron", 50, 200, "", 4, 3);
        add("white_heat", "White Heat", "No fire, no smoke: only a spark too bright to look at.",
                "arc_kiln", "long_wires heavy_type", "brass verdigris iron", 55, 210, "", 4, 4);
        add("sun_and_wheel", "Sun and Wheel", "Catch the day on glass and keep it spinning through the night.",
                "flywheel", "long_wires turning_force", "brass verdigris", 50, 180, "", 5, 1);
        add("harder_teeth", "Harder Teeth", "New drill crowns leave less of the lode behind as dust.",
                "burner_drill", "hard_points heavy_type", "brass verdigris iron", 60, 220, "bore_yield 0.15", 5, 5);
        add("stirring_rods", "Stirring Rods", "Glass, paddles and patience turn tar into something useful.",
                "mixer", "black_water", "brass verdigris iron", 60, 230, "", 5, 2);
        add("spun_wool", "Spun Wool", "Threads of resin, matted thicker than any fleece. No sheep involved.",
                "minecraft:white_wool", "stirring_rods soft_walls", "brass verdigris iron", 65, 230, "felt 0.25", 6, 6);
        add("sour_bath", "Sour Bath", "A sharp bath that draws gold from copper and red salt from sulfur.",
                "sulfur", "stirring_rods", "brass verdigris iron", 70, 240, "", 6, 2);
        add("tar_press", "Tar Press", "Cards pressed from resin and tar. They smell of roads.",
                "tar_card", "stirring_rods second_shift", "brass verdigris iron", 75, 250, "", 6, 3);

        // Tar.
        add("second_cut", "The Second Cut", "Run the still slow for tar, or steam it for vapor.",
                "tar", "tar_press", "verdigris iron tar", 70, 260, "", 7, 3);
        add("counting_house", "Counting House", "Relays by the dozen behind one pane of glass, and now they count.",
                "logic_core", "sour_bath tar_press", "verdigris iron tar", 90, 280, "", 7, 2);
        add("the_big_scoop", "The Big Scoop", "A dozen at a swing. Trains stop waiting.",
                "bulk_arm", "two_at_a_time counting_house", "verdigris iron tar", 95, 290, "", 8, 1);
        add("bottled_thunder", "Bottled Thunder", "Acid, copper and a lid that had better be tight.",
                "cell", "sour_bath sun_and_wheel", "brass verdigris iron", 90, 280, "", 7, 1);
        add("good_bones", "Good Bones", "Steel ribs, light enough for one person to lift.",
                "frame", "tar_press white_heat", "verdigris iron tar", 95, 280, "", 7, 4);
        add("volt_press", "Volt Press", "A card that holds a charge remembers more than holes.",
                "volt_card", "counting_house bottled_thunder good_bones", "verdigris iron tar", 110, 320, "", 8, 3);

        // Volt.
        add("cut_and_polished", "Cut and Polished", "Diamond rails. Nothing else on the works keeps up.",
                "diamond_belt", "volt_press iron_stride", "verdigris iron tar volt", 120, 360, "", 10, 1);
        add("arms_full", "Arms Full", "Three to a hand, and the scoop piled high.",
                "bulk_arm", "the_big_scoop volt_press", "iron tar volt", 130, 380, "arm_load 1", 9, 1);
        add("third_shift", "Third Shift", "The fabricator that makes the others look like they are thinking about it.",
                "diamond_fabricator", "volt_press", "iron tar volt", 130, 380, "", 9, 3);
        add("burning_glass", "Burning Glass", "Gather enough light in one point and rock runs like wax.",
                "lens_turret", "volt_press hard_points", "verdigris iron tar volt", 120, 360, "turret_damage 0.2", 9, 5);
        add("star_press", "Star Press", "Ground Skarn glitters in the punch holes. It still hums.",
                "star_card", "volt_press harder_teeth", "iron tar volt", 150, 420, "bore_yield 0.2", 9, 4);

        // Star.
        add("perfect_pitch", "Perfect Pitch", "Know the note the rock sleeps to, and the one that shatters it.",
                "tuning_fork", "burning_glass star_press spun_wool", "tar volt star", 110, 480,
                "turret_damage 0.35, felt 0.3, arm_speed 0.2", 10, 6);
        add("diamond_points", "Diamond Points", "The rock that walks is hard. This is harder, and has a splinter of it in the tip.",
                "diamond_clip", "star_press burning_glass", "iron tar volt star", 120, 420, "", 10, 5);
        add("bell_metal", "Bell Metal", "Copper, gold and a pinch of Skarn, poured slowly.",
                "bell_cast", "star_press third_shift", "iron tar volt star", 120, 520, "", 10, 3);
        add("the_great_bell", "The Great Bell", "One clear note, loud enough to tell the whole land it may rest.",
                "great_bell", "bell_metal cut_and_polished", "brass verdigris iron tar volt star", 150, 600, "", 11, 2);

        for (Book b : Book.ALL) b.techs(TechTree::add);

        ALL = inOrder();
    }

    /** Books may hang a tech on one of a later book, so sort: each goes after the ones it needs, and otherwise they stay as written. */
    private static List<Tech> inOrder() {
        Map<String, Tech> out = new LinkedHashMap<>();
        while (out.size() < BY_ID.size()) {
            int before = out.size();
            // A need that does not exist is left for the checks to complain about.
            for (Tech t : BY_ID.values()) {
                if (t.needs().stream().allMatch(n -> out.containsKey(n) || !BY_ID.containsKey(n))) out.putIfAbsent(t.id(), t);
            }
            if (out.size() > before) continue;
            List<String> stuck = new ArrayList<>(BY_ID.keySet());
            stuck.removeAll(out.keySet());
            throw new IllegalStateException("techs that need each other in a circle, or hang on one: " + stuck);
        }
        return List.copyOf(out.values());
    }

    /** Every tech comes after the ones it needs. */
    public static List<Tech> all() {
        return ALL;
    }

    /** Null when there is none. */
    public static Tech byId(String id) {
        return BY_ID.get(id);
    }

    /** Called by a book after adding a tech: it can be researched again and again, each round {@code growth} times as dear, its bonus adding up. */
    public static void endless(String id, double growth) {
        if (!BY_ID.containsKey(id) || growth <= 1) throw new IllegalArgumentException(id);
        ENDLESS.put(id, growth);
    }

    /** Called by a book: a step that is done by a deed, not with cards. */
    public static void deed(String id, String name, String blurb, String icon, String needs, String what, int x, int y) {
        add(id, name, blurb, icon, needs, "", 0, 0, "", x, y);
        DEEDS.put(id, what);
    }

    /** What somebody has to do for this step, in English; null if it is one for cards. */
    public static String deed(String id) {
        return DEEDS.get(id);
    }

    /** True for a tech that never ends. */
    public static boolean endless(String id) {
        return ENDLESS.containsKey(id);
    }

    /** Units it takes to do a tech that has been finished {@code level} times. */
    public static int units(Tech t, int level) {
        Double growth = ENDLESS.get(t.id());
        return growth == null || level <= 0 ? t.units() : (int) Math.min(MOST_UNITS, Math.round(t.units() * Math.pow(growth, level)));
    }

    /** What every ring of the great bell adds to a bonus, for good. */
    public static double ring(String key) {
        return key.equals(WORK_SPEED) || key.equals(BORE_YIELD) ? 0.02 : 0;
    }

    private static void add(String id, String name, String blurb, String icon, String needs, String cards, int units, int ticks,
                            String bonus, int x, int y) {
        Map<String, Integer> eats = new LinkedHashMap<>();
        if (!cards.isEmpty()) for (String c : cards.split(" ")) eats.merge("clamorworks:" + c + "_card", 1, Integer::sum);
        Map<String, Double> gives = new LinkedHashMap<>();
        if (!bonus.isEmpty()) for (String b : bonus.split(", ")) gives.put(b.split(" ")[0], Double.parseDouble(b.split(" ")[1]));
        List<String> after = needs.isEmpty() ? List.of() : List.of(needs.split(" "));
        if (BY_ID.containsKey(id)) throw new IllegalStateException("two techs called " + id);
        BY_ID.put(id, new Tech(id, name, blurb, icon.indexOf(':') < 0 ? "clamorworks:" + icon : icon, after,
                Collections.unmodifiableMap(eats), units <= 10 ? units : (int) Math.round(units * PACE / 5) * 5, ticks, Collections.unmodifiableMap(gives), x, y));
    }

    private TechTree() {}
}
