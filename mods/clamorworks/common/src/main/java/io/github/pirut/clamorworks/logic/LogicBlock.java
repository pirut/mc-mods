package io.github.pirut.clamorworks.logic;

import com.mojang.serialization.MapCodec;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.logic.Comparer;
import io.github.pirut.clamorworks.core.logic.SignalGraph;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Calculator, comparer and constant board. What they are set to is in {@link SignalWorld}; the block only shows whether it is on. */
public final class LogicBlock extends Block implements Knotted {
    /** The side the numbers come out on; for a board the side with the writing. */
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final BooleanProperty ON = BooleanProperty.create("on");
    private static final VoxelShape DESK = box(0, 0, 0, 16, 14, 16);

    private final KnotKind kind;
    private final MapCodec<LogicBlock> codec;

    public LogicBlock(KnotKind kind, Properties properties) {
        super(properties);
        this.kind = kind;
        codec = simpleCodec(p -> new LogicBlock(kind, p));
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(ON, kind == KnotKind.CONSTANT));
    }

    @Override
    public KnotKind kind() {
        return kind;
    }

    @Override
    protected MapCodec<LogicBlock> codec() {
        return codec;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, ON);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
        Txt.tip(getDescriptionId(), lines);
    }

    /** Numbers go on away from the player, as on a repeater; a board is written for whoever puts it up. */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        Direction d = ctx.getHorizontalDirection();
        return defaultBlockState().setValue(FACING, kind == KnotKind.CONSTANT ? d.getOpposite() : d);
    }

    // ------------------------------------------------------------------ cables

    @Override
    public int side(BlockState state, BlockPos pos, Vec3 hit) {
        if (!kind.split()) return SignalGraph.IN;
        Direction out = state.getValue(FACING);
        double along = (hit.x - pos.getX() - 0.5) * out.getStepX() + (hit.z - pos.getZ() - 0.5) * out.getStepZ();
        return along > 0 ? SignalGraph.OUT : SignalGraph.IN;
    }

    @Override
    public int[] stud(BlockState state, int side, int color) {
        return turn(state.getValue(FACING), color == SignalGraph.BLUE ? 3 : 13, 6, kind.split() && side == SignalGraph.IN ? 14 : 2);
    }

    /** A place in the model, which faces north, on the turned block. */
    static int[] turn(Direction facing, int x, int y, int z) {
        return switch (facing) {
            case EAST -> new int[] {16 - z, y, x};
            case SOUTH -> new int[] {16 - x, y, 16 - z};
            case WEST -> new int[] {z, y, 16 - x};
            default -> new int[] {x, y, z};
        };
    }

    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        if (!(level instanceof ServerLevel server)) return;
        if (!old.is(this)) SignalWorld.of(server).make(pos);
        else if (old.getValue(FACING) != state.getValue(FACING)) SignalWorld.of(server).turned(pos);
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (!state.is(next.getBlock()) && level instanceof ServerLevel server) {
            Cables.fall(server, pos);
            if (state.getValue(ON)) neighbours(server, pos, state);
        }
        super.onRemove(state, level, pos, next, moving);
    }

    /** The spanner turns it instead. */
    @Override
    public ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        return stack.is(ModItems.SPANNER.get()) ? ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION : ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    public InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer p) LogicNet.open(p, pos);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    // ------------------------------------------------------------------ redstone

    /** From {@link SignalWorld}, when a comparer has thought. */
    static void show(ServerLevel level, BlockPos pos, Comparer c) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof LogicBlock b) || b.kind != KnotKind.COMPARER) return;
        SignalWorld.Knot k = SignalWorld.of(level).knot(pos);
        boolean changed = state.getValue(ON) != c.on();
        if (changed) level.setBlock(pos, state.setValue(ON, c.on()), SignalWorld.SHOW);
        if (k == null || !changed && k.strength == c.strength()) return;
        k.strength = c.strength();
        b.neighbours(level, pos, state);
    }

    private void neighbours(ServerLevel level, BlockPos pos, BlockState state) {
        BlockPos front = pos.relative(state.getValue(FACING));
        level.neighborChanged(front, this, pos);
        level.updateNeighborsAtExceptFromFacing(front, this, state.getValue(FACING).getOpposite());
    }

    @Override
    public boolean isSignalSource(BlockState state) {
        return kind == KnotKind.COMPARER;
    }

    /** @param side the way from the block that asks to this one */
    @Override
    public int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction side) {
        if (kind != KnotKind.COMPARER || !state.getValue(ON) || side != state.getValue(FACING).getOpposite()) return 0;
        return level instanceof ServerLevel server ? SignalWorld.of(server).strength(pos) : 15;
    }

    @Override
    public int getDirectSignal(BlockState state, BlockGetter level, BlockPos pos, Direction side) {
        return getSignal(state, level, pos, side);
    }

    // ------------------------------------------------------------------ looks

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return DESK;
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
        return rotate(state, mirror.getRotation(state.getValue(FACING)));
    }
}
