package io.github.pirut.microcosm.net;

import io.github.pirut.microcosm.Microcosm;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Private snapshot sent only when the player opens the journal. -1 means no settled landscape. */
public record JournalPayload(long seen, int current) implements CustomPacketPayload {
    public static final Type<JournalPayload> TYPE = new Type<>(Microcosm.id("journal_v1"));
    public static final StreamCodec<FriendlyByteBuf, JournalPayload> CODEC = StreamCodec.of((buf, payload) -> {
        buf.writeLong(payload.seen);
        buf.writeInt(payload.current);
    }, buf -> new JournalPayload(buf.readLong(), buf.readInt()));

    @Override public Type<JournalPayload> type() { return TYPE; }
}
