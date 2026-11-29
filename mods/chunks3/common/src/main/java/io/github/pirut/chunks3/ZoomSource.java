package io.github.pirut.chunks3;

import io.github.pirut.chunks3.gen.CubeExtras;
import io.github.pirut.chunks3.gen.CubeGenerator;
import io.github.pirut.chunks3.gen.CubePending;
import io.github.pirut.chunks3.zoom.ZoomAntiXray;
import io.github.pirut.chunks3.zoom.ZoomReducedHalo;
import io.github.pirut.chunks3.zoom.ZoomTileData;
import io.github.pirut.chunks3.zoom.ZoomTiles;
import it.unimi.dsi.fastutil.longs.LongList;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;

/**
 * Read-only tile snapshots for the zoomed real-cube patch. For each cube in a tile and its lateral 3x3 halo, takes a
 * copy from the live {@link ServerCubeWorld#cubes} if loaded (capturing unsaved edits), else reads {@link CubeStorage},
 * else calls {@link CubeGenerator#generate} directly without adopting the cube into the world (no dirty mark, no save,
 * no block entities, no POI, no population, no entities). Outside-served-range vertical halo sections ({@code maxY + 1}
 * and {@code minY - 1}) are reduced via {@link ZoomReducedHalo} to opacity and block light only — never real block ids.
 * Everything runs off the server thread except copying live cubes, column tops, and tile revision.
 */
public final class ZoomSource {
    private ZoomSource() {}

    /** Snapshot data paired with the tile revision captured on the server thread during the live copy. */
    public record SnapshotResult(ZoomTileData data, long revision) {}

    private static final AtomicInteger THREADS = new AtomicInteger();
    /** Daemon workers kept at low priority so gameplay and cube streaming keep the CPU first. */
    static final ExecutorService WORKERS = Executors.newFixedThreadPool(
            Math.max(1, Math.min(2, Runtime.getRuntime().availableProcessors() / 4)),
            task -> {
                Thread thread = new Thread(task, "Chunks3 zoom source " + THREADS.incrementAndGet());
                thread.setDaemon(true);
                thread.setPriority(Thread.MIN_PRIORITY);
                return thread;
            });

    private static final PalettedContainer<BlockState> UNIFORM_STONE =
            new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.STONE.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES);

    /**
     * What a snapshot reads a world through. It can read and nothing else: there is no way here to put a cube in the
     * world, mark one dirty or save one. {@link #live} and {@link #liveTops} are asked on the server thread only.
     */
    interface World {
        /** The lowest and highest {@code max(surfaceY, waterY)} of a cube column, as the generator has them. */
        int lowestTop(int cx, int cz);
        int highestTop(int cx, int cz);
        /** The cubes saved in a box of columns. */
        LongList savedIn(int minX, int maxX, int minZ, int maxZ) throws java.io.IOException;
        @Nullable CompoundTag read(long key) throws java.io.IOException;
        LevelChunkSection decode(CompoundTag tag);
        /** A cube as the generator makes it, adopted nowhere. */
        LevelChunkSection generate(int x, int y, int z);
        int skyTop(int x, int z);
        /** The biome at a surface block without generating its cube, or null if unknown. */
        @Nullable default Holder<Biome> biome(int x, int y, int z) { return null; }
        /** Server thread. A loaded cube, or null. */
        @Nullable Cube live(long key);
        /** Server thread. A column's known sky tops, or null. */
        @Nullable int[] liveTops(int cx, int cz);
        void onServerThread(Runnable task);
        boolean missingData(Throwable failure);
    }

    /** A server world's cubes, read only. */
    static World of(ServerCubeWorld world) {
        CubeGenerator generator = world.generator();
        return new World() {
            @Override public int lowestTop(int cx, int cz) { return generator.lowestSurface(cx, cz); }
            @Override public int highestTop(int cx, int cz) { return generator.highestSurface(cx, cz); }
            @Override public LongList savedIn(int minX, int maxX, int minZ, int maxZ) throws java.io.IOException { return world.storage().savedIn(minX, maxX, minZ, maxZ); }
            @Nullable @Override public CompoundTag read(long key) throws java.io.IOException { return world.storage().read(key); }
            @Override public LevelChunkSection decode(CompoundTag tag) { return world.codec().read(tag).section(); }
            @Override public LevelChunkSection generate(int x, int y, int z) { return generator.generate(x, y, z, new ArrayList<>(), new ArrayList<>(), new CubeExtras()); }
            @Override public int skyTop(int x, int z) { return generator.skyTopY(x, z); }
            @Nullable @Override public Holder<Biome> biome(int x, int y, int z) { return generator.biome(x, y, z); }
            @Nullable @Override public Cube live(long key) { return world.cubes.get(key); }
            @Nullable @Override public int[] liveTops(int cx, int cz) { return world.columnTops(cx, cz); }
            @Override public void onServerThread(Runnable task) { world.serverLevel().getServer().execute(task); }
            @Override public boolean missingData(Throwable failure) { return generator.missingData(failure); }
        };
    }

    /**
     * Any thread. The tile at cube column {@code cx}, {@code cz}: its 3x3 neighbourhood's cubes over the tile's range
     * (see {@link ZoomTiles}), at most {@code cap} cubes tall, or why not.
     */
    public static CompletableFuture<ZoomTileData> tile(ServerCubeWorld world, int cx, int cz, int cap) { return tile(of(world), cx, cz, cap); }

    static CompletableFuture<ZoomTileData> tile(World world, int cx, int cz, int cap) {
        return tile(world, cx, cz, cap, () -> false, () -> 0L, world::onServerThread).thenApply(SnapshotResult::data);
    }

    /**
     * Cancellable, revision-aware snapshot with a caller-supplied server-thread copy scheduler (so {@link ZoomServer}
     * can pace live copies under a strict per-tick time budget).
     */
    static CompletableFuture<SnapshotResult> tile(World world, int cx, int cz, int cap,
                                                  BooleanSupplier cancelled, LongSupplier revisionOnServer,
                                                  Consumer<Runnable> copyScheduler) {
        long start = System.nanoTime();
        CompletableFuture<SnapshotResult> out = new CompletableFuture<>();
        WORKERS.execute(() -> {
            if (cancelled.getAsBoolean()) { out.complete(cancelled(cx, cz, start)); return; }
            try {
                int[] range = range(world, cx, cz, cap, cancelled);
                if (cancelled.getAsBoolean()) { out.complete(cancelled(cx, cz, start)); return; }
                if (range == null) {
                    out.complete(new SnapshotResult(ZoomTileData.empty(cx, cz, 0, -1, ZoomTileData.Status.TALL, System.nanoTime() - start), 0L));
                    return;
                }
                copyScheduler.accept(() -> {
                    if (cancelled.getAsBoolean()) { out.complete(cancelled(cx, cz, start)); return; }
                    try {
                        long revision = revisionOnServer.getAsLong();
                        Live live = live(world, cx, cz, range, cap, revision);
                        WORKERS.execute(() -> {
                            if (cancelled.getAsBoolean()) { out.complete(cancelled(cx, cz, start)); return; }
                            try { out.complete(new SnapshotResult(finish(world, cx, cz, live, start, cancelled), live.revision)); }
                            catch (Throwable failure) { out.complete(new SnapshotResult(failed(world, cx, cz, failure, start), live.revision)); }
                        });
                    } catch (Throwable failure) { out.complete(new SnapshotResult(failed(world, cx, cz, failure, start), 0L)); }
                });
            } catch (Throwable failure) { out.complete(new SnapshotResult(failed(world, cx, cz, failure, start), 0L)); }
        });
        return out;
    }

    private static SnapshotResult cancelled(int cx, int cz, long start) {
        return new SnapshotResult(ZoomTileData.empty(cx, cz, 0, -1, ZoomTileData.Status.FAILED, System.nanoTime() - start), 0L);
    }

    private static ZoomTileData failed(World world, int cx, int cz, Throwable failure, long start) {
        boolean pending = CubePending.in(failure) != null || world.missingData(failure);
        if (!pending) Cubic.LOGGER.debug("Zoom patch tile {}, {} could not be had", cx, cz, failure);
        return ZoomTileData.empty(cx, cz, 0, -1, pending ? ZoomTileData.Status.PENDING : ZoomTileData.Status.FAILED, System.nanoTime() - start);
    }

    /** Whether a biome grows trees tall enough to need a second canopy cube when the cap allows. */
    static boolean tallCanopy(@Nullable Holder<Biome> biome) {
        return biome != null && (biome.is(BiomeTags.IS_FOREST) || biome.is(BiomeTags.IS_JUNGLE) || biome.is(BiomeTags.IS_TAIGA));
    }

    /** Worker. The generator's range for the tile, raised for tall-tree biomes (within cap) and edited cubes saved above it; null when it passes the cap. */
    @Nullable private static int[] range(World world, int cx, int cz, int cap, BooleanSupplier cancelled) throws java.io.IOException {
        int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
        boolean tallTrees = false;
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            if (cancelled.getAsBoolean()) return null;
            int x = cx + dx, z = cz + dz;
            int colLow = world.lowestTop(x, z), colHigh = world.highestTop(x, z);
            low = Math.min(low, colLow);
            high = Math.max(high, colHigh);
            if (!tallTrees && tallCanopy(world.biome((x << 4) + 8, colHigh, (z << 4) + 8))) tallTrees = true;
        }
        int[] range = ZoomTiles.range(low, high);
        if (ZoomTiles.tooTall(range, cap)) return null;
        if (tallTrees) {
            int[] taller = ZoomTiles.raise(range, range[1] + 1);
            if (!ZoomTiles.tooTall(taller, cap)) range = taller;
        }
        LongList saved = world.savedIn(cx - 1, cx + 1, cz - 1, cz + 1);
        for (int i = 0; i < saved.size(); i++) {
            if (cancelled.getAsBoolean()) return null;
            long key = saved.getLong(i);
            if (CubeKey.y(key) <= range[1]) continue;
            CompoundTag tag = world.read(key);
            if (tag == null || tag.getBoolean(CubeCodec.UNTOUCHED)) continue;
            LevelChunkSection decoded;
            try { decoded = world.decode(tag); }
            catch (RuntimeException unreadable) { continue; }
            if (decoded.hasOnlyAir()) continue;
            range = ZoomTiles.raise(range, CubeKey.y(key));
            if (ZoomTiles.tooTall(range, cap)) return null;
        }
        return range;
    }

    /** What the server thread copied: live cubes in range, optional live outside-range halo copies, known tops, and revision. */
    private record Live(int[] range, PalettedContainer<BlockState>[] states, PalettedContainerRO<Holder<Biome>>[] biomes,
                        int[][] tops, @Nullable PalettedContainer<BlockState>[] rawTopHalo,
                        @Nullable PalettedContainer<BlockState>[] rawBottomHalo, boolean tall, long revision) {}

    /** Server thread. Copies what the live world holds for the tile. */
    @SuppressWarnings("unchecked")
    private static Live live(World world, int cx, int cz, int[] range, int cap, long revision) {
        // Live edits above the range raise it, as saved ones do.
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            for (int y = range[1] + 1; y <= range[0] + cap; y++) {
                Cube cube = world.live(CubeKey.pack(cx + dx, y, cz + dz));
                if (cube != null && cube.edited && !cube.isEmpty()) range = ZoomTiles.raise(range, y);
            }
        }
        boolean tall = ZoomTiles.tooTall(range, cap);
        int height = tall ? 0 : range[1] - range[0] + 1;
        PalettedContainer<BlockState>[] states = new PalettedContainer[height * 9];
        PalettedContainerRO<Holder<Biome>>[] biomes = new PalettedContainerRO[height * 9];
        int[][] tops = new int[9][];
        PalettedContainer<BlockState>[] rawTop = null;
        PalettedContainer<BlockState>[] rawBottom = null;
        if (!tall) {
            for (int y = range[0]; y <= range[1]; y++) for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                Cube cube = world.live(CubeKey.pack(cx + dx, y, cz + dz));
                if (cube == null) continue;
                int i = ZoomTileData.index(range[0], y, dx, dz);
                states[i] = cube.section.getStates().copy();
                biomes[i] = copyBiomes(cube.section.getBiomes());
            }
            // Copy live outside-range halo cubes at maxY + 1 and minY - 1 (reduced to opacity+light on worker).
            int topY = range[1] + 1, bottomY = range[0] - 1;
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                int c = (dz + 1) * 3 + (dx + 1);
                Cube above = world.live(CubeKey.pack(cx + dx, topY, cz + dz));
                if (above != null && !above.isEmpty()) {
                    if (rawTop == null) rawTop = new PalettedContainer[9];
                    rawTop[c] = above.section.getStates().copy();
                }
                Cube below = world.live(CubeKey.pack(cx + dx, bottomY, cz + dz));
                if (below != null) {
                    if (rawBottom == null) rawBottom = new PalettedContainer[9];
                    rawBottom[c] = below.section.getStates().copy();
                }
                int[] known = world.liveTops(cx + dx, cz + dz);
                tops[c] = known == null ? null : known.clone();
            }
        }
        return new Live(range, states, biomes, tops, rawTop, rawBottom, tall, revision);
    }

    /** Worker. Reads or generates the cubes the live world did not hold, folds tops, hides interior ores, and reduces outside-range halos. */
    @SuppressWarnings("unchecked")
    private static ZoomTileData finish(World world, int cx, int cz, Live live, long start, BooleanSupplier cancelled) throws java.io.IOException {
        int[] range = live.range;
        if (live.tall) return ZoomTileData.empty(cx, cz, range[0], range[1], ZoomTileData.Status.TALL, System.nanoTime() - start);
        PalettedContainer<BlockState>[] states = live.states;
        PalettedContainerRO<Holder<Biome>>[] biomes = live.biomes;
        for (int y = range[0]; y <= range[1]; y++) for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            if (cancelled.getAsBoolean()) return ZoomTileData.empty(cx, cz, range[0], range[1], ZoomTileData.Status.FAILED, System.nanoTime() - start);
            int i = ZoomTileData.index(range[0], y, dx, dz);
            if (states[i] != null) continue;
            int x = cx + dx, z = cz + dz;
            LevelChunkSection section = null;
            CompoundTag tag = world.read(CubeKey.pack(x, y, z));
            if (tag != null) {
                try { section = world.decode(tag); }
                catch (RuntimeException unreadable) { section = null; }
            }
            if (section == null) section = world.generate(x, y, z);
            states[i] = section.getStates();
            biomes[i] = section.getBiomes();
        }
        int[][] tops = live.tops;
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            int c = (dz + 1) * 3 + (dx + 1);
            if (tops[c] != null) continue;
            int[] column = new int[256];
            int x0 = (cx + dx) << 4, z0 = (cz + dz) << 4;
            for (int b = 0; b < 256; b++) column[b] = world.skyTop(x0 + (b & 15), z0 + (b >> 4));
            fold(column, states, range, dx, dz);
            tops[c] = column;
        }
        int hidden = hide(states, range);
        // Reduce outside-range halo sections to opacity + block light ONLY (never real block ids).
        PalettedContainer<BlockState>[] topHalo = null;
        if (live.rawTopHalo != null) {
            topHalo = new PalettedContainer[9];
            for (int c = 0; c < 9; c++) {
                if (live.rawTopHalo[c] != null) topHalo[c] = ZoomReducedHalo.toSection(ZoomReducedHalo.encode(live.rawTopHalo[c]));
            }
        }
        PalettedContainer<BlockState>[] bottomHalo = null;
        if (live.rawBottomHalo != null) {
            bottomHalo = new PalettedContainer[9];
            for (int c = 0; c < 9; c++) {
                if (live.rawBottomHalo[c] != null) bottomHalo[c] = ZoomReducedHalo.toSection(ZoomReducedHalo.encode(live.rawBottomHalo[c]));
                else bottomHalo[c] = UNIFORM_STONE;
            }
        }
        return new ZoomTileData(cx, cz, range[0], range[1], ZoomTileData.Status.READY, states, biomes, tops,
                System.nanoTime() - start, hidden, topHalo, bottomHalo);
    }

    /** Raises a column's generated tops to the highest sky-blocking block its snapshot cubes hold (saved builds). */
    static void fold(int[] column, PalettedContainer<BlockState>[] states, int[] range, int dx, int dz) {
        for (int b = 0; b < 256; b++) {
            int bx = b & 15, bz = b >> 4;
            for (int y = range[1]; y >= range[0]; y--) {
                PalettedContainer<BlockState> cube = states[ZoomTileData.index(range[0], y, dx, dz)];
                if (cube == null) continue;
                int found = Integer.MIN_VALUE;
                for (int by = 15; by >= 0; by--) {
                    BlockState state = cube.get(bx, by, bz);
                    if (!state.isAir() && !state.propagatesSkylightDown(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)) { found = (y << 4) + by; break; }
                }
                if (found != Integer.MIN_VALUE) {
                    if (found > column[b]) column[b] = found;
                    break;
                }
            }
        }
    }

    private static final BlockState STONE = Blocks.STONE.defaultBlockState(), DEEPSLATE = Blocks.DEEPSLATE.defaultBlockState();

    /** The anti-xray filter over the whole 3x3 box the tile serves, halo included. */
    private static int hide(PalettedContainer<BlockState>[] states, int[] range) {
        int height = (range[1] - range[0] + 1) * 16;
        // The cubes come from the save or the generator as their own copies, but a live copy may share nothing: each is ours.
        return ZoomAntiXray.filter(new ZoomAntiXray.Box<BlockState>() {
            @Override public int width() { return 48; }
            @Override public int height() { return height; }
            @Override public int depth() { return 48; }
            @Nullable @Override public BlockState get(int x, int y, int z) {
                PalettedContainer<BlockState> cube = states[ZoomTileData.index(range[0], range[0] + (y >> 4), (x >> 4) - 1, (z >> 4) - 1)];
                return cube == null ? null : cube.get(x & 15, y & 15, z & 15);
            }
            @Override public void set(int x, int y, int z, BlockState value) {
                PalettedContainer<BlockState> cube = states[ZoomTileData.index(range[0], range[0] + (y >> 4), (x >> 4) - 1, (z >> 4) - 1)];
                if (cube != null) cube.getAndSetUnchecked(x & 15, y & 15, z & 15, value);
            }
        }, ZoomSource::occludes, state -> !state.isAir(), y -> (range[0] << 4) + y < 0 ? DEEPSLATE : STONE);
    }

    /** Copies a live section's biome container without flattening multi-biome palettes. */
    private static PalettedContainerRO<Holder<Biome>> copyBiomes(PalettedContainerRO<Holder<Biome>> biomes) {
        if (biomes instanceof PalettedContainer<Holder<Biome>> container) return container.copy();
        PalettedContainer<Holder<Biome>> copy = biomes.recreate();
        for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++) {
            copy.getAndSetUnchecked(x, y, z, biomes.get(x, y, z));
        }
        return copy;
    }

    /** Full-cube occlusion only: slabs, stairs, fences and fence gates leave blocks beside or under them visible. */
    static boolean occludes(BlockState state) { return state.isSolidRender(EmptyBlockGetter.INSTANCE, BlockPos.ZERO); }
}
