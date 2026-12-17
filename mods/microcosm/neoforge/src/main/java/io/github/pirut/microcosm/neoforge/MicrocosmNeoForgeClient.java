package io.github.pirut.microcosm.neoforge;

import io.github.pirut.microcosm.client.GiantsClient;
import io.github.pirut.microcosm.client.SailModels;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;

/** The client's side of Microcosm on NeoForge. Only ever loaded on a client. */
final class MicrocosmNeoForgeClient {
    private MicrocosmNeoForgeClient() {}

    static void init(IEventBus modBus) {
        modBus.addListener(FMLClientSetupEvent.class, event -> event.enqueueWork(() -> {
            ItemBlockRenderTypes.setRenderLayer(MicrocosmNeoForge.DEWBELL.get(), RenderType.cutout());
            ItemBlockRenderTypes.setRenderLayer(MicrocosmNeoForge.SUNBELL.get(), RenderType.cutout());
            ItemBlockRenderTypes.setRenderLayer(MicrocosmNeoForge.DEWBELL_STALK.get(), RenderType.cutout());
            ItemBlockRenderTypes.setRenderLayer(MicrocosmNeoForge.SUNBELL_STALK.get(), RenderType.cutout());
            ItemBlockRenderTypes.setRenderLayer(MicrocosmNeoForge.FIELD_LANTERN.get(), RenderType.cutout());
            SailModels.register(MicrocosmNeoForge.PETAL_SAIL.get());
            SailModels.register(MicrocosmNeoForge.SUN_SAIL.get());
        }));
        io.github.pirut.microcosm.client.TinyReach.sender = payload -> net.neoforged.neoforge.network.PacketDistributor.sendToServer(payload);
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, event -> {
            GiantsClient.tick();
            io.github.pirut.microcosm.client.TinyLens.tick();
        });
        NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent.class, event -> {
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
                GiantsClient.render(event.getModelViewMatrix(), event.getCamera(), event.getPartialTick().getGameTimeDeltaPartialTick(false));
            }
        });
    }
}
