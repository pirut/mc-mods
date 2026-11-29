package io.github.pirut.axismundi.gen;

import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.chunks3.far.Far;
import io.github.pirut.chunks3.gen.FarColumn;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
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
 *       samples across columns and LOD levels in a lock-free two-generation cache (S7):
 *       LOD 1 uses 4 world-aligned corners + 1 center with C⁰ 4-triangle barycentric interpolation
 *       (~2 new exact samples/column in a frontier sweep); LOD 2–8 use 2×2 world-aligned corners
 *       with bilinear interpolation (~1 new exact sample/column).</li>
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

    private static final int HEIGHT_CACHE_GEN_CAPACITY = 32768;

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

    /** Two-generation world-aligned cache mapping (wx, wz) -> packed (waterY << 32) | (solidY & 0xFFFFFFFFL). */
    private volatile ConcurrentHashMap<Long, Long> currentHeightCache = new ConcurrentHashMap<>(4096);
    private volatile ConcurrentHashMap<Long, Long> previousHeightCache = new ConcurrentHashMap<>(16);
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
        currentHeightCache = new ConcurrentHashMap<>(4096);
        previousHeightCache = new ConcurrentHashMap<>(16);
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

        // 1. Sample Overworld solid ground and fluid surface at world-aligned column corners (S7, S9).
        // Adjacent columns and coarser LODs share corners directly via the world-aligned cache.
        long sNW = sampleOverworldColumn(owGen, owRandom, baseX, baseZ);
        if (cancelled.getAsBoolean()) return;
        long sNE = sampleOverworldColumn(owGen, owRandom, baseX + width, baseZ);
        if (cancelled.getAsBoolean()) return;
        long sSW = sampleOverworldColumn(owGen, owRandom, baseX, baseZ + width);
        if (cancelled.getAsBoolean()) return;
        long sSE = sampleOverworldColumn(owGen, owRandom, baseX + width, baseZ + width);
        if (cancelled.getAsBoolean()) return;

        int hNW = unpackSolidY(sNW);
        int hNE = unpackSolidY(sNE);
        int hSW = unpackSolidY(sSW);
        int hSE = unpackSolidY(sSE);
        int wNW = unpackWaterY(sNW);
        int wNE = unpackWaterY(sNE);
        int wSW = unpackWaterY(sSW);
        int wSE = unpackWaterY(sSE);

        int[] heights = new int[256];
        int[] waters = new int[256];
        int minH = Integer.MAX_VALUE;
        int maxH = Integer.MIN_VALUE;

        if (level <= 1) {
            // LOD 1: add 1 center sample (baseX + width/2, baseZ + width/2) with C⁰ 4-triangle
            // barycentric interpolation (~2 new exact samples/column in a frontier sweep).
            long sC = sampleOverworldColumn(owGen, owRandom, baseX + (width >> 1), baseZ + (width >> 1));
            if (cancelled.getAsBoolean()) return;
            int hC = unpackSolidY(sC);
            int wC = unpackWaterY(sC);

            for (int lz = 0; lz < 16; lz++) {
                double v = (lz + 0.5) * (1.0 / 16.0);
                int row = lz << 4;
                for (int lx = 0; lx < 16; lx++) {
                    double u = (lx + 0.5) * (1.0 / 16.0);
                    double hVal;
                    int triWater;
                    if (v <= u && v <= 1.0 - u) {
                        // North triangle: NW, NE, C
                        double kC = 2.0 * v;
                        double kNE = u - v;
                        double kNW = 1.0 - u - v;
                        hVal = kNW * hNW + kNE * hNE + kC * hC;
                        triWater = maxWater(wNW, wNE, wC);
                    } else if (v >= u && v >= 1.0 - u) {
                        // South triangle: SW, SE, C
                        double kC = 2.0 * (1.0 - v);
                        double kSW = v - u;
                        double kSE = u + v - 1.0;
                        hVal = kSW * hSW + kSE * hSE + kC * hC;
                        triWater = maxWater(wSW, wSE, wC);
                    } else if (u < v) {
                        // West triangle: NW, SW, C
                        double kC = 2.0 * u;
                        double kSW = v - u;
                        double kNW = 1.0 - u - v;
                        hVal = kNW * hNW + kSW * hSW + kC * hC;
                        triWater = maxWater(wNW, wSW, wC);
                    } else {
                        // East triangle: NE, SE, C
                        double kC = 2.0 * (1.0 - u);
                        double kNE = u - v;
                        double kSE = u + v - 1.0;
                        hVal = kNE * hNE + kSE * hSE + kC * hC;
                        triWater = maxWater(wNE, wSE, wC);
                    }
                    int h = (int) Math.round(hVal);
                    int waterY = (triWater != Integer.MIN_VALUE && triWater > h) ? triWater : Integer.MIN_VALUE;
                    int cell = row | lx;
                    heights[cell] = h;
                    waters[cell] = waterY;
                    if (h < minH) minH = h;
                    int surface = waterY != Integer.MIN_VALUE ? waterY : h;
                    if (surface > maxH) maxH = surface;
                }
            }
        } else {
            // LOD 2..8: 2x2 world-aligned bilinear interpolation (~1 new exact sample/column in a sweep).
            int quadWater = maxWater(maxWater(wNW, wNE, wSW), wSE, Integer.MIN_VALUE);
            for (int lz = 0; lz < 16; lz++) {
                int fz = (lz << 1) + 1;       // 1..31 over 32
                int wz0 = 32 - fz;
                int row = lz << 4;
                for (int lx = 0; lx < 16; lx++) {
                    int fx = (lx << 1) + 1;   // 1..31 over 32
                    int wx0 = 32 - fx;
                    int h = (hNW * wx0 * wz0
                            + hNE * fx * wz0
                            + hSW * wx0 * fz
                            + hSE * fx * fz
                            + 512) >> 10;
                    int waterY = (quadWater != Integer.MIN_VALUE && quadWater > h) ? quadWater : Integer.MIN_VALUE;
                    int cell = row | lx;
                    heights[cell] = h;
                    waters[cell] = waterY;
                    if (h < minH) minH = h;
                    int surface = waterY != Integer.MIN_VALUE ? waterY : h;
                    if (surface > maxH) maxH = surface;
                }
            }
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
    }

    /**
     * Samples solid ground ({@code OCEAN_FLOOR_WG}) and fluid surface separately from a single
     * {@link ChunkGenerator#getBaseColumn} call (S9) and caches the result at world-aligned
     * coordinates {@code (wx, wz)} across columns and LODs (S7).
     */
    private long sampleOverworldColumn(ChunkGenerator owGen, RandomState owRandom, int wx, int wz) {
        long key = (((long) wx) << 32) ^ (wz & 0xFFFF_FFFFL);
        ConcurrentHashMap<Long, Long> curr = currentHeightCache;
        Long hit = curr.get(key);
        if (hit != null) return hit;

        ConcurrentHashMap<Long, Long> prev = previousHeightCache;
        hit = prev.get(key);
        if (hit != null) {
            curr.putIfAbsent(key, hit);
            return hit;
        }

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
        if (curr.size() >= HEIGHT_CACHE_GEN_CAPACITY) {
            synchronized (this) {
                if (currentHeightCache.size() >= HEIGHT_CACHE_GEN_CAPACITY) {
                    previousHeightCache = currentHeightCache;
                    currentHeightCache = new ConcurrentHashMap<>(4096);
                }
            }
            curr = currentHeightCache;
        }
        curr.put(key, packed);
        return packed;
    }

    private static long packColumn(int solidY, int waterY) {
        return (((long) waterY) << 32) | (solidY & 0xFFFF_FFFFL);
    }

    private static int unpackSolidY(long packed) {
        return (int) packed;
    }

    private static int unpackWaterY(long packed) {
        return (int) (packed >>> 32);
    }

    private static int maxWater(int a, int b, int c) {
        int m = Math.max(a, b);
        return Math.max(m, c);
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

    private static BlockState overworldVoxel(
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
