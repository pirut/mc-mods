package io.github.pirut.clamorworks.rail;

import io.github.pirut.clamorworks.gear.LongGunCore;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** A gun car as one sees it. The gun that does the work is the server's {@link CarGun}; the one in here only turns and kicks for the client. */
public final class GunCarEntity extends CarEntity {
    /** An entity event. */
    static final byte FIRED = 61;
    private static final EntityDataAccessor<CompoundTag> GUN = SynchedEntityData.defineId(GunCarEntity.class, EntityDataSerializers.COMPOUND_TAG);

    /** Client: how the gun stands. */
    public final LongGunCore gun = new LongGunCore(new Shown());
    @Nullable
    private Component status;

    public GunCarEntity(EntityType<? extends GunCarEntity> type, Level level) {
        super(type, level);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(GUN, new CompoundTag());
    }

    /** Server: what the clients are to show. */
    void show(CompoundTag tag) {
        entityData.set(GUN, tag);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (!GUN.equals(key) || !level().isClientSide) return;
        CompoundTag tag = entityData.get(GUN);
        if (!tag.contains("yaw")) return;
        gun.readShown(tag);
        status = Component.Serializer.fromJson(tag.getString("status"), RegistryAccess.EMPTY);
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) gun.show();
    }

    @Override
    public void handleEntityEvent(byte id) {
        if (id == FIRED) gun.recoil();
        else super.handleEntityEvent(id);
    }

    /** Shells go in by hand; an open hand changes what it fires at. */
    @Override
    protected InteractionResult use(Player player, ItemStack held) {
        if (level().isClientSide) return InteractionResult.SUCCESS;
        CarBox box = box();
        if (box == null || box.gun == null || !RailWorld.may(player, blockPosition())) return InteractionResult.PASS;
        if (LongGunCore.takes(held)) {
            int took = held.getCount() - box.gun.core.insert(held, false).getCount();
            if (took > 0) {
                held.consume(took, player);
                level().playSound(null, getX(), getY(), getZ(), SoundEvents.METAL_PLACE, SoundSource.NEUTRAL, 0.9f, 0.7f);
            }
        } else {
            box.gun.core.nextMode();
        }
        player.displayClientMessage(box.gun.status(), true);
        return InteractionResult.CONSUME;
    }

    @Nullable
    @Override
    public Component lookNow() {
        return status;
    }

    /** With the barrel. */
    @Override
    public AABB getBoundingBoxForCulling() {
        return getBoundingBox().inflate(1.5, 2, 1.5);
    }

    /** Nothing to stand on is needed to show a gun. */
    private final class Shown implements LongGunCore.Mount {
        @Override
        public Vec3 pivot() {
            return position().add(0, CarGun.PIVOT, 0);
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
        public void fired() {}
    }
}
