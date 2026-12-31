package io.github.pirut.chunks3.gen;

import com.google.gson.JsonObject;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.JsonOps;
import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.doubles.DoubleList;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.concurrent.atomic.AtomicReferenceArray;
import javax.annotation.Nullable;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.QuartPos;
import net.minecraft.core.Registry;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.CubicSpline;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.NoiseRouterData;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.BlendedNoise;
import net.minecraft.world.level.levelgen.synth.ImprovedNoise;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;

/**
 * Vanilla's overworld, read a column at a time: the ground height of its terrain and the biome at a
 * spot, from vanilla's own noise router and biome source for the world's seed.
 *
 * <p>The height is the top block where vanilla's terrain density, {@code minecraft:overworld/sloped_cheese}
 * under the overworld's top and bottom slides, is above zero, with the density sampled at the corners of
 * vanilla's 4 by 8 by 4 cells and interpolated between them as vanilla's noise chunk does. Vanilla's caves
 * (which the final density cuts out of that) are left to the engine's own {@link Underground}, so the
 * ground is vanilla's ground without its cave mouths. Thread safe.
 */
final class VanillaTerrain {
    /** Vanilla overworld's noise cells, in blocks. */
    static final int CELL_WIDTH = 4, CELL_HEIGHT = 8;
    /** Vanilla overworld's floor and the top of its terrain: above Y 256 the top slide leaves only air. */
    static final int MIN_Y = -64, TOP = 256;
    private static final int CELLS = (TOP - MIN_Y) / CELL_HEIGHT;
    private static final ResourceKey<DensityFunction> SLOPED_CHEESE =
            ResourceKey.create(Registries.DENSITY_FUNCTION, ResourceLocation.withDefaultNamespace("overworld/sloped_cheese"));

    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    /**
     * Skips the cells of air a height read can prove empty without reading vanilla's 3D noise there;
     * {@code -Dchunks3.gen.airBound=false} reads every cell from the top as before, for comparing. The same heights.
     */
    private static final boolean AIR_BOUND = !"false".equals(System.getProperty("chunks3.gen.airBound"));
    /**
     * Drops sub-voxel 3D/2D noise octaves at coarse far levels and enables coarse-grid climate interpolation
     * at L1/L2, preserving >98.4% of noise energy while skipping sub-voxel aliasing octaves.
     */
    static final boolean BAND_LIMIT = !"false".equals(System.getProperty("chunks3.cubic.bandLimit"));

    private static final VarHandle DOUBLE_ARRAY = MethodHandles.arrayElementVarHandle(double[].class);
    /** Exact {@code YClampedGradient(-64, 320, 1.5, -1.5)} values at each cell height. */
    private static final double[] Y_GRAD = new double[CELLS + 1];
    static {
        for (int c = 0; c <= CELLS; c++) {
            Y_GRAD[c] = Mth.clampedMap((double) (MIN_Y + c * CELL_HEIGHT), -64.0, 320.0, 1.5, -1.5);
        }
    }

    private final DensityFunction terrain, smooth, depth;
    /**
     * The terrain without its 3D noise where the terrain is exactly their sum (as vanilla's is), and the most that
     * noise can ever add; null where a data pack builds it another way. See {@link #airFrom}.
     */
    @Nullable private final DensityFunction ground;
    private final double noiseMost;
    /** The 3D noise's largest octaves, read to bound it closer where the whole bound cannot tell; null where they could not be reached. */
    @Nullable private final Octaves octaves;
    @Nullable private final BlendedNoise noise;
    /** Compiled primitive evaluator for standard vanilla overworld terrain & climate; null if a datapack changes structure or airBound is off. */
    @Nullable private final CompiledOverworld compiled;
    /** O(1) exact 5D axis-partitioned multi-noise biome lookup table; null if disabled or incompatible datapack. */
    @Nullable private final CompiledBiomes compiledBiomes;

    private final Climate.Sampler climate;
    private final MultiNoiseBiomeSource biomes;
    private final Registry<Biome> biomeRegistry;
    /** Fast identity resolution from {@code biomes}' holders to {@code biomeRegistry}'s holders. */
    private final IdentityHashMap<Holder<Biome>, Holder<Biome>> resolvedHolders;
    @Nullable private final Holder<Biome> rawLush, rawDripstone, rawDeepDark;

    // Primitive fixed-size lock-free direct-mapped caches (zero Long/Integer boxing, never wiped wholesale) -------

    private static final int CORNER_SIZE = 1 << 16, CORNER_MASK = CORNER_SIZE - 1;
    private static final int HEIGHT_SIZE = 1 << 18, HEIGHT_MASK = HEIGHT_SIZE - 1;
    private static final int BIOME_SIZE = 1 << 16, BIOME_MASK = BIOME_SIZE - 1;
    /** Packs tag (bits 61..63, 0..7), height+65 (bits 52..60, 1..321), x (bits 26..51), z (bits 0..25). */
    private static final long HEIGHT_KEY_MASK = 0xE00FFFFFFFFFFFFFL;
    private static final int HEIGHT_BIAS = 65;

    private final AtomicReferenceArray<CornerSlot> corners = new AtomicReferenceArray<>(CORNER_SIZE);
    private final AtomicLongArray farHeights = new AtomicLongArray(HEIGHT_SIZE);
    private final AtomicLongArray smoothHeights = new AtomicLongArray(HEIGHT_SIZE);
    private final AtomicReferenceArray<BiomeSlot> biomeCache = new AtomicReferenceArray<>(BIOME_SIZE);

    private static final ThreadLocal<double[]> FAR_CELL_BUF = ThreadLocal.withInitial(() -> {
        double[] a = new double[CELLS + 1];
        Arrays.fill(a, Double.NaN);
        return a;
    });
    private static final ThreadLocal<BatchScratch> BATCH_SCRATCH = ThreadLocal.withInitial(BatchScratch::new);

    /**
     * Vanilla's overworld for a seed, from the worldgen data in {@code lookup} (the server's registries, data
     * packs included). Biomes are handed out as {@code biomeRegistry}'s holders.
     */
    VanillaTerrain(HolderLookup.Provider lookup, Registry<Biome> biomeRegistry, long seed) {
        this(lookup, biomeRegistry, seed, AIR_BOUND);
    }

    /** For tests: with or without the air bound. */
    VanillaTerrain(HolderLookup.Provider lookup, Registry<Biome> biomeRegistry, long seed, boolean airBound) {
        NoiseGeneratorSettings settings = lookup.lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(NoiseGeneratorSettings.OVERWORLD).value();
        RandomState state = RandomState.create(settings, lookup.lookupOrThrow(Registries.NOISE), seed);
        PositionalRandomFactory random = settings.getRandomSource().newInstance(seed).forkPositional();
        // One wiring for the terrain and the climate, so the parts they share (continents, erosion, ridges and the
        // splines over them) are the same functions and their per-column caches serve both.
        Wiring wiring = new Wiring(state, random);
        DensityFunction cheese = lookup.lookupOrThrow(Registries.DENSITY_FUNCTION).getOrThrow(SLOPED_CHEESE).value();
        this.terrain = cheese.mapAll(wiring);
        // The same terrain without its 3D noise, whose lumps are smaller than the coarse far levels' voxels.
        this.smooth = terrain.mapAll(f -> f instanceof BlendedNoise ? DensityFunctions.zero() : f);
        Sum sum = airBound ? Sum.of(cheese) : null;
        this.ground = sum == null ? null : sum.ground.mapAll(wiring);
        this.noiseMost = sum == null ? 0 : sum.noiseMost;
        this.octaves = sum == null || wiring.noise == null ? null : Octaves.of(wiring.noise, sum);
        this.noise = wiring.noise;
        NoiseRouter router = settings.noiseRouter();
        this.depth = router.depth().mapAll(wiring);
        this.climate = new Climate.Sampler(router.temperature().mapAll(wiring), router.vegetation().mapAll(wiring),
                router.continents().mapAll(wiring), router.erosion().mapAll(wiring), depth, router.ridges().mapAll(wiring),
                state.sampler().spawnTarget());
        Holder<MultiNoiseBiomeSourceParameterList> preset = lookup
                .lookupOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                .getOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD);
        this.biomes = MultiNoiseBiomeSource.createFromPreset(preset);
        this.biomeRegistry = biomeRegistry;
        IdentityHashMap<Holder<Biome>, Holder<Biome>> resolved = new IdentityHashMap<>();
        Holder<Biome> lush = null, drip = null, deep = null;
        for (Holder<Biome> source : this.biomes.possibleBiomes()) {
            if (source.is(Biomes.LUSH_CAVES)) lush = source;
            else if (source.is(Biomes.DRIPSTONE_CAVES)) drip = source;
            else if (source.is(Biomes.DEEP_DARK)) deep = source;
            Holder<Biome> mapped = source.unwrapKey().flatMap(biomeRegistry::getHolder)
                    .<Holder<Biome>>map(h -> h)
                    .orElseGet(() -> biomeRegistry.wrapAsHolder(source.value()));
            resolved.put(source, mapped);
        }
        this.resolvedHolders = resolved;
        this.rawLush = lush;
        this.rawDripstone = drip;
        this.rawDeepDark = deep;

        this.compiled = airBound && sum != null && wiring.noise != null && this.ground != null
                ? CompiledOverworld.of(sum, router, state, wiring.noise, this.ground, this.depth, this.climate)
                : null;
        this.compiledBiomes = airBound
                ? CompiledBiomes.of(preset.value().parameters(), this.biomes, this)
                : null;
        if (airBound) {
            LOGGER.info("Cubic terrain height reads: {} (biomes: {})", this.compiled != null
                    ? (BAND_LIMIT ? "compiled analytic + fused progressive + band-limited" : "compiled analytic + fused progressive")
                    : ground == null ? "every cell (the terrain is not ground plus 3D noise)"
                    : octaves == null ? "skip air by the noise's whole bound (its octaves could not be reached)"
                    : "skip air by the noise's largest octaves",
                    this.compiledBiomes != null ? "compiled 5D table" : "vanilla RTree");
        }
    }

    /** Whether the compiled analytic & fused evaluator is active (for tests). */
    boolean compiledFastPath() { return compiled != null; }

    /** Whether the O(1) compiled 5D biome lookup table is active (for tests). */
    boolean compiledBiomesActive() { return compiledBiomes != null; }

    /**
     * Wires a density function to the world's noises as {@link RandomState} wires its router, and swaps
     * vanilla's per-chunk caches (which only work inside a noise chunk) for small per-thread ones.
     */
    private static final class Wiring implements DensityFunction.Visitor {
        private final RandomState state;
        private final PositionalRandomFactory random;
        private final Map<DensityFunction, DensityFunction> wired = new HashMap<>();
        /** The terrain's 3D noise as wired, for {@link Octaves}. */
        @Nullable BlendedNoise noise;

        Wiring(RandomState state, PositionalRandomFactory random) { this.state = state; this.random = random; }

        @Override public DensityFunction.NoiseHolder visitNoise(DensityFunction.NoiseHolder holder) {
            return new DensityFunction.NoiseHolder(holder.noiseData(), state.getOrCreateNoise(holder.noiseData().unwrapKey().orElseThrow()));
        }

        @Override public DensityFunction apply(DensityFunction function) { return wired.computeIfAbsent(function, this::wire); }

        private DensityFunction wire(DensityFunction function) {
            if (function instanceof BlendedNoise blended) return noise = blended.withNewRandom(random.fromHashOf(ResourceLocation.withDefaultNamespace("terrain")));
            if (function instanceof DensityFunctions.MarkerOrMarked marker) {
                String type = ((Enum<?>) (Object) marker.type()).name();
                return type.equals("FlatCache") || type.equals("Cache2D") ? new Flat(marker.wrapped()) : marker.wrapped();
            }
            return function;
        }
    }

    /**
     * A function of X and Z only. Keep one value for each parity of the noise-cell grid, so the four
     * corner columns interleaved by the exact height search can stay hot together. As with vanilla's
     * flat cache, the function reads its input at Y 0.
     */
    private static final class Flat implements DensityFunction.SimpleFunction {
        private final DensityFunction wrapped;
        private final ThreadLocal<double[]> last = ThreadLocal.withInitial(() -> {
            double[] memo = new double[12];
            Arrays.fill(memo, Double.NaN);
            return memo;
        });

        Flat(DensityFunction wrapped) { this.wrapped = wrapped; }

        @Override public double compute(DensityFunction.FunctionContext context) {
            double[] memo = last.get();
            int x = context.blockX(), z = context.blockZ();
            int slot = 3 * (((x & CELL_WIDTH) + 2 * (z & CELL_WIDTH)) / CELL_WIDTH);
            if (memo[slot] == x && memo[slot + 1] == z) return memo[slot + 2];
            double value = wrapped.compute(new DensityFunction.SinglePointContext(x, 0, z));
            memo[slot] = x;
            memo[slot + 1] = z;
            memo[slot + 2] = value;
            return value;
        }
        @Override public double minValue() { return wrapped.minValue(); }
        @Override public double maxValue() { return wrapped.maxValue(); }
        @Override public net.minecraft.util.KeyDispatchDataCodec<? extends DensityFunction> codec() { throw new UnsupportedOperationException("not serialised"); }
    }

    // Heights -------------------------------------------------------------------------------------

    /** The overworld's top and bottom slides, as {@code NoiseRouterData.slideOverworld}, at a height. */
    static double slide(double density, int y) {
        if (y >= MIN_Y + 24 && y <= TOP - 16) return density;
        double top = Mth.clampedMap(y, TOP - 16, TOP, 1.0, 0.0);
        density = -0.078125 + top * (density + 0.078125);
        double bottom = Mth.clampedMap(y, MIN_Y, MIN_Y + 24, 0.0, 1.0);
        return 0.1171875 + bottom * (density - 0.1171875);
    }

    /** A column of densities by cell over vanilla's floor. */
    private interface Cells { double at(int cell); }

    /** A column test for whether a cell is solid ({@code > 0}). */
    private interface SolidTest { boolean solid(int cell); }

    /** Cells a height search steps at a time before it looks closer. */
    private static final int STRIDE = 4;

    private int guessCell(int x, int z) {
        double surface = 128 * depth.compute(new DensityFunction.SinglePointContext(x, 0, z));
        return Mth.clamp((int) Math.floor((surface + CELL_HEIGHT - MIN_Y) / CELL_HEIGHT), 0, CELLS);
    }

    private static int topCell(Cells column, int guess) {
        return topCellSolid(cell -> column.at(cell) > 0, guess);
    }

    private static int topCellSolid(SolidTest column, int guess) {
        int solid, air;
        if (column.solid(guess)) {
            solid = guess;
            air = Math.min(CELLS, guess + STRIDE);
            while (column.solid(air)) {
                if (air == CELLS) return CELLS;
                solid = air;
                air = Math.min(CELLS, air + STRIDE);
            }
        } else {
            if (guess > 0 && column.solid(guess - 1)) return guess - 1;
            air = guess;
            solid = guess - STRIDE;
            while (true) {
                if (solid <= 0) { solid = 0; if (!column.solid(0)) return -1; break; }
                if (column.solid(solid)) break;
                air = solid;
                solid -= STRIDE;
            }
        }
        for (int cell = air - 1; cell > solid; cell--) if (column.solid(cell)) return cell;
        return solid;
    }

    /** The slid terrain density at a column, {@code cell} cells over vanilla's floor. */
    private double density(int x, int z, int cell) { return density(terrain, x, z, cell); }

    private static double density(DensityFunction function, int x, int z, int cell) {
        int y = MIN_Y + cell * CELL_HEIGHT;
        return slide(function.compute(new DensityFunction.SinglePointContext(x, y, z)), y);
    }

    // Primitive cache helpers ---------------------------------------------------------------------

    private static boolean inCacheRange(int x, int z) {
        return ((x + (1 << 25)) | (z + (1 << 25))) >>> 26 == 0;
    }

    private static long heightKey(int tag, int x, int z) {
        return ((long) (tag & 7) << 61) | ((long) (x & 0x3FFFFFF) << 26) | (z & 0x3FFFFFFL);
    }

    private static int heightSlot(long key) {
        return (int) HashCommon.mix(key) & HEIGHT_MASK;
    }

    private static int lookupHeight(AtomicLongArray table, int tag, int x, int z) {
        if (!inCacheRange(x, z)) return Integer.MIN_VALUE;
        long key = heightKey(tag, x, z);
        long entry = table.getOpaque(heightSlot(key));
        if ((entry & HEIGHT_KEY_MASK) == key) {
            int biased = (int) ((entry >>> 52) & 0x1FFL);
            if (biased != 0) return biased - HEIGHT_BIAS;
        }
        return Integer.MIN_VALUE;
    }

    private static void storeHeight(AtomicLongArray table, int tag, int x, int z, int height) {
        if (!inCacheRange(x, z) || height < MIN_Y || height > TOP) return;
        long key = heightKey(tag, x, z);
        table.setOpaque(heightSlot(key), key | ((long) (height + HEIGHT_BIAS) << 52));
    }

    // Corner columns (near terrain & fine LODs) ---------------------------------------------------

    /** Immutable-header cache entry for one 4x8x4 cell corner column, with lazy per-cell densities and climate. */
    static final class CornerSlot {
        final int x, z;
        final boolean has2D;
        final double shiftX, shiftZ, cont, erosion, ridges, offset, factor, jaggedTerm;
        final int startCell;
        final double[] densities;
        volatile int airFrom = -1;
        double tempVal, vegVal;
        volatile boolean hasClimate;

        CornerSlot(int x, int z, boolean has2D, double shiftX, double shiftZ, double cont, double erosion,
                   double ridges, double offset, double factor, double jaggedTerm, int startCell) {
            this.x = x;
            this.z = z;
            this.has2D = has2D;
            this.shiftX = shiftX;
            this.shiftZ = shiftZ;
            this.cont = cont;
            this.erosion = erosion;
            this.ridges = ridges;
            this.offset = offset;
            this.factor = factor;
            this.jaggedTerm = jaggedTerm;
            this.startCell = startCell;
            this.densities = new double[CELLS + 1];
            Arrays.fill(this.densities, Double.NaN);
        }
    }

    /** Per-thread reusable primitive scratch arrays for octave-major batch 2D noise evaluation. */
    private static final class BatchScratch {
        final int[] ix = new int[400], iz = new int[400], idx = new int[400], slots = new int[400];
        final double[] sx = new double[400], sz = new double[400];
        final double[] qx = new double[400], qz = new double[400];
        final double[] cont = new double[400], ero = new double[400], rid = new double[400];
        final double[] temp = new double[256], veg = new double[256];
        final double[] off = new double[400];
        final int[] cornerH = new int[19 * 19];
    }

    /**
     * Populates an {@code nx * nz} regular corner lattice starting at {@code (x0, z0)} with spacing {@code step},
     * batch-evaluating all cache-missed corners in octave-major order so every Perlin table stays hot in L1 cache.
     */
    void fillCorners(int x0, int z0, int step, int nx, int nz, CornerSlot[] out) {
        CompiledOverworld c = this.compiled;
        if (c == null) {
            for (int cj = 0; cj < nz; cj++) {
                int cz = z0 + cj * step, row = cj * nx;
                for (int ci = 0; ci < nx; ci++) out[row + ci] = corner(x0 + ci * step, cz);
            }
            return;
        }
        BatchScratch s = BATCH_SCRATCH.get();
        int miss = 0;
        for (int cj = 0; cj < nz; cj++) {
            int cz = z0 + cj * step, row = cj * nx;
            for (int ci = 0; ci < nx; ci++) {
                int cx = x0 + ci * step;
                int slot = (int) HashCommon.mix(((long) cx << 32) | (cz & 0xFFFFFFFFL)) & CORNER_MASK;
                CornerSlot cached = corners.getAcquire(slot);
                if (cached != null && cached.x == cx && cached.z == cz) {
                    out[row + ci] = cached;
                } else {
                    s.ix[miss] = cx;
                    s.iz[miss] = cz;
                    s.idx[miss] = row + ci;
                    s.slots[miss] = slot;
                    miss++;
                }
            }
        }
        if (miss == 0) return;
        if (miss < 4) {
            for (int m = 0; m < miss; m++) out[s.idx[m]] = corner(s.ix[m], s.iz[m]);
            return;
        }
        c.eval2DPoints(s.ix, s.iz, miss, 0, s.sx, s.sz, s.qx, s.qz, s.cont, s.ero, s.rid);
        for (int m = 0; m < miss; m++) {
            int cx = s.ix[m], cz = s.iz[m];
            double cont = s.cont[m], ero = s.ero[m], rid = s.rid[m];
            float fc = (float) cont, fe = (float) ero, fw = (float) rid, fpv = CompiledOverworld.peaksAndValleys(rid);
            double off = c.offset(fc, fe, fw, fpv);
            double fac = c.factor(fc, fe, fw, fpv);
            double jag = c.jaggedTerm(cx, cz, fc, fe, fw, fpv);
            double yMax = 128.0 * (1.0 + off + jag + noiseMost / fac);
            int startCell = Mth.clamp(Math.max(3, (int) Math.floor((yMax - MIN_Y) / CELL_HEIGHT) + 1), 0, CELLS);
            CornerSlot fresh = new CornerSlot(cx, cz, true, s.sx[m], s.sz[m], cont, ero, rid, off, fac, jag, startCell);
            corners.setRelease(s.slots[m], fresh);
            out[s.idx[m]] = fresh;
        }
    }

    private static final class BiomeSlot {
        final long key;
        final Holder<Biome> biome;
        BiomeSlot(long key, Holder<Biome> biome) { this.key = key; this.biome = biome; }
    }

    /** A cell corner column, cached in a lock-free direct-mapped table. */
    CornerSlot corner(int x, int z) {
        int slot = (int) HashCommon.mix(((long) x << 32) | (z & 0xFFFFFFFFL)) & CORNER_MASK;
        CornerSlot cached = corners.getAcquire(slot);
        if (cached != null && cached.x == x && cached.z == z) return cached;
        CornerSlot fresh;
        CompiledOverworld c = this.compiled;
        if (c != null) {
            double sx = c.shiftX(x, z), sz = c.shiftZ(x, z);
            double cont = c.cont(x, z, sx, sz), ero = c.erosion(x, z, sx, sz), rid = c.ridges(x, z, sx, sz);
            float fc = (float) cont, fe = (float) ero, fw = (float) rid, fpv = CompiledOverworld.peaksAndValleys(rid);
            double off = c.offset(fc, fe, fw, fpv);
            double fac = c.factor(fc, fe, fw, fpv);
            double jag = c.jaggedTerm(x, z, fc, fe, fw, fpv);
            double yMax = 128.0 * (1.0 + off + jag + noiseMost / fac);
            int startCell = Mth.clamp(Math.max(3, (int) Math.floor((yMax - MIN_Y) / CELL_HEIGHT) + 1), 0, CELLS);
            fresh = new CornerSlot(x, z, true, sx, sz, cont, ero, rid, off, fac, jag, startCell);
        } else {
            fresh = new CornerSlot(x, z, false, 0, 0, 0, 0, 0, 0, 0, 0, CELLS);
        }
        corners.setRelease(slot, fresh);
        return fresh;
    }

    private int airFrom(CornerSlot col) {
        int known = col.airFrom;
        if (known >= 0) return known;
        int from;
        CompiledOverworld c = this.compiled;
        if (c != null && col.has2D) {
            int start = col.startCell;
            from = Math.min(CELLS + 1, start + 1);
            for (int cell = start; cell >= 0; cell--) {
                int y = MIN_Y + cell * CELL_HEIGHT;
                double base = CompiledOverworld.groundRaw(cell, col.offset, col.factor, col.jaggedTerm);
                if (slide(base + noiseMost, y) <= 0.0) {
                    from = cell;
                    continue;
                }
                double slid = c.blended.evalOrProveAir(base, col.x, y, col.z);
                if (slid == Double.NEGATIVE_INFINITY) {
                    from = cell;
                    continue;
                }
                DOUBLE_ARRAY.setOpaque(col.densities, cell, slid);
                if (slid <= 0.0) {
                    from = cell;
                    continue;
                }
                break;
            }
        } else {
            from = CELLS + 1;
            for (int cell = CELLS; cell >= 0; cell--) {
                int y = MIN_Y + cell * CELL_HEIGHT;
                double base = ground.compute(new DensityFunction.SinglePointContext(col.x, y, col.z));
                if (slide(base + noiseMost, y) > 0 && (octaves == null || !octaves.air(base, col.x, y, col.z))) break;
                from = cell;
            }
        }
        col.airFrom = from;
        return from;
    }

    private double cornerDensity(CornerSlot col, int cell) {
        double value = (double) DOUBLE_ARRAY.getOpaque(col.densities, cell);
        if (Double.isNaN(value)) {
            CompiledOverworld c = this.compiled;
            if (c != null && col.has2D) {
                int y = MIN_Y + cell * CELL_HEIGHT;
                double base = CompiledOverworld.groundRaw(cell, col.offset, col.factor, col.jaggedTerm);
                value = slide(base + c.blended.evalExact(col.x, y, col.z), y);
            } else {
                value = density(col.x, col.z, cell);
            }
            DOUBLE_ARRAY.setOpaque(col.densities, cell, value);
        }
        return value;
    }

    /**
     * Exact terrain height inside a single 4x4 noise cell given its four already-fetched corner columns and
     * fractional coordinates {@code tx, tz in [0, 1)}.
     */
    int heightFromCorners(CornerSlot a, @Nullable CornerSlot b, @Nullable CornerSlot c, @Nullable CornerSlot d, double tx, double tz) {
        if (tx == 0.0 && tz == 0.0) {
            int top = CELLS - 1;
            if (ground != null) top = Math.min(top, airFrom(a) - 1);
            for (int cell = top; cell >= 0; cell--) {
                double low = cornerDensity(a, cell), high = cornerDensity(a, cell + 1);
                if (low <= 0 && high <= 0) continue;
                for (int dy = CELL_HEIGHT - 1; dy >= 0; dy--) {
                    if (Mth.lerp(dy / (double) CELL_HEIGHT, low, high) > 0) return MIN_Y + cell * CELL_HEIGHT + dy;
                }
            }
            return MIN_Y;
        }
        if (tx == 0.0) {
            int top = CELLS - 1;
            if (ground != null) top = Math.min(top, Math.max(airFrom(a), airFrom(c)) - 1);
            for (int cell = top; cell >= 0; cell--) {
                double a0 = cornerDensity(a, cell), c0 = cornerDensity(c, cell);
                double a1 = cornerDensity(a, cell + 1), c1 = cornerDensity(c, cell + 1);
                if (Math.max(Math.max(a0, c0), Math.max(a1, c1)) <= 0) continue;
                double low = Mth.lerp(tz, a0, c0), high = Mth.lerp(tz, a1, c1);
                for (int dy = CELL_HEIGHT - 1; dy >= 0; dy--) {
                    if (Mth.lerp(dy / (double) CELL_HEIGHT, low, high) > 0) return MIN_Y + cell * CELL_HEIGHT + dy;
                }
            }
            return MIN_Y;
        }
        if (tz == 0.0) {
            int top = CELLS - 1;
            if (ground != null) top = Math.min(top, Math.max(airFrom(a), airFrom(b)) - 1);
            for (int cell = top; cell >= 0; cell--) {
                double a0 = cornerDensity(a, cell), b0 = cornerDensity(b, cell);
                double a1 = cornerDensity(a, cell + 1), b1 = cornerDensity(b, cell + 1);
                if (Math.max(Math.max(a0, b0), Math.max(a1, b1)) <= 0) continue;
                double low = Mth.lerp(tx, a0, b0), high = Mth.lerp(tx, a1, b1);
                for (int dy = CELL_HEIGHT - 1; dy >= 0; dy--) {
                    if (Mth.lerp(dy / (double) CELL_HEIGHT, low, high) > 0) return MIN_Y + cell * CELL_HEIGHT + dy;
                }
            }
            return MIN_Y;
        }
        int top = CELLS - 1;
        if (ground != null) {
            int maxAir = Math.max(Math.max(airFrom(a), airFrom(b)), Math.max(airFrom(c), airFrom(d)));
            top = Math.min(top, maxAir - 1);
        }
        for (int cell = top; cell >= 0; cell--) {
            double a0 = cornerDensity(a, cell), b0 = cornerDensity(b, cell), c0 = cornerDensity(c, cell), d0 = cornerDensity(d, cell);
            double a1 = cornerDensity(a, cell + 1), b1 = cornerDensity(b, cell + 1), c1 = cornerDensity(c, cell + 1), d1 = cornerDensity(d, cell + 1);
            if (Math.max(Math.max(Math.max(a0, b0), Math.max(c0, d0)), Math.max(Math.max(a1, b1), Math.max(c1, d1))) <= 0) continue;
            double low = Mth.lerp2(tx, tz, a0, b0, c0, d0), high = Mth.lerp2(tx, tz, a1, b1, c1, d1);
            for (int dy = CELL_HEIGHT - 1; dy >= 0; dy--) {
                if (Mth.lerp(dy / (double) CELL_HEIGHT, low, high) > 0) return MIN_Y + cell * CELL_HEIGHT + dy;
            }
        }
        return MIN_Y;
    }

    /**
     * The top solid block of vanilla's terrain in a block column, from the cells' corners interpolated as
     * vanilla does; vanilla's floor ({@link #MIN_Y}) where there is none, as its bottom slide fills it.
     * Read down from the top of vanilla's terrain, so land over an overhang or a detached ledge is found
     * (a search from a guess can stop on the ledge, putting sea where the land stands).
     */
    int height(int x, int z) {
        int x0 = Math.floorDiv(x, CELL_WIDTH) * CELL_WIDTH, z0 = Math.floorDiv(z, CELL_WIDTH) * CELL_WIDTH;
        double tx = (x - x0) / (double) CELL_WIDTH, tz = (z - z0) / (double) CELL_WIDTH;
        CornerSlot a = corner(x0, z0);
        CornerSlot b = tx == 0.0 ? null : corner(x0 + CELL_WIDTH, z0);
        CornerSlot c = tz == 0.0 ? null : corner(x0, z0 + CELL_WIDTH);
        CornerSlot d = (tx == 0.0 || tz == 0.0) ? null : corner(x0 + CELL_WIDTH, z0 + CELL_WIDTH);
        return heightFromCorners(a, b, c, d, tx, tz);
    }

    /**
     * Exact O(1) analytic height of the smooth (no 3D noise) terrain from its 2D spline parameters,
     * matching {@link #topCell} over {@link #smooth} (including {@code quarterNegative} and slides) to the exact block.
     */
    private static int analyticSmoothHeight(double offset, double factor, double jaggedTerm) {
        double yZero = 128.0 * (1.0 + offset + jaggedTerm);
        int cell = Mth.clamp((int) Math.floor((yZero - MIN_Y) / CELL_HEIGHT), 0, CELLS);
        double d = CompiledOverworld.smoothCellDensity(cell, offset, factor, jaggedTerm);
        if (d > 0.0) {
            while (cell < CELLS) {
                double above = CompiledOverworld.smoothCellDensity(cell + 1, offset, factor, jaggedTerm);
                if (above <= 0.0) {
                    double t = d / (d - above);
                    return MIN_Y + cell * CELL_HEIGHT + Math.min(CELL_HEIGHT - 1, (int) (t * CELL_HEIGHT));
                }
                cell++;
                d = above;
            }
            return TOP;
        }
        while (cell > 0) {
            cell--;
            double below = CompiledOverworld.smoothCellDensity(cell, offset, factor, jaggedTerm);
            if (below > 0.0) {
                double t = below / (below - d);
                return MIN_Y + cell * CELL_HEIGHT + Math.min(CELL_HEIGHT - 1, (int) (t * CELL_HEIGHT));
            }
            d = below;
        }
        return MIN_Y;
    }

    /** Fast exact analytic smooth height (no 3D noise), cached in the primitive {@link #smoothHeights} table. */
    int farHeightSmooth(int x, int z) {
        return farHeightSmooth(x, z, 0);
    }

    /** Level-aware analytic smooth height: exact for {@code level <= 2} (or band-limit off), band-limited for L3–L8. */
    int farHeightSmooth(int x, int z, int level) {
        int eff = BAND_LIMIT && level >= 3 ? Math.min(level, 8) : 0;
        int tag = eff == 0 ? 0 : eff - 2; // 0=exact, 1..6=L3..L8
        int cached = lookupHeight(smoothHeights, tag, x, z);
        if (cached != Integer.MIN_VALUE) return cached;
        CompiledOverworld c = this.compiled;
        int found;
        if (c != null) {
            boolean skipShift = c.skipShift(eff);
            double sx = skipShift ? 0.0 : c.shiftX(x, z);
            double sz = skipShift ? 0.0 : c.shiftZ(x, z);
            double cont = c.cont(x, z, sx, sz, eff);
            double ero = c.erosion(x, z, sx, sz, eff);
            double rid = c.ridges(x, z, sx, sz, eff);
            float fc = (float) cont, fe = (float) ero, fw = (float) rid, fpv = CompiledOverworld.peaksAndValleys(rid);
            double off = c.offset(fc, fe, fw, fpv);
            double fac = c.factor(fc, fe, fw, fpv);
            double jag = c.jaggedTerm(x, z, fc, fe, fw, fpv, eff);
            found = analyticSmoothHeight(off, fac, jag);
        } else {
            found = farHeightFallback(x, z, true);
        }
        storeHeight(smoothHeights, tag, x, z, found);
        return found;
    }

    /**
     * The terrain height at a column for far terrain, whose voxels are wider than vanilla's cells: the
     * {@linkplain #topCell top solid cell} of this one column, the top placed where the density crosses zero
     * between it and the cell above.
     */
    int farHeight(int x, int z, boolean smooth) {
        return smooth ? farHeightSmooth(x, z) : farHeight(x, z, 3);
    }

    /**
     * Level-aware far terrain height: analytic smooth for level >= 5, band-limited 3D (when enabled) for
     * levels 2, 3 and 4, cached per column in primitive lock-free tables.
     */
    int farHeight(int x, int z, int level) {
        if (level >= OverworldGenerator.SMOOTH_LEVEL) return farHeightSmooth(x, z, level);
        int eff = BAND_LIMIT ? Math.max(0, Math.min(level, 4)) : 0;
        int tag = eff == 4 ? 2 : eff == 2 ? 3 : 1;
        int cached = lookupHeight(farHeights, tag, x, z);
        if (cached != Integer.MIN_VALUE) return cached;
        CompiledOverworld c = this.compiled;
        int found;
        if (c != null) {
            boolean skipShift = c.skipShift(eff);
            double sx = skipShift ? 0.0 : c.shiftX(x, z);
            double sz = skipShift ? 0.0 : c.shiftZ(x, z);
            double cont = c.cont(x, z, sx, sz, eff);
            double ero = c.erosion(x, z, sx, sz, eff);
            double rid = c.ridges(x, z, sx, sz, eff);
            float fc = (float) cont, fe = (float) ero, fw = (float) rid, fpv = CompiledOverworld.peaksAndValleys(rid);
            double off = c.offset(fc, fe, fw, fpv);
            double fac = c.factor(fc, fe, fw, fpv);
            double jag = c.jaggedTerm(x, z, fc, fe, fw, fpv, eff);
            found = farHeight3DCompiled(c, x, z, level, off, fac, jag);
        } else {
            found = farHeightFallback(x, z, false);
        }
        storeHeight(farHeights, tag, x, z, found);
        return found;
    }

    private int farHeight3DCompiled(CompiledOverworld c, int x, int z, int level, double offset, double factor, double jaggedTerm) {
        int limitOcts = !BAND_LIMIT ? 16 : level >= 4 ? 6 : level == 3 ? 8 : 10;
        int mainOcts = !BAND_LIMIT ? 8 : level >= 4 ? 5 : 6;
        double[] buf = FAR_CELL_BUF.get();
        double yZero = 128.0 * (1.0 + offset + jaggedTerm);
        int guess = Mth.clamp((int) Math.floor((yZero - MIN_Y) / CELL_HEIGHT), 0, CELLS);
        try {
            int top = topCellSolid(cell -> {
                double v = buf[cell];
                if (!Double.isNaN(v)) return v > 0.0;
                int y = MIN_Y + cell * CELL_HEIGHT;
                double base = CompiledOverworld.groundRaw(cell, offset, factor, jaggedTerm);
                v = c.blended.evalBandLimited(base, x, y, z, limitOcts, mainOcts, true);
                buf[cell] = v;
                return v > 0.0;
            }, guess);
            if (top < 0) return MIN_Y;
            if (top == CELLS) return TOP;
            double here = exactFarCell(c, buf, top, x, z, offset, factor, jaggedTerm, limitOcts, mainOcts);
            double upper = exactFarCell(c, buf, top + 1, x, z, offset, factor, jaggedTerm, limitOcts, mainOcts);
            double t = upper >= 0.0 ? 1.0 : here / (here - upper);
            return MIN_Y + top * CELL_HEIGHT + Math.min(CELL_HEIGHT - 1, (int) (t * CELL_HEIGHT));
        } finally {
            Arrays.fill(buf, Double.NaN);
        }
    }

    private static double exactFarCell(CompiledOverworld c, double[] buf, int cell, int x, int z,
                                       double offset, double factor, double jaggedTerm, int limitOcts, int mainOcts) {
        double v = buf[cell];
        if (!Double.isNaN(v) && Double.isFinite(v)) return v;
        int y = MIN_Y + cell * CELL_HEIGHT;
        double base = CompiledOverworld.groundRaw(cell, offset, factor, jaggedTerm);
        v = c.blended.evalBandLimited(base, x, y, z, limitOcts, mainOcts, false);
        buf[cell] = v;
        return v;
    }

    private int farHeightFallback(int x, int z, boolean smooth) {
        DensityFunction function = smooth ? this.smooth : terrain;
        double[] read = new double[CELLS + 1];
        Arrays.fill(read, Double.NaN);
        Cells column = cell -> {
            double v = read[cell];
            if (Double.isNaN(v)) read[cell] = v = density(function, x, z, cell);
            return v;
        };
        int top = topCell(column, guessCell(x, z));
        if (top < 0) return MIN_Y;
        if (top == CELLS) return TOP;
        double here = column.at(top), upper = column.at(top + 1);
        double t = upper >= 0 ? 1 : here / (here - upper);
        return MIN_Y + top * CELL_HEIGHT + Math.min(CELL_HEIGHT - 1, (int) (t * CELL_HEIGHT));
    }

    // Octave-major batch grid evaluators for farGrid ----------------------------------------------

    // A preview and its final L5+ column use identical centre samples, but the final shoreline
    // also votes in two corners. Keep both biome choices for a dry centre that may become wet.
    // Per generator, bounded, atomically handed between preview and generation workers. A collision
    // simply recomputes the column, with no waiting or dependency on preview arrival order.
    private record PreviewGrid(int level, int x, int z, int sea, int[] raw, Holder<Biome>[] dry, Holder<Biome>[] wet) {}
    private final AtomicReferenceArray<PreviewGrid> previewGrids = new AtomicReferenceArray<>(1024);

    private int previewIndex(int level, int x, int z) {
        int h = (x >> (level + 4)) * 0x9e3779b9 ^ (z >> (level + 4)) * 0x85ebca6b ^ level * 0xc2b2ae35;
        return (h ^ (h >>> 16)) & (previewGrids.length() - 1);
    }

    private static void sampleCentres(CompiledOverworld c, int gx0, int gz0, int v, int eff, BatchScratch s) {
        if (c.skipShift(eff)) {
            c.eval2DGrid(gx0, gz0, v, 18, 18, eff, s.cont, s.ero, s.rid);
            c.evalTempVegGrid(gx0 + v, gz0 + v, v, 16, 16, eff, s.temp, s.veg);
        } else {
            int p = 0;
            for (int j = 0; j < 18; j++) {
                int wz = gz0 + j * v;
                for (int i = 0; i < 18; i++, p++) { s.ix[p] = gx0 + i * v; s.iz[p] = wz; }
            }
            c.eval2DPoints(s.ix, s.iz, 324, eff, s.sx, s.sz, s.qx, s.qz, s.cont, s.ero, s.rid);
            int ip = 0;
            for (int cz = 0; cz < 16; cz++) {
                int row = (cz + 1) * 18 + 1;
                for (int cx = 0; cx < 16; cx++, ip++) {
                    int g = row + cx;
                    s.qx[ip] = s.ix[g] * c.tempScale + s.sx[g];
                    s.qz[ip] = s.iz[g] * c.tempScale + s.sz[g];
                }
            }
            c.temp.samplePointsXZ(s.qx, s.qz, 256, c.tempOcts[eff], s.temp);
            if (c.vegScale != c.tempScale) {
                ip = 0;
                for (int cz = 0; cz < 16; cz++) {
                    int row = (cz + 1) * 18 + 1;
                    for (int cx = 0; cx < 16; cx++, ip++) {
                        int g = row + cx;
                        s.qx[ip] = s.ix[g] * c.vegScale + s.sx[g];
                        s.qz[ip] = s.iz[g] * c.vegScale + s.sz[g];
                    }
                }
            }
            c.veg.samplePointsXZ(s.qx, s.qz, 256, c.vegOcts[eff], s.veg);
        }
    }

    /**
     * Batch smooth 18x18 heights + 16x16 biomes for preview columns (and smooth 3D columns).
     * Evaluates each 2D noise octave-major so Perlin tables stay L1-resident; returns false if compiled path is off.
     */
    boolean fillSmoothGrid(int level, int x0, int z0, int v, int half, int sea, int seaFloor,
                           int[] ground, int[] water, Holder<Biome>[] interiorBiomes, @Nullable int[] centres) {
        CompiledOverworld c = this.compiled;
        if (c == null) return false;
        int eff = BAND_LIMIT && level >= 3 ? Math.min(level, 8) : 0;
        int tag = eff == 0 ? 0 : eff - 2;
        BatchScratch s = BATCH_SCRATCH.get();
        int gx0 = x0 - v + half, gz0 = z0 - v + half;
        sampleCentres(c, gx0, gz0, v, eff, s);
        boolean save = centres == null && level >= Math.max(5, OverworldGenerator.SMOOTH_LEVEL);
        int[] rawGrid = save ? new int[324] : null;
        Holder<Biome>[] wetBiomes = save ? interiorBiomes.clone() : null;
        int seaY = QuartPos.toBlock(QuartPos.fromBlock(sea));
        for (int j = 0; j < 18; j++) {
            int wz = gz0 + j * v;
            boolean inZ = j >= 1 && j <= 16;
            int row = j * 18;
            for (int i = 0; i < 18; i++) {
                int g = row + i, wx = gx0 + i * v;
                double cont = s.cont[g], ero = s.ero[g], rid = s.rid[g];
                float fc = (float) cont, fe = (float) ero, fw = (float) rid, fpv = CompiledOverworld.peaksAndValleys(rid);
                double off = c.offset(fc, fe, fw, fpv);
                double fac = c.factor(fc, fe, fw, fpv);
                double jag = c.jaggedTerm(wx, wz, fc, fe, fw, fpv, eff);
                int raw = analyticSmoothHeight(off, fac, jag);
                if (save) rawGrid[g] = raw;
                storeHeight(smoothHeights, tag, wx, wz, raw);
                if (raw < sea) {
                    ground[g] = Math.max(raw, seaFloor);
                    water[g] = sea;
                } else {
                    ground[g] = raw;
                    water[g] = SurfaceGenerator.DRY;
                }
                if (inZ && i >= 1 && i <= 16) {
                    int cell = (j - 1) * 16 + (i - 1);
                    if (centres != null) centres[cell] = raw;
                    int by = QuartPos.toBlock(QuartPos.fromBlock(Math.max(raw, sea)));
                    interiorBiomes[cell] = lookupBiomeDirect(s.temp[cell], s.veg[cell], cont, ero, rid, off, by);
                    if (save) wetBiomes[cell] = by == seaY ? interiorBiomes[cell]
                            : lookupBiomeDirect(s.temp[cell], s.veg[cell], cont, ero, rid, off, seaY);
                }
            }
        }
        if (save) previewGrids.set(previewIndex(level, x0, z0),
                new PreviewGrid(level, x0, z0, sea, rawGrid, interiorBiomes.clone(), wetBiomes));
        return true;
    }

    /**
     * Batch multisampled 18x18 + checkerboard 19x19 heights and 16x16 biomes for L5–L8.
     * Reuses cached checkerboard corners and evaluates all missed corners + 18x18 centers octave-major.
     */
    boolean fillMultisampleGrid(int level, int x0, int z0, int v, int half, int sea, int seaFloor,
                                int[] ground, int[] water, int[] centres, int[] diagSlope, Holder<Biome>[] interiorBiomes) {
        CompiledOverworld c = this.compiled;
        if (c == null) return false;
        int eff = BAND_LIMIT && level >= 3 ? Math.min(level, 8) : 0;
        int tag = eff == 0 ? 0 : eff - 2;
        BatchScratch s = BATCH_SCRATCH.get();
        int parity = ((x0 >> level) + (z0 >> level)) & 1;
        int[] corner = s.cornerH;
        int miss = 0;
        for (int cj = 0; cj < 19; cj++) {
            int cz = z0 + (cj - 1) * v;
            int startCi = (cj & 1) == parity ? 0 : 1;
            int row = cj * 19;
            for (int ci = startCi; ci < 19; ci += 2) {
                int cx = x0 + (ci - 1) * v;
                int cached = lookupHeight(smoothHeights, tag, cx, cz);
                if (cached != Integer.MIN_VALUE) {
                    corner[row + ci] = cached;
                } else {
                    s.ix[miss] = cx;
                    s.iz[miss] = cz;
                    s.idx[miss] = row + ci;
                    miss++;
                }
            }
        }
        if (miss > 0) {
            c.eval2DPoints(s.ix, s.iz, miss, eff, s.sx, s.sz, s.qx, s.qz, s.cont, s.ero, s.rid);
            for (int m = 0; m < miss; m++) {
                int cx = s.ix[m], cz = s.iz[m];
                double cont = s.cont[m], ero = s.ero[m], rid = s.rid[m];
                float fc = (float) cont, fe = (float) ero, fw = (float) rid, fpv = CompiledOverworld.peaksAndValleys(rid);
                double off = c.offset(fc, fe, fw, fpv);
                double fac = c.factor(fc, fe, fw, fpv);
                double jag = c.jaggedTerm(cx, cz, fc, fe, fw, fpv, eff);
                int h = analyticSmoothHeight(off, fac, jag);
                corner[s.idx[m]] = h;
                storeHeight(smoothHeights, tag, cx, cz, h);
            }
        }

        int gx0 = x0 - v + half, gz0 = z0 - v + half;
        int slot = previewIndex(level, x0, z0);
        PreviewGrid grid = previewGrids.get(slot);
        if (grid != null && grid.level == level && grid.x == x0 && grid.z == z0 && grid.sea == sea) {
            previewGrids.compareAndSet(slot, grid, null);
        } else {
            grid = null;
            sampleCentres(c, gx0, gz0, v, eff, s);
        }

        for (int j = 0; j < 18; j++) {
            int wz = gz0 + j * v;
            boolean inZ = j >= 1 && j <= 16;
            int row = j * 18, cRow0 = j * 19, cRow1 = (j + 1) * 19;
            for (int i = 0; i < 18; i++) {
                int g = row + i, wx = gx0 + i * v;
                int a, b;
                if (((parity + i + j) & 1) == 0) {
                    a = corner[cRow0 + i];
                    b = corner[cRow1 + i + 1];
                } else {
                    a = corner[cRow1 + i];
                    b = corner[cRow0 + i + 1];
                }
                int centre;
                double off = 0;
                if (grid != null) {
                    centre = grid.raw[g];
                } else {
                    float fc = (float) s.cont[g], fe = (float) s.ero[g], fw = (float) s.rid[g];
                    float fpv = CompiledOverworld.peaksAndValleys(s.rid[g]);
                    off = c.offset(fc, fe, fw, fpv);
                    double fac = c.factor(fc, fe, fw, fpv);
                    double jag = c.jaggedTerm(wx, wz, fc, fe, fw, fpv, eff);
                    centre = analyticSmoothHeight(off, fac, jag);
                    storeHeight(smoothHeights, tag, wx, wz, centre);
                }
                int mean = (2 * centre + a + b + 2) >> 2;
                int peak = Math.max(centre, Math.max(a, b));
                int y = mean + (peak - mean) / 4;
                boolean wet = (centre < sea ? 1 : 0) + (a < sea ? 1 : 0) + (b < sea ? 1 : 0) >= 2;
                if (wet) {
                    ground[g] = Math.max(Math.min(sea - 1, y), seaFloor);
                    water[g] = sea;
                } else {
                    ground[g] = Math.max(sea, y);
                    water[g] = SurfaceGenerator.DRY;
                }
                if (inZ && i >= 1 && i <= 16) {
                    int cell = (j - 1) * 16 + (i - 1);
                    centres[cell] = centre;
                    diagSlope[cell] = (Math.abs(a - centre) + Math.abs(b - centre)) / half;
                    if (grid != null) interiorBiomes[cell] = wet ? grid.wet[cell] : grid.dry[cell];
                    else {
                        int by = QuartPos.toBlock(QuartPos.fromBlock(wet ? sea : Math.max(centre, sea)));
                        interiorBiomes[cell] = lookupBiomeDirect(s.temp[cell], s.veg[cell], s.cont[g], s.ero[g], s.rid[g], off, by);
                    }
                }
            }
        }
        return true;
    }

    /**
     * Batch 3D band-limited 18x18 heights + 16x16 biomes for L2 (when band-limited), L3 and L4.
     * At L2, evaluates {@code (temp, veg)} on a 5x5 coarse grid (every 4 voxels = 16 blocks) and bilinearly interpolates.
     */
    boolean fillFar3DGrid(int level, int x0, int z0, int v, int half, int sea, int seaFloor,
                          int[] ground, int[] water, int[] centres, Holder<Biome>[] interiorBiomes) {
        CompiledOverworld c = this.compiled;
        if (c == null) return false;
        int eff = BAND_LIMIT ? Math.max(0, Math.min(level, 4)) : 0;
        int tag = eff == 4 ? 2 : eff == 2 ? 3 : 1;
        BatchScratch s = BATCH_SCRATCH.get();
        int gx0 = x0 - v + half, gz0 = z0 - v + half;
        boolean coarseTempVeg = BAND_LIMIT && level == 2;
        if (c.skipShift(eff)) {
            c.eval2DGrid(gx0, gz0, v, 18, 18, eff, s.cont, s.ero, s.rid);
            c.evalTempVegGrid(x0 + half, z0 + half, v, 16, 16, eff, s.temp, s.veg);
        } else {
            int p = 0;
            for (int j = 0; j < 18; j++) {
                int wz = gz0 + j * v;
                for (int i = 0; i < 18; i++, p++) { s.ix[p] = gx0 + i * v; s.iz[p] = wz; }
            }
            c.eval2DPoints(s.ix, s.iz, 324, eff, s.sx, s.sz, s.qx, s.qz, s.cont, s.ero, s.rid);
            if (coarseTempVeg) {
                // 5x5 coarse grid on existing 18x18 points {1, 5, 9, 13, 17} (every 4 voxels = 16 blocks).
                int k = 0;
                for (int gj = 0; gj < 5; gj++) {
                    int row = (1 + (gj << 2)) * 18;
                    for (int gi = 0; gi < 5; gi++, k++) {
                        int g = row + 1 + (gi << 2);
                        s.qx[k] = s.ix[g] * c.tempScale + s.sx[g];
                        s.qz[k] = s.iz[g] * c.tempScale + s.sz[g];
                    }
                }
                c.temp.samplePointsXZ(s.qx, s.qz, 25, c.tempOcts[eff], s.temp);
                if (c.vegScale != c.tempScale) {
                    k = 0;
                    for (int gj = 0; gj < 5; gj++) {
                        int row = (1 + (gj << 2)) * 18;
                        for (int gi = 0; gi < 5; gi++, k++) {
                            int g = row + 1 + (gi << 2);
                            s.qx[k] = s.ix[g] * c.vegScale + s.sx[g];
                            s.qz[k] = s.iz[g] * c.vegScale + s.sz[g];
                        }
                    }
                }
                c.veg.samplePointsXZ(s.qx, s.qz, 25, c.vegOcts[eff], s.veg);
            } else {
                int ip = 0;
                for (int cz = 0; cz < 16; cz++) {
                    int row = (cz + 1) * 18 + 1;
                    for (int cx = 0; cx < 16; cx++, ip++) {
                        int g = row + cx;
                        s.qx[ip] = s.ix[g] * c.tempScale + s.sx[g];
                        s.qz[ip] = s.iz[g] * c.tempScale + s.sz[g];
                    }
                }
                c.temp.samplePointsXZ(s.qx, s.qz, 256, c.tempOcts[eff], s.temp);
                if (c.vegScale != c.tempScale) {
                    ip = 0;
                    for (int cz = 0; cz < 16; cz++) {
                        int row = (cz + 1) * 18 + 1;
                        for (int cx = 0; cx < 16; cx++, ip++) {
                            int g = row + cx;
                            s.qx[ip] = s.ix[g] * c.vegScale + s.sx[g];
                            s.qz[ip] = s.iz[g] * c.vegScale + s.sz[g];
                        }
                    }
                }
                c.veg.samplePointsXZ(s.qx, s.qz, 256, c.vegOcts[eff], s.veg);
            }
        }

        for (int j = 0; j < 18; j++) {
            int wz = gz0 + j * v;
            boolean inZ = j >= 1 && j <= 16;
            int row = j * 18;
            for (int i = 0; i < 18; i++) {
                int g = row + i, wx = gx0 + i * v;
                double cont = s.cont[g], ero = s.ero[g], rid = s.rid[g];
                float fc = (float) cont, fe = (float) ero, fw = (float) rid, fpv = CompiledOverworld.peaksAndValleys(rid);
                double off = c.offset(fc, fe, fw, fpv);
                int raw = lookupHeight(farHeights, tag, wx, wz);
                if (raw == Integer.MIN_VALUE) {
                    double fac = c.factor(fc, fe, fw, fpv);
                    double jag = c.jaggedTerm(wx, wz, fc, fe, fw, fpv, eff);
                    raw = farHeight3DCompiled(c, wx, wz, level, off, fac, jag);
                    storeHeight(farHeights, tag, wx, wz, raw);
                }
                if (raw < sea) {
                    ground[g] = Math.max(raw, seaFloor);
                    water[g] = sea;
                } else {
                    ground[g] = raw;
                    water[g] = SurfaceGenerator.DRY;
                }
                if (inZ && i >= 1 && i <= 16) {
                    int cx = i - 1, cz = j - 1, cell = cz * 16 + cx;
                    centres[cell] = raw;
                    double tVal, vVal;
                    if (coarseTempVeg) {
                        int gi = cx >> 2, gj = cz >> 2;
                        double fx = (cx & 3) * 0.25, fz = (cz & 3) * 0.25;
                        int r0 = gj * 5 + gi, r1 = r0 + 5;
                        tVal = Mth.lerp2(fx, fz, s.temp[r0], s.temp[r0 + 1], s.temp[r1], s.temp[r1 + 1]);
                        vVal = Mth.lerp2(fx, fz, s.veg[r0], s.veg[r0 + 1], s.veg[r1], s.veg[r1 + 1]);
                    } else {
                        tVal = s.temp[cell];
                        vVal = s.veg[cell];
                    }
                    int by = QuartPos.toBlock(QuartPos.fromBlock(Math.max(raw, sea)));
                    interiorBiomes[cell] = lookupBiomeDirect(tVal, vVal, cont, ero, rid, off, by);
                }
            }
        }
        return true;
    }

    /** Evaluates and caches {@code (temp, veg)} on {@code corner}, writing into {@code outT[idx], outV[idx]}. */
    boolean cornerClimate(CornerSlot corner, double[] outT, double[] outV, int idx) {
        CompiledOverworld c = this.compiled;
        if (c == null || !corner.has2D) return false;
        double t, v;
        if (corner.hasClimate) {
            t = corner.tempVal;
            v = corner.vegVal;
        } else {
            t = c.temp(corner.x, corner.z, corner.shiftX, corner.shiftZ);
            v = c.veg(corner.x, corner.z, corner.shiftX, corner.shiftZ);
            corner.tempVal = t;
            corner.vegVal = v;
            corner.hasClimate = true;
        }
        outT[idx] = t;
        outV[idx] = v;
        return true;
    }

    /** Biome at {@code (corner.x, y, corner.z)} using interpolated {@code (temp, veg)} and corner's cached 2D terrain. */
    Holder<Biome> biomeFromCornerClimate(CornerSlot corner, int y, double temp, double veg) {
        if (compiled != null && corner.has2D) {
            return lookupBiomeDirect(temp, veg, corner.cont, corner.erosion, corner.ridges, corner.offset,
                    QuartPos.toBlock(QuartPos.fromBlock(y)));
        }
        return biome(corner.x, y, corner.z);
    }

    /** Biome at {@code (corner.x, y, corner.z)}, reusing the 2D climate already cached on {@code corner}. */
    Holder<Biome> biomeFromCorner(CornerSlot corner, int y) {
        CompiledOverworld c = this.compiled;
        if (c != null && corner.has2D) {
            double t, v;
            if (corner.hasClimate) {
                t = corner.tempVal;
                v = corner.vegVal;
            } else {
                t = c.temp(corner.x, corner.z, corner.shiftX, corner.shiftZ);
                v = c.veg(corner.x, corner.z, corner.shiftX, corner.shiftZ);
                corner.tempVal = t;
                corner.vegVal = v;
                corner.hasClimate = true;
            }
            return lookupBiomeDirect(t, v, corner.cont, corner.erosion, corner.ridges, corner.offset,
                    QuartPos.toBlock(QuartPos.fromBlock(y)));
        }
        return biome(corner.x, y, corner.z);
    }

    // Biomes --------------------------------------------------------------------------------------

    /** Level-aware far biome: exact for L0–L3 (or band-limit off), band-limited 2D climate for L4–L8. */
    Holder<Biome> farBiome(int x, int y, int z, int level) {
        CompiledOverworld c = this.compiled;
        if (!BAND_LIMIT || level < 3 || c == null) return biome(x, y, z);
        int eff = Math.min(level, 8);
        int bx = QuartPos.toBlock(QuartPos.fromBlock(x));
        int by = QuartPos.toBlock(QuartPos.fromBlock(y));
        int bz = QuartPos.toBlock(QuartPos.fromBlock(z));
        boolean skipShift = c.skipShift(eff);
        double sx = skipShift ? 0.0 : c.shiftX(bx, bz);
        double sz = skipShift ? 0.0 : c.shiftZ(bx, bz);
        double cont = c.cont(bx, bz, sx, sz, eff);
        double ero = c.erosion(bx, bz, sx, sz, eff);
        double rid = c.ridges(bx, bz, sx, sz, eff);
        double off = c.offset((float) cont, (float) ero, (float) rid, CompiledOverworld.peaksAndValleys(rid));
        double t = c.temp(bx, bz, sx, sz, eff);
        double v = c.veg(bx, bz, sx, sz, eff);
        return lookupBiomeDirect(t, v, cont, ero, rid, off, by);
    }

    /**
     * Vanilla's biome at a block, by its 4-block quart as vanilla's biome source gives it. Near the
     * surface a cave biome (vanilla can put lush caves under a shallow seabed) gives way to the one
     * above it.
     */
    Holder<Biome> biome(int x, int y, int z) {
        int qx = QuartPos.fromBlock(x), qy = QuartPos.fromBlock(y), qz = QuartPos.fromBlock(z);
        long key = SectionPos.asLong(qx, qy, qz);
        int slot = (int) HashCommon.mix(key) & BIOME_MASK;
        BiomeSlot cached = biomeCache.getAcquire(slot);
        if (cached != null && cached.key == key) return cached.biome;

        CompiledOverworld c = this.compiled;
        Holder<Biome> resolved;
        if (c != null) {
            int bx = QuartPos.toBlock(qx), bz = QuartPos.toBlock(qz);
            // Reuse 2D climate if this quart corner is already hot in the corner cache.
            int cSlot = (int) HashCommon.mix(((long) bx << 32) | (bz & 0xFFFFFFFFL)) & CORNER_MASK;
            CornerSlot cs = corners.getAcquire(cSlot);
            double t, v, cont, ero, rid, off;
            if (cs != null && cs.x == bx && cs.z == bz && cs.has2D) {
                cont = cs.cont; ero = cs.erosion; rid = cs.ridges; off = cs.offset;
                if (cs.hasClimate) {
                    t = cs.tempVal; v = cs.vegVal;
                } else {
                    t = c.temp(bx, bz, cs.shiftX, cs.shiftZ);
                    v = c.veg(bx, bz, cs.shiftX, cs.shiftZ);
                    cs.tempVal = t; cs.vegVal = v; cs.hasClimate = true;
                }
            } else {
                double sx = c.shiftX(bx, bz), sz = c.shiftZ(bx, bz);
                cont = c.cont(bx, bz, sx, sz); ero = c.erosion(bx, bz, sx, sz); rid = c.ridges(bx, bz, sx, sz);
                off = c.offset((float) cont, (float) ero, (float) rid, CompiledOverworld.peaksAndValleys(rid));
                t = c.temp(bx, bz, sx, sz);
                v = c.veg(bx, bz, sx, sz);
            }
            resolved = lookupBiomeDirect(t, v, cont, ero, rid, off, QuartPos.toBlock(qy));
        } else {
            Holder<Biome> raw = biomes.getNoiseBiome(qx, qy, qz, climate);
            for (int up = 1; up <= 8 && isCaveRaw(raw); up++) raw = biomes.getNoiseBiome(qx, qy + up * 2, qz, climate);
            resolved = resolveBiome(raw);
        }
        biomeCache.setRelease(slot, new BiomeSlot(key, resolved));
        return resolved;
    }

    /** Direct 5D biome lookup from evaluated climate channels using {@link CompiledBiomes}, falling back to RTree. */
    private Holder<Biome> lookupBiomeDirect(double temp, double veg, double cont, double ero, double rid, double off, int by) {
        long tq = Climate.quantizeCoord((float) temp);
        long hq = Climate.quantizeCoord((float) veg);
        long cq = Climate.quantizeCoord((float) cont);
        long eq = Climate.quantizeCoord((float) ero);
        long wq = Climate.quantizeCoord((float) rid);
        long dq = Climate.quantizeCoord((float) (Mth.clampedMap((double) by, -64.0, 320.0, 1.5, -1.5) + off));
        CompiledBiomes cb = this.compiledBiomes;
        if (cb != null) {
            Holder<Biome> hit = cb.lookup(tq, hq, cq, eq, dq, wq, by, off);
            if (hit != null) return hit;
        }
        return lookupBiomeRTree(tq, hq, cq, eq, dq, wq, by, off);
    }

    Holder<Biome> lookupBiomeRTree(long tq, long hq, long cq, long eq, long dq, long wq, int by, double off) {
        Holder<Biome> raw = biomes.getNoiseBiome(new Climate.TargetPoint(tq, hq, cq, eq, dq, wq));
        for (int up = 1; up <= 8 && isCaveRaw(raw); up++) {
            long raisedDepth = Climate.quantizeCoord((float) (Mth.clampedMap((double) (by + up * 8), -64.0, 320.0, 1.5, -1.5) + off));
            raw = biomes.getNoiseBiome(new Climate.TargetPoint(tq, hq, cq, eq, raisedDepth, wq));
        }
        return resolveBiome(raw);
    }

    boolean isCaveRaw(Holder<Biome> b) {
        return b == rawLush || b == rawDripstone || b == rawDeepDark;
    }

    Holder<Biome> resolveBiome(Holder<Biome> source) {
        Holder<Biome> mapped = resolvedHolders.get(source);
        if (mapped != null) return mapped;
        return source.unwrapKey().flatMap(biomeRegistry::getHolder)
                .<Holder<Biome>>map(h -> h)
                .orElseGet(() -> biomeRegistry.wrapAsHolder(source.value()));
    }

    // Air-bound inspection & test hooks -----------------------------------------------------------

    /** Whether height reads skip proven air (see {@link #airFrom}); false where the terrain is not ground plus noise. */
    boolean airBound() { return ground != null; }
    /** Whether the closer bound from the noise's largest octaves is in use too. */
    boolean octaveBound() { return octaves != null; }
    /** For tests: the 3D noise at a block and the closer bound on it there. */
    double[] noiseAndBound(int x, int y, int z) {
        return new double[] {noise.compute(new DensityFunction.SinglePointContext(x, y, z)), octaves.most(x, y, z)};
    }

    /**
     * A terrain that is its ground (a function with none of vanilla's 3D noise in it) plus that noise, and the
     * most the noise can be. Vanilla's {@code sloped_cheese} is {@code add(ground, base_3d_noise)}; anything
     * else gives null and every cell is read.
     */
    private record Sum(DensityFunction ground, double noiseMost, double octaveMost, double xzMultiplier, double yMultiplier,
                       double xzFactor, double yFactor, double smear) {
        @Nullable static Sum of(DensityFunction terrain) {
            try {
                DensityFunction root = held(terrain);
                Class<?> type = root.getClass();
                if (!type.isRecord()) return null;
                List<DensityFunction> arguments = new ArrayList<>();
                boolean add = false;
                for (RecordComponent part : type.getRecordComponents()) {
                    Method read = part.getAccessor();
                    read.setAccessible(true);
                    if (DensityFunction.class.isAssignableFrom(part.getType())) arguments.add((DensityFunction) read.invoke(root));
                    else if (part.getType().isEnum()) add = "ADD".equals(((Enum<?>) read.invoke(root)).name());
                }
                if (!add || arguments.size() != 2) return null;
                DensityFunction first = held(arguments.get(0)), second = held(arguments.get(1));
                if (first instanceof BlendedNoise == second instanceof BlendedNoise) return null;
                BlendedNoise noise = (BlendedNoise) (first instanceof BlendedNoise ? first : second);
                DensityFunction ground = first instanceof BlendedNoise ? second : first;
                int[] noises = new int[1];
                ground.mapAll(f -> { if (f instanceof BlendedNoise) noises[0]++; return f; });
                if (noises[0] != 0) return null;
                JsonObject json = BlendedNoise.CODEC.codec().codec().encodeStart(JsonOps.INSTANCE, noise)
                        .result().orElseThrow().getAsJsonObject();
                double xzMultiplier = 684.412 * json.get("xz_scale").getAsDouble();
                double yMultiplier = 684.412 * json.get("y_scale").getAsDouble();
                double xzFactor = json.get("xz_factor").getAsDouble();
                double yFactor = json.get("y_factor").getAsDouble();
                double smear = yMultiplier * json.get("smear_scale_multiplier").getAsDouble();
                if (!(smear > 0 && smear < 1e6 && xzFactor > 0 && yFactor > 0)) return null;
                return new Sum(ground, noiseMost(smear), octaveMost(smear), xzMultiplier, yMultiplier, xzFactor, yFactor, smear);
            } catch (ReflectiveOperationException | RuntimeException failure) {
                return null;
            }
        }

        private static DensityFunction held(DensityFunction function) throws ReflectiveOperationException {
            while (true) {
                if (function instanceof DensityFunctions.HolderHolder h) {
                    function = h.function().value();
                } else if (function.getClass().isRecord()) {
                    RecordComponent[] parts = function.getClass().getRecordComponents();
                    if (parts.length != 1 || !Holder.class.isAssignableFrom(parts[0].getType())) break;
                    Method read = parts[0].getAccessor();
                    read.setAccessible(true);
                    function = (DensityFunction) ((Holder<?>) read.invoke(function)).value();
                } else {
                    break;
                }
            }
            return function;
        }

        static double noiseMost(double yScale) {
            return octaveMost(yScale) * 65535 / 512 / 128 * (1 + 1e-9) + 1e-9;
        }

        static double octaveMost(double yScale) { return 2 + 1.01e-7 * yScale; }
    }

    /**
     * The 3D noise's two limit noises, for a closer bound than {@link Sum#noiseMost}: the {@link #READ} largest
     * octaves of each are read as {@link BlendedNoise#compute} reads them, and the smaller ones take the most they can be.
     */
    private record Octaves(ImprovedNoise[][] limits, double rest, double xzMultiplier, double yMultiplier, double smear) {
        static final int READ = 4, ALL = 16;

        @Nullable static Octaves of(BlendedNoise noise, Sum sum) {
            try {
                List<ImprovedNoise[]> limits = new ArrayList<>();
                for (Field field : BlendedNoise.class.getDeclaredFields()) {
                    if (field.getType() != PerlinNoise.class || Modifier.isStatic(field.getModifiers())) continue;
                    field.setAccessible(true);
                    PerlinNoise perlin = (PerlinNoise) field.get(noise);
                    ImprovedNoise[] read = new ImprovedNoise[READ];
                    try {
                        for (int i = 0; i < READ; i++) read[i] = perlin.getOctaveNoise(ALL - 1 - i);
                        try { perlin.getOctaveNoise(ALL); continue; } catch (ArrayIndexOutOfBoundsException sixteen) { limits.add(read); }
                    } catch (ArrayIndexOutOfBoundsException fewer) { /* main noise */ }
                }
                if (limits.size() != 2) return null;
                double rest = sum.octaveMost * ((1 << (ALL - READ)) - 1);
                return new Octaves(limits.toArray(ImprovedNoise[][]::new), rest, sum.xzMultiplier, sum.yMultiplier, sum.smear);
            } catch (ReflectiveOperationException | RuntimeException failure) {
                return null;
            }
        }

        double most(int x, int y, int z) {
            double d0 = x * xzMultiplier, d1 = y * yMultiplier, d2 = z * xzMultiplier, highest = Double.NEGATIVE_INFINITY;
            for (ImprovedNoise[] limit : limits) {
                double sum = 0;
                for (int i = 0; i < READ; i++) {
                    if (limit[i] == null) continue;
                    double d11 = 1.0 / (1 << (ALL - 1 - i));
                    sum += limit[i].noise(PerlinNoise.wrap(d0 * d11), PerlinNoise.wrap(d1 * d11),
                            PerlinNoise.wrap(d2 * d11), smear * d11, d1 * d11) / d11;
                }
                highest = Math.max(highest, sum);
            }
            double bound = (highest + rest) / 512 / 128;
            return bound + Math.abs(bound) * 1e-9 + 1e-9;
        }

        boolean air(double base, int x, int y, int z) {
            double d0 = x * xzMultiplier, d1 = y * yMultiplier, d2 = z * xzMultiplier, first = 0, second = 0;
            double each = rest / ((1 << (ALL - READ)) - 1);
            for (int i = 0; i < READ; i++) {
                double d11 = 1.0 / (1 << (ALL - 1 - i));
                double wx = PerlinNoise.wrap(d0 * d11), wy = PerlinNoise.wrap(d1 * d11), wz = PerlinNoise.wrap(d2 * d11);
                if (limits[0][i] != null) first += limits[0][i].noise(wx, wy, wz, smear * d11, d1 * d11) / d11;
                if (limits[1][i] != null) second += limits[1][i].noise(wx, wy, wz, smear * d11, d1 * d11) / d11;
                double left = each * ((1 << (ALL - 1 - i)) - 1), highest = Math.max(first, second);
                double bound = (highest + left) / 512 / 128;
                if (slide(base + bound + Math.abs(bound) * 1e-9 + 1e-9, y) <= 0) return true;
                if (i == READ - 1) return false;
                double least = (highest - (left - rest) + rest) / 512 / 128;
                if (slide(base + least - Math.abs(least) * 1e-9 - 1e-9, y) > 0) return false;
            }
            return false;
        }
    }

    // Compiled primitive Overworld evaluator ------------------------------------------------------

    /**
     * Inline Perlin octave matching {@link ImprovedNoise} bit-for-bit, with pre-baked branchless gradient tables
     * (zero 16-way switches), precomputed {@code y=0} permutation tables, and octave-major batch evaluators.
     */
    private static final class FastOctave {
        private static final Field PERM_FIELD = findField(ImprovedNoise.class, byte[].class);
        private static final double[] GX = { 1, -1,  1, -1,  1, -1,  1, -1,  0,  0,  0,  0,  1,  0, -1,  0 };
        private static final double[] GY = { 1,  1, -1, -1,  0,  0,  0,  0,  1, -1,  1, -1,  1, -1,  1, -1 };
        private static final double[] GZ = { 0,  0,  0,  0,  1,  1, -1, -1,  1,  1, -1, -1,  0,  1,  0, -1 };

        @Nullable final int[] perm;
        final double[] px, pz;
        @Nullable final double[] py, py0, py1, pz0, pz1;
        @Nullable final int[] k0Table, l0Table;
        final double xo, yo, zo;
        final int pY0, pY1, pZ0, pZ1;
        final double dy0, dy1, sy0, dz0, dz1, sz0;

        private FastOctave(ImprovedNoise noise, byte[] rawP, boolean for2D, boolean forXY) {
            this.xo = noise.xo;
            this.yo = noise.yo;
            this.zo = noise.zo;
            int[] p = new int[512];
            for (int i = 0; i < 256; i++) {
                int v = rawP[i] & 0xFF;
                p[i] = v;
                p[i + 256] = v;
            }
            this.perm = (!for2D || forXY) ? p : null;

            int j = Mth.floor(yo);
            this.pY0 = j & 255;
            this.pY1 = (j + 1) & 255;
            this.dy0 = yo - j;
            this.dy1 = dy0 - 1.0;
            this.sy0 = dy0 * dy0 * dy0 * (dy0 * (dy0 * 6.0 - 15.0) + 10.0);

            int k = Mth.floor(zo);
            this.pZ0 = k & 255;
            this.pZ1 = (k + 1) & 255;
            this.dz0 = zo - k;
            this.dz1 = dz0 - 1.0;
            this.sz0 = dz0 * dz0 * dz0 * (dz0 * (dz0 * 6.0 - 15.0) + 10.0);

            this.px = new double[512];
            this.pz = new double[512];
            this.py = (!for2D || forXY) ? new double[512] : null;
            this.py0 = for2D ? new double[512] : null;
            this.py1 = for2D ? new double[512] : null;
            this.pz0 = forXY ? new double[512] : null;
            this.pz1 = forXY ? new double[512] : null;
            for (int i = 0; i < 512; i++) {
                int g = p[i] & 15;
                px[i] = GX[g];
                pz[i] = GZ[g];
                if (py != null) py[i] = GY[g];
                if (py0 != null) {
                    py0[i] = GY[g] * dy0;
                    py1[i] = GY[g] * dy1;
                }
                if (pz0 != null) {
                    pz0[i] = GZ[g] * dz0;
                    pz1[i] = GZ[g] * dz1;
                }
            }
            if (for2D) {
                int[] k0T = new int[257], l0T = new int[257];
                for (int ix = 0; ix < 256; ix++) {
                    int pi = p[ix];
                    k0T[ix] = p[pi + pY0];
                    l0T[ix] = p[pi + pY1];
                }
                k0T[256] = k0T[0];
                l0T[256] = l0T[0];
                this.k0Table = k0T;
                this.l0Table = l0T;
            } else {
                this.k0Table = null;
                this.l0Table = null;
            }
        }

        @Nullable static FastOctave of(@Nullable ImprovedNoise noise, boolean for2D, boolean forXY) throws ReflectiveOperationException {
            if (noise == null || PERM_FIELD == null) return null;
            return new FastOctave(noise, (byte[]) PERM_FIELD.get(noise), for2D, forXY);
        }

        @Nullable private static Field findField(Class<?> owner, Class<?> type) {
            for (Field f : owner.getDeclaredFields()) {
                if (f.getType() == type && !Modifier.isStatic(f.getModifiers())) {
                    try {
                        f.setAccessible(true);
                        return f;
                    } catch (RuntimeException inaccessible) {
                        LOGGER.warn("FastOctave could not access {}.{}", owner.getSimpleName(), f.getName(), inaccessible);
                        return null;
                    }
                }
            }
            return null;
        }

        static double wrap(double v) {
            return (v > -16777216.0 && v < 16777216.0) ? v : PerlinNoise.wrap(v);
        }

        /** Exact bit-for-bit match to {@code ImprovedNoise.noise(x, 0.0, z, 0.0, 0.0)} with zero branches. */
        double noiseXZ(double x, double z) {
            double d0 = x + xo;
            double d2 = z + zo;
            int i = (int) d0; if (d0 < i) i--;
            int k = (int) d2; if (d2 < k) k--;
            double dx = d0 - i, dz = d2 - k;
            int ix = i & 255, kz = k & 255;
            int[] k0T = this.k0Table, l0T = this.l0Table;
            int h0 = k0T[ix] + kz, h1 = k0T[ix + 1] + kz;
            int h2 = l0T[ix] + kz, h3 = l0T[ix + 1] + kz;
            double dx1 = dx - 1.0, dz1 = dz - 1.0;
            double[] px = this.px, pz = this.pz, py0 = this.py0, py1 = this.py1;
            double c0 = px[h0] * dx + py0[h0] + pz[h0] * dz;
            double c1 = px[h1] * dx1 + py0[h1] + pz[h1] * dz;
            double c2 = px[h2] * dx + py1[h2] + pz[h2] * dz;
            double c3 = px[h3] * dx1 + py1[h3] + pz[h3] * dz;
            double c4 = px[h0 + 1] * dx + py0[h0 + 1] + pz[h0 + 1] * dz1;
            double c5 = px[h1 + 1] * dx1 + py0[h1 + 1] + pz[h1 + 1] * dz1;
            double c6 = px[h2 + 1] * dx + py1[h2 + 1] + pz[h2 + 1] * dz1;
            double c7 = px[h3 + 1] * dx1 + py1[h3 + 1] + pz[h3 + 1] * dz1;
            double sx = dx * dx * dx * (dx * (dx * 6.0 - 15.0) + 10.0);
            double sz = dz * dz * dz * (dz * (dz * 6.0 - 15.0) + 10.0);
            double lx0 = c0 + sx * (c1 - c0);
            double lx1 = c2 + sx * (c3 - c2);
            double lx2 = c4 + sx * (c5 - c4);
            double lx3 = c6 + sx * (c7 - c6);
            double ly0 = lx0 + sy0 * (lx1 - lx0);
            double ly1 = lx2 + sy0 * (lx3 - lx2);
            return ly0 + sz * (ly1 - ly0);
        }

        /** Octave-major regular 2D grid evaluation with hoisted Z per row and L1-hot gradient tables. */
        void addGridXZ(int x0, int z0, int step, int nx, int nz, double scale, double freq, double weight, double[] out, boolean init) {
            double[] px = this.px, pz = this.pz, py0 = this.py0, py1 = this.py1;
            int[] k0T = this.k0Table, l0T = this.l0Table;
            double xo = this.xo, zo = this.zo, sy0 = this.sy0;
            double xMin = x0 * scale * freq, xMax = (x0 + (nx - 1) * step) * scale * freq;
            double zMin = z0 * scale * freq, zMax = (z0 + (nz - 1) * step) * scale * freq;
            boolean noWrap = xMin > -16777216.0 && xMax < 16777216.0 && zMin > -16777216.0 && zMax < 16777216.0;
            int idx = 0;
            if (noWrap) {
                for (int j = 0; j < nz; j++) {
                    double d2 = (z0 + j * step) * scale * freq + zo;
                    int k = (int) d2; if (d2 < k) k--;
                    double dz = d2 - k, dz1 = dz - 1.0;
                    int kz = k & 255;
                    double sz = dz * dz * dz * (dz * (dz * 6.0 - 15.0) + 10.0);
                    for (int i = 0; i < nx; i++, idx++) {
                        double d0 = (x0 + i * step) * scale * freq + xo;
                        int ii = (int) d0; if (d0 < ii) ii--;
                        double dx = d0 - ii, dx1 = dx - 1.0;
                        int ix = ii & 255;
                        int h0 = k0T[ix] + kz, h1 = k0T[ix + 1] + kz;
                        int h2 = l0T[ix] + kz, h3 = l0T[ix + 1] + kz;
                        double c0 = px[h0] * dx + py0[h0] + pz[h0] * dz;
                        double c1 = px[h1] * dx1 + py0[h1] + pz[h1] * dz;
                        double c2 = px[h2] * dx + py1[h2] + pz[h2] * dz;
                        double c3 = px[h3] * dx1 + py1[h3] + pz[h3] * dz;
                        double c4 = px[h0 + 1] * dx + py0[h0 + 1] + pz[h0 + 1] * dz1;
                        double c5 = px[h1 + 1] * dx1 + py0[h1 + 1] + pz[h1 + 1] * dz1;
                        double c6 = px[h2 + 1] * dx + py1[h2 + 1] + pz[h2 + 1] * dz1;
                        double c7 = px[h3 + 1] * dx1 + py1[h3 + 1] + pz[h3 + 1] * dz1;
                        double sx = dx * dx * dx * (dx * (dx * 6.0 - 15.0) + 10.0);
                        double lx0 = c0 + sx * (c1 - c0);
                        double lx1 = c2 + sx * (c3 - c2);
                        double lx2 = c4 + sx * (c5 - c4);
                        double lx3 = c6 + sx * (c7 - c6);
                        double ly0 = lx0 + sy0 * (lx1 - lx0);
                        double ly1 = lx2 + sy0 * (lx3 - lx2);
                        double val = (ly0 + sz * (ly1 - ly0)) * weight;
                        out[idx] = init ? val : out[idx] + val;
                    }
                }
            } else {
                for (int j = 0; j < nz; j++) {
                    double rz = wrap((z0 + j * step) * scale * freq);
                    for (int i = 0; i < nx; i++, idx++) {
                        double val = noiseXZ(wrap((x0 + i * step) * scale * freq), rz) * weight;
                        out[idx] = init ? val : out[idx] + val;
                    }
                }
            }
        }

        /** Octave-major scattered 2D XZ evaluation keeping this octave's tables hot in L1 cache. */
        void addPointsXZ(double[] xs, double[] zs, int count, double freq, double weight, double[] out, boolean init) {
            double[] px = this.px, pz = this.pz, py0 = this.py0, py1 = this.py1;
            int[] k0T = this.k0Table, l0T = this.l0Table;
            double xo = this.xo, zo = this.zo, sy0 = this.sy0;
            for (int m = 0; m < count; m++) {
                double rx = xs[m] * freq, rz = zs[m] * freq;
                double d0 = (rx > -16777216.0 && rx < 16777216.0 ? rx : PerlinNoise.wrap(rx)) + xo;
                double d2 = (rz > -16777216.0 && rz < 16777216.0 ? rz : PerlinNoise.wrap(rz)) + zo;
                int ii = (int) d0; if (d0 < ii) ii--;
                int kk = (int) d2; if (d2 < kk) kk--;
                double dx = d0 - ii, dz = d2 - kk;
                int ix = ii & 255, kz = kk & 255;
                int h0 = k0T[ix] + kz, h1 = k0T[ix + 1] + kz;
                int h2 = l0T[ix] + kz, h3 = l0T[ix + 1] + kz;
                double dx1 = dx - 1.0, dz1 = dz - 1.0;
                double c0 = px[h0] * dx + py0[h0] + pz[h0] * dz;
                double c1 = px[h1] * dx1 + py0[h1] + pz[h1] * dz;
                double c2 = px[h2] * dx + py1[h2] + pz[h2] * dz;
                double c3 = px[h3] * dx1 + py1[h3] + pz[h3] * dz;
                double c4 = px[h0 + 1] * dx + py0[h0 + 1] + pz[h0 + 1] * dz1;
                double c5 = px[h1 + 1] * dx1 + py0[h1 + 1] + pz[h1 + 1] * dz1;
                double c6 = px[h2 + 1] * dx + py1[h2 + 1] + pz[h2 + 1] * dz1;
                double c7 = px[h3 + 1] * dx1 + py1[h3 + 1] + pz[h3 + 1] * dz1;
                double sx = dx * dx * dx * (dx * (dx * 6.0 - 15.0) + 10.0);
                double sz = dz * dz * dz * (dz * (dz * 6.0 - 15.0) + 10.0);
                double lx0 = c0 + sx * (c1 - c0);
                double lx1 = c2 + sx * (c3 - c2);
                double lx2 = c4 + sx * (c5 - c4);
                double lx3 = c6 + sx * (c7 - c6);
                double ly0 = lx0 + sy0 * (lx1 - lx0);
                double ly1 = lx2 + sy0 * (lx3 - lx2);
                double val = (ly0 + sz * (ly1 - ly0)) * weight;
                out[m] = init ? val : out[m] + val;
            }
        }

        /** Octave-major scattered 2D XY evaluation (used by ShiftB). */
        void addPointsXY(double[] xs, double[] ys, int count, double freq, double weight, double[] out, boolean init) {
            for (int m = 0; m < count; m++) {
                double val = noiseXY(wrap(xs[m] * freq), wrap(ys[m] * freq)) * weight;
                out[m] = init ? val : out[m] + val;
            }
        }

        /** Exact bit-for-bit match to {@code ImprovedNoise.noise(x, y, 0.0, 0.0, 0.0)} (used by ShiftB). */
        double noiseXY(double x, double y) {
            double d0 = x + xo;
            double d1 = y + yo;
            int i = (int) d0; if (d0 < i) i--;
            int j = (int) d1; if (d1 < j) j--;
            double dx = d0 - i, dy = d1 - j;
            int ix = i & 255, jy = j & 255;
            int[] p = this.perm;
            int pi = p[ix], pj = p[ix + 1];
            int k0 = p[pi + jy], l0 = p[pi + jy + 1];
            int i1 = p[pj + jy], j1 = p[pj + jy + 1];
            double dx1 = dx - 1.0, dy1 = dy - 1.0;
            double[] px = this.px, py = this.py, pz0 = this.pz0, pz1 = this.pz1;
            int h0 = k0 + pZ0, h1 = i1 + pZ0, h2 = l0 + pZ0, h3 = j1 + pZ0;
            int h4 = k0 + pZ1, h5 = i1 + pZ1, h6 = l0 + pZ1, h7 = j1 + pZ1;
            double c0 = px[h0] * dx + py[h0] * dy + pz0[h0];
            double c1 = px[h1] * dx1 + py[h1] * dy + pz0[h1];
            double c2 = px[h2] * dx + py[h2] * dy1 + pz0[h2];
            double c3 = px[h3] * dx1 + py[h3] * dy1 + pz0[h3];
            double c4 = px[h4] * dx + py[h4] * dy + pz1[h4];
            double c5 = px[h5] * dx1 + py[h5] * dy + pz1[h5];
            double c6 = px[h6] * dx + py[h6] * dy1 + pz1[h6];
            double c7 = px[h7] * dx1 + py[h7] * dy1 + pz1[h7];
            double sx = dx * dx * dx * (dx * (dx * 6.0 - 15.0) + 10.0);
            double sy = dy * dy * dy * (dy * (dy * 6.0 - 15.0) + 10.0);
            double lx0 = c0 + sx * (c1 - c0);
            double lx1 = c2 + sx * (c3 - c2);
            double lx2 = c4 + sx * (c5 - c4);
            double lx3 = c6 + sx * (c7 - c6);
            double ly0 = lx0 + sy * (lx1 - lx0);
            double ly1 = lx2 + sy * (lx3 - lx2);
            return ly0 + sz0 * (ly1 - ly0);
        }

        /** Exact bit-for-bit match to {@code ImprovedNoise.noise(x, y, z, yScale, yMax)} with zero branches. */
        double noise3D(double x, double y, double z, double yScale, double yMax) {
            double d0 = x + xo;
            double d1 = y + yo;
            double d2 = z + zo;
            int i = (int) d0; if (d0 < i) i--;
            int j = (int) d1; if (d1 < j) j--;
            int k = (int) d2; if (d2 < k) k--;
            double dx = d0 - i, dy = d1 - j, dz = d2 - k;
            double wy;
            if (yScale != 0.0) {
                double d7 = (yMax >= 0.0 && yMax < dy) ? yMax : dy;
                double q = d7 / yScale + (double) 1.0E-7F;
                int qi = (int) q; if (q < qi) qi--;
                wy = dy - (double) qi * yScale;
            } else {
                wy = dy;
            }
            int ix = i & 255, jy = j & 255, kz = k & 255;
            int[] p = this.perm;
            int pi = p[ix], pj = p[ix + 1];
            int k0 = p[pi + jy], l0 = p[pi + jy + 1];
            int i1 = p[pj + jy], j1 = p[pj + jy + 1];
            double dx1 = dx - 1.0, wy1 = wy - 1.0, dz1 = dz - 1.0;
            int h0 = k0 + kz, h1 = i1 + kz, h2 = l0 + kz, h3 = j1 + kz;
            double[] px = this.px, py = this.py, pz = this.pz;
            double c0 = px[h0] * dx + py[h0] * wy + pz[h0] * dz;
            double c1 = px[h1] * dx1 + py[h1] * wy + pz[h1] * dz;
            double c2 = px[h2] * dx + py[h2] * wy1 + pz[h2] * dz;
            double c3 = px[h3] * dx1 + py[h3] * wy1 + pz[h3] * dz;
            double c4 = px[h0 + 1] * dx + py[h0 + 1] * wy + pz[h0 + 1] * dz1;
            double c5 = px[h1 + 1] * dx1 + py[h1 + 1] * wy + pz[h1 + 1] * dz1;
            double c6 = px[h2 + 1] * dx + py[h2 + 1] * wy1 + pz[h2 + 1] * dz1;
            double c7 = px[h3 + 1] * dx1 + py[h3 + 1] * wy1 + pz[h3 + 1] * dz1;
            double sx = dx * dx * dx * (dx * (dx * 6.0 - 15.0) + 10.0);
            double sy = dy * dy * dy * (dy * (dy * 6.0 - 15.0) + 10.0);
            double sz = dz * dz * dz * (dz * (dz * 6.0 - 15.0) + 10.0);
            double lx0 = c0 + sx * (c1 - c0);
            double lx1 = c2 + sx * (c3 - c2);
            double lx2 = c4 + sx * (c5 - c4);
            double lx3 = c6 + sx * (c7 - c6);
            double ly0 = lx0 + sy * (lx1 - lx0);
            double ly1 = lx2 + sy * (lx3 - lx2);
            return ly0 + sz * (ly1 - ly0);
        }
    }

    /**
     * Flattened non-zero octaves of a {@link NormalNoise} ordered by ascending frequency with {@code INPUT_FACTOR}
     * and {@code valueFactor} pre-baked into {@link #freq} and {@link #weight} for single-loop & band-limited 2D sampling.
     */
    private static final class FastNormalNoise {
        private static final double INPUT_FACTOR = 1.0181268882175227;
        final FastOctave[] octs;
        final double[] freq, baseFreq, weight;

        private FastNormalNoise(FastOctave[] octs, double[] freq, double[] baseFreq, double[] weight) {
            this.octs = octs;
            this.freq = freq;
            this.baseFreq = baseFreq;
            this.weight = weight;
        }

        @Nullable static FastNormalNoise of(NormalNoise noise, boolean needsXY) {
            try {
                List<PerlinNoise> perlins = new ArrayList<>(2);
                for (Field f : NormalNoise.class.getDeclaredFields()) {
                    if (f.getType() == PerlinNoise.class && !Modifier.isStatic(f.getModifiers())) {
                        f.setAccessible(true);
                        perlins.add((PerlinNoise) f.get(noise));
                    }
                }
                if (perlins.size() != 2) return null;
                NormalNoise.NoiseParameters params = noise.parameters();
                int firstOctave = params.firstOctave();
                DoubleList amps = params.amplitudes();
                int n = amps.size();
                int minIdx = Integer.MAX_VALUE, maxIdx = Integer.MIN_VALUE;
                for (int i = 0; i < n; i++) {
                    if (amps.getDouble(i) != 0.0) { minIdx = Math.min(minIdx, i); maxIdx = Math.max(maxIdx, i); }
                }
                if (minIdx > maxIdx) return null;
                double valueFactor = 0.16666666666666666 / (0.1 * (1.0 + 1.0 / (double) (maxIdx - minIdx + 1)));
                PerlinNoise p0 = perlins.get(0), p1 = perlins.get(1);
                double expected = noise.getValue(13.7, 0.0, -29.3);
                double order0 = (p0.getValue(13.7, 0.0, -29.3) + p1.getValue(13.7 * INPUT_FACTOR, 0.0, -29.3 * INPUT_FACTOR)) * valueFactor;
                PerlinNoise first, second;
                if (Math.abs(order0 - expected) < 1e-12) {
                    first = p0; second = p1;
                } else {
                    double order1 = (p1.getValue(13.7, 0.0, -29.3) + p0.getValue(13.7 * INPUT_FACTOR, 0.0, -29.3 * INPUT_FACTOR)) * valueFactor;
                    if (Math.abs(order1 - expected) >= 1e-12) return null;
                    first = p1; second = p0;
                }
                double lowestFreq = Math.pow(2.0, firstOctave);
                double lowestVal = Math.pow(2.0, n - 1) / (Math.pow(2.0, n) - 1.0);
                List<FastOctave> octList = new ArrayList<>();
                List<Double> fList = new ArrayList<>(), bfList = new ArrayList<>(), wList = new ArrayList<>();
                double d1 = lowestFreq, d2 = lowestVal;
                for (int i = 0; i < n; i++) {
                    double amp = amps.getDouble(i);
                    if (amp != 0.0) {
                        FastOctave o1 = FastOctave.of(first.getOctaveNoise(n - 1 - i), true, needsXY);
                        FastOctave o2 = FastOctave.of(second.getOctaveNoise(n - 1 - i), true, needsXY);
                        if (o1 == null || o2 == null) return null;
                        double w = amp * d2 * valueFactor;
                        octList.add(o1); fList.add(d1); bfList.add(d1); wList.add(w);
                        octList.add(o2); fList.add(d1 * INPUT_FACTOR); bfList.add(d1); wList.add(w);
                    }
                    d1 *= 2.0;
                    d2 /= 2.0;
                }
                FastNormalNoise fast = new FastNormalNoise(
                        octList.toArray(FastOctave[]::new), toArray(fList), toArray(bfList), toArray(wList));
                // Verify XZ (y=0) and, when needed, XY (z=0) slices against NormalNoise.getValue.
                for (double[] p : new double[][] {{0.0, 0.0}, {123.45, -678.9}, {-9999.25, 4321.75}}) {
                    if (Math.abs(fast.sampleXZ(p[0], p[1]) - noise.getValue(p[0], 0.0, p[1])) > 1e-11) return null;
                    if (needsXY && Math.abs(fast.sampleXY(p[0], p[1]) - noise.getValue(p[0], p[1], 0.0)) > 1e-11) return null;
                }
                return fast;
            } catch (ReflectiveOperationException | RuntimeException failure) {
                return null;
            }
        }

        private static double[] toArray(List<Double> list) {
            double[] a = new double[list.size()];
            for (int i = 0; i < a.length; i++) a[i] = list.get(i);
            return a;
        }

        /** Even paired octave count whose world frequency {@code baseFreq * scale <= maxWorldFreq}. */
        int countForMaxFreq(double scale, double maxWorldFreq, int minOcts) {
            int count = 0;
            for (int i = 0; i < baseFreq.length; i += 2) {
                if (baseFreq[i] * scale <= maxWorldFreq) count = i + 2;
                else break;
            }
            return Math.min(octs.length, Math.max(minOcts, count));
        }

        double sampleXZ(double x, double z) {
            return sampleXZ(x, z, octs.length);
        }

        double sampleXZ(double x, double z, double maxFreq) {
            double sum = 0.0;
            FastOctave[] o = this.octs;
            double[] fr = this.freq, bf = this.baseFreq, wt = this.weight;
            for (int i = 0; i < o.length; i++) {
                if (bf[i] > maxFreq) break;
                double f = fr[i];
                sum += o[i].noiseXZ(FastOctave.wrap(x * f), FastOctave.wrap(z * f)) * wt[i];
            }
            return sum;
        }

        double sampleXZ(double x, double z, int count) {
            double sum = 0.0;
            FastOctave[] o = this.octs;
            double[] fr = this.freq, wt = this.weight;
            for (int i = 0; i < count; i++) {
                double f = fr[i];
                sum += o[i].noiseXZ(FastOctave.wrap(x * f), FastOctave.wrap(z * f)) * wt[i];
            }
            return sum;
        }

        double sampleXY(double x, double y) {
            double sum = 0.0;
            FastOctave[] o = this.octs;
            double[] fr = this.freq, wt = this.weight;
            for (int i = 0; i < o.length; i++) {
                double f = fr[i];
                sum += o[i].noiseXY(FastOctave.wrap(x * f), FastOctave.wrap(y * f)) * wt[i];
            }
            return sum;
        }

        void sampleGridXZ(int x0, int z0, int step, int nx, int nz, double scale, int count, double[] out) {
            if (count <= 0) { Arrays.fill(out, 0, nx * nz, 0.0); return; }
            FastOctave[] o = this.octs;
            double[] fr = this.freq, wt = this.weight;
            for (int i = 0; i < count; i++) {
                o[i].addGridXZ(x0, z0, step, nx, nz, scale, fr[i], wt[i], out, i == 0);
            }
        }

        void samplePointsXZ(double[] xs, double[] zs, int n, int count, double[] out) {
            if (count <= 0) { Arrays.fill(out, 0, n, 0.0); return; }
            FastOctave[] o = this.octs;
            double[] fr = this.freq, wt = this.weight;
            for (int i = 0; i < count; i++) {
                o[i].addPointsXZ(xs, zs, n, fr[i], wt[i], out, i == 0);
            }
        }

        void samplePointsXY(double[] xs, double[] ys, int n, int count, double[] out) {
            if (count <= 0) { Arrays.fill(out, 0, n, 0.0); return; }
            FastOctave[] o = this.octs;
            double[] fr = this.freq, wt = this.weight;
            for (int i = 0; i < count; i++) {
                o[i].addPointsXY(xs, ys, n, fr[i], wt[i], out, i == 0);
            }
        }
    }

    /** Zero-allocation primitive spline evaluator compiled from vanilla's {@link CubicSpline}. */
    private static final class CompiledSpline {
        final float constant;
        final int coord;
        @Nullable final float[] locations;
        @Nullable final CompiledSpline[] values;
        @Nullable final float[] derivatives;

        private CompiledSpline(float constant) {
            this.constant = constant; this.coord = -1;
            this.locations = null; this.values = null; this.derivatives = null;
        }

        private CompiledSpline(int coord, float[] locations, CompiledSpline[] values, float[] derivatives) {
            this.constant = 0.0F; this.coord = coord;
            this.locations = locations; this.values = values; this.derivatives = derivatives;
        }

        @Nullable private static ResourceKey<DensityFunction> resolveCoordKey(Holder<DensityFunction> holder) {
            Optional<ResourceKey<DensityFunction>> direct = holder.unwrapKey();
            if (direct.isPresent()) return direct.get();
            DensityFunction f = holder.value();
            for (int hops = 0; hops < 16; hops++) {
                if (f instanceof DensityFunctions.HolderHolder h) {
                    Optional<ResourceKey<DensityFunction>> nested = h.function().unwrapKey();
                    if (nested.isPresent()) return nested.get();
                    f = h.function().value();
                } else if (f instanceof DensityFunctions.MarkerOrMarked m) {
                    f = m.wrapped();
                } else {
                    break;
                }
            }
            return null;
        }

        @Nullable static CompiledSpline compile(CubicSpline<DensityFunctions.Spline.Point, DensityFunctions.Spline.Coordinate> spline,
                                                StringBuilder failureReason) {
            if (spline instanceof CubicSpline.Constant<?, ?> c) return new CompiledSpline(c.value());
            if (!(spline instanceof CubicSpline.Multipoint<DensityFunctions.Spline.Point, DensityFunctions.Spline.Coordinate> mp)) {
                failureReason.append("non_multipoint:").append(spline.getClass().getSimpleName());
                return null;
            }
            ResourceKey<DensityFunction> key = resolveCoordKey(mp.coordinate().function());
            if (key == null) {
                failureReason.append("unkeyed_coord:").append(mp.coordinate());
                return null;
            }
            int coord;
            if (key.equals(NoiseRouterData.CONTINENTS) || key.equals(NoiseRouterData.CONTINENTS_LARGE)) coord = 0;
            else if (key.equals(NoiseRouterData.EROSION) || key.equals(NoiseRouterData.EROSION_LARGE)) coord = 1;
            else if (key.equals(NoiseRouterData.RIDGES)) coord = 2;
            else if (key.equals(NoiseRouterData.RIDGES_FOLDED)) coord = 3;
            else {
                failureReason.append("unknown_coord:").append(key.location());
                return null;
            }
            List<CubicSpline<DensityFunctions.Spline.Point, DensityFunctions.Spline.Coordinate>> rawVals = mp.values();
            CompiledSpline[] vals = new CompiledSpline[rawVals.size()];
            for (int i = 0; i < vals.length; i++) {
                vals[i] = compile(rawVals.get(i), failureReason);
                if (vals[i] == null) return null;
            }
            return new CompiledSpline(coord, mp.locations().clone(), vals, mp.derivatives().clone());
        }

        float eval(float c, float e, float w, float pv) {
            if (values == null) return constant;
            float f = switch (coord) { case 0 -> c; case 1 -> e; case 2 -> w; default -> pv; };
            float[] locs = locations;
            int n = locs.length;
            int i = 0;
            while (i < n && !(f < locs[i])) i++;
            i--;
            int last = n - 1;
            if (i < 0) {
                float v0 = values[0].eval(c, e, w, pv);
                float d0 = derivatives[0];
                return d0 == 0.0F ? v0 : v0 + d0 * (f - locs[0]);
            }
            if (i == last) {
                float vn = values[last].eval(c, e, w, pv);
                float dn = derivatives[last];
                return dn == 0.0F ? vn : vn + dn * (f - locs[last]);
            }
            float x0 = locs[i], x1 = locs[i + 1];
            float dx = x1 - x0;
            float t = (f - x0) / dx;
            float v0 = values[i].eval(c, e, w, pv);
            float v1 = values[i + 1].eval(c, e, w, pv);
            float a = derivatives[i] * dx - (v1 - v0);
            float b = -derivatives[i + 1] * dx + (v1 - v0);
            return Mth.lerp(t, v0, v1) + t * (1.0F - t) * Mth.lerp(t, a, b);
        }
    }

    /**
     * Compiled {@link BlendedNoise} with progressive air-bound early exit, fused exact continuation
     * (never re-evaluating top octaves), and band-limited evaluation for coarse far levels.
     */
    private static final class FastBlendedNoise {
        private static final double[] D11 = new double[16];
        private static final double[] INV_D11 = new double[16];
        private static final double[] MAIN_D11 = new double[8];
        private static final double[] MAIN_INV_D11 = new double[8];
        static {
            for (int k = 0; k < 16; k++) {
                int j = 15 - k; // k = 0 is octave j = 15 (largest weight 32768)
                INV_D11[k] = 1 << j;
                D11[k] = 1.0 / (1 << j);
            }
            for (int i = 0; i < 8; i++) {
                MAIN_INV_D11[i] = 1 << i;
                MAIN_D11[i] = 1.0 / (1 << i);
            }
        }

        final FastOctave[] minOcts; // indexed k = 0 (j=15, largest) .. 15 (j=0, smallest)
        final FastOctave[] maxOcts;
        final FastOctave[] mainOcts; // indexed i = 0 (j=0, smallest) .. 7 (j=7, largest)
        final double xzMultiplier, yMultiplier, xzFactor, yFactor, smear, mainSmear, octaveMost, noiseMost;
        final double[] remBound; // max contribution of octaves k+1..15

        private FastBlendedNoise(FastOctave[] minOcts, FastOctave[] maxOcts, FastOctave[] mainOcts, Sum sum) {
            this.minOcts = minOcts;
            this.maxOcts = maxOcts;
            this.mainOcts = mainOcts;
            this.xzMultiplier = sum.xzMultiplier;
            this.yMultiplier = sum.yMultiplier;
            this.xzFactor = sum.xzFactor;
            this.yFactor = sum.yFactor;
            this.smear = sum.smear;
            this.mainSmear = sum.smear / sum.yFactor;
            this.octaveMost = sum.octaveMost;
            this.noiseMost = sum.noiseMost;
            this.remBound = new double[16];
            for (int k = 0; k < 16; k++) remBound[k] = sum.octaveMost * ((1 << (15 - k)) - 1);
        }

        @Nullable static FastBlendedNoise of(BlendedNoise noise, Sum sum) {
            try {
                PerlinNoise mainPerlin = null;
                List<PerlinNoise> limits = new ArrayList<>(2);
                for (Field f : BlendedNoise.class.getDeclaredFields()) {
                    if (f.getType() != PerlinNoise.class || Modifier.isStatic(f.getModifiers())) continue;
                    f.setAccessible(true);
                    PerlinNoise p = (PerlinNoise) f.get(noise);
                    boolean has16 = false;
                    try {
                        p.getOctaveNoise(15);
                        try { p.getOctaveNoise(16); } catch (ArrayIndexOutOfBoundsException exactly16) { has16 = true; }
                    } catch (ArrayIndexOutOfBoundsException fewer) { /* 8-octave main noise */ }
                    if (has16) limits.add(p);
                    else mainPerlin = p;
                }
                if (mainPerlin == null || limits.size() != 2) return null;
                FastOctave[] mainOcts = new FastOctave[8];
                for (int i = 0; i < 8; i++) mainOcts[i] = FastOctave.of(mainPerlin.getOctaveNoise(i), false, false);
                FastOctave[] limA = new FastOctave[16], limB = new FastOctave[16];
                for (int k = 0; k < 16; k++) {
                    limA[k] = FastOctave.of(limits.get(0).getOctaveNoise(15 - k), false, false);
                    limB[k] = FastOctave.of(limits.get(1).getOctaveNoise(15 - k), false, false);
                }
                FastBlendedNoise cand0 = new FastBlendedNoise(limA, limB, mainOcts, sum);
                FastBlendedNoise cand1 = new FastBlendedNoise(limB, limA, mainOcts, sum);
                // Identify minLimit vs maxLimit by comparing against BlendedNoise.compute across probe points.
                int match0 = 0, match1 = 0, distinguished = 0;
                for (int i = 0; i < 16; i++) {
                    int px = (i * 137 - 400) * 4, py = -32 + i * 16, pz = (i * 251 + 100) * 4;
                    double ref = noise.compute(new DensityFunction.SinglePointContext(px, py, pz));
                    double v0 = cand0.evalExact(px, py, pz), v1 = cand1.evalExact(px, py, pz);
                    if (Math.abs(v0 - ref) < 1e-10) match0++;
                    if (Math.abs(v1 - ref) < 1e-10) match1++;
                    if (Math.abs(v0 - v1) > 1e-6) distinguished++;
                }
                if (distinguished == 0) return null;
                if (match0 == 16 && match1 < 16) return cand0;
                if (match1 == 16 && match0 < 16) return cand1;
                return null;
            } catch (ReflectiveOperationException | RuntimeException failure) {
                return null;
            }
        }

        /** Exact match to {@link BlendedNoise#compute}, evaluating only the active limit noise(s). */
        double evalExact(int x, int y, int z) {
            double d0 = x * xzMultiplier, d1 = y * yMultiplier, d2 = z * xzMultiplier;
            double blend = evalMain(d0, d1, d2, 8);
            if (blend <= 0.0) {
                double minSum = 0.0;
                for (int k = 15; k >= 0; k--) {
                    FastOctave o = minOcts[k];
                    if (o != null) {
                        double d11 = D11[k];
                        minSum += o.noise3D(FastOctave.wrap(d0 * d11), FastOctave.wrap(d1 * d11),
                                FastOctave.wrap(d2 * d11), smear * d11, d1 * d11) * INV_D11[k];
                    }
                }
                return minSum / 65536.0;
            }
            if (blend >= 1.0) {
                double maxSum = 0.0;
                for (int k = 15; k >= 0; k--) {
                    FastOctave o = maxOcts[k];
                    if (o != null) {
                        double d11 = D11[k];
                        maxSum += o.noise3D(FastOctave.wrap(d0 * d11), FastOctave.wrap(d1 * d11),
                                FastOctave.wrap(d2 * d11), smear * d11, d1 * d11) * INV_D11[k];
                    }
                }
                return maxSum / 65536.0;
            }
            double minSum = 0.0, maxSum = 0.0;
            for (int k = 15; k >= 0; k--) {
                double d11 = D11[k];
                double wx = FastOctave.wrap(d0 * d11), wy = FastOctave.wrap(d1 * d11), wz = FastOctave.wrap(d2 * d11);
                double ys = smear * d11, ym = d1 * d11, inv = INV_D11[k];
                FastOctave oMin = minOcts[k], oMax = maxOcts[k];
                if (oMin != null) minSum += oMin.noise3D(wx, wy, wz, ys, ym) * inv;
                if (oMax != null) maxSum += oMax.noise3D(wx, wy, wz, ys, ym) * inv;
            }
            return Mth.lerp(blend, minSum / 512.0, maxSum / 512.0) / 128.0;
        }

        /**
         * Fused progressive evaluator for {@link VanillaTerrain#airFrom}: evaluates the top 4 octaves with early exit
         * when proven air (returning {@link Double#NEGATIVE_INFINITY}), and if not proven air continues directly
         * through the remaining 12 octaves WITHOUT re-evaluating the first 4, returning the exact slid density.
         */
        double evalOrProveAir(double base, int x, int y, int z) {
            double d0 = x * xzMultiplier, d1 = y * yMultiplier, d2 = z * xzMultiplier;
            double minHi = 0.0, maxHi = 0.0;
            double rest4 = remBound[3];
            int done = 0;
            for (int k = 0; k < 4; k++) {
                double d11 = D11[k], inv = INV_D11[k];
                double wx = FastOctave.wrap(d0 * d11), wy = FastOctave.wrap(d1 * d11), wz = FastOctave.wrap(d2 * d11);
                double ys = smear * d11, ym = d1 * d11;
                FastOctave oMin = minOcts[k], oMax = maxOcts[k];
                if (oMin != null) minHi += oMin.noise3D(wx, wy, wz, ys, ym) * inv;
                if (oMax != null) maxHi += oMax.noise3D(wx, wy, wz, ys, ym) * inv;
                done = k + 1;
                double rem = remBound[k];
                double highest = Math.max(minHi, maxHi);
                double bound = (highest + rem) / 65536.0;
                if (slide(base + bound + Math.abs(bound) * 1e-9 + 1e-9, y) <= 0.0) return Double.NEGATIVE_INFINITY;
                if (k < 3) {
                    double least = (highest - (rem - rest4) + rest4) / 65536.0;
                    if (slide(base + least - Math.abs(least) * 1e-9 - 1e-9, y) > 0.0) break;
                }
            }
            double blend = evalMain(d0, d1, d2, 8);
            double rem = remBound[done - 1];
            if (blend <= 0.0) {
                double upper = (minHi + rem) / 65536.0;
                if (slide(base + upper + Math.abs(upper) * 1e-9 + 1e-9, y) <= 0.0) return Double.NEGATIVE_INFINITY;
                double minLo = 0.0;
                for (int k = 15; k >= done; k--) {
                    FastOctave o = minOcts[k];
                    if (o != null) {
                        double d11 = D11[k];
                        minLo += o.noise3D(FastOctave.wrap(d0 * d11), FastOctave.wrap(d1 * d11),
                                FastOctave.wrap(d2 * d11), smear * d11, d1 * d11) * INV_D11[k];
                    }
                }
                return slide(base + (minLo + minHi) / 65536.0, y);
            }
            if (blend >= 1.0) {
                double upper = (maxHi + rem) / 65536.0;
                if (slide(base + upper + Math.abs(upper) * 1e-9 + 1e-9, y) <= 0.0) return Double.NEGATIVE_INFINITY;
                double maxLo = 0.0;
                for (int k = 15; k >= done; k--) {
                    FastOctave o = maxOcts[k];
                    if (o != null) {
                        double d11 = D11[k];
                        maxLo += o.noise3D(FastOctave.wrap(d0 * d11), FastOctave.wrap(d1 * d11),
                                FastOctave.wrap(d2 * d11), smear * d11, d1 * d11) * INV_D11[k];
                    }
                }
                return slide(base + (maxLo + maxHi) / 65536.0, y);
            }
            double blendedHi = Mth.lerp(blend, minHi, maxHi);
            double upper = (blendedHi + rem) / 65536.0;
            if (slide(base + upper + Math.abs(upper) * 1e-9 + 1e-9, y) <= 0.0) return Double.NEGATIVE_INFINITY;
            double minLo = 0.0, maxLo = 0.0;
            for (int k = 15; k >= done; k--) {
                double d11 = D11[k], inv = INV_D11[k];
                double wx = FastOctave.wrap(d0 * d11), wy = FastOctave.wrap(d1 * d11), wz = FastOctave.wrap(d2 * d11);
                double ys = smear * d11, ym = d1 * d11;
                FastOctave oMin = minOcts[k], oMax = maxOcts[k];
                if (oMin != null) minLo += oMin.noise3D(wx, wy, wz, ys, ym) * inv;
                if (oMax != null) maxLo += oMax.noise3D(wx, wy, wz, ys, ym) * inv;
            }
            double total = Mth.lerp(blend, (minLo + minHi) / 512.0, (maxLo + maxHi) / 512.0) / 128.0;
            return slide(base + total, y);
        }

        /**
         * Band-limited 3D evaluation for far levels 2, 3 and 4: evaluates only the top {@code limitOcts} limit octaves
         * and top {@code mainOcts} main octaves. When {@code signOnly} is true, returns {@link Double#NEGATIVE_INFINITY}
         * (proven air) or {@link Double#POSITIVE_INFINITY} (proven solid) in 0 octaves whenever {@code bandMost} settles
         * the sign; otherwise evaluates {@code main} first and only the active limit noise(s), returning the exact finite
         * band-limited density directly so {@code exactFarCell} hits cache with zero re-evaluation.
         */
        double evalBandLimited(double base, int x, int y, int z, int limitOcts, int mainOcts, boolean signOnly) {
            int droppedWeight = (1 << (16 - limitOcts)) - 1;
            double bandMost = octaveMost * (65535 - droppedWeight) / 65536.0 * (1.0 + 1e-9) + 1e-9;
            if (signOnly) {
                if (slide(base + bandMost, y) <= 0.0) return Double.NEGATIVE_INFINITY;
                if (slide(base - bandMost, y) > 0.0) return Double.POSITIVE_INFINITY;
            }
            double d0 = x * xzMultiplier, d1 = y * yMultiplier, d2 = z * xzMultiplier;
            double blend = evalMain(d0, d1, d2, mainOcts);
            if (blend <= 0.0) {
                double sum = 0.0;
                for (int k = 0; k < limitOcts; k++) {
                    FastOctave o = minOcts[k];
                    if (o != null) {
                        double d11 = D11[k];
                        sum += o.noise3D(FastOctave.wrap(d0 * d11), FastOctave.wrap(d1 * d11),
                                FastOctave.wrap(d2 * d11), smear * d11, d1 * d11) * INV_D11[k];
                    }
                }
                return slide(base + sum / 65536.0, y);
            }
            if (blend >= 1.0) {
                double sum = 0.0;
                for (int k = 0; k < limitOcts; k++) {
                    FastOctave o = maxOcts[k];
                    if (o != null) {
                        double d11 = D11[k];
                        sum += o.noise3D(FastOctave.wrap(d0 * d11), FastOctave.wrap(d1 * d11),
                                FastOctave.wrap(d2 * d11), smear * d11, d1 * d11) * INV_D11[k];
                    }
                }
                return slide(base + sum / 65536.0, y);
            }
            double minSum = 0.0, maxSum = 0.0;
            for (int k = 0; k < limitOcts; k++) {
                double d11 = D11[k], inv = INV_D11[k];
                double wx = FastOctave.wrap(d0 * d11), wy = FastOctave.wrap(d1 * d11), wz = FastOctave.wrap(d2 * d11);
                double ys = smear * d11, ym = d1 * d11;
                FastOctave oMin = minOcts[k], oMax = maxOcts[k];
                if (oMin != null) minSum += oMin.noise3D(wx, wy, wz, ys, ym) * inv;
                if (oMax != null) maxSum += oMax.noise3D(wx, wy, wz, ys, ym) * inv;
            }
            return slide(base + Mth.lerp(blend, minSum / 512.0, maxSum / 512.0) / 128.0, y);
        }

        private double evalMain(double d0, double d1, double d2, int mainOctsCount) {
            double d3 = d0 / xzFactor, d4 = d1 / yFactor, d5 = d2 / xzFactor;
            double d10 = 0.0;
            int start = 8 - mainOctsCount;
            for (int i = start; i < 8; i++) {
                FastOctave o = mainOcts[i];
                if (o != null) {
                    double d11 = MAIN_D11[i];
                    d10 += o.noise3D(FastOctave.wrap(d3 * d11), FastOctave.wrap(d4 * d11),
                            FastOctave.wrap(d5 * d11), mainSmear * d11, d4 * d11) * MAIN_INV_D11[i];
                }
            }
            return (d10 / 10.0 + 1.0) / 2.0;
        }
    }

    /**
     * Compiled primitive evaluator for vanilla's overworld {@code sloped_cheese} + {@link NoiseRouter}, verified
     * structurally and numerically against the active {@link DensityFunction}s at construction.
     */
    private static final class CompiledOverworld {
        final FastNormalNoise shift, temp, veg, cont, erosion, ridges, jagged;
        final double tempScale, vegScale, contScale, erosionScale, ridgesScale, jaggedScale;
        final int[] tempOcts = new int[9], vegOcts = new int[9], contOcts = new int[9],
                eroOcts = new int[9], ridOcts = new int[9], jagOcts = new int[9];
        final double offsetBias;
        final CompiledSpline offsetSpline, factorSpline, jaggedSpline;
        final FastBlendedNoise blended;

        private CompiledOverworld(FastNormalNoise shift, FastNormalNoise temp, FastNormalNoise veg,
                                  FastNormalNoise cont, FastNormalNoise erosion, FastNormalNoise ridges,
                                  FastNormalNoise jagged, double tempScale, double vegScale, double contScale,
                                  double erosionScale, double ridgesScale, double jaggedScale, double offsetBias,
                                  CompiledSpline offsetSpline, CompiledSpline factorSpline, CompiledSpline jaggedSpline,
                                  FastBlendedNoise blended) {
            this.shift = shift; this.temp = temp; this.veg = veg; this.cont = cont;
            this.erosion = erosion; this.ridges = ridges; this.jagged = jagged;
            this.tempScale = tempScale; this.vegScale = vegScale; this.contScale = contScale;
            this.erosionScale = erosionScale; this.ridgesScale = ridgesScale; this.jaggedScale = jaggedScale;
            this.offsetBias = offsetBias;
            this.offsetSpline = offsetSpline; this.factorSpline = factorSpline; this.jaggedSpline = jaggedSpline;
            this.blended = blended;
            for (int lv = 0; lv <= 8; lv++) {
                if (lv <= 2) {
                    tempOcts[lv] = temp.octs.length;
                    vegOcts[lv] = veg.octs.length;
                    contOcts[lv] = cont.octs.length;
                    eroOcts[lv] = erosion.octs.length;
                    ridOcts[lv] = ridges.octs.length;
                    jagOcts[lv] = jagged.octs.length;
                } else {
                    double maxFreq = 2.0 / (double) (1 << lv);
                    tempOcts[lv] = temp.countForMaxFreq(tempScale, maxFreq, 2);
                    vegOcts[lv] = veg.countForMaxFreq(vegScale, maxFreq, 2);
                    contOcts[lv] = cont.countForMaxFreq(contScale, maxFreq, 2);
                    eroOcts[lv] = erosion.countForMaxFreq(erosionScale, maxFreq, 2);
                    ridOcts[lv] = ridges.countForMaxFreq(ridgesScale, maxFreq, 2);
                    jagOcts[lv] = jagged.countForMaxFreq(jaggedScale, maxFreq, 0);
                }
            }
        }

        boolean skipShift(int eff) { return eff >= 4; }
        double shiftX(int x, int z) { return shift.sampleXZ(x * 0.25, z * 0.25) * 4.0; }
        double shiftZ(int x, int z) { return shift.sampleXY(z * 0.25, x * 0.25) * 4.0; }
        double temp(int x, int z, double sx, double sz) { return temp.sampleXZ(x * tempScale + sx, z * tempScale + sz); }
        double veg(int x, int z, double sx, double sz) { return veg.sampleXZ(x * vegScale + sx, z * vegScale + sz); }
        double cont(int x, int z, double sx, double sz) { return cont.sampleXZ(x * contScale + sx, z * contScale + sz); }
        double erosion(int x, int z, double sx, double sz) { return erosion.sampleXZ(x * erosionScale + sx, z * erosionScale + sz); }
        double ridges(int x, int z, double sx, double sz) { return ridges.sampleXZ(x * ridgesScale + sx, z * ridgesScale + sz); }

        double temp(int x, int z, double sx, double sz, int eff) { return temp.sampleXZ(x * tempScale + sx, z * tempScale + sz, tempOcts[eff]); }
        double veg(int x, int z, double sx, double sz, int eff) { return veg.sampleXZ(x * vegScale + sx, z * vegScale + sz, vegOcts[eff]); }
        double cont(int x, int z, double sx, double sz, int eff) { return cont.sampleXZ(x * contScale + sx, z * contScale + sz, contOcts[eff]); }
        double erosion(int x, int z, double sx, double sz, int eff) { return erosion.sampleXZ(x * erosionScale + sx, z * erosionScale + sz, eroOcts[eff]); }
        double ridges(int x, int z, double sx, double sz, int eff) { return ridges.sampleXZ(x * ridgesScale + sx, z * ridgesScale + sz, ridOcts[eff]); }

        void eval2DGrid(int x0, int z0, int step, int nx, int nz, int eff, double[] outCont, double[] outEro, double[] outRid) {
            cont.sampleGridXZ(x0, z0, step, nx, nz, contScale, contOcts[eff], outCont);
            erosion.sampleGridXZ(x0, z0, step, nx, nz, erosionScale, eroOcts[eff], outEro);
            ridges.sampleGridXZ(x0, z0, step, nx, nz, ridgesScale, ridOcts[eff], outRid);
        }

        void evalTempVegGrid(int x0, int z0, int step, int nx, int nz, int eff, double[] outTemp, double[] outVeg) {
            temp.sampleGridXZ(x0, z0, step, nx, nz, tempScale, tempOcts[eff], outTemp);
            veg.sampleGridXZ(x0, z0, step, nx, nz, vegScale, vegOcts[eff], outVeg);
        }

        void eval2DPoints(int[] ix, int[] iz, int n, int eff, double[] sx, double[] sz, double[] qx, double[] qz,
                          double[] outCont, double[] outEro, double[] outRid) {
            if (skipShift(eff)) {
                for (int m = 0; m < n; m++) { qx[m] = ix[m] * contScale; qz[m] = iz[m] * contScale; }
                cont.samplePointsXZ(qx, qz, n, contOcts[eff], outCont);
                if (erosionScale != contScale) {
                    for (int m = 0; m < n; m++) { qx[m] = ix[m] * erosionScale; qz[m] = iz[m] * erosionScale; }
                }
                erosion.samplePointsXZ(qx, qz, n, eroOcts[eff], outEro);
                if (ridgesScale != erosionScale) {
                    for (int m = 0; m < n; m++) { qx[m] = ix[m] * ridgesScale; qz[m] = iz[m] * ridgesScale; }
                }
                ridges.samplePointsXZ(qx, qz, n, ridOcts[eff], outRid);
            } else {
                for (int m = 0; m < n; m++) { qx[m] = ix[m] * 0.25; qz[m] = iz[m] * 0.25; }
                shift.samplePointsXZ(qx, qz, n, shift.octs.length, sx);
                shift.samplePointsXY(qz, qx, n, shift.octs.length, sz);
                for (int m = 0; m < n; m++) {
                    double sxi = sx[m] * 4.0, szi = sz[m] * 4.0;
                    sx[m] = sxi;
                    sz[m] = szi;
                    qx[m] = ix[m] * contScale + sxi;
                    qz[m] = iz[m] * contScale + szi;
                }
                cont.samplePointsXZ(qx, qz, n, contOcts[eff], outCont);
                if (erosionScale != contScale) {
                    for (int m = 0; m < n; m++) { qx[m] = ix[m] * erosionScale + sx[m]; qz[m] = iz[m] * erosionScale + sz[m]; }
                }
                erosion.samplePointsXZ(qx, qz, n, eroOcts[eff], outEro);
                if (ridgesScale != erosionScale) {
                    for (int m = 0; m < n; m++) { qx[m] = ix[m] * ridgesScale + sx[m]; qz[m] = iz[m] * ridgesScale + sz[m]; }
                }
                ridges.samplePointsXZ(qx, qz, n, ridOcts[eff], outRid);
            }
        }

        static float peaksAndValleys(double r) {
            return (float) ((Math.abs(Math.abs(r) - 0.6666666666666666) - 0.3333333333333333) * -3.0);
        }

        double offset(float c, float e, float w, float pv) { return (double) offsetSpline.eval(c, e, w, pv) + offsetBias; }
        double factor(float c, float e, float w, float pv) { return (double) factorSpline.eval(c, e, w, pv); }

        double jaggedTerm(int x, int z, float c, float e, float w, float pv) {
            return jaggedTerm(x, z, c, e, w, pv, 0);
        }

        double jaggedTerm(int x, int z, float c, float e, float w, float pv, int eff) {
            int octs = jagOcts[eff];
            if (octs == 0) return 0.0;
            float jag = jaggedSpline.eval(c, e, w, pv);
            if (jag == 0.0F) return 0.0;
            double v = jagged.sampleXZ(x * jaggedScale, z * jaggedScale, octs);
            return (double) jag * (v > 0.0 ? v : v * 0.5);
        }

        /** Raw ground density (before 3D noise and slides) at cell index {@code cell}. */
        static double groundRaw(int cell, double offset, double factor, double jaggedTerm) {
            double u = (Y_GRAD[cell] + offset + jaggedTerm) * factor;
            return (u > 0.0 ? u : u * 0.25) * 4.0;
        }

        /** Slid smooth density (without 3D noise) at cell index {@code cell}. */
        static double smoothCellDensity(int cell, double offset, double factor, double jaggedTerm) {
            return slide(groundRaw(cell, offset, factor, jaggedTerm), MIN_Y + cell * CELL_HEIGHT);
        }

        /** Raw ground density at an arbitrary Y coordinate (for self-test). */
        double groundAt(int x, int y, int z) {
            double sx = shiftX(x, z), sz = shiftZ(x, z);
            double c = cont(x, z, sx, sz), e = erosion(x, z, sx, sz), r = ridges(x, z, sx, sz);
            float fc = (float) c, fe = (float) e, fw = (float) r, fpv = peaksAndValleys(r);
            double u = (Mth.clampedMap((double) y, -64.0, 320.0, 1.5, -1.5) + offset(fc, fe, fw, fpv) + jaggedTerm(x, z, fc, fe, fw, fpv))
                    * factor(fc, fe, fw, fpv);
            return (u > 0.0 ? u : u * 0.25) * 4.0;
        }

        double depthAt(int x, int y, int z) {
            double sx = shiftX(x, z), sz = shiftZ(x, z);
            double c = cont(x, z, sx, sz), e = erosion(x, z, sx, sz), r = ridges(x, z, sx, sz);
            return Mth.clampedMap((double) y, -64.0, 320.0, 1.5, -1.5) + offset((float) c, (float) e, (float) r, peaksAndValleys(r));
        }

        Climate.TargetPoint targetPoint(int qx, int qy, int qz) {
            int bx = QuartPos.toBlock(qx), by = QuartPos.toBlock(qy), bz = QuartPos.toBlock(qz);
            double sx = shiftX(bx, bz), sz = shiftZ(bx, bz);
            double t = temp(bx, bz, sx, sz), v = veg(bx, bz, sx, sz);
            double c = cont(bx, bz, sx, sz), e = erosion(bx, bz, sx, sz), r = ridges(bx, bz, sx, sz);
            double d = Mth.clampedMap((double) by, -64.0, 320.0, 1.5, -1.5) + offset((float) c, (float) e, (float) r, peaksAndValleys(r));
            return Climate.target((float) t, (float) v, (float) c, (float) e, (float) d, (float) r);
        }

        // Structural AST inspection (public APIs + codec keys; handles both Java-built MulOrAdd and JSON-loaded Ap2) ---

        @Nullable private static CompiledOverworld fail(String reason) {
            LOGGER.warn("CompiledOverworld disabled ({})", reason);
            return null;
        }

        @Nullable private static String typePath(DensityFunction f) {
            try {
                ResourceLocation id = BuiltInRegistries.DENSITY_FUNCTION_TYPE.getKey(f.codec().codec());
                return id != null && id.getNamespace().equals("minecraft") ? id.getPath() : null;
            } catch (RuntimeException ignored) {
                return null;
            }
        }

        private static DensityFunction unwrap(DensityFunction f) {
            for (int hops = 0; hops < 32; hops++) {
                if (f instanceof DensityFunctions.HolderHolder h) f = h.function().value();
                else if (f instanceof DensityFunctions.MarkerOrMarked m) f = m.wrapped();
                else return f;
            }
            return f;
        }

        private static boolean isBlendAlpha(DensityFunction f) {
            f = unwrap(f);
            return f == DensityFunctions.blendAlpha() || "blend_alpha".equals(typePath(f));
        }

        private static boolean isBlendOffset(DensityFunction f) {
            f = unwrap(f);
            return f == DensityFunctions.blendOffset() || "blend_offset".equals(typePath(f));
        }

        /** Extracts record components by type (skips {@code setAccessible} for public record classes/accessors). */
        private record Parts(List<DensityFunction> fns, List<Double> doubles, @Nullable DensityFunction.NoiseHolder noise) {}

        @Nullable private static Parts parts(DensityFunction f) throws ReflectiveOperationException {
            Class<?> cls = f.getClass();
            if (!cls.isRecord()) return null;
            boolean pubClass = Modifier.isPublic(cls.getModifiers());
            List<DensityFunction> fns = new ArrayList<>(3);
            List<Double> doubles = new ArrayList<>(3);
            DensityFunction.NoiseHolder noise = null;
            for (RecordComponent rc : cls.getRecordComponents()) {
                Method acc = rc.getAccessor();
                if (!pubClass || !Modifier.isPublic(acc.getModifiers())) acc.setAccessible(true);
                Class<?> t = rc.getType();
                if (DensityFunction.class.isAssignableFrom(t)) fns.add((DensityFunction) acc.invoke(f));
                else if (t == double.class) doubles.add((Double) acc.invoke(f));
                else if (t == DensityFunction.NoiseHolder.class) noise = (DensityFunction.NoiseHolder) acc.invoke(f);
            }
            return new Parts(fns, doubles, noise);
        }

        /** Reads a constant's value via public {@link DensityFunction#minValue()}/{@link DensityFunction#maxValue()} (zero reflection). */
        @Nullable private static Double constantValue(DensityFunction f) {
            f = unwrap(f);
            if (!"constant".equals(typePath(f))) return null;
            double min = f.minValue();
            return min == f.maxValue() ? min : null;
        }

        /** Verifies {@code YClampedGradient(-64, 320, 1.5, -1.5)} via public {@link DensityFunction#DIRECT_CODEC} (zero reflection). */
        private static boolean isOverworldYGradient(DensityFunction f) {
            f = unwrap(f);
            if (!"y_clamped_gradient".equals(typePath(f))) return false;
            var encoded = DensityFunction.DIRECT_CODEC.encodeStart(JsonOps.INSTANCE, f).result();
            if (encoded.isEmpty() || !encoded.get().isJsonObject()) return false;
            JsonObject obj = encoded.get().getAsJsonObject();
            return obj.has("from_y") && obj.get("from_y").getAsInt() == -64
                    && obj.has("to_y") && obj.get("to_y").getAsInt() == 320
                    && obj.has("from_value") && obj.get("from_value").getAsDouble() == 1.5
                    && obj.has("to_value") && obj.get("to_value").getAsDouble() == -1.5;
        }

        /** Matches MulOrAdd(op, input, min, max, arg) OR JSON-loaded Ap2(op, Constant, input) / Ap2(op, input, Constant). */
        private record ConstOp(DensityFunction input, double arg) {}

        @Nullable private static ConstOp matchConstOp(DensityFunction f, String op) throws ReflectiveOperationException {
            f = unwrap(f);
            if (!op.equals(typePath(f))) return null;
            Parts p = parts(f);
            if (p == null) return null;
            if (p.fns.size() == 1 && p.doubles.size() == 3) {
                return new ConstOp(p.fns.get(0), p.doubles.get(2));
            }
            // Datapack JSON decodes binary operands through HOLDER_HELPER_CODEC -> HolderHolder(Direct(Constant)),
            // so TwoArgumentSimpleFunction.create produces Ap2 instead of MulOrAdd.
            if (p.fns.size() == 2) {
                Double c0 = constantValue(p.fns.get(0));
                if (c0 != null) return new ConstOp(p.fns.get(1), c0);
                Double c1 = constantValue(p.fns.get(1));
                if (c1 != null) return new ConstOp(p.fns.get(0), c1);
            }
            return null;
        }

        /** Matches Ap2(op, arg1, arg2, min, max) returning both operands, or null. */
        @Nullable private static DensityFunction[] matchBinary(DensityFunction f, String op) throws ReflectiveOperationException {
            f = unwrap(f);
            if (!op.equals(typePath(f))) return null;
            Parts p = parts(f);
            if (p != null && p.fns.size() == 2) return new DensityFunction[] {p.fns.get(0), p.fns.get(1)};
            return null;
        }

        /**
         * Unwraps vanilla's {@code splineWithBlending(expr, fallback)} = {@code lerp(blend_alpha, fallback, expr)}.
         * Handles both constant fallbacks (factor=10, jaggedness=0) and {@code blend_offset} (offset).
         */
        @Nullable private static DensityFunction unwrapBlending(DensityFunction f) throws ReflectiveOperationException {
            f = unwrap(f);
            if (f instanceof DensityFunctions.Spline) return f;
            // Form 1 (constant fallback): add(mul(blend_alpha, add(expr, -c)), c)
            ConstOp outerAdd = matchConstOp(f, "add");
            if (outerAdd != null) {
                double c = outerAdd.arg;
                DensityFunction[] mul = matchBinary(outerAdd.input, "mul");
                if (mul != null) {
                    DensityFunction other = isBlendAlpha(mul[0]) ? mul[1] : isBlendAlpha(mul[1]) ? mul[0] : null;
                    if (other != null) {
                        ConstOp innerAdd = matchConstOp(other, "add");
                        if (innerAdd != null && Math.abs(innerAdd.arg + c) < 1e-12) return unwrap(innerAdd.input);
                        if (Math.abs(c) < 1e-12) return unwrap(other);
                    }
                }
            }
            // Form 2 (blend_offset fallback): add(mul(blend_offset, 1 - blend_alpha), mul(expr, blend_alpha))
            DensityFunction[] add = matchBinary(f, "add");
            if (add != null) {
                for (int i = 0; i < 2; i++) {
                    DensityFunction[] t0 = matchBinary(add[i], "mul");
                    DensityFunction[] t1 = matchBinary(add[1 - i], "mul");
                    if (t0 == null || t1 == null) continue;
                    boolean hasBlendOffset = isBlendOffset(t0[0]) || isBlendOffset(t0[1]);
                    if (!hasBlendOffset) continue;
                    if (isBlendAlpha(t1[0])) return unwrap(t1[1]);
                    if (isBlendAlpha(t1[1])) return unwrap(t1[0]);
                }
            }
            // Form 3 (simplified zero fallback): mul(blend_alpha, expr)
            DensityFunction[] mul = matchBinary(f, "mul");
            if (mul != null) {
                if (isBlendAlpha(mul[0])) return unwrap(mul[1]);
                if (isBlendAlpha(mul[1])) return unwrap(mul[0]);
            }
            return f;
        }

        private record ShiftedSpec(ResourceKey<NormalNoise.NoiseParameters> shiftKey,
                                   ResourceKey<NormalNoise.NoiseParameters> noiseKey, double xzScale) {}

        @Nullable private static ShiftedSpec extractShifted2D(DensityFunction f) throws ReflectiveOperationException {
            f = unwrap(f);
            if (!"shifted_noise".equals(typePath(f))) return null;
            Parts p = parts(f);
            if (p == null || p.fns.size() != 3 || p.doubles.size() != 2 || p.noise == null) return null;
            double xzScale = p.doubles.get(0), yScale = p.doubles.get(1);
            if (yScale != 0.0) return null;
            Double sy = constantValue(p.fns.get(1));
            if (sy == null || sy != 0.0) return null;
            DensityFunction sx = unwrap(p.fns.get(0)), sz = unwrap(p.fns.get(2));
            if (!"shift_a".equals(typePath(sx)) || !"shift_b".equals(typePath(sz))) return null;
            Parts px = parts(sx), pz = parts(sz);
            if (px == null || pz == null || px.noise == null || pz.noise == null) return null;
            Optional<ResourceKey<NormalNoise.NoiseParameters>> kShiftX = px.noise.noiseData().unwrapKey();
            Optional<ResourceKey<NormalNoise.NoiseParameters>> kShiftZ = pz.noise.noiseData().unwrapKey();
            Optional<ResourceKey<NormalNoise.NoiseParameters>> kNoise = p.noise.noiseData().unwrapKey();
            if (kShiftX.isEmpty() || kShiftZ.isEmpty() || kNoise.isEmpty() || !kShiftX.get().equals(kShiftZ.get())) return null;
            return new ShiftedSpec(kShiftX.get(), kNoise.get(), xzScale);
        }

        @Nullable static CompiledOverworld of(Sum sum, NoiseRouter router, RandomState state, BlendedNoise wiredBlended,
                                              DensityFunction wiredGround, DensityFunction wiredDepth, Climate.Sampler wiredClimate) {
            try {
                // 1. Extract 2D climate shifted noises from router.
                ShiftedSpec tempSpec = extractShifted2D(router.temperature());
                if (tempSpec == null) return fail("step=router.temperature:" + typePath(unwrap(router.temperature())));
                ShiftedSpec vegSpec = extractShifted2D(router.vegetation());
                if (vegSpec == null) return fail("step=router.vegetation:" + typePath(unwrap(router.vegetation())));
                ShiftedSpec contSpec = extractShifted2D(router.continents());
                if (contSpec == null) return fail("step=router.continents:" + typePath(unwrap(router.continents())));
                ShiftedSpec eroSpec = extractShifted2D(router.erosion());
                if (eroSpec == null) return fail("step=router.erosion:" + typePath(unwrap(router.erosion())));
                ShiftedSpec ridSpec = extractShifted2D(router.ridges());
                if (ridSpec == null) return fail("step=router.ridges:" + typePath(unwrap(router.ridges())));
                ResourceKey<NormalNoise.NoiseParameters> shiftKey = tempSpec.shiftKey;
                if (!vegSpec.shiftKey.equals(shiftKey) || !contSpec.shiftKey.equals(shiftKey)
                        || !eroSpec.shiftKey.equals(shiftKey) || !ridSpec.shiftKey.equals(shiftKey)) {
                    return fail("step=shiftKey_mismatch");
                }

                // 2. Inspect ground = mul(4.0, quarterNegative(mul(add(depth, jaggedMul), factor))).
                ConstOp mul4 = matchConstOp(sum.ground, "mul");
                if (mul4 == null || mul4.arg != 4.0) {
                    return fail("step=ground.mul4:" + typePath(unwrap(sum.ground)) + ":" + unwrap(sum.ground).getClass().getSimpleName());
                }
                DensityFunction qn = unwrap(mul4.input);
                if (!"quarter_negative".equals(typePath(qn))) {
                    return fail("step=ground.quarter_negative:" + typePath(qn));
                }
                Parts qnParts = parts(qn);
                if (qnParts == null || qnParts.fns.size() != 1) return fail("step=ground.quarter_negative_parts");
                DensityFunction[] gradMul = matchBinary(qnParts.fns.get(0), "mul");
                if (gradMul == null) return fail("step=ground.gradMul:" + typePath(unwrap(qnParts.fns.get(0))));

                // Identify (factorFn, add(depth, jaggedMul)) in either operand order.
                DensityFunction factorRaw = null;
                DensityFunction[] depthPlusJag = null;
                for (int i = 0; i < 2; i++) {
                    DensityFunction fCand = unwrapBlending(gradMul[i]);
                    DensityFunction[] aCand = matchBinary(gradMul[1 - i], "add");
                    if (fCand instanceof DensityFunctions.Spline && aCand != null) {
                        factorRaw = fCand;
                        depthPlusJag = aCand;
                        break;
                    }
                }
                if (factorRaw == null || depthPlusJag == null) {
                    return fail("step=ground.factor_or_depthPlusJag:"
                            + typePath(unwrap(gradMul[0])) + "," + typePath(unwrap(gradMul[1])));
                }
                DensityFunctions.Spline factorSplineDf = (DensityFunctions.Spline) factorRaw;
                if (factorSplineDf.minValue() <= 0.0) return fail("step=factor.minValue=" + factorSplineDf.minValue());

                // Identify depth = add(YClampedGradient(-64, 320, 1.5, -1.5), offset) and jagged = mul(jaggedness, halfNeg(jaggedNoise)).
                DensityFunctions.Spline offsetSplineDf = null;
                double offsetBias = 0.0;
                DensityFunctions.Spline jaggedSplineDf = null;
                ResourceKey<NormalNoise.NoiseParameters> jaggedNoiseKey = null;
                double jaggedScale = 0.0;

                for (int i = 0; i < 2; i++) {
                    DensityFunction[] depthAdd = matchBinary(depthPlusJag[i], "add");
                    DensityFunction[] jagMul = matchBinary(depthPlusJag[1 - i], "mul");
                    if (depthAdd == null || jagMul == null) continue;
                    // Match depthAdd = YClampedGradient + offset
                    DensityFunction offsetCand = null;
                    for (int j = 0; j < 2; j++) {
                        if (isOverworldYGradient(depthAdd[j])) {
                            offsetCand = unwrapBlending(depthAdd[1 - j]);
                            break;
                        }
                    }
                    if (offsetCand == null) continue;
                    double bias = 0.0;
                    DensityFunction offSp = offsetCand;
                    ConstOp offBiasOp = matchConstOp(offsetCand, "add");
                    if (offBiasOp != null) { bias = offBiasOp.arg; offSp = unwrap(offBiasOp.input); }
                    if (!(offSp instanceof DensityFunctions.Spline oSp)) continue;

                    // Match jagMul = jaggednessSpline * half_negative(noise(jagged, scale, 0.0))
                    DensityFunctions.Spline jSp = null;
                    ResourceKey<NormalNoise.NoiseParameters> jKey = null;
                    double jScale = 0.0;
                    for (int j = 0; j < 2; j++) {
                        DensityFunction jCand = unwrapBlending(jagMul[j]);
                        DensityFunction hn = unwrap(jagMul[1 - j]);
                        if (jCand instanceof DensityFunctions.Spline sp && "half_negative".equals(typePath(hn))) {
                            Parts hnParts = parts(hn);
                            if (hnParts == null || hnParts.fns.size() != 1) continue;
                            DensityFunction jNoiseDf = unwrap(hnParts.fns.get(0));
                            if (!"noise".equals(typePath(jNoiseDf))) continue;
                            Parts np = parts(jNoiseDf);
                            if (np == null || np.noise == null || np.doubles.size() != 2 || np.doubles.get(1) != 0.0) continue;
                            Optional<ResourceKey<NormalNoise.NoiseParameters>> k = np.noise.noiseData().unwrapKey();
                            if (k.isEmpty()) continue;
                            jSp = sp;
                            jKey = k.get();
                            jScale = np.doubles.get(0);
                            break;
                        }
                    }
                    if (jSp == null) continue;
                    offsetSplineDf = oSp;
                    offsetBias = bias;
                    jaggedSplineDf = jSp;
                    jaggedNoiseKey = jKey;
                    jaggedScale = jScale;
                    break;
                }
                if (offsetSplineDf == null || jaggedSplineDf == null || jaggedNoiseKey == null) {
                    return fail("step=ground.depth_or_jagged:"
                            + typePath(unwrap(depthPlusJag[0])) + "," + typePath(unwrap(depthPlusJag[1])));
                }

                // 3. Compile splines, 2D noises, and 3D blended noise.
                StringBuilder splineErr = new StringBuilder();
                CompiledSpline offSpline = CompiledSpline.compile(offsetSplineDf.spline(), splineErr);
                if (offSpline == null) return fail("step=spline.offset:" + splineErr);
                CompiledSpline facSpline = CompiledSpline.compile(factorSplineDf.spline(), splineErr);
                if (facSpline == null) return fail("step=spline.factor:" + splineErr);
                CompiledSpline jagSpline = CompiledSpline.compile(jaggedSplineDf.spline(), splineErr);
                if (jagSpline == null) return fail("step=spline.jagged:" + splineErr);

                FastNormalNoise fShift = FastNormalNoise.of(state.getOrCreateNoise(shiftKey), true);
                if (fShift == null) return fail("step=noise.shift");
                FastNormalNoise fTemp = FastNormalNoise.of(state.getOrCreateNoise(tempSpec.noiseKey), false);
                if (fTemp == null) return fail("step=noise.temp");
                FastNormalNoise fVeg = FastNormalNoise.of(state.getOrCreateNoise(vegSpec.noiseKey), false);
                if (fVeg == null) return fail("step=noise.veg");
                FastNormalNoise fCont = FastNormalNoise.of(state.getOrCreateNoise(contSpec.noiseKey), false);
                if (fCont == null) return fail("step=noise.cont");
                FastNormalNoise fEro = FastNormalNoise.of(state.getOrCreateNoise(eroSpec.noiseKey), false);
                if (fEro == null) return fail("step=noise.erosion");
                FastNormalNoise fRid = FastNormalNoise.of(state.getOrCreateNoise(ridSpec.noiseKey), false);
                if (fRid == null) return fail("step=noise.ridges");
                FastNormalNoise fJag = FastNormalNoise.of(state.getOrCreateNoise(jaggedNoiseKey), false);
                if (fJag == null) return fail("step=noise.jagged");
                FastBlendedNoise fBlended = FastBlendedNoise.of(wiredBlended, sum);
                if (fBlended == null) return fail("step=noise.blended");

                CompiledOverworld compiled = new CompiledOverworld(
                        fShift, fTemp, fVeg, fCont, fEro, fRid, fJag,
                        tempSpec.xzScale, vegSpec.xzScale, contSpec.xzScale, eroSpec.xzScale, ridSpec.xzScale, jaggedScale,
                        offsetBias, offSpline, facSpline, jagSpline, fBlended);

                // 4. End-to-end numerical self-test against live DensityFunction AST and Climate.Sampler.
                int[][] probes = {
                        {0, 64, 0}, {-2064, 180, -4080}, {1248, 152, 1600}, {3000, 40, -2000},
                        {-6000, 90, 4000}, {20000, -48, 5000}, {776, 244, -996}, {-12000, 120, -3000},
                        {9000, 0, 9000}, {-3216, 72, -6000}, {5100, -64, -700}, {800, 256, 4000},
                        {-400, 200, 1200}, {15400, 60, -8200}, {-24000, 140, 18000}, {64, -20, -64}
                };
                for (int[] p : probes) {
                    int px = p[0], py = p[1], pz = p[2];
                    DensityFunction.SinglePointContext ctx = new DensityFunction.SinglePointContext(px, py, pz);
                    double cg = compiled.groundAt(px, py, pz), wg = wiredGround.compute(ctx);
                    if (Math.abs(cg - wg) > 1e-5) {
                        return fail("step=selfTest.ground@" + px + "," + py + "," + pz + ":compiled=" + cg + ",wired=" + wg);
                    }
                    double cd = compiled.depthAt(px, py, pz), wd = wiredDepth.compute(ctx);
                    if (Math.abs(cd - wd) > 1e-5) {
                        return fail("step=selfTest.depth@" + px + "," + py + "," + pz + ":compiled=" + cd + ",wired=" + wd);
                    }
                    int qx = QuartPos.fromBlock(px), qy = QuartPos.fromBlock(py), qz = QuartPos.fromBlock(pz);
                    Climate.TargetPoint ct = compiled.targetPoint(qx, qy, qz), wt = wiredClimate.sample(qx, qy, qz);
                    if (!ct.equals(wt)) {
                        return fail("step=selfTest.climate@" + px + "," + py + "," + pz + ":compiled=" + ct + ",wired=" + wt);
                    }
                }
                return compiled;
            } catch (ReflectiveOperationException | RuntimeException failure) {
                LOGGER.warn("CompiledOverworld disabled (exception: {})", failure.toString(), failure);
                return null;
            }
        }
    }

    /**
     * Exact O(1) 5D axis-partitioned lookup table compiled from {@link Climate.ParameterList} (15.9 KB in L1 cache
     * for vanilla Overworld), with exact primitive cave-biome fitness resolution and RTree fallback on ties/boundaries.
     * Self-tested against {@link MultiNoiseBiomeSource#getNoiseBiome} on 2,000 diverse points at construction.
     */
    private static final class CompiledBiomes {
        private static final int MAX_CELLS = 250_000;
        private static final int MAX_CAVES = 32;

        final long[] tPts, hPts, cPts, ePts, wPts;
        final long tMin, tMax, hMin, hMax, cMin, cMax, eMin, eMax, wMin, wMax;
        final int nH, nC, nE, nW;
        final Holder<Biome>[] palette;
        @Nullable final byte[] byteCells;
        @Nullable final short[] shortCells;
        final boolean canClampOut, allHaveDeepCopy;
        final long safeDepthMin, safeDepthMax;

        // Compact primitive arrays for non-surface/cave entries (just 3 entries in vanilla Overworld).
        final int caveCount;
        final long[] caveTMin, caveTMax, caveHMin, caveHMax, caveCMin, caveCMax,
                caveEMin, caveEMax, caveDMin, caveDMax, caveWMin, caveWMax, caveOffsetSq;
        final Holder<Biome>[] caveResolved;
        final boolean[] caveIsCave;

        private CompiledBiomes(long[] tPts, long[] hPts, long[] cPts, long[] ePts, long[] wPts,
                               Holder<Biome>[] palette, @Nullable byte[] byteCells, @Nullable short[] shortCells,
                               boolean canClampOut, boolean allHaveDeepCopy, long safeDepthMin, long safeDepthMax,
                               int caveCount, long[] caveTMin, long[] caveTMax, long[] caveHMin, long[] caveHMax,
                               long[] caveCMin, long[] caveCMax, long[] caveEMin, long[] caveEMax,
                               long[] caveDMin, long[] caveDMax, long[] caveWMin, long[] caveWMax,
                               long[] caveOffsetSq, Holder<Biome>[] caveResolved, boolean[] caveIsCave) {
            this.tPts = tPts; this.hPts = hPts; this.cPts = cPts; this.ePts = ePts; this.wPts = wPts;
            this.tMin = tPts[0]; this.tMax = tPts[tPts.length - 1];
            this.hMin = hPts[0]; this.hMax = hPts[hPts.length - 1];
            this.cMin = cPts[0]; this.cMax = cPts[cPts.length - 1];
            this.eMin = ePts[0]; this.eMax = ePts[ePts.length - 1];
            this.wMin = wPts[0]; this.wMax = wPts[wPts.length - 1];
            this.nH = hPts.length - 1;
            this.nC = cPts.length - 1;
            this.nE = ePts.length - 1;
            this.nW = wPts.length - 1;
            this.palette = palette;
            this.byteCells = byteCells;
            this.shortCells = shortCells;
            this.canClampOut = canClampOut;
            this.allHaveDeepCopy = allHaveDeepCopy;
            this.safeDepthMin = safeDepthMin;
            this.safeDepthMax = safeDepthMax;
            this.caveCount = caveCount;
            this.caveTMin = caveTMin; this.caveTMax = caveTMax;
            this.caveHMin = caveHMin; this.caveHMax = caveHMax;
            this.caveCMin = caveCMin; this.caveCMax = caveCMax;
            this.caveEMin = caveEMin; this.caveEMax = caveEMax;
            this.caveDMin = caveDMin; this.caveDMax = caveDMax;
            this.caveWMin = caveWMin; this.caveWMax = caveWMax;
            this.caveOffsetSq = caveOffsetSq;
            this.caveResolved = caveResolved;
            this.caveIsCave = caveIsCave;
        }

        @SuppressWarnings("unchecked")
        @Nullable static CompiledBiomes of(Climate.ParameterList<Holder<Biome>> paramList,
                                           MultiNoiseBiomeSource biomes, VanillaTerrain owner) {
            try {
                List<Pair<Climate.ParameterPoint, Holder<Biome>>> all = paramList.values();
                if (all.isEmpty()) return null;

                List<Pair<Climate.ParameterPoint, Holder<Biome>>> surf = new ArrayList<>(all.size() / 2);
                List<Pair<Climate.ParameterPoint, Holder<Biome>>> deep = new ArrayList<>(all.size() / 2);
                List<Pair<Climate.ParameterPoint, Holder<Biome>>> others = new ArrayList<>();

                for (Pair<Climate.ParameterPoint, Holder<Biome>> entry : all) {
                    Climate.ParameterPoint p = entry.getFirst();
                    Holder<Biome> raw = entry.getSecond();
                    boolean nonDegenerate = p.temperature().min() < p.temperature().max()
                            && p.humidity().min() < p.humidity().max()
                            && p.continentalness().min() < p.continentalness().max()
                            && p.erosion().min() < p.erosion().max()
                            && p.weirdness().min() < p.weirdness().max();
                    if (!owner.isCaveRaw(raw) && p.offset() == 0L && nonDegenerate
                            && p.depth().min() == 0L && p.depth().max() == 0L) {
                        surf.add(entry);
                    } else if (!owner.isCaveRaw(raw) && p.offset() == 0L && nonDegenerate
                            && p.depth().min() == 10000L && p.depth().max() == 10000L) {
                        deep.add(entry);
                    } else {
                        others.add(entry);
                    }
                }
                if (surf.isEmpty() || others.size() > MAX_CAVES) return null;

                int sn = surf.size();
                long[] tBuf = new long[sn * 2], hBuf = new long[sn * 2], cBuf = new long[sn * 2],
                        eBuf = new long[sn * 2], wBuf = new long[sn * 2];
                for (int i = 0; i < sn; i++) {
                    Climate.ParameterPoint p = surf.get(i).getFirst();
                    int k = i << 1;
                    tBuf[k] = p.temperature().min(); tBuf[k + 1] = p.temperature().max();
                    hBuf[k] = p.humidity().min(); hBuf[k + 1] = p.humidity().max();
                    cBuf[k] = p.continentalness().min(); cBuf[k + 1] = p.continentalness().max();
                    eBuf[k] = p.erosion().min(); eBuf[k + 1] = p.erosion().max();
                    wBuf[k] = p.weirdness().min(); wBuf[k + 1] = p.weirdness().max();
                }
                long[] tPts = uniqueSorted(tBuf), hPts = uniqueSorted(hBuf), cPts = uniqueSorted(cBuf),
                        ePts = uniqueSorted(eBuf), wPts = uniqueSorted(wBuf);
                int nT = tPts.length - 1, nH = hPts.length - 1, nC = cPts.length - 1, nE = ePts.length - 1, nW = wPts.length - 1;
                long totalL = (long) nT * nH * nC * nE * nW;
                if (totalL <= 0 || totalL > MAX_CELLS) return null;
                int total = (int) totalL;

                IdentityHashMap<Holder<Biome>, Short> paletteIndex = new IdentityHashMap<>();
                List<Holder<Biome>> paletteList = new ArrayList<>();
                short[] cells = new short[total];
                Arrays.fill(cells, (short) -1);

                for (Pair<Climate.ParameterPoint, Holder<Biome>> entry : surf) {
                    Climate.ParameterPoint p = entry.getFirst();
                    Holder<Biome> resolved = owner.resolveBiome(entry.getSecond());
                    Short existing = paletteIndex.get(resolved);
                    short id;
                    if (existing != null) {
                        id = existing;
                    } else {
                        if (paletteList.size() >= 32000) return null;
                        id = (short) paletteList.size();
                        paletteIndex.put(resolved, id);
                        paletteList.add(resolved);
                    }
                    int t0 = Arrays.binarySearch(tPts, p.temperature().min()), t1 = Arrays.binarySearch(tPts, p.temperature().max());
                    int h0 = Arrays.binarySearch(hPts, p.humidity().min()), h1 = Arrays.binarySearch(hPts, p.humidity().max());
                    int c0 = Arrays.binarySearch(cPts, p.continentalness().min()), c1 = Arrays.binarySearch(cPts, p.continentalness().max());
                    int e0 = Arrays.binarySearch(ePts, p.erosion().min()), e1 = Arrays.binarySearch(ePts, p.erosion().max());
                    int w0 = Arrays.binarySearch(wPts, p.weirdness().min()), w1 = Arrays.binarySearch(wPts, p.weirdness().max());
                    for (int it = t0; it < t1; it++) {
                        int ot = it * nH;
                        for (int ih = h0; ih < h1; ih++) {
                            int oh = (ot + ih) * nC;
                            for (int ic = c0; ic < c1; ic++) {
                                int oc = (oh + ic) * nE;
                                for (int ie = e0; ie < e1; ie++) {
                                    int oe = (oc + ie) * nW;
                                    for (int iw = w0; iw < w1; iw++) {
                                        int idx = oe + iw;
                                        short prev = cells[idx];
                                        if (prev == -1) cells[idx] = id;
                                        else if (prev != id) cells[idx] = -2;
                                    }
                                }
                            }
                        }
                    }
                }

                // Verify whether deep surface copies (D=10000) match the D=0 surface grid identically.
                boolean allHaveDeepCopy = !deep.isEmpty();
                if (allHaveDeepCopy) {
                    short[] deepCells = new short[total];
                    Arrays.fill(deepCells, (short) -1);
                    for (Pair<Climate.ParameterPoint, Holder<Biome>> entry : deep) {
                        Climate.ParameterPoint p = entry.getFirst();
                        Holder<Biome> resolved = owner.resolveBiome(entry.getSecond());
                        Short idObj = paletteIndex.get(resolved);
                        if (idObj == null) { allHaveDeepCopy = false; break; }
                        short id = idObj;
                        int t0 = Arrays.binarySearch(tPts, p.temperature().min()), t1 = Arrays.binarySearch(tPts, p.temperature().max());
                        int h0 = Arrays.binarySearch(hPts, p.humidity().min()), h1 = Arrays.binarySearch(hPts, p.humidity().max());
                        int c0 = Arrays.binarySearch(cPts, p.continentalness().min()), c1 = Arrays.binarySearch(cPts, p.continentalness().max());
                        int e0 = Arrays.binarySearch(ePts, p.erosion().min()), e1 = Arrays.binarySearch(ePts, p.erosion().max());
                        int w0 = Arrays.binarySearch(wPts, p.weirdness().min()), w1 = Arrays.binarySearch(wPts, p.weirdness().max());
                        if (t0 < 0 || t1 < 0 || h0 < 0 || h1 < 0 || c0 < 0 || c1 < 0 || e0 < 0 || e1 < 0 || w0 < 0 || w1 < 0) {
                            allHaveDeepCopy = false; break;
                        }
                        for (int it = t0; it < t1; it++) {
                            int ot = it * nH;
                            for (int ih = h0; ih < h1; ih++) {
                                int oh = (ot + ih) * nC;
                                for (int ic = c0; ic < c1; ic++) {
                                    int oc = (oh + ic) * nE;
                                    for (int ie = e0; ie < e1; ie++) {
                                        int oe = (oc + ie) * nW;
                                        for (int iw = w0; iw < w1; iw++) {
                                            int idx = oe + iw;
                                            short prev = deepCells[idx];
                                            if (prev == -1) deepCells[idx] = id;
                                            else if (prev != id) deepCells[idx] = -2;
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (allHaveDeepCopy) {
                        for (int i = 0; i < total; i++) {
                            if (deepCells[i] != cells[i]) { allHaveDeepCopy = false; break; }
                        }
                    }
                }

                int gapCount = 0;
                for (int i = 0; i < total; i++) if (cells[i] == -1) gapCount++;

                int caveCount = others.size();
                long[] cTMin = new long[caveCount], cTMax = new long[caveCount];
                long[] cHMin = new long[caveCount], cHMax = new long[caveCount];
                long[] cCMin = new long[caveCount], cCMax = new long[caveCount];
                long[] cEMin = new long[caveCount], cEMax = new long[caveCount];
                long[] cDMin = new long[caveCount], cDMax = new long[caveCount];
                long[] cWMin = new long[caveCount], cWMax = new long[caveCount];
                long[] cOffSq = new long[caveCount];
                Holder<Biome>[] cRes = new Holder[caveCount];
                boolean[] cIsCave = new boolean[caveCount];
                boolean allOthersInsideR = true;
                long safeMin = Long.MIN_VALUE;
                long safeMax = allHaveDeepCopy ? 4999L : Long.MAX_VALUE;
                for (int k = 0; k < caveCount; k++) {
                    Climate.ParameterPoint p = others.get(k).getFirst();
                    Holder<Biome> raw = others.get(k).getSecond();
                    cTMin[k] = p.temperature().min(); cTMax[k] = p.temperature().max();
                    cHMin[k] = p.humidity().min(); cHMax[k] = p.humidity().max();
                    cCMin[k] = p.continentalness().min(); cCMax[k] = p.continentalness().max();
                    cEMin[k] = p.erosion().min(); cEMax[k] = p.erosion().max();
                    cDMin[k] = p.depth().min(); cDMax[k] = p.depth().max();
                    cWMin[k] = p.weirdness().min(); cWMax[k] = p.weirdness().max();
                    cOffSq[k] = p.offset() * p.offset();
                    cRes[k] = owner.resolveBiome(raw);
                    cIsCave[k] = owner.isCaveRaw(raw);
                    if (cTMin[k] < tPts[0] || cTMax[k] > tPts[nT]
                            || cHMin[k] < hPts[0] || cHMax[k] > hPts[nH]
                            || cCMin[k] < cPts[0] || cCMax[k] > cPts[nC]
                            || cEMin[k] < ePts[0] || cEMax[k] > ePts[nE]
                            || cWMin[k] < wPts[0] || cWMax[k] > wPts[nW]) {
                        allOthersInsideR = false;
                    }
                    if (cDMin[k] > 0L) {
                        safeMax = Math.min(safeMax, (cDMin[k] - 1L) >> 1);
                    } else if (cDMax[k] < 0L) {
                        safeMin = Math.max(safeMin, Math.floorDiv(cDMax[k], 2L) + 1L);
                    } else {
                        safeMin = 1L;
                        safeMax = 0L;
                    }
                }
                if (!deep.isEmpty() && !allHaveDeepCopy) {
                    // Unmatched deep copies could compete for dq >= 5000.
                    safeMax = Math.min(safeMax, 4999L);
                }

                Holder<Biome>[] palette = paletteList.toArray(Holder[]::new);
                byte[] byteCells = null;
                short[] shortCells = null;
                if (palette.length <= 126) {
                    byteCells = new byte[total];
                    for (int i = 0; i < total; i++) byteCells[i] = (byte) cells[i];
                } else {
                    shortCells = cells;
                }

                CompiledBiomes cb = new CompiledBiomes(
                        tPts, hPts, cPts, ePts, wPts, palette, byteCells, shortCells,
                        gapCount == 0 && allOthersInsideR, allHaveDeepCopy, safeMin, safeMax,
                        caveCount, cTMin, cTMax, cHMin, cHMax, cCMin, cCMax, cEMin, cEMax,
                        cDMin, cDMax, cWMin, cWMax, cOffSq, cRes, cIsCave);

                // Self-test on 2,000 diverse random points (surface, oceans, peaks, badlands, caves, boundaries, extremes).
                java.util.Random rng = new java.util.Random(0x51C3B10EL);
                int hits = 0;
                for (int i = 0; i < 2000; i++) {
                    long tq, hq, cq, eq, wq;
                    int by;
                    double off;
                    if (i < 1000) {
                        // Interior surface & near-surface climate points across full vanilla domain.
                        tq = Climate.quantizeCoord((rng.nextFloat() * 2.0F) - 1.0F);
                        hq = Climate.quantizeCoord((rng.nextFloat() * 2.0F) - 1.0F);
                        cq = Climate.quantizeCoord((rng.nextFloat() * 2.2F) - 1.2F);
                        eq = Climate.quantizeCoord((rng.nextFloat() * 2.0F) - 1.0F);
                        wq = Climate.quantizeCoord((rng.nextFloat() * 2.0F) - 1.0F);
                        by = (rng.nextInt(76) - 12) * 4;
                        off = (rng.nextDouble() * 1.6) - 0.8;
                    } else if (i < 1200) {
                        // Out-of-bounds surface points verifying clamping proof against RTree.
                        tq = Climate.quantizeCoord((rng.nextFloat() * 2.6F) - 1.3F);
                        hq = Climate.quantizeCoord((rng.nextFloat() * 2.6F) - 1.3F);
                        cq = Climate.quantizeCoord((rng.nextFloat() * 2.8F) - 1.4F);
                        eq = Climate.quantizeCoord((rng.nextFloat() * 2.6F) - 1.3F);
                        wq = Climate.quantizeCoord((rng.nextFloat() * 2.6F) - 1.3F);
                        by = (rng.nextInt(40) + 24) * 4;
                        off = -0.3 - rng.nextDouble() * 0.6;
                    } else if (i < 1700) {
                        // Shallow seabeds & underground cave depth regime (dq near 0.1..1.4).
                        tq = Climate.quantizeCoord((rng.nextFloat() * 2.0F) - 1.0F);
                        hq = Climate.quantizeCoord(rng.nextBoolean() ? (0.65F + rng.nextFloat() * 0.35F) : (rng.nextFloat() * 2.0F - 1.0F));
                        cq = Climate.quantizeCoord(rng.nextBoolean() ? (0.75F + rng.nextFloat() * 0.25F) : (rng.nextFloat() * 2.2F - 1.2F));
                        eq = Climate.quantizeCoord(rng.nextBoolean() ? (-1.0F + rng.nextFloat() * 0.65F) : (rng.nextFloat() * 2.0F - 1.0F));
                        wq = Climate.quantizeCoord((rng.nextFloat() * 2.0F) - 1.0F);
                        by = (rng.nextInt(40) - 16) * 4;
                        off = (rng.nextDouble() * 1.4) - 0.5;
                    } else if (i < 1900) {
                        // Targeted mushroom fields, oceans, peaks, badlands.
                        tq = Climate.quantizeCoord(i < 1800 ? (0.5F + rng.nextFloat() * 0.5F) : (rng.nextFloat() * 2.0F - 1.0F));
                        hq = Climate.quantizeCoord((rng.nextFloat() * 2.0F) - 1.0F);
                        cq = Climate.quantizeCoord(i < 1850 ? (-1.2F + rng.nextFloat() * 1.05F) : (rng.nextFloat() * 1.2F - 0.2F));
                        eq = Climate.quantizeCoord((rng.nextFloat() * 2.0F) - 1.0F);
                        wq = Climate.quantizeCoord((rng.nextFloat() * 2.0F) - 1.0F);
                        by = (rng.nextInt(64) + 12) * 4;
                        off = (rng.nextDouble() * 1.5) - 0.8;
                    } else {
                        // Exact breakpoints and out-of-bounds extremes.
                        tq = rng.nextBoolean() ? tPts[rng.nextInt(tPts.length)] : Climate.quantizeCoord((rng.nextFloat() * 3.0F) - 1.5F);
                        hq = rng.nextBoolean() ? hPts[rng.nextInt(hPts.length)] : Climate.quantizeCoord((rng.nextFloat() * 3.0F) - 1.5F);
                        cq = rng.nextBoolean() ? cPts[rng.nextInt(cPts.length)] : Climate.quantizeCoord((rng.nextFloat() * 3.0F) - 1.5F);
                        eq = rng.nextBoolean() ? ePts[rng.nextInt(ePts.length)] : Climate.quantizeCoord((rng.nextFloat() * 3.0F) - 1.5F);
                        wq = rng.nextBoolean() ? wPts[rng.nextInt(wPts.length)] : Climate.quantizeCoord((rng.nextFloat() * 3.0F) - 1.5F);
                        by = (rng.nextInt(80) - 16) * 4;
                        off = (rng.nextDouble() * 2.0) - 1.0;
                    }
                    long dq = Climate.quantizeCoord((float) (Mth.clampedMap((double) by, -64.0, 320.0, 1.5, -1.5) + off));
                    Holder<Biome> actual = cb.lookup(tq, hq, cq, eq, dq, wq, by, off);
                    if (actual != null) {
                        hits++;
                        Holder<Biome> expected = owner.lookupBiomeRTree(tq, hq, cq, eq, dq, wq, by, off);
                        if (actual != expected) {
                            LOGGER.warn("CompiledBiomes self-test mismatch at probe {} ({},{},{},{},{},{}): got {} expected {}; falling back to RTree",
                                    i, tq, hq, cq, eq, dq, wq, actual, expected);
                            return null;
                        }
                    }
                }
                if (hits < 1500) {
                    LOGGER.warn("CompiledBiomes low fast-path hit rate ({}/2000); falling back to RTree", hits);
                    return null;
                }
                return cb;
            } catch (RuntimeException failure) {
                LOGGER.warn("CompiledBiomes construction failed; falling back to RTree", failure);
                return null;
            }
        }

        private static long[] uniqueSorted(long[] buf) {
            Arrays.sort(buf);
            int n = 0;
            for (int i = 0; i < buf.length; i++) {
                if (i == 0 || buf[i] != buf[i - 1]) buf[n++] = buf[i];
            }
            return Arrays.copyOf(buf, n);
        }

        /** Returns bin index in {@code [0, pts.length - 2]}, or {@code -1} if {@code v} equals an interior breakpoint. */
        private static int findBin(long[] pts, long v) {
            int last = pts.length - 1;
            if (v <= pts[0]) return 0;
            if (v >= pts[last]) return last - 1;
            int lo = 0, hi = last;
            while (lo + 1 < hi) {
                int mid = (lo + hi) >>> 1;
                long m = pts[mid];
                if (v < m) hi = mid;
                else if (v > m) lo = mid;
                else return -1;
            }
            return lo;
        }

        private static long axisDist(long min, long max, long v) {
            long a = v - max;
            if (a > 0L) return a;
            long b = min - v;
            return b > 0L ? b : 0L;
        }

        /**
         * Exact O(1) lookup matching {@link VanillaTerrain#lookupBiomeRTree} (including cave escape); returns
         * {@code null} only on rare exact interior boundaries, ties, or ambiguous/uncovered cells for RTree fallback.
         */
        @Nullable Holder<Biome> lookup(long tq, long hq, long cq, long eq, long dq, long wq, int by, double off) {
            boolean out = tq < tMin || tq > tMax || hq < hMin || hq > hMax
                    || cq < cMin || cq > cMax || eq < eMin || eq > eMax || wq < wMin || wq > wMax;
            boolean safeDepth = dq >= safeDepthMin && dq <= safeDepthMax;
            if (out && (!canClampOut || !safeDepth)) return null;

            int it = findBin(tPts, tq); if (it < 0) return null;
            int ih = findBin(hPts, hq); if (ih < 0) return null;
            int ic = findBin(cPts, cq); if (ic < 0) return null;
            int ie = findBin(ePts, eq); if (ie < 0) return null;
            int iw = findBin(wPts, wq); if (iw < 0) return null;
            int idx = (((it * nH + ih) * nC + ic) * nE + ie) * nW + iw;
            int id = byteCells != null ? byteCells[idx] : shortCells[idx];
            if (id < 0) return null;
            Holder<Biome> surface = palette[id];
            if (safeDepth) return surface;

            if (!allHaveDeepCopy) return null;
            int cc = caveCount;
            if (cc == 0) return surface;

            // Exact 6D fitness competition against the compact cave entries (3 in vanilla), with up=1..8 escape.
            long curDq = dq;
            int bestIdx = -1;
            for (int up = 0; up <= 8; up++) {
                if (up > 0) {
                    curDq = Climate.quantizeCoord((float) (Mth.clampedMap((double) (by + up * 8), -64.0, 320.0, 1.5, -1.5) + off));
                    if (curDq >= safeDepthMin && curDq <= safeDepthMax) return surface;
                }
                long d0 = curDq, d1 = curDq - 10000L;
                long bestFit = Math.min(d0 * d0, d1 * d1);
                bestIdx = -1;
                boolean tie = false;
                for (int k = 0; k < cc; k++) {
                    long dt = axisDist(caveTMin[k], caveTMax[k], tq);
                    long dh = axisDist(caveHMin[k], caveHMax[k], hq);
                    long dc = axisDist(caveCMin[k], caveCMax[k], cq);
                    long de = axisDist(caveEMin[k], caveEMax[k], eq);
                    long dd = axisDist(caveDMin[k], caveDMax[k], curDq);
                    long dw = axisDist(caveWMin[k], caveWMax[k], wq);
                    long fit = dt * dt + dh * dh + dc * dc + de * de + dd * dd + dw * dw + caveOffsetSq[k];
                    if (fit < bestFit) {
                        bestFit = fit;
                        bestIdx = k;
                        tie = false;
                    } else if (fit == bestFit) {
                        tie = true;
                    }
                }
                if (tie) return null;
                if (bestIdx < 0) return surface;
                if (!caveIsCave[bestIdx]) return caveResolved[bestIdx];
            }
            return caveResolved[bestIdx];
        }
    }
}
