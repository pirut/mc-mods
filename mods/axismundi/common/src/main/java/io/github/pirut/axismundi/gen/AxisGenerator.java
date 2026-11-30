package io.github.pirut.axismundi.gen;

import com.mojang.datafixers.util.Pair;
import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.chunks3.gen.CubeExtras;
import io.github.pirut.chunks3.gen.CubeGenerator;
import io.github.pirut.chunks3.gen.CubePending;
import io.github.pirut.chunks3.gen.PlayerMotion;
import io.github.pirut.chunks3.gen.FarColumn;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CancellationException;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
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
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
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
 * <p>Delegates blended Lower ({@code -272..-65}) and Upper ({@code 320..639}) transitions to
 * {@link AxisTransitions}, cross-chunk structure resolution and {@code /locate} to
 * {@link AxisStructures}, and distant terrain to {@link AxisFarColumn}.
 */
public final class AxisGenerator implements CubeGenerator {
    private static final String IP_PLACEHOLDER = "immersive_portals:nether_portal_block";
    private static final ResourceLocation PLACEHOLDER_ID =
            ResourceLocation.parse(IP_PLACEHOLDER);

    @Override
    public CompoundTag savedBlockStates(CompoundTag blocks) {
        if (BuiltInRegistries.BLOCK.containsKey(PLACEHOLDER_ID)) return blocks;
        var palette = blocks.getList("palette", Tag.TAG_COMPOUND);
        CompoundTag result = blocks;
        for (int i = 0; i < palette.size(); i++) {
            var state = palette.getCompound(i);
            if (!IP_PLACEHOLDER.equals(state.getString("Name"))) continue;
            // IP stores the plane normal. Vanilla stores the direction along the frame.
            String normal = state.getCompound("Properties").getString("axis");
            if (!normal.equals("x") && !normal.equals("z")) continue;
            if (result == blocks) result = blocks.copy();
            var restored = result.getList("palette", Tag.TAG_COMPOUND).getCompound(i);
            restored.putString("Name", "minecraft:nether_portal");
            restored.getCompound("Properties").putString("axis", normal.equals("x") ? "z" : "x");
        }
        return result;
    }

    private final MinecraftServer server;
    private final Registry<Biome> biomeRegistry;
    private final SourceLayerExtractor extractor;
    private final AxisTransitions transitions;
    private final AxisStructures structures;
    private final AxisFarColumn farColumnBuilder;
    private final Holder<Biome> plainsBiome;
    private final int seaLevel;
    private static final int PREPARE_AROUND_TICKS = 2;
    /** Player motions recorded during {@link #prepareAround} callbacks, flushed once per tick (S3). */
    private final Map<UUID, PlayerMotion> pendingMotions = new LinkedHashMap<>();
    private int lastMotionTick = Integer.MIN_VALUE / 2;
    private boolean prefetchActive;

    private AxisGenerator(ServerLevel axisLevel) {
        this.server = axisLevel.getServer();
        this.biomeRegistry = axisLevel.registryAccess().registryOrThrow(Registries.BIOME);
        this.extractor = new SourceLayerExtractor(server);
        AxisWorlds.registerExtractor(server, extractor);
        AxisWorlds.registerAxisLevel(axisLevel);
        this.plainsBiome = biomeRegistry.getHolderOrThrow(Biomes.PLAINS);

        ServerLevel overworld = AxisWorlds.sourceOverworld(server);
        this.seaLevel = overworld != null ? overworld.getChunkSource().getGenerator().getSeaLevel() : 63;

        this.transitions = new AxisTransitions(server, axisLevel.getSeed(), biomeRegistry, extractor);
        this.structures = new AxisStructures(server, extractor);
        this.farColumnBuilder = new AxisFarColumn(server, biomeRegistry, seaLevel);
        this.farColumnBuilder.surface((x, z) -> {
            int surface = surfaceY(x, z);
            return surface < seaLevel ? Integer.MIN_VALUE : surface;
        });
    }

    public static AxisGenerator open(ServerLevel axisLevel, Path folder) {
        return new AxisGenerator(axisLevel);
    }

    public SourceLayerExtractor extractor() {
        return extractor;
    }

    public AxisTransitions transitions() {
        return transitions;
    }

    public AxisStructures structures() {
        return structures;
    }

    public AxisFarColumn farColumnBuilder() {
        return farColumnBuilder;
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
            case LOWER_TRANSITION -> transitions.generateLower(cubeX, cubeY, cubeZ);
            case UPPER_TRANSITION -> transitions.generateUpper(cubeX, cubeY, cubeZ);
            case BELOW_WORLD, ABOVE_WORLD -> emptySection(plainsBiome);
        };
    }

    static boolean isCubeWorker() {
        String name = Thread.currentThread().getName();
        return name.startsWith("Cube worker") || name.startsWith("Cube sync worker");
    }

    /**
     * Returns the cached {@link SourceColumnSnapshot} if already available; on Chunks3 cube workers,
     * requests coalesced extraction and throws {@link CubePending#until} so Chunks3 parks the cube and
     * wakes it as soon as the snapshot future completes (X2, zero 100-tick retry delay). Direct server
     * or test callers outside Chunks3's worker pools block synchronously via {@code getSnapshot}.
     */
    @Nullable
    static SourceColumnSnapshot getOrPendingSnapshot(
            SourceLayerExtractor extractor, AxisBands.Band band, int chunkX, int chunkZ) {
        SourceColumnSnapshot snapshot = extractor.getCached(band, chunkX, chunkZ);
        if (snapshot != null) {
            return snapshot;
        }
        if (extractor.isClosed()) {
            return null;
        }
        if (isCubeWorker()) {
            CompletableFuture<SourceColumnSnapshot> future = extractor.requestSnapshot(band, chunkX, chunkZ);
            if (future.isDone()) {
                if (!future.isCompletedExceptionally()) {
                    SourceColumnSnapshot ready = future.getNow(null);
                    if (ready != null) {
                        return ready;
                    }
                } else if (extractor.isClosed()) {
                    return null;
                } else {
                    rethrowSnapshotFailure(future);
                }
            }
            throw CubePending.until(future);
        }
        return extractor.getSnapshot(band, chunkX, chunkZ);
    }

    private static void rethrowSnapshotFailure(CompletableFuture<?> failed) {
        Throwable error = failed.handle((ok, err) -> err).join();
        if (error instanceof CompletionException wrapped && wrapped.getCause() != null) {
            error = wrapped.getCause();
        }
        if (error instanceof RuntimeException runtime) {
            throw runtime;
        }
        // Wrap Error and checked Throwable in CompletionException (a RuntimeException) so Chunks3's
        // RuntimeException catch in produce()/untilReady() records the failure and clears pending.
        throw new CompletionException("Source column extraction failed", error);
    }

    private LevelChunkSection generateFromSource(
            AxisBands.Band band,
            int cubeX, int cubeY, int cubeZ,
            @Nullable List<CompoundTag> blockEntities,
            @Nullable List<CompoundTag> entities,
            @Nullable List<SavedTick<Block>> blockTicksOut,
            @Nullable List<SavedTick<Fluid>> fluidTicksOut,
            @Nullable short[][] postProcessOut) {
        SourceColumnSnapshot snapshot = getOrPendingSnapshot(extractor, band, cubeX, cubeZ);
        if (snapshot == null) {
            if (extractor.isClosed()) {
                return emptySection(plainsBiome);
            }
            throw new CancellationException("Source snapshot unavailable for " + band + " (" + cubeX + "," + cubeZ + ")");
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

        // Exact approved bedrock seam substitutions at Nether roof (-277..-273) and Overworld floor (-64..-60).
        applySeamBedrockSubstitutions(band, cubeY, section);

        transitions.decorateVentMouth(section, band, cubeX, cubeY, cubeZ);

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
     * Exact, asserted seam bedrock substitutions (S15 + N11):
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
    public int prepareAroundTicks() {
        return PREPARE_AROUND_TICKS;
    }

    /**
     * Records a player's motion from Chunks3's beta.3 {@link PlayerMotion} callback in O(1) (S3).
     * Planning, merging, and queue submission happen once per tick in {@link #flushPlayerPrefetches()}.
     */
    @Override
    public void prepareAround(PlayerMotion motion) {
        if (extractor.isClosed() || motion == null) return;
        pendingMotions.put(motion.player(), motion);
    }

    /**
     * Once-per-tick flush of all recorded {@link #prepareAround} motions (S3): plans each active
     * player's directional and next-band frontier once, interleaves nearest-first per source band,
     * and submits each band's prefetch queue once per tick. Clears stale queues once no players are
     * active (left the dimension or all in transit).
     */
    public void flushPlayerPrefetches() {
        if (extractor.isClosed()) {
            pendingMotions.clear();
            prefetchActive = false;
            return;
        }
        int tick = server.getTickCount();
        if (pendingMotions.isEmpty()) {
            ServerLevel axis = AxisWorlds.world(server);
            if (prefetchActive && ((axis != null && axis.players().isEmpty())
                    || (tick - lastMotionTick) > PREPARE_AROUND_TICKS + 1)) {
                clearPlayerPrefetches();
            }
            return;
        }

        lastMotionTick = tick;
        EnumMap<AxisBands.Band, List<List<ChunkPos>>> perBandPaths = new EnumMap<>(AxisBands.Band.class);
        for (AxisBands.Band band : AxisWorlds.SOURCE_BANDS) {
            perBandPaths.put(band, new ArrayList<>(pendingMotions.size()));
        }

        for (PlayerMotion motion : pendingMotions.values()) {
            collectPlayerPrefetch(motion, perBandPaths);
        }
        pendingMotions.clear();

        boolean anyNonEmpty = false;
        for (AxisBands.Band band : AxisWorlds.SOURCE_BANDS) {
            List<ChunkPos> merged = AxisWorlds.mergePrefetchPaths(perBandPaths.get(band));
            if (!merged.isEmpty()) {
                anyNonEmpty = true;
            }
            extractor.syncPrefetch(band, merged);
        }
        prefetchActive = anyNonEmpty;
    }

    private static void collectPlayerPrefetch(
            PlayerMotion motion, EnumMap<AxisBands.Band, List<List<ChunkPos>>> perBandPaths) {
        double vx = motion.velocityX();
        double vy = motion.velocityY();
        double vz = motion.velocityZ();
        double hSpeed = Math.hypot(vx, vz);

        double lh = Math.hypot(motion.lookX(), motion.lookZ());
        double lx = lh > 1.0E-4 ? (motion.lookX() / lh) : 0.0;
        double lz = lh > 1.0E-4 ? (motion.lookZ() / lh) : 0.0;

        // Blend velocity and look direction for forward bias (velocity dominates when moving).
        double bx = hSpeed > 0.05 ? (vx / hSpeed) * 0.75 + lx * 0.25 : lx;
        double bz = hSpeed > 0.05 ? (vz / hSpeed) * 0.75 + lz * 0.25 : lz;
        double bLen = Math.hypot(bx, bz);
        double hx = bLen > 1.0E-4 ? (bx / bLen) : 0.0;
        double hz = bLen > 1.0E-4 ? (bz / bLen) : 0.0;

        int baseCx = motion.cubeX();
        int baseCz = motion.cubeZ();
        int blockY = (int) Math.floor(motion.y());
        int hRadius = Math.max(2, motion.horizontalRadius());
        boolean fast = hSpeed >= 0.45 || Math.abs(vy) >= 0.45;

        AxisBands.Band currentBand = AxisBands.ofY(blockY);
        if (currentBand.isSourceLayer()) {
            perBandPaths.get(currentBand).add(
                    AxisWorlds.planPlayerPrefetch(baseCx, baseCz, hx, hz, hRadius, fast));
        }

        // Pre-warm adjacent source band(s) when within ~2 cubes of a band edge or moving vertically toward one.
        for (AxisBands.Band nextBand : AxisWorlds.adjacentSourceBandsForPrefetch(blockY, vy)) {
            LinkedHashSet<ChunkPos> nextCols = new LinkedHashSet<>();
            nextCols.add(new ChunkPos(baseCx, baseCz));
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    if (dx != 0 || dz != 0) {
                        nextCols.add(new ChunkPos(baseCx + dx, baseCz + dz));
                    }
                }
            }
            if (bLen > 1.0E-4) {
                nextCols.add(new ChunkPos(baseCx + (int) Math.round(hx * 2), baseCz + (int) Math.round(hz * 2)));
            }
            perBandPaths.get(nextBand).add(new ArrayList<>(nextCols));
        }
    }

    /** Clears recorded prefetch state and unstarted prefetch queues. */
    public void clearPlayerPrefetches() {
        pendingMotions.clear();
        if (!prefetchActive) return;
        prefetchActive = false;
        for (AxisBands.Band band : AxisWorlds.SOURCE_BANDS) {
            extractor.syncPrefetch(band, List.of());
        }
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
        Holder<Biome> transBiome = transitions.biome(x, y, z);
        return transBiome != null ? transBiome : plainsBiome;
    }

    @Override
    public List<StructureStart> structureStarts(int chunkX, int chunkZ) {
        return structures.structureStarts(chunkX, chunkZ);
    }

    @Override
    @Nullable
    public StructureStart structureStart(Structure structure, int chunkX, int chunkZ) {
        return structures.structureStart(structure, chunkX, chunkZ);
    }

    @Override
    @Nullable
    public BlockPos locate(Predicate<Structure> structure, int x, int z, int radius) {
        return structures.locate(structure, x, z, radius);
    }

    @Override
    @Nullable
    public Pair<BlockPos, Holder<Biome>> findBiome(
            Predicate<Holder<Biome>> biomes, BlockPos from, int radius, int horizontalStep) {
        return structures.findBiome(biomes, from, radius, horizontalStep);
    }

    /** Far columns come from noise with trees and buildings worked out from the seed; explored cubes replace them. */
    @Override
    public boolean farColumnsApproximate() {
        // Off with -Daxismundi.farFeatures=false: far columns are bare noise ground again, as before far features.
        return AxisFarColumn.FEATURES;
    }

    /** Far columns kept on disk with trees and buildings are never used with them switched off, nor the other way. */
    @Override
    public String farFingerprint() {
        return AxisFarColumn.FEATURES ? "far-features-1" : "";
    }

    /** Far columns also carry End islands far above; trees and buildings stand on the Overworld's ground below them. */
    @Override
    public int farGroundCeiling() {
        return AxisBands.OVERWORLD_MAX_Y + 1;
    }

    @Override
    public void farColumn(int level, int columnX, int columnZ, FarColumn out) {
        if (extractor.isClosed()) return;
        farColumnBuilder.fill(level, columnX, columnZ, out, extractor::isClosed);
    }

    public void close() {
        pendingMotions.clear();
        prefetchActive = false;
        extractor.close();
        transitions.clearCache();
        structures.clearCache();
        farColumnBuilder.clearCache();
    }
}
