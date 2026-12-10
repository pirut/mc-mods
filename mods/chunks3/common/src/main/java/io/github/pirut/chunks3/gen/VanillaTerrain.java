package io.github.pirut.chunks3.gen;

import com.google.gson.JsonObject;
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
     * Drops sub-voxel 3D noise octaves at far levels 3 (8-block voxels, top 8/16 octaves) and 4 (16-block voxels,
     * top 6/16 octaves), preserving >98.4% of noise energy while skipping sub-block aliasing octaves.
     */
    private static final boolean BAND_LIMIT = !"false".equals(System.getProperty("chunks3.cubic.bandLimit"));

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
    /** Packs tag (bits 62..63), height+65 (bits 52..61, nonzero), x (bits 26..51), z (bits 0..25). */
    private static final long HEIGHT_KEY_MASK = 0xC00FFFFFFFFFFFFFL;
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
        this.biomes = MultiNoiseBiomeSource.createFromPreset(lookup.lookupOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                .getOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD));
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
        if (airBound) {
            LOGGER.info("Cubic terrain height reads: {}", this.compiled != null
                    ? (BAND_LIMIT ? "compiled analytic + fused progressive + band-limited L3/L4" : "compiled analytic + fused progressive")
                    : ground == null ? "every cell (the terrain is not ground plus 3D noise)"
                    : octaves == null ? "skip air by the noise's whole bound (its octaves could not be reached)"
                    : "skip air by the noise's largest octaves");
        }
    }

    /** Whether the compiled analytic & fused evaluator is active (for tests). */
    boolean compiledFastPath() { return compiled != null; }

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
        return ((long) tag << 62) | ((long) (x & 0x3FFFFFF) << 26) | (z & 0x3FFFFFFL);
    }

    private static int heightSlot(long key) {
        return (int) HashCommon.mix(key) & HEIGHT_MASK;
    }

    private static int lookupHeight(AtomicLongArray table, int tag, int x, int z) {
        if (!inCacheRange(x, z)) return Integer.MIN_VALUE;
        long key = heightKey(tag, x, z);
        long entry = table.getOpaque(heightSlot(key));
        if ((entry & HEIGHT_KEY_MASK) == key) {
            int biased = (int) ((entry >>> 52) & 0x3FFL);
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

    /** Immutable-header cache entry for one 4x8x4 cell corner column, with lazy per-cell densities. */
    static final class CornerSlot {
        final int x, z;
        final boolean has2D;
        final double shiftX, shiftZ, cont, erosion, ridges, offset, factor, jaggedTerm;
        final int startCell;
        final double[] densities;
        volatile int airFrom = -1;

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

    /** Fast analytic smooth height (no 3D noise), cached in the primitive {@link #smoothHeights} table. */
    int farHeightSmooth(int x, int z) {
        int cached = lookupHeight(smoothHeights, 0, x, z);
        if (cached != Integer.MIN_VALUE) return cached;
        CompiledOverworld c = this.compiled;
        int found;
        if (c != null) {
            double sx = c.shiftX(x, z), sz = c.shiftZ(x, z);
            double cont = c.cont(x, z, sx, sz), ero = c.erosion(x, z, sx, sz), rid = c.ridges(x, z, sx, sz);
            float fc = (float) cont, fe = (float) ero, fw = (float) rid, fpv = CompiledOverworld.peaksAndValleys(rid);
            double off = c.offset(fc, fe, fw, fpv);
            double fac = c.factor(fc, fe, fw, fpv);
            double jag = c.jaggedTerm(x, z, fc, fe, fw, fpv);
            found = analyticSmoothHeight(off, fac, jag);
        } else {
            found = farHeightFallback(x, z, true);
        }
        storeHeight(smoothHeights, 0, x, z, found);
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
     * levels 3 and 4, cached per column in primitive lock-free tables.
     */
    int farHeight(int x, int z, int level) {
        if (level >= OverworldGenerator.SMOOTH_LEVEL) return farHeightSmooth(x, z);
        int tag = (BAND_LIMIT && level == 4) ? 2 : 1;
        int cached = lookupHeight(farHeights, tag, x, z);
        if (cached != Integer.MIN_VALUE) return cached;
        CompiledOverworld c = this.compiled;
        int found;
        if (c != null) {
            double sx = c.shiftX(x, z), sz = c.shiftZ(x, z);
            double cont = c.cont(x, z, sx, sz), ero = c.erosion(x, z, sx, sz), rid = c.ridges(x, z, sx, sz);
            float fc = (float) cont, fe = (float) ero, fw = (float) rid, fpv = CompiledOverworld.peaksAndValleys(rid);
            double off = c.offset(fc, fe, fw, fpv);
            double fac = c.factor(fc, fe, fw, fpv);
            double jag = c.jaggedTerm(x, z, fc, fe, fw, fpv);
            found = farHeight3DCompiled(c, x, z, level, off, fac, jag);
        } else {
            found = farHeightFallback(x, z, false);
        }
        storeHeight(farHeights, tag, x, z, found);
        return found;
    }

    private int farHeight3DCompiled(CompiledOverworld c, int x, int z, int level, double offset, double factor, double jaggedTerm) {
        int limitOcts = !BAND_LIMIT ? 16 : level >= 4 ? 6 : 8;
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

    // Fused height + biome sampling for batch farGrid ---------------------------------------------

    /**
     * Fused smooth height + biome evaluation at {@code (x, z)} in a single 2D noise pass.
     * Stores height in {@code outHeight[0]} and returns the resolved biome at {@code max(height, sea)}.
     */
    Holder<Biome> sampleSmoothAndBiome(int x, int z, int sea, int[] outHeight) {
        CompiledOverworld c = this.compiled;
        if (c == null || ((x | z) & 3) != 0) {
            int h = farHeightSmooth(x, z);
            outHeight[0] = h;
            return biome(x, Math.max(h, sea), z);
        }
        int cachedH = lookupHeight(smoothHeights, 0, x, z);
        if (cachedH != Integer.MIN_VALUE) {
            outHeight[0] = cachedH;
            return biome(x, Math.max(cachedH, sea), z);
        }
        double sx = c.shiftX(x, z), sz = c.shiftZ(x, z);
        double cont = c.cont(x, z, sx, sz), ero = c.erosion(x, z, sx, sz), rid = c.ridges(x, z, sx, sz);
        float fc = (float) cont, fe = (float) ero, fw = (float) rid, fpv = CompiledOverworld.peaksAndValleys(rid);
        double off = c.offset(fc, fe, fw, fpv);
        double fac = c.factor(fc, fe, fw, fpv);
        double jag = c.jaggedTerm(x, z, fc, fe, fw, fpv);
        int h = analyticSmoothHeight(off, fac, jag);
        storeHeight(smoothHeights, 0, x, z, h);
        outHeight[0] = h;
        return biomeWith2D(c, x, Math.max(h, sea), z, sx, sz, cont, ero, rid, off);
    }

    /**
     * Fused centre height + biome evaluation for multisampled far levels (L5–L8) whose diagonal corners
     * {@code a, b} are already known. Writes the centre height to {@code outCentre[0]}.
     */
    Holder<Biome> sampleMultisampleAndBiome(int x, int z, int level, boolean smooth, int a, int b, int sea, int[] outCentre) {
        CompiledOverworld c = this.compiled;
        if (c == null || ((x | z) & 3) != 0) {
            int centre = smooth ? farHeightSmooth(x, z) : farHeight(x, z, level);
            outCentre[0] = centre;
            boolean wet = (centre < sea ? 1 : 0) + (a < sea ? 1 : 0) + (b < sea ? 1 : 0) >= 2;
            return biome(x, wet ? sea : Math.max(centre, sea), z);
        }
        int tag = smooth ? 0 : (BAND_LIMIT && level == 4) ? 2 : 1;
        int cachedH = lookupHeight(smooth ? smoothHeights : farHeights, tag, x, z);
        if (cachedH != Integer.MIN_VALUE) {
            outCentre[0] = cachedH;
            boolean wet = (cachedH < sea ? 1 : 0) + (a < sea ? 1 : 0) + (b < sea ? 1 : 0) >= 2;
            return biome(x, wet ? sea : Math.max(cachedH, sea), z);
        }
        double sx = c.shiftX(x, z), sz = c.shiftZ(x, z);
        double cont = c.cont(x, z, sx, sz), ero = c.erosion(x, z, sx, sz), rid = c.ridges(x, z, sx, sz);
        float fc = (float) cont, fe = (float) ero, fw = (float) rid, fpv = CompiledOverworld.peaksAndValleys(rid);
        double off = c.offset(fc, fe, fw, fpv);
        double fac = c.factor(fc, fe, fw, fpv);
        double jag = c.jaggedTerm(x, z, fc, fe, fw, fpv);
        int centre = smooth ? analyticSmoothHeight(off, fac, jag) : farHeight3DCompiled(c, x, z, level, off, fac, jag);
        storeHeight(smooth ? smoothHeights : farHeights, tag, x, z, centre);
        outCentre[0] = centre;
        boolean wet = (centre < sea ? 1 : 0) + (a < sea ? 1 : 0) + (b < sea ? 1 : 0) >= 2;
        return biomeWith2D(c, x, wet ? sea : Math.max(centre, sea), z, sx, sz, cont, ero, rid, off);
    }

    /**
     * Fused 3D far height + biome evaluation for levels 3 and 4 at {@code (x, z)}.
     * Writes height to {@code outHeight[0]} and returns the resolved biome at {@code max(height, sea)}.
     */
    Holder<Biome> sampleFar3DAndBiome(int x, int z, int level, int sea, int[] outHeight) {
        CompiledOverworld c = this.compiled;
        if (c == null || ((x | z) & 3) != 0) {
            int h = farHeight(x, z, level);
            outHeight[0] = h;
            return biome(x, Math.max(h, sea), z);
        }
        int tag = (BAND_LIMIT && level == 4) ? 2 : 1;
        int cachedH = lookupHeight(farHeights, tag, x, z);
        if (cachedH != Integer.MIN_VALUE) {
            outHeight[0] = cachedH;
            return biome(x, Math.max(cachedH, sea), z);
        }
        double sx = c.shiftX(x, z), sz = c.shiftZ(x, z);
        double cont = c.cont(x, z, sx, sz), ero = c.erosion(x, z, sx, sz), rid = c.ridges(x, z, sx, sz);
        float fc = (float) cont, fe = (float) ero, fw = (float) rid, fpv = CompiledOverworld.peaksAndValleys(rid);
        double off = c.offset(fc, fe, fw, fpv);
        double fac = c.factor(fc, fe, fw, fpv);
        double jag = c.jaggedTerm(x, z, fc, fe, fw, fpv);
        int h = farHeight3DCompiled(c, x, z, level, off, fac, jag);
        storeHeight(farHeights, tag, x, z, h);
        outHeight[0] = h;
        return biomeWith2D(c, x, Math.max(h, sea), z, sx, sz, cont, ero, rid, off);
    }

    /** Biome at {@code (corner.x, y, corner.z)}, reusing the 2D climate already cached on {@code corner}. */
    Holder<Biome> biomeFromCorner(CornerSlot corner, int y) {
        CompiledOverworld c = this.compiled;
        if (c != null && corner.has2D) {
            return biomeWith2D(c, corner.x, y, corner.z, corner.shiftX, corner.shiftZ, corner.cont, corner.erosion, corner.ridges, corner.offset);
        }
        return biome(corner.x, y, corner.z);
    }

    // Biomes --------------------------------------------------------------------------------------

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
            double sx, sz, cont, ero, rid, off;
            if (cs != null && cs.x == bx && cs.z == bz && cs.has2D) {
                sx = cs.shiftX; sz = cs.shiftZ; cont = cs.cont; ero = cs.erosion; rid = cs.ridges; off = cs.offset;
            } else {
                sx = c.shiftX(bx, bz); sz = c.shiftZ(bx, bz);
                cont = c.cont(bx, bz, sx, sz); ero = c.erosion(bx, bz, sx, sz); rid = c.ridges(bx, bz, sx, sz);
                off = c.offset((float) cont, (float) ero, (float) rid, CompiledOverworld.peaksAndValleys(rid));
            }
            resolved = lookupBiomeWith2D(c, bx, QuartPos.toBlock(qy), bz, sx, sz, cont, ero, rid, off);
        } else {
            Holder<Biome> raw = biomes.getNoiseBiome(qx, qy, qz, climate);
            for (int up = 1; up <= 8 && isCaveRaw(raw); up++) raw = biomes.getNoiseBiome(qx, qy + up * 2, qz, climate);
            resolved = resolveBiome(raw);
        }
        biomeCache.setRelease(slot, new BiomeSlot(key, resolved));
        return resolved;
    }

    /** Looks up and caches the biome at {@code (bx, y, bz)} where {@code bx, bz} are quart-aligned (multiples of 4). */
    private Holder<Biome> biomeWith2D(CompiledOverworld c, int bx, int y, int bz,
                                      double sx, double sz, double cont, double ero, double rid, double off) {
        int qx = bx >> 2, qy = QuartPos.fromBlock(y), qz = bz >> 2;
        long key = SectionPos.asLong(qx, qy, qz);
        int slot = (int) HashCommon.mix(key) & BIOME_MASK;
        BiomeSlot cached = biomeCache.getAcquire(slot);
        if (cached != null && cached.key == key) return cached.biome;
        Holder<Biome> resolved = lookupBiomeWith2D(c, bx, QuartPos.toBlock(qy), bz, sx, sz, cont, ero, rid, off);
        biomeCache.setRelease(slot, new BiomeSlot(key, resolved));
        return resolved;
    }

    private Holder<Biome> lookupBiomeWith2D(CompiledOverworld c, int bx, int by, int bz,
                                            double sx, double sz, double cont, double ero, double rid, double off) {
        long tq = Climate.quantizeCoord((float) c.temp(bx, bz, sx, sz));
        long hq = Climate.quantizeCoord((float) c.veg(bx, bz, sx, sz));
        long cq = Climate.quantizeCoord((float) cont);
        long eq = Climate.quantizeCoord((float) ero);
        long wq = Climate.quantizeCoord((float) rid);
        long dq = Climate.quantizeCoord((float) (Mth.clampedMap((double) by, -64.0, 320.0, 1.5, -1.5) + off));
        Holder<Biome> raw = biomes.getNoiseBiome(new Climate.TargetPoint(tq, hq, cq, eq, dq, wq));
        for (int up = 1; up <= 8 && isCaveRaw(raw); up++) {
            long raisedDepth = Climate.quantizeCoord((float) (Mth.clampedMap((double) (by + up * 8), -64.0, 320.0, 1.5, -1.5) + off));
            raw = biomes.getNoiseBiome(new Climate.TargetPoint(tq, hq, cq, eq, raisedDepth, wq));
        }
        return resolveBiome(raw);
    }

    private boolean isCaveRaw(Holder<Biome> b) {
        return b == rawLush || b == rawDripstone || b == rawDeepDark;
    }

    private Holder<Biome> resolveBiome(Holder<Biome> source) {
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
            while (function.getClass().isRecord()) {
                RecordComponent[] parts = function.getClass().getRecordComponents();
                if (parts.length != 1 || !Holder.class.isAssignableFrom(parts[0].getType())) break;
                Method read = parts[0].getAccessor();
                read.setAccessible(true);
                function = (DensityFunction) ((Holder<?>) read.invoke(function)).value();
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
     * Inline Perlin octave matching {@link ImprovedNoise} bit-for-bit, with doubled permutation table,
     * branchless gradient dot product, and precomputed {@code y=0} and {@code z=0} 2D slices.
     */
    private static final class FastOctave {
        private static final Field PERM_FIELD = findField(ImprovedNoise.class, byte[].class);

        final int[] perm;
        final double xo, yo, zo;
        final int pY0, pY1;
        final double dy0, dy1, sy0;
        final int pZ0, pZ1;
        final double dz0, dz1, sz0;

        private FastOctave(ImprovedNoise noise, byte[] rawP) {
            this.xo = noise.xo;
            this.yo = noise.yo;
            this.zo = noise.zo;
            this.perm = new int[512];
            for (int i = 0; i < 256; i++) {
                int v = rawP[i] & 0xFF;
                perm[i] = v;
                perm[i + 256] = v;
            }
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
        }

        @Nullable static FastOctave of(@Nullable ImprovedNoise noise) throws ReflectiveOperationException {
            if (noise == null || PERM_FIELD == null) return null;
            return new FastOctave(noise, (byte[]) PERM_FIELD.get(noise));
        }

        @Nullable private static Field findField(Class<?> owner, Class<?> type) {
            for (Field f : owner.getDeclaredFields()) {
                if (f.getType() == type && !Modifier.isStatic(f.getModifiers())) {
                    f.setAccessible(true);
                    return f;
                }
            }
            return null;
        }

        private static double wrap(double v) {
            return (v > -16777216.0 && v < 16777216.0) ? v : PerlinNoise.wrap(v);
        }

        private static double gradDot(int g, double x, double y, double z) {
            return switch (g & 15) {
                case 0, 12 -> x + y;
                case 1, 14 -> -x + y;
                case 2 -> x - y;
                case 3 -> -x - y;
                case 4 -> x + z;
                case 5 -> -x + z;
                case 6 -> x - z;
                case 7 -> -x - z;
                case 8 -> y + z;
                case 9, 13 -> -y + z;
                case 10 -> y - z;
                case 11, 15 -> -y - z;
                default -> 0.0;
            };
        }

        /** Exact match to {@code ImprovedNoise.noise(x, 0.0, z, 0.0, 0.0)}. */
        double noiseXZ(double x, double z) {
            double d0 = x + xo;
            double d2 = z + zo;
            int i = (int) d0; if (d0 < i) i--;
            int k = (int) d2; if (d2 < k) k--;
            double dx = d0 - i, dz = d2 - k;
            int ix = i & 255, kz = k & 255;
            int[] p = this.perm;
            int pi = p[ix], pj = p[ix + 1];
            int k0 = p[pi + pY0], l0 = p[pi + pY1];
            int i1 = p[pj + pY0], j1 = p[pj + pY1];
            double dx1 = dx - 1.0, dz1 = dz - 1.0;
            double c0 = gradDot(p[k0 + kz], dx, dy0, dz);
            double c1 = gradDot(p[i1 + kz], dx1, dy0, dz);
            double c2 = gradDot(p[l0 + kz], dx, dy1, dz);
            double c3 = gradDot(p[j1 + kz], dx1, dy1, dz);
            double c4 = gradDot(p[k0 + kz + 1], dx, dy0, dz1);
            double c5 = gradDot(p[i1 + kz + 1], dx1, dy0, dz1);
            double c6 = gradDot(p[l0 + kz + 1], dx, dy1, dz1);
            double c7 = gradDot(p[j1 + kz + 1], dx1, dy1, dz1);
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

        /** Exact match to {@code ImprovedNoise.noise(x, y, 0.0, 0.0, 0.0)} (used by ShiftB). */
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
            double c0 = gradDot(p[k0 + pZ0], dx, dy, dz0);
            double c1 = gradDot(p[i1 + pZ0], dx1, dy, dz0);
            double c2 = gradDot(p[l0 + pZ0], dx, dy1, dz0);
            double c3 = gradDot(p[j1 + pZ0], dx1, dy1, dz0);
            double c4 = gradDot(p[k0 + pZ1], dx, dy, dz1);
            double c5 = gradDot(p[i1 + pZ1], dx1, dy, dz1);
            double c6 = gradDot(p[l0 + pZ1], dx, dy1, dz1);
            double c7 = gradDot(p[j1 + pZ1], dx1, dy1, dz1);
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

        /** Exact match to {@code ImprovedNoise.noise(x, y, z, yScale, yMax)}. */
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
            double c0 = gradDot(p[k0 + kz], dx, wy, dz);
            double c1 = gradDot(p[i1 + kz], dx1, wy, dz);
            double c2 = gradDot(p[l0 + kz], dx, wy1, dz);
            double c3 = gradDot(p[j1 + kz], dx1, wy1, dz);
            double c4 = gradDot(p[k0 + kz + 1], dx, wy, dz1);
            double c5 = gradDot(p[i1 + kz + 1], dx1, wy, dz1);
            double c6 = gradDot(p[l0 + kz + 1], dx, wy1, dz1);
            double c7 = gradDot(p[j1 + kz + 1], dx1, wy1, dz1);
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

    /** Compacted non-zero octaves of a {@link NormalNoise} for zero-overhead 2D sampling. */
    private static final class FastNormalNoise {
        private static final double INPUT_FACTOR = 1.0181268882175227;
        final FastOctave[] firstOcts, secondOcts;
        final double[] firstFreq, firstWeight, secondFreq, secondWeight;
        final double valueFactor;

        private FastNormalNoise(FastOctave[] firstOcts, double[] firstFreq, double[] firstWeight,
                                FastOctave[] secondOcts, double[] secondFreq, double[] secondWeight, double valueFactor) {
            this.firstOcts = firstOcts; this.firstFreq = firstFreq; this.firstWeight = firstWeight;
            this.secondOcts = secondOcts; this.secondFreq = secondFreq; this.secondWeight = secondWeight;
            this.valueFactor = valueFactor;
        }

        @Nullable static FastNormalNoise of(NormalNoise noise) {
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
                List<FastOctave> fo = new ArrayList<>(), so = new ArrayList<>();
                List<Double> ff = new ArrayList<>(), fw = new ArrayList<>(), sf = new ArrayList<>(), sw = new ArrayList<>();
                double d1 = lowestFreq, d2 = lowestVal;
                for (int i = 0; i < n; i++) {
                    double amp = amps.getDouble(i);
                    if (amp != 0.0) {
                        FastOctave o1 = FastOctave.of(first.getOctaveNoise(n - 1 - i));
                        FastOctave o2 = FastOctave.of(second.getOctaveNoise(n - 1 - i));
                        if (o1 == null || o2 == null) return null;
                        fo.add(o1); ff.add(d1); fw.add(amp * d2);
                        so.add(o2); sf.add(d1); sw.add(amp * d2);
                    }
                    d1 *= 2.0;
                    d2 /= 2.0;
                }
                FastNormalNoise fast = new FastNormalNoise(
                        fo.toArray(FastOctave[]::new), toArray(ff), toArray(fw),
                        so.toArray(FastOctave[]::new), toArray(sf), toArray(sw), valueFactor);
                // Verify both XZ (y=0) and XY (z=0) slices against NormalNoise.getValue.
                for (double[] p : new double[][] {{0.0, 0.0}, {123.45, -678.9}, {-9999.25, 4321.75}}) {
                    if (Math.abs(fast.sampleXZ(p[0], p[1]) - noise.getValue(p[0], 0.0, p[1])) > 1e-11) return null;
                    if (Math.abs(fast.sampleXY(p[0], p[1]) - noise.getValue(p[0], p[1], 0.0)) > 1e-11) return null;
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

        double sampleXZ(double x, double z) {
            double s1 = 0.0;
            for (int i = 0; i < firstOcts.length; i++) {
                double f = firstFreq[i];
                s1 += firstOcts[i].noiseXZ(FastOctave.wrap(x * f), FastOctave.wrap(z * f)) * firstWeight[i];
            }
            double sx = x * INPUT_FACTOR, sz = z * INPUT_FACTOR, s2 = 0.0;
            for (int i = 0; i < secondOcts.length; i++) {
                double f = secondFreq[i];
                s2 += secondOcts[i].noiseXZ(FastOctave.wrap(sx * f), FastOctave.wrap(sz * f)) * secondWeight[i];
            }
            return (s1 + s2) * valueFactor;
        }

        double sampleXY(double x, double y) {
            double s1 = 0.0;
            for (int i = 0; i < firstOcts.length; i++) {
                double f = firstFreq[i];
                s1 += firstOcts[i].noiseXY(FastOctave.wrap(x * f), FastOctave.wrap(y * f)) * firstWeight[i];
            }
            double sx = x * INPUT_FACTOR, sy = y * INPUT_FACTOR, s2 = 0.0;
            for (int i = 0; i < secondOcts.length; i++) {
                double f = secondFreq[i];
                s2 += secondOcts[i].noiseXY(FastOctave.wrap(sx * f), FastOctave.wrap(sy * f)) * secondWeight[i];
            }
            return (s1 + s2) * valueFactor;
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

        @Nullable static CompiledSpline compile(CubicSpline<DensityFunctions.Spline.Point, DensityFunctions.Spline.Coordinate> spline) {
            if (spline instanceof CubicSpline.Constant<?, ?> c) return new CompiledSpline(c.value());
            if (!(spline instanceof CubicSpline.Multipoint<DensityFunctions.Spline.Point, DensityFunctions.Spline.Coordinate> mp)) return null;
            Optional<ResourceKey<DensityFunction>> keyOpt = mp.coordinate().function().unwrapKey();
            if (keyOpt.isEmpty()) return null;
            ResourceKey<DensityFunction> key = keyOpt.get();
            int coord;
            if (key.equals(NoiseRouterData.CONTINENTS) || key.equals(NoiseRouterData.CONTINENTS_LARGE)) coord = 0;
            else if (key.equals(NoiseRouterData.EROSION) || key.equals(NoiseRouterData.EROSION_LARGE)) coord = 1;
            else if (key.equals(NoiseRouterData.RIDGES)) coord = 2;
            else if (key.equals(NoiseRouterData.RIDGES_FOLDED)) coord = 3;
            else return null;
            List<CubicSpline<DensityFunctions.Spline.Point, DensityFunctions.Spline.Coordinate>> rawVals = mp.values();
            CompiledSpline[] vals = new CompiledSpline[rawVals.size()];
            for (int i = 0; i < vals.length; i++) {
                vals[i] = compile(rawVals.get(i));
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
                for (int i = 0; i < 8; i++) mainOcts[i] = FastOctave.of(mainPerlin.getOctaveNoise(i));
                FastOctave[] limA = new FastOctave[16], limB = new FastOctave[16];
                for (int k = 0; k < 16; k++) {
                    limA[k] = FastOctave.of(limits.get(0).getOctaveNoise(15 - k));
                    limB[k] = FastOctave.of(limits.get(1).getOctaveNoise(15 - k));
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
         * Band-limited 3D evaluation for far levels 3 and 4: evaluates only the top {@code limitOcts} limit octaves
         * and top {@code mainOcts} main octaves. When {@code signOnly} is true, returns {@link Double#NEGATIVE_INFINITY}
         * (proven air) or {@link Double#POSITIVE_INFINITY} (proven solid) as early as the upper/lower bounds settle the
         * sign; otherwise returns the exact band-limited slid density (never re-evaluating already-computed octaves).
         */
        double evalBandLimited(double base, int x, int y, int z, int limitOcts, int mainOcts, boolean signOnly) {
            int droppedWeight = (1 << (16 - limitOcts)) - 1;
            double bandMost = octaveMost * (65535 - droppedWeight) / 65536.0 * (1.0 + 1e-9) + 1e-9;
            if (signOnly) {
                if (slide(base + bandMost, y) <= 0.0) return Double.NEGATIVE_INFINITY;
                if (slide(base - bandMost, y) > 0.0) return Double.POSITIVE_INFINITY;
            }
            double d0 = x * xzMultiplier, d1 = y * yMultiplier, d2 = z * xzMultiplier;
            double minHi = 0.0, maxHi = 0.0;
            int done = 0;
            if (signOnly) {
                int probe = Math.min(3, limitOcts);
                for (int k = 0; k < probe; k++) {
                    double d11 = D11[k], inv = INV_D11[k];
                    double wx = FastOctave.wrap(d0 * d11), wy = FastOctave.wrap(d1 * d11), wz = FastOctave.wrap(d2 * d11);
                    double ys = smear * d11, ym = d1 * d11;
                    FastOctave oMin = minOcts[k], oMax = maxOcts[k];
                    if (oMin != null) minHi += oMin.noise3D(wx, wy, wz, ys, ym) * inv;
                    if (oMax != null) maxHi += oMax.noise3D(wx, wy, wz, ys, ym) * inv;
                    done = k + 1;
                    double rem = octaveMost * ((1 << (15 - k)) - (1 << (16 - limitOcts)));
                    double upper = (Math.max(minHi, maxHi) + rem) / 65536.0;
                    if (slide(base + upper + Math.abs(upper) * 1e-9 + 1e-9, y) <= 0.0) return Double.NEGATIVE_INFINITY;
                    double lower = (Math.min(minHi, maxHi) - rem) / 65536.0;
                    if (slide(base + lower - Math.abs(lower) * 1e-9 - 1e-9, y) > 0.0) return Double.POSITIVE_INFINITY;
                }
            }
            double blend = evalMain(d0, d1, d2, mainOcts);
            double remAfter = done > 0 ? octaveMost * ((1 << (16 - done)) - (1 << (16 - limitOcts))) : 0.0;
            if (blend <= 0.0) {
                if (signOnly && done > 0) {
                    double upper = (minHi + remAfter) / 65536.0;
                    if (slide(base + upper + Math.abs(upper) * 1e-9 + 1e-9, y) <= 0.0) return Double.NEGATIVE_INFINITY;
                    double lower = (minHi - remAfter) / 65536.0;
                    if (slide(base + lower - Math.abs(lower) * 1e-9 - 1e-9, y) > 0.0) return Double.POSITIVE_INFINITY;
                }
                double sum = minHi;
                for (int k = done; k < limitOcts; k++) {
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
                if (signOnly && done > 0) {
                    double upper = (maxHi + remAfter) / 65536.0;
                    if (slide(base + upper + Math.abs(upper) * 1e-9 + 1e-9, y) <= 0.0) return Double.NEGATIVE_INFINITY;
                    double lower = (maxHi - remAfter) / 65536.0;
                    if (slide(base + lower - Math.abs(lower) * 1e-9 - 1e-9, y) > 0.0) return Double.POSITIVE_INFINITY;
                }
                double sum = maxHi;
                for (int k = done; k < limitOcts; k++) {
                    FastOctave o = maxOcts[k];
                    if (o != null) {
                        double d11 = D11[k];
                        sum += o.noise3D(FastOctave.wrap(d0 * d11), FastOctave.wrap(d1 * d11),
                                FastOctave.wrap(d2 * d11), smear * d11, d1 * d11) * INV_D11[k];
                    }
                }
                return slide(base + sum / 65536.0, y);
            }
            if (signOnly && done > 0) {
                double blendedHi = Mth.lerp(blend, minHi, maxHi);
                double upper = (blendedHi + remAfter) / 65536.0;
                if (slide(base + upper + Math.abs(upper) * 1e-9 + 1e-9, y) <= 0.0) return Double.NEGATIVE_INFINITY;
                double lower = (blendedHi - remAfter) / 65536.0;
                if (slide(base + lower - Math.abs(lower) * 1e-9 - 1e-9, y) > 0.0) return Double.POSITIVE_INFINITY;
            }
            double minSum = minHi, maxSum = maxHi;
            for (int k = done; k < limitOcts; k++) {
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
        }

        double shiftX(int x, int z) { return shift.sampleXZ(x * 0.25, z * 0.25) * 4.0; }
        double shiftZ(int x, int z) { return shift.sampleXY(z * 0.25, x * 0.25) * 4.0; }
        double temp(int x, int z, double sx, double sz) { return temp.sampleXZ(x * tempScale + sx, z * tempScale + sz); }
        double veg(int x, int z, double sx, double sz) { return veg.sampleXZ(x * vegScale + sx, z * vegScale + sz); }
        double cont(int x, int z, double sx, double sz) { return cont.sampleXZ(x * contScale + sx, z * contScale + sz); }
        double erosion(int x, int z, double sx, double sz) { return erosion.sampleXZ(x * erosionScale + sx, z * erosionScale + sz); }
        double ridges(int x, int z, double sx, double sz) { return ridges.sampleXZ(x * ridgesScale + sx, z * ridgesScale + sz); }

        static float peaksAndValleys(double r) {
            return (float) ((Math.abs(Math.abs(r) - 0.6666666666666666) - 0.3333333333333333) * -3.0);
        }

        double offset(float c, float e, float w, float pv) { return (double) offsetSpline.eval(c, e, w, pv) + offsetBias; }
        double factor(float c, float e, float w, float pv) { return (double) factorSpline.eval(c, e, w, pv); }

        double jaggedTerm(int x, int z, float c, float e, float w, float pv) {
            float jag = jaggedSpline.eval(c, e, w, pv);
            if (jag == 0.0F) return 0.0;
            double v = jagged.sampleXZ(x * jaggedScale, z * jaggedScale);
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

        // Structural AST inspection (100% mapping-independent via registry codec keys & record component types) ---

        @Nullable private static String typePath(DensityFunction f) {
            try {
                ResourceLocation id = BuiltInRegistries.DENSITY_FUNCTION_TYPE.getKey(f.codec().codec());
                return id != null && id.getNamespace().equals("minecraft") ? id.getPath() : null;
            } catch (RuntimeException ignored) {
                return null;
            }
        }

        private static DensityFunction unwrap(DensityFunction f) {
            while (true) {
                if (f instanceof DensityFunctions.HolderHolder h) f = h.function().value();
                else if (f instanceof DensityFunctions.MarkerOrMarked m) f = m.wrapped();
                else return f;
            }
        }

        /** Extracts record components by type. */
        private record Parts(List<DensityFunction> fns, List<Double> doubles, List<Integer> ints,
                             @Nullable DensityFunction.NoiseHolder noise) {}

        @Nullable private static Parts parts(DensityFunction f) throws ReflectiveOperationException {
            Class<?> cls = f.getClass();
            if (!cls.isRecord()) return null;
            List<DensityFunction> fns = new ArrayList<>();
            List<Double> doubles = new ArrayList<>();
            List<Integer> ints = new ArrayList<>();
            DensityFunction.NoiseHolder noise = null;
            for (RecordComponent rc : cls.getRecordComponents()) {
                Method acc = rc.getAccessor();
                acc.setAccessible(true);
                Class<?> t = rc.getType();
                if (DensityFunction.class.isAssignableFrom(t)) fns.add((DensityFunction) acc.invoke(f));
                else if (t == double.class) doubles.add((Double) acc.invoke(f));
                else if (t == int.class) ints.add((Integer) acc.invoke(f));
                else if (t == DensityFunction.NoiseHolder.class) noise = (DensityFunction.NoiseHolder) acc.invoke(f);
            }
            return new Parts(fns, doubles, ints, noise);
        }

        @Nullable private static Double constantValue(DensityFunction f) throws ReflectiveOperationException {
            f = unwrap(f);
            if (!"constant".equals(typePath(f))) return null;
            Parts p = parts(f);
            return p != null && p.doubles.size() == 1 ? p.doubles.get(0) : null;
        }

        /** Matches MulOrAdd(op, input, min, max, arg) returning (input, arg), or null. */
        private record ConstOp(DensityFunction input, double arg) {}

        @Nullable private static ConstOp matchConstOp(DensityFunction f, String op) throws ReflectiveOperationException {
            f = unwrap(f);
            if (!op.equals(typePath(f))) return null;
            Parts p = parts(f);
            if (p != null && p.fns.size() == 1 && p.doubles.size() == 3) {
                return new ConstOp(p.fns.get(0), p.doubles.get(2));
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
                    DensityFunction other = "blend_alpha".equals(typePath(unwrap(mul[0]))) ? mul[1]
                            : "blend_alpha".equals(typePath(unwrap(mul[1]))) ? mul[0] : null;
                    if (other != null) {
                        ConstOp innerAdd = matchConstOp(other, "add");
                        if (innerAdd != null && Math.abs(innerAdd.arg + c) < 1e-12) return unwrap(innerAdd.input);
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
                    boolean hasBlendOffset = "blend_offset".equals(typePath(unwrap(t0[0]))) || "blend_offset".equals(typePath(unwrap(t0[1])));
                    if (!hasBlendOffset) continue;
                    if ("blend_alpha".equals(typePath(unwrap(t1[0])))) return unwrap(t1[1]);
                    if ("blend_alpha".equals(typePath(unwrap(t1[1])))) return unwrap(t1[0]);
                }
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
                ShiftedSpec vegSpec = extractShifted2D(router.vegetation());
                ShiftedSpec contSpec = extractShifted2D(router.continents());
                ShiftedSpec eroSpec = extractShifted2D(router.erosion());
                ShiftedSpec ridSpec = extractShifted2D(router.ridges());
                if (tempSpec == null || vegSpec == null || contSpec == null || eroSpec == null || ridSpec == null) return null;
                ResourceKey<NormalNoise.NoiseParameters> shiftKey = tempSpec.shiftKey;
                if (!vegSpec.shiftKey.equals(shiftKey) || !contSpec.shiftKey.equals(shiftKey)
                        || !eroSpec.shiftKey.equals(shiftKey) || !ridSpec.shiftKey.equals(shiftKey)) return null;

                // 2. Inspect ground = mul(4.0, quarterNegative(mul(add(depth, jaggedMul), factor))).
                ConstOp mul4 = matchConstOp(sum.ground, "mul");
                if (mul4 == null || mul4.arg != 4.0) return null;
                DensityFunction qn = unwrap(mul4.input);
                if (!"quarter_negative".equals(typePath(qn))) return null;
                Parts qnParts = parts(qn);
                if (qnParts == null || qnParts.fns.size() != 1) return null;
                DensityFunction[] gradMul = matchBinary(qnParts.fns.get(0), "mul");
                if (gradMul == null) return null;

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
                if (factorRaw == null || depthPlusJag == null) return null;
                DensityFunctions.Spline factorSplineDf = (DensityFunctions.Spline) factorRaw;
                if (factorSplineDf.minValue() <= 0.0) return null;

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
                        DensityFunction yg = unwrap(depthAdd[j]);
                        if ("y_clamped_gradient".equals(typePath(yg))) {
                            Parts yp = parts(yg);
                            if (yp != null && yp.ints.size() == 2 && yp.doubles.size() == 2
                                    && yp.ints.get(0) == -64 && yp.ints.get(1) == 320
                                    && yp.doubles.get(0) == 1.5 && yp.doubles.get(1) == -1.5) {
                                offsetCand = unwrapBlending(depthAdd[1 - j]);
                                break;
                            }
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
                if (offsetSplineDf == null || jaggedSplineDf == null || jaggedNoiseKey == null) return null;

                // 3. Compile splines, 2D noises, and 3D blended noise.
                CompiledSpline offSpline = CompiledSpline.compile(offsetSplineDf.spline());
                CompiledSpline facSpline = CompiledSpline.compile(factorSplineDf.spline());
                CompiledSpline jagSpline = CompiledSpline.compile(jaggedSplineDf.spline());
                if (offSpline == null || facSpline == null || jagSpline == null) return null;

                FastNormalNoise fShift = FastNormalNoise.of(state.getOrCreateNoise(shiftKey));
                FastNormalNoise fTemp = FastNormalNoise.of(state.getOrCreateNoise(tempSpec.noiseKey));
                FastNormalNoise fVeg = FastNormalNoise.of(state.getOrCreateNoise(vegSpec.noiseKey));
                FastNormalNoise fCont = FastNormalNoise.of(state.getOrCreateNoise(contSpec.noiseKey));
                FastNormalNoise fEro = FastNormalNoise.of(state.getOrCreateNoise(eroSpec.noiseKey));
                FastNormalNoise fRid = FastNormalNoise.of(state.getOrCreateNoise(ridSpec.noiseKey));
                FastNormalNoise fJag = FastNormalNoise.of(state.getOrCreateNoise(jaggedNoiseKey));
                FastBlendedNoise fBlended = FastBlendedNoise.of(wiredBlended, sum);
                if (fShift == null || fTemp == null || fVeg == null || fCont == null
                        || fEro == null || fRid == null || fJag == null || fBlended == null) return null;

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
                    if (Math.abs(compiled.groundAt(px, py, pz) - wiredGround.compute(ctx)) > 1e-5) return null;
                    if (Math.abs(compiled.depthAt(px, py, pz) - wiredDepth.compute(ctx)) > 1e-5) return null;
                    int qx = QuartPos.fromBlock(px), qy = QuartPos.fromBlock(py), qz = QuartPos.fromBlock(pz);
                    if (!compiled.targetPoint(qx, qy, qz).equals(wiredClimate.sample(qx, qy, qz))) return null;
                }
                return compiled;
            } catch (ReflectiveOperationException | RuntimeException failure) {
                return null;
            }
        }
    }
}
