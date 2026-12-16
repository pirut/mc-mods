package io.github.pirut.chunks3;

import io.github.pirut.chunks3.util.NamedThreads;
import io.github.pirut.chunks3.util.TickShare;
import io.github.pirut.chunks3.diagnostics.PerfFailures;
import io.github.pirut.chunks3.far.FarServer;
import io.github.pirut.chunks3.gen.CubeExtras;
import io.github.pirut.chunks3.gen.CubeGenerator;
import io.github.pirut.chunks3.gen.CubePending;
import io.github.pirut.chunks3.net.CubePayloads;
import io.github.pirut.chunks3.net.LocalPipe;
import io.github.pirut.chunks3.net.Throttle;
import io.github.pirut.chunks3.platform.Platform;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongPredicate;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import java.util.function.LongConsumer;
import java.util.function.LongFunction;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.util.Mth;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Server cube authority: generates or loads cubes around players on worker threads, adopts them
 * on the server thread, streams them to watching players nearest first (what they look at before what is behind them), random-ticks them and
 * saves edited cubes.
 */
public final class ServerCubeWorld extends CubeWorld {
    private static final int MAX_PENDING = 768, MAX_ADOPT_PER_TICK = 768, SEND_CUBES_PER_TICK = 384, LOCAL_SEND_CUBES_PER_TICK = 512, LIGHT_PER_TICK = 16;
    private static final AtomicInteger THREADS = new AtomicInteger();

    private final ServerLevel server;
    private final CubeGenerator generator;
    private final CubeStorage storage;
    private final CubeCodec codec;
    private final ExecutorService workers;
    /** How many near workers there are: also how many {@link #generateFresh} attempts run at once. */
    private final int nearThreads;
    /** Reads cubes from the save ahead of the workers, which generate the rest. */
    private final ExecutorService reads;
    /** Set as the world starts closing, before its last save. */
    private volatile boolean closing;
    private final FarServer far;
    private final ZoomServer zoom;
    private final PendingCubes pending = new PendingCubes();
    /** Cubes whose generation failed (say, terrain data was unreachable), backing off until they are tried again. */
    private final FailureRetries failureRetries;
    private int failures;
    /** Cubes waiting on their generator's data ({@link CubePending}), off the workers. */
    private final ParkedCubes parked = new ParkedCubes();
    /** Cubes {@link #readyAround} asked for (an arrival waiting on them), with the tick last asked: a parked one stays. */
    private final Long2IntOpenHashMap arrivalAsked = new Long2IntOpenHashMap();
    /** {@link CubeGenerator#prepareAround} for each player. */
    private final NearPrefetch prefetch;
    private final ConcurrentLinkedQueue<Ready> ready = new ConcurrentLinkedQueue<>();
    private final Map<UUID, Watcher> watchers = new HashMap<>();
    /** Players' cube positions and the reach around them, for workers deciding whether a request is still wanted. */
    private volatile int[] wantedAround = new int[0];
    private volatile int wantedH, wantedV;
    /** Flying players' surface cubes (see {@link SurfaceFlight}); each set is left unchanged once published. */
    private volatile LongSet[] wantedSurfaces = new LongSet[0];
    /** Requests workers dropped as no longer wanted, to take off {@code pending} on the server thread. */
    private final java.util.concurrent.ConcurrentLinkedQueue<Long> droppedKeys = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private final java.util.concurrent.atomic.LongAdder generated = new java.util.concurrent.atomic.LongAdder(), dropped = new java.util.concurrent.atomic.LongAdder();
    private final Set<BlockPos> changed = new HashSet<>();
    private final LongOpenHashSet changedColumns = new LongOpenHashSet();
    /** Gameplay light per cube, computed on workers when first asked for; stamps count invalidations. */
    private final Long2ObjectOpenHashMap<Lit> light = new Long2ObjectOpenHashMap<>();
    private final Long2IntOpenHashMap lightStamps = new Long2IntOpenHashMap();
    private final LongLinkedOpenHashSet lightWanted = new LongLinkedOpenHashSet();
    private final LongOpenHashSet lightPending = new LongOpenHashSet();
    private final ConcurrentLinkedQueue<Lit> lit = new ConcurrentLinkedQueue<>();
    /** Freshly generated surface cubes still owed their first animals. */
    private final LongOpenHashSet unpopulated = new LongOpenHashSet();
    /** Entities that freshly generated cubes start with (chest minecarts), placed once their chunk ticks entities. */
    private final Long2ObjectOpenHashMap<List<CompoundTag>> unplacedEntities = new Long2ObjectOpenHashMap<>();
    private int ticks;
    private boolean closed;
    /** The server is stopping: no new requests, every lease waiting has failed. */
    private volatile boolean stopping;
    private final CubeLeases leases = new CubeLeases();
    /** Lease cubes this world may still ask for this tick (see {@link LeaseAllowance}). */
    private final LeaseAllowance leaseAllowance = new LeaseAllowance(MAX_PENDING);
    /** The players' pass stops this short of {@link #MAX_PENDING}: the rest is the leases' (see {@link LeaseAllowance}). */
    private static final int PLAYER_PENDING = LeaseAllowance.playerCap(MAX_PENDING);
    /** Extras fresh cubes still owe the world (see {@link CubeExtras}), until their carrier chunk and neighbors load. */
    private final Long2ObjectOpenHashMap<CubeExtras> owedExtras = new Long2ObjectOpenHashMap<>();
    /** Tasks generators post for the server thread ({@link #serverExecutor}), run each tick and while {@link #loadNow} waits. */
    private final ServerTasks serverTasks;
    /**
     * Where {@link #loadNow} has cubes made while the server thread waits: its own threads, never a worker pool slot,
     * which might be held by work that is waiting on the server thread in turn.
     */
    private final ExecutorService syncWorkers;
    private static final AtomicInteger SYNC_THREADS = new AtomicInteger();
    /** Cubes {@link #loadNow} is making, so a nested call for the same cube waits on the same work. */
    private final Long2ObjectOpenHashMap<CompletableFuture<Ready>> syncLoads = new Long2ObjectOpenHashMap<>();
    @Nullable private final int[] spawnBands;

    /**
     * Rock buried under the ground is out of sight from above it, and a player on the surface gets only the
     * cubes holding the ground, the air over it and, near them, the rock under it: buried cubes further out
     * are not made at all, and the client gets a plain rock stand-in so the ground shows no hole and needs
     * no faces under it. A player who goes underground gets everything around again, nearest first.
     * {@code -Dchunks3.cubic.buried=true} makes every cube, as before.
     */
    private static final boolean ALL_BURIED = Boolean.getBoolean("chunks3.cubic.buried");
    /** Columns across around a surface player whose buried cubes are made anyway: room to dig down and around at full speed. */
    private static final int NEAR = 3;
    private static final int COVER = ColumnSurveys.COVER;
    /** Lowest ground of cube columns from the workers, and which cubes count as buried; see {@link ColumnSurveys}. */
    private final ColumnSurveys surveys;
    /** Whether any player flew over the ground at the last plan; see {@link #quietCap}. */
    private boolean anyFlying;
    private final PalettedContainer<BlockState> standInStates;
    private final PalettedContainer<Holder<Biome>> standInBiomes;
    private final byte[] standIn;
    /** Lock-free live-cube count per cube column so off-thread readers (e.g. ZoomSource) can skip server-thread hops when empty. */
    private final ConcurrentHashMap<Long, Integer> loadedColumns = new ConcurrentHashMap<>();
    /**
     * Cubes at or above this cube Y hold nothing the generator made (see {@link JetStream#CLEAR_SKY}), so only players
     * build there. A glider in the jet stream gets no other cubes, so it gets these: they are few, and without them it
     * would fly straight through a build.
     */
    static final int SKY_CUBE = (Cubic.CLEAR_SKY >> 4) - 2;
    /**
     * Cubes across and up or down around a glider that its sky builds are kept loaded and sent within. At cruise (72
     * blocks a tick) 64 cubes is about 14 ticks of flight: time to read one from the save and send it before it is reached.
     */
    static final int SKY_REACH = 64, SKY_REACH_V = 8;
    /** Any thread: the generator revision each cube was made under, where it is not 0 (see {@link CubeGenerator#revision}). */
    private final java.util.concurrent.ConcurrentHashMap<Long, Integer> revisions = new java.util.concurrent.ConcurrentHashMap<>();

    /** Server thread: saved or built cubes at {@link #SKY_CUBE} or above, from the save at startup and from play since. */
    private final LongOpenHashSet skyBuilds = new LongOpenHashSet();

    /**
     * A loaded or generated cube; a null section means generating it failed. {@code surface} marks cubes holding the
     * ground still owed their first animals; {@code edited} marks saved cubes changed by play; {@code needsSave} marks fresh
     * ground and migrated saved palettes to write back.
     */
    /** A cube made or read off the server thread; {@code baseline} is its column's generated sky tops, read there too, or null. */
    private record Ready(long key, int x, int y, int z, @Nullable LevelChunkSection section, List<CompoundTag> blockEntities,
                         List<CompoundTag> entities, boolean edited, boolean surface, boolean needsSave, @Nullable RuntimeException failure, int open,
                         @Nullable CubeExtras extras, @Nullable int[] baseline) {
        Ready withBaseline(@Nullable int[] tops) {
            return new Ready(key, x, y, z, section, blockEntities, entities, edited, surface, needsSave, failure, open, extras, tops);
        }

        /** Not made: {@code failure} is why, or null when nothing should be retried (the server stopping). */
        /** A cube whose read or generation ended in any failure, an Error included: a gap tried again shortly, never a key left pending. */
        static Ready failed(long key, int x, int y, int z, Throwable failure) {
            if (failure instanceof RuntimeException known) return failed(key, x, y, z, known);
            Cubic.LOGGER.error("Cube {} failed with an error; it is tried again shortly", CubeKey.toString(key), failure);
            return failed(key, x, y, z, new RuntimeException(failure));
        }

        static Ready failed(long key, int x, int y, int z, @Nullable RuntimeException failure) {
            return new Ready(key, x, y, z, null, List.of(), List.of(), false, false, false, failure, 0, null, null);
        }
    }
    private record Lit(long key, int stamp, @Nullable byte[] values) {}

    private static final class Watcher {
        final ServerPlayer player;
        LongSet portalView = LongSets.EMPTY_SET;
        final LongOpenHashSet sent = new LongOpenHashSet();
        /** Buried cubes sent as plain rock stand-ins, not made yet. */
        final LongOpenHashSet stood = new LongOpenHashSet();
        /** Underground (in a mine or a deep cave): every cube around is made, as rock is all there is to see. */
        boolean deep;
        /** The worker read of the ground under the player that {@link #deep} waits on, one at a time. */
        @Nullable CompletableFuture<?> groundAsked;
        /** Flying over the ground (see {@link SurfaceFlight}): rock under it is left out, even near. */
        boolean flying;
        /** Highest ground or water of the cube column the player is in, or was in last while this one is surveyed; with {@link SurfaceFlight} on. */
        int ground = Integer.MIN_VALUE;
        /** Surface cubes sent while flying; replaced, never changed, so workers may read it. */
        LongSet surface = LongSets.EMPTY_SET;
        final SurfaceFlight.Plan plan = new SurfaceFlight.Plan();
        int planX, planY, planZ, planSector;
        @Nullable CubeOffsets planOffsets;
        final LongOpenHashSet columns = new LongOpenHashSet();
        final List<CubePayloads.Change> changes = new ArrayList<>();
        /** Last {@link LocalPipe#cubeEpoch} synced with this watcher so client respawn resets re-stream cubes. */
        long localPipeEpoch;
        Watcher(ServerPlayer player) { this.player = player; }
    }

    public ServerCubeWorld(ServerLevel level, CubeGenerator generator) {
        super(level);
        this.server = level;
        this.generator = generator;
        generator.attach(level);
        this.failureRetries = new FailureRetries(generator::missingData);
        this.prefetch = new NearPrefetch(generator);
        this.codec = new CubeCodec(level.registryAccess().registryOrThrow(Registries.BIOME), generator::savedBlockStates);
        var biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        this.standInStates = new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES);
        this.standInBiomes = new PalettedContainer<>(biomes.asHolderIdMap(), biomes.getHolderOrThrow(net.minecraft.world.level.biome.Biomes.PLAINS), PalettedContainer.Strategy.SECTION_BIOMES);
        this.standIn = CubeCodec.sectionBytes(new LevelChunkSection(this.standInStates, this.standInBiomes));
        this.storage = new CubeStorage(DimensionType.getStorageFolder(level.dimension(),
                level.getServer().getWorldPath(LevelResource.ROOT)).resolve("cubes"));
        storage.onProblem(problem -> {
            problemNotes.add(problemNote(problem));
            FarServer columns = far();
            // Only for a file set aside, whose area generates again. One that merely could not be read just now
            // (a virus scanner or sync tool holding it) is left as it is, and so are the far columns made from it:
            // emptying them cost up to the whole far store, some 40 s of every core to make again.
            if (columns != null && problem.keptAs() != null) columns.savesLost();
        });
        this.far = new FarServer(generator, storage, codec, level.registryAccess().registryOrThrow(Registries.BIOME));
        this.zoom = new ZoomServer(this);
        int threads = Math.clamp(Integer.getInteger("chunks3.cubes.threads",
                Math.clamp(Runtime.getRuntime().availableProcessors() / 2, 2, 16)), 1, 32);
        this.nearThreads = threads;
        this.workers = Executors.newFixedThreadPool(threads, NamedThreads.numbered("Cube worker", THREADS, Thread.NORM_PRIORITY - 1));
        this.reads = Executors.newFixedThreadPool(4, NamedThreads.numbered("Cube reader", THREADS, Thread.NORM_PRIORITY - 1));
        this.syncWorkers = Executors.newCachedThreadPool(NamedThreads.numbered("Cube sync worker", SYNC_THREADS, Thread.NORM_PRIORITY));
        CubicDimension dimension = Cubic.dimension(level.dimension());
        this.spawnBands = dimension == null ? null : dimension.spawnBands();
        this.serverTasks = new ServerTasks(() -> level.getServer().execute(this::runServerTasks));
        this.surveys = new ColumnSurveys(SurfaceFlight.ENABLED, ALL_BURIED, workers,
                (column, x, z) -> ColumnSurvey.of(column, x, z, generator, storage, SurfaceFlight.ENABLED));
        this.untouchedStores = new UntouchedStoreQueue<>(
                () -> closed,
                cubes::get,
                this.storage::put,
                entry -> entry.owedAnimals() == unpopulated.contains(entry.key())
                        && Objects.equals(entry.entities(), unplacedEntities.getOrDefault(entry.key(), List.of())),
                (key, failure) -> Cubic.LOGGER.error("Could not store cube {}", CubeKey.toString(key), failure),
                UntouchedStoreQueue.DEFAULT_DRAIN_TIMEOUT_MILLIS,
                System::nanoTime,
                server.getServer()::isSameThread);
        workers.execute(() -> {
            try {
                long[] found = storage.savedFrom(SKY_CUBE).toLongArray();
                if (found.length > 0) server.getServer().execute(() -> {
                    if (!server.getServer().isSameThread() || closed || closing) return;
                    skyBuilds.addAll(LongArrayList.wrap(found));
                });
            } catch (IOException | RuntimeException failure) {
                Cubic.LOGGER.error("Could not list builds in the sky", failure);
            }
        });
    }

    public CubeGenerator generator() { return generator; }

    /** The save this world reads its cubes from, for read-only snapshots ({@link ZoomSource}). */
    CubeStorage storage() { return storage; }

    /** How this world's cubes are written and read, for read-only snapshots ({@link ZoomSource}). */
    CubeCodec codec() { return codec; }

    /** The level this world is the cubes of. */
    ServerLevel serverLevel() { return server; }
    @Override public double mercatorMetresPerBlock() { return generator.mercatorMetresPerBlock(); }
    @Override public double latitude(double x, double z) { return generator.latitude(x, z); }
    public FarServer far() { return far; }

    public ZoomServer zoom() { return zoom; }

    /** Times the server thread read the terrain for a column's sky tops; for checks that a path never does. */
    private final java.util.concurrent.atomic.LongAdder syncTerrainReads = new java.util.concurrent.atomic.LongAdder();
    public long syncTerrainReads() { return syncTerrainReads.sum(); }

    /** Weather left out (snow and ice, lightning) in columns whose height isn't known yet; for checks. */
    private final java.util.concurrent.atomic.LongAdder weatherLeftOut = new java.util.concurrent.atomic.LongAdder();
    public long weatherLeftOut() { return weatherLeftOut.sum(); }

    /**
     * Server thread, from vanilla's chunk tick. Whether its weather (snow and ice, lightning) may run in a cube
     * column: with a player near, as ever; else only once the column's sky tops are known, read off this thread
     * for its held cubes (see {@link ChunkTickets#weatherRuns}). A column kept by a chunk ticket before its
     * cubes are in, or one whose loader waits for the cap, is force-ticked by NeoForge's loaders, and working
     * out its height for the weather read the terrain here.
     */
    public boolean weatherRuns(int chunkX, int chunkZ) {
        long column = CubeKey.column(chunkX, chunkZ);
        boolean runs = ChunkTickets.weatherRuns(columnWatched(column, horizontalRadius() + 2), tops.containsKey(column));
        if (!runs) weatherLeftOut.increment();
        return runs;
    }

    /**
     * The generator's ground, which the server thread asks for (sending tops, lighting, spawning)
     * beside cubes not yet made: where its data is missing, as with a data server down, that is
     * unknown for now rather than a crash.
     */
    @Override protected int baselineTop(int x, int z) {
        if (server.getServer().isSameThread()) syncTerrainReads.increment();
        try { return generator.skyTopY(x, z); }
        catch (RuntimeException failure) {
            if (generator.missingData(failure) || CubePending.in(failure) != null) return UNKNOWN_TOP;
            throw failure;
        }
    }

    @Override protected void topChanged(int x, int z, int oldTop, int top) {
        changedColumns.add(CubeKey.column(x >> 4, z >> 4));
        zoom.noteEdit(x >> 4, z >> 4);
        int low = Math.min(oldTop, top) >> 4, high = Math.max(oldTop, top) >> 4;
        if (high - low > 64) low = high - 64;
        for (int cy = low - 1; cy <= high + 1; cy++) {
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) staleLight(CubeKey.pack((x >> 4) + dx, cy, (z >> 4) + dz));
        }
    }

    @Override protected void onStateStored(Cube cube, BlockPos pos, BlockState old, BlockState state) {
        trackLiveEdited(cube);
        zoom.noteEdit(cube.x, cube.z);
        if (cube.y >= SKY_CUBE && !state.isAir()) skyBuilds.add(cube.key);
        if (old.getLightEmission() != state.getLightEmission() || CubeLight.opacity(old) != CubeLight.opacity(state)) staleLightAround(cube.x, cube.y, cube.z);
    }

    /** Light is recomputed and every watcher holding the cube is sent it again whole. */
    @Override protected void onRewritten(Cube cube) {
        trackLiveEdited(cube);
        zoom.noteEdit(cube.x, cube.z);
        staleLightAround(cube.x, cube.y, cube.z);
        long column = CubeKey.column(cube.x, cube.z);
        for (Watcher watcher : watchers.values()) {
            if (watcher.sent.remove(cube.key)) watcher.columns.remove(column);
        }
    }

    @Override protected void adopt(Cube cube) {
        boolean isNew = cubes.get(cube.key) != cube;
        super.adopt(cube);
        if (isNew) loadedColumns.merge(CubeKey.column(cube.x, cube.z), 1, Integer::sum);
    }

    @Override protected void forget(Cube cube) {
        boolean existed = cubes.get(cube.key) == cube;
        super.forget(cube);
        long col = CubeKey.column(cube.x, cube.z);
        if (existed) loadedColumns.computeIfPresent(col, (k, count) -> count <= 1 ? null : count - 1);
        LongOpenHashSet editedSet = liveEditedByColumn.get(col);
        if (editedSet != null) { editedSet.remove(cube.key); if (editedSet.isEmpty()) liveEditedByColumn.remove(col); }
        owedExtras.remove(cube.key);
        revisions.remove(cube.key);
        light.remove(cube.key);
        lightStamps.remove(cube.key);
    }

    /** Any thread. Lock-free check whether any live cube is loaded in cube column {@code (cubeX, cubeZ)}. */
    public boolean hasLoadedColumn(int cubeX, int cubeZ) {
        return loadedColumns.containsKey(CubeKey.column(cubeX, cubeZ));
    }

    /** Any thread. Lock-free check whether any live cube is loaded in {@code [minX, maxX] x [minZ, maxZ]}. */
    public boolean hasLoadedIn(int minX, int maxX, int minZ, int maxZ) {
        if (loadedColumns.isEmpty()) return false;
        for (int cz = minZ; cz <= maxZ; cz++) {
            for (int cx = minX; cx <= maxX; cx++) {
                if (loadedColumns.containsKey(CubeKey.column(cx, cz))) return true;
            }
        }
        return false;
    }

    @Override public void blockChanged(BlockPos pos) {
        if (Cubic.TRACE) Cubic.LOGGER.info("cubic: server change at {} (cube loaded: {})", pos, cubes.containsKey(CubeKey.ofBlock(pos)));
        if (cubes.containsKey(CubeKey.ofBlock(pos))) changed.add(pos.immutable());
    }

    // Loading ------------------------------------------------------------------------------------

    /**
     * Queues a cube for loading or generation; false when it is loaded, queued, parked on its data or waiting to retry.
     * Unless {@code always}, a worker skips it if no player still wants it when its turn comes, so
     * a player travelling fast does not leave a queue of cubes behind that hold up the ones ahead.
     */
    private boolean request(long key, boolean always) {
        if (!admitting() || cubes.containsKey(key) || pending.contains(key) || parked.contains(key)) return false;
        if (failureRetries.isBlocked(key, ticks)) return false;
        int x = CubeKey.x(key), y = CubeKey.y(key), z = CubeKey.z(key);
        // An untouched save of this cube still being written lands first; unexplored regions skip the reader pool straight to workers.
        if (!untouchedStores.tryDrainKeyNow(key)) return false;
        if (!storage.hasRegion(key)) {
            pending.add(key);
            try {
                workers.execute(() -> {
                    try {
                        TickShare.giveWay();
                        if (closing || !admitting()) { droppedKeys.add(key); return; }
                        if (always || wanted(x, y, z)) { ready.add(generateCube(key, x, y, z)); generated.increment(); }
                        else { droppedKeys.add(key); dropped.increment(); }
                    } catch (Throwable failure) {
                        ready.add(Ready.failed(key, x, y, z, failure));
                    }
                });
                return true;
            } catch (RejectedExecutionException rejected) {
                pending.dropped(key);
                return false;
            }
        }
        return submitReadRequest(key, pending::add, pending::dropped, untouchedStores, reads, () -> {
            // A read queued as the world closes would hold its region's lock against the last save; once the server is
            // stopping the generator has let go of its waits, so nothing queued is started.
            if (closing || !admitting()) { droppedKeys.add(key); return; }
            if (!always && !wanted(x, y, z)) { droppedKeys.add(key); dropped.increment(); return; }
            Ready saved;
            // An Error here (out of memory decoding, a mod's class failing to link) once ended the task with the
            // key still pending: a hole for good, and after enough of them no cube loaded for anyone.
            try { saved = readSaved(key, x, y, z); }
            catch (Throwable failure) { ready.add(Ready.failed(key, x, y, z, failure)); return; }
            if (saved != null) {
                primeTops(x, z).whenComplete((tops, failure) -> {
                    if (closing) {
                        droppedKeys.add(key);
                        return;
                    }
                    if (failure != null) {
                        Throwable cause = failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;
                        if (cause instanceof CancellationException) {
                            droppedKeys.add(key);
                        } else {
                            // Pending data (CubePending) parks the cube; missing data backs off, as a generation failure does.
                            ready.add(Ready.failed(key, x, y, z, cause instanceof RuntimeException r ? r : new RuntimeException(cause)));
                        }
                        return;
                    }
                    ready.add(saved.withBaseline(tops));
                    generated.increment();
                });
                return;
            }
            try {
                workers.execute(() -> {
                    try {
                        TickShare.giveWay();
                        if (!admitting()) { droppedKeys.add(key); return; }
                        if (always || wanted(x, y, z)) { ready.add(generateCube(key, x, y, z)); generated.increment(); }
                        else { droppedKeys.add(key); dropped.increment(); }
                    } catch (Throwable failure) {
                        ready.add(Ready.failed(key, x, y, z, failure));
                    }
                });
            } catch (RejectedExecutionException rejected) {
                droppedKeys.add(key);
            }
        });
    }

    /**
     * Attempts a non-blocking drain of any pending untouched store for {@code key} before dispatching
     * {@code readTask}: if the pending snapshot is still encoding or failed to write, defers the reload
     * (returning {@code false}) without blocking the server thread or reading stale storage.
     */
    static boolean submitReadRequest(long key, LongOpenHashSet pending, UntouchedStoreQueue<?> untouchedStores,
                                     Executor reads, Runnable readTask) {
        return submitReadRequest(key, pending::add, pending::remove, untouchedStores, reads, readTask);
    }

    /** As above, with the pending set as a claim and a release. */
    static boolean submitReadRequest(long key, LongPredicate claim, LongConsumer release, UntouchedStoreQueue<?> untouchedStores,
                                     Executor reads, Runnable readTask) {
        if (!untouchedStores.tryDrainKeyNow(key)) return false;
        claim.test(key);
        try {
            reads.execute(readTask);
            return true;
        } catch (RejectedExecutionException rejected) {
            release.accept(key);
            return false;
        }
    }

    /** Workers: whether a cube is still near a player, as of the last tick. */
    private boolean wanted(int x, int y, int z) {
        LongSet[] surfaces = wantedSurfaces;
        if (surfaces.length > 0) {
            long key = CubeKey.pack(x, y, z);
            for (LongSet surface : surfaces) if (surface.contains(key)) return true;
        }
        int[] at = wantedAround;
        int h = wantedH, v = wantedV;
        for (int i = 0; i + 2 < at.length; i += 3) if (CubeOffsets.within(x - at[i], y - at[i + 1], z - at[i + 2], h, v)) return true;
        return false;
    }

    /** A cube read from the save, or generated where it is not saved (or its save cannot be read). */
    private Ready produce(long key, int x, int y, int z) {
        Ready saved = readSaved(key, x, y, z);
        return saved != null ? saved : generateCube(key, x, y, z);
    }

    /** A saved cube, or null where it is not saved or its save cannot be read (then it is generated again). */
    @Nullable private Ready readSaved(long key, int x, int y, int z) {
        try {
            CompoundTag saved = storage.read(key);
            if (saved == null) return null;
            // Saved untouched from terrain that has changed since: made again from what it is now.
            int revision = generator.revision(x, y, z);
            if (saved.getBoolean(CubeCodec.UNTOUCHED)) {
                if (saved.getInt(CubeCodec.REVISION) != revision) return null;
                if (revision != 0) revisions.put(key, revision);
            }
            CubeCodec.Decoded decoded = codec.read(saved);
            generator.loaded(x, y, z);
            CubeExtras owed = savedExtras(saved);
            return new Ready(key, x, y, z, decoded.section(), decoded.blockEntities(), CubeCodec.tags(saved, CubeCodec.ENTITIES),
                    !saved.getBoolean(CubeCodec.UNTOUCHED), saved.getBoolean(CubeCodec.UNPOPULATED), decoded.migrated(), null, openFaces(decoded.section()), owed, null);
        } catch (IOException | RuntimeException failure) {
            Cubic.LOGGER.error("Could not read saved cube {}; regenerating it", CubeKey.toString(key), failure);
            return null;
        }
    }

    /** A generated cube; a failure is a gap tried again shortly. Not made, and not retried, once the server is stopping. */
    private Ready generateCube(long key, int x, int y, int z) {
        // Checked again right before generating: the stop may have been asked for while the save was read, or before
        // a sync worker started.
        if (!admitted(this::admitting)) return Ready.failed(key, x, y, z, (RuntimeException) null);
        try {
            List<CompoundTag> blockEntities = new ArrayList<>(), entities = new ArrayList<>();
            CubeExtras extras = new CubeExtras();
            int revision = generator.revision(x, y, z);
            LevelChunkSection section = generator.generate(x, y, z, blockEntities, entities, extras);
            if (revision != 0) revisions.put(key, revision);
            else revisions.remove(key);
            int[] band = surfaceBand(x, z);
            boolean surface = !generator.handlesInitialPopulation() && band[0] + SAVED_BELOW == y;
            return new Ready(key, x, y, z, section, blockEntities, entities, false, surface, y >= band[0] && y <= band[1], null, openFaces(section),
                    extras.isEmpty() ? null : extras, server.getServer().isSameThread() ? null : baselineNow(x, z));
        } catch (RuntimeException failure) {
            return Ready.failed(key, x, y, z, failure);
        }
    }

    /** Generators answering {@link CubePending} with futures already done this many times running are taken as failing. */
    private static final int MAX_DONE_PENDING = 64;

    /**
     * As {@link #produce}, for a caller that must have the cube ({@link #loadNow}, on a thread of its own): a cube whose
     * data is pending is waited for and generated again. Once the server is stopping it is not made, and not retried.
     */
    private Ready produceWaiting(long key, int x, int y, int z) {
        for (int done = 0; ; ) {
            Ready result = produce(key, x, y, z);
            CubePending wait = result.section == null ? CubePending.in(result.failure) : null;
            if (wait == null) return result;
            if (wait.ready().isDone() && ++done > MAX_DONE_PENDING) {
                return Ready.failed(key, x, y, z, new IllegalStateException("Cube generator " + generator.id() + " keeps answering pending with data that is ready"));
            }
            if (!awaitData(wait.ready(), this::admitting)) return Ready.failed(key, x, y, z, (RuntimeException) null);
        }
    }

    /**
     * Calls {@code make} (a generator's {@code generate}) until it gives an answer other than {@link CubePending}, waiting
     * for the pending data in between; null when the wait was given up ({@link #awaitData}). Its other failures are
     * thrown, as is a {@code CubePending} answered {@link #MAX_DONE_PENDING} times over with data already in. Null without
     * an attempt once {@code admitting} is false. Blocks.
     */
    @Nullable static <T> T untilReady(java.util.function.Supplier<T> make, java.util.function.BooleanSupplier admitting) {
        for (int done = 0; ; ) {
            // Checked before every attempt: once the server stops, the generator is not entered again.
            if (!admitting.getAsBoolean()) return null;
            try { return make.get(); }
            catch (RuntimeException failure) {
                CubePending wait = CubePending.in(failure);
                if (wait == null || wait.ready().isDone() && ++done > MAX_DONE_PENDING) throw failure;
                if (!awaitData(wait.ready(), admitting)) return null;
            }
        }
    }

    /** Cube columns' generated sky tops, being read or read for {@link #primeTops}, with bounded retries for missing data. */
    private final TopPrimer topPrimer = new TopPrimer(
            this::baselineOf,
            net.minecraft.Util.ioPool(),
            tries -> CompletableFuture.delayedExecutor(Math.min(30, 1L << Math.min(tries, 5)), TimeUnit.SECONDS, net.minecraft.Util.ioPool()),
            () -> closing,
            TopPrimer.MAX_RETRIES,
            this::missingData);

    /** Any thread. Whether a failure is the generator's data missing for now, worth reading again (see {@link FailureRetries}). */
    private boolean missingData(Throwable failure) { return failureRetries.isTransient(failure); }

    /**
     * Any thread but the server's. Reads, on the IO pool, the generated sky tops of a saved cube's
     * column, which go with the cube so the server thread never reads terrain to adopt it. Retries
     * are bounded and failed futures are evicted cleanly so {@link #pending} slots can never leak.
     */
    private CompletableFuture<int[]> primeTops(int cubeX, int cubeZ) {
        return topPrimer.prime(cubeX, cubeZ);
    }

    /** A column's generated sky tops, as {@link #baselineTop} gives them; throws where its data is missing or pending. */
    private int[] baselineOf(int cubeX, int cubeZ) {
        int[] tops = new int[256];
        for (int i = 0; i < 256; i++) tops[i] = generator.skyTopY((cubeX << 4) + (i & 15), (cubeZ << 4) + (i >> 4));
        return tops;
    }

    /** Workers, for a cube just generated, whose data is in: its column's sky tops, kept for the column's other cubes. */
    @Nullable private int[] baselineNow(int cubeX, int cubeZ) {
        long column = CubeKey.column(cubeX, cubeZ);
        int[] had = topPrimer.getIfReady(column);
        if (had != null) return had;
        try {
            int[] tops = baselineOf(cubeX, cubeZ);
            topPrimer.recordKnown(column, tops);
            return tops;
        } catch (RuntimeException missing) {
            return null;
        }
    }

    /**
     * Server thread. Remakes, in place, those of the given cubes that are loaded, untouched by play and made under
     * another {@linkplain CubeGenerator#revision revision} than the generator gives now: their blocks become what the
     * generator makes today, their light is worked out again and the players who hold them are sent them again. They
     * stay untouched. Cubes changed by play, and those with block entities, are left as they are. Waits for the new
     * cubes as {@link #generateFresh} does, so ask for few at a time. Returns how many cubes changed.
     */
    public int remakeStale(long... keys) {
        Remake remake = beginRemake(keys);
        if (remake == null) return 0;
        try {
            if (server.getServer().isSameThread()) awaitServerTasks(remake.batch::isOver);
            else remake.batch.await();
        } finally {
            remake.batch.cancel();
        }
        return finishRemake(remake);
    }

    /** A remake under way: see {@link #beginRemake}. */
    public static final class Remake {
        private final FreshBatch<LevelChunkSection> batch;
        private final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap stale;
        private Remake(FreshBatch<LevelChunkSection> batch, it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap stale) {
            this.batch = batch;
            this.stale = stale;
        }
        /** Whether the new cubes are made, so that {@link #finishRemake} has them all. */
        public boolean ready() { return batch.isOver(); }
        /** How many cubes are being made again. */
        public int size() { return stale.size(); }
    }

    /**
     * Server thread. As {@link #remakeStale}, without waiting: the new cubes are made on the engine's threads while the
     * server goes on, and {@link #finishRemake} puts them in once {@link Remake#ready} says so. Null when none of the
     * cubes is stale. A cube changed by play in the meantime is left as it is.
     */
    @Nullable public Remake beginRemake(long... keys) {
        it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap stale = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
        for (long key : keys) {
            Cube cube = cubes.get(key);
            if (cube == null || cube.edited || !cube.blockEntities.isEmpty()) continue;
            int now = generator.revision(cube.x, cube.y, cube.z);
            if (revisions.getOrDefault(key, 0) != now) stale.put(key, now);
        }
        if (stale.isEmpty()) return null;
        FreshBatch<LevelChunkSection> batch = new FreshBatch<>(stale.keySet().toLongArray(),
                key -> generator.generate(CubeKey.x(key), CubeKey.y(key), CubeKey.z(key), new ArrayList<>(), new ArrayList<>(), new CubeExtras()),
                this::admitting).start(nearThreads, syncWorkers);
        return new Remake(batch, stale);
    }

    /** Server thread. Puts the cubes of a remake in; before it is {@linkplain Remake#ready ready}, those made so far. Returns how many cubes changed. */
    public int finishRemake(Remake remake) {
        remake.batch.cancel();
        Map<Long, LevelChunkSection> fresh = remake.batch.result();
        it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap stale = remake.stale;
        int remade = 0;
        for (Map.Entry<Long, LevelChunkSection> entry : fresh.entrySet()) {
            long key = entry.getKey();
            // Unloaded, or built in, while the new one was made.
            Cube cube = cubes.get(key);
            if (cube == null || cube.edited || !cube.blockEntities.isEmpty()) continue;
            LevelChunkSection made = entry.getValue();
            boolean changed = false;
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                BlockState state = made.getBlockState(x, y, z);
                if (cube.get(x, y, z) == state) continue;
                cube.set(x, y, z, state, true);
                changed = true;
            }
            int revision = stale.get(key);
            if (revision != 0) revisions.put(key, revision);
            else revisions.remove(key);
            if (!changed) continue;
            cube.markUnsaved();
            cube.reshaped = true;
            refreshTops(cube);
            onRewritten(cube);
            remade++;
        }
        return remade;
    }

    /**
     * Generates cubes as unvisited ones are made, for tools that remake terrain in place (WorldEdit's //regen): neither
     * loaded nor saved, and with the generator's block entities, entities and extras left out. Made on the engine's own
     * threads, as many at once as there are near workers ({@link FreshBatch}); data that is pending
     * ({@link CubePending}) is waited for and the cube generated again, and admission is checked before every attempt.
     * On the server thread, the server's own tasks (where {@link #serverExecutor} posts) and every level's chunk source
     * run while it waits, as for {@link #loadNow}. The first failure of the generator's ends the batch at once and is
     * thrown; the cubes not yet made are given up. A cube left out of the result was not made because the server is
     * stopping.
     */
    public Map<Long, LevelChunkSection> generateFresh(long... keys) {
        FreshBatch<LevelChunkSection> batch = new FreshBatch<>(keys,
                key -> generator.generate(CubeKey.x(key), CubeKey.y(key), CubeKey.z(key), new ArrayList<>(), new ArrayList<>(), new CubeExtras()),
                this::admitting).start(nearThreads, syncWorkers);
        try {
            if (server.getServer().isSameThread()) awaitServerTasks(batch::isOver);
            else batch.await();
        } finally {
            // Over, or the wait ended (for the stop, or a task run during it threw): nothing more is attempted.
            batch.cancel();
        }
        return batch.result();
    }

    /**
     * Waits for a generator's pending data, however it completes; false when the wait was given up because generation
     * is no longer admitted (the server stopping) or the thread was interrupted.
     */
    static boolean awaitData(CompletableFuture<?> ready, java.util.function.BooleanSupplier admitting) {
        while (!ready.isDone()) {
            if (!admitting.getAsBoolean()) return false;
            try { ready.get(50, TimeUnit.MILLISECONDS); }
            catch (java.util.concurrent.TimeoutException notYet) { /* checks admission again */ }
            catch (java.util.concurrent.ExecutionException | java.util.concurrent.CancellationException over) { break; }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return false; }
        }
        return admitting.getAsBoolean();
    }

    /**
     * Synchronous load for places that must exist this tick, such as an arrival point; null if it can't be had (the
     * world closed or is stopping, or generating failed). On the server thread the cube is made on a thread of its own
     * while the server thread runs the tasks generation may wait on (see {@link CubeGenerator}), through
     * {@code MinecraftServer.managedBlock}: the server's own queue (where {@link #serverExecutor} posts) and every
     * level's chunk source queue. It never waits for a worker pool slot, and stops waiting when the server is asked
     * to stop.
     */
    @Nullable public Cube loadNow(int x, int y, int z) {
        if (closed) return null;
        long key = CubeKey.pack(x, y, z);
        loadAllNow(key);
        return cubes.get(key);
    }

    /**
     * Re-adopts an authoritative pending untouched snapshot directly into {@link #cubes} when its
     * storage write failed during synchronous reload so stale storage is never loaded over it.
     */
    private void readoptPending(UntouchedStoreQueue.Entry<?> entry) {
        Cube cube = entry.cube();
        cube.modified = true;
        cube.dirty = true;
        if (entry.owedAnimals()) unpopulated.add(cube.key);
        else unpopulated.remove(cube.key);
        if (!entry.entities().isEmpty()) unplacedEntities.put(cube.key, new ArrayList<>(entry.entities()));
        else unplacedEntities.remove(cube.key);
        // A worker asked for the same cube gives a stale copy: dropped when it comes, as for a sync load.
        pending.supersede(cube.key);
        adopt(cube);
        surveys.openBehind(cube.x, cube.y, cube.z, openFaces(cube.section), quietCap());
        SectionPos poiPos = SectionPos.of(cube.x, cube.y, cube.z);
        server.getPoiManager().checkConsistencyWithBlocks(poiPos, cube.section);
        if (cube.section.maybeHas(net.minecraft.world.entity.ai.village.poi.PoiTypes::hasPoi)) {
            CubicPoiClaims.reclaim(server, poiPos);
        }
        refreshTops(cube);
        staleLightAround(cube.x, cube.y, cube.z);
    }

    /**
     * Server thread, before a synchronous load reads a cube's save: lands any untouched save of it still being written,
     * so the read is never older than the cube was. True when the save may be read; false when it can't be yet (the
     * cube's last copy is then adopted again, if no worker is still encoding it).
     */
    static boolean untouchedSettled(long key, UntouchedStoreQueue<?> untouchedStores, Consumer<UntouchedStoreQueue.Entry<?>> readopter) {
        if (untouchedStores.drainKey(key)) return true;
        UntouchedStoreQueue.Entry<?> entry = untouchedStores.takeReAdoptable(key);
        if (entry != null) readopter.accept(entry);
        return false;
    }

    /**
     * Drains any pending untouched store for {@code key} before synchronous {@code produce}/{@code adopt}.
     * If draining fails (write error or timeout), never falls through to stale storage: re-adopts the
     * authoritative pending cube directly when no worker is concurrently encoding it, or fails cleanly
     * when a worker encode is still in flight.
     */
    @Nullable static <R> Cube loadNowUncached(long key, UntouchedStoreQueue<?> untouchedStores,
                                              Supplier<R> producer, Consumer<R> adopter,
                                              Consumer<UntouchedStoreQueue.Entry<?>> readopter,
                                              LongFunction<Cube> lookup) {
        if (!untouchedStores.drainKey(key)) {
            UntouchedStoreQueue.Entry<?> pendingEntry = untouchedStores.takeReAdoptable(key);
            if (pendingEntry != null) {
                readopter.accept(pendingEntry);
                return lookup.apply(key);
            }
            throw new IllegalStateException("Pending untouched save for cube " + CubeKey.toString(key)
                    + " is still in flight and could not be drained before synchronous reload");
        }
        adopter.accept(producer.get());
        return lookup.apply(key);
    }

    /** Loads the cubes around a block synchronously, for checks such as a respawn bed. */
    public void loadAround(BlockPos pos) {
        int cx = pos.getX() >> 4, cy = pos.getY() >> 4, cz = pos.getZ() >> 4;
        long[] keys = new long[27];
        int i = 0;
        for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) keys[i++] = CubeKey.pack(cx + dx, cy + dy, cz + dz);
        loadAllNow(keys);
    }

    /**
     * Owner thread. Loads cubes synchronously, made side by side as {@link #loadNow} makes one; true when all are loaded
     * after. Keep it to a few cubes: the server thread waits for them.
     */
    public boolean loadAllNow(long... keys) {
        // Once the server is stopping nothing new is generated: what is loaded is all there is.
        if (!admitting()) return allLoaded(keys);
        if (!server.getServer().isSameThread()) {
            // Off the server thread (a world owned by another thread, as in tests) nothing waits on this thread: inline.
            for (long key : keys) {
                if (!cubes.containsKey(key) && untouchedSettled(key, untouchedStores, this::readoptPending)) {
                    adoptReady(produceWaiting(key, CubeKey.x(key), CubeKey.y(key), CubeKey.z(key)));
                }
            }
            return allLoaded(keys);
        }
        List<CompletableFuture<Ready>> waits = new ArrayList<>();
        LongArrayList waited = new LongArrayList();
        for (long key : keys) {
            if (cubes.containsKey(key) || waited.contains(key)) continue;
            // A save still being written lands before the cube is read, or the cube's last copy is taken back.
            if (!syncLoads.containsKey(key) && !untouchedSettled(key, untouchedStores, this::readoptPending)) continue;
            CompletableFuture<Ready> load = syncLoads.get(key);
            if (load == null) {
                int x = CubeKey.x(key), y = CubeKey.y(key), z = CubeKey.z(key);
                load = CompletableFuture.supplyAsync(() -> produceWaiting(key, x, y, z), syncWorkers);
                syncLoads.put(key, load);
            }
            waits.add(load);
            waited.add(key);
        }
        if (waits.isEmpty()) return true;
        CompletableFuture<Void> all = CompletableFuture.allOf(waits.toArray(new CompletableFuture<?>[0]));
        // Stops waiting when the server is asked to stop, so a generator that never answers can't keep it from stopping.
        // Released Axis Mundi wraps this call to add its sky-hold timeout to the stop condition.
        try (var draining = serverTasks.draining(this::pollChunkSources)) {
            ServerTasks.await(server.getServer(), draining, all::isDone, () -> !admitting());
        }
        for (int i = 0; i < waits.size(); i++) {
            long key = waited.getLong(i);
            if (syncLoads.get(key) == waits.get(i)) syncLoads.remove(key);
            Ready result = waits.get(i).isCompletedExceptionally() ? null : waits.get(i).getNow(null);
            if (result == null || closed || cubes.containsKey(key)) continue;
            // A worker asked for the same cube earlier gives a stale copy now: it is dropped when it comes, and the
            // request stays out till then, so no newer one can finish first.
            pending.supersede(key);
            adoptReady(result);
        }
        return allLoaded(keys);
    }

    /**
     * Any thread. Whether new cubes may be generated: not once the server has been asked to stop (before its stop
     * event reaches {@link #stopping}), nor after.
     */
    private boolean admitting() { return !closed && !stopping && server.getServer().isRunning(); }

    /** Any thread. Whether pregeneration is refused: the world closing, or new cubes no longer admitted. */
    private boolean refusing() { return closing || !admitting(); }

    /**
     * Any thread, right before {@code generator.generate}: whether it may start. Checked there, after any storage read,
     * as well as on the way in, since the stop can be asked for in between.
     */
    static boolean admitted(java.util.function.BooleanSupplier admitting) { return admitting.getAsBoolean(); }

    /**
     * Server thread, while {@link #loadNow} waits: one task from any level's chunk source. The server's own wait polls
     * them only while its tick has time left, and a generator may be waiting on one.
     */
    private boolean pollChunkSources() {
        for (ServerLevel level : server.getServer().getAllLevels()) if (level.getChunkSource().pollTask()) return true;
        return false;
    }

    private boolean allLoaded(long[] keys) {
        for (long key : keys) if (!cubes.containsKey(key)) return false;
        return true;
    }

    /**
     * Any thread. Runs tasks on the server thread for a generator: what {@code generate} posts here may be waited on
     * from a worker, since the server thread runs it even while it waits on a cube itself ({@link #loadNow}). Once the
     * server starts stopping, tasks already posted have run and new ones are rejected
     * ({@link java.util.concurrent.RejectedExecutionException}), so nothing waits on them through the save.
     */
    public java.util.concurrent.Executor serverExecutor() { return serverTasks; }

    /** Per-tick time budget for generator tasks posted to the server thread; shutdown drains without limit. */
    private static final long SERVER_TASKS_BUDGET_NANOS = TimeUnit.MILLISECONDS.toNanos(4);
    /** Live edited cube keys grouped by column, so zoom snapshots scan unsaved high builds with saved parity. */
    private final Long2ObjectOpenHashMap<LongOpenHashSet> liveEditedByColumn = new Long2ObjectOpenHashMap<>();

    /**
     * Server thread. Every synchronous wait goes through here: generator tasks drain without the per-tick budget for
     * as long as the wait lasts (the tick can't advance while it blocks), along with every level's chunk source.
     */
    private void awaitServerTasks(java.util.function.BooleanSupplier done) {
        serverTasks.awaitDraining(server.getServer(), this::pollChunkSources, done, () -> !admitting());
    }

    private void runServerTasks() {
        if (!server.getServer().isSameThread()) return;
        serverTasks.runBudgeted(ticks, SERVER_TASKS_BUDGET_NANOS, System::nanoTime);
    }

    private void trackLiveEdited(Cube cube) {
        if (!cube.edited) return;
        long col = CubeKey.column(cube.x, cube.z);
        LongOpenHashSet set = liveEditedByColumn.get(col);
        if (set == null) { set = new LongOpenHashSet(); liveEditedByColumn.put(col, set); }
        set.add(cube.key);
    }

    /** Server thread. Every live edited cube key in columns {@code [minX, maxX] x [minZ, maxZ]}. */
    LongList liveEditedIn(int minX, int maxX, int minZ, int maxZ) {
        LongArrayList out = new LongArrayList();
        for (int cz = minZ; cz <= maxZ; cz++) for (int cx = minX; cx <= maxX; cx++) {
            LongOpenHashSet set = liveEditedByColumn.get(CubeKey.column(cx, cz));
            if (set != null && !set.isEmpty()) out.addAll(set);
        }
        return out;
    }

    /**
     * Server thread. Leases the cubes of a box (cube coordinates, inclusive): they are requested from the workers,
     * whether or not a player is near (from one allowance a tick that all leases share, see
     * {@link LeaseAllowance}, so a big lease comes over several ticks), and kept loaded until the lease is released (see {@link CubeLease}). For
     * readying a place before something arrives there, such as a portal's exit or a boss arena, without the server
     * thread ever generating. At most 65,536 cubes.
     */
    public CubeLease lease(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        long count = (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
        if (maxX < minX || maxY < minY || maxZ < minZ || count > 65536) throw new IllegalArgumentException("Bad lease box: " + count + " cubes");
        long[] keys = new long[(int) count];
        int i = 0;
        for (int y = minY; y <= maxY; y++) for (int z = minZ; z <= maxZ; z++) for (int x = minX; x <= maxX; x++) keys[i++] = CubeKey.pack(x, y, z);
        return lease(keys);
    }

    /** Server thread. As {@link #lease(int, int, int, int, int, int)}, for any cubes ({@link CubeKey#pack} keys). */
    public CubeLease lease(long... keys) {
        CubeLease lease = leases.add(keys.clone(), cubes::containsKey);
        if (!admitting()) leases.failWaiting(new java.util.concurrent.CancellationException("The cubic world is closing"));
        // From this tick's allowance, shared with every other lease; the rest follow on later ticks.
        else requestLeased(keys);
        return lease;
    }

    /** Asks for lease cubes while this tick's lease allowance lasts. */
    private void requestLeased(long[] keys) {
        for (long key : keys) {
            if (!leaseAllowance.mayAsk(pending.size())) return;
            if (!cubes.containsKey(key) && request(key, true)) leaseAllowance.take();
        }
    }

    /** Whether a lease holds a cube loaded. */
    public boolean leased(long key) { return leases.holds(key); }

    /**
     * Server thread, as the server starts to stop and before any level saves: takes no more requests, fails every lease
     * still waiting, and lets the generator release whatever waits on the server thread. Called by the engine.
     */
    public void stopping() {
        if (stopping) return;
        stopping = true;
        // Zoom goes first: its jobs and sessions are cancelled before server tasks seal and the generator stops.
        zoom.close();
        // Chunky workers waiting for the server thread's turn would otherwise sit out their wait (up to 30 s) as it stops.
        pregenerateWaits.stop();
        // Parked cubes are let go, and their data arriving later wakes nothing.
        parked.settle();
        // Sealed before any callback runs: the lease and generator callbacks below can't queue work that never runs.
        serverTasks.seal();
        serverTasks.drain();
        leases.failWaiting(new java.util.concurrent.CancellationException("The server is stopping"));
        try { generator.serverStopping(); }
        catch (RuntimeException failure) { Cubic.LOGGER.error("Cube generator {} failed to stop", generator.id(), failure); }
        serverTasks.drain();
    }

    /** Asks the workers for the cubes around a block without waiting; true once they are all loaded. */
    public boolean readyAround(BlockPos pos) {
        int cx = pos.getX() >> 4, cy = pos.getY() >> 4, cz = pos.getZ() >> 4;
        boolean ready = true;
        for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
            long key = CubeKey.pack(cx + dx, cy + dy, cz + dz);
            if (cubes.containsKey(key)) continue;
            ready = false;
            // Recorded before asking, so a cube already pending or parked for someone else is held for the arrival too.
            arrivalAsked.put(key, ticks);
            request(key, true);
        }
        return ready;
    }

    /** Cubes kept loaded for arrivals waiting on them and for chunk tickets, though no player is near (see {@link ResidentCubes}). */
    private final ResidentCubes resident = new ResidentCubes();

    /** Chunk tickets ({@code /forceload}, portals, mods' chunk loaders) turned into cube holds; see {@link ChunkTickets}. */
    private final ChunkTickets tickets = new ChunkTickets(new ChunkTickets.Host() {
        @Override public boolean loaded(long cubeKey) { return cubes.containsKey(cubeKey); }
        @Override public boolean request(long cubeKey) { return ServerCubeWorld.this.request(cubeKey, true); }
        @Override public void keep(Object holder, long[] keys) { if (!closed) resident.keep(holder, keys); }
        @Override public void release(Object holder) { resident.release(holder); }
        @Override public int groundY(int x, int z) { return generator.surfaceY(x, z); }
        @Override public void tell(Component line) { ChunkTickets.tellOperators(server.getServer(), line); }
    }, task -> ServerCubeWorld.this.workers.execute(task)); // ground reads on the cube workers, a fixed pool

    /** Most cubes chunk tickets may hold, from the settings. */
    private static int ticketCap() {
        return io.github.pirut.chunks3.config.Chunks3Config.CHUNK_LOADER_CUBES.get();
    }

    public ChunkTickets tickets() { return tickets; }

    /**
     * Server thread. Keeps the cubes about a block loaded for {@code holder} (an arrival waiting to
     * land there), in place of what it kept before, until {@link #release}d or the world closes. Holders compare by
     * {@code equals}; use an object of a type of your own, as the engine does for its arrivals (a {@code CubicEvents}
     * hold), so no other holder can collide with it.
     */
    public void keepAround(Object holder, BlockPos at) {
        if (!closed) resident.keep(holder, ResidentCubes.around(at));
    }

    /**
     * Server thread. Keeps these cubes ({@link CubeKey#pack} keys) loaded for {@code holder}, in place of what it kept
     * before, for {@code ticks} ticks unless kept again: for a machine that moves through cubes no player is near, such
     * as an elevator's cage on its way to a far floor, which keeps its way again every tick while it moves and needs
     * nothing to let go once it stops. Cubes not loaded are asked of the workers, never made here. Holders compare by
     * {@code equals}, as for {@link #keepAround}.
     */
    public void keepFor(Object holder, int ticks, long[] keys) {
        if (closed) return;
        resident.keepUntil(holder, keys, (long) this.ticks + Math.max(1, ticks));
        for (long key : keys) if (!cubes.containsKey(key)) request(key, true);
    }

    /**
     * Server thread. The saved cubes of one cube column, at any height, as {@link CubeKey#pack} keys: where blocks a
     * player placed can be, though nobody is near. Empty when the save can't be read.
     */
    public LongList savedIn(int cubeX, int cubeZ) {
        try { return storage.savedIn(cubeX, cubeX, cubeZ, cubeZ); }
        catch (java.io.IOException failure) {
            Cubic.LOGGER.warn("Could not list the saved cubes of column {}, {}", cubeX, cubeZ, failure);
            return LongList.of();
        }
    }

    /** Server thread. Lets go of the cubes {@code holder} kept; the unload pass drops them once no player is near. */
    public void release(Object holder) { resident.release(holder); }

    /** Server thread. Lets go of the holds of type {@code kind} that {@code live} no longer accepts (see {@link ResidentCubes#releaseStale}). */
    public <T> int releaseStale(Class<T> kind, java.util.function.Predicate<T> live) { return resident.releaseStale(kind, live); }

    /** Server thread. Lands what {@code holder} waited for, then lets go of its cubes however that ends, so none is stranded. */
    public void landHeld(Object holder, Runnable land) { resident.landing(holder, land); }

    /** For checks: how many arrivals keep cubes, and whether a cube is kept. */
    public int residentHolders() { return resident.holders(); }
    public boolean resident(long cubeKey) { return resident.holds(cubeKey); }

    /**
     * Server thread. Whether the structures of the chunk columns about a block are known, so the
     * first lookups there (YUNG's temples, mob spawns) answer right; asks for them aside until they
     * are. Cubes read from the save leave their columns to be laid out so, and an arrival waits.
     */
    public boolean structuresReadyAround(BlockPos pos) {
        int cx = pos.getX() >> 4, cz = pos.getZ() >> 4;
        boolean ready = true;
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) ready &= generator.structuresReady(cx + dx, cz + dz);
        return ready;
    }

    /** How far round a block column {@link #readyGround} readies the ground, in blocks: the chunks loaded about a player, where mobs spawn. */
    private static final int READY_REACH = 128;
    /** Longest {@link #readyGround} is waited for, in seconds, before the server thread asks for the ground anyway. */
    private static final int READY_SECONDS = 30;

    /**
     * Any thread. Makes the generator's ground round a block column on the IO pool, for a player who stops where
     * nothing was made yet (a boat an ocean current carries, say): asked for on the server
     * thread, as streaming cubes and spawning mobs about them asks, a new place's map data held the whole server up
     * for seconds. Done when it is ready, when it can't be had, or after {@link #READY_SECONDS} regardless.
     */
    public CompletableFuture<Void> readyGround(int x, int z) {
        CompletableFuture<?>[] parts = new CompletableFuture<?>[9];
        for (int i = 0; i < parts.length; i++) {
            int px = x + (i % 3 - 1) * READY_REACH, pz = z + (i / 3 - 1) * READY_REACH;
            parts[i] = CompletableFuture.runAsync(() -> generator.surfaceY(px, pz), net.minecraft.Util.ioPool());
        }
        return CompletableFuture.allOf(parts).handle((ready, missing) -> (Void) null).completeOnTimeout(null, READY_SECONDS, TimeUnit.SECONDS);
    }

    /** Keeps a chunk {@link #chunkLoaded} asked for loading; lapses five seconds after it was last asked for. */
    private static final TicketType<ChunkPos> LANDING = TicketType.create("chunks3_landing", Comparator.comparingLong(ChunkPos::toLong), 100);

    /**
     * Server thread. Whether the chunk holding a block column is loaded; until it is, asks the workers for it and those
     * round it. For a player who stops where nothing was loaded (a boat an ocean current carries, say):
     * loaded as they moved, the chunk under them was made while the server thread waited, and the moves that queued up
     * meanwhile all came in at once, too fast for vanilla's vehicle speed check.
     */
    public boolean chunkLoaded(int x, int z) {
        int cx = SectionPos.blockToSectionCoord(x), cz = SectionPos.blockToSectionCoord(z);
        if (server.getChunkSource().getChunkNow(cx, cz) != null) return true;
        ChunkPos chunk = new ChunkPos(cx, cz);
        server.getChunkSource().addRegionTicket(LANDING, chunk, 1, chunk);
        return false;
    }

    /**
     * Cubes under the ground that are saved untouched with it. Below them, and above the treetops, untouched
     * cubes are rock and air remade from the generator when needed; edited ones are always saved.
     */
    private static final int SAVED_BELOW = 1;
    private int pregenerated;

    /** Any thread; reads map data. The lowest and highest cube Y of a cube column that are saved as generated. */
    private int[] surfaceBand(int cubeX, int cubeZ) {
        int x = (cubeX << 4) + 8, z = (cubeZ << 4) + 8;
        int ground = generator.surfaceY(x, z) >> 4;
        return new int[]{ground - SAVED_BELOW, Math.max(ground + 1, generator.skyTopY(x, z) >> 4)};
    }

    /**
     * Thrown when off-thread pregeneration cannot be coordinated or committed because the cubic world
     * is closing or the server thread is no longer scheduling tasks. Callers such as Chunky must let
     * this propagate rather than counting an unwritten column as complete.
     */
    public static final class PregenerationRejectedException extends IllegalStateException {
        public PregenerationRejectedException(String message) {
            super(message);
        }

        public PregenerationRejectedException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /**
     * Any thread; blocks on map data. Generates and saves the cubes of a column that a visit would
     * save ({@link #surfaceBand}), for pre-generation mods such as Chunky. Cubes already saved are
     * kept; the store happens on the server thread.
     */
    public void pregenerate(int cubeX, int cubeZ) {
        if (refusing()) throw new PregenerationRejectedException("The cubic world is closing");
        int[] band = surfaceBand(cubeX, cubeZ);
        LongArrayList candidates = new LongArrayList(Math.max(0, band[1] - band[0] + 1));
        for (int y = band[0]; y <= band[1]; y++) candidates.add(CubeKey.pack(cubeX, y, cubeZ));
        // Coordinate on the server thread before off-thread storage reads so loaded/pending keys are skipped or flushed first.
        LongArrayList allowed = coordinatePregenerateKeys(candidates);
        if (allowed.isEmpty()) {
            if (refusing()) throw new PregenerationRejectedException("The cubic world is closing");
            return;
        }
        LongArrayList keys = new LongArrayList();
        List<CompoundTag> tags = new ArrayList<>();
        for (int i = 0; i < allowed.size(); i++) {
            if (refusing()) throw new PregenerationRejectedException("The cubic world is closing");
            long key = allowed.getLong(i);
            int y = CubeKey.y(key);
            try { if (storage.read(key) != null) continue; }
            catch (IOException failure) { continue; }
            if (!admitted(this::admitting)) throw new PregenerationRejectedException("The cubic world is closing");
            List<CompoundTag> blockEntities = new ArrayList<>(), entities = new ArrayList<>();
            CubeExtras[] made = new CubeExtras[1];
            int cy = y;
            // Data on its way is waited for here: pregeneration runs off the workers and may block.
            int revision = generator.revision(cubeX, cy, cubeZ);
            LevelChunkSection section = untilReady(() -> {
                blockEntities.clear(); entities.clear(); made[0] = new CubeExtras();
                return generator.generate(cubeX, cy, cubeZ, blockEntities, entities, made[0]);
            }, this::admitting);
            if (section == null) throw new PregenerationRejectedException("The cubic world is closing");
            CubeExtras extras = made[0];
            CompoundTag tag = codec.writeGenerated(cubeX, y, cubeZ, section, blockEntities);
            if (revision != 0) tag.putInt(CubeCodec.REVISION, revision);
            if (y == band[0] + SAVED_BELOW && !generator.handlesInitialPopulation()) tag.putBoolean(CubeCodec.UNPOPULATED, true);
            // Owed to the world until the cube is first loaded, and kept through reloads until then.
            if (!extras.isEmpty()) tag.put(CubeCodec.EXTRAS, extras.save());
            if (!entities.isEmpty()) {
                net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
                list.addAll(entities);
                tag.put(CubeCodec.ENTITIES, list);
            }
            keys.add(key);
            tags.add(tag);
        }
        if (refusing()) throw new PregenerationRejectedException("The cubic world is closing");
        if (tags.isEmpty()) return;
        submitPregeneratedCommit(
                server.getServer().isSameThread(),
                server.getServer()::isSameThread,
                server.getServer(),
                this::refusing,
                () -> {
                    // A cube loaded meanwhile, or being loaded, is saved from its own state when it unloads.
                    int stored = commitPregenerated(keys, tags, this::refusing,
                            key -> cubes.containsKey(key) || pending.contains(key) || syncLoads.containsKey(key), untouchedStores, storage);
                    // Written as it goes, so a long run does not hold every region in memory until the next save.
                    if (stored > 0 && (pregenerated += stored) >= 2048) {
                        pregenerated = 0;
                        if (!server.noSave) storage.flushLater(); // under /save-off a backup must find the files still
                    }
                },
                PREGENERATE_COORDINATION_TIMEOUT_MILLIS,
                pregenerateWaits);
    }

    /**
     * Schedules the server-thread commit for a pregenerated column and captures its outcome in the returned
     * future. Never lets unchecked exceptions or shutdown rejections escape into the server executor or out
     * of the direct server-thread branch.
     */
    static CompletableFuture<Void> schedulePregeneratedCommit(boolean onServerThread,
                                                              BooleanSupplier isServerThread,
                                                              Executor serverThread,
                                                              BooleanSupplier isClosed,
                                                              Runnable commitOnServerThread,
                                                              AtomicBoolean cancelled) {
        CompletableFuture<Void> committed = new CompletableFuture<>();
        if (onServerThread) {
            if (cancelled.get()) {
                committed.cancel(false);
                return committed;
            }
            try {
                if (isClosed.getAsBoolean()) {
                    committed.completeExceptionally(new PregenerationRejectedException("The cubic world is closing"));
                    return committed;
                }
                commitOnServerThread.run();
                committed.complete(null);
            } catch (Throwable failure) {
                committed.completeExceptionally(failure);
            }
            return committed;
        }
        try {
            serverThread.execute(() -> {
                if (cancelled.get() || committed.isCancelled()) return;
                try {
                    // MinecraftServer (BlockableEventLoop) runs execute() inline on the caller thread once stopServer()
                    // disables scheduling; never touch server-thread state off-thread.
                    if (!isServerThread.getAsBoolean()) {
                        committed.completeExceptionally(new PregenerationRejectedException(
                                isClosed.getAsBoolean() ? "The cubic world is closing" : "Server thread is no longer scheduling tasks"));
                        return;
                    }
                    if (isClosed.getAsBoolean()) {
                        committed.completeExceptionally(new PregenerationRejectedException("The cubic world is closing"));
                        return;
                    }
                    commitOnServerThread.run();
                    committed.complete(null);
                } catch (Throwable failure) {
                    committed.completeExceptionally(failure);
                }
            });
        } catch (RejectedExecutionException rejected) {
            committed.completeExceptionally(new PregenerationRejectedException(
                    isClosed.getAsBoolean() ? "The cubic world is closing" : "Server thread rejected pregeneration commit",
                    rejected));
        }
        return committed;
    }

    /**
     * Submits and awaits the server-thread commit for a pregenerated column. Rejects with
     * {@link PregenerationRejectedException} if the world closes before the commit runs, if scheduling
     * falls back inline off-thread during shutdown, or if waiting times out or is interrupted (cancelling
     * the queued task so any late execution is a no-op).
     */
    static void submitPregeneratedCommit(boolean onServerThread, BooleanSupplier isServerThread,
                                         Executor serverThread, BooleanSupplier isClosed,
                                         Runnable commitOnServerThread, long timeoutMillis) {
        submitPregeneratedCommit(onServerThread, isServerThread, serverThread, isClosed, commitOnServerThread, timeoutMillis, null);
    }

    /** As above; the wait is registered in {@code waits} so {@link PregenerateWaits#stop} ends it at once. */
    static void submitPregeneratedCommit(boolean onServerThread, BooleanSupplier isServerThread,
                                         Executor serverThread, BooleanSupplier isClosed,
                                         Runnable commitOnServerThread, long timeoutMillis, @Nullable PregenerateWaits waits) {
        AtomicBoolean cancelled = new AtomicBoolean();
        CompletableFuture<Void> committed = schedulePregeneratedCommit(
                onServerThread, isServerThread, serverThread, isClosed, commitOnServerThread, cancelled);
        if (waits != null) waits.add(committed);
        try {
            committed.get(Math.max(1L, timeoutMillis), TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            cancelled.set(true);
            committed.cancel(false);
            Thread.currentThread().interrupt();
            throw new PregenerationRejectedException(
                    isClosed.getAsBoolean() ? "The cubic world is closing" : "Interrupted waiting for server thread commit during pregeneration",
                    interrupted);
        } catch (TimeoutException timedOut) {
            cancelled.set(true);
            committed.cancel(false);
            throw new PregenerationRejectedException(
                    isClosed.getAsBoolean() ? "The cubic world is closing" : "Timed out waiting " + timeoutMillis + " ms for server thread commit during pregeneration",
                    timedOut);
        } catch (ExecutionException failed) {
            cancelled.set(true);
            committed.cancel(false);
            Throwable cause = failed.getCause() != null ? failed.getCause() : failed;
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            throw new PregenerationRejectedException("Server thread pregeneration commit failed", cause);
        } finally {
            if (waits != null) waits.remove(committed);
        }
    }

    /** How long a Chunky worker waits for the server thread's turn: a busy tick (a structure start, a save) can run past 5 s, and a timeout fails the column. */
    private static final long PREGENERATE_COORDINATION_TIMEOUT_MILLIS = 30_000L;

    private LongArrayList coordinatePregenerateKeys(LongArrayList candidates) {
        return coordinatePregenerateKeys(
                candidates,
                server.getServer().isSameThread(),
                server.getServer()::isSameThread,
                server.getServer(),
                this::refusing,
                key -> cubes.containsKey(key) || pending.contains(key) || syncLoads.containsKey(key),
                untouchedStores,
                PREGENERATE_COORDINATION_TIMEOUT_MILLIS,
                pregenerateWaits);
    }

    /** The coordination waits Chunky workers are in, so {@link #stopping} can end them. */
    private final PregenerateWaits pregenerateWaits = new PregenerateWaits();

    /**
     * Coordination futures a worker is blocked on. Once stopped, the ones waiting fail as the server thread no longer
     * serves them (as they do when it stops scheduling), and a wait that begins later fails at once.
     */
    static final class PregenerateWaits {
        private final Set<CompletableFuture<?>> waiting = ConcurrentHashMap.newKeySet();
        private volatile boolean stopped;

        void add(CompletableFuture<?> wait) {
            waiting.add(wait);
            if (stopped) fail(wait);
        }

        void remove(CompletableFuture<?> wait) { waiting.remove(wait); }

        void stop() {
            stopped = true;
            for (CompletableFuture<?> wait : waiting) fail(wait);
        }

        int size() { return waiting.size(); }

        private static void fail(CompletableFuture<?> wait) {
            wait.completeExceptionally(new PregenerationRejectedException("The server is stopping"));
        }
    }

    /**
     * Coordinates pregeneration key filtering on the server thread before off-thread storage reads.
     * On timeout, interruption, or server-thread failure, cancels the queued task so it becomes a no-op
     * if executed later and propagates a {@link PregenerationRejectedException} (so callers such as Chunky
     * record the column failure rather than treating it as successfully generated), unless the world is closing/closed.
     */
    static LongArrayList coordinatePregenerateKeys(LongArrayList candidates, boolean onServerThread,
                                                   Executor serverThread, BooleanSupplier isClosed,
                                                   LongPredicate isLoaded, UntouchedStoreQueue<?> untouchedStores,
                                                   long timeoutMillis) {
        return coordinatePregenerateKeys(candidates, onServerThread, () -> true, serverThread, isClosed, isLoaded, untouchedStores, timeoutMillis);
    }

    /**
     * Schedules or runs pregeneration key filtering and captures any {@link Throwable} in the returned
     * future on both direct ({@code onServerThread == true}) and queued paths.
     */
    static CompletableFuture<LongArrayList> coordinatePregenerateKeysAsync(LongArrayList candidates, boolean onServerThread,
                                                                           BooleanSupplier isServerThread,
                                                                           Executor serverThread, BooleanSupplier isClosed,
                                                                           LongPredicate isLoaded, UntouchedStoreQueue<?> untouchedStores,
                                                                           AtomicBoolean cancelled) {
        CompletableFuture<LongArrayList> checked = new CompletableFuture<>();
        if (onServerThread) {
            if (cancelled.get()) {
                checked.cancel(false);
                return checked;
            }
            try {
                checked.complete(filterPregenerateKeys(candidates, isClosed, isLoaded, untouchedStores));
            } catch (Throwable failure) {
                checked.completeExceptionally(failure);
            }
            return checked;
        }
        try {
            serverThread.execute(() -> {
                if (cancelled.get() || checked.isCancelled()) return;
                try {
                    // MinecraftServer (BlockableEventLoop) runs execute() inline on the caller thread once stopServer()
                    // disables scheduling; never touch server-thread state (cubes, untouchedStores) off-thread.
                    if (!isServerThread.getAsBoolean()) {
                        if (isClosed.getAsBoolean()) {
                            checked.complete(new LongArrayList());
                        } else {
                            checked.completeExceptionally(new PregenerationRejectedException("Server thread is no longer scheduling tasks"));
                        }
                        return;
                    }
                    checked.complete(filterPregenerateKeys(candidates, isClosed, isLoaded, untouchedStores));
                } catch (Throwable failure) {
                    checked.completeExceptionally(failure);
                }
            });
        } catch (RejectedExecutionException rejected) {
            if (isClosed.getAsBoolean()) {
                checked.complete(new LongArrayList());
            } else {
                checked.completeExceptionally(new PregenerationRejectedException("Server thread rejected pregeneration coordination", rejected));
            }
        }
        return checked;
    }

    static LongArrayList coordinatePregenerateKeys(LongArrayList candidates, boolean onServerThread,
                                                   BooleanSupplier isServerThread,
                                                   Executor serverThread, BooleanSupplier isClosed,
                                                   LongPredicate isLoaded, UntouchedStoreQueue<?> untouchedStores,
                                                   long timeoutMillis) {
        return coordinatePregenerateKeys(candidates, onServerThread, isServerThread, serverThread, isClosed, isLoaded,
                untouchedStores, timeoutMillis, null);
    }

    static LongArrayList coordinatePregenerateKeys(LongArrayList candidates, boolean onServerThread,
                                                   BooleanSupplier isServerThread,
                                                   Executor serverThread, BooleanSupplier isClosed,
                                                   LongPredicate isLoaded, UntouchedStoreQueue<?> untouchedStores,
                                                   long timeoutMillis, @Nullable PregenerateWaits waits) {
        AtomicBoolean cancelled = new AtomicBoolean();
        CompletableFuture<LongArrayList> checked = coordinatePregenerateKeysAsync(
                candidates, onServerThread, isServerThread, serverThread, isClosed, isLoaded, untouchedStores, cancelled);
        if (waits != null) waits.add(checked);
        try {
            return checked.get(Math.max(1L, timeoutMillis), TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            cancelled.set(true);
            checked.cancel(false);
            Thread.currentThread().interrupt();
            if (isClosed.getAsBoolean()) return new LongArrayList();
            throw new PregenerationRejectedException("Interrupted waiting for server thread during pregeneration", interrupted);
        } catch (TimeoutException timedOut) {
            cancelled.set(true);
            checked.cancel(false);
            if (isClosed.getAsBoolean()) return new LongArrayList();
            throw new PregenerationRejectedException("Timed out waiting " + timeoutMillis + " ms for server thread during pregeneration", timedOut);
        } catch (ExecutionException failed) {
            cancelled.set(true);
            checked.cancel(false);
            Throwable cause = failed.getCause() != null ? failed.getCause() : failed;
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            throw new PregenerationRejectedException("Server thread pregeneration coordination failed", cause);
        } finally {
            if (waits != null) waits.remove(checked);
        }
    }

    /** Server thread: filters out keys already loaded or with an un-committed untouched snapshot before off-thread pregen reads storage. */
    static LongArrayList filterPregenerateKeys(LongArrayList candidates, BooleanSupplier isClosed,
                                               LongPredicate isLoaded, UntouchedStoreQueue<?> untouchedStores) {
        LongArrayList allowed = new LongArrayList(candidates.size());
        if (isClosed.getAsBoolean()) return allowed;
        for (int i = 0; i < candidates.size(); i++) {
            long key = candidates.getLong(i);
            if (isLoaded.test(key)) continue;
            if (untouchedStores.hasPending(key) && !untouchedStores.tryDrainKeyNow(key)) continue;
            allowed.add(key);
        }
        return allowed;
    }

    /** Server thread: writes pregenerated tags only if the key is neither loaded, pending in untouchedStores, nor already written to storage. */
    static int commitPregenerated(LongArrayList keys, List<CompoundTag> tags, BooleanSupplier isClosed,
                                  LongPredicate isLoaded, UntouchedStoreQueue<?> untouchedStores,
                                  CubeStorage storage) {
        if (isClosed.getAsBoolean()) return 0;
        int stored = 0;
        for (int i = 0; i < tags.size(); i++) {
            long key = keys.getLong(i);
            // A cube loaded meanwhile, still pending an untouched write, or committed between read and write must never be overwritten.
            if (isLoaded.test(key) || untouchedStores.hasPending(key)) continue;
            try {
                if (storage.read(key) != null) continue;
                storage.put(key, tags.get(i));
                stored++;
            } catch (IOException | RuntimeException failure) {
                Cubic.LOGGER.error("Could not store cube {}", CubeKey.toString(key), failure);
            }
        }
        return stored;
    }

    /** Whether a cube has no save yet; a save that can't be read counts as present, so nothing overwrites it. */
    static boolean absent(CubeStorage storage, long key) {
        try { return storage.read(key) == null; }
        catch (IOException | RuntimeException failure) { return false; }
    }

    /**
     * A result from the workers: dropped when {@link #loadNow} loaded its cube since it was asked for, and parked when
     * its generator's data is pending ({@link CubePending}): the worker has moved on, and the cube is asked for again
     * once the data is in. No failure.
     */
    private void adoptFromWorker(Ready result) {
        if (!pending.result(result.key)) return;
        if (parkPending(parked, result.key, result.section == null ? result.failure : null, !cubes.containsKey(result.key) && admitting())) return;
        adoptReady(result);
    }

    /**
     * A worker's result whose failure is pending data ({@link CubePending}) is parked on its future, when the cube is
     * still to be had ({@code take}), else let go; true when it was such a result: no failure, nothing to adopt.
     */
    static boolean parkPending(ParkedCubes parked, long key, @Nullable Throwable failure, boolean take) {
        CubePending wait = CubePending.in(failure);
        if (wait == null) return false;
        if (take) parked.park(key, wait.ready());
        return true;
    }

    /** Ticks an arrival's ask holds a parked cube: {@link #readyAround} asks every tick while the arrival waits. */
    static final int ARRIVAL_HOLD = 40;

    /**
     * Whether a parked cube is still wanted, as of now: near a player ({@code nearPlayer}), held by a lease
     * ({@code leased}), or asked for by an arrival within {@link #ARRIVAL_HOLD} ticks.
     */
    static boolean parkedWanted(long key, int tick, Long2IntOpenHashMap arrivalAsked, java.util.function.LongPredicate leased,
                                java.util.function.LongPredicate nearPlayer) {
        return nearPlayer.test(key) || leased.test(key) || arrivalAsked.containsKey(key) && tick - arrivalAsked.get(key) <= ARRIVAL_HOLD;
    }

    private void adoptReady(Ready result) {
        if (cubes.containsKey(result.key)) return;
        if (result.section == null) {
            // Not generated because the server is stopping: nothing to retry.
            // Pending data is parked by adoptFromWorker and waited for by loadNow: never a failure.
            if (result.failure == null || CubePending.in(result.failure) != null) return;
            // Leave a gap and try again later rather than stall: the data may come back. Missing data backs off from
            // 5 s, anything else from 30 s (see FailureRetries). Nothing is saved for it.
            failures++;
            recordNearFailure(failureRetries, result.key, ticks, failures, result.failure);
            return;
        }
        failureRetries.recordSuccess(result.key);
        parked.remove(result.key);
        arrivalAsked.remove(result.key);
        Cube cube = new Cube(result.x, result.y, result.z, result.section);
        // Generated ground is saved, as vanilla saves every chunk it generates: a fresh cube in the surface band when it
        // unloads, and any cube once play changes it.
        cube.modified = true;
        cube.dirty = result.needsSave;
        cube.edited = result.edited;
        trackLiveEdited(cube);
        if (result.surface) unpopulated.add(result.key);
        if (!result.entities.isEmpty()) unplacedEntities.put(result.key, result.entities);
        for (CompoundTag tag : result.blockEntities) {
            BlockPos pos = BlockEntity.getPosFromTag(tag);
            BlockEntity entity = blockEntity(pos, cube.get(pos.getX(), pos.getY(), pos.getZ()), tag, server.registryAccess());
            if (entity != null) cube.blockEntities.put(pos, entity);
        }
        if (result.extras != null && !result.extras.isEmpty()) {
            owedExtras.put(result.key, result.extras);
            // Its save records what is owed, so it is written as it changes, never left to a write still in flight.
            cube.syncSave = true;
        }
        adopt(cube);
        surveys.openBehind(cube.x, cube.y, cube.z, result.open, quietCap());
        // Points of interest at cubic heights live only in memory: rebuild them from the blocks.
        SectionPos poiPos = SectionPos.of(cube.x, cube.y, cube.z);
        server.getPoiManager().checkConsistencyWithBlocks(poiPos, cube.section);
        if (cube.section.maybeHas(net.minecraft.world.entity.ai.village.poi.PoiTypes::hasPoi)) {
            CubicPoiClaims.reclaim(server, poiPos);
        }
        long column = CubeKey.column(cube.x, cube.z);
        if (result.baseline != null && !tops.containsKey(column)) tops.put(column, result.baseline.clone()); // read off this thread
        refreshTops(cube);
        staleLightAround(cube.x, cube.y, cube.z);
    }

    /**
     * A block entity from a generated or saved tag. One whose id is {@link CubeExtras#DUMMY} is made through the block's
     * own entity factory, as vanilla promotes a proto chunk's pending block entities; null when the block has none.
     */
    @Nullable static BlockEntity blockEntity(BlockPos pos, BlockState state, CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
        if (CubeExtras.DUMMY.equals(tag.getString("id"))) {
            if (state.getBlock() instanceof net.minecraft.world.level.block.EntityBlock block) return block.newBlockEntity(pos, state);
            Cubic.LOGGER.warn("A DUMMY block entity at {} is on {}, which has no block entity", pos, state);
            return null;
        }
        return BlockEntity.loadStatic(pos, state, tag, registries);
    }

    /**
     * Applies what fresh cubes owe the world ({@link OwedExtras}) once each is ready: its 26 neighbors loaded and its
     * carrier chunk ticking. Ticks go into the level's own tick lists, held by the carrier chunk, which is marked to be
     * saved with them; the cube is saved at once without them, so a reload never schedules them again.
     */
    private void applyExtras() {
        if (owedExtras.isEmpty()) return;
        for (long key : owedExtras.keySet().toLongArray()) {
            Cube cube = cubes.get(key);
            CubeExtras extras = owedExtras.get(key);
            if (cube == null || extras == null) { owedExtras.remove(key); continue; }
            long chunk = ChunkPos.asLong(cube.x, cube.z);
            boolean ready = server.areEntitiesLoaded(chunk) && server.getChunkSource().isPositionTicking(chunk) && neighborsLoaded(cube);
            boolean edited = cube.edited;
            if (!OwedExtras.apply(extras, ready, cube.x, cube.y, cube.z, extrasSink)) continue;
            owedExtras.remove(key);
            var carrier = server.getChunkSource().getChunkNow(cube.x, cube.z);
            if (carrier != null) carrier.setUnsaved(true);
            // Settling generated blocks is no change by play; saved again, so the save owes nothing more.
            cube.edited = edited;
            cube.markUnsaved();
            store(cube);
        }
    }

    private final OwedExtras.Sink extrasSink = new OwedExtras.Sink() {
        @Override public void postProcess(BlockPos pos) { ServerCubeWorld.this.postProcess(pos); }
        @Override public void blockTick(net.minecraft.world.ticks.SavedTick<Block> tick) { server.scheduleTick(tick.pos(), tick.type(), tick.delay(), tick.priority()); }
        @Override public void fluidTick(net.minecraft.world.ticks.SavedTick<net.minecraft.world.level.material.Fluid> tick) {
            server.scheduleTick(tick.pos(), tick.type(), tick.delay(), tick.priority());
        }
    };

    private boolean neighborsLoaded(Cube cube) {
        for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            if (!cubes.containsKey(CubeKey.pack(cube.x + dx, cube.y + dy, cube.z + dz))) return false;
        }
        return true;
    }

    /** As one position of vanilla's {@code LevelChunk.postProcessGeneration}. */
    private void postProcess(BlockPos pos) {
        BlockState state = getBlockState(pos);
        FluidState fluid = state.getFluidState();
        if (!fluid.isEmpty()) fluid.tick(server, pos);
        if (!(state.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock)) {
            server.setBlock(pos, Block.updateFromNeighbourShapes(state, server, pos), 20);
        }
    }

    /** What a saved cube still owes the world, or null. */
    @Nullable static CubeExtras savedExtras(CompoundTag saved) {
        if (!saved.contains(CubeCodec.EXTRAS)) return null;
        CubeExtras extras = CubeExtras.load(saved.getCompound(CubeCodec.EXTRAS));
        return extras.isEmpty() ? null : extras;
    }

    /** What a cube still owes the world, to save with it; null when nothing. */
    @Nullable private CompoundTag owedTag(long key) {
        CubeExtras owed = owedExtras.get(key);
        return owed == null || owed.isEmpty() ? null : owed.save();
    }

    /** Records a near-cube generation failure under {@link PerfFailures.Stage#NEAR_GENERATION} with backoff and rate-limited logging. */
    static FailureRetries.RetryState recordNearFailure(FailureRetries failureRetries, long key, int currentTick,
                                                       long totalFailures, @Nullable Throwable failure) {
        FailureRetries.RetryState state = failureRetries.recordFailure(key, currentTick, failure);
        if (failure != null) {
            PerfFailures.record(PerfFailures.Stage.NEAR_GENERATION, FailureRetries.rootCause(failure));
        }
        if (failureRetries.shouldLog(currentTick, failure)) {
            int seconds = Math.max(1, (state.nextRetryTick() - currentTick) / 20);
            if (state.deterministic()) {
                Cubic.LOGGER.error("Unexpected failure generating cube {} (attempt {}, retrying in {} s, {} failures so far)",
                        CubeKey.toString(key), state.attempts(), seconds, totalFailures, failure);
            } else {
                Cubic.LOGGER.warn("Could not generate cube {}: its data is missing (attempt {}, retrying in {} s, {} failures so far)",
                        CubeKey.toString(key), state.attempts(), seconds, totalFailures, failure);
            }
        }
        return state;
    }

    // Ticking ------------------------------------------------------------------------------------

    int horizontalRadius() {
        return Math.max(2, Math.min(Cubic.MAX_HORIZONTAL_RADIUS, server.getServer().getPlayerList().getViewDistance()));
    }

    /** Lines about bad region files, waiting for an operator (or a singleplayer world's owner) to be online. */
    private final ConcurrentLinkedQueue<Component> problemNotes = new ConcurrentLinkedQueue<>();

    private static Component problemNote(CubeStorage.Problem problem) {
        String name = problem.file().getFileName().toString();
        String text = problem.keptAs() != null
                ? "Chunks3: the save file " + name + " was damaged. It was kept as " + problem.keptAs().getFileName()
                        + " and its area is being generated again; see the log."
                : "Chunks3: could not read the save file " + name + ". It was left as it is, and edits in its area"
                        + " are not saved until the game restarts; see the log.";
        return Component.literal(text).withStyle(ChatFormatting.RED);
    }

    private void tellProblems() {
        var host = server.getServer();
        List<ServerPlayer> told = new ArrayList<>();
        for (ServerPlayer player : host.getPlayerList().getPlayers()) {
            if (player.hasPermissions(2) || host.isSingleplayerOwner(player.getGameProfile())) told.add(player);
        }
        if (told.isEmpty()) return;
        for (Component note; (note = problemNotes.poll()) != null; ) {
            for (ServerPlayer player : told) player.sendSystemMessage(note);
        }
    }

    public void tick() {
        if (closed) return;
        if (!problemNotes.isEmpty()) tellProblems();
        noteLateness();
        long start = System.nanoTime();
        try { tickCubes(); }
        finally { Timings.SERVER_TICK.since(start); }
    }

    /** How far behind its schedule a dedicated server's tick may run before background map work gives way. */
    private static final long LATE_NANOS = 100_000_000L;

    /**
     * Tells {@link TickShare} while a dedicated server runs behind: its watchdog stops a server
     * that falls a minute behind, which background map work using every core could cause there.
     * Singleplayer has no watchdog and keeps loading at full speed.
     */
    private void noteLateness() {
        var host = server.getServer();
        if (host.isDedicatedServer() && net.minecraft.Util.getNanos() - host.getNextTickTime() > LATE_NANOS) TickShare.late();
    }

    private void tickCubes() {
        ticks++;
        runServerTasks();
        for (int i = 0; i < MAX_ADOPT_PER_TICK; i++) {
            Ready result = ready.poll();
            if (result == null) break;
            adoptFromWorker(result);
        }
        // Cubes whose data came in are let go, for this tick's request passes (players' budgeted, nearest-first pass,
        // leases, arrivals) to ask for again if they are still wanted.
        parked.wake();
        resident.lapse(ticks);
        // One allowance a tick for every lease, new or waiting: a big lease's cubes come over several ticks, never
        // stopped by the players' demand, which takes the rest of the pending cap in the pass that follows.
        leaseAllowance.reset(pending.size());
        if (!leases.isEmpty()) leases.tick(cubes::containsKey, key -> { if (leaseAllowance.mayAsk(pending.size()) && request(key, true)) leaseAllowance.take(); });
        applyExtras();
        for (Long key; (key = droppedKeys.poll()) != null; ) pending.dropped(key.longValue());
        surveys.drain(ticks);
        far.nearWaiting(!pending.isEmpty());
        zoom.nearWaiting(!pending.isEmpty());
        int h = horizontalRadius(), v = Cubic.VERTICAL_RADIUS;
        syncWatchers();
        List<Watcher> order = new ArrayList<>(watchers.values());
        ResourceKey<Level> dim = server.dimension();
        boolean flying = false;
        for (int i = 0; i < order.size(); i++) {
            Watcher watcher = order.get(i);
            if (LocalPipe.isLocal(watcher.player, dim)) syncLocalPipeEpoch(watcher, dim);
            if (Cubic.inTransit(watcher.player)) { land(watcher); continue; }
            watcher.deep = deep(watcher);
            plan(watcher, h, v);
            flying |= watcher.flying;
        }
        anyFlying = flying;
        publishWanted(h + 2, v + 2);
        // Parked cubes nobody is near any more are let go, as a worker drops a request no longer wanted.
        if (ticks % 20 == 0) {
            if (parked.size() > 0) parked.dropUnwanted(key -> parkedWanted(key, ticks, arrivalAsked, leases::holds,
                    k -> wanted(CubeKey.x(k), CubeKey.y(k), CubeKey.z(k))));
            if (!arrivalAsked.isEmpty()) arrivalAsked.long2IntEntrySet().removeIf(asked -> ticks - asked.getIntValue() > ARRIVAL_HOLD);
        }
        boolean prepare = prefetch.due(ticks) && admitting();
        // Each player gets an equal share of the free generation slots, starting with a different
        // player each tick, so one player's backlog never starves another's.
        if (order.size() > 1) Collections.rotate(order, ticks % order.size());
        int share = Math.max(8, (PLAYER_PENDING - pending.size()) / Math.max(1, order.size()));
        for (Watcher watcher : order) {
            int cx = watcher.player.getBlockX() >> 4, cy = watcher.player.getBlockY() >> 4, cz = watcher.player.getBlockZ() >> 4;
            // A glider high above all terrain sees only far terrain and may be crossing a cube a tick: it gets
            // only what players built up there, so it hits a build rather than flying through it. So does a boat
            // the ocean current carries, which has no sky builds near it.
            if (Cubic.inTransit(watcher.player)) {
                if (prepare) prefetch.forget(watcher.player.getUUID());
                sendSkyBuilds(watcher, cx, cy, cz);
                if (ticks % 10 == 0) unsend(watcher, 1, 1, cx, cy, cz, true, ColumnSurveys.ANY);
                continue;
            }
            if (prepare) {
                Entity body = watcher.player.getRootVehicle();
                net.minecraft.world.phys.Vec3 look = watcher.player.getLookAngle();
                prefetch.around(ticks, watcher.player.getUUID(), body.getX(), body.getY(), body.getZ(), look.x, look.y, look.z, h, v);
            }
            // The cubes around a flyer are asked for before the columns its surface needs are surveyed, a few at a time.
            requestAround(watcher, cx, cz, share, SurfaceFlight.surveyCap(watcher.flying, true));
            int cap = SurfaceFlight.surveyCap(watcher.flying, false);
            send(watcher, cx, cz, cap);
            if (ticks % 10 == 0) unsend(watcher, h + 1, v + 1, cx, cy, cz, false, cap);
        }
        // Chunk tickets' cubes come after players' own, a few a tick.
        long ticketsStart = System.nanoTime();
        if (ticks % ChunkTickets.EVERY == 0) {
            ChunkTickets.Asks asks = tickets.gather(server);
            tickets.reconcile(ticks, asks.forced(), asks.others(), ticketCap());
        }
        tickets.tick(ticks, MAX_PENDING - pending.size());
        Timings.CHUNK_TICKETS.since(ticketsStart);
        flushChanges();
        far.tick(server.players());
        zoom.tick(server.players());
        lightCubes();
        if (ticks % 20 == 0) populate();
        if (ticks % 40 == 0) unloadUnwatched(h + 2, v + 2);
        randomTicks(h, v);
    }

    /**
     * Whether the cube holding this block has been sent to the player. Clients hold still until the
     * cubes they stand in and on arrive, so a player waiting on one is not flying.
     */
    public boolean sentTo(ServerPlayer player, int x, int y, int z) {
        Watcher watcher = watchers.get(player.getUUID());
        return watcher != null && watcher.player == player && watcher.sent.contains(CubeKey.pack(x >> 4, y >> 4, z >> 4));
    }

    private void syncWatchers() {
        Set<UUID> present = new HashSet<>();
        for (ServerPlayer player : server.players()) {
            present.add(player.getUUID());
            Watcher watcher = watchers.get(player.getUUID());
            if (watcher == null || watcher.player != player) watchers.put(player.getUUID(), new Watcher(player));
        }
        watchers.keySet().retainAll(present);
        if (prefetch.enabled()) prefetch.retain(present);
    }

    /**
     * Shares where players are with the workers; the reach matches what {@link #unloadUnwatched}
     * keeps. Gliders above all terrain and boats in the ocean current stream no cubes, so nothing queued is wanted for them.
     */
    private void publishWanted(int h, int v) {
        int[] at = new int[watchers.size() * 3];
        int i = 0;
        for (Watcher watcher : watchers.values()) {
            if (Cubic.inTransit(watcher.player)) continue;
            at[i++] = watcher.player.getBlockX() >> 4; at[i++] = watcher.player.getBlockY() >> 4; at[i++] = watcher.player.getBlockZ() >> 4;
        }
        wantedH = h;
        wantedV = v;
        wantedAround = java.util.Arrays.copyOf(at, i);
        if (!SurfaceFlight.ENABLED) return;
        LongSet[] surfaces = new LongSet[watchers.size()];
        i = 0;
        for (Watcher watcher : watchers.values()) if (!watcher.surface.isEmpty()) surfaces[i++] = watcher.surface;
        wantedSurfaces = java.util.Arrays.copyOf(surfaces, i);
    }

    /**
     * What the player looks at is made and sent first; see {@link ViewOrder}. A flying player's surface cubes come
     * after the cubes right around them, worked out again when they move two cubes, turn, or every ten ticks. Column
     * bounds come from the workers; until a column's are known its surface waits. Only the player's own column is
     * asked for here, as its cubes come first and are made from the same column data; the rest are asked for as the
     * band is sent, nearest first, a few at a time (see {@link SurfaceFlight#surveyCap}).
     */
    private void plan(Watcher watcher, int h, int v) {
        var player = watcher.player;
        int cx = player.getBlockX() >> 4, cy = player.getBlockY() >> 4, cz = player.getBlockZ() >> 4;
        int sector = ViewOrder.sector(player.getYRot());
        CubeOffsets offsets = CubeOffsets.of(h, v, sector);
        watcher.plan.around(offsets, cx, cy, cz);
        if (SurfaceFlight.ENABLED && !watcher.deep) {
            surveys.lowest(cx, cz, ColumnSurveys.ANY);
            watcher.ground = SurfaceFlight.ground(surveys.surfaceBounds(cx, cz), watcher.ground);
        }
        watcher.flying = SurfaceFlight.active(player.getY(), watcher.ground, watcher.deep);
        if (!watcher.flying) {
            if (watcher.planOffsets != null) land(watcher);
            return;
        }
        // Players replan on different ticks, so many flying at once do not all sort on one tick.
        if (watcher.planOffsets == offsets && watcher.planSector == sector && (ticks + player.getId()) % 10 != 0
                && Math.abs(cx - watcher.planX) < 2 && Math.abs(cy - watcher.planY) < 2 && Math.abs(cz - watcher.planZ) < 2) return;
        watcher.planX = cx; watcher.planY = cy; watcher.planZ = cz; watcher.planSector = sector; watcher.planOffsets = offsets;
        LongOpenHashSet surface = new LongOpenHashSet(Math.max(16, watcher.surface.size()));
        SurfaceFlight.surface(cx, cz, h, surveys::surfaceBounds, player.getX(), player.getY(), player.getZ(), surface::add);
        watcher.surface = surface;
        watcher.plan.surface(surface, player.getX(), player.getY(), player.getZ(), player.getYRot());
    }

    /**
     * Surveys a call with no player of its own may still ask for, as when a cube is adopted, stored or unloaded: while
     * anyone flies, as few as a flyer may (cubes come in for a flyer's surface faster than any other), else no limit.
     */
    private int quietCap() { return SurfaceFlight.surveyCap(anyFlying, false); }

    private static void land(Watcher watcher) {
        watcher.flying = false;
        watcher.surface = LongSets.EMPTY_SET;
        watcher.planOffsets = null;
        watcher.plan.clear();
    }

    private void requestAround(Watcher watcher, int cx, int cz, int limit, int cap) {
        SurfaceFlight.Plan plan = watcher.plan;
        boolean flying = watcher.flying;
        for (int i = 0; i < plan.size() && limit > 0 && pending.size() < PLAYER_PENDING; i++) {
            long key = plan.key(i);
            int x = CubeKey.x(key), y = CubeKey.y(key), z = CubeKey.z(key), dx = x - cx, dz = z - cz;
            if (cubes.containsKey(key) || pending.contains(key)) continue;
            // A flying player needs the surface, not rock to dig into; caves and saved cubes are not buried.
            if (flying && buried(x, y, z, cap) == 1) continue;
            // Buried rock far from a surface player waits until someone goes underground; so does a cube
            // whose ground is not worked out yet, for a tick or two.
            if (!watcher.deep && !near(dx, dz, NEAR) && buried(x, y, z, cap) != 0) continue;
            if (request(key, false)) limit--;
        }
    }

    /** Workers: bits 0-5 (down, up, north, south, west, east) for the faces of a cube with a block on them that light and sight pass. */
    private static int openFaces(LevelChunkSection section) {
        if (section.hasOnlyAir()) return 63;
        int open = 0;
        for (int a = 0; a < 16 && open != 63; a++) for (int b = 0; b < 16; b++) {
            if ((open & 1) == 0 && !section.getBlockState(a, 0, b).canOcclude()) open |= 1;
            if ((open & 2) == 0 && !section.getBlockState(a, 15, b).canOcclude()) open |= 2;
            if ((open & 4) == 0 && !section.getBlockState(a, b, 0).canOcclude()) open |= 4;
            if ((open & 8) == 0 && !section.getBlockState(a, b, 15).canOcclude()) open |= 8;
            if ((open & 16) == 0 && !section.getBlockState(0, a, b).canOcclude()) open |= 16;
            if ((open & 32) == 0 && !section.getBlockState(15, a, b).canOcclude()) open |= 32;
        }
        return open;
    }

    private static boolean near(int dx, int dz, int reach) { return dx * dx + dz * dz <= reach * reach + reach; }

    /** Server thread; see {@link ColumnSurveys#buried}. {@code cap} bounds the surveys it may ask for. */
    private int buried(int x, int y, int z, int cap) { return surveys.buried(x, y, z, cap); }

    /**
     * Whether a player is underground: {@link #COVER} blocks under the generated ground where they stand, until back
     * up near it, so walking along at that depth does not switch back and forth.
     */
    private boolean deep(Watcher watcher) {
        if (ALL_BURIED) return true;
        // Never the blocking read here: after a teleport to a place nothing was made at (vanilla /tp, a warp
        // mod), it waited on the place's map download every tick, long enough for a dedicated server's
        // watchdog to stop it. The ground is asked for on a worker and the last answer stands meanwhile.
        int x = watcher.player.getBlockX(), z = watcher.player.getBlockZ();
        int ground = generator.surfaceYIfKnown(x, z);
        if (ground == CubeGenerator.UNKNOWN_Y) {
            if (!closing && (watcher.groundAsked == null || watcher.groundAsked.isDone())) {
                try { watcher.groundAsked = CompletableFuture.runAsync(() -> generator.surfaceY(x, z), workers).exceptionally(missing -> null); }
                catch (RejectedExecutionException closed) { /* the world is closing */ }
            }
            return watcher.deep;
        }
        return watcher.player.getBlockY() < ground - (watcher.deep ? COVER / 2 : COVER);
    }

    private long syncLocalPipeEpoch(Watcher watcher, ResourceKey<Level> dimension) {
        long epoch = LocalPipe.cubeEpoch(dimension);
        if (epoch != 0L && watcher.localPipeEpoch != epoch) {
            watcher.sent.clear();
            watcher.stood.clear();
            watcher.columns.clear();
            watcher.localPipeEpoch = epoch;
        }
        return epoch;
    }

    private void send(Watcher watcher, int cx, int cz, int cap) {
        SurfaceFlight.Plan plan = watcher.plan;
        ResourceKey<Level> dimension = server.dimension();
        boolean local = LocalPipe.isLocal(watcher.player, dimension);
        int budget = local ? LOCAL_SEND_CUBES_PER_TICK : SEND_CUBES_PER_TICK;
        int standIns = 4 * budget, bytes = Throttle.allowance(watcher.player);
        long localEpoch = local ? syncLocalPipeEpoch(watcher, dimension) : 0L;
        for (int i = 0; i < plan.size() && budget > 0 && bytes > 0; i++) {
            long key = plan.key(i);
            int x = CubeKey.x(key), y = CubeKey.y(key), z = CubeKey.z(key), dx = x - cx, dz = z - cz;
            if (watcher.sent.contains(key)) continue;
            if (watcher.flying && buried(x, y, z, cap) == 1) continue;
            Cube cube = cubes.get(key);
            if (cube == null) {
                // Buried rock not made yet goes as a stand-in, replaced by the real cube once it is made.
                if (standIns <= 0 || watcher.stood.contains(key) || near(dx, dz, NEAR) || buried(x, y, z, cap) != 1) continue;
                if (local) {
                    LocalPipe.CubeSendResult result = LocalPipe.sendCube(dimension, localEpoch, x, y, z, copyStandInSection(), List.of());
                    if (result == LocalPipe.CubeSendResult.SENT) {
                        watcher.stood.add(key);
                        bytes -= standIn.length + 12;
                        standIns--;
                        continue;
                    }
                    if (result == LocalPipe.CubeSendResult.EPOCH_MISMATCH) break;
                }
                CubePayloads.CubeData data = new CubePayloads.CubeData(x, y, z, standIn, List.of());
                Platform.INSTANCE.sendToPlayer(watcher.player, data);
                watcher.stood.add(key);
                bytes -= data.size();
                standIns--;
                continue;
            }
            int sentBytes = sendCube(watcher, cube, dimension, local, localEpoch);
            if (sentBytes < 0) break;
            bytes -= sentBytes;
            budget--;
        }
    }

    /** Retain and stream nearby cubes at the remote end of a visible same-level portal. Server thread. */
    public void updatePortalView(ServerPlayer player, LongSet keys) {
        Watcher watcher = watchers.get(player.getUUID());
        if (watcher == null || watcher.player != player) return;
        watcher.portalView = keys;
        int budget = 12;
        for (long key : keys) {
            if (watcher.sent.contains(key)) continue;
            Cube cube = cubes.get(key);
            if (cube != null) {
                sendCube(watcher, cube);
                if (--budget == 0) break;
            } else if (pending.size() < PLAYER_PENDING && request(key, true) && --budget == 0) break;
        }
    }

    /** Queues a complete landing snapshot, requesting any missing cube for a reconnect. Server thread. */
    public boolean sendLandingTerrain(ServerPlayer player, net.minecraft.world.phys.AABB bounds) {
        Watcher watcher = watchers.get(player.getUUID());
        if (watcher == null || watcher.player != player) return false;
        var landing = new ArrayList<Cube>();
        boolean ready = true;
        for (int x = Mth.floor(bounds.minX) >> 4; x <= Mth.floor(bounds.maxX) >> 4; x++) {
            for (int z = Mth.floor(bounds.minZ) >> 4; z <= Mth.floor(bounds.maxZ) >> 4; z++) {
                for (int y = Mth.floor(bounds.minY) >> 4; y <= Mth.floor(bounds.maxY) >> 4; y++) {
                    long key = CubeKey.pack(x, y, z);
                    Cube cube = cubes.get(key);
                    if (cube == null) {
                        request(key, true);
                        ready = false;
                    } else landing.add(cube);
                }
            }
        }
        if (ready) for (Cube cube : landing) sendCube(watcher, cube);
        return ready;
    }

    /** Sends a loaded cube, and its column's tops if the player has not had them; the bytes sent. */
    private int sendCube(Watcher watcher, Cube cube) {
        ResourceKey<Level> dimension = server.dimension();
        boolean local = LocalPipe.isLocal(watcher.player, dimension);
        long localEpoch = local ? syncLocalPipeEpoch(watcher, dimension) : 0L;
        return Math.max(0, sendCube(watcher, cube, dimension, local, localEpoch));
    }

    private int sendCube(Watcher watcher, Cube cube, ResourceKey<Level> dimension, boolean local, long localEpoch) {
        long column = CubeKey.column(cube.x, cube.z);
        if (!watcher.columns.contains(column)) {
            CubePayloads.ColumnTops topsPayload = new CubePayloads.ColumnTops(cube.x, cube.z, topsFor(cube.x, cube.z).clone());
            if (local) {
                LocalPipe.CubeSendResult topsResult = LocalPipe.sendTops(dimension, localEpoch, topsPayload);
                if (topsResult == LocalPipe.CubeSendResult.EPOCH_MISMATCH) return -1;
                if (topsResult == LocalPipe.CubeSendResult.FULL) Platform.INSTANCE.sendToPlayer(watcher.player, topsPayload);
            } else {
                Platform.INSTANCE.sendToPlayer(watcher.player, topsPayload);
            }
            watcher.columns.add(column);
        }
        if (local) {
            List<CompoundTag> entities = blockEntityTags(cube);
            LevelChunkSection copy = copySection(cube.section, codec.biomeRegistry());
            LocalPipe.CubeSendResult cubeResult = LocalPipe.sendCube(dimension, localEpoch, cube.x, cube.y, cube.z, copy, entities);
            if (cubeResult == LocalPipe.CubeSendResult.SENT) {
                watcher.sent.add(cube.key);
                watcher.stood.remove(cube.key);
                return 1024;
            }
            if (cubeResult == LocalPipe.CubeSendResult.EPOCH_MISMATCH) return -1;
            CubePayloads.CubeData data = new CubePayloads.CubeData(cube.x, cube.y, cube.z, CubeCodec.sectionBytes(copy), entities);
            Platform.INSTANCE.sendToPlayer(watcher.player, data);
            watcher.sent.add(cube.key);
            watcher.stood.remove(cube.key);
            return data.size();
        }
        CubePayloads.CubeData data = data(cube);
        Platform.INSTANCE.sendToPlayer(watcher.player, data);
        watcher.sent.add(cube.key);
        watcher.stood.remove(cube.key);
        return data.size();
    }

    private static final ThreadLocal<FriendlyByteBuf> LOCAL_COPY_BUF =
            ThreadLocal.withInitial(() -> new FriendlyByteBuf(Unpooled.buffer(4096)));

    /**
     * Deep-copies a {@link PalettedContainerRO} with its own {@code PaletteResize} bound to the new
     * container. Vanilla's {@link PalettedContainer#copy()} copies the palette's resize callback by
     * reference (still pointing at the source container), so mutating the copy past a bit-width boundary
     * resizes the server container and throws {@code IllegalArgumentException} on the client's storage.
     */
    static <T> PalettedContainer<T> deepCopyContainer(PalettedContainerRO<T> source) {
        if (source instanceof PalettedContainerDeepCopy.ContainerHook<?> hook) {
            try {
                @SuppressWarnings("unchecked")
                PalettedContainer<T> fast = ((PalettedContainerDeepCopy.ContainerHook<T>) hook).chunks3$deepCopy();
                return fast;
            } catch (RuntimeException fallback) {
                // Exotic third-party Palette implementation: fall back to the wire copy path below.
            }
        }
        PalettedContainer<T> copy = source.recreate();
        FriendlyByteBuf buf = LOCAL_COPY_BUF.get();
        buf.clear();
        source.write(buf);
        copy.read(buf);
        return copy;
    }

    private LevelChunkSection copyStandInSection() {
        LevelChunkSection section = new LevelChunkSection(codec.biomeRegistry());
        if (section instanceof io.github.pirut.chunks3.mixin.LevelChunkSectionAccess access) {
            access.chunks3$setStates(standInStates.recreate());
            access.chunks3$setBiomes(standInBiomes.recreate());
            access.chunks3$setNonEmptyBlockCount((short) 4096);
            access.chunks3$setTickingBlockCount((short) 0);
            access.chunks3$setTickingFluidCount((short) 0);
            return section;
        }
        return new LevelChunkSection(standInStates.recreate(), standInBiomes.recreate());
    }

    /** Deep-copies a live section's states and biomes so the local client never races with server mutations. */
    static LevelChunkSection copySection(LevelChunkSection source) {
        return copySection(source, null);
    }

    static LevelChunkSection copySection(LevelChunkSection source, @Nullable net.minecraft.core.Registry<net.minecraft.world.level.biome.Biome> biomes) {
        PalettedContainer<BlockState> states = deepCopyContainer(source.getStates());
        PalettedContainer<net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome>> biomeCopy = deepCopyContainer(source.getBiomes());
        if (biomes != null && source instanceof io.github.pirut.chunks3.mixin.LevelChunkSectionAccess srcAccess) {
            try {
                LevelChunkSection copy = new LevelChunkSection(biomes);
                io.github.pirut.chunks3.mixin.LevelChunkSectionAccess dstAccess = (io.github.pirut.chunks3.mixin.LevelChunkSectionAccess) copy;
                dstAccess.chunks3$setStates(states);
                dstAccess.chunks3$setBiomes(biomeCopy);
                dstAccess.chunks3$setNonEmptyBlockCount(srcAccess.chunks3$nonEmptyBlockCount());
                dstAccess.chunks3$setTickingBlockCount(srcAccess.chunks3$tickingBlockCount());
                dstAccess.chunks3$setTickingFluidCount(srcAccess.chunks3$tickingFluidCount());
                return copy;
            } catch (RuntimeException fallback) {
                // Fall back to the 2-arg constructor below if the biome registry lacks Biomes.PLAINS.
            }
        }
        return new LevelChunkSection(states, biomeCopy);
    }

    private static boolean skyNear(long key, int cx, int cy, int cz, int slack) {
        return CubeKey.y(key) >= SKY_CUBE
                && CubeOffsets.within(CubeKey.x(key) - cx, CubeKey.y(key) - cy, CubeKey.z(key) - cz, SKY_REACH + slack, SKY_REACH_V + slack);
    }

    /** Loads and sends the sky builds around a glider, so it collides with them as with any block. */
    private void sendSkyBuilds(Watcher watcher, int cx, int cy, int cz) {
        if (skyBuilds.isEmpty()) return;
        int bytes = Throttle.allowance(watcher.player);
        for (LongIterator it = skyBuilds.iterator(); it.hasNext() && bytes > 0; ) {
            long key = it.nextLong();
            if (watcher.sent.contains(key) || !skyNear(key, cx, cy, cz, 0)) continue;
            Cube cube = cubes.get(key);
            // Gliders want nothing else, so the request is made whether or not it is still wanted when its turn comes.
            if (cube == null) request(key, true);
            else bytes -= sendCube(watcher, cube);
        }
    }

    private List<CompoundTag> blockEntityTags(Cube cube) {
        if (cube.blockEntities.isEmpty()) return List.of();
        List<CompoundTag> entities = new ArrayList<>(cube.blockEntities.size());
        for (BlockEntity entity : cube.blockEntities.values()) {
            CompoundTag tag = updateTag(entity);
            if (tag != null) entities.add(tag);
        }
        return entities;
    }

    private CubePayloads.CubeData data(Cube cube) {
        return new CubePayloads.CubeData(cube.x, cube.y, cube.z, CubeCodec.sectionBytes(cube.section), blockEntityTags(cube));
    }

    private CompoundTag updateTag(BlockEntity entity) {
        // Every block entity goes, as in vanilla chunk packets: chests, barrels and furnaces have no
        // update packet, and without their tag the client has no entity to draw them with.
        if (entity.isRemoved()) return null;
        CompoundTag tag = entity.getUpdateTag(server.registryAccess());
        BlockPos pos = entity.getBlockPos();
        tag.putInt("x", pos.getX()); tag.putInt("y", pos.getY()); tag.putInt("z", pos.getZ());
        return tag;
    }

    /** Tells the player to drop the cubes it holds outside the reach; with {@code sky}, a glider keeps the sky builds around it. */
    private void unsend(Watcher watcher, int h, int v, int cx, int cy, int cz, boolean sky, int cap) {
        LongArrayList dropped = new LongArrayList();
        // A flying player keeps its surface cubes and drops the buried rock it held from the ground.
        boolean flying = !sky && watcher.flying;
        for (LongIterator it = watcher.sent.iterator(); it.hasNext(); ) {
            long key = it.nextLong();
            if (watcher.portalView.contains(key)) continue;
            if (sky && skyNear(key, cx, cy, cz, 1)) continue;
            if (flying && watcher.surface.contains(key)) continue;
            if (!CubeOffsets.within(CubeKey.x(key) - cx, CubeKey.y(key) - cy, CubeKey.z(key) - cz, h, v)
                    || flying && buried(CubeKey.x(key), CubeKey.y(key), CubeKey.z(key), cap) == 1) { dropped.add(key); it.remove(); }
        }
        for (LongIterator it = watcher.stood.iterator(); it.hasNext(); ) {
            long key = it.nextLong();
            if (!CubeOffsets.within(CubeKey.x(key) - cx, CubeKey.y(key) - cy, CubeKey.z(key) - cz, h, v)
                    || flying && buried(CubeKey.x(key), CubeKey.y(key), CubeKey.z(key), cap) == 1) { dropped.add(key); it.remove(); }
        }
        int columns = sky ? Math.max(h, SKY_REACH + 1) : h;
        for (LongIterator it = watcher.columns.iterator(); it.hasNext(); ) {
            long column = it.nextLong();
            int dx = CubeKey.columnX(column) - cx, dz = CubeKey.columnZ(column) - cz;
            if (dx * dx + dz * dz > (columns + 1) * (columns + 1)) it.remove();
        }
        if (!dropped.isEmpty()) {
            long[] keys = dropped.toLongArray();
            ResourceKey<Level> dimension = server.dimension();
            if (LocalPipe.isLocal(watcher.player, dimension)) {
                LocalPipe.CubeSendResult result = LocalPipe.sendUnload(dimension, watcher.localPipeEpoch, keys);
                if (result == LocalPipe.CubeSendResult.FULL) Platform.INSTANCE.sendToPlayer(watcher.player, new CubePayloads.CubeUnload(keys));
            } else {
                Platform.INSTANCE.sendToPlayer(watcher.player, new CubePayloads.CubeUnload(keys));
            }
        }
    }

    private void flushChanges() {
        ResourceKey<Level> dimension = server.dimension();
        if (!changed.isEmpty()) {
            for (BlockPos pos : changed) {
                Cube cube = cubes.get(CubeKey.ofBlock(pos));
                if (cube == null) continue;
                BlockState state = cube.get(pos.getX(), pos.getY(), pos.getZ());
                BlockEntity entity = state.hasBlockEntity() ? cube.blockEntities.get(pos) : null;
                CompoundTag tag = entity == null ? null : updateTag(entity);
                CubePayloads.Change change = new CubePayloads.Change(pos.getX(), pos.getY(), pos.getZ(), Block.getId(state), tag);
                for (Watcher watcher : watchers.values()) if (watcher.sent.contains(cube.key)) watcher.changes.add(change);
            }
            changed.clear();
            for (Watcher watcher : watchers.values()) {
                if (watcher.changes.isEmpty()) continue;
                if (Cubic.TRACE) Cubic.LOGGER.info("cubic: sending {} block changes to {}", watcher.changes.size(), watcher.player.getScoreboardName());
                CubePayloads.BlockChanges packet = new CubePayloads.BlockChanges(List.copyOf(watcher.changes));
                if (LocalPipe.isLocal(watcher.player, dimension)) {
                    LocalPipe.CubeSendResult result = LocalPipe.sendBlockChanges(dimension, watcher.localPipeEpoch, packet);
                    if (result == LocalPipe.CubeSendResult.FULL) Platform.INSTANCE.sendToPlayer(watcher.player, packet);
                } else {
                    Platform.INSTANCE.sendToPlayer(watcher.player, packet);
                }
                watcher.changes.clear();
            }
        }
        if (!changedColumns.isEmpty()) {
            for (LongIterator it = changedColumns.iterator(); it.hasNext(); ) {
                long column = it.nextLong();
                int[] values = tops.get(column);
                if (values == null) continue;
                CubePayloads.ColumnTops payload = new CubePayloads.ColumnTops(CubeKey.columnX(column), CubeKey.columnZ(column), values.clone());
                for (Watcher watcher : watchers.values()) {
                    if (!watcher.columns.contains(column)) continue;
                    if (LocalPipe.isLocal(watcher.player, dimension)) {
                        LocalPipe.CubeSendResult result = LocalPipe.sendTops(dimension, watcher.localPipeEpoch, payload);
                        if (result == LocalPipe.CubeSendResult.FULL) Platform.INSTANCE.sendToPlayer(watcher.player, payload);
                    } else {
                        Platform.INSTANCE.sendToPlayer(watcher.player, payload);
                    }
                }
            }
            changedColumns.clear();
        }
    }

    private boolean watched(long key, int h, int v) { return watched(key, h, v, false); }

    /** {@code edited} cubes stay while near anyone, buried or not, and once saved are never stood in for. */
    private boolean watched(long key, int h, int v, boolean edited) {
        int x = CubeKey.x(key), y = CubeKey.y(key), z = CubeKey.z(key);
        for (Watcher watcher : watchers.values()) {
            if (watcher.portalView.contains(key)) return true;
            if (watcher.flying && watcher.surface.contains(key)) return true;
            int dx = x - (watcher.player.getBlockX() >> 4), dz = z - (watcher.player.getBlockZ() >> 4);
            // A glider's sky builds stay a little past where they are sent, so one is not read again on each pass.
            if (y >= SKY_CUBE && CubeOffsets.within(dx, y - (watcher.player.getBlockY() >> 4), dz, SKY_REACH + 2, SKY_REACH_V + 2)
                    && Cubic.inTransit(watcher.player)) return true;
            if (!CubeOffsets.within(dx, y - (watcher.player.getBlockY() >> 4), dz, h, v)) continue;
            // Buried rock a surface player has walked away from goes, a little past where it would be made.
            if (watcher.deep || edited || !watcher.flying && near(dx, dz, NEAR + 2)
                    || buried(x, y, z, SurfaceFlight.surveyCap(watcher.flying, false)) != 1) return true;
        }
        return false;
    }

    private boolean columnWatched(long column, int h) {
        int x = CubeKey.columnX(column), z = CubeKey.columnZ(column);
        for (Watcher watcher : watchers.values()) {
            if (CubeOffsets.within(x - (watcher.player.getBlockX() >> 4), 0, z - (watcher.player.getBlockZ() >> 4), h, 0)) return true;
        }
        return false;
    }

    private void unloadUnwatched(int h, int v) {
        long start = System.nanoTime();
        try { unload(h, v); }
        finally { Timings.CUBE_UNLOAD.since(start); }
    }

    private void unload(int h, int v) {
        List<Cube> drop = new ArrayList<>();
        for (long key : ResidentCubes.unloadable(cubes.keySet(), key -> leases.holds(key) || watched(key, h, v, cubes.get(key).edited), resident)) {
            drop.add(cubes.get(key));
        }
        // A cube a lease or a hold takes meanwhile stays, and so does one whose save failed (see CubeEviction).
        Predicate<Cube> held = cube -> leases.holds(cube.key) || resident.holds(cube.key);
        unloadMaintenance(drop, cube -> CubeEviction.evict(List.of(cube), held, ServerCubeWorld::unstored, this::store, gone -> {
            forget(gone);
            ((io.github.pirut.chunks3.CubicPoiStore) server.getPoiManager()).chunks3$forget(SectionPos.asLong(gone.x, gone.y, gone.z));
        }), tops, surveys, column -> columnWatched(column, h * 3) || resident.holdsColumn(column) || leases.holdsColumn(column), () -> {
            // Not under /save-off: a backup copying the world then must not find region files changing under it.
            if (server.noSave) return;
            long start = System.nanoTime();
            storage.flushLater();
            Timings.CUBE_FLUSH.since(start);
        });
    }

    /**
     * Evicts {@code drop}, prunes unwatched sky tops and column surveys even when zero cubes are
     * evicted (so failed surveys for departed columns retry cleanly on return), and flushes storage
     * when at least one cube was unloaded.
     */
    static void unloadMaintenance(List<Cube> drop, Consumer<Cube> evict, Long2ObjectOpenHashMap<int[]> tops,
                                  ColumnSurveys surveys, LongPredicate keepColumn, Runnable flushLater) {
        for (Cube cube : drop) evict.accept(cube);
        // Keep sky tops and surveys near players only; far columns are rebuilt from the generator and cubes.
        tops.long2ObjectEntrySet().removeIf(entry -> !keepColumn.test(entry.getLongKey()));
        surveys.prune(keepColumn);
        if (!drop.isEmpty()) flushLater.run();
    }

    /**
     * Random ticks (crops, saplings, grass, ice), as vanilla's: for cubes near a player, and for cubes a
     * chunk ticket holds with nobody near, so a forced farm grows while nobody is there, as in later
     * versions of the game. A held cube ticks only with the cubes a growth reaches round it loaded (see
     * {@link ChunkTickets#randomTicks}): at the edge of a hold a tree grew into unloaded cubes, which read
     * as air and drop what is written there. Nothing ticks while the game's tick is frozen.
     */
    private void randomTicks(int h, int v) {
        int speed = server.getGameRules().getInt(GameRules.RULE_RANDOMTICKING);
        if (speed <= 0 || watchers.isEmpty() && tickets.holds() == 0 || !server.tickRateManager().runsNormally()) return;
        RandomSource random = server.getRandom();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (Cube cube : cubes.values()) {
            if (!cube.section.isRandomlyTicking() || !server.shouldTickBlocksAt(ChunkPos.asLong(cube.x, cube.z))) continue;
            if (!(watchers.isEmpty() ? false : nearPlayer(cube, h, v)) && !tickets.randomTicks(cube.key)) continue;
            int x0 = cube.x << 4, y0 = cube.y << 4, z0 = cube.z << 4;
            for (int i = 0; i < speed; i++) {
                int bx = random.nextInt(16), by = random.nextInt(16), bz = random.nextInt(16);
                BlockState state = cube.section.getBlockState(bx, by, bz);
                pos.set(x0 + bx, y0 + by, z0 + bz);
                if (state.isRandomlyTicking()) state.randomTick(server, pos.immutable(), random);
                FluidState fluid = state.getFluidState();
                if (fluid.isRandomlyTicking()) fluid.randomTick(server, pos.immutable(), random);
            }
        }
    }

    /** Whether a cube is near a player's height, and inside the reach round some player. */
    private boolean nearPlayer(Cube cube, int h, int v) {
        for (Watcher watcher : watchers.values()) {
            if (CubeOffsets.within(cube.x - (watcher.player.getBlockX() >> 4), cube.y - (watcher.player.getBlockY() >> 4),
                    cube.z - (watcher.player.getBlockZ() >> 4), h + 2, v)) return true;
        }
        return false;
    }

    // Spawning -----------------------------------------------------------------------------------

    private static final int SPAWN_BAND = 64;
    /** Vanilla spawns about a chunk only with a player this close across (ChunkMap's spawning range). */
    private static final double SPAWN_REACH = 128;

    /**
     * A natural spawn attempt in a carrier chunk: a random column, at a random height within the
     * band around the nearest player and no higher than just above the column's sky top, like
     * vanilla's pick below the surface. Null while that spot's cube or light is not ready.
     */
    @Nullable public BlockPos spawnCandidate(ChunkPos chunk, RandomSource random) {
        int x = chunk.getMinBlockX() + random.nextInt(16), z = chunk.getMinBlockZ() + random.nextInt(16);
        if (spawnBands != null) return bandedSpawnCandidate(x, z, spawnBands, random);
        ServerPlayer nearest = null;
        double best = Double.MAX_VALUE;
        for (Watcher watcher : watchers.values()) {
            if (watcher.player.isSpectator()) continue;
            double dx = watcher.player.getX() - x, dz = watcher.player.getZ() - z, distance = dx * dx + dz * dz;
            if (distance < best) { best = distance; nearest = watcher.player; }
        }
        if (nearest == null) return null;
        // A column with no cube in yet has nowhere to spawn: working out its ground here, for every chunk round a
        // player who had just stopped somewhere new, held the server up for seconds.
        if (columnTops(x >> 4, z >> 4) == null) return null;
        int low = nearest.getBlockY() - SPAWN_BAND, high = Math.min(nearest.getBlockY() + SPAWN_BAND, skyTop(x, z) + 1);
        if (high < low) return null;
        BlockPos pos = new BlockPos(x, low + random.nextInt(high - low + 1), z);
        return cubes.containsKey(CubeKey.ofBlock(pos)) && lightReady(pos) ? pos : null;
    }

    /**
     * {@link #spawnCandidate} in a dimension with {@linkplain CubicDimension#spawnBands spawn bands}: round a player
     * picked by band (see {@link SpawnBands#pick}), inside that player's band. In a band without skylight the column's
     * sky top neither caps the height nor needs to be known.
     */
    @Nullable private BlockPos bandedSpawnCandidate(int x, int z, int[] bands, RandomSource random) {
        List<ServerPlayer> players = new ArrayList<>();
        for (Watcher watcher : watchers.values()) if (!watcher.player.isSpectator()) players.add(watcher.player);
        if (players.isEmpty()) return null;
        int n = players.size();
        double[] px = new double[n], py = new double[n], pz = new double[n];
        for (int i = 0; i < n; i++) { px[i] = players.get(i).getX(); py[i] = players.get(i).getY(); pz[i] = players.get(i).getZ(); }
        int picked = SpawnBands.pick(bands, px, py, pz, x, z, SPAWN_REACH, SPAWN_BAND, random);
        if (picked < 0) return null;
        int playerY = players.get(picked).getBlockY();
        // As below: a column with no cube in yet has no known sky top, and working it out here held the server up.
        if (skylight.hasSkylight(playerY) && columnTops(x >> 4, z >> 4) == null) return null;
        int[] window = SpawnBands.window(bands, playerY, SPAWN_BAND, skylight, () -> skyTop(x, z));
        if (window == null) return null;
        BlockPos pos = new BlockPos(x, window[0] + random.nextInt(window[1] - window[0] + 1), z);
        return cubes.containsKey(CubeKey.ofBlock(pos)) && lightReady(pos) ? pos : null;
    }

    /** Gives fresh surface cubes their first animals once the cube above them has loaded, as vanilla does at generation. */
    private void populate() {
        placeEntities();
        if (unpopulated.isEmpty()) return;
        for (LongIterator it = unpopulated.iterator(); it.hasNext(); ) {
            Cube cube = cubes.get(it.nextLong());
            if (cube == null) { it.remove(); continue; }
            ChunkPos chunk = new ChunkPos(cube.x, cube.z);
            if (!cubes.containsKey(CubeKey.pack(cube.x, cube.y + 1, cube.z)) || !server.isNaturalSpawningAllowed(chunk)) continue;
            it.remove();
            int x = chunk.getMiddleBlockX(), z = chunk.getMiddleBlockZ();
            NaturalSpawner.spawnMobsForChunkGeneration(server, server.getBiome(new BlockPos(x, skyTop(x, z) + 1, z)), chunk, server.getRandom());
            // Saved again, so a later visit does not populate it again.
            cube.markUnsaved();
        }
    }

    /**
     * Adds the entities fresh cubes start with, once their chunk ticks entities, and marks those
     * cubes unsaved (preserving {@code UNTOUCHED} so {@link FarServer} and buried-cube culling
     * still treat them as generated terrain) so entities are never spawned twice.
     */
    private void placeEntities() {
        if (unplacedEntities.isEmpty()) return;
        for (long key : unplacedEntities.keySet().toLongArray()) {
            Cube cube = cubes.get(key);
            if (cube == null) { unplacedEntities.remove(key); continue; }
            if (!server.isNaturalSpawningAllowed(new ChunkPos(cube.x, cube.z))) continue;
            for (CompoundTag tag : unplacedEntities.remove(key)) {
                Entity entity = EntityType.loadEntityRecursive(tag, server, e -> e);
                if (entity != null) server.addFreshEntityWithPassengers(entity);
            }
            // Keep UNTOUCHED intact (markUnsaved, not markModified) while persisting empty entities on save/unload.
            cube.markUnsaved();
        }
    }

    // Light --------------------------------------------------------------------------------------

    /** Lit cubes answer from their light; others answer from the sky-top model and get queued. */
    @Override public int getBrightness(LightLayer layer, BlockPos pos) {
        long key = CubeKey.ofBlock(pos);
        Lit values = light.get(key);
        if ((values == null || values.stamp != lightStamps.get(key)) && cubes.containsKey(key) && !lightPending.contains(key)) lightWanted.add(key);
        if (values == null) return super.getBrightness(layer, pos);
        int packed = values.values[(pos.getY() & 15) << 8 | (pos.getZ() & 15) << 4 | (pos.getX() & 15)];
        return layer == LightLayer.SKY ? packed >> 4 & 15 : packed & 15;
    }

    /** True when the cube's light reflects its current neighbourhood; asks for it otherwise. */
    public boolean lightReady(BlockPos pos) {
        long key = CubeKey.ofBlock(pos);
        Lit values = light.get(key);
        if (values != null && values.stamp == lightStamps.get(key)) return true;
        if (cubes.containsKey(key) && !lightPending.contains(key)) lightWanted.add(key);
        return false;
    }

    private void staleLight(long key) {
        if (light.containsKey(key) || lightPending.contains(key)) lightStamps.addTo(key, 1);
    }

    /**
     * Server thread. A cube is lit again though none of its blocks changed: the {@linkplain AmbientLight light let in
     * from elsewhere} did. Until the new light is worked out the cube keeps the light it had. A cube asked for goes
     * to the head of the line, so of thousands asked for in one go the last are lit first: ask for the ones that
     * matter most last.
     */
    public void relight(int cx, int cy, int cz) {
        long key = CubeKey.pack(cx, cy, cz);
        staleLight(key);
        // Ahead of what waits already: of many cubes asked for at once, those asked for last are lit first.
        if (cubes.containsKey(key) && !lightPending.contains(key)) lightWanted.addAndMoveToFirst(key);
    }

    /**
     * Server thread. A column's sky tops are taken from the generator again, for a generator whose terrain changes
     * under it (see {@link CubeGenerator#revision}): where what changed lies above or below every loaded cube, no cube
     * is remade and nothing else would tell the column that the sky is shut, or open again. The cubes loaded round
     * each player are folded back in after, so what was built over the generator's top still counts; but for those
     * over the generator's tops that were made under another revision and are not remade yet: they show what the
     * terrain was. Light is worked
     * out again where a top moved, and the players who hold the column are sent its tops. A column whose tops were
     * never asked for is left alone: they are read when they are.
     */
    public void retop(int cubeX, int cubeZ) {
        long column = CubeKey.column(cubeX, cubeZ);
        topPrimer.forget(column);
        if (!tops.containsKey(column)) return;
        int x0 = cubeX << 4, z0 = cubeZ << 4;
        int highest = Integer.MIN_VALUE;
        for (int i = 0; i < 256; i++) {
            int x = x0 + (i & 15), z = z0 + (i >> 4);
            if (baselineTop(x, z) == UNKNOWN_TOP) continue;
            int top = baseline(x, z);
            highest = Math.max(highest, top);
            setTop(x, z, top);
        }
        it.unimi.dsi.fastutil.longs.LongOpenHashSet folded = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        for (Watcher watcher : watchers.values()) {
            int around = watcher.player.getBlockY() >> 4;
            for (int cy = around - Cubic.VERTICAL_RADIUS - 2; cy <= around + Cubic.VERTICAL_RADIUS + 2; cy++) {
                long key = CubeKey.pack(cubeX, cy, cubeZ);
                Cube cube = cubes.get(key);
                if (cube == null || !folded.add(key)) continue;
                // One over the generator's tops and still as the generator made it before the change says nothing of
                // the sky now: a roof's cubes stand until they are remade, and would shut again the sky just opened.
                if (cy << 4 > highest && !cube.edited && revisions.getOrDefault(key, 0) != generator.revision(cubeX, cy, cubeZ)) continue;
                refreshTops(cube);
            }
        }
    }

    /**
     * Server thread. The generator's terrain changed under a square of cube columns, at whatever height: what
     * {@link #remakeStale} does not reach, as no cube is loaded there, follows. The columns' sky tops are read again
     * ({@link #retop}), and the far terrain over them is made again up to the far level {@code coarsest} (the level
     * whose voxels are as large as what changed).
     */
    public void terrainChanged(int cubeX0, int cubeZ0, int cubeX1, int cubeZ1, int coarsest) {
        for (int z = cubeZ0; z <= cubeZ1; z++) for (int x = cubeX0; x <= cubeX1; x++) retop(x, z);
        for (int z = cubeZ0; z <= cubeZ1; z += 3) for (int x = cubeX0; x <= cubeX1; x += 3) zoom.noteEdit(Math.min(x + 1, cubeX1), Math.min(z + 1, cubeZ1));
        far.changed(cubeX0, cubeZ0, cubeX1, cubeZ1, coarsest);
    }

    private void staleLightAround(int cx, int cy, int cz) {
        for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) staleLight(CubeKey.pack(cx + dx, cy + dy, cz + dz));
    }

    /** Cubes whose light waits on a column's sky tops being read off this thread; asked again every second. */
    private final LongOpenHashSet lightLater = new LongOpenHashSet();

    /**
     * Server thread. A column's sky tops if they are known here or were read off this thread, else null,
     * and they are asked for there ({@link #primeTops}): a held farm's edge sat beside columns nobody had
     * loaded, and working their tops out here read the terrain, waiting on map data.
     */
    /**
     * Server thread. A cube whose light is out of date, or was never worked out, goes to the head of the line; one
     * whose light is right, or is being worked out now, is left alone. Unlike {@link #relight} this makes no light
     * out of date: it only says which of the cubes waiting matter most, and may be called every tick.
     */
    public void lightFirst(int cx, int cy, int cz) {
        long key = CubeKey.pack(cx, cy, cz);
        if (!cubes.containsKey(key) || lightPending.contains(key)) return;
        Lit values = light.get(key);
        if (values == null || values.stamp != lightStamps.get(key)) lightWanted.addAndMoveToFirst(key);
    }

    @Nullable private int[] readyTops(int cubeX, int cubeZ) {
        long column = CubeKey.column(cubeX, cubeZ);
        int[] known = tops.get(column);
        if (known != null) return known;
        CompletableFuture<int[]> read = primeTops(cubeX, cubeZ);
        if (!read.isDone() || read.isCompletedExceptionally()) return null;
        int[] baseline = read.getNow(null);
        if (baseline == null) return null;
        tops.put(column, baseline.clone());
        return tops.get(column);
    }

    @SuppressWarnings("unchecked")
    private void lightCubes() {
        for (Lit result; (result = lit.poll()) != null; ) {
            lightPending.remove(result.key);
            if (result.values != null && cubes.containsKey(result.key)) light.put(result.key, result);
        }
        if (ticks % 20 == 0 && !lightLater.isEmpty()) {
            for (LongIterator it = lightLater.iterator(); it.hasNext(); ) {
                long key = it.nextLong();
                if (cubes.containsKey(key)) lightWanted.add(key);
            }
            lightLater.clear();
        }
        // No more in flight than the workers can clear in a few ticks: each task holds copies of 27 cubes' blocks, and
        // behind workers stuck on slow cubes (one worker on a small server) 16 more a tick piled up without end.
        for (int budget = LIGHT_PER_TICK, scans = 0; budget > 0 && !lightWanted.isEmpty() && scans < 4 * LIGHT_PER_TICK
                && lightPending.size() < 4 * LIGHT_PER_TICK; scans++) {
            long key = lightWanted.removeFirstLong();
            Cube cube = cubes.get(key);
            if (cube == null || lightPending.contains(key)) continue;
            // The sky tops of the nine columns round it, as known or read off this thread; never read from the terrain here.
            int[][] columns = new int[9][];
            boolean ready = true;
            for (int c = 0; c < 9 && ready; c++) {
                int[] known = readyTops(cube.x + c % 3 - 1, cube.z + c / 3 - 1);
                if (known == null) ready = false;
                else columns[c] = known.clone();
            }
            if (!ready) { lightLater.add(key); continue; } // lit once the missing tops are read
            PalettedContainer<BlockState>[] states = new PalettedContainer[27];
            for (int c = 0; c < 27; c++) {
                Cube near = cubes.get(CubeKey.pack(cube.x + c % 3 - 1, cube.y + c / 9 - 1, cube.z + c / 3 % 3 - 1));
                states[c] = near == null ? null : near.section.getStates().copy();
            }
            int stamp = lightStamps.get(key), cy = cube.y;
            AmbientLight.Seeds ambient = Cubic.ambientSeeds(level(), cube.x, cube.y, cube.z);
            lightPending.add(key);
            workers.execute(() -> {
                byte[] values = null;
                try { values = CubeLight.centre(CubeLight.light(states, columns, cy, CubeLight.FAST_LIGHT, skylight, null, ambient)); }
                catch (RuntimeException failure) { Cubic.LOGGER.error("Could not light cube {}", CubeKey.toString(key), failure); }
                finally { lit.add(new Lit(key, stamp, values)); }
            });
            budget--;
        }
    }

    // Saving -------------------------------------------------------------------------------------

    /** Server thread: in-flight untouched async writes, drained before flush/close so dirty cubes are never lost. */
    private final UntouchedStoreQueue<CompoundTag> untouchedStores;

    private void store(Cube cube) { store(cube, false); }

    /** {@code now} stores even an untouched cube on this thread, as when the world closes. */
    private void store(Cube cube, boolean now) {
        if (!cube.modified || !cube.dirty) return;
        if (storesLater(cube, now)) { storeUntouched(cube); return; }
        untouchedStores.supersede(cube.key);
        try {
            CompoundTag tag = codec.write(cube, server.registryAccess());
            Integer revision = cube.edited ? null : revisions.get(cube.key);
            if (revision != null) tag.putInt(CubeCodec.REVISION, revision);
            // Owed first animals, starting entities, or structure ticks stay owed to the next visit.
            if (unpopulated.contains(cube.key)) tag.putBoolean(CubeCodec.UNPOPULATED, true);
            List<CompoundTag> owed = unplacedEntities.get(cube.key);
            if (owed != null && !owed.isEmpty()) {
                net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
                list.addAll(owed);
                tag.put(CubeCodec.ENTITIES, list);
            }
            CompoundTag extras = owedTag(cube.key);
            if (extras != null) tag.put(CubeCodec.EXTRAS, extras);
            storage.put(cube.key, tag);
            cube.dirty = false;
            // Edited rock now comes back from the save, not the generator, so it is never stood in for.
            if (buried(cube.x, cube.y, cube.z, quietCap()) != 0) surveys.keep(cube.key);
            // Saves that only record block entities or spawning leave far terrain as it was.
            if (cube.reshaped) {
                cube.reshaped = false;
                far.edited(cube.x, cube.z);
                far.summarize(cube.key, cube.section.getStates().copy());
            }
        } catch (IOException | RuntimeException failure) {
            Cubic.LOGGER.error("Could not store cube {}", CubeKey.toString(cube.key), failure);
        }
    }

    /**
     * Whether a cube is stored by {@link #storeUntouched} (encoded on a worker, written later) rather than now: only a
     * cube saved just as generated whose save records nothing owed or settled. A cube that had extras is always written
     * now, so its save never goes back to owing what already ran.
     */
    static boolean storesLater(Cube cube, boolean now) { return !now && !cube.edited && !cube.syncSave; }

    /**
     * Whether a cube written at once still has changes its save lacks, as when storing it failed: it stays loaded, so
     * an old save (one still owing extras that already ran, say) is never all there is.
     */
    static boolean unstored(Cube cube) { return cube.syncSave && cube.modified && cube.dirty; }

    /**
     * Stores a cube saved just as generated, encoding it on a worker: a traveler leaves many behind, and each would
     * otherwise cost the server thread. {@code cube.dirty} stays true until {@code storage.put} actually commits.
     * {@link #save()} commits already-encoded entries via {@link UntouchedStoreQueue#commitReady()} without blocking or
     * encoding synchronously on the server thread, while {@link #close()} finishes all pending writes with retries via
     * {@link UntouchedStoreQueue#drainAll()} before closing storage.
     */
    private void storeUntouched(Cube cube) {
        long key = cube.key;
        int x = cube.x, y = cube.y, z = cube.z;
        PalettedContainer<BlockState> states = cube.section.getStates().copy();
        PalettedContainerRO<net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome>> biomeData = cube.section.getBiomes();
        List<CompoundTag> blockEntities = new ArrayList<>();
        for (BlockEntity entity : cube.blockEntities.values()) {
            if (!entity.isRemoved()) blockEntities.add(entity.saveWithFullMetadata(server.registryAccess()));
        }
        boolean owedAnimals = unpopulated.contains(key);
        List<CompoundTag> owed = unplacedEntities.get(key);
        List<CompoundTag> entities = owed == null ? List.of() : List.copyOf(owed);
        Integer revision = revisions.get(key);
        untouchedStores.enqueue(cube, owedAnimals, entities, () -> {
            CompoundTag tag = codec.writeGenerated(x, y, z, states, biomeData, blockEntities);
            if (revision != null) tag.putInt(CubeCodec.REVISION, revision);
            if (owedAnimals) tag.putBoolean(CubeCodec.UNPOPULATED, true);
            if (!entities.isEmpty()) {
                net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
                list.addAll(entities);
                tag.put(CubeCodec.ENTITIES, list);
            }
            return tag;
        }, workers, server.getServer());
    }

    private void flushStorage() {
        try { storage.flush(); }
        catch (IOException failure) { Cubic.LOGGER.error("Could not write cube regions", failure); }
    }

    public void save() { save(true); }

    /**
     * @param wait whether to return only once the regions are on disk. The game's own periodic save does not wait
     *             for its chunks to be written, and neither does this then: waiting held the server thread every
     *             five minutes for as long as the disk took. A save asked to flush, and the last one, wait.
     */
    public void save(boolean wait) {
        for (Cube cube : cubes.values()) store(cube);
        untouchedStores.commitReady();
        if (wait) flushStorage();
        else storage.flushLater();
        far.flush();
    }

    public void close() {
        if (closed) return;
        // stopping() closes zoom first, before generator.serverStopping(), storage shutdown and generator.detach().
        stopping();
        // An interrupt on this thread must not cut the last save short: hold it, close everything, hand it back.
        boolean interrupted = Thread.interrupted();
        try {
            // Reads still queued, and terrain reads for them, are dropped first: a read waiting on a slow disk held
            // its region's lock against the last save.
            closing = true;
            reads.shutdownNow();
            // A read already reading holds its region until it is done: give it a moment, never longer. The storage's own close
            // waits only on regions that stop making progress, and logs the edits of any region it could not save.
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (true) {
                try { reads.awaitTermination(Math.max(1, until - System.nanoTime()), TimeUnit.NANOSECONDS); break; }
                catch (InterruptedException interrupt) { interrupted = true; }
            }
            topPrimer.cancelAll();
            tickets.close();
            resident.clear();
            for (Cube cube : cubes.values()) store(cube, true);
            try { finishShutdownDrain(untouchedStores, storage::close); }
            catch (IOException failure) { Cubic.LOGGER.error("Could not finish saving cube regions on shutdown", failure); }
            closed = true;
            generator.detach();
            surveys.close();
            workers.shutdownNow();
            syncWorkers.shutdownNow();
            far.close();
            LocalPipe.clear(server.dimension());
            for (Cube cube : new ArrayList<>(cubes.values())) forget(cube);
            loadedColumns.clear();
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }

    public String describe() {
        int standing = 0;
        for (Watcher watcher : watchers.values()) standing += watcher.stood.size();
        return generator.id() + ", " + cubes.size() + " cubes loaded, " + standing + " buried cubes stood in for, " + surveys.opened() + " opened by caves, " + pending.size() + " pending, " + parked.size() + " parked on data (" + generated + " made, " + dropped + " dropped as no longer wanted), " + light.size() + " lit, "
                + watchers.size() + " watching, " + tickets.holds() + " chunk-ticket holds of " + tickets.heldCubes() + " cubes"
                + (tickets.leftOut() > 0 ? " (" + tickets.leftOut() + " over the limit)" : "") + ", " + far.cached() + " far columns cached, " + far.stored() + ", " + far.made() + ", " + far.builds() + (failures > 0 ? ", " + failures + " generation failures" : "");
    }

    /** Iterates loaded cubes; exposed for diagnostics. */
    public Iterator<Cube> loaded() { return cubes.values().iterator(); }

    // Resilience helpers (package-private for direct unit testing) -------------------------------

    /**
     * Bounded-retry sky-top primer for saved cubes: evicts failed/cancelled futures from {@code primed}
     * and completes them exceptionally once retries are exhausted so {@code pending} slots never leak.
     */
    static final class TopPrimer {
        static final int MAX_RETRIES = 3;
        private static final int MAX_CACHED_COLUMNS = 4096;

        private final ConcurrentHashMap<Long, CompletableFuture<int[]>> primed = new ConcurrentHashMap<>();
        private final BiFunction<Integer, Integer, int[]> baselineReader;
        private final Executor ioExecutor;
        private final IntFunction<Executor> retryScheduler;
        private final BooleanSupplier isClosing;
        private final int maxRetries;
        /** Which failures are missing data, worth reading again (the generator's {@link CubeGenerator#missingData}). */
        private final Predicate<Throwable> transientFailure;
        /**
         * First wait before a column the primer gave up on is read again; doubles on each failure up to {@link #MAX_BACKOFF_NANOS}.
         * The cap is short because a fully saved column never calls {@link #recordKnown}, so its real tops wait this long once the data is back.
         */
        static final long FIRST_BACKOFF_NANOS = TimeUnit.SECONDS.toNanos(1);
        static final long MAX_BACKOFF_NANOS = TimeUnit.SECONDS.toNanos(15);
        /** A column's last failure, and when it may be read again (nanoseconds on {@link #clock}). */
        private record Failed(long retryAt, long delay, Throwable failure) {}
        private final ConcurrentHashMap<Long, Failed> failed = new ConcurrentHashMap<>();
        /** Nanoseconds; replaceable for tests. */
        LongSupplier clock = System::nanoTime;

        /**
         * A column the primer gave up on is not read (256 terrain reads) again on every ask, as lighting and loads ask
         * each second: until its backoff passes it answers with the failure it had. Pending data is waited for, not backed off.
         */
        private void giveUp(long column, Throwable failure) {
            if (CubePending.in(failure) != null) return;
            if (failed.size() > MAX_CACHED_COLUMNS) failed.clear();
            long now = clock.getAsLong();
            failed.merge(column, new Failed(now + FIRST_BACKOFF_NANOS, FIRST_BACKOFF_NANOS, failure),
                    (had, next) -> {
                        long delay = Math.min(MAX_BACKOFF_NANOS, had.delay * 2);
                        return new Failed(now + delay, delay, failure);
                    });
        }

        TopPrimer(BiFunction<Integer, Integer, int[]> baselineReader, Executor ioExecutor,
                  IntFunction<Executor> retryScheduler, BooleanSupplier isClosing, int maxRetries) {
            this(baselineReader, ioExecutor, retryScheduler, isClosing, maxRetries, failure -> false);
        }

        TopPrimer(BiFunction<Integer, Integer, int[]> baselineReader, Executor ioExecutor,
                  IntFunction<Executor> retryScheduler, BooleanSupplier isClosing, int maxRetries, Predicate<Throwable> transientFailure) {
            this.baselineReader = baselineReader;
            this.ioExecutor = ioExecutor;
            this.retryScheduler = retryScheduler;
            this.isClosing = isClosing;
            this.maxRetries = Math.max(0, maxRetries);
            this.transientFailure = transientFailure;
        }

        CompletableFuture<int[]> prime(int cubeX, int cubeZ) {
            long column = CubeKey.column(cubeX, cubeZ);
            // A column already read well is answered with its tops, whatever a stale failure says.
            CompletableFuture<int[]> had = primed.get(column);
            if (had != null && had.isDone() && !had.isCompletedExceptionally() && !had.isCancelled()) return had;
            Failed lately = failed.get(column);
            if (lately != null && clock.getAsLong() - lately.retryAt < 0) return CompletableFuture.failedFuture(lately.failure);
            CompletableFuture<int[]> mine = new CompletableFuture<>(), reading = primed.putIfAbsent(column, mine);
            if (reading != null) return reading;
            if (primed.size() > MAX_CACHED_COLUMNS) primed.values().removeIf(future -> future.isDone() && future != mine);
            attempt(cubeX, cubeZ, column, mine, 0);
            return mine;
        }

        private void attempt(int cubeX, int cubeZ, long column, CompletableFuture<int[]> into, int tries) {
            if (isClosing.getAsBoolean() || into.isCancelled()) {
                primed.remove(column, into);
                into.cancel(false);
                return;
            }
            Executor pool = tries == 0 ? ioExecutor : retryScheduler.apply(tries);
            try {
                pool.execute(() -> {
                    if (isClosing.getAsBoolean() || into.isCancelled()) {
                        primed.remove(column, into);
                        into.cancel(false);
                        return;
                    }
                    try {
                        into.complete(baselineReader.apply(cubeX, cubeZ));
                        failed.remove(column);
                    } catch (RuntimeException failure) {
                        if (!isClosing.getAsBoolean() && !into.isCancelled()
                                && tries < maxRetries && transientFailure.test(failure)) {
                            attempt(cubeX, cubeZ, column, into, tries + 1);
                            return;
                        }
                        // Recorded before the entry leaves, so a prime() in between finds the backoff, not a fresh read.
                        giveUp(column, failure);
                        primed.remove(column, into);
                        into.completeExceptionally(failure);
                    } catch (Error error) {
                        primed.remove(column, into);
                        into.completeExceptionally(error);
                        throw error;
                    }
                });
            } catch (RejectedExecutionException rejected) {
                primed.remove(column, into);
                into.cancel(false);
            }
        }

        @Nullable int[] getIfReady(long column) {
            CompletableFuture<int[]> had = primed.get(column);
            return had != null && had.isDone() && !had.isCompletedExceptionally() ? had.getNow(null) : null;
        }

        void recordKnown(long column, int[] tops) {
            if (primed.size() > MAX_CACHED_COLUMNS) primed.values().removeIf(CompletableFuture::isDone);
            failed.remove(column);
            primed.putIfAbsent(column, CompletableFuture.completedFuture(tops));
        }

        /** What was read of a column is no longer so: it is read again when next asked for. */
        void forget(long column) {
            CompletableFuture<int[]> had = primed.remove(column);
            if (had != null) had.cancel(false);
            failed.remove(column);
        }

        void cancelAll() {
            for (CompletableFuture<int[]> future : primed.values()) future.cancel(false);
            primed.clear();
            failed.clear();
        }

        int size() { return primed.size(); }
    }

    /**
     * Drains all pending untouched cube writes (waiting for in-flight workers and executing remaining
     * retries) before closing storage, always closing storage even on drain error and surfacing any
     * persistent shutdown save failure as an {@link IOException}.
     */
    static void finishShutdownDrain(UntouchedStoreQueue<?> untouchedStores, AutoCloseable storageCloser) throws IOException {
        UntouchedStoreQueue.DrainResult drainResult = UntouchedStoreQueue.DrainResult.OK;
        Throwable drainFailure = null;
        Throwable storageFailure = null;
        try {
            drainResult = untouchedStores.drainAll();
        } catch (Throwable failure) {
            drainFailure = failure;
        } finally {
            try {
                storageCloser.close();
            } catch (Throwable failure) {
                storageFailure = failure;
            }
        }
        if (drainFailure != null) {
            if (storageFailure != null) drainFailure.addSuppressed(storageFailure);
            if (drainFailure instanceof IOException io) throw io;
            if (drainFailure instanceof RuntimeException runtime) throw runtime;
            if (drainFailure instanceof Error error) throw error;
            throw new IOException("Unexpected failure draining pending untouched cubes", drainFailure);
        }
        if (!drainResult.ok()) {
            IOException drainError = new IOException(
                    "Could not save " + drainResult.failedCount() + " pending untouched cube(s) before closing storage",
                    drainResult.firstFailure());
            if (storageFailure != null) drainError.addSuppressed(storageFailure);
            throw drainError;
        }
        if (storageFailure != null) {
            if (storageFailure instanceof IOException io) throw io;
            if (storageFailure instanceof Error error) throw error;
            throw new IOException("Failed to close cube storage", storageFailure);
        }
    }

    /**
     * Tracks in-flight async untouched cube serializations on the server thread: {@code cube.dirty} is
     * cleared only after {@code writer} commits, {@link #commitReady()} commits only worker-completed
     * entries and resubmits encode-failed/rejected entries off-thread without ever encoding on the server
     * thread, {@link #tryDrainKeyNow(long)} provides non-blocking reload gating for {@code request()},
     * {@link #drainKey(long)} + {@link #takeReAdoptable(long)} guard synchronous {@code loadNow()}, and
     * {@link #drainAll()} finishes all in-flight encodes and remaining retries on {@code close()} without
     * ever invoking an encoder concurrently with a running worker.
     */
    static final class UntouchedStoreQueue<T> {
        static final int MAX_EVICTED_RETRIES = 3;
        static final long DEFAULT_DRAIN_TIMEOUT_MILLIS = 5_000L;
        static final long INITIAL_RETRY_BACKOFF_NANOS = TimeUnit.SECONDS.toNanos(1);
        static final long MAX_RETRY_BACKOFF_NANOS = TimeUnit.SECONDS.toNanos(30);

        @FunctionalInterface interface Writer<T> { void write(long key, T tag) throws IOException; }
        @FunctionalInterface interface ErrorLogger { void log(long key, Throwable failure); }

        record DrainResult(int failedCount, @Nullable Throwable firstFailure) {
            static final DrainResult OK = new DrainResult(0, null);
            boolean ok() { return failedCount == 0; }
        }

        private static final class Attempt<T> {
            final AtomicBoolean claimed = new AtomicBoolean();
            final CompletableFuture<T> encoded = new CompletableFuture<>();
            boolean handled;
        }

        static final class Entry<T> {
            private final long key;
            private final Cube cube;
            private final boolean owedAnimals;
            private final List<CompoundTag> entities;
            private final Supplier<T> encoder;
            private final Executor workerPool;
            private final Executor serverThread;
            private Attempt<T> attempt = new Attempt<>();
            private T cachedTag;
            private boolean rejected;
            private boolean encodeFailed;
            private boolean writeFailed;
            private int failures;
            private long nextRetryAtNanos;
            private boolean retryScheduled;
            @Nullable private Throwable lastFailure;

            Entry(Cube cube, boolean owedAnimals, List<CompoundTag> entities, Supplier<T> encoder,
                  Executor workerPool, Executor serverThread) {
                this.key = cube.key;
                this.cube = cube;
                this.owedAnimals = owedAnimals;
                this.entities = entities;
                this.encoder = encoder;
                this.workerPool = workerPool;
                this.serverThread = serverThread;
            }

            long key() { return key; }
            Cube cube() { return cube; }
            boolean owedAnimals() { return owedAnimals; }
            List<CompoundTag> entities() { return entities; }
            boolean isWorkerInFlight() { return attempt.claimed.get() && !attempt.encoded.isDone(); }
        }

        private final Long2ObjectOpenHashMap<Entry<T>> pending = new Long2ObjectOpenHashMap<>();
        private final BooleanSupplier isClosed;
        private final LongFunction<Cube> currentCube;
        private final Writer<T> writer;
        private final Predicate<Entry<T>> metadataUnchanged;
        private final ErrorLogger errorLogger;
        private final long drainTimeoutMillis;
        private final LongSupplier clockNanos;
        private final BooleanSupplier isServerThread;

        UntouchedStoreQueue(BooleanSupplier isClosed, LongFunction<Cube> currentCube, Writer<T> writer,
                            Predicate<Entry<T>> metadataUnchanged, ErrorLogger errorLogger) {
            this(isClosed, currentCube, writer, metadataUnchanged, errorLogger, DEFAULT_DRAIN_TIMEOUT_MILLIS, System::nanoTime, () -> true);
        }

        UntouchedStoreQueue(BooleanSupplier isClosed, LongFunction<Cube> currentCube, Writer<T> writer,
                            Predicate<Entry<T>> metadataUnchanged, ErrorLogger errorLogger, long drainTimeoutMillis) {
            this(isClosed, currentCube, writer, metadataUnchanged, errorLogger, drainTimeoutMillis, System::nanoTime, () -> true);
        }

        UntouchedStoreQueue(BooleanSupplier isClosed, LongFunction<Cube> currentCube, Writer<T> writer,
                            Predicate<Entry<T>> metadataUnchanged, ErrorLogger errorLogger, long drainTimeoutMillis,
                            LongSupplier clockNanos) {
            this(isClosed, currentCube, writer, metadataUnchanged, errorLogger, drainTimeoutMillis, clockNanos, () -> true);
        }

        UntouchedStoreQueue(BooleanSupplier isClosed, LongFunction<Cube> currentCube, Writer<T> writer,
                            Predicate<Entry<T>> metadataUnchanged, ErrorLogger errorLogger, long drainTimeoutMillis,
                            LongSupplier clockNanos, BooleanSupplier isServerThread) {
            this.isClosed = isClosed;
            this.currentCube = currentCube;
            this.writer = writer;
            this.metadataUnchanged = metadataUnchanged;
            this.errorLogger = errorLogger;
            this.drainTimeoutMillis = Math.max(1L, drainTimeoutMillis);
            this.clockNanos = Objects.requireNonNull(clockNanos, "clockNanos");
            this.isServerThread = Objects.requireNonNull(isServerThread, "isServerThread");
        }

        private void scheduleRetryBackoff(Entry<T> entry) {
            if (entry.failures < Integer.MAX_VALUE) entry.failures++;
            int shift = Math.min(Math.max(0, entry.failures - 1), 16);
            long delay = Math.min(MAX_RETRY_BACKOFF_NANOS, INITIAL_RETRY_BACKOFF_NANOS << shift);
            entry.nextRetryAtNanos = clockNanos.getAsLong() + delay;
            entry.retryScheduled = true;
        }

        private boolean isRetryDue(Entry<T> entry) {
            return !entry.retryScheduled || (clockNanos.getAsLong() - entry.nextRetryAtNanos >= 0L);
        }

        void enqueue(Cube cube, boolean owedAnimals, List<CompoundTag> entities, Supplier<T> encoder,
                     Executor workerPool, Executor serverThread) {
            Entry<T> existing = pending.get(cube.key);
            if (existing != null && existing.cube == cube
                    && existing.owedAnimals == owedAnimals
                    && Objects.equals(existing.entities, entities)
                    && !existing.encodeFailed && !existing.writeFailed && !existing.rejected) {
                return;
            }
            Entry<T> entry = new Entry<>(cube, owedAnimals, entities, encoder, workerPool, serverThread);
            pending.put(cube.key, entry);
            submitAttempt(entry, entry.attempt);
        }

        private void submitAttempt(Entry<T> entry, Attempt<T> attempt) {
            try {
                entry.workerPool.execute(() -> {
                    if (!attempt.claimed.compareAndSet(false, true)) return;
                    T tag;
                    try {
                        tag = entry.encoder.get();
                    } catch (Throwable failure) {
                        attempt.encoded.completeExceptionally(failure);
                        entry.serverThread.execute(() -> {
                            // MinecraftServer (BlockableEventLoop) runs execute() inline on the caller thread
                            // once stopServer() disables scheduling; leave entry pending for Server thread drain.
                            if (!isServerThread.getAsBoolean()) return;
                            onWorkerFailure(entry, attempt, failure);
                        });
                        return;
                    }
                    attempt.encoded.complete(tag);
                    entry.serverThread.execute(() -> {
                        if (!isServerThread.getAsBoolean()) return;
                        onWorkerSuccess(entry, attempt, tag);
                    });
                });
            } catch (RejectedExecutionException rejected) {
                entry.rejected = true;
                entry.lastFailure = rejected;
                scheduleRetryBackoff(entry);
            }
        }

        private void resubmitOffThread(Entry<T> entry) {
            if (entry.isWorkerInFlight()) return;
            Attempt<T> next = new Attempt<>();
            entry.attempt = next;
            entry.encodeFailed = false;
            entry.rejected = false;
            entry.retryScheduled = false;
            submitAttempt(entry, next);
        }

        void supersede(long key) {
            pending.remove(key);
        }

        boolean hasPending(long key) {
            return pending.containsKey(key);
        }

        private boolean isInvalidated(Entry<T> entry, @Nullable Cube now) {
            return entry.cube.edited || (now != null && now != entry.cube);
        }

        private void onWorkerSuccess(Entry<T> entry, Attempt<T> attempt, T tag) {
            if (entry.attempt != attempt || attempt.handled) return;
            attempt.handled = true;
            entry.cachedTag = tag;
            commit(entry, tag, false);
        }

        private void onWorkerFailure(Entry<T> entry, Attempt<T> attempt, Throwable failure) {
            if (entry.attempt != attempt || attempt.handled) return;
            attempt.handled = true;
            fail(entry, failure, false);
        }

        private void fail(Entry<T> entry, Throwable failure, boolean retainOnFailure) {
            if (pending.get(entry.key) != entry) return;
            entry.lastFailure = failure;
            errorLogger.log(entry.key, failure);
            Cube now = currentCube.apply(entry.key);
            if (isClosed.getAsBoolean() || isInvalidated(entry, now)) {
                pending.remove(entry.key);
                return;
            }
            // Never discard an evicted (or caller-retained) authoritative snapshot when encode retries fail.
            if (retainOnFailure || now == null) {
                entry.encodeFailed = true;
                scheduleRetryBackoff(entry);
                return;
            }
            pending.remove(entry.key);
        }

        /**
         * Attempts to write {@code tag} for {@code entry}. Returns {@code true} only if {@code writer.write()}
         * succeeded or the entry was already invalidated/superseded; returns {@code false} if closed or write failed.
         * Evicted authoritative snapshots are retained in {@code pending} with exponential retry backoff until
         * committed, invalidated, or re-adopted.
         */
        private boolean commit(Entry<T> entry, T tag, boolean retainOnFailure) {
            if (pending.get(entry.key) != entry) return true;
            Cube now = currentCube.apply(entry.key);
            if (isClosed.getAsBoolean()) {
                pending.remove(entry.key);
                entry.lastFailure = new IOException("Cube world closed before saving pending cube " + CubeKey.toString(entry.key));
                return false;
            }
            if (isInvalidated(entry, now)) {
                pending.remove(entry.key);
                return true;
            }
            try {
                writer.write(entry.key, tag);
                pending.remove(entry.key);
                entry.writeFailed = false;
                entry.encodeFailed = false;
                entry.rejected = false;
                entry.retryScheduled = false;
                entry.lastFailure = null;
                if (!entry.cube.edited && (now == null || metadataUnchanged.test(entry))) {
                    entry.cube.dirty = false;
                }
                return true;
            } catch (IOException | RuntimeException failure) {
                entry.lastFailure = failure;
                errorLogger.log(entry.key, failure);
                entry.cachedTag = tag;
                entry.writeFailed = true;
                if (isClosed.getAsBoolean() || isInvalidated(entry, now)) {
                    pending.remove(entry.key);
                    return false;
                }
                // Never discard an evicted (or caller-retained) authoritative snapshot when write retries fail.
                if (retainOnFailure || now == null) {
                    scheduleRetryBackoff(entry);
                    return false;
                }
                pending.remove(entry.key);
                return false;
            }
        }

        /**
         * Server thread ({@code save()}): drops invalidated entries, commits only entries whose worker
         * encoding already finished (plus write-retry entries with a cached tag), and resubmits any
         * encode-failed or rejected entries off-thread without ever calling {@code encoder.get()} on
         * the server thread.
         */
        void commitReady() {
            if (pending.isEmpty()) return;
            List<Entry<T>> snapshot = new ArrayList<>(pending.values());
            for (Entry<T> entry : snapshot) {
                if (pending.get(entry.key) != entry) continue;
                Cube now = currentCube.apply(entry.key);
                if (isClosed.getAsBoolean() || isInvalidated(entry, now)) {
                    pending.remove(entry.key);
                    continue;
                }
                if (entry.writeFailed && entry.cachedTag != null) {
                    if (isRetryDue(entry)) {
                        commit(entry, entry.cachedTag, false);
                    }
                    continue;
                }
                if (entry.encodeFailed || entry.rejected) {
                    if (isRetryDue(entry)) {
                        resubmitOffThread(entry);
                    }
                    continue;
                }
                Attempt<T> attempt = entry.attempt;
                if (!attempt.encoded.isDone()) continue;
                try {
                    T tag = attempt.encoded.get();
                    if (!attempt.handled) {
                        attempt.handled = true;
                        entry.cachedTag = tag;
                        commit(entry, tag, false);
                    }
                } catch (ExecutionException failed) {
                    if (!attempt.handled) {
                        attempt.handled = true;
                        fail(entry, failed.getCause() != null ? failed.getCause() : failed, false);
                        if (pending.get(entry.key) == entry && entry.encodeFailed && isRetryDue(entry)) {
                            resubmitOffThread(entry);
                        }
                    }
                } catch (CancellationException cancelled) {
                    if (!attempt.handled) {
                        attempt.handled = true;
                        fail(entry, cancelled, false);
                        if (pending.get(entry.key) == entry && entry.encodeFailed && isRetryDue(entry)) {
                            resubmitOffThread(entry);
                        }
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    entry.lastFailure = interrupted;
                    errorLogger.log(entry.key, interrupted);
                }
            }
        }

        /**
         * Non-blocking reload check for async {@code request()}: returns {@code true} if nothing is pending
         * (or invalidated), or if an already-encoded snapshot committed cleanly to {@code writer}. Returns
         * {@code false} without blocking or encoding on the server thread if encoding is still in flight or
         * writing failed, so the caller defers reload instead of reading stale storage.
         */
        boolean tryDrainKeyNow(long key) {
            Entry<T> entry = pending.get(key);
            if (entry == null) return true;
            Cube now = currentCube.apply(key);
            if (isClosed.getAsBoolean()) {
                pending.remove(key);
                return false;
            }
            if (isInvalidated(entry, now)) {
                pending.remove(key);
                return true;
            }
            if (entry.writeFailed && entry.cachedTag != null) {
                if (!isRetryDue(entry)) return false;
                return commit(entry, entry.cachedTag, false);
            }
            if (entry.encodeFailed || entry.rejected) {
                if (isRetryDue(entry)) {
                    resubmitOffThread(entry);
                }
                return false;
            }
            Attempt<T> attempt = entry.attempt;
            if (!attempt.encoded.isDone()) return false;
            try {
                T tag = attempt.encoded.get();
                attempt.handled = true;
                entry.cachedTag = tag;
                return commit(entry, tag, false);
            } catch (ExecutionException failed) {
                if (!attempt.handled) {
                    attempt.handled = true;
                    fail(entry, failed.getCause() != null ? failed.getCause() : failed, false);
                    if (pending.get(key) == entry && entry.encodeFailed && isRetryDue(entry)) {
                        resubmitOffThread(entry);
                    }
                }
                return false;
            } catch (CancellationException cancelled) {
                if (!attempt.handled) {
                    attempt.handled = true;
                    fail(entry, cancelled, false);
                    if (pending.get(key) == entry && entry.encodeFailed && isRetryDue(entry)) {
                        resubmitOffThread(entry);
                    }
                }
                return false;
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                entry.lastFailure = interrupted;
                errorLogger.log(entry.key, interrupted);
                return false;
            }
        }

        /**
         * Blocking drain for synchronous {@code loadNow()}: returns {@code true} ONLY when nothing is pending
         * (or invalidated) or the pending snapshot committed cleanly to {@code writer}. When {@code false} is
         * returned, the pending snapshot remains authoritative and callers must call {@link #takeReAdoptable(long)}
         * rather than reading stale storage.
         */
        boolean drainKey(long key) {
            Entry<T> entry = pending.get(key);
            if (entry == null) return true;
            Cube now = currentCube.apply(key);
            if (isClosed.getAsBoolean()) {
                pending.remove(key);
                return false;
            }
            if (isInvalidated(entry, now)) {
                pending.remove(key);
                return true;
            }
            return drainEntryOnce(entry, true);
        }

        /**
         * If {@code key} still has an authoritative pending snapshot that is NOT currently being encoded on
         * a worker thread, removes it from {@code pending}, marks its cube dirty, and returns it for direct
         * re-adoption into {@code cubes}. Returns {@code null} if a worker encode is still in flight or closed.
         */
        @Nullable Entry<T> takeReAdoptable(long key) {
            if (isClosed.getAsBoolean()) return null;
            Entry<T> entry = pending.get(key);
            if (entry == null || entry.isWorkerInFlight()) return null;
            pending.remove(key);
            entry.cube.modified = true;
            entry.cube.dirty = true;
            return entry;
        }

        /**
         * Blocking drain for {@code close()}: finishes all pending untouched entries (waiting for in-flight
         * worker encodes without concurrent encoding and executing remaining write/encode retries) before
         * storage is closed, returning the count and first cause of any entries that still could not be saved.
         */
        DrainResult drainAll() {
            if (pending.isEmpty()) return DrainResult.OK;
            int failedCount = 0;
            Throwable firstFailure = null;
            // Drain non-in-flight entries first so in-flight worker encodes can finish concurrently.
            List<Entry<T>> firstPass = new ArrayList<>(pending.values());
            List<Entry<T>> deferred = new ArrayList<>();
            for (Entry<T> entry : firstPass) {
                if (pending.get(entry.key) != entry) continue;
                if (entry.isWorkerInFlight()) {
                    deferred.add(entry);
                    continue;
                }
                if (!drainEntryWithRetries(entry)) {
                    failedCount++;
                    if (firstFailure == null) firstFailure = entry.lastFailure;
                }
            }
            for (Entry<T> entry : deferred) {
                if (pending.get(entry.key) != entry) continue;
                if (!drainEntryWithRetries(entry)) {
                    failedCount++;
                    if (firstFailure == null) firstFailure = entry.lastFailure;
                }
            }
            return new DrainResult(failedCount, firstFailure);
        }

        private boolean drainEntryWithRetries(Entry<T> entry) {
            if (pending.get(entry.key) != entry) return true;
            Cube now = currentCube.apply(entry.key);
            if (isClosed.getAsBoolean()) {
                pending.remove(entry.key);
                entry.lastFailure = new IOException("Cube world closed before saving pending cube " + CubeKey.toString(entry.key));
                return false;
            }
            if (isInvalidated(entry, now)) {
                pending.remove(entry.key);
                return true;
            }
            boolean alreadyFailed = entry.writeFailed || entry.encodeFailed || entry.rejected;
            if (drainEntryOnce(entry, false)) return true;
            int remainingRetries = alreadyFailed ? MAX_EVICTED_RETRIES - 1 : MAX_EVICTED_RETRIES;
            while (pending.get(entry.key) == entry && !entry.isWorkerInFlight() && remainingRetries-- > 0) {
                if (entry.writeFailed && entry.cachedTag != null) {
                    if (commit(entry, entry.cachedTag, false)) return true;
                } else if (entry.encodeFailed || entry.rejected) {
                    if (retryEncodeSync(entry, false)) return true;
                } else {
                    break;
                }
            }
            return false;
        }

        private boolean retryEncodeSync(Entry<T> entry, boolean retainOnFailure) {
            try {
                T tag = entry.encoder.get();
                entry.encodeFailed = false;
                entry.rejected = false;
                entry.cachedTag = tag;
                return commit(entry, tag, retainOnFailure);
            } catch (Throwable failure) {
                fail(entry, failure, retainOnFailure);
                return false;
            }
        }

        private boolean drainEntryOnce(Entry<T> entry, boolean retainOnFailure) {
            if (pending.get(entry.key) != entry) return true;
            if (entry.writeFailed && entry.cachedTag != null) {
                return commit(entry, entry.cachedTag, retainOnFailure);
            }
            if (entry.encodeFailed) {
                return retryEncodeSync(entry, retainOnFailure);
            }
            Attempt<T> attempt = entry.attempt;
            if (attempt.claimed.compareAndSet(false, true)) {
                try {
                    T tag = entry.encoder.get();
                    entry.rejected = false;
                    entry.cachedTag = tag;
                    attempt.encoded.complete(tag);
                    attempt.handled = true;
                    return commit(entry, tag, retainOnFailure);
                } catch (Throwable failure) {
                    attempt.encoded.completeExceptionally(failure);
                    attempt.handled = true;
                    fail(entry, failure, retainOnFailure);
                    return false;
                }
            }
            // Already claimed by a worker: wait for its future and NEVER invoke entry.encoder.get() concurrently.
            try {
                T tag = attempt.encoded.get(drainTimeoutMillis, TimeUnit.MILLISECONDS);
                attempt.handled = true;
                entry.cachedTag = tag;
                return commit(entry, tag, retainOnFailure);
            } catch (ExecutionException failed) {
                Throwable cause = failed.getCause() != null ? failed.getCause() : failed;
                if (!attempt.handled) {
                    attempt.handled = true;
                    fail(entry, cause, retainOnFailure);
                } else {
                    entry.lastFailure = cause;
                }
                return false;
            } catch (TimeoutException timedOut) {
                // Worker is still encoding the same PalettedContainer: leave entry pending/dirty instead of concurrent encode.
                entry.lastFailure = timedOut;
                errorLogger.log(entry.key, timedOut);
                return false;
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                entry.lastFailure = interrupted;
                errorLogger.log(entry.key, interrupted);
                return false;
            } catch (CancellationException cancelled) {
                if (!attempt.handled) {
                    attempt.handled = true;
                    fail(entry, cancelled, retainOnFailure);
                } else {
                    entry.lastFailure = cancelled;
                }
                return false;
            }
        }

        int pendingCount() { return pending.size(); }
    }
}
