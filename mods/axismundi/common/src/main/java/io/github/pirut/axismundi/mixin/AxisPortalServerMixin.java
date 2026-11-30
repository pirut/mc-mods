package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.axismundi.portal.AxisBandTracker;
import io.github.pirut.axismundi.portal.AxisEndPortals;
import io.github.pirut.axismundi.portal.AxisTrips;
import java.util.function.BooleanSupplier;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Ticks portal trips waiting on cubes and band-crossing criteria, and lets go of both when the server stops. */
@Mixin(MinecraftServer.class)
abstract class AxisPortalServerMixin {
    @Inject(method = "tickServer", at = @At("TAIL"))
    private void axismundi$tickTrips(BooleanSupplier hasTimeLeft, CallbackInfo ci) {
        MinecraftServer server = (MinecraftServer) (Object) this;
        if (!AxisWorlds.isAxis(server)) return;
        AxisTrips.tick(server);
        AxisEndPortals.tick(server);
        AxisBandTracker.tick(server);
    }

    @Inject(method = "stopServer", at = @At("HEAD"))
    private void axismundi$dropTrips(CallbackInfo ci) {
        MinecraftServer server = (MinecraftServer) (Object) this;
        AxisTrips.clear(server);
        AxisEndPortals.clear(server);
        AxisBandTracker.clear(server);
    }
}
