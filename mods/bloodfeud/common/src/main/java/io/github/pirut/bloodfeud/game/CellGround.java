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
 * A cell's cost to cross: open ground 1; dense forest, jungle and swamp dearer; rivers to ford, hills, and rugged
 * ground and ridges (from world generation's own erosion and peaks noise) dearer still; mountains much dearer; the sea
 * dear and the deep sea closed. What it gives: the biome's yields at the surface and in the caves under it,
 * as {@link BiomeTerrain} reads them.
 */
final class CellGround implements Territory.Ground {
    /** Most cells read and kept per dimension (a pack's ground is a few hundred). */
    private static final int MAX_CACHED = 200_000;
    /** Most cells asked for and waiting at once: the rest are asked again later. */
    private static final int MAX_WAITING = 20_000;

    private final Function<String, ServerLevel> levels;
    private final Map<String, Map<Long, Territory.CellInfo>> known = new ConcurrentHashMap<>();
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

    /** What reading a dimension needs, taken once on the server thread: all of it safe to use from the reader. */
    private record Context(BiomeSource source, Climate.Sampler sampler, int sea, int deep, boolean surfaceWorld) {
    }

    private final Map<String, Context> contexts = new ConcurrentHashMap<>();
    private final Map<String, Set<Long>> waitingCells = new ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentLinkedQueue<Object[]> todo = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private final java.util.concurrent.atomic.AtomicBoolean draining = new java.util.concurrent.atomic.AtomicBoolean();

    @Override
    public Territory.CellInfo cell(String dimension, int cx, int cz) {
        Map<Long, Territory.CellInfo> m = known.get(dimension);
        long k = Territory.key(cx, cz);
        Territory.CellInfo info = m == null ? null : m.get(k);
        if (info != null) return info;
        Context ctx = contexts.get(dimension);
        if (ctx == null) {
            ServerLevel level = levels.apply(dimension);
            if (level == null) return null;
            int floor = level.getMinBuildHeight();
            ctx = new Context(level.getChunkSource().getGenerator().getBiomeSource(), level.getChunkSource().randomState().sampler(),
                    level.getSeaLevel(), floor < 0 ? Math.max(floor + 16, -40) : Integer.MIN_VALUE,
                    !level.dimensionType().hasCeiling() && !Earth.is(level));
            contexts.put(dimension, ctx);
        }
        Set<Long> w = waitingCells.computeIfAbsent(dimension, d -> ConcurrentHashMap.newKeySet());
        if (w.size() >= MAX_WAITING || !w.add(k)) return null;
        asked.incrementAndGet();
        todo.add(new Object[]{dimension, k});
        if (draining.compareAndSet(false, true)) READER.execute(this::drain);
        return null;
    }

    /** On the reader: reads every cell asked for, in order, until none is left. */
    private void drain() {
        try {
            for (Object[] job; (job = todo.poll()) != null; ) {
                String dimension = (String) job[0];
                long k = (Long) job[1];
                long t0 = System.nanoTime();
                try {
                    Context c = contexts.get(dimension);
                    Territory.CellInfo got = read(c.source(), c.sampler(), Territory.cx(k), Territory.cz(k), c.sea(), c.deep(), c.surfaceWorld());
                    Map<Long, Territory.CellInfo> into = known.computeIfAbsent(dimension, d -> new ConcurrentHashMap<>());
                    if (into.size() > MAX_CACHED) into.clear();
                    into.put(k, got);
                    read.incrementAndGet();
                } catch (RuntimeException e) {
                    BloodFeud.LOG.debug("Blood Feud: couldn't read the land at {} {}: {}", dimension, k, e.toString());
                } finally {
                    readNanos.addAndGet(System.nanoTime() - t0);
                    Set<Long> w = waitingCells.get(dimension);
                    if (w != null) w.remove(k);
                }
            }
        } finally {
            draining.set(false);
            if (!todo.isEmpty() && draining.compareAndSet(false, true)) READER.execute(this::drain);
        }
    }

    int waiting() {
        int n = 0;
        for (Set<Long> w : waitingCells.values()) n += w.size();
        return n;
    }

    int known() {
        int n = 0;
        for (Map<Long, Territory.CellInfo> m : known.values()) n += m.size();
        return n;
    }

    void clear() {
        known.clear();
    }

    /**
     * One cell, from the biome noise only (a few noise samples, no column of terrain is worked out): pure apart from
     * world generation's own noise, so safe off the server thread. The lie of the land comes from the same climate
     * values world generation shapes the ground with: continentalness (sea or land), erosion (flat or rugged) and
     * peaks and valleys.
     */
    static Territory.CellInfo read(BiomeSource source, Climate.Sampler sampler, int cx, int cz, int sea, int deep, boolean surfaceWorld) {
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
        if (cost == Territory.CellInfo.CLOSED) return new Territory.CellInfo(cost, gives);
        if (!surfaceWorld) return new Territory.CellInfo(cost, gives, suits(biome, 0));
        Climate.TargetPoint t = sampler.sample(x >> 2, sea >> 2, z >> 2);
        double continental = Climate.unquantizeCoord(t.continentalness());
        double erosion = Climate.unquantizeCoord(t.erosion());
        double weird = Climate.unquantizeCoord(t.weirdness());
        double peaks = -(Math.abs(Math.abs(weird) - 2 / 3.0) - 1 / 3.0) * 3; // world generation's peaks and valleys
        if (continental < -0.455) return new Territory.CellInfo(Territory.CellInfo.CLOSED, gives); // deep sea
        boolean atSea = continental < -0.19;
        if (continental < -0.19) cost = Math.max(cost, 6); // the sea
        // low erosion is rugged ground; high peaks-and-valleys inland is ridges and peaks
        double rugged = Math.max(0, -erosion - 0.2) * 1.5;
        double ridges = continental > -0.11 && peaks > 0.4 ? (peaks - 0.4) * 2.5 : 0;
        cost *= 1 + rugged + ridges;
        double[] suits = suits(biome, rugged + ridges);
        if (atSea && !biome.is(BiomeTags.IS_OCEAN)) suits[io.github.pirut.bloodfeud.feud.Worksite.Kind.FISHERY.ordinal()] =
                Math.max(suits[io.github.pirut.bloodfeud.feud.Worksite.Kind.FISHERY.ordinal()], 0.8); // a coast
        return new Territory.CellInfo(cost, gives, suits);
    }

    /**
     * How well a cell suits each kind of worksite (WORKSITES.md), by {@code Worksite.Kind}: farms and pens on open
     * grassland, less on rough ground ({@code rough}: the cell's rugged ground and ridges), cold, wet or wooded land;
     * fisheries on rivers, shores, shallow seas and swamps; lumber camps wherever the wood is. In the Nether, farms are
     * nether wart on its soul ground and lumber camps the crimson and warped forests.
     */
    static double[] suits(Holder<Biome> b, double rough) {
        double farm = 0, pen = 0, fish = 0;
        if (b.is(BiomeTags.IS_NETHER)) {
            if (b.is(Biomes.NETHER_WASTES) || b.is(Biomes.SOUL_SAND_VALLEY)) farm = 0.8;
            else if (b.is(Biomes.CRIMSON_FOREST) || b.is(Biomes.WARPED_FOREST)) farm = 0.3;
        } else if (b.is(BiomeTags.IS_END)) {
            // nothing grows there
        } else if (b.is(BiomeTags.IS_RIVER)) {
            fish = b.is(Biomes.FROZEN_RIVER) ? 0.8 : 1.5;
            farm = 0.4;
        } else if (b.is(BiomeTags.IS_BEACH)) {
            fish = 1.2;
        } else if (b.is(BiomeTags.IS_OCEAN)) {
            fish = b.is(Biomes.FROZEN_OCEAN) ? 0.5 : 1.0;
        } else if (b.is(Biomes.MANGROVE_SWAMP)) {
            fish = 1.1;
        } else if (b.is(Biomes.SWAMP)) {
            fish = 1.0;
            farm = 0.3;
        } else if (b.is(Biomes.PLAINS) || b.is(Biomes.SUNFLOWER_PLAINS) || b.is(Biomes.MEADOW)) {
            farm = 1.3;
            pen = 1.3;
        } else if (b.is(BiomeTags.IS_SAVANNA)) {
            farm = b.is(Biomes.SAVANNA) ? 1.0 : 0.7;
            pen = 1.1;
        } else if (b.is(Biomes.WINDSWEPT_HILLS) || b.is(Biomes.WINDSWEPT_GRAVELLY_HILLS)) {
            pen = 1.0;
            farm = 0.3;
        } else if (b.is(Biomes.SNOWY_PLAINS)) {
            farm = 0.3;
            pen = 0.6;
        } else if (b.is(Biomes.SPARSE_JUNGLE)) {
            farm = 0.7;
            pen = 0.3;
        } else if (b.is(BiomeTags.IS_JUNGLE)) {
            farm = 0.4;
        } else if (b.is(BiomeTags.IS_FOREST) || b.is(Biomes.CHERRY_GROVE)) {
            farm = b.is(Biomes.DARK_FOREST) ? 0.3 : 0.7;
            pen = 0.5;
        } else if (b.is(BiomeTags.IS_TAIGA)) {
            farm = 0.5;
            pen = 0.5;
        }
        double smooth = Math.max(0.1, 1 - rough);
        double wood = BiomeTerrain.wood(b);
        return new double[]{farm * smooth, pen * Math.max(0.3, 1 - 0.6 * rough), fish, wood >= 0.9 ? wood : 0};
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
