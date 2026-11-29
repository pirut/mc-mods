package io.github.pirut.axismundi.gen;

import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisWorlds;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiFunction;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.GrowingPlantHeadBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.levelgen.DensityFunction;

/**
 * Procedural blended transitions for Axis Mundi (S15 + N11, design §1.4):
 * <ul>
 *   <li><b>Lower Transition ({@code Y -272..-65}, cubes {@code -17..-5}):</b> blends upward from
 *       netherrack and blackstone through basalt, magma, and enclosed lava pockets (with a full
 *       6-neighbor solid shell across cube borders) into tuff and deepslate using a vertical blend
 *       factor plus deterministic seeded 3D noise so there is no flat shelf at either seam. Sparse
 *       stepped natural vents (with offset landings capping uninterrupted drops at {@code <= 23}
 *       blocks) open strictly when BOTH source mouths are already continuously open and dry after
 *       the approved seam substitutions; blocked candidates remain mineable approaches.</li>
 *   <li><b>Upper Transition ({@code Y 320..639}, cubes {@code 20..39}):</b> sparse floating
 *       end-stone and obsidian-flecked islets strictly within {@code 336..607} and outside
 *       {@code r < 128} of {@code (0, 0)}, ramping from sparse near {@code Y = 336} to ~3-5%
 *       projected coverage near {@code Y = 600..607} with larger islets toward the top.</li>
 * </ul>
 *
 * <p>Zero unbreakable blocks are ever placed in either band, and zero blocks outside
 * {@code -272..-65} or {@code 320..639} are ever modified.
 */
public final class AxisTransitions {
    /** Horizontal cell size for deterministic candidate vent sites (multiple of 16). */
    public static final int VENT_CELL_SIZE = 64;
    /** Margin inside each vent cell so a stepped vent shaft never crosses a cell boundary. */
    public static final int VENT_CELL_MARGIN = 12;
    /** Maximum horizontal reach (stepped landings + radius + rim) of a vent from its anchor. */
    public static final int MAX_VENT_EXTENT = 9;

    /** Exact multi-block mouth footprint (5-block '+' cross matching chimney radius squared 1.32). */
    public static final int[][] VENT_MOUTH_OFFSETS = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    /** Vertical height between stepped vent landings (16 + 3 landing headroom = 19 <= 23 safe fall). */
    public static final int VENT_TIER_HEIGHT = 16;
    /** Vertical headroom of each horizontal offset landing connecting adjacent chimneys. */
    public static final int VENT_LANDING_HEIGHT = 3;
    /** Horizontal step between consecutive vent chimney centers (strictly non-overlapping crosses). */
    public static final int VENT_STEP_OFFSET = 3;
    private static final double VENT_CHIMNEY_R2 = 1.32;
    private static final int[][] VENT_TIER_CYCLE = {
        {0, 0},
        {VENT_STEP_OFFSET, 0},
        {VENT_STEP_OFFSET, VENT_STEP_OFFSET},
        {0, VENT_STEP_OFFSET}
    };
    private static final int VENT_TIER_COUNT =
            ((AxisBands.LOWER_TRANSITION_MAX_Y - AxisBands.LOWER_TRANSITION_MIN_Y) / VENT_TIER_HEIGHT) + 1;

    /** Horizontal cell size for upper-transition floating islets (multiple of 16). */
    public static final int ISLET_CELL_SIZE = 64;
    /** Clear cylindrical radius around (0, 0) for the dragon arena approach. */
    public static final int ISLET_EXCLUSION_RADIUS = 128;
    /** Strict vertical placement bounds for upper-transition islets (well below 640, above 320). */
    public static final int ISLET_MIN_Y = 336;
    public static final int ISLET_MAX_Y = 607;

    /** Six vertical strata across {@code 336..607} with monotonically increasing probability & radii. */
    static final int[] ISLET_LAYER_MIN_Y = {336, 384, 432, 480, 528, 576};
    static final int[] ISLET_LAYER_MAX_Y = {383, 431, 479, 527, 575, 607};
    static final double[] ISLET_LAYER_PROB = {0.10, 0.16, 0.26, 0.38, 0.54, 0.68};
    static final double[] ISLET_LAYER_MIN_R = {2.6, 3.2, 4.2, 5.4, 6.8, 8.6};
    static final double[] ISLET_LAYER_MAX_R = {4.2, 5.2, 6.6, 8.2, 10.0, 12.2};

    /** Minimum consecutive dry air depth required directly at each seam mouth (S1). */
    public static final int MIN_CONTINUOUS_MOUTH_AIR = 2;
    /** Dry fluid-clearance check depth from each seam mouth (S1). */
    public static final int MOUTH_FLUID_CLEARANCE = 4;

    private static final int VENT_CACHE_CAPACITY = 4096;

    /** Predicate verifying whether both source mouths are already continuously open & dry at {@code (worldX, worldZ)}. */
    @FunctionalInterface
    public interface VentEndpointProbe {
        boolean areBothEndpointsOpen(int worldX, int worldZ);
    }

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState CAVE_AIR = Blocks.CAVE_AIR.defaultBlockState();
    private static final BlockState NETHERRACK = Blocks.NETHERRACK.defaultBlockState();
    private static final BlockState BLACKSTONE = Blocks.BLACKSTONE.defaultBlockState();
    private static final BlockState BASALT_Y = Blocks.BASALT.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
    private static final BlockState MAGMA = Blocks.MAGMA_BLOCK.defaultBlockState();
    private static final BlockState LAVA = Blocks.LAVA.defaultBlockState();
    private static final BlockState TUFF = Blocks.TUFF.defaultBlockState();
    private static final BlockState DEEPSLATE = Blocks.DEEPSLATE.defaultBlockState();
    private static final BlockState END_STONE = Blocks.END_STONE.defaultBlockState();
    private static final BlockState OBSIDIAN = Blocks.OBSIDIAN.defaultBlockState();
    private static final BlockState TWISTING_VINES_PLANT = Blocks.TWISTING_VINES_PLANT.defaultBlockState();
    private static final BlockState TWISTING_VINES_TIP = Blocks.TWISTING_VINES.defaultBlockState()
            .setValue(GrowingPlantHeadBlock.AGE, GrowingPlantHeadBlock.MAX_AGE);

    private static final int[][] CARDINAL_DIRS = {
        {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}
    };

    private final long seed;
    private final AxisNoise lithologyNoise;
    private final AxisNoise detailNoise;
    private final AxisNoise basaltNoise;
    private final AxisNoise magmaNoise;
    private final AxisNoise pocketNoise;
    private final AxisNoise caveNoiseA;
    private final AxisNoise caveNoiseB;
    private final AxisNoise chamberNoise;
    private final AxisNoise isletNoise;
    private final AxisNoise biomeNoise;

    @Nullable private final MinecraftServer server;
    @Nullable private final Registry<Biome> biomeRegistry;
    @Nullable private final Holder<Biome> dripstoneCavesBiome;
    @Nullable private final Holder<Biome> voidBiome;
    @Nullable private final Holder<Biome> smallEndIslandsBiome;
    @Nullable private final Holder<Biome> netherWastesBiome;

    private final VentEndpointProbe ventProbe;
    private final Map<Long, Boolean> ventOpenCache = Collections.synchronizedMap(
            new LinkedHashMap<>(VENT_CACHE_CAPACITY + 1, 0.75F, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Long, Boolean> eldest) {
                    return size() > VENT_CACHE_CAPACITY;
                }
            });

    /** Live constructor wired to source levels and {@link SourceLayerExtractor}. */
    public AxisTransitions(
            MinecraftServer server,
            long seed,
            Registry<Biome> biomeRegistry,
            SourceLayerExtractor extractor) {
        this(seed, server, biomeRegistry, (vx, vz) -> probeSourceEndpoints(server, extractor, vx, vz));
    }

    /** Test-friendly constructor with an injectable {@link VentEndpointProbe}. */
    public AxisTransitions(long seed, VentEndpointProbe ventProbe) {
        this(seed, null, null, ventProbe);
    }

    private AxisTransitions(
            long seed,
            @Nullable MinecraftServer server,
            @Nullable Registry<Biome> biomeRegistry,
            VentEndpointProbe ventProbe) {
        this.seed = seed;
        this.server = server;
        this.biomeRegistry = biomeRegistry;
        this.ventProbe = ventProbe;

        this.lithologyNoise = new AxisNoise(AxisNoise.mix64(seed ^ 0x1A2B3C4D5E6F7781L));
        this.detailNoise = new AxisNoise(AxisNoise.mix64(seed ^ 0x2B3C4D5E6F778892L));
        this.basaltNoise = new AxisNoise(AxisNoise.mix64(seed ^ 0x3C4D5E6F778899A3L));
        this.magmaNoise = new AxisNoise(AxisNoise.mix64(seed ^ 0x4D5E6F778899AAB4L));
        this.pocketNoise = new AxisNoise(AxisNoise.mix64(seed ^ 0x5E6F778899AABBC5L));
        this.caveNoiseA = new AxisNoise(AxisNoise.mix64(seed ^ 0x6F778899AABBCCD6L));
        this.caveNoiseB = new AxisNoise(AxisNoise.mix64(seed ^ 0x778899AABBCCDDE7L));
        this.chamberNoise = new AxisNoise(AxisNoise.mix64(seed ^ 0x8899AABBCCDDEEF8L));
        this.isletNoise = new AxisNoise(AxisNoise.mix64(seed ^ 0xAABBCCDDEEFF001AL));
        this.biomeNoise = new AxisNoise(AxisNoise.mix64(seed ^ 0xBBCCDDEEFF00112BL));

        if (biomeRegistry != null) {
            this.dripstoneCavesBiome = biomeRegistry.getHolderOrThrow(Biomes.DRIPSTONE_CAVES);
            this.voidBiome = biomeRegistry.getHolderOrThrow(Biomes.THE_VOID);
            this.smallEndIslandsBiome = biomeRegistry.getHolderOrThrow(Biomes.SMALL_END_ISLANDS);
            this.netherWastesBiome = biomeRegistry.getHolderOrThrow(Biomes.NETHER_WASTES);
        } else {
            this.dripstoneCavesBiome = null;
            this.voidBiome = null;
            this.smallEndIslandsBiome = null;
            this.netherWastesBiome = null;
        }
    }

    public long seed() {
        return seed;
    }

    public void clearCache() {
        ventOpenCache.clear();
    }

    // ---------------------------------------------------------------------------------------------
    // Source mouth openness checks (S1, S15 + N11)
    // ---------------------------------------------------------------------------------------------

    /**
     * Applies the approved seam bedrock substitution to a raw source block state before checking
     * whether a mouth voxel is open: bedrock in the Nether roof seam ({@code native Y 123..127}) or
     * Overworld floor seam ({@code native Y -64..-60}) becomes solid rock (S1).
     */
    static BlockState postSubstitutionState(AxisBands.Band band, BlockState raw, int nativeY) {
        if (!raw.is(Blocks.BEDROCK)) return raw;
        int worldY = nativeY + band.offsetY();
        if (band == AxisBands.Band.NETHER && AxisBands.isNetherRoofSeamY(worldY)) {
            return NETHERRACK;
        }
        if (band == AxisBands.Band.OVERWORLD && AxisBands.isOverworldFloorSeamY(worldY)) {
            return DEEPSLATE;
        }
        return raw;
    }

    /**
     * Live {@link VentEndpointProbe}: checks whether BOTH the Overworld floor mouth and Nether roof
     * mouth are continuously open and dry across the entire multi-block mouth footprint
     * ({@link #VENT_MOUTH_OFFSETS}) after the approved seam bedrock substitutions (S1).
     * Never modifies either source layer; blocked candidates remain mineable approaches.
     */
    public static boolean probeSourceEndpoints(SourceLayerExtractor extractor, int worldX, int worldZ) {
        return probeSourceEndpoints(null, extractor, worldX, worldZ);
    }

    public static boolean probeSourceEndpoints(
            @Nullable MinecraftServer server,
            SourceLayerExtractor extractor,
            int worldX,
            int worldZ) {
        if (extractor == null || extractor.isClosed()) return false;
        // Fast zero-chunk-load NoiseRouter.finalDensity pre-filter across the mouth: rejects plugged
        // columns in microseconds while every accepted candidate is strictly verified against real
        // FEATURES snapshots after approved seam substitutions.
        if (server != null) {
            ServerLevel ow = AxisWorlds.sourceOverworld(server);
            ServerLevel nether = AxisWorlds.sourceNether(server);
            if (ow != null && !densityIndicatesOverworldOpen(ow, worldX, worldZ)) {
                return false;
            }
            if (nether != null && !densityIndicatesNetherOpen(nether, worldX, worldZ)) {
                return false;
            }
        }

        BiFunction<Integer, Integer, SourceColumnSnapshot> owLookup =
                (cx, cz) -> fetchSnapshotForProbe(extractor, AxisBands.Band.OVERWORLD, cx, cz);
        if (!isOverworldMouthOpen(owLookup, worldX, worldZ)) {
            return false;
        }
        BiFunction<Integer, Integer, SourceColumnSnapshot> netherLookup =
                (cx, cz) -> fetchSnapshotForProbe(extractor, AxisBands.Band.NETHER, cx, cz);
        return isNetherMouthOpen(netherLookup, worldX, worldZ);
    }

    @Nullable
    private static SourceColumnSnapshot fetchSnapshotForProbe(
            SourceLayerExtractor extractor, AxisBands.Band band, int chunkX, int chunkZ) {
        SourceColumnSnapshot snap = extractor.getCached(band, chunkX, chunkZ);
        if (snap != null) return snap;
        if (AxisGenerator.isAsyncNearCubeWorker()) {
            extractor.requestSnapshot(band, chunkX, chunkZ);
            throw new AxisGenerator.SourcePendingException(band, chunkX, chunkZ);
        }
        return extractor.getSnapshot(band, chunkX, chunkZ);
    }

    /**
     * Pure-math noise pre-filter checking whether vanilla Overworld {@code finalDensity} is open
     * directly at the floor mouth ({@code native Y -64..-63}) across the mouth footprint.
     */
    public static boolean densityIndicatesOverworldOpen(ServerLevel sourceOverworld, int worldX, int worldZ) {
        DensityFunction density = sourceOverworld.getChunkSource().randomState().router().finalDensity();
        for (int[] off : VENT_MOUTH_OFFSETS) {
            int wx = worldX + off[0];
            int wz = worldZ + off[1];
            for (int y = AxisBands.OVERWORLD_MIN_Y; y < AxisBands.OVERWORLD_MIN_Y + MIN_CONTINUOUS_MOUTH_AIR; y++) {
                if (density.compute(new DensityFunction.SinglePointContext(wx, y, wz)) > 0.0) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Pure-math noise pre-filter checking whether vanilla Nether {@code finalDensity} is open
     * directly at the roof mouth ({@code native Y 127..126}) across the mouth footprint.
     */
    public static boolean densityIndicatesNetherOpen(ServerLevel sourceNether, int worldX, int worldZ) {
        DensityFunction density = sourceNether.getChunkSource().randomState().router().finalDensity();
        int topNativeY = AxisBands.NETHER_MAX_Y - AxisBands.NETHER_OFFSET; // 127
        for (int[] off : VENT_MOUTH_OFFSETS) {
            int wx = worldX + off[0];
            int wz = worldZ + off[1];
            for (int y = topNativeY; y > topNativeY - MIN_CONTINUOUS_MOUTH_AIR; y--) {
                if (density.compute(new DensityFunction.SinglePointContext(wx, y, wz)) > 0.0) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Returns {@code true} iff EVERY column in the multi-block Nether roof mouth around
     * {@code (worldX, worldZ)} has a continuous dry opening starting at {@code native Y = 127}
     * downward after the approved seam bedrock substitutions (S1).
     */
    public static boolean isNetherMouthOpen(
            BiFunction<Integer, Integer, SourceColumnSnapshot> snapshotAtChunk, int worldX, int worldZ) {
        for (int[] off : VENT_MOUTH_OFFSETS) {
            int wx = worldX + off[0];
            int wz = worldZ + off[1];
            SourceColumnSnapshot snap = snapshotAtChunk.apply(wx >> 4, wz >> 4);
            if (!isNetherEndpointOpen(snap, wx & 15, wz & 15)) {
                return false;
            }
        }
        // N2: Require a real dry sturdy Nether floor beneath Tier 0's twisting vine column within
        // cubeY = -18 (native Y 112..125) so the vine roots directly on the floor the player stands on.
        int vineX = tierVineX(worldX, 0);
        int vineZ = tierVineZ(worldZ, 0);
        SourceColumnSnapshot vineSnap = snapshotAtChunk.apply(vineX >> 4, vineZ >> 4);
        return hasSolidNetherVineFloor(vineSnap, vineX & 15, vineZ & 15);
    }

    /**
     * Returns {@code true} iff {@code (localX, localZ)} has continuous dry air from {@code native Y = 127}
     * down to a sturdy solid non-fluid floor within the top Nether section ({@code native Y 112..125},
     * world {@code Y -288..-275}) so Tier 0's twisting vine anchors on real Nether footing (N2).
     */
    public static boolean hasSolidNetherVineFloor(@Nullable SourceColumnSnapshot netherSnap, int localX, int localZ) {
        if (netherSnap == null) return false;
        int topNativeY = AxisBands.NETHER_MAX_Y - AxisBands.NETHER_OFFSET; // 127
        int minNativeY = topNativeY - 15;                                   // 112 (cubeY = -18)
        for (int nativeY = topNativeY; nativeY >= minNativeY; nativeY--) {
            BlockState raw = blockStateAt(netherSnap, localX, nativeY, localZ);
            if (raw == null) return false;
            BlockState effective = postSubstitutionState(AxisBands.Band.NETHER, raw, nativeY);
            if (!effective.getFluidState().isEmpty()) {
                return false;
            }
            if (effective.isAir()) {
                continue;
            }
            return nativeY <= topNativeY - MIN_CONTINUOUS_MOUTH_AIR
                    && effective.isFaceSturdy(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, Direction.UP);
        }
        return false;
    }

    /**
     * Returns {@code true} iff EVERY column in the multi-block Overworld floor mouth around
     * {@code (worldX, worldZ)} has a continuous dry opening starting at {@code native Y = -64}
     * upward after the approved seam bedrock substitutions (S1).
     */
    public static boolean isOverworldMouthOpen(
            BiFunction<Integer, Integer, SourceColumnSnapshot> snapshotAtChunk, int worldX, int worldZ) {
        for (int[] off : VENT_MOUTH_OFFSETS) {
            int wx = worldX + off[0];
            int wz = worldZ + off[1];
            SourceColumnSnapshot snap = snapshotAtChunk.apply(wx >> 4, wz >> 4);
            if (!isOverworldEndpointOpen(snap, wx & 15, wz & 15)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns {@code true} iff the Nether source column at {@code (localX, localZ)} has a
     * continuous dry air opening starting RIGHT at {@code native Y = 127} downward for at least
     * {@link #MIN_CONTINUOUS_MOUTH_AIR} blocks after approved seam substitutions, with zero fluids
     * within {@link #MOUTH_FLUID_CLEARANCE} blocks (S1).
     */
    public static boolean isNetherEndpointOpen(@Nullable SourceColumnSnapshot netherSnap, int localX, int localZ) {
        if (netherSnap == null) return false;
        int topNativeY = AxisBands.NETHER_MAX_Y - AxisBands.NETHER_OFFSET; // 127
        for (int i = 0; i < MOUTH_FLUID_CLEARANCE; i++) {
            int nativeY = topNativeY - i;
            BlockState raw = blockStateAt(netherSnap, localX, nativeY, localZ);
            if (raw == null) return false;
            BlockState effective = postSubstitutionState(AxisBands.Band.NETHER, raw, nativeY);
            if (!effective.getFluidState().isEmpty()) {
                return false;
            }
            if (i < MIN_CONTINUOUS_MOUTH_AIR && !effective.isAir()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns {@code true} iff the Overworld source column at {@code (localX, localZ)} has a
     * continuous dry air opening starting RIGHT at {@code native Y = -64} upward for at least
     * {@link #MIN_CONTINUOUS_MOUTH_AIR} blocks after approved seam substitutions, with zero fluids
     * within {@link #MOUTH_FLUID_CLEARANCE} blocks (S1).
     */
    public static boolean isOverworldEndpointOpen(@Nullable SourceColumnSnapshot overworldSnap, int localX, int localZ) {
        if (overworldSnap == null) return false;
        int botNativeY = AxisBands.OVERWORLD_MIN_Y; // -64
        for (int i = 0; i < MOUTH_FLUID_CLEARANCE; i++) {
            int nativeY = botNativeY + i;
            BlockState raw = blockStateAt(overworldSnap, localX, nativeY, localZ);
            if (raw == null) return false;
            BlockState effective = postSubstitutionState(AxisBands.Band.OVERWORLD, raw, nativeY);
            if (!effective.getFluidState().isEmpty()) {
                return false;
            }
            if (i < MIN_CONTINUOUS_MOUTH_AIR && !effective.isAir()) {
                return false;
            }
        }
        return true;
    }

    @Nullable
    private static BlockState blockStateAt(SourceColumnSnapshot snap, int localX, int nativeY, int localZ) {
        SourceColumnSnapshot.SectionCopy sec = snap.sectionForNativeY(nativeY >> 4);
        if (sec == null) return null;
        return sec.states().get(localX & 15, nativeY & 15, localZ & 15);
    }

    // ---------------------------------------------------------------------------------------------
    // Deterministic candidate vent site placement & stepped offset landings (S4)
    // ---------------------------------------------------------------------------------------------

    /** Deterministic candidate vent anchor {@code (vx, 0, vz)} inside vent cell {@code (cellX, cellZ)}. */
    public static BlockPos ventCandidateForCell(long seed, int cellX, int cellZ) {
        long h = AxisNoise.hash2(seed ^ 0x517CC1B727220A95L, cellX, cellZ);
        int span = VENT_CELL_SIZE - 2 * VENT_CELL_MARGIN;
        int ox = VENT_CELL_MARGIN + AxisNoise.boundedInt(h, span);
        int oz = VENT_CELL_MARGIN + AxisNoise.boundedInt(AxisNoise.mix64(h), span);
        return new BlockPos(cellX * VENT_CELL_SIZE + ox, 0, cellZ * VENT_CELL_SIZE + oz);
    }

    /** Returns whether the candidate vent in cell {@code (cellX, cellZ)} is open (cached). */
    public boolean isVentOpenForCell(int cellX, int cellZ) {
        long cellKey = (((long) cellX) << 32) ^ (cellZ & 0xFFFF_FFFFL);
        Boolean cached = ventOpenCache.get(cellKey);
        if (cached != null) return cached;
        BlockPos anchor = ventCandidateForCell(seed, cellX, cellZ);
        boolean open = ventProbe.areBothEndpointsOpen(anchor.getX(), anchor.getZ());
        ventOpenCache.put(cellKey, open);
        return open;
    }

    private static int tierForY(int y) {
        int rel = y - AxisBands.LOWER_TRANSITION_MIN_Y;
        return Math.max(0, Math.floorDiv(rel, VENT_TIER_HEIGHT));
    }

    private static int tierCenterX(int vx, int tier) {
        return vx + VENT_TIER_CYCLE[tier & 3][0];
    }

    private static int tierCenterZ(int vz, int tier) {
        return vz + VENT_TIER_CYCLE[tier & 3][1];
    }
    static int tierVineX(int vx, int tier) {
        int cx = tierCenterX(vx, tier);
        int nextX = tierCenterX(vx, tier + 1);
        return cx + Integer.signum(nextX - cx);
    }

    static int tierVineZ(int vz, int tier) {
        int cz = tierCenterZ(vz, tier);
        int nextZ = tierCenterZ(vz, tier + 1);
        return cz + Integer.signum(nextZ - cz);
    }

    private static int tierVineMinY(int tier) {
        // Tier 0 starts right at Y = -272, continuing seamlessly from the twisting vine rooted on the
        // actual solid Nether floor in cubeY = -18 (decorateOpenVentNetherMouth, N2).
        return AxisBands.LOWER_TRANSITION_MIN_Y + tier * VENT_TIER_HEIGHT;
    }

    /**
     * When {@code (cubeX, cubeY, cubeZ)} is the top Nether cube ({@code cubeY == -18}) containing an
     * open vent's Tier 0 twisting vine column, roots {@link Blocks#TWISTING_VINES_PLANT} directly on
     * the real sturdy Nether floor and grows it flush up to {@code Y = -273} so it connects seamlessly
     * into Lower Transition at {@code Y = -272} (N2). No-op when no vent is open in this cell.
     */
    public void decorateOpenVentNetherMouth(LevelChunkSection section, int cubeX, int cubeY, int cubeZ) {
        if (cubeY != AxisBands.NETHER_MAX_CUBE_Y) {
            return;
        }
        int baseX = cubeX << 4;
        int baseZ = cubeZ << 4;
        int cellX = Math.floorDiv(baseX, VENT_CELL_SIZE);
        int cellZ = Math.floorDiv(baseZ, VENT_CELL_SIZE);
        BlockPos anchor = ventCandidateForCell(seed, cellX, cellZ);
        int vineX = tierVineX(anchor.getX(), 0);
        int vineZ = tierVineZ(anchor.getZ(), 0);
        if (vineX < baseX || vineX >= baseX + 16 || vineZ < baseZ || vineZ >= baseZ + 16) {
            return;
        }
        if (!isVentOpenForCell(cellX, cellZ)) {
            return;
        }
        int lx = vineX & 15;
        int lz = vineZ & 15;
        int floorLocalY = -1;
        for (int ly = 15; ly >= 0; ly--) {
            BlockState s = section.getBlockState(lx, ly, lz);
            if (!s.getFluidState().isEmpty()) {
                return;
            }
            if (s.isAir()) {
                continue;
            }
            if (ly <= 15 - MIN_CONTINUOUS_MOUTH_AIR
                    && s.isFaceSturdy(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, Direction.UP)) {
                floorLocalY = ly;
            }
            break;
        }
        if (floorLocalY < 0) {
            return;
        }
        for (int ly = floorLocalY + 1; ly < 16; ly++) {
            section.setBlockState(lx, ly, lz, TWISTING_VINES_PLANT, false);
        }
        section.recalcBlockCounts();
    }

    private static int tierVineMaxY(int tier) {
        // Tiers 0..11 rise into the next landing (feet + head) with air at inTierY=2 above the tip;
        // top tier 12 rises flush to -65 directly beneath the verified open Overworld mouth at -64.
        return tier >= VENT_TIER_COUNT - 1
                ? AxisBands.LOWER_TRANSITION_MAX_Y
                : AxisBands.LOWER_TRANSITION_MIN_Y + (tier + 1) * VENT_TIER_HEIGHT + 1;
    }

    /**
     * Returns the twisting vine state lining one wall of each stepped vent tier (N2), or {@code null}
     * if {@code (x, y, z)} is not part of a vine column. Every column base rests directly on solid
     * non-magma stone inside the Lower Transition so vines survive vanilla block updates.
     */
    @Nullable
    private static BlockState ventVineState(int x, int y, int z, int vx, int vz) {
        if (y < AxisBands.LOWER_TRANSITION_MIN_Y || y > AxisBands.LOWER_TRANSITION_MAX_Y) {
            return null;
        }
        int tier = tierForY(y);
        for (int t = Math.max(0, tier - 1); t <= tier; t++) {
            if (x == tierVineX(vx, t) && z == tierVineZ(vz, t)) {
                int minY = tierVineMinY(t);
                int maxY = tierVineMaxY(t);
                if (y >= minY && y <= maxY) {
                    return y == maxY ? TWISTING_VINES_TIP : TWISTING_VINES_PLANT;
                }
            }
        }
        return null;
    }

    private static boolean isVentVineSupport(int x, int y, int z, int vx, int vz) {
        if (y < AxisBands.LOWER_TRANSITION_MIN_Y || y >= AxisBands.LOWER_TRANSITION_MAX_Y) {
            return false;
        }
        int aboveTier = tierForY(y + 1);
        return y + 1 == tierVineMinY(aboveTier)
                && x == tierVineX(vx, aboveTier)
                && z == tierVineZ(vz, aboveTier);
    }

    /**
     * Returns {@code true} iff {@code (x, y, z)} lies inside an open stepped vent chimney or one of
     * its 3-block-tall horizontal offset landings (max uninterrupted vertical fall {@code <= 19}
     * blocks, well within vanilla's 23-block safe fall limit, S4).
     */
    private static boolean isInsideSteppedVentAir(int x, int y, int z, int vx, int vz) {
        int relY = y - AxisBands.LOWER_TRANSITION_MIN_Y;
        if (relY < 0 || y > AxisBands.LOWER_TRANSITION_MAX_Y) return false;

        int tier = Math.floorDiv(relY, VENT_TIER_HEIGHT);
        int inTierY = relY - tier * VENT_TIER_HEIGHT;

        // 1. Vertical chimney segment for this tier (5-block '+' cross centered at tierCenter).
        int cx = tierCenterX(vx, tier);
        int cz = tierCenterZ(vz, tier);
        int dx = x - cx;
        int dz = z - cz;
        if (dx * dx + dz * dz <= VENT_CHIMNEY_R2) {
            return true;
        }

        // 2. Horizontal offset landing at the bottom of tiers >= 1 (y in [tierStart .. tierStart + 2]),
        // connecting the previous tier's chimney top to this tier's chimney base.
        if (tier > 0 && inTierY < VENT_LANDING_HEIGHT) {
            int px = tierCenterX(vx, tier - 1);
            int pz = tierCenterZ(vz, tier - 1);
            int minX = Math.min(px, cx);
            int maxX = Math.max(px, cx);
            int minZ = Math.min(pz, cz);
            int maxZ = Math.max(pz, cz);
            if (x >= minX && x <= maxX && z >= minZ && z <= maxZ) {
                return true;
            }
            // Include the landing headroom right over the previous chimney mouth so transitions step cleanly.
            int pdx = x - px;
            int pdz = z - pz;
            if (pdx * pdx + pdz * pdz <= VENT_CHIMNEY_R2) {
                return true;
            }
        }
        return false;
    }

    private static boolean isInsideVentEnvelope(int x, int z, int vx, int vz) {
        // Covers all 4 stepped chimney centers {0, +3} plus a 3-block solid landing shell.
        return x >= vx - 3 && x <= vx + VENT_STEP_OFFSET + 3
                && z >= vz - 3 && z <= vz + VENT_STEP_OFFSET + 3;
    }

    // ---------------------------------------------------------------------------------------------
    // Lower Transition generation (Y -272..-65, cubes -17..-5)
    // ---------------------------------------------------------------------------------------------

    public LevelChunkSection generateLower(int cubeX, int cubeY, int cubeZ) {
        int baseX = cubeX << 4;
        int baseY = cubeY << 4;
        int baseZ = cubeZ << 4;

        int cellX = Math.floorDiv(baseX, VENT_CELL_SIZE);
        int cellZ = Math.floorDiv(baseZ, VENT_CELL_SIZE);
        BlockPos anchor = ventCandidateForCell(seed, cellX, cellZ);
        int vx = anchor.getX();
        int vz = anchor.getZ();

        // Only query the vent endpoint probe for cubes horizontally near the cell's candidate site.
        boolean nearCandidate = vx >= baseX - MAX_VENT_EXTENT && vx <= baseX + 15 + MAX_VENT_EXTENT
                && vz >= baseZ - MAX_VENT_EXTENT && vz <= baseZ + 15 + MAX_VENT_EXTENT;
        boolean ventOpen = nearCandidate && isVentOpenForCell(cellX, cellZ);

        PalettedContainer<BlockState> states = new PalettedContainer<>(
                Block.BLOCK_STATE_REGISTRY, DEEPSLATE, PalettedContainer.Strategy.SECTION_STATES);

        for (int ly = 0; ly < 16; ly++) {
            int wy = baseY + ly;
            for (int lz = 0; lz < 16; lz++) {
                int wz = baseZ + lz;
                for (int lx = 0; lx < 16; lx++) {
                    int wx = baseX + lx;
                    BlockState state = sampleLowerBlock(wx, wy, wz, ventOpen, vx, vz);
                    states.set(lx, ly, lz, state);
                }
            }
        }

        PalettedContainer<Holder<Biome>> biomes = buildTransitionBiomes(AxisBands.Band.LOWER_TRANSITION, baseX, baseY, baseZ);
        LevelChunkSection section = new LevelChunkSection(states, biomes);
        section.recalcBlockCounts();
        return section;
    }

    /**
     * Pure deterministic block sampler for a single Lower Transition coordinate {@code (x, y, z)}.
     * Exposed for direct unit testing and cross-section visualization.
     */
    public BlockState sampleLowerBlock(int x, int y, int z) {
        int cellX = Math.floorDiv(x, VENT_CELL_SIZE);
        int cellZ = Math.floorDiv(z, VENT_CELL_SIZE);
        BlockPos anchor = ventCandidateForCell(seed, cellX, cellZ);
        int vx = anchor.getX();
        int vz = anchor.getZ();
        boolean near = Math.abs(x - vx) <= MAX_VENT_EXTENT && Math.abs(z - vz) <= MAX_VENT_EXTENT;
        boolean ventOpen = near && isVentOpenForCell(cellX, cellZ);
        return sampleLowerBlock(x, y, z, ventOpen, vx, vz);
    }

    /**
     * Evaluates whether {@code (x, y, z)} is carved air (either stepped vent or natural 3D cavern).
     * Pure world-space function so lava-shell checks work seamlessly across all cube borders (S5).
     */
    private boolean isLowerCarvedAir(int x, int y, int z) {
        if (y < AxisBands.LOWER_TRANSITION_MIN_Y || y > AxisBands.LOWER_TRANSITION_MAX_Y) {
            return false;
        }
        int cellX = Math.floorDiv(x, VENT_CELL_SIZE);
        int cellZ = Math.floorDiv(z, VENT_CELL_SIZE);
        BlockPos anchor = ventCandidateForCell(seed, cellX, cellZ);
        int vx = anchor.getX();
        int vz = anchor.getZ();
        if (Math.abs(x - vx) <= MAX_VENT_EXTENT && Math.abs(z - vz) <= MAX_VENT_EXTENT
                && isVentOpenForCell(cellX, cellZ)) {
            if (ventVineState(x, y, z, vx, vz) != null || isInsideSteppedVentAir(x, y, z, vx, vz)) {
                return true;
            }
            if (isInsideVentEnvelope(x, z, vx, vz)) {
                return false;
            }
        }
        return isNaturalLowerCaveAir(x, y, z);
    }

    private boolean isNaturalLowerCaveAir(int x, int y, int z) {
        double seamTaper = Math.min(1.0, Math.min(
                (y - AxisBands.LOWER_TRANSITION_MIN_Y) / 6.0,
                (AxisBands.LOWER_TRANSITION_MAX_Y - y) / 6.0));
        if (seamTaper <= 0.0) return false;
        double ca = caveNoiseA.fbm3(x * 0.025, y * 0.032, z * 0.025, 2);
        double cb = caveNoiseB.fbm3(x * 0.025 + 31.7, y * 0.032, z * 0.025 - 19.3, 2);
        double tunnelDist = ca * ca + cb * cb;
        if (tunnelDist < 0.011 * seamTaper) {
            return true;
        }
        double chamber = chamberNoise.fbm3(x * 0.018, y * 0.026, z * 0.018, 2);
        return chamber > 0.68 - 0.14 * seamTaper;
    }

    BlockState sampleLowerBlock(int x, int y, int z, boolean ventOpen, int vx, int vz) {
        double tRaw = (y - AxisBands.LOWER_TRANSITION_MIN_Y)
                / (double) (AxisBands.LOWER_TRANSITION_MAX_Y - AxisBands.LOWER_TRANSITION_MIN_Y);
        double warp = lithologyNoise.fbm3(x * 0.028, y * 0.020, z * 0.028, 3);
        double t = tRaw + warp * 0.17;
        double strata = detailNoise.noise3(x * 0.085, y * 0.055, z * 0.085);
        double column = basaltNoise.noise2(x * 0.14, z * 0.14);
        double magma = magmaNoise.noise3(x * 0.075, y * 0.075, z * 0.075);

        // 1. Stepped natural vent shaft strictly inside -272..-65, ONLY when both mouths are open (S1, S4).
        boolean inVentRim = false;
        if (ventOpen) {
            BlockState vine = ventVineState(x, y, z, vx, vz);
            if (vine != null) {
                return vine;
            }
            if (isInsideSteppedVentAir(x, y, z, vx, vz)) {
                return CAVE_AIR;
            }
            if (isInsideVentEnvelope(x, z, vx, vz)) {
                inVentRim = true;
            }
        }

        // 2. Organic 3D caverns & tunnels (tapered smoothly over 6 blocks near both seams;
        //    suppressed inside an open vent's landing shell so landings stay solid).
        double seamTaper = Math.min(1.0, Math.min(
                (y - AxisBands.LOWER_TRANSITION_MIN_Y) / 6.0,
                (AxisBands.LOWER_TRANSITION_MAX_Y - y) / 6.0));
        double tunnelDist = 1.0;
        double chamber = -1.0;
        if (!inVentRim && seamTaper > 0.0) {
            double ca = caveNoiseA.fbm3(x * 0.025, y * 0.032, z * 0.025, 2);
            double cb = caveNoiseB.fbm3(x * 0.025 + 31.7, y * 0.032, z * 0.025 - 19.3, 2);
            tunnelDist = ca * ca + cb * cb;
            if (tunnelDist < 0.011 * seamTaper) {
                return CAVE_AIR;
            }
            chamber = chamberNoise.fbm3(x * 0.018, y * 0.026, z * 0.018, 2);
            if (chamber > 0.68 - 0.14 * seamTaper) {
                return CAVE_AIR;
            }
        }

        // 3. Enclosed lava & magma pockets in the volcanic lower-mid zone (never touching air across
        //    any 6-connected neighbor including cube borders, S5).
        if (!inVentRim && y >= AxisBands.LOWER_TRANSITION_MIN_Y + 10 && y <= AxisBands.LOWER_TRANSITION_MAX_Y - 70
                && t >= 0.06 && t <= 0.66) {
            double pocket = pocketNoise.noise3(x * 0.068, y * 0.068, z * 0.068);
            if (pocket > 0.60 && tunnelDist > 0.020 && chamber < 0.45 && hasSolidShell(x, y, z)) {
                return LAVA;
            }
            if (pocket > 0.49) {
                return magma > 0.05 ? MAGMA : BLACKSTONE;
            }
        }

        // 4. Blended volcanic -> deep-stone lithology (netherrack/blackstone -> basalt/magma -> tuff/deepslate).
        if (inVentRim) {
            if (isVentVineSupport(x, y, z, vx, vz)) {
                if (t < 0.35) return BLACKSTONE;
                if (t < 0.72) return TUFF;
                return DEEPSLATE;
            }
            if (magma > 0.25 && t < 0.72) return MAGMA;
            if (t < 0.35) return column > 0.0 ? BASALT_Y : BLACKSTONE;
            if (t < 0.72) return column > 0.1 ? BASALT_Y : TUFF;
            return DEEPSLATE;
        }

        if (t < 0.24) {
            // Nether roof blend: netherrack + blackstone + emerging basalt & magma.
            if (t < 0.11 + strata * 0.10) return NETHERRACK;
            if (column > 0.30 && t > 0.03) return BASALT_Y;
            if (magma > 0.42 && t > 0.05) return MAGMA;
            return strata < -0.20 ? NETHERRACK : BLACKSTONE;
        }
        if (t < 0.62) {
            // Mid volcanic crust: basalt columns, blackstone, magma veins, emerging tuff.
            if (magma > 0.35) return MAGMA;
            if (column + strata * 0.35 > 0.05) return BASALT_Y;
            if (t > 0.46 && strata > 0.10) return TUFF;
            if (t < 0.34 && strata < -0.35) return NETHERRACK;
            return BLACKSTONE;
        }
        if (t < 0.84) {
            // Upper deep transition: tuff and deepslate overtaking basalt & blackstone.
            if (t > 0.72 + strata * 0.10) return DEEPSLATE;
            if (column > 0.36 && t < 0.76) return BASALT_Y;
            if (strata > -0.18) return TUFF;
            return t < 0.70 ? BLACKSTONE : DEEPSLATE;
        }
        // Approaching Overworld floor (-64): deepslate with subtle tuff and waning basalt veins.
        if (t < 0.94 && strata < -0.24) return TUFF;
        if (t < 0.90 && column > 0.48) return BASALT_Y;
        return DEEPSLATE;
    }

    /** Verifies all 6 cardinal neighbors (across cube borders) are non-air before placing lava (S5). */
    private boolean hasSolidShell(int x, int y, int z) {
        for (int[] d : CARDINAL_DIRS) {
            if (isLowerCarvedAir(x + d[0], y + d[1], z + d[2])) {
                return false;
            }
        }
        return true;
    }

    // ---------------------------------------------------------------------------------------------
    // Upper Transition generation (Y 320..639, cubes 20..39, S6)
    // ---------------------------------------------------------------------------------------------

    /** Immutable descriptor for one deterministic floating islet inside a {@code 64x64} cell layer. */
    record Islet(int cx, int cy, int cz, double rx, double rz, double topH, double botH) {}

    @Nullable
    Islet isletForCellLayer(int cellX, int layerIdx, int cellZ) {
        if (layerIdx < 0 || layerIdx >= ISLET_LAYER_PROB.length) return null;
        long h = AxisNoise.hash3(seed ^ 0x243F6A8885A308D3L, cellX, layerIdx, cellZ);
        if (AxisNoise.unitDouble(h) >= ISLET_LAYER_PROB[layerIdx]) {
            return null;
        }
        long h1 = AxisNoise.mix64(h);
        long h2 = AxisNoise.mix64(h1);
        long h3 = AxisNoise.mix64(h2);
        long h4 = AxisNoise.mix64(h3);

        // Keep entire islet strictly inside the 64x64 horizontal cell (margin 15 >= max radius 12.2 + 2.0 noise).
        int margin = 15;
        int span = ISLET_CELL_SIZE - 2 * margin;
        int cx = cellX * ISLET_CELL_SIZE + margin + AxisNoise.boundedInt(h1, span);
        int cz = cellZ * ISLET_CELL_SIZE + margin + AxisNoise.boundedInt(h2, span);

        double minR = ISLET_LAYER_MIN_R[layerIdx];
        double maxR = ISLET_LAYER_MAX_R[layerIdx];
        double rx = minR + AxisNoise.unitDouble(h3) * (maxR - minR);
        double rz = minR + AxisNoise.unitDouble(h4) * (maxR - minR);
        double maxHoriz = Math.max(rx, rz) + 2.2;

        // Keep dragon arena approach cylinder (r < 128 around 0,0) 100% clear.
        double distSq = (double) cx * cx + (double) cz * cz;
        double minAllowed = ISLET_EXCLUSION_RADIUS + maxHoriz;
        if (distSq < minAllowed * minAllowed) {
            return null;
        }

        double topH = (1.5 + layerIdx * 0.28) + AxisNoise.unitDouble(AxisNoise.mix64(h3)) * 1.4;
        double botH = (2.6 + layerIdx * 0.55) + AxisNoise.unitDouble(AxisNoise.mix64(h4)) * 3.8;
        int cy;
        if (layerIdx == ISLET_LAYER_MIN_Y.length - 1) {
            // Top stratum (576..607): center plateaus near 598..605 so islets ramp smoothly right up to 606..607 (S6).
            int yLow = 597;
            int yHigh = 605;
            cy = yLow + AxisNoise.boundedInt(AxisNoise.mix64(h2 ^ h4), yHigh - yLow + 1);
        } else {
            int yLow = Math.max(ISLET_MIN_Y + (int) Math.ceil(botH) + 1, ISLET_LAYER_MIN_Y[layerIdx] + (int) Math.ceil(botH) + 1);
            int yHigh = Math.min(ISLET_MAX_Y - (int) Math.ceil(topH), ISLET_LAYER_MAX_Y[layerIdx] - (int) Math.ceil(topH));
            if (yHigh < yLow) {
                yLow = ISLET_LAYER_MIN_Y[layerIdx] + 4;
                yHigh = ISLET_LAYER_MAX_Y[layerIdx] - 2;
            }
            cy = yLow + AxisNoise.boundedInt(AxisNoise.mix64(h2 ^ h4), Math.max(1, yHigh - yLow + 1));
        }
        return new Islet(cx, cy, cz, rx, rz, topH, botH);
    }

    public LevelChunkSection generateUpper(int cubeX, int cubeY, int cubeZ) {
        int baseX = cubeX << 4;
        int baseY = cubeY << 4;
        int baseZ = cubeZ << 4;

        PalettedContainer<Holder<Biome>> biomes = buildTransitionBiomes(AxisBands.Band.UPPER_TRANSITION, baseX, baseY, baseZ);

        // Fast-path outside islet vertical range (320..335 and 608..639 are guaranteed pure air).
        if (baseY + 15 < ISLET_MIN_Y || baseY > ISLET_MAX_Y) {
            return new LevelChunkSection(
                    new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, AIR, PalettedContainer.Strategy.SECTION_STATES),
                    biomes);
        }

        int cellX = Math.floorDiv(baseX, ISLET_CELL_SIZE);
        int cellZ = Math.floorDiv(baseZ, ISLET_CELL_SIZE);

        // Collect all islet layers overlapping this cube's 3D bounds (usually 0 or 1, at most 2 at a stratum boundary).
        Islet[] overlapping = null;
        int overlapCount = 0;
        for (int layerIdx = 0; layerIdx < ISLET_LAYER_MIN_Y.length; layerIdx++) {
            if (baseY + 15 < ISLET_LAYER_MIN_Y[layerIdx] || baseY > ISLET_LAYER_MAX_Y[layerIdx]) continue;
            Islet candidate = isletForCellLayer(cellX, layerIdx, cellZ);
            if (candidate == null) continue;
            int padR = (int) Math.ceil(Math.max(candidate.rx, candidate.rz)) + 3;
            int minX = candidate.cx - padR;
            int maxX = candidate.cx + padR;
            int minZ = candidate.cz - padR;
            int maxZ = candidate.cz + padR;
            int minY = candidate.cy - (int) Math.ceil(candidate.botH) - 1;
            int maxY = Math.min(ISLET_MAX_Y, candidate.cy + (int) Math.ceil(candidate.topH) + 1);
            if (maxX >= baseX && minX <= baseX + 15
                    && maxZ >= baseZ && minZ <= baseZ + 15
                    && maxY >= baseY && minY <= baseY + 15) {
                if (overlapping == null) overlapping = new Islet[2];
                if (overlapCount < overlapping.length) {
                    overlapping[overlapCount++] = candidate;
                }
            }
        }

        PalettedContainer<BlockState> states = new PalettedContainer<>(
                Block.BLOCK_STATE_REGISTRY, AIR, PalettedContainer.Strategy.SECTION_STATES);
        if (overlapCount == 0) {
            return new LevelChunkSection(states, biomes);
        }

        for (int ly = 0; ly < 16; ly++) {
            int wy = baseY + ly;
            if (wy < ISLET_MIN_Y || wy > ISLET_MAX_Y) continue;
            for (int lz = 0; lz < 16; lz++) {
                int wz = baseZ + lz;
                for (int lx = 0; lx < 16; lx++) {
                    int wx = baseX + lx;
                    for (int k = 0; k < overlapCount; k++) {
                        BlockState state = sampleIsletBlock(overlapping[k], wx, wy, wz);
                        if (state != AIR) {
                            states.set(lx, ly, lz, state);
                            break;
                        }
                    }
                }
            }
        }

        LevelChunkSection section = new LevelChunkSection(states, biomes);
        section.recalcBlockCounts();
        return section;
    }

    /** Pure deterministic block sampler for a single Upper Transition coordinate {@code (x, y, z)}. */
    public BlockState sampleUpperBlock(int x, int y, int z) {
        if (y < ISLET_MIN_Y || y > ISLET_MAX_Y) return AIR;
        int cellX = Math.floorDiv(x, ISLET_CELL_SIZE);
        int cellZ = Math.floorDiv(z, ISLET_CELL_SIZE);
        for (int layerIdx = 0; layerIdx < ISLET_LAYER_MIN_Y.length; layerIdx++) {
            if (y < ISLET_LAYER_MIN_Y[layerIdx] || y > ISLET_LAYER_MAX_Y[layerIdx]) continue;
            Islet islet = isletForCellLayer(cellX, layerIdx, cellZ);
            if (islet != null) {
                BlockState state = sampleIsletBlock(islet, x, y, z);
                if (state != AIR) return state;
            }
        }
        return AIR;
    }

    private BlockState sampleIsletBlock(Islet islet, int x, int y, int z) {
        if (y < ISLET_MIN_Y || y > ISLET_MAX_Y) return AIR;
        double dx = (x - islet.cx) / islet.rx;
        double dz = (z - islet.cz) / islet.rz;
        double horiz2 = dx * dx + dz * dz;
        if (horiz2 > 1.75) return AIR;

        double dy = y - islet.cy;
        if (dy > islet.topH + 0.5 || dy < -islet.botH - 0.5) return AIR;

        double edgeWarp = isletNoise.noise3(x * 0.19, y * 0.19, z * 0.19) * 0.24;
        double shape;
        if (dy >= 0.0) {
            // Flat-ish End-island top plateau.
            double ny = dy / islet.topH;
            shape = horiz2 + ny * ny * 1.15;
        } else {
            // Tapered rocky underside cone like vanilla outer End islands.
            double ny = (-dy) / islet.botH;
            double allowedHoriz = Math.max(0.0, 1.0 - ny * 0.88);
            shape = horiz2 / Math.max(0.05, allowedHoriz * allowedHoriz) + ny * ny * 0.22;
        }

        if (shape + edgeWarp > 1.0) {
            return AIR;
        }

        // Predominantly vanilla End stone with occasional obsidian flecks on the underside/core.
        double fleck = isletNoise.noise3(x * 0.37 + 17.3, y * 0.37 - 9.1, z * 0.37 + 5.7);
        if (dy <= 0.0 && fleck > 0.68) {
            return OBSIDIAN;
        }
        return END_STONE;
    }

    // ---------------------------------------------------------------------------------------------
    // Blended transition biomes
    // ---------------------------------------------------------------------------------------------

    @Nullable
    public Holder<Biome> biome(int x, int y, int z) {
        if (biomeRegistry == null) return null;
        AxisBands.Band band = AxisBands.ofY(y);
        if (band == AxisBands.Band.LOWER_TRANSITION) {
            double t = (y - AxisBands.LOWER_TRANSITION_MIN_Y)
                    / (double) (AxisBands.LOWER_TRANSITION_MAX_Y - AxisBands.LOWER_TRANSITION_MIN_Y);
            double jitter = biomeNoise.noise3(x * 0.02, y * 0.02, z * 0.02) * 0.14;
            if (t + jitter < 0.28 && server != null) {
                ServerLevel nether = AxisWorlds.sourceNether(server);
                if (nether != null) {
                    return nether.getUncachedNoiseBiome(x >> 2, 31, z >> 2);
                }
                return netherWastesBiome;
            }
            if (t + jitter > 0.72 && server != null) {
                ServerLevel ow = AxisWorlds.sourceOverworld(server);
                if (ow != null) {
                    return ow.getUncachedNoiseBiome(x >> 2, -16, z >> 2);
                }
            }
            return dripstoneCavesBiome;
        }
        if (band == AxisBands.Band.UPPER_TRANSITION) {
            double t = (y - AxisBands.UPPER_TRANSITION_MIN_Y)
                    / (double) (AxisBands.UPPER_TRANSITION_MAX_Y - AxisBands.UPPER_TRANSITION_MIN_Y);
            return t >= 0.75 ? smallEndIslandsBiome : voidBiome;
        }
        return null;
    }

    private PalettedContainer<Holder<Biome>> buildTransitionBiomes(AxisBands.Band band, int baseX, int baseY, int baseZ) {
        Holder<Biome> fallback = band == AxisBands.Band.LOWER_TRANSITION ? dripstoneCavesBiome : voidBiome;
        PalettedContainer<Holder<Biome>> container = new PalettedContainer<>(
                biomeRegistry.asHolderIdMap(), fallback, PalettedContainer.Strategy.SECTION_BIOMES);
        for (int qy = 0; qy < 4; qy++) {
            int wy = baseY + (qy << 2) + 2;
            for (int qz = 0; qz < 4; qz++) {
                int wz = baseZ + (qz << 2) + 2;
                for (int qx = 0; qx < 4; qx++) {
                    int wx = baseX + (qx << 2) + 2;
                    Holder<Biome> b = biome(wx, wy, wz);
                    if (b != null) {
                        container.set(qx, qy, qz, b);
                    }
                }
            }
        }
        return container;
    }
}
