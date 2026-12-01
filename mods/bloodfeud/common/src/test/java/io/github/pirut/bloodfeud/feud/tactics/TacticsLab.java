package io.github.pirut.bloodfeud.feud.tactics;

import java.io.IOException;
import java.io.PrintStream;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Feasibility test C0.2: what the war room costs per round, the Java reference against the symbolic (Clojure)
 * commander, for L bands × U units. A round is one general's plan and one leader's orders per band, on a new Field
 * (the enemy moves every round).
 *
 * <p>Per implementation and size: warm up, then measure single-threaded (general time per round, each leader's time,
 * the measuring thread's CPU time and allocated bytes per round), then measure with the leaders on a fixed pool of
 * P = max(1, min(4, cores − 1)) threads (wall time per round, the general included, on the calling thread).
 *
 * <pre>java ... TacticsLab [out.csv]</pre>
 */
public final class TacticsLab {
    public static final int[] BANDS = {10, 25, 50, 100};
    public static final int[] UNITS = {100, 500, 1000, 2000};
    public static final int WARMUP = 300;
    public static final int ROUNDS = 500;

    /** The C0.2 gate: at L=50, U=1000 the symbolic commander's single-threaded CPU per round and p95 per leader. */
    public static final int GATE_BANDS = 50, GATE_UNITS = 1000;
    public static final double GATE_CPU_MS = 100, GATE_LEADER_P95_MS = 5;

    public record Row(String impl, int bands, int units, int rounds, int threads,
                      double generalUs, double leaderP50Us, double leaderP95Us, double leaderMaxUs,
                      double cpuMs, double cpuP95Ms, double parWallMs, double parWallP95Ms, double allocKb) {
    }

    private static final com.sun.management.ThreadMXBean THREADS =
            (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();

    static volatile long sink; // keeps the results alive

    public static void main(String[] args) throws Exception {
        PrintStream out = System.out;
        int cores = Runtime.getRuntime().availableProcessors();
        out.printf(Locale.ROOT, "C0.2 TacticsLab: %s %s, %d cores, leader pool P=%d, warm-up %d rounds (x2 for U>=1000), %d rounds measured%n",
                System.getProperty("java.vm.name"), System.getProperty("java.version"), cores, poolSize(), WARMUP, ROUNDS);
        List<Row> rows = run(BANDS, UNITS, WARMUP, ROUNDS, out);
        if (args.length > 0) {
            writeCsv(rows, Path.of(args[0]));
            out.println("CSV written to " + args[0]);
        }
    }

    public static int poolSize() {
        return Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() - 1));
    }

    /** Runs every size for both implementations, prints the tables and the gate, and returns the rows. */
    public static List<Row> run(int[] bands, int[] units, int warmup, int rounds, PrintStream out) throws Exception {
        if (!THREADS.isCurrentThreadCpuTimeSupported() || !THREADS.isThreadAllocatedMemorySupported())
            throw new IllegalStateException("this JVM cannot measure thread CPU time or allocation");
        THREADS.setThreadCpuTimeEnabled(true);
        THREADS.setThreadAllocatedMemoryEnabled(true);
        Map<String, Commander> impls = new LinkedHashMap<>();
        impls.put("java", new DoctrineCommander());
        impls.put("clojure", SymbolicCommander.load());
        int threads = poolSize();
        ExecutorService pool = Executors.newFixedThreadPool(threads, r -> {
            Thread t = new Thread(r, "tactics-lab-leader");
            t.setDaemon(true);
            return t;
        });
        List<Row> rows = new ArrayList<>();
        try {
            for (int l : bands) {
                for (int u : units) {
                    for (Map.Entry<String, Commander> e : impls.entrySet()) {
                        int warm = u >= 1000 ? warmup * 2 : warmup;
                        rows.add(measure(e.getKey(), e.getValue(), l, u, warm, rounds, pool, threads));
                    }
                }
            }
        } finally {
            pool.shutdownNow();
        }
        print(rows, out);
        return rows;
    }

    static Row measure(String impl, Commander c, int bands, int units, int warmup, int rounds, ExecutorService pool,
                       int threads) throws Exception {
        Field base = TacticsFields.field(0xC02L * 1_000_003L + bands * 10_007L + units, bands, units);
        int round = 0;
        long s = 0;
        for (int k = 0; k < warmup; k++, round++) s += single(c, TacticsFields.moved(base, round), seed(round));
        for (int k = 0; k < Math.max(10, warmup / 10); k++, round++)
            s += parallel(c, TacticsFields.moved(base, round), seed(round), pool);

        // Single-threaded: general, every leader, CPU and allocation of this thread.
        long tid = Thread.currentThread().threadId();
        long[] general = new long[rounds], cpu = new long[rounds], alloc = new long[rounds];
        long[] leader = new long[rounds * bands];
        int li = 0;
        for (int k = 0; k < rounds; k++, round++) {
            Field f = TacticsFields.moved(base, round);
            long seed = seed(round);
            long a0 = THREADS.getThreadAllocatedBytes(tid);
            long c0 = THREADS.getCurrentThreadCpuTime();
            long t0 = System.nanoTime();
            List<Field.BandPlan> plans = c.plan(f, seed);
            general[k] = System.nanoTime() - t0;
            for (int i = 0, n = plans.size(); i < n; i++) {
                long l0 = System.nanoTime();
                List<Field.Order> orders = c.lead(f, plans.get(i), seed);
                leader[li++] = System.nanoTime() - l0;
                s += orders.size();
            }
            cpu[k] = THREADS.getCurrentThreadCpuTime() - c0;
            alloc[k] = THREADS.getThreadAllocatedBytes(tid) - a0;
        }

        // Leaders in parallel on the pool: wall time per round.
        long[] wall = new long[rounds];
        for (int k = 0; k < rounds; k++, round++) {
            Field f = TacticsFields.moved(base, round);
            long t0 = System.nanoTime();
            s += parallel(c, f, seed(round), pool);
            wall[k] = System.nanoTime() - t0;
        }
        sink += s;
        long[] lead = Arrays.copyOf(leader, li);
        return new Row(impl, bands, units, rounds, threads,
                mean(general) / 1e3, pct(lead, 0.50) / 1e3, pct(lead, 0.95) / 1e3, pct(lead, 1.0) / 1e3,
                mean(cpu) / 1e6, pct(cpu, 0.95) / 1e6, mean(wall) / 1e6, pct(wall, 0.95) / 1e6, mean(alloc) / 1024.0);
    }

    private static long seed(int round) {
        return 0x5EEDL * 31 + round * 0x9E3779B97F4A7C15L;
    }

    private static long single(Commander c, Field f, long seed) {
        long s = 0;
        List<Field.BandPlan> plans = c.plan(f, seed);
        for (int i = 0, n = plans.size(); i < n; i++) s += c.lead(f, plans.get(i), seed).size();
        return s;
    }

    private static long parallel(Commander c, Field f, long seed, ExecutorService pool) throws Exception {
        List<Field.BandPlan> plans = c.plan(f, seed);
        List<Future<List<Field.Order>>> fs = new ArrayList<>(plans.size());
        for (Field.BandPlan bp : plans) fs.add(pool.submit(() -> c.lead(f, bp, seed)));
        long s = 0;
        for (Future<List<Field.Order>> fu : fs) s += fu.get().size();
        return s;
    }

    static double mean(long[] xs) {
        double t = 0;
        for (long x : xs) t += x;
        return xs.length == 0 ? 0 : t / xs.length;
    }

    /** Nearest-rank percentile. */
    static double pct(long[] xs, double p) {
        if (xs.length == 0) return 0;
        long[] s = xs.clone();
        Arrays.sort(s);
        int i = (int) Math.ceil(p * s.length) - 1;
        return s[Math.max(0, Math.min(s.length - 1, i))];
    }

    // ---- reporting ---------------------------------------------------------------------------------------------

    static void print(List<Row> rows, PrintStream out) {
        out.println();
        out.println("Per round (general once + every band's leader once). Leader times are per band; CPU and allocation");
        out.println("are the measuring thread's in the single-threaded pass; parallel wall = general + leaders on the pool.");
        out.printf(Locale.ROOT, "%-8s %4s %5s | %10s | %9s %9s %9s | %9s %9s | %9s %9s | %10s%n",
                "impl", "L", "U", "general", "lead p50", "lead p95", "lead max", "CPU", "CPU p95", "par wall", "wall p95",
                "alloc");
        out.printf(Locale.ROOT, "%-8s %4s %5s | %10s | %9s %9s %9s | %9s %9s | %9s %9s | %10s%n",
                "", "", "", "us", "us", "us", "us", "ms", "ms", "ms", "ms", "KB/round");
        out.println("-".repeat(124));
        for (Row r : rows) {
            out.printf(Locale.ROOT, "%-8s %4d %5d | %10.1f | %9.1f %9.1f %9.1f | %9.3f %9.3f | %9.3f %9.3f | %10.1f%n",
                    r.impl(), r.bands(), r.units(), r.generalUs(), r.leaderP50Us(), r.leaderP95Us(), r.leaderMaxUs(),
                    r.cpuMs(), r.cpuP95Ms(), r.parWallMs(), r.parWallP95Ms(), r.allocKb());
        }
        out.println();
        out.println("Clojure / Java, single-threaded CPU per round (and allocation):");
        out.printf(Locale.ROOT, "%4s %5s | %10s %10s | %8s | %8s%n", "L", "U", "java ms", "clj ms", "CPU x", "alloc x");
        for (Row j : rows) {
            if (!j.impl().equals("java")) continue;
            Row c = find(rows, "clojure", j.bands(), j.units());
            if (c == null) continue;
            out.printf(Locale.ROOT, "%4d %5d | %10.3f %10.3f | %8.2f | %8.2f%n", j.bands(), j.units(), j.cpuMs(), c.cpuMs(),
                    c.cpuMs() / j.cpuMs(), c.allocKb() / j.allocKb());
        }
        out.println();
        out.println(gate(rows));
    }

    /** The C0.2 verdict, or why it could not be given. */
    public static String gate(List<Row> rows) {
        Row c = find(rows, "clojure", GATE_BANDS, GATE_UNITS);
        if (c == null) return "C0.2 gate: not evaluated (no clojure row at L=" + GATE_BANDS + ", U=" + GATE_UNITS + ")";
        Row j = find(rows, "java", GATE_BANDS, GATE_UNITS);
        boolean cpuOk = c.cpuMs() < GATE_CPU_MS, leadOk = c.leaderP95Us() / 1e3 < GATE_LEADER_P95_MS;
        return String.format(Locale.ROOT,
                "C0.2 gate at L=%d, U=%d: clojure CPU/round %.3f ms (< %.0f ms: %s), clojure leader p95 %.3f ms (< %.0f ms: %s)"
                        + " -> %s%n           (no gate) clojure/java CPU ratio %s",
                GATE_BANDS, GATE_UNITS, c.cpuMs(), GATE_CPU_MS, cpuOk ? "yes" : "NO", c.leaderP95Us() / 1e3,
                GATE_LEADER_P95_MS, leadOk ? "yes" : "NO", cpuOk && leadOk ? "PASS" : "FAIL",
                j == null ? "n/a" : String.format(Locale.ROOT, "%.2fx", c.cpuMs() / j.cpuMs()));
    }

    static Row find(List<Row> rows, String impl, int bands, int units) {
        for (Row r : rows) if (r.impl().equals(impl) && r.bands() == bands && r.units() == units) return r;
        return null;
    }

    public static void writeCsv(List<Row> rows, Path path) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("impl,bands,units,rounds,threads,general_us,leader_p50_us,leader_p95_us,leader_max_us,"
                + "cpu_ms,cpu_p95_ms,par_wall_ms,par_wall_p95_ms,alloc_kb,clj_java_cpu_ratio");
        for (Row r : rows) {
            Row j = find(rows, "java", r.bands(), r.units());
            String ratio = r.impl().equals("clojure") && j != null ? fmt(r.cpuMs() / j.cpuMs()) : "";
            lines.add(String.join(",", r.impl(), Integer.toString(r.bands()), Integer.toString(r.units()),
                    Integer.toString(r.rounds()), Integer.toString(r.threads()), fmt(r.generalUs()), fmt(r.leaderP50Us()),
                    fmt(r.leaderP95Us()), fmt(r.leaderMaxUs()), fmt(r.cpuMs()), fmt(r.cpuP95Ms()), fmt(r.parWallMs()),
                    fmt(r.parWallP95Ms()), fmt(r.allocKb()), ratio));
        }
        Path parent = path.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        Files.write(path, lines);
    }

    private static String fmt(double d) {
        return String.format(Locale.ROOT, "%.4f", d);
    }
}
