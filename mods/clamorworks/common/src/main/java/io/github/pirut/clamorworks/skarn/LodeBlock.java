package io.github.pirut.clamorworks.skarn;

import java.util.List;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.storage.loot.LootParams;

/** Ore that lies at the surface and lasts: each block gives about {@code (richness + 1) * 120} units before it is plain stone. */
public class LodeBlock extends Block {
    public static final int MAX_RICHNESS = 7;
    /**
     * On average, a block loses one step of richness after this many units. The lodes near the start of a world run low about the middle of the
     * game, and then it is time for a train.
     */
    public static final int UNITS_PER_STEP = 120;
    public static final IntegerProperty RICHNESS = IntegerProperty.create("richness", 0, MAX_RICHNESS);

    private final Supplier<? extends Item> unit;

    public LodeBlock(Supplier<? extends Item> unit, BlockBehaviour.Properties properties) {
        super(properties);
        this.unit = unit;
        registerDefaultState(stateDefinition.any().setValue(RICHNESS, 3));
    }

    /**
     * Takes one unit out of the lode or ore block at {@code pos}, which may use the block up a little. Returns EMPTY if there
     * is nothing to dig there (any more). This is what drills call.
     */
    public static ItemStack mine(ServerLevel level, BlockPos pos, RandomSource random) {
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof LodeBlock lode) {
            if (random.nextInt(UNITS_PER_STEP) == 0) level.setBlock(pos, lode.worn(state), Block.UPDATE_ALL);
            return new ItemStack(lode.item());
        }
        Ore ore = Ore.of(state);
        if (ore == null) return ItemStack.EMPTY;
        // Vanilla ore has no place to write down what is left: it is spent by chance, after about so many units
        if (random.nextInt(ore.units) == 0) level.setBlock(pos, ore.spent(state), Block.UPDATE_ALL);
        return new ItemStack(ore.item);
    }

    /** True if a drill over this block has something to dig: our lodes, and vanilla's ores. */
    public static boolean isLode(BlockState state) {
        return state.getBlock() instanceof LodeBlock || Ore.of(state) != null;
    }

    /** What a drill gets out of a block, or null if nothing. */
    @Nullable
    public static Item digs(BlockState state) {
        if (state.getBlock() instanceof LodeBlock lode) return lode.item();
        Ore ore = Ore.of(state);
        return ore == null ? null : ore.item;
    }

    /** About how many units are left in a block; 0 if it is no lode and no ore. */
    public static int unitsLeft(BlockState state) {
        if (state.getBlock() instanceof LodeBlock) return (state.getValue(RICHNESS) + 1) * UNITS_PER_STEP;
        Ore ore = Ore.of(state);
        return ore == null ? 0 : ore.units;
    }

    /** Vanilla's ores, by their tags, so that other mods' variants of them count as well. */
    private enum Ore {
        IRON(BlockTags.IRON_ORES, Items.RAW_IRON, 120), COPPER(BlockTags.COPPER_ORES, Items.RAW_COPPER, 150), COAL(BlockTags.COAL_ORES, Items.COAL, 120),
        REDSTONE(BlockTags.REDSTONE_ORES, Items.REDSTONE, 160), LAPIS(BlockTags.LAPIS_ORES, Items.LAPIS_LAZULI, 120),
        NETHER_GOLD(null, Items.GOLD_NUGGET, 160), GOLD(BlockTags.GOLD_ORES, Items.RAW_GOLD, 50), QUARTZ(null, Items.QUARTZ, 90),
        DIAMOND(BlockTags.DIAMOND_ORES, Items.DIAMOND, 14), EMERALD(BlockTags.EMERALD_ORES, Items.EMERALD, 14);

        @Nullable
        private final TagKey<Block> tag;
        private final Item item;
        /** How many it gives on average, all told. */
        private final int units;

        Ore(@Nullable TagKey<Block> tag, Item item, int units) {
            this.tag = tag;
            this.item = item;
            this.units = units;
        }

        private static final Ore[] ALL = values();

        @Nullable
        static Ore of(BlockState state) {
            // Nether gold is in vanilla's gold tag, but comes out as nuggets
            if (state.is(Blocks.NETHER_GOLD_ORE)) return NETHER_GOLD;
            if (state.is(Blocks.NETHER_QUARTZ_ORE)) return QUARTZ;
            for (Ore o : ALL) if (o.tag != null && state.is(o.tag)) return o;
            return null;
        }

        /** The rock it was in. */
        BlockState spent(BlockState state) {
            String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
            return (this == NETHER_GOLD || this == QUARTZ ? Blocks.NETHERRACK : id.startsWith("deepslate") ? Blocks.DEEPSLATE : Blocks.STONE).defaultBlockState();
        }
    }

    /** Goes of a drill that bring up one unit: 1 but for what sits very fast. */
    public int toil() {
        return 1;
    }

    /** What a unit of this lode is. */
    public Item item() {
        return unit.get();
    }

    /** The same lode a step poorer, or stone once it is spent. */
    public BlockState worn(BlockState state) {
        int richness = state.getValue(RICHNESS);
        return richness > 0 ? state.setValue(RICHNESS, richness - 1) : Blocks.STONE.defaultBlockState();
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(RICHNESS);
    }

    /** By hand: one unit a block, at the price of a whole step of richness (see {@link #playerDestroy}). */
    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        return List.of(new ItemStack(item()));
    }

    @Override
    public void playerDestroy(Level level, Player player, BlockPos pos, BlockState state, @Nullable BlockEntity blockEntity, ItemStack tool) {
        super.playerDestroy(level, player, pos, state, blockEntity, tool);
        level.setBlock(pos, worn(state), Block.UPDATE_ALL);
    }
}
