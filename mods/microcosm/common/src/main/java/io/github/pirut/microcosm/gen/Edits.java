package io.github.pirut.microcosm.gen;

import io.github.pirut.microcosm.Microcosm;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Every block of the normal world that changed since it was generated, so the micro-world is made from the world as
 * players left it and not only as the seed made it. Kept in memory for the workers that make micro cubes, and saved in
 * the dimension's folder. Any thread.
 */
public final class Edits {
    private static final String FILE = "microcosm-edits.nbt";

    /** One normal column's changed blocks, by height. */
    private static final class Column {
        final Int2ObjectOpenHashMap<BlockState> blocks = new Int2ObjectOpenHashMap<>();
        int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE, highSolid = Integer.MIN_VALUE;
    }

    private final Map<Long, Column> columns = new ConcurrentHashMap<>();
    @Nullable private final Path file;
    private volatile boolean dirty;

    private Edits(@Nullable Path file) { this.file = file; }

    private static long key(int x, int z) { return ((long) x << 32) | (z & 0xFFFFFFFFL); }

    /** The block a normal position was changed to, or null where it is as generated. */
    public @Nullable BlockState get(int x, int y, int z) {
        Column column = columns.get(key(x, z));
        if (column == null) return null;
        synchronized (column) { return column.blocks.get(y); }
    }

    /** The lowest changed height of a column, or {@link Integer#MAX_VALUE} for none. */
    public int lowest(int x, int z) {
        Column column = columns.get(key(x, z));
        if (column == null) return Integer.MAX_VALUE;
        synchronized (column) { return column.low; }
    }

    /** The highest height of a column that was changed to something other than air, or {@link Integer#MIN_VALUE} for none. */
    public int highestSolid(int x, int z) {
        Column column = columns.get(key(x, z));
        if (column == null) return Integer.MIN_VALUE;
        synchronized (column) { return column.highSolid; }
    }

    /** Whether any block of a 16 by 16 column of normal blocks was changed, and each one that was. */
    public void forEachIn(int chunkX, int chunkZ, Visitor visitor) {
        for (int z = chunkZ << 4; z < (chunkZ << 4) + 16; z++) for (int x = chunkX << 4; x < (chunkX << 4) + 16; x++) {
            Column column = columns.get(key(x, z));
            if (column == null) continue;
            synchronized (column) {
                for (var entry : column.blocks.int2ObjectEntrySet()) visitor.visit(x, entry.getIntKey(), z, entry.getValue());
            }
        }
    }

    @FunctionalInterface
    public interface Visitor {
        void visit(int x, int y, int z, BlockState state);
    }

    /** Records a block of the normal world changing. */
    public void put(int x, int y, int z, BlockState state) {
        Column column = columns.computeIfAbsent(key(x, z), k -> new Column());
        synchronized (column) { store(column, y, state); }
        dirty = true;
    }

    private static void store(Column column, int y, BlockState state) {
        column.blocks.put(y, state);
        column.low = Math.min(column.low, y);
        column.high = Math.max(column.high, y);
        if (!state.isAir()) column.highSolid = Math.max(column.highSolid, y);
        else if (y == column.highSolid) {
            // The highest was taken away again: the next one down that is not air, if any. (It stayed, and the sky
            // over the small world stayed shut under a roof that was gone.)
            int highest = Integer.MIN_VALUE;
            for (var entry : column.blocks.int2ObjectEntrySet()) if (!entry.getValue().isAir() && entry.getIntKey() > highest) highest = entry.getIntKey();
            column.highSolid = highest;
        }
    }

    /** Reads a dimension's changes from its folder; none when there is no file yet or it cannot be read. */
    public static Edits load(Path folder) {
        Edits edits = new Edits(folder.resolve(FILE));
        if (Files.notExists(edits.file)) return edits;
        try {
            CompoundTag root = NbtIo.readCompressed(edits.file, NbtAccounter.unlimitedHeap());
            ListTag palette = root.getList("palette", Tag.TAG_COMPOUND);
            BlockState[] states = new BlockState[palette.size()];
            for (int i = 0; i < states.length; i++) states[i] = NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), palette.getCompound(i));
            ListTag saved = root.getList("columns", Tag.TAG_COMPOUND);
            for (int i = 0; i < saved.size(); i++) {
                CompoundTag tag = saved.getCompound(i);
                Column column = new Column();
                int[] data = tag.getIntArray("blocks");
                for (int j = 0; j + 1 < data.length; j += 2) {
                    BlockState state = data[j + 1] >= 0 && data[j + 1] < states.length ? states[data[j + 1]] : Blocks.AIR.defaultBlockState();
                    store(column, data[j], state);
                }
                edits.columns.put(key(tag.getInt("x"), tag.getInt("z")), column);
            }
        } catch (IOException | RuntimeException failure) {
            Microcosm.LOGGER.error("Could not read {}: the micro-world is made from the world as generated", edits.file, failure);
            // Keep an unreadable file available for recovery, even after the next autosave.
            return new Edits(null);
        }
        return edits;
    }

    /** Writes the changes to the dimension's folder, if any were made since the last save. */
    public synchronized void save() {
        if (!dirty || file == null) return;
        dirty = false;
        try {
            MicroGenerator.saveData(file, snapshot());
        } catch (IOException | RuntimeException failure) {
            dirty = true;
            Microcosm.LOGGER.error("Could not save {}", file, failure);
        }
    }

    private CompoundTag snapshot() {
        Map<BlockState, Integer> ids = new IdentityHashMap<>();
        List<BlockState> palette = new ArrayList<>();
        ListTag saved = new ListTag();
        for (var entry : columns.entrySet()) {
            Column column = entry.getValue();
            int[] data;
            synchronized (column) {
                data = new int[column.blocks.size() * 2];
                int i = 0;
                for (var block : column.blocks.int2ObjectEntrySet()) {
                    Integer id = ids.get(block.getValue());
                    if (id == null) {
                        id = palette.size();
                        ids.put(block.getValue(), id);
                        palette.add(block.getValue());
                    }
                    data[i++] = block.getIntKey();
                    data[i++] = id;
                }
            }
            CompoundTag tag = new CompoundTag();
            tag.putInt("x", (int) (entry.getKey() >> 32));
            tag.putInt("z", (int) (long) entry.getKey());
            tag.putIntArray("blocks", data);
            saved.add(tag);
        }
        ListTag states = new ListTag();
        for (BlockState state : palette) states.add(NbtUtils.writeBlockState(state));
        CompoundTag root = new CompoundTag();
        root.put("palette", states);
        root.put("columns", saved);
        return root;
    }
}
