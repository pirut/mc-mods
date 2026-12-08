package io.github.pirut.microcosm.mixin;

import io.github.pirut.microcosm.Sized;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The experience a small creature leaves is as small as it was: specks that scatter a small block or two and drift to a
 * small player at a small pace, not glowing balls the size of a house that fling themselves across the meadow.
 */
@Mixin(ExperienceOrb.class)
abstract class ExperienceOrbScaleMixin implements Sized {
    @Unique private static final EntityDataAccessor<Float> microcosm$SIZE = SynchedEntityData.defineId(ExperienceOrb.class, EntityDataSerializers.FLOAT);

    @Inject(method = "defineSynchedData", at = @At("TAIL"))
    private void microcosm$defineSize(SynchedEntityData.Builder builder, CallbackInfo info) {
        builder.define(microcosm$SIZE, 1.0F);
    }

    @Override
    public float microcosm$size() {
        return ((ExperienceOrb) (Object) this).getEntityData().get(microcosm$SIZE);
    }

    @Override
    public void microcosm$size(float size) {
        ExperienceOrb self = (ExperienceOrb) (Object) this;
        self.getEntityData().set(microcosm$SIZE, size);
        self.refreshDimensions();
    }

    @Inject(method = "<init>(Lnet/minecraft/world/level/Level;DDDI)V", at = @At("RETURN"))
    private void microcosm$fromSomethingSmall(Level level, double x, double y, double z, int value, CallbackInfo info) {
        float size = io.github.pirut.microcosm.SmallShots.leaving;
        if (size >= 0.999F || level.isClientSide) return;
        ExperienceOrb self = (ExperienceOrb) (Object) this;
        microcosm$size(size);
        self.setDeltaMovement(self.getDeltaMovement().scale(size));
    }

    /** The pull towards a player, each tick, is as small as the orb. */
    @ModifyArg(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/phys/Vec3;scale(D)Lnet/minecraft/world/phys/Vec3;"))
    private double microcosm$smallPull(double by) {
        float size = microcosm$size();
        return size < 0.999F ? by * size : by;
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
