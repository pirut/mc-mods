package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.machine.BigBlock;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** As tall as a house. Slow, goes through walls instead of round them, and stamps. */
public class SkarnMonolith extends SkarnEntity {
    private static final double STAMP = 5.5;

    public SkarnMonolith(EntityType<? extends SkarnMonolith> type, Level level) {
        super(type, level);
    }

    @Override
    public SkarnKind kind() {
        return SkarnKind.MONOLITH;
    }

    @Override
    boolean ploughs() {
        return true;
    }

    @Override
    double closeTo() {
        return 1.5;
    }

    /** What it walks into gives way, a little at a time. */
    @Override
    void plough(ServerLevel level) {
        Vec3 ahead = Vec3.directionFromRotation(0, getYRot());
        AABB box = getBoundingBox().move(ahead.scale(0.6)).inflate(0.15, 0, 0.15);
        int broken = 0;
        for (BlockPos p : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY + 1.05, box.minZ), BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            if (Solid.of(level.getBlockState(p)).top <= 0) continue;
            if (breakBlock(level, p.immutable(), 0.55) && ++broken >= 10) break;
        }
    }

    @Override
    void land(ServerLevel level) {
        Swarm swarm = world(level).swarm();
        for (LivingEntity e : swarm.victims(this, getBoundingBox().inflate(STAMP, 1, STAMP), foe)) {
            double gap = gap(getBoundingBox(), e.getBoundingBox());
            // It runs through the ground: whoever is in the air at that moment is spared most of it
            if (gap <= STAMP) blow(e, (e.onGround() ? 1 : 0.35) * (1 - 0.6 * gap / STAMP), 1.1, e.onGround() ? 0.5 : 0);
        }
        for (Entity c : swarm.craftIn(getBoundingBox().inflate(STAMP, 1, STAMP))) wreck(level, c, c == strikeCraft() ? 1 : 0.5);
        Vec3 aim = aim();
        BlockPos mid = aim == null ? blockPosition() : BlockPos.containing(Mth.lerp(0.5, getX(), aim.x), getY(), Mth.lerp(0.5, getZ(), aim.z));
        BlockPos block = strikeBlock() == null ? null : BigBlock.resolve(level, strikeBlock()).immutable();
        if (block != null) breakBlock(level, block, 1);
        Set<BlockPos> done = new HashSet<>();
        for (BlockPos p : BlockPos.betweenClosed(mid.offset(-3, 0, -3), mid.offset(3, 4, 3))) {
            if (!BlockWounds.isWorks(level, p, level.getBlockState(p))) continue;
            // A machine of many cells is hit once
            BlockPos whole = BigBlock.resolve(level, p).immutable();
            if (!whole.equals(block) && done.add(whole)) breakBlock(level, whole, 0.5);
        }
        BlockState ground = level.getBlockState(blockPosition().below());
        if (ground.isAir()) ground = rubble(skin());
        for (int i = 0; i < 20; i++) {
            double a = i / 20.0 * Mth.TWO_PI, r = getBbWidth() * 0.5 + 1.6;
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, ground), getX() + Math.cos(a) * r, getY() + 0.1, getZ() + Math.sin(a) * r,
                    4, 0.3, 0.1, 0.3, 0.15);
        }
        thud();
    }
}
