package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisRespawn;
import io.github.pirut.chunks3.CubicEvents;
import io.github.pirut.chunks3.ServerCubeWorld;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Cancels Axis Mundi hold/arrival handoffs in Chunks3's unchanged {@link CubicEvents} queue if the
 * player died, was removed, changed level, was teleported, or had their arrival replaced before it fires (Y3/F2/F3).
 */
@Mixin(value = CubicEvents.class, remap = false)
abstract class AxisCubicEventsMixin {
    @Shadow(remap = false) @Final private static List<?> ARRIVALS;

    @Inject(method = "arriveWhenReady", at = @At("HEAD"), remap = false)
    private static void axismundi$onArriveWhenReady(
            CommandSourceStack source, ServerPlayer player, int x, int z, @Nullable int[] view, CallbackInfo ci) {
        AxisRespawn.onArrivalReplacing(player, source);
    }

    @Inject(method = "arrive", at = @At("HEAD"), remap = false)
    private static void axismundi$pruneCancelledRespawnHandoffs(
            ServerLevel level, ServerCubeWorld cubes, CallbackInfo ci) {
        AxisRespawn.beginCubicArrive(level);
        AxisRespawn.pruneCancelledHandoffs(level, ARRIVALS);
    }

    @Inject(method = "arrive", at = @At("RETURN"), remap = false)
    private static void axismundi$endCubicArrive(
            ServerLevel level, ServerCubeWorld cubes, CallbackInfo ci) {
        AxisRespawn.endCubicArrive(level, ARRIVALS);
    }
}
