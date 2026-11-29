package io.github.pirut.axismundi.mixin.rules;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.pirut.axismundi.AxisRules;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.IceBlock;
import net.minecraft.world.level.dimension.DimensionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Broken or melting ice leaves no water in the Nether band. */
@Mixin(IceBlock.class)
abstract class AxisIceMixin {
    @WrapOperation(method = {"playerDestroy", "melt"}, require = 2,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/dimension/DimensionType;ultraWarm()Z"))
    private boolean axismundi$noWaterInNetherBand(DimensionType type, Operation<Boolean> original,
            @Local(argsOnly = true) Level level, @Local(argsOnly = true) BlockPos pos) {
        return AxisRules.applies(level) ? AxisRules.ultrawarm(pos.getY()) : original.call(type);
    }
}
