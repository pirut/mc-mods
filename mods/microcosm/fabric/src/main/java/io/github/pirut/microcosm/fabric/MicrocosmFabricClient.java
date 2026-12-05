package io.github.pirut.microcosm.fabric;

import io.github.pirut.microcosm.client.TripGlow;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;

/** The client's side of Microcosm on Fabric. */
public final class MicrocosmFabricClient implements ClientModInitializer {
    @Override public void onInitializeClient() {
        HudRenderCallback.EVENT.register((graphics, delta) -> TripGlow.render(graphics));
    }
}
