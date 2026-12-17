package io.github.pirut.microcosm.fabric;

import io.github.pirut.microcosm.client.GiantsClient;
import io.github.pirut.microcosm.client.JournalScreen;
import io.github.pirut.microcosm.client.SailModels;
import io.github.pirut.microcosm.client.TinyBuilds;
import io.github.pirut.microcosm.net.GiantsPayload;
import io.github.pirut.microcosm.net.JournalPayload;
import io.github.pirut.microcosm.net.TinyBuildPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.renderer.RenderType;

/** The client's side of Microcosm on Fabric. */
public final class MicrocosmFabricClient implements ClientModInitializer {
    @Override public void onInitializeClient() {
        BlockRenderLayerMap.INSTANCE.putBlocks(RenderType.cutout(),
                MicrocosmFabric.DEWBELL, MicrocosmFabric.SUNBELL, MicrocosmFabric.FIELD_LANTERN,
                MicrocosmFabric.DEWBELL_STALK, MicrocosmFabric.SUNBELL_STALK);
        SailModels.register(MicrocosmFabric.PETAL_SAIL);
        SailModels.register(MicrocosmFabric.SUN_SAIL);
        ClientPlayNetworking.registerGlobalReceiver(JournalPayload.TYPE, (payload, context) -> context.client().execute(() -> JournalScreen.open(payload)));
        ClientPlayNetworking.registerGlobalReceiver(GiantsPayload.TYPE, (payload, context) -> context.client().execute(() -> GiantsClient.handle(payload)));
        ClientPlayNetworking.registerGlobalReceiver(TinyBuildPayload.TYPE, (payload, context) -> context.client().execute(() -> TinyBuilds.handle(payload)));
        ClientPlayNetworking.registerGlobalReceiver(io.github.pirut.microcosm.net.SeedPayload.TYPE,
                (payload, context) -> context.client().execute(() -> io.github.pirut.microcosm.client.MiniWorlds.handle(payload.seed(), payload.extras(), payload.slots(), payload.zone())));
        ClientPlayNetworking.registerGlobalReceiver(io.github.pirut.microcosm.net.ZoneLightPayload.TYPE,
                (payload, context) -> context.client().execute(() -> io.github.pirut.microcosm.client.ZoneLightClient.handle(payload)));
        io.github.pirut.microcosm.client.TinyReach.sender = payload -> {
            if (ClientPlayNetworking.canSend(io.github.pirut.microcosm.net.TinyEditPayload.TYPE)) ClientPlayNetworking.send(payload);
        };
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            GiantsClient.tick();
            io.github.pirut.microcosm.client.TinyLens.tick();
        });
        WorldRenderEvents.AFTER_ENTITIES.register(context -> GiantsClient.render(context.positionMatrix(), context.camera(),
                context.tickCounter().getGameTimeDeltaPartialTick(false)));
    }
}
