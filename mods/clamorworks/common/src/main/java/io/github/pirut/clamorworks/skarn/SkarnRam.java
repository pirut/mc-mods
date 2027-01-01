package io.github.pirut.clamorworks.skarn;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A heavy slab on four legs. Seen from a few steps away it lowers the slab and runs: it keeps the line it started on,
 * so stepping aside works, and whatever it does hit flies.
 */
public class SkarnRam extends SkarnEntity {
    /** From how far off it starts a run, and how many ticks it braces first. */
    private static final double RUN = 7;
    private static final int BRACE = 5;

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
    boolean inReach(double gap, double rise) {
        return gap <= 1.2 || gap <= RUN && Math.abs(rise) < 1.5;
    }

    @Override
    void strikeTick(int tick) {
        int hit = kind().hitTick;
        if (tick > hit) {
            runX = runZ = 0;
            return;
        }
        if (tick > BRACE) return;
        super.strikeTick(tick);
        Vec3 aim = aim();
        if (tick < BRACE || aim == null) return;
        double dx = aim.x - getX(), dz = aim.z - getZ(), d = Math.sqrt(dx * dx + dz * dz);
        double run = Mth.clamp(d - getBbWidth() * 0.5 - 0.6, 0, RUN) / (hit - BRACE);
        if (d < 0.01) return;
        runX = (float) (dx / d * run);
        runZ = (float) (dz / d * run);
    }

    @Override
    void land(ServerLevel level) {
        Vec3 ahead = Vec3.directionFromRotation(0, getYRot());
        Swarm swarm = world(level).swarm();
        AABB front = getBoundingBox().move(ahead.scale(1.2)).inflate(0.35, 0.2, 0.35);
        for (LivingEntity e : swarm.victims(this, front, foe)) blow(e, 1, 1.9, 0.32);
        Entity craft = strikeCraft();
        if (craft != null && front.inflate(0.4).intersects(craft.getBoundingBox())) {
            wreck(level, craft, 1);
            thud();
            chips(5);
            return;
        }
        BlockPos block = strikeBlock();
        if (block == null || gap(getBoundingBox(), swarm.box(block)) > kind().reach) {
            // It missed, or something stood between it and its aim: that takes the blow
            block = swarm.barrier(this, ahead.x, ahead.z);
        }
        if (block != null) {
            breakBlock(level, block, 1);
            // The slab is wider than a block, and taller
            breakBlock(level, block.above(), 0.5);
            breakBlock(level, BlockPos.containing(Vec3.atCenterOf(block).add(-ahead.z, 0, ahead.x)), 0.5);
            breakBlock(level, BlockPos.containing(Vec3.atCenterOf(block).add(ahead.z, 0, -ahead.x)), 0.5);
        }
        thud();
        chips(5);
    }
}
