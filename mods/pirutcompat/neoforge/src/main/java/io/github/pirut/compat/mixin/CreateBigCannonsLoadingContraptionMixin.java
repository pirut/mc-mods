package io.github.pirut.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pirut.compat.EarthCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "rbasamoyai.createbigcannons.cannon_loading.CannonLoadingContraption", remap = false)
public abstract class CreateBigCannonsLoadingContraptionMixin {
    @WrapOperation(
        method = {"moveBlock", "addToInitialFrontier"},
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;isOutsideBuildHeight(Lnet/minecraft/core/BlockPos;)Z"),
        require = 0
    )
    private boolean pirutcompat$isOutsideBuildHeight(Level level, BlockPos pos, Operation<Boolean> original) {
        return EarthCompat.isEarth(level) ? EarthCompat.isOutsideBuildHeight(level, pos) : original.call(level, pos);
    }
}
