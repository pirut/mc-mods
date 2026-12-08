package io.github.pirut.microcosm.mixin;

import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.Sized;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A thrown thing starts a tenth of a block under the thrower's eye: for a small thrower that is thirteen of their own
 * blocks down, inside the ground they stand on. It starts just under a small thrower's eye, and is as small as they are.
 */
@Mixin(ThrowableProjectile.class)
abstract class ThrownScaleMixin {
    @Inject(method = "<init>(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/level/Level;)V", at = @At("RETURN"))
    private void microcosm$fromTheSmallHand(EntityType<?> type, LivingEntity shooter, Level level, CallbackInfo info) {
        float scale = shooter.getScale();
        if (scale < 0.999F) ((ThrowableProjectile) (Object) this).setPos(shooter.getX(), shooter.getEyeY() - 0.1 * scale, shooter.getZ());
        if (scale <= InPlace.WALKS && io.github.pirut.microcosm.Extras.SMALL_ITEMS.on()) ((Sized) this).microcosm$size(scale);
    }
}
