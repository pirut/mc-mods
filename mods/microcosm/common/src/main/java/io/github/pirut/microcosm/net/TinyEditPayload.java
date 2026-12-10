package io.github.pirut.microcosm.net;

import io.github.pirut.microcosm.Microcosm;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * What a small player does to a small block: breaks it, places the block in their hand there, or uses the one there (a
 * crafting table opens). The place is counted in small blocks from the normal world's origin (see {@code InPlace}).
 *
 * @param action {@link #BREAK}, {@link #PLACE} or {@link #USE}
 * @param face   for a block placed, the side of the block it was put against that was clicked, as a
 *               {@code Direction}'s number: which way a log lies and where a rod points
 * @param upper  for a block placed against a side, whether the upper half of that side was clicked: a slab or
 *               stairs go in upside down there, as at full size
 */
public record TinyEditPayload(int x, int y, int z, int action, int face, boolean upper) implements CustomPacketPayload {
    public static final int BREAK = 0, PLACE = 1, USE = 2;
    public static final Type<TinyEditPayload> TYPE = new Type<>(Microcosm.id("tiny_edit"));

    /** A block broken, or one placed on top of what is under it. */
    public TinyEditPayload(int x, int y, int z, boolean place) { this(x, y, z, place ? PLACE : BREAK, 1, false); }

    public static final StreamCodec<FriendlyByteBuf, TinyEditPayload> CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeInt(payload.x);
                buf.writeInt(payload.y);
                buf.writeInt(payload.z);
                buf.writeByte(payload.action);
                buf.writeByte(payload.face);
                buf.writeBoolean(payload.upper);
            },
            buf -> new TinyEditPayload(buf.readInt(), buf.readInt(), buf.readInt(), buf.readByte(), buf.readByte(), buf.readBoolean()));

    @Override public Type<TinyEditPayload> type() { return TYPE; }
}
