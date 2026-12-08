package io.github.pirut.microcosm.net;

import io.github.pirut.microcosm.Microcosm;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * A small player places the block in their hand at a small block, or breaks the one there. The place is counted in
 * small blocks from the normal world's origin (see {@code InPlace}).
 */
public record TinyEditPayload(int x, int y, int z, boolean place) implements CustomPacketPayload {
    public static final Type<TinyEditPayload> TYPE = new Type<>(Microcosm.id("tiny_edit"));

    public static final StreamCodec<FriendlyByteBuf, TinyEditPayload> CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeInt(payload.x);
                buf.writeInt(payload.y);
                buf.writeInt(payload.z);
                buf.writeBoolean(payload.place);
            },
            buf -> new TinyEditPayload(buf.readInt(), buf.readInt(), buf.readInt(), buf.readBoolean()));

    @Override public Type<TinyEditPayload> type() { return TYPE; }
}
