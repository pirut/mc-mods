package io.github.pirut.axismundi.gen;

import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisMundi;
import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.axismundi.mixin.ChunkMapInvoker;
import io.github.pirut.axismundi.mixin.ServerChunkCacheAccessor;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.shorts.ShortList;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkLevel;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.server.level.ChunkTaskPriorityQueueSorter;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.thread.BlockableEventLoop;
import net.minecraft.util.thread.ProcessorHandle;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.ticks.ProtoChunkTicks;
import net.minecraft.world.ticks.SavedTick;

/**
 * Extracts immutable {@link SourceColumnSnapshot}s from Axis Mundi's hidden vanilla source levels
 * ({@code minecraft:the_nether}, {@code minecraft:overworld}, {@code minecraft:the_end}) while
 * enforcing every safety, concurrency, and streaming invariant:
 * <ul>
 *   <li><b>N1 (Never FULL):</b> Uses raw level-34 ({@link ChunkLevel#byStatus}{@code (ChunkStatus.FEATURES)})
 *       {@link DistanceManager#addTicket} leases (never {@code addRegionTicket}) and explicitly schedules
 *       {@link ChunkStatus#FEATURES} on all 9 chunks of the 3x3 neighborhood.</li>
 *   <li><b>N2 (Bounded leases):</b> Reference-counts level-34 tickets per chunk on the server thread,
 *       retains a bounded rolling LRU window (strictly level 34, never 33/FULL) to reuse neighbor work
 *       across adjacent frontier columns (S10), expires idle retained leases, and releases every ticket on
 *       {@link #close()} before vanilla drains source levels.</li>
 *   <li><b>N3 (Deadlock-free):</b> Per-level admission queues with batched updates; worker threads block
 *       outside the server thread, while server-thread callers pump {@code mainThreadExecutor.managedBlock}.</li>
 *   <li><b>S3 (Worldgen-serialized capture):</b> Captures each detached {@link SourceColumnSnapshot} on
 *       the source level's {@code worldgenMailbox} while all 9 level-34 leases remain held, preventing races
 *       with distant {@code FEATURES} tasks mutating shared {@code StructureStart} pieces.</li>
 *   <li><b>S4 (Caller-owned futures):</b> {@link #requestSnapshot} returns a per-caller {@code copy()} of
 *       the shared promise so cancelling one caller never cancels other callers or leaks {@code inFlight} entries.</li>
 * </ul>
 */
public final class SourceLayerExtractor {
    /** Raw ChunkLevel for ChunkStatus.FEATURES in MC 1.21.1 (= 34, strictly > 33 FULL). */
    public static final int FEATURE_TICKET_LEVEL = ChunkLevel.byStatus(ChunkStatus.FEATURES);

    /** Non-expiring raw ticket type for temporary source-layer FEATURES leases (explicitly removed on release/close). */
    private static final TicketType<ChunkPos> SOURCE_GEN_TICKET =
            TicketType.create("axismundi_source_gen", Comparator.comparingLong(ChunkPos::toLong));

    /** Max concurrent in-flight 3x3 column extractions per source level (S10). */
    private static final int MAX_ACTIVE_PER_LEVEL = 8;
    /** Max concurrent slots usable by background prefetch when demandQueue is empty (reserves headroom for demand). */
    private static final int MAX_ACTIVE_PREFETCH = 6;
    /** Cap on queued low-priority prefetch entries per source level (dropped automatically when players move away). */
    private static final int MAX_PREFETCH_QUEUE_PER_LEVEL = 48;
    /** Bounded rolling LRU cache of level-34 source tickets per level so adjacent columns reuse neighbors (S10). */
    private static final int RETAINED_LEASE_CAPACITY = 128;
    /** Idle duration after which retained level-34 leases are released automatically. */
    private static final long IDLE_RETENTION_NANOS = TimeUnit.SECONDS.toNanos(5);
    /** Bounded LRU snapshot cache shared across all vertical cubes of a column (>=1024 avoids radius-12 band thrash). */
    private static final int CACHE_CAPACITY = 1024;

    static {
        if (FEATURE_TICKET_LEVEL <= 33) {
            throw new IllegalStateException("Expected ChunkStatus.FEATURES ticket level > 33 (FULL), got " + FEATURE_TICKET_LEVEL);
        }
    }

    /**
     * N4: Scans {@code desiredColumns} (ordered by true distance) and promotes up to {@code maxMatches}
     * actual matching entries already waiting in {@code demandQueue} to the front of {@code demandQueue},
     * preserving their nearest-first order. Applying the cap to actual matches ensures cached prefix
     * entries never hide outstanding demand matches farther down the list.
     */
    public static <T> boolean promoteMatchingDemand(
            ArrayDeque<T> demandQueue,
            List<ChunkPos> desiredColumns,
            int maxMatches,
            java.util.function.Function<T, ChunkPos> posOf) {
        if (demandQueue.isEmpty() || desiredColumns.isEmpty() || maxMatches <= 0) {
            return false;
        }
        List<T> promoted = null;
        for (ChunkPos pos : desiredColumns) {
            if (promoted != null && promoted.size() >= maxMatches) {
                break;
            }
            for (Iterator<T> it = demandQueue.iterator(); it.hasNext(); ) {
                T entry = it.next();
                if (pos.equals(posOf.apply(entry))) {
                    it.remove();
                    if (promoted == null) promoted = new ArrayList<>(Math.min(maxMatches, 8));
                    promoted.add(entry);
                    break;
                }
            }
        }
        if (promoted == null) {
            return false;
        }
        for (int i = promoted.size() - 1; i >= 0; i--) {
            demandQueue.addFirst(promoted.get(i));
        }
        return true;
    }

    public record ColumnKey(AxisBands.Band band, int chunkX, int chunkZ) {}

    private final MinecraftServer server;
    private final ConcurrentHashMap<AxisBands.Band, LevelChannel> channels = new ConcurrentHashMap<>();
    private static final long DEFAULT_FAILURE_TTL_NANOS = TimeUnit.SECONDS.toNanos(4);
    private static final int MAX_RECENT_FAILURES = 1024;

    private record FailedExtraction(Throwable cause, long expiresAtNanos) {}

    private final ConcurrentHashMap<ColumnKey, CompletableFuture<SourceColumnSnapshot>> inFlight = new ConcurrentHashMap<>();
    /** Bounded short-lived failure memory so CubePending wakeups observe real async failures instead of looping (S1). */
    private final ConcurrentHashMap<ColumnKey, FailedExtraction> recentFailures = new ConcurrentHashMap<>();
    private volatile long failureTtlNanos = DEFAULT_FAILURE_TTL_NANOS;
    private final AtomicLong syncPrefetchCalls = new AtomicLong();
    @Nullable private volatile Function<ColumnKey, Throwable> testFailureHook;
    @Nullable private volatile Function<ColumnKey, CompletableFuture<Void>> testGateHook;
    private final Map<ColumnKey, SourceColumnSnapshot> cache = Collections.synchronizedMap(
            new LinkedHashMap<>(CACHE_CAPACITY + 1, 0.75F, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<ColumnKey, SourceColumnSnapshot> eldest) {
                    return size() > CACHE_CAPACITY;
                }
            });

    private volatile boolean closed;
    private volatile boolean channelsClosedOnServerThread;
    @Nullable private volatile String lastCaptureThreadName;

    public SourceLayerExtractor(MinecraftServer server) {
        this.server = server;
    }

    /** Lazily resolves the source level channel; handles arbitrary {@code createLevels} ordering. */
    @Nullable
    private LevelChannel channelFor(AxisBands.Band band) {
        if (!band.isSourceLayer()) return null;
        LevelChannel existing = channels.get(band);
        if (existing != null) return existing;
        ServerLevel source = AxisWorlds.sourceLevel(server, band);
        if (source == null) return null;
        return channels.computeIfAbsent(band, b -> new LevelChannel(b, source));
    }

    public boolean isClosed() {
        return closed;
    }

    /** Diagnostic: name of the thread that most recently executed {@code captureSnapshot} (verifies S3). */
    @Nullable
    public String lastCaptureThreadName() {
        return lastCaptureThreadName;
    }

    /** Returns a cached snapshot if already extracted, without triggering generation. */
    @Nullable
    public SourceColumnSnapshot getCached(AxisBands.Band band, int chunkX, int chunkZ) {
        return cache.get(new ColumnKey(band, chunkX, chunkZ));
    }

    /** Clears the in-memory snapshot LRU cache (useful for cold-cache tests/benchmarks). */
    public void clearCache() {
        cache.clear();
        recentFailures.clear();
    }

    /** Returns a recent non-expired async extraction failure for this column, or null if none/expired. */
    @Nullable
    public Throwable recentFailure(AxisBands.Band band, int chunkX, int chunkZ) {
        if (band == null || !band.isSourceLayer()) return null;
        return recentFailure(new ColumnKey(band, chunkX, chunkZ));
    }

    @Nullable
    private Throwable recentFailure(ColumnKey key) {
        FailedExtraction entry = recentFailures.get(key);
        if (entry == null) return null;
        if (System.nanoTime() < entry.expiresAtNanos()) {
            return entry.cause();
        }
        recentFailures.remove(key, entry);
        return null;
    }

    private void recordRecentFailure(ColumnKey key, Throwable cause) {
        if (closed || cause instanceof CancellationException) return;
        long now = System.nanoTime();
        if (recentFailures.size() >= MAX_RECENT_FAILURES) {
            recentFailures.entrySet().removeIf(e -> now >= e.getValue().expiresAtNanos());
            if (recentFailures.size() >= MAX_RECENT_FAILURES) {
                recentFailures.clear();
            }
        }
        recentFailures.put(key, new FailedExtraction(cause, now + failureTtlNanos));
    }

    /** Total {@link #syncPrefetch} submissions observed (for diagnostics and tests). */
    public long syncPrefetchCount() {
        return syncPrefetchCalls.get();
    }

    /** Test-only hook: overrides failure memory TTL. */
    public void setFailureTtlNanosForTest(long ttlNanos) {
        this.failureTtlNanos = Math.max(1L, ttlNanos);
    }

    /** Test-only hook: injects an async extraction failure on the source worldgen mailbox for matching columns. */
    public void setTestFailureHook(@Nullable Function<ColumnKey, Throwable> hook) {
        this.testFailureHook = hook;
    }

    /** Test-only hook: holds snapshot completion non-blockingly until the returned future completes. */
    public void setTestGateHook(@Nullable Function<ColumnKey, CompletableFuture<Void>> hook) {
        this.testGateHook = hook;
    }

    /** Seeds a detached snapshot into the in-memory LRU cache (used by deterministic integration fixtures). */
    /** Non-blocking cache peek (returns {@code null} if the source column is not already extracted). */
    @Nullable
    public SourceColumnSnapshot getCachedSnapshot(AxisBands.Band band, int chunkX, int chunkZ) {
        if (band == null || !band.isSourceLayer()) return null;
        return cache.get(new ColumnKey(band, chunkX, chunkZ));
    }

    public void seedCachedSnapshot(SourceColumnSnapshot snapshot) {
        if (closed || snapshot == null) return;
        ColumnKey key = new ColumnKey(snapshot.band(), snapshot.chunkX(), snapshot.chunkZ());
        recentFailures.remove(key);
        cache.put(key, snapshot);
    }

    /**
     * Synchronous snapshot retrieval safe on BOTH worker threads and the server thread (N3).
     * Never calls {@code future.join()} on the server thread; pumps {@code mainThreadProcessor.managedBlock} instead.
     */
    @Nullable
    public SourceColumnSnapshot getSnapshot(AxisBands.Band band, int chunkX, int chunkZ) {
        if (closed || !band.isSourceLayer()) return null;
        ColumnKey key = new ColumnKey(band, chunkX, chunkZ);
        SourceColumnSnapshot cached = cache.get(key);
        if (cached != null) return cached;

        boolean onServerThread = server.isSameThread();
        boolean priority = onServerThread || isSyncCubeWorker();
        CompletableFuture<SourceColumnSnapshot> future = requestSnapshot(band, chunkX, chunkZ, priority);
        if (onServerThread) {
            LevelChannel channel = channelFor(band);
            if (channel == null) return null;
            BlockableEventLoop<Runnable> loop = ((ChunkMapInvoker) channel.level.getChunkSource().chunkMap).axismundi$mainThreadExecutor();
            loop.managedBlock(() -> future.isDone() || closed);
            if (closed && !future.isDone()) return null;
        }
        try {
            return future.join();
        } catch (CancellationException cancelled) {
            return null;
        } catch (CompletionException completion) {
            if (closed || completion.getCause() instanceof CancellationException) {
                return null;
            }
            throw completion;
        }
    }

    /**
     * Asynchronous, non-blocking snapshot request coalesced by {@link ColumnKey}.
     * Always returns a caller-owned {@link CompletableFuture} copy so cancelling it never cancels
     * other callers' futures or strands entries in {@code inFlight} (S4).
     */
    private static boolean isSyncCubeWorker() {
        return Thread.currentThread().getName().startsWith("Cube sync worker");
    }

    public CompletableFuture<SourceColumnSnapshot> requestSnapshot(AxisBands.Band band, int chunkX, int chunkZ) {
        return requestSnapshot(band, chunkX, chunkZ, server.isSameThread() || isSyncCubeWorker());
    }

    private CompletableFuture<SourceColumnSnapshot> requestSnapshot(
            AxisBands.Band band, int chunkX, int chunkZ, boolean priority) {
        if (closed || !band.isSourceLayer()) {
            return CompletableFuture.failedFuture(new CancellationException("SourceLayerExtractor closed or invalid band"));
        }
        ColumnKey key = new ColumnKey(band, chunkX, chunkZ);
        SourceColumnSnapshot cached = cache.get(key);
        if (cached != null) {
            return CompletableFuture.completedFuture(cached);
        }
        CompletableFuture<SourceColumnSnapshot> existing = inFlight.get(key);
        if (existing != null) {
            // S1 + S4: An in-flight retry takes precedence over recent failure memory; return caller-owned view.
            return existing.copy();
        }
        Throwable recent = recentFailure(key);
        if (recent != null) {
            return CompletableFuture.failedFuture(recent);
        }

        LevelChannel channel = channelFor(band);
        if (channel == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("Missing source level for band " + band));
        }

        CompletableFuture<SourceColumnSnapshot> created = new CompletableFuture<>();
        CompletableFuture<SourceColumnSnapshot> raced = inFlight.putIfAbsent(key, created);
        if (raced != null) {
            // S4: Caller-owned view so cancellation is strictly isolated to this caller.
            return raced.copy();
        }
        if (closed) {
            inFlight.remove(key, created);
            created.completeExceptionally(new CancellationException("SourceLayerExtractor closed"));
            return created.copy();
        }

        ExtractionRequest request = new ExtractionRequest(key, created, priority, false);
        channel.enqueue(request);
        // S4: Caller-owned view so cancelling the returned future never cancels the shared promise.
        return created.copy();
    }

    /**
     * Enqueues a low-priority batch of frontier columns to warm the snapshot cache and rolling
     * level-34 lease window ahead of moving players or arrival points (S10).
     */
    public void prefetchBatch(AxisBands.Band band, List<ChunkPos> columns) {
        syncPrefetch(band, columns);
    }

    /**
     * Replaces the unstarted prefetch queue for {@code band} with {@code desiredColumns} (in priority
     * order), strictly keeping prefetches separate from {@code demandQueue} so on-demand requests
     * always run first, and automatically dropping any previously queued prefetches that no player
     * is near any more (S10).
     */
    public void syncPrefetch(AxisBands.Band band, List<ChunkPos> desiredColumns) {
        if (closed || !band.isSourceLayer()) return;
        syncPrefetchCalls.incrementAndGet();
        if (desiredColumns.isEmpty()) {
            LevelChannel existing = channels.get(band);
            if (existing == null) return;
            Runnable clearTask = existing::clearPrefetchOnServerThread;
            if (server.isSameThread()) {
                clearTask.run();
            } else {
                existing.mainLoop.execute(clearTask);
            }
            return;
        }
        LevelChannel channel = channelFor(band);
        if (channel == null) return;
        List<ChunkPos> copy = new ArrayList<>(desiredColumns);
        Runnable task = () -> channel.replacePrefetchOnServerThread(copy);
        if (server.isSameThread()) {
            task.run();
        } else {
            channel.mainLoop.execute(task);
        }
    }

    /** Releases retained rolling level-34 leases on any source level that has been idle (server thread). */
    public void tickIdleRetention() {
        if (closed || !server.isSameThread()) return;
        long now = System.nanoTime();
        for (LevelChannel ch : channels.values()) {
            ch.evictIfIdleOnServerThread(now);
        }
    }

    /** Explicitly drops all rolling retained level-34 leases (useful for idle cleanup or tests). */
    public void releaseRetainedLeases() {
        Runnable release = () -> {
            for (LevelChannel ch : channels.values()) {
                ch.releaseAllRetainedOnServerThread();
            }
        };
        if (server.isSameThread()) {
            release.run();
        } else {
            server.execute(release);
        }
    }

    /** Returns the number of chunks currently held by actively executing extraction requests. */
    public int activeLeaseCount() {
        int total = 0;
        for (LevelChannel ch : channels.values()) {
            total += ch.activeLeaseRefCounts.size();
        }
        return total;
    }

    /** Returns the total number of level-34 tickets held across active requests and the rolling LRU cache. */
    public int totalHeldLeaseCount() {
        int total = 0;
        for (LevelChannel ch : channels.values()) {
            total += ch.leaseRefCounts.size();
        }
        return total;
    }

    /**
     * Closes admission, wakes all waiting callers immediately, drains in-flight FEATURES and worldgen
     * capture tasks, and releases every level-34 lease on the server thread BEFORE vanilla drains and
     * saves the source levels (N2, N3, S3).
     */
    public void close() {
        close(System.nanoTime() + TimeUnit.SECONDS.toNanos(10));
    }

    /** Closes extraction within a single shared shutdown deadline ({@code overallDeadlineNanos}). */
    public void close(long overallDeadlineNanos) {
        boolean firstClose = !closed;
        closed = true;

        CancellationException stopEx = new CancellationException("Server stopping");
        if (firstClose || !inFlight.isEmpty()) {
            for (Map.Entry<ColumnKey, CompletableFuture<SourceColumnSnapshot>> entry : inFlight.entrySet()) {
                entry.getValue().completeExceptionally(stopEx);
            }
            inFlight.clear();
        }
        recentFailures.clear();

        Runnable releaseAll = () -> {
            if (channelsClosedOnServerThread) return;
            channelsClosedOnServerThread = true;
            for (LevelChannel channel : channels.values()) {
                try {
                    channel.closeOnServerThread(stopEx, overallDeadlineNanos);
                } catch (Throwable t) {
                    AxisMundi.LOGGER.error("Error closing SourceLayerExtractor channel {}", channel.band, t);
                }
            }
        };
        if (server.isSameThread()) {
            releaseAll.run();
        } else if (firstClose) {
            server.execute(releaseAll);
        }
        cache.clear();
    }

    private static final class ExtractionRequest {
        final ColumnKey key;
        final CompletableFuture<SourceColumnSnapshot> promise;
        final boolean priority;
        final boolean prefetch;
        boolean leasesAcquired;
        boolean leasesReleased;
        @Nullable CompletableFuture<Void> barrierFuture;
        @Nullable CompletableFuture<SourceColumnSnapshot> captureFuture;

        ExtractionRequest(
                ColumnKey key,
                CompletableFuture<SourceColumnSnapshot> promise,
                boolean priority,
                boolean prefetch) {
            this.key = key;
            this.promise = promise;
            this.priority = priority;
            this.prefetch = prefetch;
        }
    }

    /** Per-source-level admission queues, server-thread lease ref-counter, rolling LRU cache, and 3x3 FEATURES coordinator. */
    private final class LevelChannel {
        final AxisBands.Band band;
        final ServerLevel level;
        final BlockableEventLoop<Runnable> mainLoop;
        final ProcessorHandle<ChunkTaskPriorityQueueSorter.Message<Runnable>> worldgenMailbox;

        /** Server-thread only: total refcount per chunkPos long (active requests + 1 if in retainedLeases). */
        final Long2IntOpenHashMap leaseRefCounts = new Long2IntOpenHashMap();
        /** Server-thread only: refcount per chunkPos long for currently active in-flight requests. */
        final Long2IntOpenHashMap activeLeaseRefCounts = new Long2IntOpenHashMap();
        /** Server-thread only: bounded LRU window of retained level-34 chunks for neighbor reuse (S10). */
        final LinkedHashMap<Long, Boolean> retainedLeases = new LinkedHashMap<>(RETAINED_LEASE_CAPACITY + 16, 0.75F, true);

        /** Server-thread only: non-blocking on-demand admission queue (N3). */
        final ArrayDeque<ExtractionRequest> demandQueue = new ArrayDeque<>();
        /** Server-thread only: low-priority directional prefetch queue (S10). */
        final ArrayDeque<ChunkPos> prefetchQueue = new ArrayDeque<>();
        /** Server-thread only: requests currently holding 9 active leases (awaiting FEATURES or worldgen capture). */
        final List<ExtractionRequest> activeRequests = new ArrayList<>();

        long lastActivityNanos = System.nanoTime();

        LevelChannel(AxisBands.Band band, ServerLevel level) {
            this.band = band;
            this.level = level;
            ChunkMapInvoker invoker = (ChunkMapInvoker) level.getChunkSource().chunkMap;
            this.mainLoop = invoker.axismundi$mainThreadExecutor();
            this.worldgenMailbox = invoker.axismundi$worldgenMailbox();
        }

        void enqueue(ExtractionRequest request) {
            Runnable submit = () -> {
                if (closed) {
                    failAndCleanup(request, new CancellationException("SourceLayerExtractor closed"));
                    return;
                }
                lastActivityNanos = System.nanoTime();
                if (request.priority) {
                    // Priority (server-thread sync loadNow) starts immediately to prevent stalls.
                    startBatch(List.of(request));
                } else {
                    demandQueue.addLast(request);
                    pumpQueue();
                }
            };
            if (server.isSameThread()) {
                submit.run();
            } else {
                mainLoop.execute(submit);
            }
        }

        void clearPrefetchOnServerThread() {
            prefetchQueue.clear();
        }

        void replacePrefetchOnServerThread(List<ChunkPos> desiredColumns) {
            if (closed) return;
            // N4: Admit nearest columns first. Scan desiredColumns in true-distance order and promote up to
            // MAX_DEMAND_PROMOTIONS *actual matches* already sitting in demandQueue (so cached prefix entries
            // never hide outstanding matches), then populate prefetchQueue strictly nearest-first up to cap.
            boolean changed = !demandQueue.isEmpty() && !desiredColumns.isEmpty()
                    && promoteMatchingDemand(demandQueue, desiredColumns, 8, r -> new ChunkPos(r.key.chunkX(), r.key.chunkZ()));

            // Replace unstarted prefetch coordinates without touching inFlight promises,
            // automatically dropping any stale prefetches that no player is near any more.
            prefetchQueue.clear();
            for (ChunkPos pos : desiredColumns) {
                if (prefetchQueue.size() >= MAX_PREFETCH_QUEUE_PER_LEVEL) break;
                ColumnKey key = new ColumnKey(band, pos.x, pos.z);
                if (cache.containsKey(key) || inFlight.containsKey(key)) continue;
                prefetchQueue.addLast(pos);
                changed = true;
            }
            if (changed) {
                lastActivityNanos = System.nanoTime();
                pumpQueue();
            }
        }

        private void pumpQueue() {
            if (closed) return;
            List<ExtractionRequest> batch = null;
            int slots = MAX_ACTIVE_PER_LEVEL - activeRequests.size();
            while (slots > 0 && !demandQueue.isEmpty()) {
                ExtractionRequest next = demandQueue.pollFirst();
                if (next == null) break;
                if (next.promise.isDone()) {
                    // S4: Never strand completed/cancelled entries in inFlight.
                    inFlight.remove(next.key, next.promise);
                    continue;
                }
                if (batch == null) batch = new ArrayList<>(Math.min(slots, 8));
                batch.add(next);
                slots--;
            }
            int prefetchSlots = demandQueue.isEmpty()
                    ? Math.min(slots, MAX_ACTIVE_PREFETCH - (activeRequests.size() + (batch == null ? 0 : batch.size())))
                    : 0;
            while (prefetchSlots > 0 && !prefetchQueue.isEmpty()) {
                ChunkPos pos = prefetchQueue.pollFirst();
                if (pos == null) break;
                ColumnKey key = new ColumnKey(band, pos.x, pos.z);
                if (cache.containsKey(key) || inFlight.containsKey(key)) continue;
                CompletableFuture<SourceColumnSnapshot> created = new CompletableFuture<>();
                if (inFlight.putIfAbsent(key, created) != null) continue;
                if (closed) {
                    inFlight.remove(key, created);
                    created.completeExceptionally(new CancellationException("SourceLayerExtractor closed"));
                    break;
                }
                if (batch == null) batch = new ArrayList<>(Math.min(prefetchSlots, 8));
                batch.add(new ExtractionRequest(key, created, false, true));
                prefetchSlots--;
            }
            if (batch != null && !batch.isEmpty()) {
                startBatch(batch);
            }
        }

        private void acquireNineLeasesDeferred(ExtractionRequest request) {
            if (request.leasesAcquired) return;
            ServerChunkCache chunkSource = level.getChunkSource();
            DistanceManager dm = ((ServerChunkCacheAccessor) chunkSource).axismundi$distanceManager();
            int cx = request.key.chunkX();
            int cz = request.key.chunkZ();
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    ChunkPos pos = new ChunkPos(cx + dx, cz + dz);
                    long k = pos.toLong();
                    activeLeaseRefCounts.addTo(k, 1);
                    int prev = leaseRefCounts.get(k);
                    leaseRefCounts.put(k, prev + 1);
                    if (prev == 0) {
                        // N1: Raw level-34 ticket (NOT addRegionTicket, which interprets level as radius!)
                        dm.addTicket(SOURCE_GEN_TICKET, pos, FEATURE_TICKET_LEVEL, pos);
                    }
                }
            }
            request.leasesAcquired = true;
        }

        private void releaseNineActiveLeases(ExtractionRequest request, boolean retainInWindow) {
            if (!request.leasesAcquired || request.leasesReleased) return;
            request.leasesReleased = true;
            ServerChunkCache chunkSource = level.getChunkSource();
            DistanceManager dm = ((ServerChunkCacheAccessor) chunkSource).axismundi$distanceManager();
            int cx = request.key.chunkX();
            int cz = request.key.chunkZ();
            boolean removedAny = false;

            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    ChunkPos pos = new ChunkPos(cx + dx, cz + dz);
                    long k = pos.toLong();
                    if (retainInWindow && !closed) {
                        Long boxed = k;
                        if (retainedLeases.get(boxed) == null) {
                            retainedLeases.put(boxed, Boolean.TRUE);
                            leaseRefCounts.addTo(k, 1);
                        }
                    }
                    int activeCur = activeLeaseRefCounts.get(k);
                    if (activeCur <= 1) {
                        activeLeaseRefCounts.remove(k);
                    } else {
                        activeLeaseRefCounts.put(k, activeCur - 1);
                    }
                    if (decrementTotalLease(dm, k)) {
                        removedAny = true;
                    }
                }
            }

            if (retainedLeases.size() > RETAINED_LEASE_CAPACITY) {
                Iterator<Map.Entry<Long, Boolean>> it = retainedLeases.entrySet().iterator();
                while (retainedLeases.size() > RETAINED_LEASE_CAPACITY && it.hasNext()) {
                    long evicted = it.next().getKey();
                    it.remove();
                    if (decrementTotalLease(dm, evicted)) {
                        removedAny = true;
                    }
                }
            }

            if (removedAny) {
                ((ServerChunkCacheAccessor) chunkSource).axismundi$runDistanceManagerUpdates();
            }
        }

        private boolean decrementTotalLease(DistanceManager dm, long k) {
            int cur = leaseRefCounts.get(k);
            if (cur <= 1) {
                leaseRefCounts.remove(k);
                ChunkPos pos = new ChunkPos(k);
                dm.removeTicket(SOURCE_GEN_TICKET, pos, FEATURE_TICKET_LEVEL, pos);
                return true;
            }
            leaseRefCounts.put(k, cur - 1);
            return false;
        }

        void evictIfIdleOnServerThread(long nowNanos) {
            if (!retainedLeases.isEmpty()
                    && activeRequests.isEmpty()
                    && demandQueue.isEmpty()
                    && prefetchQueue.isEmpty()
                    && (nowNanos - lastActivityNanos) >= IDLE_RETENTION_NANOS) {
                releaseAllRetainedOnServerThread();
            }
        }

        void releaseAllRetainedOnServerThread() {
            if (retainedLeases.isEmpty()) return;
            ServerChunkCache chunkSource = level.getChunkSource();
            DistanceManager dm = ((ServerChunkCacheAccessor) chunkSource).axismundi$distanceManager();
            boolean removedAny = false;
            for (Long key : retainedLeases.keySet()) {
                if (decrementTotalLease(dm, key.longValue())) {
                    removedAny = true;
                }
            }
            retainedLeases.clear();
            if (removedAny) {
                ((ServerChunkCacheAccessor) chunkSource).axismundi$runDistanceManagerUpdates();
            }
        }

        @SuppressWarnings("unchecked")
        private void startBatch(List<ExtractionRequest> batch) {
            ServerChunkCache chunkSource = level.getChunkSource();
            ChunkMapInvoker chunkMapInvoker = (ChunkMapInvoker) chunkSource.chunkMap;

            // Phase 1: acquire all level-34 leases for the batch, then flush DistanceManager ONCE (S10).
            for (ExtractionRequest request : batch) {
                activeRequests.add(request);
                acquireNineLeasesDeferred(request);
            }
            ((ServerChunkCacheAccessor) chunkSource).axismundi$runDistanceManagerUpdates();

            // Phase 2: schedule ChunkStatus.FEATURES on all 9 neighbors for each request, then runGenerationTasks ONCE.
            boolean scheduledAny = false;
            for (ExtractionRequest request : batch) {
                try {
                    int cx = request.key.chunkX();
                    int cz = request.key.chunkZ();
                    CompletableFuture<ChunkResult<ChunkAccess>>[] futures = new CompletableFuture[9];
                    int idx = 0;
                    for (int dz = -1; dz <= 1; dz++) {
                        for (int dx = -1; dx <= 1; dx++) {
                            long posLong = ChunkPos.asLong(cx + dx, cz + dz);
                            ChunkHolder holder = chunkMapInvoker.axismundi$getVisibleChunkIfPresent(posLong);
                            if (holder == null || holder.getTicketLevel() > FEATURE_TICKET_LEVEL) {
                                throw new IllegalStateException("Missing level-34 ChunkHolder for "
                                        + new ChunkPos(cx + dx, cz + dz) + " in " + level.dimension().location());
                            }
                            // N1: Explicitly schedule ChunkStatus.FEATURES on all nine neighbors.
                            futures[idx++] = holder.scheduleChunkGenerationTask(ChunkStatus.FEATURES, chunkSource.chunkMap);
                        }
                    }
                    scheduledAny = true;

                    // N3: Completion runs on source mainThreadProcessor, independent of cube pool & adoption tick.
                    CompletableFuture<Void> barrier = CompletableFuture.allOf(futures);
                    request.barrierFuture = barrier;
                    barrier.whenCompleteAsync((ignored, err) -> {
                        onFeaturesReadyOnServerThread(request, futures, err);
                    }, mainLoop);
                } catch (Throwable t) {
                    activeRequests.remove(request);
                    releaseNineActiveLeases(request, false);
                    failAndCleanup(request, t);
                }
            }

            if (scheduledAny) {
                chunkSource.chunkMap.runGenerationTasks();
            }
        }

        private void onFeaturesReadyOnServerThread(
                ExtractionRequest request,
                CompletableFuture<ChunkResult<ChunkAccess>>[] futures,
                @Nullable Throwable err) {
            if (closed) {
                activeRequests.remove(request);
                releaseNineActiveLeases(request, false);
                failAndCleanup(request, new CancellationException("SourceLayerExtractor closed"));
                return;
            }
            if (err != null) {
                activeRequests.remove(request);
                releaseNineActiveLeases(request, false);
                failAndCleanup(request, err);
                pumpQueue();
                return;
            }

            // N1: Validate every single ChunkResult succeeded (allOf completes normally on ChunkResult.error!).
            ChunkAccess[] grid = new ChunkAccess[9];
            for (int i = 0; i < 9; i++) {
                ChunkResult<ChunkAccess> res = futures[i].getNow(null);
                if (res == null || !res.isSuccess()) {
                    String reason = res == null ? "null result" : String.valueOf(res.getError());
                    activeRequests.remove(request);
                    failAndCleanup(request, new IllegalStateException(
                            "Source FEATURES failed for " + request.key + " neighbor " + i + ": " + reason));
                    releaseNineActiveLeases(request, false);
                    pumpQueue();
                    return;
                }
                ChunkAccess chunk = res.orElse(null);
                if (chunk == null || !chunk.getPersistedStatus().isOrAfter(ChunkStatus.FEATURES)) {
                    activeRequests.remove(request);
                    failAndCleanup(request, new IllegalStateException(
                            "Source chunk missing or below FEATURES for " + request.key + " neighbor " + i));
                    releaseNineActiveLeases(request, false);
                    pumpQueue();
                    return;
                }
                grid[i] = chunk;
            }

            // S3: Capture the detached snapshot on the source worldgenMailbox while all 9 level-34 leases
            // remain held, guaranteeing strict mutual exclusion with any distant FEATURES task mutating
            // shared StructureStart pieces; then finish bookkeeping on mainLoop.
            CompletableFuture<SourceColumnSnapshot> captureFuture = new CompletableFuture<>();
            request.captureFuture = captureFuture;
            ChunkPos centerPos = new ChunkPos(request.key.chunkX(), request.key.chunkZ());
            worldgenMailbox.tell(ChunkTaskPriorityQueueSorter.message(() -> {
                if (closed) {
                    captureFuture.completeExceptionally(new CancellationException("SourceLayerExtractor closed"));
                    return;
                }
                try {
                    lastCaptureThreadName = Thread.currentThread().getName();
                    Function<ColumnKey, Throwable> failHook = testFailureHook;
                    if (failHook != null) {
                        Throwable injected = failHook.apply(request.key);
                        if (injected != null) {
                            captureFuture.completeExceptionally(injected);
                            return;
                        }
                    }
                    SourceColumnSnapshot snapshot = captureSnapshot(band, level, grid, centerPos);
                    captureFuture.complete(snapshot);
                } catch (Throwable t) {
                    captureFuture.completeExceptionally(t);
                }
            }, centerPos.toLong(), () -> FEATURE_TICKET_LEVEL));

            Function<ColumnKey, CompletableFuture<Void>> gateHook = testGateHook;
            CompletableFuture<Void> gate = gateHook != null ? gateHook.apply(request.key) : null;
            if (gate != null && !gate.isDone()) {
                captureFuture.thenCombineAsync(
                        gate,
                        (snapshot, ignored) -> snapshot,
                        mainLoop)
                        .whenComplete((snapshot, captureErr) -> finishCaptureOnServerThread(request, snapshot, captureErr));
            } else {
                captureFuture.whenCompleteAsync(
                        (snapshot, captureErr) -> finishCaptureOnServerThread(request, snapshot, captureErr),
                        mainLoop);
            }
        }

        private void finishCaptureOnServerThread(
                ExtractionRequest request,
                @Nullable SourceColumnSnapshot snapshot,
                @Nullable Throwable captureErr) {
            activeRequests.remove(request);
            lastActivityNanos = System.nanoTime();
            boolean succeeded = false;
            try {
                if (closed) {
                    failAndCleanup(request, new CancellationException("SourceLayerExtractor closed"));
                    return;
                }
                if (captureErr != null || snapshot == null) {
                    Throwable cause = captureErr != null
                            ? captureErr
                            : new IllegalStateException("Null snapshot captured for " + request.key);
                    if (cause instanceof CompletionException wrapped && wrapped.getCause() != null) {
                        cause = wrapped.getCause();
                    }
                    AxisMundi.LOGGER.error("Failed to snapshot source column {}", request.key, cause);
                    failAndCleanup(request, cause);
                    return;
                }
                recentFailures.remove(request.key);
                cache.put(request.key, snapshot);
                inFlight.remove(request.key, request.promise);
                // N2 + S10: Release active leases BEFORE completing promise so callers observing completion
                // immediately see zero active leases (happens-before via CompletableFuture.complete).
                releaseNineActiveLeases(request, !closed);
                succeeded = true;
                request.promise.complete(snapshot);
            } catch (Throwable t) {
                AxisMundi.LOGGER.error("Failed to finish snapshot bookkeeping for {}", request.key, t);
                releaseNineActiveLeases(request, false);
                failAndCleanup(request, t);
            } finally {
                releaseNineActiveLeases(request, succeeded && !closed);
                pumpQueue();
            }
        }

        private void failAndCleanup(ExtractionRequest request, Throwable cause) {
            recordRecentFailure(request.key, cause);
            inFlight.remove(request.key, request.promise);
            request.promise.completeExceptionally(cause);
        }

        void closeOnServerThread(CancellationException stopEx, long overallDeadlineNanos) {
            while (!demandQueue.isEmpty()) {
                ExtractionRequest req = demandQueue.pollFirst();
                if (req != null) {
                    failAndCleanup(req, stopEx);
                }
            }
            prefetchQueue.clear();
            List<CompletableFuture<?>> pendingWork = new ArrayList<>();
            for (ExtractionRequest req : new ArrayList<>(activeRequests)) {
                req.leasesReleased = true;
                failAndCleanup(req, stopEx);
                if (req.barrierFuture != null && !req.barrierFuture.isDone()) {
                    pendingWork.add(req.barrierFuture);
                }
                if (req.captureFuture != null && !req.captureFuture.isDone()) {
                    pendingWork.add(req.captureFuture);
                }
            }
            activeRequests.clear();

            ServerChunkCache chunkSource = level.getChunkSource();
            ChunkMapInvoker chunkMapInvoker = (ChunkMapInvoker) chunkSource.chunkMap;
            // N3/X1/Y1: Always release all SOURCE_GEN level-34 tickets in finally, share ONE overall
            // shutdown deadline across all channels, and drain strictly via pollTask() (never managedBlock).
            try {
                if (!pendingWork.isEmpty() && System.nanoTime() < overallDeadlineNanos) {
                    chunkSource.chunkMap.runGenerationTasks();
                    CompletableFuture<Void> all = CompletableFuture.allOf(
                            pendingWork.toArray(new CompletableFuture<?>[0]));
                    drainUntilDeadlineWithoutManagedBlock(chunkSource, chunkMapInvoker, all::isDone, overallDeadlineNanos);
                }
            } catch (Throwable t) {
                AxisMundi.LOGGER.error("Shutdown pending-work drain failed on {} (continuing to release tickets)",
                        level.dimension().location(), t);
            } finally {
                releaseAllSourceGenTicketsOnServerThread(chunkSource);
            }

            try {
                if (System.nanoTime() < overallDeadlineNanos) {
                    chunkSource.chunkMap.runGenerationTasks();
                    drainUntilDeadlineWithoutManagedBlock(
                            chunkSource, chunkMapInvoker, () -> !hasPendingGenerationClaims(chunkMapInvoker), overallDeadlineNanos);
                }
                while (System.nanoTime() < overallDeadlineNanos && mainLoop.pollTask()) {
                    // Drain trailing mainLoop callbacks within the single overall deadline.
                }
                if (hasPendingGenerationClaims(chunkMapInvoker)) {
                    AxisMundi.LOGGER.warn("Overall shutdown deadline reached with remaining generation claims on {}; yielding to vanilla stopServer",
                            level.dimension().location());
                }
            } catch (Throwable t) {
                AxisMundi.LOGGER.error("Shutdown generation-claim drain failed on {} (swallowed to allow vanilla save)",
                        level.dimension().location(), t);
            }
        }

        private void releaseAllSourceGenTicketsOnServerThread(ServerChunkCache chunkSource) {
            retainedLeases.clear();
            activeLeaseRefCounts.clear();
            if (leaseRefCounts.isEmpty()) return;
            try {
                DistanceManager dm = ((ServerChunkCacheAccessor) chunkSource).axismundi$distanceManager();
                for (Long2IntMap.Entry entry : leaseRefCounts.long2IntEntrySet()) {
                    ChunkPos pos = new ChunkPos(entry.getLongKey());
                    dm.removeTicket(SOURCE_GEN_TICKET, pos, FEATURE_TICKET_LEVEL, pos);
                }
                leaseRefCounts.clear();
                ((ServerChunkCacheAccessor) chunkSource).axismundi$runDistanceManagerUpdates();
            } catch (Throwable t) {
                leaseRefCounts.clear();
                AxisMundi.LOGGER.error("Error releasing SOURCE_GEN tickets on {} during shutdown",
                        level.dimension().location(), t);
            }
        }

        private void drainUntilDeadlineWithoutManagedBlock(
                ServerChunkCache chunkSource,
                ChunkMapInvoker chunkMapInvoker,
                java.util.function.BooleanSupplier done,
                long overallDeadlineNanos) {
            long lastProgressNanos = System.nanoTime();
            long stallCutoffNanos = TimeUnit.SECONDS.toNanos(2);
            while (!done.getAsBoolean() && System.nanoTime() < overallDeadlineNanos) {
                boolean progressed = false;
                if (!chunkMapInvoker.axismundi$pendingGenerationTasks().isEmpty()) {
                    try {
                        chunkSource.chunkMap.runGenerationTasks();
                        progressed = true;
                    } catch (Throwable t) {
                        AxisMundi.LOGGER.error("runGenerationTasks threw during shutdown on {}; stopping extractor drain",
                                level.dimension().location(), t);
                        return;
                    }
                }
                while (System.nanoTime() < overallDeadlineNanos && mainLoop.pollTask()) {
                    progressed = true;
                }
                if (done.getAsBoolean()) {
                    return;
                }
                long now = System.nanoTime();
                if (progressed) {
                    lastProgressNanos = now;
                } else {
                    if ((now - lastProgressNanos) >= stallCutoffNanos) {
                        return;
                    }
                    try {
                        Thread.sleep(1);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }
        }

        private static boolean hasPendingGenerationClaims(ChunkMapInvoker invoker) {
            if (!invoker.axismundi$pendingGenerationTasks().isEmpty()) {
                return true;
            }
            for (ChunkHolder holder : invoker.axismundi$updatingChunkMap().values()) {
                if (holder.getGenerationRefCount() > 0 || !holder.isReadyForSaving()) {
                    return true;
                }
            }
            for (ChunkHolder holder : invoker.axismundi$pendingUnloads().values()) {
                if (holder.getGenerationRefCount() > 0 || !holder.isReadyForSaving()) {
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * Builds a completely detached {@link SourceColumnSnapshot} from center chunk {@code grid[4]} and its
     * 3x3 neighborhood on the source level's {@code worldgenMailbox} (N4, S3, S4, S7).
     */
    private static SourceColumnSnapshot captureSnapshot(
            AxisBands.Band band, ServerLevel sourceLevel, ChunkAccess[] grid, ChunkPos centerPos) {
        ChunkAccess center = grid[4];

        // Native section range copied for this band (Nether crops to 0..7; Overworld -4..19; End 0..15).
        int minNativeSecY = band.toNativeSectionY(band.minCubeY());
        int maxNativeSecY = band.toNativeSectionY(band.maxCubeY());
        int count = maxNativeSecY - minNativeSecY + 1;

        SourceColumnSnapshot.SectionCopy[] sectionCopies = new SourceColumnSnapshot.SectionCopy[count];
        short[][] postProcessCopies = new short[count][];
        ShortList[] rawPostProcess = center.getPostProcessing();

        for (int i = 0; i < count; i++) {
            int nativeSecY = minNativeSecY + i;
            int chunkSecIdx = center.getSectionIndexFromSectionY(nativeSecY);
            LevelChunkSection src = center.getSection(chunkSecIdx);
            PalettedContainerRO<Holder<Biome>> rawBiomes = src.getBiomes();
            PalettedContainer<Holder<Biome>> copiedBiomes;
            if (rawBiomes instanceof PalettedContainer<Holder<Biome>> pc) {
                copiedBiomes = SourceColumnSnapshot.SectionCopy.deepCopyFresh(pc, 4);
            } else {
                copiedBiomes = rawBiomes.recreate();
                for (int by = 0; by < 4; by++) {
                    for (int bz = 0; bz < 4; bz++) {
                        for (int bx = 0; bx < 4; bx++) {
                            copiedBiomes.getAndSetUnchecked(bx, by, bz, rawBiomes.get(bx, by, bz));
                        }
                    }
                }
            }
            sectionCopies[i] = new SourceColumnSnapshot.SectionCopy(
                    SourceColumnSnapshot.SectionCopy.deepCopyFresh(src.getStates(), 16),
                    copiedBiomes);

            if (chunkSecIdx >= 0 && chunkSecIdx < rawPostProcess.length && rawPostProcess[chunkSecIdx] != null
                    && !rawPostProcess[chunkSecIdx].isEmpty()) {
                postProcessCopies[i] = rawPostProcess[chunkSecIdx].toShortArray();
            } else {
                postProcessCopies[i] = SourceColumnSnapshot.EMPTY_SHORTS;
            }
        }

        // Block entities (detached copies; preserves "DUMMY" tags for Chunks3 extras materialization).
        List<CompoundTag> blockEntities = new ArrayList<>();
        for (BlockPos bePos : center.getBlockEntitiesPos()) {
            CompoundTag tag = center.getBlockEntityNbtForSaving(bePos, sourceLevel.registryAccess());
            if (tag != null) {
                blockEntities.add(tag.copy());
            }
        }

        // Entities from ProtoChunk (detached copies).
        List<CompoundTag> entities = new ArrayList<>();
        if (center instanceof ProtoChunk proto) {
            for (CompoundTag entityTag : proto.getEntities()) {
                entities.add(entityTag.copy());
            }
        }

        // N4: Overworld initial animal pass with exact vanilla RNG parity (read-only; never mutates ProtoChunk).
        if (band == AxisBands.Band.OVERWORLD
                && sourceLevel.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator noiseGen
                && !noiseGen.generatorSettings().value().disableMobGeneration()) {
            SnapshotAnimalRegion animalRegion = new SnapshotAnimalRegion(sourceLevel, grid, centerPos);
            Holder<Biome> biome = animalRegion.getBiome(centerPos.getWorldPosition().atY(sourceLevel.getMaxBuildHeight() - 1));
            WorldgenRandom animalRandom = new WorldgenRandom(new LegacyRandomSource(RandomSupport.generateUniqueSeed()));
            animalRandom.setDecorationSeed(sourceLevel.getSeed(), centerPos.getMinBlockX(), centerPos.getMinBlockZ());
            NaturalSpawner.spawnMobsForChunkGeneration(animalRegion, biome, centerPos, animalRandom);
            entities.addAll(animalRegion.capturedEntities());
        }

        // Scheduled ticks (detached immutable lists).
        List<SavedTick<Block>> blockTicks = extractBlockTicks(center);
        List<SavedTick<Fluid>> fluidTicks = extractFluidTicks(center);

        // S7 (snapshot half): Serialize every valid StructureStart at snapshot time on worldgenMailbox (S3).
        Map<Structure, CompoundTag> startTags = new HashMap<>();
        StructurePieceSerializationContext pieceCtx = StructurePieceSerializationContext.fromLevel(sourceLevel);
        for (Map.Entry<Structure, StructureStart> entry : center.getAllStarts().entrySet()) {
            StructureStart start = entry.getValue();
            if (start != null && start.isValid()) {
                startTags.put(entry.getKey(), start.createTag(pieceCtx, centerPos));
            }
        }
        Map<Structure, long[]> refs = new HashMap<>();
        for (Map.Entry<Structure, LongSet> entry : center.getAllReferences().entrySet()) {
            LongSet set = entry.getValue();
            if (set != null && !set.isEmpty()) {
                refs.put(entry.getKey(), set.toLongArray());
            }
        }

        int[] oceanFloorY = null;
        int[] worldSurfaceY = null;
        if (band == AxisBands.Band.OVERWORLD) {
            oceanFloorY = new int[256];
            worldSurfaceY = new int[256];
            for (int lz = 0; lz < 16; lz++) {
                for (int lx = 0; lx < 16; lx++) {
                    int idx = (lz << 4) | lx;
                    oceanFloorY[idx] = center.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, lx, lz);
                    worldSurfaceY[idx] = center.getHeight(Heightmap.Types.WORLD_SURFACE_WG, lx, lz);
                }
            }
        }
        return new SourceColumnSnapshot(
                band, centerPos.x, centerPos.z, minNativeSecY,
                sectionCopies, blockEntities, entities, blockTicks, fluidTicks, postProcessCopies,
                startTags, refs, oceanFloorY, worldSurfaceY);
    }

    @SuppressWarnings("unchecked")
    private static List<SavedTick<Block>> extractBlockTicks(ChunkAccess chunk) {
        if (chunk.getBlockTicks() instanceof ProtoChunkTicks<?> protoTicks) {
            return ((ProtoChunkTicks<Block>) protoTicks).scheduledTicks();
        }
        return List.of();
    }

    @SuppressWarnings("unchecked")
    private static List<SavedTick<Fluid>> extractFluidTicks(ChunkAccess chunk) {
        if (chunk.getFluidTicks() instanceof ProtoChunkTicks<?> protoTicks) {
            return ((ProtoChunkTicks<Fluid>) protoTicks).scheduledTicks();
        }
        return List.of();
    }
}
