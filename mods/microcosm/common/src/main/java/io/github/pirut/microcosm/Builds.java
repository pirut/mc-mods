package io.github.pirut.microcosm;

import io.github.pirut.microcosm.gen.MicroGenerator;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What players built in the micro-world, kept so the normal world can show it: each block a small player placed, filed
 * under the normal block space it stands in and where in that space it is, in 128ths of a block. Full-size players
 * near by are sent these and see them as tiny models (see {@code client.TinyBuilds}). Saved in the dimension's folder.
 * Server thread.
 */
public final class Builds {
    private static final String FILE = "microcosm-builds.nbt";
    /** The most blocks kept for one normal block space: a full-size player could not tell more apart. */
    public static final int MOST = 32_768;

    /** One normal block space's placed blocks, by place in it ({@link #local}). */
    public static final class Space {
        public final Int2ObjectOpenHashMap<BlockState> blocks = new Int2ObjectOpenHashMap<>();
        /** Goes up with every change, so what a player was sent can be told from what there is now. */
        public int version;
    }

    private final Long2ObjectOpenHashMap<Space> spaces = new Long2ObjectOpenHashMap<>();
    @Nullable private final Path file;
    private boolean dirty;

    private Builds(@Nullable Path file) { this.file = file; }

    /** A place inside a normal block space, each of x, y and z 0 to 127. */
    public static int local(int x, int y, int z) { return x | z << 7 | y << 14; }

    /** The spaces with anything in them, by normal block position ({@code BlockPos.asLong}). */
    public Long2ObjectOpenHashMap<Space> spaces() { return spaces; }

    public @Nullable Space space(long pos) { return spaces.get(pos); }

    /**
     * Sets or, with null, clears the block at a place of a normal block space. Air is a block like any other here: it
     * marks a small block of the ground as dug away. Says whether anything changed.
     */
    public boolean set(long pos, int local, @Nullable BlockState state) {
        Space space = spaces.get(pos);
        if (state == null) {
            if (space == null || space.blocks.remove(local) == null) return false;
        } else {
            if (space == null) spaces.put(pos, space = new Space());
            if (space.blocks.size() >= MOST && !space.blocks.containsKey(local)) return false;
            if (space.blocks.put(local, state) == state) return false;
        }
        space.version++;
        dirty = true;
        return true;
    }

    /** Whether a block space has as many changes as it can take, so that one more at a new place would be refused. */
    public boolean full(long pos, int local) {
        Space space = spaces.get(pos);
        return space != null && space.blocks.size() >= MOST && !space.blocks.containsKey(local);
    }

    /** Builds that are kept in memory only. */
    public static Builds none() { return new Builds(null); }

    /** Reads a dimension's builds from its folder; none when there is no file yet or it cannot be read. */
    public static Builds load(Path folder) {
        Builds builds = new Builds(folder.resolve(FILE));
        if (Files.notExists(builds.file)) return builds;
        try {
            CompoundTag root = NbtIo.readCompressed(builds.file, NbtAccounter.unlimitedHeap());
            ListTag palette = root.getList("palette", Tag.TAG_COMPOUND);
            BlockState[] states = new BlockState[palette.size()];
            for (int i = 0; i < states.length; i++) states[i] = NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), palette.getCompound(i));
            ListTag saved = root.getList("spaces", Tag.TAG_COMPOUND);
            for (int i = 0; i < saved.size(); i++) {
                CompoundTag tag = saved.getCompound(i);
                Space space = new Space();
                int[] data = tag.getIntArray("blocks");
                for (int j = 0; j + 1 < data.length; j += 2) {
                    if (data[j + 1] >= 0 && data[j + 1] < states.length) space.blocks.put(data[j], states[data[j + 1]]);
                }
                if (!space.blocks.isEmpty()) builds.spaces.put(tag.getLong("pos"), space);
            }
        } catch (IOException | RuntimeException failure) {
            Microcosm.LOGGER.error("Could not read {}: builds made while small are not shown in the normal world", builds.file, failure);
            // Keep an unreadable file available for recovery, even after the next autosave.
            return new Builds(null);
        }
        return builds;
    }

    /** Writes the builds to the dimension's folder, if any changed since the last save. */
    public void save() {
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
        for (var entry : spaces.long2ObjectEntrySet()) {
            Space space = entry.getValue();
            if (space.blocks.isEmpty()) continue;
            int[] data = new int[space.blocks.size() * 2];
            int i = 0;
            for (Int2ObjectMap.Entry<BlockState> block : space.blocks.int2ObjectEntrySet()) {
                data[i++] = block.getIntKey();
                data[i++] = ids.computeIfAbsent(block.getValue(), state -> {
                    palette.add(state);
                    return palette.size() - 1;
                });
            }
            CompoundTag tag = new CompoundTag();
            tag.putLong("pos", entry.getLongKey());
            tag.putIntArray("blocks", data);
            saved.add(tag);
        }
        ListTag states = new ListTag();
        for (BlockState state : palette) states.add(NbtUtils.writeBlockState(state));
        CompoundTag root = new CompoundTag();
        root.put("palette", states);
        root.put("spaces", saved);
        return root;
    }

    /** The normal block space a spot of the normal world is in, for {@link #spaces}. */
    public static long at(int x, int y, int z) { return BlockPos.asLong(x, y, z); }
}
