package io.github.pirut.clamorworks.logistics;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.belt.BeltGraph;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/** What belts, dives and dividers share: a cell of the belt graph, things and people riding on top, items put on and taken off by hand. */
public abstract class FlowBlock extends BaseEntityBlock {
    /** The way things move. */
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    /** Height of the surface, and what stands on it. */
    protected static final VoxelShape FLAT = Block.box(0, 0, 0, 16, 4, 16);

    /** Ground friction on speed per tick: a push of v * (1 - f) / f every tick settles at a speed of v. */
    private static final double LIVING_FRICTION = 0.546, OTHER_FRICTION = 0.588;

    public final BeltTier tier;

    protected FlowBlock(BeltTier tier, Properties properties) {
        super(properties);
        this.tier = tier;
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
        Txt.tip(getDescriptionId(), lines);
    }

    /** The graph's directions count from north, clockwise. */
    static int dir(Direction d) {
        return d.get2DDataValue() + 2 & 3;
    }

    abstract BeltGraph.Spec spec(BlockState state);

    /** Whether items travelling in direction {@code to} come out of this block at the height {@code rise} above it (0 or 1). */
    abstract boolean gives(BlockState state, Direction to, int rise);

    /** Whether this block takes items that come in travelling in direction {@code to}, at its own height. */
    abstract boolean takes(BlockState state, Direction to);

    // ------------------------------------------------------------------ shape of a line

    /** Whether some belt sends items into this position, travelling in a direction. */
    static boolean fed(BlockGetter level, BlockPos pos, Direction to) {
        BlockPos from = pos.relative(to.getOpposite());
        BlockState s = level.getBlockState(from);
        if (s.getBlock() instanceof FlowBlock f && f.gives(s, to, 0)) return true;
        s = level.getBlockState(from.below());
        return s.getBlock() instanceof FlowBlock f && f.gives(s, to, 1);
    }

    /**
     * UP if the line goes on one block higher in front, DOWN if it comes from one block higher behind, STRAIGHT if neither.
     *
     * @param now the shape it has, which wins where both would do
     */
    static BeltShape slope(BlockGetter level, BlockPos pos, Direction facing, BeltShape now) {
        if (level.getBlockState(pos.above()).getBlock() instanceof FlowBlock) return BeltShape.STRAIGHT;
        BlockPos front = pos.relative(facing), behind = pos.relative(facing.getOpposite());
        BlockState ahead = level.getBlockState(front), higher = level.getBlockState(front.above()), from = level.getBlockState(behind.above());
        boolean up = !(ahead.getBlock() instanceof FlowBlock a && a.takes(ahead, facing))
                && higher.getBlock() instanceof FlowBlock h && higher.getValue(FACING) == facing && h.takes(higher, facing);
        boolean down = !fed(level, pos, facing)
                && from.getBlock() instanceof FlowBlock f && from.getValue(FACING) == facing && f.gives(from, facing, 0);
        if (up && down) return now == BeltShape.UP ? BeltShape.UP : BeltShape.DOWN;
        return up ? BeltShape.UP : down ? BeltShape.DOWN : BeltShape.STRAIGHT;
    }

    /** Whether what leaves here in a direction of the graph finds another belt. For dividers. */
    public static boolean leadsOn(BlockGetter level, BlockPos pos, int dir) {
        Direction to = Direction.from2DDataValue(dir + 2);
        BlockState s = level.getBlockState(pos.relative(to));
        // Dividers don't feed each other from the side
        if (s.getBlock() instanceof DividerBlock) return s.getValue(FACING) == to;
        return s.getBlock() instanceof FlowBlock f && f.takes(s, to);
    }

    /** Which way a new belt here should run for a player looking in direction {@code look}: on from a belt that ends here, never against it. */
    static Direction flow(BlockGetter level, BlockPos pos, Direction look) {
        return fed(level, pos, look.getOpposite()) ? look.getOpposite() : look;
    }

    // ------------------------------------------------------------------ block entity and graph

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new BeltBlockEntity(pos, state);
    }

    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        if (!old.is(this) || !spec(old).equals(spec(state))) BeltWorld.blockChanged(level, pos);
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (!state.is(next.getBlock())) {
            if (!level.isClientSide && level.getBlockEntity(pos) instanceof BeltBlockEntity be) be.spill(level, pos);
            BeltWorld.blockChanged(level, pos);
        }
        super.onRemove(state, level, pos, next, moving);
    }

    @Override
    public void neighborChanged(BlockState state, Level level, BlockPos pos, Block from, BlockPos fromPos, boolean moving) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof BeltBlockEntity be) be.askListeners = true;
        super.neighborChanged(state, level, pos, from, fromPos, moving);
    }

    @Override
    public boolean hasAnalogOutputSignal(BlockState state) {
        return true;
    }

    @Override
    public int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof BeltBlockEntity be ? be.fullness() : 0;
    }

    // ------------------------------------------------------------------ riding

    @Override
    public void stepOn(Level level, BlockPos pos, BlockState state, Entity entity) {
        if (entity instanceof ItemEntity item) {
            if (!level.isClientSide) pickUp(level, pos, state, item);
        } else {
            carry(level, pos, state, entity);
        }
        super.stepOn(level, pos, state, entity);
    }

    protected void carry(Level level, BlockPos pos, BlockState state, Entity entity) {
        // A player moves on their own client; here on the server the push would only pile up
        if (entity.isPassenger() || entity instanceof Player p && (!level.isClientSide || p.isShiftKeyDown())) return;
        if (level.getBlockEntity(pos) instanceof BeltBlockEntity be && be.held()) return;
        double v = tier.blocksPerTick();
        BeltShape shape = shape(state);
        double[] at = local(state.getValue(FACING), entity.getX() - pos.getX(), entity.getZ() - pos.getZ());
        double vx = 0, vz = -v;
        if (shape == BeltShape.LEFT || shape == BeltShape.RIGHT) {
            // Round the corner between the way in and the way out, drifting to the middle of the belt
            double side = shape == BeltShape.LEFT ? 1 : -1, x = shape == BeltShape.LEFT ? at[0] : 1 - at[0], z = at[1];
            double r = Math.max(0.1, Math.sqrt(x * x + z * z)), pull = v * Mth.clamp(0.5 - r, -0.4, 0.4);
            vx = side * (v * z + pull * x) / r;
            vz = (-v * x + pull * z) / r;
        }
        double f = entity instanceof LivingEntity ? LIVING_FRICTION : OTHER_FRICTION, push = (1 - f) / f;
        Vec3 d = world(state.getValue(FACING), vx * push, vz * push);
        // Whatever can't climb a step by itself is lifted up the slope
        double lift = shape == BeltShape.UP && entity.maxUpStep() < 0.3f && entity.horizontalCollision ? 0.25 : 0;
        entity.setDeltaMovement(entity.getDeltaMovement().add(d.x, lift, d.z));
    }

    /** STRAIGHT unless this block knows better. */
    protected BeltShape shape(BlockState state) {
        return BeltShape.STRAIGHT;
    }

    /** {x, z} inside the block as if the belt ran north. */
    static double[] local(Direction facing, double x, double z) {
        return switch (facing) {
            case EAST -> new double[] {z, 1 - x};
            case SOUTH -> new double[] {1 - x, 1 - z};
            case WEST -> new double[] {1 - z, x};
            default -> new double[] {x, z};
        };
    }

    /** The other way round, for directions. */
    private static Vec3 world(Direction facing, double x, double z) {
        return switch (facing) {
            case EAST -> new Vec3(-z, 0, x);
            case SOUTH -> new Vec3(-x, 0, -z);
            case WEST -> new Vec3(z, 0, -x);
            default -> new Vec3(x, 0, z);
        };
    }

    private void pickUp(Level level, BlockPos pos, BlockState state, ItemEntity item) {
        if (!item.isAlive() || !(level.getBlockEntity(pos) instanceof BeltBlockEntity be)) return;
        int[] spot = spot(state, item.position(), pos);
        ItemStack stack = item.getItem().copy();
        int before = stack.getCount();
        while (!stack.isEmpty() && be.put(stack, spot[0], spot[1], true)) stack.shrink(1);
        if (stack.getCount() == before) return;
        if (stack.isEmpty()) item.discard();
        else item.setItem(stack);
    }

    // ------------------------------------------------------------------ by hand

    /** {lane, position along it} nearest to a point. */
    private int[] spot(BlockState state, Vec3 at, BlockPos pos) {
        double[] p = local(state.getValue(FACING), at.x - pos.getX(), at.z - pos.getZ());
        double x = p[0], along = 1 - p[1];
        BeltShape shape = shape(state);
        if (shape == BeltShape.LEFT || shape == BeltShape.RIGHT) {
            double cx = shape == BeltShape.LEFT ? p[0] : 1 - p[0], r = Math.sqrt(cx * cx + p[1] * p[1]);
            along = Math.atan2(cx, p[1]) / (Math.PI / 2);
            x = shape == BeltShape.LEFT ? r : 1 - r;
        }
        return new int[] {x < 0.5 ? BeltGraph.LEFT : BeltGraph.RIGHT, (int) Mth.clamp(along * BeltGraph.UNIT, 0, BeltGraph.UNIT - 1)};
    }

    @Override
    public ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (stack.isEmpty()) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (isTool(stack)) return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        if (stack.getItem() instanceof BlockItem item) {
            if (item.getBlock() instanceof FlowBlock to) {
                if (to.getClass() != getClass() || to.tier.ordinal() <= tier.ordinal()) return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
                if (!player.mayBuild()) return ItemInteractionResult.FAIL;
                if (!level.isClientSide) upgrade(stack, state, level, pos, player, to);
                return ItemInteractionResult.sidedSuccess(level.isClientSide);
            }
            // Blocks are built against the sides, and only ride when put on top
            if (hit.getDirection() != Direction.UP) return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        }
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof BeltBlockEntity be) {
            int[] spot = spot(state, hit.getLocation(), pos);
            if (be.put(stack, spot[0], spot[1], false)) {
                stack.consume(1, player);
                level.playSound(null, pos, SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.BLOCKS, 0.4f, 1.4f);
            }
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    /** Works on the belt, or wherever it is used: not something to send along. */
    static boolean isTool(ItemStack stack) {
        return stack.is(ModItems.SPANNER.get()) || stack.is(ModItems.TUNING_FORK.get());
    }

    @Override
    public InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof BeltBlockEntity be) {
            int[] spot = spot(state, hit.getLocation(), pos);
            ItemStack got = be.takeNearest(spot[0], spot[1]);
            if (!got.isEmpty()) {
                give(player, got);
                level.playSound(null, pos, SoundEvents.ITEM_PICKUP, SoundSource.BLOCKS, 0.2f, 1.6f);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** Into any slot but the empty hand if possible, or a held button would put the item straight back. */
    private static void give(Player player, ItemStack stack) {
        Inventory inv = player.getInventory();
        int slot = inv.getSlotWithRemainingSpace(stack);
        for (int i = 0; slot == -1 && i < inv.items.size(); i++) if (i != inv.selected && inv.items.get(i).isEmpty()) slot = i;
        if (!inv.add(slot, stack) && !stack.isEmpty()) player.drop(stack, false);
    }

    private void upgrade(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, FlowBlock to) {
        if (!(level.getBlockEntity(pos) instanceof BeltBlockEntity old)) return;
        BeltLoad load = old.unload();
        CompoundTag settings = new CompoundTag();
        old.copySettings(settings);
        level.setBlock(pos, to.withPropertiesOf(state), Block.UPDATE_ALL);
        if (level.getBlockEntity(pos) instanceof BeltBlockEntity be) {
            be.load(load);
            if (!settings.isEmpty()) be.pasteSettings(settings, Mirror.NONE, Rotation.NONE);
        }
        stack.consume(1, player);
        if (!player.hasInfiniteMaterials()) give(player, new ItemStack(this));
        SoundType sound = to.defaultBlockState().getSoundType();
        level.playSound(null, pos, sound.getPlaceSound(), SoundSource.BLOCKS, (sound.getVolume() + 1) / 2, sound.getPitch());
    }

    // ------------------------------------------------------------------ looks

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return FLAT;
    }

    @Override
    public boolean isPathfindable(BlockState state, PathComputationType type) {
        return type == PathComputationType.LAND;
    }

    @Override
    public BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, Mirror mirror) {
        return state.setValue(FACING, mirror.mirror(state.getValue(FACING)));
    }
}
