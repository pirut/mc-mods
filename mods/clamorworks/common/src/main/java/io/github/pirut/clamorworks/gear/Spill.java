package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.skarn.SkarnEntity;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/**
 * Something spilt on the ground: burning oil that hurts foes in it, or goo that holds them back. No blocks change, and nothing burns
 * down. One more on top of an old one only keeps that going.
 */
public final class Spill extends Entity {
    public enum Kind { FIRE, GOO }

    private static final EntityDataAccessor<Integer> KIND = SynchedEntityData.defineId(Spill.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> RADIUS = SynchedEntityData.defineId(Spill.class, EntityDataSerializers.FLOAT);
    /** Ticks it has left, told only when it is renewed. */
    private static final EntityDataAccessor<Integer> LASTS = SynchedEntityData.defineId(Spill.class, EntityDataSerializers.INT);
    /** What is left of a walker's pace in goo. */
    private static final float DRAG = 0.35f;

    private int age;
    private double damage;
    @Nullable
    private UUID owner;
    @Nullable
    private Entity ownerNow;

    public Spill(EntityType<? extends Spill> type, Level level) {
        super(type, level);
        noPhysics = true;
    }

    /** Spills something at a place in the air or on the ground; it falls to the floor. Nothing happens over a deep drop. */
    static void drop(ServerLevel level, Vec3 at, Kind kind, float radius, int ticks, double damage, @Nullable Entity owner) {
        BlockHitResult floor = level.clip(new ClipContext(at.add(0, 0.4, 0), at.add(0, -6, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, CollisionContext.empty()));
        if (floor.getType() == HitResult.Type.MISS || floor.isInside()) return;
        Vec3 to = floor.getLocation();
        // On water it drifts apart at once
        if (!level.getFluidState(floor.getBlockPos()).isEmpty()) return;
        double near = kind == Kind.FIRE ? 1.1 : 2;
        for (Spill s : level.getEntitiesOfClass(Spill.class, new AABB(to, to).inflate(near))) {
            if (s.kind() != kind) continue;
            s.age = 0;
            // Never the same number twice, or clients wouldn't hear of it
            s.entityData.set(LASTS, s.lasts() == ticks ? ticks + 1 : ticks);
            s.damage = Math.max(s.damage, damage);
            return;
        }
        Spill s = new Spill(GearContent.SPILL.get(), level);
        s.setPos(to.x, to.y + 0.02, to.z);
        s.entityData.set(KIND, kind.ordinal());
        s.entityData.set(RADIUS, radius);
        s.entityData.set(LASTS, ticks);
        s.damage = damage;
        s.owner = owner == null ? null : owner.getUUID();
        s.ownerNow = owner;
        level.addFreshEntity(s);
        if (kind == Kind.GOO) level.playSound(null, to.x, to.y, to.z, SoundEvents.SLIME_SQUISH, SoundSource.PLAYERS, 1.4f, 0.6f);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(KIND, 0);
        builder.define(RADIUS, 1.5f);
        builder.define(LASTS, 80);
    }

    public Kind kind() {
        return entityData.get(KIND) == 1 ? Kind.GOO : Kind.FIRE;
    }

    public float radius() {
        return entityData.get(RADIUS);
    }

    private int lasts() {
        return entityData.get(LASTS);
    }

    /** 0..1: how much of it is there; it spreads fast and dries up at the end. */
    public float size(float partialTick) {
        float in = Math.min(1, (age + partialTick) / 5), out = Math.min(1, (lasts() - age - partialTick) / 30);
        return Math.max(0, Math.min(in, out));
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (LASTS.equals(key) && level().isClientSide()) age = Math.min(age, 5);
    }

    @Override
    public void tick() {
        super.tick();
        age++;
        float r = radius() * size(0);
        if (!(level() instanceof ServerLevel level)) {
            if (kind() == Kind.FIRE && random.nextInt(3) > 0) {
                double a = random.nextDouble() * Math.PI * 2, d = Math.sqrt(random.nextDouble()) * r;
                level().addParticle(random.nextInt(4) == 0 ? ParticleTypes.LARGE_SMOKE : ParticleTypes.FLAME, getX() + Math.cos(a) * d, getY() + 0.1,
                        getZ() + Math.sin(a) * d, 0, 0.04, 0);
            }
            return;
        }
        if (age >= lasts()) {
            discard();
            return;
        }
        if (age % 10 != 3) return;
        boolean fire = kind() == Kind.FIRE;
        DamageSource source = fire ? GearDamage.of(level, GearDamage.FLAME, null, owner(level)) : null;
        for (LivingEntity e : Targets.foes(level, new AABB(getX() - r, getY() - 0.5, getZ() - r, getX() + r, getY() + 1.2, getZ() + r))) {
            double dx = e.getX() - getX(), dz = e.getZ() - getZ(), reach = r + e.getBbWidth() / 2;
            if (dx * dx + dz * dz > reach * reach) continue;
            if (fire) {
                e.hurt(source, (float) damage);
                if (!e.fireImmune()) e.igniteForSeconds(2);
            } else {
                hold(e, 16);
            }
        }
    }

    /** Slows a foe for some ticks. Skarn are moved by the swarm and not by vanilla's pace, so they are told themselves. */
    static void hold(LivingEntity e, int ticks) {
        if (e instanceof SkarnEntity s) s.slow(DRAG, ticks);
        else e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, ticks + 4, 3, false, false));
    }

    @Nullable
    private Entity owner(ServerLevel level) {
        if (ownerNow != null && !ownerNow.isRemoved()) return ownerNow;
        return ownerNow = owner == null ? null : level.getEntity(owner);
    }

    @Override
    public PushReaction getPistonPushReaction() {
        return PushReaction.IGNORE;
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt("kind", kind().ordinal());
        tag.putFloat("radius", radius());
        tag.putInt("left", lasts() - age);
        tag.putDouble("damage", damage);
        if (owner != null) tag.putUUID("owner", owner);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        entityData.set(KIND, tag.getInt("kind"));
        entityData.set(RADIUS, tag.getFloat("radius"));
        entityData.set(LASTS, tag.getInt("left"));
        damage = tag.getDouble("damage");
        if (tag.hasUUID("owner")) owner = tag.getUUID("owner");
    }
}
