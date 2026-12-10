package io.github.pirut.microcosm.net;

import io.github.pirut.microcosm.Microcosm;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * What a client needs to make the micro-world's terrain itself, so it can show the tiny worlds on the normal world's
 * blocks: the terrain's seed (see {@code MicroTerrain.seedOf}; it does not give the world's seed away),
 * and which of the server's extras are on (see {@code Extras}).
 */
public record SeedPayload(long seed, int extras, int[] slots) implements CustomPacketPayload {
    public static final Type<SeedPayload> TYPE = new Type<>(Microcosm.id("seed"));
    public static final StreamCodec<FriendlyByteBuf, SeedPayload> CODEC = StreamCodec.of((buf, payload) -> {
        buf.writeLong(payload.seed);
        buf.writeVarInt(payload.extras);
        buf.writeVarIntArray(payload.slots);
    }, buf -> new SeedPayload(buf.readLong(), buf.readVarInt(), buf.readVarIntArray()));

    @Override public Type<SeedPayload> type() { return TYPE; }
}
