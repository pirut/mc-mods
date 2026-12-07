package io.github.pirut.microcosm.mixin;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** An arrow or trident starts just under a small archer's eye, not a tenth of a block under it, in the ground. */
@Mixin(AbstractArrow.class)
abstract class ArrowScaleMixin {
    @Inject(method = "<init>(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)V",
            at = @At("RETURN"))
    private void microcosm$fromTheSmallBow(EntityType<?> type, LivingEntity owner, Level level, ItemStack pickup, ItemStack weapon, CallbackInfo info) {
        float scale = owner.getScale();
        if (scale < 0.999F) ((AbstractArrow) (Object) this).setPos(owner.getX(), owner.getEyeY() - 0.1 * scale, owner.getZ());
    }
}
