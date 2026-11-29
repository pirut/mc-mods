package io.github.pirut.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pirut.compat.EarthCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec2;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A Blink cast with a warp scroll into Earth fizzles while the destination's cubes are not loaded yet, asking Earth
 * Platform's workers for them; the next cast lands once they are. It has its own wait, separate from any portal hold.
 */
@Pseudo
@Mixin(targets = "com.hollingsworth.arsnouveau.common.spell.effect.EffectBlink", remap = false)
public abstract class ArsNouveauBlinkMixin {
    @WrapOperation(
        method = "warpEntity",
        at = @At(value = "INVOKE", target = "Lcom/hollingsworth/arsnouveau/common/block/tile/PortalTile;teleportEntityTo(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/Vec2;)Lnet/minecraft/world/entity/Entity;"),
        require = 0
    )
    private static Entity pirutcompat$awaitEarthDestination(
        Entity entity, Level targetWorld, BlockPos warpPos, Vec2 rotationVec, Operation<Entity> original
    ) {
        if (EarthCompat.holdWarp(entity, targetWorld, warpPos, EarthCompat.WarpKind.BLINK, "Blink")) {
            return null;
        }
        return original.call(entity, targetWorld, warpPos, rotationVec);
    }
}
