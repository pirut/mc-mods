package io.github.pirut.chunks3.gen;

import io.github.pirut.chunks3.Cubic;
import io.github.pirut.chunks3.far.Far;
import io.github.pirut.chunks3.far.FarOverlay;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;

/**
 * Buildings for far terrain worked out from the seed, without generating chunks, for a generator backed by a vanilla
 * {@link ChunkGenerator} (a hidden source level, as Axis Mundi runs). Vanilla's own structure placement says where
 * each surface structure set starts ({@link RandomSpreadStructurePlacement#getPotentialStructureChunk} and
 * {@link net.minecraft.world.level.levelgen.structure.placement.StructurePlacement#isStructureChunk}), vanilla's own
 * {@link Structure#generate} picks the structure and lays out its pieces (a village's jigsaw), and the pieces are
 * placed into a {@link StructureLevel} standing on the far ground, so what comes out is the very blocks the structure
 * places: its roofs, walls and paths. Each block column's top is kept, and a far column lays those tops over its
 * ground through a {@link FarOverlay}, so a village shows as houses with their own roofs.
 *
 * <p>Distant Horizons SeedGen describes placing structures at the correct coordinates from the seed in the same
 * spirit; this does it with vanilla's placement and templates, so modded structures and data packs work too.
 * Underground sets (mineshafts, strongholds, ancient cities, trial chambers) and concentric-ring placements are left
 * out: nothing of them shows from afar. Starts and their tops are kept in a bounded cache, shared by all levels and
 * workers, so each is laid out once.
 */
public final class FarStructures {
    /** The levels buildings show at: up to 16-block voxels; wider ones would only show a village as a smudge. */
    public static final int MOST_LEVEL = 4;
    /** How far a structure's blocks reach from its start chunk's corner, in blocks: a village's spread. */
    private static final int REACH = 128;
    private static final int CACHE = 2048;

    private final ServerLevel level;
    private final ChunkGenerator generator;
    private final RandomState randomState;
    private final ChunkGeneratorStructureState state;
    private final long seed;
    private final FarFeatures.Ground ground;
    private final int seaLevel;
    private final List<Holder<StructureSet>> sets = new ArrayList<>();
    /** Counts for diagnostics, across every world: structure sets read, candidate chunks, valid starts, starts laid out with blocks. */
    private static final java.util.concurrent.atomic.AtomicLong SETS = new java.util.concurrent.atomic.AtomicLong(), CANDIDATES = new java.util.concurrent.atomic.AtomicLong(),
            STARTS = new java.util.concurrent.atomic.AtomicLong(), LAID = new java.util.concurrent.atomic.AtomicLong(), FAILED = new java.util.concurrent.atomic.AtomicLong();

    /** What far structures have done so far, for diagnostics and the play-test. */
    public static String stats() {
        return SETS.get() + " surface structure sets, " + CANDIDATES.get() + " candidate chunks, " + STARTS.get() + " starts, "
                + LAID.get() + " laid out with blocks, " + FAILED.get() + " failures";
    }

    /** Failures so far, of which only the first few are logged. */
    private final java.util.concurrent.atomic.AtomicInteger failures = new java.util.concurrent.atomic.AtomicInteger();
    /** Starts laid out with blocks showing, for diagnostics. */
    private final java.util.concurrent.atomic.AtomicInteger laidOut = new java.util.concurrent.atomic.AtomicInteger();
    /** Laid-out starts by set index and chunk, least recently used out first once there are {@link #CACHE}. */
    private final Map<Long, Tops> starts = new LinkedHashMap<>(256, 0.75F, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Long, Tops> eldest) { return size() > CACHE; }
    };
    /** Candidate chunks where nothing starts (or nothing shows), emptied once there are {@link #NONE}. */
    private final it.unimi.dsi.fastutil.longs.LongOpenHashSet none = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
    private static final int NONE = 1 << 16;

    /** A start's blocks as block columns: x, z, lowest and highest block of each, and the top's block and the column's. */
    record Tops(int[] x, int[] z, int[] bottom, int[] top, BlockState[] topState, BlockState[] body, BoundingBox box) {}

    /**
     * Structures of {@code level}'s generator (a level nobody plays in, or the overworld whose seed a cubic world
     * shares), standing on {@code ground}: the far ground's top at a block column. {@code changed} hears where each
     * structure laid out in the background stands (see {@link #tops}).
     */
    public FarStructures(ServerLevel level, FarFeatures.Ground ground, java.util.function.Consumer<BoundingBox> changed) {
        this.level = level;
        this.changed = changed;
        this.generator = level.getChunkSource().getGenerator();
        this.randomState = level.getChunkSource().randomState();
        this.state = level.getChunkSource().getGeneratorState();
        this.seed = state.getLevelSeed();
        this.ground = ground;
        this.seaLevel = generator.getSeaLevel();
        for (Holder<StructureSet> set : state.possibleStructureSets()) {
            if (!(set.value().placement() instanceof RandomSpreadStructurePlacement)) continue;
            boolean surface = false;
            for (StructureSet.StructureSelectionEntry entry : set.value().structures()) {
                GenerationStep.Decoration step = entry.structure().value().step();
                surface |= step == GenerationStep.Decoration.SURFACE_STRUCTURES;
            }
            if (surface) sets.add(set);
        }
        SETS.set(sets.size());
        Cubic.LOGGER.info("Far terrain: {} surface structure sets of {} laid out from the seed", sets.size(), state.possibleStructureSets().size());
    }

    /**
     * Lays the structures over and around a column into {@code overlay}, block column by block column; parts
     * standing where cubes are explored are left to the real cubes. Returns how many block columns it laid.
     */
    public int stamp(FarColumn column, FarOverlay overlay) {
        if (overlay.level() > MOST_LEVEL) return 0;
        int width = Far.width(overlay.level()), laid = 0;
        int minX = overlay.baseX() - REACH, maxX = overlay.baseX() + width + REACH;
        int minZ = overlay.baseZ() - REACH, maxZ = overlay.baseZ() + width + REACH;
        for (int index = 0; index < sets.size(); index++) {
            StructureSet set = sets.get(index).value();
            RandomSpreadStructurePlacement placement = (RandomSpreadStructurePlacement) set.placement();
            int spacing = placement.spacing();
            for (int rz = Math.floorDiv(minZ >> 4, spacing); rz <= Math.floorDiv(maxZ >> 4, spacing); rz++) {
                for (int rx = Math.floorDiv(minX >> 4, spacing); rx <= Math.floorDiv(maxX >> 4, spacing); rx++) {
                    // Vanilla takes any chunk of the region (it divides by the spacing itself): the region's first.
                    ChunkPos chunk = placement.getPotentialStructureChunk(seed, rx * spacing, rz * spacing);
                    int x = chunk.getMinBlockX(), z = chunk.getMinBlockZ();
                    if (x < minX || x > maxX || z < minZ || z > maxZ) continue;
                    Tops tops = tops(index, set, chunk);
                    if (tops == null) continue;
                    BoundingBox box = tops.box;
                    if (box.maxX() < overlay.baseX() || box.minX() >= overlay.baseX() + width || box.maxZ() < overlay.baseZ() || box.minZ() >= overlay.baseZ() + width) continue;
                    for (int i = 0; i < tops.x.length; i++) {
                        if (column.exploredAt(tops.x[i], tops.z[i])) continue;
                        overlay.column(tops.x[i], tops.z[i], tops.bottom[i], tops.top[i], tops.body[i], tops.topState[i]);
                        laid++;
                    }
                }
            }
        }
        return laid;
    }

    /**
     * A start's tops if laid out already; otherwise null, and unless it is known to have none, it is laid out in the
     * background (see {@link #LAYERS}) and {@link #changed} told where once it stands, so far columns are never held up
     * by a village's jigsaw: they come at once without it and are made again with it.
     */
    @Nullable private Tops tops(int index, StructureSet set, ChunkPos chunk) {
        long key = (long) index << 48 ^ chunk.toLong();
        synchronized (starts) {
            Tops known = starts.get(key);
            if (known != null) return known;
            if (none.contains(key) || !pending.add(key)) return null;
        }
        CANDIDATES.incrementAndGet();
        LAYERS.execute(() -> {
            Tops made = null;
            try {
                if (!closed && set.placement().isStructureChunk(state, chunk.x, chunk.z)) {
                    // Vanilla's templates cache their filtered blocks in plain hash maps that worldgen threads share;
                    // a clash with one is tried once more.
                    try { made = layOut(set, chunk); }
                    catch (java.util.ConcurrentModificationException clash) { made = layOut(set, chunk); }
                }
            } catch (RuntimeException failure) {
                FAILED.incrementAndGet();
                if (failures.getAndIncrement() < 5) Cubic.LOGGER.warn("Could not lay out a structure at chunk {} for far terrain", chunk, failure);
            }
            synchronized (starts) {
                if (made != null) starts.put(key, made);
                else {
                    if (none.size() >= NONE) none.clear();
                    none.add(key);
                }
                pending.remove(key);
            }
            if (made != null && !closed) changed.accept(made.box);
        });
        return null;
    }

    /** Stops laying structures out for this world. */
    public void close() { closed = true; }

    /**
     * One low-priority thread lays structures out for every world, in the order far columns asked: each start once,
     * kept in {@link #starts}. One thread keeps far workers free and adds no races among themselves on vanilla's
     * template caches.
     */
    private static final java.util.concurrent.ExecutorService LAYERS = java.util.concurrent.Executors.newSingleThreadExecutor(
            io.github.pirut.chunks3.util.NamedThreads.daemon("Far structures", Thread.MIN_PRIORITY));
    /** Starts waiting to be laid out, by key. */
    private final it.unimi.dsi.fastutil.longs.LongOpenHashSet pending = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
    private volatile boolean closed;
    /** Told where a structure was laid out, so far columns over it are made again with it. Any thread. */
    private final java.util.function.Consumer<BoundingBox> changed;

    @Nullable private Tops layOut(StructureSet set, ChunkPos chunk) {
        StructureStart start = start(set, chunk);
        if (start == null) return null;
        STARTS.incrementAndGet();
        Tops tops = place(start, chunk);
        if (tops != null) LAID.incrementAndGet();
        return tops;
    }

    /** The structure that starts in a chunk, picked as {@code ChunkGenerator.createStructures} picks it. */
    @Nullable private StructureStart start(StructureSet set, ChunkPos chunk) {
        List<StructureSet.StructureSelectionEntry> entries = new ArrayList<>(set.structures());
        WorldgenRandom random = new WorldgenRandom(new LegacyRandomSource(0L));
        random.setLargeFeatureSeed(seed, chunk.x, chunk.z);
        int total = 0;
        for (StructureSet.StructureSelectionEntry entry : entries) total += entry.weight();
        while (!entries.isEmpty()) {
            int pick = entries.size() == 1 ? 0 : -1;
            if (pick < 0) {
                int roll = random.nextInt(total);
                pick = 0;
                for (StructureSet.StructureSelectionEntry entry : entries) { roll -= entry.weight(); if (roll < 0) break; pick++; }
            }
            StructureSet.StructureSelectionEntry entry = entries.get(pick);
            Structure structure = entry.structure().value();
            if (structure.step() == GenerationStep.Decoration.SURFACE_STRUCTURES) {
                StructureStart start = structure.generate(level.registryAccess(), generator, generator.getBiomeSource(), randomState,
                        level.getServer().getStructureManager(), seed, chunk, 0, level, structure.biomes()::contains);
                if (start.isValid()) return start;
            }
            entries.remove(pick);
            total -= entry.weight();
        }
        return null;
    }

    /** Places a start's pieces on the far ground and keeps each block column's top. */
    @Nullable private Tops place(StructureStart start, ChunkPos chunk) {
        BoundingBox box = start.getBoundingBox();
        StructureLevel world = new StructureLevel(level, new Flat(), 0, level.getMinBuildHeight(), level.getHeight(), seaLevel,
                new BlockPos(chunk.getMinBlockX(), (box.minY() + box.maxY()) >> 1, chunk.getMinBlockZ()), level.getMinBuildHeight(), seed,
                RandomSource.create(seed ^ chunk.toLong()));
        WorldgenRandom random = new WorldgenRandom(new XoroshiroRandomSource(0L));
        for (int cx = box.minX() >> 4; cx <= box.maxX() >> 4; cx++) for (int cz = box.minZ() >> 4; cz <= box.maxZ() >> 4; cz++) {
            long decoration = random.setDecorationSeed(seed, cx << 4, cz << 4);
            random.setFeatureSeed(decoration, 0, GenerationStep.Decoration.SURFACE_STRUCTURES.ordinal());
            BoundingBox chunkBox = new BoundingBox(cx << 4, level.getMinBuildHeight(), cz << 4, (cx << 4) + 15, level.getMaxBuildHeight() - 1, (cz << 4) + 15);
            try { start.placeInChunk(world, null, generator, random, chunkBox, new ChunkPos(cx, cz)); }
            catch (java.util.ConcurrentModificationException clash) { throw clash; }
            catch (RuntimeException failure) { FAILED.incrementAndGet(); if (failures.getAndIncrement() < 5) Cubic.LOGGER.warn("A structure piece at chunk {} {} did not place for far terrain", cx, cz, failure); }
        }
        // Block columns: highest and lowest block above its ground, the top block, and what most of the column is.
        Long2ObjectOpenHashMap<int[]> columns = new Long2ObjectOpenHashMap<>();
        Map<Long, BlockState> topStates = new LinkedHashMap<>();
        Map<Long, Map<BlockState, Integer>> made = new LinkedHashMap<>();
        for (var entry : world.blocks.long2ObjectEntrySet()) {
            BlockState state = entry.getValue();
            if (!shows(state)) continue;
            BlockPos at = world.at(entry.getLongKey());
            if (at.getY() <= ground.top(at.getX(), at.getZ())) continue;
            long column = ChunkPos.asLong(at.getX(), at.getZ());
            int[] span = columns.get(column);
            if (span == null) columns.put(column, span = new int[]{at.getY(), at.getY()});
            if (at.getY() >= span[1]) { span[1] = at.getY(); topStates.put(column, state); }
            span[0] = Math.min(span[0], at.getY());
            made.computeIfAbsent(column, c -> new IdentityHashMap<>()).merge(state, 1, Integer::sum);
        }
        if (columns.isEmpty()) return null;
        int n = columns.size(), i = 0;
        int[] xs = new int[n], zs = new int[n], bottoms = new int[n], tops = new int[n];
        BlockState[] topState = new BlockState[n], body = new BlockState[n];
        for (var entry : columns.long2ObjectEntrySet()) {
            long column = entry.getLongKey();
            xs[i] = ChunkPos.getX(column);
            zs[i] = ChunkPos.getZ(column);
            bottoms[i] = entry.getValue()[0];
            tops[i] = entry.getValue()[1];
            topState[i] = topStates.get(column);
            BlockState best = topState[i];
            int most = 0;
            for (var weight : made.get(column).entrySet()) if (weight.getValue() > most) { most = weight.getValue(); best = weight.getKey(); }
            body[i] = best;
            i++;
        }
        if (laidOut.incrementAndGet() <= 3) Cubic.LOGGER.info("Far terrain: laid out {} at chunk {} with {} block columns", start.getStructure().getClass().getSimpleName(), chunk, n);
        return new Tops(xs, zs, bottoms, tops, topState, body, box);
    }

    /** Whether a placed block shows from afar: anything solid or leafy, not air, liquids, plants or torches. */
    static boolean shows(BlockState state) {
        if (state.isAir() || state.getBlock() instanceof LiquidBlock) return false;
        return state.blocksMotion() || state.is(net.minecraft.tags.BlockTags.LEAVES);
    }

    /** The world a structure is placed on: the far ground, stone under it, the sea over it up to sea level. */
    private final class Flat implements StructureLevel.Terrain {
        @Override public BlockState block(int x, int y, int z) {
            int top = ground.top(x, z);
            int g = top == Integer.MIN_VALUE ? seaLevel - 8 : top;
            if (y <= g) return Blocks.STONE.defaultBlockState();
            return y < seaLevel ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState();
        }
        @Override public int ground(int x, int z) { int top = ground.top(x, z); return top == Integer.MIN_VALUE ? seaLevel - 8 : top; }
        @Override public int water(int x, int z) { return ground.top(x, z) == Integer.MIN_VALUE ? seaLevel - 1 : Integer.MIN_VALUE; }
        @Override public Holder<Biome> biome(int x, int y, int z) {
            return generator.getBiomeSource().getNoiseBiome(x >> 2, y >> 2, z >> 2, randomState.sampler());
        }
    }
}
