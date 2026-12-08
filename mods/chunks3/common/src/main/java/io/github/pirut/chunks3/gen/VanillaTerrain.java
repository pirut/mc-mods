package io.github.pirut.chunks3.gen;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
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
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.BlendedNoise;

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
    private final DensityFunction terrain, smooth, depth;
    /**
     * The terrain without its 3D noise where the terrain is exactly their sum (as vanilla's is), and the most that
     * noise can ever add; null where a data pack builds it another way. See {@link #airFrom}.
     */
    @javax.annotation.Nullable private final DensityFunction ground;
    private final double noiseMost;
    /** The 3D noise's largest octaves, read to bound it closer where the whole bound cannot tell; null where they could not be reached. */
    @javax.annotation.Nullable private final Octaves octaves;
    @javax.annotation.Nullable private final BlendedNoise noise;
    /**
     * Skips the cells of air a height read can prove empty without reading vanilla's 3D noise there;
     * {@code -Dchunks3.gen.airBound=false} reads every cell from the top as before, for comparing. The same heights.
     */
    private static final boolean AIR_BOUND = !"false".equals(System.getProperty("chunks3.gen.airBound"));
    private final Climate.Sampler climate;
    private final MultiNoiseBiomeSource biomes;
    private final Registry<Biome> biomeRegistry;
    /** Densities at a cell corner column, by cell from the bottom, NaN until asked for. */
    private final ConcurrentHashMap<Long, double[]> corners = new ConcurrentHashMap<>();
    /** Far terrain's heights by column: far levels sample on nested grids, so one sample serves every coarser level too. */
    private final ConcurrentHashMap<Long, Integer> farHeights = new ConcurrentHashMap<>(), smoothHeights = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Holder<Biome>> biomeCache = new ConcurrentHashMap<>();

    /**
     * Vanilla's overworld for a seed, from the worldgen data in {@code lookup} (the server's registries, data
     * packs included). Biomes are handed out as {@code biomeRegistry}'s holders.
     */
    VanillaTerrain(HolderLookup.Provider lookup, Registry<Biome> biomeRegistry, long seed) { this(lookup, biomeRegistry, seed, AIR_BOUND); }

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
        if (airBound) LOGGER.info("Cubic terrain height reads: {}", ground == null ? "every cell (the terrain is not ground plus 3D noise)"
                : octaves == null ? "skip air by the noise's whole bound (its octaves could not be reached)" : "skip air by the noise's largest octaves");
        NoiseRouter router = settings.noiseRouter();
        this.depth = router.depth().mapAll(wiring);
        this.climate = new Climate.Sampler(router.temperature().mapAll(wiring), router.vegetation().mapAll(wiring),
                router.continents().mapAll(wiring), router.erosion().mapAll(wiring), depth, router.ridges().mapAll(wiring),
                state.sampler().spawnTarget());
        this.biomes = MultiNoiseBiomeSource.createFromPreset(lookup.lookupOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                .getOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD));
        this.biomeRegistry = biomeRegistry;
    }

    /**
     * Wires a density function to the world's noises as {@link RandomState} wires its router, and swaps
     * vanilla's per-chunk caches (which only work inside a noise chunk) for small per-thread ones.
     */
    private static final class Wiring implements DensityFunction.Visitor {
        private final RandomState state;
        private final PositionalRandomFactory random;
        private final Map<DensityFunction, DensityFunction> wired = new HashMap<>();
        /** The terrain's 3D noise as wired, for {@link Octaves}. */
        @javax.annotation.Nullable BlendedNoise noise;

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
            java.util.Arrays.fill(memo, Double.NaN);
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
        double top = Mth.clampedMap(y, TOP - 16, TOP, 1.0, 0.0);
        density = -0.078125 + top * (density + 0.078125);
        double bottom = Mth.clampedMap(y, MIN_Y, MIN_Y + 24, 0.0, 1.0);
        return 0.1171875 + bottom * (density - 0.1171875);
    }

    /** A column of densities by cell over vanilla's floor. */
    private interface Cells { double at(int cell); }

    /** Cells a height search steps at a time before it looks closer. */
    private static final int STRIDE = 4;

    /**
     * Where a column's search starts: vanilla's depth is 0 at its plain surface, before the mountains'
     * jaggedness and the 3D noise, and falls by 1 every 128 blocks up, so that surface is 128 times the depth
     * at Y 0. Read once per column from functions the terrain shares.
     */
    private int guessCell(int x, int z) {
        double surface = 128 * depth.compute(new DensityFunction.SinglePointContext(x, 0, z));
        return Mth.clamp((int) Math.floor((surface + CELL_HEIGHT - MIN_Y) / CELL_HEIGHT), 0, CELLS);
    }

    /**
     * The highest cell of a column with its density above zero: from the guess, {@link #STRIDE} cells at a
     * time up or down until the density changes sign, then cell by cell within that stride. A few reads where
     * a search from the top reads dozens, but it can stop on an overhang or ledge with land above it, so only
     * far terrain uses it; the near ground reads from the top. -1 where no cell is solid.
     */
    private static int topCell(Cells column, int guess) {
        int solid, air;
        if (column.at(guess) > 0) {
            solid = guess;
            air = Math.min(CELLS, guess + STRIDE);
            while (column.at(air) > 0) {
                if (air == CELLS) return CELLS;
                solid = air;
                air = Math.min(CELLS, air + STRIDE);
            }
        } else {
            // Start with the nearest cell: for ordinary slopes the depth estimate is within one cell.
            if (guess > 0 && column.at(guess - 1) > 0) return guess - 1;
            air = guess;
            solid = guess - STRIDE;
            while (true) {
                if (solid <= 0) { solid = 0; if (column.at(0) <= 0) return -1; break; }
                if (column.at(solid) > 0) break;
                air = solid;
                solid -= STRIDE;
            }
        }
        for (int cell = air - 1; cell > solid; cell--) if (column.at(cell) > 0) return cell;
        return solid;
    }

    /** The slid terrain density at a column, {@code cell} cells over vanilla's floor. */
    private double density(int x, int z, int cell) { return density(terrain, x, z, cell); }

    private static double density(DensityFunction function, int x, int z, int cell) {
        int y = MIN_Y + cell * CELL_HEIGHT;
        return slide(function.compute(new DensityFunction.SinglePointContext(x, y, z)), y);
    }

    /**
     * A terrain that is its ground (a function with none of vanilla's 3D noise in it) plus that noise, and the
     * most the noise can be. Vanilla's {@code sloped_cheese} is {@code add(ground, base_3d_noise)}; anything
     * else gives null and every cell is read.
     */
    private record Sum(DensityFunction ground, double noiseMost, double octaveMost, double xzMultiplier, double yMultiplier, double smear) {
        @javax.annotation.Nullable static Sum of(DensityFunction terrain) {
            try {
                DensityFunction root = held(terrain);
                Class<?> type = root.getClass();
                if (!type.isRecord()) return null;
                java.util.List<DensityFunction> arguments = new java.util.ArrayList<>();
                boolean add = false;
                for (java.lang.reflect.RecordComponent part : type.getRecordComponents()) {
                    java.lang.reflect.Method read = part.getAccessor();
                    read.setAccessible(true);
                    if (DensityFunction.class.isAssignableFrom(part.getType())) arguments.add((DensityFunction) read.invoke(root));
                    else if (part.getType().isEnum()) add = "ADD".equals(((Enum<?>) read.invoke(root)).name());
                }
                // Only the two-function sum computes exactly first + second.
                if (!add || arguments.size() != 2) return null;
                DensityFunction first = held(arguments.get(0)), second = held(arguments.get(1));
                if (first instanceof BlendedNoise == second instanceof BlendedNoise) return null;
                BlendedNoise noise = (BlendedNoise) (first instanceof BlendedNoise ? first : second);
                DensityFunction ground = first instanceof BlendedNoise ? second : first;
                int[] noises = new int[1];
                ground.mapAll(f -> { if (f instanceof BlendedNoise) noises[0]++; return f; });
                if (noises[0] != 0) return null;
                com.google.gson.JsonObject json = BlendedNoise.CODEC.codec().codec().encodeStart(com.mojang.serialization.JsonOps.INSTANCE, noise)
                        .result().orElseThrow().getAsJsonObject();
                double xzMultiplier = 684.412 * json.get("xz_scale").getAsDouble(), yMultiplier = 684.412 * json.get("y_scale").getAsDouble();
                double smear = yMultiplier * json.get("smear_scale_multiplier").getAsDouble();
                if (!(smear > 0 && smear < 1e6)) return null;
                return new Sum(ground, noiseMost(smear), octaveMost(smear), xzMultiplier, yMultiplier, smear);
            } catch (ReflectiveOperationException | RuntimeException failure) {
                return null;
            }
        }

        /** A function behind registry holders (records of one holder), as the router names its parts. */
        private static DensityFunction held(DensityFunction function) throws ReflectiveOperationException {
            while (function.getClass().isRecord()) {
                java.lang.reflect.RecordComponent[] parts = function.getClass().getRecordComponents();
                if (parts.length != 1 || !Holder.class.isAssignableFrom(parts[0].getType())) break;
                java.lang.reflect.Method read = parts[0].getAccessor();
                read.setAccessible(true);
                function = (DensityFunction) ((Holder<?>) read.invoke(function)).value();
            }
            return function;
        }

        /**
         * The most {@link BlendedNoise#compute} can return. It lies between its two limit noises, each sixteen
         * octaves of improved noise, octave {@code j} doubled {@code j} times, the sum over 512 and then 128. An
         * octave blends eight corner gradients by weights from 0 to 1, each gradient the sum of two of the
         * point's three offsets from its corner, with signs. The X and Z offsets are within 1; the Y offset
         * is {@code d4 - d6} or that less 1, with {@code d4} in [0, 1) and {@code d6} from 0 to
         * {@code d4 + 1.0000001e-7 * yScale} (the floor's nudge), so within {@code 1 + 1.01e-7 * yScale}.
         * A little is added for rounding.
         */
        static double noiseMost(double yScale) {
            return octaveMost(yScale) * 65535 / 512 / 128 * (1 + 1e-9) + 1e-9;
        }

        /** The most one octave of improved noise can be, before its doubling. */
        static double octaveMost(double yScale) { return 2 + 1.01e-7 * yScale; }
    }

    /**
     * The 3D noise's two limit noises, for a closer bound than {@link Sum#noiseMost}: the {@link #READ} largest
     * octaves of each are read as {@link BlendedNoise#compute} reads them, which is most of the noise's size for a
     * fifth of its work, and the smaller ones take the most they can be. The noise lies between its two limits,
     * so the higher of the two bounds it.
     */
    private record Octaves(net.minecraft.world.level.levelgen.synth.ImprovedNoise[][] limits, double rest, double xzMultiplier, double yMultiplier, double smear) {
        /** Octaves read of the sixteen: the last four, 15/16 of the noise's size. */
        static final int READ = 4, ALL = 16;

        @javax.annotation.Nullable static Octaves of(BlendedNoise noise, Sum sum) {
            try {
                java.util.List<net.minecraft.world.level.levelgen.synth.ImprovedNoise[]> limits = new java.util.ArrayList<>();
                for (java.lang.reflect.Field field : BlendedNoise.class.getDeclaredFields()) {
                    if (field.getType() != net.minecraft.world.level.levelgen.synth.PerlinNoise.class || java.lang.reflect.Modifier.isStatic(field.getModifiers())) continue;
                    field.setAccessible(true);
                    var perlin = (net.minecraft.world.level.levelgen.synth.PerlinNoise) field.get(noise);
                    var read = new net.minecraft.world.level.levelgen.synth.ImprovedNoise[READ];
                    try {
                        for (int i = 0; i < READ; i++) read[i] = perlin.getOctaveNoise(ALL - 1 - i);
                        // A noise of exactly sixteen octaves is a limit noise; the main noise has eight.
                        try { perlin.getOctaveNoise(ALL); continue; } catch (ArrayIndexOutOfBoundsException sixteen) { limits.add(read); }
                    } catch (ArrayIndexOutOfBoundsException fewer) { /* the main noise */ }
                }
                if (limits.size() != 2) return null;
                double rest = sum.octaveMost * ((1 << (ALL - READ)) - 1);
                return new Octaves(limits.toArray(net.minecraft.world.level.levelgen.synth.ImprovedNoise[][]::new), rest, sum.xzMultiplier, sum.yMultiplier, sum.smear);
            } catch (ReflectiveOperationException | RuntimeException failure) {
                return null;
            }
        }

        /** At least the most the noise can be at a block. */
        double most(int x, int y, int z) {
            double d0 = x * xzMultiplier, d1 = y * yMultiplier, d2 = z * xzMultiplier, highest = Double.NEGATIVE_INFINITY;
            for (net.minecraft.world.level.levelgen.synth.ImprovedNoise[] limit : limits) {
                double sum = 0;
                for (int i = 0; i < READ; i++) {
                    if (limit[i] == null) continue;
                    double d11 = 1.0 / (1 << (ALL - 1 - i));
                    sum += limit[i].noise(net.minecraft.world.level.levelgen.synth.PerlinNoise.wrap(d0 * d11), net.minecraft.world.level.levelgen.synth.PerlinNoise.wrap(d1 * d11),
                            net.minecraft.world.level.levelgen.synth.PerlinNoise.wrap(d2 * d11), smear * d11, d1 * d11) / d11;
                }
                highest = Math.max(highest, sum);
            }
            double bound = (highest + rest) / 512 / 128;
            return bound + Math.abs(bound) * 1e-9 + 1e-9;
        }
        /**
         * Whether ground of this density before the noise is air at a block whatever the noise's smaller octaves
         * are: {@link #most} read an octave at a time, stopped as soon as the octaves read settle it either way
         * (air with all the rest at their largest, or not air even with the rest of the four at their smallest).
         */
        boolean air(double base, int x, int y, int z) {
            double d0 = x * xzMultiplier, d1 = y * yMultiplier, d2 = z * xzMultiplier, first = 0, second = 0;
            double each = rest / ((1 << (ALL - READ)) - 1);
            for (int i = 0; i < READ; i++) {
                double d11 = 1.0 / (1 << (ALL - 1 - i));
                double wx = net.minecraft.world.level.levelgen.synth.PerlinNoise.wrap(d0 * d11), wy = net.minecraft.world.level.levelgen.synth.PerlinNoise.wrap(d1 * d11),
                        wz = net.minecraft.world.level.levelgen.synth.PerlinNoise.wrap(d2 * d11);
                if (limits[0][i] != null) first += limits[0][i].noise(wx, wy, wz, smear * d11, d1 * d11) / d11;
                if (limits[1][i] != null) second += limits[1][i].noise(wx, wy, wz, smear * d11, d1 * d11) / d11;
                // What the octaves not read yet can add at most: all sixteen less those read.
                double left = each * ((1 << (ALL - 1 - i)) - 1), highest = Math.max(first, second);
                double bound = (highest + left) / 512 / 128;
                if (slide(base + bound + Math.abs(bound) * 1e-9 + 1e-9, y) <= 0) return true;
                if (i == READ - 1) return false;
                // The least the bound from all four can come to: the rest of the four at their smallest, the others at their largest.
                double least = (highest - (left - rest) + rest) / 512 / 128;
                if (slide(base + least - Math.abs(least) * 1e-9 - 1e-9, y) > 0) return false;
            }
            return false;
        }
    }

    /** Whether height reads skip proven air (see {@link #airFrom}); false where the terrain is not ground plus noise. */
    boolean airBound() { return ground != null; }
    /** Whether the closer bound from the noise's largest octaves is in use too. */
    boolean octaveBound() { return octaves != null; }
    /** For tests: the 3D noise at a block and the closer bound on it there. */
    double[] noiseAndBound(int x, int y, int z) { return new double[] {noise.compute(new DensityFunction.SinglePointContext(x, y, z)), octaves.most(x, y, z)}; }

    /** Where a corner column keeps {@link #airFrom}'s answer: past its densities. */
    private static final int AIR_SLOT = CELLS + 1;

    /**
     * The lowest cell from which a corner column is air all the way up, as far as can be told without the 3D
     * noise: the ground's density plus the most the noise can add is not above zero there (the slides never
     * raise a density over a higher one's, so that sum slid bounds the real density slid). Read from the top
     * down and stopped at the first cell the noise could fill, so a column of mountains, where that is nearly
     * the top, costs a read or two. {@link #CELLS} + 1 where even the top cell could hold ground.
     */
    private int airFrom(double[] column, int x, int z) {
        double known = column[AIR_SLOT];
        if (!Double.isNaN(known)) return (int) known;
        int from = CELLS + 1;
        for (int cell = CELLS; cell >= 0; cell--) {
            int y = MIN_Y + cell * CELL_HEIGHT;
            double base = ground.compute(new DensityFunction.SinglePointContext(x, y, z));
            if (slide(base + noiseMost, y) > 0 && (octaves == null || !octaves.air(base, x, y, z))) break;
            from = cell;
        }
        column[AIR_SLOT] = from;
        return from;
    }

    /** A cell corner column's densities, by cell; NaN until asked for. */
    private double[] corner(int x, int z) {
        long key = it.unimi.dsi.fastutil.HashCommon.mix(((long) x << 32) | (z & 0xFFFFFFFFL));
        double[] column = corners.get(key);
        if (column == null) {
            double[] fresh = new double[CELLS + 2];
            java.util.Arrays.fill(fresh, Double.NaN);
            if (corners.size() > 65536) corners.clear();
            column = corners.putIfAbsent(key, fresh);
            if (column == null) column = fresh;
        }
        return column;
    }

    private double corner(double[] column, int x, int z, int cell) {
        double value = column[cell];
        if (Double.isNaN(value)) column[cell] = value = density(x, z, cell);
        return value;
    }

    /**
     * The top solid block of vanilla's terrain in a block column, from the cells' corners interpolated as
     * vanilla does; vanilla's floor ({@link #MIN_Y}) where there is none, as its bottom slide fills it.
     * Read down from the top of vanilla's terrain, so land over an overhang or a detached ledge is found
     * (a search from a guess can stop on the ledge, putting sea where the land stands).
     */
    int height(int x, int z) {
        int x0 = Math.floorDiv(x, CELL_WIDTH) * CELL_WIDTH, z0 = Math.floorDiv(z, CELL_WIDTH) * CELL_WIDTH, x1 = x0 + CELL_WIDTH, z1 = z0 + CELL_WIDTH;
        double tx = (x - x0) / (double) CELL_WIDTH, tz = (z - z0) / (double) CELL_WIDTH;
        double[] a = corner(x0, z0), b = corner(x1, z0), c = corner(x0, z1), d = corner(x1, z1);
        int top = CELLS - 1;
        // A cell whose eight corners are all air by the bound is air, as the test below would find it: start under those.
        if (ground != null) top = Math.min(top, Math.max(Math.max(airFrom(a, x0, z0), airFrom(b, x1, z0)), Math.max(airFrom(c, x0, z1), airFrom(d, x1, z1))) - 1);
        for (int cell = top; cell >= 0; cell--) {
            double a0 = corner(a, x0, z0, cell), b0 = corner(b, x1, z0, cell), c0 = corner(c, x0, z1, cell), d0 = corner(d, x1, z1, cell);
            double a1 = corner(a, x0, z0, cell + 1), b1 = corner(b, x1, z0, cell + 1), c1 = corner(c, x0, z1, cell + 1), d1 = corner(d, x1, z1, cell + 1);
            // Interpolating values none of which is above zero gives none above zero: the whole cell is air.
            if (Math.max(Math.max(Math.max(a0, b0), Math.max(c0, d0)), Math.max(Math.max(a1, b1), Math.max(c1, d1))) <= 0) continue;
            double low = Mth.lerp2(tx, tz, a0, b0, c0, d0), high = Mth.lerp2(tx, tz, a1, b1, c1, d1);
            for (int dy = CELL_HEIGHT - 1; dy >= 0; dy--) {
                if (Mth.lerp(dy / (double) CELL_HEIGHT, low, high) > 0) return MIN_Y + cell * CELL_HEIGHT + dy;
            }
        }
        return MIN_Y;
    }

    /**
     * The terrain height at a column for far terrain, whose voxels are wider than vanilla's cells: the
     * {@linkplain #topCell top solid cell} of this one column, the top placed where the density crosses zero
     * between it and the cell above. Remembered per column, so a sample serves every far level whose grid
     * holds it, and its densities are not kept. {@code smooth} leaves out vanilla's 3D noise, for voxels wider
     * than its lumps: the reads are then 2D work the column shares, a few times cheaper.
     */
    int farHeight(int x, int z, boolean smooth) {
        long key = it.unimi.dsi.fastutil.HashCommon.mix(((long) x << 32) | (z & 0xFFFFFFFFL));
        ConcurrentHashMap<Long, Integer> heights = smooth ? smoothHeights : farHeights;
        Integer known = heights.get(key);
        if (known != null) return known;
        DensityFunction function = smooth ? this.smooth : terrain;
        double[] read = new double[CELLS + 1];
        java.util.Arrays.fill(read, Double.NaN);
        Cells column = cell -> { double v = read[cell]; if (Double.isNaN(v)) read[cell] = v = density(function, x, z, cell); return v; };
        int top = topCell(column, guessCell(x, z)), found;
        if (top < 0) found = MIN_Y;
        else if (top == CELLS) found = TOP;
        else {
            double here = column.at(top), upper = column.at(top + 1);
            double t = upper >= 0 ? 1 : here / (here - upper);
            found = MIN_Y + top * CELL_HEIGHT + Math.min(CELL_HEIGHT - 1, (int) (t * CELL_HEIGHT));
        }
        if (heights.size() > 262144) heights.clear();
        heights.put(key, found);
        return found;
    }

    // Biomes --------------------------------------------------------------------------------------

    /**
     * Vanilla's biome at a block, by its 4-block quart as vanilla's biome source gives it. Near the
     * surface a cave biome (vanilla can put lush caves under a shallow seabed) gives way to the one
     * above it.
     */
    Holder<Biome> biome(int x, int y, int z) {
        int qx = QuartPos.fromBlock(x), qy = QuartPos.fromBlock(y), qz = QuartPos.fromBlock(z);
        long key = net.minecraft.core.SectionPos.asLong(qx, qy, qz);
        Holder<Biome> cached = biomeCache.get(key);
        if (cached != null) return cached;
        Holder<Biome> biome = biomes.getNoiseBiome(qx, qy, qz, climate);
        for (int up = 1; up <= 8 && cave(biome); up++) biome = biomes.getNoiseBiome(qx, qy + up * 2, qz, climate);
        // The biome source's holders may come from another lookup than the registry the cubes' palettes use.
        Holder<Biome> source = biome;
        biome = biome.unwrapKey().flatMap(biomeRegistry::getHolder).<Holder<Biome>>map(h -> h).orElseGet(() -> biomeRegistry.wrapAsHolder(source.value()));
        if (biomeCache.size() > 65536) biomeCache.clear();
        biomeCache.putIfAbsent(key, biome);
        return biome;
    }

    private static boolean cave(Holder<Biome> biome) {
        return biome.is(Biomes.LUSH_CAVES) || biome.is(Biomes.DRIPSTONE_CAVES) || biome.is(Biomes.DEEP_DARK);
    }
}
