package io.github.pirut.clamorworks.logistics;

import com.mojang.serialization.MapCodec;
import io.github.pirut.clamorworks.core.belt.BeltGraph;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/** One end of an underground stretch of belt. Both ends face the way the belt runs. */
public final class DiveBlock extends FlowBlock {
    public static final BooleanProperty EXIT = BooleanProperty.create("exit");

    /** The belt, and the tunnel mouth at its far end. Index: {@link #dir} of the way from the belt to the mouth. */
    private static final VoxelShape[] HOODED = {
            Shapes.or(FLAT, box(0, 0, 0, 16, 16, 4)), Shapes.or(FLAT, box(12, 0, 0, 16, 16, 16)),
            Shapes.or(FLAT, box(0, 0, 12, 16, 16, 16)), Shapes.or(FLAT, box(0, 0, 0, 4, 16, 16))};

    private final MapCodec<DiveBlock> codec;

    public DiveBlock(BeltTier tier, Properties properties) {
        super(tier, properties);
        this.codec = simpleCodec(p -> new DiveBlock(tier, p));
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(EXIT, false));
    }

    @Override
    public MapCodec<DiveBlock> codec() {
        return codec;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, EXIT);
    }

    @Override
    BeltGraph.Spec spec(BlockState state) {
        return new BeltGraph.Spec(state.getValue(EXIT) ? BeltGraph.Kind.DIVE_OUT : BeltGraph.Kind.DIVE_IN, dir(state.getValue(FACING)),
                BeltGraph.Slope.FLAT, tier.speed, tier.reach);
    }

    @Override
    boolean gives(BlockState state, Direction to, int rise) {
        return rise == 0 && state.getValue(EXIT) && state.getValue(FACING) == to;
    }

    @Override
    boolean takes(BlockState state, Direction to) {
        return !state.getValue(EXIT) && state.getValue(FACING) == to;
    }

    /** An end of a line in reach with nothing between makes this the other end of it; otherwise it goes down where the player looks. */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        BlockGetter level = ctx.getLevel();
        BlockPos pos = ctx.getClickedPos();
        Direction look = ctx.getHorizontalDirection();
        for (Direction d : new Direction[] {look, look.getOpposite()}) {
            if (open(level, pos, d.getOpposite(), d, false)) return defaultBlockState().setValue(FACING, d).setValue(EXIT, true);
        }
        for (Direction d : new Direction[] {look, look.getOpposite()}) {
            if (open(level, pos, d, d, true)) return defaultBlockState().setValue(FACING, d);
        }
        return defaultBlockState().setValue(FACING, flow(level, pos, look));
    }

    /** Whether the nearest dive of this tier that way runs in direction {@code facing} and is an entrance (or exit) without a partner. */
    private boolean open(BlockGetter level, BlockPos pos, Direction way, Direction facing, boolean exit) {
        BlockPos found = nearest(level, pos, way, facing);
        return found != null && level.getBlockState(found).getValue(EXIT) == exit && !paired(level, found);
    }

    /** Whether a belt goes in here and comes out nowhere, or the other way round. */
    public boolean alone(BlockGetter level, BlockPos pos) {
        return !paired(level, pos);
    }

    private boolean paired(BlockGetter level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        Direction facing = s.getValue(FACING);
        boolean exit = s.getValue(EXIT);
        BlockPos other = nearest(level, pos, exit ? facing.getOpposite() : facing, facing);
        return other != null && level.getBlockState(other).getValue(EXIT) != exit;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        Direction facing = state.getValue(FACING);
        return HOODED[dir(state.getValue(EXIT) ? facing.getOpposite() : facing)];
    }

    @Override
    public boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }

    @Nullable
    private BlockPos nearest(BlockGetter level, BlockPos pos, Direction way, Direction facing) {
        for (int i = 1; i <= tier.reach + 1; i++) {
            BlockPos p = pos.relative(way, i);
            BlockState s = level.getBlockState(p);
            if (s.is(this) && s.getValue(FACING) == facing) return p;
        }
        return null;
    }
}
