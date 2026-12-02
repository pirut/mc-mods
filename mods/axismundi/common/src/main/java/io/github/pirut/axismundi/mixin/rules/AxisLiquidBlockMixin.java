package io.github.pirut.axismundi.mixin.rules;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.pirut.axismundi.AxisRules;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.LavaFluid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Sets the fluid Y while a placed or disturbed lava block schedules its first tick. */
@Mixin(LiquidBlock.class)
abstract class AxisLiquidBlockMixin {
    @WrapOperation(method = {"onPlace", "updateShape", "neighborChanged"}, require = 3,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/material/FlowingFluid;getTickDelay(Lnet/minecraft/world/level/LevelReader;)I"))
    private int axismundi$tickDelayAtY(FlowingFluid fluid, LevelReader level, Operation<Integer> original,
            @Local(argsOnly = true, ordinal = 0) BlockPos pos) {
        if (!(fluid instanceof LavaFluid) || !AxisRules.applies(level)) return original.call(fluid, level);
        return AxisRules.withFluidY(pos.getY(), () -> original.call(fluid, level));
    }
}
