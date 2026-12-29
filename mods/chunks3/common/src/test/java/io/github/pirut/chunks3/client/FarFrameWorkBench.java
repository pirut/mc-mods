package io.github.pirut.chunks3.client;

import io.github.pirut.chunks3.far.Far;
import io.github.pirut.chunks3.gen.FarColumn;
import io.github.pirut.chunks3.gen.FarSurfacePacket;
import io.github.pirut.chunks3.gen.SurfacePacketFixtures;
import io.github.pirut.chunks3.net.LocalPipe;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Arrays;
import java.util.Locale;
import org.junit.jupiter.api.Test;

/**
 * Times what far columns coming and going cost the render thread: {@code CHUNKS3_FRAME_BENCH=1}. No GL, so what
 * freeing buffers costs is not in it. Reaches the renderer by name, so the same file runs on a build from before
 * the work was spread over frames.
 */
class FarFrameWorkBench {
    private static final int SAMPLES = 24;

    /** By handle: listing the renderer's methods would load every type they name, mixin interfaces too. */
    private static MethodHandle find(String name) throws Exception {
        try { return MethodHandles.privateLookupIn(FarRenderer.class, MethodHandles.lookup()).findVirtual(FarRenderer.class, name, MethodType.methodType(void.class)); }
        catch (NoSuchMethodException missing) { return null; }
    }

    private static String line(String what, int round, double[] ms) {
        double[] sorted = ms.clone();
        Arrays.sort(sorted);
        return String.format(Locale.ROOT, "FRAMEWORK round=%d %s calls=%d total=%.2fms p50=%.3fms p99=%.3fms max=%.3fms", round, what,
                ms.length, Arrays.stream(ms).sum(), sorted[sorted.length / 2], sorted[(int) (sorted.length * 0.99)], sorted[sorted.length - 1]);
    }

    @Test void bench() throws Throwable {
        org.junit.jupiter.api.Assumptions.assumeTrue("1".equals(System.getenv("CHUNKS3_FRAME_BENCH")));
        var before = FarRendererFixture.game(FarRendererFixture.emptyGame());
        try { run(); }
        finally { FarRendererFixture.game(before); }
    }

    private static void run() throws Throwable {
        var gen = SurfacePacketFixtures.overworld(12345L);
        FarSurfacePacket[][] packets = new FarSurfacePacket[Far.MAX_LEVEL + 1][SAMPLES];
        short[][][] drops = new short[Far.MAX_LEVEL + 1][SAMPLES][];
        LongArrayList keys = new LongArrayList();
        // Two places of 17,000 columns, as before and after a trip.
        // The second a multiple of 256 columns of every level away: the worst case for FarPlaces, all its places crowded.
        for (int at = 0; at < 2; at++) Far.around(3000 + at * 256 * Far.width(Far.MAX_LEVEL), -2000, Far.MIN_LEVEL, Far.hole(), Far.outer(), keys::add);
        int[] made = new int[Far.MAX_LEVEL + 1];
        for (int i = 0; i < keys.size(); i += 7) {
            int level = Far.level(keys.getLong(i));
            if (made[level] == SAMPLES) continue;
            FarColumn column = new FarColumn();
            gen.farColumnCompact(level, Far.x(keys.getLong(i)), Far.z(keys.getLong(i)), column);
            if (column.packet == null) continue;
            packets[level][made[level]] = column.packet;
            drops[level][made[level]++] = column.drops.clone();
        }
        for (int round = 1; round <= 6; round++) {
            FarRenderer renderer = FarRendererFixture.renderer();
            Object pipe = LocalPipe.attach(FarRendererFixture.DIMENSION);
            send(keys, 0, keys.size() / 2, packets, drops, made);
            constructor(round, packets, drops, made);
            // Before: decode() once a tick. Now: installFrame() once a frame, here 60 a second.
            MethodHandle install = find("installFrame"), old = find("decode");
            var calls = new java.util.ArrayList<Double>();
            var frame = FarRenderer.class.getDeclaredField("frame");
            frame.setAccessible(true);
            var map = (it.unimi.dsi.fastutil.longs.Long2ObjectMap<?>) FarRendererFixture.get(renderer, "columns");
            long began = System.nanoTime(), next = began;
            var pace = (FarFramePace) FarRendererFixture.get(renderer, "pace");
            long frameNanos = install != null ? 1_000_000_000L / (round % 2 == 1 ? 60 : 240) : 50_000_000L;
            for (int i = 0; i < 100; i++) pace.frame(frameNanos);
            boolean second = false;
            while (map.size() < keys.size() && System.nanoTime() - began < 20_000_000_000L) {
                // The pipe holds 32,768 columns, less than both places together.
                if (!second && map.size() > keys.size() / 4) { send(keys, keys.size() / 2, keys.size(), packets, drops, made); second = true; }
                next += frameNanos;
                while (System.nanoTime() < next) Thread.sleep(0, 500_000);
                frame.setInt(renderer, frame.getInt(renderer) + 1);
                long start = System.nanoTime();
                (install != null ? install : old).invoke(renderer);
                calls.add((System.nanoTime() - start) / 1e6);
            }
            double seconds = (System.nanoTime() - began) / 1e9;
            System.out.println(line("install", round, calls.stream().mapToDouble(Double::doubleValue).toArray())
                    + String.format(Locale.ROOT, " held=%d in %.2fs", map.size(), seconds));
            // A minute on, the first place is not wanted any more.
            FarRendererFixture.set(FarRenderer.class, renderer, "wantedKeys", new LongOpenHashSet(keys.toLongArray(), keys.size() / 2, keys.size() / 2));
            FarRendererFixture.set(FarRenderer.class, renderer, "ticks", (int) FarRendererFixture.get(renderer, "ticks") + 5000);
            // Room for all of them: they go for their age alone.
            FarRendererFixture.set(FarRenderer.class, renderer, "planSize", 40_000);
            MethodHandle evict = find("evict"), slice = find("evictSlice");
            calls.clear();
            for (int i = 0, after = 0; after < (slice != null ? 10 : 1) && i < 10_000; i++) {
                if (map.size() <= keys.size() / 2) after++;
                // Each round a tick, but for its 50 ms: the slices go by the tick, not the clock.
                if (slice != null) FarRendererFixture.set(FarRenderer.class, renderer, "ticks", (int) FarRendererFixture.get(renderer, "ticks") + 1);
                long start = System.nanoTime();
                if (i == 0) evict.invoke(renderer);
                else if (slice != null) slice.invoke(renderer);
                calls.add((System.nanoTime() - start) / 1e6);
            }
            System.out.println(line("evict", round, calls.stream().mapToDouble(Double::doubleValue).toArray()) + " longest at " + java.util.stream.IntStream.range(0, calls.size()).boxed().sorted(java.util.Comparator.comparing(i -> -calls.get(i))).limit(4)
                    .map(i -> String.format(Locale.ROOT, "%d=%.2f", i, calls.get(i))).toList() + " left=" + map.size());
            LocalPipe.detach(FarRendererFixture.DIMENSION, pipe);
        }
    }

    /**
     * How often a column is meshed while a view loads: the renderer's own rules for what an arrival has meshed again,
     * with columns coming in the order they are asked for, and stand-in meshers that take {@code DONE} ticks for each of
     * at most 512 at once, first meshes first. What finishes where in a real game differs, so this is an estimate.
     */
    @SuppressWarnings("unchecked") @Test void meshesPerColumn() throws Throwable {
        org.junit.jupiter.api.Assumptions.assumeTrue("1".equals(System.getenv("CHUNKS3_FRAME_BENCH")));
        var before = FarRendererFixture.game(FarRendererFixture.emptyGame());
        final int DONE = 2;
        try {
            var gen = SurfacePacketFixtures.overworld(12345L);
            FarColumn[] samples = new FarColumn[Far.MAX_LEVEL + 1];
            LongArrayList keys = new LongArrayList();
            Far.around(3000, -2000, Far.MIN_LEVEL, Far.hole(), Far.outer(), keys::add);
            for (long key : keys) if (samples[Far.level(key)] == null) {
                FarColumn column = new FarColumn();
                gen.farColumnCompact(Far.level(key), Far.x(key), Far.z(key), column);
                if (column.packet != null) samples[Far.level(key)] = column;
            }
            keys.sort((a, b) -> Long.compare(FarRenderer.priority(a, 3000, -2000, 0, 1, Far.MIN_LEVEL, false, (level, x, z, bx, bz) -> false),
                    FarRenderer.priority(b, 3000, -2000, 0, 1, Far.MIN_LEVEL, false, (level, x, z, bx, bz) -> false)));
            for (int perTick : new int[] {50, 225, 1000}) {
                FarRenderer renderer = FarRendererFixture.renderer();
                Object pipe = LocalPipe.attach(FarRendererFixture.DIMENSION);
                var columns = (it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<FarRenderer.Column>) FarRendererFixture.get(renderer, "columns");
                var due = (java.util.Set<FarRenderer.Column>) FarRendererFixture.get(renderer, "dueColumns");
                var places = (FarPlaces<FarRenderer.Column>) FarRendererFixture.get(renderer, "places");
                var building = new java.util.ArrayDeque<java.util.Map.Entry<Integer, FarRenderer.Column>>();
                var counts = new FarWorkCounts();
                int sent = 0, tick = 1;
                for (; sent < keys.size() || !due.isEmpty() || !building.isEmpty(); tick++) {
                    FarRendererFixture.set(FarRenderer.class, renderer, "ticks", tick);
                    int until = Math.min(keys.size(), sent + perTick);
                    for (; sent < until; sent++) {
                        long key = keys.getLong(sent);
                        FarColumn sample = samples[Far.level(key)];
                        LocalPipe.sendFar(FarRendererFixture.DIMENSION, new LocalPipe.FarColumn(key, sample.packet.bottom(), null, sample.drops, sample.packet, false, 1));
                    }
                    while (columns.size() < sent) { renderer.install(); Thread.sleep(0, 200_000); }
                    while (!building.isEmpty() && building.peek().getKey() <= tick) {
                        var column = building.poll().getValue();
                        column.building = false;
                        column.meshed = true;
                        places.meshed(column);
                        if (column.stale && column.due < 0) { column.due = tick + 3; due.add(column); }
                    }
                    int now = tick;
                    var ready = due.stream().filter(column -> column.due <= now)
                            .sorted(java.util.Comparator.comparing((FarRenderer.Column column) -> !column.building).thenComparing(column -> column.meshed)).toList();
                    for (var column : ready) {
                        if (!column.building && building.size() >= 512) break;
                        column.due = -1;
                        due.remove(column);
                        if (column.building) { column.stale = true; continue; }
                        column.building = true;
                        column.stale = false;
                        counts.meshing(++column.meshings, true);
                        building.add(java.util.Map.entry(tick + DONE, column));
                    }
                }
                var found = counts.take();
                System.out.printf(Locale.ROOT, "FRAMEWORK meshes-per-column arriving=%d/tick columns=%d meshes=%d each=%.2f ticks=%d%n",
                        perTick, found.loadingFirst(), found.loadingMeshes(), found.meshesPerColumn(), tick);
                LocalPipe.detach(FarRendererFixture.DIMENSION, pipe);
            }
        } finally { FarRendererFixture.game(before); }
    }

    private static void send(LongArrayList keys, int from, int to, FarSurfacePacket[][] packets, short[][][] drops, int[] made) {
        for (int i = from; i < to; i++) {
            long key = keys.getLong(i);
            int level = Far.level(key), sample = i % Math.max(1, made[level]);
            var packet = packets[level][sample];
            LocalPipe.sendFar(FarRendererFixture.DIMENSION, new LocalPipe.FarColumn(key, packet.bottom(), null, drops[level][sample], packet, false, 1000));
        }
    }

    /** What making a column, its cells scanned and its drops copied, takes: on the render thread before, on a decoder thread now. */
    private static void constructor(int round, FarSurfacePacket[][] packets, short[][][] drops, int[] made) throws Throwable {
        var type = Class.forName(FarRenderer.class.getName() + "$Column");
        var constructor = type.getDeclaredConstructors()[0];
        constructor.setAccessible(true);
        MethodHandle unsigned = MethodHandles.privateLookupIn(FarRenderer.class, MethodHandles.lookup())
                .findStatic(FarRenderer.class, "unsigned", MethodType.methodType(char[].class, short[].class));
        int n = 0;
        Object keep = null;
        long start = System.nanoTime();
        for (int again = 0; again < 100; again++) for (int level = Far.MIN_LEVEL; level <= Far.MAX_LEVEL; level++) for (int i = 0; i < made[level]; i++) {
            var packet = packets[level][i];
            keep = constructor.newInstance(Far.key(level, i, again), packet.bottom(), null, (char[]) unsigned.invoke(drops[level][i]), packet, false);
            n++;
        }
        double nanos = System.nanoTime() - start;
        System.out.printf(Locale.ROOT, "FRAMEWORK round=%d new-column n=%d mean=%.2fus kept=%b%n", round, n, nanos / 1e3 / n, keep != null);
    }
}
