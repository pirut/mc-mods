package io.github.pirut.compat.mixin;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fixes the ReportedException when saving the mod's custom arrows.
 * Deliberately global (every dimension, not only Earth): it is a crash fix that only changes a path that used to crash.
 */
@Mixin(AbstractArrow.class)
public abstract class CreateMiscThingsArrowSaveMixin {
    @Shadow
    private ItemStack pickupItemStack;

    @Unique
    private boolean pirutcompat$swappedEmptyPickup;

    @Inject(method = "addAdditionalSaveData(Lnet/minecraft/nbt/CompoundTag;)V", at = @At("HEAD"))
    private void pirutcompat$guardEmptyPickupHead(CompoundTag compound, CallbackInfo ci) {
        this.pirutcompat$swappedEmptyPickup = false;
        if (this.pickupItemStack != null && this.pickupItemStack.isEmpty()
            && this.getClass().getName().startsWith("net.mcreator.createatam.entity.")) {
            this.pickupItemStack = new ItemStack(Items.ARROW);
            this.pirutcompat$swappedEmptyPickup = true;
        }
    }

    @Inject(method = "addAdditionalSaveData(Lnet/minecraft/nbt/CompoundTag;)V", at = @At("RETURN"))
    private void pirutcompat$guardEmptyPickupReturn(CompoundTag compound, CallbackInfo ci) {
        if (this.pirutcompat$swappedEmptyPickup) {
            compound.remove("item");
            this.pickupItemStack = ItemStack.EMPTY;
            this.pirutcompat$swappedEmptyPickup = false;
        }
    }
}
