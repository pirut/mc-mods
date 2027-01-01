package io.github.pirut.clamorworks.core.book;

/** Drones, tagged chests and plans: recipes and techs. */
public final class DroneBook implements Book {
    /** Bonus keys, as in core.TechTree: drones fly this much faster, and lift this many more pieces at once (1 = one more). */
    public static final String DRONE_SPEED = "drone_speed", DRONE_LOAD = "drone_load";

    @Override
    public String items() {
        return "drone_tower rotor carrier_drone builder_drone supply_tag request_tag store_tag buffer_tag drone_radio "
                + "plan plan_book takedown_marker upgrade_marker plug_dock";
    }

    @Override
    public void recipes(Recipes r) {
        // Plans: paper and sticks, long before there is a drone to read them.
        r.craft("plan", "paper_works", 40, "3 paper, 1 lapis_lazuli", "1 plan");
        r.craft("takedown_marker", "paper_works", 50, "2 stick, 1 red_dye, 1 iron_ingot", "1 takedown_marker");
        r.craft("plan_book", "second_thoughts", 80, "1 book, 2 plan, 1 copper_ingot", "1 plan_book");
        r.craft("upgrade_marker", "second_thoughts", 70, "2 stick, 1 green_dye, 1 relay", "1 upgrade_marker");

        // Things that fly.
        r.craft("rotor", "whirligigs", 70, "4 stick, 2 copper_ingot, 1 motor", "2 rotor");
        r.craft("carrier_drone", "whirligigs", 180, "4 rotor, 3 relay, 1 barrel, 1 steel_ingot", "1 carrier_drone");
        r.craft("drone_tower", "whirligigs", 420, "24 stone, 16 oak_planks, 10 steel_ingot, 9 wire_coil, 6 relay, 1 lightning_rod", "1 drone_tower");
        r.craft("builder_drone", "extra_hands", 220, "1 carrier_drone, 1 iron_pickaxe, 2 cog, 2 relay", "1 builder_drone");

        r.craft("plug_dock", "pocket_crew", 300, "4 rotor, 4 relay, 2 cell, 2 steel_ingot, 1 builder_drone", "1 plug_dock");

        // What tells them where.
        r.craft("supply_tag", "whirligigs", 40, "1 copper_ingot, 1 string, 1 orange_dye", "2 supply_tag");
        r.craft("request_tag", "whirligigs", 50, "1 copper_ingot, 1 string, 1 green_dye, 1 relay", "2 request_tag");
        r.craft("store_tag", "whirligigs", 40, "1 copper_ingot, 1 string, 2 stick", "2 store_tag");
        r.craft("buffer_tag", "standing_orders", 60, "1 supply_tag, 1 request_tag, 1 relay", "2 buffer_tag");
        r.craft("drone_radio", "standing_orders", 140, "1 note_block, 3 relay, 2 copper_ingot, 1 logic_core", "1 drone_radio");
    }

    @Override
    public void techs(Techs t) {
        t.tech("paper_works", "Paper Works", "Draw it once. Then draw it again somewhere else, without the thinking.",
                "plan", "opening_bars", "brass", 14, 90, "", 2, 10);
        t.tech("second_thoughts", "Second Thoughts", "A book for the good ideas and a stake for the ones that could be better.",
                "plan_book", "paper_works turning_force", "brass verdigris", 28, 140, "", 4, 10);
        t.tech("whirligigs", "Whirligigs", "Four blades, one crate, and a tower to come home to.",
                "drone_tower", "stirring_rods second_shift", "brass verdigris iron", 70, 230, "", 6, 11);
        t.tech("extra_hands", "Extra Hands", "They read your plans and get on with it.",
                "builder_drone", "whirligigs second_thoughts", "brass verdigris iron", 75, 240, "", 7, 10);
        t.tech("tail_wind", "Tail Wind", "Oiled hubs and thinner blades. They overtake pigeons now.",
                "rotor", "whirligigs steady_hands", "brass verdigris iron", 80, 250, "drone_speed 0.25", 7, 11);
        t.tech("standing_orders", "Standing Orders", "Ask for it over the radio, and it lands at your feet.",
                "drone_radio", "whirligigs counting_house", "verdigris iron tar", 85, 270, "", 8, 12);
        t.tech("pocket_crew", "Pocket Crew", "Four small ones on your back. They want to help with everything.",
                "plug_dock", "extra_hands second_skin", "verdigris iron tar", 95, 290, "", 9, 10);
        t.tech("deep_crates", "Deep Crates", "More room in the crate, more spring in the blades.",
                "carrier_drone", "tail_wind good_bones", "verdigris iron tar", 100, 290, "drone_load 4", 8, 11);
        t.tech("high_wind", "High Wind", "Charged cells under every blade.",
                "rotor", "deep_crates standing_orders volt_press", "iron tar volt", 130, 360, "drone_speed 0.35, drone_load 4", 9, 11);
        t.tech("flocking", "Flocking", "Faster still. Again and again.",
                "carrier_drone", "high_wind star_press", "volt star", 140, 420, "drone_speed 0.12, drone_load 1", 10, 11);
        t.endless("flocking", 1.4);
    }
}
