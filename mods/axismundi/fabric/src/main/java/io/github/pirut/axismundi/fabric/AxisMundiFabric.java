package io.github.pirut.axismundi.fabric;

import io.github.pirut.axismundi.AxisMundi;
import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.axismundi.AxisHold;
import io.github.pirut.axismundi.AxisRespawn;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import io.github.pirut.chunks3.ArrivalWait;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.network.chat.Component;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;

public final class AxisMundiFabric implements ModInitializer {
    record SpawnReady() implements CustomPacketPayload {
        static final SpawnReady INSTANCE = new SpawnReady();
        static final Type<SpawnReady> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("axismundi", "spawn_ready"));
        @Override public Type<SpawnReady> type() { return TYPE; }
    }

    @Override
    public void onInitialize() {
        AxisMundi.init("fabric");
        if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("immersive_portals")) ImmersiveShafts.register();
        PayloadTypeRegistry.playS2C().register(SpawnReady.TYPE, StreamCodec.unit(SpawnReady.INSTANCE));
        Map<ServerGamePacketListenerImpl, Long> joining = new HashMap<>();
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (AxisWorlds.isAxis(server)) joining.put(handler, System.currentTimeMillis());
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> joining.remove(handler));
        // The landing teleport is queued before this signal on the same ordered connection.
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (var it = joining.entrySet().iterator(); it.hasNext();) {
                var join = it.next();
                var handler = join.getKey();
                if (ArrivalWait.overdue(join.getValue(), System.currentTimeMillis())) {
                    it.remove();
                    handler.disconnect(Component.translatable("axismundi.spawn.timeout"));
                    continue;
                }
                ServerPlayer player = handler.player;
                if (AxisHold.isHeld(player) || AxisRespawn.hasActiveHandoff(player)) continue;
                if (AxisWorlds.isAxisWorld(player.level()) && (!(CubicLevel.of(player.level()) instanceof ServerCubeWorld cubes)
                        || !cubes.sendLandingTerrain(player, player.getBoundingBox().inflate(1)))) continue;
                it.remove();
                ServerPlayNetworking.send(player, SpawnReady.INSTANCE);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> joining.clear());
        ServerLifecycleEvents.SERVER_STARTING.register(AxisWorlds::prepareSpawnRules);
        ServerLifecycleEvents.SERVER_STOPPING.register(AxisWorlds::onServerStopping);
        ServerLifecycleEvents.SERVER_STOPPED.register(AxisWorlds::onServerStopped);
    }
}
