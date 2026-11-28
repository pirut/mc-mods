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
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkLevel;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.thread.BlockableEventLoop;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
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
 * Extracts immutable, detached {@link SourceColumnSnapshot}s from the hidden vanilla source levels
 * ({@code minecraft:overworld}, {@code the_nether}, {@code the_end}) under the binding N1-N4 / S2 / S7 contract:
 *
 * <ul>
 *   <li><b>N1:</b> Holds nine raw level-34 ({@code ChunkLevel.byStatus(ChunkStatus.FEATURES)}) leases via
 *       {@code DistanceManager.addTicket} (never {@code addRegionTicket}, never level-33 LIGHT/SPAWN) across the
 *       3x3 neighborhood of center chunk C, explicitly schedules {@code FEATURES} on all nine, and verifies that
 *       every {@code ChunkResult} succeeded before reading C.</li>
 *   <li><b>N2:</b> Leases are reference-counted on the server thread per chunk position (never keyed by chunk
 *       position alone) and released idempotently on success, failure, and shutdown.</li>
 *   <li><b>N3:</b> Admission is queued asynchronously without blocking the server thread; completion runs on
 *       the source level's {@code mainThreadProcessor}, independent of Chunks3's cube pool and adoption tick;
 *       on stop, admission closes, all waiters settle, and all leases release before vanilla drains/saves levels.</li>
 *   <li><b>N4:</b> Source reads run on the source level's main thread serialized with worldgen, producing
 *       completely detached copies (including cloned structure-start NBT for S7 and exact Overworld initial
 *       animal RNG parity via {@link SnapshotAnimalRegion}).</li>
 * </ul>
 *
 * <p><b>Parity definition (S2):</b> Exact vanilla parity is defined against the vanilla {@code ChunkPyramid}
 * generation schedule produced by scheduling {@code FEATURES} across the 3x3 neighborhood of each requested column.
 */
public final class SourceLayerExtractor {
    /** Raw DistanceManager ticket level for {@code ChunkStatus.FEATURES} (34 in 1.21.1; strictly > 33 FULL). */
    public static final int FEATURE_TICKET_LEVEL = ChunkLevel.byStatus(ChunkStatus.FEATURES);

    private static final TicketType<ChunkPos> SOURCE_GEN_TICKET =
            TicketType.create("axismundi_source_gen", Comparator.comparingLong(ChunkPos::toLong));

    /** Soft cap on concurrently active 3x3 extractions per source level to bound ChunkMap memory. */
    private static final int MAX_ACTIVE_PER_LEVEL = 6;
    /** Bounded LRU snapshot cache size across all three bands (each column serves 8-24 cubes). */
    private static final int CACHE_CAPACITY = 256;

    static {
        if (FEATURE_TICKET_LEVEL <= 33) {
            throw new IllegalStateException("Expected ChunkStatus.FEATURES ticket level > 33 (FULL), got " + FEATURE_TICKET_LEVEL);
        }
    }

    public record ColumnKey(AxisBands.Band band, int chunkX, int chunkZ) {}

    private final MinecraftServer server;
    private final ConcurrentHashMap<AxisBands.Band, LevelChannel> channels = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<ColumnKey, CompletableFuture<SourceColumnSnapshot>> inFlight = new ConcurrentHashMap<>();
    private final Map<ColumnKey, SourceColumnSnapshot> cache = Collections.synchronizedMap(
            new LinkedHashMap<>(CACHE_CAPACITY + 1, 0.75F, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<ColumnKey, SourceColumnSnapshot> eldest) {
                    return size() > CACHE_CAPACITY;
                }
            });

    private volatile boolean closed;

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

    /** Returns a cached snapshot if already extracted, without triggering generation. */
    @Nullable
    public SourceColumnSnapshot getCached(AxisBands.Band band, int chunkX, int chunkZ) {
        return cache.get(new ColumnKey(band, chunkX, chunkZ));
    }

    /** Clears the in-memory snapshot LRU cache (useful for cold-cache tests/benchmarks). */
    public void clearCache() {
        cache.clear();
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
        CompletableFuture<SourceColumnSnapshot> future = requestSnapshot(band, chunkX, chunkZ, onServerThread);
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
     */
    public CompletableFuture<SourceColumnSnapshot> requestSnapshot(AxisBands.Band band, int chunkX, int chunkZ) {
        return requestSnapshot(band, chunkX, chunkZ, server.isSameThread());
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

        LevelChannel channel = channelFor(band);
        if (channel == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("Missing source level for band " + band));
        }

        CompletableFuture<SourceColumnSnapshot> created = new CompletableFuture<>();
        CompletableFuture<SourceColumnSnapshot> existing = inFlight.putIfAbsent(key, created);
        if (existing != null) {
            return existing;
        }
        if (closed) {
            inFlight.remove(key, created);
            created.completeExceptionally(new CancellationException("SourceLayerExtractor closed"));
            return created;
        }

        ExtractionRequest request = new ExtractionRequest(key, created, priority);
        channel.enqueue(request);
        return created;
    }

    /** Returns the total number of currently held raw level-34 source leases (for verification/diagnostics). */
    public int activeLeaseCount() {
        int total = 0;
        for (LevelChannel ch : channels.values()) {
            total += ch.leaseRefCounts.size();
        }
        return total;
    }

    /**
     * Closes admission, wakes all waiting callers immediately, and releases every active level-34 lease
     * on the server thread BEFORE vanilla drains and saves the source levels (N2, N3).
     */
    public void close() {
        if (closed) return;
        closed = true;

        CancellationException stopEx = new CancellationException("Server stopping");
        for (Map.Entry<ColumnKey, CompletableFuture<SourceColumnSnapshot>> entry : inFlight.entrySet()) {
            entry.getValue().completeExceptionally(stopEx);
        }
        inFlight.clear();

        Runnable releaseAll = () -> {
            for (LevelChannel channel : channels.values()) {
                channel.closeOnServerThread(stopEx);
            }
        };
        if (server.isSameThread()) {
            releaseAll.run();
        } else {
            server.execute(releaseAll);
        }
        cache.clear();
    }

    private static final class ExtractionRequest {
        final ColumnKey key;
        final CompletableFuture<SourceColumnSnapshot> promise;
        final boolean priority;
        boolean leasesAcquired;
        boolean leasesReleased;
        @Nullable CompletableFuture<Void> barrierFuture;

        ExtractionRequest(ColumnKey key, CompletableFuture<SourceColumnSnapshot> promise, boolean priority) {
            this.key = key;
            this.promise = promise;
            this.priority = priority;
        }
    }

    /** Per-source-level admission queue, server-thread lease ref-counter, and 3x3 FEATURES coordinator. */
    private final class LevelChannel {
        final AxisBands.Band band;
        final ServerLevel level;
        final BlockableEventLoop<Runnable> mainLoop;
        /** Server-thread only: reference count per chunkPos long for active level-34 leases (N2). */
        final Long2IntOpenHashMap leaseRefCounts = new Long2IntOpenHashMap();
        /** Server-thread only: non-blocking admission queue (N3). */
        final ArrayDeque<ExtractionRequest> admissionQueue = new ArrayDeque<>();
        /** Server-thread only: requests currently holding 9 leases and awaiting FEATURES. */
        final List<ExtractionRequest> activeRequests = new ArrayList<>();

        LevelChannel(AxisBands.Band band, ServerLevel level) {
            this.band = band;
            this.level = level;
            this.mainLoop = ((ChunkMapInvoker) level.getChunkSource().chunkMap).axismundi$mainThreadExecutor();
        }

        void enqueue(ExtractionRequest request) {
            Runnable submit = () -> {
                if (closed) {
                    failAndCleanup(request, new CancellationException("SourceLayerExtractor closed"));
                    return;
                }
                if (request.priority) {
                    // Priority (server-thread sync loadNow) starts immediately to prevent stalls.
                    startRequest(request);
                } else if (activeRequests.size() < MAX_ACTIVE_PER_LEVEL) {
                    startRequest(request);
                } else {
                    admissionQueue.addLast(request);
                }
            };
            if (server.isSameThread()) {
                submit.run();
            } else {
                mainLoop.execute(submit);
            }
        }

        private void pumpQueue() {
            while (!closed && activeRequests.size() < MAX_ACTIVE_PER_LEVEL && !admissionQueue.isEmpty()) {
                ExtractionRequest next = admissionQueue.pollFirst();
                if (next == null || next.promise.isDone()) continue;
                startRequest(next);
            }
        }

        private void acquireNineLeases(ExtractionRequest request) {
            if (request.leasesAcquired) return;
            ServerChunkCache chunkSource = level.getChunkSource();
            DistanceManager dm = ((ServerChunkCacheAccessor) chunkSource).axismundi$distanceManager();
            int cx = request.key.chunkX();
            int cz = request.key.chunkZ();
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    ChunkPos pos = new ChunkPos(cx + dx, cz + dz);
                    long k = pos.toLong();
                    int prev = leaseRefCounts.get(k);
                    leaseRefCounts.put(k, prev + 1);
                    if (prev == 0) {
                        // N1: Raw level-34 ticket (NOT addRegionTicket, which interprets level as radius!)
                        dm.addTicket(SOURCE_GEN_TICKET, pos, FEATURE_TICKET_LEVEL, pos);
                    }
                }
            }
            request.leasesAcquired = true;
            ((ServerChunkCacheAccessor) chunkSource).axismundi$runDistanceManagerUpdates();
        }

        private void releaseNineLeases(ExtractionRequest request) {
            if (!request.leasesAcquired || request.leasesReleased) return;
            request.leasesReleased = true;
            ServerChunkCache chunkSource = level.getChunkSource();
            DistanceManager dm = ((ServerChunkCacheAccessor) chunkSource).axismundi$distanceManager();
            int cx = request.key.chunkX();
            int cz = request.key.chunkZ();
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    ChunkPos pos = new ChunkPos(cx + dx, cz + dz);
                    long k = pos.toLong();
                    int cur = leaseRefCounts.get(k);
                    if (cur <= 1) {
                        leaseRefCounts.remove(k);
                        dm.removeTicket(SOURCE_GEN_TICKET, pos, FEATURE_TICKET_LEVEL, pos);
                    } else {
                        leaseRefCounts.put(k, cur - 1);
                    }
                }
            }
            ((ServerChunkCacheAccessor) chunkSource).axismundi$runDistanceManagerUpdates();
        }

        @SuppressWarnings("unchecked")
        private void startRequest(ExtractionRequest request) {
            activeRequests.add(request);
            try {
                acquireNineLeases(request);
                ServerChunkCache chunkSource = level.getChunkSource();
                ChunkMapInvoker chunkMapInvoker = (ChunkMapInvoker) chunkSource.chunkMap;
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
                chunkSource.chunkMap.runGenerationTasks();

                // N3: Completion runs on source mainThreadProcessor, independent of cube pool & adoption tick.
                CompletableFuture<Void> barrier = CompletableFuture.allOf(futures);
                request.barrierFuture = barrier;
                barrier.whenCompleteAsync((ignored, err) -> {
                    completeRequestOnServerThread(request, futures, err);
                }, mainLoop);
            } catch (Throwable t) {
                activeRequests.remove(request);
                releaseNineLeases(request);
                failAndCleanup(request, t);
                pumpQueue();
            }
        }

        private void completeRequestOnServerThread(
                ExtractionRequest request,
                CompletableFuture<ChunkResult<ChunkAccess>>[] futures,
                @Nullable Throwable err) {
            activeRequests.remove(request);
            try {
                if (closed) {
                    failAndCleanup(request, new CancellationException("SourceLayerExtractor closed"));
                    return;
                }
                if (err != null) {
                    failAndCleanup(request, err);
                    return;
                }

                // N1: Validate every single ChunkResult succeeded (allOf completes normally on ChunkResult.error!).
                ChunkAccess[] grid = new ChunkAccess[9];
                for (int i = 0; i < 9; i++) {
                    ChunkResult<ChunkAccess> res = futures[i].getNow(null);
                    if (res == null || !res.isSuccess()) {
                        String reason = res == null ? "null result" : String.valueOf(res.getError());
                        failAndCleanup(request, new IllegalStateException(
                                "Source FEATURES failed for " + request.key + " neighbor " + i + ": " + reason));
                        return;
                    }
                    ChunkAccess chunk = res.orElse(null);
                    if (chunk == null || !chunk.getPersistedStatus().isOrAfter(ChunkStatus.FEATURES)) {
                        failAndCleanup(request, new IllegalStateException(
                                "Source chunk missing or below FEATURES for " + request.key + " neighbor " + i));
                        return;
                    }
                    grid[i] = chunk;
                }

                // N4: Serialized with source worldgen on mainThreadProcessor; create 100% detached snapshot.
                SourceColumnSnapshot snapshot = captureSnapshot(band, level, grid, new ChunkPos(request.key.chunkX(), request.key.chunkZ()));
                cache.put(request.key, snapshot);
                inFlight.remove(request.key, request.promise);
                request.promise.complete(snapshot);
            } catch (Throwable t) {
                AxisMundi.LOGGER.error("Failed to snapshot source column {}", request.key, t);
                failAndCleanup(request, t);
            } finally {
                // N2: Always release all 9 leases on success or failure.
                releaseNineLeases(request);
                pumpQueue();
            }
        }

        private void failAndCleanup(ExtractionRequest request, Throwable cause) {
            inFlight.remove(request.key, request.promise);
            request.promise.completeExceptionally(cause);
        }

        void closeOnServerThread(CancellationException stopEx) {
            while (!admissionQueue.isEmpty()) {
                ExtractionRequest req = admissionQueue.pollFirst();
                if (req != null) {
                    failAndCleanup(req, stopEx);
                }
            }
            List<CompletableFuture<Void>> pendingBarriers = new ArrayList<>();
            for (ExtractionRequest req : new ArrayList<>(activeRequests)) {
                req.leasesReleased = true;
                failAndCleanup(req, stopEx);
                if (req.barrierFuture != null && !req.barrierFuture.isDone()) {
                    pendingBarriers.add(req.barrierFuture);
                }
            }
            activeRequests.clear();

            ServerChunkCache chunkSource = level.getChunkSource();
            if (!pendingBarriers.isEmpty()) {
                // Drain in-flight ChunkGenerationTasks while SOURCE_GEN tickets are still held so every
                // ChunkHolder's generationRefCount returns to 0 before tickets are removed; otherwise
                // MinecraftServer.stopServer's ChunkMap.processUnloads(() -> true) can livelock re-queuing
                // a ChunkHolder whose isReadyForSaving() is false.
                chunkSource.chunkMap.runGenerationTasks();
                CompletableFuture<Void> all = CompletableFuture.allOf(
                        pendingBarriers.toArray(new CompletableFuture<?>[0]));
                mainLoop.managedBlock(all::isDone);
                chunkSource.chunkMap.runGenerationTasks();
                while (mainLoop.pollTask()) {
                    // Drain releaseClaim / completion callbacks before dropping tickets.
                }
            }

            if (!leaseRefCounts.isEmpty()) {
                DistanceManager dm = ((ServerChunkCacheAccessor) chunkSource).axismundi$distanceManager();
                for (Long2IntMap.Entry entry : leaseRefCounts.long2IntEntrySet()) {
                    ChunkPos pos = new ChunkPos(entry.getLongKey());
                    dm.removeTicket(SOURCE_GEN_TICKET, pos, FEATURE_TICKET_LEVEL, pos);
                }
                leaseRefCounts.clear();
                ((ServerChunkCacheAccessor) chunkSource).axismundi$runDistanceManagerUpdates();
            }
        }
    }

    /**
     * Builds a completely detached {@link SourceColumnSnapshot} from center chunk {@code grid[4]} and its
     * 3x3 neighborhood on the source level's main thread (N4, S4, S7).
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
                copiedBiomes = pc.copy();
            } else {
                copiedBiomes = rawBiomes.recreate();
                for (int by = 0; by < 4; by++) {
                    for (int bz = 0; bz < 4; bz++) {
                        for (int bx = 0; bx < 4; bx++) {
                            copiedBiomes.set(bx, by, bz, rawBiomes.get(bx, by, bz));
                        }
                    }
                }
            }
            sectionCopies[i] = new SourceColumnSnapshot.SectionCopy(
                    src.getStates().copy(),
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

        // S7 (snapshot half): Serialize every valid StructureStart at snapshot time so mutable live pieces are never retained.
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
