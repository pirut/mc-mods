package io.github.pirut.clamorworks.logistics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** Item of a belt, dive or divider. Used on top of a belt it goes where that belt leads, which is how a line is carried on. */
public final class FlowItem extends BlockItem {
    public FlowItem(Block block, Item.Properties properties) {
        super(block, properties);
    }

    @Nullable
    @Override
    public BlockPlaceContext updatePlacementContext(BlockPlaceContext ctx) {
        if (ctx.getClickedFace() != Direction.UP || ctx.replacingClickedOnBlock() || ctx.isSecondaryUseActive()) return ctx;
        Level level = ctx.getLevel();
        BlockPos on = ctx.getClickedPos().below();
        BlockState state = level.getBlockState(on);
        if (!(state.getBlock() instanceof FlowBlock flow)) return ctx;
        Direction facing = state.getValue(FlowBlock.FACING);
        // The far side of an entrance is underground: the matching exit goes wherever it is put
        if (state.getBlock() instanceof DiveBlock && !state.getValue(DiveBlock.EXIT)) return null;
        BlockPos next = on.relative(facing);
        if (flow.gives(state, facing, 1)) next = next.above();
        return level.getBlockState(next).canBeReplaced() ? BlockPlaceContext.at(ctx, next, Direction.UP) : null;
    }
}
