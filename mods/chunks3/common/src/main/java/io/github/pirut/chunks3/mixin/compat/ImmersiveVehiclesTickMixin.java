package io.github.pirut.chunks3.mixin.compat;

import io.github.pirut.chunks3.compat.ImmersiveVehiclesCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Immersive Vehicles moves its cars from the level tick, apart from the Minecraft entity that stands for each one,
 * so the hold for entities in unloaded cubes ({@code CubicEntityHoldMixin}) never reached them. With a player
 * underground the ground a car stood on unloaded, the car fell through it, and its entity later followed it down.
 * A car nobody rides now waits for its cubes too; see {@link ImmersiveVehiclesCompat#holds}.
 */
@Pseudo
@Mixin(targets = "minecrafttransportsimulator.baseclasses.EntityManager", remap = false)
abstract class ImmersiveVehiclesTickMixin {
    @Inject(method = "doTick", at = @At("HEAD"), cancellable = true, require = 0)
    private static void chunks3$holdVehicle(@Coerce Object entity, CallbackInfo info) {
        if (ImmersiveVehiclesCompat.holds(entity)) info.cancel();
    }
}
