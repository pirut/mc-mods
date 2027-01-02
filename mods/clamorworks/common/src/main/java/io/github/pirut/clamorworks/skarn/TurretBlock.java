package io.github.pirut.clamorworks.skarn;

import com.mojang.serialization.MapCodec;
import io.github.pirut.clamorworks.machine.BigBlock;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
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

/** Either turret: one block wide, two high. Which one only decides the block entity. */
public class TurretBlock extends BaseEntityBlock implements BigBlock {
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
    public static final int HEIGHT = 2;

    private final boolean lens;
    private final MapCodec<TurretBlock> codec;

    public TurretBlock(BlockBehaviour.Properties properties, boolean lens) {
        super(properties);
        this.lens = lens;
        this.codec = simpleCodec(p -> new TurretBlock(p, lens));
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
        return 0;
    }

    @Override
    public int footHeight() {
        return HEIGHT;
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection());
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

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return lens ? new LensTurretBlockEntity(pos, state) : new BoltTurretBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return (l, p, s, be) -> {
            if (be instanceof TurretBlockEntity turret) turret.tick(l);
        };
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!oldState.is(this)) BigBlock.fill(level, pos, 0, HEIGHT);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        boolean gone = !newState.is(this);
        if (gone && level instanceof ServerLevel && level.getBlockEntity(pos) instanceof BoltTurretBlockEntity turret) turret.dropClips();
        super.onRemove(state, level, pos, newState, movedByPiston);
        if (gone) BigBlock.clear(level, pos, 0, HEIGHT);
    }

    /** A clip in the hand goes in. */
    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (BoltTurretBlockEntity.isClip(stack) && level.getBlockEntity(pos) instanceof BoltTurretBlockEntity turret) {
            if (!level.isClientSide) turret.loadFrom(player, stack);
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        return super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    /** Anything else asks how it is doing. */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level.getBlockEntity(pos) instanceof TurretBlockEntity turret)) return InteractionResult.PASS;
        if (!level.isClientSide) player.displayClientMessage(turret.status(), true);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
