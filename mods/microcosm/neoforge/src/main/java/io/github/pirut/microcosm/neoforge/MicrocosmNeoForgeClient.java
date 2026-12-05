package io.github.pirut.microcosm.neoforge;

import io.github.pirut.microcosm.client.GiantsClient;
import io.github.pirut.microcosm.client.TripGlow;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.common.NeoForge;

/** The client's side of Microcosm on NeoForge. Only ever loaded on a client. */
final class MicrocosmNeoForgeClient {
    private MicrocosmNeoForgeClient() {}

    static void init() {
        NeoForge.EVENT_BUS.addListener(RenderGuiEvent.Post.class, event -> TripGlow.render(event.getGuiGraphics()));
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, event -> GiantsClient.tick());
        NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent.class, event -> {
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
                GiantsClient.render(event.getModelViewMatrix(), event.getCamera(), event.getPartialTick().getGameTimeDeltaPartialTick(false));
            }
        });
    }
}
