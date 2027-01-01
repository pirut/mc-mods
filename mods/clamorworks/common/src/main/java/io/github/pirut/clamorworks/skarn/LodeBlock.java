package io.github.pirut.clamorworks.skarn;

import java.util.List;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.storage.loot.LootParams;

/** Ore that lies at the surface and lasts: each block gives about {@code (richness + 1) * 250} units before it is plain stone. */
public class LodeBlock extends Block {
    public static final int MAX_RICHNESS = 7;
    /** On average, a block loses one step of richness after this many units. */
    public static final int UNITS_PER_STEP = 250;
    public static final IntegerProperty RICHNESS = IntegerProperty.create("richness", 0, MAX_RICHNESS);

    private final Supplier<? extends Item> unit;

    public LodeBlock(Supplier<? extends Item> unit, BlockBehaviour.Properties properties) {
        super(properties);
        this.unit = unit;
        registerDefaultState(stateDefinition.any().setValue(RICHNESS, 3));
    }

    /**
     * Takes one unit out of the lode at {@code pos}, which may use the block up a little. Returns EMPTY if there is no
     * lode there (any more). This is what drills call.
     */
    public static ItemStack mine(ServerLevel level, BlockPos pos, RandomSource random) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof LodeBlock lode)) return ItemStack.EMPTY;
        if (random.nextInt(UNITS_PER_STEP) == 0) level.setBlock(pos, lode.worn(state), Block.UPDATE_ALL);
        return new ItemStack(lode.item());
    }

    /** True if a drill over this block has something to dig. */
    public static boolean isLode(BlockState state) {
        return state.getBlock() instanceof LodeBlock;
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
