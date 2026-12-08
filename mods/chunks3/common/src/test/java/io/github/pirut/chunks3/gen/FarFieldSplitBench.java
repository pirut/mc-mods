package io.github.pirut.chunks3.gen;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.pirut.chunks3.far.Far;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.lang.management.ManagementFactory;
import java.util.Locale;
import net.minecraft.data.registries.VanillaRegistries;
import org.junit.jupiter.api.Test;

/** Splits a far column's making time: ground and surface samples alone against the whole column. {@code CHUNKS3_SPLIT_BENCH=1}. */
class FarFieldSplitBench {
    private static volatile Object sink;
    @Test void bench() {
        assumeTrue("1".equals(System.getenv("CHUNKS3_SPLIT_BENCH")));
        var bean = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        var biomes = SurfacePacketFixtures.biomes();
        int n = Integer.parseInt(System.getenv().getOrDefault("CHUNKS3_SPLIT_BENCH_N", "150"));
        for (int round = 1; round <= 2; round++) {
            for (int level = Integer.parseInt(System.getenv().getOrDefault("CHUNKS3_SPLIT_BENCH_MIN", "1")); level <= Integer.parseInt(System.getenv().getOrDefault("CHUNKS3_SPLIT_BENCH_MAX", "8")); level++) {
                double[] ms = new double[4];
                for (int mode = 0; mode < 4; mode++) {
                    if (System.getenv("CHUNKS3_SPLIT_BENCH_MODE") != null && mode != Integer.parseInt(System.getenv("CHUNKS3_SPLIT_BENCH_MODE"))) continue;
                    var gen = new OverworldGenerator(12345L, biomes, VanillaRegistries.createLookup());
                    int lv = level;
                    LongArrayList keys = new LongArrayList();
                    Far.around(3000, -2000, key -> { if (Far.level(key) == lv) keys.add(key); });
                    // Neighbours share the trees and ground read past a column's edge, as columns made for a player do.
                    boolean packed = "1".equals(System.getenv("CHUNKS3_SPLIT_BENCH_PACKED"));
                    if (packed) keys.sort((p, q) -> Far.x(p) != Far.x(q) ? Integer.compare(Far.x(p), Far.x(q)) : Integer.compare(Far.z(p), Far.z(q)));
                    if (mode == 2 && round == 1) System.out.println("SPLIT level=" + lv + " columns=" + keys.size());
                    long c0 = bean.getCurrentThreadCpuTime();
                    for (int i = 0; i < n; i++) {
                        long key = keys.getLong(packed ? i % keys.size() : i * (keys.size() / n));
                        int cx = Far.x(key), cz = Far.z(key);
                        if (mode == 0 || mode == 1) {
                            int v = 1 << level, width = 16 * v, x0 = cx * width, z0 = cz * width, half = v >> 1;
                            int[] ground = new int[324], water = new int[324], sample = new int[2];
                            for (int j = 0; j < 18; j++) for (int k = 0; k < 18; k++) {
                                if (mode == 1) gen.previewGround(level, x0 + (k - 1) * v + half, z0 + (j - 1) * v + half, sample);
                                else gen.farGround(level, x0 + (k - 1) * v + half, z0 + (j - 1) * v + half, sample);
                                ground[j * 18 + k] = sample[0]; water[j * 18 + k] = sample[1];
                            }
                            Object last = null;
                            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                                int g = (z + 1) * 18 + x + 1;
                                int slope = (Math.abs(ground[g + 1] - ground[g - 1]) + Math.abs(ground[g + 18] - ground[g - 18])) / v;
                                last = mode == 1 ? gen.previewSurface(level, x0 + x * v + half, z0 + z * v + half, ground[g], water[g], slope)
                                        : gen.farSurface(level, x0 + x * v + half, z0 + z * v + half, ground[g], water[g], slope);
                            }
                            sink = last;
                        } else {
                            FarColumn column = new FarColumn();
                            if (mode == 2) gen.farColumnCompact(level, cx, cz, column); else gen.farPreview(level, cx, cz, column);
                            sink = column;
                        }
                    }
                    ms[mode] = (bean.getCurrentThreadCpuTime() - c0) / 1e6 / n;
                }
                System.out.printf(Locale.ROOT, "SPLIT round=%d level=%d fieldMs=%.3f previewFieldMs=%.3f columnMs=%.3f previewColumnMs=%.3f%n",
                        round, level, ms[0], ms[1], ms[2], ms[3]);
            }
        }
    }
}
