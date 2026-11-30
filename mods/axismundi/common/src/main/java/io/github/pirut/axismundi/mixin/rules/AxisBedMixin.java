package io.github.pirut.axismundi.mixin.rules;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisRules;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Beds explode when used in the Nether or End band (see {@link AxisBands#bedsWork}). */
@Mixin(BedBlock.class)
abstract class AxisBedMixin {
    @WrapOperation(method = "useWithoutItem",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/BedBlock;canSetSpawn(Lnet/minecraft/world/level/Level;)Z"))
    private boolean axismundi$bedsByBand(Level level, Operation<Boolean> original, @Local(argsOnly = true) BlockPos pos) {
        return AxisRules.applies(level) ? AxisBands.bedsWork(pos.getY()) : original.call(level);
    }
}
