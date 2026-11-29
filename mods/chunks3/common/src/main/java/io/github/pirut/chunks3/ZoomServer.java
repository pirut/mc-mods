package io.github.pirut.chunks3;

import io.github.pirut.chunks3.config.Chunks3Config;
import io.github.pirut.chunks3.far.FarCurve;
import io.github.pirut.chunks3.gen.CubeGenerator;
import io.github.pirut.chunks3.net.CubePayloads;
import io.github.pirut.chunks3.platform.Platform;
import io.github.pirut.chunks3.util.MemoryPressure;
import io.github.pirut.chunks3.zoom.ZoomAimValidator;
import io.github.pirut.chunks3.zoom.ZoomRay;
import io.github.pirut.chunks3.zoom.ZoomTileData;
import io.github.pirut.chunks3.zoom.ZoomTiles;
import io.github.pirut.chunks3.zoom.ZoomWire;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Server-side coordinator for real-cube zoom patches.
 *
 * <ul>
 *   <li>Broadcasts optional {@link CubePayloads.ZoomCaps} only to clients that advertise the optional channel.</li>
 *   <li>Validates C2S {@link CubePayloads.ZoomAim} against server-side player state via {@link ZoomAimValidator};
 *       clients never request arbitrary tile coordinates.</li>
 *   <li>Runs terrain ray marching ({@link ZoomRay}) and tile snapshots ({@link ZoomSource}) off-thread; live cube
 *       and column-top copies run on the server thread under a strict per-tick time budget.</li>
 *   <li>Tracks per-tile live edit revisions (9-tile 3x3 neighborhood) and invalidates its bounded server LRU so
 *       live edits refresh zoomed clients promptly.</li>
 *   <li>Enforces bounded in-flight snapshot jobs per world and per player, per-player retarget churn quotas with
 *       cancellation of stale jobs, and fair round-robin scheduling + wire byte caps ({@code 48 KiB/tick/player}
 *       and a world-wide cap) below gameplay traffic.</li>
 * </ul>
 */
public final class ZoomServer {
    /** Matches client {@code ZoomMask.MAX} without importing client-only classes on dedicated servers. */
    public static final int MAX_PATCH_TILES = 64;
    static final long LIVE_COPY_BUDGET_NANOS = 1_500_000L;
    static final int DEFAULT_MAX_IN_FLIGHT_WORLD = 8;
    static final int DEFAULT_MAX_IN_FLIGHT_PLAYER = 3;
    static final int DEFAULT_CHURN_BURST = 24;
    static final int DEFAULT_CHURN_REFILL = 2;
    static final int DEFAULT_CACHE_MAX_TILES = 128;
    static final long DEFAULT_CACHE_MAX_BYTES = 16L << 20;
    private static final long PENDING_RETRY_TICKS = 20L;
    private static final long FAILED_RETRY_TICKS = 60L;

    /** Live server config snapshot read each tick. */
    record Config(boolean enabled, int maxPatchRadius, int maxTileHeight,
                  int bytesPerTickPlayer, int bytesPerTickWorld,
                  int maxInFlightWorld, int maxInFlightPlayer,
                  int churnBurst, int churnRefill,
                  long liveCopyBudgetNanos, int maxCacheTiles, long maxCacheBytes) {
        static Config fromGlobal() {
            return new Config(
                    Chunks3Config.SERVER_ZOOM_ENABLED.get(),
                    Chunks3Config.SERVER_ZOOM_MAX_RADIUS.get(),
                    Chunks3Config.SERVER_ZOOM_MAX_HEIGHT.get(),
                    Chunks3Config.SERVER_ZOOM_BYTES_PER_PLAYER.get(),
                    Chunks3Config.SERVER_ZOOM_BYTES_PER_WORLD.get(),
                    DEFAULT_MAX_IN_FLIGHT_WORLD,
                    DEFAULT_MAX_IN_FLIGHT_PLAYER,
                    DEFAULT_CHURN_BURST,
                    DEFAULT_CHURN_REFILL,
                    LIVE_COPY_BUDGET_NANOS,
                    DEFAULT_CACHE_MAX_TILES,
                    DEFAULT_CACHE_MAX_BYTES);
        }
    }

    /** Abstraction over {@link ServerPlayer} + loader transport for deterministic testing. */
    interface PlayerHandle {
        UUID id();
        boolean alive();
        boolean inDimension();
        double eyeX();
        double eyeY();
        double eyeZ();
        double lookX();
        double lookY();
        double lookZ();
        double speedBlocksPerTick();
        boolean canSend(CustomPacketPayload.Type<?> type);
        void send(CustomPacketPayload payload);
    }

    /** Abstraction over {@link ServerCubeWorld} generator/snapshots for deterministic testing. */
    interface Backend {
        boolean offThreadSupported();
        double mercatorMetresPerBlock();
        default int seaLevel() { return 63; }
        default int highestGenerated() { return CubeWorld.MAX_Y; }
        ZoomRay.SurfaceLookup surfaceLookup();
        CompletableFuture<ZoomSource.SnapshotResult> snapshot(int cx, int cz, int cap, BooleanSupplier cancelled,
                                                              LongSupplier revisionOnServer, Consumer<Runnable> copyScheduler);
        void runRay(Runnable task);
        CubePayloads.ZoomTile encode(ZoomTileData data, long revision);
    }

    private record CachedTile(long column, long revision, CubePayloads.ZoomTile payload, int bytes) {}

    private record CompletedRay(UUID playerId, int aimEpoch, int sequence, int capsRevision,
                                @Nullable ZoomRay.Hit hit, int effectiveRadius, long[] keys) {}

    private record CompletedTile(long column, InFlightJob job, ZoomSource.SnapshotResult result,
                                 @Nullable CubePayloads.ZoomTile encoded) {}

    private static final class InFlightJob {
        final long column;
        final long startRevision;
        final AtomicBoolean cancelled = new AtomicBoolean();
        final Set<UUID> subscribers = new HashSet<>();

        InFlightJob(long column, long startRevision) {
            this.column = column;
            this.startRevision = startRevision;
        }
    }

    private static final class Session {
        final UUID id;
        PlayerHandle player;
        int capsSentRevision = -1;
        int lastSequence = Integer.MIN_VALUE;
        int aimEpoch;
        @Nullable ZoomAimValidator.Validated lastAim;
        boolean rayInFlight;
        @Nullable PendingAim pendingRay;
        final LongArrayList wanted = new LongArrayList();
        final LongOpenHashSet wantedSet = new LongOpenHashSet();
        final Long2LongOpenHashMap sentRevision = new Long2LongOpenHashMap();
        final Long2LongOpenHashMap retryAfter = new Long2LongOpenHashMap();
        final Long2ObjectOpenHashMap<CubePayloads.ZoomTile> readyToSend = new Long2ObjectOpenHashMap<>();
        int inFlight;
        int churnTokens;
        int byteBudget;

        Session(PlayerHandle player, int initialChurn) {
            this.id = player.id();
            this.player = player;
            this.churnTokens = initialChurn;
            this.sentRevision.defaultReturnValue(-1L);
            this.retryAfter.defaultReturnValue(0L);
        }
    }

    private record PendingAim(ZoomAimValidator.Validated validated, int sequence, int capsRevision) {}

    private final Backend backend;
    private final Supplier<Config> configSupplier;
    private final LongSupplier clock;
    private final Map<UUID, Session> sessions = new LinkedHashMap<>();
    private final Long2LongOpenHashMap tileRevisions = new Long2LongOpenHashMap();
    private final Long2ObjectOpenHashMap<InFlightJob> inFlightByColumn = new Long2ObjectOpenHashMap<>();
    private final LinkedHashMap<Long, CachedTile> lru = new LinkedHashMap<>(64, 0.75f, true);
    private final ConcurrentLinkedQueue<Runnable> liveCopies = new ConcurrentLinkedQueue<>();
    private final ConcurrentLinkedQueue<CompletedRay> completedRays = new ConcurrentLinkedQueue<>();
    private final ConcurrentLinkedQueue<CompletedTile> completedTiles = new ConcurrentLinkedQueue<>();

    private long cacheBytes;
    private long revisionSeq = 1L;
    private int capsRevision = 1;
    private boolean lastCapsEnabled;
    private int lastCapsRadius = -1;
    private int lastCapsHeight = -1;
    private int scheduleCursor;
    private int sendCursor;
    private long ticks;
    private volatile boolean nearWaiting;
    private volatile boolean closed;

    // Telemetry/test counters
    private int cancelledJobs;
    private int startedJobs;
    private int cacheHits;

    ZoomServer(ServerCubeWorld world) {
        this(worldBackend(world), Config::fromGlobal, System::nanoTime);
    }

    ZoomServer(Backend backend, Supplier<Config> configSupplier, LongSupplier clock) {
        this.backend = backend;
        this.configSupplier = configSupplier;
        this.clock = clock;
        this.tileRevisions.defaultReturnValue(1L);
        Config initial = configSupplier.get();
        this.lastCapsEnabled = isEnabled(initial);
        this.lastCapsRadius = initial.maxPatchRadius();
        this.lastCapsHeight = initial.maxTileHeight();
    }

    private static Backend worldBackend(ServerCubeWorld world) {
        CubeGenerator generator = world.generator();
        ZoomSource.World sourceWorld = ZoomSource.of(world);
        ZoomRay.SurfaceLookup lookup = (x, z) -> Math.max(generator.surfaceY(x, z), generator.waterY(x, z));
        return new Backend() {
            @Override public boolean offThreadSupported() { return generator.zoomSnapshotsOffThread(); }
            @Override public double mercatorMetresPerBlock() { return generator.mercatorMetresPerBlock(); }
            @Override public int seaLevel() { return generator.seaLevel(); }
            @Override public int highestGenerated() { return generator.highestGenerated(); }
            @Override public ZoomRay.SurfaceLookup surfaceLookup() { return lookup; }
            @Override public CompletableFuture<ZoomSource.SnapshotResult> snapshot(int cx, int cz, int cap, BooleanSupplier cancelled,
                                                                                   LongSupplier revisionOnServer, Consumer<Runnable> copyScheduler) {
                return ZoomSource.tile(sourceWorld, cx, cz, cap, cancelled, revisionOnServer, copyScheduler);
            }
            @Override public void runRay(Runnable task) { ZoomSource.WORKERS.execute(task); }
            @Override public CubePayloads.ZoomTile encode(ZoomTileData data, long revision) { return ZoomWire.encode(data, revision); }
        };
    }

    private static PlayerHandle wrapPlayer(ServerPlayer player, ServerCubeWorld world) {
        return new PlayerHandle() {
            @Override public UUID id() { return player.getUUID(); }
            @Override public boolean alive() { return player.isAlive() && !player.isRemoved(); }
            @Override public boolean inDimension() { return player.serverLevel() == world.serverLevel(); }
            @Override public double eyeX() { return player.getX(); }
            @Override public double eyeY() { return player.getEyeY(); }
            @Override public double eyeZ() { return player.getZ(); }
            @Override public double lookX() { return player.getLookAngle().x; }
            @Override public double lookY() { return player.getLookAngle().y; }
            @Override public double lookZ() { return player.getLookAngle().z; }
            @Override public double speedBlocksPerTick() { return player.getRootVehicle().getDeltaMovement().length(); }
            @Override public boolean canSend(CustomPacketPayload.Type<?> type) { return Platform.INSTANCE.canSendToPlayer(player, type); }
            @Override public void send(CustomPacketPayload payload) { Platform.INSTANCE.sendToPlayer(player, payload); }
        };
    }

    /** Called by {@link ServerCubeWorld} each tick so zoom stays below gameplay streaming priority. */
    void nearWaiting(boolean waiting) { this.nearWaiting = waiting; }

    /** Server thread. Records a live edit in cube column {@code (cx, cz)}, bumping revisions and invalidating the 3x3 neighborhood. */
    public void noteEdit(int cx, int cz) {
        if (closed) return;
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            long col = CubeKey.column(cx + dx, cz + dz);
            long rev = ++revisionSeq;
            tileRevisions.put(col, rev);
            evictCache(col);
            InFlightJob job = inFlightByColumn.get(col);
            if (job != null && job.startRevision < rev) {
                // Cancel stale in-flight snapshot so the next tick captures the new live edit promptly.
                cancelJob(job);
            }
            for (Session session : sessions.values()) {
                session.readyToSend.remove(col);
                session.retryAfter.remove(col);
            }
        }
    }

    /** Server thread. Removes a player (disconnect or dimension change) and cancels any jobs only they needed. */
    public void removePlayer(UUID playerId) {
        Session session = sessions.remove(playerId);
        if (session != null) clearSessionWork(session);
    }

    /** Server thread. Handles a C2S {@link CubePayloads.ZoomAim} from a real {@link ServerPlayer}. */
    public void handleAim(ServerPlayer player, CubePayloads.ZoomAim aim) {
        if (closed) return;
        Session session = sessions.get(player.getUUID());
        if (session == null) return;
        // Refresh handle in case the player entity object was replaced on respawn.
        if (CubicLevel.of(player.serverLevel()) instanceof ServerCubeWorld world) {
            session.player = wrapPlayer(player, world);
        }
        handleAim(session.player, aim);
    }

    /** Server thread. Handles a C2S {@link CubePayloads.ZoomAim} for a {@link PlayerHandle}. */
    void handleAim(PlayerHandle player, CubePayloads.ZoomAim aim) {
        if (closed) return;
        Config cfg = configSupplier.get();
        Session session = sessions.computeIfAbsent(player.id(), k -> new Session(player, cfg.churnBurst()));
        session.player = player;
        if (!isEnabled(cfg) || !player.canSend(CubePayloads.ZoomTile.TYPE)) {
            clearSessionWork(session);
            return;
        }
        if (aim.sequence() < session.lastSequence) return;
        session.lastSequence = aim.sequence();
        if (!aim.active()) {
            session.aimEpoch++;
            session.lastAim = null;
            session.pendingRay = null;
            clearSessionWork(session);
            if (player.canSend(CubePayloads.ZoomPlan.TYPE)) {
                player.send(CubePayloads.ZoomPlan.empty(aim.sequence(), capsRevision));
            }
            return;
        }
        double blocksPerMetre = FarCurve.blocksPerMetre(backend.mercatorMetresPerBlock(), player.eyeZ());
        double heightAboveGround = Math.max(0.0, player.eyeY() - backend.seaLevel());
        ZoomAimValidator.ServerPose pose = new ZoomAimValidator.ServerPose(
                player.alive(), player.inDimension(),
                player.eyeX(), player.eyeY(), player.eyeZ(),
                player.lookX(), player.lookY(), player.lookZ(),
                player.speedBlocksPerTick(), heightAboveGround, blocksPerMetre);
        ZoomAimValidator.Result result = ZoomAimValidator.validate(aim, pose, cfg.maxPatchRadius());
        if (!result.ok()) return;
        ZoomAimValidator.Validated validated = result.aim();
        if (!validated.active()) {
            session.aimEpoch++;
            session.lastAim = null;
            session.pendingRay = null;
            clearSessionWork(session);
            if (player.canSend(CubePayloads.ZoomPlan.TYPE)) {
                player.send(CubePayloads.ZoomPlan.empty(aim.sequence(), capsRevision));
            }
            return;
        }
        if (sameAim(session.lastAim, validated)) return;

        session.lastAim = validated;
        session.aimEpoch++;
        PendingAim pending = new PendingAim(validated, aim.sequence(), capsRevision);
        if (session.rayInFlight) {
            // Coalesce rapid retargets: keep only the latest validated aim until the active ray finishes.
            session.pendingRay = pending;
        } else {
            startRay(session, pending);
        }
    }

    /** Server thread. Per-tick driver for real {@link ServerPlayer}s in this world. */
    void tick(List<ServerPlayer> players) {
        if (closed) return;
        if (players.isEmpty() && sessions.isEmpty() && liveCopies.isEmpty() && completedRays.isEmpty() && completedTiles.isEmpty()) return;
        ServerCubeWorld world = null;
        List<PlayerHandle> handles = new ArrayList<>(players.size());
        for (ServerPlayer player : players) {
            if (world == null && CubicLevel.of(player.serverLevel()) instanceof ServerCubeWorld w) world = w;
            if (world != null) handles.add(wrapPlayer(player, world));
        }
        tickHandles(handles);
    }

    /** Server thread. Per-tick driver over abstracted {@link PlayerHandle}s (also used directly by tests). */
    void tickHandles(List<PlayerHandle> players) {
        if (closed) return;
        ticks++;
        Config cfg = configSupplier.get();
        boolean enabled = isEnabled(cfg);
        if (enabled != lastCapsEnabled || cfg.maxPatchRadius() != lastCapsRadius || cfg.maxTileHeight() != lastCapsHeight) {
            lastCapsEnabled = enabled;
            lastCapsRadius = cfg.maxPatchRadius();
            lastCapsHeight = cfg.maxTileHeight();
            capsRevision++;
            if (!enabled) {
                for (Session session : sessions.values()) {
                    session.aimEpoch++;
                    session.lastAim = null;
                    session.pendingRay = null;
                    clearSessionWork(session);
                }
            }
        }

        // 1. Sync sessions and broadcast ZoomCaps to capable players on join / dimension enter / config change.
        Set<UUID> present = new HashSet<>();
        CubePayloads.ZoomCaps caps = new CubePayloads.ZoomCaps(
                enabled, backend.offThreadSupported(), cfg.maxPatchRadius(), cfg.maxTileHeight(), capsRevision);
        for (PlayerHandle player : players) {
            present.add(player.id());
            Session session = sessions.computeIfAbsent(player.id(), k -> new Session(player, cfg.churnBurst()));
            session.player = player;
            if (session.capsSentRevision != capsRevision && player.canSend(CubePayloads.ZoomCaps.TYPE)) {
                player.send(caps);
                session.capsSentRevision = capsRevision;
            }
        }
        for (Iterator<Map.Entry<UUID, Session>> it = sessions.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Session> entry = it.next();
            if (!present.contains(entry.getKey())) {
                clearSessionWork(entry.getValue());
                it.remove();
            }
        }

        // 2. Drain server-thread live copies under a strict per-tick time budget.
        drainLiveCopies(cfg.liveCopyBudgetNanos());

        // 3. Apply finished ray marches and tile snapshots.
        drainCompletedRays(cfg);
        drainCompletedTiles(cfg);
        trimCache(cfg);

        if (!enabled || sessions.isEmpty()) return;

        // 4. Refill churn quotas and per-player wire budgets.
        List<Session> active = new ArrayList<>(sessions.size());
        for (Session session : sessions.values()) {
            session.churnTokens = Math.min(cfg.churnBurst(), session.churnTokens + cfg.churnRefill());
            session.byteBudget = Math.min(cfg.bytesPerTickPlayer() * 2, session.byteBudget + cfg.bytesPerTickPlayer());
            if (!session.wanted.isEmpty() && session.player.alive() && session.player.inDimension()
                    && session.player.canSend(CubePayloads.ZoomTile.TYPE)) {
                active.add(session);
            }
        }
        if (active.isEmpty()) return;

        // 5. Fair round-robin scheduling of snapshot jobs (and cache hits).
        scheduleFair(active, cfg);

        // 6. Fair round-robin sending of ready tiles within per-player and world-wide byte caps.
        sendFair(active, cfg);
    }

    private void drainLiveCopies(long budgetNanos) {
        long start = clock.getAsLong();
        boolean ran = false;
        while (true) {
            Runnable copy = liveCopies.poll();
            if (copy == null) return;
            try { copy.run(); }
            catch (RuntimeException failure) { Cubic.LOGGER.debug("Zoom live copy failed", failure); }
            ran = true;
            if (clock.getAsLong() - start >= budgetNanos) return;
        }
    }

    private void startRay(Session session, PendingAim aim) {
        session.rayInFlight = true;
        int epoch = session.aimEpoch;
        UUID playerId = session.id;
        ZoomAimValidator.Validated v = aim.validated();
        double maxDist = ZoomRay.MAX_REACH;
        int highestY = backend.highestGenerated();
        backend.runRay(() -> {
            if (closed) return;
            ZoomRay.Hit hit = ZoomRay.march(backend.surfaceLookup(), v.eyeX(), v.eyeY(), v.eyeZ(),
                    v.lookX(), v.lookY(), v.lookZ(), v.curvature(), maxDist, highestY);
            long[] keys;
            if (hit == null) {
                keys = new long[0];
            } else {
                LongArrayList spiral = ZoomTiles.spiral(hit.x(), hit.z(), v.radius());
                LongArrayList filtered = new LongArrayList(Math.min(spiral.size(), MAX_PATCH_TILES));
                for (int i = 0; i < spiral.size() && filtered.size() < MAX_PATCH_TILES; i++) {
                    long col = spiral.getLong(i);
                    double ox = (CubeKey.columnX(col) << 4) + 8.0 - v.eyeX();
                    double oz = (CubeKey.columnZ(col) << 4) + 8.0 - v.eyeZ();
                    if (Math.sqrt(ox * ox + oz * oz) - 12.0 > v.nearReach()) filtered.add(col);
                }
                keys = filtered.toLongArray();
            }
            completedRays.add(new CompletedRay(playerId, epoch, aim.sequence(), aim.capsRevision(), hit, v.radius(), keys));
        });
    }

    private void drainCompletedRays(Config cfg) {
        for (CompletedRay ray; (ray = completedRays.poll()) != null; ) {
            Session session = sessions.get(ray.playerId());
            if (session == null) continue;
            session.rayInFlight = false;
            if (session.pendingRay != null && isEnabled(cfg)) {
                PendingAim next = session.pendingRay;
                session.pendingRay = null;
                startRay(session, next);
            }
            if (ray.aimEpoch() != session.aimEpoch) continue;

            // Update wanted set and cancel stale in-flight jobs no longer wanted by this player.
            session.wanted.clear();
            session.wantedSet.clear();
            for (long key : ray.keys()) {
                session.wanted.add(key);
                session.wantedSet.add(key);
            }
            cancelUnwantedFor(session);
            session.readyToSend.keySet().removeIf(col -> !session.wantedSet.contains(col));

            if (session.player.canSend(CubePayloads.ZoomPlan.TYPE)) {
                if (ray.hit() != null && ray.keys().length > 0) {
                    session.player.send(new CubePayloads.ZoomPlan(
                            ray.sequence(), ray.capsRevision(), true,
                            ray.hit().x(), ray.hit().y(), ray.hit().z(),
                            ray.effectiveRadius(), ray.keys()));
                } else {
                    session.player.send(CubePayloads.ZoomPlan.empty(ray.sequence(), ray.capsRevision()));
                }
            }
        }
    }

    private void drainCompletedTiles(Config cfg) {
        for (CompletedTile done; (done = completedTiles.poll()) != null; ) {
            InFlightJob job = done.job();
            boolean current = inFlightByColumn.get(done.column()) == job;
            if (current) inFlightByColumn.remove(done.column());

            List<UUID> subs = new ArrayList<>(job.subscribers);
            job.subscribers.clear();
            for (UUID id : subs) {
                Session session = sessions.get(id);
                if (session != null && session.inFlight > 0) session.inFlight--;
            }

            if (job.cancelled.get() || closed) continue;
            ZoomTileData data = done.result().data();
            long capturedRev = done.result().revision();
            long currentRev = tileRevision(done.column());

            if (data.status() == ZoomTileData.Status.PENDING) {
                for (UUID id : subs) {
                    Session session = sessions.get(id);
                    if (session != null) session.retryAfter.put(done.column(), ticks + PENDING_RETRY_TICKS);
                }
                continue;
            }
            if (data.status() == ZoomTileData.Status.FAILED) {
                for (UUID id : subs) {
                    Session session = sessions.get(id);
                    if (session != null) session.retryAfter.put(done.column(), ticks + FAILED_RETRY_TICKS);
                }
                continue;
            }

            // If an edit happened while the worker was running, discard stale snapshot so the next tick refreshes it.
            if (capturedRev != currentRev) continue;

            CubePayloads.ZoomTile payload = done.encoded();
            if (payload == null) continue;
            if (data.status() == ZoomTileData.Status.READY) {
                putCache(done.column(), capturedRev, payload, cfg);
            }
            for (UUID id : subs) {
                Session session = sessions.get(id);
                if (session != null && session.wantedSet.contains(done.column())) {
                    session.readyToSend.put(done.column(), payload);
                }
            }
        }
    }

    private void scheduleFair(List<Session> active, Config cfg) {
        int n = active.size();
        int worldCap = nearWaiting ? Math.max(2, cfg.maxInFlightWorld() / 2) : cfg.maxInFlightWorld();
        int start = Math.floorMod(scheduleCursor, n);
        boolean progress = true;
        while (progress) {
            progress = false;
            for (int offset = 0; offset < n; offset++) {
                Session session = active.get((start + offset) % n);
                if (scheduleOneFor(session, cfg, worldCap)) {
                    progress = true;
                }
            }
        }
        scheduleCursor = (start + 1) % n;
    }

    /** Schedules at most one tile (cache hit or new/shared snapshot job) for {@code session}. */
    private boolean scheduleOneFor(Session session, Config cfg, int worldCap) {
        for (int i = 0; i < session.wanted.size(); i++) {
            long col = session.wanted.getLong(i);
            long rev = tileRevision(col);
            if (session.sentRevision.get(col) == rev) continue;
            if (session.readyToSend.containsKey(col)) continue;
            if (ticks < session.retryAfter.get(col)) continue;

            // Check bounded server LRU cache first (free of worker & churn cost!).
            CachedTile cached = getCache(col, rev);
            if (cached != null) {
                cacheHits++;
                session.readyToSend.put(col, cached.payload());
                return true;
            }

            // Already in flight for this column at this revision? Attach subscriber if player has in-flight headroom.
            InFlightJob existing = inFlightByColumn.get(col);
            if (existing != null) {
                if (existing.subscribers.contains(session.id)) continue;
                if (existing.startRevision == rev && !existing.cancelled.get() && session.inFlight < cfg.maxInFlightPlayer()) {
                    existing.subscribers.add(session.id);
                    session.inFlight++;
                    return true;
                }
                continue;
            }

            // Respect per-player in-flight cap, world-wide in-flight cap, and per-player churn quota.
            if (session.inFlight >= cfg.maxInFlightPlayer()) return false;
            if (inFlightByColumn.size() >= worldCap) return false;
            if (session.churnTokens < 1) return false;

            session.churnTokens--;
            InFlightJob job = new InFlightJob(col, rev);
            job.subscribers.add(session.id);
            inFlightByColumn.put(col, job);
            session.inFlight++;
            startedJobs++;

            int cx = CubeKey.columnX(col), cz = CubeKey.columnZ(col);
            backend.snapshot(cx, cz, cfg.maxTileHeight(),
                    () -> closed || job.cancelled.get(),
                    () -> tileRevision(col),
                    liveCopies::add)
                    .whenComplete((result, error) -> {
                        if (closed || job.cancelled.get() || error != null || result == null) {
                            completedTiles.add(new CompletedTile(col, job,
                                    new ZoomSource.SnapshotResult(ZoomTileData.empty(cx, cz, 0, -1, ZoomTileData.Status.FAILED, 0L), rev), null));
                            return;
                        }
                        CubePayloads.ZoomTile encoded = null;
                        if (result.data().status() == ZoomTileData.Status.READY || result.data().status() == ZoomTileData.Status.TALL) {
                            encoded = backend.encode(result.data(), result.revision());
                        }
                        completedTiles.add(new CompletedTile(col, job, result, encoded));
                    });
            return true;
        }
        return false;
    }

    private void sendFair(List<Session> active, Config cfg) {
        int n = active.size();
        int worldBudget = nearWaiting ? Math.max(cfg.bytesPerTickPlayer(), cfg.bytesPerTickWorld() / 2) : cfg.bytesPerTickWorld();
        int start = Math.floorMod(sendCursor, n);
        boolean progress = true;
        while (progress && worldBudget > 0) {
            progress = false;
            for (int offset = 0; offset < n && worldBudget > 0; offset++) {
                Session session = active.get((start + offset) % n);
                if (session.readyToSend.isEmpty() || session.byteBudget <= 0) continue;
                // Pick the highest-priority (nearest in spiral order) ready tile for this player.
                long chosen = Long.MIN_VALUE;
                CubePayloads.ZoomTile tile = null;
                for (int i = 0; i < session.wanted.size(); i++) {
                    long col = session.wanted.getLong(i);
                    CubePayloads.ZoomTile candidate = session.readyToSend.get(col);
                    if (candidate != null) { chosen = col; tile = candidate; break; }
                }
                if (tile == null) continue;
                int size = Math.max(1, tile.size());
                // Allow a single oversized tile (> bytesPerTickPlayer) once the player has accumulated a full tick budget, carrying deficit forward.
                boolean playerAllows = session.byteBudget >= size || session.byteBudget >= cfg.bytesPerTickPlayer();
                if (!playerAllows) continue;

                session.readyToSend.remove(chosen);
                session.player.send(tile);
                session.sentRevision.put(chosen, tile.revision());
                session.byteBudget -= size;
                worldBudget -= size;
                progress = true;
            }
        }
        sendCursor = (start + 1) % n;
    }

    private void cancelUnwantedFor(Session session) {
        List<InFlightJob> toCancel = null;
        for (InFlightJob job : inFlightByColumn.values()) {
            if (!job.subscribers.contains(session.id)) continue;
            if (session.wantedSet.contains(job.column)) continue;
            job.subscribers.remove(session.id);
            if (session.inFlight > 0) session.inFlight--;
            if (job.subscribers.isEmpty()) {
                if (toCancel == null) toCancel = new ArrayList<>();
                toCancel.add(job);
            }
        }
        if (toCancel != null) for (InFlightJob job : toCancel) cancelJob(job);
    }

    private void clearSessionWork(Session session) {
        session.wanted.clear();
        session.wantedSet.clear();
        session.readyToSend.clear();
        session.sentRevision.clear();
        session.retryAfter.clear();
        cancelUnwantedFor(session);
        session.inFlight = 0;
    }

    private void cancelJob(InFlightJob job) {
        if (job.cancelled.compareAndSet(false, true)) cancelledJobs++;
        if (inFlightByColumn.get(job.column) == job) inFlightByColumn.remove(job.column);
        for (UUID id : job.subscribers) {
            Session session = sessions.get(id);
            if (session != null && session.inFlight > 0) session.inFlight--;
        }
        job.subscribers.clear();
    }

    private boolean isEnabled(Config cfg) {
        return cfg.enabled() && backend.offThreadSupported();
    }

    long tileRevision(long column) { return tileRevisions.get(column); }

    @Nullable private CachedTile getCache(long column, long expectedRevision) {
        CachedTile entry = lru.get(column);
        if (entry == null) return null;
        if (entry.revision() != expectedRevision) {
            evictCache(column);
            return null;
        }
        return entry;
    }

    private void putCache(long column, long revision, CubePayloads.ZoomTile payload, Config cfg) {
        int bytes = Math.max(1, payload.size());
        evictCache(column);
        lru.put(column, new CachedTile(column, revision, payload, bytes));
        cacheBytes += bytes;
        trimCache(cfg);
    }

    private void evictCache(long column) {
        CachedTile removed = lru.remove(column);
        if (removed != null) cacheBytes = Math.max(0L, cacheBytes - removed.bytes());
    }

    private void trimCache(Config cfg) {
        boolean high = MemoryPressure.high();
        int maxTiles = high ? Math.max(8, cfg.maxCacheTiles() / 4) : cfg.maxCacheTiles();
        long maxBytes = high ? Math.max(1L << 20, cfg.maxCacheBytes() / 4) : cfg.maxCacheBytes();
        Iterator<Map.Entry<Long, CachedTile>> it = lru.entrySet().iterator();
        while ((lru.size() > maxTiles || cacheBytes > maxBytes) && it.hasNext()) {
            CachedTile oldest = it.next().getValue();
            it.remove();
            cacheBytes = Math.max(0L, cacheBytes - oldest.bytes());
        }
    }

    private static boolean sameAim(@Nullable ZoomAimValidator.Validated a, ZoomAimValidator.Validated b) {
        if (a == null) return false;
        double dx = a.eyeX() - b.eyeX(), dy = a.eyeY() - b.eyeY(), dz = a.eyeZ() - b.eyeZ();
        if (dx * dx + dy * dy + dz * dz > 0.0625) return false;
        double dot = a.lookX() * b.lookX() + a.lookY() * b.lookY() + a.lookZ() * b.lookZ();
        if (dot < 0.9999) return false;
        return a.radius() == b.radius()
                && Math.abs(a.curvature() - b.curvature()) < 1e-4f
                && Math.abs(a.nearReach() - b.nearReach()) < 8.0;
    }

    /** Server thread, on world unload or server stop. Cancels all jobs and clears all state and LRU cache. */
    public void close() {
        if (closed) return;
        closed = true;
        for (InFlightJob job : new ArrayList<>(inFlightByColumn.values())) cancelJob(job);
        inFlightByColumn.clear();
        sessions.clear();
        liveCopies.clear();
        completedRays.clear();
        completedTiles.clear();
        lru.clear();
        cacheBytes = 0L;
        tileRevisions.clear();
    }

    // Package-private diagnostics & test accessors
    int sessionCount() { return sessions.size(); }
    int inFlightCount() { return inFlightByColumn.size(); }
    int cacheSize() { return lru.size(); }
    long cacheBytes() { return cacheBytes; }
    int cancelledJobs() { return cancelledJobs; }
    int startedJobs() { return startedJobs; }
    int cacheHits() { return cacheHits; }
    int queuedLiveCopies() { return liveCopies.size(); }
    int capsRevision() { return capsRevision; }
}
