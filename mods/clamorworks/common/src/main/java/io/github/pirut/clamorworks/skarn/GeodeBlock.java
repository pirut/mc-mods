package io.github.pirut.clamorworks.skarn;

import com.mojang.serialization.MapCodec;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.machine.BigBlock;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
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
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.storage.loot.LootParams;

/**
 * Where the Skarn sleep: 3x3, two high. It isn't mined like other blocks: swinging at any part of it wears down its
 * health, as do turrets, and at the end it bursts. Breaking one makes the others lighter sleepers.
 */
public class GeodeBlock extends BaseEntityBlock implements BigBlock {
    public static final MapCodec<GeodeBlock> CODEC = simpleCodec(GeodeBlock::new);
    /** That of the Skarn in it; 4 for the Cinder ones. */
    public static final IntegerProperty GRADE = IntegerProperty.create("grade", 0, SkarnEntity.CINDERS);
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
    public static final int RADIUS = 1, HEIGHT = 2;

    public GeodeBlock(BlockBehaviour.Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(GRADE, 0).setValue(FACING, Direction.NORTH));
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(GRADE, FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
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
    public int footRadius() {
        return RADIUS;
    }

    @Override
    public int footHeight() {
        return HEIGHT;
    }

    /** The chunk draws the still base, picked by grade; the renderer draws the rest. */
    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new GeodeBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return createTickerHelper(type, SkarnContent.GEODE_ENTITY.get(), level.isClientSide ? GeodeBlockEntity::clientTick : GeodeBlockEntity::serverTick);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!oldState.is(this)) BigBlock.fill(level, pos, footRadius(), footHeight());
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        boolean gone = !newState.is(this);
        super.onRemove(state, level, pos, newState, movedByPiston);
        if (!gone) return;
        if (level instanceof ServerLevel server) SkarnWorld.at(server, pos).geodeBroken(server, pos);
        BigBlock.clear(level, pos, footRadius(), footHeight());
    }

    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        int grade = state.getValue(GRADE);
        return List.of(new ItemStack(ModItems.SKARN_SHARD.get(), 7 + Math.min(grade, 3) * 4 + params.getLevel().random.nextInt(4)));
    }

    /** A click. */
    @Override
    protected void attack(BlockState state, Level level, BlockPos pos, Player player) {
        if (level.getBlockEntity(pos) instanceof GeodeBlockEntity geode && level instanceof ServerLevel server) geode.swing(server, player);
    }

    /**
     * The server asks this every tick while a player keeps the button down on the geode or one of its fillers. No progress
     * is ever made the usual way; each ask may count as a swing instead (the block entity keeps the pace).
     */
    @Override
    protected float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        if (level instanceof ServerLevel server && level.getBlockEntity(pos) instanceof GeodeBlockEntity geode) geode.swing(server, player);
        return 0;
    }
}
