package io.github.pirut.clamorworks.rail;

import io.github.pirut.clamorworks.gear.WagonGun;
import io.github.pirut.clamorworks.world.Sounds;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** A gun wagon as one sees it. The gun that shoots is in the server's {@link CarTurret}; the one in here only turns and kicks for the client. */
public final class WagonEntity extends BoxCarEntity implements WagonGun.Seat {
    private static final EntityDataAccessor<CompoundTag> GUN = SynchedEntityData.defineId(WagonEntity.class, EntityDataSerializers.COMPOUND_TAG);
    /** The last volley: its number, and four times the distance it goes in the lowest byte. */
    private static final EntityDataAccessor<Integer> VOLLEY = SynchedEntityData.defineId(WagonEntity.class, EntityDataSerializers.INT);

    /** Client: how the gun stands. */
    public final WagonGun gun = new WagonGun(new Shown());

    public WagonEntity(EntityType<? extends WagonEntity> type, Level level) {
        super(type, level);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(GUN, new CompoundTag());
        builder.define(VOLLEY, 0);
    }

    /** Server: what the clients are to show. */
    void show(CompoundTag tag) {
        entityData.set(GUN, tag);
    }

    void fired(int number, int far) {
        entityData.set(VOLLEY, number << 8 | Math.max(0, Math.min(255, far)));
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (!level().isClientSide) return;
        if (GUN.equals(key) && !entityData.get(GUN).isEmpty()) gun.readShown(entityData.get(GUN));
        // What was fired before it came into view is no news
        if (VOLLEY.equals(key) && tickCount > 1) gun.recoil(entityData.get(VOLLEY) & 255);
    }

    @Nullable
    @Override
    public WagonGun wagonGun() {
        if (level().isClientSide) return gun;
        CarBox box = box();
        return box == null || box.turret == null ? null : box.turret.gun;
    }

    @Override
    protected float gunYaw(float partial) {
        WagonGun g = wagonGun();
        return g == null ? super.gunYaw(partial) : g.yaw(partial);
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) gun.show();
    }

    /** Clips go in by hand; an open hand gets on. */
    @Override
    protected InteractionResult use(Player player, ItemStack held) {
        if (level().isClientSide) return InteractionResult.SUCCESS;
        CarBox box = box();
        if (box == null || box.turret == null) return InteractionResult.PASS;
        if (WagonGun.takes(held)) {
            if (!RailWorld.may(player, blockPosition())) return InteractionResult.FAIL;
            int took = held.getCount() - box.port().insert(held.copy(), 0, 0, false).getCount();
            if (took > 0) {
                held.consume(took, player);
                Sounds.TURRET_LOAD.from(this);
            }
            player.displayClientMessage(box.turret.gun.status(), true);
            return InteractionResult.CONSUME;
        }
        boolean on = getPassengers().isEmpty() && player.startRiding(this);
        player.displayClientMessage(on ? WagonGun.greeting(player) : box.turret.gun.status(), true);
        return InteractionResult.CONSUME;
    }

    @Nullable
    @Override
    protected Component doing() {
        return gun.status();
    }

    /** With the bow turned across. */
    @Override
    public AABB getBoundingBoxForCulling() {
        return getBoundingBox().inflate(1, 1.5, 1);
    }

    /** What the gun that is shown stands on. */
    private final class Shown implements WagonGun.Mount {
        @Override
        public Vec3 pivot() {
            return position().add(0, CarTurret.PIVOT, 0);
        }

        @Override
        public Vec3 speed() {
            return new Vec3(getX() - xo, getY() - yo, getZ() - zo);
        }

        @Override
        public float heading() {
            return 180 - getYRot();
        }

        @Override
        public BlockPos home() {
            return blockPosition();
        }

        @Override
        public Component name() {
            return getDisplayName();
        }

        @Override
        public void changed() {}

        @Override
        public void stale() {}

        @Override
        public void fired(int distanceTimes4) {}
    }
}
