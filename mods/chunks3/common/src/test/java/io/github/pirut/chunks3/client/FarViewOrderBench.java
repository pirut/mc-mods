package io.github.pirut.chunks3.client;

import io.github.pirut.chunks3.gen.SurfacePacketFixtures;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

/**
 * How soon a new view is sent to a player who turns round or teleports while the last one is still coming, over a
 * Cubic world's own far terrain (see {@link FarViewOrderSim}). Run with {@code CHUNKS3_VIEW_ORDER_BENCH=1}; it prints
 * a table, and appends it to {@code CHUNKS3_VIEW_ORDER_OUT} if that names a file.
 */
@EnabledIfEnvironmentVariable(named = "CHUNKS3_VIEW_ORDER_BENCH", matches = "1")
class FarViewOrderBench {
    @Test void bench(@TempDir Path worlds) throws Exception {
        StringBuilder out = new StringBuilder(String.format("%-10s %-10s %-7s | %5s %4s %4s %4s | %5s %4s %4s %4s | %8s %7s %7s %6s %8s%n",
                "change", "rate", "client", "land", "50%", "90%", "99%", "real", "50%", "90%", "99%", "unwanted", "refused", "retried", "KB/col", "KB/stand"));
        boolean[] halves = System.getenv("CHUNKS3_VIEW_ORDER_SERVER_ONLY") != null ? new boolean[] {false} : new boolean[] {false, true};
        for (int every : new int[] {1, 4, 0}) for (boolean teleport : new boolean[] {false, true}) for (boolean linked : halves) {
            Path world = Files.createTempDirectory(worlds, "world");
            try (var sim = new FarViewOrderSim(SurfacePacketFixtures.overworld(1234), world, every, linked)) {
                // Five seconds of the first view at the full rate, or as much of it at a quarter.
                int load = every == 0 ? 3 : 100 * every;
                for (int i = 0; i < load; i++) sim.tick();
                int unwanted = sim.unwanted, refused = sim.refused, expired = sim.expired, start = sim.ticks;
                if (teleport) sim.teleport(300_000, -200_000);
                else sim.look(0, -1);
                // The first land in each place, which may be a stand-in, and the real column.
                Arrival land = new Arrival(sim.drawnInView(), sim.shown), real = new Arrival(sim.drawnInView(), sim.sentAt.keySet());
                while ((!land.done() || !real.done()) && sim.ticks - start < 3000 * Math.max(1, every)) {
                    sim.tick();
                    land.look(sim.ticks - start);
                    real.look(sim.ticks - start);
                }
                out.append(String.format("%-10s %-10s %-7s | %s | %s | %8d %7d %7d %6.1f %8.1f%n", teleport ? "teleport" : "turn",
                        every == 0 ? "in process" : 256 / every + " KB/t", linked ? "new" : "today's", land, real, sim.unwanted - unwanted,
                        sim.refused - refused, sim.expired - expired, sim.columnBytes / 1024.0 / Math.max(1, sim.columnsSent), sim.standInBytes / 1024.0 / Math.max(1, sim.standInsSent)));
            }
        }
        System.out.print(out);
        String file = System.getenv("CHUNKS3_VIEW_ORDER_OUT");
        if (file != null) Files.writeString(Path.of(file), out, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
    }

    /** How many ticks it took until half, nine tenths and all but a hundredth of what was missing had been sent. */
    private static final class Arrival {
        private static final double[] SHARES = {0.5, 0.9, 0.99};
        private final LongOpenHashSet missing;
        private final LongSet sent;
        private final int all;
        private final int[] at = {-1, -1, -1};

        Arrival(LongOpenHashSet view, LongSet sent) {
            this.sent = sent;
            missing = view;
            missing.removeAll(sent);
            all = missing.size();
        }
        void look(int ticks) {
            missing.removeIf(sent::contains);
            for (int i = 0; i < 3; i++) if (at[i] < 0 && all - missing.size() >= SHARES[i] * all) at[i] = ticks;
        }
        boolean done() { return at[2] >= 0; }
        @Override public String toString() { return String.format("%5d %4d %4d %4d", all, at[0], at[1], at[2]); }
    }
}
