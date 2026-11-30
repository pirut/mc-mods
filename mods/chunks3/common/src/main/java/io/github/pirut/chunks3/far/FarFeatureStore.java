package io.github.pirut.chunks3.far;

import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.Cubic;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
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
 * What generated cubes hold above their natural ground (trees, buildings; see {@link FarBuilds#summarizeFeatures}),
 * for a generator whose far columns only approximate its cubes, and which cube heights of each cube column have been
 * summarized (its coverage), so guessed trees and buildings stay out of exactly the heights real cubes have shown.
 * Kept apart from {@link FarBuilds}, which holds what players built: those are laid over last and never filtered.
 *
 * <p>Pages are 32 by 32 cube columns, one small file each in a {@code features} folder, so one cube changing writes
 * one small file and a world explored far and wide keeps only the pages in use in memory: clean pages are dropped
 * once more than {@link #PAGES} are held (or memory runs short) and read again when asked for. A page holding
 * nothing has no file.
 *
 * <p>Any thread. A page is guarded by its own lock; the page table by this store's.
 */
public final class FarFeatureStore {
    static final int PAGE_SHIFT = 5, PAGE = 1 << PAGE_SHIFT, VERSION = 1;
    /** Most pages held in memory; clean ones beyond it are dropped, least recently used first. */
    static final int PAGES = Math.max(16, Integer.getInteger("chunks3.far.featurePages", 512));
    private static final short NONE_LOW = Short.MAX_VALUE, NONE_HIGH = Short.MIN_VALUE;

    private final Path directory;
    /** Pages held, least recently used first; guarded by itself. */
    private final LinkedHashMap<Long, Page> pages = new LinkedHashMap<>(64, 0.75F, true);
    /** Pages with a file, from the folder listing plus pages written since. */
    private final Set<Long> known = ConcurrentHashMap.newKeySet();
    private volatile boolean listed;

    public FarFeatureStore(Path directory) { this.directory = directory; }

    private static long pageKey(int cubeX, int cubeZ) { return CubeKey.pack(cubeX >> PAGE_SHIFT, 0, cubeZ >> PAGE_SHIFT); }
    private static int cell(int cubeX, int cubeZ) { return (cubeX & (PAGE - 1)) | (cubeZ & (PAGE - 1)) << PAGE_SHIFT; }

    // Coverage -----------------------------------------------------------------------------------

    /** Records that cube x, y, z has been summarized. True when that widened its column's coverage. */
    public boolean cover(int cubeX, int cubeY, int cubeZ) {
        while (true) {
            Page page = page(cubeX, cubeZ, true);
            synchronized (page) {
                if (page.evicted) continue;
                return coverLocked(page, cubeX, cubeY, cubeZ);
            }
        }
    }

    private static boolean coverLocked(Page page, int cubeX, int cubeY, int cubeZ) {
        {
            int cell = cell(cubeX, cubeZ);
            short low = page.low[cell], high = page.high[cell];
            if (low <= cubeY && cubeY <= high) return false;
            page.low[cell] = (short) Math.min(low, cubeY);
            page.high[cell] = (short) Math.max(high, cubeY);
            page.dirty = true;
            return true;
        }
    }

    /** Whether every cube from {@code minCubeY} to {@code maxCubeY} of cube column x, z has been summarized. */
    public boolean covered(int cubeX, int cubeZ, int minCubeY, int maxCubeY) {
        Page page = page(cubeX, cubeZ, false);
        if (page == null) return false;
        synchronized (page) {
            int cell = cell(cubeX, cubeZ);
            return page.low[cell] <= minCubeY && maxCubeY <= page.high[cell];
        }
    }

    // Summaries ----------------------------------------------------------------------------------

    /** Records a cube's features, or that it has none. True when that changed what is kept. */
    public boolean put(long cubeKey, @Nullable FarBuilds.Summary summary) { return put(cubeKey, summary, false); }

    /** As {@link #put}, but keeps a summary already there (see {@code FarServer}'s scan of older saves). */
    public boolean putIfAbsent(long cubeKey, FarBuilds.Summary summary) { return put(cubeKey, summary, true); }

    private boolean put(long cubeKey, @Nullable FarBuilds.Summary summary, boolean keep) {
        while (true) {
            Page page = page(CubeKey.x(cubeKey), CubeKey.z(cubeKey), summary != null);
            if (page == null) return false;
            synchronized (page) {
                if (page.evicted) continue;
                return putLocked(page, cubeKey, summary, keep);
            }
        }
    }

    private static boolean putLocked(Page page, long cubeKey, @Nullable FarBuilds.Summary summary, boolean keep) {
        {
            FarBuilds.Summary old = page.cubes.get(cubeKey);
            if (summary == null) {
                if (old == null) return false;
                page.cubes.remove(cubeKey);
            } else {
                if (keep && old != null || summary.same(old)) return false;
                page.cubes.put(cubeKey, summary);
            }
            page.dirty = true;
            return true;
        }
    }

    /** The features in cube columns minX..maxX, minZ..maxZ, by cube key. */
    public Long2ObjectMap<FarBuilds.Summary> in(int minX, int maxX, int minZ, int maxZ) {
        Long2ObjectOpenHashMap<FarBuilds.Summary> found = new Long2ObjectOpenHashMap<>();
        for (int pz = minZ >> PAGE_SHIFT; pz <= maxZ >> PAGE_SHIFT; pz++) for (int px = minX >> PAGE_SHIFT; px <= maxX >> PAGE_SHIFT; px++) {
            Page page = page(px << PAGE_SHIFT, pz << PAGE_SHIFT, false);
            if (page == null) continue;
            synchronized (page) {
                for (var entry : page.cubes.long2ObjectEntrySet()) {
                    long key = entry.getLongKey();
                    int x = CubeKey.x(key), z = CubeKey.z(key);
                    if (x >= minX && x <= maxX && z >= minZ && z <= maxZ) found.put(key, entry.getValue());
                }
            }
        }
        return found;
    }

    // Pages --------------------------------------------------------------------------------------

    @Nullable
    private Page page(int cubeX, int cubeZ, boolean create) {
        long key = pageKey(cubeX, cubeZ);
        synchronized (pages) {
            Page page = pages.get(key);
            if (page != null) return page;
        }
        list();
        if (!create && !known.contains(key)) return null;
        Page made = new Page(key, directory.resolve("f." + CubeKey.x(key) + "." + CubeKey.z(key) + ".nbt"));
        try { made.load(); }
        catch (IOException | RuntimeException failure) { Cubic.LOGGER.warn("Could not read far features {}", made.file, failure); }
        synchronized (pages) {
            Page raced = pages.putIfAbsent(key, made);
            if (raced != null) return raced;
            trimLocked(PAGES, key);
            return made;
        }
    }

    private void list() {
        if (listed) return;
        synchronized (known) {
            if (listed) return;
            if (Files.isDirectory(directory)) {
                try (Stream<Path> files = Files.list(directory)) {
                    files.forEach(file -> {
                        String[] parts = file.getFileName().toString().split("\\.");
                        if (parts.length != 4 || !parts[0].equals("f") || !parts[3].equals("nbt")) return;
                        try { known.add(CubeKey.pack(Integer.parseInt(parts[1]), 0, Integer.parseInt(parts[2]))); }
                        catch (NumberFormatException ignored) {}
                    });
                } catch (IOException failure) {
                    Cubic.LOGGER.warn("Could not list far features in {}", directory, failure);
                }
            }
            listed = true;
        }
    }

    /**
     * Drops clean pages, least recently used first, until at most {@code most} are held, never page {@code keep} (one
     * just handed out, still clean until its caller writes it). Holds {@link #pages}.
     */
    private void trimLocked(int most, long keep) {
        for (var it = pages.values().iterator(); pages.size() > most && it.hasNext(); ) {
            Page page = it.next();
            if (page.key == keep) continue;
            synchronized (page) {
                if (page.dirty) continue;
                page.evicted = true;
                it.remove();
            }
        }
    }

    /** Drops clean pages down to a quarter of the budget, as when memory runs short. */
    public void shed() { synchronized (pages) { trimLocked(PAGES / 4, Long.MIN_VALUE); } }

    /** Pages held in memory, for diagnostics and tests. */
    public int held() { synchronized (pages) { return pages.size(); } }

    /** Summaries held in memory, for diagnostics. */
    public int cubes() {
        int sum = 0;
        synchronized (pages) { for (Page page : pages.values()) synchronized (page) { sum += page.cubes.size(); } }
        return sum;
    }

    /** Writes every changed page, deleting the files of pages left empty, then trims to the budget. */
    public void flush() {
        List<Page> dirty = new ArrayList<>();
        synchronized (pages) { for (Page page : pages.values()) dirty.add(page); }
        for (Page page : dirty) {
            try {
                Boolean kept = page.flush();
                if (kept == null) continue;
                if (kept) known.add(page.key); else known.remove(page.key);
            } catch (IOException | RuntimeException failure) {
                Cubic.LOGGER.error("Could not write far features {}", page.file, failure);
            }
        }
        synchronized (pages) { trimLocked(PAGES, Long.MIN_VALUE); }
    }

    /**
     * Forgets everything, on disk too: the cube saves the summaries came from were lost, so what they said stands no
     * more. The far server reads the saves that remain again (see its scan).
     */
    public void wipe() {
        synchronized (pages) {
            for (Page page : pages.values()) synchronized (page) { page.evicted = true; }
            pages.clear();
        }
        list();
        for (long key : known.toArray(Long[]::new)) {
            try { Files.deleteIfExists(directory.resolve("f." + CubeKey.x(key) + "." + CubeKey.z(key) + ".nbt")); }
            catch (IOException failure) { Cubic.LOGGER.warn("Could not delete far features page {}", key, failure); }
        }
        known.clear();
        try { Files.deleteIfExists(directory.resolve(SCANNED)); }
        catch (IOException failure) { Cubic.LOGGER.warn("Could not reset the far features scan", failure); }
    }

    /** The scan of saves made before features were kept has run in this world. */
    static final String SCANNED = "scanned-v1";
    boolean scanned() { return Files.exists(directory.resolve(SCANNED)); }
    void markScanned() throws IOException {
        Files.createDirectories(directory);
        Files.writeString(directory.resolve(SCANNED), "Features in every cube saved before far features were kept have been read.\n");
    }

    private static final class Page {
        final long key;
        final Path file;
        final Long2ObjectOpenHashMap<FarBuilds.Summary> cubes = new Long2ObjectOpenHashMap<>();
        /** Lowest and highest cube Y summarized in each cube column, x + 32 z. */
        final short[] low = new short[PAGE * PAGE], high = new short[PAGE * PAGE];
        boolean dirty;
        /** Dropped from the table: writers that still hold it fetch the page again. */
        boolean evicted;

        Page(long key, Path file) {
            this.key = key;
            this.file = file;
            Arrays.fill(low, NONE_LOW);
            Arrays.fill(high, NONE_HIGH);
        }

        boolean empty() {
            if (!cubes.isEmpty()) return false;
            for (short value : low) if (value != NONE_LOW) return false;
            return true;
        }

        synchronized void load() throws IOException {
            if (!Files.exists(file)) return;
            CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
            if (root.getInt("v") != VERSION) return;
            List<BlockState> palette = new ArrayList<>();
            for (Tag entry : root.getList("palette", Tag.TAG_COMPOUND)) palette.add(NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), (CompoundTag) entry));
            for (Tag entry : root.getList("cubes", Tag.TAG_COMPOUND)) {
                CompoundTag cube = (CompoundTag) entry;
                byte[] tops = cube.getByteArray("t");
                int block = cube.getInt("b");
                if (tops.length != 256 || block < 0 || block >= palette.size()) continue;
                BlockState state = palette.get(block);
                cubes.put(cube.getLong("k"), new FarBuilds.Summary(tops, cube.getInt("lo"), state.isAir() ? Blocks.OAK_LEAVES.defaultBlockState() : state));
            }
            int[] lows = root.getIntArray("low"), highs = root.getIntArray("high");
            if (lows.length == low.length && highs.length == high.length) {
                for (int i = 0; i < low.length; i++) { low[i] = (short) lows[i]; high[i] = (short) highs[i]; }
            }
        }

        /** Writes the page if it changed: true when a file stands after, false when it was deleted, null when nothing was written. */
        @Nullable Boolean flush() throws IOException {
            CompoundTag root = new CompoundTag();
            boolean empty;
            synchronized (this) {
                if (!dirty) return null;
                dirty = false;
                empty = empty();
                if (!empty) {
                    Map<BlockState, Integer> index = new HashMap<>();
                    ListTag palette = new ListTag(), list = new ListTag();
                    for (var entry : cubes.long2ObjectEntrySet()) {
                        FarBuilds.Summary summary = entry.getValue();
                        Integer id = index.get(summary.block());
                        if (id == null) {
                            index.put(summary.block(), id = palette.size());
                            palette.add(NbtUtils.writeBlockState(summary.block()));
                        }
                        CompoundTag cube = new CompoundTag();
                        cube.putLong("k", entry.getLongKey());
                        cube.putByteArray("t", summary.tops());
                        cube.putInt("lo", summary.low());
                        cube.putInt("b", id);
                        list.add(cube);
                    }
                    int[] lows = new int[low.length], highs = new int[high.length];
                    for (int i = 0; i < low.length; i++) { lows[i] = low[i]; highs[i] = high[i]; }
                    root.putInt("v", VERSION);
                    root.put("palette", palette);
                    root.put("cubes", list);
                    root.putIntArray("low", lows);
                    root.putIntArray("high", highs);
                }
            }
            try {
                if (empty) { Files.deleteIfExists(file); return false; }
                Files.createDirectories(file.getParent());
                Path temp = file.resolveSibling(file.getFileName() + ".tmp");
                NbtIo.writeCompressed(root, temp);
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                return true;
            } catch (IOException | RuntimeException failure) {
                synchronized (this) { dirty = true; }
                throw failure;
            }
        }
    }
}
