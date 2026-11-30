package io.github.pirut.axismundi.mixin.rules;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pirut.axismundi.AxisRules;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.hoglin.Hoglin;
import net.minecraft.world.level.dimension.DimensionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Hoglins zombify outside the Nether band. */
@Mixin(Hoglin.class)
abstract class AxisHoglinMixin {
    @WrapOperation(method = "isConverting",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/dimension/DimensionType;piglinSafe()Z"))
    private boolean axismundi$piglinSafeByBand(DimensionType type, Operation<Boolean> original) {
        Entity self = (Entity) (Object) this;
        return AxisRules.applies(self.level()) ? AxisRules.piglinSafe(self.getBlockY()) : original.call(type);
    }
}
