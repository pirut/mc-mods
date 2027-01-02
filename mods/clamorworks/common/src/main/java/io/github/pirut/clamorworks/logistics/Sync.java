package io.github.pirut.clamorworks.logistics;

import java.util.List;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Sends one block entity's update tag to everyone who has its chunk, without touching the block itself. */
final class Sync {
    static void send(BlockEntity be) {
        if (!(be.getLevel() instanceof ServerLevel level)) return;
        List<ServerPlayer> players = watching(level, new ChunkPos(be.getBlockPos()));
        if (players.isEmpty()) return;
        Packet<ClientGamePacketListener> packet = be.getUpdatePacket();
        if (packet == null) return;
        for (ServerPlayer p : players) p.connection.send(packet);
    }

    static List<ServerPlayer> watching(ServerLevel level, ChunkPos chunk) {
        return level.getChunkSource().chunkMap.getPlayers(chunk, false);
    }

    private Sync() {}
}
