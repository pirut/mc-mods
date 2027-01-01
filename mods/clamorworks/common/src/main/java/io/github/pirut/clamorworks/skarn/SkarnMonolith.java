package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.machine.BigBlock;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** A walking stone arch, as tall as a house. Slow, goes through walls instead of round them, and stamps. */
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

    @Override
    boolean inReach(AABB box) {
        return gap(getBoundingBox(), box) <= 3;
    }

    /** What it walks into gives way, a little at a time. */
    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (!horizontalCollision || striking() || tickCount % 8 != 0 || !(level() instanceof ServerLevel level) || !BlockWounds.allowed(level)) return;
        Vec3 ahead = Vec3.directionFromRotation(0, getYRot());
        AABB box = getBoundingBox().move(ahead.scale(0.6)).inflate(0.15, 0, 0.15);
        int broken = 0;
        for (BlockPos p : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY + maxUpStep() + 0.05, box.minZ), BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            BlockState s = level.getBlockState(p);
            if (s.isAir() || s.getCollisionShape(level, p).isEmpty()) continue;
            if (breakBlock(level, p.immutable(), 0.55) && ++broken >= 10) break;
        }
    }

    @Override
    protected void land(ServerLevel level) {
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(STAMP, 1, STAMP))) {
            double gap = gap(getBoundingBox(), e.getBoundingBox());
            // It runs through the ground: whoever is in the air at that moment is spared most of it
            if (gap <= STAMP) blow(e, (e.onGround() ? 1 : 0.35) * (1 - 0.6 * gap / STAMP), 1.1, e.onGround() ? 0.5 : 0);
        }
        if (BlockWounds.allowed(level)) {
            Vec3 aim = aim();
            BlockPos mid = aim == null ? blockPosition() : BlockPos.containing(Mth.lerp(0.5, getX(), aim.x), getY(), Mth.lerp(0.5, getZ(), aim.z));
            Set<BlockPos> done = new HashSet<>();
            for (BlockPos p : BlockPos.betweenClosed(mid.offset(-3, 0, -3), mid.offset(3, 4, 3))) {
                if (!BlockWounds.isWorks(level, p, level.getBlockState(p))) continue;
                // A machine of many cells is hit once
                BlockPos whole = BigBlock.resolve(level, p).immutable();
                if (done.add(whole)) breakBlock(level, whole, whole.equals(strikeBlock()) ? 1 : 0.5);
            }
            BlockPos block = strikeBlock();
            if (block != null && !done.contains(BigBlock.resolve(level, block))) breakBlock(level, block, 1);
        }
        BlockState ground = level.getBlockState(blockPosition().below());
        if (ground.isAir()) ground = rubble(grade());
        for (int i = 0; i < 28; i++) {
            double a = i / 28.0 * Mth.TWO_PI, r = getBbWidth() * 0.5 + 1.6;
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, ground), getX() + Math.cos(a) * r, getY() + 0.1, getZ() + Math.sin(a) * r,
                    4, 0.3, 0.1, 0.3, 0.15);
        }
        playSound(SoundEvents.DEEPSLATE_BREAK, 3, 0.5f);
        playSound(SoundEvents.ANVIL_LAND, 0.7f, 0.5f);
    }
}
