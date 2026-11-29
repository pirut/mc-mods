package io.github.pirut.axismundi.mixin.rules;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.pirut.axismundi.AxisRules;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.material.LavaFluid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Lava flows fast and far in the Nether band: tick delay 10, drop-off 1, slope search 4, as in vanilla's
 * ultrawarm Nether. These methods take no position, so the band comes from the fluid Y set around the tick
 * ({@link AxisFluidTickMixin}, {@link AxisLiquidBlockMixin}); without one the lava keeps Overworld behaviour.
 */
@Mixin(LavaFluid.class)
abstract class AxisLavaMixin {
    @WrapOperation(method = {"getSlopeFindDistance", "getDropOff", "getTickDelay"}, require = 3,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/dimension/DimensionType;ultraWarm()Z"))
    private boolean axismundi$bandUltrawarm(DimensionType type, Operation<Boolean> original,
            @Local(argsOnly = true) LevelReader level) {
        return AxisRules.applies(level) ? AxisRules.FluidContext.ultrawarm() : original.call(type);
    }
}
