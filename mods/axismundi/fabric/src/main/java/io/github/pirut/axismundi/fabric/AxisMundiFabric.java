package io.github.pirut.axismundi.fabric;

import io.github.pirut.axismundi.AxisMundi;
import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.axismundi.SpawnReady;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.codec.StreamCodec;

public final class AxisMundiFabric implements ModInitializer {
    @Override
    public void onInitialize() {
        AxisMundi.init("fabric");
        if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("immersive_portals")) ImmersiveShafts.register();
        PayloadTypeRegistry.playS2C().register(SpawnReady.TYPE, StreamCodec.unit(SpawnReady.INSTANCE));
        ServerLifecycleEvents.SERVER_STARTING.register(AxisWorlds::prepareSpawnRules);
        ServerLifecycleEvents.SERVER_STOPPING.register(AxisWorlds::onServerStopping);
        ServerLifecycleEvents.SERVER_STOPPED.register(AxisWorlds::onServerStopped);
    }
}
