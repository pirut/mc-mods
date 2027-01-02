package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.world.Hurtable;
import io.github.pirut.clamorworks.world.Sounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** A piece of a lobber, or a spire's shard ({@link SpireShard}), thrown in a high arc. Breaks where it lands and hurts what stands close. */
public class SkarnShot extends ThrowableProjectile {
    private static final EntityDataAccessor<Integer> GRADE = SynchedEntityData.defineId(SkarnShot.class, EntityDataSerializers.INT);
    private static final double GRAVITY = 0.055, DRAG = 0.99;

    private float damage = 4, blockDamage = 10;

    public SkarnShot(EntityType<? extends SkarnShot> type, Level level) {
        super(type, level);
    }

    SkarnShot(Level level, LivingEntity owner, int grade, float damage, float blockDamage) {
        this(SkarnContent.SHOT.get(), level, owner, grade, damage, blockDamage);
    }

    SkarnShot(EntityType<? extends SkarnShot> type, Level level, LivingEntity owner, int grade, float damage, float blockDamage) {
        super(type, level);
        setOwner(owner);
        entityData.set(GRADE, owner instanceof SkarnEntity s ? s.skin() : grade);
        this.damage = damage;
        this.blockDamage = blockDamage;
    }

    /** What it looks like: see {@link SkarnEntity#skin}. */
    public int skin() {
        return Mth.clamp(entityData.get(GRADE), 0, SkarnEntity.CINDERS);
    }

    private boolean cinder() {
        return skin() == SkarnEntity.CINDERS;
    }

    /** Sets the speed that brings it from where it is to {@code to}, over whatever stands between. */
    void lob(Vec3 to) {
        double dx = to.x - getX(), dz = to.z - getZ();
        fly(to, Mth.clamp(18 + Math.sqrt(dx * dx + dz * dz) * 0.9, 18, 38));
    }

    /** The speed that brings it there in so many ticks. */
    void fly(Vec3 to, double ticks) {
        double dx = to.x - getX(), dy = to.y - getY(), dz = to.z - getZ(), gravity = getDefaultGravity();
        // Each tick it moves by v, then v = v * DRAG, and gravity comes off the upward part
        double sum = (1 - Math.pow(DRAG, ticks)) / (1 - DRAG), fallen = gravity * (ticks - sum) / (1 - DRAG);
        setDeltaMovement(dx / sum, (dy + fallen) / sum, dz / sum);
        hasImpulse = true;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(GRADE, 0);
    }

    @Override
    protected double getDefaultGravity() {
        return GRAVITY;
    }

    /** How far from where it breaks it still hurts somebody, in blocks. */
    protected double radius() {
        return 2.2;
    }

    /** What the blocks round the one it hits get of the blow. */
    protected float splinters() {
        return 0.25f;
    }

    @Override
    protected boolean canHitEntity(Entity target) {
        if (target instanceof SkarnEntity s && !(getOwner() instanceof SkarnEntity by && by.against(s))) return false;
        return super.canHitEntity(target);
    }

    @Override
    protected void onHit(HitResult hit) {
        super.onHit(hit);
        if (!(level() instanceof ServerLevel level) || isRemoved()) return;
        Vec3 at = hit.getLocation();
        Entity owner = getOwner();
        Swarm swarm = SkarnWorld.of(level, cinder()).swarm();
        LivingEntity struck = hit instanceof EntityHitResult e && e.getEntity() instanceof LivingEntity l ? l : null;
        double radius = radius();
        Entity craft = hit instanceof EntityHitResult e && struck == null ? e.getEntity() : null;
        if (craft instanceof Hurtable h) h.wreck(level, damage, owner);
        else if (craft != null) craft.hurt(damageSources().mobProjectile(this, owner instanceof LivingEntity l ? l : null), damage);
        for (LivingEntity e : swarm.victims(owner instanceof SkarnEntity s ? s : null, AABB.ofSize(at, radius * 2, radius * 2, radius * 2), struck)) {
            // Who sits in what it hit is spared
            if (!e.isAlive() || craft != null && e.getRootVehicle() == craft) continue;
            double gap = SkarnEntity.gap(AABB.ofSize(at, 0.1, 0.1, 0.1), e.getBoundingBox());
            if (gap > radius) continue;
            if (e.hurt(damageSources().mobProjectile(this, owner instanceof LivingEntity l ? l : null), (float) (damage * (1 - 0.65 * gap / radius)))) {
                e.knockback(0.5, at.x - e.getX(), at.z - e.getZ());
                if (cinder()) e.igniteForSeconds(4);
            }
        }
        if (BlockWounds.allowed(level)) {
            BlockPos mid = BlockPos.containing(at.add(getDeltaMovement().normalize().scale(0.3)));
            for (BlockPos p : BlockPos.betweenClosed(mid.offset(-1, -1, -1), mid.offset(1, 1, 1))) {
                // Anything that stands there chips; the ground doesn't
                BlockState s = level.getBlockState(p);
                if (cinder() && p.equals(mid)) SkarnEntity.kindle(level, mid, true);
                if (Solid.of(s).top > 0 && !Solid.of(s).loose) swarm.dig(p.immutable(), p.equals(mid) ? blockDamage : blockDamage * splinters(), this);
            }
        }
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, SkarnEntity.rubble(skin())), at.x, at.y, at.z, 26, 0.5, 0.3, 0.5, 0.15);
        Sounds.SKARN_SHARD.from(this);
        discard();
    }

    /** It has run into something that is bigger than its box: the balloon of a Skyship. */
    public void strike(Entity craft) {
        onHit(new EntityHitResult(craft, position()));
    }

    @Override
    public void tick() {
        super.tick();
        if (tickCount > 200) discard();
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("grade", skin());
        tag.putFloat("damage", damage);
        tag.putFloat("blockDamage", blockDamage);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        entityData.set(GRADE, tag.getInt("grade"));
        damage = tag.getFloat("damage");
        blockDamage = tag.getFloat("blockDamage");
    }
}
