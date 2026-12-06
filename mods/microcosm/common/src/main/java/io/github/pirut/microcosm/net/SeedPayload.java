package io.github.pirut.microcosm.net;

import io.github.pirut.microcosm.Microcosm;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * What a client needs to make the micro-world's terrain itself, so it can show the tiny worlds on the normal world's
 * blocks: the terrain's seed (see {@code MicroTerrain.seedOf}; it does not give the world's seed away).
 */
public record SeedPayload(long seed) implements CustomPacketPayload {
    public static final Type<SeedPayload> TYPE = new Type<>(Microcosm.id("seed"));
    public static final StreamCodec<FriendlyByteBuf, SeedPayload> CODEC = StreamCodec.of((buf, payload) -> buf.writeLong(payload.seed),
            buf -> new SeedPayload(buf.readLong()));

    @Override public Type<SeedPayload> type() { return TYPE; }
}
