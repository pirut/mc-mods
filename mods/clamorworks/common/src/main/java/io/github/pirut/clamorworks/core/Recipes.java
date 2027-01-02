package io.github.pirut.clamorworks.core;

import io.github.pirut.clamorworks.core.book.Book;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Everything the machines can make. */
public final class Recipes {
    /** Our own items and blocks that appear in recipes; any other name below is a vanilla one. */
    private static final Set<String> OWN = new HashSet<>(Arrays.asList((
            "stone_belt iron_belt diamond_belt stone_dive iron_dive diamond_dive stone_divider iron_divider diamond_divider "
            + "burner_arm swing_arm long_arm quick_arm bulk_arm line_post pylon pipe tank "
            + "burner_drill bore arc_kiln stone_fabricator iron_fabricator diamond_fabricator mixer still intake_pump seep_jack "
            + "boiler steam_engine sunplate flywheel reckoner great_bell bolt_turret lens_turret "
            + "cog wire_coil relay logic_core steel_blend steel_ingot motor tar resin sulfur cell frame bolt_clip hard_clip diamond_clip skarn_shard "
            + "brass_card verdigris_card iron_card tar_card volt_card star_card bell_cast spanner tuning_fork").split(" ")));

    private static final Map<String, Recipe> BY_ID = new LinkedHashMap<>();
    private static final Map<Category, List<Recipe>> BY_CATEGORY = new EnumMap<>(Category.class);
    private static final List<Recipe> ALL;
    private static final List<Recipe> HAND;

    static {
        // What an arc kiln makes. Any furnace does the same; steel has its own furnace recipes in the data files.
        smelt("iron_ingot", null, 95, "1 raw_iron", "1 iron_ingot");
        smelt("copper_ingot", null, 80, "1 raw_copper", "1 copper_ingot");
        smelt("gold_ingot", null, 125, "1 raw_gold", "1 gold_ingot");
        smelt("stone", null, 55, "1 cobblestone", "1 stone");
        smelt("glass", null, 75, "1 sand", "1 glass");
        smelt("steel_ingot", "carbon_bath", 130, "1 steel_blend", "1 steel_ingot");

        // Parts.
        craft("cog", null, 40, "3 iron_ingot, 1 coal", "4 cog");
        craft("wire_coil", null, 36, "3 copper_ingot, 1 stone", "5 wire_coil");
        craft("relay", null, 70, "4 wire_coil, 1 cog, 1 coal", "2 relay");
        craft("steel_blend", "carbon_bath", 50, "3 iron_ingot, 2 coal", "2 steel_blend");
        craft("sand", "millstones", 45, "2 stone", "3 sand");
        craft("motor", "turning_force", 130, "1 steel_ingot, 3 cog, 5 wire_coil", "1 motor");
        craft("logic_core", "counting_house", 220, "4 relay, 2 glass, 2 resin, 1 gold_ingot", "1 logic_core");
        craft("frame", "good_bones", 260, "4 steel_ingot, 5 copper_ingot, 3 resin, 2 glass", "1 frame");

        // Punch cards.
        craft("brass_card", null, 110, "3 copper_ingot, 1 iron_ingot, 1 coal", "2 brass_card");
        craft("verdigris_card", "honest_patina", 150, "2 pipe, 1 relay, 2 wire_coil", "2 verdigris_card");
        craft("iron_card", "heavy_type", 210, "3 steel_ingot, 3 cog, 2 glass", "3 iron_card");
        craft("tar_card", "tar_press", 300, "4 tar, 3 resin, 3 sulfur, 2 motor", "3 tar_card");
        craft("volt_card", "volt_press", 420, "3 cell, 2 motor, 1 logic_core, 1 frame", "3 volt_card");
        craft("star_card", "star_press", 600, "4 skarn_shard, 2 logic_core, 2 cell, 2 gold_ingot, 1 frame", "3 star_card");

        // Belts, arms, wires and pipes.
        craft("stone_belt", null, 50, "4 cobblestone, 2 cog, 1 copper_ingot", "10 stone_belt");
        craft("stone_divider", "opening_bars", 60, "2 stone_belt, 3 cog, 1 relay", "1 stone_divider");
        craft("stone_dive", "under_the_boards", 70, "4 stone_belt, 8 cobblestone, 1 cog", "2 stone_dive");
        craft("iron_belt", "iron_stride", 60, "5 iron_ingot, 3 cog, 1 steel_ingot", "6 iron_belt");
        craft("iron_dive", "iron_stride", 90, "5 iron_belt, 6 stone, 2 steel_ingot", "2 iron_dive");
        craft("iron_divider", "iron_stride", 90, "2 iron_belt, 2 relay, 1 motor", "1 iron_divider");
        craft("diamond_belt", "cut_and_polished", 120, "3 diamond, 3 resin, 2 motor", "8 diamond_belt");
        craft("diamond_dive", "cut_and_polished", 140, "5 diamond_belt, 8 stone, 1 diamond, 1 frame", "2 diamond_dive");
        craft("diamond_divider", "cut_and_polished", 140, "2 diamond_belt, 2 motor, 1 diamond, 1 logic_core", "1 diamond_divider");
        craft("burner_arm", null, 50, "2 cog, 2 stick, 1 iron_ingot", "1 burner_arm");
        craft("swing_arm", null, 70, "3 cog, 2 stick, 1 relay, 1 copper_ingot", "2 swing_arm");
        craft("long_arm", "spare_elbow", 60, "1 swing_arm, 4 copper_ingot, 3 stick", "1 long_arm");
        craft("quick_arm", "steady_hands", 90, "2 swing_arm, 3 relay, 1 motor", "2 quick_arm");
        craft("bulk_arm", "the_big_scoop", 200, "2 quick_arm, 3 steel_ingot, 2 diamond, 1 logic_core", "1 bulk_arm");
        craft("line_post", null, 40, "3 stick, 2 wire_coil, 1 copper_ingot", "3 line_post");
        craft("pylon", "long_wires", 110, "8 wire_coil, 6 iron_bars, 3 steel_ingot, 1 lightning_rod", "2 pylon");
        craft("pipe", null, 36, "3 copper_ingot, 1 iron_ingot", "5 pipe");
        craft("tank", "black_water", 130, "2 cauldron, 6 glass, 4 steel_ingot, 3 pipe", "1 tank");

        // Machines.
        craft("burner_drill", null, 90, "1 furnace, 1 hopper, 3 copper_ingot, 2 cog", "1 burner_drill");
        craft("bore", "deeper_bite", 240, "4 piston, 3 relay, 2 iron_block, 1 hopper", "1 bore");
        craft("arc_kiln", "white_heat", 260, "1 blast_furnace, 16 wire_coil, 7 steel_ingot, 4 relay", "1 arc_kiln");
        craft("stone_fabricator", null, 120, "1 crafting_table, 4 cobblestone, 2 cog, 2 relay", "1 stone_fabricator");
        craft("iron_fabricator", "second_shift", 200, "1 stone_fabricator, 2 iron_block, 3 steel_ingot, 2 motor", "1 iron_fabricator");
        craft("diamond_fabricator", "third_shift", 420, "1 iron_fabricator, 8 diamond, 4 cell, 3 logic_core, 2 frame", "1 diamond_fabricator");
        craft("mixer", "stirring_rods", 220, "2 cauldron, 5 pipe, 5 steel_ingot, 2 motor", "1 mixer");
        craft("still", "black_water", 320, "2 cauldron, 1 blast_furnace, 14 pipe, 9 steel_ingot", "1 still");
        craft("intake_pump", null, 60, "3 pipe, 2 cog, 1 bucket", "1 intake_pump");
        craft("seep_jack", "black_water", 240, "3 piston, 7 pipe, 5 steel_ingot, 2 motor", "1 seep_jack");
        craft("boiler", null, 90, "1 cauldron, 1 campfire, 4 stone, 3 pipe", "1 boiler");
        craft("steam_engine", null, 160, "1 cauldron, 1 iron_block, 3 pipe, 2 cog", "1 steam_engine");
        craft("sunplate", "sun_and_wheel", 120, "7 glass, 6 copper_ingot, 2 relay, 1 steel_ingot", "1 sunplate");
        craft("flywheel", "sun_and_wheel", 240, "12 stone, 10 steel_ingot, 5 cog, 2 motor", "1 flywheel");
        craft("reckoner", null, 150, "1 crafting_table, 3 relay, 2 cog, 2 glass", "1 reckoner");
        craft("great_bell", "the_great_bell", 1800,
                "48 steel_ingot, 30 frame, 24 skarn_shard, 24 copper_block, 16 motor, 12 logic_core", "1 great_bell");
        craft("bell_cast", "bell_metal", 500, "12 copper_ingot, 4 tar, 2 skarn_shard, 1 gold_ingot, 1 frame", "1 bell_cast");

        // Defence and quiet.
        craft("spun_wool", "spun_wool", 60, "3 resin, 2 sand", "5 white_wool");
        craft("bolt_turret", null, 140, "1 barrel, 1 iron_block, 3 cog, 2 copper_ingot", "1 bolt_turret");
        craft("lens_turret", "burning_glass", 320, "10 glass, 4 cell, 3 frame, 2 logic_core, 1 motor", "1 lens_turret");
        craft("bolt_clip", null, 40, "2 iron_ingot, 1 copper_ingot, 1 coal", "4 bolt_clip");
        craft("hard_clip", "hard_points", 70, "3 bolt_clip, 1 steel_ingot, 1 coal", "3 hard_clip");
        craft("diamond_clip", "diamond_points", 110, "3 hard_clip, 1 diamond, 2 skarn_shard", "3 diamond_clip");

        // Tools.
        craft("spanner", null, 40, "3 iron_ingot, 1 copper_ingot, 1 stick", "1 spanner");
        craft("tuning_fork", null, 40, "3 iron_ingot, 1 relay", "1 tuning_fork");

        // Mixer.
        mix(Category.CHEM, "resin", "stirring_rods", 70, "2 tar", "80 VAPOR", "4 resin", null);
        mix(Category.CHEM, "sulfur", "stirring_rods", 90, "2 tar", "45 VAPOR, 40 STEAM", "3 sulfur", null);
        mix(Category.CHEM, "coke", "second_cut", 120, "5 tar", "30 STEAM", "2 coal", null);
        mix(Category.CHEM, "acid", "sour_bath", 100, "3 sulfur", "140 WATER", "", "110 ACID");
        mix(Category.CHEM, "gold_rinse", "sour_bath", 160, "7 raw_copper", "35 ACID", "1 gold_ingot, 4 copper_ingot", null);
        mix(Category.CHEM, "red_salt", "sour_bath", 110, "2 copper_ingot, 1 sulfur", "20 ACID", "3 redstone", null);
        mix(Category.CHEM, "pressed_diamond", "volt_press", 400, "24 coal, 2 sulfur", "60 VAPOR", "1 diamond", null);
        mix(Category.CHEM, "cell", "bottled_thunder", 150, "2 copper_ingot, 2 coal, 1 glass", "45 ACID", "2 cell", null);

        // Still.
        mix(Category.REFINE, "plain_cut", "black_water", 90, "", "70 CRUDE", "2 tar", "40 VAPOR");
        mix(Category.REFINE, "steam_cut", "second_cut", 100, "", "70 CRUDE, 50 STEAM", "1 tar", "75 VAPOR");
        mix(Category.REFINE, "long_soak", "second_cut", 120, "", "80 CRUDE", "5 tar", "12 VAPOR");

        for (Book b : Book.ALL) {
            if (!b.items().isBlank()) OWN.addAll(Arrays.asList(b.items().trim().split("\\s+")));
        }
        for (Book b : Book.ALL) b.recipes(new Book.Recipes() {
            @Override
            public void craft(String id, String tech, int ticks, String in, String out) {
                Recipes.craft(id, tech, ticks, in, out);
            }

            @Override
            public void smelt(String id, String tech, int ticks, String in, String out) {
                Recipes.smelt(id, tech, ticks, in, out);
            }

            @Override
            public void mix(String id, String tech, int ticks, String in, String fluids, String out, String fluidOut) {
                Recipes.mix(Category.CHEM, id, tech, ticks, in, fluids, out, fluidOut);
            }

            @Override
            public void refine(String id, String tech, int ticks, String in, String fluids, String out, String fluidOut) {
                Recipes.mix(Category.REFINE, id, tech, ticks, in, fluids, out, fluidOut);
            }

            @Override
            public void deep(String id, String tech, int ticks, String fluids, String out) {
                Recipes.mix(Category.DEEP, id, tech, ticks, "", fluids, out, null);
            }

            @Override
            public void tune(String id, String tech, int ticks, String in, String out) {
                Recipes.mix(Category.TUNE, id, tech, ticks, in, "", out, null);
            }

            @Override
            public void echo(String id, String tech, int ticks, String in, String fluids, String out, String fluidOut) {
                Recipes.mix(Category.ECHO, id, tech, ticks, in, fluids, out, fluidOut);
            }
        });

        ALL = List.copyOf(BY_ID.values());
        for (Category c : Category.values()) {
            BY_CATEGORY.put(c, ALL.stream().filter(r -> r.category() == c).toList());
        }
        List<Recipe> hand = new ArrayList<>();
        for (String id : ("burner_drill stone_belt burner_arm swing_arm cog wire_coil relay brass_card reckoner line_post pipe boiler "
                + "steam_engine intake_pump stone_fabricator bolt_turret bolt_clip spanner tuning_fork").split(" ")) {
            hand.add(BY_ID.get(id));
        }
        for (Book b : Book.ALL) {
            if (!b.hand().isBlank()) for (String id : b.hand().trim().split("\\s+")) {
                if (!BY_ID.containsKey(id)) throw new IllegalStateException(b.getClass().getSimpleName() + ".hand() names no recipe: " + id);
                hand.add(BY_ID.get(id));
            }
        }
        HAND = Collections.unmodifiableList(hand);
    }

    /** Full ids of everything of ours that a recipe may name, whether one makes it or not. */
    public static List<String> items() {
        return OWN.stream().sorted().map(i -> "clamorworks:" + i).toList();
    }

    /** In a fixed order: kilns, then crafting by theme, then chemistry. */
    public static List<Recipe> all() {
        return ALL;
    }

    public static List<Recipe> in(Category c) {
        return BY_CATEGORY.get(c);
    }

    /** Null when there is none. Ids are bare names: "cog", "plain_cut". */
    public static Recipe byId(String id) {
        return BY_ID.get(id);
    }

    /** What a tech unlocks; with null, what is known from the start. */
    public static List<Recipe> unlockedBy(String tech) {
        List<Recipe> out = new ArrayList<>();
        for (Recipe r : ALL) if (Objects.equals(r.tech(), tech)) out.add(r);
        return out;
    }

    /** The ones that also get a shapeless crafting-table recipe: at most 9 ingredient items each, and none of them needs a tech. */
    public static List<Recipe> hand() {
        return HAND;
    }

    private static void smelt(String id, String tech, int ticks, String in, String out) {
        add(new Recipe(id, Category.SMELT, items(in), List.of(), items(out), null, ticks, tech));
    }

    private static void craft(String id, String tech, int ticks, String in, String out) {
        add(new Recipe(id, Category.CRAFT, items(in), List.of(), items(out), null, ticks, tech));
    }

    private static void mix(Category c, String id, String tech, int ticks, String in, String fluids, String out, String fluidOut) {
        List<FluidAmount> f = fluids(fluidOut == null ? "" : fluidOut);
        add(new Recipe(id, c, items(in), fluids(fluids), items(out), f.isEmpty() ? null : f.get(0), ticks, tech));
    }

    private static void add(Recipe r) {
        if (BY_ID.put(r.id(), r) != null) throw new IllegalStateException("two recipes called " + r.id());
    }

    /** "3 iron_ingot, 1 coal" */
    private static List<Ing> items(String text) {
        List<Ing> out = new ArrayList<>();
        for (String[] p : parts(text)) out.add(new Ing((OWN.contains(p[1]) ? "clamorworks:" : "minecraft:") + p[1], Integer.parseInt(p[0])));
        return out;
    }

    private static List<FluidAmount> fluids(String text) {
        List<FluidAmount> out = new ArrayList<>();
        for (String[] p : parts(text)) out.add(new FluidAmount(Fluid.valueOf(p[1]), Integer.parseInt(p[0])));
        return out;
    }

    private static List<String[]> parts(String text) {
        List<String[]> out = new ArrayList<>();
        if (!text.isEmpty()) for (String part : text.split(", ")) out.add(part.split(" "));
        return out;
    }

    private Recipes() {}
}
