package io.github.pirut.clamorworks.core.book;

/**
 * The Nether, where noise comes back: lava, echo chambers, the seventh punch card and what it opens. Recipes and techs of everybody who builds for
 * it, in one place, so that the way through can be read from top to bottom. Whoever owns a line changes its recipe and its text right here (and adds
 * nothing of it to another book):
 *
 * <ul>
 * <li>rail: through_the_fire
 * <li>gear: warm_feet (plug_cinder), second_hearing (plug_echo, recipe in GearBook), hot_air (skyship)
 * <li>logistics: here_and_there (echo_gate), black_belts (netherite_belt, _dive, _divider), shorter_way
 * <li>skarn: split_light, heavy_words (netherite_clip)
 * <li>choir: shout_back (howler), something_larger, the_colossus, ours_now (tuner), louder_still, old_friends; recipes in ChoirBook
 * <li>heat: everything else
 * </ul>
 *
 * Places on the board: rows 24 to 31. Columns 8 to 10 are the way in, 11 and 12 the first weeks (echo cards alone), 13 the black metal (scrap from
 * ancient lodes), 14 and 15 the way to the Colossus, 16 and on what his heart opens.
 */
public final class NetherBook implements Book {
    /** Above 0: rails go on through nether portals. */
    public static final String PORTAL_RAIL = "portal_rail";
    /** Beam turrets hit this much harder, on top of what all turrets get. */
    public static final String BEAM = "beam_damage";
    /** Echo chambers work this much faster. */
    public static final String ECHO = "echo_speed";
    /** A trip through an echo gate costs its price divided by one and this. */
    public static final String GATE_COST = "gate_cost";
    /** Above 0: the works map shows where the nearest Mother Seam lies. */
    public static final String SEAM_FINDER = "seam_finder";
    /** Howlers hit this much harder, and tuned Skarn stand this much more. */
    public static final String HOWL = "howl", GUARD = "guard_health";
    /** Done when a Colossus falls, not with cards: {@code TechState.deed}. */
    public static final String COLOSSUS = "the_colossus";

    @Override
    public String items() {
        return "lava_engine echo_chamber hush_post din_dynamo deep_drill netherite_fabricator echo_relay lode_quartz lode_glow lode_ancient echo_crystal echo_card "
                + "crystal_clapper drum_lava "
                + "netherite_belt netherite_dive netherite_divider echo_gate netherite_clip plug_cinder skyship";
    }

    @Override
    public String given() {
        return "lode_quartz; lode_glow; lode_ancient; drum_lava: drum tank";
    }

    @Override
    public void recipes(Recipes r) {
        r.craft("lava_engine", "hot_wind", 320, "1 steam_engine, 16 nether_bricks, 8 steel_ingot, 2 motor, 4 magma_block", "1 lava_engine");

        // Grown by sound. The crystal is all of the Nether; the card wants cores and frames from the other side, and is wanted there.
        r.craft("echo_chamber", "singing_glass", 900, "1 mixer, 24 quartz, 16 blackstone, 12 copper_ingot, 6 frame, 4 logic_core", "1 echo_chamber");
        r.echo("echo_crystal", "singing_glass", 360, "5 quartz, 3 glowstone_dust", "", "2 echo_crystal", null);
        r.echo("echo_card", "echo_press", 480, "6 echo_crystal, 2 logic_core, 1 frame", "", "3 echo_card", null);

        // The first weeks: crystals.
        r.craft("echo_relay", "word_from_below", 400, "4 echo_crystal, 2 sensor, 2 logic_core, 6 copper_ingot, 4 blackstone", "2 echo_relay");
        r.craft("din_dynamo", "a_good_listener", 480, "1 steam_engine, 12 echo_crystal, 16 copper_ingot, 8 wire_coil, 4 motor, 2 frame", "1 din_dynamo");
        r.craft("hush_post", "the_quiet_machine", 500, "1 tuning_fork, 24 white_wool, 6 echo_crystal, 4 steel_ingot, 2 frame, 1 logic_core", "1 hush_post");
        r.craft("plug_cinder", "warm_feet", 300, "4 echo_crystal, 12 nether_bricks, 6 magma_block, 2 steel_ingot, 1 cell", "1 plug_cinder");
        r.echo("bottled_blaze", "bottled_blaze", 260, "4 glowstone_dust, 1 sulfur", "80 LAVA", "1 blaze_rod", null);
        r.mix("black_glass", "black_glass", 120, "2 cobblestone", "100 LAVA", "1 obsidian", null);
        r.echo("crystal_garden", "crystal_garden", 420, "6 quartz, 2 glowstone_dust", "70 LAVA", "4 echo_crystal", null);

        // The black metal: everything here is an upgrade of a diamond piece, or does what nothing else does.
        r.echo("old_bones", "old_bones", 600, "3 netherite_scrap, 3 gold_ingot", "", "1 netherite_ingot", null);
        r.craft("netherite_belt", "black_belts", 160, "8 diamond_belt, 2 echo_crystal, 1 netherite_scrap", "8 netherite_belt");
        r.craft("netherite_dive", "black_belts", 180, "2 diamond_dive, 1 netherite_scrap", "2 netherite_dive");
        r.craft("netherite_divider", "black_belts", 180, "1 diamond_divider, 1 netherite_scrap, 1 logic_core", "1 netherite_divider");
        r.craft("netherite_fabricator", "fourth_shift", 600, "1 diamond_fabricator, 2 netherite_ingot, 6 echo_crystal, 4 frame, 3 logic_core", "1 netherite_fabricator");
        r.craft("netherite_clip", "heavy_words", 140, "6 diamond_clip, 2 echo_crystal, 1 netherite_scrap", "6 netherite_clip");
        r.craft("echo_gate", "here_and_there", 900, "32 blackstone, 16 echo_crystal, 8 steel_ingot, 4 cell, 2 netherite_ingot, 2 logic_core", "1 echo_gate");
        r.craft("deep_drill", "down_to_the_floor", 1200, "2 bore, 24 steel_ingot, 16 obsidian, 6 frame, 6 logic_core, 4 netherite_ingot", "1 deep_drill");
        // Out of the world's floor: about two bores' worth, for ever, and slower the better the thing.
        r.deep("deep_iron", "down_to_the_floor", 80, "4 GREASE", "4 raw_iron");
        r.deep("deep_copper", "down_to_the_floor", 80, "4 GREASE", "5 raw_copper");
        r.deep("deep_coal", "down_to_the_floor", 80, "4 GREASE", "5 coal");
        r.deep("deep_stone", "down_to_the_floor", 80, "2 GREASE", "8 cobblestone");
        r.deep("deep_redstone", "down_to_the_floor", 100, "4 GREASE", "5 redstone");
        r.deep("deep_lapis", "down_to_the_floor", 120, "4 GREASE", "4 lapis_lazuli");
        r.deep("deep_quartz", "down_to_the_floor", 100, "4 GREASE", "4 quartz");
        r.deep("deep_gold", "down_to_the_floor", 160, "6 GREASE", "2 raw_gold");
        r.deep("deep_diamond", "down_to_the_floor", 600, "20 GREASE", "1 diamond");
        r.deep("deep_ancient", "down_to_the_floor", 900, "30 GREASE", "1 netherite_scrap");

        // What the heart is for, and the clapper.
        r.craft("skyship", "hot_air", 1800, "1 seam_heart, 2 lava_engine, 64 white_wool, 24 steel_ingot, 12 frame, 6 netherite_ingot", "1 skyship");
        r.echo("crystal_clapper", "one_note_two_worlds", 1800, "16 echo_crystal, 12 copper_ingot, 1 netherite_ingot", "", "1 crystal_clapper", null);
    }

    @Override
    public void techs(Techs t) {
        // The way in: paid with what the Overworld has.
        t.tech("hot_wind", "A Hot Wind", "There is a land with no water and no quiet. It has lakes of fire, and a lake is a lake to a pump.",
                "lava_engine", "good_bones", "verdigris iron tar", 80, 280, "", 8, 27);
        t.tech("singing_glass", "Singing Glass", "Shout at quartz for long enough and it shouts back. Keep what it says.",
                "echo_chamber", "hot_wind volt_press", "iron tar volt", 90, 340, "", 9, 27);
        t.tech("echo_press", "Echo Press", "A card that hears what is asked of it, and answers twice.",
                "echo_card", "singing_glass", "iron tar volt", 90, 360, "", 10, 27);

        // The first weeks: echo cards alone.
        t.tech("through_the_fire", "Through the Fire", "Lay the rail up to the gate and don't slow down.",
                "minecraft:powered_rail", "echo_press red_and_green", "iron volt echo", 90, 400, "portal_rail 1", 11, 24);
        t.tech("word_from_below", "Word from Below", "Two crystals that grew side by side never quite stop listening to each other.",
                "echo_relay", "echo_press bell_wire", "verdigris volt echo", 80, 380, "", 11, 25);
        t.tech("a_good_listener", "A Good Listener", "Your works shout all day long. Somebody may as well write it down as power.",
                "din_dynamo", "echo_press", "iron volt echo", 80, 380, "", 11, 26);
        t.tech("black_glass", "Black Glass", "Cool lava on cobblestone, slowly, and it forgets that it ever ran.",
                "minecraft:obsidian", "echo_press", "iron tar echo", 70, 360, "", 11, 27);
        t.tech("bottled_blaze", "Bottled Blaze", "Nobody has to ask the blazes any more. They are very relieved.",
                "minecraft:blaze_rod", "echo_press", "iron tar echo", 80, 380, "", 11, 28);
        t.tech("warm_feet", "Warm Feet", "Nether brick, sewn in where the draught used to be. Walk slowly and look as if you meant it.",
                "plug_cinder", "echo_press second_skin", "tar volt echo", 80, 380, "", 11, 30);
        t.tech("second_hearing", "Second Hearing", "The crystal heard them leave. It won't stop talking about it.",
                "plug_echo", "second_skin echo_press", "tar volt echo", 90, 400, "", 11, 31);
        t.tech("crystal_garden", "The Crystal Garden", "Water them with lava. They like it loud.",
                "echo_crystal", "black_glass", "tar volt echo", 100, 400, "", 12, 24);
        t.tech("the_quiet_machine", "The Quiet Machine", "It eats noise. It is always hungry.",
                "hush_post", "a_good_listener spun_wool", "tar volt echo", 110, 420, "", 12, 25);
        t.tech("old_bones", "Old Bones", "Deep down lies metal that was old when the rock was young. Sing to it nicely and less of it will do.",
                "minecraft:netherite_ingot", "black_glass star_press", "iron volt echo", 110, 420, "", 12, 27);
        t.tech("split_light", "Split Light", "Send the beam through a crystal and it arrives with friends.",
                "lens_turret", "bottled_blaze burning_glass", "tar volt echo", 110, 420, "beam_damage 0.5", 12, 28);

        // Settled: the black metal.
        t.tech("here_and_there", "Here and There", "Two rings that agree on being the same ring. Mind the step, it may be a very long one.",
                "echo_gate", "old_bones word_from_below through_the_fire", "volt star echo", 140, 460, "", 13, 24);
        t.tech("black_belts", "Black Belts", "Metal older than the rock, bent into a loop. Don't stand on it with your lunch.",
                "netherite_belt", "old_bones cut_and_polished", "iron volt echo", 120, 440, "", 13, 25);
        t.tech("fourth_shift", "Fourth Shift", "It is done before you have found the recipe.",
                "netherite_fabricator", "old_bones third_shift", "iron volt echo", 130, 440, "", 13, 26);
        t.tech("down_to_the_floor", "Down to the Floor", "Under every lode lies the rock they all came from. It never runs out, and it never forgives.",
                "deep_drill", "old_bones breaking_point", "iron star echo", 150, 480, "", 13, 27);
        t.tech("heavy_words", "Heavy Words", "A clip that only has to say it once.",
                "netherite_clip", "old_bones diamond_points", "tar star echo", 120, 440, "", 13, 28);
        t.tech("shout_back", "Shout Back", "The noise that brought them here can see them out again.",
                "howler", "old_bones a_good_listener", "volt star echo", 140, 460, "", 13, 29);

        // The Colossus.
        t.tech("something_larger", "Something Larger", "All the nests down there hum the same note, and none of them started it. Put whoever did on the map.",
                "listening_post", "shout_back heavy_words ear_to_the_ground", "tar volt star echo", 140, 480, "seam_finder 1", 14, 28);
        t.deed(COLOSSUS, "The Colossus", "It has slept through two worlds' worth of noise. Bring friends, or long guns, or both.",
                "seam_heart", "something_larger", "Bring down the Colossus of a Mother Seam", 15, 28);

        // And what his heart opens.
        t.tech("ours_now", "Ours Now", "Woken gently, and to the right note, rock remembers who was kind to it.",
                "tuner", "the_colossus tuning_mast", "volt star echo", 150, 500, "", 16, 26);
        t.tech("hot_air", "Hot Air", "It was only a matter of time until one of your ideas flew.",
                "skyship", "the_colossus four_wheels", "volt star echo", 160, 500, "", 16, 28);
        t.tech("one_note_two_worlds", "One Note, Two Worlds", "Hang a crystal where the iron was, and the other side will hear it too.",
                "crystal_clapper", "the_colossus the_great_bell", "volt star echo", 140, 480, "", 16, 30);

        // Without end.
        t.tech("long_echo", "The Long Echo", "It comes back, and comes back, and comes back a little faster. Again and again.",
                "echo_chamber", "crystal_garden star_press", "volt star echo", 140, 440, "echo_speed 0.08", 14, 24);
        t.endless("long_echo", 1.35);
        t.tech("shorter_way", "A Shorter Way", "The rings get used to each other. Every time a little more.",
                "echo_gate", "here_and_there", "volt star echo", 130, 440, "gate_cost 0.15", 14, 25);
        t.endless("shorter_way", 1.35);
        t.tech("louder_still", "Louder Still", "They heard it the first time. Say it again anyway.",
                "howler", "shout_back", "tar star echo", 130, 440, "howl 0.1", 14, 30);
        t.endless("louder_still", 1.35);
        t.tech("old_friends", "Old Friends", "The longer they stand with you, the less will move them.",
                "tuner", "ours_now", "volt star echo", 150, 460, "guard_health 0.1", 17, 26);
        t.endless("old_friends", 1.35);
    }
}
