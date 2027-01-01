package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.core.gear.Blast;
import io.github.pirut.clamorworks.skarn.Din;
import io.github.pirut.clamorworks.skarn.GeodeBlockEntity;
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
     * @return how many were hit, nests too, and how many of them fell
     */
    static GunPlay.Result burst(ServerLevel level, Vec3 at, double radius, double damage, @Nullable Entity direct, @Nullable Entity owner) {
        return burst(level, at, radius, damage, 0.75, direct, owner);
    }

    private static GunPlay.Result burst(ServerLevel level, Vec3 at, double radius, double damage, double push, @Nullable Entity direct, @Nullable Entity owner) {
        boolean big = radius >= 4.4;
        level.sendParticles(big ? ParticleTypes.EXPLOSION_EMITTER : ParticleTypes.EXPLOSION, at.x, at.y + 0.3, at.z, big ? 1 : 3, radius * 0.25, 0.2, radius * 0.25, 0);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, at.x, at.y + 0.3, at.z, (int) (radius * 5), radius * 0.35, 0.4, radius * 0.35, 0.03);
        level.sendParticles(ParticleTypes.FLAME, at.x, at.y + 0.3, at.z, (int) (radius * 4), radius * 0.2, 0.3, radius * 0.2, 0.08);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, big ? 4 : 2, big ? 0.7f : 1.05f);
        int hits = 0, kills = 0;
        DamageSource source = GearDamage.of(level, GearDamage.BLAST, direct, owner);
        for (LivingEntity e : Targets.foes(level, at, radius)) {
            double k = Blast.falloff(Targets.gap(at, e.getBoundingBox()), radius);
            if (k <= 0) continue;
            if (e.hurt(source, (float) (damage * k))) hits++;
            if (!e.isAlive()) kills++;
            push(e, at, push * k);
        }
        for (BlockPos p : Targets.nests(level, at, radius)) {
            GeodeBlockEntity nest = Targets.nest(level, p);
            if (nest == null) continue;
            nest.hurt(level, (float) damage, owner instanceof LivingEntity l ? l : null);
            hits++;
        }
        return new GunPlay.Result(hits, kills);
    }

    /** The one truly big bang: an ember shell. The ground goes on burning, half the valley hears it, and whoever fired it had better not stand near. */
    static GunPlay.Result ember(ServerLevel level, Vec3 at, double radius, double damage, @Nullable Entity direct, @Nullable Entity owner) {
        GunPlay.Result r = burst(level, at, radius, damage, 1.7, direct, owner);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 9, 0.5f);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.PLAYERS, 5, 0.5f);
        GearNet.boom(level, at, radius);
        Spill.drop(level, at.add(0, 0.3, 0), Spill.Kind.FIRE, 3, 200, damage * 0.02, owner);
        for (int i = 0; i < 6; i++) {
            double a = (i + level.random.nextDouble() * 0.6) / 6 * Math.PI * 2, far = radius * (0.45 + 0.15 * level.random.nextDouble());
            Vec3 to = at.add(Math.cos(a) * far, 1, Math.sin(a) * far);
            if (Targets.clear(level, at.add(0, 1, 0), to)) Spill.drop(level, to, Spill.Kind.FIRE, 1.9f, 130 + level.random.nextInt(60), damage * 0.02, owner);
        }
        if (owner instanceof LivingEntity l && l.isAlive() && l.level() == level) {
            double k = Blast.falloff(Targets.gap(at, l.getBoundingBox()), Blast.SELF_REACH);
            if (k > 0) {
                // Nobody's fault in the game's eyes: players who can't harm each other can't harm themselves either
                l.hurt(GearDamage.of(level, GearDamage.BLAST, null, null), (float) (Blast.SELF * k));
                push(l, at, 1.1 * k);
                l.hurtMarked = true;
            }
        }
        Din.emit(level, BlockPos.containing(at), 45);
        return r;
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
