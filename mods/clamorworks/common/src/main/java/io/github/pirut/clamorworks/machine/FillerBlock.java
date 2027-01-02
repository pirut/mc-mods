package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.Platform;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.WorldlyContainerHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * The invisible block in every cell of a {@link BigBlock} but the controller's. It remembers where in the footprint it
 * is, and hands everything on to the controller: using, mining, comparators, hoppers, picking.
 */
public class FillerBlock extends Block implements WorldlyContainerHolder {
    /** Offset from the controller, plus 2. */
    public static final IntegerProperty DX = IntegerProperty.create("dx", 0, 4);
    public static final IntegerProperty DZ = IntegerProperty.create("dz", 0, 4);
    /** Blocks above the controller. */
    public static final IntegerProperty DY = IntegerProperty.create("dy", 0, 5);

    /** Set while a controller takes its own fillers away, so they don't try to take it down in turn. Server thread only. */
    static boolean clearing;

    public FillerBlock() {
        this(MachineContent.properties().noLootTable());
    }

    /** For a big block whose cells are not all solid: see {@code logistics/GateFiller}. */
    protected FillerBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(DX, 2).setValue(DY, 1).setValue(DZ, 2));
    }

    /** The filler for a cell {@code x, y, z} away from its controller. */
    public static BlockState at(int x, int y, int z) {
        return MachineContent.FILLER.get().defaultBlockState().setValue(DX, x + 2).setValue(DY, y).setValue(DZ, z + 2);
    }

    public static BlockPos controllerPos(BlockState filler, BlockPos pos) {
        return pos.offset(2 - filler.getValue(DX), -filler.getValue(DY), 2 - filler.getValue(DZ));
    }

    /** The controller's state, or null if it is gone (or doesn't reach this far). */
    @Nullable
    private static BlockState controller(BlockGetter level, BlockState filler, BlockPos at) {
        BlockState c = level.getBlockState(at);
        if (!(c.getBlock() instanceof BigBlock big)) return null;
        boolean covered = Math.abs(filler.getValue(DX) - 2) <= big.footRadius() && Math.abs(filler.getValue(DZ) - 2) <= big.footRadius()
                && filler.getValue(DY) < big.footHeight();
        return covered ? c : null;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(DX, DY, DZ);
    }

    // ------------------------------------------------------------------ handing on

    @Override
    public InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        BlockPos at = controllerPos(state, pos);
        BlockState c = controller(level, state, at);
        return c == null ? InteractionResult.PASS : c.useWithoutItem(level, player, hit.withPosition(at));
    }

    @Override
    public ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        BlockPos at = controllerPos(state, pos);
        BlockState c = controller(level, state, at);
        return c == null ? ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION : c.useItemOn(stack, level, player, hand, hit.withPosition(at));
    }

    /** Left click: a geode can be struck on any of its cells. */
    @Override
    public void attack(BlockState state, Level level, BlockPos pos, Player player) {
        BlockPos at = controllerPos(state, pos);
        BlockState c = controller(level, state, at);
        if (c != null) c.attack(level, at, player);
    }

    @Override
    public float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        BlockPos at = controllerPos(state, pos);
        BlockState c = controller(level, state, at);
        return c == null ? super.getDestroyProgress(state, player, level, pos) : c.getDestroyProgress(player, level, at);
    }

    /** Mining one cell takes the whole thing down; the controller drops its item. */
    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        BlockPos at = controllerPos(state, pos);
        BlockState c = controller(level, state, at);
        BlockState out = super.playerWillDestroy(level, pos, state, player);
        if (c != null && !level.isClientSide) level.destroyBlock(at, !player.isCreative() && player.hasCorrectToolForDrops(c), player);
        return out;
    }

    @Override
    public void spawnDestroyParticles(Level level, Player player, BlockPos pos, BlockState state) {
        BlockState c = controller(level, state, controllerPos(state, pos));
        level.levelEvent(player, 2001, pos, getId(c == null ? state : c));
    }

    /** Pipes of other mods reach the machine through these, and some remember that there was nothing. */
    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (level instanceof ServerLevel server) Platform.get().accessChanged(server, pos);
    }

    /** Blown up, or replaced by a command: the rest goes too, unless it {@linkplain BigBlock#mends mends}. */
    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!level.isClientSide && !clearing && !newState.is(this)) {
            BlockPos at = controllerPos(state, pos);
            BlockState c = controller(level, state, at);
            if (c != null && !((BigBlock) c.getBlock()).mends()) level.destroyBlock(at, true);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
        if (level instanceof ServerLevel server) Platform.get().accessChanged(server, pos);
    }

    @Override
    public ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state) {
        BlockPos at = controllerPos(state, pos);
        BlockState c = controller(level, state, at);
        return c == null ? ItemStack.EMPTY : c.getBlock().getCloneItemStack(level, at, c);
    }

    @Override
    public boolean hasAnalogOutputSignal(BlockState state) {
        return true;
    }

    @Override
    public int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos) {
        BlockPos at = controllerPos(state, pos);
        BlockState c = controller(level, state, at);
        return c != null && c.hasAnalogOutputSignal() ? c.getAnalogOutputSignal(level, at) : 0;
    }

    /** For hoppers, droppers and anything else that looks for a container here. Null if the controller has none. */
    @Override
    public WorldlyContainer getContainer(BlockState state, LevelAccessor level, BlockPos pos) {
        BlockPos at = controllerPos(state, pos);
        return controller(level, state, at) != null && level.getBlockEntity(at) instanceof WorldlyContainer w ? w : null;
    }

    // ------------------------------------------------------------------ being invisible

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    public VoxelShape getVisualShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.empty();
    }

    @Override
    public float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) {
        return 1;
    }

    @Override
    public boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return true;
    }

    @Override
    public boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }

    @Override
    public BlockState rotate(BlockState state, Rotation rotation) {
        int x = state.getValue(DX) - 2, z = state.getValue(DZ) - 2;
        return switch (rotation) {
            case NONE -> state;
            case CLOCKWISE_90 -> state.setValue(DX, 2 - z).setValue(DZ, 2 + x);
            case CLOCKWISE_180 -> state.setValue(DX, 2 - x).setValue(DZ, 2 - z);
            case COUNTERCLOCKWISE_90 -> state.setValue(DX, 2 + z).setValue(DZ, 2 - x);
        };
    }

    @Override
    public BlockState mirror(BlockState state, Mirror mirror) {
        return switch (mirror) {
            case NONE -> state;
            case LEFT_RIGHT -> state.setValue(DZ, 4 - state.getValue(DZ));
            case FRONT_BACK -> state.setValue(DX, 4 - state.getValue(DX));
        };
    }
}
