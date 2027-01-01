package io.github.pirut.clamorworks.gear;

import com.mojang.serialization.MapCodec;
import io.github.pirut.clamorworks.logistics.PowerGrid;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.world.PipeEnd;
import java.util.function.BiFunction;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;

/** The flame turret, the long gun and the listening post. What they do is in their block entities. */
public final class DefenceBlock extends BaseEntityBlock implements BigBlock, PipeEnd {
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;

    private final int radius, height;
    private final boolean piped;
    private final BiFunction<BlockPos, BlockState, ? extends DefenceBlockEntity> entity;
    private final MapCodec<DefenceBlock> codec;

    public DefenceBlock(BlockBehaviour.Properties properties, int radius, int height, boolean piped, BiFunction<BlockPos, BlockState, ? extends DefenceBlockEntity> entity) {
        super(properties);
        this.radius = radius;
        this.height = height;
        this.piped = piped;
        this.entity = entity;
        codec = simpleCodec(p -> new DefenceBlock(p, radius, height, piped, entity));
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return codec;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public int footRadius() {
        return radius;
    }

    @Override
    public int footHeight() {
        return height;
    }

    @Override
    public boolean takesPipe(BlockState state) {
        return piped;
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction look = context.getHorizontalDirection();
        // A turret looks away from who places it, the post's door towards them
        return defaultBlockState().setValue(FACING, piped ? look : look.getOpposite());
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return true;
    }

    @Override
    protected float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) {
        return 1;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return entity.apply(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return (l, p, s, be) -> {
            if (be instanceof DefenceBlockEntity d) d.tick(l);
        };
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (oldState.is(this)) return;
        BigBlock.fill(level, pos, radius, height);
        PowerGrid.touch(level, pos);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        boolean gone = !newState.is(this);
        if (gone && !level.isClientSide() && level.getBlockEntity(pos) instanceof DefenceBlockEntity d) d.dropAll();
        super.onRemove(state, level, pos, newState, movedByPiston);
        if (!gone) return;
        BigBlock.clear(level, pos, radius, height);
        PowerGrid.touch(level, pos);
    }

    /** What it takes goes in. */
    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (!stack.isEmpty() && level.getBlockEntity(pos) instanceof DefenceBlockEntity d && d.takes(stack)) {
            if (!level.isClientSide()) d.loadFrom(player, stack);
            return ItemInteractionResult.sidedSuccess(level.isClientSide());
        }
        return super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    /** An empty hand asks how it is doing, or changes what it does. */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level.getBlockEntity(pos) instanceof DefenceBlockEntity d)) return InteractionResult.PASS;
        if (!level.isClientSide()) {
            d.touched(player);
            player.displayClientMessage(d.status(), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide());
    }

    @Override
    protected boolean hasAnalogOutputSignal(BlockState state) {
        return true;
    }

    @Override
    protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof DefenceBlockEntity d ? d.comparator() : 0;
    }
}
