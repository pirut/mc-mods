package io.github.pirut.clamorworks.heat;

import com.mojang.serialization.MapCodec;
import io.github.pirut.clamorworks.logistics.FluidGrid;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.world.Chunks;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/** One end of a pipe under the ground. A pipe joins it at its open side; from there it runs the other way, to the next end that faces back. */
public final class PipeDiveBlock extends BaseEntityBlock implements FluidGrid.Piece {
    public static final MapCodec<PipeDiveBlock> CODEC = simpleCodec(PipeDiveBlock::new);
    /** The open side. */
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    /** Most blocks from one end to the other. */
    public static final int REACH = 12;
    private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 12, 16);

    public PipeDiveBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    public MapCodec<PipeDiveBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
        Txt.tip(getDescriptionId(), lines);
    }

    // ------------------------------------------------------------------ the two ends

    @Override
    public boolean open(BlockState state, Direction side) {
        return state.getValue(FACING) == side;
    }

    /** The nearest end along its line, if that one faces back; an end that faces the same way starts a tunnel of its own. */
    @Nullable
    @Override
    public BlockPos beyond(Level level, BlockPos pos, BlockState state) {
        return partner(level, pos, state.getValue(FACING));
    }

    @Nullable
    private static BlockPos partner(Level level, BlockPos pos, Direction open) {
        for (int i = 1; i <= REACH; i++) {
            BlockPos at = pos.relative(open, -i);
            BlockState s = Chunks.state(level, at);
            if (s == null) return null;
            if (!(s.getBlock() instanceof PipeDiveBlock) || s.getValue(FACING).getAxis() != open.getAxis()) continue;
            return s.getValue(FACING) == open.getOpposite() ? at : null;
        }
        return null;
    }

    /** An end in reach that is still alone is met; otherwise it goes down where the player looks. */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        Level level = ctx.getLevel();
        Direction look = ctx.getHorizontalDirection();
        for (Direction open : new Direction[] {look, look.getOpposite()}) {
            BlockPos other = partner(level, ctx.getClickedPos(), open);
            if (other != null && partner(level, other, open.getOpposite()) == null) return defaultBlockState().setValue(FACING, open);
        }
        return defaultBlockState().setValue(FACING, look.getOpposite());
    }

    /** Every end on this line within reach may have a new partner, or none. */
    private static void tell(Level level, BlockPos pos, Direction.Axis axis) {
        if (!(level instanceof ServerLevel server)) return;
        FluidGrid grid = FluidGrid.of(server);
        for (int i = -REACH; i <= REACH; i++) {
            BlockPos at = pos.relative(axis, i);
            BlockState s = i == 0 ? null : Chunks.state(level, at);
            if (s != null && s.getBlock() instanceof PipeDiveBlock) grid.changed(at);
        }
    }

    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        if (!old.equals(state)) tell(level, pos, state.getValue(FACING).getAxis());
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        super.onRemove(state, level, pos, next, moving);
        if (!next.equals(state)) tell(level, pos, state.getValue(FACING).getAxis());
    }

    @Override
    public void neighborChanged(BlockState state, Level level, BlockPos pos, Block from, BlockPos fromPos, boolean moving) {
        if (level instanceof ServerLevel server) FluidGrid.of(server).recheck(pos);
        super.neighborChanged(state, level, pos, from, fromPos, moving);
    }

    // ------------------------------------------------------------------ the rest

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PipeDiveBlockEntity(pos, state);
    }

    /** Whatever is in the hand does its own work here: a pipe goes on, the spanner turns it. */
    @Override
    public ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        return stack.isEmpty() ? ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION : ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    public InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level instanceof ServerLevel server) player.displayClientMessage(describe(server, pos, state), true);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** What it holds, or that it leads nowhere yet. */
    public static Component describe(ServerLevel level, BlockPos pos, BlockState state) {
        return partner(level, pos, state.getValue(FACING)) == null ? Txt.of("pipe.alone", "Leads nowhere. Put another end within %s blocks", REACH)
                : FluidGrid.of(level).describe(pos);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }

    @Override
    public BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, Mirror mirror) {
        return state.setValue(FACING, mirror.mirror(state.getValue(FACING)));
    }
}
