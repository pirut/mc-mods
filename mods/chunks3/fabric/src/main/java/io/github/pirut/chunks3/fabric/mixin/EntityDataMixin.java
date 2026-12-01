package io.github.pirut.chunks3.fabric.mixin;

import io.github.pirut.chunks3.fabric.EntityData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
abstract class EntityDataMixin implements EntityData.Owner {
    @Unique private final EntityData chunks3$data = new EntityData();
    @Override public EntityData chunks3$entityData() { return chunks3$data; }

    @Inject(method = "saveWithoutId", at = @At("RETURN"))
    private void chunks3$saveData(CompoundTag root, CallbackInfoReturnable<CompoundTag> ci) { chunks3$data.save(root); }

    @Inject(method = "load", at = @At("TAIL"))
    private void chunks3$loadData(CompoundTag root, CallbackInfo ci) { chunks3$data.load(root); }
}
