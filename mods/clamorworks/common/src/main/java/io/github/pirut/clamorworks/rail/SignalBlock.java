package io.github.pirut.clamorworks.rail;

import com.mojang.serialization.MapCodec;
import io.github.pirut.clamorworks.core.logic.Sig;
import io.github.pirut.clamorworks.core.rail.RailGraph;
import io.github.pirut.clamorworks.world.SignalPort;
import java.util.Locale;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A signal beside the track: one train at a time may be between it and the next. A chain signal also asks whether the train could get out again at the
 * other end. Redstone, or a condition on its signal cable, holds it at red. The lights are set by {@link RailWorld}.
 */
public final class SignalBlock extends HorizontalDirectionalBlock implements SignalPort.Holder {
    public enum Lamp implements StringRepresentable {
        RED, AMBER, GREEN;

        static Lamp of(RailGraph.Light light) {
            return values()[light.ordinal()];
        }

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public static final EnumProperty<Lamp> LIGHT = EnumProperty.create("light", Lamp.class);
    public static final BooleanProperty POWERED = BlockStateProperties.POWERED;
    private static final VoxelShape SHAPE = Block.box(5, 0, 5, 11, 16, 11), WIDE = Block.box(4, 0, 4, 12, 16, 12);

    public final boolean chain;
    private final MapCodec<SignalBlock> codec;

    public SignalBlock(Properties properties, boolean chain) {
        super(properties);
        this.chain = chain;
        codec = simpleCodec(p -> new SignalBlock(p, chain));
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(LIGHT, Lamp.RED).setValue(POWERED, false));
    }

    @Override
    public MapCodec<SignalBlock> codec() {
        return codec;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, LIGHT, POWERED);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        Direction travel = Sides.travel(ctx.getLevel(), ctx.getClickedPos(), ctx.getHorizontalDirection(), ctx.getRotation());
        return defaultBlockState().setValue(FACING, travel.getOpposite()).setValue(POWERED, ctx.getLevel().hasNeighborSignal(ctx.getClickedPos()));
    }

    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        if (level instanceof ServerLevel server && (!old.is(this) || old.getValue(FACING) != state.getValue(FACING) || old.getValue(POWERED) != state.getValue(POWERED))) {
            RailWorld.of(server).signal(pos, state);
        }
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (level instanceof ServerLevel server && !state.is(next.getBlock())) RailWorld.of(server).signalGone(pos);
        super.onRemove(state, level, pos, next, moving);
    }

    @Override
    public void neighborChanged(BlockState state, Level level, BlockPos pos, Block from, BlockPos fromPos, boolean moving) {
        boolean on = level.hasNeighborSignal(pos);
        if (!level.isClientSide && on != state.getValue(POWERED)) level.setBlock(pos, state.setValue(POWERED, on), Block.UPDATE_CLIENTS);
        super.neighborChanged(state, level, pos, from, fromPos, moving);
    }

    @Override
    public InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level instanceof ServerLevel server) {
            RailWorld w = RailWorld.of(server);
            if (w.signalAt(pos) == null) w.signal(pos, state);
            player.displayClientMessage(RailWords.signal(w.signalAt(pos)), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** For a comparator: 15 at red, 7 at amber, 0 at green. */
    @Override
    public boolean hasAnalogOutputSignal(BlockState state) {
        return true;
    }

    @Override
    public int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos) {
        return switch (state.getValue(LIGHT)) {
            case RED -> 15;
            case AMBER -> 7;
            case GREEN -> 0;
        };
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return chain ? WIDE : SHAPE;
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
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    // ------------------------------------------------------------------ signal cables

    @Nullable
    @Override
    public SignalPort signalPort(Level level, BlockPos pos, BlockState state) {
        return level instanceof ServerLevel server ? new Cable(server, pos.immutable()) : null;
    }

    /** What a signal tells a cable, and how a condition on it holds the signal at red. */
    record Cable(ServerLevel level, BlockPos pos) implements SignalPort {
        /** Whether a condition on a cable says no right now. */
        static boolean holds(Level level, BlockPos pos) {
            return !SignalPort.allowed(level, pos);
        }

        @Override
        public boolean takesCondition() {
            return true;
        }

        @Override
        public void conditionChanged(boolean met) {
            RailGraph.Signal s = RailWorld.of(level).signalAt(pos);
            BlockState state = level.getBlockState(pos);
            if (s != null && state.hasProperty(POWERED)) s.shut = !met || state.getValue(POWERED);
        }

        @Override
        public void writeSignals(Out out) {
            RailGraph.Signal s = RailWorld.of(level).signalAt(pos);
            if (s == null) return;
            out.add(Sig.COLOR + (s.light == RailGraph.Light.RED ? "red" : s.light == RailGraph.Light.AMBER ? "yellow" : "green"), 1);
            if (s.section() != null) out.add(Sig.TRAINS, s.section().trains().size());
        }
    }
}
