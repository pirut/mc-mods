package io.github.pirut.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pirut.compat.EarthCompat;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Expands AbstractPathJob.prepareStart's min-build-height floor check on earthplatform:cubic
 * so pathfinding starts below Y -64 work cleanly.
 */
@Pseudo
@Mixin(targets = "com.hollingsworth.arsnouveau.common.entity.pathfinding.pathjobs.AbstractPathJob", remap = false)
public abstract class ArsNouveauPathJobMixin {
    @WrapOperation(
        method = "prepareStart(Lnet/minecraft/world/entity/LivingEntity;)Lnet/minecraft/core/BlockPos;",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getMinBuildHeight()I"),
        require = 0
    )
    private static int pirutcompat$earthMinBuildHeight(Level level, Operation<Integer> original) {
        return EarthCompat.isEarth(level) ? EarthCompat.minY(level) : original.call(level);
    }
}
