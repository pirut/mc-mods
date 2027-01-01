package io.github.pirut.clamorworks.logistics;

import com.mojang.serialization.MapCodec;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.world.PipeEnd;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/** A pipe. An open side leads to another pipe, a tank or a machine that handles fluids; {@link FluidGrid} goes by these. */
public final class PipeBlock extends BaseEntityBlock {
    public static final MapCodec<PipeBlock> CODEC = simpleCodec(PipeBlock::new);
    public static final Map<Direction, BooleanProperty> SIDES = new EnumMap<>(Map.of(
            Direction.NORTH, BlockStateProperties.NORTH, Direction.EAST, BlockStateProperties.EAST,
            Direction.SOUTH, BlockStateProperties.SOUTH, Direction.WEST, BlockStateProperties.WEST,
            Direction.UP, BlockStateProperties.UP, Direction.DOWN, BlockStateProperties.DOWN));
    private static final VoxelShape[] SHAPES = new VoxelShape[64];

    static {
        for (int i = 0; i < 64; i++) {
            VoxelShape s = Block.box(4, 4, 4, 12, 12, 12);
            for (Direction d : Direction.values()) {
                if ((i >> d.ordinal() & 1) == 0) continue;
                int x = d.getStepX(), y = d.getStepY(), z = d.getStepZ();
                s = Shapes.or(s, Block.box(x < 0 ? 0 : 4, y < 0 ? 0 : 4, z < 0 ? 0 : 4, x > 0 ? 16 : 12, y > 0 ? 16 : 12, z > 0 ? 16 : 12));
            }
            SHAPES[i] = s;
        }
    }

    public PipeBlock(Properties properties) {
        super(properties);
        BlockState s = stateDefinition.any();
        for (BooleanProperty p : SIDES.values()) s = s.setValue(p, false);
        registerDefaultState(s);
    }

    @Override
    public MapCodec<PipeBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        for (Direction d : Direction.values()) builder.add(SIDES.get(d));
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
        Txt.tip(getDescriptionId(), lines);
    }

    /** Whether a pipe opens towards this position, which lies on its side {@code d}. */
    static boolean joins(BlockGetter level, BlockPos pos, Direction d) {
        BlockState state = level.getBlockState(BigBlock.resolve(level, pos));
        Block b = state.getBlock();
        if (b instanceof PipeBlock || b instanceof TankBlock) return true;
        if (b instanceof FluidGrid.Piece piece) return piece.open(state, d.getOpposite());
        if (b instanceof PipeEnd end) return end.takesPipe(state);
        if (!(b instanceof BigBlock)) return false;
        MachineSpec spec = MachineSpec.byId(BuiltInRegistries.BLOCK.getKey(b).getPath());
        // A pump has an end in front and one behind
        if (spec == MachineSpec.PUMP && state.getValue(BlockStateProperties.HORIZONTAL_FACING).getAxis() != d.getAxis()) return false;
        return spec != null && spec.tank() > 0;
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        BlockState s = defaultBlockState();
        for (Direction d : Direction.values()) s = s.setValue(SIDES.get(d), joins(ctx.getLevel(), ctx.getClickedPos().relative(d), d));
        return s;
    }

    @Override
    public BlockState updateShape(BlockState state, Direction side, BlockState neighbour, LevelAccessor level, BlockPos pos, BlockPos neighbourPos) {
        return state.setValue(SIDES.get(side), joins(level, neighbourPos, side));
    }

    @Override
    public void neighborChanged(BlockState state, Level level, BlockPos pos, Block from, BlockPos fromPos, boolean moving) {
        if (level instanceof ServerLevel server) FluidGrid.of(server).check(pos);
        super.neighborChanged(state, level, pos, from, fromPos, moving);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PipeBlockEntity(pos, state);
    }

    @Override
    public InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level instanceof ServerLevel server) player.displayClientMessage(FluidGrid.of(server).describe(pos), true);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        int i = 0;
        for (Direction d : Direction.values()) if (state.getValue(SIDES.get(d))) i |= 1 << d.ordinal();
        return SHAPES[i];
    }

    @Override
    public boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }

    @Override
    public BlockState rotate(BlockState state, Rotation rotation) {
        BlockState out = state;
        for (Direction d : Direction.Plane.HORIZONTAL) out = out.setValue(SIDES.get(rotation.rotate(d)), state.getValue(SIDES.get(d)));
        return out;
    }

    @Override
    public BlockState mirror(BlockState state, Mirror mirror) {
        BlockState out = state;
        for (Direction d : Direction.Plane.HORIZONTAL) out = out.setValue(SIDES.get(mirror.mirror(d)), state.getValue(SIDES.get(d)));
        return out;
    }
}
