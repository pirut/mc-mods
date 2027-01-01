package io.github.pirut.clamorworks.core.book;

import io.github.pirut.clamorworks.core.plate.Plate;

/** Tuning plates, oil in depth and the ember reactor: recipes and techs. */
public final class HeatBook implements Book {
    @Override
    public String items() {
        return String.join(" ", Plate.ids()) + " tuning_mast pump pipe_dive ember_reactor heat_pipe heat_exchanger turbine "
                + "drum drum_water drum_crude drum_heavy drum_light drum_vapor drum_acid drum_grease "
                + "raw_ember ember_grain bright_ember ember_cell bright_cell spent_cell glowing_cell fuel_brick";
    }

    /** Ember is dug with acid, cells come out of the reactor, and a tank fills drums. */
    @Override
    public String given() {
        return "raw_ember; spent_cell: ember_reactor ember_cell; glowing_cell: ember_reactor ember_cell; drum_water: drum tank; drum_crude: drum tank; "
                + "drum_heavy: drum tank; drum_light: drum tank; drum_vapor: drum tank; drum_acid: drum tank; drum_grease: drum tank";
    }

    @Override
    public void recipes(Recipes r) {
        // Plates: each tier is three of the one before, and something that says what it is for.
        r.craft("stone_swift_plate", "stone_plates", 140, "5 stone, 3 relay, 3 redstone, 1 cog", "1 stone_swift_plate");
        r.craft("stone_thrifty_plate", "stone_plates", 140, "5 stone, 3 relay, 6 wire_coil, 1 glass", "1 stone_thrifty_plate");
        r.craft("stone_plenty_plate", "stone_plates", 140, "5 stone, 3 relay, 2 gold_ingot, 2 cog", "1 stone_plenty_plate");
        r.craft("stone_quiet_plate", "stone_plates", 140, "5 stone, 3 relay, 3 white_wool", "1 stone_quiet_plate");
        r.craft("iron_swift_plate", "iron_plates", 320, "3 stone_swift_plate, 4 steel_ingot, 2 logic_core, 1 motor", "1 iron_swift_plate");
        r.craft("iron_thrifty_plate", "iron_plates", 320, "3 stone_thrifty_plate, 4 steel_ingot, 2 logic_core, 5 relay", "1 iron_thrifty_plate");
        r.craft("iron_plenty_plate", "iron_plates", 320, "3 stone_plenty_plate, 4 steel_ingot, 2 logic_core, 4 gold_ingot", "1 iron_plenty_plate");
        r.craft("iron_quiet_plate", "iron_plates", 320, "3 stone_quiet_plate, 4 steel_ingot, 2 logic_core, 5 resin", "1 iron_quiet_plate");
        r.craft("diamond_swift_plate", "diamond_plates", 700, "3 iron_swift_plate, 4 diamond, 3 logic_core, 2 frame, 3 motor", "1 diamond_swift_plate");
        r.craft("diamond_thrifty_plate", "diamond_plates", 700, "3 iron_thrifty_plate, 4 diamond, 3 logic_core, 2 frame, 4 cell", "1 diamond_thrifty_plate");
        r.craft("diamond_plenty_plate", "diamond_plates", 700, "3 iron_plenty_plate, 4 diamond, 3 logic_core, 2 frame, 2 skarn_shard", "1 diamond_plenty_plate");
        r.craft("diamond_quiet_plate", "diamond_plates", 700, "3 iron_quiet_plate, 4 diamond, 3 logic_core, 2 frame, 9 white_wool", "1 diamond_quiet_plate");
        r.craft("tuning_mast", "tuning_mast", 600, "1 tuning_fork, 16 copper_ingot, 12 steel_ingot, 4 frame, 3 logic_core, 1 lightning_rod", "1 tuning_mast");

        // Pipes.
        r.craft("pump", "under_pressure", 90, "4 pipe, 2 cog, 1 motor", "1 pump");
        r.craft("pipe_dive", "under_pressure", 70, "6 pipe, 5 cobblestone", "2 pipe_dive");

        // Oil: a still draws one cut at a time, and every cut leaves tar.
        r.refine("heavy_cut", "heavy_and_light", 110, "", "90 CRUDE", "3 tar", "55 HEAVY");
        r.refine("light_cut", "heavy_and_light", 130, "", "90 CRUDE, 35 STEAM", "2 tar", "48 LIGHT");
        r.craft("drum", "heavy_and_light", 80, "1 barrel, 2 iron_ingot, 1 tar", "2 drum");
        r.mix("heavy_break", "breaking_point", 80, "", "60 HEAVY, 45 STEAM", "", "50 LIGHT");
        r.mix("light_break", "breaking_point", 80, "", "50 LIGHT, 45 STEAM", "", "58 VAPOR");
        r.mix("fuel_brick", "breaking_point", 90, "4 tar", "25 LIGHT", "3 fuel_brick", null);
        r.mix("grease", "breaking_point", 100, "1 tar", "40 HEAVY", "", "34 GREASE");
        r.mix("greased_motor", "breaking_point", 110, "1 steel_ingot, 2 cog, 4 wire_coil", "24 GREASE", "2 motor", null);
        r.mix("greased_belt", "breaking_point", 90, "3 iron_ingot, 2 cog", "16 GREASE", "6 iron_belt", null);

        // Ember.
        r.mix("ember_grain", "warm_ground", 140, "5 raw_ember", "45 ACID", "3 ember_grain", null);
        r.craft("heat_pipe", "warm_ground", 60, "4 copper_ingot, 2 steel_ingot", "3 heat_pipe");
        r.craft("ember_cell", "ember_reactor", 260, "3 ember_grain, 2 glass, 1 steel_ingot, 1 copper_ingot", "2 ember_cell");
        r.craft("ember_reactor", "ember_reactor", 1500, "32 obsidian, 24 steel_ingot, 14 heat_pipe, 12 blaze_rod, 8 frame, 6 logic_core", "1 ember_reactor");
        r.craft("heat_exchanger", "ember_reactor", 420, "1 boiler, 10 heat_pipe, 8 steel_ingot, 4 magma_block, 2 frame", "1 heat_exchanger");
        r.craft("turbine", "ember_reactor", 520, "1 steam_engine, 12 steel_ingot, 6 motor, 3 frame, 2 logic_core, 1 lightning_rod", "1 turbine");
        r.mix("spent_wash", "second_spark", 200, "3 spent_cell", "40 ACID", "2 ember_grain, 1 steel_ingot", null);
        r.mix("glow_wash", "second_spark", 240, "3 glowing_cell", "55 ACID", "2 ember_grain, 1 bright_ember", null);
        r.craft("bright_cell", "second_spark", 320, "1 bright_ember, 1 ember_grain, 1 glass, 1 steel_ingot", "1 bright_cell");
        r.craft("bright_star_card", "second_spark", 700, "1 bright_ember, 4 skarn_shard, 2 gold_ingot, 1 logic_core, 1 frame", "4 star_card");
    }

    @Override
    public void techs(Techs t) {
        t.tech("under_pressure", "Under Pressure", "Push a fluid where it would not go, and under what is in the way.",
                "pump", "black_water", "brass verdigris iron", 45, 200, "", 5, 20);
        t.tech("stone_plates", "Tuning Plates", "A notched plate under the lid, and a machine changes its mind about what matters.",
                "stone_swift_plate", "second_shift", "brass verdigris iron", 55, 220, "", 6, 19);
        t.tech("iron_plates", "Framed Plates", "The same notes, struck on better metal.",
                "iron_swift_plate", "stone_plates counting_house", "verdigris iron tar", 90, 280, "", 8, 19);
        t.tech("heavy_and_light", "Heavy and Light", "Let the oil stand in the heat and draw it off where you like. The tar stays yours.",
                "drum_heavy", "second_cut", "verdigris iron tar", 80, 270, "", 8, 21);
        t.tech("warm_ground", "Warm Ground", "Far out the stone is hot to the touch. Acid loosens what sleeps in it.",
                "raw_ember", "bottled_thunder good_bones", "verdigris iron tar", 90, 290, "", 8, 23);
        t.tech("breaking_point", "Breaking Point", "Steam snaps heavy oil into light, and light into vapor. Some of it is worth keeping slippery.",
                "fuel_brick", "heavy_and_light iron_stride", "verdigris iron tar", 100, 300, "", 9, 21);
        t.tech("deep_jars", "Deep Jars, Wide Glass", "More room in every battery, more sun in every panel.",
                "flywheel", "volt_press", "iron tar volt", 100, 340, "battery 0.75, sun 0.4", 9, 22);
        t.tech("ember_reactor", "The Ember Reactor", "It hums when it is happy. It is happy when it is neither too hot nor too cold.",
                "ember_reactor", "warm_ground volt_press", "verdigris iron tar volt", 150, 380, "", 9, 23);
        t.tech("tuning_mast", "The Tuning Mast", "One fork, struck well, and the whole yard falls in with it.",
                "tuning_mast", "iron_plates volt_press", "iron tar volt", 130, 370, "", 9, 20);
        t.tech("diamond_plates", "Cut Plates", "Notches so fine that a machine forgets it was ever built any other way.",
                "diamond_swift_plate", "iron_plates star_press", "iron tar volt star", 150, 440, "", 10, 19);
        t.tech("second_spark", "Second Spark", "A cell that sang to the end is not ash yet. Wash it and see what glows.",
                "bright_ember", "ember_reactor star_press", "iron tar volt star", 160, 440, "", 10, 23);

        // Without end: star cards, and dearer every time.
        t.tech("deeper_still", "Deeper Still", "There is always a little more in the stone. Again and again.",
                "bore", "star_press", "volt star", 120, 420, "bore_yield 0.08", 11, 19);
        t.endless("deeper_still", 1.35);
        t.tech("quicker_hands", "Quicker Hands", "Every machine, a little faster. Again and again.",
                "iron_fabricator", "star_press", "volt star", 140, 420, "work_speed 0.05", 11, 20);
        t.endless("quicker_hands", 1.4);
        t.tech("finer_notches", "Finer Notches", "Plates that do more of what they are for, at the same price. Again and again.",
                "iron_plenty_plate", "tuning_mast star_press", "tar volt star", 140, 440, "plates 0.06", 11, 21);
        t.endless("finer_notches", 1.4);
        t.tech("softer_steps", "Softer Steps", "The works breathe out. The rock turns over and sleeps on. Again and again.",
                "minecraft:white_wool", "star_press spun_wool", "tar volt star", 120, 420, "hush 0.10", 11, 22);
        t.endless("softer_steps", 1.35);
        t.tech("louder_answer", "A Louder Answer", "Turrets that leave less to argue with. Again and again.",
                "bolt_turret", "burning_glass star_press", "volt star", 140, 420, "turret_damage 0.10", 11, 23);
        t.endless("louder_answer", 1.35);
    }
}
