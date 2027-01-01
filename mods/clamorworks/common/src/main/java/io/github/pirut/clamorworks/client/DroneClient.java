package io.github.pirut.clamorworks.client;

import io.github.pirut.clamorworks.client.drone.DroneView;

/** Drones, tagged chests and plans: the client side. */
public final class DroneClient {
    public static void init() {
        DroneView.init();
    }

    public static void register(ClientSink sink) {
        DroneView.register(sink);
    }

    public static void tick() {
        DroneView.tick();
    }

    private DroneClient() {}
}
