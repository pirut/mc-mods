package io.github.pirut.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pirut.compat.EarthCompat;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Expands Artifacts Chorus Totem (DeathProtectionTeleport) Y clamp from carrier bounds
 * to Earth Platform's full cubic height range on earthplatform:cubic. Leaves all other
 * dimensions untouched.
 */
@Pseudo
@Mixin(targets = "artifacts.component.ability.DeathProtectionTeleport", remap = false)
public abstract class ArtifactsChorusTotemMixin {
    @WrapOperation(
        method = "teleport(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/server/level/ServerLevel;)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getMinBuildHeight()I"),
        require = 0
    )
    private static int pirutcompat$earthMinBuildHeight(ServerLevel level, Operation<Integer> original) {
        return EarthCompat.isEarth(level) ? EarthCompat.minY(level) : original.call(level);
    }

    @WrapOperation(
        method = "teleport(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/server/level/ServerLevel;)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getLogicalHeight()I"),
        require = 0
    )
    private static int pirutcompat$earthLogicalHeight(ServerLevel level, Operation<Integer> original) {
        return EarthCompat.isEarth(level) ? EarthCompat.height(level) : original.call(level);
    }
}
