package io.github.pirut.clamorworks.nether;

import com.mojang.serialization.MapCodec;
import io.github.pirut.clamorworks.world.Hum;
import io.github.pirut.clamorworks.world.Sounds;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * The echo relay: one of a pair. What the signal cable at one of them says, the other one says to its own cable, however far away it is, in
 * this world or in the other. Using a relay on one that stands ties the two; then the one in hand is put down where it should answer.
 */
public final class RelayBlock extends BaseEntityBlock {
    public enum Link implements StringRepresentable {
        /** It has no twin. */
        NONE("none", 0),
        /** Nobody is where its twin stands: it says what it heard last. */
        AWAY("away", 2),
        ON("on", 7);

        private final String id;
        private final int light;

        Link(String id, int light) {
            this.id = id;
            this.light = light;
        }

        int light() {
            return light;
        }

        @Override
        public String getSerializedName() {
            return id;
        }
    }

    public static final MapCodec<RelayBlock> CODEC = simpleCodec(RelayBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final EnumProperty<Link> LINK = EnumProperty.create("link", Link.class);
    private static final VoxelShape SHAPE = Block.box(2, 0, 2, 14, 15, 14);

    public RelayBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(LINK, Link.NONE));
    }

    @Override
    public MapCodec<RelayBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, LINK);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
        RelayItem.tip(stack, lines);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
    }

    /** One that was tied to another before it was put down. */
    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        GlobalPos twin = RelayItem.twin(stack);
        if (twin == null || !(level instanceof ServerLevel server)) return;
        boolean tied = Relays.of(server.getServer()).tie(GlobalPos.of(level.dimension(), pos.immutable()), twin);
        if (tied) Sounds.ECHO_SEND.at(level, pos);
        if (placer instanceof Player p) p.displayClientMessage(tied ? RelayItem.tied(twin) : RelayItem.lost(), true);
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (!state.is(next.getBlock()) && level instanceof ServerLevel server) Relays.of(server.getServer()).gone(GlobalPos.of(level.dimension(), pos.immutable()));
        super.onRemove(state, level, pos, next, moving);
    }

    /** With another relay in hand: that one becomes this one's twin. */
    @Override
    public ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (!stack.is(NetherContent.ECHO_RELAY.get().asItem())) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!level.isClientSide) {
            ItemStack one = RelayItem.tuned(stack.copyWithCount(1), GlobalPos.of(level.dimension(), pos.immutable()));
            stack.shrink(1);
            if (stack.isEmpty()) player.setItemInHand(hand, one);
            else player.getInventory().placeItemBackInInventory(one);
            Sounds.ECHO_RING.at(level, pos);
            player.displayClientMessage(RelayItem.carry(), true);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level instanceof ServerLevel && level.getBlockEntity(pos) instanceof RelayBlockEntity relay) player.displayClientMessage(relay.describe(), true);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new RelayBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) {
            return createTickerHelper(type, NetherContent.ECHO_RELAY_ENTITY.get(), (l, p, s, relay) -> {
                if ((l.getGameTime() & 7) == 0 && s.getValue(LINK) == Link.ON) Hum.block(l, p, Sounds.machine("echo_relay"), 1, 0.9f);
            });
        }
        return createTickerHelper(type, NetherContent.ECHO_RELAY_ENTITY.get(), (l, p, s, relay) -> relay.tick((ServerLevel) l));
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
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
        return rotate(state, mirror.getRotation(state.getValue(FACING)));
    }
}
