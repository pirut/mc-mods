package io.github.pirut.microcosm.gen;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The world that grows on one kind of block: its ground (top block, filler under it, the rock inside), how hilly it is,
 * and what stands on it. A block type with a profile gets shaped ground and plants on its top wherever that top is
 * open to the air. A whole-cube block with no world of its own gets gentle bare ground of itself.
 *
 * @param depth how far under the block's top the ground lies on average, in blocks
 * @param relief how much the ground rises and falls, in blocks
 * @param trees what stands in each 12 by 12 block plot, as chances out of 1,000 (the rest stay empty)
 * @param plants what grows on a single block of ground, as chances out of 1,000
 */
public record Profile(String name, ResourceKey<Biome> biome, BlockState top, BlockState filler, int fillDepth,
                      BlockState core, Chance<BlockState>[] veins, double depth, double relief,
                      Chance<Tree>[] trees, Chance<BlockState>[] plants) {
    /** One of several outcomes, by its chance out of 1,000. */
    public record Chance<T>(T what, int perMille) {}

    /** What can stand on the ground. */
    public enum Tree {
        OAK, BIRCH, SPRUCE, JUNGLE, ACACIA, DARK_OAK, MANGROVE, DEAD_TREE, CACTUS, ICE_SPIKE, BOULDER, RED_MUSHROOM, BROWN_MUSHROOM,
        CRIMSON_FUNGUS, WARPED_FUNGUS, BASALT_PILLAR, OBSIDIAN_PILLAR, BONE, DRIPSTONE
    }

    /** The outcome a roll from 0 to 999 lands on, or null when it lands on none. */
    public static <T> @Nullable T pick(Chance<T>[] chances, int roll) {
        for (Chance<T> chance : chances) {
            if (roll < chance.perMille) return chance.what;
            roll -= chance.perMille;
        }
        return null;
    }

    @SafeVarargs private static <T> Chance<T>[] of(Chance<T>... chances) { return chances; }
    private static Chance<BlockState> block(Block block, int perMille) { return new Chance<>(block.defaultBlockState(), perMille); }
    private static Chance<Tree> tree(Tree tree, int perMille) { return new Chance<>(tree, perMille); }
    private static BlockState state(Block block) { return block.defaultBlockState(); }

    public static final Profile MEADOW = new Profile("meadow", Biomes.MEADOW, state(Blocks.GRASS_BLOCK), state(Blocks.DIRT), 3,
            state(Blocks.DIRT), of(block(Blocks.COARSE_DIRT, 50), block(Blocks.STONE, 30)), 5, 15,
            of(tree(Tree.OAK, 200), tree(Tree.BIRCH, 80)),
            of(block(Blocks.SHORT_GRASS, 260), block(Blocks.DANDELION, 18), block(Blocks.POPPY, 18), block(Blocks.CORNFLOWER, 12),
                    block(Blocks.OXEYE_DAISY, 12), block(Blocks.ALLIUM, 8)));

    public static final Profile DESERT = new Profile("desert", Biomes.DESERT, state(Blocks.SAND), state(Blocks.SAND), 4,
            state(Blocks.SANDSTONE), of(block(Blocks.SMOOTH_SANDSTONE, 40)), 4, 19,
            of(tree(Tree.CACTUS, 70)), of(block(Blocks.DEAD_BUSH, 25)));

    /** The strand where land runs down into water: bare sand. */
    public static final Profile BEACH = new Profile("beach", Biomes.BEACH, state(Blocks.SAND), state(Blocks.SAND), 4,
            state(Blocks.SANDSTONE), of(), 4, 19, of(), of());

    public static final Profile BADLANDS = new Profile("badlands", Biomes.BADLANDS, state(Blocks.RED_SAND), state(Blocks.RED_SAND), 3,
            state(Blocks.TERRACOTTA), of(block(Blocks.ORANGE_TERRACOTTA, 150), block(Blocks.YELLOW_TERRACOTTA, 60), block(Blocks.RED_SANDSTONE, 60)), 4, 17,
            of(tree(Tree.CACTUS, 40)), of(block(Blocks.DEAD_BUSH, 40)));

    public static final Profile TUNDRA = new Profile("tundra", Biomes.SNOWY_PLAINS, state(Blocks.SNOW_BLOCK), state(Blocks.SNOW_BLOCK), 3,
            state(Blocks.PACKED_ICE), of(block(Blocks.BLUE_ICE, 40), block(Blocks.SNOW_BLOCK, 80)), 3, 9,
            of(tree(Tree.ICE_SPIKE, 60), tree(Tree.SPRUCE, 60)), of());

    public static final Profile MOUNTAINS = new Profile("mountains", Biomes.WINDSWEPT_HILLS, state(Blocks.STONE), state(Blocks.STONE), 1,
            state(Blocks.STONE), of(block(Blocks.ANDESITE, 70), block(Blocks.GRAVEL, 15), block(Blocks.COAL_ORE, 6), block(Blocks.IRON_ORE, 3)), 3, 24,
            of(tree(Tree.BOULDER, 70)), of());

    public static final Profile JUNGLE = new Profile("jungle", Biomes.JUNGLE, state(Blocks.MOSS_BLOCK), state(Blocks.ROOTED_DIRT), 3,
            state(Blocks.DIRT), of(block(Blocks.CLAY, 40), block(Blocks.MOSS_BLOCK, 60)), 5, 17,
            of(tree(Tree.JUNGLE, 300), tree(Tree.OAK, 60)),
            of(block(Blocks.SHORT_GRASS, 200), block(Blocks.FERN, 120), block(Blocks.MOSS_CARPET, 90), block(Blocks.AZALEA, 30),
                    block(Blocks.FLOWERING_AZALEA, 15)));

    public static final Profile FIELD = new Profile("field", Biomes.PLAINS, state(Blocks.DIRT), state(Blocks.DIRT), 3,
            state(Blocks.DIRT), of(block(Blocks.COARSE_DIRT, 80), block(Blocks.GRAVEL, 20)), 4, 10,
            of(tree(Tree.OAK, 40), tree(Tree.DEAD_TREE, 30)), of(block(Blocks.SHORT_GRASS, 90), block(Blocks.DEAD_BUSH, 10)));

    public static final Profile SAVANNA = new Profile("savanna", Biomes.SAVANNA, state(Blocks.COARSE_DIRT), state(Blocks.DIRT), 3,
            state(Blocks.DIRT), of(block(Blocks.COARSE_DIRT, 120), block(Blocks.STONE, 30)), 4, 12,
            of(tree(Tree.ACACIA, 130), tree(Tree.DEAD_TREE, 30)), of(block(Blocks.SHORT_GRASS, 120), block(Blocks.DEAD_BUSH, 25)));

    public static final Profile ROOTS = new Profile("roots", Biomes.LUSH_CAVES, state(Blocks.ROOTED_DIRT), state(Blocks.ROOTED_DIRT), 3,
            state(Blocks.DIRT), of(block(Blocks.ROOTED_DIRT, 200), block(Blocks.MOSS_BLOCK, 40)), 4, 12,
            of(tree(Tree.OAK, 90)), of(block(Blocks.SHORT_GRASS, 60), block(Blocks.MOSS_CARPET, 60), block(Blocks.AZALEA, 25)));

    public static final Profile TAIGA = new Profile("taiga", Biomes.OLD_GROWTH_PINE_TAIGA, state(Blocks.PODZOL), state(Blocks.DIRT), 3,
            state(Blocks.DIRT), of(block(Blocks.COARSE_DIRT, 60), block(Blocks.STONE, 30)), 5, 16,
            of(tree(Tree.SPRUCE, 380), tree(Tree.BOULDER, 40)), of(block(Blocks.FERN, 160), block(Blocks.SHORT_GRASS, 40), block(Blocks.MOSS_CARPET, 20)));

    public static final Profile MUSHROOMS = new Profile("mushrooms", Biomes.MUSHROOM_FIELDS, state(Blocks.MYCELIUM), state(Blocks.DIRT), 3,
            state(Blocks.DIRT), of(block(Blocks.STONE, 30)), 5, 18,
            of(tree(Tree.RED_MUSHROOM, 110), tree(Tree.BROWN_MUSHROOM, 110)), of(block(Blocks.RED_MUSHROOM, 25), block(Blocks.BROWN_MUSHROOM, 25)));

    public static final Profile SWAMP = new Profile("swamp", Biomes.MANGROVE_SWAMP, state(Blocks.MUD), state(Blocks.MUD), 4,
            state(Blocks.PACKED_MUD), of(block(Blocks.CLAY, 80), block(Blocks.MUD, 100)), 5, 8,
            of(tree(Tree.MANGROVE, 220)), of(block(Blocks.MOSS_CARPET, 50)));

    public static final Profile CLAY = new Profile("clay", Biomes.RIVER, state(Blocks.CLAY), state(Blocks.CLAY), 3,
            state(Blocks.CLAY), of(block(Blocks.GRAVEL, 40), block(Blocks.SAND, 40)), 5, 7, of(tree(Tree.BOULDER, 30)), of());

    public static final Profile GRAVEL = new Profile("gravel", Biomes.WINDSWEPT_GRAVELLY_HILLS, state(Blocks.GRAVEL), state(Blocks.GRAVEL), 4,
            state(Blocks.STONE), of(block(Blocks.GRAVEL, 150), block(Blocks.ANDESITE, 60)), 4, 22, of(tree(Tree.BOULDER, 90)), of());

    public static final Profile CANYON = new Profile("canyon", Biomes.DESERT, state(Blocks.SANDSTONE), state(Blocks.SANDSTONE), 2,
            state(Blocks.SANDSTONE), of(block(Blocks.SMOOTH_SANDSTONE, 120), block(Blocks.CUT_SANDSTONE, 60)), 4, 24,
            of(tree(Tree.CACTUS, 25), tree(Tree.BOULDER, 20)), of());

    public static final Profile RED_CANYON = new Profile("red_canyon", Biomes.ERODED_BADLANDS, state(Blocks.RED_SANDSTONE), state(Blocks.RED_SANDSTONE), 2,
            state(Blocks.RED_SANDSTONE), of(block(Blocks.SMOOTH_RED_SANDSTONE, 120), block(Blocks.ORANGE_TERRACOTTA, 80)), 4, 24,
            of(tree(Tree.CACTUS, 25)), of());

    public static final Profile GLACIER = new Profile("glacier", Biomes.ICE_SPIKES, state(Blocks.PACKED_ICE), state(Blocks.PACKED_ICE), 3,
            state(Blocks.PACKED_ICE), of(block(Blocks.BLUE_ICE, 120), block(Blocks.SNOW_BLOCK, 60)), 4, 14, of(tree(Tree.ICE_SPIKE, 200)), of());

    public static final Profile DEEP = new Profile("deep", Biomes.STONY_PEAKS, state(Blocks.DEEPSLATE), state(Blocks.DEEPSLATE), 1,
            state(Blocks.DEEPSLATE), of(block(Blocks.TUFF, 100), block(Blocks.COBBLED_DEEPSLATE, 60)), 3, 26, of(tree(Tree.DRIPSTONE, 60)), of());

    public static final Profile NETHER = new Profile("nether", Biomes.NETHER_WASTES, state(Blocks.NETHERRACK), state(Blocks.NETHERRACK), 1,
            state(Blocks.NETHERRACK), of(block(Blocks.SOUL_SAND, 40), block(Blocks.GRAVEL, 40), block(Blocks.MAGMA_BLOCK, 20)), 4, 22,
            of(tree(Tree.BASALT_PILLAR, 40)), of());

    public static final Profile CRIMSON = new Profile("crimson", Biomes.CRIMSON_FOREST, state(Blocks.CRIMSON_NYLIUM), state(Blocks.NETHERRACK), 3,
            state(Blocks.NETHERRACK), of(block(Blocks.NETHER_WART_BLOCK, 40)), 5, 16,
            of(tree(Tree.CRIMSON_FUNGUS, 300)), of(block(Blocks.CRIMSON_ROOTS, 150), block(Blocks.CRIMSON_FUNGUS, 30)));

    public static final Profile WARPED = new Profile("warped", Biomes.WARPED_FOREST, state(Blocks.WARPED_NYLIUM), state(Blocks.NETHERRACK), 3,
            state(Blocks.NETHERRACK), of(block(Blocks.WARPED_WART_BLOCK, 40)), 5, 16,
            of(tree(Tree.WARPED_FUNGUS, 300)), of(block(Blocks.WARPED_ROOTS, 120), block(Blocks.NETHER_SPROUTS, 120), block(Blocks.WARPED_FUNGUS, 30)));

    public static final Profile SOULS = new Profile("souls", Biomes.SOUL_SAND_VALLEY, state(Blocks.SOUL_SAND), state(Blocks.SOUL_SOIL), 4,
            state(Blocks.SOUL_SOIL), of(block(Blocks.SOUL_SAND, 150), block(Blocks.BONE_BLOCK, 15)), 5, 14,
            of(tree(Tree.BONE, 70), tree(Tree.BASALT_PILLAR, 40)), of());

    public static final Profile END = new Profile("end", Biomes.END_HIGHLANDS, state(Blocks.END_STONE), state(Blocks.END_STONE), 1,
            state(Blocks.END_STONE), of(), 4, 20, of(tree(Tree.OBSIDIAN_PILLAR, 45)), of());

    public static final Profile SCULK = new Profile("sculk", Biomes.DEEP_DARK, state(Blocks.SCULK), state(Blocks.DEEPSLATE), 2,
            state(Blocks.DEEPSLATE), of(block(Blocks.SCULK, 150)), 4, 14, of(tree(Tree.DRIPSTONE, 30)), of());

    private static final Map<Block, Profile> BY_BLOCK = new IdentityHashMap<>();
    static {
        BY_BLOCK.put(Blocks.GRASS_BLOCK, MEADOW);
        BY_BLOCK.put(Blocks.SAND, DESERT);
        BY_BLOCK.put(Blocks.RED_SAND, BADLANDS);
        BY_BLOCK.put(Blocks.SNOW_BLOCK, TUNDRA);
        BY_BLOCK.put(Blocks.STONE, MOUNTAINS);
        BY_BLOCK.put(Blocks.MOSS_BLOCK, JUNGLE);
        BY_BLOCK.put(Blocks.DIRT, FIELD);
        BY_BLOCK.put(Blocks.COARSE_DIRT, SAVANNA);
        BY_BLOCK.put(Blocks.ROOTED_DIRT, ROOTS);
        BY_BLOCK.put(Blocks.PODZOL, TAIGA);
        BY_BLOCK.put(Blocks.MYCELIUM, MUSHROOMS);
        for (Block block : new Block[]{Blocks.MUD, Blocks.PACKED_MUD, Blocks.MUDDY_MANGROVE_ROOTS}) BY_BLOCK.put(block, SWAMP);
        BY_BLOCK.put(Blocks.CLAY, CLAY);
        BY_BLOCK.put(Blocks.GRAVEL, GRAVEL);
        for (Block block : new Block[]{Blocks.SANDSTONE, Blocks.SMOOTH_SANDSTONE, Blocks.CUT_SANDSTONE, Blocks.CHISELED_SANDSTONE}) BY_BLOCK.put(block, CANYON);
        for (Block block : new Block[]{Blocks.RED_SANDSTONE, Blocks.SMOOTH_RED_SANDSTONE, Blocks.CUT_RED_SANDSTONE, Blocks.CHISELED_RED_SANDSTONE}) BY_BLOCK.put(block, RED_CANYON);
        for (Block block : new Block[]{Blocks.ICE, Blocks.PACKED_ICE, Blocks.BLUE_ICE}) BY_BLOCK.put(block, GLACIER);
        for (Block block : new Block[]{Blocks.DEEPSLATE, Blocks.COBBLED_DEEPSLATE}) BY_BLOCK.put(block, DEEP);
        for (Block block : new Block[]{Blocks.NETHERRACK, Blocks.MAGMA_BLOCK}) BY_BLOCK.put(block, NETHER);
        BY_BLOCK.put(Blocks.CRIMSON_NYLIUM, CRIMSON);
        BY_BLOCK.put(Blocks.WARPED_NYLIUM, WARPED);
        for (Block block : new Block[]{Blocks.SOUL_SAND, Blocks.SOUL_SOIL}) BY_BLOCK.put(block, SOULS);
        BY_BLOCK.put(Blocks.END_STONE, END);
        BY_BLOCK.put(Blocks.SCULK, SCULK);
    }

    /** Rocks that are their own bare, hilly ground. */
    private static final Set<Block> ROCKS = Set.of(Blocks.GRANITE, Blocks.DIORITE, Blocks.ANDESITE, Blocks.COBBLESTONE, Blocks.MOSSY_COBBLESTONE,
            Blocks.TUFF, Blocks.CALCITE, Blocks.DRIPSTONE_BLOCK, Blocks.BASALT, Blocks.SMOOTH_BASALT, Blocks.BLACKSTONE, Blocks.OBSIDIAN);

    // Tags can change on reload. Cache each kind separately so the current tags always decide.
    private static final Map<Block, Profile> ROCKY = new ConcurrentHashMap<>();
    private static final Map<Block, Profile> MESA = new ConcurrentHashMap<>();
    private static final Map<Block, Profile> WOODY = new ConcurrentHashMap<>();
    // Plain ground keeps the exact bulk state, even when it stands in for another block (e.g. cobblestone for a furnace).
    private static final Map<BlockState, Profile> PLAIN = new ConcurrentHashMap<>();

    /** The world that grows on a block that has one of its own, or null: see {@link #plain} for the rest. */
    public static @Nullable Profile of(BlockState state) {
        Block block = state.getBlock();
        Profile known = BY_BLOCK.get(block);
        if (known != null) return known;
        if (ROCKS.contains(block)) return ROCKY.computeIfAbsent(block, Profile::rocky);
        if (state.is(BlockTags.TERRACOTTA)) return MESA.computeIfAbsent(block, Profile::mesa);
        if (state.is(BlockTags.LOGS)) return WOODY.computeIfAbsent(block, Profile::woody);
        return null;
    }

    /** Gentle bare ground of one block, for a whole-cube block with no world of its own: {@code bulk} is what its region is made of. */
    public static Profile plain(BlockState bulk) {
        return PLAIN.computeIfAbsent(bulk, state -> new Profile("plain", Biomes.PLAINS, state, state, 0, state, of(), 2, 5, of(), of()));
    }

    private static Profile rocky(Block block) {
        boolean dark = block == Blocks.BASALT || block == Blocks.SMOOTH_BASALT || block == Blocks.BLACKSTONE;
        Tree tree = dark ? Tree.BASALT_PILLAR : block == Blocks.DRIPSTONE_BLOCK ? Tree.DRIPSTONE : block == Blocks.OBSIDIAN ? Tree.OBSIDIAN_PILLAR : Tree.BOULDER;
        return new Profile("rocky", dark ? Biomes.BASALT_DELTAS : Biomes.STONY_PEAKS, state(block), state(block), 0, state(block), of(), 3, 22,
                of(tree(tree, 70)), of());
    }

    private static Profile mesa(Block block) {
        return new Profile("mesa", Biomes.BADLANDS, state(block), state(block), 0, state(block), of(block(Blocks.TERRACOTTA, 60)), 4, 20,
                of(tree(Tree.CACTUS, 20)), of(block(Blocks.DEAD_BUSH, 15)));
    }

    /** The top of a log: bark country, with moss and the odd giant mushroom. */
    private static Profile woody(Block block) {
        return new Profile("woody", Biomes.FOREST, state(block), state(block), 0, state(block), of(), 2, 6,
                of(tree(Tree.BROWN_MUSHROOM, 25), tree(Tree.RED_MUSHROOM, 15)), of(block(Blocks.MOSS_CARPET, 60)));
    }

    /** The deepest any profile's ground can lie under its block's top. */
    public static final int DEEPEST = 28;
}
