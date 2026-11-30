package io.github.pirut.axismundi.gen;

import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.chunks3.far.Far;
import io.github.pirut.chunks3.far.FarOverlay;
import io.github.pirut.chunks3.gen.FarColumn;
import io.github.pirut.chunks3.gen.FarFeatures;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.LongAdder;
import javax.annotation.Nullable;
import java.util.function.BooleanSupplier;
import net.minecraft.core.Holder;
import net.minecraft.core.IdMap;
import net.minecraft.core.Registry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;

/**
 * Pure-noise far-LOD column builder for Axis Mundi (S7, S8, S9, design §1.6 & §2.4).
 *
 * <ul>
 *   <li>Never extracts source chunks or touches {@link SourceLayerExtractor}.</li>
 *   <li>Samples Overworld solid ground ({@code OCEAN_FLOOR_WG}) and fluid surface separately from a
 *       single {@link ChunkGenerator#getBaseColumn} noise column (S9) and shares world-aligned
 *       samples across columns and LOD levels in a synchronized bounded LRU cache (S7, N1):
 *       LOD 1–2 use 4 world-aligned corners + 1 interior center with C⁰ 4-triangle barycentric
 *       interpolation (~2 new exact samples/column in a frontier sweep, preserving interior islands
 *       at LOD 2, N3); LOD 3–8 use 2×2 world-aligned corners with bilinear interpolation (~1 new
 *       exact sample/column). All LODs interpolate shorelines using local weighted water samples
 *       rather than a single tile-wide water height (N3), and the shared height cache is a synchronized
 *       bounded LRU ({@link LinkedHashMap} with {@code accessOrder = true}) enforcing an exact
 *       capacity bound with zero races (N1).</li>
 *   <li>Emits End silhouettes strictly at LOD 1–4 ({@code step <= 16}) where every End voxel
 *       ({@code y0 >= 656}) remains strictly at or above {@link AxisBands#END_MIN_Y} (640) even
 *       after the column's per-cell vertical drop; omits End geometry cleanly at LOD 5–8 where
 *       coarse voxels cannot represent the floating End slab without dipping into the transition (S8).</li>
 *   <li>Omits Nether and Lower Transition completely (no far voxels below {@link AxisBands#OVERWORLD_MIN_Y}).</li>
 *   <li>Respects {@link Far#MAX_SECTIONS} (64) and keeps intermediate empty sky sections {@code null}.</li>
 * </ul>
 */
public final class AxisFarColumn {
    public static final int MAIN_END_ISLAND_RADIUS = 160;
    public static final int OUTER_END_START_RADIUS = 960;
    private static final long MAIN_END_R2 = (long) MAIN_END_ISLAND_RADIUS * MAIN_END_ISLAND_RADIUS;
    private static final long OUTER_END_R2 = (long) OUTER_END_START_RADIUS * OUTER_END_START_RADIUS;

    public static final int END_SAMPLE_MIN_Y = 16;
    public static final int END_SAMPLE_MAX_Y = 80;
    public static final int END_SAMPLE_STEP = 8;
    private static final int END_SAMPLE_COUNT = ((END_SAMPLE_MAX_Y - END_SAMPLE_MIN_Y) / END_SAMPLE_STEP) + 1; // 9
    /**
     * Highest LOD level where End silhouettes are emitted (S8). At level 4 ({@code step = 16}),
     * the lowest End sample ({@code Y = 656}) maps to {@code y0 = 656} and max vertical drop is
     * strictly {@code < 16}, so rendered End geometry never dips below {@link AxisBands#END_MIN_Y} (640).
     * At level >= 5 ({@code step >= 32}), coarse voxels and shared drops bleed into the transition,
     * so End geometry is cleanly omitted.
     */
    public static final int MAX_END_LOD_LEVEL = 4;

    /**
     * Overworld height window for {@link ChunkGenerator#getBaseColumn} (24..271, height 248 = 31*8):
     * covers deep ocean floors down to Y=24 and jagged mountain peaks up to Y=271 while skipping
     * empty sky (272..319) and subterranean deepslate below Y=24.
     */
    private static final int FAR_OW_MIN_Y = 24;
    private static final int FAR_OW_HEIGHT = 248;
    private static final LevelHeightAccessor FAR_OVERWORLD_HEIGHTS =
            LevelHeightAccessor.create(FAR_OW_MIN_Y, FAR_OW_HEIGHT);

    private static final int HEIGHT_CACHE_CAPACITY = 65536;

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState GRASS = Blocks.GRASS_BLOCK.defaultBlockState();
    private static final BlockState DIRT = Blocks.DIRT.defaultBlockState();
    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    private static final BlockState SAND = Blocks.SAND.defaultBlockState();
    private static final BlockState RED_SAND = Blocks.RED_SAND.defaultBlockState();
    private static final BlockState SNOW_BLOCK = Blocks.SNOW_BLOCK.defaultBlockState();
    private static final BlockState MYCELIUM = Blocks.MYCELIUM.defaultBlockState();
    private static final BlockState PODZOL = Blocks.PODZOL.defaultBlockState();
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();
    private static final BlockState ICE = Blocks.ICE.defaultBlockState();
    private static final BlockState END_STONE = Blocks.END_STONE.defaultBlockState();

    private final MinecraftServer server;
    private final IdMap<Holder<Biome>> biomeIds;
    private final Holder<Biome> plainsBiome;
    private final Holder<Biome> endBiome;
    private final int seaLevel;

    /** Synchronized bounded LRU cache mapping (wx, wz) -> packed (waterY << 32) | (solidY & 0xFFFFFFFFL) (N1). */
    private final HeightCache heightCache = new HeightCache(HEIGHT_CACHE_CAPACITY);
    private final LongAdder exactSampleCount = new LongAdder();

    public AxisFarColumn(MinecraftServer server, Registry<Biome> biomeRegistry, int seaLevel) {
        this.server = server;
        this.biomeIds = biomeRegistry.asHolderIdMap();
        this.plainsBiome = biomeRegistry.getHolderOrThrow(Biomes.PLAINS);
        this.endBiome = biomeRegistry.getHolderOrThrow(Biomes.THE_END);
        this.seaLevel = seaLevel;
    }

    /** Clears the world-aligned height sample cache (called on close and by cold benchmarks). */
    public void clearCache() {
        heightCache.clear();
    }


    /** Returns total exact {@code getBaseColumn} evaluations performed since creation or reset. */
    public long exactSampleCount() {
        return exactSampleCount.sum();
    }

    /** Resets the exact sample counter (for tests and benchmarks). */
    public void resetExactSampleCount() {
        exactSampleCount.reset();
    }

    /** Zero-allocation mutable context for sparse End density queries. */
    private static final class MutablePointContext implements DensityFunction.FunctionContext {
        int x, y, z;

        void set(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        @Override public int blockX() { return x; }
        @Override public int blockY() { return y; }
        @Override public int blockZ() { return z; }
    }

    public void fill(int level, int columnX, int columnZ, FarColumn out) {
        fill(level, columnX, columnZ, out, () -> false);
    }

    @SuppressWarnings("unchecked")
    public void fill(int level, int columnX, int columnZ, FarColumn out, BooleanSupplier cancelled) {
        if (cancelled.getAsBoolean()) return;
        out.packet = null;
        out.sections.clear();

        ServerLevel overworld = AxisWorlds.sourceOverworld(server);
        if (overworld == null) return;

        int step = 1 << level;
        int width = Far.SIZE * step;
        int baseX = columnX * width;
        int baseZ = columnZ * width;
        int half = step >> 1;

        ChunkGenerator owGen = overworld.getChunkSource().getGenerator();
        RandomState owRandom = overworld.getChunkSource().randomState();

        // 1. Sample Overworld solid ground and fluid surface at world-aligned coordinates (S7, S9, N3).
        // Adjacent columns and coarser LODs share corners directly via the atomic two-generation cache.
        int[] heights = new int[256];
        int[] waters = new int[256];
        if (!sampleOverworldGrid(
                level, baseX, baseZ, width,
                (wx, wz) -> sampleOverworldColumn(owGen, owRandom, wx, wz),
                cancelled, heights, waters)) {
            return;
        }
        int minH = Integer.MAX_VALUE;
        int maxH = Integer.MIN_VALUE;
        for (int cell = 0; cell < 256; cell++) {
            int h = heights[cell];
            int waterY = waters[cell];
            if (h < minH) minH = h;
            int surface = waterY != Integer.MIN_VALUE ? waterY : h;
            if (surface > maxH) maxH = surface;
        }

        // Sample 4x4 biome quarters (only 16 pure-noise lookups per column).
        Holder<Biome>[] quarterBiomes = new Holder[16];
        BlockState[] quarterTop = new BlockState[16];
        BlockState[] quarterUnder = new BlockState[16];
        boolean[] quarterFrozen = new boolean[16];
        for (int qz = 0; qz < 4; qz++) {
            int lz = (qz << 2) + 2;
            int wz = baseZ + lz * step + half;
            for (int qx = 0; qx < 4; qx++) {
                int lx = (qx << 2) + 2;
                int wx = baseX + lx * step + half;
                int qi = (qz << 2) | qx;
                int cell = (lz << 4) | lx;
                int sampleY = waters[cell] != Integer.MIN_VALUE ? waters[cell] : Math.max(heights[cell], seaLevel);
                Holder<Biome> b = overworld.getUncachedNoiseBiome(wx >> 2, sampleY >> 2, wz >> 2);
                quarterBiomes[qi] = b != null ? b : plainsBiome;
                quarterTop[qi] = surfaceTopForBiome(quarterBiomes[qi], sampleY);
                quarterUnder[qi] = surfaceUnderForBiome(quarterBiomes[qi]);
                quarterFrozen[qi] = isFrozenWaterBiome(quarterBiomes[qi]);
            }
        }

        // 2. Sparsely sample End silhouettes ONLY at LOD 1..4 (S8) when intersecting r <= 160 or r >= 960.
        short[] endMasks = null;
        boolean hasEnd = false;
        int maxEndWorldY = Integer.MIN_VALUE;

        if (level <= MAX_END_LOD_LEVEL && columnIntersectsEndRegions(baseX, baseZ, width)) {
            ServerLevel end = AxisWorlds.sourceEnd(server);
            if (end != null) {
                DensityFunction endDensity = end.getChunkSource().randomState().router().finalDensity();
                MutablePointContext ctx = new MutablePointContext();
                endMasks = new short[256];
                for (int lz = 0; lz < 16; lz += 2) {
                    if (cancelled.getAsBoolean()) return;
                    long wz = baseZ + (long) (lz + 1) * step;
                    long wz2 = wz * wz;
                    int row0 = lz << 4;
                    int row1 = (lz + 1) << 4;
                    for (int lx = 0; lx < 16; lx += 2) {
                        long wx = baseX + (long) (lx + 1) * step;
                        long r2 = wx * wx + wz2;
                        // Skip the void ring (160 < r < 960) completely.
                        if (r2 > MAIN_END_R2 && r2 < OUTER_END_R2) continue;

                        int mask = 0;
                        for (int i = 0; i < END_SAMPLE_COUNT; i++) {
                            int yEnd = END_SAMPLE_MIN_Y + i * END_SAMPLE_STEP;
                            ctx.set((int) wx, yEnd, (int) wz);
                            if (endDensity.compute(ctx) > 0.0) {
                                mask |= (1 << i);
                                int worldTop = AxisBands.END_OFFSET + yEnd + (END_SAMPLE_STEP - 1);
                                if (worldTop > maxEndWorldY) maxEndWorldY = worldTop;
                            }
                        }
                        if (mask != 0) {
                            short sm = (short) mask;
                            endMasks[row0 | lx] = sm;
                            endMasks[row0 | (lx + 1)] = sm;
                            endMasks[row1 | lx] = sm;
                            endMasks[row1 | (lx + 1)] = sm;
                            hasEnd = true;
                        }
                    }
                }
            }
        }

        // 3. Compute section range strictly within Far.MAX_SECTIONS (64).
        int highestY = hasEnd ? Math.max(maxH, maxEndWorldY) : maxH;
        int bottom = Math.floorDiv(minH - step, width);
        int highest = Math.floorDiv(highestY, width);
        bottom = Math.max(bottom, highest - Far.MAX_SECTIONS + 1);
        int sectionCount = Math.max(1, highest - bottom + 1);
        int baseY = bottom * width;
        out.bottom = bottom;

        for (int lz = 0; lz < 16; lz++) {
            int row = lz << 4;
            for (int lx = 0; lx < 16; lx++) {
                int cell = row | lx;
                out.drops[cell] = computeDrop(heights[cell], waters[cell], baseY, step);
            }
        }

        // 4. Populate sections (null for intermediate all-air sections between Overworld and End).
        int owMaxSec = Math.floorDiv(maxH, width) - bottom;
        int endMinSec = hasEnd ? Math.floorDiv(AxisBands.END_OFFSET + END_SAMPLE_MIN_Y, width) - bottom : Integer.MAX_VALUE;
        int endMaxSec = hasEnd ? Math.floorDiv(maxEndWorldY, width) - bottom : Integer.MIN_VALUE;
        long minEndRenderedUnits = (long) AxisBands.END_MIN_Y * Far.DROP_UNIT;

        for (int s = 0; s < sectionCount; s++) {
            if (cancelled.getAsBoolean()) return;
            boolean inOw = s <= owMaxSec;
            boolean inEnd = hasEnd && s >= endMinSec && s <= endMaxSec;
            if (!inOw && !inEnd) {
                out.sections.add(null);
                continue;
            }

            PalettedContainer<Holder<Biome>> biomeContainer = inOw
                    ? buildQuarterBiomes(quarterBiomes)
                    : new PalettedContainer<>(biomeIds, endBiome, PalettedContainer.Strategy.SECTION_BIOMES);
            LevelChunkSection section = new LevelChunkSection(
                    new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, AIR, PalettedContainer.Strategy.SECTION_STATES),
                    biomeContainer);

            int sy0 = (bottom + s) * width;
            int sy1 = sy0 + width - 1;

            if (inOw) {
                for (int lz = 0; lz < 16; lz++) {
                    int row = lz << 4;
                    int qz = lz >> 2;
                    for (int lx = 0; lx < 16; lx++) {
                        int cell = row | lx;
                        int h = heights[cell];
                        int waterY = waters[cell];
                        int qi = (qz << 2) | (lx >> 2);
                        boolean submerged = waterY != Integer.MIN_VALUE && waterY > h;
                        BlockState underState = quarterUnder[qi];
                        BlockState topState = submerged ? underState : (h > 136 ? STONE : quarterTop[qi]);
                        boolean frozen = quarterFrozen[qi];

                        for (int ly = 0; ly < 16; ly++) {
                            int y0 = sy0 + ly * step;
                            BlockState state = overworldVoxel(h, waterY, y0, step, topState, underState, frozen);
                            if (state != AIR) {
                                section.setBlockState(lx, ly, lz, state, false);
                            }
                        }
                    }
                }
            }

            if (inEnd && endMasks != null) {
                for (int lz = 0; lz < 16; lz++) {
                    int row = lz << 4;
                    for (int lx = 0; lx < 16; lx++) {
                        int cell = row | lx;
                        int mask = endMasks[cell] & 0xFFFF;
                        if (mask == 0) continue;
                        int dropUnits = out.drops[cell] & 0xFFFF;
                        for (int i = 0; i < END_SAMPLE_COUNT; i++) {
                            if ((mask & (1 << i)) == 0) continue;
                            int spanMinY = AxisBands.END_OFFSET + END_SAMPLE_MIN_Y + i * END_SAMPLE_STEP;
                            int spanMaxY = spanMinY + END_SAMPLE_STEP - 1;
                            if (spanMaxY < sy0 || spanMinY > sy1) continue;

                            int lyMin = Math.max(0, Math.floorDiv(spanMinY - sy0, step));
                            int lyMax = Math.min(15, Math.floorDiv(spanMaxY - sy0, step));
                            for (int ly = lyMin; ly <= lyMax; ly++) {
                                int y0 = sy0 + ly * step;
                                // S8 guard: never place an End voxel whose rendered bottom dips below END_MIN_Y (640).
                                if ((long) y0 * Far.DROP_UNIT - dropUnits < minEndRenderedUnits) {
                                    continue;
                                }
                                if (section.getBlockState(lx, ly, lz).isAir()) {
                                    section.setBlockState(lx, ly, lz, END_STONE, false);
                                }
                            }
                        }
                    }
                }
            }

            section.recalcBlockCounts();
            out.sections.add(section.hasOnlyAir() ? null : section);
        }

        // 5. Trees from the seed, over the Overworld ground, out of cube columns players edited.
        if (FEATURES && owMaxSec >= 0 && !cancelled.getAsBoolean()) {
            try {
                features(level, columnX, columnZ, out, heights, waters, quarterBiomes);
            } catch (RuntimeException failure) {
                // The column still stands as bare ground; the trees are only what failed.
                if (featureFailures.getAndIncrement() < 5) {
                    io.github.pirut.axismundi.AxisMundi.LOGGER.warn("Far column {} {} at level {} has no trees", columnX, columnZ, level, failure);
                }
            }
        }
    }

    /** The trees of every Overworld biome and the rule trees stand by, made on the server thread; null until then or once closed. */
    @Nullable private volatile Trees trees;

    /**
     * Makes ready the trees far columns guess from the seed: every biome the source Overworld can make has its tree
     * profile worked out now, on the server thread that owns the registries, and is kept as plain values (see
     * {@link FarFeatures.Profiles}). Does nothing with far trees switched off. Server thread only.
     */
    public void prepareTrees(ServerLevel overworld) {
        if (!FEATURES) return;
        ChunkGenerator generator = overworld.getChunkSource().getGenerator();
        RandomState random = overworld.getChunkSource().randomState();
        trees = new Trees(FarFeatures.Profiles.of(generator.getBiomeSource().possibleBiomes()), overworld.getSeed(),
                random.router().initialDensityWithoutJaggedness(), generator.getBiomeSource(), random.sampler(), seaLevel);
    }

    /** Drops the trees made ready, with the world, so nothing of a closed world's biomes is held. */
    public void close() { trees = null; }

    /**
     * Where a seed-guessed tree stands and what grows there, by one rule from the seed alone, the same whichever far
     * column asks: a crown over a column's edge is drawn by both columns, and both must draw it the same. The ground
     * is the noise's preliminary surface (no cube, snapshot or level is read), cached per 4 by 4 cell; the biome is
     * the biome source's at that ground. Any thread.
     */
    static final class Trees {
        final FarFeatures.Profiles profiles;
        final long seed;
        private final net.minecraft.world.level.levelgen.DensityFunction density;
        private final net.minecraft.world.level.biome.BiomeSource biomeSource;
        private final net.minecraft.world.level.biome.Climate.Sampler sampler;
        private final int seaLevel;
        private final HeightCache cells = new HeightCache(1 << 14);

        Trees(FarFeatures.Profiles profiles, long seed, net.minecraft.world.level.levelgen.DensityFunction density,
              net.minecraft.world.level.biome.BiomeSource biomeSource, net.minecraft.world.level.biome.Climate.Sampler sampler, int seaLevel) {
            this.profiles = profiles;
            this.seed = seed;
            this.density = density;
            this.biomeSource = biomeSource;
            this.sampler = sampler;
            this.seaLevel = seaLevel;
        }

        /** The preliminary surface's top block at x, z (its 4 by 4 cell's). */
        int surface(int x, int z) {
            int sx = x & ~3, sz = z & ~3;
            long key = ((long) sx << 32) ^ (sz & 0xFFFF_FFFFL);
            Long known = cells.get(key);
            if (known != null) return (int) (long) known;
            int start = density.compute(new net.minecraft.world.level.levelgen.DensityFunction.SinglePointContext(sx, 256, sz)) > 0.390625 ? 312 : 248, found = AxisBands.OVERWORLD_MIN_Y;
            for (int y = start; y >= AxisBands.OVERWORLD_MIN_Y; y -= 8) {
                if (density.compute(new net.minecraft.world.level.levelgen.DensityFunction.SinglePointContext(sx, y, sz)) > 0.390625) { found = y; break; }
            }
            int top = Math.max(AxisBands.OVERWORLD_MIN_Y, Math.min(AxisBands.OVERWORLD_MAX_Y, found + 4));
            cells.put(key, top);
            return top;
        }

        /** Where a tree stands: the surface, or none (MIN_VALUE) under the sea. */
        int ground(int x, int z) {
            int top = surface(x, z);
            return top < seaLevel ? Integer.MIN_VALUE : top;
        }

        Holder<Biome> biome(int x, int z) {
            return biomeSource.getNoiseBiome(x >> 2, Math.max(surface(x, z), seaLevel) >> 2, z >> 2, sampler);
        }
    }

    /** Whether far columns carry trees from the seed; {@code -Daxismundi.farFeatures=false} leaves bare ground. */
    static final boolean FEATURES = !"false".equals(System.getProperty("axismundi.farFeatures"));

    private final java.util.concurrent.atomic.AtomicInteger featureFailures = new java.util.concurrent.atomic.AtomicInteger();

    /**
     * Lays the seed's trees over a filled column (see {@link FarFeatures}): individual crowns through a
     * {@link FarOverlay} at the finest level, canopy voxel by voxel past it. Neither is guessed into cube columns
     * players edited ({@link FarColumn#edited}).
     */
    private void features(int level, int columnX, int columnZ, FarColumn out, int[] heights, int[] waters, Holder<Biome>[] quarterBiomes) {
        Trees rule = trees;
        if (rule == null) return;
        int step = 1 << level, width = Far.SIZE * step;
        int baseX = columnX * width, baseZ = columnZ * width;
        // Canopy is decided voxel column by voxel column inside this column only: its own ground and biomes.
        FarFeatures.Ground ground = (x, z) -> {
            int lx = (x - baseX) >> level, lz = (z - baseZ) >> level;
            if (lx < 0 || lx > 15 || lz < 0 || lz > 15) return rule.ground(x, z);
            int cell = lz << 4 | lx;
            return waters[cell] != Integer.MIN_VALUE && waters[cell] > heights[cell] ? Integer.MIN_VALUE : heights[cell];
        };
        FarFeatures.Biomes biomes = (x, z) -> {
            int lx = (x - baseX) >> level, lz = (z - baseZ) >> level;
            return lx >= 0 && lx <= 15 && lz >= 0 && lz <= 15 ? quarterBiomes[(lz >> 2) << 2 | (lx >> 2)] : rule.biome(x, z);
        };
        var sections = FarOverlay.sections(biomeIds, plainsBiome);
        if (level <= FarFeatures.CROWN_LEVELS) {
            // Crowns reach over the column's edges: where each tree stands and what it is come from the seed's rule alone.
            FarOverlay overlay = new FarOverlay(out, level, columnX, columnZ, AxisBands.OVERWORLD_MAX_Y + 1);
            FarFeatures.plant(out, overlay, rule.profiles, rule.seed, rule::ground, rule::biome);
            if (!overlay.isEmpty()) overlay.apply(sections);
        } else {
            FarFeatures.canopy(out, level, columnX, columnZ, rule.profiles, rule.seed, ground, biomes, sections, AxisBands.OVERWORLD_MAX_Y + 1);
        }
    }

    /** Functional sampler returning packed {@code (waterY << 32) | (solidY & 0xFFFFFFFFL)} at world {@code (wx, wz)}. */
    @FunctionalInterface
    interface ColumnSampler {
        long sample(int wx, int wz);
    }

    /**
     * Thread-safe, strictly bounded LRU cache mapping world-aligned {@code (wx, wz)} keys to packed
     * {@code (waterY << 32) | (solidY & 0xFFFFFFFFL)} column samples (N1).
     */
    static final class HeightCache {
        private final int capacity;
        private final LinkedHashMap<Long, Long> map;

        HeightCache(int capacity) {
            if (capacity <= 0) {
                throw new IllegalArgumentException("capacity must be positive");
            }
            this.capacity = capacity;
            this.map = new LinkedHashMap<>(Math.min(4096, capacity) + 1, 0.75F, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Long, Long> eldest) {
                    return size() > HeightCache.this.capacity;
                }
            };
        }

        @Nullable
        synchronized Long get(long key) {
            return map.get(key);
        }

        synchronized void put(long key, long value) {
            map.put(key, value);
        }

        synchronized void clear() {
            map.clear();
        }

        synchronized int size() {
            return map.size();
        }
    }

    /**
     * Samples and interpolates the 16x16 Overworld solid height and local fluid grids (S7, S9, N3).
     * LOD 1 and LOD 2 include the interior center sample {@code (baseX + width/2, baseZ + width/2)}
     * with C⁰ 4-triangle barycentric interpolation so interior islands in ocean-cornered 64x64 tiles
     * are preserved; all LODs interpolate shoreline water locally rather than via one tile-wide max.
     */
    static boolean sampleOverworldGrid(
            int level,
            int baseX,
            int baseZ,
            int width,
            ColumnSampler sampler,
            BooleanSupplier cancelled,
            int[] heights,
            int[] waters) {
        long sNW = sampler.sample(baseX, baseZ);
        if (cancelled.getAsBoolean()) return false;
        long sNE = sampler.sample(baseX + width, baseZ);
        if (cancelled.getAsBoolean()) return false;
        long sSW = sampler.sample(baseX, baseZ + width);
        if (cancelled.getAsBoolean()) return false;
        long sSE = sampler.sample(baseX + width, baseZ + width);
        if (cancelled.getAsBoolean()) return false;

        int hNW = unpackSolidY(sNW);
        int hNE = unpackSolidY(sNE);
        int hSW = unpackSolidY(sSW);
        int hSE = unpackSolidY(sSE);
        int wNW = unpackWaterY(sNW);
        int wNE = unpackWaterY(sNE);
        int wSW = unpackWaterY(sSW);
        int wSE = unpackWaterY(sSE);

        if (level <= 2) {
            // LOD 1–2: 4 world-aligned corners + 1 interior center with C⁰ 4-triangle barycentric
            // interpolation (~2 new exact samples/column in a frontier sweep; preserves interior islands, N3).
            long sC = sampler.sample(baseX + (width >> 1), baseZ + (width >> 1));
            if (cancelled.getAsBoolean()) return false;
            int hC = unpackSolidY(sC);
            int wC = unpackWaterY(sC);

            for (int lz = 0; lz < 16; lz++) {
                double v = (lz + 0.5) * (1.0 / 16.0);
                int row = lz << 4;
                for (int lx = 0; lx < 16; lx++) {
                    double u = (lx + 0.5) * (1.0 / 16.0);
                    double hVal;
                    int waterY;
                    if (v <= u && v <= 1.0 - u) {
                        // North triangle: NW, NE, C
                        double kC = 2.0 * v;
                        double kNE = u - v;
                        double kNW = 1.0 - u - v;
                        hVal = kNW * hNW + kNE * hNE + kC * hC;
                        int h = (int) Math.round(hVal);
                        waterY = localTriangleWater(h, hNW, wNW, kNW, hNE, wNE, kNE, hC, wC, kC);
                        heights[row | lx] = h;
                    } else if (v >= u && v >= 1.0 - u) {
                        // South triangle: SW, SE, C
                        double kC = 2.0 * (1.0 - v);
                        double kSW = v - u;
                        double kSE = u + v - 1.0;
                        hVal = kSW * hSW + kSE * hSE + kC * hC;
                        int h = (int) Math.round(hVal);
                        waterY = localTriangleWater(h, hSW, wSW, kSW, hSE, wSE, kSE, hC, wC, kC);
                        heights[row | lx] = h;
                    } else if (u < v) {
                        // West triangle: NW, SW, C
                        double kC = 2.0 * u;
                        double kSW = v - u;
                        double kNW = 1.0 - u - v;
                        hVal = kNW * hNW + kSW * hSW + kC * hC;
                        int h = (int) Math.round(hVal);
                        waterY = localTriangleWater(h, hNW, wNW, kNW, hSW, wSW, kSW, hC, wC, kC);
                        heights[row | lx] = h;
                    } else {
                        // East triangle: NE, SE, C
                        double kC = 2.0 * (1.0 - u);
                        double kNE = u - v;
                        double kSE = u + v - 1.0;
                        hVal = kNE * hNE + kSE * hSE + kC * hC;
                        int h = (int) Math.round(hVal);
                        waterY = localTriangleWater(h, hNE, wNE, kNE, hSE, wSE, kSE, hC, wC, kC);
                        heights[row | lx] = h;
                    }
                    waters[row | lx] = waterY;
                }
            }
        } else {
            // LOD 3–8: 2x2 world-aligned bilinear interpolation (~1 new exact sample/column in a sweep)
            // with local corner-weighted water interpolation along shorelines (N3).
            for (int lz = 0; lz < 16; lz++) {
                int fz = (lz << 1) + 1;       // 1..31 over 32
                int wz0 = 32 - fz;
                int row = lz << 4;
                for (int lx = 0; lx < 16; lx++) {
                    int fx = (lx << 1) + 1;   // 1..31 over 32
                    int wx0 = 32 - fx;
                    int pNW = wx0 * wz0;
                    int pNE = fx * wz0;
                    int pSW = wx0 * fz;
                    int pSE = fx * fz;
                    int h = (hNW * pNW + hNE * pNE + hSW * pSW + hSE * pSE + 512) >> 10;
                    int waterY = localQuadWater(
                            h,
                            hNW, wNW, pNW,
                            hNE, wNE, pNE,
                            hSW, wSW, pSW,
                            hSE, wSE, pSE);
                    int cell = row | lx;
                    heights[cell] = h;
                    waters[cell] = waterY;
                }
            }
        }
        return true;
    }

    /**
     * Local barycentric shoreline water resolver for a triangle (N3). Computes the weighted local
     * fluid height from wet vertices only; prevents a perched lake or distant wet corner from
     * flooding a dry lower basin while preserving smooth shorelines up to dry land above sea level.
     */
    private static int localTriangleWater(
            int h,
            int hA, int wA, double kA,
            int hB, int wB, double kB,
            int hC, int wC, double kC) {
        double wetWeight = 0.0;
        double weightedWater = 0.0;
        if (wA != Integer.MIN_VALUE) {
            wetWeight += kA;
            weightedWater += kA * wA;
        }
        if (wB != Integer.MIN_VALUE) {
            wetWeight += kB;
            weightedWater += kB * wB;
        }
        if (wC != Integer.MIN_VALUE) {
            wetWeight += kC;
            weightedWater += kC * wC;
        }
        if (wetWeight <= 0.0) {
            return Integer.MIN_VALUE;
        }
        int waterY = (int) Math.round(weightedWater / wetWeight);
        if (waterY <= h) {
            return Integer.MIN_VALUE;
        }
        double dryBelowWeight = 0.0;
        if (wA == Integer.MIN_VALUE && hA < waterY) dryBelowWeight += kA;
        if (wB == Integer.MIN_VALUE && hB < waterY) dryBelowWeight += kB;
        if (wC == Integer.MIN_VALUE && hC < waterY) dryBelowWeight += kC;
        return dryBelowWeight > wetWeight ? Integer.MIN_VALUE : waterY;
    }

    /** Local bilinear shoreline water resolver for a 2x2 quad (N3). */
    private static int localQuadWater(
            int h,
            int hNW, int wNW, int pNW,
            int hNE, int wNE, int pNE,
            int hSW, int wSW, int pSW,
            int hSE, int wSE, int pSE) {
        int wetWeight = 0;
        long weightedWater = 0L;
        if (wNW != Integer.MIN_VALUE) {
            wetWeight += pNW;
            weightedWater += (long) pNW * wNW;
        }
        if (wNE != Integer.MIN_VALUE) {
            wetWeight += pNE;
            weightedWater += (long) pNE * wNE;
        }
        if (wSW != Integer.MIN_VALUE) {
            wetWeight += pSW;
            weightedWater += (long) pSW * wSW;
        }
        if (wSE != Integer.MIN_VALUE) {
            wetWeight += pSE;
            weightedWater += (long) pSE * wSE;
        }
        if (wetWeight <= 0) {
            return Integer.MIN_VALUE;
        }
        int waterY = (int) Math.round((double) weightedWater / wetWeight);
        if (waterY <= h) {
            return Integer.MIN_VALUE;
        }
        int dryBelowWeight = 0;
        if (wNW == Integer.MIN_VALUE && hNW < waterY) dryBelowWeight += pNW;
        if (wNE == Integer.MIN_VALUE && hNE < waterY) dryBelowWeight += pNE;
        if (wSW == Integer.MIN_VALUE && hSW < waterY) dryBelowWeight += pSW;
        if (wSE == Integer.MIN_VALUE && hSE < waterY) dryBelowWeight += pSE;
        return dryBelowWeight > wetWeight ? Integer.MIN_VALUE : waterY;
    }

    /**
     * Samples solid ground ({@code OCEAN_FLOOR_WG}) and fluid surface separately from a single
     * {@link ChunkGenerator#getBaseColumn} call (S9) and caches the result at world-aligned
     * coordinates {@code (wx, wz)} across columns and LODs via {@link HeightCache} (S7, N1).
     */
    private long sampleOverworldColumn(ChunkGenerator owGen, RandomState owRandom, int wx, int wz) {
        long key = (((long) wx) << 32) ^ (wz & 0xFFFF_FFFFL);
        Long hit = heightCache.get(key);
        if (hit != null) return hit;

        exactSampleCount.increment();
        NoiseColumn col = owGen.getBaseColumn(wx, wz, FAR_OVERWORLD_HEIGHTS, owRandom);
        int minY = FAR_OVERWORLD_HEIGHTS.getMinBuildHeight();
        int maxY = FAR_OVERWORLD_HEIGHTS.getMaxBuildHeight() - 1;
        int solidY = minY;
        int waterY = Integer.MIN_VALUE;
        for (int y = maxY; y >= minY; y--) {
            BlockState state = col.getBlock(y);
            if (state.isAir()) continue;
            if (!state.getFluidState().isEmpty()) {
                if (waterY == Integer.MIN_VALUE) {
                    waterY = y;
                }
                continue;
            }
            if (Heightmap.Types.OCEAN_FLOOR_WG.isOpaque().test(state)) {
                solidY = y;
                break;
            }
        }
        if (waterY != Integer.MIN_VALUE && waterY <= solidY) {
            waterY = Integer.MIN_VALUE;
        }

        long packed = packColumn(solidY, waterY);
        heightCache.put(key, packed);
        return packed;
    }

    static long packColumn(int solidY, int waterY) {
        return (((long) waterY) << 32) | (solidY & 0xFFFF_FFFFL);
    }

    static int unpackSolidY(long packed) {
        return (int) packed;
    }

    static int unpackWaterY(long packed) {
        return (int) (packed >>> 32);
    }

    /** Returns true iff the horizontal square {@code [baseX..baseX+width-1] x [baseZ..baseZ+width-1]} intersects {@code r <= 160} or {@code r >= 960}. */
    public static boolean columnIntersectsEndRegions(int baseX, int baseZ, int width) {
        long minX = baseX;
        long maxX = (long) baseX + width - 1;
        long minZ = baseZ;
        long maxZ = (long) baseZ + width - 1;

        long nearestX = minX > 0 ? minX : (maxX < 0 ? maxX : 0);
        long nearestZ = minZ > 0 ? minZ : (maxZ < 0 ? maxZ : 0);
        if (nearestX * nearestX + nearestZ * nearestZ <= MAIN_END_R2) {
            return true;
        }

        long farthestX = Math.max(Math.abs(minX), Math.abs(maxX));
        long farthestZ = Math.max(Math.abs(minZ), Math.abs(maxZ));
        return farthestX * farthestX + farthestZ * farthestZ >= OUTER_END_R2;
    }

    static BlockState overworldVoxel(
            int h, int water, int y0, int step, BlockState top, BlockState under, boolean frozen) {
        // Never emit far-terrain voxels below the Overworld floor (-64): Nether & Lower Transition are omitted.
        if (y0 + step <= AxisBands.OVERWORLD_MIN_Y) {
            return AIR;
        }
        int ceiling = Integer.MAX_VALUE;
        if (water != Integer.MIN_VALUE && water > h) {
            ceiling = Math.floorDiv(water, step) * step;
            if (y0 >= ceiling) {
                if (y0 == ceiling) {
                    return frozen ? ICE : WATER;
                }
                return AIR;
            }
        }
        if (h < y0) {
            return ceiling == Integer.MAX_VALUE ? AIR : WATER;
        }
        if (h < y0 + step || y0 + step == ceiling) return top;
        return h < y0 + 2 * step || y0 + 2 * step == ceiling ? under : STONE;
    }

    private static short computeDrop(int h, int water, int base, int step) {
        double surface = (water != Integer.MIN_VALUE && water > h ? water + Far.WATER_SURFACE : h + 1) - base;
        int row = (int) Math.ceil(surface / step) - 1;
        double drop = (row + 1) * (double) step - surface;
        return (short) Math.clamp(Math.round(drop * Far.DROP_UNIT), 0, step * Far.DROP_UNIT - 1);
    }

    private PalettedContainer<Holder<Biome>> buildQuarterBiomes(Holder<Biome>[] quarters) {
        PalettedContainer<Holder<Biome>> container = new PalettedContainer<>(
                biomeIds, quarters[10], PalettedContainer.Strategy.SECTION_BIOMES);
        for (int qz = 0; qz < 4; qz++) {
            for (int qx = 0; qx < 4; qx++) {
                Holder<Biome> b = quarters[(qz << 2) | qx];
                for (int qy = 0; qy < 4; qy++) {
                    container.set(qx, qy, qz, b);
                }
            }
        }
        return container;
    }

    private static BlockState surfaceTopForBiome(Holder<Biome> biome, int y) {
        if (biome.is(Biomes.DESERT) || biome.is(Biomes.BEACH)) return SAND;
        if (biome.is(Biomes.BADLANDS) || biome.is(Biomes.ERODED_BADLANDS) || biome.is(Biomes.WOODED_BADLANDS)) return RED_SAND;
        if (biome.is(Biomes.SNOWY_PLAINS) || biome.is(Biomes.ICE_SPIKES) || biome.is(Biomes.SNOWY_TAIGA)
                || biome.is(Biomes.SNOWY_BEACH) || biome.is(Biomes.SNOWY_SLOPES) || biome.is(Biomes.FROZEN_PEAKS)
                || biome.is(Biomes.JAGGED_PEAKS) || biome.is(Biomes.GROVE)) {
            return SNOW_BLOCK;
        }
        if (biome.is(Biomes.MUSHROOM_FIELDS)) return MYCELIUM;
        if (biome.is(Biomes.OLD_GROWTH_PINE_TAIGA) || biome.is(Biomes.OLD_GROWTH_SPRUCE_TAIGA)) return PODZOL;
        if (biome.is(Biomes.STONY_PEAKS) || biome.is(Biomes.STONY_SHORE) || y > 136) return STONE;
        return GRASS;
    }

    private static BlockState surfaceUnderForBiome(Holder<Biome> biome) {
        if (biome.is(Biomes.DESERT) || biome.is(Biomes.BEACH)) return SAND;
        if (biome.is(Biomes.BADLANDS) || biome.is(Biomes.ERODED_BADLANDS) || biome.is(Biomes.WOODED_BADLANDS)) return RED_SAND;
        if (biome.is(Biomes.STONY_PEAKS) || biome.is(Biomes.STONY_SHORE)) return STONE;
        return DIRT;
    }

    private static boolean isFrozenWaterBiome(Holder<Biome> biome) {
        return biome.is(Biomes.FROZEN_OCEAN) || biome.is(Biomes.DEEP_FROZEN_OCEAN) || biome.is(Biomes.FROZEN_RIVER);
    }
}
