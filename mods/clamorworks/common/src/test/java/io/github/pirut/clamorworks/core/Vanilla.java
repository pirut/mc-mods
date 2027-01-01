package io.github.pirut.clamorworks.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The vanilla items our recipes may ask for, and what each is made of. Plain Java has no item registry to look in, so a typo in a
 * recipe is caught here. Missing one? Add it: to FOUND if it is dug up, grown or dropped, else a line "id = ingredients" ("/ n" when it makes n).
 * Wood counts as a stick here.
 */
final class Vanilla {
    private static final String COLORS = "white light_gray gray black brown red orange yellow lime green cyan light_blue blue purple magenta pink";

    private static final String FOUND = """
            raw_iron raw_copper raw_gold coal diamond redstone lapis_lazuli emerald quartz amethyst_shard flint clay_ball
            cobblestone stone cobbled_deepslate deepslate tuff andesite diorite granite calcite dripstone_block gravel sand red_sand dirt moss_block
            snow_block snowball ice packed_ice blue_ice obsidian crying_obsidian sponge mud
            stick oak_planks oak_log bamboo sugar_cane wheat kelp dried_kelp vine cactus honeycomb honey_bottle slime_ball egg charcoal
            string leather feather bone bone_meal gunpowder spider_eye rotten_flesh ender_pearl ink_sac glow_ink_sac phantom_membrane rabbit_hide
            glowstone_dust blaze_rod magma_cream ghast_tear netherrack soul_sand soul_soil magma_block basalt blackstone nether_wart ancient_debris
            end_stone shulker_shell chorus_fruit prismarine_shard prismarine_crystals nautilus_shell heart_of_the_sea echo_shard breeze_rod
            name_tag saddle bell sculk_sensor sculk elytra nether_star goat_horn trident
            """;

    private static final String MADE = """
            iron_block = 9 iron_ingot
            copper_block = 9 copper_ingot
            gold_block = 9 gold_ingot
            diamond_block = 9 diamond
            coal_block = 9 coal
            redstone_block = 9 redstone
            lapis_block = 9 lapis_lazuli
            emerald_block = 9 emerald
            slime_block = 9 slime_ball
            honey_block = 4 honey_bottle
            hay_block = 9 wheat
            glowstone = 4 glowstone_dust
            iron_nugget = 1 iron_ingot / 9
            gold_nugget = 1 gold_ingot / 9
            netherite_scrap = 1 ancient_debris
            netherite_ingot = 4 netherite_scrap, 4 gold_ingot
            netherite_block = 9 netherite_ingot
            nether_brick = 1 netherrack
            nether_bricks = 4 nether_brick
            smooth_stone = 1 stone
            stone_bricks = 4 stone / 4
            stone_slab = 3 stone / 6
            stone_button = 1 stone
            stone_pressure_plate = 2 stone
            deepslate_bricks = 4 cobbled_deepslate / 4
            brick = 1 clay_ball
            bricks = 4 brick
            terracotta = 4 clay_ball
            white_concrete = 4 sand, 4 gravel, 1 white_dye / 8
            glass_pane = 6 glass / 16
            glass_bottle = 3 glass / 3
            tinted_glass = 1 glass, 4 amethyst_shard / 2
            paper = 3 sugar_cane / 3
            sugar = 1 sugar_cane
            book = 3 paper, 1 leather
            writable_book = 1 book, 1 ink_sac, 1 feather
            bookshelf = 6 stick, 3 book
            lectern = 4 stick, 1 bookshelf
            map = 8 paper, 1 compass
            oak_sign = 7 stick / 3
            item_frame = 8 stick, 1 leather
            glow_item_frame = 1 item_frame, 1 glow_ink_sac
            painting = 8 stick, 1 white_wool
            armor_stand = 6 stick, 1 stone_slab
            crafting_table = 4 stick
            chest = 8 stick
            barrel = 8 stick
            ladder = 7 stick / 3
            scaffolding = 6 bamboo, 1 string / 6
            oak_slab = 3 stick / 6
            oak_door = 6 stick / 3
            oak_trapdoor = 6 stick / 2
            oak_fence = 5 stick / 3
            torch = 1 coal, 1 stick / 4
            campfire = 6 stick, 1 coal
            lantern = 8 iron_nugget, 1 torch
            candle = 1 string, 1 honeycomb
            furnace = 8 cobblestone
            smoker = 4 stick, 1 furnace
            blast_furnace = 5 iron_ingot, 3 smooth_stone, 1 furnace
            cauldron = 7 iron_ingot
            bucket = 3 iron_ingot
            hopper = 5 iron_ingot, 1 chest
            iron_bars = 6 iron_ingot / 16
            iron_door = 6 iron_ingot / 3
            iron_trapdoor = 4 iron_ingot
            heavy_weighted_pressure_plate = 2 iron_ingot
            light_weighted_pressure_plate = 2 gold_ingot
            chain = 2 iron_nugget, 1 iron_ingot
            anvil = 4 iron_ingot, 3 iron_block
            shears = 2 iron_ingot
            flint_and_steel = 1 iron_ingot, 1 flint
            lightning_rod = 3 copper_ingot
            copper_grate = 4 copper_block / 16
            cut_copper = 4 copper_block / 16
            copper_bulb = 3 copper_block, 1 blaze_rod, 1 redstone / 4
            copper_door = 6 copper_ingot / 3
            copper_trapdoor = 6 copper_ingot / 2
            lever = 1 cobblestone, 1 stick
            tripwire_hook = 2 stick, 1 iron_ingot / 2
            redstone_torch = 1 redstone, 1 stick
            repeater = 3 stone, 2 redstone_torch, 1 redstone
            comparator = 3 stone, 3 redstone_torch, 1 quartz
            redstone_lamp = 4 redstone, 1 glowstone
            observer = 6 cobblestone, 2 redstone, 1 quartz
            dropper = 7 cobblestone, 1 redstone
            dispenser = 7 cobblestone, 1 bow, 1 redstone
            crafter = 5 iron_ingot, 2 redstone, 1 crafting_table, 1 dropper
            piston = 4 cobblestone, 3 stick, 1 iron_ingot, 1 redstone
            sticky_piston = 1 piston, 1 slime_ball
            target = 4 redstone, 1 hay_block
            note_block = 8 stick, 1 redstone
            jukebox = 8 stick, 1 diamond
            daylight_detector = 3 glass, 3 quartz, 3 oak_slab
            tnt = 5 gunpowder, 4 sand
            rail = 6 iron_ingot, 1 stick / 16
            powered_rail = 6 gold_ingot, 1 stick, 1 redstone / 6
            detector_rail = 6 iron_ingot, 1 stone_pressure_plate, 1 redstone / 6
            activator_rail = 6 iron_ingot, 2 stick, 1 redstone_torch / 6
            minecart = 5 iron_ingot
            chest_minecart = 1 minecart, 1 chest
            hopper_minecart = 1 minecart, 1 hopper
            furnace_minecart = 1 minecart, 1 furnace
            tnt_minecart = 1 minecart, 1 tnt
            compass = 4 iron_ingot, 1 redstone
            clock = 4 gold_ingot, 1 redstone
            spyglass = 2 copper_ingot, 1 amethyst_shard
            lead = 4 string, 1 slime_ball / 2
            bow = 3 stick, 3 string
            crossbow = 3 stick, 2 string, 1 iron_ingot, 1 tripwire_hook
            arrow = 1 flint, 1 stick, 1 feather / 4
            shield = 6 stick, 1 iron_ingot
            fire_charge = 1 blaze_powder, 1 coal, 1 gunpowder / 3
            firework_rocket = 1 paper, 1 gunpowder / 3
            leather_helmet = 5 leather
            leather_chestplate = 8 leather
            leather_leggings = 7 leather
            leather_boots = 4 leather
            iron_helmet = 5 iron_ingot
            iron_chestplate = 8 iron_ingot
            iron_leggings = 7 iron_ingot
            iron_boots = 4 iron_ingot
            diamond_helmet = 5 diamond
            diamond_chestplate = 8 diamond
            diamond_leggings = 7 diamond
            diamond_boots = 4 diamond
            iron_sword = 2 iron_ingot, 1 stick
            iron_pickaxe = 3 iron_ingot, 2 stick
            diamond_pickaxe = 3 diamond, 2 stick
            blaze_powder = 1 blaze_rod / 2
            ender_eye = 1 ender_pearl, 1 blaze_powder
            ender_chest = 8 obsidian, 1 ender_eye
            shulker_box = 2 shulker_shell, 1 chest
            sea_lantern = 5 prismarine_crystals, 4 prismarine_shard
            lodestone = 8 stone_bricks, 1 netherite_ingot
            beacon = 5 glass, 3 obsidian, 1 nether_star
            conduit = 8 nautilus_shell, 1 heart_of_the_sea
            wind_charge = 1 breeze_rod / 4
            """;

    /** How an item is made; {@code from} is empty for what is found. */
    record Item(String id, List<Ing> from, int makes) {}

    /** By full id. */
    static final Map<String, Item> ALL = new LinkedHashMap<>();

    static {
        for (String id : FOUND.trim().split("\\s+")) put(id, List.of(), 1);
        for (String c : COLORS.split(" ")) {
            put(c + "_wool", List.of(), 1);
            put(c + "_dye", List.of(), 1);
            put(c + "_carpet", List.of(new Ing("minecraft:" + c + "_wool", 2)), 3);
            put(c + "_stained_glass", List.of(new Ing("minecraft:glass", 8), new Ing("minecraft:" + c + "_dye", 1)), 8);
        }
        for (String line : MADE.strip().split("\\s*\\n\\s*")) {
            String[] sides = line.split(" = "), much = sides[1].split(" / ");
            List<Ing> from = new ArrayList<>();
            for (String part : much[0].split(", ")) from.add(new Ing("minecraft:" + part.split(" ")[1], Integer.parseInt(part.split(" ")[0])));
            put(sides[0], from, much.length > 1 ? Integer.parseInt(much[1]) : 1);
        }
        // These come out of our own recipe list, and out of any furnace.
        for (String id : "iron_ingot copper_ingot gold_ingot glass".split(" ")) {
            put(id, List.of(new Ing("minecraft:" + (id.equals("glass") ? "sand" : "raw_" + id.replace("_ingot", "")), 1)), 1);
        }
    }

    private static void put(String id, List<Ing> from, int makes) {
        if (ALL.put("minecraft:" + id, new Item("minecraft:" + id, from, makes)) != null) throw new IllegalStateException("twice in the table: " + id);
    }

    private Vanilla() {}
}
