package io.github.pirut.bloodfeud.game;

import io.github.pirut.bloodfeud.BloodFeud;
import io.github.pirut.bloodfeud.feud.strategy.Resource;
import io.github.pirut.bloodfeud.feud.strategy.Terrain;
import io.github.pirut.bloodfeud.feud.territory.Territory;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * The land cell by cell for packs' ground (TERRITORY.md, T2), read from world generation the way {@link BiomeTerrain}
 * and the settler do: the biome noise and the generator's own heights, so no chunk is loaded and no block is read.
 * The reading runs on a thread of its own; until a cell is read it is unknown (the engine treats it as closed), and
 * once read it is kept.
 * <p>
 * A cell's cost to cross: open ground 1; dense forest, jungle and swamp dearer; steep ground (the height falling or
 * rising across the chunk) dearer still, cliffs and mountains much dearer; water a few blocks deep is a river to ford,
 * deeper water and the void nobody crosses. What it gives: the biome's yields at the surface and in the caves under it,
 * as {@link BiomeTerrain} reads them.
 */
final class CellGround implements Territory.Ground {
    /** Most cells read and kept per dimension (a pack's ground is a few hundred). */
    private static final int MAX_CACHED = 200_000;
    /** Most cells asked for and waiting at once: the rest are asked again later. */
    private static final int MAX_WAITING = 20_000;

    private final Function<String, ServerLevel> levels;
    private final Map<String, Map<Long, Territory.CellInfo>> known = new ConcurrentHashMap<>();
    private final Set<String> waiting = ConcurrentHashMap.newKeySet();
    /** For the test bridge: cells read, and the time spent reading them. */
    final java.util.concurrent.atomic.AtomicLong read = new java.util.concurrent.atomic.AtomicLong(),
            readNanos = new java.util.concurrent.atomic.AtomicLong(), asked = new java.util.concurrent.atomic.AtomicLong();

    private static final java.util.concurrent.ExecutorService READER = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Blood Feud land reader");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });

    CellGround(Function<String, ServerLevel> levels) {
        this.levels = levels;
    }

    @Override
    public Territory.CellInfo cell(String dimension, int cx, int cz) {
        Map<Long, Territory.CellInfo> m = known.get(dimension);
        long k = Territory.key(cx, cz);
        Territory.CellInfo info = m == null ? null : m.get(k);
        if (info != null) return info;
        String key = dimension + "@" + k;
        if (waiting.size() >= MAX_WAITING || !waiting.add(key)) return null;
        ServerLevel level = levels.apply(dimension);
        if (level == null) {
            waiting.remove(key);
            return null;
        }
        // What the reading needs is taken here, on the calling thread; the reading itself runs on the reader.
        BiomeSource source = level.getChunkSource().getGenerator().getBiomeSource();
        Climate.Sampler sampler = level.getChunkSource().randomState().sampler();
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        RandomState random = level.getChunkSource().randomState();
        boolean heights = !level.dimensionType().hasCeiling() && !Earth.is(level);
        int sea = level.getSeaLevel(), floor = level.getMinBuildHeight();
        int deep = floor < 0 ? Math.max(floor + 16, -40) : Integer.MIN_VALUE;
        asked.incrementAndGet();
        READER.execute(() -> {
            long t0 = System.nanoTime();
            try {
                Territory.CellInfo got = read(source, sampler, heights ? generator : null, random, level, cx, cz, sea, floor, deep);
                Map<Long, Territory.CellInfo> into = known.computeIfAbsent(dimension, d -> new ConcurrentHashMap<>());
                if (into.size() > MAX_CACHED) into.clear();
                into.put(k, got);
                read.incrementAndGet();
            } catch (RuntimeException e) {
                BloodFeud.LOG.debug("Blood Feud: couldn't read the land at {}: {}", key, e.toString());
            } finally {
                readNanos.addAndGet(System.nanoTime() - t0);
                waiting.remove(key);
            }
        });
        return null;
    }

    int waiting() {
        return waiting.size();
    }

    int known() {
        int n = 0;
        for (Map<Long, Territory.CellInfo> m : known.values()) n += m.size();
        return n;
    }

    void clear() {
        known.clear();
    }

    /** One cell: pure apart from world generation's own noise, so safe off the server thread. */
    static Territory.CellInfo read(BiomeSource source, Climate.Sampler sampler, ChunkGenerator generator, RandomState random,
                                   ServerLevel level, int cx, int cz, int sea, int floor, int deep) {
        int x = cx * 16 + 8, z = cz * 16 + 8;
        Holder<Biome> biome = source.getNoiseBiome(x >> 2, sea >> 2, z >> 2, sampler);
        double[] gives = BiomeTerrain.surface(biome);
        if (deep != Integer.MIN_VALUE) {
            double[] c = BiomeTerrain.cave(source.getNoiseBiome(x >> 2, deep >> 2, z >> 2, sampler));
            gives[Resource.ORE.ordinal()] = 0.5 * gives[Resource.ORE.ordinal()] + 0.5 * c[0];
            gives[Resource.RARE_ORE.ordinal()] = 0.5 * gives[Resource.RARE_ORE.ordinal()] + 0.5 * c[1];
        }
        for (int r = 0; r < gives.length; r++) gives[r] *= Terrain.AVERAGE[r];
        double cost = biomeCost(biome);
        if (generator != null) {
            int ground = generator.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, random);
            int surface = generator.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, level, random);
            if (ground <= floor && surface <= floor) return new Territory.CellInfo(Territory.CellInfo.CLOSED, gives); // void
            int water = surface - ground;
            if (water >= 6) return new Territory.CellInfo(Territory.CellInfo.CLOSED, gives); // deep water
            if (water >= 2) cost = Math.max(cost, 4); // a river to ford
            else if (water == 1) cost = Math.max(cost, 2);
            int slope = 0;
            for (int[] d : new int[][]{{-7, -7}, {7, 7}, {-7, 7}, {7, -7}}) {
                int h = generator.getBaseHeight(x + d[0], z + d[1], Heightmap.Types.OCEAN_FLOOR_WG, level, random);
                slope = Math.max(slope, Math.abs(h - ground));
            }
            if (slope >= 14) cost *= 8; // a cliff
            else if (slope >= 8) cost *= 3;
            else if (slope >= 4) cost *= 1.6;
        } else if (biome.is(BiomeTags.IS_OCEAN) || biome.is(BiomeTags.IS_DEEP_OCEAN)) {
            return new Territory.CellInfo(Territory.CellInfo.CLOSED, gives);
        }
        return new Territory.CellInfo(cost, gives);
    }

    /** What a biome costs to cross, before the lie of the land. */
    static double biomeCost(Holder<Biome> b) {
        if (b.is(BiomeTags.IS_DEEP_OCEAN)) return Territory.CellInfo.CLOSED;
        if (b.is(BiomeTags.IS_OCEAN)) return 6;
        if (b.is(BiomeTags.IS_RIVER)) return 3;
        if (b.is(BiomeTags.IS_MOUNTAIN)) return 3;
        if (b.is(BiomeTags.IS_JUNGLE) || b.is(Biomes.SWAMP) || b.is(Biomes.MANGROVE_SWAMP)) return 1.6;
        if (b.is(Biomes.DARK_FOREST)) return 1.5;
        if (b.is(BiomeTags.IS_HILL) || b.is(BiomeTags.IS_TAIGA) || b.is(BiomeTags.IS_FOREST)) return 1.2;
        if (b.is(BiomeTags.IS_NETHER)) return b.is(Biomes.BASALT_DELTAS) ? 2.5 : 1.4;
        return 1;
    }
}
