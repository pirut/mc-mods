package io.github.pirut.microcosm.net;

import io.github.pirut.microcosm.Microcosm;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * The light the normal world has in block spaces near a small player, for the client to let into the small world
 * there as the server does (see {@code ZoneLight}): the client is far off in the small world and has no normal world
 * to look at.
 *
 * @param spaces the normal block spaces ({@code BlockPos.asLong})
 * @param lights each one's light at its eight corners, as {@code ZoneLight} packs it
 */
public record ZoneLightPayload(long[] spaces, long[] lights) implements CustomPacketPayload {
    public static final Type<ZoneLightPayload> TYPE = new Type<>(Microcosm.id("zone_light"));
    /** The most block spaces in one payload. */
    public static final int MOST = 1024;

    public static final StreamCodec<FriendlyByteBuf, ZoneLightPayload> CODEC = StreamCodec.of((buf, payload) -> {
        int count = Math.min(payload.spaces.length, MOST);
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            buf.writeLong(payload.spaces[i]);
            buf.writeLong(payload.lights[i]);
        }
    }, buf -> {
        int count = buf.readVarInt();
        if (count < 0 || count > MOST) throw new IllegalArgumentException("too many block spaces: " + count);
        long[] spaces = new long[count], lights = new long[count];
        for (int i = 0; i < count; i++) {
            spaces[i] = buf.readLong();
            lights[i] = buf.readLong();
        }
        return new ZoneLightPayload(spaces, lights);
    });

    @Override public Type<ZoneLightPayload> type() { return TYPE; }
}
