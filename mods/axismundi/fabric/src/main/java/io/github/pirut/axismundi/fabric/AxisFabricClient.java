package io.github.pirut.axismundi.fabric;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

public final class AxisFabricClient implements ClientModInitializer {
    private static boolean ready;

    public static boolean ready() { return ready; }

    @Override public void onInitializeClient() {
        ClientPlayConnectionEvents.INIT.register((handler, client) -> ready = false);
        ClientPlayNetworking.registerGlobalReceiver(AxisMundiFabric.SpawnReady.TYPE, (packet, context) -> ready = true);
    }
}
