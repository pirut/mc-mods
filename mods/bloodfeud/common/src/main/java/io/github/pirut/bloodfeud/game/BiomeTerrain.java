package io.github.pirut.bloodfeud.game;

import io.github.pirut.bloodfeud.BloodFeud;
import io.github.pirut.bloodfeud.feud.strategy.Resource;
import io.github.pirut.bloodfeud.feud.strategy.Terrain;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * What the ground round a pack's home gives, read from the world's biome noise: the same numbers world generation
 * uses, so no chunk is loaded and no block is read. It samples a grid round the home at the surface and deep down
 * (where cave biomes are: dripstone and lush caves, the deep dark), away from the server thread, and keeps the answer
 * per 16-block cell. Until it knows, it answers null and the engine uses average ground (blueprint A14, AC-25).
 */
final class BiomeTerrain implements Terrain {
    /** How far round the home the pack's ground reaches, and the spacing of the samples. */
    static final int RADIUS = 192, STEP = 64;
    private static final int MAX_CACHED = 4096;

    private final Function<String, ServerLevel> levels;
    private final Map<String, double[]> cache = new ConcurrentHashMap<>();
    private final Set<String> working = ConcurrentHashMap.newKeySet();

    BiomeTerrain(Function<String, ServerLevel> levels) {
        this.levels = levels;
    }

    @Override
    public double[] yields(String dimension, int x, int z) {
        String key = dimension + "@" + (x >> 4) + "," + (z >> 4);
        double[] got = cache.get(key);
        if (got != null) return got.clone();
        if (!working.add(key)) return null;
        ServerLevel level = levels.apply(dimension);
        if (level == null) {
            working.remove(key);
            return null;
        }
        // Everything the sampling needs is taken here, on the server thread; the sampling itself runs elsewhere.
        BiomeSource source = level.getChunkSource().getGenerator().getBiomeSource();
        Climate.Sampler sampler = level.getChunkSource().randomState().sampler();
        int surface = level.getSeaLevel();
        int deep = level.getMinBuildHeight() < 0 ? Math.max(level.getMinBuildHeight() + 16, -40) : Integer.MIN_VALUE;
        CompletableFuture.supplyAsync(() -> read(source, sampler, x, z, surface, deep)).whenComplete((yields, e) -> {
            if (e != null) BloodFeud.LOG.debug("Blood Feud: couldn't read the ground at {}: {}", key, e.toString());
            if (cache.size() > MAX_CACHED) cache.clear();
            cache.put(key, e == null ? yields : Terrain.AVERAGE.clone());
            working.remove(key);
        });
        return null;
    }

    /** Samples the biome noise round (x, z) and turns it into yields. Pure apart from the noise: safe off-thread. */
    static double[] read(BiomeSource source, Climate.Sampler sampler, int x, int z, int surfaceY, int deepY) {
        double[] sum = new double[Resource.COUNT];
        int n = 0;
        for (int dx = -RADIUS; dx <= RADIUS; dx += STEP) {
            for (int dz = -RADIUS; dz <= RADIUS; dz += STEP) {
                if (dx * dx + dz * dz > RADIUS * RADIUS) continue;
                Holder<Biome> top = source.getNoiseBiome((x + dx) >> 2, surfaceY >> 2, (z + dz) >> 2, sampler);
                double[] y = surface(top);
                if (deepY != Integer.MIN_VALUE) {
                    Holder<Biome> below = source.getNoiseBiome((x + dx) >> 2, deepY >> 2, (z + dz) >> 2, sampler);
                    double[] c = cave(below);
                    y[Resource.ORE.ordinal()] = 0.5 * y[Resource.ORE.ordinal()] + 0.5 * c[0];
                    y[Resource.RARE_ORE.ordinal()] = 0.5 * y[Resource.RARE_ORE.ordinal()] + 0.5 * c[1];
                }
                for (int r = 0; r < sum.length; r++) sum[r] += y[r];
                n++;
            }
        }
        double[] out = new double[Resource.COUNT];
        for (int r = 0; r < out.length; r++) out[r] = Terrain.AVERAGE[r] * sum[r] / Math.max(1, n);
        return out;
    }

    /** Food, water, stone, ore, rare ore at one surface spot, 1 being average land. */
    static double[] surface(Holder<Biome> b) {
        double food = 0.8, water = b.value().hasPrecipitation() ? 1.0 : 0.25, stone = 0.8, ore = 0.6, rare = 0.6;
        if (b.is(BiomeTags.IS_NETHER)) {
            food = is(b, Biomes.CRIMSON_FOREST) || is(b, Biomes.WARPED_FOREST) ? 0.9 : 0.3;
            water = 0.05;
            stone = is(b, Biomes.BASALT_DELTAS) ? 2.2 : 1.2;
            ore = is(b, Biomes.NETHER_WASTES) ? 1.6 : 1.0;
            rare = 2.0; // ancient debris
            return new double[]{food, water, stone, ore, rare};
        }
        if (b.is(BiomeTags.IS_END)) return new double[]{0.1, 0.05, 1.2, 0.2, 0.3};
        if (b.is(BiomeTags.IS_OCEAN) || b.is(BiomeTags.IS_DEEP_OCEAN)) {
            food = 0.7; // fish
            water = 0.8; // salt water, but rain
            stone = 0.3;
            ore = 0.2;
            rare = 0.2;
        } else if (b.is(BiomeTags.IS_RIVER)) {
            food = 1.3;
            water = 2.5;
            stone = 0.6;
        } else if (b.is(BiomeTags.IS_BEACH)) {
            food = 0.6;
            water = 1.0;
            stone = 0.4;
        } else if (b.is(BiomeTags.IS_BADLANDS)) {
            food = 0.2;
            water = 0.15;
            stone = 1.8;
            ore = 2.0; // gold in the clay
            rare = 1.0;
        } else if (b.is(BiomeTags.IS_MOUNTAIN)) {
            food = 0.5;
            stone = 2.2;
            ore = 1.6;
            rare = 1.5; // emeralds
        } else if (b.is(BiomeTags.IS_HILL)) {
            food = 0.8;
            stone = 1.6;
            ore = 1.2;
        } else if (b.is(BiomeTags.IS_JUNGLE)) {
            food = 1.4;
            water = 1.4;
        } else if (b.is(BiomeTags.IS_FOREST)) {
            food = 1.3;
        } else if (b.is(BiomeTags.IS_TAIGA)) {
            food = 1.1;
        } else if (b.is(BiomeTags.IS_SAVANNA)) {
            food = 1.0;
            water = 0.5;
        } else if (is(b, Biomes.PLAINS) || is(b, Biomes.SUNFLOWER_PLAINS) || is(b, Biomes.MEADOW)) {
            food = 1.5;
        } else if (is(b, Biomes.DESERT)) {
            food = 0.2;
            water = 0.1;
            stone = 1.0;
        } else if (is(b, Biomes.SWAMP) || is(b, Biomes.MANGROVE_SWAMP)) {
            food = 0.9;
            water = 1.8;
            stone = 0.4;
        } else if (is(b, Biomes.MUSHROOM_FIELDS)) {
            food = 1.4;
        }
        if (b.value().getBaseTemperature() < 0.15) food *= 0.6; // snow
        return new double[]{food, water, stone, ore, rare};
    }

    /** Ore and rare ore deep under one spot: caves are where the riches are. */
    static double[] cave(Holder<Biome> b) {
        if (is(b, Biomes.DEEP_DARK)) return new double[]{1.6, 4.0};
        if (is(b, Biomes.DRIPSTONE_CAVES)) return new double[]{2.2, 1.6};
        if (is(b, Biomes.LUSH_CAVES)) return new double[]{1.3, 1.0};
        return new double[]{0.9, 0.6};
    }

    private static boolean is(Holder<Biome> b, ResourceKey<Biome> key) {
        return b.is(key);
    }
}
