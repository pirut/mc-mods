package io.github.pirut.axismundi.neoforge;

import io.github.pirut.axismundi.AxisMundi;
import io.github.pirut.axismundi.AxisWorlds;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

@EventBusSubscriber(modid = AxisMundi.MOD_ID)
public final class AxisNeoForgeEvents {
    private AxisNeoForgeEvents() {}

    @SubscribeEvent
    public static void aboutToStart(ServerAboutToStartEvent event) {
        AxisWorlds.prepareSpawnRules(event.getServer());
    }

    @SubscribeEvent
    public static void stopping(ServerStoppingEvent event) {
        AxisWorlds.onServerStopping(event.getServer());
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        AxisWorlds.onServerStopped(event.getServer());
    }
}
