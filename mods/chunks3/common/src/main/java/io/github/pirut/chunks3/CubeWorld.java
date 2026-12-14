package io.github.pirut.chunks3;

import io.github.pirut.chunks3.platform.Platform;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;

/**
 * True-height block authority for one cubic Level, shared by the server and client sides.
 * The Level mixins route block reads, writes, block entities, light and height queries here,
 * so vanilla gameplay code runs unchanged at any Y. Only the owning thread may call it, except for
 * the block, biome and light reads a world made with shared reads answers from any thread.
 */
public abstract class CubeWorld {
    public static final BlockState UNLOADED = Blocks.VOID_AIR.defaultBlockState();
    /** Earth's surface spans about -11 km to +9 km; leave room for digging and building. */
    public static final int MIN_Y = -16384, MAX_Y = 16383;

    protected final Level level;
    protected final Thread owner;
    protected final Long2ObjectOpenHashMap<Cube> cubes = new Long2ObjectOpenHashMap<>();
    /** Per cube column: 256 sky tops, the highest Y in each block column that stops skylight. */
    protected final Long2ObjectOpenHashMap<int[]> tops = new Long2ObjectOpenHashMap<>();
    private final Map<BlockPos, CubeTicker> tickers = new HashMap<>();
    private Cube last;
    /** Where this dimension has skylight; see {@link SkylightPolicy}. */
    protected final SkylightPolicy skylight;
    /**
     * With shared reads, the loaded cubes and sky tops again, for block, biome and light reads from other
     * threads (Flywheel builds and relights the client's machines on its worker threads). The owner keeps
     * them in step with {@link #cubes} and {@link #tops}. A cube's blocks are read through {@link Cube#getShared},
     * which its writes can't tear; a column's tops are never changed once shared, only replaced ({@link #setTop}).
     * Null where only the owner reads.
     */
    @Nullable private final ConcurrentHashMap<Long, Cube> sharedCubes;
    @Nullable private final ConcurrentHashMap<Long, int[]> sharedTops;

    protected CubeWorld(@Nullable Level level) { this(level, false); }

    protected CubeWorld(@Nullable Level level, boolean sharedReads) { this(level, policyOf(level), sharedReads); }

    /** With an explicit skylight policy, as tests make one without a registered dimension. */
    protected CubeWorld(@Nullable Level level, SkylightPolicy skylight) { this(level, skylight, false); }

    protected CubeWorld(@Nullable Level level, SkylightPolicy skylight, boolean sharedReads) {
        this.level = level;
        this.owner = Thread.currentThread();
        this.skylight = skylight;
        this.sharedCubes = sharedReads ? new ConcurrentHashMap<>() : null;
        this.sharedTops = sharedReads ? new ConcurrentHashMap<>() : null;
    }

    private static SkylightPolicy policyOf(@Nullable Level level) {
        // Tests make cubic worlds with no level.
        if (level == null) return SkylightPolicy.DEFAULT;
        CubicDimension dimension = Cubic.dimension(level.dimension());
        return dimension == null ? SkylightPolicy.DEFAULT : dimension.skylight();
    }

    public Level level() { return level; }
    /** The dimension's skylight policy, the same on the client and the server. */
    public SkylightPolicy skylight() { return skylight; }
    public int loadedCubes() { return cubes.size(); }
    @Nullable public Cube cube(long key) { return cubes.get(key); }
    /** Owner-thread lookup with a one-entry cache; other threads see nothing loaded. */
    @Nullable public Cube cubeAtBlock(int x, int y, int z) {
        if (Thread.currentThread() != owner) return null;
        Cube cached = last;
        if (cached != null && cached.x == x >> 4 && cached.y == y >> 4 && cached.z == z >> 4) return cached;
        Cube found = cubes.get(CubeKey.ofBlock(x, y, z));
        if (found != null) last = found;
        return found;
    }
    public boolean isOwnerThread() { return Thread.currentThread() == owner; }
    /** Whether off-thread reads are enabled (implying copy-on-write {@link #columnTops} arrays). */
    public boolean sharedReads() { return sharedTops != null; }

    /** The cube at a block for a read, from any thread: the owner's own lookup, else the shared one (none without shared reads). */
    @Nullable protected Cube cubeForRead(int x, int y, int z) {
        if (Thread.currentThread() == owner) return cubeAtBlock(x, y, z);
        return sharedCubes == null ? null : sharedCubes.get(CubeKey.ofBlock(x, y, z));
    }
    public Iterable<Cube> cubes() { return cubes.values(); }

    /**
     * The loaded cubes that hold a block entity, kept as block entities come and go: the renderer drew them by
     * walking every loaded cube each frame, thousands of them, to find the few with a chest or a sign.
     */
    private final Long2ObjectOpenHashMap<Cube> holdingBlockEntities = new Long2ObjectOpenHashMap<>();
    public Iterable<Cube> cubesWithBlockEntities() { return holdingBlockEntities.values(); }

    /** Call after any change to a loaded cube's block entities. */
    protected final void blockEntitiesChanged(Cube cube) {
        if (cubes.get(cube.key) != cube) return;
        if (cube.blockEntities.isEmpty()) holdingBlockEntities.remove(cube.key);
        else holdingBlockEntities.put(cube.key, cube);
    }

    public static boolean inRange(int y) { return y >= MIN_Y && y <= MAX_Y; }

    /**
     * Metres per block at the equator of a world drawn as a Web Mercator map (see
     * {@link io.github.pirut.chunks3.gen.CubeGenerator#mercatorMetresPerBlock}), or 0 for one that is not, or before the
     * client is told.
     */
    public double mercatorMetresPerBlock() { return 0; }

    /**
     * Latitude in degrees of a block column, for weather mods' seasons: the generator's on the server, a Mercator
     * world's from its scale on the client, NaN where the world has none.
     */
    public double latitude(double x, double z) { return io.github.pirut.chunks3.gen.CubeGenerator.mercatorLatitude(mercatorMetresPerBlock(), z); }

    public BlockState getBlockState(BlockPos pos) {
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        if (Thread.currentThread() == owner) {
            Cube cube = cubeAtBlock(x, y, z);
            return cube == null ? UNLOADED : cube.get(x, y, z);
        }
        Cube cube = cubeForRead(x, y, z);
        return cube == null ? UNLOADED : cube.getShared(x, y, z);
    }
    public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
    public boolean isLoaded(BlockPos pos) { return cubeForRead(pos.getX(), pos.getY(), pos.getZ()) != null; }

    @Nullable public Holder<Biome> getNoiseBiome(int quartX, int quartY, int quartZ) {
        Cube cube = cubeForRead(quartX << 2, quartY << 2, quartZ << 2);
        return cube == null ? null : cube.section.getNoiseBiome(quartX & 3, quartY & 3, quartZ & 3);
    }

    // Sky tops -----------------------------------------------------------------------------------

    /** Sky top used before anything is known about a column, or {@link #UNKNOWN_TOP} when its terrain can't be had yet. */
    protected abstract int baselineTop(int x, int z);

    /**
     * A baseline top whose terrain can't be had yet, as when a data server is down: the column reads
     * as open sky for now and is worked out again the next time it is asked for, not kept.
     */
    protected static final int UNKNOWN_TOP = Integer.MIN_VALUE;

    protected int baseline(int x, int z) {
        int top = baselineTop(x, z);
        return top == UNKNOWN_TOP ? MIN_Y - 1 : underCeiling(top);
    }

    private boolean warnedCeiling;

    /**
     * A generated sky top, which under a policy's ceiling must be at or below it ({@link SkylightPolicy}). One above it
     * breaks that contract: rather than make the ceiling an opaque roof (or let terrain above it shade the band), the
     * column counts as having no top in the band, and the generator is named once in the log.
     */
    private int underCeiling(int top) {
        if (skylight.countsForTops(top)) return top;
        if (!warnedCeiling) {
            warnedCeiling = true;
            Cubic.LOGGER.warn("A generator's sky top {} is above its dimension's sky ceiling {}; its skyTopY must answer at or below the ceiling",
                    top, skylight.skyTopMaxY());
        }
        return MIN_Y - 1;
    }

    @Nullable public int[] columnTops(int cubeX, int cubeZ) { return tops.get(CubeKey.column(cubeX, cubeZ)); }

    protected int[] topsFor(int cubeX, int cubeZ) {
        long key = CubeKey.column(cubeX, cubeZ);
        int[] column = tops.get(key);
        if (column == null) {
            column = new int[256];
            int x0 = cubeX << 4, z0 = cubeZ << 4;
            boolean known = true;
            for (int i = 0; i < 256; i++) {
                int top = baselineTop(x0 + (i & 15), z0 + (i >> 4));
                if (top == UNKNOWN_TOP) { known = false; top = MIN_Y - 1; }
                column[i] = underCeiling(top);
            }
            if (known) putTops(key, column);
        }
        return column;
    }

    /** Stores a column's tops, for other threads' reads too; returns the ones it replaced. */
    @Nullable protected int[] putTops(long column, int[] values) {
        if (sharedTops != null) sharedTops.put(column, values);
        return tops.put(column, values);
    }

    protected void clearTops() {
        tops.clear();
        if (sharedTops != null) sharedTops.clear();
    }

    /** Highest Y in this column that blocks skylight. */
    public int skyTop(int x, int z) {
        long key = CubeKey.column(x >> 4, z >> 4);
        int[] column = Thread.currentThread() == owner ? tops.get(key) : sharedTops == null ? null : sharedTops.get(key);
        return column == null ? baseline(x, z) : column[(z & 15) << 4 | (x & 15)];
    }

    /**
     * Highest Y in this column that a vanilla heightmap of this type would hold: from the sky top
     * down through loaded cubes, so MOTION_BLOCKING_NO_LEAVES finds the ground under a canopy.
     * Stops at the sky top when the cubes below are unknown or the scan runs long (deep water).
     */
    public int heightTop(Heightmap.Types type, int x, int z) {
        int top = skyTop(x, z);
        Predicate<BlockState> counts = type.isOpaque();
        for (int y = top, limit = top - 256; y > limit; y--) {
            Cube cube = cubeAtBlock(x, y, z);
            if (cube == null) return top;
            if (counts.test(cube.get(x, y, z))) return y;
        }
        return top;
    }

    /**
     * As {@link #heightTop(Heightmap.Types, int, int)}, but only within {@code minY..maxY}, such as one band of a world
     * stacked from several: the highest block from {@code maxY} down to {@code minY} that a vanilla heightmap of this
     * type would hold, read from loaded cubes (unloaded cubes count as empty), or {@code minY - 1} when there is none.
     * Independent of the sky tops, so terrain above the band never shows through. Owner thread only.
     */
    public int heightTop(Heightmap.Types type, int x, int z, int minY, int maxY) {
        Predicate<BlockState> counts = type.isOpaque();
        for (int y = maxY; y >= minY; ) {
            int floor = Math.max(minY, y & ~15);
            Cube cube = cubeAtBlock(x, y, z);
            if (cube == null || cube.isEmpty()) { y = floor - 1; continue; }
            for (; y >= floor; y--) if (counts.test(cube.get(x, y, z))) return y;
        }
        return minY - 1;
    }

    public boolean blocksSky(BlockState state, BlockPos pos) {
        if (state.isAir()) return false;
        Boolean known = BLOCKS_SKY.get(state);
        if (known != null) return known;
        boolean blocks = !state.propagatesSkylightDown(level, pos);
        BLOCKS_SKY.put(state, blocks);
        return blocks;
    }

    /**
     * Asked once a block state. For a state Minecraft keeps no answer for (one whose shape can change), each asking goes
     * through its cache of whole-block shapes, which is behind one lock: the server thread stood in line there behind
     * the workers for seconds. A state's answer does not change with its place.
     */
    private static final Map<BlockState, Boolean> BLOCKS_SKY = new ConcurrentHashMap<>();

    /** Called when a column's top changed. */
    protected void topChanged(int x, int z, int oldTop, int top) {}

    protected void setTop(int x, int z, int top) {
        int[] column = topsFor(x >> 4, z >> 4);
        int i = (z & 15) << 4 | (x & 15);
        int old = column[i];
        if (old == top) return;
        if (sharedTops != null) {
            // Other threads may hold this array: they get a changed copy, published whole, never an edit in place.
            column = column.clone();
            column[i] = top;
            putTops(CubeKey.column(x >> 4, z >> 4), column);
        } else {
            column[i] = top;
        }
        topChanged(x, z, old, top);
    }

    /** First sky-blocking Y at or below {@code y}; an unloaded cube counts as solid. */
    protected int scanDown(int x, int y, int z) {
        // Blocks above the policy's ceiling never count for tops. Under a policy the scan goes on to the skylight's floor
        // (while cubes are loaded), so opening a roof over a tall band leaves no top in the air; otherwise 512 blocks.
        y = Math.min(y, skylight.skyTopMaxY());
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int limit = skylight.isDefault() ? y - 512 : (int) Math.max(MIN_Y - 1L, Math.min(y - 512L, skylight.skyMinY() - 1L));
        for (; y > limit; y--) {
            Cube cube = cubeAtBlock(x, y, z);
            if (cube == null) {
                if (skylight.isDefault()) return y;
                // Under a policy an unloaded cube is not a roof. The generated top stops the scan only when it lies in
                // the unloaded stretch being looked through; otherwise that stretch is looked through, to whatever lies
                // below (a generated top above it, in cubes already scanned, has been dug away). A build saved in it is
                // folded in when it loads.
                int floor = y & ~15, generated = baseline(x, z);
                if (generated >= floor && generated <= y) return generated;
                y = floor;
                continue;
            }
            BlockState state = cube.get(x, y, z);
            if (blocksSky(state, pos.set(x, y, z))) return y;
        }
        return y;
    }

    /** Fold a newly present cube into its column's sky tops. */
    protected void refreshTops(Cube cube) {
        int x0 = cube.x << 4, y0 = cube.y << 4, z0 = cube.z << 4;
        // A cube wholly above the policy's ceiling never shades anything.
        if (!skylight.countsForTops(y0)) return;
        int[] column = topsFor(cube.x, cube.z);
        int y1 = Math.min(y0 + 15, skylight.skyTopMaxY());
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        boolean empty = cube.isEmpty();
        for (int i = 0; i < 256; i++) {
            int top = column[i];
            if (top > y0 + 15) continue;
            int x = x0 + (i & 15), z = z0 + (i >> 4), highest = Integer.MIN_VALUE;
            if (!empty) for (int y = y1; y >= y0; y--) {
                if (blocksSky(cube.get(x, y, z), pos.set(x, y, z))) { highest = y; break; }
            }
            if (highest > top) setTop(x, z, highest);
            else if (top >= y0) setTop(x, z, highest != Integer.MIN_VALUE ? highest : scanDown(x, y0 - 1, z));
        }
    }

    protected void updateTop(BlockPos pos, BlockState state) {
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        if (!skylight.countsForTops(y)) return;
        int top = skyTop(x, z);
        boolean blocks = blocksSky(state, pos);
        if (blocks && y > top) setTop(x, z, y);
        else if (!blocks && y == top) setTop(x, z, scanDown(x, y - 1, z));
    }

    public int getBrightness(LightLayer layer, BlockPos pos) {
        if (layer != LightLayer.SKY) return 0;
        int y = pos.getY();
        return skylight.hasSkylight(y) && y > skyTop(pos.getX(), pos.getZ()) ? 15 : 0;
    }
    public int getRawBrightness(BlockPos pos, int skyDarken) {
        return Math.max(getBrightness(LightLayer.SKY, pos) - skyDarken, getBrightness(LightLayer.BLOCK, pos));
    }

    /** Mirrors LevelChunk.setBlockState. Returns the replaced state, or null when nothing changed. */
    @Nullable public BlockState setBlockState(BlockPos pos, BlockState state, boolean moving) { return setBlockState(pos, state, moving, true); }

    /** As above; {@code place} false skips the new state's onPlace, as WorldEdit asks with block updates off. */
    @Nullable public BlockState setBlockState(BlockPos pos, BlockState state, boolean moving, boolean place) {
        Cube cube = cubeAtBlock(pos.getX(), pos.getY(), pos.getZ());
        if (cube == null) return null;
        int lx = pos.getX() & 15, ly = pos.getY() & 15, lz = pos.getZ() & 15;
        BlockState old = cube.set(lx, ly, lz, state, true);
        if (old == state) return null;
        Block block = state.getBlock();
        cube.markModified();
        cube.reshaped = true;
        updateTop(pos, state);
        onStateStored(cube, pos, old, state);
        boolean hadEntity = old.hasBlockEntity();
        if (!level.isClientSide) old.onRemove(level, pos, state, moving);
        else if (!old.is(block) && hadEntity) removeBlockEntity(pos);
        if (!cube.section.getBlockState(lx, ly, lz).is(block)) return null;
        if (place && !level.isClientSide && !Platform.INSTANCE.capturingSnapshots(level)) state.onPlace(level, pos, old, moving);
        if (state.hasBlockEntity()) {
            BlockEntity existing = getBlockEntity(pos, false);
            if (existing != null && !existing.isValidBlockState(state)) { removeBlockEntity(pos); existing = null; }
            if (existing == null) {
                BlockEntity created = ((EntityBlock) block).newBlockEntity(pos, state);
                if (created != null) addAndRegisterBlockEntity(created);
            } else {
                existing.setBlockState(state);
                updateTicker(existing);
            }
        }
        return old;
    }

    /** Hook for derived data (sky tops, meshes) after a state lands in storage. */
    protected void onStateStored(Cube cube, BlockPos pos, BlockState old, BlockState state) {}

    /**
     * Mirrors Level.markAndNotifyBlock without the chunk ticking-status gate. sendBlockUpdated still
     * runs vanilla path recomputation; its chunk broadcast is routed to {@link #blockChanged}.
     */
    public void markAndNotify(BlockPos pos, BlockState old, BlockState state, int flags, int depth) {
        BlockState now = getBlockState(pos);
        if (now != state) return;
        if (old != now) level.setBlocksDirty(pos, old, now);
        if ((flags & 2) != 0 && (!level.isClientSide || (flags & 4) == 0)) level.sendBlockUpdated(pos, old, state, flags);
        if ((flags & 1) != 0) {
            level.blockUpdated(pos, old.getBlock());
            if (!level.isClientSide && state.hasAnalogOutputSignal()) level.updateNeighbourForOutputSignal(pos, state.getBlock());
        }
        if ((flags & 16) == 0 && depth > 0) {
            int neighbourFlags = flags & -34;
            old.updateIndirectNeighbourShapes(level, pos, neighbourFlags, depth - 1);
            state.updateNeighbourShapes(level, pos, neighbourFlags, depth - 1);
            state.updateIndirectNeighbourShapes(level, pos, neighbourFlags, depth - 1);
        }
        level.onBlockStateChange(pos, old, now);
        Platform.INSTANCE.onBlockStateChange(state, level, pos, old);
    }

    /**
     * For mods that rewrite a cube's block storage in place, such as AE2 spatial storage swapping a
     * whole region: fold the new contents into the sky tops and the save, then {@link #onRewritten}.
     */
    public void rewritten(Cube cube) {
        cube.markModified();
        cube.reshaped = true;
        refreshTops(cube);
        onRewritten(cube);
    }

    /** Hook after {@link #rewritten}: refresh light and what clients hold. */
    protected void onRewritten(Cube cube) {}

    /** Replaces the chunk holder broadcast: tell watchers that this position changed. */
    public abstract void blockChanged(BlockPos pos);

    // Block entities -------------------------------------------------------------------------

    @Nullable public BlockEntity getBlockEntity(BlockPos pos, boolean create) {
        Cube cube = cubeAtBlock(pos.getX(), pos.getY(), pos.getZ());
        if (cube == null) return null;
        BlockEntity entity = cube.blockEntities.get(pos);
        if (entity != null && entity.isRemoved()) { cube.blockEntities.remove(pos); blockEntitiesChanged(cube); blockEntityRemoved(entity); entity = null; }
        if (entity == null && create) {
            BlockState state = cube.get(pos.getX(), pos.getY(), pos.getZ());
            if (state.hasBlockEntity()) {
                entity = ((EntityBlock) state.getBlock()).newBlockEntity(pos.immutable(), state);
                if (entity != null) addAndRegisterBlockEntity(entity);
            }
        }
        return entity;
    }

    public void addAndRegisterBlockEntity(BlockEntity entity) {
        if (!setBlockEntity(entity)) return;
        updateTicker(entity);
        Platform.INSTANCE.addFreshBlockEntities(level, List.of(entity));
    }

    /** Mirrors LevelChunk.setBlockEntity. */
    public boolean setBlockEntity(BlockEntity entity) {
        BlockPos pos = entity.getBlockPos();
        Cube cube = cubeAtBlock(pos.getX(), pos.getY(), pos.getZ());
        if (cube == null) return false;
        BlockState state = cube.get(pos.getX(), pos.getY(), pos.getZ());
        if (!state.hasBlockEntity()) return false;
        if (state != entity.getBlockState()) {
            if (!entity.getType().isValid(state)) return false;
            entity.setBlockState(state);
        }
        entity.setLevel(level);
        entity.clearRemoved();
        BlockEntity previous = cube.blockEntities.put(pos.immutable(), entity);
        blockEntitiesChanged(cube);
        if (previous != null && previous != entity) { previous.setRemoved(); Platform.INSTANCE.removedBlockEntity(previous); blockEntityRemoved(previous); }
        cube.markModified();
        blockEntityStored(entity);
        return true;
    }

    /** A block entity was stored in a cube, as LevelChunk.setBlockEntity stores one; also when it replaced another. */
    protected void blockEntityStored(BlockEntity entity) {}

    /** A block entity left its cube: unloaded with the cube, removed from its block, or replaced by another. */
    protected void blockEntityRemoved(BlockEntity entity) {}

    public void removeBlockEntity(BlockPos pos) {
        Cube cube = cubeAtBlock(pos.getX(), pos.getY(), pos.getZ());
        if (cube != null) {
            BlockEntity removed = cube.blockEntities.remove(pos);
            blockEntitiesChanged(cube);
            if (removed != null) { removed.setRemoved(); Platform.INSTANCE.removedBlockEntity(removed); blockEntityRemoved(removed); cube.markModified(); }
        }
        CubeTicker ticker = tickers.remove(pos);
        if (ticker != null) ticker.retired = true;
    }

    /**
     * Called from Level.blockEntityChanged so edited inventories reach the save. The carrier chunk
     * there is marked unsaved too, as vanilla marks its chunk: mods keep data in chunk attachments
     * and change it in place, trusting setChanged to save it (Create Ore Excavation's veins).
     */
    public void blockEntityChanged(BlockPos pos) {
        Cube cube = cubeAtBlock(pos.getX(), pos.getY(), pos.getZ());
        if (cube != null) cube.markModified();
        carrierChanged(level == null ? null : level.getChunkSource(), pos);
    }

    /** Marks the carrier chunk at a block unsaved, if it is loaded; never loads one. */
    static void carrierChanged(@Nullable net.minecraft.world.level.chunk.ChunkSource chunks, BlockPos pos) {
        net.minecraft.world.level.chunk.ChunkAccess carrier = chunks == null ? null : chunks.getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (carrier != null) carrier.setUnsaved(true);
    }

    @SuppressWarnings("unchecked")
    protected <T extends BlockEntity> void updateTicker(T entity) {
        BlockEntityTicker<T> ticker = entity.getBlockState().getTicker(level, (BlockEntityType<T>) entity.getType());
        BlockPos pos = entity.getBlockPos();
        CubeTicker previous = tickers.remove(pos);
        if (previous != null) previous.retired = true;
        if (ticker == null) return;
        CubeTicker bound = new CubeTicker(entity, (BlockEntityTicker<BlockEntity>) (Object) ticker);
        tickers.put(pos.immutable(), bound);
        level.addBlockEntityTicker(bound);
    }

    /** Drop a cube from memory; its block entities stop ticking. */
    protected void forget(Cube cube) {
        cubes.remove(cube.key);
        if (holdingBlockEntities.get(cube.key) == cube) holdingBlockEntities.remove(cube.key);
        if (sharedCubes != null) sharedCubes.remove(cube.key, cube);
        last = null;
        for (BlockEntity entity : new ArrayList<>(cube.blockEntities.values())) {
            CubeTicker ticker = tickers.remove(entity.getBlockPos());
            if (ticker != null) ticker.retired = true;
            Platform.INSTANCE.onChunkUnloaded(entity);
            entity.setRemoved();
            blockEntityRemoved(entity);
        }
    }

    /** Insert a ready cube and bring its block entities to life. */
    protected void adopt(Cube cube) {
        // Published before the old one goes, so other threads never find the cube missing; forget only unmaps its own.
        if (sharedCubes != null) sharedCubes.put(cube.key, cube);
        Cube previous = cubes.get(cube.key);
        if (previous != null && previous != cube) forget(previous);
        cubes.put(cube.key, cube);
        blockEntitiesChanged(cube);
        last = null;
        List<BlockEntity> fresh = new ArrayList<>(cube.blockEntities.values());
        for (BlockEntity entity : fresh) { entity.setLevel(level); entity.clearRemoved(); updateTicker(entity); }
        if (!fresh.isEmpty()) Platform.INSTANCE.addFreshBlockEntities(level, fresh);
    }

    final class CubeTicker implements TickingBlockEntity {
        private final BlockEntity entity;
        private final BlockEntityTicker<BlockEntity> ticker;
        boolean retired;
        CubeTicker(BlockEntity entity, BlockEntityTicker<BlockEntity> ticker) { this.entity = entity; this.ticker = ticker; }
        @Override public void tick() {
            if (retired || entity.isRemoved() || !entity.hasLevel()) return;
            BlockPos pos = entity.getBlockPos();
            if (level instanceof ServerLevel server && !server.shouldTickBlocksAt(pos)) return;
            BlockState state = getBlockState(pos);
            if (entity.getType().isValid(state)) ticker.tick(level, pos, state, entity);
        }
        @Override public boolean isRemoved() { return retired || entity.isRemoved(); }
        @Override public BlockPos getPos() { return entity.getBlockPos(); }
        @Override public String getType() { return String.valueOf(BlockEntityType.getKey(entity.getType())); }
    }
}
