package io.github.pirut.microcosm.net;

import io.github.pirut.microcosm.Microcosm;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.entity.EntityType;

/**
 * The normal world's players, mobs and things round a player who is in the micro-world, sent a few times a second:
 * the player's game draws them as giants. Everything on the list is drawn; what is left off is gone. The same list
 * goes the other way with {@code tiny} set: the micro-world's players near a full-size player, drawn as specks.
 */
public record GiantsPayload(boolean tiny, List<Giant> giants) implements CustomPacketPayload {
    public static final Type<GiantsPayload> TYPE = new Type<>(Microcosm.id("giants"));
    /** The most giants one player is sent. */
    public static final int MOST = 96;

    /**
     * One of them, where it is in the normal world.
     *
     * @param data       what it looks like (its saved data), sent when it first shows and now and then after; else null
     * @param playerId   for a player, their id, and {@code playerName} their name; else null
     * @param moving     how fast it is walking, 0 to 1, for its legs
     */
    public record Giant(int id, EntityType<?> type, double x, double y, double z, float yRot, float xRot, float headYRot,
                        float moving, int pose, @Nullable CompoundTag data, @Nullable UUID playerId, String playerName) {}

    public static final StreamCodec<FriendlyByteBuf, GiantsPayload> CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeBoolean(payload.tiny);
                int count = Math.min(payload.giants.size(), MOST);
                buf.writeVarInt(count);
                for (int i = 0; i < count; i++) {
                    Giant giant = payload.giants.get(i);
                    buf.writeVarInt(giant.id);
                    buf.writeVarInt(BuiltInRegistries.ENTITY_TYPE.getId(giant.type));
                    buf.writeDouble(giant.x);
                    buf.writeDouble(giant.y);
                    buf.writeDouble(giant.z);
                    buf.writeFloat(giant.yRot);
                    buf.writeFloat(giant.xRot);
                    buf.writeFloat(giant.headYRot);
                    buf.writeFloat(giant.moving);
                    buf.writeVarInt(giant.pose);
                    buf.writeBoolean(giant.data != null);
                    if (giant.data != null) buf.writeNbt(giant.data);
                    buf.writeBoolean(giant.playerId != null);
                    if (giant.playerId != null) {
                        buf.writeUUID(giant.playerId);
                        buf.writeUtf(giant.playerName, 64);
                    }
                }
            },
            buf -> {
                boolean tiny = buf.readBoolean();
                int count = buf.readVarInt();
                if (count < 0 || count > MOST) throw new IllegalArgumentException("too many giants: " + count);
                List<Giant> giants = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    int id = buf.readVarInt();
                    EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.byId(buf.readVarInt());
                    double x = buf.readDouble(), y = buf.readDouble(), z = buf.readDouble();
                    float yRot = buf.readFloat(), xRot = buf.readFloat(), headYRot = buf.readFloat(), moving = buf.readFloat();
                    int pose = buf.readVarInt();
                    CompoundTag data = buf.readBoolean() ? buf.readNbt() : null;
                    UUID playerId = null;
                    String playerName = "";
                    if (buf.readBoolean()) {
                        playerId = buf.readUUID();
                        playerName = buf.readUtf(64);
                    }
                    giants.add(new Giant(id, type, x, y, z, yRot, xRot, headYRot, moving, pose, data, playerId, playerName));
                }
                return new GiantsPayload(tiny, giants);
            });

    @Override public Type<GiantsPayload> type() { return TYPE; }
}
