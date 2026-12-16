package io.github.pirut.microcosm.net;

import io.github.pirut.microcosm.Builds;
import io.github.pirut.microcosm.Microcosm;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * What was built, by players in the micro-world, in one block space of the normal world: sent to full-size players
 * near it, who see it as a tiny model. No blocks means there is nothing there any more.
 *
 * @param pos    the normal block space ({@code BlockPos.asLong})
 * @param places where in it each block is ({@link Builds#local})
 * @param states each block, as {@code Block.getId} gives it (air is a small block dug away); in a change, -1 is a
 *               place nobody has changed any more
 * @param whole  whether this is everything in the block space, or only the places that changed
 */
public record TinyBuildPayload(long pos, int[] places, int[] states, boolean whole) implements CustomPacketPayload {
    public static final Type<TinyBuildPayload> TYPE = new Type<>(Microcosm.id("tiny_build"));

    public static final StreamCodec<FriendlyByteBuf, TinyBuildPayload> CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeLong(payload.pos);
                buf.writeBoolean(payload.whole);
                int count = Math.min(payload.places.length, Builds.MOST);
                buf.writeVarInt(count);
                for (int i = 0; i < count; i++) {
                    buf.writeVarInt(payload.places[i]);
                    buf.writeVarInt(payload.states[i] + 1);
                }
            },
            buf -> {
                long pos = buf.readLong();
                boolean whole = buf.readBoolean();
                int count = buf.readVarInt();
                if (count < 0 || count > Builds.MOST) throw new IllegalArgumentException("too many blocks: " + count);
                int[] places = new int[count], states = new int[count];
                for (int i = 0; i < count; i++) {
                    places[i] = buf.readVarInt();
                    states[i] = buf.readVarInt() - 1;
                }
                return new TinyBuildPayload(pos, places, states, whole);
            });

    @Override public Type<TinyBuildPayload> type() { return TYPE; }
}
