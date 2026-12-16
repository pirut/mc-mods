package io.github.pirut.microcosm.mixin;

import io.github.pirut.microcosm.Sized;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * An item a small player throws down is as small as they are: it lies on the small ground at their feet, not as a thing
 * the size of a house sunk into it. Its size goes to every player's game with the rest of what is known of it, and is
 * kept with the world.
 */
@Mixin(ItemEntity.class)
abstract class ItemEntityScaleMixin implements Sized {
    @Unique private static final EntityDataAccessor<Float> microcosm$SIZE = SynchedEntityData.defineId(ItemEntity.class, EntityDataSerializers.FLOAT);

    @Inject(method = "defineSynchedData", at = @At("TAIL"))
    private void microcosm$defineSize(SynchedEntityData.Builder builder, CallbackInfo info) {
        builder.define(microcosm$SIZE, 1.0F);
    }

    @Override
    public float microcosm$size() {
        return ((ItemEntity) (Object) this).getEntityData().get(microcosm$SIZE);
    }

    @Override
    public void microcosm$size(float size) {
        ItemEntity self = (ItemEntity) (Object) this;
        self.getEntityData().set(microcosm$SIZE, size);
        self.refreshDimensions();
    }

    @Inject(method = "onSyncedDataUpdated", at = @At("TAIL"))
    private void microcosm$sizeArrived(EntityDataAccessor<?> key, CallbackInfo info) {
        if (microcosm$SIZE.equals(key)) ((ItemEntity) (Object) this).refreshDimensions();
    }

    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
    private void microcosm$saveSize(CompoundTag tag, CallbackInfo info) {
        float size = microcosm$size();
        if (size < 0.999F) tag.putFloat("microcosm_size", size);
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void microcosm$readSize(CompoundTag tag, CallbackInfo info) {
        if (tag.contains("microcosm_size")) microcosm$size(tag.getFloat("microcosm_size"));
    }
}
