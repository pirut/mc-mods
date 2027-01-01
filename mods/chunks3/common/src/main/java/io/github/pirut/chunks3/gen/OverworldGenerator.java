package io.github.pirut.chunks3.gen;

import io.github.pirut.chunks3.far.Far;
import java.util.IdentityHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

/**
 * The Cubic world type's generator: vanilla's overworld at vanilla's heights (its terrain, sea level and
 * biomes, from {@link VanillaTerrain}), with no floor at Y -64. The rock, caves and ores carry on down for
 * thousands of blocks to a bedrock floor at {@link #BEDROCK_Y} ({@code -Dchunks3.cubic.bedrockY}). Vanilla's
 * own layers lie at its own heights: deepslate from Y 8 down, lava in the caves from Y -54 to -64, then a
 * few blocks of sealed rock under them, and below that open caves again down to a layer of lava lakes just
 * above the bedrock.
 *
 * <p>The surface cover (grass, sand, snow, trees and plants) follows each vanilla biome through the engine's
 * {@link SurfaceGenerator} rules rather than vanilla's surface rules and features, so the ground looks
 * vanilla without being block for block what a vanilla world of the same seed would hold.
 */
public final class OverworldGenerator extends SurfaceGenerator {
    public static final String ID = "overworld-v1";
    /** The lowest block of the bedrock floor. */
    public static final int BEDROCK_Y = Integer.getInteger("chunks3.cubic.bedrockY", -4096);
    /** Vanilla's sea: water up to Y 62, under its sea level of 63. */
    public static final int SEA = 62;
    /** Vanilla's heights of the deep lava: caves from Y -54 down to -64 hold it, and rock seals it from below. */
    private static final int LAVA_TOP = -54, LAVA_BOTTOM = -64, SEAL = 4;
    /** How far above the bedrock its lava lakes reach. */
    private static final int DEEP_LAVA = 10;

    /**
     * The first far level drawn without vanilla's 3D terrain noise ({@code -Dchunks3.cubic.smoothLevel}): from
     * 32-block voxels out its lumps are smaller than a voxel, and heights move by a few blocks at most.
     */
    static final int SMOOTH_LEVEL = Integer.getInteger("chunks3.cubic.smoothLevel", 5);

    /** Footprints this wide can contain distinct ridges or shores. */
    private static final int MULTISAMPLE_LEVEL = 5;
    static final boolean SHARED_GROUND = !"false".equals(System.getProperty("chunks3.cubic.sharedGround"));
    private static final int COVER_CELL = 128, SPECIES_CELL = 64;

    private static final BlockState PODZOL = Blocks.PODZOL.defaultBlockState(), MYCELIUM = Blocks.MYCELIUM.defaultBlockState(),
            COARSE_DIRT = Blocks.COARSE_DIRT.defaultBlockState(), RED_SAND = Blocks.RED_SAND.defaultBlockState(),
            SANDSTONE = Blocks.SANDSTONE.defaultBlockState(), TERRACOTTA = Blocks.TERRACOTTA.defaultBlockState(),
            ORANGE_TERRACOTTA = Blocks.ORANGE_TERRACOTTA.defaultBlockState(), PACKED_ICE = Blocks.PACKED_ICE.defaultBlockState();

    private final VanillaTerrain vanilla;
    /** Precomputed O(1) biome surface rules and immutable {@link Surface} singletons keyed by {@link Biome} identity. */
    private final IdentityHashMap<Biome, BiomeRule> rules;
    /** Whether any biome in the registry carries non-vanilla vegetal features (mod-added trees). */
    private final boolean hasModdedAddedTrees;

    public OverworldGenerator(long seed, RegistryAccess registries) {
        this(seed, registries.registryOrThrow(Registries.BIOME), registries);
    }

    /** From any worldgen lookup (vanilla's built-in one in tests), with the cubes' biomes from {@code biomes}. */
    OverworldGenerator(long seed, Registry<Biome> biomes, net.minecraft.core.HolderLookup.Provider lookup) {
        this(seed, biomes, new VanillaTerrain(lookup, biomes, seed));
    }

    OverworldGenerator(long seed, Registry<Biome> biomes, VanillaTerrain vanilla) {
        super(seed, biomes, new LegacyRandomSource(seed ^ 0x4F56455257L));
        this.vanilla = vanilla;
        IdentityHashMap<Biome, BiomeRule> map = new IdentityHashMap<>();
        int vegStep = GenerationStep.Decoration.VEGETAL_DECORATION.ordinal();
        boolean[] modded = {false};
        biomes.holders().forEach(h -> {
            map.put(h.value(), BiomeRule.of(h));
            if (!modded[0]) {
                var steps = h.value().getGenerationSettings().features();
                if (vegStep < steps.size()) {
                    for (Holder<PlacedFeature> feature : steps.get(vegStep)) {
                        if (feature.unwrapKey().map(k -> !k.location().getNamespace().equals("minecraft")).orElse(true)) {
                            modded[0] = true;
                            break;
                        }
                    }
                }
            }
        });
        this.rules = map;
        this.hasModdedAddedTrees = modded[0];
    }

    @Override public String id() { return ID; }
    /** As in a vanilla world: none when the world was made with "Generate Structures" off. */
    @Override protected boolean structures(net.minecraft.server.level.ServerLevel level) {
        return level.getServer().getWorldData().worldGenOptions().generateStructures();
    }
    @Override public int seaLevel() { return SEA; }
    @Override protected int shoreLevel() { return SEA; }
    @Override protected int datum() { return 64; }
    @Override protected int bedrockY() { return BEDROCK_Y; }
    @Override public int highestGenerated() { return VanillaTerrain.TOP + 64; }
    @Override protected boolean emeralds(int maxGround) { return maxGround > 140; }
    /** Mountains and snow are no place to start; nor is the ground of a biome that freezes. */
    @Override public boolean barren(int x, int z, int y) { return y > 140 || biome(x, z, y, DRY).value().getBaseTemperature() < 0.15f; }

    @Override protected void ground(int x, int z, int[] out) {
        int y = vanilla.height(x, z);
        out[0] = y;
        out[1] = y < SEA ? SEA : DRY;
    }

    /**
     * Sample the centre and, from 32-block voxels out, the ends of one diagonal. Alternating the
     * diagonal lets each corner serve four voxels and keeps the footprint balanced across the grid.
     * Centres also lie on the finer corner lattice. The centre has half the weight in the height,
     * with a small lift for ridges.
     */
    @Override protected void farGround(int level, int x, int z, int[] out) {
        if (level < 2) { ground(x, z, out); return; }
        boolean smooth = level >= SMOOTH_LEVEL;
        if (level < MULTISAMPLE_LEVEL) {
            int y = level == 2 && SHARED_GROUND ? vanilla.height(x, z)
                    : smooth ? vanilla.farHeightSmooth(x, z, level) : vanilla.farHeight(x, z, level);
            out[0] = y;
            out[1] = y < SEA ? SEA : DRY;
            farBiome(level, x, z, y, out[1]);
            return;
        }
        int half = 1 << (level - 1), dz = diagonal(level, x, z, half);
        int a = smooth ? vanilla.farHeightSmooth(x - half, z - dz, level) : vanilla.farHeight(x - half, z - dz, level);
        int b = smooth ? vanilla.farHeightSmooth(x + half, z + dz, level) : vanilla.farHeight(x + half, z + dz, level);
        int centre = smooth ? vanilla.farHeightSmooth(x, z, level) : vanilla.farHeight(x, z, level);
        int mean = (2 * centre + a + b + 2) >> 2;
        int peak = Math.max(centre, Math.max(a, b));
        int y = mean + (peak - mean) / 4;
        boolean wet = wetSample(centre) + wetSample(a) + wetSample(b) >= 2;
        // Preserve the majority's shoreline even when a cliff or trench pulls the height across sea level.
        out[0] = wet ? Math.min(SEA - 1, y) : Math.max(SEA, y);
        out[1] = wet ? SEA : DRY;
        // Read the biome while the centre's continents, erosion and ridges are still in the noise cache.
        farBiome(level, x, z, centre, out[1]);
    }

    /**
     * Level 0, for zoomed views: its far ground and cover below 4-block voxels are the near ground's own
     * ({@link #ground}, {@link #surface}), so these columns hold the blocks the cubes will, but for caves and structures.
     */
    @Override public boolean farBlocks() { return true; }

    @Override public boolean farPreviews(int level) { return PREVIEWS && level >= Far.PREVIEW_LEVEL && level <= Far.MAX_LEVEL; }

    private static final boolean PREVIEWS = !"false".equals(System.getProperty("chunks3.far.previews"));

    @Override protected void previewGround(int level, int x, int z, int[] out) {
        int y = vanilla.farHeightSmooth(x, z, level);
        out[0] = y;
        out[1] = y < SEA ? SEA : DRY;
        farBiome(level, x, z, y, out[1]);
    }

    /** A stand-in's cover from its one centre sample, the slope from its neighbours as the column found it. */
    @Override protected Surface previewSurface(int level, int x, int z, int ground, int water, int slope) {
        return resolveSurface(farBiome(level, x, z, ground, water), x, z, ground, ground, water, slope, level >= 3);
    }

    private static int diagonal(int level, int x, int z, int half) {
        return (((x >> level) ^ (z >> level)) & 1) == 0 ? half : -half;
    }

    private static int wetSample(int height) { return height < SEA ? 1 : 0; }

    private Holder<Biome> farBiome(int level, int x, int z, int centre, int water) {
        int by = water == DRY ? Math.max(centre, SEA) : water;
        return level >= 3 ? vanilla.farBiome(x, by, z, level) : vanilla.biome(x, by, z);
    }

    /** Biome and local slope use unfiltered heights. At coarse levels the neighbours also capture cross-slope. */
    @Override protected Surface farSurface(int level, int x, int z, int ground, int water, int slope) {
        if (level < 2) return surface(x, z, ground, water, slope);
        boolean smooth = level >= SMOOTH_LEVEL;
        int centre = level == 2 && SHARED_GROUND ? vanilla.height(x, z)
                : smooth ? vanilla.farHeightSmooth(x, z, level) : vanilla.farHeight(x, z, level);
        if (level >= MULTISAMPLE_LEVEL) {
            int half = 1 << (level - 1), dz = diagonal(level, x, z, half);
            int a = smooth ? vanilla.farHeightSmooth(x - half, z - dz, level) : vanilla.farHeight(x - half, z - dz, level);
            int b = smooth ? vanilla.farHeightSmooth(x + half, z + dz, level) : vanilla.farHeight(x + half, z + dz, level);
            int diagonalSlope = (Math.abs(a - centre) + Math.abs(b - centre)) / half;
            slope = Math.max(slope, diagonalSlope);
        } else if (level >= 3 && slope >= 4) {
            // Check potential cliffs at vanilla cell spacing using fast analytic smooth heights.
            int d = VanillaTerrain.CELL_WIDTH;
            int across = Math.abs(vanilla.farHeightSmooth(x + d, z) - vanilla.farHeightSmooth(x - d, z));
            int along = Math.abs(vanilla.farHeightSmooth(x, z + d) - vanilla.farHeightSmooth(x, z - d));
            slope = (across + along) / d;
        }
        return resolveSurface(farBiome(level, x, z, centre, water), x, z, centre, ground, water, slope, level >= 3);
    }

    /**
     * Batch 18x18 ground/water + 16x16 surface evaluation for far columns:
     * evaluates 2D noises octave-major (L1-resident), skips border biomes, shares checkerboard diagonal corners
     * at L5–L8, uses band-limited 3D + 5x5 coarse climate at L2, and shares 4x4 {@link VanillaTerrain.CornerSlot}s at L0–L1.
     */
    @Override protected void farGrid(int level, int x0, int z0, boolean preview, int[] ground, int[] water, Surface[] surfaces) {
        int v = 1 << level, width = 16 * v, half = v >> 1;
        int seaFloor = SEA - Math.max(width, FarColumn.DEEPEST);
        if (preview) {
            farGridPreview(level, v, half, x0, z0, seaFloor, ground, water, surfaces);
        } else if (level >= MULTISAMPLE_LEVEL) {
            farGridMultisample(level, v, half, x0, z0, seaFloor, ground, water, surfaces);
        } else if (level >= 3 || (level == 2 && (!SHARED_GROUND || (VanillaTerrain.BAND_LIMIT && vanilla.compiledFastPath())))) {
            farGrid3D(level, v, half, x0, z0, seaFloor, ground, water, surfaces);
        } else if (level == 2) {
            farGridLevel2Shared(x0, z0, seaFloor, ground, water, surfaces);
        } else if (level == 1) {
            farGridLevel1(x0, z0, seaFloor, ground, water, surfaces);
        } else {
            farGridLevel0(x0, z0, seaFloor, ground, water, surfaces);
        }
    }

    @SuppressWarnings("unchecked")
    private void farGridPreview(int level, int v, int half, int x0, int z0, int seaFloor,
                                int[] ground, int[] water, Surface[] surfaces) {
        Holder<Biome>[] interiorBiomes = new Holder[256];
        if (!vanilla.fillSmoothGrid(level, x0, z0, v, half, SEA, seaFloor, ground, water, interiorBiomes, null)) {
            for (int j = 0; j < 18; j++) {
                int wz = z0 + (j - 1) * v + half;
                boolean inZ = j >= 1 && j <= 16;
                for (int i = 0; i < 18; i++) {
                    int wx = x0 + (i - 1) * v + half;
                    int raw = vanilla.farHeightSmooth(wx, wz, level);
                    int g = j * 18 + i;
                    if (raw < SEA) {
                        ground[g] = Math.max(raw, seaFloor);
                        water[g] = SEA;
                    } else {
                        ground[g] = raw;
                        water[g] = DRY;
                    }
                    if (inZ && i >= 1 && i <= 16) {
                        interiorBiomes[(j - 1) * 16 + (i - 1)] = farBiome(level, wx, wz, raw, water[g]);
                    }
                }
            }
        }
        boolean dominant = level >= 3;
        for (int cz = 0; cz < 16; cz++) {
            int wz = z0 + cz * v + half;
            for (int cx = 0; cx < 16; cx++) {
                int g = (cz + 1) * 18 + cx + 1, cell = cz * 16 + cx;
                int h = ground[g], w = water[g];
                int slope = (Math.abs(ground[g + 1] - ground[g - 1]) + Math.abs(ground[g + 18] - ground[g - 18])) / v;
                surfaces[cell] = resolveSurface(interiorBiomes[cell], x0 + cx * v + half, wz, h, h, w, slope, dominant);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void farGridMultisample(int level, int v, int half, int x0, int z0, int seaFloor,
                                    int[] ground, int[] water, Surface[] surfaces) {
        boolean smooth = level >= SMOOTH_LEVEL;
        Holder<Biome>[] interiorBiomes = new Holder[256];
        int[] centres = new int[256], diagSlope = new int[256];
        if (!smooth || !vanilla.fillMultisampleGrid(level, x0, z0, v, half, SEA, seaFloor, ground, water, centres, diagSlope, interiorBiomes)) {
            int parity = ((x0 >> level) + (z0 >> level)) & 1;
            int[] corner = new int[19 * 19];
            for (int cj = 0; cj < 19; cj++) {
                int cz = z0 + (cj - 1) * v;
                int startCi = (cj & 1) == parity ? 0 : 1;
                for (int ci = startCi; ci < 19; ci += 2) {
                    int cx = x0 + (ci - 1) * v;
                    corner[cj * 19 + ci] = smooth ? vanilla.farHeightSmooth(cx, cz, level) : vanilla.farHeight(cx, cz, level);
                }
            }
            for (int j = 0; j < 18; j++) {
                int wz = z0 + (j - 1) * v + half;
                boolean inZ = j >= 1 && j <= 16;
                for (int i = 0; i < 18; i++) {
                    int wx = x0 + (i - 1) * v + half;
                    int a, b;
                    if (((parity + i + j) & 1) == 0) {
                        a = corner[j * 19 + i];
                        b = corner[(j + 1) * 19 + i + 1];
                    } else {
                        a = corner[(j + 1) * 19 + i];
                        b = corner[j * 19 + i + 1];
                    }
                    int centre = smooth ? vanilla.farHeightSmooth(wx, wz, level) : vanilla.farHeight(wx, wz, level);
                    int mean = (2 * centre + a + b + 2) >> 2;
                    int peak = Math.max(centre, Math.max(a, b));
                    int y = mean + (peak - mean) / 4;
                    boolean wet = wetSample(centre) + wetSample(a) + wetSample(b) >= 2;
                    int g = j * 18 + i;
                    if (wet) {
                        ground[g] = Math.max(Math.min(SEA - 1, y), seaFloor);
                        water[g] = SEA;
                    } else {
                        ground[g] = Math.max(SEA, y);
                        water[g] = DRY;
                    }
                    if (inZ && i >= 1 && i <= 16) {
                        int cell = (j - 1) * 16 + (i - 1);
                        centres[cell] = centre;
                        diagSlope[cell] = (Math.abs(a - centre) + Math.abs(b - centre)) / half;
                        interiorBiomes[cell] = farBiome(level, wx, wz, centre, water[g]);
                    }
                }
            }
        }
        for (int cz = 0; cz < 16; cz++) {
            int wz = z0 + cz * v + half;
            for (int cx = 0; cx < 16; cx++) {
                int g = (cz + 1) * 18 + cx + 1, cell = cz * 16 + cx;
                int slope = Math.max((Math.abs(ground[g + 1] - ground[g - 1]) + Math.abs(ground[g + 18] - ground[g - 18])) / v,
                        diagSlope[cell]);
                surfaces[cell] = resolveSurface(interiorBiomes[cell], x0 + cx * v + half, wz, centres[cell], ground[g], water[g], slope, true);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void farGrid3D(int level, int v, int half, int x0, int z0, int seaFloor,
                           int[] ground, int[] water, Surface[] surfaces) {
        boolean smooth = level >= SMOOTH_LEVEL;
        Holder<Biome>[] interiorBiomes = new Holder[256];
        int[] centres = new int[256];
        boolean filled = smooth
                ? vanilla.fillSmoothGrid(level, x0, z0, v, half, SEA, seaFloor, ground, water, interiorBiomes, centres)
                : vanilla.fillFar3DGrid(level, x0, z0, v, half, SEA, seaFloor, ground, water, centres, interiorBiomes);
        if (!filled) {
            for (int j = 0; j < 18; j++) {
                int wz = z0 + (j - 1) * v + half;
                boolean inZ = j >= 1 && j <= 16;
                for (int i = 0; i < 18; i++) {
                    int wx = x0 + (i - 1) * v + half;
                    int raw = smooth ? vanilla.farHeightSmooth(wx, wz, level) : vanilla.farHeight(wx, wz, level);
                    int g = j * 18 + i;
                    if (raw < SEA) {
                        ground[g] = Math.max(raw, seaFloor);
                        water[g] = SEA;
                    } else {
                        ground[g] = raw;
                        water[g] = DRY;
                    }
                    if (inZ && i >= 1 && i <= 16) {
                        int cell = (j - 1) * 16 + (i - 1);
                        centres[cell] = raw;
                        interiorBiomes[cell] = farBiome(level, wx, wz, raw, water[g]);
                    }
                }
            }
        }
        boolean dominant = level >= 3;
        int d = VanillaTerrain.CELL_WIDTH;
        for (int cz = 0; cz < 16; cz++) {
            int wz = z0 + cz * v + half;
            for (int cx = 0; cx < 16; cx++) {
                int g = (cz + 1) * 18 + cx + 1, cell = cz * 16 + cx;
                int wx = x0 + cx * v + half;
                int slope = (Math.abs(ground[g + 1] - ground[g - 1]) + Math.abs(ground[g + 18] - ground[g - 18])) / v;
                if (dominant && slope >= 4) {
                    int across = Math.abs(vanilla.farHeightSmooth(wx + d, wz) - vanilla.farHeightSmooth(wx - d, wz));
                    int along = Math.abs(vanilla.farHeightSmooth(wx, wz + d) - vanilla.farHeightSmooth(wx, wz - d));
                    slope = (across + along) / d;
                }
                surfaces[cell] = resolveSurface(interiorBiomes[cell], wx, wz, centres[cell], ground[g], water[g], slope, dominant);
            }
        }
    }

    private void farGridLevel2Shared(int x0, int z0, int seaFloor, int[] ground, int[] water, Surface[] surfaces) {
        VanillaTerrain.CornerSlot[] slots = new VanillaTerrain.CornerSlot[19 * 19];
        vanilla.fillCorners(x0 - 4, z0 - 4, 4, 19, 19, slots);
        int[] centres = new int[256];
        for (int j = 0; j < 18; j++) {
            boolean inZ = j >= 1 && j <= 16;
            int row0 = j * 19, row1 = (j + 1) * 19;
            for (int i = 0; i < 18; i++) {
                int raw = vanilla.heightFromCorners(slots[row0 + i], slots[row0 + i + 1], slots[row1 + i], slots[row1 + i + 1], 0.5, 0.5);
                if (inZ && i >= 1 && i <= 16) centres[(j - 1) * 16 + (i - 1)] = raw;
                int g = j * 18 + i;
                if (raw < SEA) {
                    ground[g] = Math.max(raw, seaFloor);
                    water[g] = SEA;
                } else {
                    ground[g] = raw;
                    water[g] = DRY;
                }
            }
        }
        for (int cz = 0; cz < 16; cz++) {
            int wz = z0 + cz * 4 + 2;
            int slotRow = (cz + 1) * 19;
            for (int cx = 0; cx < 16; cx++) {
                int g = (cz + 1) * 18 + cx + 1, cell = cz * 16 + cx;
                int centre = centres[cell], h = ground[g], w = water[g];
                int slope = (Math.abs(ground[g + 1] - ground[g - 1]) + Math.abs(ground[g + 18] - ground[g - 18])) >> 2;
                Holder<Biome> b = vanilla.biomeFromCorner(slots[slotRow + cx + 1], w == DRY ? Math.max(centre, SEA) : w);
                surfaces[cell] = resolveSurface(b, x0 + cx * 4 + 2, wz, centre, h, w, slope, false);
            }
        }
    }

    private void farGridLevel1(int x0, int z0, int seaFloor, int[] ground, int[] water, Surface[] surfaces) {
        VanillaTerrain.CornerSlot[] slots = new VanillaTerrain.CornerSlot[11 * 11];
        vanilla.fillCorners(x0 - 4, z0 - 4, 4, 11, 11, slots);
        for (int j = 0; j < 18; j++) {
            int cj = (j + 1) >> 1;
            double tz = (j & 1) == 0 ? 0.75 : 0.25;
            int row0 = cj * 11, row1 = (cj + 1) * 11;
            for (int i = 0; i < 18; i++) {
                int ci = (i + 1) >> 1;
                double tx = (i & 1) == 0 ? 0.75 : 0.25;
                int raw = vanilla.heightFromCorners(slots[row0 + ci], slots[row0 + ci + 1], slots[row1 + ci], slots[row1 + ci + 1], tx, tz);
                int g = j * 18 + i;
                if (raw < SEA) {
                    ground[g] = Math.max(raw, seaFloor);
                    water[g] = SEA;
                } else {
                    ground[g] = raw;
                    water[g] = DRY;
                }
            }
        }
        // Coarse 5x5 (every 4 voxels = 8 blocks) bilinear interpolation for ultra-smooth temperature & vegetation.
        boolean coarseClimate = VanillaTerrain.BAND_LIMIT && vanilla.compiledFastPath();
        double[] tGrid = null, vGrid = null;
        if (coarseClimate) {
            tGrid = new double[25];
            vGrid = new double[25];
            for (int gj = 0; gj < 5; gj++) {
                int row = (1 + (gj << 1)) * 11;
                for (int gi = 0; gi < 5; gi++) {
                    if (!vanilla.cornerClimate(slots[row + 1 + (gi << 1)], tGrid, vGrid, gj * 5 + gi)) {
                        coarseClimate = false;
                        break;
                    }
                }
                if (!coarseClimate) break;
            }
        }
        for (int cz = 0; cz < 16; cz++) {
            int wz = z0 + cz * 2 + 1;
            int uz = cz >> 1;
            int slotRow = (uz + 1) * 11;
            int gj = uz >> 1;
            double fz = (uz & 1) * 0.5;
            int cRow0 = gj * 5, cRow1 = cRow0 + 5;
            for (int cx = 0; cx < 16; cx++) {
                int g = (cz + 1) * 18 + cx + 1, cell = cz * 16 + cx;
                int h = ground[g], w = water[g];
                int slope = (Math.abs(ground[g + 1] - ground[g - 1]) + Math.abs(ground[g + 18] - ground[g - 18])) >> 1;
                int ux = cx >> 1;
                VanillaTerrain.CornerSlot slot = slots[slotRow + ux + 1];
                int by = w == DRY ? h : Math.max(h, w);
                Holder<Biome> b;
                if (coarseClimate) {
                    int gi = ux >> 1;
                    double fx = (ux & 1) * 0.5;
                    double tVal = Mth.lerp2(fx, fz, tGrid[cRow0 + gi], tGrid[cRow0 + gi + 1], tGrid[cRow1 + gi], tGrid[cRow1 + gi + 1]);
                    double vVal = Mth.lerp2(fx, fz, vGrid[cRow0 + gi], vGrid[cRow0 + gi + 1], vGrid[cRow1 + gi], vGrid[cRow1 + gi + 1]);
                    b = vanilla.biomeFromCornerClimate(slot, by, tVal, vVal);
                } else {
                    b = vanilla.biomeFromCorner(slot, by);
                }
                surfaces[cell] = resolveSurface(b, x0 + cx * 2 + 1, wz, h, h, w, slope, false);
            }
        }
    }

    private void farGridLevel0(int x0, int z0, int seaFloor, int[] ground, int[] water, Surface[] surfaces) {
        VanillaTerrain.CornerSlot[] slots = new VanillaTerrain.CornerSlot[6 * 6];
        vanilla.fillCorners(x0 - 4, z0 - 4, 4, 6, 6, slots);
        for (int dz = -1; dz <= 16; dz++) {
            int cj = (dz + 4) >> 2;
            double tz = ((dz + 4) & 3) * 0.25;
            int row0 = cj * 6, row1 = (cj + 1) * 6;
            for (int dx = -1; dx <= 16; dx++) {
                int ci = (dx + 4) >> 2;
                double tx = ((dx + 4) & 3) * 0.25;
                VanillaTerrain.CornerSlot a = slots[row0 + ci];
                VanillaTerrain.CornerSlot b = tx == 0.0 ? null : slots[row0 + ci + 1];
                VanillaTerrain.CornerSlot c = tz == 0.0 ? null : slots[row1 + ci];
                VanillaTerrain.CornerSlot d = (tx == 0.0 || tz == 0.0) ? null : slots[row1 + ci + 1];
                int raw = vanilla.heightFromCorners(a, b, c, d, tx, tz);
                int g = (dz + 1) * 18 + dx + 1;
                if (raw < SEA) {
                    ground[g] = Math.max(raw, seaFloor);
                    water[g] = SEA;
                } else {
                    ground[g] = raw;
                    water[g] = DRY;
                }
            }
        }
        for (int dz = 0; dz < 16; dz++) {
            int slotRow = ((dz >> 2) + 1) * 6;
            for (int dx = 0; dx < 16; dx++) {
                int g = (dz + 1) * 18 + dx + 1, cell = dz * 16 + dx;
                int h = ground[g], w = water[g];
                int slope = Math.abs(ground[g + 1] - ground[g - 1]) + Math.abs(ground[g + 18] - ground[g - 18]);
                Holder<Biome> b = vanilla.biomeFromCorner(slots[slotRow + (dx >> 2) + 1], w == DRY ? h : Math.max(h, w));
                surfaces[cell] = resolveSurface(b, x0 + dx, z0 + dz, h, h, w, slope, false);
            }
        }
    }

    /** Batch 18x18 heights + 16x16 surfaces for near cubes, sharing a 6x6 corner lattice. */
    @Override protected void columnGrid(int x0, int z0, int[] height, int[] water, Surface[] surface, Strata.Layers[] layers) {
        VanillaTerrain.CornerSlot[] slots = new VanillaTerrain.CornerSlot[6 * 6];
        vanilla.fillCorners(x0 - 4, z0 - 4, 4, 6, 6, slots);
        for (int dz = -1; dz <= 16; dz++) {
            int cj = (dz + 4) >> 2;
            double tz = ((dz + 4) & 3) * 0.25;
            int row0 = cj * 6, row1 = (cj + 1) * 6;
            for (int dx = -1; dx <= 16; dx++) {
                int ci = (dx + 4) >> 2;
                double tx = ((dx + 4) & 3) * 0.25;
                VanillaTerrain.CornerSlot a = slots[row0 + ci];
                VanillaTerrain.CornerSlot b = tx == 0.0 ? null : slots[row0 + ci + 1];
                VanillaTerrain.CornerSlot c = tz == 0.0 ? null : slots[row1 + ci];
                VanillaTerrain.CornerSlot d = (tx == 0.0 || tz == 0.0) ? null : slots[row1 + ci + 1];
                int y = vanilla.heightFromCorners(a, b, c, d, tx, tz);
                int g = (dz + 1) * 18 + dx + 1;
                height[g] = y;
                water[g] = y < SEA ? SEA : DRY;
            }
        }
        for (int dz = 0; dz < 16; dz++) {
            int slotRow = ((dz >> 2) + 1) * 6;
            for (int dx = 0; dx < 16; dx++) {
                int g = (dz + 1) * 18 + dx + 1, cell = dz * 16 + dx;
                int y = height[g], w = water[g];
                int slope = Math.abs(height[g + 1] - height[g - 1]) + Math.abs(height[g + 18] - height[g - 18]);
                Holder<Biome> b = vanilla.biomeFromCorner(slots[slotRow + (dx >> 2) + 1], w == DRY ? y : Math.max(y, w));
                surface[cell] = resolveSurface(b, x0 + dx, z0 + dz, y, y, w, slope, false);
                layers[cell] = null;
            }
        }
    }

    /** Batch 5x5 corner evaluation for chunk max-ground bounds used by sky-cube tree overhang checks. */
    @Override protected int columnMaxGround(int x0, int z0) {
        VanillaTerrain.CornerSlot[] slots = new VanillaTerrain.CornerSlot[5 * 5];
        vanilla.fillCorners(x0, z0, 4, 5, 5, slots);
        int max = Integer.MIN_VALUE;
        for (int dz = 0; dz < 16; dz++) {
            int cj = dz >> 2;
            double tz = (dz & 3) * 0.25;
            int row0 = cj * 5, row1 = (cj + 1) * 5;
            for (int dx = 0; dx < 16; dx++) {
                int ci = dx >> 2;
                double tx = (dx & 3) * 0.25;
                VanillaTerrain.CornerSlot a = slots[row0 + ci];
                VanillaTerrain.CornerSlot b = tx == 0.0 ? null : slots[row0 + ci + 1];
                VanillaTerrain.CornerSlot c = tz == 0.0 ? null : slots[row1 + ci];
                VanillaTerrain.CornerSlot d = (tx == 0.0 || tz == 0.0) ? null : slots[row1 + ci + 1];
                int y = vanilla.heightFromCorners(a, b, c, d, tx, tz);
                if (y > max) max = y;
            }
        }
        return max;
    }

    /** Fast biome-first tree roll upper bound, skipping 4-neighbour slope reads in {@link Trees#chunk}. */
    @Override protected int maxTreeRoll(int x, int z, int ground, int water) {
        if (water != DRY && water - ground > 5) return 0;
        BiomeRule r = rule(biome(x, z, ground, water));
        if (water > ground) return r.mangrove ? r.maxTreeRoll : 0;
        if (r.kind == BiomeRule.KIND_WOODED_BADLANDS && ground <= 100) return 0;
        return r.maxTreeRoll;
    }

    /**
     * Checks surrounding tree-reach chunks and a 1-voxel perimeter when all 16x16 interior cells have no trees,
     * allowing {@link SurfaceGenerator#farColumn} to skip {@code farTrees} completely over oceans, deserts, beaches and peaks.
     */
    @Override protected boolean mayHaveTreesNear(int x0, int z0, int width) {
        if (hasModdedAddedTrees) return true;
        int cx0 = Math.floorDiv(x0 - Trees.REACH, 16), cx1 = Math.floorDiv(x0 + width - 1 + Trees.REACH, 16);
        int cz0 = Math.floorDiv(z0 - Trees.REACH, 16), cz1 = Math.floorDiv(z0 + width - 1 + Trees.REACH, 16);
        int inX0 = x0 >> 4, inX1 = (x0 + width - 1) >> 4, inZ0 = z0 >> 4, inZ1 = (z0 + width - 1) >> 4;
        for (int cz = cz0; cz <= cz1; cz++) for (int cx = cx0; cx <= cx1; cx++) {
            if (cx >= inX0 && cx <= inX1 && cz >= inZ0 && cz <= inZ1) continue;
            int px = (cx << 4) + 8, pz = (cz << 4) + 8;
            int h = vanilla.farHeightSmooth(px, pz);
            BiomeRule r = rule(vanilla.biome(px, Math.max(h, SEA), pz));
            if (r.maxTreeRoll > 0 || r.modded) return true;
        }
        int midX = x0 + (width >> 1), midZ = z0 + (width >> 1);
        int[][] margin = {
                {x0 - 2, z0 - 2}, {x0 + width + 1, z0 - 2}, {x0 - 2, z0 + width + 1}, {x0 + width + 1, z0 + width + 1},
                {midX, z0 - 2}, {midX, z0 + width + 1}, {x0 - 2, midZ}, {x0 + width + 1, midZ}
        };
        for (int[] p : margin) {
            int h = vanilla.farHeightSmooth(p[0], p[1]);
            BiomeRule r = rule(vanilla.biome(p[0], Math.max(h, SEA), p[1]));
            if (r.maxTreeRoll > 0 || r.modded) return true;
        }
        return false;
    }

    /** Interpolate tree cover in world space so whole stands and their clearings span several voxels. */
    @Override @Nullable protected BlockState canopy(Surface surface, int x, int z, int v) {
        if (!canopyGround(surface)) return null;
        int cellX = Math.floorDiv(x, COVER_CELL), cellZ = Math.floorDiv(z, COVER_CELL);
        long species = mix(Math.floorDiv(x, SPECIES_CELL), 0x53504543494553L, Math.floorDiv(z, SPECIES_CELL));
        Tree kind = surface.tree(Math.floorMod(species, 10));
        double tx = smoothstep(Math.floorMod(x, COVER_CELL) / (double) COVER_CELL);
        double tz = smoothstep(Math.floorMod(z, COVER_CELL) / (double) COVER_CELL);
        double cover = Mth.lerp2(tx, tz, stand(cellX, cellZ), stand(cellX + 1, cellZ),
                stand(cellX, cellZ + 1), stand(cellX + 1, cellZ + 1));
        // Interpolation clusters values around the middle. Spread them back out for patchy sparse woods too.
        int attempts = surface.trees() * Trees.full(kind);
        // Use the same coverage threshold for standing and flat crowns.
        if (smoothstep(cover) * 1000 >= canopyCoverage(attempts, 40)) return null;
        return Trees.snowy(surface) && Math.floorMod(mix(x, v, z) >>> 40, 3) != 0 ? SNOW_BLOCK : Vegetation.leaves(kind);
    }

    private double stand(int x, int z) { return (mix(x, 0x43414E4F5059L, z) >>> 11) * 0x1.0p-53; }

    private static double smoothstep(double t) { return t * t * (3 - 2 * t); }

    @Override @Nullable protected BlockState cavity(int y, int floor) {
        if (y < BEDROCK_Y + DEEP_LAVA) return LAVA;
        if (y < LAVA_TOP && y >= LAVA_BOTTOM) return LAVA;
        if (y < LAVA_BOTTOM && y >= LAVA_BOTTOM - SEAL) return null;
        return AIR;
    }

    /** Vanilla's biome over a column: at its ground, or at the sea's surface over water. */
    private Holder<Biome> biome(int x, int z, int ground, int water) {
        return vanilla.biome(x, Math.max(ground, water == DRY ? ground : water), z);
    }

    @Override protected Surface surface(int x, int z, int y, int water, int slope) {
        return resolveSurface(biome(x, z, y, water), x, z, y, y, water, slope, false);
    }

    private BiomeRule rule(Holder<Biome> b) {
        BiomeRule r = rules.get(b.value());
        return r != null ? r : BiomeRule.of(b);
    }

    private Surface resolveSurface(Holder<Biome> b, int x, int z, int landY, int groundY, int water, int slope, boolean dominant) {
        BiomeRule r = rule(b);
        Surface dry = r.dry(this, x, z, landY, slope, dominant);
        if (water <= groundY) return dry;
        return r.submerged(dry, groundY, water);
    }

    private static Surface computeSubmerged(Holder<Biome> b, Surface land, boolean deep) {
        // Under water: vanilla's seabeds are gravel and sand, its riverbeds and lake floors sand and dirt.
        BlockState floor = b.is(Biomes.WARM_OCEAN) || b.is(Biomes.LUKEWARM_OCEAN) || b.is(Biomes.DEEP_LUKEWARM_OCEAN) || b.is(BiomeTags.IS_BEACH)
                ? SAND : b.is(BiomeTags.IS_OCEAN) ? (deep ? GRAVEL : SAND) : b.is(BiomeTags.IS_RIVER) ? SAND
                : land.top() == GRASS || land.top() == PODZOL || land.top() == MYCELIUM || land.top() == SNOW_BLOCK ? DIRT : land.top();
        BlockState under = floor == DIRT ? DIRT : floor == SAND ? SAND : land.under();
        return new Surface(b, floor, under, b.is(Biomes.MANGROVE_SWAMP) ? land.trees() : 0, 0, 0, 0, 0, false, land.broadleaf());
    }

    /** Precomputed surface singletons and dispatch rule for one biome (zero per-voxel allocations or tag scans). */
    private static final class BiomeRule {
        static final byte KIND_STATIC = 0;
        static final byte KIND_STEEP = 1;
        static final byte KIND_SOIL_PATCH_3 = 2;
        static final byte KIND_BADLANDS = 3;
        static final byte KIND_WOODED_BADLANDS = 4;
        static final byte KIND_WINDSWEPT_SAVANNA = 5;
        static final byte KIND_DEFAULT_PLAINS = 6;

        final byte kind;
        final boolean deepOcean, mangrove, modded;
        final int maxTreeRoll;
        final Surface dryNormal;
        @Nullable final Surface dryAlt, dryThird;
        final Surface subNormal, subAlt, subThird, subDeep;

        private BiomeRule(Holder<Biome> b, byte kind, Surface dryNormal, @Nullable Surface dryAlt, @Nullable Surface dryThird) {
            this.kind = kind;
            this.dryNormal = dryNormal;
            this.dryAlt = dryAlt;
            this.dryThird = dryThird;
            this.mangrove = b.is(Biomes.MANGROVE_SWAMP);
            this.modded = ModdedBiomes.isModdedBiome(b);
            this.deepOcean = !b.is(Biomes.WARM_OCEAN) && !b.is(Biomes.LUKEWARM_OCEAN)
                    && !b.is(Biomes.DEEP_LUKEWARM_OCEAN) && !b.is(BiomeTags.IS_BEACH) && b.is(BiomeTags.IS_OCEAN);
            this.subNormal = computeSubmerged(b, dryNormal, false);
            this.subAlt = dryAlt == null ? this.subNormal : computeSubmerged(b, dryAlt, false);
            this.subThird = dryThird == null ? this.subNormal : computeSubmerged(b, dryThird, false);
            this.subDeep = this.deepOcean ? computeSubmerged(b, dryNormal, true) : this.subNormal;
            this.maxTreeRoll = Math.max(surfaceMaxRoll(dryNormal),
                    Math.max(dryAlt == null ? 0 : surfaceMaxRoll(dryAlt), dryThird == null ? 0 : surfaceMaxRoll(dryThird)));
        }

        private static int surfaceMaxRoll(Surface s) {
            if (s.trees() <= 0) return 0;
            int maxFull = 0;
            if (s.spruce() > 0) maxFull = Math.max(maxFull, Trees.full(Tree.SPRUCE));
            if (s.birch() > 0) maxFull = Math.max(maxFull, Trees.full(Tree.BIRCH));
            if (s.spruce() + s.birch() < 10) maxFull = Math.max(maxFull, Trees.full(s.broadleaf()));
            return s.trees() * maxFull * 256 / 100;
        }

        Surface dry(OverworldGenerator gen, int x, int z, int y, int slope, boolean dominant) {
            return switch (kind) {
                case KIND_STATIC -> dryNormal;
                case KIND_STEEP -> slope > 6 ? dryAlt : dryNormal;
                case KIND_SOIL_PATCH_3 -> !dominant && Math.floorMod(gen.mix(x, 0x5355524CL, z), 3) == 0 ? dryAlt : dryNormal;
                case KIND_BADLANDS -> slope <= 6 ? dryNormal : (!dominant && Math.floorMod(y, 5) < 2 ? dryThird : dryAlt);
                case KIND_WOODED_BADLANDS -> y <= 100 ? dryNormal
                        : (!dominant && Math.floorMod(gen.mix(x, 0x5355524CL, z), 3) == 0 ? dryThird : dryAlt);
                case KIND_WINDSWEPT_SAVANNA -> slope > 6 ? dryAlt
                        : (!dominant && Math.floorMod(gen.mix(x, 0x5355524CL, z), 4) == 0 ? dryThird : dryNormal);
                default -> (slope > 6 && y > 110) ? dryAlt : dryNormal;
            };
        }

        Surface submerged(Surface dry, int groundY, int water) {
            if (deepOcean && water - groundY > 12) return dry == dryNormal ? subDeep : computeSubmerged(dry.biome(), dry, true);
            if (dry == dryNormal) return subNormal;
            if (dry == dryAlt) return subAlt;
            if (dry == dryThird) return subThird;
            return computeSubmerged(dry.biome(), dry, false);
        }

        static BiomeRule of(Holder<Biome> b) {
            if (b.is(Biomes.DESERT))
                return new BiomeRule(b, KIND_STATIC, new Surface(b, SAND, SANDSTONE, 0, 0, 0, 20, 26, false), null, null);
            if (b.is(Biomes.BEACH) || b.is(Biomes.SNOWY_BEACH))
                return new BiomeRule(b, KIND_STATIC, new Surface(b, SAND, SAND, 0, 0, 0, 0, 0, false), null, null);
            if (b.is(Biomes.STONY_SHORE) || b.is(Biomes.STONY_PEAKS))
                return new BiomeRule(b, KIND_STATIC, new Surface(b, STONE, STONE, 0, 0, 0, 0, 0, false), null, null);
            if (b.is(Biomes.BADLANDS) || b.is(Biomes.ERODED_BADLANDS))
                return new BiomeRule(b, KIND_BADLANDS,
                        new Surface(b, RED_SAND, TERRACOTTA, 0, 0, 0, 10, 14, false),
                        new Surface(b, TERRACOTTA, TERRACOTTA, 0, 0, 0, 10, 14, false),
                        new Surface(b, ORANGE_TERRACOTTA, TERRACOTTA, 0, 0, 0, 10, 14, false));
            if (b.is(Biomes.WOODED_BADLANDS))
                return new BiomeRule(b, KIND_WOODED_BADLANDS,
                        new Surface(b, RED_SAND, TERRACOTTA, 0, 0, 0, 120, 120, false),
                        new Surface(b, GRASS, TERRACOTTA, 8, 0, 0, 120, 120, false),
                        new Surface(b, COARSE_DIRT, TERRACOTTA, 8, 0, 0, 120, 120, false));
            if (b.is(Biomes.FROZEN_PEAKS))
                return new BiomeRule(b, KIND_STEEP,
                        new Surface(b, SNOW_BLOCK, STONE, 0, 0, 0, 0, 0, false),
                        new Surface(b, PACKED_ICE, STONE, 0, 0, 0, 0, 0, false), null);
            if (b.is(Biomes.JAGGED_PEAKS) || b.is(Biomes.SNOWY_SLOPES))
                return new BiomeRule(b, KIND_STEEP,
                        new Surface(b, SNOW_BLOCK, STONE, 0, 0, 0, 0, 0, false),
                        new Surface(b, STONE, STONE, 0, 0, 0, 0, 0, false), null);
            if (b.is(Biomes.ICE_SPIKES))
                return new BiomeRule(b, KIND_STATIC, new Surface(b, SNOW_BLOCK, DIRT, 0, 0, 0, 0, 0, false), null, null);
            if (b.is(Biomes.GROVE))
                return new BiomeRule(b, KIND_STEEP,
                        new Surface(b, SNOW_BLOCK, DIRT, 30, 10, 0, 0, 0, false),
                        new Surface(b, SNOW_BLOCK, DIRT, 0, 10, 0, 0, 0, false), null);
            if (b.is(Biomes.MUSHROOM_FIELDS))
                return new BiomeRule(b, KIND_STATIC, new Surface(b, MYCELIUM, DIRT, 0, 0, 0, 0, 0, false), null, null);
            if (b.is(Biomes.WINDSWEPT_GRAVELLY_HILLS))
                return new BiomeRule(b, KIND_STEEP,
                        new Surface(b, GRAVEL, GRAVEL, 2, 7, 0, 60, 60, false),
                        new Surface(b, STONE, GRAVEL, 2, 7, 0, 60, 60, false), null);
            if (b.is(Biomes.WINDSWEPT_HILLS))
                return new BiomeRule(b, KIND_STEEP,
                        new Surface(b, GRASS, DIRT, 3, 7, 0, 200, 210, false),
                        new Surface(b, STONE, STONE, 3, 7, 0, 200, 210, false), null);
            if (b.is(Biomes.WINDSWEPT_FOREST))
                return new BiomeRule(b, KIND_STEEP,
                        new Surface(b, GRASS, DIRT, 35, 7, 0, 200, 210, false),
                        new Surface(b, STONE, DIRT, 35, 7, 0, 200, 210, false), null);
            if (b.is(Biomes.MEADOW))
                return new BiomeRule(b, KIND_STATIC, new Surface(b, GRASS, DIRT, 1, 0, 3, 420, 500, false), null, null);
            if (b.is(Biomes.CHERRY_GROVE))
                return new BiomeRule(b, KIND_STATIC, new Surface(b, GRASS, DIRT, 20, 0, 0, 380, 460, false, Tree.CHERRY), null, null);
            if (b.is(Biomes.SAVANNA) || b.is(Biomes.SAVANNA_PLATEAU))
                return new BiomeRule(b, KIND_STATIC, new Surface(b, GRASS, DIRT, 6, 0, 0, 450, 460, false, Tree.ACACIA), null, null);
            if (b.is(Biomes.WINDSWEPT_SAVANNA))
                return new BiomeRule(b, KIND_WINDSWEPT_SAVANNA,
                        new Surface(b, GRASS, DIRT, 4, 0, 0, 350, 360, false, Tree.ACACIA),
                        new Surface(b, STONE, DIRT, 4, 0, 0, 350, 360, false, Tree.ACACIA),
                        new Surface(b, COARSE_DIRT, DIRT, 4, 0, 0, 350, 360, false, Tree.ACACIA));
            if (b.is(Biomes.JUNGLE))
                return new BiomeRule(b, KIND_STATIC, new Surface(b, GRASS, DIRT, 90, 0, 0, 500, 520, true, Tree.JUNGLE), null, null);
            if (b.is(Biomes.SPARSE_JUNGLE))
                return new BiomeRule(b, KIND_STATIC, new Surface(b, GRASS, DIRT, 25, 0, 0, 450, 470, true, Tree.JUNGLE), null, null);
            if (b.is(Biomes.BAMBOO_JUNGLE))
                return new BiomeRule(b, KIND_SOIL_PATCH_3,
                        new Surface(b, GRASS, DIRT, 60, 0, 0, 500, 510, true, Tree.JUNGLE),
                        new Surface(b, PODZOL, DIRT, 60, 0, 0, 500, 510, true, Tree.JUNGLE), null);
            if (b.is(Biomes.MANGROVE_SWAMP))
                return new BiomeRule(b, KIND_STATIC, new Surface(b, MUD, MUD, 45, 0, 0, 0, 0, false, Tree.MANGROVE), null, null);
            if (b.is(Biomes.SWAMP))
                return new BiomeRule(b, KIND_STATIC, new Surface(b, GRASS, DIRT, 12, 0, 0, 400, 420, false), null, null);
            if (b.is(Biomes.DARK_FOREST))
                return new BiomeRule(b, KIND_STATIC, new Surface(b, GRASS, DIRT, 85, 0, 1, 150, 170, false, Tree.DARK_OAK), null, null);
            if (b.is(Biomes.BIRCH_FOREST) || b.is(Biomes.OLD_GROWTH_BIRCH_FOREST))
                return new BiomeRule(b, KIND_STATIC, new Surface(b, GRASS, DIRT, 60, 0, 10, 200, 240, false), null, null);
            if (b.is(Biomes.FLOWER_FOREST))
                return new BiomeRule(b, KIND_STATIC, new Surface(b, GRASS, DIRT, 35, 0, 2, 150, 450, false), null, null);
            if (b.is(Biomes.FOREST))
                return new BiomeRule(b, KIND_STATIC, new Surface(b, GRASS, DIRT, 60, 0, 2, 200, 230, false), null, null);
            if (b.is(Biomes.OLD_GROWTH_PINE_TAIGA) || b.is(Biomes.OLD_GROWTH_SPRUCE_TAIGA))
                return new BiomeRule(b, KIND_SOIL_PATCH_3,
                        new Surface(b, PODZOL, DIRT, 70, 10, 0, 300, 310, true),
                        new Surface(b, COARSE_DIRT, DIRT, 70, 10, 0, 300, 310, true), null);
            if (b.is(Biomes.SNOWY_TAIGA))
                return new BiomeRule(b, KIND_STATIC, new Surface(b, GRASS, DIRT, 50, 10, 0, 200, 205, true), null, null);
            if (b.is(Biomes.TAIGA))
                return new BiomeRule(b, KIND_STATIC, new Surface(b, GRASS, DIRT, 60, 10, 0, 300, 310, true), null, null);
            if (b.is(Biomes.SNOWY_PLAINS))
                return new BiomeRule(b, KIND_STATIC, new Surface(b, GRASS, DIRT, 1, 10, 0, 100, 102, false), null, null);
            if (b.is(Biomes.SUNFLOWER_PLAINS))
                return new BiomeRule(b, KIND_STATIC, new Surface(b, GRASS, DIRT, 1, 0, 1, 320, 380, false), null, null);
            // Plains, and any biome another mod adds: grassland with the odd tree, stony where it is steep and high.
            return new BiomeRule(b, KIND_DEFAULT_PLAINS,
                    new Surface(b, GRASS, DIRT, 1, 0, 1, 300, 330, false),
                    new Surface(b, STONE, STONE, 1, 0, 1, 300, 330, false), null);
        }
    }

    @Override public boolean zoomSnapshotsOffThread() { return true; }
}
