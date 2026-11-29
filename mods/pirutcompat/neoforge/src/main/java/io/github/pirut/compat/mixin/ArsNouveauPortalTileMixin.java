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
 * Holds a physical Ars Nouveau warp portal step into Earth (the portal tile's own tick and warp calls, not the shared
 * static teleportEntityTo helper, which Blink also uses) until the cubes round the destination are loaded, asking
 * Earth Platform's workers for them instead of loading them on the server thread. The entity stays put and the portal
 * tries again next tick; after {@link EarthCompat#LANDING_TIMEOUT_SECONDS} the player is told it failed, once, and the
 * portal then does nothing for that entity until it leaves and enters again. Non-Earth targets are untouched.
 */
@Pseudo
@Mixin(targets = "com.hollingsworth.arsnouveau.common.block.tile.PortalTile", remap = false)
public abstract class ArsNouveauPortalTileMixin {
    @WrapOperation(
        method = {"tick()V", "warp(Lnet/minecraft/world/entity/Entity;)V"},
        at = @At(value = "INVOKE", target = "Lcom/hollingsworth/arsnouveau/common/block/tile/PortalTile;teleportEntityTo(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/Vec2;)Lnet/minecraft/world/entity/Entity;"),
        require = 0
    )
    private Entity pirutcompat$awaitEarthDestination(
        Entity entity, Level targetWorld, BlockPos warpPos, Vec2 rotationVec, Operation<Entity> original
    ) {
        if (EarthCompat.holdWarp(entity, targetWorld, warpPos, EarthCompat.WarpKind.PORTAL, "Warp")) {
            return null;
        }
        return original.call(entity, targetWorld, warpPos, rotationVec);
    }
}
