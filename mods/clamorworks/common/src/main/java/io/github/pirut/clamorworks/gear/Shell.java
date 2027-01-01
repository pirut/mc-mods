package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.gear.Blast;
import io.github.pirut.clamorworks.skarn.Din;
import java.util.Locale;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Anything of ours that flies in an arc and goes off where it lands: thrown charges, and the shells of the launcher and the crawler. */
public final class Shell extends ThrowableProjectile {
    public enum Kind {
        /** Thrown. */
        BLAST("blast_charge", 3.6, 28), SLOW("slow_charge", 4.2, 0), SWARM("swarm_charge", 0, 5),
        /** Fired. */
        SHELL("blast_shell", 4, 34), CANNON("blast_shell", 4.8, 55), EMBER("ember_shell", 9, 260);

        /** What it is made of, and looks like in the air. */
        public final String item;
        public final double radius, damage;

        Kind(String item, double radius, double damage) {
            this.item = item;
            this.radius = radius;
            this.damage = damage;
        }

        /** What leaves the barrel for an item that was put in. */
        static Kind of(String item, boolean cannon) {
            return item.equals(EMBER.item) ? EMBER : cannon ? CANNON : SHELL;
        }
    }

    private static final EntityDataAccessor<Integer> KIND = SynchedEntityData.defineId(Shell.class, EntityDataSerializers.INT);
    /** Tin hoppers in a swarm charge. */
    private static final int SWARM = 6;

    private double damage;

    public Shell(EntityType<? extends Shell> type, Level level) {
        super(type, level);
    }

    /** One of a kind from a shooter's eyes; {@code damage} has every bonus in it. */
    Shell(Level level, LivingEntity owner, Kind kind, double damage) {
        super(GearContent.SHELL.get(), owner, level);
        entityData.set(KIND, kind.ordinal());
        this.damage = damage;
    }

    public Kind kind() {
        return Kind.values()[Math.floorMod(entityData.get(KIND), Kind.values().length)];
    }

    /** What to draw. */
    public ItemStack look() {
        return ModItems.stack("clamorworks:" + kind().item, 1);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(KIND, 0);
    }

    @Override
    protected double getDefaultGravity() {
        return Blast.GRAVITY;
    }

    @Override
    protected boolean canHitEntity(Entity target) {
        if (target instanceof Vehicle || target instanceof TinHopper) return false;
        // Flies past friends
        return super.canHitEntity(target) && (!(target instanceof LivingEntity) || Targets.fair(getOwner(), target));
    }

    @Override
    protected void onHit(HitResult hit) {
        super.onHit(hit);
        if (!(level() instanceof ServerLevel level) || isRemoved()) return;
        Vec3 at = hit.getLocation().subtract(getDeltaMovement().normalize().scale(0.15));
        Entity owner = getOwner();
        switch (kind()) {
            case SLOW -> Spill.drop(level, at, Spill.Kind.GOO, (float) kind().radius, 260, 0, owner);
            case SWARM -> {
                for (int i = 0; i < SWARM; i++) {
                    double a = (i + level.random.nextDouble() * 0.5) / SWARM * Math.PI * 2;
                    TinHopper h = new TinHopper(GearContent.TIN_HOPPER.get(), level);
                    h.setPos(at.x + Math.cos(a) * 0.3, at.y + 0.1, at.z + Math.sin(a) * 0.3);
                    h.windUp(owner, damage, new Vec3(Math.cos(a) * 0.22, 0.34, Math.sin(a) * 0.22));
                    level.addFreshEntity(h);
                }
                level.sendParticles(ParticleTypes.POOF, at.x, at.y + 0.2, at.z, 12, 0.2, 0.2, 0.2, 0.05);
            }
            case EMBER -> tell(owner, Bursts.ember(level, at, kind().radius, damage, this, owner));
            default -> {
                tell(owner, Bursts.burst(level, at, kind().radius, damage, this, owner));
                Din.emit(level, BlockPos.containing(at), 1.2);
            }
        }
        discard();
    }

    private static void tell(@Nullable Entity owner, GunPlay.Result r) {
        if (r.hits() > 0 && owner instanceof ServerPlayer p) GearNet.hit(p, r.hits(), r.kills());
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide()) {
            level().addParticle(switch (kind()) {
                case SLOW -> ParticleTypes.ITEM_SLIME;
                case EMBER -> ParticleTypes.FLAME;
                default -> ParticleTypes.SMOKE;
            }, getX(), getY() + 0.1, getZ(), 0, 0.01, 0);
        } else if (tickCount > 300) {
            discard();
        }
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("kind", kind().name().toLowerCase(Locale.ROOT));
        tag.putDouble("damage", damage);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        for (Kind k : Kind.values()) if (k.name().equalsIgnoreCase(tag.getString("kind"))) entityData.set(KIND, k.ordinal());
        damage = tag.getDouble("damage");
    }

    @Nullable
    @Override
    public ItemStack getPickResult() {
        return look();
    }
}
