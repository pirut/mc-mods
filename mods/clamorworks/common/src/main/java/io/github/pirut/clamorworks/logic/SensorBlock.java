package io.github.pirut.clamorworks.logic;

import com.mojang.serialization.MapCodec;
import io.github.pirut.clamorworks.ModItems;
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

/** Sits on a block and tells the cable what is in it. See {@link Reads}. */
public final class SensorBlock extends Block implements Knotted {
    /** The way it looks: at the block it was put on. */
    public static final DirectionProperty FACING = BlockStateProperties.FACING;
    public static final BooleanProperty ON = LogicBlock.ON;
    private static final MapCodec<SensorBlock> CODEC = simpleCodec(SensorBlock::new);
    private static final VoxelShape[] SHAPES = new VoxelShape[6];

    static {
        for (Direction d : Direction.values()) {
            int[] a = place(d, 2, 2, 0), b = place(d, 14, 14, 10);
            SHAPES[d.ordinal()] = box(Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.min(a[2], b[2]), Math.max(a[0], b[0]), Math.max(a[1], b[1]), Math.max(a[2], b[2]));
        }
    }

    public SensorBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(ON, false));
    }

    @Override
    protected MapCodec<SensorBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, ON);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
        Txt.tip(getDescriptionId(), lines);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(FACING, ctx.getClickedFace().getOpposite());
    }

    // ------------------------------------------------------------------ cables

    @Override
    public KnotKind kind() {
        return KnotKind.SENSOR;
    }

    @Override
    public int side(BlockState state, BlockPos pos, Vec3 hit) {
        return SignalGraph.IN;
    }

    @Override
    public int[] stud(BlockState state, int side, int color) {
        return place(state.getValue(FACING), color == SignalGraph.BLUE ? 4 : 12, 14, 9);
    }

    /** A place in the model, which looks north, on the turned block; the same turns as in the blockstate file: x 90 is down, x 270 is up. */
    private static int[] place(Direction facing, int x, int y, int z) {
        return switch (facing) {
            case DOWN -> new int[] {x, z, 16 - y};
            case UP -> new int[] {x, 16 - z, y};
            default -> LogicBlock.turn(facing, x, y, z);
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
        if (!state.is(next.getBlock()) && level instanceof ServerLevel server) Cables.fall(server, pos);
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

    // ------------------------------------------------------------------ looks

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES[state.getValue(FACING).ordinal()];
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
