package io.github.pirut.microcosm.mixin;

import io.github.pirut.microcosm.InPlace;
import java.util.List;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Climbing out of the water. A swimmer who bumps into a bank hops up it if there is room a little over half a block
 * up: the game looks for that room in full-size blocks, where their motion (kept in their own size) would take them
 * blocks away, and never sees the small bank at all. A small swimmer hops up a small bank with room over it.
 */
@Mixin(LivingEntity.class)
abstract class LivingSwimMixin {
    @Redirect(method = "travel", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;isFree(DDD)Z"))
    private boolean microcosm$roomOnTheBank(LivingEntity self, double x, double y, double z) {
        float size = self.getScale();
        if (size > InPlace.WALKS) return self.isFree(x, y, z);
        AABB there = self.getBoundingBox().move(x * size, y * size, z * size);
        if (!self.level().noCollision(self, there) || self.level().containsAnyLiquid(there)) return false;
        return InPlace.shapes(self, there, List.of()).isEmpty();
    }
}
