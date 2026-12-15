package io.github.pirut.microcosm.neoforge;

import io.github.pirut.microcosm.Discovery;
import io.github.pirut.microcosm.FieldJournal;
import io.github.pirut.microcosm.Giants;
import io.github.pirut.microcosm.net.GiantsPayload;
import io.github.pirut.microcosm.net.JournalPayload;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import io.github.pirut.microcosm.Microcosm;
import io.github.pirut.microcosm.ShrinkRayItem;
import io.github.pirut.microcosm.Shrinking;
import io.github.pirut.microcosm.TinyWorld;
import io.github.pirut.microcosm.net.TinyBuildPayload;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(Microcosm.MOD_ID)
public final class MicrocosmNeoForge {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Microcosm.MOD_ID);
    public static final DeferredItem<ShrinkRayItem> SHRINK_RAY = ITEMS.registerItem("shrink_ray", ShrinkRayItem::new);

    public MicrocosmNeoForge(IEventBus modBus) {
        ITEMS.register(modBus);
        modBus.addListener(BuildCreativeModeTabContentsEvent.class, event -> {
            if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
                event.accept(SHRINK_RAY.get());
            }
        });
        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, event -> Shrinking.tick(event.getServer()));
        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, event -> Discovery.tick(event.getServer()));
        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, event -> io.github.pirut.microcosm.ZoneLight.tick(event.getServer()));
        io.github.pirut.microcosm.ZoneLight.sender = (player, payload) -> {
            if (player.connection.hasChannel(io.github.pirut.microcosm.net.ZoneLightPayload.TYPE)) PacketDistributor.sendToPlayer(player, payload);
        };
        // Optional: a player without the mod could not use the ray anyway.
        modBus.addListener(RegisterPayloadHandlersEvent.class, event -> event.registrar("1").optional()
                .playToClient(JournalPayload.TYPE, JournalPayload.CODEC, (payload, context) -> context.enqueueWork(() -> ClientHooks.journal(payload)))
                .playToClient(GiantsPayload.TYPE, GiantsPayload.CODEC, (payload, context) -> context.enqueueWork(() -> ClientHooks.giants(payload)))
                .playToServer(io.github.pirut.microcosm.net.TinyEditPayload.TYPE, io.github.pirut.microcosm.net.TinyEditPayload.CODEC, (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof net.minecraft.server.level.ServerPlayer player) io.github.pirut.microcosm.InPlace.edit(player, payload);
                }))
                .playToClient(TinyBuildPayload.TYPE, TinyBuildPayload.CODEC, (payload, context) -> context.enqueueWork(() -> ClientHooks.tinyBuild(payload)))
                .playToClient(io.github.pirut.microcosm.net.SeedPayload.TYPE, io.github.pirut.microcosm.net.SeedPayload.CODEC,
                        (payload, context) -> context.enqueueWork(() -> ClientHooks.seed(payload)))
                .playToClient(io.github.pirut.microcosm.net.ZoneLightPayload.TYPE, io.github.pirut.microcosm.net.ZoneLightPayload.CODEC,
                        (payload, context) -> context.enqueueWork(() -> ClientHooks.zoneLight(payload))));
        FieldJournal.sender = (player, payload) -> {
            if (player.connection.hasChannel(JournalPayload.TYPE)) PacketDistributor.sendToPlayer(player, payload);
        };
        TinyWorld.seedSender = (player, payload) -> {
            if (!player.connection.hasChannel(io.github.pirut.microcosm.net.SeedPayload.TYPE)) return false;
            PacketDistributor.sendToPlayer(player, payload);
            return true;
        };
        TinyWorld.sender = (player, payload) -> {
            if (player.connection.hasChannel(TinyBuildPayload.TYPE)) PacketDistributor.sendToPlayer(player, payload);
        };
        Giants.sender = (player, payload) -> {
            if (player.connection.hasChannel(GiantsPayload.TYPE)) PacketDistributor.sendToPlayer(player, payload);
        };
        if (FMLEnvironment.dist == Dist.CLIENT) MicrocosmNeoForgeClient.init();
        Microcosm.init("neoforge");
    }
}
