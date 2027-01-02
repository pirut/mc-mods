package io.github.pirut.clamorworks.machine;

import com.mojang.serialization.MapCodec;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.logistics.PowerGrid;
import io.github.pirut.clamorworks.nether.NetherContent;
import io.github.pirut.clamorworks.world.Sounds;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/** The controller block of any machine. What it does is in {@link MachineBlockEntity}. */
public final class MachineBlock extends BaseEntityBlock implements BigBlock {
    /** The side its front is on. */
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;

    private final MachineSpec spec;
    private final MapCodec<MachineBlock> codec;

    public MachineBlock(MachineSpec spec, Properties properties) {
        super(properties);
        this.spec = spec;
        codec = simpleCodec(p -> new MachineBlock(spec, p));
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    public MachineSpec spec() {
        return spec;
    }

    @Override
    public int footRadius() {
        return spec.radius();
    }

    @Override
    public int footHeight() {
        return spec.height();
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return codec;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    // ------------------------------------------------------------------ block entity

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new MachineBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return createTickerHelper(type, MachineContent.ENTITY.get(), level.isClientSide ? MachineBlockEntity::clientTick : MachineBlockEntity::serverTick);
    }

    // ------------------------------------------------------------------ coming and going

    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (oldState.is(this)) return;
        BigBlock.fill(level, pos, spec.radius(), spec.height());
        PowerGrid.touch(level, pos);
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        boolean gone = !newState.is(this);
        if (gone && level.getBlockEntity(pos) instanceof MachineBlockEntity m) {
            Containers.dropContents(level, pos, m);
            Containers.dropContents(level, pos, m.plateItems());
            for (ItemStack s : m.spill()) Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), s);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
        if (!gone) return;
        BigBlock.clear(level, pos, spec.radius(), spec.height());
        PowerGrid.touch(level, pos);
    }

    /** Always one machine, whatever broke it, as worn as it was. */
    @Override
    public List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        ItemStack item = new ItemStack(this);
        if (params.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof MachineBlockEntity m) m.keep(item, false);
        return List.of(item);
    }

    // ------------------------------------------------------------------ using

    @Override
    public ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                           InteractionHand hand, BlockHitResult hit) {
        // The spanner does its own thing
        if (stack.is(ModItems.SPANNER.get())) return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        if (spec == MachineSpec.GREAT_BELL && stack.is(ModItems.BELL_CAST.get()) && level.getBlockEntity(pos) instanceof MachineBlockEntity m
                && m.work() instanceof BellWork bell) {
            if (!level.isClientSide) {
                int n = bell.add(stack.getCount());
                if (n > 0) {
                    stack.consume(n, player);
                    Sounds.BELL_CAST.at(level, pos);
                }
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        if (spec == MachineSpec.GREAT_BELL && stack.is(NetherContent.CRYSTAL_CLAPPER.get()) && level.getBlockEntity(pos) instanceof MachineBlockEntity m
                && m.work() instanceof BellWork bell) {
            if (!level.isClientSide) {
                boolean hung = bell.hang();
                if (hung) {
                    stack.consume(1, player);
                    Sounds.ECHO_RING.at(level, pos);
                }
                player.displayClientMessage(hung ? Txt.of("bell.hung", "A crystal hangs in the bell now. Both worlds will hear it") : Txt.of("bell.hangs", "It has one already"), true);
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    public InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof MachineBlockEntity m)) return InteractionResult.PASS;
        player.openMenu(m);
        return InteractionResult.CONSUME;
    }

    // ------------------------------------------------------------------ comparators

    @Override
    public boolean hasAnalogOutputSignal(BlockState state) {
        return true;
    }

    @Override
    public int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof MachineBlockEntity m ? m.comparator() : 0;
    }

    // ------------------------------------------------------------------ looks and turning

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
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
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }
}
