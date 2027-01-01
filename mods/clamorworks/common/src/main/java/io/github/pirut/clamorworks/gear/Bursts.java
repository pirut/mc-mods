package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.core.gear.Blast;
import io.github.pirut.clamorworks.skarn.GeodeBlockEntity;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/** Shells and charges going off. They hurt foes and nests and leave blocks and friends alone; for blocks there is TNT. */
public final class Bursts {
    /**
     * @param damage in the middle, with every bonus already in it
     * @return how many were hit
     */
    public static int burst(ServerLevel level, Vec3 at, double radius, double damage, @Nullable Entity direct, @Nullable Entity owner) {
        boolean big = radius >= 4.4;
        level.sendParticles(big ? ParticleTypes.EXPLOSION_EMITTER : ParticleTypes.EXPLOSION, at.x, at.y + 0.3, at.z, big ? 1 : 3, radius * 0.25, 0.2, radius * 0.25, 0);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, at.x, at.y + 0.3, at.z, (int) (radius * 5), radius * 0.35, 0.4, radius * 0.35, 0.03);
        level.sendParticles(ParticleTypes.FLAME, at.x, at.y + 0.3, at.z, (int) (radius * 4), radius * 0.2, 0.3, radius * 0.2, 0.08);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, big ? 4 : 2, big ? 0.7f : 1.05f);
        List<LivingEntity> near = Targets.foes(level, at, radius);
        DamageSource source = GearDamage.of(level, GearDamage.BLAST, direct, owner);
        for (LivingEntity e : near) {
            double k = Blast.falloff(Targets.gap(at, e.getBoundingBox()), radius);
            if (k <= 0) continue;
            e.hurt(source, (float) (damage * k));
            push(e, at, 0.75 * k);
        }
        for (BlockPos p : Targets.nests(level, at, radius)) {
            GeodeBlockEntity nest = Targets.nest(level, p);
            if (nest != null) nest.hurt(level, (float) damage, owner instanceof LivingEntity l ? l : null);
        }
        return near.size();
    }

    /** Away from a point; the heavy ones hardly notice. */
    static void push(LivingEntity e, Vec3 from, double force) {
        double x = e.getX() - from.x, z = e.getZ() - from.z, d = Math.sqrt(x * x + z * z);
        force *= 1 - e.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE);
        if (force <= 0.01) return;
        if (d < 0.05) d = 1;
        e.setDeltaMovement(e.getDeltaMovement().add(x / d * force, force * 0.45, z / d * force));
        e.hasImpulse = true;
    }

    private Bursts() {}
}
