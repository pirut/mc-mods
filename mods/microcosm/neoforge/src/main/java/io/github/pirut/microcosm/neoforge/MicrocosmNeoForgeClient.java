package io.github.pirut.microcosm.neoforge;

import io.github.pirut.microcosm.client.TripGlow;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.common.NeoForge;

/** The client's side of Microcosm on NeoForge. Only ever loaded on a client. */
final class MicrocosmNeoForgeClient {
    private MicrocosmNeoForgeClient() {}

    static void init() {
        NeoForge.EVENT_BUS.addListener(RenderGuiEvent.Post.class, event -> TripGlow.render(event.getGuiGraphics()));
    }
}
