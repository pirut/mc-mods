package io.github.pirut.axismundi.gen;

import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.chunks3.gen.CubeExtras;
import io.github.pirut.chunks3.gen.CubeGenerator;
import io.github.pirut.chunks3.gen.FarColumn;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import java.util.ArrayList;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.ticks.SavedTick;

/**
 * {@link CubeGenerator} for {@code axismundi:world}.
 *
 * <p>Copies each cube in the Nether ({@code -400..-273}), Overworld ({@code -64..319}), and End
 * ({@code 640..895}) bands directly from detached {@link SourceColumnSnapshot}s produced by
 * {@link SourceLayerExtractor}, applying only the exact approved bedrock seam substitutions at the
 * Nether roof ({@code -277..-273}) and Overworld floor ({@code -64..-60}).
 *
 * <p>In PR 1, transition bands use clean placeholders (solid deepslate below, open air above);
 * PR 2 replaces them with blended procedural transitions.
 */
public final class AxisGenerator implements CubeGenerator {
    private final MinecraftServer server;
    private final Registry<Biome> biomeRegistry;
    private final SourceLayerExtractor extractor;
    private final Holder<Biome> plainsBiome;
    private final Holder<Biome> deepslateTransitionBiome;
    private final Holder<Biome> voidBiome;
    private final int seaLevel;

    private AxisGenerator(ServerLevel axisLevel) {
        this.server = axisLevel.getServer();
        this.biomeRegistry = axisLevel.registryAccess().registryOrThrow(Registries.BIOME);
        this.extractor = new SourceLayerExtractor(server);
        AxisWorlds.registerExtractor(server, extractor);
        this.plainsBiome = biomeRegistry.getHolderOrThrow(Biomes.PLAINS);
        this.deepslateTransitionBiome = biomeRegistry.getHolderOrThrow(Biomes.DRIPSTONE_CAVES);
        this.voidBiome = biomeRegistry.getHolderOrThrow(Biomes.THE_VOID);

        ServerLevel overworld = AxisWorlds.sourceOverworld(server);
        this.seaLevel = overworld != null ? overworld.getChunkSource().getGenerator().getSeaLevel() : 63;
    }

    public static AxisGenerator open(ServerLevel axisLevel, Path folder) {
        return new AxisGenerator(axisLevel);
    }

    public SourceLayerExtractor extractor() {
        return extractor;
    }

    @Override
    public String id() {
        return "axismundi";
    }

    @Override
    public int seaLevel() {
        return seaLevel;
    }

    @Override
    public int highestGenerated() {
        return AxisBands.WORLD_MAX_Y;
    }

    @Override
    public int[] arrival() {
        ServerLevel axis = AxisWorlds.world(server);
        if (axis != null) {
            BlockPos spawn = axis.getSharedSpawnPos();
            return new int[]{spawn.getX(), spawn.getZ()};
        }
        return new int[]{0, 0};
    }

    @Override
    public LevelChunkSection generate(int cubeX, int cubeY, int cubeZ) {
        return generate(cubeX, cubeY, cubeZ, null, null);
    }

    @Override
    public LevelChunkSection generate(
            int cubeX, int cubeY, int cubeZ,
            @Nullable List<CompoundTag> blockEntities,
            @Nullable List<CompoundTag> entities) {
        return generateWithExtras(cubeX, cubeY, cubeZ, blockEntities, entities, null, null, null);
    }

    @Override
    public LevelChunkSection generate(
            int cubeX, int cubeY, int cubeZ,
            List<CompoundTag> blockEntities,
            List<CompoundTag> entities,
            CubeExtras extras) {
        short[][] postProcessOut = new short[1][];
        LevelChunkSection section = generateWithExtras(
                cubeX, cubeY, cubeZ,
                blockEntities, entities,
                extras.blockTicks(), extras.fluidTicks(), postProcessOut);
        if (postProcessOut[0] != null) {
            for (short packed : postProcessOut[0]) {
                extras.postProcess().add(packed);
            }
        }
        return section;
    }

    @Override
    public boolean handlesInitialPopulation() {
        return true;
    }

    @Override
    public void serverStopping() {
        io.github.pirut.axismundi.AxisWorlds.onServerStopping(server);
    }

    /**
     * Full extraction entry point returning the generated {@link LevelChunkSection} and populating
     * translated block entities, entities, scheduled ticks, and post-processing offsets for cube {@code (cubeX, cubeY, cubeZ)}.
     *
     * <p>Delegates to Chunks3's {@link CubeExtras} path via {@link #generate(int, int, int, List, List, CubeExtras)}.
     */
    public LevelChunkSection generateWithExtras(
            int cubeX, int cubeY, int cubeZ,
            @Nullable List<CompoundTag> blockEntities,
            @Nullable List<CompoundTag> entities,
            @Nullable List<SavedTick<Block>> blockTicksOut,
            @Nullable List<SavedTick<Fluid>> fluidTicksOut,
            @Nullable short[][] postProcessOut) {
        AxisBands.Band band = AxisBands.ofCubeY(cubeY);
        return switch (band) {
            case NETHER, OVERWORLD, END -> generateFromSource(
                    band, cubeX, cubeY, cubeZ, blockEntities, entities, blockTicksOut, fluidTicksOut, postProcessOut);
            case LOWER_TRANSITION -> filledSection(Blocks.DEEPSLATE.defaultBlockState(), deepslateTransitionBiome);
            case UPPER_TRANSITION -> emptySection(voidBiome);
            case BELOW_WORLD, ABOVE_WORLD -> emptySection(plainsBiome);
        };
    }

    /**
     * Non-blocking marker thrown by async near cube workers when a source column snapshot is not yet
     * cached. {@link #missingData(Throwable)} returns {@code true} for this exception so Chunks3 frees
     * the worker immediately and retries the cube instead of stalling worker threads on cold columns (S10).
     */
    public static final class SourcePendingException extends RuntimeException {
        public SourcePendingException(AxisBands.Band band, int cubeX, int cubeZ) {
            super("Source snapshot pending for " + band + " (" + cubeX + "," + cubeZ + ")", null, false, false);
        }
    }

    private static boolean isAsyncNearCubeWorker() {
        return Thread.currentThread().getName().startsWith("Cube worker");
    }

    @Override
    public boolean missingData(Throwable failure) {
        return failure instanceof SourcePendingException;
    }

    private LevelChunkSection generateFromSource(
            AxisBands.Band band,
            int cubeX, int cubeY, int cubeZ,
            @Nullable List<CompoundTag> blockEntities,
            @Nullable List<CompoundTag> entities,
            @Nullable List<SavedTick<Block>> blockTicksOut,
            @Nullable List<SavedTick<Fluid>> fluidTicksOut,
            @Nullable short[][] postProcessOut) {
        SourceColumnSnapshot snapshot = extractor.getCached(band, cubeX, cubeZ);
        if (snapshot == null) {
            if (extractor.isClosed()) {
                return emptySection(plainsBiome);
            }
            if (isAsyncNearCubeWorker()) {
                // Never block Chunks3's fixed near cube worker pool on cold source generation (S10):
                // enqueue coalesced on-demand extraction and let the worker move on to ready cubes.
                extractor.requestSnapshot(band, cubeX, cubeZ);
                throw new SourcePendingException(band, cubeX, cubeZ);
            }
            // Synchronous loadNow/loadAllNow ("Cube sync worker") and direct server/test callers block with priority.
            snapshot = extractor.getSnapshot(band, cubeX, cubeZ);
            if (snapshot == null) {
                if (extractor.isClosed()) {
                    return emptySection(plainsBiome);
                }
                throw new CancellationException("Source snapshot unavailable for " + band + " (" + cubeX + "," + cubeZ + ")");
            }
        }

        int nativeSecY = band.toNativeSectionY(cubeY);
        SourceColumnSnapshot.SectionCopy copy = snapshot.sectionForNativeY(nativeSecY);
        if (copy == null) {
            return emptySection(plainsBiome);
        }

        LevelChunkSection section = copy.copyToSection();
        int dy = band.offsetY();
        int minNativeY = nativeSecY << 4;
        int maxNativeY = minNativeY + 15;

        // Approved PR 1 bedrock seam substitutions at Nether roof (-277..-273) and Overworld floor (-64..-60).
        applySeamBedrockSubstitutions(band, cubeY, section);

        // Filter & translate block entities to cube Y range.
        if (blockEntities != null) {
            for (CompoundTag rawBe : snapshot.blockEntities()) {
                int nativeY = AxisNbtTranslator.blockEntityNativeY(rawBe);
                if (nativeY >= minNativeY && nativeY <= maxNativeY) {
                    blockEntities.add(AxisNbtTranslator.translateBlockEntity(rawBe, dy));
                }
            }
        }

        // Filter & translate entities to cube Y range.
        if (entities != null) {
            for (CompoundTag rawEntity : snapshot.entities()) {
                int nativeY = AxisNbtTranslator.entityNativeY(rawEntity);
                if (nativeY >= minNativeY && nativeY <= maxNativeY) {
                    entities.add(AxisNbtTranslator.translateEntity(rawEntity, dy));
                }
            }
        }

        // Filter & translate scheduled block and fluid ticks.
        if (blockTicksOut != null) {
            for (SavedTick<Block> tick : snapshot.blockTicks()) {
                int nativeY = tick.pos().getY();
                if (nativeY >= minNativeY && nativeY <= maxNativeY) {
                    blockTicksOut.add(AxisNbtTranslator.translateTick(tick, dy));
                }
            }
        }
        if (fluidTicksOut != null) {
            for (SavedTick<Fluid> tick : snapshot.fluidTicks()) {
                int nativeY = tick.pos().getY();
                if (nativeY >= minNativeY && nativeY <= maxNativeY) {
                    fluidTicksOut.add(AxisNbtTranslator.translateTick(tick, dy));
                }
            }
        }

        // Post-processing offsets for this section (local x|y<<4|z<<8 coordinates are unchanged by dy).
        if (postProcessOut != null && postProcessOut.length > 0) {
            postProcessOut[0] = snapshot.postProcessingForNativeY(nativeSecY);
        }

        return section;
    }

    /**
     * Exact, asserted PR 1 seam bedrock substitutions:
     * <ul>
     *   <li>Nether roof {@code -277..-273} (vanilla 123..127): {@code BEDROCK} -> {@code BASALT} in
     *       {@code minecraft:basalt_deltas}, else {@code NETHERRACK}.</li>
     *   <li>Overworld floor {@code -64..-60}: {@code BEDROCK} -> {@code DEEPSLATE}.</li>
     * </ul>
     * Every non-bedrock block is left untouched.
     */
    static void applySeamBedrockSubstitutions(AxisBands.Band band, int cubeY, LevelChunkSection section) {
        int baseWorldY = cubeY << 4;
        if (band == AxisBands.Band.NETHER && baseWorldY + 15 >= AxisBands.NETHER_ROOF_SEAM_MIN_Y
                && baseWorldY <= AxisBands.NETHER_ROOF_SEAM_MAX_Y) {
            int minLy = Math.max(0, AxisBands.NETHER_ROOF_SEAM_MIN_Y - baseWorldY);
            int maxLy = Math.min(15, AxisBands.NETHER_ROOF_SEAM_MAX_Y - baseWorldY);
            BlockState netherrack = Blocks.NETHERRACK.defaultBlockState();
            BlockState basalt = Blocks.BASALT.defaultBlockState();
            for (int ly = minLy; ly <= maxLy; ly++) {
                int by = ly >> 2;
                for (int lz = 0; lz < 16; lz++) {
                    int bz = lz >> 2;
                    for (int lx = 0; lx < 16; lx++) {
                        if (section.getBlockState(lx, ly, lz).is(Blocks.BEDROCK)) {
                            Holder<Biome> biome = section.getNoiseBiome(lx >> 2, by, bz);
                            BlockState replacement = biome.is(Biomes.BASALT_DELTAS) ? basalt : netherrack;
                            section.setBlockState(lx, ly, lz, replacement, false);
                        }
                    }
                }
            }
        } else if (band == AxisBands.Band.OVERWORLD && baseWorldY + 15 >= AxisBands.OVERWORLD_FLOOR_SEAM_MIN_Y
                && baseWorldY <= AxisBands.OVERWORLD_FLOOR_SEAM_MAX_Y) {
            int minLy = Math.max(0, AxisBands.OVERWORLD_FLOOR_SEAM_MIN_Y - baseWorldY);
            int maxLy = Math.min(15, AxisBands.OVERWORLD_FLOOR_SEAM_MAX_Y - baseWorldY);
            BlockState deepslate = Blocks.DEEPSLATE.defaultBlockState();
            for (int ly = minLy; ly <= maxLy; ly++) {
                for (int lz = 0; lz < 16; lz++) {
                    for (int lx = 0; lx < 16; lx++) {
                        if (section.getBlockState(lx, ly, lz).is(Blocks.BEDROCK)) {
                            section.setBlockState(lx, ly, lz, deepslate, false);
                        }
                    }
                }
            }
        }
    }

    private LevelChunkSection emptySection(Holder<Biome> biome) {
        return new LevelChunkSection(
                new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES),
                new PalettedContainer<>(biomeRegistry.asHolderIdMap(), biome, PalettedContainer.Strategy.SECTION_BIOMES));
    }

    private LevelChunkSection filledSection(BlockState state, Holder<Biome> biome) {
        PalettedContainer<BlockState> states = new PalettedContainer<>(
                Block.BLOCK_STATE_REGISTRY, state, PalettedContainer.Strategy.SECTION_STATES);
        PalettedContainer<Holder<Biome>> biomes = new PalettedContainer<>(
                biomeRegistry.asHolderIdMap(), biome, PalettedContainer.Strategy.SECTION_BIOMES);
        LevelChunkSection section = new LevelChunkSection(states, biomes);
        section.recalcBlockCounts();
        return section;
    }

    private static final int COARSE_HEIGHT_CACHE_CAPACITY = 16384;
    private final Map<Long, Integer> coarseHeightCache = Collections.synchronizedMap(
            new LinkedHashMap<>(COARSE_HEIGHT_CACHE_CAPACITY + 1, 0.75F, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Long, Integer> eldest) {
                    return size() > COARSE_HEIGHT_CACHE_CAPACITY;
                }
            });

    /**
     * Fast 2D preliminary Overworld surface height via vanilla's {@code initialDensityWithoutJaggedness}
     * (same algorithm as {@code NoiseChunk.computePreliminarySurfaceLevel}, zero {@code NoiseChunk}
     * allocation and zero 3D noise octaves), keeping server-thread {@code skyTopY} and {@code farColumn}
     * sub-millisecond (S10).
     */
    private int preliminarySurfaceY(int x, int z) {
        long cellKey = (((long) (x >> 2)) << 32) ^ ((z >> 2) & 0xFFFF_FFFFL);
        Integer cachedCell = coarseHeightCache.get(cellKey);
        if (cachedCell != null) return cachedCell;
        ServerLevel overworld = AxisWorlds.sourceOverworld(server);
        if (overworld == null) return 64;
        RandomState randomState = overworld.getChunkSource().randomState();
        DensityFunction initialDensity = randomState.router().initialDensityWithoutJaggedness();
        int sx = x & ~3;
        int sz = z & ~3;
        int found = AxisBands.OVERWORLD_MIN_Y;
        // Check above 256 only for extreme peaks; otherwise scan downward by 8-block cells.
        int startY = initialDensity.compute(new DensityFunction.SinglePointContext(sx, 256, sz)) > 0.390625 ? 312 : 248;
        for (int y = startY; y >= AxisBands.OVERWORLD_MIN_Y; y -= 8) {
            if (initialDensity.compute(new DensityFunction.SinglePointContext(sx, y, sz)) > 0.390625) {
                found = y;
                break;
            }
        }
        int h = Math.max(AxisBands.OVERWORLD_MIN_Y, Math.min(AxisBands.OVERWORLD_MAX_Y, found + 4));
        coarseHeightCache.put(cellKey, h);
        return h;
    }

    @Override
    public int surfaceY(int x, int z) {
        SourceColumnSnapshot cached = extractor.getCached(AxisBands.Band.OVERWORLD, x >> 4, z >> 4);
        if (cached != null && cached.hasHeightmaps()) {
            return cached.oceanFloorY(x & 15, z & 15);
        }
        return preliminarySurfaceY(x, z);
    }

    @Override
    public void prepare(int x, int z) {
        prepareNear(x, z);
    }

    @Override
    public void prepareNear(int x, int z) {
        if (extractor.isClosed()) return;
        int cx = x >> 4;
        int cz = z >> 4;
        // Non-blocking prefetch of a ~12-column ring (center + 12 surrounding columns, r^2 <= 4)
        // in Overworld arrival band, ordered from center outward (S10).
        List<ChunkPos> cols = new ArrayList<>(13);
        cols.add(new ChunkPos(cx, cz));
        int[][] ring = {
            {1, 0}, {-1, 0}, {0, 1}, {0, -1},
            {1, 1}, {1, -1}, {-1, 1}, {-1, -1},
            {2, 0}, {-2, 0}, {0, 2}, {0, -2}
        };
        for (int[] off : ring) {
            cols.add(new ChunkPos(cx + off[0], cz + off[1]));
        }
        extractor.prefetchBatch(AxisBands.Band.OVERWORLD, cols);
    }

    @Override
    public void prepareFar(int x, int z) {
        // Near/far split (S10): farColumn uses purely noise-based preliminarySurfaceY and never extracts source chunks.
    }

    @Override
    public int waterY(int x, int z) {
        int surface = surfaceY(x, z);
        return surface < seaLevel ? seaLevel : Integer.MIN_VALUE;
    }

    @Override
    public int skyTopY(int x, int z) {
        SourceColumnSnapshot cached = extractor.getCached(AxisBands.Band.OVERWORLD, x >> 4, z >> 4);
        if (cached != null && cached.hasHeightmaps()) {
            return Math.max(cached.worldSurfaceY(x & 15, z & 15), seaLevel);
        }
        return Math.max(surfaceY(x, z), seaLevel);
    }

    @Override
    public int lowestGround(int cubeX, int cubeZ) {
        // Keep buried-cube optimization scoped to Overworld surface without hiding Nether/End when visited.
        return AxisBands.NETHER_MIN_Y;
    }

    @Override
    @Nullable
    public Holder<Biome> biome(int x, int y, int z) {
        AxisBands.Band band = AxisBands.ofY(y);
        if (band.isSourceLayer()) {
            ServerLevel source = AxisWorlds.sourceLevel(server, band);
            if (source != null) {
                int nativeY = band.toNativeY(y);
                return source.getUncachedNoiseBiome(x >> 2, nativeY >> 2, z >> 2);
            }
        }
        return switch (band) {
            case LOWER_TRANSITION -> deepslateTransitionBiome;
            case UPPER_TRANSITION -> voidBiome;
            default -> plainsBiome;
        };
    }

    @Override
    public void farColumn(int level, int columnX, int columnZ, FarColumn out) {
        // Basic Overworld surface far-column placeholder for PR 1 (PR 2 adds full Overworld + End silhouettes).
        int step = 1 << level;
        int width = 16 * step;
        int baseX = columnX * width;
        int baseZ = columnZ * width;
        if (extractor.isClosed()) return;
        ServerLevel overworld = AxisWorlds.sourceOverworld(server);
        if (overworld == null) return;
        int[] heights = new int[256];
        int minH = Integer.MAX_VALUE;
        int maxH = Integer.MIN_VALUE;
        for (int lz = 0; lz < 16; lz++) {
            if (extractor.isClosed()) return;
            for (int lx = 0; lx < 16; lx++) {
                int wx = baseX + lx * step + (step >> 1);
                int wz = baseZ + lz * step + (step >> 1);
                int top = preliminarySurfaceY(wx, wz);
                heights[(lz << 4) | lx] = top;
                minH = Math.min(minH, top);
                maxH = Math.max(maxH, Math.max(top, seaLevel));
            }
        }
        int bottom = Math.floorDiv(minH - step, width);
        int highest = Math.floorDiv(maxH, width);
        int sectionCount = Math.max(1, highest - bottom + 1);
        out.bottom = bottom;
        BlockState grass = Blocks.GRASS_BLOCK.defaultBlockState();
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState water = Blocks.WATER.defaultBlockState();
        for (int s = 0; s < sectionCount; s++) {
            LevelChunkSection section = new LevelChunkSection(biomeRegistry);
            int sy0 = (bottom + s) * width;
            boolean anyBlock = false;
            for (int lz = 0; lz < 16; lz++) {
                for (int lx = 0; lx < 16; lx++) {
                    int top = heights[(lz << 4) | lx];
                    int surface = Math.max(top, seaLevel);
                    for (int ly = 0; ly < 16; ly++) {
                        int wy = sy0 + ly * step;
                        if (wy > surface) break;
                        BlockState state;
                        if (wy > top) {
                            state = water;
                        } else if (wy + step > top && top >= seaLevel) {
                            state = grass;
                        } else {
                            state = stone;
                        }
                        section.setBlockState(lx, ly, lz, state, false);
                        anyBlock = true;
                    }
                }
            }
            out.sections.add(anyBlock ? section : null);
        }
    }

    public void close() {
        extractor.close();
    }
}
