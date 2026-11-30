package io.github.pirut.chunks3.gen;

import io.github.pirut.chunks3.Cubic;
import io.github.pirut.chunks3.far.Far;
import io.github.pirut.chunks3.far.FarOverlay;
import io.github.pirut.chunks3.mixin.ServerStorageAccess;
import io.github.pirut.chunks3.util.NamedThreads;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

/**
 * Buildings for far terrain worked out from the seed, without generating chunks, for a generator backed by a vanilla
 * {@link ChunkGenerator} (a hidden source level, as Axis Mundi runs). Vanilla's own structure placement says where
 * each surface structure set starts ({@link RandomSpreadStructurePlacement#getPotentialStructureChunk} and
 * {@link net.minecraft.world.level.levelgen.structure.placement.StructurePlacement#isStructureChunk}), vanilla's own
 * {@link Structure#generate} picks the structure and lays out its pieces (a village's jigsaw), and the pieces are
 * placed into a detached {@link StructureLevel} standing on the far ground, so what comes out is the very blocks the
 * structure places: its roofs, walls and paths. Each block column's top is kept, and a far column lays those tops
 * over its ground through a {@link FarOverlay}, so a village shows as houses with their own roofs.
 *
 * <p>Nothing here touches what live world generation uses. Templates come from a template manager of this world's
 * far terrain alone, so their caches (plain hash maps vanilla fills lazily) are never shared with worldgen threads.
 * Pieces are placed into a level with no live world behind it and a structure manager over that level: a piece
 * that asks for the live world (its server, chunk source, level data) fails, and is left out of the far view.
 *
 * <p>Layouts run on one low-priority thread per world, in the order far columns ask, and only while asked: a
 * candidate no far column has asked for in {@link #STALE_NANOS} (the player flew away) is dropped unlaid, the queue
 * holds at most {@link #QUEUE} candidates, and {@link #close} cancels what is left. Underground sets and
 * concentric-ring placements are left out: nothing of them shows from afar.
 */
public final class FarStructures {
    /** The levels buildings show at: up to 16-block voxels; wider ones would only show a village as a smudge. */
    public static final int MOST_LEVEL = 4;
    /** How far a structure's blocks reach from its start chunk's corner, in blocks: a village's spread. */
    private static final int REACH = 128;
    /** Laid-out structures kept, least recently used out first; and most candidates where nothing starts. */
    private static final int CACHE = 2048, NONE = 1 << 16;
    /** Most candidates waiting to be laid out; the oldest go first when more are asked for. */
    static final int QUEUE = 256;
    /** A waiting candidate no far column has asked for in this long is dropped. */
    static final long STALE_NANOS = 20_000_000_000L;

    private final ChunkGenerator generator;
    private final RandomState randomState;
    private final ChunkGeneratorStructureState state;
    private final long seed;
    private final FarFeatures.Ground ground;
    private final int seaLevel, minY, height;
    private final RegistryAccess registries;
    private final FeatureFlagSet flags;
    private final Registry<Biome> biomeRegistry;
    @Nullable private final WorldOptions worldOptions;
    private final StructureTemplateManager templates;
    /** Each surface structure's index among the surface structures, as vanilla seeds its decoration with it. */
    private final Map<Structure, Integer> decorationIndex = new IdentityHashMap<>();
    private final List<Holder<StructureSet>> sets = new ArrayList<>();
    /** Told where a structure was laid out, so far columns over it are made again with it. Any thread. */
    private final Consumer<BoundingBox> changed;

    /** Laid-out starts by set index and chunk, least recently used out first; guarded by {@link #lock}. */
    private final Map<Long, Tops> starts = new LinkedHashMap<>(256, 0.75F, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Long, Tops> eldest) { return size() > CACHE; }
    };
    /** Candidate chunks where nothing starts or shows, or whose layout failed; guarded by {@link #lock}. */
    private final LongOpenHashSet none = new LongOpenHashSet();
    /** Candidates waiting, oldest asked first; guarded by {@link #lock}. */
    private final LinkedHashMap<Long, Job> queue = new LinkedHashMap<>();
    private final Object lock = new Object();
    private final Thread worker;
    private volatile boolean closed;

    private record Job(long key, StructureSet set, ChunkPos chunk, long[] asked) {}

    /** A start's blocks as block columns: x, z, lowest and highest block of each, and the top's block and the column's. */
    record Tops(int[] x, int[] z, int[] bottom, int[] top, BlockState[] topState, BlockState[] body, BoundingBox box) {}

    /** Counts for diagnostics, across every world. */
    private static final AtomicLong SETS = new AtomicLong(), CANDIDATES = new AtomicLong(), STARTS = new AtomicLong(), LAID = new AtomicLong(),
            FAILED = new AtomicLong(), STALE = new AtomicLong(), SKIPPED_PIECES = new AtomicLong();

    /** What far structures have done so far, for diagnostics and the play-test. */
    public static String stats() {
        return SETS.get() + " surface structure sets, " + CANDIDATES.get() + " candidates queued, " + STALE.get() + " dropped unasked, "
                + STARTS.get() + " starts, " + LAID.get() + " laid out with blocks, " + SKIPPED_PIECES.get() + " pieces left out, " + FAILED.get() + " failed";
    }

    /**
     * Structures of {@code level}'s generator (a level nobody plays in, or the overworld whose seed a cubic world
     * shares), standing on {@code ground}: the far ground's top at a block column. Only values are taken from the
     * level (its generator, seed, registries and options); nothing laid out reads or writes it. {@code changed}
     * hears where each structure laid out in the background stands.
     */
    public FarStructures(ServerLevel level, FarFeatures.Ground ground, Consumer<BoundingBox> changed) {
        this.changed = changed;
        this.generator = level.getChunkSource().getGenerator();
        this.randomState = level.getChunkSource().randomState();
        this.state = level.getChunkSource().getGeneratorState();
        this.seed = state.getLevelSeed();
        this.ground = ground;
        this.seaLevel = generator.getSeaLevel();
        this.minY = level.getMinBuildHeight();
        this.height = level.getHeight();
        this.registries = level.registryAccess();
        this.flags = level.enabledFeatures();
        this.biomeRegistry = registries.registryOrThrow(Registries.BIOME);
        MinecraftServer server = level.getServer();
        this.worldOptions = server.getWorldData() == null ? null : server.getWorldData().worldGenOptions();
        this.templates = new StructureTemplateManager(server.getResourceManager(), ((ServerStorageAccess) (Object) server).chunks3$storageSource(),
                server.getFixerUpper(), registries.lookupOrThrow(Registries.BLOCK));
        int surface = 0;
        for (Structure structure : registries.registryOrThrow(Registries.STRUCTURE)) {
            if (structure.step() == GenerationStep.Decoration.SURFACE_STRUCTURES) decorationIndex.put(structure, surface++);
        }
        for (Holder<StructureSet> set : state.possibleStructureSets()) {
            if (!(set.value().placement() instanceof RandomSpreadStructurePlacement)) continue;
            boolean shows = false;
            for (StructureSet.StructureSelectionEntry entry : set.value().structures()) {
                shows |= entry.structure().value().step() == GenerationStep.Decoration.SURFACE_STRUCTURES;
            }
            if (shows) sets.add(set);
        }
        SETS.set(sets.size());
        Cubic.LOGGER.info("Far terrain: {} surface structure sets of {} laid out from the seed", sets.size(), state.possibleStructureSets().size());
        worker = NamedThreads.daemon("Far structures", Thread.MIN_PRIORITY).newThread(this::work);
        worker.start();
    }

    /**
     * Lays the structures over and around a column into {@code overlay}, block column by block column; parts
     * standing in summarized cubes are left to the real cubes. Returns how many block columns it laid.
     */
    public int stamp(FarColumn column, FarOverlay overlay) {
        if (overlay.level() > MOST_LEVEL || closed) return 0;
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
                        if (column.exploredAt(tops.x[i], tops.z[i], tops.bottom[i], tops.top[i])) continue;
                        overlay.column(tops.x[i], tops.z[i], tops.bottom[i], tops.top[i], tops.body[i], tops.topState[i]);
                        laid++;
                    }
                }
            }
        }
        return laid;
    }

    /**
     * A start's tops if laid out already; otherwise null, and unless it is known to have none it is queued (or, if
     * queued, marked as still wanted) for the layout thread, which tells {@link #changed} where it stands once done.
     */
    @Nullable private Tops tops(int index, StructureSet set, ChunkPos chunk) {
        long key = (long) index << 48 ^ chunk.toLong();
        synchronized (lock) {
            Tops known = starts.get(key);
            if (known != null) return known;
            if (none.contains(key) || closed) return null;
            Job waiting = queue.get(key);
            if (waiting != null) {
                waiting.asked[0] = System.nanoTime();
                return null;
            }
            if (queue.size() >= QUEUE) {
                Iterator<Job> oldest = queue.values().iterator();
                oldest.next();
                oldest.remove();
                STALE.incrementAndGet();
            }
            queue.put(key, new Job(key, set, chunk, new long[]{System.nanoTime()}));
            CANDIDATES.incrementAndGet();
            lock.notifyAll();
        }
        return null;
    }

    private void work() {
        while (!closed) {
            Job job;
            synchronized (lock) {
                while (!closed && queue.isEmpty()) {
                    try { lock.wait(); }
                    catch (InterruptedException stop) { return; }
                }
                if (closed) return;
                Iterator<Job> first = queue.values().iterator();
                job = first.next();
                first.remove();
                if (System.nanoTime() - job.asked[0] > STALE_NANOS) {
                    // Nobody asked for it lately: the columns that wanted it are gone. Asked for again, it queues again.
                    STALE.incrementAndGet();
                    continue;
                }
            }
            Tops made = null;
            try {
                if (job.set.placement().isStructureChunk(state, job.chunk.x, job.chunk.z)) made = layOut(job.set, job.chunk);
            } catch (RuntimeException failure) {
                // A layout that failed is discarded, never kept as laid out, and not tried again this session.
                made = null;
                // Expected for structures every piece of which needs the live world (monuments spawn their guardians,
                // ocean ruins fill their chests): counted, and only logged when debugging.
                FAILED.incrementAndGet();
                Cubic.LOGGER.debug("Far terrain left out the structure at chunk {} ({})", job.chunk, String.valueOf(failure));
            }
            if (closed) return;
            synchronized (lock) {
                if (made != null) starts.put(job.key, made);
                else {
                    if (none.size() >= NONE) none.clear();
                    none.add(job.key);
                }
            }
            if (made != null) changed.accept(made.box);
        }
    }

    /** Stops laying structures out for this world: what waits is dropped, and the layout thread ends. */
    public void close() {
        closed = true;
        synchronized (lock) {
            queue.clear();
            lock.notifyAll();
        }
        worker.interrupt();
    }

    /** Candidates waiting, for tests and diagnostics. */
    int waiting() { synchronized (lock) { return queue.size(); } }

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
                StructureStart start = structure.generate(registries, generator, generator.getBiomeSource(), randomState, templates, seed, chunk, 0,
                        net.minecraft.world.level.LevelHeightAccessor.create(minY, height), structure.biomes()::contains);
                if (start.isValid()) return start;
            }
            entries.remove(pick);
            total -= entry.weight();
        }
        return null;
    }

    @Nullable private Tops layOut(StructureSet set, ChunkPos chunk) {
        StructureStart start = start(set, chunk);
        if (start == null) return null;
        STARTS.incrementAndGet();
        Tops tops = place(start, chunk);
        if (tops != null) LAID.incrementAndGet();
        return tops;
    }

    /**
     * Places a start's pieces on the far ground, chunk by chunk as worldgen does (each chunk's decoration seed with the
     * structure's registered index), and keeps each block column's top. A piece that needs the live world is left out
     * whole: a first placing on a level thrown away finds those pieces, and the second places only the rest. Null when
     * nothing is left to show (an ocean monument, whose every piece spawns its guardians).
     */
    @Nullable private Tops place(StructureStart start, ChunkPos chunk) {
        BoundingBox box = start.getBoundingBox();
        List<StructurePiece> pieces = start.getPieces();
        if (pieces.isEmpty()) return null;
        java.util.Set<StructurePiece> left = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        placeAll(start, chunk, left);
        if (left.size() == pieces.size()) {
            SKIPPED_PIECES.addAndGet(left.size());
            return null;
        }
        StructureLevel world = left.isEmpty() ? lastPlaced : placeAll(start, chunk, left);
        SKIPPED_PIECES.addAndGet(left.size());
        lastPlaced = null;
        // Block columns: highest and lowest block above its ground, the top block, and what most of the column is.
        Long2ObjectOpenHashMap<int[]> columns = new Long2ObjectOpenHashMap<>();
        Map<Long, BlockState> topStates = new LinkedHashMap<>();
        Map<Long, Map<BlockState, Integer>> made = new LinkedHashMap<>();
        for (var entry : world.blocks.long2ObjectEntrySet()) {
            BlockState blockState = entry.getValue();
            if (!shows(blockState)) continue;
            BlockPos pos = world.at(entry.getLongKey());
            if (pos.getY() <= ground.top(pos.getX(), pos.getZ())) continue;
            long column = ChunkPos.asLong(pos.getX(), pos.getZ());
            int[] span = columns.get(column);
            if (span == null) columns.put(column, span = new int[]{pos.getY(), pos.getY()});
            if (pos.getY() >= span[1]) { span[1] = pos.getY(); topStates.put(column, blockState); }
            span[0] = Math.min(span[0], pos.getY());
            made.computeIfAbsent(column, c -> new IdentityHashMap<>()).merge(blockState, 1, Integer::sum);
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
        return new Tops(xs, zs, bottoms, tops, topState, body, box);
    }

    /** The level {@link #placeAll} placed into last; layout thread only. */
    @Nullable private StructureLevel lastPlaced;

    /**
     * Places every piece of a start but those in {@code left} into a fresh detached level, in worldgen's order. A piece
     * that fails has whatever it wrote in that chunk taken back and joins {@code left}. Returns the level.
     */
    private StructureLevel placeAll(StructureStart start, ChunkPos chunk, java.util.Set<StructurePiece> left) {
        BoundingBox box = start.getBoundingBox();
        StructureLevel world = StructureLevel.detached(registries, flags, biomeRegistry, new Flat(), minY, height, seaLevel,
                new BlockPos(chunk.getMinBlockX(), (box.minY() + box.maxY()) >> 1, chunk.getMinBlockZ()), minY, seed, RandomSource.create(seed ^ chunk.toLong()));
        StructureManager structures = worldOptions == null ? null : new StructureManager(world, worldOptions, null);
        List<StructurePiece> pieces = start.getPieces();
        BoundingBox first = pieces.get(0).getBoundingBox();
        BlockPos middle = first.getCenter(), pivot = new BlockPos(middle.getX(), first.minY(), middle.getZ());
        int index = decorationIndex.getOrDefault(start.getStructure(), 0);
        WorldgenRandom random = new WorldgenRandom(new XoroshiroRandomSource(0L));
        for (int cx = box.minX() >> 4; cx <= box.maxX() >> 4; cx++) for (int cz = box.minZ() >> 4; cz <= box.maxZ() >> 4; cz++) {
            long decoration = random.setDecorationSeed(seed, cx << 4, cz << 4);
            random.setFeatureSeed(decoration, index, GenerationStep.Decoration.SURFACE_STRUCTURES.ordinal());
            BoundingBox chunkBox = new BoundingBox(cx << 4, minY, cz << 4, (cx << 4) + 15, minY + height - 1, (cz << 4) + 15);
            ChunkPos at = new ChunkPos(cx, cz);
            for (StructurePiece piece : pieces) {
                if (left.contains(piece) || !piece.getBoundingBox().intersects(chunkBox)) continue;
                world.beginJournal();
                try {
                    piece.postProcess(world, structures, generator, random, chunkBox, at, pivot);
                    world.endJournal();
                } catch (RuntimeException needsLiveWorld) {
                    world.rollBack();
                    left.add(piece);
                }
            }
        }
        lastPlaced = world;
        return world;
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
