package io.github.pirut.clamorworks.skarn;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A heavy slab on four pillars. Seen from a few steps away it lowers the slab and runs: it keeps the line it started on,
 * so stepping aside works, and whatever it does hit flies.
 */
public class SkarnRam extends SkarnEntity {
    /** From how far off it starts a run, and how many ticks it braces first. */
    private static final double RUN = 7;
    private static final int BRACE = 5;
    private double runX, runZ;

    public SkarnRam(EntityType<? extends SkarnRam> type, Level level) {
        super(type, level);
    }

    @Override
    public SkarnKind kind() {
        return SkarnKind.RAM;
    }

    @Override
    double closeTo() {
        return 1;
    }

    @Override
    boolean inReach(AABB box) {
        double gap = gap(getBoundingBox(), box);
        return gap <= 1.2 || gap <= RUN && onGround() && Math.abs(box.minY - getY()) < 1.5;
    }

    @Override
    protected void strikeTick(int tick) {
        int hit = kind().hitTick;
        if (tick <= BRACE) {
            super.strikeTick(tick);
            Vec3 aim = aim();
            runX = runZ = 0;
            if (tick == BRACE && aim != null) {
                double dx = aim.x - getX(), dz = aim.z - getZ(), d = Math.sqrt(dx * dx + dz * dz);
                double run = Mth.clamp(d - getBbWidth() * 0.5 - 0.6, 0, RUN) / (hit - BRACE);
                if (d > 0.01) {
                    runX = dx / d * run;
                    runZ = dz / d * run;
                }
            }
            return;
        }
        if (tick <= hit) {
            setDeltaMovement(runX, getDeltaMovement().y, runZ);
            if (tick % 3 == 0) playStepSound(blockPosition(), level().getBlockState(blockPosition().below()));
        } else {
            setDeltaMovement(getDeltaMovement().multiply(0.4, 1, 0.4));
        }
    }

    @Override
    protected void land(ServerLevel level) {
        Vec3 ahead = Vec3.directionFromRotation(0, getYRot());
        AABB front = getBoundingBox().move(ahead.scale(1.2)).inflate(0.35, 0.2, 0.35);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, front)) blow(e, 1, 1.9, 0.32);
        BlockPos block = strikeBlock();
        if (block != null ? gap(getBoundingBox(), new AABB(block)) > kind().reach : horizontalCollision) {
            // It missed, or something stood between it and its aim: that takes the blow
            block = inTheWay(getX() + ahead.x * 3, getZ() + ahead.z * 3);
        }
        if (block != null) {
            breakBlock(level, block, 1);
            // The slab is wider than a block
            for (BlockPos p : new BlockPos[]{block.above(), BlockPos.containing(Vec3.atCenterOf(block).add(-ahead.z, 0, ahead.x)),
                    BlockPos.containing(Vec3.atCenterOf(block).add(ahead.z, 0, -ahead.x))}) {
                if (BlockWounds.isWorks(level, p, level.getBlockState(p))) breakBlock(level, p, 0.35);
            }
        }
        playSound(SoundEvents.DEEPSLATE_BREAK, 1.4f, 0.55f);
        chips(8);
    }
}
