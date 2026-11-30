package io.github.pirut.chunks3.far;

import io.github.pirut.chunks3.Cubic;
import io.github.pirut.chunks3.util.MemoryPressure;
import io.github.pirut.chunks3.util.NamedThreads;
import io.github.pirut.chunks3.CubeCodec;
import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.CubeStorage;
import io.github.pirut.chunks3.Timings;
import io.github.pirut.chunks3.gen.CubeGenerator;
import io.github.pirut.chunks3.gen.FarColumn;
import io.github.pirut.chunks3.gen.FarSurfacePacket;
import io.github.pirut.chunks3.net.CubePayloads;
import io.github.pirut.chunks3.net.Throttle;
import io.github.pirut.chunks3.diagnostics.PerfFailures;
import io.github.pirut.chunks3.platform.Platform;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import javax.annotation.Nullable;
import net.minecraft.core.Holder;
import net.minecraft.core.IdMap;
import net.minecraft.core.Registry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;

/**
 * Makes far-terrain columns for players on low-priority workers, so they never hold up the cubes
 * players stand in. Columns come from the generator with every saved cube folded in, and are
 * remade and pushed again when a player's edits are saved, so builds show from afar.
 */
public final class FarServer {
    private static final int SEND_PER_TICK = 64;
    /** Most quick stand-ins sent to a player in a tick: small, and what fills the view on arriving. */
    private static final int PREVIEWS_PER_TICK = 1024;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();

    private final CubeGenerator generator;
    private final CubeStorage storage;
    private final CubeCodec codec;
    private final IdMap<Holder<Biome>> biomeIds;
    /** What players built, for the coarse levels whose voxels cover several cubes. */
    private final FarBuilds builds;
    /**
     * Whether this world's far columns only approximate its cubes (see {@link CubeGenerator#farColumnsApproximate}):
     * then every generated cube's features are summarized and laid over the far columns at every level.
     */
    private final boolean approximate;
    /** The block height the far ground stops at for features (see {@link CubeGenerator#farGroundCeiling}). */
    private final int ceiling;
    /**
     * What generated cubes hold, for an approximate generator (see {@link FarFeatureStore}); null otherwise, when
     * nothing of it is read, written or kept.
     */
    @Nullable private final FarFeatureStore features;
    /** Generated cubes whose features changed what is kept, waiting for {@link #FEATURE_TICKS} to remake columns. */
    private final ConcurrentLinkedQueue<Long> featured = new ConcurrentLinkedQueue<>();
    /** Each generated cube's latest blocks waiting to be summarized: a cube saved again before it is replaces them. */
    private final ConcurrentHashMap<Long, PalettedContainer<BlockState>> pendingFeatures = new ConcurrentHashMap<>();
    /** Keeps {@link FarFeatureStore#shed} registered for as long as this server is alive. */
    @SuppressWarnings("unused") @Nullable private final MemoryPressure.Hook featurePressure;
    /**
     * Columns to make again because what stands on them changed (features summarized, a structure laid out), oldest
     * first, each once: made at most {@link #REMAKES_PER_TICK} a tick so exploring never floods the far workers.
     * Server thread.
     */
    private final it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet remakes = new it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet();
    /** Remakes being made (one at a time per column), and those asked for again meanwhile. Server thread. */
    private final LongOpenHashSet remaking = new LongOpenHashSet(), again = new LongOpenHashSet();
    /** Each column's revision, raised whenever what it is made from changes; a column made before is not sent. Server thread. */
    private final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap revisions = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
    /** Most remakes handed to the far workers a tick. */
    static final int REMAKES_PER_TICK = Math.max(1, Integer.getInteger("chunks3.far.remakesPerTick", 8));
    /** Columns sent again to a player who had them, and their bytes; remakes made and dropped as stale. */
    private final java.util.concurrent.atomic.AtomicLong replacements = new java.util.concurrent.atomic.AtomicLong(), replacementBytes = new java.util.concurrent.atomic.AtomicLong(),
            remade = new java.util.concurrent.atomic.AtomicLong(), staleRemakes = new java.util.concurrent.atomic.AtomicLong();
    /** True while saves from before summaries were kept are read; only then are live summaries noted in {@link #summarized}. */
    private volatile boolean scanning;
    /**
     * Ticks between remaking the far columns over newly generated cubes: exploring makes cubes many times a second,
     * and one remake for all of them every few seconds is plenty, since the columns near a player sit under the
     * real cubes anyway.
     */
    private static final int FEATURE_TICKS = 100;
    /** Far columns made with generated cubes' features laid over them, by level, for diagnostics. */
    private final java.util.concurrent.atomic.AtomicIntegerArray featuredColumns = new java.util.concurrent.atomic.AtomicIntegerArray(Far.MAX_LEVEL + 1);
    /** Summarizes saved builds off the server thread, in the order they were saved. */
    private final java.util.concurrent.ExecutorService summarizer = java.util.concurrent.Executors.newSingleThreadExecutor(
            NamedThreads.daemon("Far builds", Thread.MIN_PRIORITY));
    /** Coarse far columns made with a build showing, for diagnostics. */
    private final java.util.concurrent.atomic.AtomicIntegerArray builtColumns = new java.util.concurrent.atomic.AtomicIntegerArray(Far.MAX_LEVEL - Far.EDIT_LEVELS);
    /** Cube columns whose builds changed, so their coarse far columns are remade. */
    private final ConcurrentLinkedQueue<Long> rebuilt = new ConcurrentLinkedQueue<>();
    /** Cubes summarized live while older saves are read (see {@link #scanning}), which that reading then leaves alone. */
    private final Set<Long> summarized = ConcurrentHashMap.newKeySet();
    /**
     * Far workers kept busy: two on four to seven cores and half the cores less one on bigger machines (five on twelve, eleven on twenty-four), where fewer left most
     * cores idle while the far terrain took minutes to refine. They run at low priority behind the
     * cube workers. Set with {@code -Dchunks3.far.threads}.
     */
    static final int WORKERS = Math.clamp(Integer.getInteger("chunks3.far.threads", workersFor(Runtime.getRuntime().availableProcessors())), 2, 12);
    /**
     * Most far columns made at once while most of them wait on downloads, as over a new place; see
     * {@link FarWorkers}. Only {@link #WORKERS} of them use the processor, so the rest need no cores:
     * it was once the cores less two at most, when columns waiting could not be told from columns at
     * work and more at once made a four-core server answer late. Set with
     * {@code -Dchunks3.far.mostThreads}.
     */
    static final int MOST_WORKERS = Math.clamp(Integer.getInteger("chunks3.far.mostThreads", mostWorkersFor(WORKERS)), WORKERS, 64);

    /** Far workers kept at work on a machine with {@code cores} processors, when nothing sets it. */
    public static int workersFor(int cores) { return Math.clamp((cores - 2) / 2, 2, 12); }

    /** Far columns made at once with {@code workers} of them at work, when nothing sets it. */
    public static int mostWorkersFor(int workers) { return workers + 24; }

    private final FarWorkers workers = new FarWorkers("Far terrain", WORKERS, MOST_WORKERS);
    /**
     * Columns made or read this session, the ones used longest ago going first once they pass {@link #CACHE_BYTES}.
     * It was 8,192 columns emptied whenever it filled, less than half of one player's far view.
     */
    private final Recent cache = new Recent();
    /** Keeps {@link Recent#shed} registered for as long as this server is alive. */
    @SuppressWarnings("unused")
    private final MemoryPressure.Hook pressure = MemoryPressure.keep(cache::shed);
    /** The columns kept on disk with the world (see {@link FarStore}), or null when they are not kept. */
    @Nullable private final FarStore store;
    /**
     * Whether far columns are kept on disk with the world. On in a released build; a development build, which has no
     * build number to tell its columns from the next one's, keeps them only with {@code -Dchunks3.far.store=true}.
     */
    private static final String STORE = System.getProperty("chunks3.far.store", "auto");
    /**
     * Columns that are only ground, water and cover (most of those at 8-block voxels and wider) are made, sent
     * and kept as vertical runs rather than filled voxel sections; the client meshes the runs as they are.
     */
    private static final boolean PACKETS = Boolean.parseBoolean(System.getProperty("chunks3.far.surfacePackets", "true"));
    /** For checking: each column of runs is also made as sections and compared; one that differs is logged and sent as sections. */
    private static final boolean CHECK_PACKETS = Boolean.getBoolean("chunks3.far.checkPackets");
    /** Most megabytes of far columns kept on disk per world; {@code -Dchunks3.far.storeMb}, 0 for no limit. */
    private static final long STORE_BYTES = Math.max(0, Long.getLong("chunks3.far.storeMb", 2048)) << 20;
    private static final long CACHE_BYTES = 96L << 20;

    /** Any thread. Finished columns by key, least recently used first out. */
    private static final class Recent {
        private final java.util.LinkedHashMap<Long, CubePayloads.FarColumnData> columns = new java.util.LinkedHashMap<>(1024, 0.75F, true);
        private long bytes;
        synchronized CubePayloads.FarColumnData get(long key) { return columns.get(key); }
        synchronized void put(long key, CubePayloads.FarColumnData column) {
            CubePayloads.FarColumnData old = columns.put(key, column);
            bytes += column.size() - (old == null ? 0 : old.size());
            trim(MemoryPressure.high() ? CACHE_BYTES / 4 : CACHE_BYTES);
        }
        /** Drops columns at once when memory runs short, rather than on the next one stored. */
        synchronized void shed() { trim(MemoryPressure.high() ? CACHE_BYTES / 4 : CACHE_BYTES); }
        private void trim(long most) {
            for (var it = columns.values().iterator(); bytes > most && columns.size() > 1; ) {
                bytes -= it.next().size();
                it.remove();
            }
        }
        synchronized void remove(long key) {
            CubePayloads.FarColumnData old = columns.remove(key);
            if (old != null) bytes -= old.size();
        }
        synchronized boolean containsKey(long key) { return columns.containsKey(key); }
        synchronized int size() { return columns.size(); }
    }

    // Quick stand-ins ----------------------------------------------------------------------------

    /**
     * Most quick stand-ins kept, and most one player may be waiting for: all eight levels hold some
     * 17,000 columns at the default detail and 37,000 at the sharpest normal setting.
     */
    private static final int PREVIEW_CACHE = 20480, PREVIEW_QUEUE = 40960;
    /**
     * Threads that make the stand-ins: more than the real columns' few at work, since a view's worth
     * is a few seconds of work in all and the real columns make way for it (see {@link FarWorkers#giveWay}).
     * Two cores are left to the game.
     */
    private static final int PREVIEW_WORKERS = Math.clamp(Integer.getInteger("chunks3.far.previewThreads", previewWorkersFor(Runtime.getRuntime().availableProcessors(), WORKERS)), 1, 16);

    /**
     * Stand-in threads on a machine with {@code cores} processors and {@code workers} far workers, when
     * nothing sets it: the cores less two, at most eight, but never fewer than the far workers. A
     * clamp from the far workers up to eight threw on twenty or more cores, where there are more than
     * eight far workers.
     */
    public static int previewWorkersFor(int cores, int workers) { return Math.max(workers, Math.min(cores - 2, 8)); }
    /** Whether the real columns leave processors to stand-ins being made; {@code -Dchunks3.far.giveWay=false} for comparing. */
    private static final boolean GIVE_WAY = !"false".equals(System.getProperty("chunks3.far.giveWay"));
    /** Stand-ins being made and not waiting on data: the processors the real columns leave them (see {@link FarWorkers#giveWay}). */
    private final AtomicInteger previewsAtWork = new AtomicInteger();
    /** How far a player moves, in blocks, before the stand-ins' data is fetched round the new place. */
    private static final int PREVIEW_MOVE = 4 * Far.SIZE << Far.MAX_LEVEL;
    /** Whether this world's generator makes quick stand-ins for the coarsest levels (see {@link CubeGenerator#farPreviews}). */
    private final boolean previews;
    /** Whether this world's generator makes level 0's block-sized columns for zoomed views (see {@link CubeGenerator#farBlocks}). */
    private final boolean blocks;
    /**
     * Makes the stand-ins on a few low-priority threads of their own, never behind the real columns'
     * long queue: the ones players asked for first, in the order asked, then the ones made ahead of
     * an arrival.
     */
    private final java.util.concurrent.ThreadPoolExecutor previewWorkers = new java.util.concurrent.ThreadPoolExecutor(PREVIEW_WORKERS, PREVIEW_WORKERS, 30,
            java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.PriorityBlockingQueue<>(), NamedThreads.numbered("Far stand-ins", Thread.MIN_PRIORITY));
    private final java.util.concurrent.atomic.AtomicLong previewOrder = new java.util.concurrent.atomic.AtomicLong();
    private final ConcurrentHashMap<Long, CubePayloads.FarColumnData> previewCache = new ConcurrentHashMap<>();
    /** Stand-ins waiting or being made: true for one a player asked for, false for one only made ahead. */
    private final ConcurrentHashMap<Long, Boolean> previewMaking = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<CubePayloads.FarColumnData> previewsMade = new ConcurrentLinkedQueue<>();
    private final AtomicInteger previewsSent = new AtomicInteger(), previewFailures = new AtomicInteger();
    private volatile long lastPreviewFailureLog;

    /** A stand-in to make: those asked for come before those made ahead, each in the order they came. */
    private final class PreviewJob implements Runnable, Comparable<PreviewJob> {
        final long key, order;
        PreviewJob(long key, boolean asked) {
            this.key = key;
            this.order = previewOrder.getAndIncrement() + (asked ? 0 : 1L << 50);
        }
        @Override public int compareTo(PreviewJob other) { return Long.compare(order, other.order); }
        @Override public void run() {
            if (closed || cache.containsKey(key) || previewCache.containsKey(key)) { previewMaking.remove(key); return; }
            // One waiting on data uses no processor: the real columns, which mostly wait on data over a new place, start meanwhile.
            io.github.pirut.chunks3.util.DataWaits.watch(waiting -> previewsAtWork.addAndGet(waiting ? -1 : 1));
            previewsAtWork.incrementAndGet();
            try {
                FarColumn column = new FarColumn();
                generator.farPreview(Far.level(key), Far.x(key), Far.z(key), column);
                List<byte[]> sections = new ArrayList<>(column.sections.size());
                for (LevelChunkSection section : column.sections) sections.add(section == null ? new byte[0] : CubeCodec.sectionBytes(section));
                CubePayloads.FarColumnData data = new CubePayloads.FarColumnData(key, column.bottom, sections, column.drops, true);
                if (previewCache.size() > PREVIEW_CACHE) previewCache.clear();
                previewCache.put(key, data);
                previewsMade.add(data);
            } catch (RuntimeException failure) {
                // The real column comes all the same, and says so itself if its data cannot be had.
                if (closed) return;
                previewFailures.incrementAndGet();
                long now = System.currentTimeMillis();
                if (now - lastPreviewFailureLog > 10_000) {
                    lastPreviewFailureLog = now;
                    Cubic.LOGGER.warn("Could not make the stand-in for far column {} ({} failures so far)", key, previewFailures.get(), failure);
                }
            } finally {
                previewsAtWork.decrementAndGet();
                io.github.pirut.chunks3.util.DataWaits.watch(null);
                previewMaking.remove(key);
            }
        }
    }

    private void submitPreview(long key, boolean asked) {
        Boolean before = asked ? previewMaking.put(key, true) : previewMaking.putIfAbsent(key, false);
        // One made ahead that a player now asks for moves up the queue; its first place then finds it made.
        if (before == null || asked && !before) previewWorkers.execute(new PreviewJob(key, asked));
    }

    /**
     * Makes the stand-ins round a place ahead of a player arriving there, so they are ready to send
     * the moment the client asks: a travel knows where it lands seconds before it does.
     */
    public void warmPreviews(int bx, int bz) {
        if (closed || !previews) return;
        // The backdrop alone: the finer levels' stand-ins read far more, and fetched ahead they held up the landing itself.
        Far.around(bx, bz, Math.max(Far.PREVIEW_LEVEL, Far.BACKDROP_LEVEL), key -> {
            if (!cache.containsKey(key) && !previewCache.containsKey(key)) submitPreview(key, false);
        });
    }

    /**
     * Queues quick stand-ins for the coarsest levels' columns a player holds nothing for yet. Each is
     * sent as soon as it is made, ahead of the real columns, which the player asks for as before and
     * which replace them.
     */
    public void requestPreviews(ServerPlayer player, long[] keys) {
        if (closed || !previews) return;
        Session session = session(player);
        int bx = player.getBlockX(), bz = player.getBlockZ();
        boolean fine = false;
        for (long key : keys) if (Far.level(key) < Far.BACKDROP_LEVEL) { fine = true; break; }
        if (fine && (Math.abs(bx - session.preparedFineX) > PREVIEW_MOVE || Math.abs(bz - session.preparedFineZ) > PREVIEW_MOVE)) {
            session.preparedFineX = session.preparedX = bx;
            session.preparedFineZ = session.preparedZ = bz;
            net.minecraft.Util.ioPool().execute(() -> {
                try { generator.preparePreview(bx, bz); }
                catch (RuntimeException failure) { Cubic.LOGGER.warn("Could not fetch the far stand-ins' data", failure); }
            });
        } else if (Math.abs(bx - session.preparedX) > PREVIEW_MOVE || Math.abs(bz - session.preparedZ) > PREVIEW_MOVE) {
            // The little they read, all at once, rather than piece by piece as the few threads making them come to it.
            session.preparedX = bx;
            session.preparedZ = bz;
            net.minecraft.Util.ioPool().execute(() -> {
                try { generator.preparePreview(bx, bz, Far.BACKDROP_LEVEL); }
                catch (RuntimeException failure) { Cubic.LOGGER.warn("Could not fetch the far stand-ins' data", failure); }
            });
        }
        for (long key : keys) {
            // Round the player, or anywhere in reach for the few a zoomed view asks where it looks.
            if (!Far.valid(key) || !generator.farPreviews(Far.level(key)) || !Far.inReach(key, bx, bz) || session.sent.contains(key)) continue;
            CubePayloads.FarColumnData real = cache.get(key);
            if (real != null) {
                // The real column is at hand: it goes in the stand-in's place.
                if (session.queued.add(key)) session.outgoing.add(real);
                continue;
            }
            CubePayloads.FarColumnData made = previewCache.get(key);
            if (made != null) { session.queue(made); continue; }
            if (session.previewsWanted.size() >= PREVIEW_QUEUE) continue;
            session.previewsWanted.add(key);
            submitPreview(key, true);
        }
    }

    /** Stand-ins sent to players since the world opened. */
    public int previewsSent() { return previewsSent.get(); }
    /** What columns looked like, so an edited one remade the same is not sent again. */
    private final FarPrints prints = new FarPrints();
    private final ConcurrentLinkedQueue<Made> made = new ConcurrentLinkedQueue<>();
    /** Columns that could not be made, or were skipped as their player had moved away; players may ask for them again. */
    private final ConcurrentLinkedQueue<Long> failed = new ConcurrentLinkedQueue<>();
    /** Columns whose data could not be had, given back to be asked for again every few seconds. */
    private final ConcurrentLinkedQueue<Long> missing = new ConcurrentLinkedQueue<>();
    private final AtomicInteger failures = new AtomicInteger(), skipped = new AtomicInteger(), unchanged = new AtomicInteger();
    private final AtomicInteger madeRuns = new AtomicInteger(), madeDense = new AtomicInteger(), wrongRuns = new AtomicInteger();
    private volatile long lastFailureLog;
    private final Map<UUID, Session> sessions = new HashMap<>();
    /** Columns whose saved cubes changed and that players hold, to remake and push again. */
    private final LongOpenHashSet stale = new LongOpenHashSet();
    private int ticks;
    /** Set by {@link #close}; read by the far workers it interrupts. */
    private volatile boolean closed;

    /** A finished column for one player, or for everyone holding it when {@code player} is null. */
    /** A column made for a player, or (player null) remade for whoever holds it; column null when it came out the same. */
    private record Made(@Nullable UUID player, @Nullable CubePayloads.FarColumnData column, long key, int revision) {}

    private static final class Session {
        final LongOpenHashSet queued = new LongOpenHashSet();
        final LongOpenHashSet sent = new LongOpenHashSet();
        final ArrayDeque<CubePayloads.FarColumnData> outgoing = new ArrayDeque<>();
        /** Quick stand-ins asked for and not made yet, and those ready to send, which go first. */
        final LongOpenHashSet previewsWanted = new LongOpenHashSet();
        final ArrayDeque<CubePayloads.FarColumnData> previews = new ArrayDeque<>();
        /** The keys of those ready to send, so one asked for again while it waits its turn goes once. */
        final LongOpenHashSet previewsQueued = new LongOpenHashSet();
        void queue(CubePayloads.FarColumnData standIn) { if (previewsQueued.add(standIn.key())) previews.add(standIn); }
        /** Where the stand-ins' data was last fetched round. */
        int preparedX = Integer.MIN_VALUE / 2, preparedZ = Integer.MIN_VALUE / 2, preparedFineX = Integer.MIN_VALUE / 2, preparedFineZ = Integer.MIN_VALUE / 2;
        /**
         * Columns queued that are farther off than the player's own levels reach (see {@link Far#near}),
         * which a zoomed view asked for where it looks; at most {@link FarServer#ZOOMED} at once.
         */
        final LongOpenHashSet zoomed = new LongOpenHashSet();
        void unqueue(long key) {
            queued.remove(key);
            zoomed.remove(key);
        }

        /** Where the player stands, so workers can skip columns asked for before the player moved far away. */
        volatile int bx, bz;
    }

    public FarServer(CubeGenerator generator, CubeStorage storage, CubeCodec codec, Registry<Biome> biomes) {
        this.generator = generator;
        this.storage = storage;
        this.codec = codec;
        this.biomeIds = biomes.asHolderIdMap();
        this.previews = generator.farPreviews(Far.MAX_LEVEL);
        this.blocks = generator.farBlocks();
        previewWorkers.allowCoreThreadTimeOut(true);
        this.builds = new FarBuilds(storage.directory().resolveSibling("builds"));
        this.approximate = generator.farColumnsApproximate();
        this.ceiling = generator.farGroundCeiling();
        this.features = approximate ? new FarFeatureStore(storage.directory().resolveSibling("features")) : null;
        this.featurePressure = features == null ? null : MemoryPressure.keep(features::shed);
        this.store = openStore(storage.directory().resolveSibling("far"), generator, biomes);
        startScan();
    }

    /** Reads older saves in the background if builds or features have not been read from them yet. */
    private void startScan() {
        if (builds.scanned() && (features == null || features.scanned())) return;
        scanning = true;
        Thread scan = new Thread(this::scanOldSaves, "Far builds scan");
        scan.setDaemon(true);
        scan.setPriority(Thread.MIN_PRIORITY);
        scan.start();
    }

    /**
     * What kept columns must match to be used: the build, the generator and its far mode (see
     * {@link CubeGenerator#farFingerprint}), so columns made with trees and buildings never come back with them off.
     */
    static String storeStamp(String version, String commit, CubeGenerator generator, String registries) {
        String mode = generator.farFingerprint();
        return version + "|" + commit + "|" + generator.id() + (mode.isEmpty() ? "" : "|" + mode) + "|" + registries;
    }

    @Nullable private static FarStore openStore(java.nio.file.Path directory, CubeGenerator generator, Registry<Biome> biomes) {
        String version = io.github.pirut.chunks3.diagnostics.BuildInfo.version(), commit = io.github.pirut.chunks3.diagnostics.BuildInfo.commit();
        boolean released = !version.equals("development") || !commit.equals("unknown");
        if (STORE.equals("false") || !released && !STORE.equals("true")) return null;
        return new FarStore(directory, storeStamp(version, commit, generator, registryPrint(biomes)),
                STORE_BYTES, Cubic.LOGGER::info);
    }

    /**
     * What the kept columns' block state and biome ids mean, as {@code blocks=<print>/<count>,biomes=<print>/<count>}:
     * the names (and, for blocks, how many states each has) in id order. Kept columns hold those ids, so they are only
     * good for registries that give the same names the same ids; a mod added, removed or registering in another
     * order changes the print, as it must. The two halves are told apart so a log can say which one changed
     * (see {@link FarStore}); the print is the same on every boot of the same mods.
     */
    static String registryPrint(Registry<Biome> biomes) {
        long blocks = Block.BLOCK_STATE_REGISTRY.size();
        int blockCount = 0;
        for (Block block : net.minecraft.core.registries.BuiltInRegistries.BLOCK) {
            blocks = blocks * 1_000_003L + net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block).hashCode();
            blocks = blocks * 31 + block.getStateDefinition().getPossibleStates().size();
            blockCount++;
        }
        long biomeHash = 0;
        int biomeCount = 0;
        for (Biome biome : biomes) {
            biomeHash = biomeHash * 1_000_003L + String.valueOf(biomes.getKey(biome)).hashCode();
            biomeCount++;
        }
        return "blocks=" + Long.toHexString(blocks) + "/" + blockCount + ",biomes=" + Long.toHexString(biomeHash) + "/" + biomeCount;
    }

    /** A column as {@link FarStore} keeps it: everything but its key. */
    static byte[] stored(CubePayloads.FarColumnData column) {
        int size = 8 + 512 + column.packet().length;
        for (byte[] section : column.sections()) size += 4 + section.length;
        java.nio.ByteBuffer out = java.nio.ByteBuffer.allocate(size);
        // A column of runs is told from one of sections by a count no column of sections has.
        if (column.compact()) out.putInt(column.bottom()).putInt(-column.packet().length).put(column.packet());
        else {
            out.putInt(column.bottom()).putInt(column.sections().size());
            for (byte[] section : column.sections()) out.putInt(section.length).put(section);
        }
        for (short drop : column.drops()) out.putShort(drop);
        return out.array();
    }

    /** The column {@link #stored} wrote for a key; fails on bytes it did not write. */
    static CubePayloads.FarColumnData stored(long key, byte[] bytes) {
        java.nio.ByteBuffer in = java.nio.ByteBuffer.wrap(bytes);
        int bottom = in.getInt(), count = in.getInt();
        if (count < -FarSurfacePacket.MAX_BYTES || count > Far.MAX_SECTIONS) throw new IllegalArgumentException("Far column of " + count + " sections");
        byte[] packet = new byte[Math.max(0, -count)];
        in.get(packet);
        List<byte[]> sections = new ArrayList<>(Math.max(0, count));
        for (int i = 0; i < count; i++) {
            byte[] section = new byte[in.getInt()];
            in.get(section);
            sections.add(section);
        }
        short[] drops = new short[256];
        for (int i = 0; i < 256; i++) drops[i] = in.getShort();
        if (in.hasRemaining()) throw new IllegalArgumentException("Far column with bytes left over");
        return new CubePayloads.FarColumnData(key, bottom, sections, drops, packet);
    }

    /** Far columns a player asked for that have not been sent yet: its own terrain is still on its way. */
    public int waiting(UUID player) {
        Session session = sessions.get(player);
        return session == null ? 0 : session.queued.size();
    }

    /** The most columns a player's zoomed view can have queued past its own levels (see {@link Session#zoomed}). */
    private static final int ZOOMED = 4096;

    /**
     * The most columns one player can have asked for and not yet been sent. A client keeps a few hundred outstanding
     * (see {@code chunks3.far.inFlight}); without a limit a changed client could queue every column within
     * {@link Far#SLACK} of it at every level, over a million, and keep the far workers busy for hours. What is asked
     * past the limit is dropped, and a client asks again for what never comes.
     */
    static final int QUEUED = 4096;

    /** Whether a player with {@code queued} columns waiting may queue another. */
    static boolean mayQueue(int queued) { return queued < QUEUED; }

    /** Queues the columns a player asked for; ones outside that player's squares are ignored, but for a zoomed view's few. */
    public void request(ServerPlayer player, long[] keys) {
        if (closed) return;
        UUID id = player.getUUID();
        Session session = session(player);
        int bx = player.getBlockX(), bz = player.getBlockZ();
        session.bx = bx;
        session.bz = bz;
        for (long key : keys) {
            if (!mayQueue(session.queued.size())) break;
            if (!Far.valid(key) || session.queued.contains(key)) continue;
            if (Far.level(key) < Far.MIN_LEVEL && !blocks) continue;
            boolean zoomed = !Far.near(key, bx, bz);
            if (zoomed) {
                if (session.zoomed.size() >= ZOOMED || !Far.inReach(key, bx, bz)) continue;
                session.zoomed.add(key);
            }
            session.queued.add(key);
            CubePayloads.FarColumnData cached = cache.get(key);
            if (cached != null) session.outgoing.add(cached);
            else submit(id, session, key, zoomed);
        }
    }

    /** A player's session, started on its first request with word of a Mercator world's scale and whether stand-ins are to be had. */
    private Session session(ServerPlayer player) {
        Session session = sessions.get(player.getUUID());
        if (session == null) {
            sessions.put(player.getUUID(), session = new Session());
            double scale = generator.mercatorMetresPerBlock();
            // Always: it also says whether zoomed views may ask for block-sized columns.
            Platform.INSTANCE.sendToPlayer(player, new CubePayloads.FarScale(Math.max(0, scale), previews, blocks));
        }
        return session;
    }

    /** Whether cubes near players are waiting to be made; far columns then run no more than {@link #WORKERS} at once. */
    public void nearWaiting(boolean waiting) { workers.hold(waiting); }

    private void submit(@Nullable UUID player, @Nullable Session session, long key) { submit(player, session, key, false); }

    /** {@code zoomed} for a column a zoomed view asked for, which is made while the player stays within its reach. */
    private void submit(@Nullable UUID player, @Nullable Session session, long key, boolean zoomed) {
        int revision = revisions.get(key);
        workers.execute(() -> {
            // After a teleport the old place's columns can be thousands deep in the queue: skip them.
            if (session != null && !(zoomed ? Far.inReach(key, session.bx, session.bz) : Far.near(key, session.bx, session.bz))) {
                skipped.incrementAndGet();
                failed.add(key);
                return;
            }
            long start = System.nanoTime();
            try {
                CubePayloads.FarColumnData column = make(key, player != null);
                // Most saved edits (grass spreading, a placed torch) change nothing at a voxel's size.
                if (player != null || !prints.remadeSame(key)) made.add(new Made(player, column, key, revision));
                else {
                    unchanged.incrementAndGet();
                    if (player == null) made.add(new Made(null, null, key, revision));
                }
                Timings.FAR_MAKE.since(start);
            }
            catch (RuntimeException | IOException failure) {
                // Closing the world interrupts columns still being made: nothing failed, so nothing to retry or report.
                if (closed) return;
                // Missing data is asked for again a few seconds on, not at once: with a data server down it fails at once again.
                if (generator.missingData(failure)) missing.add(key);
                else failed.add(key);
                failures.incrementAndGet();
                PerfFailures.record(PerfFailures.Stage.FAR_GENERATION,failure);
                long now = System.currentTimeMillis();
                if (now - lastFailureLog > 10_000) {
                    lastFailureLog = now;
                    Cubic.LOGGER.warn("Could not make far column {} ({} failures so far)", key, failures.get(), failure);
                }
            }
        });
    }

    /** A saved cube changed: its columns at the levels that can show it get remade for everyone holding them. */
    public void edited(int cubeX, int cubeZ) {
        for (int level = Far.FINEST_LEVEL; level <= Far.EDIT_LEVELS; level++) {
            long key = Far.key(level, cubeX >> level, cubeZ >> level);
            forget(key);
            prints.edited(key);
            stale.add(key);
        }
    }

    /**
     * Server thread. Something standing over blocks minX..maxX, minZ..maxZ changed (a structure was laid out): its far
     * columns at levels up to {@code maxLevel} are made again, each once, as the remake budget allows.
     */
    public void remakeArea(int minX, int minZ, int maxX, int maxZ, int maxLevel) {
        LongOpenHashSet keys = new LongOpenHashSet();
        for (int level = Far.MIN_LEVEL; level <= Math.min(maxLevel, Far.MAX_LEVEL); level++) {
            int shift = level + 4;
            for (int z = minZ >> shift; z <= maxZ >> shift; z++) for (int x = minX >> shift; x <= maxX >> shift; x++) keys.add(Far.key(level, x, z));
        }
        for (long key : keys) remake(key);
    }

    /** Server thread. A column is to be made again: queued once, or, while being made, made once more after. */
    private void remake(long key) {
        if (remaking.contains(key)) { again.add(key); return; }
        if (!remakes.add(key)) return;
        forget(key);
        prints.edited(key);
    }

    /** A damaged save file was set aside: what was built there is gone from the ground, so from the far columns kept too. */
    public void savesLost() {
        if (store != null) store.empty();
        if (features != null) {
            // What the lost saves held stands no more: their summaries go, and the saves that remain are read again.
            summarizer.execute(() -> {
                features.wipe();
                if (!closed) startScan();
            });
        }
    }

    /** The ground under a column changed: it is made again when next wanted, not taken from memory or the disk. */
    private void forget(long key) {
        cache.remove(key);
        if (store != null) store.remove(key);
        revisions.addTo(key, 1);
    }

    private CubePayloads.FarColumnData make(long key, boolean useCache) throws IOException {
        if (useCache) {
            CubePayloads.FarColumnData cached = cache.get(key);
            if (cached != null) return cached;
            CubePayloads.FarColumnData kept = kept(key);
            if (kept != null) return kept;
        }
        // Read before the ground is: a column whose ground changes while it is made is then not kept.
        int epoch = store == null ? 0 : store.epoch(key);
        int level = Far.level(key);
        FarColumn column = build(key);
        byte[] runs = column.sections.isEmpty() && column.packet != null ? runs(level, Far.x(key), Far.z(key), column) : null;
        CubePayloads.FarColumnData data;
        if (runs != null) data = new CubePayloads.FarColumnData(key, column.bottom, List.of(), column.drops, runs);
        else {
            fold(level, Far.x(key), Far.z(key), column);
            List<byte[]> sections = new ArrayList<>(column.sections.size());
            for (LevelChunkSection section : column.sections) sections.add(section == null ? new byte[0] : CubeCodec.sectionBytes(section));
            data = new CubePayloads.FarColumnData(key, column.bottom, sections, column.drops);
        }
        (runs != null ? madeRuns : madeDense).incrementAndGet();
        prints.made(key, FarPrints.of(data));
        cache.put(key, data);
        if (store != null) store.put(key, epoch, stored(data));
        return data;
    }

    /** A column as its generator makes it, told which cubes are explored when its far columns are approximate. */
    FarColumn build(long key) {
        FarColumn column = new FarColumn();
        if (features != null) column.explored = features::covered;
        int level = Far.level(key);
        if (PACKETS) generator.farColumnCompact(level, Far.x(key), Far.z(key), column);
        else generator.farColumn(level, Far.x(key), Far.z(key), column);
        return column;
    }

    /** Lays over a column made as sections what generated cubes hold, then, last and unfiltered, what players built. */
    void fold(int level, int columnX, int columnZ, FarColumn column) throws IOException {
        if (features != null) foldFeatures(level, columnX, columnZ, column);
        if (level <= Far.EDIT_LEVELS) foldSavedCubes(level, columnX, columnZ, column);
        else foldBuilds(level, columnX, columnZ, column);
    }

    /** For tests: waits until older saves have been read and every summary asked for so far is kept. */
    void settle() throws Exception {
        while (scanning) Thread.sleep(10);
        summarizer.submit(() -> {}).get();
    }

    /**
     * A column its generator left as runs alone, ready to send that way; or null once it has been filled into
     * sections instead, because something built stands in it or (see {@link #CHECK_PACKETS}) the runs came out wrong.
     */
    @Nullable private byte[] runs(int level, int columnX, int columnZ, FarColumn column) throws IOException {
        FarSurfacePacket packet = column.packet;
        boolean built = level <= Far.EDIT_LEVELS ? edited(level, columnX, columnZ) : !builds.in(columnX << level,
                (columnX << level) + (1 << level) - 1, columnZ << level, (columnZ << level) + (1 << level) - 1).isEmpty();
        if (!built) {
            try {
                byte[] runs = packet.encode(biomeIds);
                if (!CHECK_PACKETS || sameAsDense(level, columnX, columnZ, column)) return runs;
            } catch (IOException tooLong) {
                // Sent as sections below.
            }
        }
        column.sections.addAll(packet.materialize(biomeIds));
        return null;
    }

    /** Whether a saved cube that is no longer as generated stands over a column, so the column must show it. */
    private boolean edited(int level, int columnX, int columnZ) throws IOException {
        int cubes = 1 << level, minX = columnX * cubes, minZ = columnZ * cubes;
        for (long cube : storage.savedIn(minX, minX + cubes - 1, minZ, minZ + cubes - 1)) {
            CompoundTag tag = storage.read(cube);
            if (tag != null && !tag.getBoolean(CubeCodec.UNTOUCHED)) return true;
        }
        return false;
    }

    /** The check behind {@code far.checkPackets}: the same column made the long way, compared voxel for voxel. */
    private boolean sameAsDense(int level, int columnX, int columnZ, FarColumn column) {
        FarColumn dense = new FarColumn();
        generator.farColumn(level, columnX, columnZ, dense);
        List<LevelChunkSection> filled = column.packet.materialize(biomeIds);
        boolean same = dense.bottom == column.bottom && java.util.Arrays.equals(dense.drops, column.drops) && dense.sections.size() == filled.size();
        for (int i = 0; same && i < filled.size(); i++) {
            LevelChunkSection a = dense.sections.get(i), b = filled.get(i);
            boolean emptyA = a == null || a.hasOnlyAir(), emptyB = b == null || b.hasOnlyAir();
            same = emptyA == emptyB && (emptyA || java.util.Arrays.equals(CubeCodec.sectionBytes(a), CubeCodec.sectionBytes(b)));
        }
        if (!same && wrongRuns.getAndIncrement() < 20)
            Cubic.LOGGER.warn("Far column level {} at {}, {} came out differently as runs; sent as sections", level, columnX, columnZ);
        return same;
    }

    /** The column kept on disk for a key, or null; one that can't be read back is made again. */
    @Nullable private CubePayloads.FarColumnData kept(long key) {
        if (store == null) return null;
        byte[] bytes = store.get(key);
        if (bytes == null) return null;
        CubePayloads.FarColumnData data;
        try { data = stored(key, bytes); }
        catch (RuntimeException damaged) {
            store.remove(key);
            return null;
        }
        prints.made(key, FarPrints.of(data));
        cache.put(key, data);
        return data;
    }

    // Saved cubes --------------------------------------------------------------------------------

    /**
     * Overwrites the voxels each saved cube covers with that cube's own blocks, downsampled. At level 0 the voxels
     * are blocks: each takes the saved block as it is, water and air too, so a pond filled or drained shows, and a
     * waterlogged block stays one; the voxel columns' drops then follow the ground and water as they now stand.
     */
    private void foldSavedCubes(int level, int columnX, int columnZ, FarColumn column) throws IOException {
        int perCube = 16 >> level, cubes = 1 << level;
        boolean blocks = level == Far.FINEST_LEVEL, folded = false;
        int minX = columnX * cubes, minZ = columnZ * cubes;
        for (long key : storage.savedIn(minX, minX + cubes - 1, minZ, minZ + cubes - 1)) {
            CompoundTag tag = storage.read(key);
            // Cubes saved just as generated already match the far terrain made from the generator.
            if (tag == null || tag.getBoolean(CubeCodec.UNTOUCHED)) continue;
            LevelChunkSection cube = codec.read(tag).section();
            int voxelY = (CubeKey.y(key) * 16) >> level, sectionIndex = (voxelY >> 4) - column.bottom;
            // Edits below the column's ground are out of sight from afar.
            if (sectionIndex < 0 || sectionIndex >= Far.MAX_SECTIONS) continue;
            LevelChunkSection target = section(column, sectionIndex);
            folded = true;
            int baseX = (CubeKey.x(key) - minX) * perCube, baseY = voxelY & 15, baseZ = (CubeKey.z(key) - minZ) * perCube;
            for (int y = 0; y < perCube; y++) for (int z = 0; z < perCube; z++) for (int x = 0; x < perCube; x++) {
                BlockState state = blocks ? blockVoxel(cube.getBlockState(x, y, z)) : downsample(cube, x << level, y << level, z << level, 1 << level);
                BlockState here = target.getBlockState(baseX + x, baseY + y, baseZ + z);
                if (blocks) {
                    if (here != state) target.setBlockState(baseX + x, baseY + y, baseZ + z, state, false);
                    continue;
                }
                // The generated voxels are lowered by their column's drop so the water meets its real
                // height, and a cube's own rows are not: swapping water and air between the two raised
                // the water over every saved cube into a lighter patch with a stepped outline. Edits that
                // matter from afar are to solid ground, so water and air keep the generated shape.
                if (here != state && !(waterOrAir(here) && waterOrAir(state))) target.setBlockState(baseX + x, baseY + y, baseZ + z, state, false);
            }
        }
        for (int i = 0; i < column.sections.size(); i++) {
            LevelChunkSection section = column.sections.get(i);
            if (section == null) continue;
            section.recalcBlockCounts();
            if (section.hasOnlyAir()) column.sections.set(i, null);
        }
        if (blocks && folded) blockDrops(column);
    }

    /**
     * A saved block as a level 0 voxel: itself, but water of any level, flowing or falling, is a full water voxel.
     * A far water voxel's level is the share of it filled (see {@link Far#fill}), not vanilla's flow, which read
     * falling water (level 8) as half full and left gaps down every waterfall. Waterlogged blocks stay as they are.
     */
    static BlockState blockVoxel(BlockState saved) {
        return saved.getBlock() == net.minecraft.world.level.block.Blocks.WATER ? net.minecraft.world.level.block.Blocks.WATER.defaultBlockState() : saved;
    }

    /**
     * A level 0 column's drops from its blocks: none under ground or a block on top, and under water the ninth of a
     * block that a still water block's surface stands below its top, as the near water is drawn (see {@link Far#WATER_SURFACE}).
     */
    static void blockDrops(FarColumn column) {
        short water = (short) Math.round((1 - Far.WATER_SURFACE) * Far.DROP_UNIT);
        for (int cell = 0; cell < 256; cell++) {
            int x = cell & 15, z = cell >> 4;
            BlockState top = null;
            for (int si = column.sections.size() - 1; si >= 0 && top == null; si--) {
                LevelChunkSection section = column.sections.get(si);
                if (section == null || section.hasOnlyAir()) continue;
                for (int y = 15; y >= 0; y--) {
                    BlockState state = section.getBlockState(x, y, z);
                    if (!state.isAir()) { top = state; break; }
                }
            }
            column.drops[cell] = top != null && top.getBlock() == net.minecraft.world.level.block.Blocks.WATER ? water : 0;
        }
    }

    /**
     * Lays the features of the generated cubes under a column over it, at any level (see {@link FarOverlay}): what
     * those cubes hold above their ground (trees, buildings, builds) stands on the far ground block column by block
     * column, so explored land shows its real forests and villages where the generator could only guess.
     */
    private void foldFeatures(int level, int columnX, int columnZ, FarColumn column) {
        int cubes = Math.max(1, Far.width(level) >> 4), minX = (columnX * Far.width(level)) >> 4, minZ = (columnZ * Far.width(level)) >> 4;
        var found = features.in(minX, minX + cubes - 1, minZ, minZ + cubes - 1);
        if (found.isEmpty()) return;
        FarOverlay overlay = new FarOverlay(column, level, columnX, columnZ, ceiling);
        for (var entry : found.long2ObjectEntrySet()) {
            long cube = entry.getLongKey();
            FarBuilds.Summary summary = entry.getValue();
            int baseX = CubeKey.x(cube) << 4, baseY = CubeKey.y(cube) << 4, baseZ = CubeKey.z(cube) << 4;
            byte[] tops = summary.tops();
            for (int i = 0; i < 256; i++) {
                if (tops[i] < 0) continue;
                overlay.column(baseX + (i & 15), baseZ + (i >> 4), baseY + summary.low(), baseY + tops[i], summary.block(), summary.block());
            }
        }
        if (overlay.apply(this::section) > 0) featuredColumns.incrementAndGet(level);
    }

    /** Stands the summarized builds under a coarse column on its ground. */
    private void foldBuilds(int level, int columnX, int columnZ, FarColumn column) {
        int cubes = 1 << level, minX = columnX * cubes, minZ = columnZ * cubes;
        var found = builds.in(minX, minX + cubes - 1, minZ, minZ + cubes - 1);
        if (found.isEmpty()) return;
        if (FarBuilds.fold(level, columnX, columnZ, found, column, this::section) > 0) builtColumns.incrementAndGet(level - Far.EDIT_LEVELS - 1);
        for (int i = 0; i < column.sections.size(); i++) {
            LevelChunkSection section = column.sections.get(i);
            if (section != null) section.recalcBlockCounts();
        }
    }

    // Builds -------------------------------------------------------------------------------------

    /**
     * An edited cube was saved: its build is summarized in the background, and the coarse columns
     * over it are remade if that changed. {@code states} must be the caller's own copy.
     */
    public void summarize(long cubeKey, PalettedContainer<BlockState> states) {
        if (closed) return;
        if (scanning) summarized.add(cubeKey);
        summarizer.execute(() -> {
            try {
                int x = CubeKey.x(cubeKey), y = CubeKey.y(cubeKey), z = CubeKey.z(cubeKey);
                if (builds.put(cubeKey, FarBuilds.summarize(states, x, y, z, generator::surfaceY))) rebuilt.add(cubeKey);
            } catch (RuntimeException failure) {
                Cubic.LOGGER.warn("Could not summarize the build in cube {}", CubeKey.toString(cubeKey), failure);
            }
        });
    }

    /** Whether far columns lay generated cubes' features over themselves (see {@link CubeGenerator#farColumnsApproximate}). */
    public boolean approximate() { return approximate; }

    /**
     * For an approximate generator: a cube was generated or saved. A cube in its column's surface band (checked here,
     * so nothing else is queued) has its features summarized in the background, its height marked covered, and the far
     * columns over it remade a little later if that changed anything. A cube saved again before its summary is made
     * replaces the blocks waiting, so each cube is summarized once, from its latest blocks. {@code states} must not
     * change afterwards (a copy, or a cube's own blocks once stored).
     */
    public void generated(long cubeKey, PalettedContainer<BlockState> states) {
        if (closed || features == null) return;
        int x = CubeKey.x(cubeKey), y = CubeKey.y(cubeKey), z = CubeKey.z(cubeKey);
        if (!atSurface(x, y, z)) return;
        if (scanning) summarized.add(cubeKey);
        if (pendingFeatures.put(cubeKey, states) != null) return;
        summarizer.execute(() -> {
            // Still summarized while the world closes: the cube is saved, and its summary is owed to the next opening.
            PalettedContainer<BlockState> latest = pendingFeatures.remove(cubeKey);
            if (latest == null) return;
            try {
                boolean changed = features.cover(x, y, z);
                changed |= features.put(cubeKey, FarBuilds.summarizeFeatures(latest));
                if (changed) featured.add(cubeKey);
            } catch (RuntimeException failure) {
                Cubic.LOGGER.warn("Could not summarize the features in cube {}", CubeKey.toString(cubeKey), failure);
            }
        });
    }

    /** Whether a cube's features are summarized at all: only for an approximate generator, and only at its column's surface. */
    public boolean featuresAt(long cubeKey) {
        return features != null && !closed && atSurface(CubeKey.x(cubeKey), CubeKey.y(cubeKey), CubeKey.z(cubeKey));
    }

    /** Whether a cube reaches the band its column's ground and what stands on it can take: from 16 under to 64 over. */
    private boolean atSurface(int cubeX, int cubeY, int cubeZ) {
        int surface = generator.surfaceY((cubeX << 4) + 8, (cubeZ << 4) + 8), bottom = cubeY << 4;
        return bottom + 15 >= surface - 16 && bottom <= surface + 64;
    }

    /**
     * Reads the builds in every edited cube saved before build summaries were kept and, for an approximate generator,
     * the features of every cube at the surface saved before feature summaries were. Each cube is read here but kept
     * on the summarizer, in order with live summaries: one a live summary reached first (see {@link #summarized}) is
     * left alone, so a feature or build removed meanwhile never comes back.
     */
    private void scanOldSaves() {
        long start = System.nanoTime();
        boolean readBuilds = !builds.scanned(), readFeatures = features != null && !features.scanned();
        int[] counts = new int[3];
        try {
            storage.forEachSaved((cubeKey, tag) -> {
                if (closed) throw new java.util.concurrent.CancellationException();
                int x = CubeKey.x(cubeKey), y = CubeKey.y(cubeKey), z = CubeKey.z(cubeKey);
                boolean untouched = tag.getBoolean(CubeCodec.UNTOUCHED), wantBuild = readBuilds && !untouched, wantFeatures = readFeatures && atSurface(x, y, z);
                if (!wantBuild && !wantFeatures) return;
                PalettedContainerRO<BlockState> states = codec.read(tag).section().getStates();
                FarBuilds.Summary build = wantBuild ? FarBuilds.summarize(states, x, y, z, generator::surfaceY) : null;
                FarBuilds.Summary feature = wantFeatures ? FarBuilds.summarizeFeatures(states) : null;
                counts[0]++;
                summarizer.execute(() -> {
                    if (summarized.contains(cubeKey)) return;
                    if (build != null && builds.putIfAbsent(cubeKey, build)) { counts[1]++; rebuilt.add(cubeKey); }
                    if (wantFeatures) {
                        boolean changed = features.cover(x, y, z);
                        if (feature != null) { changed |= features.putIfAbsent(cubeKey, feature); counts[2]++; }
                        if (changed) featured.add(cubeKey);
                    }
                });
            });
            summarizer.execute(() -> {
                try {
                    builds.flush();
                    if (readBuilds) builds.markScanned();
                    if (readFeatures) { features.flush(); features.markScanned(); }
                    if (counts[0] > 0) Cubic.LOGGER.info("Far terrain: read {} cubes saved before ({} builds, {} with features), in {} ms",
                            counts[0], counts[1], counts[2], (System.nanoTime() - start) / 1_000_000);
                } catch (IOException failure) {
                    Cubic.LOGGER.warn("Could not mark the older saves read for far terrain", failure);
                } finally {
                    scanning = false;
                    summarized.clear();
                }
            });
        } catch (java.util.concurrent.CancellationException stopped) {
            // The world closed first; the next opening reads them again.
        } catch (IOException | RuntimeException failure) {
            Cubic.LOGGER.warn("Could not read the builds of older saves for far terrain", failure);
        }
    }

    /** Writes the build summaries that changed. */
    public void flush() {
        if (closed) return;
        summarizer.execute(builds::flush);
        if (features != null) summarizer.execute(features::flush);
    }

    private static boolean waterOrAir(BlockState state) { return state.isAir() || state.getBlock() == Blocks.WATER; }

    private LevelChunkSection section(FarColumn column, int index) {
        while (column.sections.size() <= index) column.sections.add(null);
        LevelChunkSection section = column.sections.get(index);
        if (section != null) return section;
        Holder<Biome> biome = null;
        for (LevelChunkSection other : column.sections) if (other != null) { biome = other.getBiomes().get(2, 2, 2); break; }
        if (biome == null) biome = biomeIds.byIdOrThrow(0);
        section = new LevelChunkSection(new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, AIR, PalettedContainer.Strategy.SECTION_STATES),
                new PalettedContainer<>(biomeIds, biome, PalettedContainer.Strategy.SECTION_BIOMES));
        column.sections.set(index, section);
        return section;
    }

    /**
     * The block standing for a size^3 box of a cube: the most common of the blocks seen from above
     * in each of its block columns once a quarter of it is solid, else water up to the highest
     * water in it, else air.
     */
    private static BlockState downsample(LevelChunkSection cube, int x0, int y0, int z0, int size) {
        int solid = 0, water = -1;
        Map<BlockState, Integer> seen = new IdentityHashMap<>();
        for (int z = z0; z < z0 + size; z++) for (int x = x0; x < x0 + size; x++) {
            boolean top = true;
            for (int y = y0 + size - 1; y >= y0; y--) {
                BlockState state = cube.getBlockState(x, y, z);
                if (state.isAir()) continue;
                // Plants and waterlogged blocks under water read as water from afar.
                boolean isWater = state.getFluidState().is(FluidTags.WATER);
                if (isWater) water = Math.max(water, y);
                else solid++;
                if (top && !isWater) { seen.merge(state, 1, Integer::sum); top = false; }
            }
        }
        if (solid * 4 < size * size * size) {
            BlockState filled = water < 0 ? null : Far.water(water - y0 + Far.WATER_SURFACE, size);
            return filled == null ? AIR : filled;
        }
        BlockState best = AIR;
        int most = 0;
        for (var entry : seen.entrySet()) if (entry.getValue() > most) { most = entry.getValue(); best = entry.getKey(); }
        return best;
    }

    // Sending ------------------------------------------------------------------------------------

    /** Sends finished columns, a few per player per tick, remakes edited ones and forgets players who left. */
    public void tick(Iterable<ServerPlayer> players) {
        ticks++;
        for (Long key; (key = failed.poll()) != null; ) {
            for (Session session : sessions.values()) session.unqueue(key);
            remadeDone(key);
        }
        if (ticks % 100 == 0) for (Long key; (key = missing.poll()) != null; ) for (Session session : sessions.values()) session.unqueue(key);
        if (ticks % FEATURE_TICKS == 0) {
            // Every column over the cubes summarized lately, each once, before any is forgotten.
            LongOpenHashSet columns = new LongOpenHashSet();
            for (Long cube; (cube = featured.poll()) != null; ) {
                int cubeX = CubeKey.x(cube), cubeZ = CubeKey.z(cube);
                for (int level = Far.MIN_LEVEL; level <= Far.MAX_LEVEL; level++) columns.add(Far.key(level, cubeX >> level, cubeZ >> level));
            }
            for (long key : columns) remake(key);
        }
        for (Long cube; (cube = rebuilt.poll()) != null; ) {
            int cubeX = CubeKey.x(cube), cubeZ = CubeKey.z(cube);
            for (int level = Far.EDIT_LEVELS + 1; level <= Far.MAX_LEVEL; level++) {
                long key = Far.key(level, cubeX >> level, cubeZ >> level);
                forget(key);
                prints.edited(key);
                stale.add(key);
            }
        }
        workers.giveWay(GIVE_WAY ? previewsAtWork.get() : 0);
        for (CubePayloads.FarColumnData standIn; (standIn = previewsMade.poll()) != null; )
            for (Session session : sessions.values()) if (session.previewsWanted.remove(standIn.key())) session.queue(standIn);
        for (Made done; (done = made.poll()) != null; ) {
            // Made from what stood before a newer change: never sent, and its copy in memory and on disk goes too.
            if (done.revision != revisions.get(done.key)) {
                staleRemakes.incrementAndGet();
                cache.remove(done.key);
                if (store != null) store.remove(done.key);
                if (done.player == null) {
                    again.add(done.key);
                    remadeDone(done.key);
                } else {
                    Session session = sessions.get(done.player);
                    if (session != null) session.unqueue(done.key);
                }
                continue;
            }
            if (done.player != null) {
                Session session = sessions.get(done.player);
                if (session != null) session.outgoing.add(done.column);
                continue;
            }
            remadeDone(done.key);
            if (done.column == null) continue;
            remade.incrementAndGet();
            for (Session session : sessions.values()) if (session.sent.contains(done.key)) session.outgoing.add(done.column);
        }
        if (!stale.isEmpty()) {
            for (LongIterator it = stale.iterator(); it.hasNext(); ) {
                long key = it.nextLong();
                if (remaking.contains(key)) { again.add(key); continue; }
                if (held(key)) { remaking.add(key); submit(null, null, key); }
                else prints.dropped(key);
            }
            stale.clear();
        }
        // Revisions only matter while a column could be in the making; forget them once there are many.
        if (revisions.size() > 1 << 16) revisions.keySet().removeIf(key -> !remaking.contains(key));
        // Remakes, oldest first, a few a tick; one no player holds any more is only forgotten.
        for (int n = 0; n < REMAKES_PER_TICK && !remakes.isEmpty(); ) {
            long key = remakes.removeFirstLong();
            if (!held(key)) { prints.dropped(key); continue; }
            remaking.add(key);
            submit(null, null, key);
            n++;
        }
        Set<UUID> present = new HashSet<>();
        for (ServerPlayer player : players) {
            present.add(player.getUUID());
            Session session = sessions.get(player.getUUID());
            if (session == null) continue;
            session.bx = player.getBlockX();
            session.bz = player.getBlockZ();
            int bytes = Throttle.allowance(player), n = 0;
            // Stand-ins first: they are what fills the view at once. One whose real column went out already is dropped.
            for (int standIns = 0; standIns < PREVIEWS_PER_TICK && bytes > 0 && !session.previews.isEmpty(); ) {
                CubePayloads.FarColumnData standIn = session.previews.poll();
                session.previewsQueued.remove(standIn.key());
                if (session.sent.contains(standIn.key())) continue;
                Platform.INSTANCE.sendToPlayer(player, standIn);
                previewsSent.incrementAndGet();
                bytes -= standIn.size();
                standIns++;
            }
            for (; n < SEND_PER_TICK && bytes > 0 && !session.outgoing.isEmpty(); n++) {
                CubePayloads.FarColumnData column = session.outgoing.poll();
                session.unqueue(column.key());
                if (session.sent.contains(column.key())) {
                    replacements.incrementAndGet();
                    replacementBytes.addAndGet(column.size());
                }
                session.sent.add(column.key());
                Platform.INSTANCE.sendToPlayer(player, column);
                bytes -= column.size();
            }
            if (ticks % 200 == 0) {
                int bx = player.getBlockX(), bz = player.getBlockZ();
                session.sent.removeIf(key -> !Far.near(key, bx, bz));
                session.previewsWanted.removeIf(key -> !Far.inReach(key, bx, bz));
            }
        }
        sessions.keySet().retainAll(present);
    }

    private boolean held(long key) {
        for (Session session : sessions.values()) if (session.sent.contains(key)) return true;
        return false;
    }

    /** A remake of a column finished (or failed or was dropped): one asked for meanwhile is queued now. */
    private void remadeDone(long key) {
        if (!remaking.remove(key)) return;
        if (again.remove(key)) remake(key);
    }

    /** Replacements sent and remakes made, for diagnostics and the play-test. */
    public String remakes() {
        return remade.get() + " columns remade (" + staleRemakes.get() + " dropped as stale, " + remakes.size() + " waiting), "
                + replacements.get() + " sent again to players who had them (" + (replacementBytes.get() >> 10) + " KiB)";
    }

    public int cached() { return cache.size(); }
    /** What the columns kept on disk have saved so far, for diagnostics. */
    public String stored() { return store == null ? "far columns not kept on disk" : store.describe(); }
    /** How many far columns were made as runs and how many as sections, and with {@code far.checkPackets} how many runs came out wrong. */
    public String made() {
        return madeRuns.get() + " far columns made as runs, " + madeDense.get() + " as sections"
                + (CHECK_PACKETS ? ", " + wrongRuns.get() + " runs differed from their sections" : "");
    }
    /** Builds kept for the coarse levels, and how many coarse columns have shown one. */
    public String builds() {
        StringBuilder levels = new StringBuilder();
        for (int i = 0; i < builtColumns.length(); i++) levels.append(i == 0 ? "" : ", ").append("level ").append(Far.EDIT_LEVELS + 1 + i).append(": ").append(builtColumns.get(i));
        String built = builds.cubes() + " cubes with builds, shown in coarse far columns made (" + levels + ")";
        if (features == null) return built;
        StringBuilder made = new StringBuilder();
        for (int level = Far.MIN_LEVEL; level <= Far.MAX_LEVEL; level++) made.append(level == Far.MIN_LEVEL ? "" : ", ").append(featuredColumns.get(level));
        return built + "; " + features.cubes() + " generated cubes with features in " + features.held() + " pages held, laid over far columns made (" + made + ")";
    }
    /** Columns skipped because their player had moved far away before their turn came. */
    public int skipped() { return skipped.get(); }
    /** Edited columns remade the same as before, so not sent again. */
    public int unchanged() { return unchanged.get(); }

    public void close() {
        closed = true;
        workers.shutdownNow();
        previewWorkers.shutdownNow();
        // Summaries already asked for are written before the thread ends.
        summarizer.execute(builds::flush);
        if (features != null) summarizer.execute(features::flush);
        summarizer.shutdown();
        try { summarizer.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS); }
        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
        sessions.clear();
        if (store != null) store.close();
    }
}
