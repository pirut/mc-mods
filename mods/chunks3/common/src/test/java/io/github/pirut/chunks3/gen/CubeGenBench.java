package io.github.pirut.chunks3.gen;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.pirut.chunks3.CubeOffsets;
import io.github.pirut.chunks3.far.Far;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.lang.management.ManagementFactory;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.Test;

/**
 * Times the Cubic world type's generator without a game: the cubes round a player and the far columns of every
 * level, at a few places, with a fingerprint of everything made so a speed-up can be shown to leave the world
 * as it was. Needs no network. Off unless asked for: {@code CHUNKS3_GEN_BENCH=1}, with optional
 * {@code CHUNKS3_GEN_BENCH_THREADS} (default 2), {@code CHUNKS3_GEN_BENCH_FAR} (far columns per level and place,
 * default 300), {@code CHUNKS3_GEN_BENCH_ROUNDS} (default 2; the last round's times are the warm ones).
 */
class CubeGenBench {
    private static final int[][] PLACES = {{0, 0}, {3000, -2000}, {-6000, 4000}, {20000, 5000}};
    private static final com.sun.management.ThreadMXBean CPU = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();

    @Test void bench() throws Exception {
        assumeTrue("1".equals(System.getenv("CHUNKS3_GEN_BENCH")));
        int threads = Integer.parseInt(System.getenv().getOrDefault("CHUNKS3_GEN_BENCH_THREADS", "2"));
        int farPerLevel = Integer.parseInt(System.getenv().getOrDefault("CHUNKS3_GEN_BENCH_FAR", "300"));
        int rounds = Integer.parseInt(System.getenv().getOrDefault("CHUNKS3_GEN_BENCH_ROUNDS", "2"));
        var biomes = SurfacePacketFixtures.biomes();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            for (int round = 1; round <= rounds; round++) {
                // A fresh generator each round: nothing remembered from the round before, only a warm JVM.
                var gen = new OverworldGenerator(12345L, biomes, VanillaRegistries.createLookup());
                MessageDigest all = MessageDigest.getInstance("SHA-256");
                double cubeCpu = 0, cubeWall = 0; long cubes = 0;
                double[] farCpu = new double[Far.MAX_LEVEL + 1]; long[] farCount = new long[Far.MAX_LEVEL + 1];
                for (int[] place : PLACES) {
                    int px = place[0], pz = place[1], py = gen.surfaceY(px, pz);
                    CubeOffsets offsets = CubeOffsets.of(8, 5);
                    List<Future<LevelChunkSection>> made = new ArrayList<>();
                    AtomicLong cpu = new AtomicLong();
                    long t0 = System.nanoTime();
                    for (int i = 0; i < offsets.size(); i++) {
                        int cx = (px >> 4) + offsets.dx(i), cy = (py >> 4) + offsets.dy(i), cz = (pz >> 4) + offsets.dz(i);
                        made.add(pool.submit(() -> {
                            long c0 = CPU.getCurrentThreadCpuTime();
                            LevelChunkSection section = gen.generate(cx, cy, cz, new ArrayList<>(), new ArrayList<>());
                            cpu.addAndGet(CPU.getCurrentThreadCpuTime() - c0);
                            return section;
                        }));
                    }
                    for (Future<LevelChunkSection> f : made) canonical(all, f.get());
                    cubeWall += (System.nanoTime() - t0) / 1e6; cubeCpu += cpu.get() / 1e6; cubes += offsets.size();
                    for (int level = Far.MIN_LEVEL; level <= Far.MAX_LEVEL; level++) {
                        int lv = level;
                        LongArrayList keys = new LongArrayList();
                        Far.around(px, pz, key -> { if (Far.level(key) == lv) keys.add(key); });
                        int fx = Far.column(px, level), fz = Far.column(pz, level);
                        keys.sort((a, b) -> Long.compare(distance(a, fx, fz), distance(b, fx, fz)));
                        int n = Math.min(farPerLevel, keys.size());
                        List<Future<FarColumn>> columns = new ArrayList<>();
                        AtomicLong fcpu = new AtomicLong();
                        for (int i = 0; i < n; i++) {
                            long key = keys.getLong(i);
                            Callable<FarColumn> job = () -> {
                                long c0 = CPU.getCurrentThreadCpuTime();
                                FarColumn column = new FarColumn();
                                gen.farColumnCompact(Far.level(key), Far.x(key), Far.z(key), column);
                                fcpu.addAndGet(CPU.getCurrentThreadCpuTime() - c0);
                                return column;
                            };
                            columns.add(pool.submit(job));
                        }
                        for (Future<FarColumn> f : columns) {
                            FarColumn column = f.get();
                            all.update(java.nio.ByteBuffer.allocate(4).putInt(column.bottom).array());
                            for (short drop : column.drops) all.update((byte) drop);
                            for (LevelChunkSection section : column.packet != null ? column.packet.materialize(biomes.asHolderIdMap()) : column.sections) canonical(all, section);
                        }
                        farCpu[level] += fcpu.get() / 1e6; farCount[level] += n;
                    }
                }
                System.out.printf(Locale.ROOT, "GEN_BENCH round=%d cubes=%d cubeCpuMs=%.3f cubeWallMs=%.0f%n", round, cubes, cubeCpu / cubes, cubeWall);
                double farAll = 0; long farN = 0;
                for (int level = Far.MIN_LEVEL; level <= Far.MAX_LEVEL; level++) {
                    System.out.printf(Locale.ROOT, "GEN_BENCH round=%d farLevel=%d columns=%d cpuMsPerColumn=%.3f%n", round, level, farCount[level], farCpu[level] / farCount[level]);
                    farAll += farCpu[level]; farN += farCount[level];
                }
                System.out.printf(Locale.ROOT, "GEN_BENCH round=%d farAllCpuMsPerColumn=%.3f fingerprint=%s%n", round, farAll / farN, HexFormat.of().formatHex(all.digest()).substring(0, 16));
            }
        } finally { pool.shutdownNow(); }
    }

    /** Every block and biome of a section by registry id and name: the same for the same world, whatever order a palette filled in. */
    private static void canonical(MessageDigest digest, LevelChunkSection section) {
        if (section == null) { digest.update((byte) 0); return; }
        java.nio.ByteBuffer blocks = java.nio.ByteBuffer.allocate(4096 * 4);
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
            blocks.putInt(net.minecraft.world.level.block.Block.getId(section.getBlockState(x, y, z)));
        digest.update(blocks.array());
        for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++)
            digest.update(section.getNoiseBiome(x, y, z).unwrapKey().map(k -> k.location().toString()).orElse("?").getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static long distance(long key, int px, int pz) {
        long dx = Far.x(key) - px, dz = Far.z(key) - pz;
        return dx * dx + dz * dz;
    }
}
