package io.github.pirut.clamorworks.drone;

import io.github.pirut.lib.Net;
import it.unimi.dsi.fastutil.ints.Int2IntLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2IntMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;

/**
 * Keeps players' clients told of a number at some of a level's blocks: which tag is on a chest, which block is planned where. A player
 * gets a chunk's numbers whole when the chunk comes near, and only what changed from then on.
 */
public final class ChunkFeed {
    /** Chunks around a player. */
    private static final int REACH = 9;
    private static final int EVERY = 3, WHOLE_AT_ONCE = 6;

    private static final class Cell {
        final Int2IntLinkedOpenHashMap values = new Int2IntLinkedOpenHashMap();
        /** What changed since {@link #before}: place, value. */
        final IntArrayList news = new IntArrayList();
        int version, before;
    }

    private final ResourceLocation channel;
    private final Long2ObjectLinkedOpenHashMap<Cell> cells = new Long2ObjectLinkedOpenHashMap<>();
    /** The version of each chunk a player has. */
    private final Map<ServerPlayer, Long2IntOpenHashMap> sent = new WeakHashMap<>();
    private final List<Cell> changed = new ArrayList<>();
    private int next = 1;

    /** @param channel registered with Net.toClient; its handler is a {@link Mirror#accept} */
    public ChunkFeed(ResourceLocation channel) {
        this.channel = channel;
    }

    /** Blocks that the lowest world goes down below 0, and more. */
    private static final int DEEPEST = 32_768;

    /** A place inside its chunk as one number. */
    public static int pack(int x, int y, int z) {
        return x & 15 | (z & 15) << 4 | y + DEEPEST << 8;
    }

    public static int unpackX(int p) {
        return p & 15;
    }

    public static int unpackY(int p) {
        return (p >>> 8) - DEEPEST;
    }

    public static int unpackZ(int p) {
        return p >> 4 & 15;
    }

    /** 0 for nothing. */
    public void put(BlockPos pos, int value) {
        long key = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
        Cell c = cells.get(key);
        if (c == null) {
            if (value == 0) return;
            cells.put(key, c = new Cell());
        }
        int at = pack(pos.getX(), pos.getY(), pos.getZ());
        int old = value == 0 ? c.values.remove(at) : c.values.put(at, value);
        if (old == value) return;
        if (c.version == c.before) {
            c.version = ++next;
            changed.add(c);
        }
        c.news.add(at);
        c.news.add(value);
    }

    public interface Cells {
        void cell(int x, int z, int value);
    }

    /** Every place that has a number in a rectangle, both corners included. */
    public void each(int x0, int z0, int x1, int z1, Cells out) {
        for (Long2ObjectMap.Entry<Cell> e : cells.long2ObjectEntrySet()) {
            int cx = ChunkPos.getX(e.getLongKey()) << 4, cz = ChunkPos.getZ(e.getLongKey()) << 4;
            if (cx > x1 || cz > z1 || cx + 15 < x0 || cz + 15 < z0) continue;
            for (Int2IntMap.Entry v : e.getValue().values.int2IntEntrySet()) {
                int x = cx + unpackX(v.getIntKey()), z = cz + unpackZ(v.getIntKey());
                if (x >= x0 && x <= x1 && z >= z0 && z <= z1) out.cell(x, z, v.getIntValue());
            }
        }
    }

    /** Every server tick. */
    public void tick(ServerLevel level) {
        if (cells.isEmpty() || level.getGameTime() % EVERY != 0) return;
        // Somebody who comes back to this level later has forgotten everything
        sent.keySet().removeIf(p -> p.level() != level || p.hasDisconnected());
        for (ServerPlayer p : level.players()) send(p);
        for (Cell c : changed) {
            c.before = c.version;
            c.news.clear();
        }
        changed.clear();
    }

    private void send(ServerPlayer player) {
        if (!Net.canSend(player, channel)) return;
        Long2IntOpenHashMap has = sent.computeIfAbsent(player, k -> new Long2IntOpenHashMap());
        int px = player.blockPosition().getX() >> 4, pz = player.blockPosition().getZ() >> 4, whole = 0;
        if (!has.isEmpty()) {
            // The client has dropped what is further off by now
            has.long2IntEntrySet().removeIf((Long2IntMap.Entry e) -> Math.abs(ChunkPos.getX(e.getLongKey()) - px) > REACH + 2
                    || Math.abs(ChunkPos.getZ(e.getLongKey()) - pz) > REACH + 2);
        }
        for (int x = px - REACH; x <= px + REACH; x++) {
            for (int z = pz - REACH; z <= pz + REACH; z++) {
                long key = ChunkPos.asLong(x, z);
                Cell c = cells.get(key);
                if (c == null) continue;
                int version = has.get(key);
                if (version == c.version || version == 0 && c.values.isEmpty()) continue;
                CompoundTag tag = new CompoundTag();
                tag.putInt("x", x);
                tag.putInt("z", z);
                if (version != 0 && version == c.before) {
                    tag.putIntArray("news", c.news.toIntArray());
                } else {
                    if (++whole > WHOLE_AT_ONCE) return;
                    int[] all = new int[c.values.size() * 2];
                    int i = 0;
                    for (Int2IntMap.Entry e : c.values.int2IntEntrySet()) {
                        all[i++] = e.getIntKey();
                        all[i++] = e.getIntValue();
                    }
                    tag.putIntArray("all", all);
                }
                Net.send(player, channel, tag);
                has.put(key, c.version);
            }
        }
    }

    /** A client's copy. Client thread only. */
    public static final class Mirror {
        public interface Changed {
            /** Called with a chunk's key after something in it changed: in one section (its height divided by 16), or in {@link #ALL}. */
            void changed(long chunk, int section);
        }

        public static final int ALL = Integer.MIN_VALUE;

        private final Long2ObjectLinkedOpenHashMap<Int2IntLinkedOpenHashMap> chunks = new Long2ObjectLinkedOpenHashMap<>();
        private Changed listener = (chunk, section) -> {};

        public void onChange(Changed l) {
            listener = l;
        }

        public void accept(CompoundTag tag) {
            long key = ChunkPos.asLong(tag.getInt("x"), tag.getInt("z"));
            Int2IntLinkedOpenHashMap c = chunks.get(key);
            int[] in = tag.getIntArray(tag.contains("all") ? "all" : "news");
            if (c == null) chunks.put(key, c = new Int2IntLinkedOpenHashMap());
            else if (tag.contains("all")) c.clear();
            for (int i = 0; i + 1 < in.length; i += 2) {
                if (in[i + 1] == 0) c.remove(in[i]);
                else c.put(in[i], in[i + 1]);
            }
            if (c.isEmpty()) chunks.remove(key);
            if (tag.contains("all")) {
                listener.changed(key, ALL);
                return;
            }
            for (int i = 0; i + 1 < in.length; i += 2) listener.changed(key, unpackY(in[i]) >> 4);
        }

        public int get(BlockPos pos) {
            return get(pos.getX(), pos.getY(), pos.getZ());
        }

        public int get(int x, int y, int z) {
            Int2IntLinkedOpenHashMap c = chunks.get(ChunkPos.asLong(x >> 4, z >> 4));
            return c == null ? 0 : c.get(pack(x, y, z));
        }

        /** Place ({@link #pack}) to value, by chunk. Don't change it. */
        public Long2ObjectLinkedOpenHashMap<Int2IntLinkedOpenHashMap> chunks() {
            return chunks;
        }

        public boolean isEmpty() {
            return chunks.isEmpty();
        }

        /** Drops what is far off: a little later than the server takes it for dropped, never sooner. Call it now and then. */
        public void trim(BlockPos around) {
            if (chunks.isEmpty()) return;
            int px = around.getX() >> 4, pz = around.getZ() >> 4;
            long[] far = chunks.keySet().longStream().filter(k -> Math.abs(ChunkPos.getX(k) - px) > REACH + 4 || Math.abs(ChunkPos.getZ(k) - pz) > REACH + 4).toArray();
            for (long k : far) {
                chunks.remove(k);
                listener.changed(k, ALL);
            }
        }

        /** Another level. */
        public void clear() {
            long[] all = chunks.keySet().toLongArray();
            chunks.clear();
            for (long k : all) listener.changed(k, ALL);
        }
    }
}
