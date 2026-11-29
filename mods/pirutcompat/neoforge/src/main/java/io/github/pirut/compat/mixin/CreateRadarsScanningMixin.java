package io.github.pirut.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pirut.compat.EarthCompat;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "com.happysg.radar.block.radar.behavior.RadarScanningBlockBehavior", remap = false)
public abstract class CreateRadarsScanningMixin {
    @WrapOperation(
        method = "getRadarAABB(D)Lnet/minecraft/world/phys/AABB;",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getMinBuildHeight()I"),
        require = 0
    )
    private int pirutcompat$minBuildHeight(Level level, Operation<Integer> original) {
        return EarthCompat.isEarth(level) ? EarthCompat.minY(level) : original.call(level);
    }

    @WrapOperation(
        method = "getRadarAABB(D)Lnet/minecraft/world/phys/AABB;",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getMaxBuildHeight()I"),
        require = 0
    )
    private int pirutcompat$maxBuildHeight(Level level, Operation<Integer> original) {
        return EarthCompat.isEarth(level) ? EarthCompat.maxY(level) : original.call(level);
    }
}
