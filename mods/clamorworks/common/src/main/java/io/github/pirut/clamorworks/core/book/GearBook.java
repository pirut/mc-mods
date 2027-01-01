package io.github.pirut.clamorworks.core.book;

/** Player weapons, armour plug-ins, vehicles and more turrets: recipes and techs. */
public final class GearBook implements Book {
    /** Bonus keys, as in core.TechTree: guns in hand and on vehicles hit harder and fire faster; the long gun reaches farther. */
    public static final String GUN_DAMAGE = "gun_damage", GUN_SPEED = "gun_speed", LONG_REACH = "long_reach";

    @Override
    public String items() {
        return "repeater_rifle scatter_gun blast_launcher flame_lance scatter_shell blast_shell ember_shell long_shell fire_flask "
                + "blast_charge slow_charge swarm_charge repair_kit swivel_mount buggy crawler walker flame_turret long_gun listening_post "
                + "plug_cell plug_big_cell plug_sun plug_shield plug_runner plug_spring plug_night plug_zapper plug_pulse plug_hush plug_echo";
    }

    @Override
    public void recipes(Recipes r) {
        // In the hand.
        r.craft("repeater_rifle", "bolt_by_bolt", 160, "1 crossbow, 5 cog, 4 steel_ingot, 2 relay", "1 repeater_rifle");
        r.craft("repair_kit", "bolt_by_bolt", 80, "6 stone, 2 iron_ingot, 2 stick, 1 steel_ingot", "1 repair_kit");
        r.craft("scatter_gun", "scattershot", 200, "5 steel_ingot, 4 stick, 3 cog, 2 pipe", "1 scatter_gun");
        r.craft("scatter_shell", "scattershot", 50, "3 iron_ingot, 1 copper_ingot, 1 coal", "10 scatter_shell");
        r.craft("flame_lance", "burning_oil", 220, "4 pipe, 3 steel_ingot, 2 cog, 1 glass, 1 relay", "1 flame_lance");
        r.craft("fire_flask", "burning_oil", 60, "3 tar, 2 glass, 1 string", "3 fire_flask");
        r.craft("blast_launcher", "throwing_weight", 280, "6 steel_ingot, 4 stick, 3 pipe, 2 motor, 1 resin", "1 blast_launcher");
        r.craft("blast_shell", "throwing_weight", 90, "3 gunpowder, 2 iron_ingot, 1 copper_ingot", "4 blast_shell");
        r.craft("ember_shell", "last_word", 400, "1 bright_ember, 6 gunpowder, 3 steel_ingot, 2 copper_ingot", "2 ember_shell");

        // Thrown.
        r.craft("gunpowder", "black_powder", 60, "3 coal, 2 sulfur", "4 gunpowder");
        r.craft("blast_charge", "black_powder", 60, "2 gunpowder, 2 iron_ingot, 1 string", "3 blast_charge");
        r.craft("slow_charge", "odd_charges", 60, "3 resin, 1 gunpowder, 1 glass", "2 slow_charge");
        r.craft("swarm_charge", "odd_charges", 120, "4 cog, 2 iron_ingot, 1 motor, 1 gunpowder", "2 swarm_charge");

        // In the armour.
        r.craft("plug_cell", "sparks_in_the_lining", 100, "3 redstone, 2 relay, 1 steel_ingot", "1 plug_cell");
        r.craft("plug_sun", "sparks_in_the_lining", 100, "3 glass, 2 copper_ingot, 1 relay", "1 plug_sun");
        r.craft("plug_night", "sparks_in_the_lining", 120, "3 redstone, 2 glass, 2 relay, 1 gold_ingot", "1 plug_night");
        r.craft("plug_hush", "sparks_in_the_lining", 120, "5 white_wool, 2 steel_ingot, 1 relay", "1 plug_hush");
        r.craft("plug_runner", "spring_heels", 180, "2 motor, 2 relay, 1 steel_ingot", "1 plug_runner");
        r.craft("plug_spring", "spring_heels", 180, "4 cog, 3 steel_ingot, 1 motor, 1 relay", "1 plug_spring");
        r.craft("plug_big_cell", "second_skin", 220, "4 cell, 2 plug_cell, 2 relay, 1 steel_ingot", "1 plug_big_cell");
        r.craft("plug_shield", "second_skin", 300, "6 steel_ingot, 4 relay, 3 cell, 3 gold_ingot, 1 motor", "1 plug_shield");
        r.craft("plug_zapper", "arms_length", 360, "8 wire_coil, 2 cell, 2 logic_core, 1 frame", "1 plug_zapper");
        r.craft("plug_pulse", "arms_length", 360, "2 cell, 2 logic_core, 1 tuning_fork, 1 frame", "1 plug_pulse");

        r.craft("plug_echo", "second_hearing", 300, "4 echo_crystal, 3 relay, 2 copper_ingot, 1 steel_ingot", "1 plug_echo");

        // On wheels, tracks and legs.
        r.craft("buggy", "four_wheels", 400, "10 cog, 8 steel_ingot, 4 relay, 3 motor, 1 minecart, 1 chest", "1 buggy");
        r.craft("swivel_mount", "four_wheels", 100, "1 repeater_rifle, 2 steel_ingot, 2 cog, 1 motor", "1 swivel_mount");
        r.craft("crawler", "iron_hide", 900, "20 steel_ingot, 12 stone, 8 motor, 6 iron_block, 4 frame, 1 blast_launcher", "1 crawler");
        r.craft("walker", "long_stride", 1500, "24 steel_ingot, 16 motor, 12 frame, 8 skarn_shard, 6 logic_core, 1 crawler", "1 walker");

        // Standing guard.
        r.craft("flame_turret", "burning_oil", 260, "6 pipe, 6 stone, 5 steel_ingot, 4 cog, 2 relay", "1 flame_turret");
        r.craft("listening_post", "ear_to_the_ground", 360, "24 stone, 12 copper_ingot, 8 relay, 4 steel_ingot, 3 logic_core, 1 motor", "1 listening_post");
        r.craft("long_gun", "over_the_hills", 1200, "40 stone, 30 steel_ingot, 10 iron_block, 6 motor, 6 frame, 4 logic_core", "1 long_gun");
        r.craft("long_shell", "over_the_hills", 200, "6 gunpowder, 4 steel_ingot, 2 copper_ingot, 1 cell", "2 long_shell");
    }

    @Override
    public void techs(Techs t) {
        t.tech("bolt_by_bolt", "Bolt by Bolt", "A crossbow that reloads itself faster than you can count.",
                "repeater_rifle", "carbon_bath", "brass", 20, 110, "", 3, 15);
        t.tech("scattershot", "Scattershot", "For when they come in such numbers that aiming seems fussy.",
                "scatter_gun", "bolt_by_bolt honest_patina", "brass verdigris", 30, 140, "gun_speed 0.1", 4, 15);
        t.tech("burning_oil", "Burning Oil", "What comes out of the ground can also go across it.",
                "flame_turret", "black_water scattershot", "brass verdigris iron", 50, 200, "", 5, 16);
        t.tech("four_wheels", "Four Wheels", "A mine cart that has had enough of rails.",
                "buggy", "turning_force heavy_type scattershot", "brass verdigris iron", 55, 200, "", 5, 17);
        t.tech("black_powder", "Black Powder", "Sulfur, coal, and no smoking in the workshop.",
                "blast_charge", "stirring_rods scattershot", "brass verdigris iron", 60, 220, "", 6, 16);
        t.tech("sparks_in_the_lining", "Sparks in the Lining", "Sew small machines into your armour and let the sun feed them.",
                "plug_cell", "sun_and_wheel heavy_type", "brass verdigris iron", 60, 220, "", 6, 18);
        t.tech("odd_charges", "Odd Charges", "One sticks. The other has legs.",
                "swarm_charge", "black_powder steady_hands", "brass verdigris iron", 65, 230, "", 7, 17);
        t.tech("spring_heels", "Spring Heels", "Coils at the heel. Mind your head.",
                "plug_runner", "sparks_in_the_lining steady_hands", "brass verdigris iron", 70, 230, "", 7, 18);
        t.tech("throwing_weight", "Throwing Weight", "Why walk over there when a shell can.",
                "blast_launcher", "black_powder tar_press", "verdigris iron tar", 80, 260, "gun_damage 0.15", 7, 16);
        t.tech("ear_to_the_ground", "Ear to the Ground", "A horn as big as a house, and someone patient at the thin end.",
                "listening_post", "counting_house", "verdigris iron tar", 85, 280, "", 8, 15);
        t.tech("second_skin", "Second Skin", "The blow lands on the spark and not on you.",
                "plug_shield", "spring_heels bottled_thunder tar_press", "verdigris iron tar", 90, 290, "", 8, 18);
        t.tech("iron_hide", "Iron Hide", "Two tracks, one cannon, and no need to go round anything.",
                "crawler", "throwing_weight four_wheels burning_oil good_bones", "verdigris iron tar", 110, 320, "gun_damage 0.15", 8, 16);
        t.tech("over_the_hills", "Over the Hills", "It asks where the nest is, and then there is no nest.",
                "long_gun", "ear_to_the_ground throwing_weight volt_press", "iron tar volt", 130, 360, "", 9, 15);
        t.tech("arms_length", "Arm's Length", "Keep them there.",
                "plug_zapper", "second_skin volt_press", "iron tar volt", 120, 350, "", 9, 18);
        t.tech("long_stride", "Long Stride", "Four legs, and the whole works passes underneath.",
                "walker", "iron_hide star_press", "tar volt star", 160, 440, "gun_speed 0.15", 10, 17);
        t.tech("full_voice", "Full Voice", "Everything that fires, fires harder, faster and farther.",
                "long_shell", "over_the_hills burning_glass star_press", "tar volt star", 180, 480,
                "gun_damage 0.35, gun_speed 0.2, turret_damage 0.25, long_reach 0.5", 10, 15);

        t.tech("last_word", "The Last Word", "Say it from as far away as you can.",
                "ember_shell", "full_voice second_spark", "tar volt star", 200, 480, "gun_damage 0.15", 11, 17);

        // second_hearing (plug_echo), warm_feet (plug_cinder) and hot_air (skyship) are in NetherBook, with everything else that echo cards open.

        // Without end, like those of heavy industry.
        t.tech("harder_knocks", "Harder Knocks", "Guns in your hands and on your vehicles hit harder. Again and again.",
                "hard_clip", "full_voice", "volt star", 140, 420, "gun_damage 0.10", 11, 15);
        t.endless("harder_knocks", 1.35);
        t.tech("faster_fingers", "Faster Fingers", "More shots in the same breath. Again and again.",
                "repeater_rifle", "full_voice", "volt star", 140, 420, "gun_speed 0.07", 11, 16);
        t.endless("faster_fingers", 1.4);
    }
}
