package io.github.pirut.clamorworks.heat;

import com.mojang.serialization.MapCodec;
import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.logistics.PipeBlock;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.machine.MachineBlock;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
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
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/** A heat pipe: joins up with its like, with reactors and with exchangers. It glows when it is hot, and burns whoever walks on it. */
public final class HeatPipeBlock extends BaseEntityBlock {
    public static final MapCodec<HeatPipeBlock> CODEC = simpleCodec(HeatPipeBlock::new);
    public static final Map<Direction, BooleanProperty> SIDES = PipeBlock.SIDES;
    /** 0 cold, 1 warm, 2 glowing. */
    public static final IntegerProperty GLOW = IntegerProperty.create("glow", 0, 2);
    /** Degrees from which each step glows; it goes out a little lower, so it doesn't flicker. */
    private static final double[] GLOWS = {0, 180, 480};
    private static final double GOES_OUT = 20;
    private static final VoxelShape[] SHAPES = new VoxelShape[64];

    static {
        for (int i = 0; i < 64; i++) {
            VoxelShape s = Block.box(5, 5, 5, 11, 11, 11);
            for (Direction d : Direction.values()) {
                if ((i >> d.ordinal() & 1) == 0) continue;
                int x = d.getStepX(), y = d.getStepY(), z = d.getStepZ();
                s = Shapes.or(s, Block.box(x < 0 ? 0 : 5, y < 0 ? 0 : 5, z < 0 ? 0 : 5, x > 0 ? 16 : 11, y > 0 ? 16 : 11, z > 0 ? 16 : 11));
            }
            SHAPES[i] = s;
        }
    }

    public HeatPipeBlock(Properties properties) {
        super(properties);
        BlockState s = stateDefinition.any().setValue(GLOW, 0);
        for (BooleanProperty p : SIDES.values()) s = s.setValue(p, false);
        registerDefaultState(s);
    }

    /** How a pipe that shows {@code now} should glow at this temperature. */
    static int glowAt(double temp, int now) {
        int to = 0;
        for (int i = 1; i < GLOWS.length; i++) if (temp >= GLOWS[i] - (now >= i ? GOES_OUT : 0)) to = i;
        return to;
    }

    @Override
    public MapCodec<HeatPipeBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        for (Direction d : Direction.values()) builder.add(SIDES.get(d));
        builder.add(GLOW);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
        Txt.tip(getDescriptionId(), lines);
    }

    /** Whether a heat pipe opens towards this position. */
    private static boolean joins(BlockGetter level, BlockPos pos) {
        Block b = level.getBlockState(BigBlock.resolve(level, pos)).getBlock();
        if (b instanceof HeatPipeBlock) return true;
        if (!(b instanceof MachineBlock machine)) return false;
        MachineSpec spec = machine.spec();
        return spec.category() == Category.REACTOR || spec.category() == Category.EXCHANGE;
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        BlockState s = defaultBlockState();
        for (Direction d : Direction.values()) s = s.setValue(SIDES.get(d), joins(ctx.getLevel(), ctx.getClickedPos().relative(d)));
        return s;
    }

    @Override
    public BlockState updateShape(BlockState state, Direction side, BlockState neighbour, LevelAccessor level, BlockPos pos, BlockPos neighbourPos) {
        return state.setValue(SIDES.get(side), joins(level, neighbourPos));
    }

    /** Another machine in the same place changes nothing about this block, but who it touches. */
    @Override
    public void neighborChanged(BlockState state, Level level, BlockPos pos, Block from, BlockPos fromPos, boolean moving) {
        if (level instanceof ServerLevel server && (from instanceof BigBlock || from instanceof HeatPipeBlock)) HeatGrid.of(server).touch(pos);
        super.neighborChanged(state, level, pos, from, fromPos, moving);
    }

    @Override
    public void stepOn(Level level, BlockPos pos, BlockState state, Entity entity) {
        if (state.getValue(GLOW) > 0 && !entity.isSteppingCarefully() && entity instanceof LivingEntity) {
            entity.hurt(level.damageSources().hotFloor(), state.getValue(GLOW));
        }
        super.stepOn(level, pos, state, entity);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new HeatPipeBlockEntity(pos, state);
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
