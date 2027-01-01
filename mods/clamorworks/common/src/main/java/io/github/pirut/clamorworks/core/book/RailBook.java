package io.github.pirut.clamorworks.core.book;

/** Trains on vanilla rails: recipes and techs. */
public final class RailBook implements Book {
    /** Bonus keys, as in core.TechTree: trains run this much faster, pull this much harder and stop this much quicker. */
    public static final String TRAIN_SPEED = "train_speed", TRAIN_PULL = "train_pull", TRAIN_BRAKE = "train_brake";

    @Override
    public String items() {
        return "engine cargo_car tank_car gun_wagon gun_car high_speed_rail station_post rail_signal chain_signal";
    }

    @Override
    public void recipes(Recipes r) {
        // A furnace on wheels with pistons to turn them, and tubs to put behind it.
        r.craft("engine", "iron_road", 280, "1 furnace, 1 minecart, 2 piston, 5 steel_ingot, 6 cog", "1 engine");
        r.craft("cargo_car", "iron_road", 160, "1 minecart, 2 barrel, 2 steel_ingot, 2 cog", "1 cargo_car");
        r.craft("station_post", "iron_road", 70, "3 stick, 1 oak_sign, 1 relay, 1 torch", "1 station_post");
        r.craft("rail", "iron_road", 90, "4 steel_ingot, 3 stick, 4 cobblestone", "24 rail");

        r.craft("gun_wagon", "riding_shotgun", 200, "1 cargo_car, 1 bolt_turret, 3 steel_ingot", "1 gun_wagon");
        r.craft("rail_signal", "red_and_green", 60, "1 redstone_torch, 1 relay, 2 iron_ingot", "2 rail_signal");
        r.craft("chain_signal", "linked_lamps", 70, "1 rail_signal, 1 chain, 1 relay", "1 chain_signal");
        r.craft("high_speed_rail", "dead_level", 360, "32 rail, 16 smooth_stone, 8 steel_ingot, 4 gold_ingot, 1 diamond", "32 high_speed_rail");
        r.craft("tank_car", "rolling_barrels", 180, "1 minecart, 6 glass, 3 pipe, 3 steel_ingot, 2 copper_ingot", "1 tank_car");
        r.craft("gun_car", "rolling_thunder", 600, "1 long_gun, 1 cargo_car, 8 steel_ingot, 2 motor", "1 gun_car");
    }

    @Override
    public void techs(Techs t) {
        t.tech("iron_road", "The Iron Road", "Rails have been lying around all this time. Put a furnace on them.",
                "engine", "carbon_bath honest_patina", "brass verdigris", 30, 150, "", 3, 8);
        t.tech("red_and_green", "Red and Green", "Two trains, one track, no bang.",
                "rail_signal", "iron_road", "brass verdigris", 26, 140, "", 4, 8);
        t.tech("riding_shotgun", "Riding Shotgun", "The line is long and the land is not friendly. Somebody has to sit at the back and disagree.",
                "gun_wagon", "iron_road", "brass verdigris", 30, 140, "", 4, 9);
        t.tech("linked_lamps", "Linked Lamps", "A lamp that knows what the next lamp thinks. Nobody stops on the crossing any more.",
                "chain_signal", "red_and_green turning_force", "brass verdigris", 40, 160, "", 5, 9);
        t.tech("rolling_barrels", "Rolling Barrels", "Where no pipe reaches, a barrel on wheels does.",
                "tank_car", "iron_road black_water", "brass verdigris iron", 55, 210, "", 5, 8);
        t.tech("dead_level", "Dead Level", "Stone laid flat as a table, steel ground smooth as glass. Trains stop rattling and start flying.",
                "high_speed_rail", "red_and_green heavy_type", "brass verdigris iron", 60, 220, "", 6, 8);
        t.tech("long_haul", "Long Haul", "A hotter fire and a deeper breath. Hitch on a few more.",
                "cargo_car", "red_and_green heavy_type", "brass verdigris iron", 60, 220, "train_pull 0.5", 6, 9);
        t.tech("greased_axles", "Greased Axles", "Tar in every wheel. The squeak is gone, and so is the train.",
                "engine", "rolling_barrels tar_press", "verdigris iron tar", 80, 260, "train_speed 0.2", 7, 8);
        t.tech("steam_brakes", "Steam Brakes", "Starting was never the hard part.",
                "station_post", "long_haul tar_press", "verdigris iron tar", 80, 260, "train_brake 0.5", 7, 9);
        t.tech("the_express", "The Express", "Charged pistons. Hold on to your hat.",
                "engine", "greased_axles steam_brakes volt_press", "iron tar volt", 120, 360, "train_speed 0.3, train_pull 0.5", 9, 8);
        t.tech("rolling_thunder", "Rolling Thunder", "The nests moved out of reach. So the gun got wheels.",
                "gun_car", "the_express over_the_hills", "iron tar volt", 130, 380, "", 10, 9);
    }
}
