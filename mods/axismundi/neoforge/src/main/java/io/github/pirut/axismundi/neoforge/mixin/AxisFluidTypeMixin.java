package io.github.pirut.axismundi.neoforge.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.pirut.axismundi.AxisRules;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import net.neoforged.neoforge.fluids.FluidType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * NeoForge's own vaporize check (buckets, tanks and other mods' fluid placement) follows the Nether band too,
 * matching the vanilla bucket rule in {@code AxisWaterEvaporationMixin}.
 */
@Mixin(value = FluidType.class, remap = false)
abstract class AxisFluidTypeMixin {
    @WrapOperation(method = "isVaporizedOnPlacement",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/dimension/DimensionType;ultraWarm()Z"))
    private boolean axismundi$vaporizeInNetherBand(DimensionType type, Operation<Boolean> original,
            @Local(argsOnly = true) Level level, @Local(argsOnly = true) BlockPos pos) {
        return AxisRules.applies(level) ? AxisRules.ultrawarm(pos.getY()) : original.call(type);
    }
}
