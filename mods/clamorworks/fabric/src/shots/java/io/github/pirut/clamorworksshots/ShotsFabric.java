package io.github.pirut.clamorworksshots;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

/** Runs {@link Shots} on Fabric. CI only: see ../shots. */
public final class ShotsFabric implements ClientModInitializer {
    private static Shots shots;

    @Override
    public void onInitializeClient() {
        shots = Shots.start();
        if (shots == null) return;
        ClientTickEvents.START_CLIENT_TICK.register(mc -> shots.before());
        ClientTickEvents.END_CLIENT_TICK.register(mc -> shots.after());
    }

    /** Fabric has no event for this: see the mixin. */
    public static void frame() {
        if (shots != null) shots.frame();
    }
}
