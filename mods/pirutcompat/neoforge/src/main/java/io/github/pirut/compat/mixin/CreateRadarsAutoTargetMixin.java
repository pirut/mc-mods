package io.github.pirut.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pirut.compat.EarthCompat;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "com.happysg.radar.block.behavior.networks.config.AutoTargetingHelper", remap = false)
public abstract class CreateRadarsAutoTargetMixin {
    @WrapOperation(
        method = "exceedsUnderwaterDepthLimit",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getMaxBuildHeight()I"),
        require = 0
    )
    private static int pirutcompat$maxBuildHeight(ServerLevel level, Operation<Integer> original) {
        return EarthCompat.isEarth(level) ? EarthCompat.maxY(level) : original.call(level);
    }
}
