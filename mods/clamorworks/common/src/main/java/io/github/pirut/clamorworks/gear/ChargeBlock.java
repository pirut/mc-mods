package io.github.pirut.clamorworks.gear;

import com.mojang.serialization.MapCodec;
import io.github.pirut.clamorworks.skarn.Din;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Sounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A blast charge set into the ground: goes off when a Skarn steps near, and for nobody else. It has no block entity and looks about itself
 * only now and then, so a whole field of them costs next to nothing, and Skarn don't take it for something to wreck.
 */
public final class ChargeBlock extends Block {
    private static final VoxelShape SHAPE = Block.box(4, 0, 4, 12, 4, 12);
    /** How near is near enough, in blocks beyond its own; and how far off one has to be for it to doze. */
    private static final double NEAR = 0.9, WATCH = 10;
    /** Ticks until it is armed, between two looks while there is something to look at, and while there isn't: nothing walks {@link #WATCH} blocks in that time. */
    private static final int ARMS = 30, SOON = 3, LATER = 25;
    /** Better packed than in the air. */
    private static final double RADIUS = 4, DAMAGE = 40;

    public ChargeBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return simpleCodec(ChargeBlock::new);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        return canSupportCenter(level, pos.below(), Direction.UP);
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction side, BlockState other, LevelAccessor level, BlockPos pos, BlockPos otherPos) {
        return side == Direction.DOWN && !state.canSurvive(level, pos) ? Blocks.AIR.defaultBlockState() : super.updateShape(state, side, other, level, pos, otherPos);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (level.isClientSide() || oldState.is(this)) return;
        level.scheduleTick(pos, this, ARMS);
        Sounds.CHARGE_SET.at(level, pos);
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        AABB here = new AABB(pos);
        if (!level.getEntitiesOfClass(SkarnEntity.class, here.inflate(NEAR, 0.6, NEAR), ChargeBlock::foe).isEmpty()) {
            double power = GearDamage.guns(Teams.research(level, pos));
            level.removeBlock(pos, false);
            Vec3 at = Vec3.atBottomCenterOf(pos).add(0, 0.3, 0);
            Bursts.burst(level, at, RADIUS, DAMAGE * power, null, null);
            Din.emit(level, pos, 1.2);
            return;
        }
        boolean about = !level.getEntitiesOfClass(SkarnEntity.class, here.inflate(WATCH, 5, WATCH), ChargeBlock::foe).isEmpty();
        level.scheduleTick(pos, this, about ? SOON : LATER);
    }

    /** Stone Guards, which a player has woken, go over it unharmed. */
    private static boolean foe(SkarnEntity e) {
        return e.isAlive() && !e.tuned();
    }

    /** An empty hand, or one with more of them, takes it out again. */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        ItemStack held = player.getMainHandItem();
        if (!held.isEmpty() && !held.is(asItem()) || !player.mayBuild()) return InteractionResult.PASS;
        if (!level.isClientSide()) {
            level.removeBlock(pos, false);
            if (!player.hasInfiniteMaterials()) player.getInventory().placeItemBackInInventory(new ItemStack(this));
            Sounds.CHARGE_TAKE.at(level, pos);
        }
        return InteractionResult.sidedSuccess(level.isClientSide());
    }
}
