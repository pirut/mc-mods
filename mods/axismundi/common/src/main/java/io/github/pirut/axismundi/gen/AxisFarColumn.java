package io.github.pirut.axismundi.gen;

import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.chunks3.far.Far;
import io.github.pirut.chunks3.gen.FarColumn;
import java.util.function.BooleanSupplier;
import net.minecraft.core.Holder;
import net.minecraft.core.IdMap;
import net.minecraft.core.Registry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;

/**
 * Far-terrain column builder for Axis Mundi (S15, design §5).
 *
 * <ul>
 *   <li><b>Overworld surface:</b> sampled via {@code ChunkGenerator.getBaseHeight}
 *       ({@code NoiseBasedChunkGenerator.getBaseHeight}) with biome-tinted vanilla surface blocks,
 *       sea-level water, and sub-voxel {@link FarColumn#drops}.</li>
 *   <li><b>Simple End silhouettes:</b> for voxels inside the main End island ({@code r <= 160}) or
 *       outer End ({@code r >= 960}, skipping the {@code 160 < r < 960} void ring), sparsely samples
 *       End {@code NoiseRouter.finalDensity} across {@code yEnd in [16..80]} (step 8) and emits
 *       {@code END_STONE} voxels shifted by {@code +640}.</li>
 *   <li><b>Nether:</b> omitted (underground and occluded).</li>
 *   <li><b>Section budget:</b> all-air sections between Overworld and End are {@code null}; total
 *       sections stay well within Chunks3's {@link Far#MAX_SECTIONS} ({@code 64}) cap.</li>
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
     * Overworld height window for getBaseHeight (32..271): covers all vanilla peaks and shallow seabeds
     * while skipping empty sky (272..319) and submerged deep-ocean trenches below Y=32.
     */
    private static final LevelHeightAccessor FAR_OVERWORLD_HEIGHTS =
            LevelHeightAccessor.create(32, 240);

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

    public AxisFarColumn(MinecraftServer server, Registry<Biome> biomeRegistry, int seaLevel) {
        this.server = server;
        this.biomeIds = biomeRegistry.asHolderIdMap();
        this.plainsBiome = biomeRegistry.getHolderOrThrow(Biomes.PLAINS);
        this.endBiome = biomeRegistry.getHolderOrThrow(Biomes.THE_END);
        this.seaLevel = seaLevel;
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

        // 1. Sample Overworld surface height via NoiseBasedChunkGenerator.getBaseHeight on a 5x5 grid
        // (every 4 far-voxels) and bilinearly interpolate into the 16x16 far column. Cuts getBaseHeight
        // evaluations by 10.2x vs per-voxel sampling while preserving coastlines, valleys, and mountain silhouettes.
        int[] grid = new int[25];
        int seabedFloor = Math.max(AxisBands.OVERWORLD_MIN_Y, seaLevel - width);
        for (int gz = 0; gz < 5; gz++) {
            if (cancelled.getAsBoolean()) return;
            int wz = baseZ + (gz << 2) * step + half;
            int gRow = gz * 5;
            for (int gx = 0; gx < 5; gx++) {
                if (cancelled.getAsBoolean()) return;
                int wx = baseX + (gx << 2) * step + half;
                int rawTop = owGen.getBaseHeight(wx, wz, Heightmap.Types.WORLD_SURFACE_WG, FAR_OVERWORLD_HEIGHTS, owRandom) - 1;
                grid[gRow + gx] = rawTop < seaLevel ? Math.max(rawTop, seabedFloor) : rawTop;
            }
        }

        int[] heights = new int[256];
        int minH = Integer.MAX_VALUE;
        int maxH = Integer.MIN_VALUE;
        for (int lz = 0; lz < 16; lz++) {
            int gz = lz >> 2;
            int fz = lz & 3;
            int wz0 = 4 - fz;
            int r0 = gz * 5;
            int r1 = (gz + 1) * 5;
            int row = lz << 4;
            for (int lx = 0; lx < 16; lx++) {
                int gx = lx >> 2;
                int fx = lx & 3;
                int wx0 = 4 - fx;
                int top = (grid[r0 + gx] * wx0 * wz0
                        + grid[r0 + gx + 1] * fx * wz0
                        + grid[r1 + gx] * wx0 * fz
                        + grid[r1 + gx + 1] * fx * fz
                        + 8) >> 4;
                heights[row | lx] = top;
                if (top < minH) minH = top;
                int surface = Math.max(top, seaLevel);
                if (surface > maxH) maxH = surface;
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
                int sampleY = Math.max(heights[(lz << 4) | lx], seaLevel);
                Holder<Biome> b = overworld.getUncachedNoiseBiome(wx >> 2, sampleY >> 2, wz >> 2);
                quarterBiomes[qi] = b != null ? b : plainsBiome;
                quarterTop[qi] = surfaceTopForBiome(quarterBiomes[qi], sampleY);
                quarterUnder[qi] = surfaceUnderForBiome(quarterBiomes[qi]);
                quarterFrozen[qi] = isFrozenWaterBiome(quarterBiomes[qi]);
            }
        }

        // 2. Sparsely sample End silhouettes if this column can intersect r <= 160 or r >= 960.
        short[] endMasks = null;
        boolean hasEnd = false;
        int maxEndWorldY = Integer.MIN_VALUE;

        if (columnIntersectsEndRegions(baseX, baseZ, width)) {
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
                int h = heights[cell];
                int waterY = h < seaLevel ? seaLevel : Integer.MIN_VALUE;
                out.drops[cell] = computeDrop(h, waterY, baseY, step);
            }
        }

        // 4. Populate sections (null for intermediate all-air sections between Overworld and End).
        int owMaxSec = Math.floorDiv(maxH, width) - bottom;
        int endMinSec = hasEnd ? Math.floorDiv(AxisBands.END_OFFSET + END_SAMPLE_MIN_Y, width) - bottom : Integer.MAX_VALUE;
        int endMaxSec = hasEnd ? Math.floorDiv(maxEndWorldY, width) - bottom : Integer.MIN_VALUE;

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
                        int waterY = h < seaLevel ? seaLevel : Integer.MIN_VALUE;
                        int qi = (qz << 2) | (lx >> 2);
                        BlockState topState = h > 136 ? STONE : quarterTop[qi];
                        BlockState underState = quarterUnder[qi];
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
                        int mask = endMasks[row | lx] & 0xFFFF;
                        if (mask == 0) continue;
                        for (int i = 0; i < END_SAMPLE_COUNT; i++) {
                            if ((mask & (1 << i)) == 0) continue;
                            int spanMinY = AxisBands.END_OFFSET + END_SAMPLE_MIN_Y + i * END_SAMPLE_STEP;
                            int spanMaxY = spanMinY + END_SAMPLE_STEP - 1;
                            if (spanMaxY < sy0 || spanMinY > sy1) continue;

                            int lyMin = Math.max(0, Math.floorDiv(spanMinY - sy0, step));
                            int lyMax = Math.min(15, Math.floorDiv(spanMaxY - sy0, step));
                            for (int ly = lyMin; ly <= lyMax; ly++) {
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
