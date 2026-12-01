package io.github.pirut.axismundi.mixin.rules;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisWorlds;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The void starts below the Nether floor: entities in {@code axismundi:world} under Y -464 take void damage.
 * Chunks3 cancels {@code checkBelowWorld} above its own floor (Y -16448), so this runs before that call.
 */
@Mixin(Entity.class)
abstract class AxisVoidDamageMixin {
    @Shadow protected abstract void onBelowWorld();

    @WrapOperation(method = "baseTick",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;checkBelowWorld()V"))
    private void axismundi$axisVoid(Entity entity, Operation<Void> original) {
        if (AxisWorlds.isAxisWorld(entity.level()) && entity.getY() < AxisBands.VOID_DAMAGE_Y) {
            onBelowWorld();
            return;
        }
        original.call(entity);
    }
}
