package io.github.pirut.clamorworks.logistics;

import com.mojang.serialization.MapCodec;
import io.github.pirut.clamorworks.core.belt.BeltGraph;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/** A plain belt: straight, curved or climbing. The shape follows from its neighbours; {@link BeltWorld} keeps it right. */
public final class BeltBlock extends FlowBlock {
    public static final EnumProperty<BeltShape> SHAPE = EnumProperty.create("shape", BeltShape.class);
    /** Four steps up in the direction it faces; the block below the last step is the height of the belt behind. Index: {@link #dir}. */
    private static final VoxelShape[] CLIMB = new VoxelShape[4];

    static {
        for (Direction d : Direction.Plane.HORIZONTAL) {
            VoxelShape s = Shapes.empty();
            for (int i = 0; i < 4; i++) {
                int a = i * 4, h = 6 + i * 4;
                s = Shapes.or(s, switch (d) {
                    case EAST -> box(a, 0, 0, a + 4, h, 16);
                    case SOUTH -> box(0, 0, a, 16, h, a + 4);
                    case WEST -> box(12 - a, 0, 0, 16 - a, h, 16);
                    default -> box(0, 0, 12 - a, 16, h, 16 - a);
                });
            }
            CLIMB[dir(d)] = s;
        }
    }

    /** The last belt a player put down, for following a drag. */
    private record Last(ResourceKey<Level> level, BlockPos pos, long time) {}

    /** A held button places every 4 ticks. */
    private static final int DRAG_TICKS = 7;
    private static final Map<Player, Last> DRAGS = Collections.synchronizedMap(new WeakHashMap<>());

    private final MapCodec<BeltBlock> codec;

    public BeltBlock(BeltTier tier, Properties properties) {
        super(tier, properties);
        this.codec = simpleCodec(p -> new BeltBlock(tier, p));
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(SHAPE, BeltShape.STRAIGHT));
    }

    @Override
    public MapCodec<BeltBlock> codec() {
        return codec;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, SHAPE);
    }

    @Override
    BeltGraph.Spec spec(BlockState state) {
        return new BeltGraph.Spec(BeltGraph.Kind.BELT, dir(state.getValue(FACING)), state.getValue(SHAPE).slope(), tier.speed, 0);
    }

    @Override
    boolean gives(BlockState state, Direction to, int rise) {
        return state.getValue(FACING) == to && (state.getValue(SHAPE) == BeltShape.UP) == (rise == 1);
    }

    @Override
    boolean takes(BlockState state, Direction to) {
        Direction facing = state.getValue(FACING);
        return switch (state.getValue(SHAPE)) {
            case DOWN -> false;
            case UP -> facing == to;
            default -> facing != to.getOpposite();
        };
    }

    @Override
    protected BeltShape shape(BlockState state) {
        return state.getValue(SHAPE);
    }

    static void setShape(Level level, BlockPos pos, BlockState state, BeltShape shape) {
        level.setBlock(pos, state.setValue(SHAPE, shape), BeltWorld.QUIET);
    }

    // ------------------------------------------------------------------ placing

    /**
     * Belts run where the player looks, or on from a belt that ends here. While the button is held and the placing moves
     * off sideways, the line turns that way too.
     */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        Level level = ctx.getLevel();
        BlockPos pos = ctx.getClickedPos();
        Direction look = ctx.getHorizontalDirection(), drag = drag(level, pos, ctx.getPlayer(), look);
        Direction facing = drag != null ? drag : flow(level, pos, look);
        return defaultBlockState().setValue(FACING, facing).setValue(SHAPE, guess(level, pos, facing));
    }

    /** The shape the line will have; the graph has the last word a tick later. */
    private static BeltShape guess(BlockGetter level, BlockPos pos, Direction facing) {
        BeltShape slope = slope(level, pos, facing, BeltShape.STRAIGHT);
        if (slope != BeltShape.STRAIGHT || fed(level, pos, facing)) return slope;
        boolean left = fed(level, pos, facing.getClockWise()), right = fed(level, pos, facing.getCounterClockWise());
        return left == right ? BeltShape.STRAIGHT : left ? BeltShape.LEFT : BeltShape.RIGHT;
    }

    @Nullable
    private static Direction drag(Level level, BlockPos pos, @Nullable Player player, Direction look) {
        Last last = player == null ? null : DRAGS.get(player);
        if (last == null || last.level != level.dimension() || level.getGameTime() - last.time > DRAG_TICKS) return null;
        for (Direction d : new Direction[] {look.getClockWise(), look.getCounterClockWise()}) if (last.pos.relative(d).equals(pos)) return d;
        return null;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!(placer instanceof Player player)) return;
        Last last = DRAGS.put(player, new Last(level.dimension(), pos.immutable(), level.getGameTime()));
        Direction facing = state.getValue(FACING);
        if (last == null || last.level != level.dimension() || level.getGameTime() - last.time > DRAG_TICKS || !last.pos.relative(facing).equals(pos)) return;
        // The corner of a drag: turn the belt before this one, unless it already leads somewhere
        BlockState before = level.getBlockState(last.pos);
        if (!(before.getBlock() instanceof BeltBlock) || before.getValue(FACING) == facing || before.getValue(FACING) == facing.getOpposite()) return;
        BlockState ahead = level.getBlockState(last.pos.relative(before.getValue(FACING)));
        if (ahead.getBlock() instanceof FlowBlock f && f.takes(ahead, before.getValue(FACING))) return;
        level.setBlock(last.pos, before.setValue(FACING, facing).setValue(SHAPE, guess(level, last.pos, facing)), Block.UPDATE_ALL);
    }

    // ------------------------------------------------------------------ looks

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        Direction facing = state.getValue(FACING);
        return switch (state.getValue(SHAPE)) {
            case UP -> CLIMB[dir(facing)];
            case DOWN -> CLIMB[dir(facing.getOpposite())];
            default -> FLAT;
        };
    }

    @Override
    public BlockState mirror(BlockState state, Mirror mirror) {
        BeltShape s = state.getValue(SHAPE);
        if (mirror != Mirror.NONE) s = s == BeltShape.LEFT ? BeltShape.RIGHT : s == BeltShape.RIGHT ? BeltShape.LEFT : s;
        return super.mirror(state, mirror).setValue(SHAPE, s);
    }
}
