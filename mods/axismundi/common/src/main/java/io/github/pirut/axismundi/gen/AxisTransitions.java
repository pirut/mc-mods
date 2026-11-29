package io.github.pirut.axismundi.gen;

import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisWorlds;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.levelgen.DensityFunction;

/**
 * Procedural generator for Axis Mundi's two transition bands (S15 + N11):
 * <ul>
 *   <li><b>Lower transition ({@code Y -272..-65}):</b> rises from Nether roof netherrack/blackstone
 *       through columnar basalt, magma veins, and enclosed lava pockets into tuff and deepslate,
 *       with 3D caverns and natural vertical vents that open <em>only</em> where both source
 *       endpoints (Nether roof below, Overworld floor above) are already naturally open.</li>
 *   <li><b>Upper transition ({@code Y 320..639}):</b> open air with sparse floating end-stone
 *       (lightly obsidian-flecked) islets strictly in {@code Y 336..607}, outside {@code r < 128}
 *       of {@code (0, 0)}, at {@code < 1%} horizontal coverage, increasing toward {@code 640}.</li>
 * </ul>
 *
 * <p>Zero unbreakable blocks are ever placed in either band, and zero blocks outside
 * {@code -272..-65} or {@code 320..639} are ever modified.
 */
public final class AxisTransitions {
    /** Horizontal cell size for deterministic candidate vent sites (multiple of 16). */
    public static final int VENT_CELL_SIZE = 64;
    /** Margin inside each vent cell so a meandering vent shaft never crosses a cell boundary. */
    public static final int VENT_CELL_MARGIN = 12;
    /** Maximum horizontal reach (meander + radius + rim) of a vent from its anchor. */
    public static final int MAX_VENT_EXTENT = 9;

    /** Horizontal cell size for upper-transition floating islets (multiple of 16). */
    public static final int ISLET_CELL_SIZE = 64;
    /** Clear cylindrical radius around (0, 0) for the dragon arena approach. */
    public static final int ISLET_EXCLUSION_RADIUS = 128;
    /** Strict vertical placement bounds for upper-transition islets (well below 640, above 320). */
    public static final int ISLET_MIN_Y = 336;
    public static final int ISLET_MAX_Y = 607;

    /** Six vertical strata across {@code 336..607} with monotonically increasing probability & size. */
    static final int[] ISLET_LAYER_MIN_Y = {336, 384, 432, 480, 528, 576};
    static final int[] ISLET_LAYER_MAX_Y = {383, 431, 479, 527, 575, 607};
    static final double[] ISLET_LAYER_PROB = {0.012, 0.024, 0.040, 0.060, 0.085, 0.115};
    static final double[] ISLET_LAYER_MIN_R = {2.4, 2.8, 3.2, 3.6, 4.0, 4.4};
    static final double[] ISLET_LAYER_MAX_R = {3.8, 4.4, 5.0, 5.6, 6.2, 6.8};

    /** Nether endpoint scan window below the roof seam (native Y 100..126 = world -300..-274). */
    public static final int NETHER_PROBE_TOP_NATIVE_Y = 126;
    public static final int NETHER_PROBE_BOTTOM_NATIVE_Y = 100;
    /** Overworld endpoint scan window above the floor seam (native Y -63..-36). */
    public static final int OVERWORLD_PROBE_BOTTOM_NATIVE_Y = -63;
    public static final int OVERWORLD_PROBE_TOP_NATIVE_Y = -36;

    private static final int VENT_CACHE_CAPACITY = 4096;

    /** Predicate verifying whether both source layers are already naturally open at {@code (worldX, worldZ)}. */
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

    private final long seed;
    private final AxisNoise lithologyNoise;
    private final AxisNoise detailNoise;
    private final AxisNoise basaltNoise;
    private final AxisNoise magmaNoise;
    private final AxisNoise pocketNoise;
    private final AxisNoise caveNoiseA;
    private final AxisNoise caveNoiseB;
    private final AxisNoise chamberNoise;
    private final AxisNoise ventNoise;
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
        this.ventNoise = new AxisNoise(AxisNoise.mix64(seed ^ 0x99AABBCCDDEEFF09L));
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
    // Source endpoint openness checks (S15 + N11)
    // ---------------------------------------------------------------------------------------------

    /**
     * Live {@link VentEndpointProbe}: checks whether BOTH the Nether source column below the roof
     * seam AND the Overworld source column above the floor seam are already naturally open (dry air
     * cavities, zero lava/water obstruction). Never modifies either source layer.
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
        // Fast zero-chunk-load NoiseRouter.finalDensity pre-filter: rejects closed columns in ~20 us
        // while every accepted candidate is still strictly confirmed against real FEATURES snapshots.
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
        int chunkX = worldX >> 4;
        int chunkZ = worldZ >> 4;
        int localX = worldX & 15;
        int localZ = worldZ & 15;

        SourceColumnSnapshot overworld = extractor.getCached(AxisBands.Band.OVERWORLD, chunkX, chunkZ);
        if (overworld == null) {
            if (AxisGenerator.isAsyncNearCubeWorker()) {
                extractor.requestSnapshot(AxisBands.Band.OVERWORLD, chunkX, chunkZ);
                throw new AxisGenerator.SourcePendingException(AxisBands.Band.OVERWORLD, chunkX, chunkZ);
            }
            overworld = extractor.getSnapshot(AxisBands.Band.OVERWORLD, chunkX, chunkZ);
        }
        if (!isOverworldEndpointOpen(overworld, localX, localZ)) {
            return false;
        }
        SourceColumnSnapshot nether = extractor.getCached(AxisBands.Band.NETHER, chunkX, chunkZ);
        if (nether == null) {
            if (AxisGenerator.isAsyncNearCubeWorker()) {
                extractor.requestSnapshot(AxisBands.Band.NETHER, chunkX, chunkZ);
                throw new AxisGenerator.SourcePendingException(AxisBands.Band.NETHER, chunkX, chunkZ);
            }
            nether = extractor.getSnapshot(AxisBands.Band.NETHER, chunkX, chunkZ);
        }
        return isNetherEndpointOpen(nether, localX, localZ);
    }

    /**
     * Pure-math noise pre-filter checking whether vanilla Overworld {@code finalDensity} indicates a
     * dry deepslate cavity above the {@code y <= -55} lava sea ({@code -54..OVERWORLD_PROBE_TOP_NATIVE_Y}).
     * Zero chunk loads.
     */
    public static boolean densityIndicatesOverworldOpen(ServerLevel sourceOverworld, int worldX, int worldZ) {
        DensityFunction density = sourceOverworld.getChunkSource().randomState().router().finalDensity();
        boolean foundCavity = false;
        for (int y = -54; y <= OVERWORLD_PROBE_TOP_NATIVE_Y; y += 2) {
            if (density.compute(new DensityFunction.SinglePointContext(worldX, y, worldZ)) <= 0.0) {
                foundCavity = true;
                break;
            }
        }
        if (!foundCavity) {
            return false;
        }
        // Reject cavities that drop into the vanilla y <= -55 lava pool.
        return density.compute(new DensityFunction.SinglePointContext(worldX, -57, worldZ)) > 0.0;
    }

    /**
     * Pure-math noise pre-filter checking whether vanilla Nether {@code finalDensity} indicates an
     * open cavern below the roof seam ({@code NETHER_PROBE_BOTTOM_NATIVE_Y..124}). Zero chunk loads.
     */
    public static boolean densityIndicatesNetherOpen(ServerLevel sourceNether, int worldX, int worldZ) {
        DensityFunction density = sourceNether.getChunkSource().randomState().router().finalDensity();
        for (int y = NETHER_PROBE_TOP_NATIVE_Y - 2; y >= NETHER_PROBE_BOTTOM_NATIVE_Y; y -= 2) {
            if (density.compute(new DensityFunction.SinglePointContext(worldX, y, worldZ)) <= 0.0) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns {@code true} iff the Nether source column at {@code (localX, localZ)} has an already-open
     * dry air cavity ({@code >= 2} consecutive air blocks) within {@code native Y 112..126} below the
     * roof seam, with no lava blocking the ceiling above it.
     */
    public static boolean isNetherEndpointOpen(@Nullable SourceColumnSnapshot netherSnap, int localX, int localZ) {
        if (netherSnap == null) return false;
        int consecutiveAir = 0;
        for (int nativeY = NETHER_PROBE_TOP_NATIVE_Y; nativeY >= NETHER_PROBE_BOTTOM_NATIVE_Y; nativeY--) {
            BlockState state = blockStateAt(netherSnap, localX, nativeY, localZ);
            if (state == null) return false;
            if (state.is(Blocks.LAVA)) {
                return false;
            }
            if (state.isAir()) {
                consecutiveAir++;
                if (consecutiveAir >= 2) {
                    return true;
                }
            } else {
                consecutiveAir = 0;
            }
        }
        return false;
    }

    /**
     * Returns {@code true} iff the Overworld source column at {@code (localX, localZ)} has an already-open
     * dry air cavity ({@code >= 2} consecutive air blocks) within {@code native Y -63..-44} above the
     * floor seam, with no lava or water between the floor and that cavity.
     */
    public static boolean isOverworldEndpointOpen(@Nullable SourceColumnSnapshot overworldSnap, int localX, int localZ) {
        if (overworldSnap == null) return false;
        int consecutiveAir = 0;
        for (int nativeY = OVERWORLD_PROBE_BOTTOM_NATIVE_Y; nativeY <= OVERWORLD_PROBE_TOP_NATIVE_Y; nativeY++) {
            BlockState state = blockStateAt(overworldSnap, localX, nativeY, localZ);
            if (state == null) return false;
            if (state.is(Blocks.LAVA) || state.is(Blocks.WATER)) {
                return false;
            }
            if (state.isAir()) {
                consecutiveAir++;
                if (consecutiveAir >= 2) {
                    return true;
                }
            } else {
                consecutiveAir = 0;
            }
        }
        return false;
    }

    @Nullable
    private static BlockState blockStateAt(SourceColumnSnapshot snap, int localX, int nativeY, int localZ) {
        SourceColumnSnapshot.SectionCopy sec = snap.sectionForNativeY(nativeY >> 4);
        if (sec == null) return null;
        return sec.states().get(localX & 15, nativeY & 15, localZ & 15);
    }

    // ---------------------------------------------------------------------------------------------
    // Deterministic candidate vent site placement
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

    /** Horizontal center of an open vent at world {@code y} (converges to {@code (vx, vz)} at both seams). */
    private void ventCenterAtY(int cellX, int cellZ, int vx, int vz, int y, double[] outXZ) {
        double tRaw = (y - AxisBands.LOWER_TRANSITION_MIN_Y)
                / (double) (AxisBands.LOWER_TRANSITION_MAX_Y - AxisBands.LOWER_TRANSITION_MIN_Y);
        double env = Math.sin(Math.PI * Mth.clamp(tRaw, 0.0, 1.0));
        double phaseA = (cellX * 13.7 + cellZ * 29.3) * 0.17;
        double phaseB = (cellX * 31.1 - cellZ * 17.9) * 0.19;
        outXZ[0] = vx + env * 3.0 * ventNoise.noise2(y * 0.035, phaseA);
        outXZ[1] = vz + env * 3.0 * ventNoise.noise2(y * 0.035, phaseB);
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
        double[] ventXZ = new double[2];

        for (int ly = 0; ly < 16; ly++) {
            int wy = baseY + ly;
            if (ventOpen) {
                ventCenterAtY(cellX, cellZ, vx, vz, wy, ventXZ);
            }
            for (int lz = 0; lz < 16; lz++) {
                int wz = baseZ + lz;
                for (int lx = 0; lx < 16; lx++) {
                    int wx = baseX + lx;
                    BlockState state = sampleLowerBlock(wx, wy, wz, ventOpen, ventXZ[0], ventXZ[1]);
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
        double[] ventXZ = new double[2];
        if (ventOpen) {
            ventCenterAtY(cellX, cellZ, vx, vz, y, ventXZ);
        }
        return sampleLowerBlock(x, y, z, ventOpen, ventXZ[0], ventXZ[1]);
    }

    BlockState sampleLowerBlock(int x, int y, int z, boolean ventOpen, double ventCx, double ventCz) {
        double tRaw = (y - AxisBands.LOWER_TRANSITION_MIN_Y)
                / (double) (AxisBands.LOWER_TRANSITION_MAX_Y - AxisBands.LOWER_TRANSITION_MIN_Y);
        double warp = lithologyNoise.fbm3(x * 0.028, y * 0.020, z * 0.028, 3);
        double t = tRaw + warp * 0.17;
        double strata = detailNoise.noise3(x * 0.085, y * 0.055, z * 0.085);
        double column = basaltNoise.noise2(x * 0.14, z * 0.14);
        double magma = magmaNoise.noise3(x * 0.075, y * 0.075, z * 0.075);

        // 1. Natural vent shaft strictly inside -272..-65, ONLY when both source endpoints are open.
        boolean inVentRim = false;
        if (ventOpen) {
            double dx = x - ventCx;
            double dz = z - ventCz;
            double distSq = dx * dx + dz * dz;
            double radius = Mth.clamp(2.4 + 0.75 * strata, 1.8, 3.3);
            if (distSq <= radius * radius) {
                return CAVE_AIR;
            }
            double rim = radius + 1.5;
            if (distSq <= rim * rim) {
                inVentRim = true;
            }
        }

        // 2. Organic 3D caverns & tunnels (tapered smoothly over 6 blocks near both seams).
        double seamTaper = Math.min(1.0, Math.min(
                (y - AxisBands.LOWER_TRANSITION_MIN_Y) / 6.0,
                (AxisBands.LOWER_TRANSITION_MAX_Y - y) / 6.0));
        double tunnelDist = 1.0;
        double chamber = -1.0;
        if (seamTaper > 0.0) {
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

        // 3. Enclosed lava & magma pockets in the volcanic lower-mid zone (never touching seams or vents).
        if (!inVentRim && y >= AxisBands.LOWER_TRANSITION_MIN_Y + 10 && y <= AxisBands.LOWER_TRANSITION_MAX_Y - 70
                && t >= 0.06 && t <= 0.66) {
            double pocket = pocketNoise.noise3(x * 0.068, y * 0.068, z * 0.068);
            // Require safe solid margin from caverns so lava pockets stay naturally enclosed.
            if (pocket > 0.60 && tunnelDist > 0.020 && chamber < 0.45) {
                return LAVA;
            }
            if (pocket > 0.49) {
                return magma > 0.05 ? MAGMA : BLACKSTONE;
            }
        }

        // 4. Blended volcanic -> deep-stone lithology (netherrack/blackstone -> basalt/magma -> tuff/deepslate).
        if (inVentRim) {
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

    // ---------------------------------------------------------------------------------------------
    // Upper Transition generation (Y 320..639, cubes 20..39)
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

        // Keep entire islet strictly inside the 64x64 horizontal cell (margin 10 >= max radius 6.8 + noise).
        int margin = 10;
        int span = ISLET_CELL_SIZE - 2 * margin;
        int cx = cellX * ISLET_CELL_SIZE + margin + AxisNoise.boundedInt(h1, span);
        int cz = cellZ * ISLET_CELL_SIZE + margin + AxisNoise.boundedInt(h2, span);

        double minR = ISLET_LAYER_MIN_R[layerIdx];
        double maxR = ISLET_LAYER_MAX_R[layerIdx];
        double rx = minR + AxisNoise.unitDouble(h3) * (maxR - minR);
        double rz = minR + AxisNoise.unitDouble(h4) * (maxR - minR);
        double maxHoriz = Math.max(rx, rz) + 2.0;

        // Keep dragon arena approach cylinder (r < 128 around 0,0) 100% clear.
        double distSq = (double) cx * cx + (double) cz * cz;
        double minAllowed = ISLET_EXCLUSION_RADIUS + maxHoriz;
        if (distSq < minAllowed * minAllowed) {
            return null;
        }

        double topH = 1.4 + AxisNoise.unitDouble(AxisNoise.mix64(h3)) * 1.4;
        double botH = 2.6 + AxisNoise.unitDouble(AxisNoise.mix64(h4)) * 3.8;
        int yLow = Math.max(ISLET_MIN_Y + (int) Math.ceil(botH) + 1, ISLET_LAYER_MIN_Y[layerIdx] + (int) Math.ceil(botH) + 1);
        int yHigh = Math.min(ISLET_MAX_Y - (int) Math.ceil(topH) - 1, ISLET_LAYER_MAX_Y[layerIdx] - (int) Math.ceil(topH) - 1);
        if (yHigh < yLow) {
            yLow = ISLET_LAYER_MIN_Y[layerIdx] + 4;
            yHigh = ISLET_LAYER_MAX_Y[layerIdx] - 3;
        }
        int cy = yLow + AxisNoise.boundedInt(AxisNoise.mix64(h2 ^ h4), Math.max(1, yHigh - yLow + 1));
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

        // Find any islet layers overlapping this cube's Y span [baseY .. baseY + 15].
        Islet active = null;
        for (int layerIdx = 0; layerIdx < ISLET_LAYER_MIN_Y.length; layerIdx++) {
            if (baseY + 15 < ISLET_LAYER_MIN_Y[layerIdx] || baseY > ISLET_LAYER_MAX_Y[layerIdx]) continue;
            Islet candidate = isletForCellLayer(cellX, layerIdx, cellZ);
            if (candidate == null) continue;
            int padR = (int) Math.ceil(Math.max(candidate.rx, candidate.rz)) + 2;
            int minX = candidate.cx - padR;
            int maxX = candidate.cx + padR;
            int minZ = candidate.cz - padR;
            int maxZ = candidate.cz + padR;
            int minY = candidate.cy - (int) Math.ceil(candidate.botH) - 1;
            int maxY = candidate.cy + (int) Math.ceil(candidate.topH) + 1;
            if (maxX >= baseX && minX <= baseX + 15
                    && maxZ >= baseZ && minZ <= baseZ + 15
                    && maxY >= baseY && minY <= baseY + 15) {
                active = candidate;
                break;
            }
        }

        PalettedContainer<BlockState> states = new PalettedContainer<>(
                Block.BLOCK_STATE_REGISTRY, AIR, PalettedContainer.Strategy.SECTION_STATES);
        if (active == null) {
            return new LevelChunkSection(states, biomes);
        }

        for (int ly = 0; ly < 16; ly++) {
            int wy = baseY + ly;
            if (wy < ISLET_MIN_Y || wy > ISLET_MAX_Y) continue;
            for (int lz = 0; lz < 16; lz++) {
                int wz = baseZ + lz;
                for (int lx = 0; lx < 16; lx++) {
                    int wx = baseX + lx;
                    BlockState state = sampleIsletBlock(active, wx, wy, wz);
                    if (state != AIR) {
                        states.set(lx, ly, lz, state);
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
        // Strict r >= 128 exclusion for every placed block.
        if ((long) x * x + (long) z * z < (long) ISLET_EXCLUSION_RADIUS * ISLET_EXCLUSION_RADIUS) {
            return AIR;
        }
        double dx = (x - islet.cx) / islet.rx;
        double dz = (z - islet.cz) / islet.rz;
        double h2 = dx * dx + dz * dz;
        if (h2 > 1.5) return AIR;

        double n = isletNoise.noise3(x * 0.22, y * 0.22, z * 0.22);
        boolean solid;
        if (y >= islet.cy) {
            double dy = (y - islet.cy) / islet.topH;
            solid = (h2 + dy * dy + 0.25 * n) < 1.0;
        } else {
            double tDown = (islet.cy - y) / islet.botH;
            if (tDown >= 1.0) return AIR;
            double maxR = Math.pow(1.0 - tDown, 0.72) + 0.22 * n;
            solid = maxR > 0.0 && h2 < maxR * maxR;
        }
        if (!solid) return AIR;

        // Sparse obsidian flecks (~6%) on underside/core blocks; end stone everywhere else.
        if (y <= islet.cy && isletNoise.noise3(x * 0.45 + 17.3, y * 0.45, z * 0.45 - 9.1) > 0.56) {
            return OBSIDIAN;
        }
        return END_STONE;
    }

    // ---------------------------------------------------------------------------------------------
    // Transition biome blending (pure noise, zero source chunk loads)
    // ---------------------------------------------------------------------------------------------

    @Nullable
    public Holder<Biome> biome(int x, int y, int z) {
        if (biomeRegistry == null) return null;
        AxisBands.Band band = AxisBands.ofY(y);
        if (band == AxisBands.Band.LOWER_TRANSITION) {
            double tRaw = (y - AxisBands.LOWER_TRANSITION_MIN_Y)
                    / (double) (AxisBands.LOWER_TRANSITION_MAX_Y - AxisBands.LOWER_TRANSITION_MIN_Y);
            double n = biomeNoise.noise3(x * 0.02, y * 0.02, z * 0.02);
            if (tRaw + n * 0.12 < 0.45) {
                ServerLevel nether = server != null ? AxisWorlds.sourceNether(server) : null;
                if (nether != null) {
                    return nether.getUncachedNoiseBiome(x >> 2, 31, z >> 2);
                }
                return netherWastesBiome;
            }
            return dripstoneCavesBiome;
        }
        if (band == AxisBands.Band.UPPER_TRANSITION) {
            double threshold = 480.0 + biomeNoise.noise2(x * 0.015, z * 0.015) * 16.0;
            return y >= threshold ? smallEndIslandsBiome : voidBiome;
        }
        return null;
    }

    private PalettedContainer<Holder<Biome>> buildTransitionBiomes(AxisBands.Band band, int baseX, int baseY, int baseZ) {
        Holder<Biome> fallback = band == AxisBands.Band.LOWER_TRANSITION ? dripstoneCavesBiome : voidBiome;
        PalettedContainer<Holder<Biome>> biomes = new PalettedContainer<>(
                biomeRegistry.asHolderIdMap(), fallback, PalettedContainer.Strategy.SECTION_BIOMES);
        for (int qy = 0; qy < 4; qy++) {
            int wy = baseY + (qy << 2) + 2;
            for (int qz = 0; qz < 4; qz++) {
                int wz = baseZ + (qz << 2) + 2;
                for (int qx = 0; qx < 4; qx++) {
                    int wx = baseX + (qx << 2) + 2;
                    Holder<Biome> b = biome(wx, wy, wz);
                    if (b != null) {
                        biomes.set(qx, qy, qz, b);
                    }
                }
            }
        }
        return biomes;
    }
}
