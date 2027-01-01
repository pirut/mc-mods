package io.github.pirut.clamorworks.logistics;

import com.mojang.serialization.MapCodec;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.machine.Txt;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/** A power pole. Strings its own wires when placed; see {@link PowerGrid}. */
public final class PostBlock extends BaseEntityBlock implements BigBlock {
    /** The side the player looked at; the cross-arms stand across it, so a line strung straight ahead runs square to them. */
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;

    public final PostKind kind;
    private final MapCodec<PostBlock> codec;
    private final VoxelShape shape;

    public PostBlock(PostKind kind, Properties properties) {
        super(properties);
        this.kind = kind;
        this.codec = simpleCodec(p -> new PostBlock(kind, p));
        double in = kind.inset;
        this.shape = Block.box(in, 0, in, 16 - in, 16, 16 - in);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    public MapCodec<PostBlock> codec() {
        return codec;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection());
    }

    @Override
    public int footRadius() {
        return 0;
    }

    @Override
    public int footHeight() {
        return kind.height;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PostBlockEntity(pos, state);
    }

    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        if (!old.is(this)) BigBlock.fill(level, pos, 0, kind.height);
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        boolean gone = !state.is(next.getBlock());
        if (gone && level.getBlockEntity(pos) instanceof PostBlockEntity post) post.cut();
        super.onRemove(state, level, pos, next, moving);
        if (gone) BigBlock.clear(level, pos, 0, kind.height);
    }

    /** Says how the network is doing. */
    @Override
    public InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide) {
            PowerGrid.Stats s = PowerGrid.statsAt(level, pos);
            Component line = s.machines() == 0 ? Txt.of("post.idle", "%s posts, nothing connected", s.posts())
                    : Txt.of("post.stats", "Makes %s, uses %s, runs at %s%%, stores %s of %s", number(s.supply()), number(s.demand()),
                    Math.round(s.satisfaction() * 100), number(s.stored()), number(s.capacity()));
            player.displayClientMessage(line, true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    private static String number(double d) {
        return d >= 100 || d == Math.rint(d) ? String.valueOf(Math.round(d)) : String.format(java.util.Locale.ROOT, "%.1f", d);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shape;
    }

    @Override
    public BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, Mirror mirror) {
        return state.setValue(FACING, mirror.mirror(state.getValue(FACING)));
    }

    @Override
    public boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }
}
