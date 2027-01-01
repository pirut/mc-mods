package io.github.pirut.clamorworks.gear;

import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** A wind-up tin toy out of a swarm charge. It hops at the nearest foe and butts it until the spring has run down. Nobody minds it back. */
public final class TinHopper extends Glide {
    private static final int RUNS = 500, LOOKS_EVERY = 8;
    private static final double SEES = 16;

    private int age, butt;
    private double damage;
    @Nullable
    private UUID owner;
    @Nullable
    private Entity ownerNow;
    @Nullable
    private LivingEntity foe;

    public TinHopper(EntityType<? extends TinHopper> type, Level level) {
        super(type, level);
    }

    void windUp(@Nullable Entity owner, double damage, Vec3 off) {
        this.owner = owner == null ? null : owner.getUUID();
        ownerNow = owner;
        this.damage = damage;
        setDeltaMovement(off);
        setYRot((float) (Mth.atan2(off.z, off.x) * Mth.RAD_TO_DEG) - 90);
        // Not all in step
        age = random.nextInt(12);
    }

    @Override
    int glideTicks() {
        return 3;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {}

    @Override
    public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel level)) {
            glide();
            return;
        }
        if (++age > RUNS) {
            level.sendParticles(ParticleTypes.POOF, getX(), getY() + 0.2, getZ(), 5, 0.1, 0.1, 0.1, 0.02);
            level.playSound(null, getX(), getY(), getZ(), SoundEvents.METAL_PLACE, SoundSource.PLAYERS, 0.4f, 1.9f);
            discard();
            return;
        }
        if (butt > 0) butt--;
        if (foe != null && (!foe.isAlive() || foe.distanceToSqr(this) > SEES * SEES * 1.5)) foe = null;
        if (age % LOOKS_EVERY == 0) foe = Targets.nearest(level, position(), SEES, e -> Targets.clear(level, position().add(0, 0.3, 0), Targets.middle(e)));

        Vec3 v = getDeltaMovement();
        if (onGround()) {
            v = new Vec3(v.x * 0.4, v.y, v.z * 0.4);
            Entity to = foe != null ? foe : owner(level);
            if (age % 9 == 0 && to != null) {
                double dx = to.getX() - getX(), dz = to.getZ() - getZ(), d = Math.sqrt(dx * dx + dz * dz);
                if (foe != null || d > 4 && d < 24) {
                    double go = Math.min(0.34, d * 0.12);
                    v = new Vec3(dx / Math.max(0.1, d) * go, 0.33 + Math.min(0.2, Math.max(0, to.getY() - getY()) * 0.1), dz / Math.max(0.1, d) * go);
                    setYRot((float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90);
                }
            }
        }
        v = v.add(0, isInWater() ? 0.02 : -0.055, 0);
        setDeltaMovement(v);
        move(MoverType.SELF, v);
        if (foe != null && butt == 0 && Targets.gap(position().add(0, 0.2, 0), foe.getBoundingBox()) < 0.55) {
            butt = 9;
            if (foe.hurt(GearDamage.of(level, GearDamage.BOLT, this, owner(level)), (float) damage)) Bursts.push(foe, position(), 0.12);
            setDeltaMovement(getDeltaMovement().multiply(-0.5, 1, -0.5).add(0, 0.12, 0));
            level.playSound(null, getX(), getY(), getZ(), SoundEvents.METAL_HIT, SoundSource.PLAYERS, 0.4f, 1.7f);
        }
    }

    @Nullable
    private Entity owner(ServerLevel level) {
        if (ownerNow != null && !ownerNow.isRemoved()) return ownerNow;
        return ownerNow = owner == null ? null : level.getEntity(owner);
    }

    @Override
    public boolean causeFallDamage(float distance, float multiplier, net.minecraft.world.damagesource.DamageSource source) {
        return false;
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt("age", age);
        tag.putDouble("damage", damage);
        if (owner != null) tag.putUUID("owner", owner);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        age = tag.getInt("age");
        damage = tag.getDouble("damage");
        if (tag.hasUUID("owner")) owner = tag.getUUID("owner");
    }
}
