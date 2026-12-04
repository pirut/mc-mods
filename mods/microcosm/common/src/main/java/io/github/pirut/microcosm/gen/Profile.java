package io.github.pirut.microcosm.gen;

import java.util.IdentityHashMap;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The world that grows on one kind of block: its ground (top block, filler under it, the rock inside), how hilly it is,
 * and what stands on it. A block type with a profile gets shaped ground and plants on its top wherever that top is
 * open to the air; every other block is a plain giant cube of itself.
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
    public enum Tree { OAK, BIRCH, SPRUCE, JUNGLE, CACTUS, ICE_SPIKE, BOULDER }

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

    private static final Map<Block, Profile> BY_BLOCK = new IdentityHashMap<>();
    static {
        BY_BLOCK.put(Blocks.GRASS_BLOCK, MEADOW);
        BY_BLOCK.put(Blocks.SAND, DESERT);
        BY_BLOCK.put(Blocks.RED_SAND, BADLANDS);
        BY_BLOCK.put(Blocks.SNOW_BLOCK, TUNDRA);
        BY_BLOCK.put(Blocks.STONE, MOUNTAINS);
        BY_BLOCK.put(Blocks.MOSS_BLOCK, JUNGLE);
    }

    /** The world that grows on a block, or null for a block that is only a giant cube of itself. */
    public static @Nullable Profile of(BlockState state) { return BY_BLOCK.get(state.getBlock()); }

    /** The deepest any profile's ground can lie under its block's top. */
    public static final int DEEPEST = 28;
}
