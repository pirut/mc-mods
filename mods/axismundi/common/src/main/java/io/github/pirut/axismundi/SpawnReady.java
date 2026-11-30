package io.github.pirut.axismundi;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Ordered after the final landing teleport and its collision terrain on the play connection. */
public record SpawnReady() implements CustomPacketPayload {
    public static final SpawnReady INSTANCE = new SpawnReady();
    public static final Type<SpawnReady> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("axismundi", "spawn_ready"));

    @Override public Type<SpawnReady> type() { return TYPE; }
}
