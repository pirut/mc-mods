package io.github.pirut.axismundi.fabric;

import io.github.pirut.axismundi.AxisMundi;
import io.github.pirut.axismundi.AxisWorlds;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;

public final class AxisMundiFabric implements ModInitializer {
    @Override
    public void onInitialize() {
        AxisMundi.init("fabric");
        ServerLifecycleEvents.SERVER_STARTING.register(AxisWorlds::prepareSpawnRules);
        ServerLifecycleEvents.SERVER_STOPPING.register(AxisWorlds::onServerStopping);
        ServerLifecycleEvents.SERVER_STOPPED.register(AxisWorlds::onServerStopped);
    }
}
