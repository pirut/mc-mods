package io.github.pirut.clamorworks.logistics;

import com.mojang.serialization.MapCodec;
import io.github.pirut.clamorworks.core.belt.BeltGraph;
import io.github.pirut.clamorworks.machine.Txt;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Takes a belt from behind and deals its items out to the front, left and right. An item set on it only goes to the front. */
public final class DividerBlock extends FlowBlock {
    /** Up to the arrow that turns over it: low enough to step onto. */
    private static final VoxelShape SHAPE = box(0, 0, 0, 16, 9, 16);

    private final MapCodec<DividerBlock> codec;

    public DividerBlock(BeltTier tier, Properties properties) {
        super(tier, properties);
        this.codec = simpleCodec(p -> new DividerBlock(tier, p));
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    public MapCodec<DividerBlock> codec() {
        return codec;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    BeltGraph.Spec spec(BlockState state) {
        return new BeltGraph.Spec(BeltGraph.Kind.DIVIDER, dir(state.getValue(FACING)), BeltGraph.Slope.FLAT, tier.speed, 0);
    }

    @Override
    boolean gives(BlockState state, Direction to, int rise) {
        return rise == 0 && state.getValue(FACING) != to.getOpposite();
    }

    @Override
    boolean takes(BlockState state, Direction to) {
        return state.getValue(FACING) == to;
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(FACING, flow(ctx.getLevel(), ctx.getClickedPos(), ctx.getHorizontalDirection()));
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }

    /** With an item in hand: sets what goes to the front. */
    @Override
    public ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        boolean building = isTool(stack)
                || stack.getItem() instanceof BlockItem b && (b.getBlock() instanceof FlowBlock || hit.getDirection() != Direction.UP);
        if (stack.isEmpty() || building) return super.useItemOn(stack, state, level, pos, player, hand, hit);
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof BeltBlockEntity be) {
            be.setFilter(stack);
            player.displayClientMessage(Txt.of("divider.filter_set", "%s goes to the front, the rest to the sides", stack.getHoverName()), true);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    /** With an empty hand: clears it again, or takes an item if there is nothing to clear. */
    @Override
    public InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof BeltBlockEntity be && !be.filter().isEmpty()) {
            be.setFilter(ItemStack.EMPTY);
            player.displayClientMessage(Txt.of("divider.filter_cleared", "Everything is dealt out in turn"), true);
            return InteractionResult.CONSUME;
        }
        return super.useWithoutItem(state, level, pos, player, hit);
    }
}
