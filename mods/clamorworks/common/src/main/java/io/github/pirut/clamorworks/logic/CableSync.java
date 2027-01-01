package io.github.pirut.clamorworks.logic;

import io.github.pirut.clamorworks.core.Spots;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Spot;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;

/** Tells players where the cables around them hang, a chunk at a time, whenever that changed. */
final class CableSync {
    /** Chunks. Cables further off couldn't be seen. */
    private static final int RANGE = 8;

    interface Sink {
        void cable(SignalWorld.Knot a, int color, int sideA, SignalWorld.Knot b, int sideB);
    }

    /** Something changed: don't wait for the next round. */
    boolean hurry;
    /** What each player has seen, for as long as they are in this level. */
    private final Map<ServerPlayer, Long2IntOpenHashMap> seen = new IdentityHashMap<>();

    void send(ServerLevel level, SignalWorld world) {
        hurry = false;
        List<ServerPlayer> players = level.players();
        seen.keySet().removeIf(p -> !players.contains(p));
        if (players.isEmpty()) return;
        for (Long2IntMap.Entry e : world.versions.long2IntEntrySet()) {
            long chunk = e.getLongKey();
            CompoundTag tag = null;
            for (ServerPlayer p : players) {
                ChunkPos at = p.chunkPosition();
                if (Math.abs(at.x - ChunkPos.getX(chunk)) > RANGE || Math.abs(at.z - ChunkPos.getZ(chunk)) > RANGE) continue;
                Long2IntOpenHashMap had = seen.computeIfAbsent(p, k -> new Long2IntOpenHashMap());
                if (had.get(chunk) == e.getIntValue()) continue;
                had.put(chunk, e.getIntValue());
                if (tag == null) tag = write(level, world, chunk);
                LogicNet.cables(p, tag);
            }
        }
    }

    private static CompoundTag write(ServerLevel level, SignalWorld world, long chunk) {
        LongArrayList ends = new LongArrayList();
        IntArrayList data = new IntArrayList();
        world.cablesOf(chunk, (a, color, sideA, b, sideB) -> {
            ends.add(Spot.key(a.pos));
            ends.add(Spot.key(b.pos));
            data.add(color);
            BlockState sa = Chunks.state(level, a.pos), sb = Chunks.state(level, b.pos);
            data.add(sa != null ? Cables.end(sa, a, sideA, color) : a.knobs[color]);
            data.add(sb != null ? Cables.end(sb, b, sideB, color) : b.knobs[color]);
        });
        CompoundTag tag = new CompoundTag();
        tag.putLong("chunk", chunk);
        tag.putLongArray("ends", Spots.out(ends.toLongArray()));
        tag.putIntArray("data", data.toIntArray());
        return tag;
    }
}
